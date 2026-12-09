package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import javax.swing.SwingUtilities

/**
 * 「教务进阶与实验课表」桌面端交互式 Compose 面板（Porcelain 2.0 / Carbon Slate 2.0）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在未组合 UI 时提前解析 Compose Material 类。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun EasAdvancedPluginPanel(
    controller: EasAdvancedController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var showAuthPanel by remember { mutableStateOf(false) }
    var webCookieInput by remember { mutableStateOf("") }
    var mobileUserInput by remember { mutableStateOf("") }
    var mobilePassInput by remember { mutableStateOf("") }
    var limsCookieInput by remember { mutableStateOf("") }
    var pendingWrite by remember { mutableStateOf<PendingWriteAction?>(null) }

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
    val anyConnected = uiState.webLoggedIn || uiState.mobileLoggedIn || uiState.limsLoggedIn

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EasAdvancedStatusBar(
                uiState = uiState,
                controller = controller,
                anyConnected = anyConnected,
                showAuthPanel = showAuthPanel,
                onToggleAuthPanel = { showAuthPanel = !showAuthPanel },
                onLogout = {
                    webCookieInput = ""
                    mobilePassInput = ""
                    limsCookieInput = ""
                    controller.logoutAllAndClear()
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginSegmentedTabs(
                    items = remember { EasAdvancedTab.entries.map { SegmentedTabItem(it, it.label) } },
                    selected = uiState.activeTab,
                    onSelect = { controller.selectTab(it) },
                )

                if (uiState.terms.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("学期", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                        for (term in uiState.terms) {
                            PluginFilterChip(
                                text = term.displayName,
                                selected = uiState.selectedTerm?.termKey == term.termKey,
                                onClick = { controller.selectTerm(term.termKey) },
                            )
                        }
                    }
                }
            }

            PluginAsyncProgressLine(busy = uiState.busy)
            if (uiState.busy && uiState.busyMessage != null) {
                Text(uiState.busyMessage!!, fontSize = 11.sp, color = t.textMuted)
            }
            uiState.infoMessage?.let { PluginBanner(text = it, tone = PluginBadgeTone.INFO) }
            uiState.errorMessage?.let { PluginBanner(text = it, tone = PluginBadgeTone.DANGER) }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showAuthPanel) {
                AuthManagementSection(
                    uiState = uiState,
                    controller = controller,
                    webCookieInput = webCookieInput,
                    onWebCookieChange = { webCookieInput = it },
                    mobileUserInput = mobileUserInput,
                    onMobileUserChange = { mobileUserInput = it },
                    mobilePassInput = mobilePassInput,
                    onMobilePassChange = { mobilePassInput = it },
                    limsCookieInput = limsCookieInput,
                    onLimsCookieChange = { limsCookieInput = it },
                    onClearSecrets = {
                        webCookieInput = ""
                        mobilePassInput = ""
                        limsCookieInput = ""
                    },
                )
            }

            when (uiState.activeTab) {
                EasAdvancedTab.EXAMS -> ExamsTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.CREDITS_PLAN -> CreditsAndPlanTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.CALENDAR_CATALOG -> CalendarAndCatalogTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.LIMS -> LimsTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.TOOLS_WRITE -> ToolsAndWriteTabContent(
                    uiState = uiState,
                    controller = controller,
                    onRequestWrite = { pendingWrite = it },
                )
            }
        }
    }

    pendingWrite?.let { action ->
        WriteConfirmationDialog(
            action = action,
            consentSummary = uiState.writeConsentSummary,
            controller = controller,
            onDismiss = { pendingWrite = null },
        )
    }
}

@Composable
private fun EasAdvancedStatusBar(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    anyConnected: Boolean,
    showAuthPanel: Boolean,
    onToggleAuthPanel: () -> Unit,
    onLogout: () -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginBadge(
                text = when {
                    uiState.webSessionExpired -> "网页过期"
                    uiState.webLoggedIn -> "网页已连"
                    else -> "网页未连"
                },
                tone = when {
                    uiState.webSessionExpired -> PluginBadgeTone.DANGER
                    uiState.webLoggedIn -> PluginBadgeTone.SUCCESS
                    else -> PluginBadgeTone.NEUTRAL
                },
                showDot = true,
            )
            PluginBadge(
                text = if (uiState.mobileLoggedIn) "移动已连" else "移动未连",
                tone = if (uiState.mobileLoggedIn) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                showDot = true,
            )
            PluginBadge(
                text = if (uiState.limsLoggedIn) "实验中心已连" else "实验中心未连",
                tone = if (uiState.limsLoggedIn) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                showDot = true,
            )
            val profileText = uiState.profile?.let { p ->
                listOfNotNull(p.displayName, p.maskedStudentId, p.school, p.major).joinToString(" · ")
            } ?: "考试座位 · 学分审计 · 校历 · 实验课表"
            Text(
                text = profileText,
                style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (controller.webLoginAvailable && !uiState.webLoggedIn) {
                PluginButton(
                    text = "弹窗登录教务",
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy,
                    height = 28.dp,
                    onClick = { controller.openWebAutoLogin() },
                )
            }
            PluginButton(
                text = if (showAuthPanel) "收起会话管理" else "会话管理",
                variant = if (anyConnected) PluginButtonVariant.OUTLINE else PluginButtonVariant.SUBTLE,
                enabled = !uiState.busy,
                height = 28.dp,
                onClick = onToggleAuthPanel,
            )
            if (uiState.sharedSessionAvailable) {
                PluginButton(
                    text = "复用共享会话",
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !uiState.busy,
                    height = 28.dp,
                    onClick = { controller.connectFromSharedSession() },
                )
            }
            PluginButton(
                text = "原教务网页",
                variant = PluginButtonVariant.GHOST,
                enabled = !uiState.busy,
                height = 28.dp,
                onClick = { controller.openOriginalEasWebPage() },
            )
            if (anyConnected) {
                PluginButton(
                    text = "退出",
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !uiState.busy,
                    height = 28.dp,
                    onClick = onLogout,
                )
            }
        }
    }
}

@Composable
private fun WriteConfirmationDialog(
    action: PendingWriteAction,
    consentSummary: String,
    controller: EasAdvancedController,
    onDismiss: () -> Unit,
) {
    val t = pluginUiTokens()
    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = t.card,
        contentColor = t.textPrimary,
        title = { Text(action.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(action.detail, fontSize = 13.sp, lineHeight = 19.sp, color = t.textPrimary)
                Text(consentSummary, fontSize = 11.sp, lineHeight = 16.sp, color = t.textMuted)
            }
        },
        dismissButton = {
            Row(modifier = Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "打开原教务网页",
                    variant = PluginButtonVariant.OUTLINE,
                    onClick = {
                        onDismiss()
                        controller.openOriginalEasWebPage()
                    },
                )
                PluginButton(text = "取消", variant = PluginButtonVariant.GHOST, onClick = onDismiss)
            }
        },
        confirmButton = {
            Row(modifier = Modifier.padding(end = 8.dp, bottom = 8.dp)) {
                PluginButton(
                    text = "确认提交",
                    variant = PluginButtonVariant.PRIMARY,
                    onClick = {
                        onDismiss()
                        when (action) {
                            is PendingWriteAction.PinFavorite -> controller.pinFavorite(action.qxdm)
                            is PendingWriteAction.UnpinFavorite -> controller.unpinFavorite(action.qxdm)
                            is PendingWriteAction.AddSchedule -> controller.addPersonalSchedule(
                                action.itemTitle,
                                action.content,
                                action.timeText,
                                action.categoryCode,
                            )
                            is PendingWriteAction.DeleteSchedule -> controller.deletePersonalSchedule(action.item.id)
                            is PendingWriteAction.AddToCart -> controller.addMobileToSelectionCart(action.course, action.modeCode)
                        }
                    },
                )
            }
        },
    )
}
