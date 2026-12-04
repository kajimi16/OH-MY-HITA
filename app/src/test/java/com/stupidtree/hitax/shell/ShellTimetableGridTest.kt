package com.stupidtree.hitax.shell

import com.stupidtree.hitax.data.model.timetable.EventItem
import java.sql.Timestamp
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTimetableGridTest {
    @Test
    fun adjacentAndInvalidEventsNeverBecomeConflicts() {
        val groups = groupTimetableIntervals(
            listOf(GridInterval(70, 90, "later"), GridInterval(20, 70, "first"), GridInterval(60, 60, "invalid")),
        )
        assertEquals(listOf(GridGroup(20, 70, listOf("first")), GridGroup(70, 90, listOf("later"))), groups)
    }

    @Test
    fun overlappingAndContainedEventsAreAllDiscoverable() {
        val groups = groupTimetableIntervals(
            listOf(GridInterval(45, 70, "partial"), GridInterval(20, 60, "first"), GridInterval(30, 40, "contained")),
        )
        assertEquals(listOf(GridGroup(20, 70, listOf("first", "contained", "partial"))), groups)
    }

    @Test
    fun simultaneousAndChainOverlapsGroupWithoutSwallowingAdjacentEvents() {
        val groups = groupTimetableIntervals(
            listOf(GridInterval(10, 25, "first"), GridInterval(10, 25, "same"), GridInterval(23, 35, "chain"),
                GridInterval(30, 40, "fourth"), GridInterval(40, 50, "other")),
        )
        assertEquals(listOf("first", "same", "chain", "fourth"), groups[0].values)
        assertEquals(listOf("other"), groups[1].values)
    }

    @Test
    fun multiDayCourseIsClippedToTheVisiblePartOfEachDay() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 1, 4)
        val event = EventItem().apply {
            from = Timestamp(day.atTime(21, 50).atZone(zone).toInstant().toEpochMilli())
            to = Timestamp(day.plusDays(1).atTime(8, 10).atZone(zone).toInstant().toEpochMilli())
        }
        assertEquals(listOf(GridInterval(21 * 60 + 50, 22 * 60, event)), timetableDayIntervals(listOf(event), day, zone))
        assertEquals(listOf(GridInterval(8 * 60, 8 * 60 + 10, event)), timetableDayIntervals(listOf(event), day.plusDays(1), zone))
        assertTrue(timetableDayIntervals(listOf(event), day.plusDays(2), zone).isEmpty())
    }

    @Test
    fun swipesUseRelativeWidthAndNeverAccumulateAtBounds() {
        var week = 1
        repeat(4) { week = WeekGridSwipe.targetWeek(week, 20, 120f, 400f) }
        assertEquals(1, week)
        assertEquals(2, WeekGridSwipe.targetWeek(week, 20, -120f, 400f))
        assertEquals(20, WeekGridSwipe.targetWeek(20, 20, -120f, 400f))
        assertEquals(4, WeekGridSwipe.targetWeek(5, 20, 120f, 400f))
        assertEquals(5, WeekGridSwipe.targetWeek(5, 20, 40f, 400f))
        assertEquals(5, WeekGridSwipe.targetWeek(5, 20, -80f, 0f))
        assertTrue(WeekGridSwipe.translation(1, 20, 300f, 400f) <
            WeekGridSwipe.translation(2, 20, 300f, 400f))
    }

    @Test
    fun weekDateAndBoundsFollowLocalCalendarAcrossDst() {
        val zone = ZoneId.of("America/New_York")
        val startDay = LocalDate.of(2026, 3, 2)
        val start = startDay.atStartOfDay(zone).toInstant().toEpochMilli()
        val last = startDay.plusDays(13).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(2, lastTimetableWeek(start, last, zone))
        assertEquals(startDay.plusWeeks(1), timetableStartDate(start, 2, zone))
    }
}
