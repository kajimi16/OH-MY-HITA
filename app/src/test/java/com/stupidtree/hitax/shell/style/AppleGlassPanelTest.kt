package com.stupidtree.hitax.shell.style

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleGlassPanelTest {
    @Test
    fun blurAndScrimUseOnlyOneTintForEveryPanel() {
        for (panel in AppleGlassPanel.entries) {
            for (dark in listOf(false, true)) {
                assertEquals(Color.Transparent, panel.container(dark, hasSource = true))
                assertTrue(panel.tint(dark).alpha in 0.20f..0.502f)
                assertTrue(panel.container(dark, hasSource = false).alpha >= 0.85f)
            }
        }
    }

    @Test
    fun onlyDrawerAddsAReadableVeilWhenRealBlurIsUnavailable() {
        for (panel in AppleGlassPanel.entries) {
            val legacy = panel.container(dark = true, hasSource = true, useLegacyVeil = true)
            if (panel == AppleGlassPanel.DRAWER) assertTrue(legacy.alpha in 0.40f..0.50f)
            else assertEquals(Color.Transparent, legacy)
        }
    }

    @Test
    fun tintedTodayCardsKeepTheSameCoverageAsOtherTodayCards() {
        for (dark in listOf(false, true)) {
            val base = AppleGlassPanel.TODAY.tint(dark)
            val tinted = AppleGlassPanel.TODAY.tint(dark, Color(0xFFF4907A))
            assertNotEquals(base, tinted)
            assertEquals(base.alpha, tinted.alpha, 0.001f)
        }
    }

    @Test
    fun selectedDockLabelsStayReadableOverRepresentativeLightAndDarkContent() {
        for ((dark, background) in listOf(
            false to Color(0xFFC6D7EA),
            true to Color(0xFF3D5571),
        )) {
            val foreground = AppleGlassPanel.DOCK.selectedContent(dark)
            val glass = AppleGlassPanel.DOCK.tint(dark).compositeOver(background)
            val contrast = (maxOf(foreground.luminance(), glass.luminance()) + 0.05f) /
                (minOf(foreground.luminance(), glass.luminance()) + 0.05f)
            assertTrue("selected tab contrast: $contrast (dark=$dark)", contrast >= 4.5f)
        }
    }
}
