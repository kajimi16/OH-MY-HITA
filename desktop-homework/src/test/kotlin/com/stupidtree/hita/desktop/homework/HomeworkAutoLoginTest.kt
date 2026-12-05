package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.homework.grader.GraderClient
import com.stupidtree.hita.desktop.homework.store.HomeworkCredentialStore
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class HomeworkAutoLoginTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun graderAutoLoginCapturesSessionIdAndSyncsAssignments() {
        val expectedSid = "fixture-grader-sid-9001" // pii-ok: synthetic fixture
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/auth/current_user/") { ex ->
            assertEquals("sessionid=$expectedSid", ex.requestHeaders.getFirst("Cookie"))
            val body = """{"id":7,"username":"stu_demo","real_name":"测试同学"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/courses/") { ex ->
            val body = """[{"id":11,"title":"软件工程"}]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/assignments/") { ex ->
            val body = """[{"id":101,"title":"Lab 1","course":11,"published":true,"due_time":"2026-12-20T23:59:00+08:00"}]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/submissions/") { ex ->
            val body = """[]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            var capturedRequest: DesktopWebLoginRequest? = null
            val fakeWebLogin = object : DesktopWebLoginService {
                override val available: Boolean = true
                override val browserName: String = "Microsoft Edge"
                override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                    capturedRequest = request
                    return DesktopWebLoginResult.Completed(
                        cookies = mapOf("sessionid" to expectedSid),
                        finalUrl = "https://grader.hitsz.edu.cn/",
                    )
                }
            }
            val controller = HomeworkController(
                credentialStore = HomeworkCredentialStore(temp.newFolder("hw-files")),
                graderClient = GraderClient(baseOrigin = "http://127.0.0.1:${server.address.port}"),
                webLogin = fakeWebLogin,
            )
            assertTrue(controller.webLoginAvailable)

            val done = CountDownLatch(1)
            var result: Result<Unit>? = null
            controller.openGraderAutoLoginAsync {
                result = it
                done.countDown()
            }
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertTrue(result?.isSuccess == true)
            assertEquals(setOf("grader.hitsz.edu.cn"), capturedRequest?.targetHosts)
            assertEquals(setOf("sessionid"), capturedRequest?.requiredCookieNames)

            val ui = controller.currentState()
            assertTrue(ui.graderConnected)
            assertEquals("测试同学", ui.graderAccountName)
            assertEquals(1, ui.items.size)
            assertFalse(ui.graderSyncing)
            controller.shutdown()
        } finally {
            server.stop(0)
        }
    }
}
