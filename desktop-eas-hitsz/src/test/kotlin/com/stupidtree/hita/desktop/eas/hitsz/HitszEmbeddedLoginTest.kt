package com.stupidtree.hita.desktop.eas.hitsz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HitszEmbeddedLoginTest {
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
        val helper = MacHitszEmbeddedLogin()
        helper.close()
        assertFalse(helper.available)
        assertSame(EmbeddedLoginResult.Unavailable, helper.open(HitszEasEndpointMode.DIRECT))
    }
}
