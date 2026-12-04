package com.stupidtree.hitax.widget

import com.stupidtree.hitax.data.model.timetable.EventItem
import java.sql.Timestamp
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class TimetableWidgetModelTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = Instant.parse("2026-01-05T02:00:00Z").toEpochMilli()

    private fun course(name: String, from: Int, to: Int, kind: EventItem.TYPE = EventItem.TYPE.CLASS) =
        EventItem().apply {
            id = name
            this.name = name
            type = kind
            this.from = Timestamp(now + from * 60_000L)
            this.to = Timestamp(now + to * 60_000L)
        }

    @Test
    fun keepsOnlyRemainingClassesInDateOrderAndShowsCurrent() {
        val events = listOf(
            course("later", 60, 115), course("finished", -60, 0),
            course("now", 0, 35), course("another day", 1500, 1530),
            course("appointment", 3, 60, EventItem.TYPE.OTHER), course("invalid", 3, 2),
        )
        val view = todayWidgetSchedule(events, now, zone)
        assertEquals(listOf("now", "later"), view.rows.map { it.name })
        assertEquals("now", view.focus?.name)
        assertTrue(view.inProgress)
        assertEquals(now + 35 * 60_000, view.refreshAtMillis)
    }

    @Test
    fun choosesNearestUpcomingAndRoundsRemainingMinutesUp() {
        val target = course("next", 1, 60)
        val view = todayWidgetSchedule(listOf(course("later", 80, 90), target, target), now + 1, zone)
        assertFalse(view.inProgress)
        assertSame(target, view.focus)
        assertEquals(2, view.rows.size)
        assertEquals(1L, widgetMinutesUntil(target.from.time, now + 1))
        assertEquals(0L, widgetMinutesUntil(target.from.time, now + 60_001))
        assertEquals(target.from.time, view.refreshAtMillis)
    }

    @Test
    fun emptyScheduleRefreshesAtLocalMidnightEvenAcrossDst() {
        val dst = ZoneId.of("America/New_York")
        val instant = Instant.parse("2026-03-08T11:00:00Z").toEpochMilli()
        val (start, end) = todayWidgetBounds(instant, dst)
        assertEquals(23 * 60 * 60_000L, end - start)
        val view = todayWidgetSchedule(emptyList(), instant, dst)
        assertEquals(end, view.refreshAtMillis)
        assertNull(view.focus)
    }

    @Test
    fun oldPluginDefaultsAndMalformedSettingsStaySafe() {
        assertEquals(WidgetSettings("sample"), WidgetSettings.decode("sample", null, 7))
        assertEquals(WidgetSettings(null), WidgetSettings.decode(" ", "unknown", 100))
        assertEquals(WidgetSettings(WidgetSettings.TODAY, WidgetTheme.GLASS, 40),
            WidgetSettings.decode(WidgetSettings.TODAY, "GLASS", 40))
    }

    @Test
    fun removalKeysAffectExactlyOneInstanceAndKeepLegacySourceKey() {
        val first = WidgetSettings.keys(1)
        val second = WidgetSettings.keys(12)
        assertEquals("widget_1", first.first())
        assertEquals(3, first.distinct().size)
        val all = (first + second).associateWith { "persisted" }.toMutableMap()
        first.forEach(all::remove)
        assertEquals(second.toSet(), all.keys)
    }

    @Test
    fun resizedWidgetReservesHeaderAndGrowsRowsWithHeight() {
        assertEquals(1, widgetRowLimit(110, 1f, countdown = true))
        assertTrue(widgetRowLimit(190, 1f, true) > widgetRowLimit(110, 1f, true))
        assertEquals(0, widgetRowLimit(110, 2f, countdown = true))
        assertEquals(8, widgetRowLimit(10_000, 1f, countdown = false))
    }
}
