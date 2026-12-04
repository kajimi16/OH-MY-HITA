package com.stupidtree.hita.desktop

import androidx.compose.ui.input.key.Key
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.TimetableBundle
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

private const val MAX_TIMETABLE_WEEKS = 60

internal fun shortcutSummaryText(modifier: String = desktopShortcutModifier()): String =
    "快捷键：←/→ 切周 · T 回到本周 · ${modifier}I 导入课表 · ${modifier}1/2/3 切页 · ${modifier}Shift+P 置顶小窗 · F1/? 显示帮助"

/**
 * 课表总周次范围。
 *
 * [firstWeek] 为第 1 周（周一 00:00 起），[totalWeeks] 为总周数（至少 1 周）。
 */
internal data class TimetableWeekRange(
    val firstWeek: WeekWindow,
    val totalWeeks: Int,
) {
    fun weekForNumber(weekNumber: Int, zone: ZoneId = ZoneId.systemDefault()): WeekWindow =
        firstWeek.shiftWeeks(weekNumber.coerceIn(1, totalWeeks) - 1, zone)

    fun weekNumberFor(week: WeekWindow, zone: ZoneId = ZoneId.systemDefault()): Int {
        val firstMonday = mondayDate(firstWeek.startMillis, zone)
        val targetMonday = mondayDate(week.startMillis, zone)
        return ChronoUnit.WEEKS.between(firstMonday, targetMonday).toInt() + 1
    }
}

/** 今日高亮定位：本周内的星期索引（0=周一..6=周日）以及当前正在进行的节次（0-based）。 */
internal data class TodayHighlight(
    val dayIndex: Int,
    val periodIndex: Int?,
)

internal enum class TimetableShortcutAction {
    PREV_WEEK,
    NEXT_WEEK,
    TODAY,
    IMPORT_ICS,
    SWITCH_TAB_TIMETABLE,
    SWITCH_TAB_PLUGINS,
    SWITCH_TAB_TODAY,
    TOGGLE_COMPACT_PIN,
    TOGGLE_SHORTCUT_HELP,
}

internal fun WeekWindow.shiftWeeks(
    delta: Int,
    zone: ZoneId = ZoneId.systemDefault(),
): WeekWindow {
    val startMonday = mondayDate(startMillis, zone).plusWeeks(delta.toLong())
    val endMonday = startMonday.plusWeeks(1)
    return WeekWindow(
        startMillis = startMonday.atStartOfDay(zone).toInstant().toEpochMilli(),
        endMillis = endMonday.atStartOfDay(zone).toInstant().toEpochMilli(),
    )
}

internal fun weekWindowAt(
    timestamp: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): WeekWindow {
    val monday = mondayDate(timestamp, zone)
    val nextMonday = monday.plusWeeks(1)
    return WeekWindow(
        startMillis = monday.atStartOfDay(zone).toInstant().toEpochMilli(),
        endMillis = nextMonday.atStartOfDay(zone).toInstant().toEpochMilli(),
    )
}

internal fun weekRangeFor(
    bundle: TimetableBundle,
    zone: ZoneId = ZoneId.systemDefault(),
): TimetableWeekRange {
    val selected = bundle.snapshot.timetables.firstOrNull()
    val startCandidates = listOfNotNull(
        selected?.startTime?.takeIf { it > 0L },
        bundle.events.minOfOrNull { it.from },
    )
    val endCandidates = listOfNotNull(
        selected?.endTime?.takeIf { it > 0L },
        bundle.events.maxOfOrNull { it.to },
    )
    if (startCandidates.isEmpty() || endCandidates.isEmpty()) {
        return TimetableWeekRange(weekWindowAt(System.currentTimeMillis(), zone), 1)
    }
    val minStart = startCandidates.min()
    val maxEnd = endCandidates.max()
    val firstWeek = weekWindowAt(minStart, zone)
    val effectiveLastTimestamp = (maxEnd - 1L).coerceAtLeast(minStart)
    val lastWeek = weekWindowAt(effectiveLastTimestamp, zone)
    val firstMonday = mondayDate(firstWeek.startMillis, zone)
    val lastMonday = mondayDate(lastWeek.startMillis, zone)
    val totalWeeks = (ChronoUnit.WEEKS.between(firstMonday, lastMonday).toInt() + 1)
        .coerceIn(1, MAX_TIMETABLE_WEEKS)
    return TimetableWeekRange(firstWeek = firstWeek, totalWeeks = totalWeeks)
}

internal fun initialWeekFor(
    bundle: TimetableBundle,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): WeekWindow {
    if (bundle.events.isEmpty()) return weekWindowAt(nowMillis, zone)
    val todayWeek = weekWindowAt(nowMillis, zone)
    val range = weekRangeFor(bundle, zone)
    return if (range.weekNumberFor(todayWeek, zone) in 1..range.totalWeeks) {
        todayWeek
    } else {
        weekWindowAt(bundle.events.minOf { it.from }, zone)
    }
}

internal fun currentHighlight(
    week: WeekWindow,
    periods: List<TimePeriodDto>,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): TodayHighlight? {
    if (!week.contains(nowMillis)) return null
    val zoned = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val dayIndex = zoned.dayOfWeek.value - 1
    val minuteOfDay = zoned.hour * 60 + zoned.minute
    val periodIndex = periods.indexOfFirst { period ->
        val start = period.fromHour * 60 + period.fromMinute
        val end = period.toHour * 60 + period.toMinute
        minuteOfDay in start..end
    }.takeIf { it >= 0 }
    return TodayHighlight(dayIndex = dayIndex, periodIndex = periodIndex)
}

internal fun resolveShortcutAction(
    key: Key,
    isCtrlPressed: Boolean,
    isMetaPressed: Boolean,
    isAltPressed: Boolean,
    isShiftPressed: Boolean,
    activeTab: Int,
): TimetableShortcutAction? {
    if (isAltPressed) return null
    // Compose reports macOS Command as Meta. Keep the older Ctrl aliases working.
    val primaryMod = isCtrlPressed || isMetaPressed
    when {
        primaryMod && key == Key.One -> return TimetableShortcutAction.SWITCH_TAB_TIMETABLE
        primaryMod && key == Key.Two -> return TimetableShortcutAction.SWITCH_TAB_PLUGINS
        primaryMod && key == Key.Three -> return TimetableShortcutAction.SWITCH_TAB_TODAY
        primaryMod && isShiftPressed && key == Key.P -> return TimetableShortcutAction.TOGGLE_COMPACT_PIN
        key == Key.F1 || (key == Key.Slash && (primaryMod || isShiftPressed)) ->
            return TimetableShortcutAction.TOGGLE_SHORTCUT_HELP
    }
    if (activeTab != DesktopConfig.TAB_TIMETABLE) return null
    return when {
        !primaryMod && !isShiftPressed && key == Key.DirectionLeft ->
            TimetableShortcutAction.PREV_WEEK
        !primaryMod && !isShiftPressed && key == Key.DirectionRight ->
            TimetableShortcutAction.NEXT_WEEK
        !primaryMod && !isShiftPressed && key == Key.T ->
            TimetableShortcutAction.TODAY
        primaryMod && key == Key.I ->
            TimetableShortcutAction.IMPORT_ICS
        else -> null
    }
}

private fun mondayDate(timestamp: Long, zone: ZoneId) =
    Instant.ofEpochMilli(timestamp)
        .atZone(zone)
        .toLocalDate()
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
