package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EasLoginFormSection(
    uiState: DesktopAccountUiState,
    connected: Boolean,
    showSwitchAccount: Boolean,
    loginMethod: AccountLoginMethod,
    usernameInput: String,
    passwordInput: String,
    revealPassword: Boolean,
    cookieInput: String,
    revealCookie: Boolean,
    onSelectLoginMethod: (AccountLoginMethod) -> Unit,
    onSelectEndpointMode: (HitszEasEndpointMode) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onToggleRevealPassword: () -> Unit,
    onCookieChange: (String) -> Unit,
    onToggleRevealCookie: () -> Unit,
    onSubmitCredentials: () -> Unit,
    onSubmitWebPopup: () -> Unit,
    onSubmitCookie: () -> Unit,
    onCancelSwitchAccount: () -> Unit,
) {
    val palette = DesktopDesign.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(palette.primarySoft, RoundedCornerShape(9.dp))
                .border(1.dp, palette.primaryBorder, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = DesktopIcons.ShieldCheck,
                contentDescription = null,
                tint = palette.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = when {
                    uiState.sessionExpired -> "教务会话已过期，请重新验证"
                    showSwitchAccount -> "切换或重新登录校园账号"
                    else -> "连接深圳教务统一身份认证"
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            Text(
                text = "登录后自动同步至全站支持教务会话的扩展，密码仅用于本次鉴权，绝不明文保存。",
                fontSize = 12.sp,
                color = palette.textSecondary,
            )
        }
        if (showSwitchAccount && connected) {
            DesktopGhostButton(
                text = "取消",
                enabled = !uiState.busy,
                onClick = onCancelSwitchAccount,
            )
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DesktopSegmentedControl(
            items = AccountLoginMethod.entries.map { it to it.label },
            selected = loginMethod,
            onSelect = { if (!uiState.busy) onSelectLoginMethod(it) },
        )
        EndpointChannelSelector(
            selected = uiState.endpointMode,
            enabled = !uiState.busy,
            onSelect = onSelectEndpointMode,
        )
    }

    when (loginMethod) {
        AccountLoginMethod.CREDENTIALS -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DesktopTextField(
                    value = usernameInput,
                    onValueChange = onUsernameChange,
                    label = "学号",
                    placeholder = "请输入学号",
                    enabled = !uiState.busy,
                    height = 36.dp,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.weight(1f),
                )
                DesktopAccountSecretField(
                    value = passwordInput,
                    onValueChange = onPasswordChange,
                    label = "统一身份认证密码",
                    placeholder = "请输入密码",
                    revealed = revealPassword,
                    onToggleReveal = onToggleRevealPassword,
                    enabled = !uiState.busy,
                    height = 36.dp,
                    onSubmit = {
                        if (!uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank()) {
                            onSubmitCredentials()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "直连移动教务入口验证身份，校内与校外网络均可直接使用。",
                    fontSize = 11.5.sp,
                    color = palette.textMuted,
                    modifier = Modifier.weight(1f),
                )
                DesktopPrimaryButton(
                    text = "登录并全站同步",
                    icon = DesktopIcons.ShieldCheck,
                    enabled = !uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank(),
                    onClick = onSubmitCredentials,
                )
            }
        }

        AccountLoginMethod.WEB_POPUP -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (uiState.webLoginAvailable) {
                        "将打开受隔离的 ${uiState.webLoginBrowserName ?: "系统浏览器"} 登录窗口（${endpointShortLabel(uiState.endpointMode)}），完成统一身份认证后自动回传并全站同步。"
                    } else {
                        "当前未检测到可用的 Edge / Chrome / Chromium 浏览器，请改用「学号密码直连」或「手动 Cookie」。"
                    },
                    fontSize = 12.5.sp,
                    color = if (uiState.webLoginAvailable) palette.textSecondary else palette.warningText,
                )
                if (uiState.hasSharedBrowserProfile) {
                    Text(
                        text = "已保留上次网页登录态，弹窗后通常可免密自动完成认证。",
                        fontSize = 11.5.sp,
                        color = palette.successText,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                DesktopPrimaryButton(
                    text = "登录并全站同步",
                    icon = DesktopIcons.ExternalOpen,
                    enabled = !uiState.busy && uiState.webLoginAvailable,
                    onClick = onSubmitWebPopup,
                )
            }
        }

        AccountLoginMethod.MANUAL_COOKIE -> {
            DesktopAccountSecretField(
                value = cookieInput,
                onValueChange = onCookieChange,
                label = "教务 Cookie（${endpointShortLabel(uiState.endpointMode)}）",
                placeholder = "粘贴 JSESSIONID=...; route=... 或 SESSION=...",
                revealed = revealCookie,
                onToggleReveal = onToggleRevealCookie,
                enabled = !uiState.busy,
                height = 36.dp,
                onSubmit = {
                    if (!uiState.busy && cookieInput.isNotBlank()) {
                        onSubmitCookie()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "仅提取所需教务会话字段进行校验与本地加密保存，不会输出原始 Cookie。",
                    fontSize = 11.5.sp,
                    color = palette.textMuted,
                    modifier = Modifier.weight(1f),
                )
                DesktopPrimaryButton(
                    text = "登录并全站同步",
                    icon = DesktopIcons.ShieldCheck,
                    enabled = !uiState.busy && cookieInput.isNotBlank(),
                    onClick = onSubmitCookie,
                )
            }
        }
    }
}
