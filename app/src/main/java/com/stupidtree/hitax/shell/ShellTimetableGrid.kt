package com.stupidtree.hitax.shell

import com.stupidtree.hitax.data.model.timetable.EventItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

internal const val GRID_START_MINUTE = 8 * 60
internal const val GRID_END_MINUTE = 22 * 60

internal data class GridInterval<T>(val start: Int, val end: Int, val value: T)
internal data class GridGroup<T>(val start: Int, val end: Int, val values: List<T>)

/** 半开区间：连续但不重叠不算冲突；链式重叠归在同一个可展开的冲突组。 */
internal fun <T> groupTimetableIntervals(intervals: List<GridInterval<T>>): List<GridGroup<T>> {
    val sorted = intervals.filter { it.start < it.end }.sortedWith(compareBy({ it.start }, { it.end }))
    val groups = mutableListOf<GridGroup<T>>()
    var start = 0
    var end = 0
    var values = mutableListOf<T>()
    for (interval in sorted) {
        if (values.isNotEmpty() && interval.start >= end) {
            groups += GridGroup(start, end, values.toList())
            values = mutableListOf()
        }
        if (values.isEmpty()) {
            start = interval.start
            end = interval.end
        } else {
            end = maxOf(end, interval.end)
        }
        values += interval.value
    }
    if (values.isNotEmpty()) groups += GridGroup(start, end, values.toList())
    return groups
}

/** 跨日课程按每一日可见时段取片段，避免用结束时间的「钟点」误算负长度。 */
internal fun timetableDayIntervals(events: List<EventItem>, date: LocalDate, zone: ZoneId): List<GridInterval<EventItem>> {
    val contentStart = date.atTime(GRID_START_MINUTE / 60, 0).atZone(zone).toInstant().toEpochMilli()
    val contentEnd = date.atTime(GRID_END_MINUTE / 60, 0).atZone(zone).toInstant().toEpochMilli()
    fun minute(epochMillis: Long): Int {
        val local = Instant.ofEpochMilli(epochMillis).atZone(zone)
        return local.hour * 60 + local.minute
    }
    return events.mapNotNull { event ->
        val from = maxOf(event.from.time, contentStart)
        val to = minOf(event.to.time, contentEnd)
        if (from >= to) null else {
            val first = minute(from)
            val last = (minute(to - 1) + 1).coerceIn(first + 1, GRID_END_MINUTE)
            GridInterval(first, last, event)
        }
    }
}

internal object WeekGridSwipe {
    /** A bounded weekly viewport; no accumulated negative offset at week one. */
    fun targetWeek(week: Int, lastWeek: Int, deltaX: Float, widthPx: Float): Int {
        if (widthPx <= 0 || abs(deltaX) < widthPx * 0.20f) return week
        val step = if (deltaX < 0) 1 else -1
        return (week + step).coerceIn(1, lastWeek.coerceAtLeast(1))
    }

    /** Keep the foreground legible during a short drag at the edge and snap it back. */
    fun translation(week: Int, lastWeek: Int, deltaX: Float, widthPx: Float): Float =
        if ((deltaX > 0 && week <= 1) || (deltaX < 0 && week >= lastWeek)) {
            TabSwipe.rubberBand(deltaX, widthPx)
        } else {
            (deltaX * 0.28f).coerceIn(-widthPx * 0.12f, widthPx * 0.12f)
        }
}

internal fun timetableStartDate(start: Long, week: Int, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(start).atZone(zone).toLocalDate().plusWeeks((week - 1).toLong())

internal fun lastTimetableWeek(start: Long, end: Long, zone: ZoneId): Int {
    if (end <= start) return 52 // No term end: allow browsing without unbounded state.
    val days = java.time.temporal.ChronoUnit.DAYS.between(
        timetableStartDate(start, 1, zone), timetableStartDate(end, 1, zone),
    )
    return (days / 7 + 1).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
}
