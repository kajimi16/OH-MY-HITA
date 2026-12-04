package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
            modifier = modifier,
        )
        return
    }
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.68f)
    val borderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.16f)

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部日期、学期周次与快捷跳转
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${snapshot.dateLabel} · ${snapshot.weekdayLabel}",
                    style = MaterialTheme.typography.h6,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val tableMeta = buildString {
                    append(snapshot.timetableName ?: "尚未导入课表")
                    append(" · ")
                    append(snapshot.weekLabel)
                }
                Text(
                    tableMeta,
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onToggleCompactPin,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("置顶今日小窗", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onJumpToTimetable,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("查看课表", maxLines = 1)
                }
            }
        }

        // 当前 / 下一节课程实时高亮卡片
        val highlight = snapshot.highlight
        val highlightAccent = when {
            highlight == null -> MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
            highlight.isOngoing -> MaterialTheme.colors.secondary
            else -> MaterialTheme.colors.primary
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (highlight != null) highlightAccent.copy(alpha = 0.10f)
                    else MaterialTheme.colors.onSurface.copy(alpha = 0.04f),
                    RoundedCornerShape(8.dp),
                )
                .border(
                    1.dp,
                    if (highlight != null) highlightAccent.copy(alpha = 0.38f) else borderColor,
                    RoundedCornerShape(8.dp),
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (highlight != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusPill(text = highlight.badge, accent = highlightAccent)
                    Text(
                        highlight.timeRangeLabel,
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                }
                Text(
                    highlight.title,
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    highlight.subtitle,
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                )
            } else {
                Text(
                    if (snapshot.courses.isEmpty()) "今日无安排课程" else "今日课程已全部结束",
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    if (snapshot.courses.isEmpty()) {
                        "可在「课表」页导入 ICS/JSON 或安装教务插件同步学期课表。"
                    } else {
                        "今天共完成 ${snapshot.courses.size} 项日程，好好休息或处理下方待办 DDL。"
                    },
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                )
            }
        }

        // 今日课程与日程时间线
        SectionHeader(
            title = "今日课程与日程",
            countLabel = "${snapshot.courses.size} 项",
            actionLabel = "打开课表",
            onAction = onJumpToTimetable,
        )
        if (snapshot.courses.isEmpty()) {
            EmptySectionBox(
                text = "今日暂无课程或日程安排 · 点击「打开课表」查看整周或新建日程",
                borderColor = borderColor,
                mutedColor = mutedColor,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (course in snapshot.courses) {
                    TodayCourseCard(
                        course = course,
                        borderColor = borderColor,
                        mutedColor = mutedColor,
                        onClick = onJumpToTimetable,
                    )
                }
            }
        }

        // 插件待办 / DDL 聚合区
        SectionHeader(
            title = "插件待办 / DDL",
            countLabel = "${snapshot.agendaEntries.size} 项",
            actionLabel = "管理插件",
            onAction = onJumpToPlugins,
        )
        if (snapshot.agendaEntries.isEmpty()) {
            EmptySectionBox(
                text = "暂无插件待办 · 安装 Grader / GeniusTA 或其他支持 DesktopAgendaProvider 的桌面插件后，作业与实验 DDL 将自动聚合于此",
                borderColor = borderColor,
                mutedColor = mutedColor,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (entry in snapshot.agendaEntries) {
                    TodayAgendaItemCard(
                        entry = entry,
                        borderColor = borderColor,
                        mutedColor = mutedColor,
                    )
                }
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
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.68f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.subtitle1,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            countLabel,
            style = MaterialTheme.typography.caption,
            color = mutedColor,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAction) {
            Text(actionLabel)
        }
    }
}

@Composable
private fun EmptySectionBox(
    text: String,
    borderColor: Color,
    mutedColor: Color,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, style = MaterialTheme.typography.body2, color = mutedColor)
    }
}

@Composable
private fun TodayCourseCard(
    course: TodayCourseItem,
    borderColor: Color,
    mutedColor: Color,
    onClick: () -> Unit,
) {
    val accent = when (course.status) {
        TodayCourseStatus.ONGOING -> MaterialTheme.colors.secondary
        TodayCourseStatus.UPCOMING -> MaterialTheme.colors.primary
        TodayCourseStatus.FINISHED -> MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
    }
    val cardBg = if (course.status == TodayCourseStatus.ONGOING) {
        accent.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colors.surface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardBg, RoundedCornerShape(8.dp))
            .border(1.dp, if (course.status == TodayCourseStatus.ONGOING) accent.copy(alpha = 0.45f) else borderColor, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                course.timeRangeLabel,
                style = MaterialTheme.typography.body2,
                fontWeight = FontWeight.Medium,
                color = if (course.status == TodayCourseStatus.FINISHED) mutedColor else MaterialTheme.colors.onSurface,
            )
            course.periodLabel?.let {
                Text(it, style = MaterialTheme.typography.caption, color = mutedColor)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                course.event.name,
                style = MaterialTheme.typography.subtitle2,
                fontWeight = FontWeight.SemiBold,
                color = if (course.status == TodayCourseStatus.FINISHED) mutedColor else MaterialTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                course.event.place?.takeIf { it.isNotBlank() },
                course.event.teacher?.takeIf { it.isNotBlank() },
                course.detailHint,
            ).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        StatusPill(text = course.statusLabel, accent = accent)
    }
}

