package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val WEEKDAY_CN = listOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")

private enum class DetailScopeTab(val label: String) {
    DAY("当天安排"),
    SEMESTER("本学期全部"),
}

@Composable
internal fun RoomDetailDialog(
    room: Room,
    date: LocalDate,
    detail: RoomDetailResult?,
    loading: Boolean,
    loginBusy: Boolean,
    errorKind: CampusFailure?,
    errorMessage: String?,
    hasWebCookie: Boolean,
    webLoginAvailable: Boolean,
    onQuickLogin: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = pluginUiTokens()
    var scopeTab by remember(room.id) { mutableStateOf(DetailScopeTab.DAY) }
    val dateText = remember(date) {
        date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd EEE", java.util.Locale.SIMPLIFIED_CHINESE))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = t.card,
        contentColor = t.textPrimary,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${room.name} 借用与占用详情",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    room.capacity?.let { PluginBadge(text = "$it 座", tone = PluginBadgeTone.NEUTRAL) }
                    if (room.borrowable == true) PluginBadge(text = "可借", tone = PluginBadgeTone.INFO)
                }
                Text(
                    text = buildString {
                        append(dateText)
                        detail?.week?.let { append(" · 第 $it 周") }
                    },
                    style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 480.dp, max = 660.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PluginAsyncProgressLine(busy = loading || loginBusy)

                if (errorKind == CampusFailure.SESSION || (!hasWebCookie && detail == null && !loading)) {
                    PluginBanner(
                        text = "查看借用人姓名、联系电话与借用原因需要网页教务（jw.hitsz.edu.cn）会话（移动端接口仅提供排课/借用类型标记）。",
                        tone = PluginBadgeTone.INFO,
                    )
                    if (!errorMessage.isNullOrBlank()) {
                        PluginBanner(text = errorMessage, tone = PluginBadgeTone.WARNING)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (webLoginAvailable) {
                            PluginButton(
                                text = if (loginBusy) "等待网页教务登录…" else "一键登录网页教务（校内直连）",
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !loginBusy,
                                onClick = { onQuickLogin(false) },
                            )
                            PluginButton(
                                text = "校外代理登录",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !loginBusy,
                                onClick = { onQuickLogin(true) },
                            )
                        }
                        PluginButton(
                            text = "手动粘贴 Cookie",
                            variant = PluginButtonVariant.SUBTLE,
                            enabled = !loginBusy,
                            onClick = onOpenSettings,
                        )
                    }
                } else if (errorMessage != null) {
                    PluginBanner(text = errorMessage, tone = PluginBadgeTone.DANGER)
                }

                if (detail != null) {
                    val dayEntries = remember(detail) {
                        filterRoomDetails(
                            entries = detail.entries,
                            week = detail.week,
                            dayOfWeek = detail.dayOfWeek,
                            allSemester = false,
                        )
                    }
                    val semesterEntries = remember(detail) {
                        filterRoomDetails(
                            entries = detail.entries,
                            week = detail.week,
                            dayOfWeek = detail.dayOfWeek,
                            allSemester = true,
                        )
                    }
                    val visibleEntries = if (scopeTab == DetailScopeTab.DAY) dayEntries else semesterEntries
                    val hasBorrowedInDay = dayEntries.any { it.kind == RoomOccupancyKind.BORROW }
                    val tabs = remember(dayEntries.size, semesterEntries.size, hasBorrowedInDay) {
                        listOf(
                            SegmentedTabItem(
                                DetailScopeTab.DAY,
                                DetailScopeTab.DAY.label,
                                badgeCount = dayEntries.size,
                                badgeWarning = hasBorrowedInDay,
                            ),
                            SegmentedTabItem(
                                DetailScopeTab.SEMESTER,
                                DetailScopeTab.SEMESTER.label,
                                badgeCount = semesterEntries.size,
                            ),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginSegmentedTabs(items = tabs, selected = scopeTab, onSelect = { scopeTab = it })
                        detail.termLabel?.let { Text(text = it, fontSize = 11.5.sp, color = t.textMuted) }
                    }

                    if (visibleEntries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(t.subtleSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, t.border, RoundedCornerShape(10.dp))
                                .padding(20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (scopeTab == DetailScopeTab.DAY) {
                                    "当天未查询到排课或借用记录。"
                                } else {
                                    "本学期未查询到该教室的场地课表记录。"
                                },
                                fontSize = 12.5.sp,
                                color = t.textSecondary,
                            )
                        }
                    } else {
                        SelectionContainer {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                visibleEntries.forEach { entry ->
                                    RoomDetailEntryCard(
                                        entry = entry,
                                        showWeekday = scopeTab == DetailScopeTab.SEMESTER,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.padding(end = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasWebCookie) {
                    PluginButton(
                        text = "刷新详情",
                        variant = PluginButtonVariant.SUBTLE,
                        enabled = !loading && !loginBusy,
                        onClick = onRefresh,
                    )
                }
                PluginButton(text = "关闭", variant = PluginButtonVariant.PRIMARY, onClick = onDismiss)
            }
        },
    )
}

@Composable
private fun RoomDetailEntryCard(
    entry: RoomDetailEntry,
    showWeekday: Boolean,
) {
    val t = pluginUiTokens()
    val tone = when (entry.kind) {
        RoomOccupancyKind.BORROW -> PluginBadgeTone.WARNING
        RoomOccupancyKind.EXAM -> PluginBadgeTone.DANGER
        RoomOccupancyKind.CLASS -> PluginBadgeTone.INFO
        RoomOccupancyKind.OTHER -> PluginBadgeTone.NEUTRAL
    }
    val dayName = WEEKDAY_CN.getOrElse(entry.weekday) { "周${entry.weekday}" }
    val slotTitle = if (showWeekday) "$dayName · 第 ${entry.period} 节" else "第 ${entry.period} 节"

    PluginCard(padding = 10.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginBadge(text = slotTitle, tone = PluginBadgeTone.NEUTRAL)
                    PluginBadge(
                        text = entry.kind.label,
                        tone = tone,
                        showDot = entry.kind == RoomOccupancyKind.BORROW || entry.kind == RoomOccupancyKind.EXAM,
                    )
                }
                if (entry.weeks.isNotEmpty()) {
                    PluginBadge(text = "第 ${formatWeekRanges(entry.weeks)} 周", tone = PluginBadgeTone.NEUTRAL)
                }
            }

            if (entry.borrower != null) {
                Text(
                    text = "借用人：${entry.borrower}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
            }
            if (entry.phone != null) {
                Text(
                    text = "联系电话：${entry.phone}",
                    style = tnumTextStyle(fontSize = 12.5.sp, color = t.textPrimary),
                )
            }
            if (entry.reason != null) {
                Text(text = "借用原因：${entry.reason}", fontSize = 12.5.sp, color = t.textPrimary)
            }
            if (entry.kind != RoomOccupancyKind.BORROW && !entry.title.isNullOrBlank()) {
                Text(
                    text = buildString {
                        append(entry.title)
                        entry.courseCode?.takeIf(String::isNotBlank)?.let { append("（$it）") }
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
            }
            if (!entry.teacher.isNullOrBlank()) {
                Text(text = "授课教师：${entry.teacher}", fontSize = 12.sp, color = t.textSecondary)
            }
            if (entry.rawText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(t.subtleSurface, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(text = entry.rawText, fontSize = 11.5.sp, lineHeight = 16.sp, color = t.textSecondary)
                }
            }
        }
    }
}
