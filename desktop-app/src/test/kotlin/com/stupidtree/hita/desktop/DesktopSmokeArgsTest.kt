package com.stupidtree.hita.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DesktopSmokeArgsTest {

    @Test
    fun parseVerifyJarsStopsAtNextOptionFlagAndPreservesOrder() {
        val parsed = parseDesktopSmokeArgs(
            arrayOf(
                "--smoke",
                "--verify-jars",
                "a.jar",
                "b.jar",
                "--tab",
                "plugins",
            ),
        )
        assertTrue(parsed.smoke)
        assertEquals(listOf(File("a.jar"), File("b.jar")), parsed.verifyJars)
        assertEquals("plugins", parsed.tabArg)
        assertNull(parsed.installJar)
    }

    @Test
    fun parseVerifyJarsHandlesMissingOrTrailingEmptyValues() {
        val absent = parseDesktopSmokeArgs(arrayOf("--smoke"))
        assertTrue(absent.verifyJars.isEmpty())
        assertFalse(absent.uninstallSmoke)

        val trailing = parseDesktopSmokeArgs(arrayOf("--smoke", "--verify-jars"))
        assertTrue(trailing.verifyJars.isEmpty())
    }
}
