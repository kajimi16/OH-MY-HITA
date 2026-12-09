package com.stupidtree.hita.desktop.portal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun PortalStatusHeaderBar(
    uiState: PortalUiState,
    connected: Boolean,
    controller: PortalController,
    showManualLogin: Boolean,
    onToggleManualLogin: () -> Unit,
    onClearManualInput: () -> Unit,
) {
    val t = pluginUiTokens()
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
            val dotColor = when {
                uiState.sessionExpired -> t.dangerDot
                connected -> t.successDot
                else -> t.textMuted
            }
            Box(modifier = Modifier.size(7.dp).background(dotColor, CircleShape))
            val userSummary = uiState.userProfile?.let { u ->
                listOfNotNull(
                    u.name?.takeIf { it.isNotBlank() },
                    u.loginName?.takeIf { it.isNotBlank() },
                    u.department?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
            }.orEmpty()
            val statusText = when {
                uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage!!
                uiState.sessionExpired -> "门户会话已失效，请重新认证"
                connected -> buildString {
                    append("已连接")
                    if (userSummary.isNotBlank()) append(" · ").append(userSummary)
                    uiState.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                }
                else -> "未连接校园门户 · 登录后可查看校园卡、通知与场地预约"
            }
            Text(
                text = statusText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                style = TnumTextStyle,
                color = if (uiState.sessionExpired) t.dangerText else t.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (connected) {
                PluginButton(
                    text = "刷新数据",
                    onClick = { controller.refreshAll() },
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
                PluginButton(
                    text = "门户网页",
                    onClick = { controller.openPortalHome() },
                    variant = PluginButtonVariant.OUTLINE,
                    height = 28.dp,
                )
                PluginButton(
                    text = "退出",
                    onClick = {
                        onClearManualInput()
                        controller.logout()
                    },
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
            } else {
                if (controller.webLoginAvailable) {
                    PluginButton(
                        text = "CAS 登录（${controller.webLoginBrowserName ?: "内置"}）",
                        onClick = { controller.openAutoLogin() },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        height = 28.dp,
                    )
                }
                PluginButton(
                    text = if (showManualLogin) "收起凭据" else "手动凭据",
                    onClick = onToggleManualLogin,
                    variant = PluginButtonVariant.OUTLINE,
                    height = 28.dp,
                )
                PluginButton(
                    text = "门户网页",
                    onClick = { controller.openPortalHome() },
                    variant = PluginButtonVariant.GHOST,
                    height = 28.dp,
                )
            }
        }
    }
}

@Composable
internal fun PortalManualLoginBox(
    uiState: PortalUiState,
    manualInput: String,
    treatAsTicket: Boolean,
    onManualInputChange: (String) -> Unit,
    onTreatAsTicketChange: (Boolean) -> Unit,
    onSubmit: () -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginSegmentedTabs(
                items = listOf(
                    SegmentedTabItem(false, "自动识别 / 令牌"),
                    SegmentedTabItem(true, "CAS 票据换票"),
                ),
                selected = treatAsTicket,
                onSelect = onTreatAsTicketChange,
            )
            Text(
                text = if (uiState.sessionExpired) "请粘贴新的回调链接或令牌" else "凭据仅保存在本地插件目录",
                fontSize = 11.sp,
                color = if (uiState.sessionExpired) t.dangerText else t.textMuted,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginTextField(
                value = manualInput,
                onValueChange = onManualInputChange,
                placeholder = if (treatAsTicket) {
                    "粘贴含 ?t= 的回调 URL 或票据"
                } else {
                    "粘贴门户令牌、JSON 凭据或回调 URL"
                },
                modifier = Modifier.weight(1f),
                enabled = !uiState.busy,
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                allowClear = true,
            )
            PluginButton(
                text = "验证并连接",
                onClick = onSubmit,
                variant = PluginButtonVariant.PRIMARY,
                enabled = !uiState.busy && manualInput.isNotBlank(),
                height = 36.dp,
            )
        }
    }
}

@Composable
internal fun PortalWriteConsentDialog(
    summary: String,
    onDismiss: () -> Unit,
    onOpenBizPortal: () -> Unit,
    onAccept: () -> Unit,
) {
    val t = pluginUiTokens()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "写操作风险协议确认",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    summary,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = t.textPrimary,
                )
                Text(
                    "你也可以随时在官方网页端完成羽毛球场地预约。",
                    fontSize = 12.sp,
                    color = t.textMuted,
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "取消",
                    onClick = onDismiss,
                    variant = PluginButtonVariant.OUTLINE,
                )
                PluginButton(
                    text = "打开官方预约页",
                    onClick = onOpenBizPortal,
                    variant = PluginButtonVariant.SUBTLE,
                )
            }
        },
        confirmButton = {
            PluginButton(
                text = "同意风险并启用",
                onClick = onAccept,
                variant = PluginButtonVariant.PRIMARY,
            )
        },
    )
}
