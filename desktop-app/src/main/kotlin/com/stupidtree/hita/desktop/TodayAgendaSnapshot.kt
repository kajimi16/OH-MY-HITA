package com.stupidtree.hita.desktop

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.data.DesktopTimetableActions
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.host.ContributedAgendaItem
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private const val AGENDA_MINUTE_MILLIS = 60_000L
private val AGENDA_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy年M月d日")
private val AGENDA_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
private val AGENDA_FUTURE_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

internal const val COMPACT_URGENT_DDL_PREVIEW_LIMIT = 3
private const val URGENT_WINDOW_MILLIS = 24L * 60L * 60L * 1000L

internal enum class TodayCourseStatus {
    ONGOING,
    UPCOMING,
    FINISHED,
}

internal data class TodayCourseItem(
    val event: EventDto,
    val status: TodayCourseStatus,
    val statusLabel: String,
    val timeRangeLabel: String,
    val periodLabel: String?,
    val detailHint: String?,
)

internal data class TodayAgendaEntry(
    val pluginId: String,
    val providerId: String,
    val item: DesktopAgendaItem,
    val effectiveStatus: DesktopAgendaStatus,
    val statusLabel: String,
    val dueLabel: String,
)

internal data class TodayHighlightCardData(
    val badge: String,
    val title: String,
    val timeRangeLabel: String,
    val subtitle: String,
    val isOngoing: Boolean,
)

internal data class TodayAgendaSnapshot(
    val dateLabel: String,
    val weekdayLabel: String,
    val timetableName: String?,
    val weekLabel: String,
    val highlight: TodayHighlightCardData?,
    val courses: List<TodayCourseItem>,
    val agendaEntries: List<TodayAgendaEntry>,
)

/**
 * 纯 JVM 聚合今日课程与插件待办快照，便于独立单测验证过滤、状态判定与排序规则。
 */
