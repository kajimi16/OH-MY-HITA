package com.stupidtree.hita.resolver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionRangeTest {

    private fun matches(range: String, version: String): Boolean {
        val parsed = VersionRange.parse(range).getOrThrow()
        return parsed.contains(SemVer.parse(version)!!)
    }

    @Test
    fun anyMatchesEverythingIncludingLegacyAndPrerelease() {
        assertTrue(matches("*", "0.0.0"))
        assertTrue(matches("*", "1.0.0-beta.1"))
        assertTrue(VersionRange.parse("*").getOrThrow().isAny())
    }

    @Test
    fun exactAndComparisons() {
        assertTrue(matches("1.2.3", "1.2.3"))
        assertTrue(matches("=1.2.3", "1.2.3"))
        assertFalse(matches("1.2.3", "1.2.4"))
        assertTrue(matches(">=1.2", "1.2.9"))
        assertFalse(matches(">1.2.0", "1.2.0"))
        assertTrue(matches("<=1.2.0", "1.2.0"))
        assertFalse(matches("<1.2.0", "1.2.0"))
    }

    @Test
    fun caretRespectsZeroMajor() {
        assertTrue(matches("^1.2.3", "1.9.0"))
        assertFalse(matches("^1.2.3", "2.0.0"))
        assertTrue(matches("^0.2.3", "0.2.9"))
        assertFalse(matches("^0.2.3", "0.3.0"))
        assertTrue(matches("^0.0.3", "0.0.3"))
        assertFalse(matches("^0.0.3", "0.0.4"))
    }

    @Test
    fun tildeLocksMinor() {
        assertTrue(matches("~1.2.3", "1.2.99"))
        assertFalse(matches("~1.2.3", "1.3.0"))
    }

    @Test
    fun intersectionAndUnion() {
        assertTrue(matches(">=1.2 <1.4", "1.3.9"))
        assertFalse(matches(">=1.2 <1.4", "1.4.0"))
        assertTrue(matches(">=1 <2 || >=3", "3.5.0"))
        assertTrue(matches(">=1 <2 || >=3", "1.0.0"))
        assertFalse(matches(">=1 <2 || >=3", "2.5.0"))
    }

    @Test
    fun prereleaseRequiresExplicitBoundary() {
        assertFalse(matches(">=1.0.0", "1.0.0-beta.2"))
        assertFalse(matches("^1.0.0", "1.1.0-beta.1"))
        assertTrue(matches(">=1.0.0-beta.1 <1.0.0", "1.0.0-beta.2"))
        assertFalse(matches(">=1.0.0-beta.1 <1.0.0", "1.1.0-beta.1"))
    }

    @Test
    fun invalidRangesFail() {
        listOf("", ">=", "abc", "1.x", ">=1.2.3 <", "||").forEach { text ->
            assertTrue("should fail: $text", VersionRange.parse(text).isFailure)
        }
    }

    @Test
    fun legacyVersionsOnlyMatchAny() {
        val legacy = SemVer.LEGACY
        assertTrue(VersionRange.parse("*").getOrThrow().contains(legacy))
        assertFalse(VersionRange.parse(">=0.0.1").getOrThrow().contains(legacy))
    }
}
