package com.stupidtree.hita.desktop.campusnet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities

@Composable
internal fun CampusNetPluginPanel(
    controller: CampusNetController,
    apiVersion: Int,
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

    val isLight = MaterialTheme.colors.isLight
    val surface = MaterialTheme.colors.surface
    val onSurface = MaterialTheme.colors.onSurface
    val border = onSurface.copy(alpha = if (isLight) 0.14f else 0.22f)
    val muted = onSurface.copy(alpha = 0.66f)
    val subtleBg = onSurface.copy(alpha = if (isLight) 0.04f else 0.08f)
    val primary = MaterialTheme.colors.primary
    val error = MaterialTheme.colors.error
    val okColor = if (isLight) Color(0xFF15803D) else Color(0xFF4ADE80)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 卡片 1：深澜即时认证与流量状态
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "校园网与设备管理（深澜 Srun & 8800）",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "纯 JVM 桌面插件 · Desktop API v$apiVersion · 仅读取设备与计费摘要，不抓取敏感档案",
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { controller.refreshOnlineStatus() }, enabled = !uiState.busy) {
                        Text("检测本机联网")
                    }
                    OutlinedButton(onClick = { controller.openPortal() }) {
                        Text("深澜认证页")
                    }
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let { Text(it, style = MaterialTheme.typography.caption, color = primary) }
            }

            uiState.srunStatus?.let { srun ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "本机状态：${srun.statusText}",
                        fontWeight = FontWeight.SemiBold,
                        color = if (srun.online) okColor else muted,
                    )
                    if (srun.online) {
                        val line1 = listOfNotNull(
                            srun.onlineIp?.let { "IP: $it" },
                            srun.userMac?.let { "MAC: $it" },
                        ).joinToString(" · ")
                        if (line1.isNotBlank()) {
                            Text(line1, style = MaterialTheme.typography.caption, fontFamily = FontFamily.Monospace)
                        }
                        Text(
                            text = "已用流量：${srun.usedTrafficText} / ${srun.totalTrafficText} · 在线时长：${srun.durationText}",
                            style = MaterialTheme.typography.body2,
                        )
                        val money = listOfNotNull(
                            srun.userBalance?.let { "账户余额：￥$it" },
                            srun.productName?.let { "套餐：$it" },
                        ).joinToString(" · ")
                        if (money.isNotBlank()) {
                            Text(money, style = MaterialTheme.typography.caption, color = primary)
                        }
                    }
                }
            } ?: run {
                Text("点击右上角「检测本机联网」可读取当前校园网流量、时长与余额（需位于校内网络或 VPN 环境）。", style = MaterialTheme.typography.body2, color = muted)
            }

            uiState.infoMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = okColor) }
            uiState.errorMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = error) }
        }

        // 卡片 2：8800 自助服务在线设备与踢下线
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (uiState.loggedIn8800 && !uiState.sessionExpired8800) {
                    "8800 自助服务台 · 在线设备与套餐"
                } else {
                    "8800 自助服务台登录（net.hitsz.edu.cn:8800）"
                },
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.SemiBold,
            )

            if (uiState.loggedIn8800 && !uiState.sessionExpired8800) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { controller.refresh8800Dashboard() }, enabled = !uiState.busy) {
                        Text("刷新设备与套餐")
                    }
                    OutlinedButton(onClick = { controller.open8800Portal() }) {
                        Text("打开 8800 网页")
                    }
                    OutlinedButton(
                        onClick = {
                            cookieInput = ""
                            controller.logout8800()
                        },
                        enabled = !uiState.busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                    ) {
                        Text("退出 8800")
                    }
                }

                uiState.verifiedAtText?.let {
                    Text("上次同步：$it", style = MaterialTheme.typography.caption, color = muted)
                }

                uiState.snapshot8800?.let { snap ->
                    Divider(color = border)
                    Text("在线设备（${snap.devices.size}）", fontWeight = FontWeight.SemiBold)
                    if (snap.devices.isEmpty()) {
                        Text("当前无在线设备记录。", style = MaterialTheme.typography.body2, color = muted)
                    } else {
                        snap.devices.forEach { dev ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(subtleBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, border, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${dev.ip} · ${dev.mac}", fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                                    Text(
                                        text = "${dev.productName} · 上线 ${dev.loginTime} · 已用 ${dev.duration}",
                                        style = MaterialTheme.typography.caption,
                                        color = muted,
                                    )
                                }
                                if (!dev.onlineId.isNullOrBlank()) {
                                    OutlinedButton(
                                        onClick = { pendingKickDevice = dev },
                                        enabled = !uiState.busy,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                                    ) {
                                        Text("下线")
                                    }
                                }
                            }
                        }
                    }

                    if (snap.products.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("计费套餐（${snap.products.size}）", fontWeight = FontWeight.SemiBold)
                        snap.products.forEach { prod ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(subtleBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, border, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text("${prod.productName}（余额：${prod.balance}）", fontWeight = FontWeight.Medium)
                                Text(
                                    text = "策略：${prod.billingStrategy} · 已用流量 ${prod.usedTraffic} · 时长 ${prod.usedDuration} · 消费 ${prod.consumption} · 结算日 ${prod.checkoutDate}",
                                    style = MaterialTheme.typography.caption,
                                    color = muted,
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "通过 CAS 单点登录 8800 自助服务后，可查看当前认证在线的多台设备并将旧设备一键踢下线。",
                    style = MaterialTheme.typography.body2,
                    color = muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (controller.webLoginAvailable) {
                        Button(onClick = { controller.openAutoLogin() }, enabled = !uiState.busy) {
                            Text("一键弹窗登录 8800（${controller.webLoginBrowserName ?: "内置"}）")
                        }
                    }
                    OutlinedButton(onClick = { showManualCookie = !showManualCookie }) {
                        Text(if (showManualCookie) "收起手动 Cookie" else "手动粘贴 Cookie")
                    }
                }
                if (showManualCookie || !controller.webLoginAvailable) {
                    OutlinedTextField(
                        value = cookieInput,
                        onValueChange = { cookieInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !uiState.busy,
                        label = { Text("粘贴 PHPSESSID_8800 或完整 Cookie") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Button(
                        onClick = {
                            val raw = cookieInput
                            cookieInput = ""
                            controller.submitCookie(raw)
                        },
                        enabled = !uiState.busy && cookieInput.isNotBlank(),
                    ) {
                        Text("验证并连接 8800")
                    }
                }
            }
        }
    }

    pendingKickDevice?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingKickDevice = null },
            title = { Text("确认下线该设备？") },
            text = { Text("将向 8800 自助服务发送踢出请求：\nIP：${target.ip}\nMAC：${target.mac}") },
            dismissButton = { OutlinedButton(onClick = { pendingKickDevice = null }) { Text("取消") } },
            confirmButton = {
                Button(
                    onClick = {
                        pendingKickDevice = null
                        controller.kickDevice(target)
                    },
                    colors = ButtonDefaults.buttonColors(backgroundColor = error, contentColor = Color.White),
                ) {
                    Text("确认下线")
                }
            },
        )
    }
}
