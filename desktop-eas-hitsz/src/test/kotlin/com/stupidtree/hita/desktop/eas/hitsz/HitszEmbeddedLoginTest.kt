package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HitszEmbeddedLoginTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test fun acceptsOnlyTheCorrectModeSessionFromTheHelper() {
        val direct = """{"JSESSIONID":"fixture-only","route":"fixture-only"}""" // pii-ok: synthetic fixture
        val proxy = """{"SESSION":"fixture-only"}""" // pii-ok: synthetic fixture
        val parsed = EmbeddedLoginDecoder.decode(HitszEasEndpointMode.DIRECT, direct.toByteArray())
        assertTrue(parsed is EmbeddedLoginResult.Completed)
        assertEquals(setOf("JSESSIONID", "route"), (parsed as EmbeddedLoginResult.Completed).cookies.keys)
        assertSame(EmbeddedLoginResult.Failed, EmbeddedLoginDecoder.decode(HitszEasEndpointMode.PROXY, direct.toByteArray()))
        assertTrue(EmbeddedLoginDecoder.decode(HitszEasEndpointMode.PROXY, proxy.toByteArray()) is EmbeddedLoginResult.Completed)
    }

    @Test fun rejectsCentrallyScopedOrMalformedResponses() {
        val mode = HitszEasEndpointMode.PROXY
        for (value in listOf(
            """{"SESSION":"fixture-only","CASTGC":"fixture-only"}""", // pii-ok: both values are synthetic
            """{"SESSION":true}""",
            """{"SESSION":"line\nfeed"}""", // pii-ok: synthetic invalid input
            """{"route":"fixture-only"}""",
            "[]",
            "x".repeat(16_385),
        )) {
            assertSame(EmbeddedLoginResult.Failed, EmbeddedLoginDecoder.decode(mode, value.toByteArray()))
        }
    }

    @Test fun lifetimeOfClosedHelperDoesNotLaunchAProcess() {
        val helper = NativeHitszEmbeddedLogin()
        helper.close()
        assertFalse(helper.available)
        assertSame(EmbeddedLoginResult.Unavailable, helper.open(HitszEasEndpointMode.DIRECT))
    }

    @Test fun hostWebLoginAdapterBuildsExpectedRequestAndFiltersCookies() {
        var capturedRequest: DesktopWebLoginRequest? = null
        val fakeService = object : DesktopWebLoginService {
            override val available: Boolean = true
            override val browserName: String = "Microsoft Edge"
            override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                capturedRequest = request
                return DesktopWebLoginResult.Completed(
                    cookies = mapOf(
                        "JSESSIONID" to "fixture-sid-1", // pii-ok: synthetic fixture
                        "route" to "fixture-route-1", // pii-ok: synthetic fixture
                        "CASTGC" to "fixture-drop-me", // pii-ok: synthetic fixture
                    ),
                    finalUrl = "https://jw.hitsz.edu.cn/authentication/main",
                )
            }
        }
        val adapter = HostWebLoginHitszEmbeddedLogin(fakeService)
        assertTrue(adapter.available)
        assertEquals("Microsoft Edge", adapter.browserName)
        val result = adapter.open(HitszEasEndpointMode.DIRECT)
        assertTrue(result is EmbeddedLoginResult.Completed)
        val cookies = (result as EmbeddedLoginResult.Completed).cookies
        assertEquals(mapOf("JSESSIONID" to "fixture-sid-1", "route" to "fixture-route-1"), cookies) // pii-ok: synthetic fixture
        assertEquals(setOf(HitszEasPolicy.DIRECT_HOST), capturedRequest?.targetHosts)
        assertTrue(capturedRequest?.allowHttpTargetLanding == true)
        assertTrue(capturedRequest?.requiredCookieAnyOf?.contains(setOf("SESSION")) == true)

        val sessionService = object : DesktopWebLoginService {
            override val available: Boolean = true
            override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult =
                DesktopWebLoginResult.Completed(
                    cookies = mapOf("SESSION" to "fixture-direct-spring-session"), // pii-ok: synthetic fixture
                    finalUrl = "http://jw.hitsz.edu.cn/authentication/main",
                )
        }
        val directSessionResult = HostWebLoginHitszEmbeddedLogin(sessionService).open(HitszEasEndpointMode.DIRECT)
        assertTrue(directSessionResult is EmbeddedLoginResult.Completed)
        assertEquals(
            mapOf("SESSION" to "fixture-direct-spring-session"), // pii-ok: synthetic fixture
            (directSessionResult as EmbeddedLoginResult.Completed).cookies,
        )

        val composite = CompositeHitszEmbeddedLogin(listOf(adapter))
        assertTrue(composite.available)
        assertEquals("Microsoft Edge", composite.browserName)
    }

    @Test fun controllerPublishesAndConsumesSharedSessionAndClearsOnLogout() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(HitszEasClient.PATH_USER_INFO) { ex ->
            val body = """{"xm":"测试同学","xh":"20990001","yxmc":"计算机学院","pylx":"1"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_TERM_LIST) { ex ->
            val body = """[{"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋","SFDQXQ":"1"}]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        val sharedBus = FakeSharedSessionBus()
        val logger = object : DesktopLogger {
            override fun info(message: String) = Unit
            override fun warn(message: String, error: Throwable?) = Unit
            override fun error(message: String, error: Throwable?) = Unit
        }
        val directExecutor = object : AbstractExecutorService() {
            override fun shutdown() = Unit
            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
            override fun isShutdown(): Boolean = false
            override fun isTerminated(): Boolean = false
            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
            override fun execute(command: Runnable) = command.run()
        }
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val session = HitszEasSession(
                baseUrl = baseUrl,
                cookies = mapOf("JSESSIONID" to "fixture-shared-1", "route" to "fixture-route-1"), // pii-ok: synthetic fixture
            )
            val store = HitszSessionStore(temp.newFolder("eas"), extraAllowedHosts = setOf("127.0.0.1")).apply {
                save(session)
            }
            val controller = HitszEasController(
                client = HitszEasClient(extraAllowedHosts = setOf("127.0.0.1")),
                sessionStore = store,
                importerProvider = { null },
                logger = logger,
                executor = directExecutor,
                sharedSessions = sharedBus,
            )
            assertNotNull(sharedBus.get(DesktopSharedSessionScopes.HITSZ_EAS))
            assertTrue(controller.currentState().loggedIn)

            controller.logoutAndClearCredentials()
            assertNull(sharedBus.get(DesktopSharedSessionScopes.HITSZ_EAS))
            assertFalse(controller.currentState().loggedIn)

            // Re-publish from another plugin (Score) and trigger explicit connectFromSharedSession
            sharedBus.publish(
                DesktopSharedSession(
                    scope = DesktopSharedSessionScopes.HITSZ_EAS,
                    baseUrl = baseUrl,
                    cookies = mapOf("JSESSIONID" to "fixture-from-score", "route" to "fixture-route-2"), // pii-ok: synthetic fixture
                    sourcePluginId = "com.stupidtree.hita.desktop.score",
                ),
            )
            assertTrue(controller.currentState().sharedSessionAvailable)
            controller.connectFromSharedSession()
            assertTrue(controller.currentState().loggedIn)
            controller.close()
        } finally {
            server.stop(0)
        }
    }

    @Test fun mobileLdapLoginSyncsTermsTimetableAndPublishesAccessToken() {
        val expectedToken = "fixture-mobile-bearer-token-2026" // pii-ok: synthetic fixture
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(HitszEasClient.PATH_MOBILE_RSA_INIT) { ex ->
            ex.responseHeaders.add("Set-Cookie", "route=fixture-route-mjw; Path=/")
            val body = """{"code":0,"content":"0"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_MOBILE_RASKEY) { ex ->
            val body = """{"CLIENT_RSA_EXPONENT":"","CLIENT_RSA_MODULUS":""}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_MOBILE_LDAP) { ex ->
            val reqText = ex.requestBody.bufferedReader().readText()
            assertTrue(reqText.contains("username=20990001"))
            val body = """
                {
                  "access_token": "$expectedToken",
                  "data": {"yhxm": "移动端测试同学", "bmmc": "计算机学院", "pylx": "1"},
                  "info": {"yhdm": "20990001", "xm": "移动端测试同学"}
                }
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_MOBILE_TERM_LIST) { ex ->
            assertEquals("bearer $expectedToken", ex.requestHeaders.getFirst("Authorization"))
            val body = """{"code":200,"content":[{"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋","SFDQXQ":"1"}]}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_MOBILE_WEEK_TIMETABLE) { ex ->
            assertEquals("bearer $expectedToken", ex.requestHeaders.getFirst("Authorization"))
            val reqText = ex.requestBody.bufferedReader().readText()
            val body = if (reqText.contains(""""zc":"1"""")) {
                """
                {
                  "code": 200,
                  "content": [
                    {
                      "rqList": [{"RQ": "2026-09-07"}],
                      "kcxxList": [{"XQJ": 1, "KSJC": 1, "JSJC": 2, "KCDM": "CS101", "KBXX": "程序设计与算法\n[王老师]\n[T2-101]"}]
                    }
                  ]
                }
                """.trimIndent().toByteArray()
            } else {
                """{"code":200,"content":[]}""".toByteArray()
            }
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = HitszEasClient(extraAllowedHosts = setOf("127.0.0.1"))
            val login = client.loginWithCredentials("20990001", "fixture-pass", mobileBaseUrl = baseUrl) // pii-ok: synthetic fixture
            assertEquals("移动端测试同学", login.value.displayName)
            assertEquals(expectedToken, login.session.accessToken)
            assertFalse(login.session.toString().contains(expectedToken))

            val dir = temp.newFolder("eas-mobile")
            val store = HitszSessionStore(dir, extraAllowedHosts = setOf("127.0.0.1"))
            store.save(login.session)
            val savedRaw = store.sessionFilePath().readText()
            assertFalse(savedRaw.contains("fixture-pass"))
            assertEquals(expectedToken, store.load()?.accessToken)

            val terms = client.fetchTerms(login.session).value
            assertEquals(1, terms.size)
            val timetable = client.fetchTermTimetable(login.session, terms.single()).value
            assertEquals("2026-09-07", timetable.termStartDate.toString())
            assertEquals(1, timetable.courses.size)
            assertEquals("程序设计与算法", timetable.courses.single().name)
            assertEquals(listOf(1), timetable.courses.single().weeks)
        } finally {
            server.stop(0)
        }
    }

    private class FakeSharedSessionBus : DesktopSharedSessionStore {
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

    @Test fun choosesOnlyTheMatchingHelperAndDoesNotOfferMissingArtifacts() {
        assertEquals(EmbeddedLoginPlatform.WINDOWS, EmbeddedLoginPlatform.detect("Windows 11"))
        assertEquals(EmbeddedLoginPlatform.LINUX, EmbeddedLoginPlatform.detect("Linux"))
        assertEquals(EmbeddedLoginPlatform.MAC, EmbeddedLoginPlatform.detect("Mac OS X"))
        assertEquals(null, EmbeddedLoginPlatform.detect("Darwin"))
        NativeHitszEmbeddedLogin(EmbeddedLoginPlatform.WINDOWS, hasHelper = { false }).use {
            assertFalse(it.available)
            assertSame(EmbeddedLoginResult.Unavailable, it.open(HitszEasEndpointMode.DIRECT))
        }
    }

    @Test fun removesTemporaryHelperAfterCancelMissingRuntimeAndTimeout() {
        assumeTrue(EmbeddedLoginPlatform.detect(System.getProperty("os.name")) == EmbeddedLoginPlatform.LINUX)
        for ((command, expected) in listOf(
            "exit 2" to EmbeddedLoginResult.Cancelled,
            "exit 4" to EmbeddedLoginResult.Unavailable,
            "sleep 30" to EmbeddedLoginResult.Failed,
        )) {
            val witness = Files.createTempFile("hita-login-test", ".txt")
            try {
                val script = "#!/bin/sh\nprintf '%s' \"\$0\" > '${witness}'\n${command}\n"
                NativeHitszEmbeddedLogin(
                    EmbeddedLoginPlatform.LINUX,
                    timeoutMillis = 1_000,
                    openHelper = { ByteArrayInputStream(script.toByteArray()) },
                    hasHelper = { it == "/native/hitsz-eas-webkitgtk" },
                ).use {
                    assertTrue(it.available)
                    assertSame(expected, it.open(HitszEasEndpointMode.DIRECT))
                }
                assertFalse(Files.exists(Path.of(Files.readString(witness)).parent))
            } finally {
                Files.deleteIfExists(witness)
            }
        }
    }

    @Test fun refreshLegacyCookie404RevealsCredentialLoginAndSwitchClearsSession() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/UserManager/queryxsxx") { exchange ->
                val body = """{"content":{"xm":"测试学生","xh":"24000001","yxmc":"计算机学院"}}""".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.createContext("/component/queryxnxqlist") { exchange ->
                exchange.sendResponseHeaders(404, 0)
                exchange.responseBody.close()
            }
            server.start()

            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val dir = temp.newFolder("eas-legacy-404")
            val store = HitszSessionStore(dir, extraAllowedHosts = setOf("127.0.0.1"))
            store.save(
                HitszEasSession(
                    baseUrl = baseUrl,
                    cookies = linkedMapOf("SESSION" to "fixture-legacy-sid"), // pii-ok: synthetic fixture
                    verifiedAtMillis = 1_700_000_000_000L,
                    accessToken = null,
                ),
            )
            val directExecutor = object : AbstractExecutorService() {
                override fun shutdown() {}
                override fun shutdownNow(): List<Runnable> = emptyList()
                override fun isShutdown(): Boolean = false
                override fun isTerminated(): Boolean = false
                override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
                override fun execute(command: Runnable) {
                    command.run()
                }
            }
            val logger = object : DesktopLogger {
                override fun info(message: String) {}
                override fun warn(message: String, error: Throwable?) {}
                override fun error(message: String, error: Throwable?) {}
            }
            val controller = HitszEasController(
                client = HitszEasClient(extraAllowedHosts = setOf("127.0.0.1")),
                sessionStore = store,
                importerProvider = { null },
                logger = logger,
                executor = directExecutor,
            )
            try {
                assertTrue(controller.currentState().loggedIn)
                assertFalse(controller.currentState().sessionExpired)
                assertFalse(controller.currentState().usingMobileToken)

                controller.refreshSessionAndTerms()

                assertTrue(controller.currentState().sessionExpired)
                val err = controller.currentState().errorMessage.orEmpty()
                assertTrue("Expected HTTP 404 hint, got: $err", err.contains("HTTP 404"))
                assertTrue("Expected 学号 hint, got: $err", err.contains("学号"))

                controller.switchToCredentialLogin()

                assertFalse(controller.currentState().loggedIn)
                assertFalse(controller.currentState().sessionExpired)
                assertFalse(controller.currentState().usingMobileToken)
                assertNull(store.load())
            } finally {
                controller.close()
            }
        } finally {
            server.stop(0)
        }
    }
}
