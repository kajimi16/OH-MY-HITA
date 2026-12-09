package com.stupidtree.hita.desktop.score

import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasException
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScoreCookieSanitizerAndStorageTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun parsesValidCookiesAndRejectsCrlfOrMalformedHeaders() {
        val direct = HitszCookieSanitizer.parseAndValidate("Cookie: JSESSIONID=test-sid-123456; route=test-route-1")
        assertEquals("test-sid-123456", direct["JSESSIONID"])
        assertEquals("test-route-1", direct["route"])
        assertEquals(HitszEasPolicy.DIRECT_BASE_URL, HitszEasPolicy.resolveBaseUrl(direct))

        val proxy = HitszCookieSanitizer.parseAndValidate("SESSION=test-proxy-session-888")
        assertEquals("test-proxy-session-888", proxy["SESSION"])
        assertEquals(HitszEasPolicy.PROXY_BASE_URL, HitszEasPolicy.resolveBaseUrl(proxy))
        assertEquals(HitszEasPolicy.DIRECT_BASE_URL, HitszEasPolicy.resolveBaseUrl(proxy, HitszEasEndpointMode.DIRECT))
        assertEquals(HitszEasPolicy.PROXY_BASE_URL, HitszEasPolicy.resolveBaseUrl(direct, HitszEasEndpointMode.PROXY))

        val redacted = HitszCookieSanitizer.redactForLog(direct)
        assertFalse(redacted.contains("test-sid-123456"))
        assertTrue(redacted.contains("JSESSIONID"))

        assertEquals("20****99", HitszCookieSanitizer.maskStudentId("20990099"))
        assertEquals("***", HitszCookieSanitizer.maskStudentId("1234"))

        val invalidInputs = listOf(
            "",
            "JSESSIONID=test-a\r\nX-Injected: evil",
            "JSESSIONID=test-a\nEvil: 1",
            "JSESSIONID=test-a\u0000bad",
            "route=only-route-no-session",
            "bad name=test-val; JSESSIONID=test-sid-1",
            "JSESSIONID=value with space",
            "JSESSIONID=" + "a".repeat(9000),
        )
        for (bad in invalidInputs) {
            try {
                HitszCookieSanitizer.parseAndValidate(bad)
                fail("Expected InvalidCookie for input: $bad")
            } catch (_: HitszEasException.InvalidCookie) {
                // expected
            }
        }
    }

    @Test
    fun parsesSetCookieHeadersAndIgnoresInjectedHeaders() {
        val rotated = HitszCookieSanitizer.parseSetCookieHeaders(
            listOf(
                "JSESSIONID=test-rotated-999; Path=/; HttpOnly",
                "route=test-route-2; Secure",
                "bad=foo\r\nInjected: bar",
            ),
        )
        assertEquals("test-rotated-999", rotated["JSESSIONID"])
        assertEquals("test-route-2", rotated["route"])
        assertNull(rotated["bad"])
    }

    @Test
    fun storagePersistsIsolatesAndWipesSessionAndCache() {
        val dir = temp.newFolder("score-store")
        val storage = ScoreStorage(dir, extraAllowedHosts = setOf("127.0.0.1"))

        val session = ScoreSession(
            baseUrl = "https://jw.hitsz.edu.cn",
            cookies = mapOf("JSESSIONID" to "test-store-cookie-777", "route" to "test-route-7"),
            verifiedAtMillis = 1_760_000_000_000L,
            profile = ScoreStudentProfile(displayName = "演示同学", maskedStudentId = "20****99"),
        )
        // toString 绝不暴露 Cookie 值
        assertFalse(session.toString().contains("test-store-cookie-777"))

        storage.saveSession(session)
        assertTrue(storage.sessionFilePath().isFile)
        val loaded = storage.loadSession()
        assertNotNull(loaded)
        assertEquals("test-store-cookie-777", loaded!!.cookies["JSESSIONID"])
        assertEquals("演示同学", loaded.profile?.displayName)

        // 拒绝保存非白名单域名
        try {
            storage.saveSession(session.copy(baseUrl = "https://evil.example.com"))
            fail("Expected Protocol error for disallowed host")
        } catch (_: ScoreException.Protocol) {
            // expected
        }

        // 缓存读写
        val demo = ScoreEasClient.demoDataset()
        storage.saveCache(
            CachedScoreArchive(
                savedAtMillis = 1_760_000_001_000L,
                sourceLabel = demo.sourceLabel,
                terms = demo.terms,
                scoresByTerm = demo.scoresByTerm,
                officialSummary = demo.officialSummary,
            ),
        )
        assertTrue(storage.cacheFilePath().isFile)
        val loadedCache = storage.loadCache()
        assertNotNull(loadedCache)
        assertEquals(2, loadedCache!!.terms.size)

        // 一键清除凭据与缓存
        assertTrue(storage.clearAll())
        assertFalse(storage.sessionFilePath().exists())
        assertFalse(storage.cacheFilePath().exists())
        assertNull(storage.loadSession())
        assertNull(storage.loadCache())
    }
}
