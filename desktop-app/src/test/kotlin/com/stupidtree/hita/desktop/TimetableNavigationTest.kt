package com.stupidtree.hita.desktop

import androidx.compose.ui.input.key.Key
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.TimetableBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TimetableNavigationTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun shiftWeeksCrossesMonthAndYearBoundaries() {
        val dec28 = millis(2026, 12, 29, 10, 0)
        val week = weekWindowAt(dec28, zone)
        assertEquals(millis(2026, 12, 28, 0, 0), week.startMillis)

        val next = week.shiftWeeks(1, zone)
        assertEquals(millis(2027, 1, 4, 0, 0), next.startMillis)

        val prev = next.shiftWeeks(-2, zone)
        assertEquals(millis(2026, 12, 21, 0, 0), prev.startMillis)
    }

    @Test
    fun weekRangeComputesTotalWeeksAndNumberMapping() {
        val bundle = sampleBundle(
            termStart = millis(2026, 9, 1, 0, 0),
            termEnd = millis(2026, 9, 21, 23, 0),
            events = listOf(sampleEvent(millis(2026, 9, 8, 8, 30), millis(2026, 9, 8, 9, 20))),
        )
        val range = weekRangeFor(bundle, zone)
        assertEquals(4, range.totalWeeks)
        assertEquals(millis(2026, 8, 31, 0, 0), range.firstWeek.startMillis)

        val week3 = range.weekForNumber(3, zone)
        assertEquals(millis(2026, 9, 14, 0, 0), week3.startMillis)
        assertEquals(3, range.weekNumberFor(week3, zone))
        assertEquals(0, range.weekNumberFor(range.firstWeek.shiftWeeks(-1, zone), zone))
    }

    @Test
    fun initialWeekPrefersTodayWhenInsideTermAndFallsBackToFirstEvent() {
        val bundle = sampleBundle(
            termStart = millis(2026, 9, 1, 0, 0),
            termEnd = millis(2026, 9, 20, 23, 0),
            events = listOf(sampleEvent(millis(2026, 9, 2, 8, 30), millis(2026, 9, 2, 9, 20))),
        )
        val inTerm = initialWeekFor(bundle, millis(2026, 9, 10, 14, 0), zone)
        assertEquals(millis(2026, 9, 7, 0, 0), inTerm.startMillis)

        val outOfTerm = initialWeekFor(bundle, millis(2026, 12, 3, 14, 0), zone)
        assertEquals(millis(2026, 8, 31, 0, 0), outOfTerm.startMillis)
    }

    @Test
    fun currentHighlightMarksTodayAndActivePeriodOnlyInsideCurrentWeek() {
        val periods = TimetableDefaults.periods()
        val week = weekWindowAt(millis(2026, 9, 1, 8, 0), zone)

        val wedInClass = currentHighlight(week, periods, millis(2026, 9, 2, 8, 45), zone)
        assertEquals(TodayHighlight(dayIndex = 2, periodIndex = 0), wedInClass)

        val wedBreak = currentHighlight(week, periods, millis(2026, 9, 2, 12, 30), zone)
        assertEquals(TodayHighlight(dayIndex = 2, periodIndex = null), wedBreak)

        val otherWeek = currentHighlight(week, periods, millis(2026, 9, 15, 8, 45), zone)
        assertNull(otherWeek)
    }

    @Test
    fun shortcutResolverRespectsModifiersAndActiveTab() {
        assertEquals(
            TimetableShortcutAction.PREV_WEEK,
            resolveShortcutAction(Key.DirectionLeft, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.NEXT_WEEK,
            resolveShortcutAction(Key.DirectionRight, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TODAY,
            resolveShortcutAction(Key.T, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.IMPORT_ICS,
            resolveShortcutAction(Key.I, true, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertNull(
            resolveShortcutAction(Key.DirectionLeft, false, false, false, false, DesktopConfig.TAB_PLUGINS),
        )
        assertEquals(
            TimetableShortcutAction.SWITCH_TAB_TIMETABLE,
            resolveShortcutAction(Key.One, true, false, false, false, DesktopConfig.TAB_PLUGINS),
        )
        assertEquals(
            TimetableShortcutAction.SWITCH_TAB_PLUGINS,
            resolveShortcutAction(Key.Two, false, true, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.SWITCH_TAB_TODAY,
            resolveShortcutAction(Key.Three, true, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_COMPACT_PIN,
            resolveShortcutAction(Key.P, true, false, false, true, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_COMPACT_PIN,
            resolveShortcutAction(Key.P, false, true, false, true, DesktopConfig.TAB_TODAY),
        )
        assertNull(
            resolveShortcutAction(Key.P, true, false, false, false, DesktopConfig.TAB_TODAY),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_SHORTCUT_HELP,
            resolveShortcutAction(Key.F1, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_SHORTCUT_HELP,
            resolveShortcutAction(Key.Slash, false, false, false, true, DesktopConfig.TAB_PLUGINS),
        )
        assertNull(
            resolveShortcutAction(Key.T, false, false, true, false, DesktopConfig.TAB_TIMETABLE),
        )
    }

    private fun sampleBundle(
        termStart: Long,
        termEnd: Long,
        events: List<EventDto>,
    ) = TimetableBundle(
        snapshot = TimetableSnapshotDto(
            schemaVersion = 1,
            timetables = listOf(
                TimetableDto(
                    id = "tt-1",
                    name = "测试学期",
                    startTime = termStart,
                    endTime = termEnd,
                    createdAt = 0L,
                    periods = TimetableDefaults.periods(),
                ),
            ),
        ),
        events = events,
    )

    private fun sampleEvent(from: Long, to: Long) = EventDto(
        id = "ev-$from",
        type = "CLASS",
        name = "高等数学",
        place = "A101",
        teacher = null,
        subjectId = "sub-1",
        timetableId = "tt-1",
        from = from,
        to = to,
        fromNumber = 1,
        lastNumber = 1,
        createdAt = 0L,
        color = 0,
    )

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
}
