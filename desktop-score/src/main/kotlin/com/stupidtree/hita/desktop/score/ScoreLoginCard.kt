package com.stupidtree.hita.desktop.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun ScoreLoginCard(
    uiState: ScoreUiState,
    controller: ScoreController,
    usernameInput: String,
    onUsernameChange: (String) -> Unit,
    passwordInput: String,
    onPasswordChange: (String) -> Unit,
    revealPassword: Boolean,
    onToggleRevealPassword: () -> Unit,
    cookieInput: String,
    onCookieChange: (String) -> Unit,
    revealCookie: Boolean,
    onToggleRevealCookie: () -> Unit,
    showManualCookie: Boolean,
    onToggleManualCookie: () -> Unit,
    onCredentialLogin: () -> Unit,
    onCookieLogin: () -> Unit,
) {
    val t = pluginUiTokens()
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "使用学号与统一身份认证密码登录移动教务接口（自动同步深圳教务、成绩与空教室；密码绝不落盘）。",
                fontSize = 12.sp,
                color = t.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginTextField(
                    value = usernameInput,
                    onValueChange = onUsernameChange,
                    label = "学号",
                    placeholder = "请输入学号",
                    modifier = Modifier.weight(1f),
                    enabled = !uiState.busy,
                    height = 36.dp,
                )
                PluginTextField(
                    value = passwordInput,
                    onValueChange = onPasswordChange,
                    label = "统一身份认证密码",
                    placeholder = "请输入密码",
                    modifier = Modifier.weight(1f),
                    enabled = !uiState.busy,
                    height = 36.dp,
                    visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "登录并同步成绩",
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank(),
                    onClick = onCredentialLogin,
                )
                PluginButton(
                    text = if (revealPassword) "隐藏密码" else "显示密码",
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !uiState.busy,
                    onClick = onToggleRevealPassword,
                )
                PluginButton(
                    text = if (showManualCookie) "收起网页通道/Cookie" else "网页通道 / Cookie",
                    variant = PluginButtonVariant.GHOST,
                    enabled = !uiState.busy,
                    onClick = onToggleManualCookie,
                )
            }
            if (showManualCookie) {
                Divider(color = t.border)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in ScoreEndpointMode.entries) {
                        PluginFilterChip(
                            text = mode.label,
                            selected = uiState.endpointMode == mode,
                            enabled = !uiState.busy,
                            onClick = { controller.selectEndpointMode(mode) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "浏览器打开统一身份认证",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = { controller.openBrowserLogin() },
                    )
                    PluginButton(
                        text = "复制登录链接",
                        variant = PluginButtonVariant.GHOST,
                        enabled = !uiState.busy,
                        onClick = { controller.copyLoginUrl() },
                    )
                }
                PluginTextField(
                    value = cookieInput,
                    onValueChange = onCookieChange,
                    label = "粘贴浏览器教务 Cookie",
                    placeholder = "JSESSIONID=... 或 SESSION=...",
                    enabled = !uiState.busy,
                    height = 36.dp,
                    visualTransformation = if (revealCookie) VisualTransformation.None else PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "验证并同步成绩",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy && cookieInput.isNotBlank(),
                        onClick = onCookieLogin,
                    )
                    PluginButton(
                        text = if (revealCookie) "隐藏 Cookie" else "显示 Cookie",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = onToggleRevealCookie,
                    )
                }
            }
        }
    }
}
