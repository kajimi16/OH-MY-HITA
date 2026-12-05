package com.stupidtree.hita.desktop

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.desktop.data.DesktopReminderSilence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class DesktopReminderTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = ZonedDateTime.of(2026, 12, 2, 23, 55, 0, 0, zone).toInstant().toEpochMilli()
    private val minute = 60_000L

    private fun course(id: String, start: Long, end: Long = start + 45 * minute) =
        EventDto(id = id, name = "课程 $id", type = "COM_A", from = start, to = end)

    @Test
    fun nextCourseSkipsOngoingPastAndMalformedEvents() {
        val next = course("next", now + 3 * minute + 1)
        val timeline = CourseReminderTimeline(listOf(
            course("past", now - minute), course("at-start", now), next,
            course("later", now + 7 * minute), course("invalid", now + minute, now),
        ))
        assertEquals(next, timeline.next(now)?.event)
        assertEquals(4L, timeline.next(now)?.minutesRemaining)
        assertEquals("课程 next · 23:58 · 4 分钟后", timeline.next(now)?.description(now, zone))
        assertNull(timeline.next(now + 7 * minute))
    }

    @Test
    fun tomorrowUsesTheLocalDateEvenWhenOnlyMinutesAway() {
        val timeline = CourseReminderTimeline(listOf(course("tomorrow", now + 7 * minute)))
        assertEquals("课程 tomorrow · 明天 00:02", timeline.next(now)?.description(now, zone))
    }

    @Test
    fun leadBoundaryIncludesStartMinusLeadButNeverAfterCourseStarts() {
        val atBoundary = course("boundary", now + 5 * minute)
        val timeline = CourseReminderTimeline(listOf(
            atBoundary, course("too-soon", now), course("later", atBoundary.from + 1),
        ))
        assertEquals(listOf(atBoundary), timeline.due(now, 5).toList())
        assertTrue(timeline.due(now, 0).none())
        assertTrue(timeline.due(now + 6 * minute, 5).none())
    }

    @Test
    fun remindersDeduplicateWhileAllowingOtherCoursesAtTheSameTimeAndFutureOccurrences() {
        val start = now + minute
        val repeated = course("a", start)
        val atSameTime = course("b", start)
        val nextDay = course("a", start + 24 * 60 * minute)
        val timeline = CourseReminderTimeline(listOf(repeated, atSameTime, repeated, nextDay))
        val sent = mutableListOf<EventDto>()
        val dispatcher = CourseReminderDispatcher()

        dispatcher.dispatch(timeline, now, 1) { sent.add(it) }
        dispatcher.dispatch(timeline, now + 5000, 10) { sent.add(it) }
        dispatcher.dispatch(timeline, nextDay.from - 30_000, 1) { sent.add(it) }

        assertEquals(listOf(repeated, atSameTime, nextDay), sent)
    }

    @Test
    fun trayShowsDayLocalCountdownAndRoomButNotTomorrow() {
        val next = course("next", now + 3 * minute + 1).copy(place = " T2-201 ")
        val tomorrow = course("tomorrow", now + 7 * minute)
        val timeline = CourseReminderTimeline(listOf(next, tomorrow))
        assertEquals("4 分钟后 · 课程 next @ T2-201", timeline.next(now)?.trayDescription(now, zone))
        val after = now + 3 * minute + 1
        assertNull(timeline.next(after)?.trayDescription(after, zone))
        val afterMidnight = now + 5 * minute
        assertEquals("2 分钟后 · 课程 tomorrow", timeline.next(afterMidnight)?.trayDescription(afterMidnight, zone))
    }

    @Test
    fun overnightQuietHoursIncludeStartAndExcludeEnd() {
        val policy = DesktopReminderSilence(LocalTime.of(23, 0), LocalTime.of(7, 0))
        fun at(day: Int, hour: Int, minute: Int, second: Int = 0) =
            ZonedDateTime.of(2026, 12, day, hour, minute, second, 0, zone)
        assertFalse(isReminderMuted(at(2, 22, 59, 59), policy))
        assertTrue(isReminderMuted(at(2, 23, 0), policy))
        assertTrue(isReminderMuted(at(3, 0, 0), policy))
        assertTrue(isReminderMuted(at(3, 6, 59, 59), policy))
        assertFalse(isReminderMuted(at(3, 7, 0), policy))
    }

    @Test
    fun sameDayRangeAndWeekendsAreIndependent() {
        val weekday = ZonedDateTime.of(2026, 12, 4, 13, 0, 0, 0, zone) // Friday
        val policy = DesktopReminderSilence(LocalTime.of(13, 0), LocalTime.of(14, 30), muteWeekends = true)
        assertFalse(isReminderMuted(weekday.minusNanos(1), policy))
        assertTrue(isReminderMuted(weekday, policy))
        assertFalse(isReminderMuted(weekday.plusMinutes(90), policy))
        assertTrue(isReminderMuted(weekday.plusDays(1).withHour(9), policy))
        assertTrue(isReminderMuted(weekday.plusDays(2).withHour(20), policy))
        assertFalse(isReminderMuted(weekday.plusDays(3).withHour(9), policy))
        assertFalse(isReminderMuted(weekday, DesktopReminderSilence(policy.start, policy.start)))
        assertFalse(isReminderMuted(weekday, DesktopReminderSilence(start = policy.start)))
    }

    @Test
    fun silenceSkipsNotificationsWithoutConsumingFutureEligibleOnes() {
        val afterQuiet = course("after", now + 5 * minute)
        val duringQuiet = course("during", now + minute)
        val timeline = CourseReminderTimeline(listOf(afterQuiet, duringQuiet))
        val sent = mutableListOf<EventDto>()
        val dispatcher = CourseReminderDispatcher()
        dispatcher.dispatch(timeline, now, 10, muted = true) { sent.add(it) }
        assertTrue(sent.isEmpty())
        dispatcher.dispatch(timeline, now + 2 * minute, 10) { sent.add(it) }
        dispatcher.dispatch(timeline, now + 3 * minute, 10) { sent.add(it) }
        assertEquals(listOf(afterQuiet), sent)
    }

    @Test
    fun closeNeverHidesTheOnlyWindowWithoutAnInstalledTray() {
        assertTrue(shouldHideToTray(closeToTray = true, trayInstalled = true))
        assertFalse(shouldHideToTray(closeToTray = true, trayInstalled = false))
        assertFalse(shouldHideToTray(closeToTray = false, trayInstalled = true))
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            assertNull(DesktopCourseTray.install({}, {}))
        }
    }
}
