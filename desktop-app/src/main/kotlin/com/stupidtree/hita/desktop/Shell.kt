package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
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
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties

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

@Composable
internal fun Shell(
    host: DesktopPluginHost,
    pluginsDir: File,
    timetable: TimetableBundle,
    store: TimetableStore?,
    revision: Int,
    startupErrors: List<String>,
    snackbar: SnackbarHostState,
    selectedTab: Int,
    themeMode: DesktopThemeMode,
    onTabSelected: (Int) -> Unit,
    onThemeModeChanged: (DesktopThemeMode) -> Unit,
    trayAvailable: Boolean,
    closeToTray: Boolean,
    reminderEnabled: Boolean,
    reminderLeadMinutes: Int,
    nextCourse: String?,
    onCloseToTrayChanged: (Boolean) -> Unit,
    onReminderEnabledChanged: (Boolean) -> Unit,
    onReminderLeadChanged: (Int) -> Unit,
    onPluginsChanged: () -> Unit,
    onTimetableChanged: (TimetableBundle) -> Unit,
    shortcutEvent: Pair<Int, TimetableShortcutAction>? = null,
    modifier: Modifier = Modifier,
) {
    val tab = selectedTab.coerceIn(DesktopConfig.TAB_TIMETABLE, DesktopConfig.TAB_PLUGINS)
    var showSettings by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val installed = remember(revision) { host.installedInfo() }
    val scope = rememberCoroutineScope()
    val mutedColor = mutedTextColor()

    fun installFrom(file: File) {
        installing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { installLocalJar(host, pluginsDir, file) }
            }
            installing = false
            result.onSuccess { plugin ->
                onPluginsChanged()
                snackbar.showSnackbar("已安装 ${plugin.displayName}（${plugin.id}）")
            }.onFailure {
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
                onTimetableChanged(refreshed)
                snackbar.showSnackbar(
                    "已导入 ${outcome.timetableName}：新增 ${outcome.addedEvents}、更新 ${outcome.updatedEvents}、跳过重复 ${outcome.skippedDuplicates}",
                )
            }.onFailure {
                snackbar.showSnackbar("导入失败：${it.message ?: it.javaClass.simpleName}")
            }
        }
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
                Text(APP_NAME, style = MaterialTheme.typography.h4, fontWeight = FontWeight.SemiBold)
                Text(
                    "版本 ${BuildInfo.version} · Gradle ${BuildInfo.gradle} · Phase 1.5 课表",
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextButton(onClick = { showSettings = true }) { Text("设置") }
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
        if (tab == DesktopConfig.TAB_PLUGINS) {
            InfoRow("JDK", "${System.getProperty("java.version")} (${System.getProperty("java.vendor")})")
            InfoRow("运行环境", "${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
            InfoRow("java.home", System.getProperty("java.home"))
        }
        TabRow(selectedTabIndex = tab) {
            Tab(
                selected = tab == DesktopConfig.TAB_TIMETABLE,
                onClick = { onTabSelected(DesktopConfig.TAB_TIMETABLE) },
                text = { Text("课表") },
            )
            Tab(
                selected = tab == DesktopConfig.TAB_PLUGINS,
                onClick = { onTabSelected(DesktopConfig.TAB_PLUGINS) },
                text = { Text("插件") },
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                DesktopConfig.TAB_TIMETABLE -> TimetablePage(
                    bundle = timetable,
                    storeAvailable = store != null,
                    importing = importing,
                    shortcutEvent = shortcutEvent,
                    onImportClick = { pickFile("选择课表文件", ".ics", ".json")?.let { importIcs(it) } },
                )
                else -> PluginsPage(
                    installed = installed,
                    pluginsDir = pluginsDir,
                    startupErrors = startupErrors,
                    installing = installing,
                    onInstallClick = {
                        pickFile("选择插件 JAR", ".jar")?.let { installFrom(it) }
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
        Text(
            if (tab == DesktopConfig.TAB_TIMETABLE) {
                nextCourse?.let { "下节课：$it" } ?: "暂无即将开始的课程"
            } else {
                "插件为本地 JAR"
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
            onDismiss = { showSettings = false },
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
    bundle: TimetableBundle,
    storeAvailable: Boolean,
    importing: Boolean,
    shortcutEvent: Pair<Int, TimetableShortcutAction>?,
    onImportClick: () -> Unit,
) {
    val mutedColor = mutedTextColor()
    val selected = bundle.snapshot.timetables.firstOrNull()
    val periods = selected?.periods?.takeIf { it.isNotEmpty() } ?: TimetableDefaults.periods()
    val timetableKey = selected?.id to bundle.events.size
    var activeWeek by remember(timetableKey) { mutableStateOf(initialWeekFor(bundle)) }
    var weekMenuExpanded by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    val weekRange = remember(bundle) { weekRangeFor(bundle) }
    val todayWeek = remember { weekWindowAt(System.currentTimeMillis()) }

    LaunchedEffect(shortcutEvent) {
        when (shortcutEvent?.second) {
            TimetableShortcutAction.PREV_WEEK -> activeWeek = activeWeek.shiftWeeks(-1)
            TimetableShortcutAction.NEXT_WEEK -> activeWeek = activeWeek.shiftWeeks(1)
            TimetableShortcutAction.TODAY -> activeWeek = weekWindowAt(System.currentTimeMillis())
            TimetableShortcutAction.IMPORT_ICS -> if (storeAvailable && !importing) onImportClick()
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
            OutlinedButton(onClick = onImportClick, enabled = storeAvailable && !importing) {
                Text(if (importing) "导入中…" else "导入 ICS…")
            }
        }
        if (showShortcuts) {
            Text(
                shortcutSummaryText(),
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
                    if (!storeAvailable) "课表数据库不可用" else "尚未导入课表 · 点击“导入 ICS…”或按 ${desktopShortcutModifier()}I 选择文件",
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
            val weekEventsCount = remember(bundle.events, activeWeek) {
                bundle.events.count { activeWeek.contains(it.from) }
            }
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
                Text(
                    "${selected.name ?: "课表"} · 本周 $weekEventsCount 节 / 共 ${bundle.events.size} 节",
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
            TimetableGrid(periods, activeWeek, cells, highlight, Modifier.fillMaxWidth().weight(1f))
        }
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

@Composable
private fun PluginsPage(
    installed: List<InstalledPluginInfo>,
    pluginsDir: File,
    startupErrors: List<String>,
    installing: Boolean,
    onInstallClick: () -> Unit,
    onUninstall: (String) -> Unit,
) {
    val mutedColor = mutedTextColor()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("已安装插件", style = MaterialTheme.typography.h6, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onInstallClick, enabled = !installing) {
                Text(if (installing) "安装中…" else "安装本地 JAR…")
            }
        }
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
                    "尚未安装插件 · 点击“安装本地 JAR…”选择 .jar 文件",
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
                    PluginRow(info = info, onUninstall = { onUninstall(info.record.id) })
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

@Composable
private fun PluginRow(info: InstalledPluginInfo, onUninstall: () -> Unit) {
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
        Text(
            "服务 ${info.serviceCount} · 导航 ${info.navCount}",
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
