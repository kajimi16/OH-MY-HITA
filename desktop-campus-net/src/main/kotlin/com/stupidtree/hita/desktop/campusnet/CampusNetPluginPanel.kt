package com.stupidtree.hita.desktop.campusnet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSectionCard
import com.stupidtree.hita.desktop.uikit.PluginStatusBanner
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import javax.swing.SwingUtilities

@Composable
internal fun CampusNetPluginPanel(
    controller: CampusNetController,
    @Suppress("UNUSED_PARAMETER") apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var cookieInput by remember { mutableStateOf("") }
    var showManualCookie by remember { mutableStateOf(false) }
    var pendingKickDevice by remember { mutableStateOf<SrunOnlineDevice?>(null) }

    DisposableEffect(controller) {
        val unsubscribe = controller.addListener { next ->
            if (SwingUtilities.isEventDispatchThread()) {
                uiState = next
            } else {
                SwingUtilities.invokeLater { uiState = next }
            }
        }
        onDispose { unsubscribe() }
    }

    val t = pluginUiTokens()
    val loggedIn8800 = uiState.loggedIn8800 && !uiState.sessionExpired8800

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部紧凑状态与主操作条（固定于滚动区上方）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val srunOnline = uiState.srunStatus?.online == true
                    val dotColor = if (srunOnline) t.successDot else t.textMuted
                    Box(modifier = Modifier.size(7.dp).background(dotColor, CircleShape))
                    val statusCopy = when {
                        uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage!!
                        uiState.srunStatus != null -> "本机状态：${uiState.srunStatus!!.statusText}"
                        else -> "尚未检测本机校园网状态"
                    }
                    Text(
                        text = statusCopy,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TnumTextStyle,
                        color = t.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PluginBadge(
                        text = when {
                            uiState.sessionExpired8800 -> "8800 已失效"
                            loggedIn8800 -> "8800 已连接"
                            else -> "8800 未登录"
                        },
                        tone = when {
                            uiState.sessionExpired8800 -> PluginBadgeTone.DANGER
                            loggedIn8800 -> PluginBadgeTone.SUCCESS
                            else -> PluginBadgeTone.NEUTRAL
                        },
                        showDot = true,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginButton(
                        text = "检测本机联网",
                        onClick = { controller.refreshOnlineStatus() },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        height = 28.dp,
                    )
                    PluginButton(
                        text = "深澜认证页",
                        onClick = { controller.openPortal() },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            }

            uiState.infoMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.SUCCESS) }
            uiState.errorMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.DANGER) }

            PluginAsyncProgressLine(busy = uiState.busy)
        }

        // 主体滚动区
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 区块 1：本机深澜联网与流量摘要
            PluginSectionCard(
                title = "本机联网与流量摘要",
                trailing = {
                    uiState.srunStatus?.let { srun ->
                        PluginBadge(
                            text = srun.statusText,
                            tone = if (srun.online) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                            showDot = true,
                        )
                    }
                },
            ) {
                val srun = uiState.srunStatus
                if (srun == null) {
                    Text(
                        text = "点击右上角「检测本机联网」可读取当前校园网流量、时长与余额（需位于校内网络或 VPN 环境）。",
                        fontSize = 12.sp,
                        color = t.textMuted,
                    )
                } else if (!srun.online) {
                    Text(
                        text = "当前未处于校园网在线状态，可点击「深澜认证页」进行认证。",
                        fontSize = 12.sp,
                        color = t.textSecondary,
                    )
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiMetricCell(
                            label = "已用 / 总流量",
                            value = "${srun.usedTrafficText} / ${srun.totalTrafficText}",
                            modifier = Modifier.weight(1f),
                        )
                        KpiMetricCell(
                            label = "在线时长",
                            value = srun.durationText,
                            modifier = Modifier.weight(1f),
                        )
                        KpiMetricCell(
                            label = "账户余额",
                            value = srun.userBalance?.let { "￥$it" } ?: "--",
                            modifier = Modifier.weight(1f),
                            highlight = true,
                        )
                    }
                    val networkAddr = listOfNotNull(
                        srun.onlineIp?.let { "IP $it" },
                        srun.userMac?.let { "MAC $it" },
                    ).joinToString("  ·  ")
                    val metaParts = listOfNotNull(
                        srun.productName?.let { "套餐：$it" },
                        srun.billingName?.let { "计费：$it" },
                    ).joinToString(" · ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (networkAddr.isNotBlank()) {
                            Text(
                                text = networkAddr,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                style = TnumTextStyle,
                                color = t.textPrimary,
                            )
                        }
                        if (metaParts.isNotBlank()) {
                            Text(
                                text = metaParts,
                                fontSize = 12.sp,
                                style = TnumTextStyle,
                                color = t.textSecondary,
                            )
                        }
                    }
                }
            }

            // 区块 2：8800 自助服务台在线设备与套餐
            if (loggedIn8800) {
                // 已连接时折叠为单行 38.dp 状态条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .background(t.subtleSurface, RoundedCornerShape(8.dp))
                        .border(1.dp, t.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.size(7.dp).background(t.successDot, CircleShape))
                        val authDesc = buildString {
                            append("8800 自助服务台 · 已连接")
                            uiState.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                        }
                        Text(
                            text = authDesc,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            style = TnumTextStyle,
                            color = t.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginButton(
                            text = "刷新设备与套餐",
                            onClick = { controller.refresh8800Dashboard() },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                        )
                        PluginButton(
                            text = "8800 网页",
                            onClick = { controller.open8800Portal() },
                            variant = PluginButtonVariant.GHOST,
                            height = 28.dp,
                        )
                        PluginButton(
                            text = "退出",
                            onClick = {
                                cookieInput = ""
                                controller.logout8800()
                            },
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                        )
                    }
                }

                uiState.snapshot8800?.let { snap ->
                    PluginSectionCard(title = "在线设备（${snap.devices.size}）") {
                        if (snap.devices.isEmpty()) {
                            Text("当前无在线设备记录。", fontSize = 12.sp, color = t.textMuted)
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
                            ) {
                                snap.devices.forEachIndexed { idx, dev ->
                                    if (idx > 0) Divider(color = t.border)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = "${dev.ip}  ·  ${dev.mac}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = FontFamily.Monospace,
                                                style = TnumTextStyle,
                                                color = t.textPrimary,
                                            )
                                            Text(
                                                text = "${dev.productName} · 上线 ${dev.loginTime} · 已用 ${dev.duration}",
                                                fontSize = 11.sp,
                                                style = TnumTextStyle,
                                                color = t.textMuted,
                                            )
                                        }
                                        if (!dev.onlineId.isNullOrBlank()) {
                                            PluginButton(
                                                text = "下线",
                                                onClick = { pendingKickDevice = dev },
                                                variant = PluginButtonVariant.DANGER_OUTLINE,
                                                enabled = !uiState.busy,
                                                height = 28.dp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (snap.products.isNotEmpty()) {
                        PluginSectionCard(title = "计费套餐（${snap.products.size}）") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
                            ) {
                                snap.products.forEachIndexed { idx, prod ->
                                    if (idx > 0) Divider(color = t.border)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = prod.productName,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = t.textPrimary,
                                            )
                                            Text(
                                                text = "余额 ${prod.balance}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                style = TnumTextStyle,
                                                color = t.successText,
                                            )
                                        }
                                        Text(
                                            text = "策略：${prod.billingStrategy} · 已用流量 ${prod.usedTraffic} · 时长 ${prod.usedDuration} · 消费 ${prod.consumption} · 结算日 ${prod.checkoutDate}",
                                            fontSize = 11.sp,
                                            style = TnumTextStyle,
                                            color = t.textMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                PluginSectionCard(
                    title = "8800 自助服务台登录",
                    subtitle = if (uiState.sessionExpired8800) {
                        "会话已失效，请重新登录以管理在线设备与计费套餐"
                    } else {
                        "通过 CAS 单点登录后，可查看在线的多台设备并将旧设备一键踢下线"
                    },
                    trailing = {
                        if (controller.webLoginAvailable) {
                            PluginButton(
                                text = "弹窗登录 8800（${controller.webLoginBrowserName ?: "内置"}）",
                                onClick = { controller.openAutoLogin() },
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !uiState.busy,
                            )
                        }
                        PluginButton(
                            text = if (showManualCookie) "收起 Cookie" else "手动粘贴 Cookie",
                            onClick = { showManualCookie = !showManualCookie },
                            variant = PluginButtonVariant.OUTLINE,
                        )
                    },
                ) {
                    if (showManualCookie || !controller.webLoginAvailable || uiState.sessionExpired8800) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            PluginTextField(
                                value = cookieInput,
                                onValueChange = { cookieInput = it },
                                label = "8800 会话 Cookie",
                                placeholder = "粘贴 PHPSESSID_8800 或完整 Cookie…",
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.busy,
                                height = 36.dp,
                                visualTransformation = PasswordVisualTransformation(),
                                allowClear = true,
                            )
                            PluginButton(
                                text = "验证并连接",
                                onClick = {
                                    val raw = cookieInput
                                    cookieInput = ""
                                    controller.submitCookie(raw)
                                },
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !uiState.busy && cookieInput.isNotBlank(),
                                height = 36.dp,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    pendingKickDevice?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingKickDevice = null },
            title = {
                Text(
                    "确认下线该设备？",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("将向 8800 自助服务发送踢出请求：", fontSize = 13.sp, color = t.textSecondary)
                    Text(
                        text = "IP: ${target.ip}  |  MAC: ${target.mac}",
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        style = TnumTextStyle,
                        color = t.textPrimary,
                    )
                }
            },
            dismissButton = {
                PluginButton(
                    text = "取消",
                    onClick = { pendingKickDevice = null },
                    variant = PluginButtonVariant.OUTLINE,
                )
            },
            confirmButton = {
                PluginButton(
                    text = "确认下线",
                    onClick = {
                        pendingKickDevice = null
                        controller.kickDevice(target)
                    },
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                )
            },
        )
    }
}

@Composable
private fun KpiMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, fontSize = 11.sp, color = t.textMuted)
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            style = TnumTextStyle,
            color = if (highlight) t.primary else t.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
