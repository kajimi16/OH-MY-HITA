package com.stupidtree.hita.desktop.eas.hitsz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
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
        val helper = NativeHitszEmbeddedLogin()
        helper.close()
        assertFalse(helper.available)
        assertSame(EmbeddedLoginResult.Unavailable, helper.open(HitszEasEndpointMode.DIRECT))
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
}
