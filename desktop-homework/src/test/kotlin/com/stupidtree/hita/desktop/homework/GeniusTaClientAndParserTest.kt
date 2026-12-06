package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaClient
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaCookiePolicy
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaCourse
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaParser
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaSession
import com.stupidtree.hita.desktop.homework.model.CourseDocBlock
import com.stupidtree.hita.desktop.homework.model.CourseDocNodeKind
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class GeniusTaClientAndParserTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun cookiePolicyEnforcesSecureHttpOnlyPathAndDomain() {
        val valid = GeniusTaCookiePolicy.extractLoginSessionCookie(
            setCookieHeaders = listOf(
                "gta_prod_session_sess-1=test-token-value; Path=/; HttpOnly; Secure; Max-Age=3600",
            ),
            sessionId = "sess-1",
            expectedHost = "geniusta.hitsz.edu.cn",
            requireSecure = true,
            nowMillis = 1_000_000L,
        )
        assertEquals("test-token-value", valid.value)
        assertTrue(valid.secure)
        assertTrue(valid.httpOnly)

        // HTTPS 下缺少 Secure 必须拒绝
        assertThrows(HomeworkException::class.java) {
            GeniusTaCookiePolicy.extractLoginSessionCookie(
                setCookieHeaders = listOf("gta_prod_session_sess-1=test-token-value; Path=/; HttpOnly"),
                sessionId = "sess-1",
                expectedHost = "geniusta.hitsz.edu.cn",
                requireSecure = true,
            )
        }
        // 缺少 HttpOnly 必须拒绝
        assertThrows(HomeworkException::class.java) {
            GeniusTaCookiePolicy.extractLoginSessionCookie(
                setCookieHeaders = listOf("gta_prod_session_sess-1=test-token-value; Path=/; Secure"),
                sessionId = "sess-1",
                expectedHost = "geniusta.hitsz.edu.cn",
                requireSecure = true,
            )
        }
        // 外域 Domain 必须拒绝
        assertThrows(HomeworkException::class.java) {
            GeniusTaCookiePolicy.extractLoginSessionCookie(
                setCookieHeaders = listOf(
                    "gta_prod_session_sess-1=test-token-value; Path=/; HttpOnly; Secure; Domain=evil.invalid",
                ),
                sessionId = "sess-1",
                expectedHost = "geniusta.hitsz.edu.cn",
                requireSecure = true,
            )
        }

        val userSession = GeniusTaCookiePolicy.parseUserCookieHeader(
            "foo=bar; gta_prod_session_sess-9=test-user-token; baz=1",
        )
        assertNotNull(userSession)
        assertEquals("sess-9", userSession!!.id)
        assertEquals("gta_prod_session_sess-9=test-user-token", userSession.cookieHeader())
        assertNull(GeniusTaCookiePolicy.parseUserCookieHeader("gta_prod_session_bad id=token"))
    }

    @Test
    fun parserRespectsSectionSchedulesSubmissionStateAndDepthLimit() {
        val sectionedCourse = GeniusTaCourse("c-1", "编译原理", "sec-A")
        val payload = """
            {
              "data": [
                {
                  "public_id": "a-1",
                  "title": "Lab1 词法分析",
                  "is_released": true,
                  "due_date": "2026-04-01T12:00:00+08:00",
                  "submission_state": {"status": "not_submitted"},
                  "section_schedules": [
                    {"section_id": "sec-A", "due_date": "2026-04-05T23:59:00+08:00"},
                    {"section_id": "sec-B", "due_date": "2026-04-08T23:59:00+08:00"}
                  ],
                  "attachments": [
                    {"public_id": "att-1", "name": "lexer-starter.zip", "download_url": "/api/v1/files/att-1", "size": 4096}
                  ]
                },
                {
                  "public_id": "a-2",
                  "title": "Lab2 语法分析（本班取消截止）",
                  "is_released": true,
                  "due_date": "2026-04-10T12:00:00+08:00",
                  "submission_state": {"status": "late_unsubmitted"},
                  "section_schedules": [
                    {"section_id": "sec-A", "due_date": null}
                  ]
                },
                {
                  "public_id": "a-3",
                  "title": "Lab3 语义分析（已提交）",
                  "is_released": true,
                  "due_date": "2026-04-15T23:59:00+08:00",
                  "submission_state": {"status": "submitted", "submission_id": "sub-88", "submitted_at": "2026-04-12T10:00:00+08:00"},
                  "section_schedules": []
                },
                {
                  "public_id": "a-5",
                  "title": "Lab4 目标代码（状态标记逾期已提交）",
                  "is_released": true,
                  "due_date": "2026-04-10T23:59:00+08:00",
                  "submission_state": {"status": "late_submitted", "submission_id": "sub-89", "submitted_at": "2026-04-11T09:00:00+08:00"},
                  "section_schedules": []
                },
                {
                  "public_id": "a-6",
                  "title": "Lab5 优化（按时间超期后提交）",
                  "is_released": true,
                  "due_date": "2026-04-08T23:59:00+08:00",
                  "submission_state": {"status": "submitted", "submission_id": "sub-90", "submitted_at": "2026-04-09T01:00:00+08:00"},
                  "section_schedules": []
                },
                {
                  "public_id": "a-4",
                  "title": "未发布草稿",
                  "is_released": false,
                  "due_date": "2026-04-20T23:59:00+08:00",
                  "submission_state": {"status": "not_submitted"},
                  "section_schedules": []
                }
              ]
            }
        """.trimIndent()

        val now = OffsetDateTime.parse("2026-04-02T10:00:00+08:00").toInstant().toEpochMilli()
        val list = GeniusTaParser.assignments(payload, sectionedCourse, nowMillis = now)
        assertEquals(listOf("a-1", "a-2", "a-3", "a-5", "a-6"), list.map { it.id })

        val a1 = list[0]
        assertEquals(
            OffsetDateTime.parse("2026-04-05T23:59:00+08:00").toInstant().toEpochMilli(),
            a1.dueAtMillis,
        )
        assertFalse(a1.submitted)
        assertEquals(HomeworkSubmissionStatus.NOT_SUBMITTED, a1.submissionStatus)
        assertEquals("lexer-starter.zip", a1.attachments.single().name)

        // section_schedules 中显式 due_date=null 取消基础截止时间
        val a2 = list[1]
        assertNull(a2.dueAtMillis)
        assertEquals(HomeworkSubmissionStatus.LATE_UNSUBMITTED, a2.submissionStatus)

        val a3 = list[2]
        assertTrue(a3.submitted)
        assertEquals(HomeworkSubmissionStatus.SUBMITTED, a3.submissionStatus)
        assertEquals("sub-88", a3.submissionId)

        val a5 = list[3]
        assertTrue(a5.submitted)
        assertEquals(HomeworkSubmissionStatus.LATE_SUBMITTED, a5.submissionStatus)

        val a6 = list[4]
        assertTrue(a6.submitted)
        assertEquals(HomeworkSubmissionStatus.LATE_SUBMITTED, a6.submissionStatus)

        // 超过 64 层深度的嵌套 JSON 必须被 BoundedJsonReader 拦截
        val deepJson = """{"data":""" + "[".repeat(70) + "]".repeat(70) + "}"
        assertThrows(HomeworkException::class.java) {
            GeniusTaParser.courses(deepJson)
        }

        // 非 student 角色拒绝
        val teacherLogin = """
            {"data":{"session":{"id":"sess-1","expires_at":"2026-08-01T00:00:00+08:00"},"user":{"role":"teacher","public_id":"tea-1"}}}
        """.trimIndent()
        val roleEx = assertThrows(HomeworkException::class.java) { GeniusTaParser.login(teacherLogin) }
        assertEquals(HomeworkErrorCode.AUTH_EXPIRED, roleEx.code)
    }

    @Test
    fun loginFetchDownloadAndSubmitFlowWorksEndToEnd() {
        val observedSessionHeader = AtomicReference<String>("")
        val observedCookieHeader = AtomicReference<String>("")
        val uploadStatus = AtomicInteger(201)
        val uploadBody = AtomicReference(
            """{"data":{"public_id":"gta-sub-555","submitted_at":"2026-06-06T14:20:00+08:00","status":"submitted","message":"提交完成"}}""",
        )
        val attachmentBytes = "GENIUSTA-STARTER-ARCHIVE".toByteArray(StandardCharsets.UTF_8)

        val server = startMockServer { s ->
            s.createContext("/api/v1/auth/login") { ex ->
                ex.responseHeaders.add(
                    "Set-Cookie",
                    "gta_prod_session_sess-demo-1=test-gta-cookie-val; Path=/; HttpOnly; Max-Age=7200",
                )
                respondJson(
                    ex,
                    200,
                    """
                    {
                      "data": {
                        "session": {"id": "sess-demo-1", "expires_at": "2099-01-01T00:00:00+08:00"},
                        "user": {"role": "student", "public_id": "stu-demo-1", "display_name": "林测试"}
                      }
                    }
                    """.trimIndent(),
                )
            }
            s.createContext("/api/v1/auth/me") { ex ->
                observedSessionHeader.set(ex.requestHeaders.getFirst("X-GeniusTA-Session").orEmpty())
                observedCookieHeader.set(ex.requestHeaders.getFirst("Cookie").orEmpty())
                respondJson(ex, 200, """{"data":{"role":"student","public_id":"stu-demo-1","display_name":"林测试"}}""")
            }
            s.createContext("/api/v1/courses") { ex ->
                if (ex.requestURI.path == "/api/v1/courses") {
                    respondJson(
                        ex,
                        200,
                        """
                        {
                          "data": [
                            {"current_user_role": "student", "public_id": "course-os", "name": "操作系统实验", "current_user_section_id": null},
                            {"current_user_role": "ta", "public_id": "course-ta", "name": "忽略助教课", "current_user_section_id": null}
                          ]
                        }
                        """.trimIndent(),
                    )
                } else if (ex.requestURI.path == "/api/v1/courses/course-os/assignments") {
                    respondJson(
                        ex,
                        200,
                        """
                        {
                          "data": [
                            {
                              "public_id": "asg-1",
                              "title": "Lab 1 内存管理",
                              "is_released": true,
                              "submission_state": {"status": "not_submitted"},
                              "ungrouped_schedule": {"due_date": "2026-06-15T23:59:00+08:00"},
                              "attachments": [{"public_id": "f-1", "name": "mm-lab.zip", "download_url": "/api/v1/files/f-1"}]
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                } else if (ex.requestURI.path == "/api/v1/courses/course-os/assignments/asg-1/submissions") {
                    ex.requestBody.readBytes()
                    respondJson(ex, uploadStatus.get(), uploadBody.get())
                } else {
                    respondJson(ex, 404, """{"message":"not found"}""")
                }
            }
            s.createContext("/api/v1/files/f-1") { ex ->
                ex.sendResponseHeaders(200, attachmentBytes.size.toLong())
                ex.responseBody.use { it.write(attachmentBytes) }
            }
        }

        try {
            val client = GeniusTaClient(
                baseOrigin = serverOrigin(server),
                requireSecureCookie = false,
            )
            val now = OffsetDateTime.parse("2026-06-05T10:00:00+08:00").toInstant().toEpochMilli()
            val conn = client.login("demo-student", "demo-secret", nowMillis = now)
            assertEquals("stu-demo-1", conn.accountId)
            assertEquals("林测试", conn.accountName)

            val snapshot = client.fetchSnapshot(conn, nowMillis = now)
            assertEquals("sess-demo-1", observedSessionHeader.get())
            assertEquals("gta_prod_session_sess-demo-1=test-gta-cookie-val", observedCookieHeader.get())
            assertEquals(1, snapshot.courses.size)
            assertEquals(1, snapshot.items.size)
            val item = snapshot.items.single()
            assertEquals("Lab 1 内存管理", item.title)
            assertEquals("mm-lab.zip", item.attachments.single().name)

            // Cookie 直接连接路径
            val cookieConn = client.connectWithCookie("gta_prod_session_sess-demo-1=test-gta-cookie-val", nowMillis = now)
            assertEquals("stu-demo-1", cookieConn.accountId)

            // 附件下载与路径穿越拦截
            val outDir = temp.newFolder("gta-downloads")
            val downloaded = client.downloadAttachment(conn.session, item.attachments.single(), outDir, nowMillis = now)
            assertArrayEquals(attachmentBytes, downloaded.readBytes())

            val badDownload = assertThrows(HomeworkException::class.java) {
                client.downloadAttachment(
                    conn.session,
                    HomeworkAttachment("bad", "../etc/passwd", "/api/v1/files/f-1"),
                    outDir,
                    nowMillis = now,
                )
            }
            assertEquals(HomeworkErrorCode.PATH_SECURITY_ERROR, badDownload.code)

            // 报告提交 + 错误码映射
            val reportFile = temp.newFile("os_lab1.zip").apply {
                writeText("ZIP-DEMO-CONTENT", StandardCharsets.UTF_8)
            }
            val receipt = client.submitReport(conn.session, "course-os", "asg-1", reportFile, "完成全部测试", nowMillis = now)
            assertEquals("gta-sub-555", receipt.submissionId)
            assertEquals("submitted", receipt.status)

            uploadStatus.set(413)
            uploadBody.set("""{"error":{"message":"payload exceeds limit"}}""")
            assertEquals(
                HomeworkErrorCode.FILE_TOO_LARGE,
                assertThrows(HomeworkException::class.java) {
                    client.submitReport(conn.session, "course-os", "asg-1", reportFile, nowMillis = now)
                }.code,
            )

            uploadStatus.set(422)
            uploadBody.set("""{"error":{"message":"Assignment is closed after deadline"}}""")
            assertEquals(
                HomeworkErrorCode.OVERDUE_OR_CLOSED,
                assertThrows(HomeworkException::class.java) {
                    client.submitReport(conn.session, "course-os", "asg-1", reportFile, nowMillis = now)
                }.code,
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun courseDocsParserHandlesTreeTipTapBlocksAssetsAndSearch() {
        val navJson = """
            {
              "data": {
                "navigation_version": 7,
                "items": [
                  {
                    "id": "cat-1",
                    "kind": "category",
                    "doc_id": null,
                    "link": {"type": "doc", "doc_id": "doc_overview_01"},
                    "title": "第 1 周导学",
                    "slug": "week-1",
                    "included_in_search": true,
                    "children": [
                      {
                        "id": "nav-doc-2",
                        "kind": "doc",
                        "doc_id": "doc_slides_02",
                        "link": null,
                        "title": "课程讲义与实验手册",
                        "slug": "slides-02",
                        "included_in_search": true,
                        "children": []
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val nav = GeniusTaParser.courseDocNavigation(navJson, "crs_demo_ml")
        assertEquals(7, nav.navigationVersion)
        assertEquals("doc_overview_01", nav.firstDocId())
        assertEquals(2, nav.totalDocCount())
        assertEquals(CourseDocNodeKind.CATEGORY, nav.items.single().kind)
        assertEquals(listOf("第 1 周导学", "课程讲义与实验手册"), nav.breadcrumbFor("doc_slides_02"))

        val docJson = """
            {
              "data": {
                "id": "doc_slides_02",
                "title": "集成学习讲义",
                "revision_number": 3,
                "slug": "ensemble-notes",
                "assets": [
                  {
                    "asset_id": "ast_0123456789abcdefghij01",
                    "role": "attachment",
                    "position": 0,
                    "filename": "lecture2.pdf",
                    "mime_type": "application/pdf",
                    "size_bytes": 204800,
                    "content_url": "/files/ast_0123456789abcdefghij01/content"
                  },
                  {
                    "asset_id": "ast_0123456789abcdefghij02",
                    "role": "image",
                    "position": 1,
                    "filename": "bagging-diagram.png",
                    "mime_type": "image/png",
                    "size_bytes": 10240,
                    "image_width": 800,
                    "image_height": 600,
                    "content_url": "/api/v1/files/ast_0123456789abcdefghij02/content"
                  }
                ],
                "content_json": {
                  "type": "doc",
                  "content": [
                    {"type": "heading", "attrs": {"level": 1}, "content": [{"type": "text", "text": "学习目标"}]},
                    {
                      "type": "paragraph",
                      "content": [
                        {"type": "text", "text": "参考 "},
                        {
                          "type": "text",
                          "text": "Sklearn 官方指南",
                          "marks": [{"type": "link", "attrs": {"href": "https://scikit-learn.org/"}}]
                        },
                        {"type": "inlineMath", "attrs": {"latex": "E=mc^2"}}
                      ]
                    },
                    {
                      "type": "bulletList",
                      "content": [
                        {"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "Bagging"}]}]}
                      ]
                    },
                    {
                      "type": "orderedList",
                      "attrs": {"start": 2},
                      "content": [
                        {"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "Random Forest"}]}]}
                      ]
                    },
                    {
                      "type": "taskList",
                      "content": [
                        {"type": "taskItem", "attrs": {"checked": true}, "content": [{"type": "paragraph", "content": [{"type": "text", "text": "阅读讲义"}]}]}
                      ]
                    },
                    {"type": "codeBlock", "attrs": {"language": "python"}, "content": [{"type": "text", "text": "print('bagging')"}]},
                    {"type": "blockquote", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "注意基学习器多样性"}]}]},
                    {"type": "callout", "attrs": {"type": "warning", "title": "提交提示"}, "content": [{"type": "paragraph", "content": [{"type": "text", "text": "请附带实验曲线"}]}]},
                    {"type": "blockMath", "attrs": {"latex": "\\sum_{i=1}^n w_i"}},
                    {
                      "type": "table",
                      "content": [
                        {"type": "tableRow", "content": [{"type": "tableHeader", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "方法"}]}]}]},
                        {"type": "tableRow", "content": [{"type": "tableCell", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "GBDT"}]}]}]}
                      ]
                    },
                    {
                      "type": "fileAttachment",
                      "attrs": {
                        "assetId": "ast_0123456789abcdefghij01",
                        "filename": "lecture2.pdf",
                        "mimeType": "application/pdf",
                        "sizeBytes": 204800,
                        "contentUrl": "/files/ast_0123456789abcdefghij01/content"
                      }
                    },
                    {
                      "type": "fileAttachment",
                      "attrs": {
                        "assetId": "ast_0123456789abcdefghij03",
                        "filename": "dataset.csv",
                        "mimeType": "text/csv",
                        "sizeBytes": 512,
                        "contentUrl": "/files/ast_0123456789abcdefghij03/content"
                      }
                    },
                    {
                      "type": "image",
                      "attrs": {
                        "assetId": "ast_0123456789abcdefghij02",
                        "alt": "Bagging 架构图",
                        "src": "/files/ast_0123456789abcdefghij02/content"
                      }
                    },
                    {"type": "horizontalRule"}
                  ]
                }
              }
            }
        """.trimIndent()

        val detail = GeniusTaParser.publishedCourseDoc(
            json = docJson,
            courseId = "crs_demo_ml",
            courseTitle = "大数据导论",
            originString = "https://geniusta.hitsz.edu.cn:10086",
        )
        assertEquals("集成学习讲义", detail.title)
        assertEquals(3, detail.revisionNumber)
        assertEquals("https://geniusta.hitsz.edu.cn:10086/courses/crs_demo_ml/docs/doc_slides_02", detail.webUrl)
        // assets + deduplicated inline fileAttachment
        assertEquals(listOf("lecture2.pdf", "dataset.csv"), detail.attachments.map { it.name })
        assertEquals(
            "/api/v1/files/ast_0123456789abcdefghij01/content?download=1",
            detail.attachments[0].downloadUrl,
        )
        assertEquals(listOf("bagging-diagram.png"), detail.images.map { it.name })
        assertEquals(
            "/api/v1/files/ast_0123456789abcdefghij02/content?download=1",
            detail.images.single().downloadUrl,
        )
        assertTrue(detail.blocks.any { it is CourseDocBlock.Heading && it.text == "学习目标" })
        assertTrue(detail.blocks.any { it is CourseDocBlock.Paragraph && it.links.single().href == "https://scikit-learn.org/" && "\$E=mc^2\$" in it.text })
        assertTrue(detail.blocks.any { it is CourseDocBlock.BulletList && it.items == listOf("Bagging") })
        assertTrue(detail.blocks.any { it is CourseDocBlock.OrderedList && it.start == 2 })
        assertTrue(detail.blocks.any { it is CourseDocBlock.TaskList && it.items.single().checked })
        assertTrue(detail.blocks.any { it is CourseDocBlock.CodeBlock && it.language == "python" })
        assertTrue(detail.blocks.any { it is CourseDocBlock.Blockquote })
        assertTrue(detail.blocks.any { it is CourseDocBlock.Callout && it.kind == "warning" && it.title == "提交提示" })
        assertTrue(detail.blocks.any { it is CourseDocBlock.Formula })
        assertTrue(detail.blocks.any { it is CourseDocBlock.Table && it.headers == listOf("方法") && it.rows == listOf(listOf("GBDT")) })
        assertTrue(detail.blocks.any { it is CourseDocBlock.ImageNote && it.attachment?.name == "bagging-diagram.png" })
        assertTrue(detail.blocks.contains(CourseDocBlock.HorizontalRule))

        val searchJson = """
            {
              "data": {
                "total_documents": 1,
                "total_matches": 2,
                "items": [
                  {
                    "doc_id": "doc_slides_02",
                    "title": "集成学习讲义",
                    "version": 3,
                    "path": ["第 1 周导学"],
                    "snippets": [{"text": "...Bagging 与 Random Forest...", "match_index": 0}]
                  }
                ],
                "next_offset": null
              }
            }
        """.trimIndent()
        val hits = GeniusTaParser.courseDocSearch(searchJson)
        assertEquals(1, hits.size)
        assertEquals("doc_slides_02", hits.single().docId)
        assertEquals(listOf("第 1 周导学"), hits.single().path)
    }

    @Test
    fun courseDocsClientFetchesNavigationDocSearchDownloadsAndHandles404Or401() {
        val assetBytes = "COURSE-DOC-PDF-DATA".toByteArray(StandardCharsets.UTF_8)
        val observedQuery = AtomicReference<String>("")

        val server = startMockServer { s ->
            s.createContext("/api/v1/courses/crs_1/docs/reader-navigation") { ex ->
                respondJson(
                    ex,
                    200,
                    """{"data":{"navigation_version":2,"items":[{"id":"n-1","kind":"doc","doc_id":"doc_1","title":"课程简介","children":[]}]}}""",
                )
            }
            s.createContext("/api/v1/courses/crs_empty/docs/reader-navigation") { ex ->
                respondJson(ex, 404, """{"error":{"message":"not found"}}""")
            }
            s.createContext("/api/v1/courses/crs_unauth/docs/reader-navigation") { ex ->
                respondJson(ex, 401, """{"error":{"message":"unauthorized"}}""")
            }
            s.createContext("/api/v1/courses/crs_1/docs/published/doc_1") { ex ->
                respondJson(
                    ex,
                    200,
                    """
                    {
                      "data": {
                        "id": "doc_1",
                        "title": "课程简介",
                        "revision_number": 1,
                        "assets": [
                          {
                            "asset_id": "ast_0123456789abcdefghij09",
                            "role": "attachment",
                            "position": 0,
                            "filename": "syllabus.pdf",
                            "mime_type": "application/pdf",
                            "size_bytes": 19,
                            "content_url": "/files/ast_0123456789abcdefghij09/content"
                          }
                        ],
                        "content_json": {
                          "type": "doc",
                          "content": [
                            {"type": "paragraph", "content": [{"type": "text", "text": "欢迎学习本课程。"}]}
                          ]
                        }
                      }
                    }
                    """.trimIndent(),
                )
            }
            s.createContext("/api/v1/courses/crs_1/docs/search") { ex ->
                observedQuery.set(ex.requestURI.rawQuery.orEmpty())
                respondJson(
                    ex,
                    200,
                    """{"data":{"total_documents":1,"total_matches":1,"items":[{"doc_id":"doc_1","title":"课程简介","path":[],"snippets":[{"text":"欢迎学习本课程","match_index":0}]}],"next_offset":null}}""",
                )
            }
            s.createContext("/api/v1/files/ast_0123456789abcdefghij09/content") { ex ->
                assertEquals("download=1", ex.requestURI.rawQuery)
                ex.sendResponseHeaders(200, assetBytes.size.toLong())
                ex.responseBody.use { it.write(assetBytes) }
            }
        }

        try {
            val client = GeniusTaClient(
                baseOrigin = serverOrigin(server),
                requireSecureCookie = false,
            )
            val now = 1_700_000_000_000L
            val session = GeniusTaSession("sess-docs-1", "test-docs-cookie", now + 600_000L) // pii-ok: synthetic fixture

            val nav = client.fetchCourseDocNavigation(session, "crs_1", nowMillis = now)
            assertEquals("doc_1", nav.firstDocId())

            val emptyNav = client.fetchCourseDocNavigation(session, "crs_empty", nowMillis = now)
            assertTrue(emptyNav.items.isEmpty())

            val unauth = assertThrows(HomeworkException::class.java) {
                client.fetchCourseDocNavigation(session, "crs_unauth", nowMillis = now)
            }
            assertEquals(HomeworkErrorCode.AUTH_EXPIRED, unauth.code)

            val doc = client.fetchPublishedCourseDoc(session, "crs_1", "大数据导论", "doc_1", nowMillis = now)
            assertEquals("欢迎学习本课程。", doc.plainText)
            val asset = doc.attachments.single()

            val hits = client.searchCourseDocs(session, "crs_1", "集成学习", nowMillis = now)
            assertEquals("doc_1", hits.single().docId)
            assertTrue(observedQuery.get().contains("scope=published"))
            assertTrue(observedQuery.get().contains("q=%E9%9B%86%E6%88%90%E5%AD%A6%E4%B9%A0"))

            val outDir = temp.newFolder("gta-doc-assets")
            val downloaded = client.downloadAttachment(session, asset, outDir, nowMillis = now)
            assertArrayEquals(assetBytes, downloaded.readBytes())
        } finally {
            server.stop(0)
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