@Composable
private fun TodayAgendaItemCard(
    entry: TodayAgendaEntry,
    borderColor: Color,
    mutedColor: Color,
) {
    val accent = when (entry.effectiveStatus) {
        DesktopAgendaStatus.OVERDUE -> MaterialTheme.colors.error
        DesktopAgendaStatus.IN_PROGRESS -> MaterialTheme.colors.secondary
        DesktopAgendaStatus.PENDING -> MaterialTheme.colors.primary
        DesktopAgendaStatus.DONE -> MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                entry.item.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.subtitle2,
                fontWeight = FontWeight.SemiBold,
                color = if (entry.effectiveStatus == DesktopAgendaStatus.DONE) mutedColor else MaterialTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StatusPill(text = entry.item.sourceLabel, accent = MaterialTheme.colors.onSurface.copy(alpha = 0.6f))
            StatusPill(text = entry.statusLabel, accent = accent)
        }
        entry.item.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
            Text(
                subtitle,
                style = MaterialTheme.typography.body2,
                color = mutedColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "截止：${entry.dueLabel}",
            style = MaterialTheme.typography.caption,
            color = if (entry.effectiveStatus == DesktopAgendaStatus.OVERDUE) MaterialTheme.colors.error else mutedColor,
        )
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
    modifier: Modifier = Modifier,
) {
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.72f)
    val secondaryBodyColor = MaterialTheme.colors.onSurface.copy(alpha = 0.84f)
    val borderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.18f)
    var showAllDdls by remember { mutableStateOf(false) }
    val prioritizedAgenda = remember(snapshot.agendaEntries) {
        prioritizeAgendaEntriesForCompact(snapshot.agendaEntries)
    }
    val visibleAgenda = remember(prioritizedAgenda, showAllDdls) {
        if (showAllDdls) prioritizedAgenda else prioritizedAgenda.take(COMPACT_URGENT_DDL_PREVIEW_LIMIT)
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 固定顶栏：确保「退出置顶小窗」与置顶状态始终一键可达，无需滚动。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "今日日程",
                        style = MaterialTheme.typography.subtitle1,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${snapshot.dateLabel} · ${snapshot.weekdayLabel}",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onExitCompactPin,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "退出置顶小窗",
                        style = MaterialTheme.typography.caption,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val pinAccent = if (alwaysOnTop) {
                    MaterialTheme.colors.primary
                } else {
                    MaterialTheme.colors.onSurface.copy(alpha = 0.58f)
                }
                StatusPill(
                    text = if (alwaysOnTop) "置顶中" else "未置顶",
                    accent = pinAccent,
                    modifier = Modifier.clickable(onClick = onToggleAlwaysOnTop),
                )
                Text(
                    buildString {
                        append(snapshot.timetableName ?: "未导入课表")
                        append(" · ")
                        append(snapshot.weekLabel)
                    },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "课表",
                    style = MaterialTheme.typography.caption,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colors.primary,
                    maxLines = 1,
                    modifier = Modifier
                        .clickable(onClick = onJumpToTimetable)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1. 当前 / 下一节倒计时高亮卡片
            val highlight = snapshot.highlight
            val highlightAccent = when {
                highlight == null -> MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
                highlight.isOngoing -> MaterialTheme.colors.secondary
                else -> MaterialTheme.colors.primary
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (highlight != null) highlightAccent.copy(alpha = 0.12f)
                        else MaterialTheme.colors.onSurface.copy(alpha = 0.05f),
                        RoundedCornerShape(8.dp),
                    )
                    .border(
                        1.dp,
                        if (highlight != null) highlightAccent.copy(alpha = 0.42f) else borderColor,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (highlight != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusPill(text = highlight.badge, accent = highlightAccent)
                        Text(
                            highlight.timeRangeLabel,
                            style = MaterialTheme.typography.caption,
                            color = secondaryBodyColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        highlight.title,
                        style = MaterialTheme.typography.subtitle1,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        highlight.subtitle,
                        style = MaterialTheme.typography.body2,
                        color = secondaryBodyColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        if (snapshot.courses.isEmpty()) "今日无安排课程" else "今日课程已全部结束",
                        style = MaterialTheme.typography.subtitle2,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (snapshot.courses.isEmpty()) {
                            "点击上方「课表」可导入课表或新建今日日程。"
                        } else {
                            "今日共完成 ${snapshot.courses.size} 项课程，可关注下方待办 DDL。"
                        },
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 2. 紧凑今日时间线
            CompactSectionHeader(
                title = "今日课程",
                countLabel = "${snapshot.courses.size} 项",
            )
            if (snapshot.courses.isEmpty()) {
                EmptySectionBox(
                    text = "今日暂无课程安排",
                    borderColor = borderColor,
                    mutedColor = mutedColor,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (course in snapshot.courses) {
                        CompactTodayCourseRow(
                            course = course,
                            borderColor = borderColor,
                            mutedColor = mutedColor,
                            onClick = onJumpToTimetable,
                        )
                    }
                }
            }

            // 3. 紧急插件 DDL 优先区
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
                EmptySectionBox(
                    text = "暂无插件待办 DDL",
                    borderColor = borderColor,
                    mutedColor = mutedColor,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (entry in visibleAgenda) {
                        CompactTodayAgendaRow(
                            entry = entry,
                            borderColor = borderColor,
                            mutedColor = mutedColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSectionHeader(
    title: String,
    countLabel: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.72f)
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.subtitle2,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Text(
            countLabel,
            style = MaterialTheme.typography.caption,
            color = mutedColor,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.caption,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colors.primary,
                maxLines = 1,
                modifier = Modifier
                    .clickable(onClick = onAction)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CompactTodayCourseRow(
    course: TodayCourseItem,
    borderColor: Color,
    mutedColor: Color,
    onClick: () -> Unit,
) {
    val accent = when (course.status) {
        TodayCourseStatus.ONGOING -> MaterialTheme.colors.secondary
        TodayCourseStatus.UPCOMING -> MaterialTheme.colors.primary
        TodayCourseStatus.FINISHED -> MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
    }
    val cardBg = if (course.status == TodayCourseStatus.ONGOING) {
        accent.copy(alpha = 0.10f)
    } else {
        MaterialTheme.colors.surface
    }
    val titleColor = if (course.status == TodayCourseStatus.FINISHED) {
        mutedColor
    } else {
        MaterialTheme.colors.onSurface
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardBg, RoundedCornerShape(6.dp))
            .border(
                1.dp,
                if (course.status == TodayCourseStatus.ONGOING) accent.copy(alpha = 0.45f) else borderColor,
                RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                course.event.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.body2,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StatusPill(text = course.statusLabel, accent = accent)
        }
        val meta = listOfNotNull(
            course.timeRangeLabel,
            course.periodLabel,
            course.event.place?.takeIf { it.isNotBlank() },
            course.detailHint,
        ).joinToString(" · ")
        Text(
            meta,
            style = MaterialTheme.typography.caption,
            color = mutedColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CompactTodayAgendaRow(
    entry: TodayAgendaEntry,
    borderColor: Color,
    mutedColor: Color,
) {
    val accent = when (entry.effectiveStatus) {
        DesktopAgendaStatus.OVERDUE -> MaterialTheme.colors.error
        DesktopAgendaStatus.IN_PROGRESS -> MaterialTheme.colors.secondary
        DesktopAgendaStatus.PENDING -> MaterialTheme.colors.primary
        DesktopAgendaStatus.DONE -> MaterialTheme.colors.onSurface.copy(alpha = 0.45f)
    }
    val cardBorder = if (entry.effectiveStatus == DesktopAgendaStatus.OVERDUE) {
        MaterialTheme.colors.error.copy(alpha = 0.45f)
    } else {
        borderColor
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(6.dp))
            .border(1.dp, cardBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                entry.item.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.body2,
                fontWeight = FontWeight.SemiBold,
                color = if (entry.effectiveStatus == DesktopAgendaStatus.DONE) mutedColor else MaterialTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StatusPill(text = entry.statusLabel, accent = accent)
        }
        Text(
            "${entry.item.sourceLabel} · ${entry.dueLabel}",
            style = MaterialTheme.typography.caption,
            color = if (entry.effectiveStatus == DesktopAgendaStatus.OVERDUE) MaterialTheme.colors.error else mutedColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatusPill(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(accent.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
            .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            fontWeight = FontWeight.Medium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
