package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaClient
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaCookiePolicy
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaCourse
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaParser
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
