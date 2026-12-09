package com.stupidtree.hita.desktop.portal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSectionCard
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun LifeTabSection(
    uiState: PortalUiState,
    onRefresh: (String) -> Unit,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    val borrows = uiState.bookBorrows
    PluginSectionCard(
        title = "图书借阅（${borrows?.total ?: 0}）",
        trailing = {
            PluginButton(
                text = "刷新借阅与办事",
                onClick = { onRefresh(uiState.applyStatusFilter) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        if (borrows == null) {
            Text("点击「刷新借阅与办事」获取门户图书借阅明细。", fontSize = 12.sp, color = t.textMuted)
        } else if (borrows.items.isEmpty()) {
            Text("当前无借阅记录。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                borrows.items.forEachIndexed { idx, book ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(book.bookName, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = "借出：${book.borrowDate} · 应还：${book.dueDate}",
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        PluginBadge(
                            text = book.status.ifBlank { "在借" },
                            tone = PluginBadgeTone.INFO,
                        )
                    }
                }
            }
        }
    }

    PluginSectionCard(
        title = "我的办事申请（${uiState.myApplies?.total ?: 0}）",
        trailing = {
            PluginSegmentedTabs(
                items = listOf(
                    SegmentedTabItem("0", "进行中"),
                    SegmentedTabItem("1", "已完成"),
                ),
                selected = uiState.applyStatusFilter,
                onSelect = { status ->
                    if (uiState.loggedIn && !uiState.busy) {
                        onRefresh(status)
                    }
                },
            )
        },
    ) {
        val applies = uiState.myApplies
        if (applies == null) {
            Text("点击上方「刷新借阅与办事」查看我的办事进度。", fontSize = 12.sp, color = t.textMuted)
        } else if (applies.items.isEmpty()) {
            Text("当前分类下暂无办事申请。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                applies.items.forEachIndexed { idx, apply ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(apply.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = listOfNotNull(
                                    apply.status.takeIf { it.isNotBlank() },
                                    apply.time.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        if (!apply.url.isNullOrBlank()) {
                            PluginButton(
                                text = "打开",
                                onClick = { onOpenUrl(apply.url, apply.title) },
                                variant = PluginButtonVariant.OUTLINE,
                                height = 28.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppsTabSection(
    uiState: PortalUiState,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校内应用目录",
        subtitle = "点击直达校内各业务系统入口",
        trailing = {
            PluginButton(
                text = "加载应用列表",
                onClick = onRefresh,
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        PluginTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = "搜索应用名称或主管部门…",
            modifier = Modifier.fillMaxWidth(),
            height = 34.dp,
            allowClear = true,
        )

        val keyword = searchQuery.trim()
        val filterFn: (PortalAppEntrance) -> Boolean = { app ->
            keyword.isEmpty() ||
                app.name.contains(keyword, ignoreCase = true) ||
                app.deptName.contains(keyword, ignoreCase = true)
        }

        val hot = uiState.hotApps.filter(filterFn)
        if (hot.isNotEmpty()) {
            Text(
                text = "热门应用（${hot.size}）",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = TnumTextStyle,
                color = t.primary,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                hot.forEachIndexed { idx, app ->
                    if (idx > 0) Divider(color = t.border)
                    AppEntranceRow(app, onOpenUrl)
                }
            }
        }

        val all = uiState.allApps.filter(filterFn)
        Text(
            text = "全部应用入口（${all.size}）",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            style = TnumTextStyle,
            color = t.textPrimary,
        )
        if (all.isEmpty()) {
            Text("点击「加载应用列表」获取门户全部直达入口。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                all.forEachIndexed { idx, app ->
                    if (idx > 0) Divider(color = t.border)
                    AppEntranceRow(app, onOpenUrl)
                }
            }
        }
    }
}

@Composable
private fun AppEntranceRow(
    app: PortalAppEntrance,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(app.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
            val meta = listOfNotNull(
                app.deptName.takeIf { it.isNotBlank() },
                app.type.takeIf { it.isNotBlank() },
                if (app.visitsCount > 0) "访问 ${app.visitsCount}" else null,
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
            }
        }
        if (app.url.isNotBlank()) {
            PluginButton(
                text = "打开",
                onClick = { onOpenUrl(app.url, app.name) },
                variant = PluginButtonVariant.OUTLINE,
                height = 28.dp,
            )
        }
    }
}
