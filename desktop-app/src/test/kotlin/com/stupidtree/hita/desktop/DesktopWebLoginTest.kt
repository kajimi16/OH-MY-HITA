package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class DesktopWebLoginTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val noopLogger = object : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }

    @Test
    fun policyMatchesOnlyAllowedTargetsAndFiltersCookiesStrictly() {
        val request = DesktopWebLoginRequest(
            title = "深圳教务登录",
            entryUrl = "https://ids.hit.edu.cn/authserver/login?service=https%3A%2F%2Fjw.hitsz.edu.cn%2FcasLogin",
            targetHosts = setOf("jw.hitsz.edu.cn"),
            targetPathPrefixes = setOf("/authentication/main", "/student_index"),
            blockedPathSubstrings = setOf("login", "authserver", "/trust"),
            cookieDomains = setOf("jw.hitsz.edu.cn"),
            requiredCookieNames = setOf("JSESSIONID", "route"),
            allowedCookieNames = setOf("JSESSIONID", "route"),
            requiredCookiePath = "/",
            requireSecureCookies = true,
        )

        assertNull(DesktopWebLoginPolicy.validateRequest(request))
        assertTrue(DesktopWebLoginPolicy.isMatchingTargetUrl("https://jw.hitsz.edu.cn/authentication/main", request))
        assertTrue(DesktopWebLoginPolicy.isMatchingTargetUrl("https://jw.hitsz.edu.cn/student_index/home", request))
        assertFalse(DesktopWebLoginPolicy.isMatchingTargetUrl("https://ids.hit.edu.cn/authserver/login", request))
        assertFalse(DesktopWebLoginPolicy.isMatchingTargetUrl("https://jw.hitsz.edu.cn/casLogin", request))
        assertFalse(DesktopWebLoginPolicy.isMatchingTargetUrl("http://jw.hitsz.edu.cn/authentication/main", request))
        assertFalse(DesktopWebLoginPolicy.isMatchingTargetUrl("https://evil.example.com/authentication/main", request))

        val now = 1_700_000_000L
        val validCookies = listOf(
            CdpCookie("CASTGC", "fixture-castgc-ignore", ".ids.hit.edu.cn", "/", -1.0, true, true), // pii-ok: synthetic fixture
            CdpCookie("JSESSIONID", "fixture-jsid-123", "jw.hitsz.edu.cn", "/", -1.0, true, true), // pii-ok: synthetic fixture
            CdpCookie("route", "fixture-route-456", ".jw.hitsz.edu.cn", "/", (now + 3600).toDouble(), true, false), // pii-ok: synthetic fixture
            CdpCookie("JSESSIONID", "fixture-stale-path", "jw.hitsz.edu.cn", "/sub", -1.0, true, true), // pii-ok: synthetic fixture
        )
        val extracted = DesktopWebLoginPolicy.extractValidCookies(validCookies, request, nowEpochSeconds = now)
        assertEquals(
            mapOf("JSESSIONID" to "fixture-jsid-123", "route" to "fixture-route-456"), // pii-ok: synthetic fixture
            extracted,
        )

        val ambiguous = validCookies + CdpCookie("JSESSIONID", "fixture-conflict", "jw.hitsz.edu.cn", "/", -1.0, true, true) // pii-ok: synthetic fixture
        assertNull(DesktopWebLoginPolicy.extractValidCookies(ambiguous, request, nowEpochSeconds = now))

        val expired = listOf(
            CdpCookie("JSESSIONID", "fixture-jsid-123", "jw.hitsz.edu.cn", "/", (now - 1).toDouble(), true, true), // pii-ok: synthetic fixture
            CdpCookie("route", "fixture-route-456", "jw.hitsz.edu.cn", "/", -1.0, true, false), // pii-ok: synthetic fixture
        )
        assertNull(DesktopWebLoginPolicy.extractValidCookies(expired, request, nowEpochSeconds = now))

        val injected = listOf(
            CdpCookie("JSESSIONID", "bad;value", "jw.hitsz.edu.cn", "/", -1.0, true, true), // pii-ok: synthetic fixture
            CdpCookie("route", "fixture-route-456", "jw.hitsz.edu.cn", "/", -1.0, true, false), // pii-ok: synthetic fixture
        )
        assertNull(DesktopWebLoginPolicy.extractValidCookies(injected, request, nowEpochSeconds = now))
    }

    @Test
    fun policySupportsGatewayMultiCookieCaptureWhenAllowedNamesEmpty() {
        val gatewayReq = DesktopWebLoginRequest(
            title = "图书馆",
            entryUrl = "https://www-utszlib-edu-cn-s.hitsz.edu.cn/space-reservation-fg/?locale=zh_CN",
            targetHosts = setOf("www-utszlib-edu-cn-s.hitsz.edu.cn"),
            targetPathPrefixes = setOf("/space-reservation-fg"),
            cookieDomains = setOf("www-utszlib-edu-cn-s.hitsz.edu.cn", "hitsz.edu.cn"),
            requiredCookieNames = setOf("pima.space-reservation-fg.sid"),
            allowedCookieNames = emptySet(),
        )
        val captured = DesktopWebLoginPolicy.extractValidCookies(
            cookies = listOf(
                CdpCookie("twfid", "fixture-twfid-1", ".hitsz.edu.cn", "/", -1.0, true, true), // pii-ok: synthetic fixture
                CdpCookie("pima.space-reservation-fg.sid", "fixture-pod-sid-9", "www-utszlib-edu-cn-s.hitsz.edu.cn", "/", -1.0, true, true), // pii-ok: synthetic fixture
                CdpCookie("unrelated", "fixture-ignore", "cas.utszlib.edu.cn", "/", -1.0, true, true), // pii-ok: synthetic fixture
            ),
            request = gatewayReq,
        )
        assertEquals(
            mapOf(
                "twfid" to "fixture-twfid-1", // pii-ok: synthetic fixture
                "pima.space-reservation-fg.sid" to "fixture-pod-sid-9", // pii-ok: synthetic fixture
            ),
            captured,
        )
    }

    @Test
    fun sharedSessionStorePublishesNotifiesAndClearsSafely() {
        val store = HostDesktopSharedSessionStore()
        val observed = mutableListOf<String?>()
        val unsubscribe = store.addListener(DesktopSharedSessionScopes.HITSZ_EAS) { session ->
            observed += session?.sourcePluginId
        }

        val sample = DesktopSharedSession(
            scope = DesktopSharedSessionScopes.HITSZ_EAS,
            baseUrl = "https://jw.hitsz.edu.cn",
            cookies = mapOf("JSESSIONID" to "fixture-secret-value"), // pii-ok: synthetic fixture
            sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
        )
        store.publish(sample)
        assertEquals("https://jw.hitsz.edu.cn", store.get(DesktopSharedSessionScopes.HITSZ_EAS)?.baseUrl)

        store.clear(DesktopSharedSessionScopes.HITSZ_EAS)
        assertNull(store.get(DesktopSharedSessionScopes.HITSZ_EAS))
        assertEquals(listOf<String?>("com.stupidtree.hita.desktop.eas.hitsz", null), observed)

        unsubscribe()
        store.publish(sample)
        assertEquals(2, observed.size)
    }

    @Test
    fun policySupportsAnyOfCookieGroupsAndOptionalHttpLanding() {
        val request = DesktopWebLoginRequest(
            title = "深圳教务",
            entryUrl = "https://ids.hit.edu.cn/authserver/login?service=https%3A%2F%2Fjw.hitsz.edu.cn%2FcasLogin",
            targetHosts = setOf("jw.hitsz.edu.cn"),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = setOf("login", "authserver", "/authentication/require", "caslogin"),
            cookieDomains = setOf("jw.hitsz.edu.cn"),
            requiredCookieNames = emptySet(),
            allowedCookieNames = setOf("SESSION", "JSESSIONID", "route"),
            requiredCookiePath = "/",
            requiredCookieAnyOf = listOf(setOf("SESSION"), setOf("JSESSIONID", "route")),
            allowHttpTargetLanding = true,
        )

        assertNull(DesktopWebLoginPolicy.validateRequest(request))
        assertTrue(DesktopWebLoginPolicy.isMatchingTargetUrl("http://jw.hitsz.edu.cn/authentication/main", request))
        assertTrue(DesktopWebLoginPolicy.isMatchingTargetUrl("http://jw.hitsz.edu.cn/", request))
        assertFalse(DesktopWebLoginPolicy.isMatchingTargetUrl("http://jw.hitsz.edu.cn/authentication/require", request))
        assertFalse(DesktopWebLoginPolicy.isMatchingTargetUrl("http://jw.hitsz.edu.cn/casLogin", request))

        val strictHttps = request.copy(allowHttpTargetLanding = false)
        assertFalse(DesktopWebLoginPolicy.isMatchingTargetUrl("http://jw.hitsz.edu.cn/authentication/main", strictHttps))

        val badEntry = request.copy(entryUrl = "http://ids.hit.edu.cn/authserver/login")
        assertNotNull(DesktopWebLoginPolicy.validateRequest(badEntry))

        val sessionOnly = DesktopWebLoginPolicy.extractValidCookies(
            cookies = listOf(
                CdpCookie("SESSION", "fixture-spring-sid-1", "jw.hitsz.edu.cn", "/", -1.0, false, true), // pii-ok: synthetic fixture
            ),
            request = request,
        )
        assertEquals(mapOf("SESSION" to "fixture-spring-sid-1"), sessionOnly) // pii-ok: synthetic fixture
    }

    @Test
    fun browserLocatorHonorsOverridePathWhenExecutable() {
        val fakeBrowser = temp.newFile("custom-edge.exe").apply {
            setExecutable(true)
        }
        val detected = ChromiumBrowserLocator.locate(
            os = DesktopOs.WINDOWS,
            env = mapOf("HITA_DESKTOP_BROWSER_PATH" to fakeBrowser.absolutePath),
        )
        assertNotNull(detected)
        assertEquals(fakeBrowser.toPath(), detected?.executable)
        assertTrue(Files.isRegularFile(detected!!.executable))
    }

    @Test
    fun realHeadlessChromiumLoopbackCapturesHttpOnlyCookiesViaCdp() {
        val os = DesktopPaths.detectOs()
        assumeFalse(
            "Skip external Chromium launch on headless Linux CI without userns",
            os == DesktopOs.LINUX && System.getenv("CI").equals("true", ignoreCase = true),
        )
        val browser = ChromiumBrowserLocator.locate()
        assumeNotNull("Skip loopback browser CDP test when no Edge/Chrome is installed", browser)

        val expectedJsid = "fixture-http-only-jsid-2026" // pii-ok: synthetic fixture
        val expectedRoute = "fixture-http-only-route-01" // pii-ok: synthetic fixture
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/login") { ex ->
            ex.responseHeaders.add("Set-Cookie", "JSESSIONID=$expectedJsid; Path=/; HttpOnly")
            ex.responseHeaders.add("Set-Cookie", "route=$expectedRoute; Path=/; HttpOnly")
            ex.responseHeaders.add("Location", "/authentication/main")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/authentication/main") { ex ->
            val html = "<!doctype html><html><head><title>EAS Main</title></head><body>ok</body></html>"
                .toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()

        val cdpLogs = mutableListOf<String>()
        val cdpLogger = object : DesktopLogger {
            override fun info(message: String) { cdpLogs += "INFO: $message" }
            override fun warn(message: String, error: Throwable?) { cdpLogs += "WARN: $message (${error?.javaClass?.simpleName})" }
            override fun error(message: String, error: Throwable?) { cdpLogs += "ERROR: $message (${error?.javaClass?.simpleName})" }
        }
        val service = HostDesktopWebLoginService(
            logger = cdpLogger,
            browserProvider = { browser },
            extraLaunchArgs = buildList {
                add("--headless=new")
                add("--disable-gpu")
                if (os == DesktopOs.LINUX) {
                    add("--no-sandbox")
                }
            },
            sharedProfileDir = temp.newFolder("shared-profile-cdp").toPath(),
        )
        try {
            val port = server.address.port
            val result = service.login(
                DesktopWebLoginRequest(
                    title = "Loopback CDP Test",
                    entryUrl = "http://127.0.0.1:$port/login",
                    targetHosts = setOf("127.0.0.1"),
                    targetPathPrefixes = setOf("/authentication/main"),
                    blockedPathSubstrings = setOf("/login"),
                    cookieDomains = setOf("127.0.0.1"),
                    requiredCookieNames = setOf("JSESSIONID", "route"),
                    allowedCookieNames = setOf("JSESSIONID", "route"),
                    requiredCookiePath = "/",
                    timeoutSeconds = 20,
                    allowLoopbackForTesting = true,
                ),
            )
            assertTrue("Expected Completed result, got $result; logs=${cdpLogs.joinToString(" | ")}", result is DesktopWebLoginResult.Completed)
            val completed = result as DesktopWebLoginResult.Completed
            assertEquals(expectedJsid, completed.cookies["JSESSIONID"])
            assertEquals(expectedRoute, completed.cookies["route"])
        } finally {
            service.close()
            server.stop(0)
        }
    }

    @Test
    fun extractQueryParamsSupportsStandardHashAndPercentEncoding() {
        val standardAndHash = DesktopWebLoginPolicy.extractQueryParams(
            url = "https://example.edu.cn/auth?a=hello%20world&ignored=secret#/home/callback?t=fixture-hash-t&code=200", // pii-ok: synthetic fixture
            requestedKeys = setOf("a", "t", "code"),
        )
        assertEquals(
            mapOf("a" to "hello world", "t" to "fixture-hash-t", "code" to "200"), // pii-ok: synthetic fixture
            standardAndHash,
        )

        val missing = DesktopWebLoginPolicy.extractQueryParams(
            url = "https://example.edu.cn/#/home?t=only-one",
            requestedKeys = setOf("t", "missingKey"),
        )
        assertNull(missing)
    }

    @Test
    fun completedResultRedactsSecretsAndBlocksLocalStorageOnCasOrigin() {
        val cookieSecret = "fixture-cookie-secret-val" // pii-ok: synthetic fixture
        val lsSecret = "fixture-ls-secret-val" // pii-ok: synthetic fixture
        val querySecret = "fixture-query-secret-val" // pii-ok: synthetic fixture
        val completed = DesktopWebLoginResult.Completed(
            cookies = mapOf("JSESSIONID" to cookieSecret),
            finalUrl = "https://jw.hitsz.edu.cn/#/home?ticket=$querySecret",
            localStorage = mapOf("idToken" to lsSecret),
            queryParams = mapOf("ticket" to querySecret),
        )
        val rendered = completed.toString()
        assertFalse(rendered.contains(cookieSecret))
        assertFalse(rendered.contains(lsSecret))
        assertFalse(rendered.contains(querySecret))
        assertTrue(rendered.contains("JSESSIONID"))
        assertTrue(rendered.contains("idToken"))
        assertTrue(rendered.contains("ticket"))

        val casRequest = DesktopWebLoginRequest(
            title = "Guard Test",
            entryUrl = "https://ids.hit.edu.cn/authserver/login",
            targetHosts = setOf("ids.hit.edu.cn", "jw.hitsz.edu.cn"),
            requiredCookieNames = setOf("JSESSIONID"),
            captureLocalStorageKeys = setOf("idToken"),
        )
        assertFalse(
            DesktopWebLoginPolicy.isLocalStorageCaptureAllowed(
                url = "https://ids.hit.edu.cn/authserver/login",
                request = casRequest,
            ),
        )
        assertTrue(
            DesktopWebLoginPolicy.isLocalStorageCaptureAllowed(
                url = "https://jw.hitsz.edu.cn/authentication/main",
                request = casRequest,
            ),
        )
    }

    @Test
    fun writeConsentServicePersistsVersionsAndNotifiesListeners() {
        var persistedVersion = 0
        val service = HostDesktopWriteConsentService(
            initialAcceptedVersion = persistedVersion,
            onVersionChanged = { persistedVersion = it },
        )
        assertFalse(service.isAccepted())
        assertTrue(service.consentSummary().contains("内置写操作直接调用学校接口"))
        assertTrue(service.consentSummary().contains("严禁自动刷课/抢票/代考"))

        val events = mutableListOf<Boolean>()
        val unsubscribe = service.addListener { events += it }

        service.accept()
        assertTrue(service.isAccepted())
        assertEquals(DesktopWriteConsentService.DEFAULT_CONSENT_VERSION, persistedVersion)
        assertEquals(listOf(true), events)

        service.revoke()
        assertFalse(service.isAccepted())
        assertEquals(0, persistedVersion)
        assertEquals(listOf(true, false), events)

        unsubscribe()
        service.accept()
        assertEquals(2, events.size)
    }

    @Test
    fun realChromiumCapturesLocalStorageAndHashQueryAndReusesAndClearsSharedProfile() {
        val os = DesktopPaths.detectOs()
        assumeFalse(
            "Skip external Chromium launch on headless Linux CI without userns",
            os == DesktopOs.LINUX && System.getenv("CI").equals("true", ignoreCase = true),
        )
        val browser = ChromiumBrowserLocator.locate()
        assumeNotNull("Skip loopback browser CDP test when no Edge/Chrome is installed", browser)

        val expectedCastgc = "fixture-shared-castgc-2026" // pii-ok: synthetic fixture
        val expectedToken1 = "fixture-ls-token-one" // pii-ok: synthetic fixture
        val expectedQuery1 = "fixture-hash-ticket-one" // pii-ok: synthetic fixture
        val expectedToken2 = "fixture-ls-token-two" // pii-ok: synthetic fixture
        val expectedQuery2 = "fixture-hash-ticket-two" // pii-ok: synthetic fixture

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/sso-login") { ex ->
            ex.responseHeaders.add("Set-Cookie", "CASTGC=$expectedCastgc; Path=/; Max-Age=3600; HttpOnly") // pii-ok: synthetic fixture
            ex.responseHeaders.add("Location", "/app1#/callback?ticket=$expectedQuery1")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/app1") { ex ->
            val html = """
                <!doctype html><html><head><title>App 1</title></head><body>
                <script>localStorage.setItem("accessToken", "$expectedToken1");</script>
                ok1</body></html>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.createContext("/sso-reuse") { ex ->
            val cookieHeader = ex.requestHeaders.getFirst("Cookie").orEmpty()
            if ("CASTGC=$expectedCastgc" in cookieHeader) { // pii-ok: synthetic fixture
                ex.responseHeaders.add("Location", "/app2#/home?t=$expectedQuery2")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            } else {
                val html = "<!doctype html><html><body>no-shared-cookie</body></html>".toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
        }
        server.createContext("/app2") { ex ->
            val html = """
                <!doctype html><html><head><title>App 2</title></head><body>
                <script>localStorage.setItem("subToken", "$expectedToken2");</script>
                ok2</body></html>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()

        val sharedDir = temp.newFolder("shared-cas-reuse").toPath()
        val headlessArgs = buildList {
            add("--headless=new")
            add("--disable-gpu")
            if (os == DesktopOs.LINUX) add("--no-sandbox")
        }
        val logLines = mutableListOf<String>()
        val recordingLogger = object : DesktopLogger {
            override fun info(message: String) {
                logLines += "INFO: $message"
            }

            override fun warn(message: String, error: Throwable?) {
                logLines += "WARN: $message (${error?.javaClass?.simpleName})"
            }

            override fun error(message: String, error: Throwable?) {
                logLines += "ERROR: $message (${error?.javaClass?.simpleName})"
            }
        }
        val service1 = HostDesktopWebLoginService(
            logger = recordingLogger,
            browserProvider = { browser },
            extraLaunchArgs = headlessArgs,
            sharedProfileDir = sharedDir,
        )
        val service2 = HostDesktopWebLoginService(
            logger = recordingLogger,
            browserProvider = { browser },
            extraLaunchArgs = if (os == DesktopOs.LINUX) listOf("--no-sandbox") else emptyList(),
            sharedProfileDir = sharedDir,
        )
        try {
            assertFalse(service1.hasSharedProfile)
            val port = server.address.port
            val res1 = service1.login(
                DesktopWebLoginRequest(
                    title = "Initial CAS Login",
                    entryUrl = "http://127.0.0.1:$port/sso-login",
                    targetHosts = setOf("127.0.0.1"),
                    targetPathPrefixes = setOf("/app1"),
                    cookieDomains = setOf("127.0.0.1"),
                    requiredCookieNames = setOf("CASTGC"),
                    allowedCookieNames = setOf("CASTGC"),
                    captureLocalStorageKeys = setOf("accessToken"),
                    captureQueryParams = setOf("ticket"),
                    timeoutSeconds = 20,
                    allowLoopbackForTesting = true,
                ),
            )
            assertTrue("Expected Completed for login 1, got $res1", res1 is DesktopWebLoginResult.Completed)
            val c1 = res1 as DesktopWebLoginResult.Completed
            assertEquals(expectedCastgc, c1.cookies["CASTGC"])
            assertEquals(expectedToken1, c1.localStorage["accessToken"])
            assertEquals(expectedQuery1, c1.queryParams["ticket"])
            assertEquals(listOf("visible"), service1.launchModeHistory)
            assertTrue(service2.hasSharedProfile)

            // 第二次登录不传递 --headless=new 到 extraLaunchArgs，验证共享 profile 自动静默无窗换票成功。
            val res2 = service2.login(
                DesktopWebLoginRequest(
                    title = "Silent CAS Reuse",
                    entryUrl = "http://127.0.0.1:$port/sso-reuse",
                    targetHosts = setOf("127.0.0.1"),
                    targetPathPrefixes = setOf("/app2"),
                    cookieDomains = setOf("127.0.0.1"),
                    requiredCookieNames = emptySet(),
                    captureLocalStorageKeys = setOf("subToken"),
                    captureQueryParams = setOf("t"),
                    timeoutSeconds = 20,
                    allowLoopbackForTesting = true,
                    preferSilentCasReuse = true,
                ),
            )
            assertTrue(
                "Expected silent Completed for login 2, got $res2; logs=${logLines.joinToString(" | ")}",
                res2 is DesktopWebLoginResult.Completed,
            )
            val c2 = res2 as DesktopWebLoginResult.Completed
            assertEquals(expectedToken2, c2.localStorage["subToken"])
            assertEquals(expectedQuery2, c2.queryParams["t"])
            assertEquals(listOf("headless"), service2.launchModeHistory)

            service2.clearSharedProfile()
            assertFalse(service2.hasSharedProfile)
            assertFalse(Files.exists(sharedDir))
        } finally {
            service1.close()
            service2.close()
            server.stop(0)
        }
    }

    @Test
    fun realChromiumHeadlessTimeoutFallsBackToInteractiveWindowWithSameProfile() {
        val os = DesktopPaths.detectOs()
        assumeFalse(
            "Skip external Chromium launch on headless Linux CI without userns",
            os == DesktopOs.LINUX && System.getenv("CI").equals("true", ignoreCase = true),
        )
        val browser = ChromiumBrowserLocator.locate()
        assumeNotNull("Skip loopback browser CDP test when no Edge/Chrome is installed", browser)

        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/entry") { ex ->
            val count = hits.incrementAndGet()
            if (count == 1) {
                val html = "<!doctype html><html><body>waiting-cas</body></html>".toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            } else {
                ex.responseHeaders.add("Location", "/done?code=fixture-fallback-code")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
        }
        server.createContext("/done") { ex ->
            val html = "<!doctype html><html><body>done</body></html>".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()

        val sharedDir = temp.newFolder("shared-cas-fallback").toPath()
        Files.writeString(sharedDir.resolve("marker.txt"), "seed")
        val service = HostDesktopWebLoginService(
            logger = noopLogger,
            browserProvider = { browser },
            extraLaunchArgs = buildList {
                add("--headless=new")
                add("--disable-gpu")
                if (os == DesktopOs.LINUX) add("--no-sandbox")
            },
            sharedProfileDir = sharedDir,
            headlessTimeoutMillis = 1_500L,
        )
        try {
            val port = server.address.port
            val res = service.login(
                DesktopWebLoginRequest(
                    title = "Fallback Test",
                    entryUrl = "http://127.0.0.1:$port/entry",
                    targetHosts = setOf("127.0.0.1"),
                    targetPathPrefixes = setOf("/done"),
                    requiredCookieNames = emptySet(),
                    captureQueryParams = setOf("code"),
                    timeoutSeconds = 20,
                    allowLoopbackForTesting = true,
                    preferSilentCasReuse = true,
                ),
            )
            assertTrue("Expected Completed after fallback, got $res", res is DesktopWebLoginResult.Completed)
            assertEquals("fixture-fallback-code", (res as DesktopWebLoginResult.Completed).queryParams["code"])
            assertEquals(listOf("headless", "visible"), service.launchModeHistory)
        } finally {
            service.close()
            server.stop(0)
        }
    }
}
