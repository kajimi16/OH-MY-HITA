package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus

@Composable
internal fun TodayDdlUrgencyStrip(
    urgentEntries: List<TodayAgendaEntry>,
    onOpenPlugin: (String) -> Unit,
) {
    val palette = DesktopDesign.palette
    val lead = urgentEntries.first()
    val bg = palette.urgentBg
    val fg = palette.urgentText
    val dot = palette.urgentDot
    val summary = "24 小时内到期 ${urgentEntries.size} 项 · 最近：${lead.item.title}（${lead.dueLabel}）"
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
                .background(dot, CircleShape),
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
internal fun TodayAgendaDdlColumn(
    entries: List<TodayAgendaEntry>,
    nowMillis: Long,
    onJumpToPlugins: () -> Unit,
    onOpenPlugin: (String) -> Unit,
) {
    AgendaSectionHeader(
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