internal fun buildTodayAgendaSnapshot(
    all: TimetableBundle,
    preferredTimetableId: String?,
    contributedAgenda: List<ContributedAgendaItem>,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): TodayAgendaSnapshot {
    val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val today = nowZoned.toLocalDate()
    val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val tomorrowStart = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val selected = DesktopTimetableActions.select(all, preferredTimetableId)
    val bundle = selected?.let { DesktopTimetableActions.filterTo(all, it.id) } ?: emptyTimetableBundle()

    val weekLabel = if (selected == null) {
        "未选择课表"
    } else if (bundle.events.isEmpty()) {
        "暂无课程"
    } else {
        val range = weekRangeFor(bundle, zone)
        val weekNo = range.weekNumberFor(weekWindowAt(nowMillis, zone), zone)
        if (weekNo in 1..range.totalWeeks) "第 $weekNo 周 / 共 ${range.totalWeeks} 周" else "非学期周"
    }

    val todayEvents = bundle.events
        .asSequence()
        .filter { it.from > 0L && it.to > it.from && it.from < tomorrowStart && it.to > todayStart }
        .sortedWith(compareBy<EventDto> { it.from }.thenBy { it.id })
        .toList()

    val courses = todayEvents.map { event ->
        val status = when {
            nowMillis in event.from until event.to -> TodayCourseStatus.ONGOING
            nowMillis < event.from -> TodayCourseStatus.UPCOMING
            else -> TodayCourseStatus.FINISHED
        }
        val statusLabel = when (status) {
            TodayCourseStatus.ONGOING -> "进行中"
            TodayCourseStatus.UPCOMING -> "即将开始"
            TodayCourseStatus.FINISHED -> "已结束"
        }
        val detailHint = when (status) {
            TodayCourseStatus.ONGOING -> "剩余 ${ceilMinutes(event.to - nowMillis)} 分钟"
            TodayCourseStatus.UPCOMING -> formatCountdown(event.from - nowMillis)
            TodayCourseStatus.FINISHED -> null
        }
        TodayCourseItem(
            event = event,
            status = status,
            statusLabel = statusLabel,
            timeRangeLabel = formatTimeRange(event.from, event.to, zone),
            periodLabel = formatPeriodRange(event.fromNumber, event.lastNumber),
            detailHint = detailHint,
        )
    }

    val ongoing = courses.firstOrNull { it.status == TodayCourseStatus.ONGOING }
    val nextToday = courses.firstOrNull { it.status == TodayCourseStatus.UPCOMING }
    val highlight = when {
        ongoing != null -> {
            val meta = listOfNotNull(
                ongoing.event.place?.takeIf { it.isNotBlank() },
                ongoing.event.teacher?.takeIf { it.isNotBlank() },
                ongoing.detailHint,
            ).joinToString(" · ")
            TodayHighlightCardData(
                badge = "正在进行",
                title = ongoing.event.name,
                timeRangeLabel = ongoing.timeRangeLabel,
                subtitle = meta.ifBlank { "当前课程进行中" },
                isOngoing = true,
            )
        }
        nextToday != null -> {
            val meta = listOfNotNull(
                nextToday.event.place?.takeIf { it.isNotBlank() },
                nextToday.event.teacher?.takeIf { it.isNotBlank() },
                nextToday.detailHint,
            ).joinToString(" · ")
            TodayHighlightCardData(
                badge = "下一节",
                title = nextToday.event.name,
                timeRangeLabel = nextToday.timeRangeLabel,
                subtitle = meta.ifBlank { "准备上课" },
                isOngoing = false,
            )
        }
        else -> null
    }

    val agendaEntries = contributedAgenda
        .sortedWith(
            compareBy<ContributedAgendaItem> { it.item.dueMillis }
                .thenBy { it.item.id }
                .thenBy { it.pluginId },
        )
        .mapNotNull { contributed ->
            val raw = contributed.item
            val effectiveStatus = when {
                raw.status == DesktopAgendaStatus.DONE -> DesktopAgendaStatus.DONE
                raw.status == DesktopAgendaStatus.OVERDUE -> DesktopAgendaStatus.OVERDUE
                raw.dueMillis < nowMillis -> DesktopAgendaStatus.OVERDUE
                else -> raw.status
            }
            // 逾期未提交/已过截止且未完成的待办不再展示在「今日日程」中，仍可在对应插件内查看。
            if (effectiveStatus == DesktopAgendaStatus.OVERDUE) return@mapNotNull null
            val statusLabel = when (effectiveStatus) {
                DesktopAgendaStatus.PENDING -> "待完成"
                DesktopAgendaStatus.IN_PROGRESS -> "进行中"
                DesktopAgendaStatus.DONE -> "已完成"
                DesktopAgendaStatus.OVERDUE -> "已逾期"
            }
            TodayAgendaEntry(
                pluginId = contributed.pluginId,
                providerId = contributed.providerId,
                item = raw,
                effectiveStatus = effectiveStatus,
                statusLabel = statusLabel,
                dueLabel = formatAgendaDue(raw.dueMillis, nowMillis, effectiveStatus, zone),
            )
        }

    return TodayAgendaSnapshot(
        dateLabel = today.format(AGENDA_DATE_FORMAT),
        weekdayLabel = weekdayChineseName(today.dayOfWeek),
        timetableName = selected?.name?.takeIf { it.isNotBlank() },
        weekLabel = weekLabel,
        highlight = highlight,
        courses = courses,
        agendaEntries = agendaEntries,
    )
}

internal fun isUrgentWithin24h(
    entry: TodayAgendaEntry,
    nowMillis: Long,
): Boolean {
    if (entry.effectiveStatus == DesktopAgendaStatus.DONE || entry.effectiveStatus == DesktopAgendaStatus.OVERDUE) {
        return false
    }
    val remaining = entry.item.dueMillis - nowMillis
    return remaining in 0L..URGENT_WINDOW_MILLIS
}

/**
 * 紧凑置顶小窗中的 DDL 紧急度排序：进行中 > 待完成 > 已完成，同级别按截止时间升序。
 * 注：已逾期未完成条目已由 [buildTodayAgendaSnapshot] 过滤，不进入今日日程展示。
 */
internal fun prioritizeAgendaEntriesForCompact(
    entries: List<TodayAgendaEntry>,
): List<TodayAgendaEntry> = entries.sortedWith(
    compareBy<TodayAgendaEntry> { urgencyRank(it.effectiveStatus) }
        .thenBy { it.item.dueMillis }
        .thenBy { it.item.id }
        .thenBy { it.pluginId },
)

/**
 * 今日日程主视图 DDL 优先级排序：24h 内紧急 > 进行中 > 待完成 > 已完成，同级按截止时间升序。
 * 注：已逾期未完成条目已由 [buildTodayAgendaSnapshot] 过滤，不进入今日日程展示。
 */
internal fun prioritizeAgendaForFullView(
    entries: List<TodayAgendaEntry>,
    nowMillis: Long,
): List<TodayAgendaEntry> = entries.sortedWith(
    compareBy<TodayAgendaEntry> { fullViewUrgencyRank(it, nowMillis) }
        .thenBy { it.item.dueMillis }
        .thenBy { it.item.id }
        .thenBy { it.pluginId },
)

