package com.stupidtree.hitax.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingPresetHandoffTest {
    @Test fun onlyCommittedApplyRequestsFreshShell() {
        assertTrue(isAppliedOnboardingPreset("fixture-preset", "fixture-preset"))
        assertFalse(isAppliedOnboardingPreset(null, "fixture-preset"))
        assertFalse(isAppliedOnboardingPreset("", ""))
        assertFalse(isAppliedOnboardingPreset("fixture-preset", "different-preset"))
        assertFalse(isAppliedOnboardingPreset("fixture-preset", null))
    }

    @Test fun clippedAndMissingSelectionAreScrolledIntoView() {
        assertFalse(presetNeedsScroll(12, 100, -4, 112))
        assertTrue(presetNeedsScroll(12, 101, -4, 112))
        assertTrue(presetNeedsScroll(-7, 70, -4, 112))
        assertTrue(presetNeedsScroll(null, null, -4, 112))
    }
}
