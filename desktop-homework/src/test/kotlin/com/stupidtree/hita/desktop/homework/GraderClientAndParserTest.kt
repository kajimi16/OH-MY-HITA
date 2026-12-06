package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.homework.grader.GraderAccount
import com.stupidtree.hita.desktop.homework.grader.GraderClient
import com.stupidtree.hita.desktop.homework.grader.GraderCourse
import com.stupidtree.hita.desktop.homework.grader.GraderParser
import com.stupidtree.hita.desktop.homework.grader.GraderSessionPolicy
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.stupidtree.hita.desktop.homework.net.HomeworkHttpClient
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class GraderClientAndParserTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun sessionCookieStrictlyExtractsSingleSessionIdOnly() {
        assertEquals(
            "sessionid=test-session-abc123",
            GraderSessionPolicy.sessionCookie("csrftoken=xyz; sessionid=test-session-abc123; theme=dark"),
        )
        assertEquals(
            "sessionid=test-session-abc123",
            GraderSessionPolicy.sessionCookie("test-session-abc123"),
        )
        assertEquals(
            "sessionid=oxWUSo73yvlGxElQ/DRbtv==", // pii-ok: synthetic fixture
            GraderSessionPolicy.sessionCookie("oxWUSo73yvlGxElQ/DRbtv=="), // pii-ok: synthetic fixture
        )
        assertEquals(
            "sessionid=abc123==",
            GraderSessionPolicy.sessionCookie("Cookie: sessionid=abc123=="),
        )
        assertEquals(
            "sessionid=abc123",
            GraderSessionPolicy.sessionCookie("Set-Cookie: sessionid=abc123; HttpOnly; Path=/"),
        )
        assertEquals(
            "sessionid=abc123",
            GraderSessionPolicy.sessionCookie("sessionid=\"abc123\""),
        )
        assertNull(GraderSessionPolicy.sessionCookie("csrftoken=xyz"))
        assertNull(GraderSessionPolicy.sessionCookie("sessionid=a; sessionid=b"))
        assertNull(GraderSessionPolicy.sessionCookie("sessionid=bad value"))
        assertNull(GraderSessionPolicy.sessionCookie("sessionid=bad\"quote"))
        assertNull(GraderSessionPolicy.sessionCookie("sessionid=\"\""))
        assertNull(GraderSessionPolicy.sessionCookie("sessionid=ok\r\nX-Injected: 1"))
        assertNull(GraderSessionPolicy.sessionCookie(""))
    }

    @Test
    fun parserHandlesNumericSubmissionAndReceiptStatus() {
        val records = GraderParser.submissions(
            """
            [
              {"id": 11, "assignment": 101, "status": 0, "created_at": "2026-12-06T10:00:00+08:00"},
              {"id": 12, "assignment": 102, "status": 1, "submitted_at": "2026-12-06T10:05:00"},
              {"id": 13, "assignment": 103, "status": "graded"},
              {"id": 14, "assignment": 104, "status": null}
            ]
            """.trimIndent(),
        )
        assertEquals(4, records.size)
        assertEquals("未批改", records[0].status)
        assertEquals("已批改", records[1].status)
        assertTrue((records[1].submittedAtMillis ?: 0L) > 0L)
        assertEquals("graded", records[2].status)
        assertNull(records[3].status)

        val receipt0 = GraderParser.submissionReceipt(
            json = """{"id": 55, "status": 0, "created_at": "2026-12-06T11:00:00+08:00"}""",
            assignmentId = "101",
            fileName = "report.pdf",
            fileSizeBytes = 1024L,
        )
        assertEquals("未批改", receipt0.status)

        val receipt1 = GraderParser.submissionReceipt(
            json = """{"id": 56, "status": 1}""",
            assignmentId = "102",
            fileName = "report2.pdf",
            fileSizeBytes = 2048L,
        )
        assertEquals("已批改", receipt1.status)
    }

    @Test
    fun parserHandlesAccountCoursesAssignmentsAttachmentsAndSubmissions() {
        assertEquals(
            GraderAccount("12", "Alice Demo", "alice"),
            GraderParser.account("""{"id":12,"username":"alice","real_name":"Alice Demo"}"""),
        )
        assertEquals(
            GraderAccount("13", "bob", "bob"),
            GraderParser.account("""{"id":13,"username":"bob","real_name":"  "}"""),
        )
        assertThrows(HomeworkException::class.java) {
            GraderParser.courses("""[{"id":7,"title":"OS"},{"id":7,"title":"Dup"}]""")
        }

        val course = GraderCourse("7", "操作系统")
        val payload = """
            [
              {
                "id": 101,
                "title": "Lab 1 进程调度",
                "course": 7,
                "published": true,
                "due_time": "2026-05-01T23:59:00+08:00",
                "description": "完成调度器实验并提交 PDF 报告",
                "attachments": [
                  {"id": 501, "name": "lab1-spec.pdf", "download_url": "/api/files/501/download", "size": 2048}
                ]
              }
            ]
        """.trimIndent()
        val parsed = GraderParser.assignments(payload, course).single()
        assertEquals("101", parsed.id)
        assertEquals("Lab 1 进程调度", parsed.title)
        assertEquals(
            OffsetDateTime.parse("2026-05-01T23:59:00+08:00").toInstant().toEpochMilli(),
            parsed.dueAtMillis,
        )
        assertEquals(1, parsed.attachments.size)
        assertEquals("lab1-spec.pdf", parsed.attachments.single().name)
        assertEquals(2048L, parsed.attachments.single().sizeBytes)

        assertEquals(setOf("101", "102"), GraderParser.submittedAssignmentIds("""[{"assignment":101},{"assignment":102}]"""))
    }

    @Test
    fun fetchSnapshotUsesStrictCookieAndParsesSubmissionStatus() {
        val observedCookies = mutableListOf<String>()
        val server = startMockServer { s ->
            s.createContext("/api/auth/current_user/") { ex ->
                observedCookies += ex.requestHeaders.getFirst("Cookie").orEmpty()
                respondJson(ex, 200, """{"id":42,"username":"demo_stu","real_name":"测试同学"}""")
            }
            s.createContext("/api/courses/") { ex ->
                observedCookies += ex.requestHeaders.getFirst("Cookie").orEmpty()
                respondJson(ex, 200, """[{"id":10,"title":"计算机网络"}]""")
            }
            s.createContext("/api/assignments/") { ex ->
                observedCookies += ex.requestHeaders.getFirst("Cookie").orEmpty()
                respondJson(
                    ex,
                    200,
                    """
                    [
                      {
                        "id": 201,
                        "title": "实验一 Socket 编程",
                        "course": 10,
                        "published": true,
                        "due_time": "2026-06-10T23:59:00+08:00",
                        "attachments": [{"id": 1, "name": "guide.pdf", "download_url": "/api/files/1"}]
                      },
                      {
                        "id": 202,
                        "title": "实验二 路由协议",
                        "course": 10,
                        "published": true,
                        "due_time": "2026-06-20T23:59:00+08:00"
                      }
                    ]
                    """.trimIndent(),
                )
            }
            s.createContext("/api/submissions/") { ex ->
                observedCookies += ex.requestHeaders.getFirst("Cookie").orEmpty()
                respondJson(
                    ex,
                    200,
                    """[{"id":9001,"assignment":201,"created_at":"2026-06-09T12:00:00+08:00","status":"graded"}]""",
                )
            }
        }
        try {
            val client = GraderClient(baseOrigin = serverOrigin(server))
            val now = OffsetDateTime.parse("2026-06-05T10:00:00+08:00").toInstant().toEpochMilli()
            val snapshot = client.fetchSnapshot(
                cookieHeader = "other=leak; sessionid=test-grader-token-1; extra=drop",
                nowMillis = now,
            )

            assertEquals("测试同学", snapshot.account.name)
            assertEquals(2, snapshot.items.size)
            val first = snapshot.items.first { it.id == "201" }
            val second = snapshot.items.first { it.id == "202" }
            assertTrue(first.submitted)
            assertEquals(HomeworkSubmissionStatus.SUBMITTED, first.submissionStatus)
            assertEquals("9001", first.submissionId)
            assertFalse(second.submitted)
            assertEquals(HomeworkSubmissionStatus.NOT_SUBMITTED, second.submissionStatus)
            assertTrue(observedCookies.isNotEmpty())
            assertTrue(observedCookies.all { it == "sessionid=test-grader-token-1" })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchSnapshotDistinguishesLateSubmittedVsOverdueUnsubmitted() {
        val server = startMockServer { s ->
            s.createContext("/api/auth/current_user/") { ex ->
                respondJson(ex, 200, """{"id":42,"username":"demo_stu","real_name":"测试同学"}""")
            }
            s.createContext("/api/courses/") { ex ->
                respondJson(ex, 200, """[{"id":10,"title":"计算机网络"}]""")
            }
            s.createContext("/api/assignments/") { ex ->
                respondJson(
                    ex,
                    200,
                    """
                    [
                      {"id":301,"title":"按时已交","course":10,"published":true,"due_time":"2026-06-04T23:59:00+08:00"},
                      {"id":302,"title":"逾期已交","course":10,"published":true,"due_time":"2026-06-03T23:59:00+08:00"},
                      {"id":303,"title":"逾期未交","course":10,"published":true,"due_time":"2026-06-02T23:59:00+08:00"}
                    ]
                    """.trimIndent(),
                )
            }
            s.createContext("/api/submissions/") { ex ->
                respondJson(
                    ex,
                    200,
                    """
                    [
                      {"id":9101,"assignment":301,"created_at":"2026-06-04T12:00:00+08:00","status":1},
                      {"id":9102,"assignment":302,"created_at":"2026-06-04T08:00:00+08:00","status":0}
                    ]
                    """.trimIndent(),
                )
            }
        }
        try {
            val client = GraderClient(baseOrigin = serverOrigin(server))
            val now = OffsetDateTime.parse("2026-06-05T10:00:00+08:00").toInstant().toEpochMilli()
            val snapshot = client.fetchSnapshot(cookieHeader = "sessionid=test-grader-late-check", nowMillis = now)

            val onTime = snapshot.items.first { it.id == "301" }
            assertEquals(HomeworkSubmissionStatus.SUBMITTED, onTime.submissionStatus)
            assertFalse(onTime.isLateSubmitted())
            assertFalse(onTime.isOverdueUnsubmitted(now))
            assertEquals("按时已提交", onTime.displayStatusLabel(now))

            val lateSubmitted = snapshot.items.first { it.id == "302" }
            assertTrue(lateSubmitted.submitted)
            assertEquals(HomeworkSubmissionStatus.LATE_SUBMITTED, lateSubmitted.submissionStatus)
            assertEquals("逾期已提交", lateSubmitted.submissionStatus.label)
            assertTrue(lateSubmitted.isLateSubmitted())
            assertFalse(lateSubmitted.isOverdueUnsubmitted(now))
            assertEquals("逾期已提交", lateSubmitted.displayStatusLabel(now))

            val overdueUnsubmitted = snapshot.items.first { it.id == "303" }
            assertFalse(overdueUnsubmitted.submitted)
            assertEquals(HomeworkSubmissionStatus.OVERDUE, overdueUnsubmitted.submissionStatus)
            assertEquals("逾期未提交", overdueUnsubmitted.submissionStatus.label)
            assertFalse(overdueUnsubmitted.isLateSubmitted())
            assertTrue(overdueUnsubmitted.isOverdueUnsubmitted(now))
            assertEquals("逾期未提交", overdueUnsubmitted.displayStatusLabel(now))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun redirectsAndOversizeJsonAreRejected() {
        val server = startMockServer { s ->
            s.createContext("/api/auth/current_user/") { ex ->
                ex.responseHeaders.add("Location", "https://example.invalid/login")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
        }
        try {
            val client = GraderClient(baseOrigin = serverOrigin(server))
            val ex = assertThrows(HomeworkException::class.java) {
                client.verifySession("sessionid=test-redirect-session")
            }
            assertEquals(HomeworkErrorCode.AUTH_EXPIRED, ex.code)
        } finally {
            server.stop(0)
        }

        val bigServer = startMockServer { s ->
            s.createContext("/api/auth/current_user/") { ex ->
                respondJson(ex, 200, """{"id":1,"username":"${"a".repeat(4096)}"}""")
            }
        }
        try {
            val tightHttp = HomeworkHttpClient(maxJsonBytes = 256L)
            val client = GraderClient(baseOrigin = serverOrigin(bigServer), http = tightHttp)
            val ex = assertThrows(HomeworkException::class.java) {
                client.verifySession("sessionid=test-big-session")
            }
            assertEquals(HomeworkErrorCode.INVALID_RESPONSE, ex.code)
        } finally {
            bigServer.stop(0)
        }
    }

    @Test
    fun attachmentDownloadSucceedsAndBlocksTraversalForeignOriginAndOversize() {
        val fileBytes = "HITSZ-OS-LAB-SPEC-CONTENT-1234567890".toByteArray(StandardCharsets.UTF_8)
        val serverHits = AtomicInteger(0)
        val server = startMockServer { s ->
            s.createContext("/api/files/ok") { ex ->
                serverHits.incrementAndGet()
                ex.responseHeaders.add("Content-Type", "application/pdf")
                ex.sendResponseHeaders(200, fileBytes.size.toLong())
                ex.responseBody.use { it.write(fileBytes) }
            }
            s.createContext("/api/files/huge") { ex ->
                val big = ByteArray(2048) { 0x41 }
                ex.sendResponseHeaders(200, big.size.toLong())
                ex.responseBody.use { it.write(big) }
            }
        }
        try {
            val client = GraderClient(baseOrigin = serverOrigin(server))
            val downloadDir = temp.newFolder("downloads")
            val progressCalls = AtomicInteger(0)

            val saved = client.downloadAttachment(
                cookieHeader = "sessionid=test-dl-session",
                attachment = HomeworkAttachment("1", "lab1-spec.pdf", "/api/files/ok"),
                targetDir = downloadDir,
            ) { _, _ -> progressCalls.incrementAndGet() }

            assertEquals(File(downloadDir.canonicalFile, "lab1-spec.pdf"), saved.canonicalFile)
            assertArrayEquals(fileBytes, saved.readBytes())
            assertTrue(progressCalls.get() >= 1)

            // 路径穿越文件名在发请求前即拦截
            val hitsBeforeTraversal = serverHits.get()
            listOf("../escape.pdf", "sub/escape.pdf", "..\\escape.pdf", "C:evil.pdf", "").forEach { badName ->
                val ex = assertThrows(HomeworkException::class.java) {
                    client.downloadAttachment(
                        cookieHeader = "sessionid=test-dl-session",
                        attachment = HomeworkAttachment("bad", badName, "/api/files/ok"),
                        targetDir = downloadDir,
                    )
                }
                assertEquals(HomeworkErrorCode.PATH_SECURITY_ERROR, ex.code)
            }
            assertEquals(hitsBeforeTraversal, serverHits.get())

            // 跨源 URL 拦截（禁止把 sessionid 发往外部域名）
            val foreignEx = assertThrows(HomeworkException::class.java) {
                client.downloadAttachment(
                    cookieHeader = "sessionid=test-dl-session",
                    attachment = HomeworkAttachment("ext", "spec.pdf", "https://evil.example.invalid/spec.pdf"),
                    targetDir = downloadDir,
                )
            }
            assertEquals(HomeworkErrorCode.PATH_SECURITY_ERROR, foreignEx.code)

            // 超大响应体拦截且不残留 .part 或目标文件
            val oversizeEx = assertThrows(HomeworkException::class.java) {
                client.downloadAttachment(
                    cookieHeader = "sessionid=test-dl-session",
                    attachment = HomeworkAttachment("huge", "huge.bin", "/api/files/huge"),
                    targetDir = downloadDir,
                    maxBytes = 512L,
                )
            }
            assertEquals(HomeworkErrorCode.FILE_TOO_LARGE, oversizeEx.code)
            assertFalse(File(downloadDir, "huge.bin").exists())
            assertTrue(downloadDir.listFiles().orEmpty().none { it.name.endsWith(".part") })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun submitReportUploadsMultipartAndMapsErrorCodes() {
        val receivedBody = AtomicReference<String>("")
        val receivedContentType = AtomicReference<String>("")
        val nextStatus = AtomicInteger(201)
        val nextResponse = AtomicReference(
            """{"id":7788,"created_at":"2026-06-08T18:30:00+08:00","status":"submitted","message":"已接收实验报告"}""",
        )

        val server = startMockServer { s ->
            s.createContext("/api/assignments/202/submissions/") { ex ->
                receivedContentType.set(ex.requestHeaders.getFirst("Content-Type").orEmpty())
                receivedBody.set(ex.requestBody.readBytes().toString(StandardCharsets.UTF_8))
                respondJson(ex, nextStatus.get(), nextResponse.get())
            }
        }
        try {
            val client = GraderClient(baseOrigin = serverOrigin(server))
            val reportFile = temp.newFile("lab2_report.pdf").apply {
                writeText("PDF-MOCK-REPORT-PAYLOAD", StandardCharsets.UTF_8)
            }

            // 1. 正常提交返回清晰回执
            val receipt = client.submitReport(
                cookieHeader = "sessionid=test-upload-session",
                assignmentId = "202",
                file = reportFile,
                note = "最终提交版本",
            )
            assertEquals("7788", receipt.submissionId)
            assertEquals("submitted", receipt.status)
            assertEquals("lab2_report.pdf", receipt.fileName)
            assertEquals(reportFile.length(), receipt.fileSizeBytes)
            assertTrue(receivedContentType.get().startsWith("multipart/form-data; boundary="))
            assertTrue(receivedBody.get().contains("""filename="lab2_report.pdf""""))
            assertTrue(receivedBody.get().contains("PDF-MOCK-REPORT-PAYLOAD"))
            assertTrue(receivedBody.get().contains("最终提交版本"))

            // 2. 401 / 403 / 413 / 422 逾期 / 500 错误码映射
            val errorCases = listOf(
                Triple(401, """{"detail":"Authentication credentials were not provided."}""", HomeworkErrorCode.AUTH_EXPIRED),
                Triple(403, """{"detail":"Permission denied"}""", HomeworkErrorCode.PERMISSION_DENIED),
                Triple(413, """{"detail":"File too large"}""", HomeworkErrorCode.FILE_TOO_LARGE),
                Triple(422, """{"detail":"Assignment deadline has passed (overdue)"}""", HomeworkErrorCode.OVERDUE_OR_CLOSED),
                Triple(422, """{"detail":"Unsupported file format"}""", HomeworkErrorCode.VALIDATION_ERROR),
                Triple(500, """{"detail":"Internal error"}""", HomeworkErrorCode.NETWORK_ERROR),
            )
            for ((code, body, expectedError) in errorCases) {
                nextStatus.set(code)
                nextResponse.set(body)
                val ex = assertThrows(HomeworkException::class.java) {
                    client.submitReport("sessionid=test-upload-session", "202", reportFile)
                }
                assertEquals("HTTP $code should map to $expectedError", expectedError, ex.code)
            }

            // 3. 本地空文件前置校验
            val emptyFile = temp.newFile("empty.pdf")
            val emptyEx = assertThrows(HomeworkException::class.java) {
                client.submitReport("sessionid=test-upload-session", "202", emptyFile)
            }
            assertEquals(HomeworkErrorCode.VALIDATION_ERROR, emptyEx.code)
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

    private fun respondJson(exchange: com.sun.net.httpserver.HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}
