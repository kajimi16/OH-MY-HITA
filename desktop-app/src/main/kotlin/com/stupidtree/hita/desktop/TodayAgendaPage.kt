package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.host.ContributedAgendaItem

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

            TodayHeroBanner(
                snapshot = snapshot,
                remainingCoursesCount = remainingCoursesCount,
                pendingDdlCount = pendingDdlCount,
                onJumpToTimetable = onJumpToTimetable,
            )

            if (urgentEntries.isNotEmpty()) {
                TodayDdlUrgencyStrip(
                    urgentEntries = urgentEntries,
                    onOpenPlugin = onOpenPlugin,
                )
            }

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
internal fun AgendaSectionHeader(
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
