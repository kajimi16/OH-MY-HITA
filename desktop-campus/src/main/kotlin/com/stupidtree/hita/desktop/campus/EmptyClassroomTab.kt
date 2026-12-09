package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import java.time.LocalDate

@Composable
internal fun ColumnScope.EmptyClassroomTab(
    buildings: List<Building>,
    building: Building?,
    date: LocalDate,
    today: LocalDate,
    first: Int,
    last: Int,
    keyword: String,
    roomFilter: RoomViewFilter,
    busy: Boolean,
    result: Sample<List<Room>>?,
    hasError: Boolean,
    onReadBuildings: () -> Unit,
    onSelectBuilding: (Building) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onSelectFirst: (Int) -> Unit,
    onSelectLast: (Int) -> Unit,
    onKeywordChange: (String) -> Unit,
    onQueryRooms: () -> Unit,
    onSelectFilter: (RoomViewFilter) -> Unit,
    onInspectRoom: (Room) -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(t.card, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginButton(
                text = "读取教学楼",
                onClick = onReadBuildings,
                variant = PluginButtonVariant.OUTLINE,
                enabled = !busy,
            )
            Choice(building?.name ?: "选择教学楼", buildings, Building::name, !busy, onSelectBuilding)
            Spacer(Modifier.weight(1f))
            DatePicker(date, today, !busy, onSelectDate)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Choice("第 $first 节起", (1..12).toList(), { "第 $it 节" }, !busy, onSelectFirst)
            Choice("至第 $last 节", (first..12).toList(), { "第 $it 节" }, !busy, onSelectLast)
            PluginTextField(
                value = keyword,
                onValueChange = onKeywordChange,
                placeholder = "按教室名称筛选（如 B108）",
                modifier = Modifier.weight(1f),
                height = 32.dp,
                allowClear = true,
            )
            PluginButton(
                text = "查询空教室",
                onClick = onQueryRooms,
                variant = PluginButtonVariant.PRIMARY,
                enabled = !busy && building != null,
            )
        }
    }

    if (result == null) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(t.subtleSurface, RoundedCornerShape(10.dp))
                .border(1.dp, t.border, RoundedCornerShape(10.dp))
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "先读取教学楼，再选星期与节次查询。", fontSize = 13.sp, color = t.textSecondary)
        }
        return
    }

    val freeCount = filterRooms(result.data, RoomViewFilter.FREE_ONLY, first, last, keyword).size
    val allCount = filterRooms(result.data, RoomViewFilter.ALL, first, last, keyword).size
    val borrowedCount = filterRooms(result.data, RoomViewFilter.BORROWED, first, last, keyword).size
    val occupiedCount = filterRooms(result.data, RoomViewFilter.OCCUPIED, first, last, keyword).size
    val shown = filterRooms(result.data, roomFilter, first, last, keyword)
    val hasDetailedData = result.data.any { it.detailed }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tabItems = remember(freeCount, allCount, borrowedCount, occupiedCount) {
            listOf(
                SegmentedTabItem(RoomViewFilter.FREE_ONLY, RoomViewFilter.FREE_ONLY.label, badgeCount = freeCount),
                SegmentedTabItem(RoomViewFilter.ALL, RoomViewFilter.ALL.label, badgeCount = allCount),
                SegmentedTabItem(
                    RoomViewFilter.BORROWED,
                    RoomViewFilter.BORROWED.label,
                    badgeCount = borrowedCount,
                    badgeWarning = borrowedCount > 0,
                ),
                SegmentedTabItem(RoomViewFilter.OCCUPIED, RoomViewFilter.OCCUPIED.label, badgeCount = occupiedCount),
            )
        }
        PluginSegmentedTabs(items = tabItems, selected = roomFilter, onSelect = onSelectFilter)
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot("空", t.successDot)
            LegendDot("排课", t.infoText)
            LegendDot("借用", t.warningDot)
            LegendDot("考试", t.dangerDot)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val summaryText = when {
            shown.isNotEmpty() -> "找到 ${shown.size} 间教室"
            roomFilter == RoomViewFilter.FREE_ONLY -> "所选条件下没有已确认空闲的教室。"
            roomFilter == RoomViewFilter.BORROWED -> "所选时段内暂无被借用的教室。"
            roomFilter == RoomViewFilter.OCCUPIED -> "所选时段内暂无占用教室。"
            else -> "暂无匹配的教室。"
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = summaryText,
                style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
            )
            PluginBadge(
                text = if (hasDetailedData) "单节排课/借用/考试" else "仅双节忙闲",
                tone = if (hasDetailedData) PluginBadgeTone.INFO else PluginBadgeTone.NEUTRAL,
            )
        }
        Timestamp(result, hasError)
    }

    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(shown, key = Room::name) { room ->
            RoomOccupancyCard(
                room = room,
                selectedFirst = first,
                selectedLast = last,
                onClick = { onInspectRoom(room) },
            )
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    val t = pluginUiTokens()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(7.dp).background(color, CircleShape))
        Text(text = label, fontSize = 11.5.sp, color = t.textSecondary)
    }
}

