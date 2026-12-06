package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        .map { contributed ->
            val raw = contributed.item
            val effectiveStatus = when {
                raw.status == DesktopAgendaStatus.DONE -> DesktopAgendaStatus.DONE
                raw.status == DesktopAgendaStatus.OVERDUE -> DesktopAgendaStatus.OVERDUE
                raw.dueMillis < nowMillis -> DesktopAgendaStatus.OVERDUE
                else -> raw.status
            }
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

private const val COMPACT_URGENT_DDL_PREVIEW_LIMIT = 3
private const val URGENT_WINDOW_MILLIS = 24L * 60L * 60L * 1000L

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
 * 紧凑置顶小窗中的 DDL 紧急度排序：已逾期 > 进行中 > 待完成 > 已完成，同级别按截止时间升序。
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
 * 今日日程主视图 DDL 优先级排序：已逾期 > 24h 内紧急 > 进行中 > 待完成 > 已完成，同级按截止时间升序。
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

@Composable
internal fun TodayAgendaPage(
    all: TimetableBundle,
    preferredTimetableId: String?,
    contributedAgenda: List<ContributedAgendaItem>,
    nowMillis: Long,
    onJumpToTimetable: () -> Unit,
    onJumpToPlugins: () -> Unit,
    alwaysOnTop: Boolean = false,
    compactPinMode: Boolean = false,
    onToggleAlwaysOnTop: () -> Unit = {},
    onToggleCompactPin: () -> Unit = {},
    onOpenPlugin: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val snapshot = remember(all, preferredTimetableId, contributedAgenda, nowMillis) {
        buildTodayAgendaSnapshot(
            all = all,
            preferredTimetableId = preferredTimetableId,
            contributedAgenda = contributedAgenda,
            nowMillis = nowMillis,
        )
    }
    if (compactPinMode) {
        CompactTodayAgendaContent(
            snapshot = snapshot,
            alwaysOnTop = alwaysOnTop,
            onToggleAlwaysOnTop = onToggleAlwaysOnTop,
            onExitCompactPin = onToggleCompactPin,
            onJumpToTimetable = onJumpToTimetable,
            onJumpToPlugins = onJumpToPlugins,
            onOpenPlugin = onOpenPlugin,
            modifier = modifier,
        )
        return
    }
    val palette = DesktopDesign.palette
    val prioritizedEntries = remember(snapshot.agendaEntries, nowMillis) {
        prioritizeAgendaForFullView(snapshot.agendaEntries, nowMillis)
    }
    val overdueEntries = remember(prioritizedEntries) {
        prioritizedEntries.filter { it.effectiveStatus == DesktopAgendaStatus.OVERDUE }
    }
    val urgentEntries = remember(prioritizedEntries, nowMillis) {
        prioritizedEntries.filter { isUrgentWithin24h(it, nowMillis) }
    }
    val pendingDdlCount = snapshot.agendaEntries.count { it.effectiveStatus != DesktopAgendaStatus.DONE }
    val remainingCoursesCount = snapshot.courses.count { it.status != TodayCourseStatus.FINISHED }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wideLayout = maxWidth >= 680.dp
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 顶部日期栏与快捷操作
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "${snapshot.dateLabel} · ${snapshot.weekdayLabel}",
                            fontSize = 22.sp,
                            lineHeight = 30.sp,
                            fontWeight = FontWeight.Bold,
                            style = TabularNumeralStyle,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        DesktopBadge(
                            text = snapshot.weekLabel,
                            accent = palette.infoText,
                            backgroundColor = palette.infoBg,
                        )
                    }
                    Text(
                        text = snapshot.timetableName?.let { "当前课表：$it" } ?: "尚未选择或导入课表",
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopSecondaryButton(
                        text = "置顶小窗",
                        icon = DesktopIcons.Pin,
                        onClick = onToggleCompactPin,
                    )
                    DesktopPrimaryButton(
                        text = "查看课表",
                        icon = DesktopIcons.Timetable,
                        onClick = onJumpToTimetable,
                    )
                }
            }

            // 焦点状态横幅：进行中 / 下一节课程，或今日概览统计条
            TodayHeroBanner(
                snapshot = snapshot,
                remainingCoursesCount = remainingCoursesCount,
                pendingDdlCount = pendingDdlCount,
                onJumpToTimetable = onJumpToTimetable,
            )

            // <24h / 已逾期 DDL 紧急提醒条
            if (overdueEntries.isNotEmpty() || urgentEntries.isNotEmpty()) {
                TodayDdlUrgencyStrip(
                    overdueEntries = overdueEntries,
                    urgentEntries = urgentEntries,
                    onOpenPlugin = onOpenPlugin,
                )
            }

            // 响应式双栏 Bento 布局（宽屏 60% / 40% 分栏，窄屏纵向堆叠）
            if (wideLayout) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1.35f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TodayCoursesColumn(
                            snapshot = snapshot,
                            onJumpToTimetable = onJumpToTimetable,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TodayAgendaDdlColumn(
                            entries = prioritizedEntries,
                            nowMillis = nowMillis,
                            onJumpToPlugins = onJumpToPlugins,
                            onOpenPlugin = onOpenPlugin,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TodayCoursesColumn(
                        snapshot = snapshot,
                        onJumpToTimetable = onJumpToTimetable,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TodayAgendaDdlColumn(
                        entries = prioritizedEntries,
                        nowMillis = nowMillis,
                        onJumpToPlugins = onJumpToPlugins,
                        onOpenPlugin = onOpenPlugin,
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayDdlUrgencyStrip(
    overdueEntries: List<TodayAgendaEntry>,
    urgentEntries: List<TodayAgendaEntry>,
    onOpenPlugin: (String) -> Unit,
) {
    val palette = DesktopDesign.palette
    val hasOverdue = overdueEntries.isNotEmpty()
    val lead = overdueEntries.firstOrNull() ?: urgentEntries.first()
    val bg = if (hasOverdue) palette.dangerBg else palette.urgentBg
    val fg = if (hasOverdue) palette.dangerText else palette.urgentText
    val dot = if (hasOverdue) palette.dangerDot else palette.urgentDot
    val summary = buildString {
        if (overdueEntries.isNotEmpty()) append("已逾期 ${overdueEntries.size} 项")
        if (overdueEntries.isNotEmpty() && urgentEntries.isNotEmpty()) append(" · ")
        if (urgentEntries.isNotEmpty()) append("24 小时内到期 ${urgentEntries.size} 项")
        append(" · 最近：${lead.item.title}（${lead.dueLabel}）")
    }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, fg.copy(alpha = 0.28f), shape)
            .clickable { onOpenPlugin(lead.pluginId) }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(dot, androidx.compose.foundation.shape.CircleShape),
        )
        Text(
            text = summary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            style = TabularNumeralStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "前往处理 →",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun TodayHeroBanner(
    snapshot: TodayAgendaSnapshot,
    remainingCoursesCount: Int,
    pendingDdlCount: Int,
    onJumpToTimetable: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val highlight = snapshot.highlight
    val shape = RoundedCornerShape(14.dp)

    if (highlight != null) {
        val accent = if (highlight.isOngoing) palette.successDot else palette.primary
        val badgeText = if (highlight.isOngoing) palette.successText else palette.infoText
        val badgeBg = if (highlight.isOngoing) palette.successBg else palette.infoBg
        val startTint = accent.copy(alpha = if (palette.isDark) 0.18f else 0.08f)
        val endTint = accent.copy(alpha = if (palette.isDark) 0.06f else 0.02f)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.horizontalGradient(listOf(startTint, endTint)), shape)
                .border(1.dp, accent.copy(alpha = 0.28f), shape)
                .clickable(onClick = onJumpToTimetable)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopBadge(
                        text = highlight.badge,
                        accent = badgeText,
                        backgroundColor = badgeBg,
                        dotColor = accent,
                    )
                    Text(
                        text = highlight.timeRangeLabel,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularNumeralStyle,
                        color = palette.textSecondary,
                    )
                }
                Text(
                    text = highlight.title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = highlight.subtitle,
                    fontSize = 13.sp,
                    style = TabularNumeralStyle,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniMetricChip(label = "今日待上", value = "$remainingCoursesCount 节", accent = badgeText)
                MiniMetricChip(label = "待办 DDL", value = "$pendingDdlCount 项", accent = palette.textPrimary)
            }
        }
    } else {
        DesktopCard(
            shape = shape,
            backgroundColor = palette.card,
            padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            if (snapshot.courses.isEmpty()) palette.subtleSurface else palette.secondarySoft,
                            RoundedCornerShape(10.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (snapshot.courses.isEmpty()) DesktopIcons.Today else DesktopIcons.CheckCircle,
                        contentDescription = null,
                        tint = if (snapshot.courses.isEmpty()) palette.textSecondary else palette.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = if (snapshot.courses.isEmpty()) "今日无安排课程" else "今日课程已全部完成",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = if (snapshot.courses.isEmpty()) {
                            "享受轻松的一天；可在「学期课表」导入 ICS 或从插件同步。"
                        } else {
                            "共完成 ${snapshot.courses.size} 节课程，保持良好节奏，留意右侧待办截止时间。"
                        },
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MiniMetricChip(label = "今日课程", value = "${snapshot.courses.size} 节", accent = palette.primary)
                    MiniMetricChip(label = "待办 DDL", value = "$pendingDdlCount 项", accent = palette.secondary)
                }
            }
        }
    }
}

