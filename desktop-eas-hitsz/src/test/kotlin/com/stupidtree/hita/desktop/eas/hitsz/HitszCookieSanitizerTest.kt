package com.stupidtree.hita.desktop.eas.hitsz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HitszCookieSanitizerTest {

    @Test
    fun parsesStandardDirectAndProxyCookiesAndStripsHeaderPrefix() {
        val direct = HitszCookieSanitizer.parseAndValidate(
            "Cookie: JSESSIONID=test-session-token-01; route=test-route-01; ",
        )
        assertEquals("test-session-token-01", direct["JSESSIONID"])
        assertEquals("test-route-01", direct["route"])
        assertEquals("JSESSIONID=test-session-token-01; route=test-route-01", HitszCookieSanitizer.toHeaderValue(direct))

        val proxy = HitszCookieSanitizer.parseAndValidate("SESSION=mock-proxy-session-01")
        assertEquals("mock-proxy-session-01", proxy["SESSION"])

        val cas = HitszCookieSanitizer.parseAndValidate("CASTGC=fake-castgc-token-01")
        assertEquals("fake-castgc-token-01", cas["CASTGC"])
    }

    @Test
    fun rejectsCrlfInjectionControlCharsAndInvalidFormats() {
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("JSESSIONID=test-token\r\nX-Injected: evil")
        }
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("JSESSIONID=test-token\nroute=test-route")
        }
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("JSESSIONID=test-token\u0000bad")
        }
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("foo=bar; baz=qux")
        }
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("bad name=test-token; JSESSIONID=test-ok")
        }
        assertThrows(HitszEasException.InvalidCookie::class.java) {
            HitszCookieSanitizer.parseAndValidate("   ")
        }
    }

    @Test
    fun redactForLogAndMaskStudentIdNeverLeakSensitiveValues() {
        val cookies = mapOf(
            "JSESSIONID" to "test-super-secret-session-value",
            "route" to "test-route-secret-99",
        )
        val redacted = HitszCookieSanitizer.redactForLog(cookies)
        assertTrue(redacted.contains("JSESSIONID"))
        assertTrue(redacted.contains("route"))
        assertFalse(redacted.contains("test-super-secret-session-value"))
        assertFalse(redacted.contains("test-route-secret-99"))

        assertEquals("20****01", HitszCookieSanitizer.maskStudentId("20990001"))
        assertEquals("***", HitszCookieSanitizer.maskStudentId("1234"))
    }

    @Test
    fun policyValidatesHostsAuthenticatedPagesAndBaseUrlResolution() {
        assertTrue(HitszEasPolicy.isAllowedEasUrl("https://jw.hitsz.edu.cn"))
        assertTrue(HitszEasPolicy.isAllowedEasUrl("https://jw-hitsz-edu-cn.hitsz.edu.cn"))
        assertFalse(HitszEasPolicy.isAllowedEasUrl("http://jw.hitsz.edu.cn"))
        assertFalse(HitszEasPolicy.isAllowedEasUrl("https://evil.example.com"))
        assertTrue(HitszEasPolicy.isAllowedEasUrl("http://127.0.0.1:8080", extraAllowedHosts = setOf("127.0.0.1")))

        assertTrue(HitszEasPolicy.isAllowedLoginUrl(HitszEasPolicy.CAS_DIRECT_LOGIN_URL))
        assertTrue(HitszEasPolicy.isAllowedLoginUrl(HitszEasPolicy.PROXY_LOGIN_URL))
        assertFalse(HitszEasPolicy.isAllowedLoginUrl("https://evil.example.com/login"))

        assertEquals(
            HitszEasPolicy.PROXY_BASE_URL,
            HitszEasPolicy.resolveBaseUrl(mapOf("SESSION" to "mock-proxy-01")),
        )
        assertEquals(
            HitszEasPolicy.DIRECT_BASE_URL,
            HitszEasPolicy.resolveBaseUrl(mapOf("SESSION" to "mock-direct-01"), HitszEasEndpointMode.DIRECT),
        )
        assertEquals(
            HitszEasPolicy.PROXY_BASE_URL,
            HitszEasPolicy.resolveBaseUrl(mapOf("JSESSIONID" to "mock-proxy-01"), HitszEasEndpointMode.PROXY),
        )
        assertEquals(
            HitszEasPolicy.DIRECT_BASE_URL,
            HitszEasPolicy.resolveBaseUrl(mapOf("JSESSIONID" to "test-direct-01", "route" to "test-r1")),
        )

        val directCookies = mapOf("JSESSIONID" to "test-direct-01", "route" to "test-r1")
        assertTrue(HitszEasPolicy.isAuthenticatedPage("https://jw.hitsz.edu.cn/authentication/main", directCookies))
        assertTrue(HitszEasPolicy.isAuthenticatedPage("https://jw.hitsz.edu.cn/xszykb/queryxszykb", directCookies))
        assertFalse(HitszEasPolicy.isAuthenticatedPage("https://jw.hitsz.edu.cn/authentication/require", directCookies))
        assertFalse(HitszEasPolicy.isAuthenticatedPage("https://ids.hit.edu.cn/authserver/login", directCookies))
        assertFalse(HitszEasPolicy.isAuthenticatedPage("https://jw.hitsz.edu.cn/authentication/main", mapOf("foo" to "bar")))

        assertTrue(HitszEasPolicy.isLoginRedirectLocation("https://ids.hit.edu.cn/authserver/login?service=https://jw.hitsz.edu.cn"))
        assertTrue(HitszEasPolicy.looksLikeLoginHtml("<!DOCTYPE html><html><body>统一身份认证</body></html>"))
        assertFalse(HitszEasPolicy.looksLikeLoginHtml("""{"code":200,"content":[]}"""))
    }
}
