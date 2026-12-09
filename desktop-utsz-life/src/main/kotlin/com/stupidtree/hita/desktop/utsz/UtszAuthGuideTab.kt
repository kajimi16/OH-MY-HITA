package com.stupidtree.hita.desktop.utsz

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSectionCard
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun AuthGuideTabSection(
    uiState: UtszUiState,
    controller: UtszLifeController,
    tokenInput: String,
    onTokenChange: (String) -> Unit,
    cookieInput: String,
    onCookieChange: (String) -> Unit,
    consoleAppIdInput: String,
    onConsoleAppIdChange: (String) -> Unit,
    onSubmitToken: () -> Unit,
    onSubmitCookie: () -> Unit,
) {
    val t = pluginUiTokens()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PluginSectionCard(
            title = "通道 A：一卡通与水电费令牌",
            trailing = {
                PluginBadge(
                    text = when {
                        uiState.synjonesExpired -> "已失效"
                        uiState.synjonesConnected -> "已连接 ${uiState.verifiedAtText.orEmpty()}".trim()
                        else -> "未导入"
                    },
                    tone = when {
                        uiState.synjonesExpired -> PluginBadgeTone.DANGER
                        uiState.synjonesConnected -> PluginBadgeTone.SUCCESS
                        else -> PluginBadgeTone.WARNING
                    },
                    showDot = true,
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("获取步骤：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Text("1. 在微信打开「深圳大学城一卡通」小程序或校园卡水电页面并完成登录；", fontSize = 12.sp, color = t.textSecondary)
                Text("2. 从请求头中复制 synjones-auth 令牌（支持含 bearer 前缀或纯令牌）；", fontSize = 12.sp, color = t.textSecondary)
                Text("3. 粘贴至下方输入框并点击验证，令牌仅保存在本地受限插件目录。", fontSize = 12.sp, color = t.textSecondary)
            }
            PluginTextField(
                value = tokenInput,
                onValueChange = onTokenChange,
                label = "一卡通令牌（synjones-auth）",
                placeholder = "粘贴令牌或 bearer <token>…",
                enabled = !uiState.busy,
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                allowClear = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "验证并保存令牌",
                    onClick = onSubmitToken,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy && tokenInput.isNotBlank(),
                )
                if (uiState.synjonesConnected) {
                    PluginButton(
                        text = "清除令牌",
                        onClick = { controller.clearSynjonesSession() },
                        variant = PluginButtonVariant.DANGER_OUTLINE,
                        enabled = !uiState.busy,
                    )
                }
            }
        }

        PluginSectionCard(
            title = "通道 B：大学城体育中心会话",
            trailing = {
                PluginBadge(
                    text = when {
                        uiState.sportsExpired -> "已失效"
                        uiState.sportsConnected -> "已连接 ${uiState.sportsVerifiedAtText.orEmpty()}".trim()
                        else -> "未导入"
                    },
                    tone = when {
                        uiState.sportsExpired -> PluginBadgeTone.DANGER
                        uiState.sportsConnected -> PluginBadgeTone.SUCCESS
                        else -> PluginBadgeTone.WARNING
                    },
                    showDot = true,
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("登录与 Cookie 获取指南：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Text("方式 1（推荐）：点击下方「弹窗登录体育中心」，在隔离浏览器完成登录后自动提取会话；", fontSize = 12.sp, color = t.textSecondary)
                Text("方式 2（手动粘贴）：在浏览器打开体育中心网页登录后复制 Cookie 粘贴至下方。", fontSize = 12.sp, color = t.textSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (controller.webLoginAvailable) {
                    PluginButton(
                        text = "弹窗登录体育中心（${controller.webLoginBrowserName ?: "内置"}）",
                        onClick = { controller.openSportsWebLogin(consoleAppIdInput) },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                    )
                }
                PluginButton(
                    text = "系统浏览器打开官网",
                    onClick = { controller.openSportsH5InBrowser() },
                    variant = PluginButtonVariant.OUTLINE,
                )
            }
            PluginTextField(
                value = consoleAppIdInput,
                onValueChange = onConsoleAppIdChange,
                label = "应用标识（Console-Appid）",
                placeholder = "默认 ${UtszLifeClient.DEFAULT_CONSOLE_APP_ID}",
                enabled = !uiState.busy,
                height = 36.dp,
            )
            PluginTextField(
                value = cookieInput,
                onValueChange = onCookieChange,
                label = "体育中心会话 Cookie",
                placeholder = "粘贴 SESSION=... 等 Cookie 值…",
                enabled = !uiState.busy,
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                allowClear = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "验证并保存会话 Cookie",
                    onClick = onSubmitCookie,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy && cookieInput.isNotBlank(),
                )
                if (uiState.sportsConnected) {
                    PluginButton(
                        text = "清除体育会话",
                        onClick = { controller.clearSportsSession() },
                        variant = PluginButtonVariant.DANGER_OUTLINE,
                        enabled = !uiState.busy,
                    )
                }
            }
        }
    }
}