@Composable
private fun MiniMetricChip(label: String, value: String, accent: Color) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .background(palette.card.copy(alpha = 0.90f), shape)
            .border(1.dp, palette.border, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            style = TabularNumeralStyle,
            color = accent,
            maxLines = 1,
        )
        Text(label, fontSize = 11.sp, color = palette.textMuted, maxLines = 1)
    }
}

@Composable
private fun TodayCoursesColumn(
    snapshot: TodayAgendaSnapshot,
    onJumpToTimetable: () -> Unit,
) {
    SectionHeader(
        title = "今日时间线",
        countLabel = "${snapshot.courses.size} 项",
        actionLabel = "打开课表",
        onAction = onJumpToTimetable,
    )
    if (snapshot.courses.isEmpty()) {
        DesktopEmptyState(
            icon = DesktopIcons.Clock,
            title = "今日暂无课程或日程",
            subtitle = "可在「学期课表」导入 .ics / .json，或点击新建日程添加安排。",
            actionLabel = "前往课表",
            onAction = onJumpToTimetable,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (course in snapshot.courses) {
                TodayCourseCard(
                    course = course,
                    onClick = onJumpToTimetable,
                )
            }
        }
    }
}

@Composable
private fun TodayAgendaDdlColumn(
    entries: List<TodayAgendaEntry>,
    nowMillis: Long,
    onJumpToPlugins: () -> Unit,
    onOpenPlugin: (String) -> Unit,
) {
    SectionHeader(
        title = "插件待办 / DDL",
        countLabel = "${entries.size} 项",
        actionLabel = "管理插件",
        onAction = onJumpToPlugins,
    )
    if (entries.isEmpty()) {
        DesktopEmptyState(
            icon = DesktopIcons.Plugins,
            title = "暂无待办 DDL",
            subtitle = "安装作业 / 实验插件（如 Grader & GeniusTA）后，截止日期与任务状态将自动聚合于此。",
            actionLabel = "浏览插件市场",
            onAction = onJumpToPlugins,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (entry in entries) {
                TodayAgendaItemCard(
                    entry = entry,
                    nowMillis = nowMillis,
                    onClick = { onOpenPlugin(entry.pluginId) },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    countLabel: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val palette = DesktopDesign.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
        DesktopBadge(text = countLabel, accent = palette.textSecondary)
        Spacer(Modifier.weight(1f))
        DesktopGhostButton(text = actionLabel, onClick = onAction)
    }
}

@Composable
private fun TodayCourseCard(
    course: TodayCourseItem,
    onClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val courseSwatch = courseColorFor(course.event.name, palette.isDark)
    val finished = course.status == TodayCourseStatus.FINISHED
    val ongoing = course.status == TodayCourseStatus.ONGOING
    val statusBarColor = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successDot
        TodayCourseStatus.UPCOMING -> courseSwatch.accentBar
        TodayCourseStatus.FINISHED -> palette.borderStrong
    }
    val statusBadgeText = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successText
        TodayCourseStatus.UPCOMING -> palette.infoText
        TodayCourseStatus.FINISHED -> palette.textMuted
    }
    val statusBadgeBg = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successBg
        TodayCourseStatus.UPCOMING -> palette.infoBg
        TodayCourseStatus.FINISHED -> palette.subtleSurface
    }
    val statusDotColor = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successDot
        TodayCourseStatus.UPCOMING -> palette.infoDot
        TodayCourseStatus.FINISHED -> null
    }
    val cardBg = if (ongoing) courseSwatch.background else palette.card
    val cardBorder = if (ongoing) courseSwatch.border else palette.border

    DesktopCard(
        backgroundColor = cardBg,
        borderColor = cardBorder,
        padding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.width(86.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = course.timeRangeLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TabularNumeralStyle,
                    color = if (finished) palette.textMuted else palette.textPrimary,
                    maxLines = 1,
                )
                course.periodLabel?.let {
                    Text(it, fontSize = 11.sp, style = TabularNumeralStyle, color = palette.textMuted, maxLines = 1)
                }
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(
                        color = statusBarColor,
                        shape = RoundedCornerShape(999.dp),
                    ),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = course.event.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (finished) palette.textMuted else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    course.event.place?.takeIf { it.isNotBlank() }?.let { "@$it" },
                    course.event.teacher?.takeIf { it.isNotBlank() },
                    course.detailHint,
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        fontSize = 12.sp,
                        style = TabularNumeralStyle,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            DesktopBadge(
                text = course.statusLabel,
                accent = statusBadgeText,
                backgroundColor = statusBadgeBg,
                dotColor = statusDotColor,
            )
        }
    }
}

