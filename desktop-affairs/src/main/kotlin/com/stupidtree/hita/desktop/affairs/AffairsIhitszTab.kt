package com.stupidtree.hita.desktop.affairs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
internal fun IhitszTabContent(
    snapshot: IhitszSnapshot?,
    selectedBox: IhitszTaskBox,
    catalogQuery: String,
    busy: Boolean,
    onSelectBox: (IhitszTaskBox) -> Unit,
    onQueryChange: (String) -> Unit,
    onSearchCatalog: (Int) -> Unit,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    if (snapshot == null) {
        EmptySectionCard(
            title = "尚未同步深圳一站式服务大厅",
            subtitle = "完成 CAS 登录后可查看我的待办/已办/我发起的事项、推荐服务并检索约 150 项校内办事服务。",
        )
        return
    }

    PluginSectionCard(
        title = "个人办事箱",
        trailing = {
            PluginSegmentedTabs(
                items = listOf(
                    SegmentedTabItem(
                        key = IhitszTaskBox.NEED,
                        label = IhitszTaskBox.NEED.label,
                        badgeCount = snapshot.needTasks.count,
                        badgeWarning = true,
                    ),
                    SegmentedTabItem(
                        key = IhitszTaskBox.DONE,
                        label = IhitszTaskBox.DONE.label,
                        badgeCount = snapshot.doneTasks.count,
                    ),
                    SegmentedTabItem(
                        key = IhitszTaskBox.MY_INITIATED,
                        label = IhitszTaskBox.MY_INITIATED.label,
                        badgeCount = snapshot.myTasks.count,
                    ),
                ),
                selected = selectedBox,
                onSelect = onSelectBox,
            )
        },
    ) {
        val currentPage = when (selectedBox) {
            IhitszTaskBox.NEED -> snapshot.needTasks
            IhitszTaskBox.DONE -> snapshot.doneTasks
            IhitszTaskBox.MY_INITIATED -> snapshot.myTasks
        }
        if (currentPage.items.isEmpty()) {
            Text("「${selectedBox.label}」暂无事项。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                currentPage.items.forEachIndexed { idx, task ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(task.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            val meta = listOfNotNull(
                                task.appName.takeIf { it.isNotBlank() },
                                task.createDate.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (task.status.isNotBlank()) {
                                PluginBadge(
                                    text = task.status,
                                    tone = if (selectedBox == IhitszTaskBox.DONE) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
                                )
                            }
                            PluginButton(
                                text = "打开",
                                onClick = {
                                    onOpenUrl(task.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.IHITSZ.homeUrl, task.title)
                                },
                                variant = PluginButtonVariant.OUTLINE,
                                height = 28.dp,
                            )
                        }
                    }
                }
            }
        }
    }

    if (snapshot.recommendedServices.isNotEmpty()) {
        PluginSectionCard(title = "推荐服务（${snapshot.recommendedServices.size}）") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.recommendedServices.forEachIndexed { idx, srv ->
                    if (idx > 0) Divider(color = t.border)
                    ServiceCatalogRow(
                        item = srv,
                        onOpenGuide = { onOpenUrl(srv.guideUrl, srv.name) },
                    )
                }
            }
        }
    }

    PluginSectionCard(title = "一站式服务目录检索（共 ${snapshot.catalogPage.count} 项）") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginTextField(
                value = catalogQuery,
                onValueChange = onQueryChange,
                placeholder = "输入服务名称关键词搜索（如：在读证明、固定IP）…",
                modifier = Modifier.weight(1f),
                enabled = !busy,
                height = 34.dp,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchCatalog(1) }),
                allowClear = true,
            )
            PluginButton(
                text = "搜索",
                onClick = { onSearchCatalog(1) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = !busy,
                height = 34.dp,
            )
        }

        val cat = snapshot.catalogPage
        if (cat.items.isEmpty()) {
            Text("未检索到匹配的服务条目。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                cat.items.forEachIndexed { idx, srv ->
                    if (idx > 0) Divider(color = t.border)
                    ServiceCatalogRow(
                        item = srv,
                        onOpenGuide = { onOpenUrl(srv.guideUrl, srv.name) },
                    )
                }
            }
            if (cat.totalPages > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "第 ${cat.pageNo} / ${cat.totalPages} 页",
                        fontSize = 12.sp,
                        style = TnumTextStyle,
                        color = t.textSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PluginButton(
                            text = "上一页",
                            onClick = { onSearchCatalog((cat.pageNo - 1).coerceAtLeast(1)) },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !busy && cat.pageNo > 1,
                            height = 28.dp,
                        )
                        PluginButton(
                            text = "下一页",
                            onClick = { onSearchCatalog(cat.pageNo + 1) },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !busy && cat.pageNo < cat.totalPages,
                            height = 28.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceCatalogRow(
    item: IhitszServiceItem,
    onOpenGuide: () -> Unit,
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
            Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
            val meta = listOfNotNull(
                item.deptName.takeIf { it.isNotBlank() },
                item.role.takeIf { it.isNotBlank() },
                item.way.takeIf { it.isNotBlank() }?.let { if (it == "xsbl") "线上办理" else it },
                item.evaluateScore.takeIf { it.isNotBlank() }?.let { "评分 $it" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.way == "xsbl") {
                PluginBadge(text = "线上可办", tone = PluginBadgeTone.SUCCESS)
            }
            PluginButton(
                text = "办理指南",
                onClick = onOpenGuide,
                variant = PluginButtonVariant.OUTLINE,
                height = 28.dp,
            )
        }
    }
}
