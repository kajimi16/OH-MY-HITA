package com.stupidtree.hita.desktop

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.PriorityQueue
import kotlin.math.ceil
import kotlin.math.floor

internal data class WeekCourseCard(
    val event: EventDto,
    val date: LocalDate,
    val startMinute: Double,
    val endMinute: Double,
    val columnIndex: Int = 0,
    val columnCount: Int = 1,
)

internal data class WeekPeriodRow(val index: Int, val startMinute: Int, val endMinute: Int)

internal data class WeekCourseLayout(
    val days: List<LocalDate>,
    val cardsByDay: Map<LocalDate, List<WeekCourseCard>>,
    val periods: List<WeekPeriodRow>,
    val startMinute: Int,
    val endMinute: Int,
) {
    val maxColumns = cardsByDay.values.maxOfOrNull { cards ->
        cards.maxOfOrNull(WeekCourseCard::columnCount) ?: 1
    } ?: 1
}

/** 将日程按本地日期切段，横向只分栏真正相交的时间区间（终点不含）。 */
internal fun buildWeekCourseLayout(
    events: List<EventDto>,
    periods: List<TimePeriodDto>,
    week: WeekWindow,
    zone: ZoneId = ZoneId.systemDefault(),
): WeekCourseLayout {
    val first = Instant.ofEpochMilli(week.startMillis).atZone(zone).toLocalDate()
    val days = List(7) { first.plusDays(it.toLong()) }
    val candidates = events.filter { it.to > it.from && it.from > 0 && it.from < week.endMillis && it.to > week.startMillis }
    val cardsByDay = days.associateWith { date ->
        val midnight = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val nextMidnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        fun wallMinute(epoch: Long): Double {
            if (epoch <= midnight) return 0.0
            if (epoch >= nextMidnight) return 1440.0
            return Instant.ofEpochMilli(epoch).atZone(zone).toLocalTime().toNanoOfDay() / 60_000_000_000.0
        }
        packColumns(candidates.mapNotNull { event ->
            val from = maxOf(event.from, midnight)
            val to = minOf(event.to, nextMidnight)
            if (from >= to) return@mapNotNull null
            val start = wallMinute(from)
            val end = wallMinute(to)
            // 夏令时回拨可能让结束墙钟早于开始墙钟。此时用实际时长，并裁在当天内。
            WeekCourseCard(event, date, start, if (end > start) end else minOf(1440.0, start + (to - from) / 60_000.0))
        })
    }
    val rows = periods.mapIndexedNotNull { index, period ->
        val start = period.fromHour * 60 + period.fromMinute
        val end = period.toHour * 60 + period.toMinute
        if (start in 0..<end && end <= 1440) WeekPeriodRow(index, start, end) else null
    }
    val cards = cardsByDay.values.flatten()
    val start = minOf(
        rows.minOfOrNull(WeekPeriodRow::startMinute) ?: 480,
        cards.minOfOrNull { floor(it.startMinute / 30).toInt() * 30 } ?: 1440,
    )
    val end = maxOf(
        rows.maxOfOrNull(WeekPeriodRow::endMinute) ?: 1080,
        cards.maxOfOrNull { ceil(it.endMinute / 30).toInt() * 30 } ?: 0,
    )
    return WeekCourseLayout(days, cardsByDay, rows, start, end)
}

private data class ActiveColumn(val until: Double, val index: Int)

private fun packColumns(cards: List<WeekCourseCard>): List<WeekCourseCard> {
    val sorted = cards.sortedWith(compareBy(WeekCourseCard::startMinute, WeekCourseCard::endMinute, { it.event.id }))
    val active = PriorityQueue(compareBy(ActiveColumn::until, ActiveColumn::index))
    val available = PriorityQueue<Int>()
    val output = mutableListOf<WeekCourseCard>()
    var groupStart = 0
    var columnCount = 0

    fun finishGroup() {
        for (i in groupStart until output.size) output[i] = output[i].copy(columnCount = columnCount)
        groupStart = output.size
        available.clear()
        columnCount = 0
    }

    for (card in sorted) {
        while (active.peek()?.until?.let { it <= card.startMinute } == true) available.add(active.remove().index)
        if (active.isEmpty() && output.size > groupStart) finishGroup()
        val column = available.poll() ?: columnCount++
        active.add(ActiveColumn(card.endMinute, column))
        output.add(card.copy(columnIndex = column))
    }
    finishGroup()
    return output
}
