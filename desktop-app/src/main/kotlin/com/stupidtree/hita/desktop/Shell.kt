package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.ScrollableTabRow
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Tab
import androidx.compose.material.TabRow
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.data.DesktopConfig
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

@Composable
private fun mutedTextColor(): Color = MaterialTheme.colors.onSurface.copy(alpha = 0.68f)

private sealed class ShellTabEntry(val title: String) {
    data object Today : ShellTabEntry("今日日程")
    data object Timetable : ShellTabEntry("课表")
    data object Plugins : ShellTabEntry("插件")
    data class PluginPanel(val panel: RegisteredDesktopPanel) : ShellTabEntry(panel.entry.title)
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
    modifier: Modifier = Modifier,
) {
    val tab = selectedTab.takeIf { it in DesktopConfig.VALID_TAB_RANGE } ?: DesktopConfig.DEFAULT_TAB
    var showSettings by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var savingTimetable by remember { mutableStateOf(false) }
    val installed = remember(revision) { host.installedInfo() }
    val pluginPanels = remember(revision) { host.panelEntries() }
    val contributedAgenda = remember(revision, agendaRevision) { host.agendaItems() }
    val activePanel = pluginPanels.firstOrNull { it.entry.id == selectedPanelId }
    var clockMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()
    val mutedColor = mutedTextColor()

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            clockMillis = System.currentTimeMillis()
        }
    }

    LaunchedEffect(selectedPanelId, pluginPanels) {
        if (selectedPanelId != null && activePanel == null) {
            onPanelSelected(null)
        }
    }

    val tabs = remember(pluginPanels) {
        buildList {
            add(ShellTabEntry.Today)
            add(ShellTabEntry.Timetable)
            add(ShellTabEntry.Plugins)
            pluginPanels.forEach { add(ShellTabEntry.PluginPanel(it)) }
        }
    }
    val selectedVisualIndex = when {
        activePanel != null -> tabs.indexOfFirst {
            it is ShellTabEntry.PluginPanel && it.panel.entry.id == activePanel.entry.id
        }.takeIf { it >= 0 } ?: 0
        tab == DesktopConfig.TAB_TODAY -> 0
        tab == DesktopConfig.TAB_TIMETABLE -> 1
        else -> 2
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
        Box(modifier = modifier.fillMaxSize().padding(10.dp)) {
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
            )
        }
        return
    }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    APP_NAME,
                    style = MaterialTheme.typography.h4,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "版本 ${BuildInfo.version} · Gradle ${BuildInfo.gradle} · Desktop API v$DESKTOP_API_VERSION",
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextButton(onClick = { onAlwaysOnTopChanged(!alwaysOnTop) }) {
                    Text(
                        if (alwaysOnTop) "已置顶" else "置顶",
                        fontWeight = if (alwaysOnTop) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (alwaysOnTop) MaterialTheme.colors.primary else mutedColor,
                        maxLines = 1,
                    )
                }
                TextButton(onClick = { showSettings = true }) { Text("设置", maxLines = 1) }
                Text(
                    if (themeMode.isDark) "深色主题" else "浅色主题",
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                )
                Switch(
                    checked = themeMode.isDark,
                    onCheckedChange = { isDark ->
                        onThemeModeChanged(
                            if (isDark) DesktopThemeMode.DARK else DesktopThemeMode.LIGHT,
                        )
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colors.primary,
                        checkedTrackColor = MaterialTheme.colors.primary.copy(alpha = 0.5f),
                    ),
                )
            }
        }
        if (activePanel == null && tab == DesktopConfig.TAB_PLUGINS) {
            InfoRow("JDK", "${System.getProperty("java.version")} (${System.getProperty("java.vendor")})")
            InfoRow("运行环境", "${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
            InfoRow("java.home", System.getProperty("java.home"))
        }
        val tabItemsContent: @Composable () -> Unit = {
            tabs.forEachIndexed { index, entry ->
                Tab(
                    selected = selectedVisualIndex == index,
                    onClick = {
                        when (entry) {
                            ShellTabEntry.Today -> onTabSelected(DesktopConfig.TAB_TODAY)
                            ShellTabEntry.Timetable -> onTabSelected(DesktopConfig.TAB_TIMETABLE)
                            ShellTabEntry.Plugins -> onTabSelected(DesktopConfig.TAB_PLUGINS)
                            is ShellTabEntry.PluginPanel -> onPanelSelected(entry.panel.entry.id)
                        }
                    },
                    text = {
                        Text(
                            entry.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        if (tabs.size <= 5) {
            TabRow(selectedTabIndex = selectedVisualIndex, tabs = tabItemsContent)
        } else {
            ScrollableTabRow(selectedTabIndex = selectedVisualIndex, edgePadding = 8.dp, tabs = tabItemsContent)
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                activePanel != null -> PluginPanelErrorBoundary(
                    panel = activePanel,
                    modifier = Modifier.fillMaxSize(),
                )
                tab == DesktopConfig.TAB_TODAY -> TodayAgendaPage(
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
                )
                tab == DesktopConfig.TAB_TIMETABLE -> TimetablePage(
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
                else -> PluginsPage(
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
                    onOpenPanel = { panelId -> onPanelSelected(panelId) },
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
        Text(
            when {
                activePanel != null -> "插件面板：${activePanel.pluginName}（${activePanel.pluginId}）"
                tab == DesktopConfig.TAB_TIMETABLE || tab == DesktopConfig.TAB_TODAY ->
                    nextCourse?.let { "下节课：$it" } ?: "暂无即将开始的课程"
                else -> "插件支持本地 JAR 与在线市场（索引 v2） · Desktop API v1 / v$DESKTOP_API_VERSION"
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.caption,
            color = mutedColor,
        )
    }

    if (showSettings) {
        DesktopReminderSettings(
            trayAvailable = trayAvailable,
            closeToTray = closeToTray,
            reminderEnabled = reminderEnabled,
            reminderLeadMinutes = reminderLeadMinutes,
            onCloseToTrayChanged = onCloseToTrayChanged,
            onReminderEnabledChanged = onReminderEnabledChanged,
            onReminderLeadChanged = onReminderLeadChanged,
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
            onDismiss = {
                onShortcutRecordingChanged(false)
                showSettings = false
            },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            modifier = Modifier.width(96.dp),
            style = MaterialTheme.typography.body2,
        )
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.body2,
            color = mutedTextColor(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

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
    val mutedColor = mutedTextColor()
    val selected = DesktopTimetableActions.select(all, preferredId)
    val bundle = remember(all, selected?.id) {
        selected?.let { DesktopTimetableActions.filterTo(all, it.id) } ?: emptyTimetableBundle()
    }
    val periods = selected?.periods?.takeIf { it.isNotEmpty() } ?: TimetableDefaults.periods()
    var activeWeek by remember(selected?.id) { mutableStateOf(initialWeekFor(bundle)) }
    var exportMenu by remember { mutableStateOf(false) }
    var timetableMenu by remember { mutableStateOf(false) }
    var eventMenu by remember { mutableStateOf(false) }
    var creatingTable by remember { mutableStateOf(false) }
    var deletingTable by remember { mutableStateOf(false) }
    var creatingEvent by remember(selected?.id) { mutableStateOf(false) }
    var detailId by remember(selected?.id) { mutableStateOf<String?>(null) }
    var editId by remember(selected?.id) { mutableStateOf<String?>(null) }
    var deleteId by remember(selected?.id) { mutableStateOf<String?>(null) }
    var overlapping by remember(selected?.id) { mutableStateOf<List<EventDto>>(emptyList()) }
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

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("课表", style = MaterialTheme.typography.h6, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { showShortcuts = !showShortcuts }) {
                Text("? 快捷键")
            }
            OutlinedButton(onClick = onImportClick, enabled = editable) {
                Text(if (importing) "导入中…" else "导入 ICS / JSON…")
            }
            Box {
                OutlinedButton(onClick = { exportMenu = true }, enabled = !busy && bundle.events.isNotEmpty()) {
                    Text("导出课表 ▾")
                }
                DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                    listOf("ics", "json").forEach { format ->
                        DropdownMenuItem(onClick = {
                            exportMenu = false
                            selected?.let { onExport(it.id, format) }
                        }) { Text("导出 .${format}") }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { timetableMenu = true },
                    enabled = !busy && all.snapshot.timetables.isNotEmpty(),
                ) {
                    Text(selected?.name?.ifBlank { null }?.let { "$it ▾" } ?: "选择课表 ▾",
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(expanded = timetableMenu, onDismissRequest = { timetableMenu = false }) {
                    all.snapshot.timetables.forEach { table ->
                        DropdownMenuItem(onClick = { onSelect(table.id); timetableMenu = false }) {
                            Text((table.name?.ifBlank { null } ?: "未命名课表") +
                                if (table.id == selected?.id) "（当前）" else "")
                        }
                    }
                }
            }
            OutlinedButton(onClick = { creatingTable = true }, enabled = editable) { Text("新建课表") }
            OutlinedButton(onClick = { creatingEvent = true }, enabled = editable && selected != null) { Text("新建日程") }
            OutlinedButton(onClick = { deletingTable = true }, enabled = editable && selected != null) { Text("删除课表") }
        }
        if (showShortcuts) {
            Text(
                shortcutSummaryText(bindings = shortcutBindings),
                style = MaterialTheme.typography.caption,
                color = MaterialTheme.colors.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.primary.copy(alpha = 0.08f))
                    .border(0.5.dp, MaterialTheme.colors.primary.copy(alpha = 0.28f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        if (selected == null || bundle.events.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f)
                    .border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (!storeAvailable) "课表数据库不可用"
                    else if (selected == null) "还没有课表 · 导入 ICS / JSON 或新建课表"
                    else "这个课表还没有日程 · 点击“新建日程”开始",
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                )
            }
        } else {
            val currentWeekNumber = weekRange.weekNumberFor(activeWeek)
            val weekNumberLabel = if (currentWeekNumber in 1..weekRange.totalWeeks) {
                "第 $currentWeekNumber 周"
            } else {
                "非学期周"
            }
            val weekEventsCount = weeklyEvents.size
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(onClick = { activeWeek = activeWeek.shiftWeeks(-1) }) {
                    Text("‹ 上一周")
                }
                Box {
                    OutlinedButton(onClick = { weekMenuExpanded = true }) {
                        Text("$weekNumberLabel · ${weekLabel(activeWeek)} ▾")
                    }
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
                OutlinedButton(onClick = { activeWeek = activeWeek.shiftWeeks(1) }) {
                    Text("下一周 ›")
                }
                OutlinedButton(onClick = { activeWeek = weekWindowAt(System.currentTimeMillis()) }) {
                    Text("回到本周")
                }
                Box {
                    OutlinedButton(onClick = { eventMenu = true }, enabled = weeklyEvents.isNotEmpty()) {
                        Text("本周日程 ▾")
                    }
                    DropdownMenu(expanded = eventMenu, onDismissRequest = { eventMenu = false }) {
                        weeklyEvents.forEach { event ->
                            DropdownMenuItem(onClick = { detailId = event.id; eventMenu = false }) {
                                Text("${formatEventTime(event.from)} · ${event.name}", maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Text(
                    "本周 $weekEventsCount 项 / 共 ${bundle.events.size} 项",
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.End,
                )
            }
            val cells = remember(bundle, periods, activeWeek) {
                timetableCells(bundle.events, periods, activeWeek)
            }
            val highlight = currentHighlight(activeWeek, periods)
            TimetableGrid(periods, activeWeek, cells, highlight, Modifier.fillMaxWidth().weight(1f)) { events ->
                if (events.size == 1) detailId = events.single().id else overlapping = events
            }
        }
    }

    if (creatingTable) TimetableNameDialog(onDismiss = { creatingTable = false }) { name ->
        creatingTable = false
        val id = "local-${UUID.randomUUID()}"
        onUpdate("已新建课表", id) { DesktopTimetableActions.create(it, name, id) }
    }
    if (deletingTable && selected != null) {
        TimetableConfirmDelete("删除课表", "确认删除「${selected.name ?: "课表"}」及其全部 ${bundle.events.size} 项日程？其他课表不会受影响。",
            onDismiss = { deletingTable = false },
            onConfirm = {
                deletingTable = false
                onUpdate("已删除课表", null) { DesktopTimetableActions.deleteTimetable(it, selected.id) }
            })
    }
    if (overlapping.isNotEmpty()) {
        androidx.compose.material.AlertDialog(
            onDismissRequest = { overlapping = emptyList() },
            title = { Text("选择要查看的日程") },
            text = {
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    overlapping.forEach { event ->
                        androidx.compose.material.TextButton(onClick = {
                            detailId = event.id
                            overlapping = emptyList()
                        }) { Text("${formatEventTime(event.from)} · ${event.name}") }
                    }
                }
            },
            confirmButton = { androidx.compose.material.TextButton(onClick = { overlapping = emptyList() }) { Text("关闭") } },
        )
    }
    val detail = bundle.events.firstOrNull { it.id == detailId }
    if (detail != null) {
        val number = weekRange.weekNumberFor(weekWindowFor(detail.from))
        TimetableEventDetail(
            detail, bundle.eventDetails[detail.id],
            if (number in 1..weekRange.totalWeeks) "第 $number 周" else "非学期周",
            onDismiss = { detailId = null },
            onEdit = { editId = detail.id; detailId = null },
            onDelete = { deleteId = detail.id; detailId = null },
        )
    }
    val editing = bundle.events.firstOrNull { it.id == editId }
    if (selected != null && (creatingEvent || editing != null)) {
        val now = System.currentTimeMillis()
        val defaultFrom = if (activeWeek.contains(now)) now else activeWeek.startMillis + 9 * 60 * 60 * 1000
        TimetableEventEditor(editing, editing?.let { bundle.eventDetails[it.id] }, defaultFrom,
            onDismiss = { editId = null; creatingEvent = false },
            onSave = { draft ->
                editId = null
                creatingEvent = false
                activeWeek = weekWindowFor(draft.from)
                onUpdate("已保存日程", selected.id) {
                    DesktopTimetableActions.saveEvent(it, selected.id, draft, editing?.id)
                }
            })
    }
    val deleting = bundle.events.firstOrNull { it.id == deleteId }
    if (selected != null && deleting != null) {
        TimetableConfirmDelete("删除日程", "确认删除「${deleting.name}」？",
            onDismiss = { deleteId = null },
            onConfirm = {
                deleteId = null
                onUpdate("已删除日程", selected.id) {
                    DesktopTimetableActions.deleteEvent(it, selected.id, deleting.id)
                }
            })
    }
}

private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private const val DAY_MILLIS = 24L * 60 * 60 * 1000

private fun dateLabel(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd"))

private fun weekLabel(week: WeekWindow): String =
    "${dateLabel(week.startMillis)} – ${dateLabel(week.endMillis - 1)}"

@Composable
private fun TimetableGrid(
    periods: List<TimePeriodDto>,
    week: WeekWindow,
    cells: Map<Pair<Int, Int>, List<EventDto>>,
    todayHighlight: TodayHighlight?,
    modifier: Modifier,
    onEventsSelected: (List<EventDto>) -> Unit,
) {
    val line = MaterialTheme.colors.onSurface.copy(alpha = 0.16f)
    val headerBg = MaterialTheme.colors.onSurface.copy(alpha = 0.04f)
    val todayHeaderBg = MaterialTheme.colors.primary.copy(alpha = 0.22f)
    val todayColumnBg = MaterialTheme.colors.primary.copy(alpha = 0.05f)
    val activePeriodHeaderBg = MaterialTheme.colors.secondary.copy(alpha = 0.18f)
    val eventBg = MaterialTheme.colors.primary.copy(alpha = 0.14f)
    val activeCellBorder = MaterialTheme.colors.primary
    Column(modifier.border(1.dp, line).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().height(34.dp)) {
            Box(Modifier.width(48.dp).fillMaxHeight().background(headerBg).border(0.5.dp, line))
            for (day in 0..6) {
                val isToday = todayHighlight?.dayIndex == day
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .background(if (isToday) todayHeaderBg else headerBg)
                        .border(0.5.dp, line),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${DAY_NAMES[day]}${if (isToday) "·今日" else ""}\n${dateLabel(week.startMillis + day * DAY_MILLIS)}",
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = if (isToday) MaterialTheme.colors.primary else MaterialTheme.colors.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            }
        }
        periods.forEachIndexed { index, period ->
            val isCurrentPeriod = todayHighlight?.periodIndex == index
            Row(Modifier.fillMaxWidth().height(44.dp)) {
                Box(
                    modifier = Modifier.width(48.dp).fillMaxHeight()
                        .background(if (isCurrentPeriod) activePeriodHeaderBg else headerBg)
                        .border(0.5.dp, line),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${index + 1}\n${"%02d:%02d".format(period.fromHour, period.fromMinute)}",
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (isCurrentPeriod) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrentPeriod) MaterialTheme.colors.secondary else MaterialTheme.colors.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
                for (day in 0..6) {
                    val events = cells[day to index].orEmpty()
                    val isTodayCol = todayHighlight?.dayIndex == day
                    val isActiveNow = isTodayCol && isCurrentPeriod
                    val cellBg = when {
                        events.isNotEmpty() -> eventBg
                        isTodayCol -> todayColumnBg
                        else -> Color.Transparent
                    }
                    val borderWidth = if (isActiveNow) 1.5.dp else 0.5.dp
                    val borderColor = if (isActiveNow) activeCellBorder else line
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(cellBg)
                            .border(borderWidth, borderColor)
                            .then(if (events.isEmpty()) Modifier else Modifier.clickable {
                                onEventsSelected(events)
                            })
                            .padding(3.dp),
                    ) {
                        if (events.isNotEmpty()) {
                            Text(
                                events.joinToString("\n") { event ->
                                    val meta = listOfNotNull(
                                        event.place?.takeIf { it.isNotBlank() },
                                        event.teacher?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (meta.isNotEmpty()) "${event.name}\n$meta" else event.name
                                },
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
) {
    val mutedColor = mutedTextColor()
    var viewMode by remember { mutableStateOf(PluginsViewMode.INSTALLED) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (viewMode == PluginsViewMode.INSTALLED) {
                Button(onClick = { viewMode = PluginsViewMode.INSTALLED }) {
                    Text("已安装插件 (${installed.size})")
                }
            } else {
                OutlinedButton(onClick = { viewMode = PluginsViewMode.INSTALLED }) {
                    Text("已安装插件 (${installed.size})")
                }
            }
            if (viewMode == PluginsViewMode.MARKET) {
                Button(onClick = { viewMode = PluginsViewMode.MARKET }) {
                    Text("在线市场")
                }
            } else {
                OutlinedButton(onClick = { viewMode = PluginsViewMode.MARKET }) {
                    Text("在线市场")
                }
            }
            Box(modifier = Modifier.weight(1f))
            if (viewMode == PluginsViewMode.INSTALLED) {
                OutlinedButton(onClick = onInstallClick, enabled = !installing) {
                    Text(if (installing) "安装中…" else "安装本地 JAR…")
                }
            }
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
                Text(
                    "启动恢复失败 ${startupErrors.size} 个：${startupErrors.first()}",
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colors.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (installed.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "尚未安装插件 · 点击“安装本地 JAR…”或切换至“在线市场”浏览安装",
                        style = MaterialTheme.typography.body2,
                        color = mutedColor,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (info in installed) {
                        val primaryPanel = panels.firstOrNull { it.pluginId == info.record.id }
                        PluginRow(
                            info = info,
                            primaryPanelId = primaryPanel?.entry?.id,
                            onOpenPanel = onOpenPanel,
                            onUninstall = { onUninstall(info.record.id) },
                        )
                    }
                }
            }
            Text(
                "插件目录：${pluginsDir.absolutePath}",
                style = MaterialTheme.typography.caption,
                color = mutedColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PluginRow(
    info: InstalledPluginInfo,
    primaryPanelId: String?,
    onOpenPanel: (String) -> Unit,
    onUninstall: () -> Unit,
) {
    val mutedColor = mutedTextColor()
    Column(
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.18f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                info.record.id,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (primaryPanelId != null) {
                OutlinedButton(onClick = { onOpenPanel(primaryPanelId) }) { Text("打开面板") }
            }
            OutlinedButton(onClick = onUninstall) { Text("卸载") }
        }
        Text(
            "${info.displayName} · v${info.record.version}",
            style = MaterialTheme.typography.body2,
            color = mutedColor,
        )
        Text(
            "入口 ${info.record.entryClass}",
            style = MaterialTheme.typography.caption,
            color = mutedColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val stats = buildString {
            append("服务 ${info.serviceCount} · 导航 ${info.navCount} · 面板 ${info.panelCount}")
            if (info.agendaProviderCount > 0) {
                append(" · 日程提供者 ${info.agendaProviderCount}")
            }
        }
        Text(
            stats,
            style = MaterialTheme.typography.caption,
            color = mutedColor,
        )
        Divider()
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
