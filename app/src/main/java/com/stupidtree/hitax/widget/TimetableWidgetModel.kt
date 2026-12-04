package com.stupidtree.hitax.widget

import com.stupidtree.hitax.data.model.timetable.EventItem
import java.time.Instant
import java.time.ZoneId

/** 每个实例独立设置；source 沿用旧的插件 ID 存储。 */
internal data class WidgetSettings(
    val source: String?,
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val opacity: Int = 100,
) {
    companion object {
        const val TODAY = "@host/today"
        val opacities = listOf(0, 40, 70, 100)

        fun decode(source: String?, theme: String?, opacity: Int) = WidgetSettings(
            source?.takeIf { it.isNotBlank() },
            WidgetTheme.entries.firstOrNull { it.name == theme } ?: WidgetTheme.SYSTEM,
            opacity.takeIf { it in opacities } ?: 100,
        )

        fun keys(id: Int) = listOf("widget_$id", "widget_${id}_theme", "widget_${id}_opacity")
    }
}

internal enum class WidgetTheme { SYSTEM, LIGHT, DARK, GLASS }

internal data class TodayWidgetSchedule(
    val rows: List<EventItem>,
    val focus: EventItem?,
    val inProgress: Boolean,
    val refreshAtMillis: Long,
)

/** 同一时间点、时区与半开区间用于查询及展示，避免午夜与夏令时边界漂移。 */
internal fun todayWidgetBounds(now: Long, zone: ZoneId): Pair<Long, Long> {
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return date.atStartOfDay(zone).toInstant().toEpochMilli() to
        date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

internal fun todayWidgetSchedule(
    courses: List<EventItem>,
    now: Long,
    zone: ZoneId,
): TodayWidgetSchedule {
    val (start, end) = todayWidgetBounds(now, zone)
    val remaining = courses.asSequence()
        .filter { it.type == EventItem.TYPE.CLASS && it.from.time < end && it.to.time > start }
        .filter { it.to.time > now && it.from.time < it.to.time }
        .sortedWith(compareBy({ it.from.time }, { it.to.time }, { it.id }))
        .distinctBy { listOf(it.name, it.from.time, it.to.time, it.place.orEmpty()) }
        .toList()
    val current = remaining.firstOrNull { it.from.time <= now }
    val focus = current ?: remaining.firstOrNull()
    val boundary = remaining.flatMap { listOf(it.from.time, it.to.time) }
        .filter { it > now }.minOrNull() ?: end
    return TodayWidgetSchedule(remaining, focus, current != null, minOf(boundary, end))
}

internal fun widgetMinutesUntil(start: Long, now: Long): Long =
    ((start - now).coerceAtLeast(0) + 59_999) / 60_000

/** Compact slots still show the headline and countdown, even with enlarged text. */
internal fun widgetRowLimit(heightDp: Int, fontScale: Float, countdown: Boolean): Int {
    val scale = fontScale.coerceAtLeast(1f)
    val headingDp = if (countdown) 82 else 60
    return ((heightDp.coerceAtLeast(0) - headingDp * scale) / (23 * scale))
        .toInt().coerceIn(0, 8)
}
