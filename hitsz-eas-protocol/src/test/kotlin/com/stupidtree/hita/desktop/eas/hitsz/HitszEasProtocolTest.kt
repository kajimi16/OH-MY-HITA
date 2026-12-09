package com.stupidtree.hita.desktop.eas.hitsz

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

class HitszEasProtocolTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val userInfoHandler = AtomicReference<(String) -> Triple<Int, Map<String, String>, String>>()
    private val termsHandler = AtomicReference<(String) -> Triple<Int, Map<String, String>, String>>()
    private val timetableHandler = AtomicReference<(String, String) -> Triple<Int, Map<String, String>, String>>()

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()

        server.createContext(HitszEasClient.PATH_USER_INFO) { exchange ->
            val cookie = exchange.requestHeaders.getFirst("Cookie").orEmpty()
            val (code, headers, body) = userInfoHandler.get().invoke(cookie)
            sendResponse(exchange, code, headers, body)
        }
        server.createContext(HitszEasClient.PATH_TERM_LIST) { exchange ->
            val cookie = exchange.requestHeaders.getFirst("Cookie").orEmpty()
            val (code, headers, body) = termsHandler.get().invoke(cookie)
            sendResponse(exchange, code, headers, body)
        }
        server.createContext(HitszEasClient.PATH_TERM_TIMETABLE) { exchange ->
            val cookie = exchange.requestHeaders.getFirst("Cookie").orEmpty()
            val reqBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val (code, headers, body) = timetableHandler.get().invoke(cookie, reqBody)
            sendResponse(exchange, code, headers, body)
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun newClient(): HitszEasClient = HitszEasClient(
        extraAllowedHosts = setOf("127.0.0.1"),
        clockMillis = { 1_760_000_000_000L },
    )

    private fun testSession(cookieValue: String = "test-session-valid"): HitszEasSession =
        HitszEasSession(
            baseUrl = baseUrl,
            cookies = mapOf("JSESSIONID" to cookieValue, "route" to "test-route-01"),
        )

    @Test
    fun verifySessionParsesStudentProfileAndRotatesSetCookie() {
        userInfoHandler.set { cookie ->
            assertTrue(cookie.contains("JSESSIONID=test-session-valid"))
            Triple(
                200,
                mapOf("Set-Cookie" to "JSESSIONID=test-session-rotated; Path=/; HttpOnly"),
                """
                {
                  "xm": "测试同学",
                  "xh": "20990001",
                  "yxmc": "计算机科学与技术学院",
                  "zymc": "计算机科学与技术",
                  "nj": "2024",
                  "pylx": "1"
                }
                """.trimIndent(),
            )
        }

        val result = newClient().verifySession(testSession())
        assertEquals("测试同学", result.value.displayName)
        assertEquals("20****01", result.value.maskedStudentId)
        assertEquals("计算机科学与技术学院", result.value.school)
        assertEquals("本科生", result.value.studentType)
        assertEquals("test-session-rotated", result.session.cookies["JSESSIONID"])
        assertEquals(1_760_000_000_000L, result.session.verifiedAtMillis)
    }

    @Test
    fun verifySessionDetectsExpired401RedirectAndHtmlLoginPage() {
        val client = newClient()

        userInfoHandler.set { Triple(401, emptyMap(), """{"code":401,"msg":"unauthorized"}""") }
        assertThrows(HitszEasException.SessionExpired::class.java) {
            client.verifySession(testSession("test-expired-401"))
        }

        userInfoHandler.set {
            Triple(
                302,
                mapOf("Location" to "https://ids.hit.edu.cn/authserver/login?service=https://jw.hitsz.edu.cn/casLogin"),
                "",
            )
        }
        assertThrows(HitszEasException.SessionExpired::class.java) {
            client.verifySession(testSession("test-expired-302"))
        }

        userInfoHandler.set {
            Triple(200, emptyMap(), "<!DOCTYPE html><html><title>统一身份认证</title><body>authserver</body></html>")
        }
        assertThrows(HitszEasException.SessionExpired::class.java) {
            client.verifySession(testSession("test-expired-html"))
        }
    }

    @Test
    fun verifySessionFallsBackToTermListWhenUserInfoReturns404() {
        userInfoHandler.set { Triple(404, emptyMap(), "Not Found") }
        termsHandler.set {
            Triple(
                200,
                emptyMap(),
                """
                [
                  {"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋季学期","SFDQXQ":"1"}
                ]
                """.trimIndent(),
            )
        }
        val result = newClient().verifySession(testSession())
        assertEquals("已连接深圳教务", result.value.displayName)
    }

    @Test
    fun fetchTermsParsesArrayAndWrappedPayloadsAndSortsCurrentFirst() {
        termsHandler.set {
            Triple(
                200,
                emptyMap(),
                """
                {
                  "code": 200,
                  "content": [
                    {"XN":"2025-2026","XQ":"2","XNXQMC":"春季学期","SFDQXQ":"0"},
                    {"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋季学期","SFDQXQ":"1","KSRQ":"2026-09-07"}
                  ]
                }
                """.trimIndent(),
            )
        }
        val res = newClient().fetchTerms(testSession())
        assertEquals(2, res.value.size)
        assertEquals("2026-2027-1", res.value[0].termKey)
        assertTrue(res.value[0].isCurrent)
        assertEquals("2026-2027秋季学期", res.value[0].displayName)
        assertEquals(LocalDate.of(2026, 9, 7), res.value[0].startDate)
        assertEquals("2025-2026 春季学期", res.value[1].displayName)
    }

    @Test
    fun fetchTermTimetableParsesXszykbBitmaskAndTextSchedules() {
        val term = HitszTerm(
            yearCode = "2026-2027",
            termCode = "1",
            termName = "秋季学期",
            displayName = "2026-2027 秋季学期",
            isCurrent = true,
            startDate = LocalDate.of(2026, 9, 7),
        )
        timetableHandler.set { _, reqBody ->
            assertTrue(reqBody.contains("xn=2026-2027"))
            assertTrue(reqBody.contains("xq=1"))
            Triple(
                200,
                emptyMap(),
                """
                [
                  {
                    "KEY": "xq1_jc1",
                    "KSJC": 1,
                    "JSJC": 2,
                    "SKSJ": "操作系统\n[张老师][1-4周][T3-201]",
                    "ZC": "0111100000",
                    "RWH": "2026-2027-1-CS3001-01"
                  },
                  {
                    "KEY": "xq3_jc5",
                    "KSJC": 5,
                    "JSJC": 6,
                    "SKSJ": "计算机网络\n[李老师][1-5单周][G402]",
                    "ZC": "1-5单周",
                    "KCDM": "CS3002"
                  }
                ]
                """.trimIndent(),
            )
        }

        val result = newClient().fetchTermTimetable(testSession(), term)
        assertEquals(LocalDate.of(2026, 9, 7), result.value.termStartDate)
        assertEquals(2, result.value.courses.size)

        val os = result.value.courses[0]
        assertEquals("操作系统", os.name)
        assertEquals("CS3001", os.code)
        assertEquals("张老师", os.teacher)
        assertEquals("T3-201", os.classroom)
        assertEquals(1, os.dayOfWeek)
        assertEquals(1, os.beginPeriod)
        assertEquals(2, os.durationPeriods)
        assertEquals(listOf(1, 2, 3, 4), os.weeks)

        val net = result.value.courses[1]
        assertEquals("计算机网络", net.name)
        assertEquals("CS3002", net.code)
        assertEquals("李老师", net.teacher)
        assertEquals("G402", net.classroom)
        assertEquals(3, net.dayOfWeek)
        assertEquals(5, net.beginPeriod)
        assertEquals(2, net.durationPeriods)
        assertEquals(listOf(1, 3, 5), net.weeks)

        val week = newClient().fetchWeekTimetable(testSession(), term, 2).value
        assertEquals(listOf("CS3001"), week.courses.map { it.code })
        assertEquals(listOf(2), week.courses.single().weeks)
        assertThrows(IllegalArgumentException::class.java) {
            newClient().fetchWeekTimetable(testSession(), term, 0)
        }
    }

    @Test
    fun parseTimetableAlsoSupportsKcxxListAndRqListFormat() {
        val term = HitszTerm("2026-2027", "1", "秋季学期", "2026-2027 秋季学期")
        val payload = """
            {
              "code": 200,
              "content": [
                {
                  "rqList": [{"RQ": "2026-09-07"}],
                  "kcxxList": [
                    {
                      "XQJ": 2,
                      "KSJC": 3,
                      "JSJC": 4,
                      "KCDM": "MATH101",
                      "SKJS": "王教授",
                      "KBXX": "高等数学\n[T2-105]",
                      "ZC": "01010"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = HitszEasClient.parseTimetable(payload, term)
        assertEquals(LocalDate.of(2026, 9, 7), parsed.termStartDate)
        assertEquals(1, parsed.courses.size)
        val math = parsed.courses.single()
        assertEquals("高等数学", math.name)
        assertEquals("王教授", math.teacher)
        assertEquals("T2-105", math.classroom)
        assertEquals(listOf(1, 3), math.weeks)
    }

    @Test
    fun sanitizerSupportsGenericAndSessionScopedCookiesAndBlocksCrlf() {
        val generic = HitszCookieSanitizer.parseAndValidate("Cookie: GVSESSION=test-lims-cookie", requireSessionKeys = false)
        assertEquals("test-lims-cookie", generic["GVSESSION"])
        assertEquals("GVSESSION=test-lims-cookie", HitszCookieSanitizer.toHeaderValue(generic, requireSessionKeys = false))

        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("GVSESSION=test-lims-cookie", requireSessionKeys = true)
        }
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("JSESSIONID=test-abc\r\nX-Injected: 1")
        }
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.validateMap(emptyMap(), requireSessionKeys = false)
        }
    }

    @Test
    fun policyAndWebLoginFactoryCoverDirectProxyAndLabHelpers() {
        assertTrue(HitszEasPolicy.isAllowedHost("https://${HitszEasPolicy.DIRECT_HOST}/api", HitszEasPolicy.ALLOWED_EAS_HOSTS))
        assertTrue(HitszEasPolicy.isAllowedLabUrl("https://${HitszEasPolicy.LAB_HOST}/hitszlims"))
        assertFalse(HitszEasPolicy.isAllowedHost("https://user:pass@${HitszEasPolicy.DIRECT_HOST}/api", HitszEasPolicy.ALLOWED_EAS_HOSTS))
        assertFalse(HitszEasPolicy.isAllowedHost("http://${HitszEasPolicy.DIRECT_HOST}/api", HitszEasPolicy.ALLOWED_EAS_HOSTS))
        assertTrue(HitszEasPolicy.isAllowedEasUrl("http://127.0.0.1:8080/test", extraAllowedHosts = setOf("127.0.0.1")))

        assertTrue(HitszEasPolicy.isLoginRedirectLocation("/webapp/login?next=/home"))
        assertTrue(HitszEasPolicy.looksLikeLoginHtml("\uFEFF<script>location='/webapp/login'</script>"))
        assertTrue(HitszEasPolicy.looksLikeLoginHtml("<html><input name=\"j_username\"/></html>"))
        assertFalse(HitszEasPolicy.looksLikeLoginHtml("""{"code":200}"""))

        val directReq = HitszWebLoginFactory.buildWebLoginRequest(HitszEasEndpointMode.DIRECT)
        assertEquals(HitszEasPolicy.CAS_DIRECT_LOGIN_URL, directReq.entryUrl)
        assertEquals(setOf(HitszEasPolicy.DIRECT_HOST), directReq.targetHosts)
        assertTrue(directReq.allowHttpTargetLanding)
        assertTrue(HitszWebLoginFactory.hasWebSession(HitszEasEndpointMode.DIRECT, mapOf("JSESSIONID" to "test-1")))

        val proxyReq = HitszWebLoginFactory.buildWebLoginRequest(HitszEasEndpointMode.PROXY)
        assertEquals(HitszEasPolicy.PROXY_LOGIN_URL, proxyReq.entryUrl)
        assertFalse(HitszWebLoginFactory.hasWebSession(HitszEasEndpointMode.PROXY, mapOf("JSESSIONID" to "test-1")))
        assertTrue(HitszWebLoginFactory.hasWebSession(HitszEasEndpointMode.PROXY, mapOf("SESSION" to "test-1")))

        val labReq = HitszWebLoginFactory.buildLabWebLoginRequest()
        assertEquals(HitszEasPolicy.LAB_LOGIN_URL, labReq.entryUrl)

        assertEquals(
            "http://127.0.0.1:18080",
            HitszWebLoginFactory.resolveWebPopupBaseUrl(HitszEasEndpointMode.DIRECT, "http://127.0.0.1:18080/main"),
        )
        assertEquals(
            HitszEasPolicy.PROXY_BASE_URL,
            HitszWebLoginFactory.resolveWebPopupBaseUrl(HitszEasEndpointMode.PROXY, "https://${HitszEasPolicy.PROXY_HOST}/main"),
        )
        assertEquals(
            listOf(HitszEasPolicy.DIRECT_BASE_URL, HitszEasPolicy.PROXY_BASE_URL),
            HitszWebLoginFactory.buildCookieBaseUrlCandidates(mapOf("JSESSIONID" to "test-1"), HitszEasEndpointMode.DIRECT),
        )
    }

    private fun sendResponse(
        exchange: com.sun.net.httpserver.HttpExchange,
        code: Int,
        headers: Map<String, String>,
        body: String,
    ) {
        headers.forEach { (k, v) -> exchange.responseHeaders.add(k, v) }
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) {
            exchange.responseBody.use { it.write(bytes) }
        } else {
            exchange.responseBody.close()
        }
    }
}
