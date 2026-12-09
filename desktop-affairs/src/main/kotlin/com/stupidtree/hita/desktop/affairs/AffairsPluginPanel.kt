package com.stupidtree.hita.desktop.affairs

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
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginStatusBanner
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import javax.swing.SwingUtilities

@Composable
internal fun AffairsPluginPanel(
    controller: AffairsController,
    @Suppress("UNUSED_PARAMETER") apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var selectedTab by remember { mutableStateOf(AffairsTab.XUEGONG) }
    var showManualCookie by remember { mutableStateOf(false) }
    var manualCookieInput by remember { mutableStateOf("") }
    var manualSignKeyInput by remember { mutableStateOf("") }
    var catalogSearchInput by remember { mutableStateOf("") }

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
    val activeService = selectedTab.service
    val activeAuth = uiState.authFor(activeService)
    val totalPending = uiState.totalPendingCount()
    val anyLoggedIn = AffairsServiceKind.entries.any { uiState.authFor(it).loggedIn }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
                    PluginBadge(
                        text = "待办 $totalPending 项",
                        tone = if (totalPending > 0) PluginBadgeTone.WARNING else PluginBadgeTone.SUCCESS,
                        showDot = true,
                    )
                    val connectedNames = AffairsServiceKind.entries
                        .filter { uiState.authFor(it).loggedIn && !uiState.authFor(it).sessionExpired }
                        .joinToString(" · ") { it.label }
                    val summaryText = when {
                        uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage!!
                        connectedNames.isNotBlank() -> "已连接：$connectedNames"
                        else -> "支持学工系统、深圳一站式与校本部办事联动"
                    }
                    Text(
                        text = summaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TnumTextStyle,
                        color = t.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (anyLoggedIn) {
                        PluginButton(
                            text = "全部刷新",
                            onClick = { controller.refreshAll() },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                            height = 28.dp,
                        )
                    }
                    PluginButton(
                        text = "打开原网页",
                        onClick = { controller.openOriginalWebPage(activeService) },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            }

            PluginSegmentedTabs(
                items = AffairsTab.entries.map { tab ->
                    SegmentedTabItem(
                        key = tab,
                        label = tab.label,
                        badgeCount = uiState.pendingCountFor(tab.service),
                        badgeWarning = true,
                    )
                },
                selected = selectedTab,
                onSelect = { tab ->
                    selectedTab = tab
                    showManualCookie = false
                },
                modifier = Modifier.fillMaxWidth(),
            )

            uiState.infoMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.SUCCESS) }
            uiState.errorMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.DANGER) }

            PluginAsyncProgressLine(busy = uiState.busy)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DomainAuthBar(
                service = activeService,
                auth = activeAuth,
                busy = uiState.busy,
                webLoginAvailable = controller.webLoginAvailable,
                webLoginBrowserName = controller.webLoginBrowserName,
                showManual = showManualCookie || !controller.webLoginAvailable || activeAuth.sessionExpired,
                manualCookieInput = manualCookieInput,
                manualSignKeyInput = manualSignKeyInput,
                onToggleManual = { showManualCookie = !showManualCookie },
                onCookieChange = { manualCookieInput = it },
                onSignKeyChange = { manualSignKeyInput = it },
                onAutoLogin = { controller.openAutoLogin(activeService) },
                onSubmitManual = {
                    val raw = manualCookieInput
                    val key = manualSignKeyInput
                    manualCookieInput = ""
                    manualSignKeyInput = ""
                    controller.submitManualCookie(activeService, raw, key)
                },
                onRefresh = { controller.refreshService(activeService) },
                onOpenWeb = { controller.openOriginalWebPage(activeService) },
                onLogout = {
                    manualCookieInput = ""
                    manualSignKeyInput = ""
                    controller.logoutService(activeService)
                },
            )

            when (selectedTab) {
                AffairsTab.XUEGONG -> XuegongTabContent(
                    snapshot = uiState.xuegong,
                    onOpenUrl = { url, label ->
                        controller.openExternalUrl(url, label, AffairsServiceKind.XUEGONG)
                    },
                )

                AffairsTab.IHITSZ -> IhitszTabContent(
                    snapshot = uiState.ihitsz,
                    selectedBox = uiState.selectedIhitszBox,
                    catalogQuery = catalogSearchInput,
                    busy = uiState.busy,
                    onSelectBox = { controller.selectIhitszBox(it) },
                    onQueryChange = { catalogSearchInput = it },
                    onSearchCatalog = { page -> controller.searchIhitszCatalog(catalogSearchInput, pageNo = page) },
                    onOpenUrl = { url, label ->
                        controller.openExternalUrl(url, label, AffairsServiceKind.IHITSZ)
                    },
                )

                AffairsTab.FUWU_HIT -> FuwuHitTabContent(
                    snapshot = uiState.fuwuHit,
                    onOpenUrl = { url, label ->
                        controller.openExternalUrl(url, label, AffairsServiceKind.FUWU_HIT)
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun DomainAuthBar(
    service: AffairsServiceKind,
    auth: ServiceAuthUiState,
    busy: Boolean,
    webLoginAvailable: Boolean,
    webLoginBrowserName: String?,
    showManual: Boolean,
    manualCookieInput: String,
    manualSignKeyInput: String,
    onToggleManual: () -> Unit,
    onCookieChange: (String) -> Unit,
    onSignKeyChange: (String) -> Unit,
    onAutoLogin: () -> Unit,
    onSubmitManual: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: () -> Unit,
    onLogout: () -> Unit,
) {
    val t = pluginUiTokens()
    val connected = auth.loggedIn && !auth.sessionExpired
    if (connected) {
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
                val desc = buildString {
                    append(service.label)
                    append(" · 已连接")
                    auth.userDisplayName?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                    auth.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                }
                Text(
                    text = desc,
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
                    text = "刷新",
                    onClick = onRefresh,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !busy,
                    height = 28.dp,
                )
                PluginButton(
                    text = "原网页",
                    onClick = onOpenWeb,
                    variant = PluginButtonVariant.GHOST,
                    height = 28.dp,
                )
                PluginButton(
                    text = "退出",
                    onClick = onLogout,
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !busy,
                    height = 28.dp,
                )
            }
        }
        return
    }

    PluginSectionCard(
        title = service.label,
        subtitle = if (auth.sessionExpired) {
            "会话已过期，请重新通过 CAS 登录或粘贴新 Cookie"
        } else {
            "支持共享 CAS 静默复用或手动粘贴会话 Cookie"
        },
        trailing = {
            if (webLoginAvailable) {
                PluginButton(
                    text = "CAS 登录（${webLoginBrowserName ?: "内置"}）",
                    onClick = onAutoLogin,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !busy,
                )
            }
            PluginButton(
                text = if (showManual) "收起凭据" else "手动 Cookie",
                onClick = onToggleManual,
                variant = PluginButtonVariant.OUTLINE,
            )
            PluginButton(
                text = "原网页",
                onClick = onOpenWeb,
                variant = PluginButtonVariant.GHOST,
            )
        },
    ) {
        if (auth.sessionExpired) {
            PluginStatusBanner(
                message = "${service.label}会话已过期，需要重新认证后才可同步最新数据。",
                tone = PluginBadgeTone.DANGER,
            )
        }
        if (showManual) {
            PluginTextField(
                value = manualCookieInput,
                onValueChange = onCookieChange,
                label = "会话 Cookie",
                placeholder = "粘贴 ${service.host} 的会话 Cookie…",
                enabled = !busy,
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                allowClear = true,
            )
            if (service == AffairsServiceKind.FUWU_HIT) {
                PluginTextField(
                    value = manualSignKeyInput,
                    onValueChange = onSignKeyChange,
                    label = "签名密钥（可选）",
                    placeholder = "仅在接口要求校验时填写",
                    enabled = !busy,
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                    allowClear = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "验证并连接${service.label}",
                    onClick = onSubmitManual,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !busy && manualCookieInput.isNotBlank(),
                )
            }
        }
    }
}

@Composable
internal fun EmptySectionCard(
    title: String,
    subtitle: String,
) {
    val t = pluginUiTokens()
    PluginSectionCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
            Text(subtitle, fontSize = 12.sp, lineHeight = 18.sp, color = t.textSecondary)
        }
    }
}
