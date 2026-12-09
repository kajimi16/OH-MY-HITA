package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszStudentProfile

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UnifiedEasSessionCard(
    uiState: DesktopAccountUiState,
    connected: Boolean,
    showSwitchAccount: Boolean,
    loginMethod: AccountLoginMethod,
    usernameInput: String,
    passwordInput: String,
    revealPassword: Boolean,
    cookieInput: String,
    revealCookie: Boolean,
    clearBrowserOnLogout: Boolean,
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
    onRefreshSession: () -> Unit,
    onRequestSwitchAccount: () -> Unit,
    onCancelSwitchAccount: () -> Unit,
    onToggleClearBrowserOnLogout: () -> Unit,
    onLogout: () -> Unit,
) {
    val palette = DesktopDesign.palette

    DesktopCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DesktopAsyncProgressLine(busy = uiState.busy)

            if (uiState.busy && !uiState.busyMessage.isNullOrBlank()) {
                AccountInlineBanner(
                    icon = DesktopIcons.Clock,
                    text = uiState.busyMessage,
                    accent = palette.infoText,
                    backgroundColor = palette.infoBg,
                    borderColor = palette.primaryBorder,
                )
            } else if (!uiState.errorMessage.isNullOrBlank()) {
                AccountInlineBanner(
                    icon = DesktopIcons.AlertCircle,
                    text = uiState.errorMessage,
                    accent = palette.dangerText,
                    backgroundColor = palette.dangerBg,
                    borderColor = palette.danger.copy(alpha = 0.35f),
                )
            } else if (!uiState.infoMessage.isNullOrBlank()) {
                AccountInlineBanner(
                    icon = DesktopIcons.CheckCircle,
                    text = uiState.infoMessage,
                    accent = palette.infoText,
                    backgroundColor = palette.infoBg,
                    borderColor = palette.primaryBorder,
                )
            }

            if (!connected || showSwitchAccount) {
                EasLoginFormSection(
                    uiState = uiState,
                    connected = connected,
                    showSwitchAccount = showSwitchAccount,
                    loginMethod = loginMethod,
                    usernameInput = usernameInput,
                    passwordInput = passwordInput,
                    revealPassword = revealPassword,
                    cookieInput = cookieInput,
                    revealCookie = revealCookie,
                    onSelectLoginMethod = onSelectLoginMethod,
                    onSelectEndpointMode = onSelectEndpointMode,
                    onUsernameChange = onUsernameChange,
                    onPasswordChange = onPasswordChange,
                    onToggleRevealPassword = onToggleRevealPassword,
                    onCookieChange = onCookieChange,
                    onToggleRevealCookie = onToggleRevealCookie,
                    onSubmitCredentials = onSubmitCredentials,
                    onSubmitWebPopup = onSubmitWebPopup,
                    onSubmitCookie = onSubmitCookie,
                    onCancelSwitchAccount = onCancelSwitchAccount,
                )
            } else {
                EasConnectedProfileSection(
                    uiState = uiState,
                    clearBrowserOnLogout = clearBrowserOnLogout,
                    onRefreshSession = onRefreshSession,
                    onRequestSwitchAccount = onRequestSwitchAccount,
                    onToggleClearBrowserOnLogout = onToggleClearBrowserOnLogout,
                    onLogout = onLogout,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EasConnectedProfileSection(
    uiState: DesktopAccountUiState,
    clearBrowserOnLogout: Boolean,
    onRefreshSession: () -> Unit,
    onRequestSwitchAccount: () -> Unit,
    onToggleClearBrowserOnLogout: () -> Unit,
    onLogout: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val channelBadgeText = when {
        uiState.usingMobileToken -> "移动教务直连"
        uiState.endpointMode == HitszEasEndpointMode.PROXY -> "校外代理通道"
        else -> "校内教务直连"
    }
    val hasRealProfile = !isPlaceholderEasProfile(
        HitszStudentProfile(
            displayName = uiState.easDisplayName.orEmpty(),
            maskedStudentId = uiState.maskedStudentId,
            school = uiState.department,
            studentType = uiState.studentType,
        ),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DesktopBadge(
            text = "已连接全局教务",
            accent = palette.successText,
            backgroundColor = palette.successBg,
            dotColor = palette.successDot,
        )
        DesktopBadge(
            text = channelBadgeText,
            accent = palette.infoText,
            backgroundColor = palette.infoBg,
        )
        Spacer(Modifier.weight(1f))
        uiState.verifiedAtText?.takeIf { it.isNotBlank() }?.let { verified ->
            Text(
                text = "校验于 $verified",
                fontSize = 11.5.sp,
                style = TabularNumeralStyle,
                color = palette.textMuted,
            )
        }
    }

    if (hasRealProfile) {
        val infoItems = listOf(
            "姓名" to (uiState.easDisplayName?.takeIf { it.isNotBlank() } ?: "已认证学生"),
            "学号" to (uiState.maskedStudentId?.takeIf { it.isNotBlank() } ?: "—"),
            "院系" to (uiState.department?.takeIf { it.isNotBlank() } ?: "—"),
            "培养层次" to (uiState.studentType?.takeIf { it.isNotBlank() } ?: "—"),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            infoItems.forEach { (label, value) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        color = palette.textMuted,
                    )
                    Text(
                        text = value,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularNumeralStyle,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = DesktopIcons.ShieldCheck,
                contentDescription = null,
                tint = palette.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "已通过教务会话认证并自动共享给下方扩展；如需同步显示完整姓名、学号与院系，可点击「切换 / 重登」使用学号密码直连。",
                fontSize = 12.sp,
                color = palette.textSecondary,
                modifier = Modifier.weight(1f),
            )
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DesktopSecondaryButton(
            text = "刷新校验",
            icon = DesktopIcons.Refresh,
            enabled = !uiState.busy,
            onClick = onRefreshSession,
        )
        DesktopSecondaryButton(
            text = "切换 / 重登",
            icon = DesktopIcons.User,
            enabled = !uiState.busy,
            onClick = onRequestSwitchAccount,
        )
        Spacer(Modifier.weight(1f))
        if (uiState.hasSharedBrowserProfile) {
            Row(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !uiState.busy, onClick = onToggleClearBrowserOnLogout)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DesktopCheckBoxSquare(checked = clearBrowserOnLogout)
                Text(
                    text = "同时清除浏览器登录态",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
            }
        }
        DesktopSecondaryButton(
            text = "退出登录",
            icon = DesktopIcons.LogOut,
            accent = palette.dangerText,
            enabled = !uiState.busy,
            onClick = onLogout,
        )
    }
}
