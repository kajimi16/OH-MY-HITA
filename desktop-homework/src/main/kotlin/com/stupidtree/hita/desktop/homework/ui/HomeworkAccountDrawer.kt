package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.homework.grader.GraderSessionPolicy
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun AccountsAndLoginDrawer(
    controller: HomeworkController,
    uiState: HomeworkUiState,
    showGraderConnect: Boolean,
    onToggleGraderConnect: () -> Unit,
    showGeniusTaConnect: Boolean,
    onToggleGeniusTaConnect: () -> Unit,
    graderAuthMode: GraderAuthMode,
    onGraderAuthModeChange: (GraderAuthMode) -> Unit,
    graderUsername: String,
    onGraderUsernameChange: (String) -> Unit,
    graderPassword: String,
    onGraderPasswordChange: (String) -> Unit,
    graderCookieInput: String,
    onGraderCookieInputChange: (String) -> Unit,
    geniusTaAuthMode: GeniusTaAuthMode,
    onGeniusTaAuthModeChange: (GeniusTaAuthMode) -> Unit,
    geniusTaUsername: String,
    onGeniusTaUsernameChange: (String) -> Unit,
    geniusTaPassword: String,
    onGeniusTaPasswordChange: (String) -> Unit,
    geniusTaCookieInput: String,
    onGeniusTaCookieInputChange: (String) -> Unit,
    onBrowserHint: (String) -> Unit,
    onCloseDrawer: () -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.card, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "平台账号与连接",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
                modifier = Modifier.weight(1f),
            )
            if (uiState.graderConnected || uiState.geniusTaConnected) {
                PluginButton(
                    text = "收起账号栏",
                    onClick = onCloseDrawer,
                    variant = PluginButtonVariant.GHOST,
                    height = 28.dp,
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlatformConnectionCard(
                modifier = Modifier.weight(1f),
                title = "Grader",
                subtitle = "grader.hitsz.edu.cn · 统一身份认证 / Cookie",
                connected = uiState.graderConnected,
                accountName = uiState.graderAccountName,
                syncing = uiState.graderSyncing,
                lastSyncMillis = uiState.graderLastSyncMillis,
                error = uiState.graderError,
                onConnectClick = onToggleGraderConnect,
                onRefreshClick = { controller.refreshGraderAsync() },
                onDisconnectClick = {
                    onGraderPasswordChange("")
                    onGraderCookieInputChange("")
                    controller.disconnectGrader()
                },
                connectLabel = if (showGraderConnect) "收起登录框" else "连接 / 登录",
                extraActionLabel = if (controller.webLoginAvailable) "一键弹窗登录" else "打开网页",
                onExtraAction = {
                    if (controller.webLoginAvailable) {
                        controller.openGraderAutoLoginAsync { res ->
                            if (res.isSuccess) {
                                onGraderPasswordChange("")
                                onGraderCookieInputChange("")
                            }
                        }
                    } else {
                        onBrowserHint(openExternalBrowser(GraderSessionPolicy.DEFAULT_ORIGIN))
                    }
                },
            )
            PlatformConnectionCard(
                modifier = Modifier.weight(1f),
                title = "GeniusTA",
                subtitle = "geniusta.hitsz.edu.cn:10086 · 账号 / Cookie",
                connected = uiState.geniusTaConnected,
                accountName = uiState.geniusTaAccountName,
                syncing = uiState.geniusTaSyncing,
                lastSyncMillis = uiState.geniusTaLastSyncMillis,
                error = uiState.geniusTaError,
                onConnectClick = onToggleGeniusTaConnect,
                onRefreshClick = { controller.refreshGeniusTaAsync() },
                onDisconnectClick = {
                    onGeniusTaPasswordChange("")
                    onGeniusTaCookieInputChange("")
                    controller.disconnectGeniusTa()
                },
                connectLabel = if (showGeniusTaConnect) "收起登录框" else "连接 / 登录",
            )
        }

        if (showGraderConnect) {
            GraderConnectForm(
                controller = controller,
                syncing = uiState.graderSyncing,
                authMode = graderAuthMode,
                onAuthModeChange = onGraderAuthModeChange,
                username = graderUsername,
                onUsernameChange = onGraderUsernameChange,
                password = graderPassword,
                onPasswordChange = onGraderPasswordChange,
                cookieInput = graderCookieInput,
                onCookieInputChange = onGraderCookieInputChange,
                onClose = onToggleGraderConnect,
            )
        }

        if (showGeniusTaConnect) {
            GeniusTaConnectForm(
                controller = controller,
                syncing = uiState.geniusTaSyncing,
                authMode = geniusTaAuthMode,
                onAuthModeChange = onGeniusTaAuthModeChange,
                username = geniusTaUsername,
                onUsernameChange = onGeniusTaUsernameChange,
                password = geniusTaPassword,
                onPasswordChange = onGeniusTaPasswordChange,
                cookieInput = geniusTaCookieInput,
                onCookieInputChange = onGeniusTaCookieInputChange,
                onClose = onToggleGeniusTaConnect,
            )
        }
    }
}

@Composable
private fun PlatformConnectionCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    connected: Boolean,
    accountName: String?,
    syncing: Boolean,
    lastSyncMillis: Long?,
    error: String?,
    onConnectClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    connectLabel: String? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
                modifier = Modifier.weight(1f),
            )
            PluginBadge(
                text = if (connected) "已连接" else "未连接",
                tone = if (connected) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                showDot = true,
            )
        }
        Text(
            text = if (connected && !accountName.isNullOrBlank()) {
                val syncText = lastSyncMillis?.let { " · 同步于 ${formatDateTime(it)}" } ?: ""
                "账号：$accountName$syncText"
            } else {
                subtitle
            },
            style = tnumTextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = t.textSecondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        PluginAsyncProgressLine(busy = syncing)
        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = t.dangerText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PluginButton(
                text = if (connected) "更新会话" else (connectLabel ?: "连接"),
                onClick = onConnectClick,
                variant = PluginButtonVariant.OUTLINE,
                enabled = !syncing,
                height = 30.dp,
            )
            if (connected) {
                PluginButton(
                    text = "刷新",
                    onClick = onRefreshClick,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !syncing,
                    height = 30.dp,
                )
                PluginButton(
                    text = "退出",
                    onClick = onDisconnectClick,
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !syncing,
                    height = 30.dp,
                )
            } else if (extraActionLabel != null && onExtraAction != null) {
                PluginButton(
                    text = extraActionLabel,
                    onClick = onExtraAction,
                    variant = PluginButtonVariant.GHOST,
                    enabled = !syncing,
                    height = 30.dp,
                )
            }
        }
    }
}
