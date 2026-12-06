package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaClient
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaConnection
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaSession
import com.stupidtree.hita.desktop.homework.grader.GraderClient
import com.stupidtree.hita.desktop.homework.store.HomeworkCredentialStore
import com.stupidtree.hita.desktop.homework.store.StoredGraderCredential
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class HomeworkControllerAndCredentialStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun credentialStorePersistsSessionsWithoutPasswordsAndCleansOnClear() {
        val dir = temp.newFolder("plugin-files")
        val store = HomeworkCredentialStore(dir)

        store.saveGrader(StoredGraderCredential("42", "Demo Grader", "other=1; sessionid=test-grader-store"))
        store.saveGeniusTa(
            GeniusTaConnection(
                accountId = "stu-1",
                accountName = "Demo GTA",
                session = GeniusTaSession("sess-1", "test-gta-cookie", 2_000_000_000_000L),
            ),
        )

        assertTrue(store.credentialFile().isFile)
        val raw = store.credentialFile().readText(StandardCharsets.UTF_8)
        assertFalse(raw.contains("other=1"))
        assertFalse(raw.contains("password"))

        val reloaded = HomeworkCredentialStore(dir).load()
        assertEquals("sessionid=test-grader-store", reloaded.grader?.cookieHeader)
        assertEquals("sess-1", reloaded.geniusTa?.session?.id)

        store.clearGrader()
        assertNull(store.load().grader)
        assertNotNull(store.load().geniusTa)

        store.clearGeniusTa()
        assertNull(store.load().geniusTa)
        assertFalse("Clearing all credentials should delete credentials.json", store.credentialFile().exists())
    }

    @Test
    fun controllerSyncsAgendaItemsUpdatesOnSubmitAndClearsOnLogoutOrShutdown() {
        val graderSubmitted202 = AtomicBoolean(false)
        val graderServer = startMockServer { s ->
            s.createContext("/api/auth/current_user/") { ex ->
                respondJson(ex, 200, """{"id":10,"username":"stu_demo","real_name":"王测试"}""")
            }
            s.createContext("/api/courses/") { ex ->
                respondJson(ex, 200, """[{"id":1,"title":"计算机系统"}]""")
            }
            s.createContext("/api/assignments/") { ex ->
                respondJson(
                    ex,
                    200,
                    """
                    [
                      {"id":201,"title":"已完成作业","course":1,"published":true,"due_time":"2026-06-10T23:59:00+08:00"},
                      {"id":202,"title":"待提交实验报告","course":1,"published":true,"due_time":"2026-06-12T23:59:00+08:00"},
                      {"id":203,"title":"已逾期实验","course":1,"published":true,"due_time":"2026-06-01T12:00:00+08:00"},
                      {"id":204,"title":"无截止时间作业","course":1,"published":true,"due_time":null}
                    ]
                    """.trimIndent(),
                )
            }
            s.createContext("/api/submissions/") { ex ->
                val body = if (graderSubmitted202.get()) {
                    """[{"id":1,"assignment":201},{"id":2,"assignment":202}]"""
                } else {
                    """[{"id":1,"assignment":201}]"""
                }
                respondJson(ex, 200, body)
            }
            s.createContext("/api/assignments/202/submissions/") { ex ->
                ex.requestBody.readBytes()
                graderSubmitted202.set(true)
                respondJson(
                    ex,
                    201,
                    """{"id":2,"created_at":"2026-06-05T15:00:00+08:00","status":"submitted"}""",
                )
            }
        }

        val gtaServer = startMockServer { s ->
            s.createContext("/api/v1/auth/login") { ex ->
                ex.responseHeaders.add(
                    "Set-Cookie",
                    "gta_prod_session_sess-a=test-cookie-a; Path=/; HttpOnly; Max-Age=3600",
                )
                respondJson(
                    ex,
                    200,
                    """{"data":{"session":{"id":"sess-a","expires_at":"2099-01-01T00:00:00+08:00"},"user":{"role":"student","public_id":"stu-a","display_name":"王测试"}}}""",
                )
            }
            s.createContext("/api/v1/auth/me") { ex ->
                respondJson(ex, 200, """{"data":{"role":"student","public_id":"stu-a","display_name":"王测试"}}""")
            }
            s.createContext("/api/v1/courses") { ex ->
                if (ex.requestURI.path == "/api/v1/courses") {
                    respondJson(
                        ex,
                        200,
                        """{"data":[{"current_user_role":"student","public_id":"c-gta","name":"数据结构","current_user_section_id":null}]}""",
                    )
                } else {
                    respondJson(
                        ex,
                        200,
                        """
                        {
                          "data": [
                            {
                              "public_id": "gta-hw-1",
                              "title": "红黑树实验",
                              "is_released": true,
                              "submission_state": {"status": "not_submitted"},
                              "ungrouped_schedule": {"due_date": "2026-06-08T23:59:00+08:00"}
                            },
                            {
                              "public_id": "gta-hw-2",
                              "title": "链表作业（已提交）",
                              "is_released": true,
                              "submission_state": {"status": "submitted"},
                              "ungrouped_schedule": {"due_date": "2026-06-07T23:59:00+08:00"}
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
            }
        }

        val now = OffsetDateTime.parse("2026-06-05T12:00:00+08:00").toInstant().toEpochMilli()
        val agendaChangeCount = AtomicInteger(0)
        val store = HomeworkCredentialStore(temp.newFolder("ctrl-files"))
        val controller = HomeworkController(
            credentialStore = store,
            graderClient = GraderClient(baseOrigin = serverOrigin(graderServer)),
            geniusTaClient = GeniusTaClient(baseOrigin = serverOrigin(gtaServer), requireSecureCookie = false),
            onAgendaChanged = { agendaChangeCount.incrementAndGet() },
            clock = { now },
        )

        try {
            controller.connectGraderSync("sessionid=test-ctrl-grader")
            controller.loginGeniusTaSync("demo_user", "demo_pass")

            val agenda = controller.agendaItems(now)
            // 仅包含未逾期且待提交并带有截止时间的 2 项（逾期未提交的 203 不推送到今日日程），按 dueMillis 排序：gta-hw-1 -> 202
            assertEquals(
                listOf("homework.geniusta.gta-hw-1", "homework.grader.202"),
                agenda.map { it.id },
            )
            assertEquals(DesktopAgendaStatus.PENDING, agenda[0].status)
            assertEquals("GeniusTA", agenda[0].sourceLabel)
            assertEquals(DesktopAgendaStatus.PENDING, agenda[1].status)
            assertEquals("Grader", agenda[1].sourceLabel)
            assertEquals(2, controller.currentState().agendaCandidateCount(now))
            assertEquals(1, controller.currentState().overdueUnsubmittedCount(now))
            assertTrue(agendaChangeCount.get() >= 2)

            // 提交 202 实验报告后，立刻从今日日程 DDL 消失
            val reportFile = temp.newFile("sys_lab.pdf").apply { writeText("REPORT", StandardCharsets.UTF_8) }
            val targetItem = controller.currentState().items.first { it.id == "202" }
            val prevChanges = agendaChangeCount.get()
            val receipt = controller.submitReportSync(targetItem, reportFile)
            assertEquals("2", receipt.submissionId)
            assertTrue(agendaChangeCount.get() > prevChanges)
            assertEquals(
                listOf("homework.geniusta.gta-hw-1"),
                controller.agendaItems(now).map { it.id },
            )

            // 退出 Grader 后，仅剩 GeniusTA 日程项且本地 Grader 凭据已清除
            controller.disconnectGrader()
            assertNull(store.load().grader)
            assertEquals(listOf("homework.geniusta.gta-hw-1"), controller.agendaItems(now).map { it.id })

            // 插件卸载 shutdown 后清空全部内存日程
            controller.shutdown()
            assertTrue(controller.agendaItems(now).isEmpty())
        } finally {
            controller.shutdown()
            graderServer.stop(0)
            gtaServer.stop(0)
        }
    }

    @Test
    fun controllerLoadsCourseDocsSearchesDownloadsAssetAndClearsOnDisconnect() {
        val pdfBytes = "PDF-COURSE-HANDOUT".toByteArray(StandardCharsets.UTF_8)
        val gtaServer = startMockServer { s ->
            s.createContext("/api/v1/auth/login") { ex ->
                ex.responseHeaders.add(
                    "Set-Cookie",
                    "gta_prod_session_sess-doc=test-cookie-doc; Path=/; HttpOnly; Max-Age=3600",
                )
                respondJson(
                    ex,
                    200,
                    """{"data":{"session":{"id":"sess-doc","expires_at":"2099-01-01T00:00:00+08:00"},"user":{"role":"student","public_id":"stu-doc","display_name":"李资料"}}}""",
                )
            }
            s.createContext("/api/v1/auth/me") { ex ->
                respondJson(ex, 200, """{"data":{"role":"student","public_id":"stu-doc","display_name":"李资料"}}""")
            }
            s.createContext("/api/v1/courses") { ex ->
                when (ex.requestURI.path) {
                    "/api/v1/courses" -> respondJson(
                        ex,
                        200,
                        """
                        {
                          "data": [
                            {"current_user_role":"student","public_id":"crs_ds","name":"数据结构","current_user_section_id":null},
                            {"current_user_role":"student","public_id":"crs_empty_hw","name":"机器学习导论（无作业仅有讲义）","current_user_section_id":null}
                          ]
                        }
                        """.trimIndent(),
                    )
                    "/api/v1/courses/crs_ds/assignments",
                    "/api/v1/courses/crs_empty_hw/assignments" -> respondJson(ex, 200, """{"data":[]}""")
                    "/api/v1/courses/crs_empty_hw/docs/reader-navigation" -> respondJson(
                        ex,
                        200,
                        """
                        {
                          "data": {
                            "navigation_version": 1,
                            "items": [
                              {"id": "node-1", "kind": "doc", "doc_id": "doc_ml_1", "title": "第一章 决策树讲义", "children": []}
                            ]
                          }
                        }
                        """.trimIndent(),
                    )
                    "/api/v1/courses/crs_empty_hw/docs/published/doc_ml_1" -> respondJson(
                        ex,
                        200,
                        """
                        {
                          "data": {
                            "id": "doc_ml_1",
                            "title": "第一章 决策树讲义",
                            "revision_number": 2,
                            "assets": [
                              {
                                "asset_id": "ast_0123456789abcdefghij77",
                                "role": "attachment",
                                "position": 0,
                                "filename": "slides-ch1.pdf",
                                "mime_type": "application/pdf",
                                "size_bytes": 18,
                                "content_url": "/files/ast_0123456789abcdefghij77/content"
                              }
                            ],
                            "content_json": {
                              "type": "doc",
                              "content": [
                                {"type": "paragraph", "content": [{"type": "text", "text": "信息增益与基尼指数"}]}
                              ]
                            }
                          }
                        }
                        """.trimIndent(),
                    )
                    "/api/v1/courses/crs_empty_hw/docs/search" -> respondJson(
                        ex,
                        200,
                        """{"data":{"total_documents":1,"total_matches":1,"items":[{"doc_id":"doc_ml_1","title":"第一章 决策树讲义","path":[],"snippets":[{"text":"信息增益","match_index":0}]}],"next_offset":null}}""",
                    )
                    else -> respondJson(ex, 404, """{"error":{"message":"not found"}}""")
                }
            }
            s.createContext("/api/v1/files/ast_0123456789abcdefghij77/content") { ex ->
                ex.sendResponseHeaders(200, pdfBytes.size.toLong())
                ex.responseBody.use { it.write(pdfBytes) }
            }
        }

        val now = OffsetDateTime.parse("2026-06-05T12:00:00+08:00").toInstant().toEpochMilli()
        val store = HomeworkCredentialStore(temp.newFolder("ctrl-docs"))
        val controller = HomeworkController(
            credentialStore = store,
            geniusTaClient = GeniusTaClient(baseOrigin = serverOrigin(gtaServer), requireSecureCookie = false),
            clock = { now },
        )

        try {
            controller.loginGeniusTaSync("demo_docs_user", "demo_pass")
            assertEquals(listOf("crs_ds", "crs_empty_hw"), controller.currentState().geniusTaCourses.map { it.id })

            val nav = controller.loadCourseDocsNavigationSync("crs_empty_hw")
            assertEquals("doc_ml_1", nav.firstDocId())
            assertEquals(nav, controller.currentState().courseDocNavs["crs_empty_hw"])

            val detail = controller.loadCourseDocDetailSync("crs_empty_hw", "doc_ml_1")
            assertEquals("机器学习导论（无作业仅有讲义）", detail.courseTitle)
            assertEquals("信息增益与基尼指数", detail.plainText)
            val cacheKey = HomeworkController.docCacheKey("crs_empty_hw", "doc_ml_1")
            assertEquals(detail, controller.currentState().courseDocDetails[cacheKey])

            val hits = controller.searchCourseDocsSync("crs_empty_hw", "信息增益")
            assertEquals(1, hits.size)
            assertEquals("doc_ml_1", controller.currentState().courseDocSearchResults["crs_empty_hw"]?.single()?.docId)

            val outDir = temp.newFolder("doc-downloads")
            val downloaded = controller.downloadCourseDocAssetSync("crs_empty_hw", "doc_ml_1", detail.attachments.single(), outDir)
            assertEquals("slides-ch1.pdf", downloaded.name)
            assertEquals("PDF-COURSE-HANDOUT", downloaded.readText(StandardCharsets.UTF_8))

            val dlKey = HomeworkController.docDownloadKey("crs_empty_hw", "doc_ml_1", detail.attachments.single())
            assertTrue(controller.currentState().downloadStates[dlKey] is AttachmentDownloadState.Saved)

            controller.disconnectGeniusTa()
            val afterDisconnect = controller.currentState()
            assertTrue(afterDisconnect.geniusTaCourses.isEmpty())
            assertTrue(afterDisconnect.courseDocNavs.isEmpty())
            assertTrue(afterDisconnect.courseDocDetails.isEmpty())
            assertTrue(afterDisconnect.courseDocSearchResults.isEmpty())
        } finally {
            controller.shutdown()
            gtaServer.stop(0)
        }
    }

    private fun startMockServer(configure: (HttpServer) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        configure(server)
        server.start()
        return server
    }

    private fun serverOrigin(server: HttpServer): String = "http://127.0.0.1:${server.address.port}"

    private fun respondJson(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}
