package com.stupidtree.hita.desktop

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.desktop.data.DesktopReminderSilence
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private const val MINUTE_MILLIS = 60_000L
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val futureFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")

internal data class CourseReminderKey(val id: String, val startMillis: Long)

internal data class UpcomingCourse(val event: EventDto, val minutesRemaining: Long) {
    fun description(now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val here = Instant.ofEpochMilli(now).atZone(zone)
        val start = Instant.ofEpochMilli(event.from).atZone(zone)
        val days = ChronoUnit.DAYS.between(here.toLocalDate(), start.toLocalDate())
        val whenText = when (days) {
            0L -> "${start.format(timeFormat)} · ${minutesRemaining} 分钟后"
            1L -> "明天 ${start.format(timeFormat)}"
            else -> start.format(futureFormat)
        }
        return "${event.name} · $whenText"
    }
}

/** 托盘只显示当天剩余课程，跨午夜的未来课程由主界面继续显示。 */
internal fun UpcomingCourse.trayDescription(now: Long, zone: ZoneId): String? {
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    if (Instant.ofEpochMilli(event.from).atZone(zone).toLocalDate() != date) return null
    val room = event.place?.trim()?.takeIf(String::isNotEmpty)?.let { " @ $it" }.orEmpty()
    return "$minutesRemaining 分钟后 · ${event.name}$room"
}

/** 半开区间 [起点, 终点)，用当前时区的墙钟；周末按当前本地日期判断。 */
internal fun isReminderMuted(now: ZonedDateTime, silence: DesktopReminderSilence): Boolean {
    if (silence.muteWeekends && now.dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) return true
    val start = silence.start ?: return false
    val end = silence.end ?: return false
    val time = now.toLocalTime()
    return when {
        start < end -> time >= start && time < end
        start > end -> time >= start || time < end
        else -> false
    }
}

// 课表变化时才排序；每次时钟唤醒从首个未来时间开始读取，不遍历历史课程。
internal class CourseReminderTimeline(events: List<EventDto>) {
    private val sorted = events.asSequence()
        .filter { it.from > 0 && it.to > it.from }
        .sortedWith(compareBy(EventDto::from, EventDto::id))
        .toList()

    private fun firstAfter(now: Long): Int {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid].from <= now) low = mid + 1 else high = mid
        }
        return low
    }

    fun next(now: Long): UpcomingCourse? = sorted.getOrNull(firstAfter(now))?.let {
        val delta = it.from - now
        UpcomingCourse(it, (delta - 1L) / MINUTE_MILLIS + 1L)
    }

    fun due(now: Long, leadMinutes: Int): Sequence<EventDto> =
        if (leadMinutes <= 0) emptySequence() else sorted.subList(firstAfter(now), sorted.size).asSequence()
            .takeWhile { it.from - now <= leadMinutes * MINUTE_MILLIS }
}

/** 一个提醒窗口中，同一 occurrence 仅尝试一次；同 ID 的下一次课可重新提醒。 */
internal class CourseReminderDispatcher {
    private val attempted = mutableSetOf<CourseReminderKey>()

    fun dispatch(
        timeline: CourseReminderTimeline,
        now: Long,
        leadMinutes: Int,
        muted: Boolean = false,
        send: (EventDto) -> Unit,
    ) {
        // 静音不是一次发送；若静音结束时课程仍未开始且在提醒窗口内，允许提醒。
        if (muted) return
        // 保留一段时间，应对机器睡眠或小幅向后校时；不随历史课程数无限累积。
        attempted.removeAll { it.startMillis < now - 24L * 60L * MINUTE_MILLIS }
        for (event in timeline.due(now, leadMinutes)) {
            if (attempted.add(CourseReminderKey(event.id, event.from))) send(event)
        }
    }
}
