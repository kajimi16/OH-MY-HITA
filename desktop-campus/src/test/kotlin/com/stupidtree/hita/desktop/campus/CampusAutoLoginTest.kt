package com.stupidtree.hita.desktop.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusAutoLoginTest {

    @Test
    fun buildsStrictLibraryLoginRequestForDirectAndGatewayModes() {
        val direct = buildLibraryLoginRequest(gateway = false)
        assertEquals("https://www.utszlib.edu.cn/space-reservation-fg/?locale=zh_CN", direct.entryUrl)
        assertEquals(setOf(LIBRARY_HOST), direct.targetHosts)
        assertEquals(setOf("pima.space-reservation-fg.sid"), direct.requiredCookieNames)
        assertEquals(setOf("pima.space-reservation-fg.sid"), direct.allowedCookieNames)

        val gateway = buildLibraryLoginRequest(gateway = true)
        assertEquals("https://www-utszlib-edu-cn-s.hitsz.edu.cn/space-reservation-fg/?locale=zh_CN", gateway.entryUrl)
        assertEquals(setOf(LIBRARY_GATEWAY), gateway.targetHosts)
        assertEquals(setOf(LIBRARY_GATEWAY, "hitsz.edu.cn"), gateway.cookieDomains)
        assertEquals(setOf("pima.space-reservation-fg.sid"), gateway.requiredCookieNames)
        assertTrue(gateway.allowedCookieNames.isEmpty())
    }

    @Test
    fun buildsEasWebLoginRequestForDirectAndProxyModes() {
        val direct = buildEasWebLoginRequest(proxy = false)
        assertEquals(setOf(EAS_WEB_HOST), direct.targetHosts)
        assertEquals("/", direct.requiredCookiePath)
        assertTrue(direct.allowHttpTargetLanding)

        val proxy = buildEasWebLoginRequest(proxy = true)
        assertEquals(setOf(EAS_WEB_PROXY_HOST), proxy.targetHosts)
        assertEquals(setOf("SESSION"), proxy.requiredCookieNames)
    }
}
