package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus

@Composable
internal fun CompactTodayAgendaContent(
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
