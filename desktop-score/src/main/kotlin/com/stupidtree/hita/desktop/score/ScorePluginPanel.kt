package com.stupidtree.hita.desktop.score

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import javax.swing.SwingUtilities

/**
 * 桌面端成绩查询与 GPA 分析交互面板（Porcelain 2.0 / Carbon Slate 2.0）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在不组合 UI 时提前解析 Compose Material 类。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ScorePluginPanel(
    controller: ScoreController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var revealPassword by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var revealCookie by remember { mutableStateOf(false) }
    var showConnectionForm by remember { mutableStateOf(false) }
    var showManualCookie by remember(controller) { mutableStateOf(false) }
    var showJsonImportBox by remember { mutableStateOf(false) }
    var jsonFixtureInput by remember { mutableStateOf("") }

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
    val palette = remember(t.isLight) { ScoreVisualPalette.forTheme(t.isLight) }
    val connected = uiState.loggedIn && !uiState.sessionExpired

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScoreStatusHeaderBar(
                    uiState = uiState,
                    connected = connected,
                    showConnectionForm = showConnectionForm,
                    showJsonImportBox = showJsonImportBox,
                    webLoginAvailable = controller.webLoginAvailable,
                    onRefresh = { controller.refreshScores() },
                    onToggleConnectionForm = { showConnectionForm = !showConnectionForm },
                    onToggleJsonImport = { showJsonImportBox = !showJsonImportBox },
                    onConnectShared = { controller.connectFromSharedSession() },
                    onOpenAutoLogin = { controller.openAutoLogin() },
                    onLoadDemo = { controller.loadDemoDataset() },
                    onLogout = {
                        cookieInput = ""
                        showConnectionForm = false
                        controller.logoutAndClearCredentials()
                    },
                )

                if (connected && showConnectionForm) {
                    PluginCard(padding = 12.dp) {
                        val profile = uiState.profile
                        Text(
                            text = buildString {
                                append("账号：")
                                append(profile?.displayName ?: "深圳教务学生")
                                profile?.maskedStudentId?.let { append("（$it）") }
                                profile?.studentType?.let { append(" · $it") }
                                profile?.school?.let { append(" · $it") }
                            },
                            style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "连接通道：${uiState.connectedBaseUrl ?: uiState.endpointMode.baseUrl}" +
                                (uiState.verifiedAtText?.let { " · 上次校验：$it" } ?: ""),
                            style = tnumTextStyle(fontSize = 12.sp, color = t.textMuted),
                        )
                    }
                }

                if (!connected && (showConnectionForm || uiState.scoresByTerm.isEmpty())) {
                    ScoreLoginCard(
                        uiState = uiState,
                        controller = controller,
                        usernameInput = usernameInput,
                        onUsernameChange = { usernameInput = it },
                        passwordInput = passwordInput,
                        onPasswordChange = { passwordInput = it },
                        revealPassword = revealPassword,
                        onToggleRevealPassword = { revealPassword = !revealPassword },
                        cookieInput = cookieInput,
                        onCookieChange = { cookieInput = it },
                        revealCookie = revealCookie,
                        onToggleRevealCookie = { revealCookie = !revealCookie },
                        showManualCookie = showManualCookie,
                        onToggleManualCookie = { showManualCookie = !showManualCookie },
                        onCredentialLogin = {
                            val user = usernameInput
                            val pass = passwordInput
                            passwordInput = ""
                            controller.loginWithCredentials(user, pass)
                        },
                        onCookieLogin = {
                            val submitted = cookieInput
                            controller.loginWithCookie(submitted)
                            cookieInput = ""
                            showConnectionForm = false
                        },
                    )
                }

                if (showJsonImportBox) {
                    PluginCard(padding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "粘贴脱敏成绩 JSON 数组或 {terms, scores, officialSummary} 对象（仅本地解析，不上传网络）：",
                                fontSize = 12.sp,
                                color = t.textSecondary,
                            )
                            PluginTextField(
                                value = jsonFixtureInput,
                                onValueChange = { jsonFixtureInput = it },
                                label = "脱敏成绩 JSON 夹具",
                                placeholder = "[{...}] 或 {\"terms\": ..., \"scores\": ...}",
                                singleLine = false,
                                enabled = !uiState.busy,
                                height = 84.dp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PluginButton(
                                    text = "解析并导入",
                                    variant = PluginButtonVariant.PRIMARY,
                                    enabled = !uiState.busy && jsonFixtureInput.isNotBlank(),
                                    onClick = {
                                        controller.importJsonFixture(jsonFixtureInput)
                                        showJsonImportBox = false
                                    },
                                )
                                PluginButton(
                                    text = "清空",
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    onClick = { jsonFixtureInput = "" },
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginSegmentedTabs(
                            items = remember { ScoreQueryType.entries.map { SegmentedTabItem(it, it.label) } },
                            selected = uiState.queryType,
                            onSelect = { if (!uiState.busy) controller.selectQueryType(it) },
                        )
                        PluginTextField(
                            value = uiState.searchQuery,
                            onValueChange = { controller.updateSearchQuery(it) },
                            placeholder = "搜索课程名、代码、类别或学期…",
                            modifier = Modifier.width(280.dp),
                            height = 34.dp,
                            allowClear = true,
                        )
                    }

                    if (uiState.visibleCourses.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PluginButton(
                                text = "导出 Markdown",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                                onClick = { controller.exportMarkdownReport() },
                            )
                            PluginButton(
                                text = "导出 CSV",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                                onClick = { controller.exportCsvReport() },
                            )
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
                ScoreHeroSummaryCard(
                    uiState = uiState,
                    palette = palette,
                    onResetExcluded = { controller.resetExcludedCourses() },
                )
                ScoreFilterBarCard(uiState = uiState, controller = controller)
                ScoreCourseListCard(uiState = uiState, palette = palette, controller = controller)
            }
        }

        uiState.selectedCourseDetail?.let { detail ->
            CourseScoreDetailOverlay(
                item = detail,
                palette = palette,
                onDismiss = { controller.selectCourseDetail(null) },
            )
        }
    }
}

@Composable
private fun ScoreStatusHeaderBar(
    uiState: ScoreUiState,
    connected: Boolean,
    showConnectionForm: Boolean,
    showJsonImportBox: Boolean,
    webLoginAvailable: Boolean,
    onRefresh: () -> Unit,
    onToggleConnectionForm: () -> Unit,
    onToggleJsonImport: () -> Unit,
    onConnectShared: () -> Unit,
    onOpenAutoLogin: () -> Unit,
    onLoadDemo: () -> Unit,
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (badgeText, badgeTone) = when {
                uiState.sessionExpired -> "会话已过期" to PluginBadgeTone.DANGER
                uiState.loggedIn -> "教务已连接" to PluginBadgeTone.SUCCESS
                uiState.scoresByTerm.isNotEmpty() -> "离线视图" to PluginBadgeTone.INFO
                else -> "未连接" to PluginBadgeTone.NEUTRAL
            }
            PluginBadge(text = badgeText, tone = badgeTone, showDot = true)
            val profileSummary = uiState.profile?.let { p ->
                listOfNotNull(p.displayName, p.maskedStudentId, p.school).joinToString(" · ")
            }
            Text(
                text = profileSummary ?: (uiState.dataSourceLabel?.let { "数据源：$it" } ?: "本地离线存储"),
                style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (connected) {
                PluginButton(
                    text = "刷新成绩",
                    onClick = onRefresh,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
                PluginButton(
                    text = if (showConnectionForm) "收起详情" else "会话详情",
                    onClick = onToggleConnectionForm,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
                PluginButton(
                    text = "退出",
                    onClick = onLogout,
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
            } else {
                PluginButton(
                    text = if (showConnectionForm) "收起登录" else "学号登录",
                    onClick = onToggleConnectionForm,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
                if (uiState.sharedSessionAvailable) {
                    PluginButton(
                        text = "复用教务会话",
                        onClick = onConnectShared,
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        height = 28.dp,
                    )
                }
                if (webLoginAvailable) {
                    PluginButton(
                        text = "网页弹窗登录",
                        onClick = onOpenAutoLogin,
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        height = 28.dp,
                    )
                }
                PluginButton(
                    text = "示例数据",
                    onClick = onLoadDemo,
                    variant = PluginButtonVariant.SUBTLE,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
                PluginButton(
                    text = if (showJsonImportBox) "关闭导入" else "导入 JSON",
                    onClick = onToggleJsonImport,
                    variant = PluginButtonVariant.GHOST,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
                if (uiState.loggedIn || uiState.scoresByTerm.isNotEmpty()) {
                    PluginButton(
                        text = "清除数据",
                        onClick = onLogout,
                        variant = PluginButtonVariant.DANGER_OUTLINE,
                        enabled = !uiState.busy,
                        height = 28.dp,
                    )
                }
            }
        }
    }
}