@Composable
private fun TodayAgendaItemCard(
    entry: TodayAgendaEntry,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val urgent24h = isUrgentWithin24h(entry, nowMillis)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val badgeFg: Color
    val badgeBg: Color
    val badgeDot: Color?
    val badgeLabel: String
    when {
        entry.effectiveStatus == DesktopAgendaStatus.OVERDUE -> {
            badgeFg = palette.dangerText
            badgeBg = palette.dangerBg
            badgeDot = palette.dangerDot
            badgeLabel = entry.statusLabel
        }
        urgent24h -> {
            badgeFg = palette.urgentText
            badgeBg = palette.urgentBg
            badgeDot = palette.urgentDot
            badgeLabel = "24h 内"
        }
        entry.effectiveStatus == DesktopAgendaStatus.IN_PROGRESS -> {
            badgeFg = palette.infoText
            badgeBg = palette.infoBg
            badgeDot = palette.infoDot
            badgeLabel = entry.statusLabel
        }
        entry.effectiveStatus == DesktopAgendaStatus.PENDING -> {
            badgeFg = palette.infoText
            badgeBg = palette.infoBg
            badgeDot = null
            badgeLabel = entry.statusLabel
        }
        else -> {
            badgeFg = palette.textMuted
            badgeBg = palette.subtleSurface
            badgeDot = null
            badgeLabel = entry.statusLabel
        }
    }
    val cardBorder = when {
        entry.effectiveStatus == DesktopAgendaStatus.OVERDUE -> palette.dangerText.copy(alpha = 0.38f)
        urgent24h -> palette.urgentText.copy(alpha = 0.34f)
        else -> palette.border
    }

    DesktopCard(
        borderColor = if (hovered) palette.borderStrong else cardBorder,
        padding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
        onClick = onClick,
        modifier = Modifier.hoverable(interaction),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = entry.item.title,
                    modifier = Modifier.weight(1f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.effectiveStatus == DesktopAgendaStatus.DONE) palette.textMuted else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                DesktopBadge(
                    text = entry.item.sourceLabel,
                    accent = palette.textSecondary,
                    backgroundColor = palette.subtleSurface,
                )
                DesktopBadge(
                    text = badgeLabel,
                    accent = badgeFg,
                    backgroundColor = badgeBg,
                    dotColor = badgeDot,
                )
            }
            entry.item.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "截止：${entry.dueLabel}",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    style = TabularNumeralStyle,
                    color = when {
                        entry.effectiveStatus == DesktopAgendaStatus.OVERDUE -> palette.dangerText
                        urgent24h -> palette.urgentText
                        else -> palette.textMuted
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (hovered) {
                    Text(
                        text = "前往处理 →",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.primary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactTodayAgendaContent(
    snapshot: TodayAgendaSnapshot,
    alwaysOnTop: Boolean,
    onToggleAlwaysOnTop: () -> Unit,
    onExitCompactPin: () -> Unit,
    onJumpToTimetable: () -> Unit,
    onJumpToPlugins: () -> Unit,
    onOpenPlugin: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    var showAllDdls by remember { mutableStateOf(false) }
    val prioritizedAgenda = remember(snapshot.agendaEntries) {
        prioritizeAgendaEntriesForCompact(snapshot.agendaEntries)
    }
    val visibleAgenda = remember(prioritizedAgenda, showAllDdls) {
        if (showAllDdls) prioritizedAgenda else prioritizedAgenda.take(COMPACT_URGENT_DDL_PREVIEW_LIMIT)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 固定顶栏：确保「退出置顶小窗」与置顶状态一键可达，无需滚动。
        DesktopCard(
            padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "今日日程",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = "${snapshot.dateLabel} · ${snapshot.weekdayLabel}",
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DesktopPrimaryButton(
                        text = "退出小窗",
                        onClick = onExitCompactPin,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DesktopBadge(
                        text = if (alwaysOnTop) "置顶中" else "未置顶",
                        accent = if (alwaysOnTop) palette.primary else palette.textMuted,
                        modifier = Modifier.clickable(onClick = onToggleAlwaysOnTop),
                    )
                    Text(
                        text = buildString {
                            append(snapshot.timetableName ?: "未导入课表")
                            append(" · ")
                            append(snapshot.weekLabel)
                        },
                        modifier = Modifier.weight(1f),
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    DesktopGhostButton(
                        text = "课表",
                        onClick = onJumpToTimetable,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val highlight = snapshot.highlight
            val highlightAccent = when {
                highlight == null -> palette.textMuted
                highlight.isOngoing -> palette.secondary
                else -> palette.primary
            }
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (highlight != null) highlightAccent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                        else palette.card,
                        shape,
                    )
                    .border(
                        1.dp,
                        if (highlight != null) highlightAccent.copy(alpha = 0.36f) else palette.border,
                        shape,
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (highlight != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DesktopBadge(text = highlight.badge, accent = highlightAccent)
                        Text(
                            text = highlight.timeRangeLabel,
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = highlight.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = highlight.subtitle,
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        text = if (snapshot.courses.isEmpty()) "今日无安排课程" else "今日课程已全部结束",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = if (snapshot.courses.isEmpty()) {
                            "点击上方「课表」可导入课表或新建今日日程。"
                        } else {
                            "今日共完成 ${snapshot.courses.size} 项课程，可关注下方待办 DDL。"
                        },
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                    )
                }
            }

            CompactSectionHeader(
                title = "今日课程",
                countLabel = "${snapshot.courses.size} 项",
            )
            if (snapshot.courses.isEmpty()) {
                CompactEmptyBox(text = "今日暂无课程安排")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (course in snapshot.courses) {
                        CompactTodayCourseRow(course = course, onClick = onJumpToTimetable)
                    }
                }
            }

            val hasMoreDdls = prioritizedAgenda.size > COMPACT_URGENT_DDL_PREVIEW_LIMIT
            CompactSectionHeader(
                title = "紧急 DDL",
                countLabel = "${prioritizedAgenda.size} 项",
                actionLabel = when {
                    hasMoreDdls -> if (showAllDdls) "收起" else "展开全部"
                    prioritizedAgenda.isEmpty() -> "管理插件"
                    else -> null
                },
                onAction = when {
                    hasMoreDdls -> ({ showAllDdls = !showAllDdls })
                    prioritizedAgenda.isEmpty() -> onJumpToPlugins
                    else -> null
                },
            )
            if (visibleAgenda.isEmpty()) {
                CompactEmptyBox(text = "暂无插件待办 DDL")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (entry in visibleAgenda) {
                        CompactTodayAgendaRow(
                            entry = entry,
                            onClick = { onOpenPlugin(entry.pluginId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactEmptyBox(text: String) {
    val palette = DesktopDesign.palette
    DesktopCard(padding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)) {
        Text(text = text, fontSize = 12.5.sp, color = palette.textMuted)
    }
}

@Composable
private fun CompactSectionHeader(
    title: String,
    countLabel: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val palette = DesktopDesign.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        Text(countLabel, fontSize = 11.5.sp, color = palette.textMuted, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            DesktopGhostButton(
                text = actionLabel,
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CompactTodayCourseRow(
    course: TodayCourseItem,
    onClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val courseSwatch = courseColorFor(course.event.name, palette.isDark)
    val accent = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.secondary
        TodayCourseStatus.UPCOMING -> courseSwatch.accentBar
        TodayCourseStatus.FINISHED -> palette.textMuted
    }
    val finished = course.status == TodayCourseStatus.FINISHED
    DesktopCard(
        backgroundColor = if (course.status == TodayCourseStatus.ONGOING) courseSwatch.background else palette.card,
        borderColor = if (course.status == TodayCourseStatus.ONGOING) courseSwatch.border else palette.border,
        padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(if (finished) palette.borderStrong else accent, RoundedCornerShape(999.dp)),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = course.event.name,
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (finished) palette.textMuted else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    DesktopBadge(text = course.statusLabel, accent = accent)
                }
                val meta = listOfNotNull(
                    course.timeRangeLabel,
                    course.periodLabel,
                    course.event.place?.takeIf { it.isNotBlank() },
                    course.detailHint,
                ).joinToString(" · ")
                Text(
                    text = meta,
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CompactTodayAgendaRow(
    entry: TodayAgendaEntry,
    onClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val accent = when (entry.effectiveStatus) {
        DesktopAgendaStatus.OVERDUE -> palette.dangerText
        DesktopAgendaStatus.IN_PROGRESS -> palette.infoText
        DesktopAgendaStatus.PENDING -> palette.infoText
        DesktopAgendaStatus.DONE -> palette.textMuted
    }
    val badgeBg = when (entry.effectiveStatus) {
        DesktopAgendaStatus.OVERDUE -> palette.dangerBg
        DesktopAgendaStatus.IN_PROGRESS, DesktopAgendaStatus.PENDING -> palette.infoBg
        DesktopAgendaStatus.DONE -> palette.subtleSurface
    }
    DesktopCard(
        borderColor = if (entry.effectiveStatus == DesktopAgendaStatus.OVERDUE) {
            palette.dangerText.copy(alpha = 0.42f)
        } else {
            palette.border
        },
        padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        onClick = onClick,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = entry.item.title,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.effectiveStatus == DesktopAgendaStatus.DONE) palette.textMuted else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                DesktopBadge(text = entry.statusLabel, accent = accent, backgroundColor = badgeBg)
            }
            Text(
                text = "${entry.item.sourceLabel} · ${entry.dueLabel}",
                fontSize = 11.5.sp,
                style = TabularNumeralStyle,
                color = if (entry.effectiveStatus == DesktopAgendaStatus.OVERDUE) palette.dangerText else palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
