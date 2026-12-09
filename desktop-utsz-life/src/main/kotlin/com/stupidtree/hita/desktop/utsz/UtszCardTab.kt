package com.stupidtree.hita.desktop.utsz

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun CardTabSection(
    uiState: UtszUiState,
    monthInput: String,
    onMonthChange: (String) -> Unit,
    onRefresh: (Int) -> Unit,
    onOpenAuthTab: () -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "一卡通余额、消费流水与月度统计",
        trailing = {
            if (!uiState.synjonesConnected) {
                PluginButton(text = "导入令牌", onClick = onOpenAuthTab, variant = PluginButtonVariant.OUTLINE)
            }
            PluginButton(
                text = "刷新卡与账单",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.synjonesConnected && !uiState.busy,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginTextField(
                value = monthInput,
                onValueChange = onMonthChange,
                placeholder = "YYYY-MM",
                leadingText = "统计月份",
                modifier = Modifier.width(220.dp),
                height = 34.dp,
                allowClear = true,
            )
            PluginButton(
                text = "按月查询",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 34.dp,
            )
        }

        if (uiState.campusCards.isEmpty()) {
            Text("暂无校园卡数据，请先配置一卡通令牌并点击「刷新卡与账单」。", fontSize = 12.sp, color = t.textMuted)
        } else {
            uiState.campusCards.forEach { card ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.subtleSurface, RoundedCornerShape(8.dp))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${card.cardName}（账号 ${card.account}）",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TnumTextStyle,
                                color = t.textPrimary,
                            )
                            PluginBadge(
                                text = card.statusText,
                                tone = if (card.isNormal) PluginBadgeTone.SUCCESS else PluginBadgeTone.DANGER,
                                showDot = true,
                            )
                        }
                        Text(
                            text = "过渡余额 ￥${card.unsettleAmountYuan} · 电子账户 ￥${card.elecAccamtYuan} · 有效期 ${card.expDate}",
                            fontSize = 12.sp,
                            style = TnumTextStyle,
                            color = t.textSecondary,
                        )
                    }
                    Text(
                        text = "￥${card.dbBalanceYuan}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        style = TnumTextStyle,
                        color = t.successText,
                    )
                }
            }
        }

        uiState.monthlyStats?.let { stats ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${stats.month} 月度消费统计",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TnumTextStyle,
                        color = t.textPrimary,
                    )
                    val summary = listOfNotNull(
                        stats.totalExpensesYuan?.let { "支出 ￥$it" },
                        stats.totalIncomeYuan?.let { "充值/收入 ￥$it" },
                    ).joinToString(" · ")
                    if (summary.isNotBlank()) {
                        Text(summary, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = TnumTextStyle, color = t.textSecondary)
                    }
                }
                if (stats.dailySpends.isNotEmpty()) {
                    Divider(color = t.border)
                    stats.dailySpends.take(10).forEach { d ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(d.date, fontSize = 12.sp, style = TnumTextStyle, color = t.textSecondary)
                            Text("￥${d.amountYuan}", fontSize = 12.sp, fontWeight = FontWeight.Medium, style = TnumTextStyle, color = t.textPrimary)
                        }
                    }
                }
            }
        }

        uiState.turnoverPage?.let { page ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "消费流水 · 第 ${page.current}/${page.pages.coerceAtLeast(1)} 页（共 ${page.total} 条）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PluginButton(
                        text = "上一页",
                        onClick = { onRefresh((page.current - 1).coerceAtLeast(1)) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && page.current > 1,
                        height = 28.dp,
                    )
                    PluginButton(
                        text = "下一页",
                        onClick = { onRefresh(page.current + 1) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && page.current < page.pages,
                        height = 28.dp,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                page.records.forEachIndexed { idx, rec ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(rec.summary, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = listOfNotNull(
                                    rec.turnoverType.takeIf { it.isNotBlank() },
                                    rec.payName.takeIf { it.isNotBlank() },
                                    rec.time.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${if (rec.tranamtFen > 0) "+" else ""}￥${rec.tranamtYuan}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                style = TnumTextStyle,
                                color = if (rec.tranamtFen < 0) t.dangerText else t.successText,
                            )
                            rec.cardBalanceYuan?.let { bal ->
                                Text("余额 ￥$bal", fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}
