package com.stupidtree.hita.desktop.utsz

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.stupidtree.hita.desktop.uikit.PluginStatusBanner
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun SportsTabSection(
    uiState: UtszUiState,
    controller: UtszLifeController,
    onBookSlice: (String, String, String, UtszSportSlice) -> Unit,
    onOpenAuthTab: () -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "大学城体育中心场地与订单",
        subtitle = "可约时段绿色高亮显示 · 内置预约受风险协议与二次确认保护",
        trailing = {
            if (!uiState.sportsConnected) {
                PluginButton(text = "配置会话", onClick = onOpenAuthTab, variant = PluginButtonVariant.OUTLINE)
            }
            PluginButton(
                text = "刷新场馆与订单",
                onClick = { controller.refreshSportsOverview() },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.sportsConnected && !uiState.busy,
            )
            PluginButton(
                text = "网页打开",
                onClick = { controller.openSportsH5InBrowser() },
                variant = PluginButtonVariant.OUTLINE,
            )
        },
    ) {
        PluginStatusBanner(
            message = if (uiState.writeConsentAccepted) {
                "已同意写操作风险协议：点击可约时段可触发二次确认弹窗。"
            } else {
                "写操作已锁定：${uiState.writeConsentSummary}"
            },
            tone = if (uiState.writeConsentAccepted) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
            trailing = if (!uiState.writeConsentAccepted) {
                {
                    PluginButton(
                        text = "同意风险协议",
                        onClick = { controller.acceptWriteConsent() },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            } else {
                null
            },
        )

        uiState.lastBookingResult?.let { res ->
            PluginStatusBanner(
                message = "最近预约确认：${res.message}",
                tone = PluginBadgeTone.SUCCESS,
            )
        }

        if (uiState.vipCards.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                uiState.vipCards.forEach { vip ->
                    Column(
                        modifier = Modifier
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${vip.name}（${vip.levelName}）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        Text(
                            text = "余额 ￥${vip.totalYuan}（本金 ￥${vip.balanceYuan}）",
                            fontSize = 12.sp,
                            style = TnumTextStyle,
                            color = t.successText,
                        )
                    }
                }
            }
        }

        if (uiState.sportProjects.isEmpty()) {
            Text("请先连接体育中心会话并点击「刷新场馆与订单」。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                uiState.sportProjects.forEach { project ->
                    val priceHint = project.salePrice.takeIf { it.isNotBlank() }?.let { " ￥$it" }.orEmpty()
                    PluginFilterChip(
                        text = "${project.name}$priceHint",
                        selected = project.id == uiState.selectedProjectId,
                        onClick = { controller.selectSportProject(project.id) },
                        enabled = !uiState.busy,
                    )
                }
            }

            if (uiState.sportCalendarDays.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    uiState.sportCalendarDays.forEach { day ->
                        PluginFilterChip(
                            text = "${day.sliceDate} (${day.openNum}/${day.sliceNum})",
                            selected = day.sliceDate == uiState.selectedSliceDate,
                            onClick = { controller.selectSportDate(day.sliceDate) },
                            enabled = !uiState.busy,
                        )
                    }
                }
            }

            val selectedProj = uiState.sportProjects.firstOrNull { it.id == uiState.selectedProjectId }
            uiState.sliceMatrix?.let { matrix ->
                Text(
                    text = "${selectedProj?.name ?: "场地"} · ${matrix.sliceDate}（共 ${matrix.slices.size} 个时段，可约 ${matrix.slices.count { it.isAvailable }}）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                matrix.slices.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { slice ->
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${slice.placeName} · ${slice.startTime}-${slice.endTime}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = TnumTextStyle,
                                        color = t.textPrimary,
                                    )
                                    val statusText = when {
                                        slice.isAvailable -> "可预约"
                                        slice.status == 300 -> "已占用"
                                        else -> "暂不可约"
                                    }
                                    Text(
                                        text = buildString {
                                            append(statusText)
                                            if (slice.priceYuan.isNotBlank()) append(" · ￥").append(slice.priceYuan)
                                        },
                                        fontSize = 11.sp,
                                        style = TnumTextStyle,
                                        color = if (slice.isAvailable) t.successText else t.textMuted,
                                    )
                                }
                                PluginButton(
                                    text = "预约",
                                    onClick = {
                                        onBookSlice(
                                            matrix.projectId,
                                            selectedProj?.name ?: "体育场馆",
                                            matrix.sliceDate,
                                            slice,
                                        )
                                    },
                                    variant = if (slice.isAvailable) PluginButtonVariant.PRIMARY else PluginButtonVariant.OUTLINE,
                                    enabled = uiState.writeConsentAccepted && slice.isAvailable && !uiState.busy,
                                    height = 28.dp,
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        if (uiState.sportOrders.isNotEmpty()) {
            Divider(color = t.border)
            Text(
                text = "近期订场订单（${uiState.sportOrders.size}）",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = TnumTextStyle,
                color = t.textPrimary,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                uiState.sportOrders.forEachIndexed { idx, order ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${order.title} ${order.placeName} ${order.date} ${order.timeRange}".trim(),
                            fontSize = 13.sp,
                            style = TnumTextStyle,
                            color = t.textPrimary,
                        )
                        PluginBadge(text = order.statusText, tone = PluginBadgeTone.NEUTRAL)
                    }
                }
            }
        }
    }
}
