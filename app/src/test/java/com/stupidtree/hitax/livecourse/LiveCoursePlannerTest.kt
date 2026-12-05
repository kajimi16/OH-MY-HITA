package com.stupidtree.hitax.livecourse

import org.junit.Assert.*
import org.junit.Test

class LiveCoursePlannerTest {
    private val base = 1_800_000_000_000L
    private val defaults = LiveCourseOptions()
    private fun course(id: String, starts: Long, ends: Long, owner: String? = LIVE_UI_PLUGIN_ID) =
        LiveCourseOccurrence(owner, id, "Synthetic class " + id, "", "", base + starts * MINUTE_MS, base + ends * MINUTE_MS, 5)
    private fun plan(items: List<LiveCourseOccurrence>, minute: Long, options: LiveCourseOptions = defaults) =
        planLiveCourses(items, options, base + minute * MINUTE_MS)

    @Test fun lifecycleUsesExplicitBoundariesAndProgress() {
        val items = listOf(course("a", 10, 30))
        assertNull(plan(items, 4).state)
        assertEquals(base + 5 * MINUTE_MS, plan(items, 4).next)
        val before = plan(items, 5).state!!
        assertEquals(LiveCoursePhase.BEFORE, before.phase)
        assertEquals(base + 10 * MINUTE_MS, before.deadline)
        assertEquals(0, before.progress)
        assertEquals(LiveCoursePhase.IN_PROGRESS, plan(items, 10).state?.phase)
        assertEquals(50, plan(items, 20).state?.progress)
        assertEquals(LiveCoursePhase.ENDING, plan(items, 27).state?.phase)
        assertNull(plan(items, 30).state)
        assertNull(plan(items, 30).next)
    }

    @Test fun adjacentClassWinsAtBoundaryEvenWhenEndedCardsAreKept() {
        val items = listOf(course("first", 10, 30), course("second", 30, 50))
        val settings = defaults.copy(autoDismiss = false)
        assertEquals("first", plan(items, 29, settings).state?.occurrence?.id)
        val boundary = plan(items, 30, settings).state!!
        assertEquals("second", boundary.occurrence.id)
        assertEquals(LiveCoursePhase.IN_PROGRESS, boundary.phase)
        assertEquals(LiveCoursePhase.ENDED, plan(items, 50, settings).state?.phase)
        assertNull(plan(items, 55, settings).state)
    }

    @Test fun regularOptInAndPluginDedupePreservePlaceWithoutDuplicatingNotifications() {
        val regular = course("a", 10, 30, null).copy(place = "Demo room")
        val manual = course("a", 10, 30)
        assertNull(plan(listOf(regular), 10).state)
        val result = plan(listOf(regular, manual, manual), 10, defaults.copy(includeRegular = true))
        assertEquals(LIVE_UI_PLUGIN_ID, result.state?.occurrence?.owner)
        assertEquals("Demo room", result.state?.occurrence?.place)
        assertEquals(LiveCoursePlan(null, null), plan(listOf(manual), 10, defaults.copy(enabled = false)))
    }

    @Test fun explicitLeadOverridesLiveUiButNotOtherPlugins() {
        val changed = defaults.copy(leadOverride = 15)
        val live = course("a", 20, 30)
        val other = course("b", 20, 30, "other.plugin")
        assertNull(plan(listOf(live), 10).state)
        assertEquals(LiveCoursePhase.BEFORE, plan(listOf(live), 10, changed).state?.phase)
        assertNull(plan(listOf(other), 10, changed).state)
        assertEquals(60, normalizeLead(1_000))
        assertEquals(0, normalizeLead(-1))
    }

    @Test fun expiredInvalidAndReplacedEventsDoNotResurfaceOnRecovery() {
        val old = course("x", -60, -30)
        val moved = course("x", 40, 60)
        val malformed = course("bad", 30, 20)
        val restored = plan(listOf(old, moved, malformed), 31)
        assertNull(restored.state)
        assertEquals(base + 35 * MINUTE_MS, restored.next)
    }
}
