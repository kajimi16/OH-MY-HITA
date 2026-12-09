package com.stupidtree.hita.desktop.portal

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginSectionCard
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun CardTabSection(
    uiState: PortalUiState,
    beginTimeFilter: String,
    endTimeFilter: String,
    onBeginTimeChange: (String) -> Unit,
    onEndTimeChange: (String) -> Unit,
    onRefresh: (Int) -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校园卡余额与消费流水",
        trailing = {
            PluginButton(
                text = "查询校园卡",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        uiState.cardSummary?.let { card ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("当前校园卡余额", fontSize = 12.sp, color = t.textSecondary)
                        Text(
                            text = "￥${card.balanceYuan}",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            style = TnumTextStyle,
                            color = t.primary,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PluginBadge(
                            text = card.cardStatus,
                            tone = if ("正常" in card.cardStatus) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
                            showDot = true,
                        )
                        if (card.updatedTime.isNotBlank()) {
                            Text(
                                text = "更新于 ${card.updatedTime}",
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                    }
                }
                val spendingParts = listOfNotNull(
                    card.yesterdaySpending?.let { "昨日 ￥$it" },
                    card.weekSpending?.let { "本周 ￥$it" },
                    card.monthSpending?.let { "本月 ￥$it" },
                )
                if (spendingParts.isNotEmpty()) {
                    Divider(color = t.border)
                    Text(
                        text = spendingParts.joinToString(" · "),
                        fontSize = 12.sp,
                        style = TnumTextStyle,
                        color = t.textSecondary,
                    )
                }
            }
        } ?: Text("尚未加载校园卡余额。", fontSize = 12.sp, color = t.textMuted)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            PluginTextField(
                value = beginTimeFilter,
                onValueChange = onBeginTimeChange,
                label = "开始时间（可选）",
                placeholder = "yyyy/MM/dd HH:mm:ss",
                modifier = Modifier.weight(1f),
                height = 34.dp,
                allowClear = true,
            )
            PluginTextField(
                value = endTimeFilter,
                onValueChange = onEndTimeChange,
                label = "结束时间（可选）",
                placeholder = "yyyy/MM/dd HH:mm:ss",
                modifier = Modifier.weight(1f),
                height = 34.dp,
                allowClear = true,
            )
            PluginButton(
                text = "筛选流水",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.loggedIn && !uiState.busy,
                height = 34.dp,
            )
        }

        val page = uiState.transactionsPage
        if (page != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "流水明细 · 第 ${page.pageNum} 页 / 共 ${page.total} 条",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PluginButton(
                        text = "上一页",
                        onClick = { onRefresh((page.pageNum - 1).coerceAtLeast(1)) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = uiState.loggedIn && !uiState.busy && page.pageNum > 1,
                        height = 28.dp,
                    )
                    PluginButton(
                        text = "下一页",
                        onClick = { onRefresh(page.pageNum + 1) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = uiState.loggedIn && !uiState.busy && page.items.size >= page.pageSize,
                        height = 28.dp,
                    )
                }
            }
            if (page.items.isEmpty()) {
                Text("当前筛选范围内无流水记录。", fontSize = 12.sp, color = t.textMuted)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.subtleSurface, RoundedCornerShape(8.dp)),
                ) {
                    page.items.forEachIndexed { idx, tx ->
                        if (idx > 0) Divider(color = t.border)
                        val negative = (tx.amountFen ?: 0L) < 0L || tx.amountYuan.startsWith("-")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = tx.merchantName,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = t.textPrimary,
                                )
                                Text(
                                    text = listOfNotNull(
                                        tx.transactionName.takeIf { it.isNotBlank() },
                                        tx.effectDate.takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                    fontSize = 11.sp,
                                    style = TnumTextStyle,
                                    color = t.textMuted,
                                )
                            }
                            Text(
                                text = "${if (negative) "" else "+"}￥${tx.amountYuan}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                style = TnumTextStyle,
                                color = if (negative) t.dangerText else t.successText,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NewsTabSection(
    uiState: PortalUiState,
    onSelectCategory: (PortalNewsCategory, Int) -> Unit,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校内官方资讯",
        subtitle = "同步学校各部门官方公告与新闻动态",
        trailing = {
            PluginButton(
                text = "刷新当前分类",
                onClick = { onSelectCategory(uiState.selectedNewsCategory, uiState.newsPageNum) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PortalNewsCategory.entries.forEach { cat ->
                PluginFilterChip(
                    text = cat.label,
                    selected = uiState.selectedNewsCategory == cat,
                    onClick = { onSelectCategory(cat, 1) },
                    enabled = uiState.loggedIn && !uiState.busy,
                )
            }
        }

        val items = uiState.newsByCategory[uiState.selectedNewsCategory].orEmpty()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${uiState.selectedNewsCategory.label} · 第 ${uiState.newsPageNum} 页（${items.size} 条）",
                fontSize = 12.sp,
                style = TnumTextStyle,
                color = t.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PluginButton(
                    text = "上一页",
                    onClick = { onSelectCategory(uiState.selectedNewsCategory, (uiState.newsPageNum - 1).coerceAtLeast(1)) },
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = uiState.loggedIn && !uiState.busy && uiState.newsPageNum > 1,
                    height = 28.dp,
                )
                PluginButton(
                    text = "下一页",
                    onClick = { onSelectCategory(uiState.selectedNewsCategory, uiState.newsPageNum + 1) },
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = uiState.loggedIn && !uiState.busy && items.isNotEmpty(),
                    height = 28.dp,
                )
            }
        }

        if (items.isEmpty()) {
            Text("点击上方分类标签即可加载对应官方资讯。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                items.forEachIndexed { idx, item ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = listOfNotNull(
                                    item.department.takeIf { it.isNotBlank() },
                                    item.publishTime.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        if (!item.url.isNullOrBlank()) {
                            PluginButton(
                                text = "查看原文",
                                onClick = { onOpenUrl(item.url, item.title) },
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
