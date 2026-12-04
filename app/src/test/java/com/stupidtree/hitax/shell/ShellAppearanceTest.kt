package com.stupidtree.hitax.shell

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.stupidtree.hitax.R
import org.junit.Assert.*
import org.junit.Test

class ShellAppearanceTest {
    @Test fun seedAcceptsOnlyOpaqueHexAndNormalizes() {
        assertEquals(0xff8d3eb4.toInt(), parseShellSeed("  #8d3eb4  ")!!)
        assertEquals("#8D3EB4", formatShellSeed(parseShellSeed("8d3eb4")!!))
        listOf(null, "", "blue", "#123", "#ff123456", "12#456", "12H456").forEach {
            assertNull(parseShellSeed(it))
        }
    }

    @Test fun accentAndTextContrastInLightAndDark() {
        for (base in listOf(0xfff8f8fa.toInt(), 0xff252932.toInt())) {
            for (seed in listOf(0xfffed001.toInt(), 0xff8d3eb4.toInt(), -1, 0xff000000.toInt())) {
                val accent = shellReadableAccent(seed, base)
                assertTrue(contrast(accent, base) >= 4.5)
                assertTrue(contrast(shellReadableInk(accent), accent) >= 4.5)
            }
        }
    }

    @Test fun nullSeedPreservesExistingScheme() {
        val seed = parseShellSeed("8d3eb4")
        for (dark in listOf(true, false)) {
            val base = shellStyleScheme("sora_cloud", dark)
            val custom = shellAppearanceScheme("sora_cloud", dark, seed)
            assertEquals(base.primary, shellAppearanceScheme("sora_cloud", dark, null).primary)
            assertEquals(base.background, custom.background)
            assertNotEquals(base.primary, custom.primary)
        }
    }

    @Test fun defaultShapePreservesStyleAndPresetsOverride() {
        assertEquals(ShellCorners.STYLE, ShellCorners.parse(null))
        assertEquals(ShellCorners.STYLE, ShellCorners.parse("future"))
        assertTrue(shellAppearanceShapes("sora_cloud", ShellCorners.STYLE).medium is CutCornerShape)
        assertTrue(shellAppearanceShapes("sora_cloud", ShellCorners.SHARP).medium is RoundedCornerShape)
        assertNotEquals(
            shellAppearanceShapes("sora_cloud", ShellCorners.SHARP).medium,
            shellAppearanceShapes("sora_cloud", ShellCorners.SOFT).medium,
        )
    }

    @Test fun iconOverrideIsLocalAndFallsBackToPreset() {
        val value = ShellAppearance(icons = mapOf("slot-a" to "builtin:today", "slot-b" to "builtin:unknown"))
        assertEquals(R.drawable.ic_nav_today, value.iconFor("slot-a", "builtin:blog")!!)
        assertEquals(R.drawable.ic_nav_blog, value.iconFor("slot-b", "builtin:blog")!!)
        assertNull(value.iconFor("missing", "icon.png"))
    }

    @Test fun qualifiedSlotSelectsCorrectPluginEvenWithDuplicateTabId() {
        data class Entry(val plugin: String, val tab: String)
        val entries = listOf(Entry("a.plugin", "overview"), Entry("b.plugin", "overview"), Entry("a.plugin", "details"))
        fun find(id: String) = matchShellTab(id, entries, Entry::plugin, Entry::tab)
        assertEquals(entries[1], find(customShellTabKey("b.plugin", "overview")))
        assertEquals(entries[2], find("details"))
        assertEquals(entries[0], find("a.plugin"))
        assertNull(find("custom:disabled.plugin:overview"))
    }

    private fun contrast(a: Int, b: Int): Double {
        val first = shellColorLuminance(a)
        val second = shellColorLuminance(b)
        return (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
    }
}