@Composable
private fun RoomOccupancyCard(
    room: Room,
    selectedFirst: Int,
    selectedLast: Int,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val borrowPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.BORROW }
    val classPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.CLASS }
    val examPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.EXAM }
    val otherPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.OTHER }

    PluginCard(padding = 12.dp, onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = room.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    room.capacity?.let { cap -> PluginBadge(text = "$cap 座", tone = PluginBadgeTone.NEUTRAL) }
                    if (room.borrowable == true) PluginBadge(text = "可借", tone = PluginBadgeTone.INFO)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (borrowPeriods.isNotEmpty()) {
                        PluginBadge(text = "借用 ${borrowPeriods.size} 节", tone = PluginBadgeTone.WARNING, showDot = true)
                    }
                    if (examPeriods.isNotEmpty()) {
                        PluginBadge(text = "考试 ${examPeriods.size} 节", tone = PluginBadgeTone.DANGER, showDot = true)
                    }
                    if (classPeriods.isNotEmpty()) {
                        PluginBadge(text = "排课 ${classPeriods.size} 节", tone = PluginBadgeTone.INFO)
                    }
                    if (otherPeriods.isNotEmpty()) {
                        PluginBadge(text = "占用 ${otherPeriods.size} 节", tone = PluginBadgeTone.NEUTRAL)
                    }
                    if (room.occupied.isEmpty() && room.free.size == 12) {
                        PluginBadge(text = "全天空闲", tone = PluginBadgeTone.SUCCESS)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (period in 1..12) {
                    val occ = room.occupied[period]
                    val isFree = period in room.free
                    val inSelectedWindow = period in selectedFirst..selectedLast
                    val (cellBg, cellFg, shortTag) = when {
                        occ != null -> when (occ.kind) {
                            RoomOccupancyKind.BORROW -> Triple(t.warningBg, t.warningText, occ.kind.shortLabel)
                            RoomOccupancyKind.EXAM -> Triple(t.dangerBg, t.dangerText, occ.kind.shortLabel)
                            RoomOccupancyKind.CLASS -> Triple(t.infoBg, t.infoText, occ.kind.shortLabel)
                            RoomOccupancyKind.OTHER -> Triple(t.subtleSurface, t.textSecondary, occ.kind.shortLabel)
                        }
                        isFree -> Triple(t.successBg, t.successText, "空")
                        else -> Triple(t.subtleSurface, t.textMuted, "—")
                    }
                    val cellShape = RoundedCornerShape(6.dp)
                    val borderStroke = if (inSelectedWindow) {
                        Modifier.border(1.2.dp, cellFg.copy(alpha = 0.45f), cellShape)
                    } else {
                        Modifier.border(0.6.dp, t.border, cellShape)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(cellShape)
                            .background(cellBg, cellShape)
                            .then(borderStroke)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = period.toString(),
                            style = tnumTextStyle(fontSize = 10.sp, color = cellFg.copy(alpha = 0.8f)),
                            maxLines = 1,
                        )
                        Text(
                            text = shortTag,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = cellFg,
                            maxLines = 1,
                        )
                    }
                }
            }

            val detailParts = buildList {
                if (room.free.isNotEmpty()) add("可用节次：${formatPeriodRanges(room.free)}")
                if (borrowPeriods.isNotEmpty()) add("借用：第 ${formatPeriodRanges(borrowPeriods)} 节")
                if (classPeriods.isNotEmpty()) add("排课：第 ${formatPeriodRanges(classPeriods)} 节")
                if (examPeriods.isNotEmpty()) add("考试：第 ${formatPeriodRanges(examPeriods)} 节")
                if (otherPeriods.isNotEmpty()) add("占用：第 ${formatPeriodRanges(otherPeriods)} 节")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = detailParts.joinToString(" · "),
                    style = tnumTextStyle(fontSize = 12.sp, lineHeight = 17.sp, color = t.textSecondary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (room.occupied.isNotEmpty()) "查看借用/排课详情 →" else "查看详情 →",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.primary,
                    maxLines = 1,
                )
            }
        }
    }
}
