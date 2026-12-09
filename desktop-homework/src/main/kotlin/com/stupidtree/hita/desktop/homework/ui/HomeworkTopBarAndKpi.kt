package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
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
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginKpiTile
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun WorkspaceTopBar(
    uiState: HomeworkUiState,
    workspaceTab: WorkspaceTab,
    onSelectTab: (WorkspaceTab) -> Unit,
    pendingCount: Int,
    overdueUnsubmittedCount: Int,
    lateSubmittedCount: Int,
    showAccountPanel: Boolean,
    compact: Boolean,
    onToggleAccounts: () -> Unit,
    onClickGraderPill: () -> Unit,
    onClickGeniusTaPill: () -> Unit,
    onRefreshAll: () -> Unit,
) {
    val t = pluginUiTokens()
    val docsLabel = if (uiState.geniusTaCourses.isNotEmpty()) {
        "课程资料 (${uiState.geniusTaCourses.size})"
    } else {
        "课程资料"
    }
    val tabItems = remember(docsLabel) {
        listOf(
            SegmentedTabItem(WorkspaceTab.HOMEWORK, "作业与实验"),
            SegmentedTabItem(WorkspaceTab.COURSE_DOCS, docsLabel),
        )
    }
    val isSyncing = uiState.graderSyncing || uiState.geniusTaSyncing
    val statsSummary = if (workspaceTab == WorkspaceTab.COURSE_DOCS) {
        "已加入 ${uiState.geniusTaCourses.size} 门课程"
    } else {
        "待交 $pendingCount · 逾期 $overdueUnsubmittedCount · 补交 $lateSubmittedCount · 日程 ${uiState.agendaCandidateCount()}"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (!compact) {
            Row(
                modifier = Modifier.fillMaxWidth().height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PluginSegmentedTabs(items = tabItems, selected = workspaceTab, onSelect = onSelectTab)
                Text(
                    text = statsSummary,
                    style = tnumTextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = t.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                AccountStatusPill(
                    platform = "Grader",
                    connected = uiState.graderConnected,
                    accountName = uiState.graderAccountName,
                    syncing = uiState.graderSyncing,
                    hasError = !uiState.graderError.isNullOrBlank(),
                    onClick = onClickGraderPill,
                )
                AccountStatusPill(
                    platform = "GeniusTA",
                    connected = uiState.geniusTaConnected,
                    accountName = uiState.geniusTaAccountName,
                    syncing = uiState.geniusTaSyncing,
                    hasError = !uiState.geniusTaError.isNullOrBlank(),
                    onClick = onClickGeniusTaPill,
                )
                PluginButton(
                    text = if (showAccountPanel) "收起账号" else "账号管理",
                    onClick = onToggleAccounts,
                    variant = PluginButtonVariant.OUTLINE,
                    height = 32.dp,
                )
                PluginButton(
                    text = if (isSyncing) "同步中…" else "刷新全部",
                    onClick = onRefreshAll,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = (uiState.graderConnected || uiState.geniusTaConnected) && !isSyncing,
                    height = 32.dp,
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    PluginSegmentedTabs(items = tabItems, selected = workspaceTab, onSelect = onSelectTab)
                    PluginButton(
                        text = if (isSyncing) "同步中…" else "刷新全部",
                        onClick = onRefreshAll,
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = (uiState.graderConnected || uiState.geniusTaConnected) && !isSyncing,
                        height = 32.dp,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AccountStatusPill(
                        platform = "Grader",
                        connected = uiState.graderConnected,
                        accountName = uiState.graderAccountName,
                        syncing = uiState.graderSyncing,
                        hasError = !uiState.graderError.isNullOrBlank(),
                        onClick = onClickGraderPill,
                    )
                    AccountStatusPill(
                        platform = "GeniusTA",
                        connected = uiState.geniusTaConnected,
                        accountName = uiState.geniusTaAccountName,
                        syncing = uiState.geniusTaSyncing,
                        hasError = !uiState.geniusTaError.isNullOrBlank(),
                        onClick = onClickGeniusTaPill,
                    )
                    PluginButton(
                        text = if (showAccountPanel) "收起账号" else "账号管理",
                        onClick = onToggleAccounts,
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        PluginAsyncProgressLine(busy = isSyncing)
        Divider(color = t.border)
    }
}

@Composable
internal fun AccountStatusPill(
    platform: String,
    connected: Boolean,
    accountName: String?,
    syncing: Boolean,
    hasError: Boolean,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val (bg, fg, dot) = when {
        hasError -> Triple(t.dangerBg, t.dangerText, t.dangerDot)
        syncing -> Triple(t.infoBg, t.infoText, t.infoDot)
        connected -> Triple(t.successBg, t.successText, t.successDot)
        else -> Triple(t.subtleSurface, t.textSecondary, t.textMuted.copy(alpha = 0.65f))
    }
    val text = when {
        syncing -> "$platform 同步中"
        connected && !accountName.isNullOrBlank() -> "$platform · $accountName"
        connected -> "$platform · 已连接"
        else -> "$platform · 未连接"
    }
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (hovered) t.hoverSurface else bg, RoundedCornerShape(999.dp))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.size(6.dp).background(dot, CircleShape))
        Text(
            text = text,
            style = tnumTextStyle(
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                color = fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class KpiSpec(
    val filter: StatusFilter,
    val title: String,
    val count: Int,
    val hint: String,
    val accentBar: Color,
    val accentInk: Color,
)

@Composable
internal fun HomeworkKpiStrip(
    splitWorkspace: Boolean,
    pendingCount: Int,
    urgentSoonCount: Int,
    overdueUnsubmittedCount: Int,
    lateSubmittedCount: Int,
    onTimeSubmittedCount: Int,
    statusFilter: StatusFilter,
    onSelectStatus: (StatusFilter) -> Unit,
) {
    val t = pluginUiTokens()
    val specs = listOf(
        KpiSpec(
            filter = StatusFilter.PENDING,
            title = "待提交",
            count = pendingCount,
            hint = if (urgentSoonCount > 0) "$urgentSoonCount 项 24h 内截止" else "尚未过期",
            accentBar = t.primary,
            accentInk = t.primary,
        ),
        KpiSpec(
            filter = StatusFilter.OVERDUE_UNSUBMITTED,
            title = "逾期未提交",
            count = overdueUnsubmittedCount,
            hint = if (overdueUnsubmittedCount > 0) "已超截止时间且未交" else "无逾期未交",
            accentBar = t.dangerDot,
            accentInk = t.dangerText,
        ),
        KpiSpec(
            filter = StatusFilter.LATE_SUBMITTED,
            title = "逾期已提交",
            count = lateSubmittedCount,
            hint = "超截止时间后补交",
            accentBar = t.warningDot,
            accentInk = t.warningText,
        ),
        KpiSpec(
            filter = StatusFilter.ON_TIME_SUBMITTED,
            title = "按时已提交",
            count = onTimeSubmittedCount,
            hint = "截止前已完成提交",
            accentBar = t.successDot,
            accentInk = t.successText,
        ),
    )

    if (splitWorkspace) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            specs.forEach { spec ->
                PluginKpiTile(
                    title = spec.title,
                    count = spec.count,
                    hint = spec.hint,
                    accentBar = spec.accentBar,
                    accentInk = spec.accentInk,
                    selected = statusFilter == spec.filter,
                    onClick = { onSelectStatus(spec.filter) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            specs.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { spec ->
                        PluginKpiTile(
                            title = spec.title,
                            count = spec.count,
                            hint = spec.hint,
                            accentBar = spec.accentBar,
                            accentInk = spec.accentInk,
                            selected = statusFilter == spec.filter,
                            onClick = { onSelectStatus(spec.filter) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun FilterAndSearchToolbar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    platformFilter: PlatformFilter,
    onPlatformFilterChange: (PlatformFilter) -> Unit,
    statusFilter: StatusFilter,
    onStatusFilterChange: (StatusFilter) -> Unit,
    selectedCourse: String?,
    onCourseSelect: (String?) -> Unit,
    courseCounts: List<Map.Entry<String, Int>>,
    totalInStatus: Int,
    compact: Boolean,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (!compact) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("状态", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                    StatusFilter.entries.forEach { sf ->
                        PluginFilterChip(
                            text = sf.label,
                            selected = statusFilter == sf,
                            onClick = { onStatusFilterChange(sf) },
                        )
                    }
                }
                Box(modifier = Modifier.height(16.dp).width(1.dp).background(t.border))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("平台", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                    PlatformFilter.entries.forEach { pf ->
                        PluginFilterChip(
                            text = pf.label,
                            selected = platformFilter == pf,
                            onClick = { onPlatformFilterChange(pf) },
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                PluginTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = "搜索标题、课程或说明…",
                    height = 32.dp,
                    allowClear = true,
                    modifier = Modifier.width(230.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PluginTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = "搜索标题、课程或说明…",
                    height = 32.dp,
                    allowClear = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    StatusFilter.entries.forEach { sf ->
                        PluginFilterChip(
                            text = sf.label,
                            selected = statusFilter == sf,
                            onClick = { onStatusFilterChange(sf) },
                        )
                    }
                    Box(modifier = Modifier.height(16.dp).width(1.dp).background(t.border))
                    PlatformFilter.entries.forEach { pf ->
                        PluginFilterChip(
                            text = pf.label,
                            selected = platformFilter == pf,
                            onClick = { onPlatformFilterChange(pf) },
                        )
                    }
                }
            }
        }

        if (courseCounts.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("课程", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                PluginFilterChip(
                    text = "全部课程 ($totalInStatus)",
                    selected = selectedCourse == null,
                    onClick = { onCourseSelect(null) },
                    tabular = true,
                )
                for ((course, count) in courseCounts) {
                    PluginFilterChip(
                        text = "$course ($count)",
                        selected = selectedCourse == course,
                        onClick = { onCourseSelect(if (selectedCourse == course) null else course) },
                        tabular = true,
                    )
                }
            }
        }
    }
}
