package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityCatalogTest {

    private val catalog = CapabilityCatalog.DEFAULT

    @Test
    fun coreCapabilitiesMapToServices() {
        assertEquals(
            setOf("hita.timetable"),
            catalog.servicesOf(CapabilityId("hita.core.timetable")),
        )
        assertEquals(
            setOf("hita.eas.auth", "hita.eas.scores", "hita.eas.exams", "hita.eas.classrooms", "hita.eas.trainingPlan"),
            catalog.servicesOf(CapabilityId("hita.core.eas")),
        )
        assertEquals(setOf("hita.campus"), catalog.servicesOf(CapabilityId("hita.core.campus")))
        assertEquals(setOf("hita.todo"), catalog.servicesOf(CapabilityId("hita.core.todo")))
        assertEquals(setOf("hita.user.profile"), catalog.servicesOf(CapabilityId("hita.core.user")))
        assertEquals(setOf("hita.theta.feed"), catalog.servicesOf(CapabilityId("hita.core.theta")))
    }

    @Test
    fun hostCapabilitiesAreSatisfiedWithoutInstall() {
        assertTrue(catalog.isHostCapability(CapabilityId("hita.host.theme"), 15))
        assertTrue(catalog.isHostCapability(CapabilityId("hita.host.ui"), 15))
        assertFalse(catalog.isHostCapability(CapabilityId("hita.core.eas"), 15))
        assertEquals(setOf("hita.host.environment"), catalog.servicesOf(CapabilityId("hita.host.environment")))
    }

    @Test
    fun uiRoutesHaveNoServicesAndAreNotHost() {
        val route = CapabilityId("hita.ui.score")
        assertTrue(catalog.isRouteCapability(route))
        assertTrue(catalog.isKnown(route))
        assertTrue(catalog.servicesOf(route).isEmpty())
        assertFalse(catalog.isHostCapability(route, 15))
        assertFalse(catalog.isExclusive(route))
    }

    @Test
    fun reservedCapabilityHasNoProviderYet() {
        val def = catalog.definition(CapabilityId("hita.core.courseCatalog"))!!
        assertEquals(CapabilityOwner.NONE, def.owner)
        assertTrue(def.minHostApi <= 15)
    }

    @Test
    fun unknownCapabilityIsNotKnown() {
        assertNull(catalog.definition(CapabilityId("com.example.cap.foo")))
        assertFalse(catalog.isKnown(CapabilityId("com.example.cap.foo")))
    }

    @Test
    fun hostApiGateHidesNewerCapabilities() {
        val gated = CapabilityCatalog.DEFAULT
        assertTrue(gated.available(CapabilityId("hita.core.eas"), 15) != null)
        assertNull(gated.available(CapabilityId("hita.core.eas"), 13))
    }
}
