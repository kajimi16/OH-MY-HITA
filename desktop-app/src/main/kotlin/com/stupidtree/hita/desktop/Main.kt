package com.stupidtree.hita.desktop

import androidx.compose.foundation.layout.padding
import androidx.compose.material.Scaffold
import androidx.compose.material.SnackbarHost
import androidx.compose.material.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopConfigStore
import com.stupidtree.hita.desktop.data.DesktopPaths
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    configurePlatformDisplayProperties()
    val smoke = "--smoke" in args
    val screenshotPath = argValue(args, "--screenshot")
    val screenshotEmptyPath = argValue(args, "--screenshot-empty")
    val installJar = argValue(args, "--install-jar")?.let(::File)
    val importIcs = argValue(args, "--import-ics")?.let(::File)
    val uninstallSmoke = "--uninstall-smoke" in args
    val tabArg = argValue(args, "--tab")
    val panelArg = argValue(args, "--panel")
    val compactPinArg = "--compact-pin" in args
    val closeAfterMillis = argValue(args, "--close-after")?.toLongOrNull()

    // 写最近一次 macOS 应用会话的诊断状态，不记录课表、帐号或本机路径。
    val sessionLog = if (DesktopPaths.detectOs() == DesktopOs.MACOS) {
        runCatching {
            val logDir = DesktopPaths.resolveLogDir().toFile()
            logDir.mkdirs()
            File(logDir, "desktop.log").apply { writeText("START version=${BuildInfo.version}\n") }
        }.getOrNull()
    } else {
        null
    }

    val startupErrors = mutableListOf<String>()
    val databaseFile = defaultDatabaseFile()
    val store = runCatching { TimetableStore(databaseFile.toPath()) }
        .onFailure { startupErrors += "课表数据库打开失败：${it.message ?: it.javaClass.simpleName}" }
        .getOrNull()
    var loadedBundle = emptyTimetableBundle()
    if (store != null) {
        runCatching { store.load() }
            .onSuccess { loadedBundle = it }
            .onFailure { startupErrors += "课表读取失败：${it.message ?: it.javaClass.simpleName}" }
    }
    if (importIcs != null) {
        if (store == null) {
            startupErrors += "无法导入 ${importIcs.name}：课表数据库未打开"
        } else {
            runCatching { importIcsFile(store, importIcs) }
                .onSuccess { outcome ->
                    loadedBundle = runCatching { store.load() }.getOrDefault(outcome.bundle)
                    println(
                        "SMOKE_IMPORT file=${importIcs.absolutePath} " +
                            "timetable=${outcome.result.timetableId} events=${outcome.result.importedCount}",
                    )
                }
                .onFailure {
                    startupErrors += "导入 ${importIcs.name} 失败：${it.message ?: it.javaClass.simpleName}"
                }
        }
    }

    val timetableState = mutableStateOf(loadedBundle)
    val activeTimetableIdState = mutableStateOf<String?>(null)
    val pluginRevision = mutableStateOf(0)
    val agendaRevision = mutableStateOf(0)

    val pluginsDir = resolvePluginsDir()
    val host = DesktopPluginHost(pluginsDir)
    val agendaListenerHandle = host.addAgendaChangeListener {
        agendaRevision.value++
    }
    if (store != null) {
        host.provideGlobal(
            DesktopTimetableImporter.KEY,
            HostDesktopTimetableImporter(store) { updated, selectedId ->
                timetableState.value = updated
                if (selectedId != null) {
                    activeTimetableIdState.value = selectedId
                }
            },
        )
    }
    startupErrors += restoreInstalled(host, pluginsDir)
    if (installJar != null) {
        runCatching { installLocalJar(host, pluginsDir, installJar) }
            .onSuccess { println("SMOKE_INSTALL id=${it.id}") }
            .onFailure {
                startupErrors += "安装 ${installJar.name} 失败：${it.message ?: it.javaClass.simpleName}"
            }
    }

    val configFile = defaultConfigFile()
    val configStore = DesktopConfigStore(configFile.toPath())
    val configLoad = runCatching { configStore.loadWithStatus() }
        .onFailure { startupErrors += "配置读取失败：${it.message ?: it.javaClass.simpleName}" }
        .getOrNull()
    val loadedConfig = configLoad?.config ?: DesktopConfig()
    configLoad?.recoveredFromError?.let { startupErrors += it }

    val initialTab = resolveInitialTab(tabArg, loadedConfig.lastTab)
    val initialPanelId = panelArg?.takeIf { id -> host.panelEntries().any { it.entry.id == id } }
    val pinState = mutableStateOf(
        DesktopWindowPinState.fromConfig(
            config = loadedConfig,
            initialTab = initialTab,
            initialPanelId = initialPanelId,
            forceCompactPin = compactPinArg,
        ),
    )
    val activeTab = if (pinState.value.compactPinMode) DesktopConfig.TAB_TODAY else initialTab
    val activeTabState = mutableStateOf(activeTab)
    val selectedPanelIdState = mutableStateOf(
        if (pinState.value.compactPinMode) null else initialPanelId,
    )
    val persistedTabState = mutableStateOf(loadedConfig.lastTab)
    val themeModeState = mutableStateOf(loadedConfig.themeMode)
    val closeToTrayState = mutableStateOf(loadedConfig.closeToTray)
    val reminderEnabledState = mutableStateOf(loadedConfig.reminderEnabled)
    val reminderLeadMinutesState = mutableStateOf(loadedConfig.reminderLeadMinutes)
    val marketIndexUrlState = mutableStateOf(loadedConfig.marketIndexUrl)
    val windowWidthState = mutableStateOf(pinState.value.normalBounds.widthDp)
    val windowHeightState = mutableStateOf(pinState.value.normalBounds.heightDp)
    val windowXState = mutableStateOf(loadedConfig.windowX)
    val windowYState = mutableStateOf(loadedConfig.windowY)
    val shortcutBindingsState = mutableStateOf(
        DesktopShortcutBindings.fromConfigMap(loadedConfig.customShortcuts),
    )
    val shortcutRecordingState = mutableStateOf(false)
    val autostartManager = DesktopAutostartManager()
    val autostartAvailability = autostartManager.availability()
    val autostartEnabledState = mutableStateOf(
        if (!smoke && autostartAvailability.isSupported) {
            autostartManager.isEnabled()
        } else {
            loadedConfig.autostartEnabled
        },
    )
    val autostartBusyState = mutableStateOf(false)
    val autostartStatusHintState = mutableStateOf(
        (autostartAvailability as? AutostartAvailability.Unsupported)?.reason,
    )
    val lastSavedConfig = java.util.concurrent.atomic.AtomicReference(loadedConfig)
    var activeWindowState: WindowState? = null
    val shortcutSignal = mutableStateOf<Pair<Int, TimetableShortcutAction>?>(null)
    var shortcutSeq = 0

    println("PLUGIN_DIR ${pluginsDir.absolutePath}")
    println(
        "DB_FILE ${databaseFile.absolutePath} exists=${databaseFile.isFile} " +
            "events=${loadedBundle.events.size}",
    )
    println(
        "CONFIG_FILE ${configFile.absolutePath} exists=${configFile.isFile} " +
            "theme=${loadedConfig.themeMode.wireName} " +
            "size=${loadedConfig.windowWidthDp}x${loadedConfig.windowHeightDp} " +
            "tab=$activeTab alwaysOnTop=${pinState.value.alwaysOnTop} " +
            "compactPin=${pinState.value.compactPinMode}",
    )
    println(
        "SMOKE_START app=$APP_NAME version=${BuildInfo.version} os=${DesktopPaths.detectOs()} " +
            "jdk=${System.getProperty("java.version")} " +
            "headless=${java.awt.GraphicsEnvironment.isHeadless()} " +
            "installed=${host.installedInfo().size} events=${loadedBundle.events.size}",
    )

    val shutdownGuard = java.util.concurrent.atomic.AtomicBoolean(false)

    fun currentPersistableConfig(): DesktopConfig {
        val ws = activeWindowState
        val currentPin = pinState.value
        val widthDp = if (
            !currentPin.compactPinMode &&
            ws != null &&
            ws.placement == WindowPlacement.Floating &&
            !ws.isMinimized &&
            ws.size.width.isSpecified
        ) {
            ws.size.width.value.roundToInt()
        } else {
            currentPin.normalBounds.widthDp
        }
        val heightDp = if (
            !currentPin.compactPinMode &&
            ws != null &&
            ws.placement == WindowPlacement.Floating &&
            !ws.isMinimized &&
            ws.size.height.isSpecified
        ) {
            ws.size.height.value.roundToInt()
        } else {
            currentPin.normalBounds.heightDp
        }
        val posSpecified = ws != null &&
            ws.placement == WindowPlacement.Floating &&
            !ws.isMinimized &&
            ws.position.isSpecified
        val windowX = if (posSpecified) ws!!.position.x.value.roundToInt() else windowXState.value
        val windowY = if (posSpecified) ws!!.position.y.value.roundToInt() else windowYState.value
        return DesktopConfig(
            themeMode = themeModeState.value,
            windowWidthDp = widthDp,
            windowHeightDp = heightDp,
            lastTab = persistedTabState.value,
            closeToTray = closeToTrayState.value,
            reminderEnabled = reminderEnabledState.value,
            reminderLeadMinutes = reminderLeadMinutesState.value,
            marketIndexUrl = marketIndexUrlState.value,
            alwaysOnTop = currentPin.alwaysOnTop,
            compactPinMode = currentPin.compactPinMode,
            windowX = windowX,
            windowY = windowY,
            autostartEnabled = autostartEnabledState.value,
            customShortcuts = shortcutBindingsState.value.toConfigMap(),
        ).normalized()
    }

    /**
     * 桌面关闭的唯一入口：先持久化桌面状态，再停插件宿主与课表数据库。
     *
     * 幂等；窗口关闭与 `--close-after` 测试钩子都走这里。
     */
    fun performShutdown() {
        if (!shutdownGuard.compareAndSet(false, true)) return
        println("SHUTDOWN_BEGIN")
        if (!smoke) {
            val current = currentPersistableConfig()
            if (current != lastSavedConfig.get()) {
                runCatching { configStore.save(current) }
                    .onSuccess { lastSavedConfig.set(current) }
                    .onFailure { System.err.println("desktop config save failed: ${it.message}") }
            }
        }
        runCatching { agendaListenerHandle.close() }
        runCatching { host.stop() }
            .onFailure { System.err.println("plugin host stop failed: ${it.message}") }
        runCatching { store?.close() }
            .onFailure { System.err.println("timetable store close failed: ${it.message}") }
        runCatching { sessionLog?.appendText("STOP\n") }
        println("SHUTDOWN_OK")
    }

    application {
        val availableScreens = remember { if (smoke) emptyList() else queryAvailableScreenBounds() }
        val initialPlacement = remember {
            val activeBounds = pinState.value.activeBounds()
            val minBounds = pinState.value.minimumWindowBounds()
            clampWindowPlacement(
                savedX = loadedConfig.windowX,
                savedY = loadedConfig.windowY,
                savedWidth = activeBounds.widthDp,
                savedHeight = activeBounds.heightDp,
                screens = availableScreens,
                minWidth = minBounds.widthDp,
                minHeight = minBounds.heightDp,
            )
        }
        val windowState = rememberWindowState(
            position = if (initialPlacement.x != null && initialPlacement.y != null) {
                WindowPosition(initialPlacement.x.dp, initialPlacement.y.dp)
            } else {
                WindowPosition(Alignment.Center)
            },
            width = initialPlacement.width.dp,
            height = initialPlacement.height.dp,
        )
        activeWindowState = windowState

        var tray by remember { mutableStateOf<DesktopCourseTray?>(null) }
        var windowVisible by remember { mutableStateOf(true) }
        var reopenRequest by remember { mutableStateOf(0) }
        var nextCourse by remember { mutableStateOf<String?>(null) }
        var suppressResizeUntilNanos by remember { mutableStateOf(0L) }
        val timeline = remember(timetableState.value) { CourseReminderTimeline(timetableState.value.events) }
        val reminderDispatcher = remember { CourseReminderDispatcher() }

        fun currentFloatingBounds(): DesktopWindowBounds? =
            if (
                windowState.placement == WindowPlacement.Floating &&
                !windowState.isMinimized &&
                windowState.size.width.isSpecified &&
                windowState.size.height.isSpecified
            ) {
                DesktopWindowBounds(
                    widthDp = windowState.size.width.value.roundToInt(),
                    heightDp = windowState.size.height.value.roundToInt(),
                )
            } else {
                null
            }

        fun applyPinState(
            next: DesktopWindowPinState,
            exitTabOverride: Int? = null,
            exitPanelOverride: String? = null,
        ) {
            val wasCompact = pinState.value.compactPinMode
            pinState.value = next
            windowWidthState.value = next.normalBounds.widthDp
            windowHeightState.value = next.normalBounds.heightDp
            if (!wasCompact && next.compactPinMode) {
                selectedPanelIdState.value = null
                activeTabState.value = DesktopConfig.TAB_TODAY
                suppressResizeUntilNanos = System.nanoTime() + 600_000_000L
            } else if (wasCompact && !next.compactPinMode) {
                val restoredTab = exitTabOverride ?: next.normalTab
                val restoredPanel = if (exitTabOverride != null) exitPanelOverride else next.normalPanelId
                selectedPanelIdState.value = restoredPanel
                activeTabState.value = restoredTab
                persistedTabState.value = restoredTab
                suppressResizeUntilNanos = System.nanoTime() + 600_000_000L
            }
        }

        fun toggleCompactPin(bringToFront: Boolean = false) {
            val current = pinState.value
            val currentNormalBounds = if (!current.compactPinMode) currentFloatingBounds() else null
            val updated = current.toggleCompactPin(
                currentBounds = currentNormalBounds,
                currentTab = activeTabState.value,
                currentPanelId = selectedPanelIdState.value,
            )
            applyPinState(updated)
            if (bringToFront) {
                windowState.isMinimized = false
                windowVisible = true
                reopenRequest++
            }
        }

        fun setAlwaysOnTop(enabled: Boolean) {
            pinState.value = pinState.value.setAlwaysOnTop(enabled)
        }

        fun selectTabFromUser(newTab: Int) {
            if (pinState.value.compactPinMode) {
                applyPinState(
                    next = pinState.value.exitCompactPin(),
                    exitTabOverride = newTab,
                    exitPanelOverride = null,
                )
            } else {
                selectedPanelIdState.value = null
                activeTabState.value = newTab
                persistedTabState.value = newTab
            }
        }

        fun quit() {
            tray?.close()
            performShutdown()
            exitApplication()
            exitProcess(0)
        }

        if (!smoke) {
            DisposableEffect(Unit) {
                val installed = DesktopCourseTray.install(
                    onOpen = {
                        windowState.isMinimized = false
                        windowVisible = true
                        reopenRequest++
                    },
                    onQuit = { quit() },
                    initialAlwaysOnTop = pinState.value.alwaysOnTop,
                    initialCompactPinMode = pinState.value.compactPinMode,
                    onToggleCompactPin = { toggleCompactPin(bringToFront = true) },
                    onToggleAlwaysOnTop = { setAlwaysOnTop(!pinState.value.alwaysOnTop) },
                )
                tray = installed
                onDispose { installed?.close() }
            }
            val installed = tray
            val currentPin = pinState.value
            LaunchedEffect(installed, currentPin.alwaysOnTop, currentPin.compactPinMode) {
                installed?.updatePinState(
                    alwaysOnTop = currentPin.alwaysOnTop,
                    compactPinMode = currentPin.compactPinMode,
                )
            }
            val enabled = reminderEnabledState.value
            val lead = reminderLeadMinutesState.value
            LaunchedEffect(timeline, installed, enabled, lead) {
                val clockFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")
                while (true) {
                    val now = System.currentTimeMillis()
                    val zone = ZoneId.systemDefault()
                    nextCourse = timeline.next(now)?.description(now, zone)
                    installed?.showUpcoming(nextCourse)
                    if (enabled && installed != null) {
                        reminderDispatcher.dispatch(timeline, now, lead) { event ->
                            val start = Instant.ofEpochMilli(event.from).atZone(zone).format(clockFormat)
                            installed.showReminder(event.name, event.place, start)
                        }
                    }
                    delay(5_000L)
                }
            }
        }

        if (!smoke) {
            LaunchedEffect(windowState) {
                snapshotFlow {
                    if (
                        windowState.placement == WindowPlacement.Floating &&
                        !windowState.isMinimized
                    ) {
                        val size = if (
                            windowState.size.width.isSpecified &&
                            windowState.size.height.isSpecified
                        ) {
                            windowState.size.width.value.roundToInt() to windowState.size.height.value.roundToInt()
                        } else {
                            null
                        }
                        val pos = if (windowState.position.isSpecified) {
                            windowState.position.x.value.roundToInt() to windowState.position.y.value.roundToInt()
                        } else {
                            null
                        }
                        size to pos
                    } else {
                        null
                    }
                }.collect { geometry ->
                    if (geometry != null && System.nanoTime() >= suppressResizeUntilNanos) {
                        val (size, pos) = geometry
                        if (size != null) {
                            val updated = pinState.value.recordWindowResized(size.first, size.second)
                            pinState.value = updated
                            windowWidthState.value = updated.normalBounds.widthDp
                            windowHeightState.value = updated.normalBounds.heightDp
                        }
                        if (pos != null) {
                            windowXState.value = pos.first
                            windowYState.value = pos.second
                        }
                    }
                }
            }

            LaunchedEffect(Unit) {
                snapshotFlow {
                    val currentPin = pinState.value
                    DesktopConfig(
                        themeMode = themeModeState.value,
                        windowWidthDp = windowWidthState.value,
                        windowHeightDp = windowHeightState.value,
                        lastTab = persistedTabState.value,
                        closeToTray = closeToTrayState.value,
                        reminderEnabled = reminderEnabledState.value,
                        reminderLeadMinutes = reminderLeadMinutesState.value,
                        marketIndexUrl = marketIndexUrlState.value,
                        alwaysOnTop = currentPin.alwaysOnTop,
                        compactPinMode = currentPin.compactPinMode,
                        windowX = windowXState.value,
                        windowY = windowYState.value,
                        autostartEnabled = autostartEnabledState.value,
                        customShortcuts = shortcutBindingsState.value.toConfigMap(),
                    ).normalized()
                }
                    .distinctUntilChanged()
                    .collectLatest { config ->
                        if (config == lastSavedConfig.get()) return@collectLatest
                        delay(300)
                        if (config != lastSavedConfig.get()) {
                            withContext(Dispatchers.IO) {
                                runCatching { configStore.save(config) }
                                    .onSuccess { lastSavedConfig.set(config) }
                                    .onFailure { System.err.println("desktop config save failed: ${it.message}") }
                            }
                        }
                    }
            }
        }

        val windowIcon = remember { loadDesktopWindowIcon() }
        val activePinState = pinState.value
        Window(
            visible = windowVisible,
            alwaysOnTop = activePinState.alwaysOnTop,
            onCloseRequest = {
                if (!smoke && shouldHideToTray(closeToTrayState.value, tray != null)) {
                    windowVisible = false
                } else {
                    quit()
                }
            },
            title = if (activePinState.compactPinMode) "$APP_NAME · 今日小窗" else APP_NAME,
            icon = windowIcon,
            state = windowState,
            onPreviewKeyEvent = { event ->
                if (shortcutRecordingState.value) {
                    false
                } else if (event.type == KeyEventType.KeyDown) {
                    val action = resolveShortcutAction(
                        key = event.key,
                        isCtrlPressed = event.isCtrlPressed,
                        isMetaPressed = event.isMetaPressed,
                        isAltPressed = event.isAltPressed,
                        isShiftPressed = event.isShiftPressed,
                        activeTab = activeTabState.value,
                        bindings = shortcutBindingsState.value,
                    )
                    when (action) {
                        TimetableShortcutAction.SWITCH_TAB_TIMETABLE -> {
                            selectTabFromUser(DesktopConfig.TAB_TIMETABLE)
                            true
                        }
                        TimetableShortcutAction.SWITCH_TAB_PLUGINS -> {
                            selectTabFromUser(DesktopConfig.TAB_PLUGINS)
                            true
                        }
                        TimetableShortcutAction.SWITCH_TAB_TODAY -> {
                            selectTabFromUser(DesktopConfig.TAB_TODAY)
                            true
                        }
                        TimetableShortcutAction.TOGGLE_COMPACT_PIN -> {
                            toggleCompactPin()
                            true
                        }
                        null -> false
                        else -> {
                            shortcutSeq += 1
                            shortcutSignal.value = shortcutSeq to action
                            true
                        }
                    }
                } else {
                    false
                }
            },
        ) {
            LaunchedEffect(reopenRequest, windowVisible) {
                if (reopenRequest > 0 && windowVisible) {
                    window.toFront()
                    window.requestFocus()
                }
            }
            LaunchedEffect(window, activePinState.compactPinMode) {
                val minBounds = activePinState.minimumWindowBounds()
                window.minimumSize = java.awt.Dimension(minBounds.widthDp, minBounds.heightDp)
                val target = activePinState.activeBounds()
                if (windowState.placement == WindowPlacement.Floating && !windowState.isMinimized) {
                    val curW = if (windowState.size.width.isSpecified) windowState.size.width.value.roundToInt() else -1
                    val curH = if (windowState.size.height.isSpecified) windowState.size.height.value.roundToInt() else -1
                    if (curW != target.widthDp || curH != target.heightDp) {
                        suppressResizeUntilNanos = System.nanoTime() + 600_000_000L
                        windowState.size = DpSize(target.widthDp.dp, target.heightDp.dp)
                    }
                }
            }
            DesktopTheme(themeMode = themeModeState.value) {
                val snackbar = remember { SnackbarHostState() }
                val appScope = rememberCoroutineScope()
                LaunchedEffect(Unit) {
                    startupErrors.firstOrNull()?.let { snackbar.showSnackbar(it) }
                }
                Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { innerPadding ->
                    Shell(
                        host = host,
                        pluginsDir = pluginsDir,
                        timetable = timetableState.value,
                        activeTimetableId = activeTimetableIdState.value,
                        onActiveTimetableIdChanged = { activeTimetableIdState.value = it },
                        store = store,
                        revision = pluginRevision.value,
                        agendaRevision = agendaRevision.value,
                        startupErrors = startupErrors,
                        snackbar = snackbar,
                        selectedTab = activeTabState.value,
                        selectedPanelId = selectedPanelIdState.value,
                        themeMode = themeModeState.value,
                        onTabSelected = { newTab -> selectTabFromUser(newTab) },
                        onPanelSelected = { panelId ->
                            if (pinState.value.compactPinMode && panelId != null) {
                                applyPinState(
                                    next = pinState.value.exitCompactPin(),
                                    exitTabOverride = pinState.value.normalTab,
                                    exitPanelOverride = panelId,
                                )
                            } else {
                                selectedPanelIdState.value = panelId
                            }
                        },
                        onThemeModeChanged = { newMode ->
                            themeModeState.value = newMode
                        },
                        trayAvailable = tray != null,
                        closeToTray = closeToTrayState.value,
                        reminderEnabled = reminderEnabledState.value,
                        reminderLeadMinutes = reminderLeadMinutesState.value,
                        nextCourse = nextCourse,
                        onCloseToTrayChanged = { closeToTrayState.value = it },
                        onReminderEnabledChanged = { reminderEnabledState.value = it },
                        onReminderLeadChanged = { reminderLeadMinutesState.value = it },
                        marketIndexUrl = marketIndexUrlState.value,
                        onMarketIndexUrlChanged = { marketIndexUrlState.value = it },
                        onPluginsChanged = { pluginRevision.value++ },
                        onTimetableChanged = { timetableState.value = it },
                        alwaysOnTop = activePinState.alwaysOnTop,
                        compactPinMode = activePinState.compactPinMode,
                        onAlwaysOnTopChanged = { setAlwaysOnTop(it) },
                        onToggleCompactPin = { toggleCompactPin() },
                        autostartSupported = autostartAvailability.isSupported,
                        autostartEnabled = autostartEnabledState.value,
                        autostartStatusHint = autostartStatusHintState.value,
                        autostartBusy = autostartBusyState.value,
                        onAutostartChanged = { targetEnabled ->
                            if (!autostartBusyState.value) {
                                autostartBusyState.value = true
                                appScope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        autostartManager.setEnabled(targetEnabled)
                                    }
                                    autostartBusyState.value = false
                                    when (result) {
                                        is AutostartResult.Success -> {
                                            autostartEnabledState.value = result.enabled
                                            autostartStatusHintState.value = result.detail
                                            snackbar.showSnackbar(result.detail)
                                        }
                                        is AutostartResult.Failure -> {
                                            autostartStatusHintState.value = result.reason
                                            snackbar.showSnackbar(result.reason)
                                        }
                                    }
                                }
                            }
                        },
                        shortcutBindings = shortcutBindingsState.value,
                        onShortcutBindingsChanged = { shortcutBindingsState.value = it },
                        onShortcutRecordingChanged = { shortcutRecordingState.value = it },
                        shortcutEvent = shortcutSignal.value,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }

        if (closeAfterMillis != null) {
            LaunchedEffect(closeAfterMillis) {
                delay(closeAfterMillis)
                println("CLOSE_BEGIN")
                // 关闭若在 3 秒内没有让进程退出，视为失败，不能掩盖。
                // halt 绕过 shutdown hooks，避免 exitProcess 在 JVM 已进入 shutdown 时永久阻塞。
                Thread {
                    val deadline = System.nanoTime() + 3_000_000_000L
                    while (System.nanoTime() < deadline) {
                        val remainingMs = (deadline - System.nanoTime()) / 1_000_000
                        try {
                            Thread.sleep(remainingMs.coerceAtLeast(1))
                        } catch (_: InterruptedException) {
                            // 关闭流程可能中断线程；继续等到 deadline 再判定失败。
                        }
                    }
                    println("SMOKE_FAIL close did not exit")
                    System.out.flush()
                    Runtime.getRuntime().halt(1)
                }.apply { isDaemon = true }.start()
                quit()
            }
        }

        if (smoke) {
            LaunchedEffect(Unit) {
                delay(2500)
                val frame = java.awt.Window.getWindows().filterIsInstance<java.awt.Frame>().firstOrNull()
                if (frame == null) {
                    println("SMOKE_FAIL no AWT frame")
                    exitProcess(1)
                }
                println(
                    "SMOKE_FRAME title='${frame.title}' size=${frame.width}x${frame.height} " +
                        "bounds=${frame.bounds.x},${frame.bounds.y},${frame.bounds.width},${frame.bounds.height} " +
                        "screen=${java.awt.Toolkit.getDefaultToolkit().screenSize} " +
                        "showing=${frame.isShowing} displayable=${frame.isDisplayable} " +
                        "alwaysOnTop=${frame.isAlwaysOnTop}",
                )

                val before = host.installedInfo()
                println(
                    "SMOKE_PLUGINS_BEFORE count=${before.size} " +
                        before.joinToString("; ") {
                            "${it.record.id} v=${it.record.version} entry=${it.record.entryClass} " +
                                "services=${it.serviceCount} nav=${it.navCount} panels=${it.panelCount} " +
                                "agenda=${it.agendaProviderCount}"
                        },
                )
                var failure = false
                if (installJar != null && before.isEmpty()) {
                    println("SMOKE_FAIL expected installed plugin for ${installJar.name}")
                    failure = true
                }

                val timetable = timetableState.value
                println(
                    "SMOKE_TIMETABLE timetables=${timetable.snapshot.timetables.size} " +
                        "events=${timetable.events.size} " +
                        timetable.events.joinToString("; ") {
                            "${it.name}@day=${eventDayIndex(it) + 1},period=${it.fromNumber} " +
                                "place=${it.place.orEmpty()}"
                        },
                )
                if (importIcs != null) {
                    if (timetable.events.isEmpty()) {
                        println("SMOKE_FAIL expected imported events from ${importIcs.name}")
                        failure = true
                    }
                    val reopened = runCatching {
                        TimetableStore(databaseFile.toPath()).use { it.load() }
                    }
                    val reopenedIds = reopened.getOrNull()?.events?.map { it.id }?.sorted().orEmpty()
                    val currentIds = timetable.events.map { it.id }.sorted()
                    val reopenError = reopened.exceptionOrNull()?.let {
                        "${it.javaClass.name}: ${it.message}"
                    }
                    println(
                        "SMOKE_SQLITE_REOPEN ok=${reopened.isSuccess} events=${reopenedIds.size} " +
                            "sameIds=${reopenedIds == currentIds} dbBytes=${databaseFile.length()} " +
                            "error=$reopenError",
                    )
                    if (!reopened.isSuccess || reopenedIds != currentIds) {
                        println("SMOKE_FAIL sqlite reopen mismatch")
                        failure = true
                    }
                }
                screenshotPath?.let { captureScreenshot(frame, it) }

                if (uninstallSmoke) {
                    val target = before.firstOrNull()
                    if (target == null) {
                        println("SMOKE_FAIL nothing to uninstall")
                        failure = true
                    } else {
                        val id = target.record.id
                        val removed = runCatching { host.uninstall(id) }.getOrDefault(false)
                        pluginRevision.value++
                        delay(700)
                        val after = host.installedInfo()
                        val remainingPanels = host.panelEntries().count { it.pluginId == id }
                        val remainingAgenda = host.agendaItems().count { it.pluginId == id }
                        println(
                            "SMOKE_PLUGINS_AFTER_UNINSTALL removed=$removed count=${after.size} " +
                                "stillInstalled=${host.isInstalled(id)} remainingPanels=$remainingPanels " +
                                "remainingAgenda=$remainingAgenda",
                        )
                        if (
                            !removed ||
                            after.isNotEmpty() ||
                            host.isInstalled(id) ||
                            remainingPanels > 0 ||
                            remainingAgenda > 0
                        ) {
                            println("SMOKE_FAIL uninstall did not clear $id")
                            failure = true
                        }
                        screenshotEmptyPath?.let { captureScreenshot(frame, it) }
                    }
                }

                if (failure) {
                    println("SMOKE_FAIL")
                    exitProcess(1)
                }
                println("SMOKE_OK")
                exitProcess(0)
            }
        }
    }
}

private fun argValue(args: Array<String>, name: String): String? {
    val index = args.indexOf(name)
    return if (index >= 0) args.getOrNull(index + 1) else null
}

internal fun resolveInitialTab(tabArg: String?, savedTab: Int): Int = when (tabArg?.trim()?.lowercase()) {
    "today" -> DesktopConfig.TAB_TODAY
    "plugins" -> DesktopConfig.TAB_PLUGINS
    "timetable" -> DesktopConfig.TAB_TIMETABLE
    else -> savedTab.takeIf { it in DesktopConfig.VALID_TAB_RANGE } ?: DesktopConfig.DEFAULT_TAB
}

private fun captureScreenshot(frame: java.awt.Frame, path: String) {
    val image = Robot().createScreenCapture(Rectangle(frame.bounds))
    val target = File(path)
    target.parentFile?.mkdirs()
    ImageIO.write(image, "png", target)
    println("SMOKE_SCREENSHOT ${target.absolutePath} ${image.width}x${image.height} exists=${target.isFile}")
}