internal fun selectCompactUrgentAgendaEntries(
    entries: List<TodayAgendaEntry>,
    maxCount: Int = COMPACT_URGENT_DDL_PREVIEW_LIMIT,
): List<TodayAgendaEntry> = prioritizeAgendaEntriesForCompact(entries).take(maxCount.coerceAtLeast(0))

private fun urgencyRank(status: DesktopAgendaStatus): Int = when (status) {
    DesktopAgendaStatus.OVERDUE -> 0
    DesktopAgendaStatus.IN_PROGRESS -> 1
    DesktopAgendaStatus.PENDING -> 2
    DesktopAgendaStatus.DONE -> 3
}

private fun fullViewUrgencyRank(entry: TodayAgendaEntry, nowMillis: Long): Int = when {
    entry.effectiveStatus == DesktopAgendaStatus.OVERDUE -> 0
    isUrgentWithin24h(entry, nowMillis) -> 1
    entry.effectiveStatus == DesktopAgendaStatus.IN_PROGRESS -> 2
    entry.effectiveStatus == DesktopAgendaStatus.PENDING -> 3
    else -> 4
}

private fun weekdayChineseName(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "星期一"
    DayOfWeek.TUESDAY -> "星期二"
    DayOfWeek.WEDNESDAY -> "星期三"
    DayOfWeek.THURSDAY -> "星期四"
    DayOfWeek.FRIDAY -> "星期五"
    DayOfWeek.SATURDAY -> "星期六"
    DayOfWeek.SUNDAY -> "星期日"
}

private fun formatTimeRange(from: Long, to: Long, zone: ZoneId): String {
    val start = Instant.ofEpochMilli(from).atZone(zone).format(AGENDA_TIME_FORMAT)
    val end = Instant.ofEpochMilli(to).atZone(zone).format(AGENDA_TIME_FORMAT)
    return "$start – $end"
}

private fun formatPeriodRange(fromNumber: Int, lastNumber: Int): String? {
    if (fromNumber <= 0) return null
    val endNumber = if (lastNumber > 1) fromNumber + lastNumber - 1 else fromNumber
    return if (endNumber > fromNumber) "第 $fromNumber–$endNumber 节" else "第 $fromNumber 节"
}

private fun ceilMinutes(deltaMillis: Long): Long =
    ((deltaMillis.coerceAtLeast(1L) - 1L) / AGENDA_MINUTE_MILLIS) + 1L

private fun formatCountdown(deltaMillis: Long): String {
    val minutes = ceilMinutes(deltaMillis)
    return if (minutes < 60L) {
        "${minutes} 分钟后开始"
    } else {
        val hours = minutes / 60L
        val rem = minutes % 60L
        if (rem == 0L) "${hours} 小时后开始" else "${hours} 小时 ${rem} 分钟后开始"
    }
}

private fun formatAgendaDue(
    dueMillis: Long,
    nowMillis: Long,
    status: DesktopAgendaStatus,
    zone: ZoneId,
): String {
    val nowDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val dueZoned = Instant.ofEpochMilli(dueMillis).atZone(zone)
    val dayDiff = ChronoUnit.DAYS.between(nowDate, dueZoned.toLocalDate())
    val datePrefix = when (dayDiff) {
        0L -> "今天 ${dueZoned.format(AGENDA_TIME_FORMAT)}"
        1L -> "明天 ${dueZoned.format(AGENDA_TIME_FORMAT)}"
        -1L -> "昨天 ${dueZoned.format(AGENDA_TIME_FORMAT)}"
        else -> dueZoned.format(AGENDA_FUTURE_FORMAT)
    }
    if (status == DesktopAgendaStatus.DONE) return "$datePrefix · 已完成"
    val delta = dueMillis - nowMillis
    return if (delta < 0L) {
        val overdueMins = ceilMinutes(-delta)
        if (overdueMins < 60L) "$datePrefix · 已逾期 ${overdueMins} 分钟"
        else "$datePrefix · 已逾期 ${overdueMins / 60L} 小时"
    } else {
        val remMins = ceilMinutes(delta)
        when {
            remMins < 60L -> "$datePrefix · 剩余 ${remMins} 分钟"
            remMins < 24L * 60L -> "$datePrefix · 剩余 ${remMins / 60L} 小时"
            else -> "$datePrefix · 剩余 ${remMins / (24L * 60L)} 天"
        }
    }
}
