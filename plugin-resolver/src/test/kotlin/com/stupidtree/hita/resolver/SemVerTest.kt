package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerTest {

    @Test
    fun parsesCoreSegmentsAndDefaults() {
        assertEquals(SemVer(1, 2, 3), SemVer.parse("1.2.3"))
        assertEquals(SemVer(0, 1, 0), SemVer.parse("0.1"))
        assertEquals(SemVer(1, 2, 0), SemVer.parse("v1.2"))
        assertEquals(SemVer(1, 2, 3, listOf("beta", "2")), SemVer.parse("1.2.3-beta.2"))
        assertEquals(SemVer(1, 2, 3), SemVer.parse("1.2.3+build.7"))
        assertEquals(SemVer(1, 2, 3, listOf("rc", "1")), SemVer.parse("1.2.3-rc.1+build.7"))
    }

    @Test
    fun rejectsUnparseableVersions() {
        assertNull(SemVer.parse(""))
        assertNull(SemVer.parse("abc"))
        assertNull(SemVer.parse("1..2"))
        assertNull(SemVer.parse("1.2.3-"))
        assertNull(SemVer.parse("-1.0.0"))
    }

    @Test
    fun comparesNumericSegments() {
        assertTrue(SemVer.parse("0.1")!!.compareTo(SemVer.parse("0.1.0")!!) == 0)
        assertTrue(SemVer.parse("1.10.0")!! > SemVer.parse("1.9.9")!!)
        assertTrue(SemVer.parse("2.0.0")!! > SemVer.parse("1.99.99")!!)
    }

    @Test
    fun prereleaseOrdering() {
        val beta1 = SemVer.parse("1.0.0-beta.1")!!
        val beta2 = SemVer.parse("1.0.0-beta.2")!!
        val beta10 = SemVer.parse("1.0.0-beta.10")!!
        val release = SemVer.parse("1.0.0")!!
        assertTrue(beta1 < beta2)
        assertTrue(beta2 < beta10)
        assertTrue(beta10 < release)
        assertTrue(SemVer.parse("1.0.0-alpha")!! < SemVer.parse("1.0.0-beta")!!)
        assertTrue(SemVer.parse("1.0.0-alpha.1")!! < SemVer.parse("1.0.0-alpha.a")!!)
    }
}
