package com.stupidtree.hitax.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingIntroLayoutTest {

    @Test
    fun introContentIncludesAllThreeFeaturesAndCompleteThirdLineCopy() {
        assertEquals(3, OnboardingIntroContent.FEATURES.size)
        val third = OnboardingIntroContent.FEATURES[2]
        assertEquals("switchable", third.id)
        assertEquals("随时切换", third.title)
        assertEquals("换一个整合包就是换一种用法，不改数据。", third.body)
        assertTrue(OnboardingIntroContent.LEAD_BODY.isNotBlank())
        assertTrue(OnboardingIntroContent.FOOTER_HINT.isNotBlank())
    }

    @Test
    fun standardViewportFitsBaselineContentWithoutClippingThirdRow() {
        val spec = OnboardingIntroLayoutSpec.forViewport(
            availableWidthDp = 412f,
            availableHeightDp = 760f,
            fontScale = 1.0f,
        )

        assertFalse(spec.compact)
        assertEquals(Int.MAX_VALUE, spec.maxCopyLines)
        assertTrue(
            "Baseline content height (${spec.estimatedBaselineContentHeightDp()}dp) should fit standard Android 16 viewport",
            spec.estimatedBaselineContentHeightDp() <= 720,
        )
    }

    @Test
    fun compactViewportTightensHeroAndPaddingWithUnboundedLines() {
        val standard = OnboardingIntroLayoutSpec.forViewport(412f, 780f, 1.0f)
        val compact = OnboardingIntroLayoutSpec.forViewport(320f, 640f, 1.0f)

        assertTrue(compact.compact)
        assertTrue(compact.heroHeightDp < standard.heroHeightDp)
        assertTrue(compact.horizontalPaddingDp < standard.horizontalPaddingDp)
        assertEquals(Int.MAX_VALUE, compact.maxCopyLines)
        assertTrue(compact.estimatedBaselineContentHeightDp() < standard.estimatedBaselineContentHeightDp())
    }

    @Test
    fun largeFontScaleFurtherReducesDecorativeHeroAndNeverCapsCopyLines() {
        val compact = OnboardingIntroLayoutSpec.forViewport(360f, 700f, 1.0f)
        val large15 = OnboardingIntroLayoutSpec.forViewport(360f, 720f, 1.5f)
        val large20 = OnboardingIntroLayoutSpec.forViewport(320f, 640f, 2.0f)

        assertTrue(large15.compact)
        assertTrue(large20.compact)
        assertTrue(large15.heroHeightDp < compact.heroHeightDp)
        assertTrue(large20.horizontalPaddingDp <= large15.horizontalPaddingDp)
        assertEquals(Int.MAX_VALUE, large15.maxCopyLines)
        assertEquals(Int.MAX_VALUE, large20.maxCopyLines)
        assertTrue(large15.primaryButtonMinHeightDp >= 48)
        assertTrue(large20.secondaryButtonMinHeightDp >= 44)
    }
}
