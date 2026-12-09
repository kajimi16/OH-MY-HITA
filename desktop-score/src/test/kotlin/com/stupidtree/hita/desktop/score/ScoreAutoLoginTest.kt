package com.stupidtree.hita.desktop.score

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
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
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ScoreAutoLoginTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val noopLogger = object : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }

    private fun directExecutor() = object : AbstractExecutorService() {
        override fun shutdown() = Unit
        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
        override fun isShutdown(): Boolean = false
        override fun isTerminated(): Boolean = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) = command.run()
    }

    @Test
    fun scoreControllerConsumesSharedEasSessionAndSyncsScoresAutomatically() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(ScoreEasClient.PATH_USER_INFO) { ex ->
            val body = """{"xm":"测试学生","xh":"20990011","yxmc":"计算机学院","pylx":"1"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_TERM_LIST) { ex ->
            val body = """[{"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋","SFDQXQ":"1"}]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/app/cjgl/xscjList") { ex ->
            val body = """
                {
                  "code": 200,
                  "content": [
                    {"kcdm":"CS3001","kcmc":"操作系统","xf":"4","zf":"92","kcxz":"必修","kclb":"专业课","khfs":"考试"}
                  ]
                }
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        val sharedBus = InMemorySharedBus()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val storage = ScoreStorage(temp.newFolder("score-auto"), extraAllowedHosts = setOf("127.0.0.1"))
            val controller = ScoreController(
                client = ScoreEasClient(extraAllowedHosts = setOf("127.0.0.1")),
                storage = storage,
                logger = noopLogger,
                executor = directExecutor(),
                sharedSessions = sharedBus,
            )

            assertFalse(controller.currentState().loggedIn)

            sharedBus.publish(
                DesktopSharedSession(
                    scope = DesktopSharedSessionScopes.HITSZ_EAS,
                    baseUrl = baseUrl,
                    cookies = mapOf("JSESSIONID" to "fixture-from-eas", "route" to "fixture-r1"), // pii-ok: synthetic fixture
                    sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
                ),
            )

            val state = controller.currentState()
            assertTrue(state.loggedIn)
            assertEquals(1, state.visibleCourses.size)
            assertEquals("操作系统", state.visibleCourses.single().course.courseName)

            controller.logoutAndClearCredentials()
            assertNull(sharedBus.get(DesktopSharedSessionScopes.HITSZ_EAS))
            assertFalse(controller.currentState().loggedIn)
            controller.close()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun scoreAutoLoginHandlesCancelAndUnavailableGracefully() {
        var nextResult: DesktopWebLoginResult = DesktopWebLoginResult.Cancelled
        val fakeLogin = object : DesktopWebLoginService {
            override val available: Boolean = true
            override val browserName: String = "Microsoft Edge"
            override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                assertEquals(setOf(HitszEasPolicy.DIRECT_HOST), request.targetHosts)
                assertTrue(request.allowHttpTargetLanding)
                assertTrue(request.requiredCookieAnyOf.contains(setOf("SESSION")))
                return nextResult
            }
        }
        val controller = ScoreController(
            client = ScoreEasClient(),
            storage = ScoreStorage(temp.newFolder("score-cancel")),
            logger = noopLogger,
            executor = directExecutor(),
            webLogin = fakeLogin,
        )
        assertTrue(controller.webLoginAvailable)
        assertEquals("Microsoft Edge", controller.webLoginBrowserName)

        controller.openAutoLogin()
        assertFalse(controller.currentState().loggedIn)
        assertNotNull(controller.currentState().infoMessage)

        nextResult = DesktopWebLoginResult.Failed("窗口已超时")
        controller.openAutoLogin()
        assertEquals("窗口已超时", controller.currentState().errorMessage)
        controller.close()
    }

    @Test
    fun mobileLdapAndSharedAccessTokenSyncScoresWithoutStoringPassword() {
        val expectedToken = "fixture-score-bearer-token-2026" // pii-ok: synthetic fixture
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(ScoreEasClient.PATH_MOBILE_RSA_INIT) { ex ->
            ex.responseHeaders.add("Set-Cookie", "route=fixture-route-score; Path=/")
            val body = """{"code":0,"content":"0"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_MOBILE_RASKEY) { ex ->
            val body = """{"CLIENT_RSA_EXPONENT":"","CLIENT_RSA_MODULUS":""}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_MOBILE_LDAP) { ex ->
            val body = """
                {
                  "access_token": "$expectedToken",
                  "data": {"yhxm": "成绩测试同学", "bmmc": "计算机学院", "pylx": "1"},
                  "info": {"yhdm": "20990022", "xm": "成绩测试同学"}
                }
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_TERM_LIST_APP) { ex ->
            assertEquals("bearer $expectedToken", ex.requestHeaders.getFirst("Authorization"))
            val body = """{"code":200,"content":[{"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋","SFDQXQ":"1"}]}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/app/cjgl/xscjList") { ex ->
            assertEquals("bearer $expectedToken", ex.requestHeaders.getFirst("Authorization"))
            val body = """{"code":200,"content":[{"kcdm":"CS401","kcmc":"编译原理","xf":"3.5","zf":"95","kcxz":"必修","kclb":"专业课","khfs":"考试"}]}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_SCORE_SUMMARY) { ex ->
            val body = """{"code":200,"content":{"xfj":{"XFJ":"91.5","RANK":"3","ZYZRS":"120"}}}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        val sharedBus = InMemorySharedBus()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = ScoreEasClient(extraAllowedHosts = setOf("127.0.0.1"))
            val login = client.loginWithCredentials("20990022", "fixture-pass", mobileBaseUrl = baseUrl) // pii-ok: synthetic fixture
            assertEquals("成绩测试同学", login.value.displayName)
            assertEquals(expectedToken, login.session.accessToken)
            assertFalse(login.session.toString().contains(expectedToken))

            val storage = ScoreStorage(temp.newFolder("score-mobile"), extraAllowedHosts = setOf("127.0.0.1"))
            storage.saveSession(login.session)
            assertFalse(storage.sessionFilePath().readText().contains("fixture-pass"))
            assertEquals(expectedToken, storage.loadSession()?.accessToken)

            val controller = ScoreController(
                client = client,
                storage = ScoreStorage(temp.newFolder("score-shared-bearer"), extraAllowedHosts = setOf("127.0.0.1")),
                logger = noopLogger,
                executor = directExecutor(),
                sharedSessions = sharedBus,
            )
            sharedBus.publish(
                DesktopSharedSession(
                    scope = DesktopSharedSessionScopes.HITSZ_EAS,
                    baseUrl = baseUrl,
                    cookies = emptyMap(),
                    sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
                    accessToken = expectedToken,
                ),
            )
            val st = controller.currentState()
            assertTrue(st.loggedIn)
            assertEquals("编译原理", st.visibleCourses.single().course.courseName)
            assertEquals("91.5", st.officialSummary?.gpa)
            controller.close()
        } finally {
            server.stop(0)
        }
    }

    private class InMemorySharedBus : DesktopSharedSessionStore {
        private var current: DesktopSharedSession? = null
        private val listeners = CopyOnWriteArrayList<(DesktopSharedSession?) -> Unit>()

        override fun get(scope: String): DesktopSharedSession? =
            current?.takeIf { it.scope == scope }

        override fun publish(session: DesktopSharedSession) {
            current = session
            listeners.forEach { it(session) }
        }

        override fun clear(scope: String) {
            if (current?.scope == scope) {
                current = null
                listeners.forEach { it(null) }
            }
        }

        override fun addListener(scope: String, listener: (DesktopSharedSession?) -> Unit): () -> Unit {
            listeners += listener
            return { listeners -= listener }
        }
    }
}
