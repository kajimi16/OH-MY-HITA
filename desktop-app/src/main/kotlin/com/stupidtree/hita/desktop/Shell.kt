package com.stupidtree.hita.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Icon
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopReminderSilence
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.data.DesktopTimetableActions
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import com.stupidtree.hita.desktop.host.RegisteredDesktopPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.SwingUtilities
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties
import java.util.UUID

internal const val APP_NAME = "OH-MY-HITA Desktop"

internal object BuildInfo {
    private val properties: Properties = Properties().apply {
        BuildInfo::class.java.getResourceAsStream("/desktop-build.properties")?.use { load(it) }
    }

    val version: String = properties.getProperty("version", "dev")
    val gradle: String = properties.getProperty("gradle", "unknown")
}

private sealed class ShellNavTarget {
    data object Today : ShellNavTarget()
    data object Timetable : ShellNavTarget()
    data object Plugins : ShellNavTarget()
    data object Account : ShellNavTarget()
    data class PluginPanel(val panel: RegisteredDesktopPanel) : ShellNavTarget()
}

@Composable
internal fun Shell(
    host: DesktopPluginHost,
    pluginsDir: File,
    timetable: TimetableBundle,
    activeTimetableId: String?,
    onActiveTimetableIdChanged: (String?) -> Unit,
    store: TimetableStore?,
    revision: Int,
    agendaRevision: Int,
    startupErrors: List<String>,
    snackbar: SnackbarHostState,
    selectedTab: Int,
    selectedPanelId: String?,
    themeMode: DesktopThemeMode,
    onTabSelected: (Int) -> Unit,
    onPanelSelected: (String?) -> Unit,
    onThemeModeChanged: (DesktopThemeMode) -> Unit,
    trayAvailable: Boolean,
    closeToTray: Boolean,
    reminderEnabled: Boolean,
    reminderLeadMinutes: Int,
    nextCourse: String?,
    onCloseToTrayChanged: (Boolean) -> Unit,
    onReminderEnabledChanged: (Boolean) -> Unit,
    onReminderLeadChanged: (Int) -> Unit,
    reminderSilence: DesktopReminderSilence = DesktopReminderSilence(),
    onReminderSilenceChanged: (DesktopReminderSilence) -> Unit = {},
    marketIndexUrl: String = DesktopConfig.DEFAULT_MARKET_INDEX_URL,
    onMarketIndexUrlChanged: (String) -> Unit = {},
    onPluginsChanged: () -> Unit,
    onTimetableChanged: (TimetableBundle) -> Unit,
    alwaysOnTop: Boolean = false,
    compactPinMode: Boolean = false,
    onAlwaysOnTopChanged: (Boolean) -> Unit = {},
    onToggleCompactPin: () -> Unit = {},
    autostartSupported: Boolean = false,
    autostartEnabled: Boolean = false,
    autostartStatusHint: String? = null,
    autostartBusy: Boolean = false,
    onAutostartChanged: (Boolean) -> Unit = {},
    shortcutBindings: DesktopShortcutBindings = DesktopShortcutBindings.DEFAULT,
    onShortcutBindingsChanged: (DesktopShortcutBindings) -> Unit = {},
    onShortcutRecordingChanged: (Boolean) -> Unit = {},
    shortcutEvent: Pair<Int, TimetableShortcutAction>? = null,
    logger: DesktopLogger? = null,
    hasSharedCasProfile: () -> Boolean = { false },
    onClearSharedCasProfile: () -> Unit = {},
    writeConsentAccepted: Boolean = false,
    writeConsentVersion: Int = DesktopWriteConsentService.DEFAULT_CONSENT_VERSION,
    writeConsentSummary: String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
    onAcceptWriteConsent: () -> Unit = {},
    onRevokeWriteConsent: () -> Unit = {},
    pinnedPanelIds: List<String> = emptyList(),
    recentPanelIds: List<String> = emptyList(),
    onPinnedPanelIdsChanged: (List<String>) -> Unit = {},
    onRecentPanelIdsChanged: (List<String>) -> Unit = {},
    accountController: DesktopAccountController? = null,
    onSetPinnedPanels: (List<String>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val tab = selectedTab.takeIf { it in DesktopConfig.VALID_TAB_RANGE } ?: DesktopConfig.DEFAULT_TAB
    var showSettings by remember { mutableStateOf(false) }
    var settingsSection by remember { mutableStateOf(DesktopSettingsSection.GENERAL) }
    var showQuickJump by remember { mutableStateOf(false) }
    var showManagePinnedDialog by remember { mutableStateOf(false) }
    var showAccountPage by remember { mutableStateOf(false) }
    var sidebarCollapsedManual by remember { mutableStateOf(false) }
    var previousNavTarget by remember { mutableStateOf<ShellNavTarget>(ShellNavTarget.Plugins) }
    var installing by remember { mutableStateOf(false) }
    var reloadingId by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var savingTimetable by remember { mutableStateOf(false) }
    val installed = remember(revision) { host.installedInfo() }
    val pluginPanels = remember(revision) { host.panelEntries() }
    val contributedAgenda = remember(revision, agendaRevision) { host.agendaItems() }
    val activePanel = pluginPanels.firstOrNull { it.entry.id == selectedPanelId }
    var clockMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var accountUiState by remember(accountController) {
        mutableStateOf(accountController?.currentState() ?: DesktopAccountUiState())
    }
    val scope = rememberCoroutineScope()

    if (accountController != null) {
        DisposableEffect(accountController) {
            accountUiState = accountController.currentState()
            val unsubscribe = accountController.addListener { updated ->
                if (SwingUtilities.isEventDispatchThread()) {
                    accountUiState = updated
                } else {
                    SwingUtilities.invokeLater { accountUiState = updated }
                }
            }
            onDispose { unsubscribe() }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            clockMillis = System.currentTimeMillis()
        }
    }

    LaunchedEffect(selectedPanelId, pluginPanels) {
        if (selectedPanelId != null) {
            showAccountPage = false
        }
        if (selectedPanelId != null && activePanel == null) {
            onPanelSelected(null)
        }
    }

    LaunchedEffect(tab) {
        showAccountPage = false
    }

    LaunchedEffect(shortcutEvent) {
        when (shortcutEvent?.second) {
            TimetableShortcutAction.QUICK_JUMP -> showQuickJump = true
            TimetableShortcutAction.TOGGLE_SIDEBAR -> sidebarCollapsedManual = !sidebarCollapsedManual
            else -> Unit
        }
    }

    val activeTarget: ShellNavTarget = when {
        activePanel != null -> ShellNavTarget.PluginPanel(activePanel)
        showAccountPage -> ShellNavTarget.Account
        tab == DesktopConfig.TAB_TODAY -> ShellNavTarget.Today
        tab == DesktopConfig.TAB_TIMETABLE -> ShellNavTarget.Timetable
        else -> ShellNavTarget.Plugins
    }

    LaunchedEffect(activeTarget) {
        if (activeTarget !is ShellNavTarget.PluginPanel && activeTarget !is ShellNavTarget.Account) {
            previousNavTarget = activeTarget
        }
    }

    fun openPanel(panelId: String, source: ShellNavTarget = activeTarget) {
        if (source !is ShellNavTarget.PluginPanel && source !is ShellNavTarget.Account) {
            previousNavTarget = source
        }
        showAccountPage = false
        onRecentPanelIdsChanged(recordRecentPanelId(recentPanelIds, panelId))
        onPanelSelected(panelId)
    }

    fun openAccountPage(source: ShellNavTarget = activeTarget) {
        if (source !is ShellNavTarget.PluginPanel && source !is ShellNavTarget.Account) {
            previousNavTarget = source
        }
        onPanelSelected(null)
        showAccountPage = true
    }

    fun setPinnedPanels(next: List<String>) {
        val normalized = DesktopConfig.normalizePanelIds(next, DesktopConfig.MAX_PINNED_PANEL_IDS)
        onSetPinnedPanels(normalized)
        onPinnedPanelIdsChanged(normalized)
    }

    fun togglePinPanel(panelId: String) {
        if (panelId in pinnedPanelIds) {
            setPinnedPanels(pinnedPanelIds.filterNot { it == panelId })
        } else {
            if (pinnedPanelIds.size >= DesktopConfig.MAX_PINNED_PANEL_IDS) {
                scope.launch {
                    snackbar.showSnackbar("最多置顶 ${DesktopConfig.MAX_PINNED_PANEL_IDS} 个常用扩展，可在「管理置顶」中调整")
                }
                return
            }
            setPinnedPanels(pinnedPanelIds + panelId)
        }
    }

    fun movePinnedPanel(panelId: String, delta: Int) {
        val visibleIds = pinnedPanelIds.filter { id -> pluginPanels.any { it.entry.id == id } }
        val idx = visibleIds.indexOf(panelId)
        val targetIdx = idx + delta
        if (idx < 0 || targetIdx !in visibleIds.indices) return
        val updated = pinnedPanelIds.toMutableList()
        val posA = updated.indexOf(visibleIds[idx])
        val posB = updated.indexOf(visibleIds[targetIdx])
        if (posA >= 0 && posB >= 0) {
            updated[posA] = visibleIds[targetIdx]
            updated[posB] = visibleIds[idx]
            setPinnedPanels(updated)
        }
    }

    fun installFrom(file: File) {
        installing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { installLocalJar(host, pluginsDir, file) }
            }
            installing = false
            result.onSuccess { plugin ->
                onPluginsChanged()
                logger?.info("[plugins] installed local jar id=${plugin.id}")
                snackbar.showSnackbar("已安装 ${plugin.displayName}（${plugin.id}）")
            }.onFailure {
                logger?.error("[plugins] local jar install failed (${file.name})", it)
                snackbar.showSnackbar("安装失败：${it.message ?: it.javaClass.simpleName}")
            }
        }
    }

    fun importIcs(file: File) {
        if (store == null) return
        importing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { importTimetableFile(store, file) }
            }
            importing = false
            result.onSuccess { outcome ->
                val refreshed = withContext(Dispatchers.IO) {
                    runCatching { store.load() }.getOrDefault(outcome.bundle)
                }
                onActiveTimetableIdChanged(outcome.timetableId)
                onTimetableChanged(refreshed)
                snackbar.showSnackbar(
                    "已导入 ${outcome.timetableName}：新增 ${outcome.addedEvents}、更新 ${outcome.updatedEvents}、跳过重复 ${outcome.skippedDuplicates}",
                )
            }.onFailure {
                snackbar.showSnackbar("导入失败：${it.message ?: it.javaClass.simpleName}")
            }
        }
    }

    fun updateTimetable(
        success: String,
        selectId: String?,
        transform: (TimetableBundle) -> TimetableBundle,
    ) {
        if (store == null || savingTimetable || importing) return
        savingTimetable = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { store.update(transform) } }
            savingTimetable = false
            result.onSuccess { updated ->
                if (selectId != null) onActiveTimetableIdChanged(selectId)
                onTimetableChanged(updated)
                snackbar.showSnackbar(success)
            }.onFailure { snackbar.showSnackbar(it.message ?: "课表修改失败") }
        }
    }

    fun exportTimetable(id: String, format: String) {
        val label = timetable.snapshot.timetables.firstOrNull { it.id == id }?.name ?: "课表"
        val target = pickExportTarget(label, format) ?: return
        savingTimetable = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { exportTimetableFile(timetable, target, id, overwrite = false) }
            }
            savingTimetable = false
            result.onSuccess { snackbar.showSnackbar("已导出 ${target.name}") }
                .onFailure { snackbar.showSnackbar("导出失败：${it.message ?: "写入失败"}") }
        }
    }

    if (compactPinMode) {
        Box(modifier = modifier.fillMaxSize().background(palette.canvas).padding(12.dp)) {
            TodayAgendaPage(
                all = timetable,
                preferredTimetableId = activeTimetableId,
                contributedAgenda = contributedAgenda,
                nowMillis = clockMillis,
                onJumpToTimetable = { onTabSelected(DesktopConfig.TAB_TIMETABLE) },
                onJumpToPlugins = { onTabSelected(DesktopConfig.TAB_PLUGINS) },
                alwaysOnTop = alwaysOnTop,
                compactPinMode = true,
                onToggleAlwaysOnTop = { onAlwaysOnTopChanged(!alwaysOnTop) },
                onToggleCompactPin = onToggleCompactPin,
                onOpenPlugin = { pluginId ->
                    val targetPanelId = pluginPanels.firstOrNull { it.pluginId == pluginId }?.entry?.id
                    if (targetPanelId != null) {
                        openPanel(targetPanelId, source = ShellNavTarget.Today)
                    } else {
                        onTabSelected(DesktopConfig.TAB_PLUGINS)
                    }
                },
            )
        }
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().background(palette.sidebar)) {
        val narrowWindow = maxWidth < 760.dp
        val railOnly = narrowWindow || sidebarCollapsedManual
        val sidebarWidth = if (railOnly) 56.dp else 224.dp
        val contentPadding = if (narrowWindow) 14.dp else 20.dp
        val sheetShape = RoundedCornerShape(12.dp)

        Row(modifier = Modifier.fillMaxSize()) {
            // 左侧导航栏（外框同色，衬托右侧单一内嵌工作区画布）
            DesktopSidebar(
                width = sidebarWidth,
                collapsed = railOnly,
                activeTarget = activeTarget,
                installedCount = installed.size,
                pluginPanels = pluginPanels,
                pinnedPanelIds = pinnedPanelIds,
                accountState = accountUiState,
                themeMode = themeMode,
                alwaysOnTop = alwaysOnTop,
                shortcutBindings = shortcutBindings,
                onToggleCollapse = { sidebarCollapsedManual = !sidebarCollapsedManual },
                onOpenQuickJump = { showQuickJump = true },
                onSelectToday = {
                    showAccountPage = false
                    onPanelSelected(null)
                    onTabSelected(DesktopConfig.TAB_TODAY)
                },
                onSelectTimetable = {
                    showAccountPage = false
                    onPanelSelected(null)
                    onTabSelected(DesktopConfig.TAB_TIMETABLE)
                },
                onSelectPlugins = {
                    showAccountPage = false
                    onPanelSelected(null)
                    onTabSelected(DesktopConfig.TAB_PLUGINS)
                },
                onSelectPanel = { panelId -> openPanel(panelId) },
                onTogglePinPanel = { panelId -> togglePinPanel(panelId) },
                onMovePinnedPanel = { panelId, delta -> movePinnedPanel(panelId, delta) },
                onOpenManagePinned = { showManagePinnedDialog = true },
                onSelectAccount = { openAccountPage() },
                onToggleTheme = {
                    onThemeModeChanged(if (themeMode.isDark) DesktopThemeMode.LIGHT else DesktopThemeMode.DARK)
                },
                onToggleAlwaysOnTop = { onAlwaysOnTopChanged(!alwaysOnTop) },
                onOpenSettings = {
                    settingsSection = DesktopSettingsSection.GENERAL
                    showSettings = true
                },
            )

            // 右侧单一内嵌圆角工作区画布 + 26.dp 极细状态条
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(top = 8.dp, end = 8.dp, bottom = 8.dp)
                    .clip(sheetShape)
                    .background(palette.canvas, sheetShape)
                    .border(1.dp, palette.border, sheetShape),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    when {
                        activePanel != null -> {
                            val backLabel: String
                            val backTab: Int
                            when (previousNavTarget) {
                                is ShellNavTarget.Today -> {
                                    backLabel = "返回今日日程"
                                    backTab = DesktopConfig.TAB_TODAY
                                }
                                is ShellNavTarget.Timetable -> {
                                    backLabel = "返回学期课表"
                                    backTab = DesktopConfig.TAB_TIMETABLE
                                }
                                else -> {
                                    backLabel = "返回插件中心"
                                    backTab = DesktopConfig.TAB_PLUGINS
                                }
                            }
                            val isPinned = activePanel.entry.id in pinnedPanelIds
                            Column(modifier = Modifier.fillMaxSize()) {
                                // 单一 46.dp 上下文中控面包屑栏，无嵌套外框
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp)
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    DesktopIconButton(
                                        icon = DesktopIcons.ArrowLeft,
                                        contentDescription = backLabel,
                                        size = 28.dp,
                                        onClick = {
                                            onPanelSelected(null)
                                            onTabSelected(backTab)
                                        },
                                    )
                                    Text(
                                        text = "扩展面板",
                                        fontSize = 13.sp,
                                        color = palette.textMuted,
                                    )
                                    Text(
                                        text = "/",
                                        fontSize = 13.sp,
                                        color = palette.textMuted,
                                    )
                                    DesktopPluginBadge(
                                        pluginId = activePanel.pluginId,
                                        label = activePanel.entry.title,
                                        size = 24.dp,
                                        selected = true,
                                    )
                                    Text(
                                        text = activePanel.entry.title,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    DesktopIconButton(
                                        icon = DesktopIcons.Star,
                                        contentDescription = if (isPinned) "取消置顶到侧边栏" else "置顶到侧边栏",
                                        active = isPinned,
                                        size = 28.dp,
                                        onClick = { togglePinPanel(activePanel.entry.id) },
                                    )
                                    DesktopGhostButton(
                                        text = backLabel,
                                        onClick = {
                                            onPanelSelected(null)
                                            onTabSelected(backTab)
                                        },
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(palette.border),
                                )
                                PluginPanelErrorBoundary(
                                    panel = activePanel,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
                                )
                            }
                        }
                        activeTarget is ShellNavTarget.Account -> {
                            val backLabel: String
                            val backTab: Int
                            when (previousNavTarget) {
                                is ShellNavTarget.Today -> {
                                    backLabel = "返回今日日程"
                                    backTab = DesktopConfig.TAB_TODAY
                                }
                                is ShellNavTarget.Timetable -> {
                                    backLabel = "返回学期课表"
                                    backTab = DesktopConfig.TAB_TIMETABLE
                                }
                                else -> {
                                    backLabel = "返回插件中心"
                                    backTab = DesktopConfig.TAB_PLUGINS
                                }
                            }
                            Column(modifier = Modifier.fillMaxSize()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp)
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    DesktopIconButton(
                                        icon = DesktopIcons.ArrowLeft,
                                        contentDescription = backLabel,
                                        size = 28.dp,
                                        onClick = {
                                            showAccountPage = false
                                            onPanelSelected(null)
                                            onTabSelected(backTab)
                                        },
                                    )
                                    Text(
                                        text = "账号中心",
                                        fontSize = 13.sp,
                                        color = palette.textMuted,
                                    )
                                    Text(
                                        text = "/",
                                        fontSize = 13.sp,
                                        color = palette.textMuted,
                                    )
                                    DesktopUserAvatar(
                                        avatar = accountUiState.avatarData,
                                        displayName = accountUiState.effectiveDisplayName(),
                                        connected = accountUiState.loggedIn && !accountUiState.sessionExpired,
                                        size = 24.dp,
                                        showStatusDot = false,
                                    )
                                    Text(
                                        text = "校园账号与个人资料",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    DesktopGhostButton(
                                        text = backLabel,
                                        onClick = {
                                            showAccountPage = false
                                            onPanelSelected(null)
                                            onTabSelected(backTab)
                                        },
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(palette.border),
                                )
                                if (accountController != null) {
                                    DesktopAccountView(
                                        controller = accountController,
                                        installedPlugins = installed,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 24.dp, vertical = 18.dp),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 24.dp, vertical = 18.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        DesktopEmptyState(
                                            icon = DesktopIcons.User,
                                            title = "校园账号与个人资料",
                                            subtitle = "当前预览模式未挂载账号控制器。",
                                            actionLabel = backLabel,
                                            onAction = {
                                                showAccountPage = false
                                                onPanelSelected(null)
                                                onTabSelected(backTab)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        tab == DesktopConfig.TAB_TODAY -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = contentPadding, vertical = 16.dp),
                        ) {
                            TodayAgendaPage(
                                all = timetable,
                                preferredTimetableId = activeTimetableId,
                                contributedAgenda = contributedAgenda,
                                nowMillis = clockMillis,
                                onJumpToTimetable = { onTabSelected(DesktopConfig.TAB_TIMETABLE) },
                                onJumpToPlugins = { onTabSelected(DesktopConfig.TAB_PLUGINS) },
                                alwaysOnTop = alwaysOnTop,
                                compactPinMode = false,
                                onToggleAlwaysOnTop = { onAlwaysOnTopChanged(!alwaysOnTop) },
                                onToggleCompactPin = onToggleCompactPin,
                                onOpenPlugin = { pluginId ->
                                    val targetPanelId = pluginPanels.firstOrNull { it.pluginId == pluginId }?.entry?.id
                                    if (targetPanelId != null) {
                                        openPanel(targetPanelId, source = ShellNavTarget.Today)
                                    } else {
                                        onPanelSelected(null)
                                        onTabSelected(DesktopConfig.TAB_PLUGINS)
                                    }
                                },
                            )
                        }
                        tab == DesktopConfig.TAB_TIMETABLE -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = contentPadding, vertical = 16.dp),
                        ) {
                            TimetablePage(
                                all = timetable,
                                preferredId = activeTimetableId,
                                storeAvailable = store != null,
                                importing = importing,
                                saving = savingTimetable,
                                onSelect = { onActiveTimetableIdChanged(it) },
                                onUpdate = ::updateTimetable,
                                onExport = ::exportTimetable,
                                shortcutBindings = shortcutBindings,
                                shortcutEvent = shortcutEvent,
                                onImportClick = { pickFile("选择课表文件", ".ics", ".json")?.let { importIcs(it) } },
                            )
                        }
                        else -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = contentPadding, vertical = 16.dp),
                        ) {
                            PluginsPage(
                                host = host,
                                installed = installed,
                                panels = pluginPanels,
                                pluginsDir = pluginsDir,
                                startupErrors = startupErrors,
                                installing = installing,
                                marketIndexUrl = marketIndexUrl,
                                onMarketIndexUrlChanged = onMarketIndexUrlChanged,
                                onPluginsChanged = onPluginsChanged,
                                snackbar = snackbar,
                                logger = logger,
                                onInstallClick = {
                                    pickFile("选择插件 JAR", ".jar")?.let { installFrom(it) }
                                },
                                onOpenPanel = { panelId -> openPanel(panelId, source = ShellNavTarget.Plugins) },
                                reloadingId = reloadingId,
                                diagnosticsRevision = revision,
                                onReload = { id ->
                                    if (reloadingId == null && !installing) {
                                        reloadingId = id
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching { reloadLocalJar(host, pluginsDir, id) }
                                            }
                                            reloadingId = null
                                            onPluginsChanged()
                                            snackbar.showSnackbar(when {
                                                result.isSuccess -> "已重载本地 JAR"
                                                host.isInstalled(id) -> "未能重载，旧版本仍可用。请检查原 JAR 文件或查看开发者诊断。"
                                                else -> "重载失败且旧版未恢复运行，重启会尝试恢复。"
                                            })
                                        }
                                    }
                                },
                                onUninstall = { id ->
                                    scope.launch {
                                        val removed = runCatching { host.uninstall(id) }.getOrDefault(false)
                                        if (removed) {
                                            onPluginsChanged()
                                            snackbar.showSnackbar("已卸载 $id")
                                        } else {
                                            snackbar.showSnackbar("卸载失败：$id 未安装或已移除")
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                // 底部 26.dp 极细状态条
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(palette.border))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .background(palette.subtleSurface.copy(alpha = 0.6f))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val accountConnected = accountUiState.loggedIn && !accountUiState.sessionExpired
                    val dotColor = if (
                        nextCourse != null ||
                        activePanel != null ||
                        (activeTarget is ShellNavTarget.Account && accountConnected)
                    ) {
                        palette.successDot
                    } else {
                        palette.textMuted
                    }
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(dotColor, CircleShape),
                    )
                    Text(
                        text = when {
                            activePanel != null -> if (activePanel.pluginName == activePanel.entry.title) {
                                "扩展面板 · ${activePanel.entry.title}"
                            } else {
                                "${activePanel.pluginName} · ${activePanel.entry.title}"
                            }
                            activeTarget is ShellNavTarget.Account -> if (accountConnected) {
                                "校园账号 · ${accountUiState.effectiveDisplayName()} · 已连接全局教务"
                            } else {
                                "校园账号与个人资料 · 未登录"
                            }
                            tab == DesktopConfig.TAB_TIMETABLE || tab == DesktopConfig.TAB_TODAY ->
                                nextCourse?.let { "下节课：$it" } ?: "暂无即将开始的课程"
                            else -> "OH-MY-HITA Desktop v${BuildInfo.version} · 已安装 ${installed.size} 个扩展"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp,
                        style = TabularNumeralStyle,
                        color = palette.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    val quickJumpHint = shortcutBindings.bindingFor(TimetableShortcutAction.QUICK_JUMP).displayLabel()
                    val helpHint = shortcutBindings.bindingFor(TimetableShortcutAction.TOGGLE_SHORTCUT_HELP).displayLabel()
                    Text(
                        text = "$quickJumpHint 跳转",
                        fontSize = 11.sp,
                        style = TabularNumeralStyle,
                        color = palette.textMuted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { showQuickJump = true }
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                    Text(
                        text = "$helpHint 快捷键",
                        fontSize = 11.sp,
                        style = TabularNumeralStyle,
                        color = palette.textMuted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                settingsSection = DesktopSettingsSection.SHORTCUTS
                                showSettings = true
                            }
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }

    if (showQuickJump) {
        DisposableEffect(Unit) {
            onShortcutRecordingChanged(true)
            onDispose { onShortcutRecordingChanged(false) }
        }
        QuickJumpPaletteDialog(
            pluginPanels = pluginPanels,
            onDismiss = { showQuickJump = false },
            onSelectToday = {
                showQuickJump = false
                showAccountPage = false
                onPanelSelected(null)
                onTabSelected(DesktopConfig.TAB_TODAY)
            },
            onSelectTimetable = {
                showQuickJump = false
                showAccountPage = false
                onPanelSelected(null)
                onTabSelected(DesktopConfig.TAB_TIMETABLE)
            },
            onSelectPlugins = {
                showQuickJump = false
                showAccountPage = false
                onPanelSelected(null)
                onTabSelected(DesktopConfig.TAB_PLUGINS)
            },
            onSelectAccount = {
                showQuickJump = false
                openAccountPage()
            },
            onSelectSettings = {
                showQuickJump = false
                settingsSection = DesktopSettingsSection.GENERAL
                showSettings = true
            },
            onSelectPanel = { panelId ->
                showQuickJump = false
                openPanel(panelId)
            },
        )
    }

    if (showManagePinnedDialog) {
        ManagePinnedPanelsDialog(
            pluginPanels = pluginPanels,
            pinnedPanelIds = pinnedPanelIds,
            maxPinned = DesktopConfig.MAX_PINNED_PANEL_IDS,
            onSave = { nextPinned ->
                setPinnedPanels(nextPinned)
                showManagePinnedDialog = false
            },
            onDismiss = { showManagePinnedDialog = false },
        )
    }

    if (showSettings) {
        var sharedCasProfilePresent by remember(showSettings) { mutableStateOf(hasSharedCasProfile()) }
        DesktopReminderSettings(
            trayAvailable = trayAvailable,
            closeToTray = closeToTray,
            reminderEnabled = reminderEnabled,
            reminderLeadMinutes = reminderLeadMinutes,
            onCloseToTrayChanged = onCloseToTrayChanged,
            onReminderEnabledChanged = onReminderEnabledChanged,
            onReminderLeadChanged = onReminderLeadChanged,
            reminderSilence = reminderSilence,
            onReminderSilenceChanged = onReminderSilenceChanged,
            alwaysOnTop = alwaysOnTop,
            onAlwaysOnTopChanged = onAlwaysOnTopChanged,
            autostartSupported = autostartSupported,
            autostartEnabled = autostartEnabled,
            autostartStatusHint = autostartStatusHint,
            autostartBusy = autostartBusy,
            onAutostartChanged = onAutostartChanged,
            shortcutBindings = shortcutBindings,
            onShortcutBindingsChanged = onShortcutBindingsChanged,
            onShortcutRecordingChanged = onShortcutRecordingChanged,
            initialSection = settingsSection,
            pluginsDirPath = pluginsDir.absolutePath,
            hasSharedCasProfile = sharedCasProfilePresent,
            onClearSharedCasProfile = {
                scope.launch {
                    withContext(Dispatchers.IO) { onClearSharedCasProfile() }
                    sharedCasProfilePresent = hasSharedCasProfile()
                }
            },
            writeConsentAccepted = writeConsentAccepted,
            writeConsentVersion = writeConsentVersion,
            writeConsentSummary = writeConsentSummary,
            onAcceptWriteConsent = onAcceptWriteConsent,
            onRevokeWriteConsent = onRevokeWriteConsent,
            onDismiss = {
                onShortcutRecordingChanged(false)
                showSettings = false
            },
        )
    }
}

@Composable
private fun DesktopSidebar(
    width: androidx.compose.ui.unit.Dp,
    collapsed: Boolean,
    activeTarget: ShellNavTarget,
    installedCount: Int,
    pluginPanels: List<RegisteredDesktopPanel>,
    pinnedPanelIds: List<String>,
    accountState: DesktopAccountUiState,
    themeMode: DesktopThemeMode,
    alwaysOnTop: Boolean,
    shortcutBindings: DesktopShortcutBindings,
    onToggleCollapse: () -> Unit,
    onOpenQuickJump: () -> Unit,
    onSelectToday: () -> Unit,
    onSelectTimetable: () -> Unit,
    onSelectPlugins: () -> Unit,
    onSelectPanel: (String) -> Unit,
    onTogglePinPanel: (String) -> Unit,
    onMovePinnedPanel: (String, Int) -> Unit,
    onOpenManagePinned: () -> Unit,
    onSelectAccount: () -> Unit,
    onToggleTheme: () -> Unit,
    onToggleAlwaysOnTop: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val appIcon = remember { loadDesktopWindowIcon() }
    val pinnedPanels = remember(pluginPanels, pinnedPanelIds) {
        pinnedPanelIds.mapNotNull { id -> pluginPanels.firstOrNull { it.entry.id == id } }
    }
    val pinnedSet = remember(pinnedPanels) { pinnedPanels.map { it.entry.id }.toSet() }
    val unpinnedPanels = remember(pluginPanels, pinnedSet) {
        pluginPanels.filterNot { it.entry.id in pinnedSet }
    }
    var allExpanded by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .background(palette.sidebar)
            .padding(horizontal = if (collapsed) 8.dp else 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // 品牌区 + 折叠开关
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.spacedBy(8.dp),
        ) {
            if (appIcon != null) {
                Image(
                    painter = appIcon,
                    contentDescription = APP_NAME,
                    modifier = Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)),
                )
            } else {
                DesktopVectorBadge(
                    icon = DesktopIcons.BrandHita,
                    accent = palette.primary,
                    contentDescription = APP_NAME,
                    size = 26.dp,
                    selected = true,
                )
            }
            if (!collapsed) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "OH-MY-HITA",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = "Desktop",
                        fontSize = 10.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                    )
                }
                DesktopIconButton(
                    icon = DesktopIcons.Sidebar,
                    contentDescription = "折叠侧边栏",
                    onClick = onToggleCollapse,
                    size = 28.dp,
                )
            }
        }

        if (collapsed) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                DesktopIconButton(
                    icon = DesktopIcons.Sidebar,
                    contentDescription = "展开侧边栏",
                    onClick = onToggleCollapse,
                    size = 28.dp,
                )
            }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                DesktopIconButton(
                    icon = DesktopIcons.Search,
                    contentDescription = "快速跳转",
                    onClick = onOpenQuickJump,
                    size = 30.dp,
                )
            }
        } else {
            val jumpShortcut = shortcutBindings.bindingFor(TimetableShortcutAction.QUICK_JUMP).displayLabel()
            val triggerShape = RoundedCornerShape(8.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .clip(triggerShape)
                    .background(palette.subtleSurface, triggerShape)
                    .border(1.dp, palette.border, triggerShape)
                    .clickable(onClick = onOpenQuickJump)
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(DesktopIcons.Search, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(13.dp))
                Text(
                    text = "快速跳转…",
                    fontSize = 12.sp,
                    color = palette.textMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text(
                    text = jumpShortcut,
                    fontSize = 10.5.sp,
                    style = TabularNumeralStyle,
                    color = palette.textMuted,
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        if (!collapsed) {
            SidebarSectionTitle("工作台")
        }

        SidebarNavItem(
            label = "今日日程",
            icon = DesktopIcons.Today,
            selected = activeTarget is ShellNavTarget.Today,
            collapsed = collapsed,
            shortcutHint = shortcutBindings.bindingFor(TimetableShortcutAction.SWITCH_TAB_TODAY).displayLabel(),
            onClick = onSelectToday,
        )
        SidebarNavItem(
            label = "学期课表",
            icon = DesktopIcons.Timetable,
            selected = activeTarget is ShellNavTarget.Timetable,
            collapsed = collapsed,
            shortcutHint = shortcutBindings.bindingFor(TimetableShortcutAction.SWITCH_TAB_TIMETABLE).displayLabel(),
            onClick = onSelectTimetable,
        )
        SidebarNavItem(
            label = "插件中心",
            icon = DesktopIcons.Plugins,
            selected = activeTarget is ShellNavTarget.Plugins,
            collapsed = collapsed,
            badgeText = if (!collapsed && installedCount > 0) installedCount.toString() else null,
            shortcutHint = shortcutBindings.bindingFor(TimetableShortcutAction.SWITCH_TAB_PLUGINS).displayLabel(),
            onClick = onSelectPlugins,
        )

        if (pluginPanels.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (pinnedPanels.isNotEmpty()) {
                    if (!collapsed) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "已置顶",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "管理",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable(onClick = onOpenManagePinned)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    pinnedPanels.forEachIndexed { index, panel ->
                        val isSelected = activeTarget is ShellNavTarget.PluginPanel &&
                            activeTarget.panel.entry.id == panel.entry.id
                        SidebarPluginPanelItem(
                            panel = panel,
                            selected = isSelected,
                            pinned = true,
                            collapsed = collapsed,
                            canMoveUp = index > 0,
                            canMoveDown = index < pinnedPanels.lastIndex,
                            onClick = { onSelectPanel(panel.entry.id) },
                            onTogglePin = { onTogglePinPanel(panel.entry.id) },
                            onMoveUp = { onMovePinnedPanel(panel.entry.id, -1) },
                            onMoveDown = { onMovePinnedPanel(panel.entry.id, 1) },
                            onManagePinned = onOpenManagePinned,
                        )
                    }
                } else if (!collapsed) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable(onClick = onOpenManagePinned)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "暂无置顶 · 点击「管理置顶」添加常用扩展",
                            fontSize = 10.5.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (unpinnedPanels.isNotEmpty()) {
                    if (pinnedPanels.isNotEmpty() || !collapsed) {
                        Spacer(Modifier.height(4.dp))
                    }
                    if (!collapsed) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { allExpanded = !allExpanded }
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "全部扩展 (${unpinnedPanels.size})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                style = TabularNumeralStyle,
                                color = palette.textMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (allExpanded) DesktopIcons.ChevronUp else DesktopIcons.ChevronDown,
                                contentDescription = if (allExpanded) "收起" else "展开",
                                tint = palette.textMuted,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                    if (collapsed || allExpanded) {
                        unpinnedPanels.forEach { panel ->
                            val isSelected = activeTarget is ShellNavTarget.PluginPanel &&
                                activeTarget.panel.entry.id == panel.entry.id
                            SidebarPluginPanelItem(
                                panel = panel,
                                selected = isSelected,
                                pinned = false,
                                collapsed = collapsed,
                                onClick = { onSelectPanel(panel.entry.id) },
                                onTogglePin = { onTogglePinPanel(panel.entry.id) },
                                onManagePinned = onOpenManagePinned,
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        // 校园账号与头像入口（位于底部工具区分割线上方）
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (collapsed) Alignment.Center else Alignment.CenterStart,
        ) {
            SidebarUserProfileCard(
                accountState = accountState,
                collapsed = collapsed,
                selected = activeTarget is ShellNavTarget.Account,
                onClick = onSelectAccount,
            )
        }

        // 底部工具操作区
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.border),
        )
        if (collapsed) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DesktopIconButton(
                    icon = if (themeMode.isDark) DesktopIcons.Sun else DesktopIcons.Moon,
                    contentDescription = "切换深浅色",
                    onClick = onToggleTheme,
                )
                DesktopIconButton(
                    icon = DesktopIcons.Pin,
                    contentDescription = "窗口置顶",
                    active = alwaysOnTop,
                    onClick = onToggleAlwaysOnTop,
                )
                DesktopIconButton(
                    icon = DesktopIcons.Settings,
                    contentDescription = "桌面设置",
                    onClick = onOpenSettings,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                DesktopGhostButton(
                    text = if (themeMode.isDark) "深色" else "浅色",
                    icon = if (themeMode.isDark) DesktopIcons.Moon else DesktopIcons.Sun,
                    color = palette.textSecondary,
                    onClick = onToggleTheme,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopIconButton(
                        icon = DesktopIcons.Pin,
                        contentDescription = "窗口置顶",
                        active = alwaysOnTop,
                        onClick = onToggleAlwaysOnTop,
                    )
                    DesktopIconButton(
                        icon = DesktopIcons.Settings,
                        contentDescription = "桌面设置",
                        onClick = onOpenSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun SidebarSectionTitle(title: String) {
    Text(
        text = title,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = DesktopDesign.palette.textMuted,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
    )
}

@Composable
private fun SidebarNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    collapsed: Boolean,
    badgeText: String? = null,
    shortcutHint: String? = null,
    onClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> palette.selectedSurface
        hovered -> palette.hoverSurface
        else -> Color.Transparent
    }
    val fg = if (selected) palette.primary else palette.textSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(shape)
            .background(bg, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (collapsed) 0.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.spacedBy(9.dp),
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(16.dp))
        if (!collapsed) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) palette.primary else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hovered && shortcutHint != null) {
                Text(
                    text = shortcutHint,
                    fontSize = 10.5.sp,
                    style = TabularNumeralStyle,
                    color = palette.textMuted,
                )
            }
            if (badgeText != null) {
                Box(
                    modifier = Modifier
                        .background(
                            if (selected) palette.primary.copy(alpha = 0.14f) else palette.card,
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularNumeralStyle,
                        color = fg,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarPluginPanelItem(
    panel: RegisteredDesktopPanel,
    selected: Boolean,
    pinned: Boolean,
    collapsed: Boolean,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onManagePinned: () -> Unit = {},
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> palette.selectedSurface
        hovered -> palette.hoverSurface
        else -> Color.Transparent
    }

    ContextMenuArea(items = {
        buildList {
            add(ContextMenuItem(if (pinned) "取消置顶" else "置顶到侧边栏", onTogglePin))
            if (pinned && canMoveUp) {
                add(ContextMenuItem("上移一位", onMoveUp))
            }
            if (pinned && canMoveDown) {
                add(ContextMenuItem("下移一位", onMoveDown))
            }
            add(ContextMenuItem("管理置顶…", onManagePinned))
        }
    }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(shape)
                .background(bg, shape)
                .hoverable(interaction)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = if (collapsed) 0.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.spacedBy(8.dp),
        ) {
            DesktopPluginBadge(
                pluginId = panel.pluginId,
                label = panel.entry.title,
                size = 22.dp,
                selected = selected,
            )
            if (!collapsed) {
                Text(
                    text = panel.entry.title,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) palette.primary else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (pinned || hovered) {
                    Icon(
                        imageVector = DesktopIcons.Star,
                        contentDescription = if (pinned) "取消置顶" else "置顶面板",
                        tint = if (pinned) palette.primary else palette.textMuted,
                        modifier = Modifier
                            .size(13.dp)
                            .clickable(onClick = onTogglePin),
                    )
                }
            }
        }
    }
}

private sealed class QuickJumpTarget {
    data object Today : QuickJumpTarget()
    data object Timetable : QuickJumpTarget()
    data object Plugins : QuickJumpTarget()
    data object Account : QuickJumpTarget()
    data object Settings : QuickJumpTarget()
    data class Panel(val panel: RegisteredDesktopPanel) : QuickJumpTarget()
}

private data class QuickJumpItem(
    val title: String,
    val subtitle: String,
    val searchCorpus: String,
    val target: QuickJumpTarget,
)

@Composable
private fun QuickJumpPaletteDialog(
    pluginPanels: List<RegisteredDesktopPanel>,
    onDismiss: () -> Unit,
    onSelectToday: () -> Unit,
    onSelectTimetable: () -> Unit,
    onSelectPlugins: () -> Unit,
    onSelectAccount: () -> Unit,
    onSelectSettings: () -> Unit,
    onSelectPanel: (String) -> Unit,
) {
    val palette = DesktopDesign.palette
    var query by remember { mutableStateOf("") }
    var highlightedIndex by remember { mutableStateOf(0) }
    val focusRequester = remember { FocusRequester() }

    val allItems = remember(pluginPanels) {
        buildList {
            add(QuickJumpItem("今日日程", "工作台 · 今日课程与 DDL", "今日日程 today jrrc", QuickJumpTarget.Today))
            add(QuickJumpItem("学期课表", "工作台 · 周视图与课程管理", "学期课表 timetable xqkb", QuickJumpTarget.Timetable))
            add(QuickJumpItem("插件中心", "工作台 · 已安装与在线市场", "插件中心 plugins market cjzx", QuickJumpTarget.Plugins))
            add(QuickJumpItem("校园账号与个人资料", "账号 · HITSZ 教务会话与头像设置", "校园账号与个人资料 account profile login zh", QuickJumpTarget.Account))
            add(QuickJumpItem("桌面设置", "常规、账号与快捷键", "桌面设置 settings sz", QuickJumpTarget.Settings))
            pluginPanels.forEach { panel ->
                add(
                    QuickJumpItem(
                        title = panel.entry.title,
                        subtitle = "扩展面板 · ${panel.pluginName}",
                        searchCorpus = "${panel.entry.title} ${panel.pluginName} ${panel.pluginId} ${panel.entry.id}",
                        target = QuickJumpTarget.Panel(panel),
                    ),
                )
            }
        }
    }

    val filtered = remember(allItems, query) {
        val q = query.trim()
        if (q.isEmpty()) allItems
        else allItems.filter { it.searchCorpus.contains(q, ignoreCase = true) }
    }

    LaunchedEffect(filtered.size) {
        if (highlightedIndex >= filtered.size) {
            highlightedIndex = (filtered.size - 1).coerceAtLeast(0)
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun activate(item: QuickJumpItem) {
        when (val t = item.target) {
            QuickJumpTarget.Today -> onSelectToday()
            QuickJumpTarget.Timetable -> onSelectTimetable()
            QuickJumpTarget.Plugins -> onSelectPlugins()
            QuickJumpTarget.Account -> onSelectAccount()
            QuickJumpTarget.Settings -> onSelectSettings()
            is QuickJumpTarget.Panel -> onSelectPanel(t.panel.entry.id)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = {
            Column(
                modifier = Modifier
                    .widthIn(min = 440.dp, max = 540.dp)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.Escape -> {
                                onDismiss()
                                true
                            }
                            Key.DirectionDown -> {
                                if (filtered.isNotEmpty()) {
                                    highlightedIndex = (highlightedIndex + 1) % filtered.size
                                }
                                true
                            }
                            Key.DirectionUp -> {
                                if (filtered.isNotEmpty()) {
                                    highlightedIndex = (highlightedIndex - 1 + filtered.size) % filtered.size
                                }
                                true
                            }
                            Key.Enter -> {
                                filtered.getOrNull(highlightedIndex)?.let(::activate)
                                true
                            }
                            else -> false
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DesktopSearchField(
                    value = query,
                    onValueChange = {
                        query = it
                        highlightedIndex = 0
                    },
                    placeholder = "输入页面或插件名称快速跳转…",
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            text = "没有匹配「$query」的页面或扩展面板",
                            fontSize = 13.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                        )
                    } else {
                        filtered.forEachIndexed { idx, item ->
                            val active = idx == highlightedIndex
                            val shape = RoundedCornerShape(8.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(if (active) palette.selectedSurface else Color.Transparent, shape)
                                    .clickable { activate(item) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                when (val t = item.target) {
                                    is QuickJumpTarget.Panel -> DesktopPluginBadge(
                                        pluginId = t.panel.pluginId,
                                        label = t.panel.entry.title,
                                        size = 24.dp,
                                        selected = active,
                                    )
                                    else -> {
                                        val icon = when (t) {
                                            QuickJumpTarget.Today -> DesktopIcons.Today
                                            QuickJumpTarget.Timetable -> DesktopIcons.Timetable
                                            QuickJumpTarget.Plugins -> DesktopIcons.Plugins
                                            QuickJumpTarget.Account -> DesktopIcons.User
                                            QuickJumpTarget.Settings -> DesktopIcons.Settings
                                            is QuickJumpTarget.Panel -> DesktopIcons.Plugins
                                        }
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (active) palette.primary else palette.textSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = item.title,
                                        fontSize = 13.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) palette.primary else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.subtitle,
                                        fontSize = 11.5.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (active) {
                                    Text(
                                        text = "Enter",
                                        fontSize = 11.sp,
                                        style = TabularNumeralStyle,
                                        color = palette.textMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            DesktopGhostButton(text = "关闭 (Esc)", onClick = onDismiss)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimetablePage(
    all: TimetableBundle,
    preferredId: String?,
    storeAvailable: Boolean,
    importing: Boolean,
    saving: Boolean,
    onSelect: (String) -> Unit,
    onUpdate: (String, String?, (TimetableBundle) -> TimetableBundle) -> Unit,
    onExport: (String, String) -> Unit,
    shortcutBindings: DesktopShortcutBindings,
    shortcutEvent: Pair<Int, TimetableShortcutAction>?,
    onImportClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val selected = DesktopTimetableActions.select(all, preferredId)
    val bundle = remember(all, selected?.id) {
        selected?.let { DesktopTimetableActions.filterTo(all, it.id) } ?: emptyTimetableBundle()
    }
    val periods = selected?.periods?.takeIf { it.isNotEmpty() } ?: TimetableDefaults.periods()
    var activeWeek by remember(selected?.id) { mutableStateOf(initialWeekFor(bundle)) }
    var timetableMenu by remember { mutableStateOf(false) }
    var overflowMenu by remember { mutableStateOf(false) }
    var showWeekEventsDialog by remember { mutableStateOf(false) }
    var creatingTable by remember { mutableStateOf(false) }
    var deletingTable by remember { mutableStateOf(false) }
    var creatingEvent by remember(selected?.id) { mutableStateOf(false) }
    var detailId by remember(selected?.id) { mutableStateOf<String?>(null) }
    var editId by remember(selected?.id) { mutableStateOf<String?>(null) }
    var deleteId by remember(selected?.id) { mutableStateOf<String?>(null) }
    val busy = importing || saving
    val editable = storeAvailable && !busy
    val weeklyEvents = remember(bundle.events, activeWeek) {
        bundle.events.filter { it.from < activeWeek.endMillis && it.to > activeWeek.startMillis }
    }
    var weekMenuExpanded by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    val weekRange = remember(bundle) { weekRangeFor(bundle) }
    val todayWeek = remember { weekWindowAt(System.currentTimeMillis()) }

    LaunchedEffect(shortcutEvent) {
        when (shortcutEvent?.second) {
            TimetableShortcutAction.PREV_WEEK -> activeWeek = activeWeek.shiftWeeks(-1)
            TimetableShortcutAction.NEXT_WEEK -> activeWeek = activeWeek.shiftWeeks(1)
            TimetableShortcutAction.TODAY -> activeWeek = weekWindowAt(System.currentTimeMillis())
            TimetableShortcutAction.IMPORT_ICS -> if (editable) onImportClick()
            TimetableShortcutAction.TOGGLE_SHORTCUT_HELP -> showShortcuts = !showShortcuts
            else -> Unit
        }
    }

    val currentWeekNumber = weekRange.weekNumberFor(activeWeek)
    val weekNumberLabel = if (currentWeekNumber in 1..weekRange.totalWeeks) {
        "第 $currentWeekNumber 周"
    } else {
        "非学期周"
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 统一单行工具栏（宽屏严格单行对齐，窄屏自动优雅折行）
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val singleRowToolbar = maxWidth >= 760.dp
            val leftCluster: @Composable (Modifier) -> Unit = { clusterModifier ->
                Row(
                    modifier = clusterModifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box {
                        DesktopSecondaryButton(
                            text = selected?.name?.ifBlank { null } ?: "选择课表",
                            icon = DesktopIcons.ChevronDown,
                            enabled = !busy && all.snapshot.timetables.isNotEmpty(),
                            onClick = { timetableMenu = true },
                            modifier = Modifier.widthIn(max = 185.dp),
                        )
                        DropdownMenu(expanded = timetableMenu, onDismissRequest = { timetableMenu = false }) {
                            all.snapshot.timetables.forEach { table ->
                                DropdownMenuItem(onClick = { onSelect(table.id); timetableMenu = false }) {
                                    Text(
                                        (table.name?.ifBlank { null } ?: "未命名课表") +
                                            if (table.id == selected?.id) "（当前）" else "",
                                    )
                                }
                            }
                        }
                    }

                    if (selected != null && bundle.events.isNotEmpty()) {
                        val stepperShape = RoundedCornerShape(9.dp)
                        Row(
                            modifier = Modifier
                                .background(palette.card, stepperShape)
                                .border(1.dp, palette.border, stepperShape)
                                .padding(horizontal = 3.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            DesktopIconButton(
                                icon = DesktopIcons.ChevronLeft,
                                contentDescription = "上一周",
                                size = 28.dp,
                                onClick = { activeWeek = activeWeek.shiftWeeks(-1) },
                            )
                            Box {
                                DesktopGhostButton(
                                    text = "$weekNumberLabel · ${weekLabel(activeWeek)}",
                                    icon = DesktopIcons.ChevronDown,
                                    color = palette.textPrimary,
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                                    onClick = { weekMenuExpanded = true },
                                )
                                DropdownMenu(
                                    expanded = weekMenuExpanded,
                                    onDismissRequest = { weekMenuExpanded = false },
                                ) {
                                    for (weekNo in 1..weekRange.totalWeeks) {
                                        val optionWeek = weekRange.weekForNumber(weekNo)
                                        val count = bundle.events.count { optionWeek.contains(it.from) }
                                        val todayTag = if (optionWeek.startMillis == todayWeek.startMillis) "（本周）" else ""
                                        DropdownMenuItem(
                                            onClick = {
                                                activeWeek = optionWeek
                                                weekMenuExpanded = false
                                            },
                                        ) {
                                            Text(
                                                "第 $weekNo 周 · ${weekLabel(optionWeek)} · $count 节$todayTag",
                                                fontWeight = if (optionWeek.startMillis == activeWeek.startMillis) {
                                                    FontWeight.SemiBold
                                                } else {
                                                    FontWeight.Normal
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            DesktopIconButton(
                                icon = DesktopIcons.ChevronRight,
                                contentDescription = "下一周",
                                size = 28.dp,
                                onClick = { activeWeek = activeWeek.shiftWeeks(1) },
                            )
                        }

                        DesktopGhostButton(
                            text = "本周",
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                            onClick = { activeWeek = weekWindowAt(System.currentTimeMillis()) },
                        )
                        DesktopBadge(
                            text = "${weeklyEvents.size} 节课",
                            accent = palette.textSecondary,
                        )
                    }
                }
            }
            val rightCluster: @Composable () -> Unit = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopPrimaryButton(
                        text = "新建日程",
                        icon = DesktopIcons.Plus,
                        enabled = editable && selected != null,
                        onClick = { creatingEvent = true },
                    )
                    DesktopSecondaryButton(
                        text = if (importing) "导入中…" else "导入",
                        icon = DesktopIcons.Upload,
                        enabled = editable,
                        onClick = onImportClick,
                    )
                    Box {
                        DesktopSecondaryButton(
                            text = "更多",
                            icon = DesktopIcons.MoreHorizontal,
                            onClick = { overflowMenu = true },
                        )
                        DropdownMenu(expanded = overflowMenu, onDismissRequest = { overflowMenu = false }) {
                            DropdownMenuItem(
                                enabled = editable,
                                onClick = { overflowMenu = false; creatingTable = true },
                            ) { Text("新建空白课表…") }
                            DropdownMenuItem(
                                enabled = weeklyEvents.isNotEmpty(),
                                onClick = { overflowMenu = false; showWeekEventsDialog = true },
                            ) { Text("本周日程列表（${weeklyEvents.size}）") }
                            DropdownMenuItem(
                                enabled = !busy && bundle.events.isNotEmpty() && selected != null,
                                onClick = { overflowMenu = false; selected?.let { onExport(it.id, "ics") } },
                            ) { Text("分享课表：导出 ICS…") }
                            DropdownMenuItem(
                                enabled = !busy && bundle.events.isNotEmpty() && selected != null,
                                onClick = { overflowMenu = false; selected?.let { onExport(it.id, "json") } },
                            ) { Text("分享课表：导出 HITA JSON…") }
                            DropdownMenuItem(
                                onClick = { overflowMenu = false; showShortcuts = !showShortcuts },
                            ) { Text(if (showShortcuts) "隐藏快捷键提示" else "显示快捷键提示") }
                            DropdownMenuItem(
                                enabled = editable && selected != null,
                                onClick = { overflowMenu = false; deletingTable = true },
                            ) { Text("删除当前课表", color = palette.danger) }
                        }
                    }
                }
            }

            if (singleRowToolbar) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    leftCluster(Modifier.weight(1f))
                    rightCluster()
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    leftCluster(Modifier)
                    rightCluster()
                }
            }
        }

        if (showShortcuts) {
            DesktopCard(
                backgroundColor = palette.primarySoft,
                borderColor = palette.primaryBorder,
                padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = shortcutSummaryText(bindings = shortcutBindings),
                    fontSize = 12.sp,
                    color = palette.primary,
                )
            }
        }

        if (selected == null || bundle.events.isEmpty()) {
            val emptyTitle = when {
                !storeAvailable -> "课表数据库暂不可用"
                selected == null -> "还没有课表"
                else -> "当前课表暂无日程"
            }
            val emptySubtitle = when {
                !storeAvailable -> "无法读写本地课表数据库，请检查应用数据目录权限。"
                selected == null -> "可以导入 .ics / .json 课表文件，或新建空白课表开始安排课程。"
                else -> "点击右上角「新建日程」添加课程，或通过教务插件导入学期课表。"
            }
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                DesktopEmptyState(
                    icon = DesktopIcons.Timetable,
                    title = emptyTitle,
                    subtitle = emptySubtitle,
                    actionLabel = if (selected == null && editable) "导入 ICS / JSON…" else if (selected != null && editable) "新建日程" else null,
                    onAction = if (selected == null && editable) onImportClick else if (selected != null && editable) ({ creatingEvent = true }) else null,
                    secondaryActionLabel = if (selected == null && editable) "新建课表" else null,
                    onSecondaryAction = if (selected == null && editable) ({ creatingTable = true }) else null,
                )
            }
        } else {
            val layout = remember(bundle.events, periods, activeWeek) {
                buildWeekCourseLayout(bundle.events, periods, activeWeek)
            }
            val highlight = currentHighlight(activeWeek, periods)
            TimetableGrid(
                layout = layout,
                todayHighlight = highlight,
                modifier = Modifier.fillMaxWidth().weight(1f),
                onSelect = { detailId = it.id },
                onEdit = if (editable) ({ event -> editId = event.id }) else null,
            )
        }
    }

    if (creatingTable) TimetableNameDialog(onDismiss = { creatingTable = false }) { name ->
        creatingTable = false
        val id = "local-${UUID.randomUUID()}"
        onUpdate("已新建课表", id) { DesktopTimetableActions.create(it, name, id) }
    }
    if (deletingTable && selected != null) {
        TimetableConfirmDelete(
            title = "删除课表",
            message = "确认删除「${selected.name ?: "课表"}」及其全部 ${bundle.events.size} 项日程？其他课表不会受影响。",
            onDismiss = { deletingTable = false },
            onConfirm = {
                deletingTable = false
                onUpdate("已删除课表", null) { DesktopTimetableActions.deleteTimetable(it, selected.id) }
            },
        )
    }
    if (showWeekEventsDialog) {
        AlertDialog(
            onDismissRequest = { showWeekEventsDialog = false },
            title = { Text("$weekNumberLabel 日程列表（${weeklyEvents.size} 项）") },
            text = {
                Column(
                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    weeklyEvents.forEach { event ->
                        DesktopDialogCardRow(
                            title = event.name,
                            subtitle = listOfNotNull(
                                formatEventTime(event.from),
                                event.place?.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                        ) {
                            DesktopGhostButton(text = "详情", onClick = {
                                detailId = event.id
                                showWeekEventsDialog = false
                            })
                        }
                    }
                }
            },
            confirmButton = { DesktopGhostButton(text = "关闭", onClick = { showWeekEventsDialog = false }) },
        )
    }
    val detail = bundle.events.firstOrNull { it.id == detailId }
    if (detail != null) {
        val number = weekRange.weekNumberFor(weekWindowFor(detail.from))
        TimetableEventDetail(
            event = detail,
            details = bundle.eventDetails[detail.id],
            weekLabel = if (number in 1..weekRange.totalWeeks) "第 $number 周" else "非学期周",
            onDismiss = { detailId = null },
            onEdit = if (editable) ({ editId = detail.id; detailId = null }) else null,
            onDelete = { deleteId = detail.id; detailId = null },
        )
    }
    val editing = bundle.events.firstOrNull { it.id == editId }
    if (selected != null && (creatingEvent || editing != null)) {
        val now = System.currentTimeMillis()
        val defaultFrom = if (activeWeek.contains(now)) now else activeWeek.startMillis + 9 * 60 * 60 * 1000
        TimetableEventEditor(
            event = editing,
            details = editing?.let { bundle.eventDetails[it.id] },
            defaultFrom = defaultFrom,
            onDismiss = { editId = null; creatingEvent = false },
            onSave = { draft ->
                editId = null
                creatingEvent = false
                activeWeek = weekWindowFor(draft.from)
                onUpdate("已保存日程", selected.id) {
                    DesktopTimetableActions.saveEvent(it, selected.id, draft, editing?.id)
                }
            },
        )
    }
    val deleting = bundle.events.firstOrNull { it.id == deleteId }
    if (selected != null && deleting != null) {
        TimetableConfirmDelete(
            title = "删除日程",
            message = "确认删除「${deleting.name}」？",
            onDismiss = { deleteId = null },
            onConfirm = {
                deleteId = null
                onUpdate("已删除日程", selected.id) {
                    DesktopTimetableActions.deleteEvent(it, selected.id, deleting.id)
                }
            },
        )
    }
}

private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun dateLabel(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd"))

private fun weekLabel(week: WeekWindow): String =
    "${dateLabel(week.startMillis)} – ${dateLabel(week.endMillis - 1)}"

@Composable
internal fun TimetableGrid(
    layout: WeekCourseLayout,
    todayHighlight: TodayHighlight?,
    modifier: Modifier,
    onSelect: (EventDto) -> Unit,
    onEdit: ((EventDto) -> Unit)?,
    nowMillis: Long = System.currentTimeMillis(),
) {
    val palette = DesktopDesign.palette
    val hairline = palette.border.copy(alpha = 0.75f)
    val headerBg = palette.subtleSurface
    val todayColBg = palette.selectedSurface.copy(alpha = if (palette.isDark) 0.35f else 0.45f)
    val activePeriodBg = palette.successBg.copy(alpha = 0.65f)
    val liveLineColor = Color(0xFFEF4444)
    val gridShape = RoundedCornerShape(12.dp)
    val axis = remember(layout) { buildTimetableDisplayAxis(layout, scale = 1.12f) }
    val calendarHeight = axis.totalHeightDp.dp
    val headerDateFormat = remember { DateTimeFormatter.ofPattern("MM-dd") }
    val nowZoned = remember(nowMillis) { Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()) }
    val nowMinute = nowZoned.hour * 60.0 + nowZoned.minute + nowZoned.second / 60.0
    val showNowLine = todayHighlight != null &&
        nowMinute in layout.startMinute.toDouble()..layout.endMinute.toDouble()
    val nowTimeText = remember(nowMillis) { "%02d:%02d".format(nowZoned.hour, nowZoned.minute) }

    BoxWithConstraints(
        modifier = modifier.clip(gridShape).background(palette.card, gridShape).border(1.dp, palette.border, gridShape),
    ) {
        // Narrow windows and crowded courses retain a clickable width; the whole grid scrolls horizontally.
        val gridWidth = maxOf(maxWidth, (54 + 7 * maxOf(64, 34 * layout.maxColumns.coerceAtMost(12))).dp)
        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            Column(Modifier.width(gridWidth).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().height(46.dp)) {
                    Box(
                        Modifier.width(54.dp).fillMaxHeight().background(headerBg).border(0.5.dp, hairline),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("节次", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textMuted)
                    }
                    layout.days.forEachIndexed { day, date ->
                        val active = todayHighlight?.dayIndex == day
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(if (active) palette.selectedSurface else headerBg)
                                .border(0.5.dp, hairline),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = DAY_NAMES[day] + if (active) " · 今" else "",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) palette.primary else palette.textPrimary,
                            )
                            Text(
                                text = date.format(headerDateFormat),
                                fontSize = 10.5.sp,
                                style = TabularNumeralStyle,
                                color = if (active) palette.primary else palette.textMuted,
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(calendarHeight)) {
                    val nowTopFloat = if (showNowLine) {
                        axis.minuteToDp(nowMinute).coerceIn(8f, (axis.totalHeightDp - 8f).coerceAtLeast(8f))
                    } else {
                        -1000f
                    }
                    Box(Modifier.width(54.dp).fillMaxHeight().background(headerBg).border(0.5.dp, hairline)) {
                        axis.breakBands.forEach { band ->
                            val overlapsNowPill = showNowLine &&
                                kotlin.math.abs(nowTopFloat - (band.topDp + band.heightDp / 2f)) < 14f
                            Box(
                                modifier = Modifier
                                    .offset(y = band.topDp.dp)
                                    .fillMaxWidth()
                                    .height(band.heightDp.dp)
                                    .background(palette.subtleSurface.copy(alpha = 0.85f))
                                    .border(0.5.dp, hairline),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!overlapsNowPill) {
                                    Text(
                                        text = band.label,
                                        fontSize = 10.sp,
                                        color = palette.textMuted,
                                    )
                                }
                            }
                        }
                        layout.periods.forEach { period ->
                            val active = todayHighlight?.periodIndex == period.index
                            val topFloat = axis.minuteToDp(period.startMinute.toDouble())
                            val hFloat = axis.rangeHeightDp(period.startMinute.toDouble(), period.endMinute.toDouble())
                            val overlapsNowPill = showNowLine &&
                                kotlin.math.abs(nowTopFloat - (topFloat + hFloat / 2f)) < 18f
                            Column(
                                modifier = Modifier
                                    .offset(y = topFloat.dp)
                                    .fillMaxWidth()
                                    .height(hFloat.dp)
                                    .background(if (active) activePeriodBg else headerBg)
                                    .border(0.5.dp, hairline),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                if (!overlapsNowPill) {
                                    Text(
                                        text = "${period.index + 1}",
                                        fontSize = 11.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        style = TabularNumeralStyle,
                                        color = if (active) palette.successText else palette.textPrimary,
                                    )
                                    Text(
                                        text = "%02d:%02d".format(period.startMinute / 60, period.startMinute % 60),
                                        fontSize = 9.5.sp,
                                        style = TabularNumeralStyle,
                                        color = palette.textMuted,
                                    )
                                }
                            }
                        }
                        if (showNowLine) {
                            Box(
                                modifier = Modifier
                                    .offset(y = (nowTopFloat - 8f).coerceAtLeast(0f).dp)
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .background(liveLineColor, RoundedCornerShape(999.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = nowTimeText,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        style = TabularNumeralStyle,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                    layout.days.forEachIndexed { day, date ->
                        val activeDay = todayHighlight?.dayIndex == day
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(if (activeDay) todayColBg else Color.Transparent)
                                .border(0.5.dp, hairline),
                        ) {
                            axis.breakBands.forEach { band ->
                                Box(
                                    modifier = Modifier
                                        .offset(y = band.topDp.dp)
                                        .fillMaxWidth()
                                        .height(band.heightDp.dp)
                                        .background(palette.subtleSurface.copy(alpha = 0.5f))
                                        .border(0.5.dp, hairline),
                                )
                            }
                            layout.periods.forEach { period ->
                                val topDp = axis.minuteToDp(period.startMinute.toDouble()).dp
                                val hDp = axis.rangeHeightDp(period.startMinute.toDouble(), period.endMinute.toDouble()).dp
                                Box(
                                    Modifier
                                        .offset(y = topDp)
                                        .fillMaxWidth()
                                        .height(hDp)
                                        .background(
                                            if (activeDay && todayHighlight?.periodIndex == period.index) {
                                                activePeriodBg
                                            } else {
                                                Color.Transparent
                                            },
                                        )
                                        .border(0.5.dp, hairline),
                                )
                            }
                            for (card in layout.cardsByDay[date].orEmpty()) {
                                val width = maxWidth / card.columnCount
                                val topDp = axis.minuteToDp(card.startMinute).dp
                                val height = axis.rangeHeightDp(card.startMinute, card.endMinute).dp
                                Box(
                                    Modifier
                                        .offset(x = width * card.columnIndex, y = topDp)
                                        .width(width)
                                        .height(height)
                                        .padding(horizontal = minOf(2.dp, width / 8), vertical = minOf(1.dp, height / 8)),
                                ) {
                                    WeekGridCourseCard(card.event, onSelect, onEdit)
                                }
                            }
                            if (showNowLine && activeDay) {
                                val nowTop = axis.minuteToDp(nowMinute).dp
                                Box(
                                    modifier = Modifier
                                        .offset(y = nowTop)
                                        .fillMaxWidth()
                                        .height(1.5.dp)
                                        .background(liveLineColor),
                                )
                                Box(
                                    modifier = Modifier
                                        .offset(x = 0.dp, y = (nowTop - 2.5.dp).coerceAtLeast(0.dp))
                                        .size(6.dp)
                                        .background(liveLineColor, CircleShape),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeekGridCourseCard(
    event: EventDto,
    onSelect: (EventDto) -> Unit,
    onEdit: ((EventDto) -> Unit)?,
) {
    val swatch = courseColorFor(event.name, DesktopDesign.palette.isDark)
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ContextMenuArea(items = {
        buildList {
            add(ContextMenuItem("查看详情") { onSelect(event) })
            if (onEdit != null) add(ContextMenuItem("编辑日程") { onEdit(event) })
        }
    }) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(swatch.background, shape)
                .border(1.dp, if (hovered) swatch.accentBar.copy(alpha = 0.65f) else swatch.border, shape)
                .hoverable(interaction)
                .combinedClickable(
                    onClickLabel = "查看 ${event.name}",
                    onClick = { onSelect(event) },
                    onDoubleClick = onEdit?.let { { it(event) } },
                )
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(swatch.accentBar, CircleShape))
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val compact = maxHeight < 42.dp
                val titleFontSize = if (compact) 11.5.sp else 12.5.sp
                val titleLineHeight = if (compact) 14.sp else 16.5.sp
                val metaFontSize = if (compact) 10.5.sp else 11.sp
                val metaLineHeight = if (compact) 13.sp else 14.5.sp
                val showMeta = maxHeight >= 34.dp
                val titleLines = when {
                    maxHeight >= 86.dp -> 3
                    maxHeight >= 54.dp -> 2
                    else -> 1
                }
                val metaLines = if (maxHeight >= 86.dp) 2 else 1
                val place = event.place?.takeIf { it.isNotBlank() }?.let { "@$it" }
                val teacher = event.teacher?.takeIf { it.isNotBlank() }
                val meta = when {
                    place != null && teacher != null && maxHeight >= 76.dp -> "$place · $teacher"
                    place != null -> place
                    else -> teacher
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        event.name,
                        fontSize = titleFontSize,
                        lineHeight = titleLineHeight,
                        fontWeight = FontWeight.SemiBold,
                        color = swatch.title,
                        maxLines = titleLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (showMeta && meta != null) {
                        Text(
                            meta,
                            fontSize = metaFontSize,
                            lineHeight = metaLineHeight,
                            color = swatch.subtitle,
                            maxLines = metaLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private enum class PluginsViewMode {
    INSTALLED,
    MARKET,
}

@Composable
private fun PluginsPage(
    host: DesktopPluginHost,
    installed: List<InstalledPluginInfo>,
    panels: List<RegisteredDesktopPanel>,
    pluginsDir: File,
    startupErrors: List<String>,
    installing: Boolean,
    marketIndexUrl: String,
    onMarketIndexUrlChanged: (String) -> Unit,
    onPluginsChanged: () -> Unit,
    snackbar: SnackbarHostState,
    logger: DesktopLogger? = null,
    onInstallClick: () -> Unit,
    onOpenPanel: (String) -> Unit,
    onUninstall: (String) -> Unit,
    reloadingId: String?,
    diagnosticsRevision: Int,
    onReload: (String) -> Unit,
) {
    val palette = DesktopDesign.palette
    var viewMode by remember { mutableStateOf(PluginsViewMode.INSTALLED) }
    var searchQuery by remember { mutableStateOf("") }
    var showDiagnostics by remember { mutableStateOf(false) }
    val hasIssues = host.failures().isNotEmpty() || startupErrors.isNotEmpty()

    val filteredInstalled = remember(installed, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) installed
        else installed.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                it.record.id.contains(q, ignoreCase = true)
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 顶部段式切换器与主动作栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DesktopSegmentedControl(
                items = listOf(
                    PluginsViewMode.INSTALLED to "已安装 (${installed.size})",
                    PluginsViewMode.MARKET to "在线市场",
                ),
                selected = viewMode,
                onSelect = { viewMode = it },
            )
            Spacer(Modifier.weight(1f))
            if (viewMode == PluginsViewMode.INSTALLED) {
                DesktopSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "搜索已安装插件…",
                    modifier = Modifier.width(220.dp),
                )
                DesktopSecondaryButton(
                    text = if (installing) "安装中…" else "安装本地 JAR",
                    icon = DesktopIcons.Plus,
                    enabled = !installing && reloadingId == null,
                    onClick = onInstallClick,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (hasIssues) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(palette.dangerDot, CircleShape),
                    )
                }
                DesktopGhostButton(
                    text = "开发者诊断",
                    icon = DesktopIcons.Sliders,
                    color = if (showDiagnostics || hasIssues) palette.primary else palette.textSecondary,
                    onClick = { showDiagnostics = !showDiagnostics },
                )
            }
        }

        if (showDiagnostics || hasIssues) {
            DesktopPluginDiagnosticsPanel(host, logger as? DesktopFileAndConsoleLogger, diagnosticsRevision)
        }
        if (viewMode == PluginsViewMode.MARKET) {
            DesktopMarketView(
                host = host,
                pluginsDir = pluginsDir,
                installed = installed,
                marketIndexUrl = marketIndexUrl,
                onMarketIndexUrlChanged = onMarketIndexUrlChanged,
                onPluginsChanged = onPluginsChanged,
                onSwitchToInstalled = { viewMode = PluginsViewMode.INSTALLED },
                onPickLocalIndexFile = { pickFile("选择插件索引 JSON", ".json") },
                snackbar = snackbar,
                logger = logger,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            if (startupErrors.isNotEmpty()) {
                DesktopCard(
                    backgroundColor = palette.dangerSoft,
                    borderColor = palette.danger.copy(alpha = 0.4f),
                    padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "启动恢复失败 ${startupErrors.size} 个：${startupErrors.first()}",
                        fontSize = 12.5.sp,
                        color = palette.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (installed.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    DesktopEmptyState(
                        icon = DesktopIcons.Plugins,
                        title = "尚未安装插件",
                        subtitle = "可以从「在线市场」一键安装官方教务/成绩/作业/AI 插件，或手动安装本地 .jar 包。",
                        actionLabel = "浏览在线市场",
                        onAction = { viewMode = PluginsViewMode.MARKET },
                        secondaryActionLabel = "安装本地 JAR…",
                        onSecondaryAction = onInstallClick,
                    )
                }
            } else if (filteredInstalled.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    DesktopEmptyState(
                        icon = DesktopIcons.Search,
                        title = "未找到匹配插件",
                        subtitle = "没有符合「$searchQuery」的已安装插件。",
                        actionLabel = "清空搜索",
                        onAction = { searchQuery = "" },
                    )
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    val twoColumn = maxWidth >= 680.dp
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (twoColumn) {
                            val rows = filteredInstalled.chunked(2)
                            for (rowItems in rows) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    for (info in rowItems) {
                                        val primaryPanel = panels.firstOrNull { it.pluginId == info.record.id }
                                        PluginRow(
                                            info = info,
                                            primaryPanelId = primaryPanel?.entry?.id,
                                            onOpenPanel = onOpenPanel,
                                            onUninstall = { onUninstall(info.record.id) },
                                            onReload = if (info.record.localSource != null) ({ onReload(info.record.id) }) else null,
                                            actionsEnabled = reloadingId == null && !installing,
                                            reloading = reloadingId == info.record.id,
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                        )
                                    }
                                    if (rowItems.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            for (info in filteredInstalled) {
                                val primaryPanel = panels.firstOrNull { it.pluginId == info.record.id }
                                PluginRow(
                                    info = info,
                                    primaryPanelId = primaryPanel?.entry?.id,
                                    onOpenPanel = onOpenPanel,
                                    onUninstall = { onUninstall(info.record.id) },
                                    onReload = if (info.record.localSource != null) ({ onReload(info.record.id) }) else null,
                                    actionsEnabled = reloadingId == null && !installing,
                                    reloading = reloadingId == info.record.id,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginRow(
    info: InstalledPluginInfo,
    primaryPanelId: String?,
    onOpenPanel: (String) -> Unit,
    onUninstall: () -> Unit,
    onReload: (() -> Unit)? = null,
    actionsEnabled: Boolean = true,
    reloading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    DesktopCard(
        modifier = modifier,
        padding = PaddingValues(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DesktopPluginBadge(
                    pluginId = info.record.id,
                    label = info.displayName,
                    size = 40.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = info.displayName,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        DesktopBadge(
                            text = "v${info.record.version}",
                            accent = palette.infoText,
                            backgroundColor = palette.infoBg,
                        )
                    }
                    Text(
                        text = info.record.id,
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (info.panelCount > 0) {
                    DesktopBadge(text = "面板 ×${info.panelCount}", accent = palette.infoText, backgroundColor = palette.infoBg)
                }
                if (info.agendaProviderCount > 0) {
                    DesktopBadge(text = "日程聚合 ×${info.agendaProviderCount}", accent = palette.successText, backgroundColor = palette.successBg)
                }
                if (info.serviceCount > 0) {
                    DesktopBadge(text = "服务 ×${info.serviceCount}", accent = palette.textSecondary, backgroundColor = palette.subtleSurface)
                }
                if (info.navCount > 0) {
                    DesktopBadge(text = "导航 ×${info.navCount}", accent = palette.textSecondary, backgroundColor = palette.subtleSurface)
                }
            }

            Spacer(Modifier.weight(1f, fill = true))

            val capabilitySummary = when {
                info.record.localSource != null -> "本地开发包 · 支持热重载"
                info.panelCount > 0 -> "已就绪 · 支持桌面工作台面板"
                else -> "已就绪 · 后台扩展服务"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = capabilitySummary,
                    fontSize = 11.5.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (primaryPanelId != null) {
                    DesktopPrimaryButton(
                        text = "打开面板",
                        icon = DesktopIcons.ExternalOpen,
                        onClick = { onOpenPanel(primaryPanelId) },
                    )
                }
                if (onReload != null) DesktopGhostButton(
                    text = if (reloading) "重载中…" else "重载",
                    enabled = actionsEnabled,
                    onClick = onReload,
                )
                DesktopSecondaryButton(
                    text = "卸载",
                    accent = palette.dangerText,
                    enabled = actionsEnabled,
                    onClick = onUninstall,
                )
            }
        }
    }
}

private fun pickFile(title: String, vararg extensions: String): File? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.file = extensions.joinToString(";") { "*$it" }
    dialog.setFilenameFilter { _, name ->
        extensions.any { ext -> name.endsWith(ext, ignoreCase = true) }
    }
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return File(dialog.directory ?: ".", name)
}

private fun pickExportTarget(timetableName: String, extension: String): File? {
    val safeName = timetableName.map { if (it.isLetterOrDigit() || it == ' ' || it == '-') it else '_' }
        .joinToString("").trim().take(80).ifBlank { "课表" }
    val dialog = FileDialog(null as Frame?, "导出 .$extension 课表", FileDialog.SAVE)
    try {
        dialog.file = "$safeName.$extension"
        dialog.isVisible = true
        val name = dialog.file ?: return null
        val targetName = if (name.endsWith(".$extension", ignoreCase = true)) name else "$name.$extension"
        return File(dialog.directory ?: ".", targetName)
    } finally {
        dialog.dispose()
    }
}
