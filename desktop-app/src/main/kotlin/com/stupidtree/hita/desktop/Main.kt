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
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopConfigStore
import com.stupidtree.hita.desktop.data.DesktopPaths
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
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    configurePlatformDisplayProperties()
    val smoke = "--smoke" in args
    val smokeMarketUrl = argValue(args, "--smoke-market")
    val smokeMarketPluginId = argValue(args, "--smoke-market-plugin")
    val screenshotPath = argValue(args, "--screenshot")
    val screenshotEmptyPath = argValue(args, "--screenshot-empty")
    val installJar = argValue(args, "--install-jar")?.let(::File)
    val importIcs = argValue(args, "--import-ics")?.let(::File)
    val uninstallSmoke = "--uninstall-smoke" in args
    val tabArg = argValue(args, "--tab")
    val panelArg = argValue(args, "--panel")
    val compactPinArg = "--compact-pin" in args
    val closeAfterMillis = argValue(args, "--close-after")?.toLongOrNull()

    // 所有桌面平台统一写入 desktop.log（尊重 XDG_DATA_HOME），不记录课表、学号、Cookie 或含密钥的 URL。
    val logFile = resolveDesktopLogFile()
    val hostLogger = DesktopFileAndConsoleLogger(logFile).apply {
        resetSession(
            "START version=${BuildInfo.version} os=${DesktopPaths.detectOs()} " +
                "jdk=${System.getProperty("java.version")} " +
                "useSystemProxies=${System.getProperty("java.net.useSystemProxies")}",
        )
    }
    DesktopTlsTrust.install(hostLogger)

    val startupErrors = mutableListOf<String>()
    val databaseFile = defaultDatabaseFile()
    val store = runCatching { TimetableStore(databaseFile.toPath()) }
        .onFailure {
            val msg = "课表数据库打开失败：${it.message ?: it.javaClass.simpleName}"
            startupErrors += msg
            hostLogger.error(msg, it)
        }
        .getOrNull()
    var loadedBundle = emptyTimetableBundle()
    if (store != null) {
        runCatching { store.load() }
            .onSuccess { loadedBundle = it }
            .onFailure {
                val msg = "课表读取失败：${it.message ?: it.javaClass.simpleName}"
                startupErrors += msg
                hostLogger.error(msg, it)
            }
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
                    val msg = "导入 ${importIcs.name} 失败：${it.message ?: it.javaClass.simpleName}"
                    startupErrors += msg
                    hostLogger.error(msg, it)
                }
        }
    }

    val timetableState = mutableStateOf(loadedBundle)
    val activeTimetableIdState = mutableStateOf<String?>(null)
    val pluginRevision = mutableStateOf(0)
    val agendaRevision = mutableStateOf(0)

    val configFile = defaultConfigFile()
    val configStore = DesktopConfigStore(configFile.toPath())
    val configLoad = runCatching { configStore.loadWithStatus() }
        .onFailure { startupErrors += "配置读取失败：${it.message ?: it.javaClass.simpleName}" }
        .getOrNull()
    val loadedConfig = configLoad?.config ?: DesktopConfig()
    configLoad?.recoveredFromError?.let { startupErrors += it }
    val writeConsentVersionState = mutableStateOf(loadedConfig.writeActionsConsentVersion)

    val pluginsDir = resolvePluginsDir()
    val host = DesktopPluginHost(pluginsDir, hostLogger)
    val webLoginService = HostDesktopWebLoginService(hostLogger)
    val sharedSessionStore = HostDesktopSharedSessionStore()
    val writeConsentService = HostDesktopWriteConsentService(
        initialAcceptedVersion = loadedConfig.writeActionsConsentVersion,
        onVersionChanged = { version -> writeConsentVersionState.value = version },
    )
    host.provideGlobal(DesktopWebLoginService.KEY, webLoginService)
    host.provideGlobal(DesktopSharedSessionStore.KEY, sharedSessionStore)
    host.provideGlobal(DesktopWriteConsentService.KEY, writeConsentService)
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
    val initialTab = resolveInitialTab(tabArg, loadedConfig.lastTab)
    val pinState = mutableStateOf(
        DesktopWindowPinState.fromConfig(
            config = loadedConfig,
            initialTab = initialTab,
            initialPanelId = null,
            forceCompactPin = compactPinArg,
        ),
    )
    val pinnedPanelIdsState = mutableStateOf(loadedConfig.pinnedPanelIds)
    val recentPanelIdsState = mutableStateOf(loadedConfig.recentPanelIds)
    val userNicknameState = mutableStateOf(loadedConfig.userNickname)
    val userBioState = mutableStateOf(loadedConfig.userBio)
    val avatarUpdatedAtMillisState = mutableStateOf(loadedConfig.avatarUpdatedAtMillis)
    val persistedTabState = mutableStateOf(loadedConfig.lastTab)
    val themeModeState = mutableStateOf(loadedConfig.themeMode)
    val closeToTrayState = mutableStateOf(loadedConfig.closeToTray)
    val reminderEnabledState = mutableStateOf(loadedConfig.reminderEnabled)
    val reminderLeadMinutesState = mutableStateOf(loadedConfig.reminderLeadMinutes)
    val reminderSilenceState = mutableStateOf(loadedConfig.reminderSilence)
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
    val configSaveLock = Any()
    var activeWindowState: WindowState? = null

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
            reminderSilence = reminderSilenceState.value,
            marketIndexUrl = marketIndexUrlState.value,
            alwaysOnTop = currentPin.alwaysOnTop,
            compactPinMode = currentPin.compactPinMode,
            windowX = windowX,
            windowY = windowY,
            autostartEnabled = autostartEnabledState.value,
            customShortcuts = shortcutBindingsState.value.toConfigMap(),
            writeActionsConsentVersion = writeConsentVersionState.value,
            pinnedPanelIds = pinnedPanelIdsState.value,
            recentPanelIds = recentPanelIdsState.value,
            userNickname = userNicknameState.value,
            userBio = userBioState.value,
            avatarUpdatedAtMillis = avatarUpdatedAtMillisState.value,
        ).normalized()
    }

    fun persistConfigNow(config: DesktopConfig) {
        if (smoke) return
        synchronized(configSaveLock) {
            if (config == lastSavedConfig.get()) return
            runCatching { configStore.save(config) }
                .onSuccess { lastSavedConfig.set(config) }
                .onFailure { System.err.println("desktop config save failed: ${it.message}") }
        }
    }

    fun updateConfig(transform: (DesktopConfig) -> DesktopConfig) {
        val updated = synchronized(configSaveLock) {
            val next = transform(currentPersistableConfig()).normalized()
            pinnedPanelIdsState.value = next.pinnedPanelIds
            recentPanelIdsState.value = next.recentPanelIds
            userNicknameState.value = next.userNickname
            userBioState.value = next.userBio
            avatarUpdatedAtMillisState.value = next.avatarUpdatedAtMillis
            themeModeState.value = next.themeMode
            persistedTabState.value = next.lastTab
            closeToTrayState.value = next.closeToTray
            reminderEnabledState.value = next.reminderEnabled
            reminderLeadMinutesState.value = next.reminderLeadMinutes
            reminderSilenceState.value = next.reminderSilence
            marketIndexUrlState.value = next.marketIndexUrl
            writeConsentVersionState.value = next.writeActionsConsentVersion
            autostartEnabledState.value = next.autostartEnabled
            shortcutBindingsState.value = DesktopShortcutBindings.fromConfigMap(next.customShortcuts)
            next
        }
        persistConfigNow(updated)
    }

    val accountDir = defaultAccountDir()
    val accountStore = DesktopAccountStore(
        accountDir = accountDir.toPath(),
        legacyPluginSessionPath = pluginsDir.toPath()
            .resolve("com.stupidtree.hita.desktop.eas.hitsz")
            .resolve(DesktopAccountStore.SESSION_FILE_NAME),
    )
    val accountController = DesktopAccountController(
        accountStore = accountStore,
        sharedSessionStore = sharedSessionStore,
        webLoginService = webLoginService,
        initialNickname = loadedConfig.userNickname,
        initialBio = loadedConfig.userBio,
        initialAvatarVersion = loadedConfig.avatarUpdatedAtMillis,
        onProfileConfigChanged = { nickname, bio, avatarVersion ->
            updateConfig {
                it.copy(
                    userNickname = nickname,
                    userBio = bio,
                    avatarUpdatedAtMillis = avatarVersion,
                )
            }
        },
        logger = hostLogger,
    )

    val restoreErrors = restoreInstalled(host, pluginsDir)
    restoreErrors.forEach { hostLogger.warn("restoreInstalled: $it") }
    startupErrors += restoreErrors
    if (installJar != null) {
        runCatching { installLocalJar(host, pluginsDir, installJar) }
            .onSuccess { println("SMOKE_INSTALL id=${it.id}") }
            .onFailure {
                val msg = "安装 ${installJar.name} 失败：${it.message ?: it.javaClass.simpleName}"
                startupErrors += msg
                hostLogger.error(msg, it)
            }
    }
    if (smoke && smokeMarketUrl != null) {
        val ok = runSmokeMarket(
            host = host,
            pluginsDir = pluginsDir,
            indexUrl = smokeMarketUrl,
            targetPluginId = smokeMarketPluginId,
            logger = hostLogger,
        )
        if (!ok) {
            runCatching { accountController.close() }
            runCatching { agendaListenerHandle.close() }
            runCatching { webLoginService.close() }
            runCatching { host.stop() }
            runCatching { store?.close() }
            hostLogger.logLine("STOP")
            exitProcess(1)
        }
    }

    val initialPanelId = panelArg?.takeIf { id -> host.panelEntries().any { it.entry.id == id } }
    if (initialPanelId != null) {
        pinState.value = DesktopWindowPinState.fromConfig(
            config = loadedConfig,
            initialTab = initialTab,
            initialPanelId = initialPanelId,
            forceCompactPin = compactPinArg,
        )
        recentPanelIdsState.value = recordRecentPanelId(loadedConfig.recentPanelIds, initialPanelId)
    }
    val activeTab = if (pinState.value.compactPinMode) DesktopConfig.TAB_TODAY else initialTab
    val activeTabState = mutableStateOf(activeTab)
    val selectedPanelIdState = mutableStateOf(
        if (pinState.value.compactPinMode) null else initialPanelId,
    )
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

    /**
     * 桌面关闭的唯一入口：先持久化桌面状态，再停插件宿主与课表数据库。
     *
     * 幂等；窗口关闭与 `--close-after` 测试钩子都走这里。
     */
    fun performShutdown() {
        if (!shutdownGuard.compareAndSet(false, true)) return
        println("SHUTDOWN_BEGIN")
        if (!smoke) {
            persistConfigNow(currentPersistableConfig())
        }
        runCatching { accountController.close() }
        runCatching { agendaListenerHandle.close() }
        runCatching { webLoginService.close() }
        runCatching { host.stop() }
            .onFailure { System.err.println("plugin host stop failed: ${it.message}") }
        runCatching { store?.close() }
            .onFailure { System.err.println("timetable store close failed: ${it.message}") }
        hostLogger.logLine("STOP")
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
            val silence = reminderSilenceState.value
            LaunchedEffect(timeline, installed, enabled, lead, silence) {
                val clockFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")
                while (true) {
                    val now = System.currentTimeMillis()
                    val zone = ZoneId.systemDefault()
                    val upcoming = timeline.next(now)
                    nextCourse = upcoming?.description(now, zone)
                    installed?.showUpcoming(upcoming?.trayDescription(now, zone))
                    if (enabled && installed != null) {
                        val muted = isReminderMuted(Instant.ofEpochMilli(now).atZone(zone), silence)
                        reminderDispatcher.dispatch(timeline, now, lead, muted = muted) { event ->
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
                        reminderSilence = reminderSilenceState.value,
                        marketIndexUrl = marketIndexUrlState.value,
                        alwaysOnTop = currentPin.alwaysOnTop,
                        compactPinMode = currentPin.compactPinMode,
                        windowX = windowXState.value,
                        windowY = windowYState.value,
                        autostartEnabled = autostartEnabledState.value,
                        customShortcuts = shortcutBindingsState.value.toConfigMap(),
                        writeActionsConsentVersion = writeConsentVersionState.value,
                        pinnedPanelIds = pinnedPanelIdsState.value,
                        recentPanelIds = recentPanelIdsState.value,
                        userNickname = userNicknameState.value,
                        userBio = userBioState.value,
                        avatarUpdatedAtMillis = avatarUpdatedAtMillisState.value,
                    ).normalized()
                }
                    .distinctUntilChanged()
                    .collectLatest { config ->
                        if (config == lastSavedConfig.get()) return@collectLatest
                        delay(300)
                        if (config != lastSavedConfig.get()) {
                            withContext(Dispatchers.IO) {
                                persistConfigNow(config)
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
                        TimetableShortcutAction.SWITCH_RECENT_PANEL -> {
                            val panels = host.panelEntries()
                            val targetPanelId = recentPanelIdsState.value.firstOrNull { id ->
                                panels.any { it.entry.id == id }
                            } ?: panels.firstOrNull()?.entry?.id
                            if (targetPanelId != null) {
                                if (pinState.value.compactPinMode) {
                                    applyPinState(
                                        next = pinState.value.exitCompactPin(),
                                        exitTabOverride = pinState.value.normalTab,
                                        exitPanelOverride = targetPanelId,
                                    )
                                } else {
                                    selectedPanelIdState.value = targetPanelId
                                }
                                recentPanelIdsState.value = recordRecentPanelId(recentPanelIdsState.value, targetPanelId)
                            } else {
                                selectTabFromUser(DesktopConfig.TAB_PLUGINS)
                            }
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
                            if (panelId != null) {
                                recentPanelIdsState.value = recordRecentPanelId(recentPanelIdsState.value, panelId)
                            }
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
                        pinnedPanelIds = pinnedPanelIdsState.value,
                        recentPanelIds = recentPanelIdsState.value,
                        onSetPinnedPanels = { nextPinned ->
                            updateConfig {
                                it.copy(
                                    pinnedPanelIds = DesktopConfig.normalizePanelIds(
                                        nextPinned,
                                        DesktopConfig.MAX_PINNED_PANEL_IDS,
                                    ),
                                )
                            }
                        },
                        accountController = accountController,
                        onRecentPanelIdsChanged = { ids ->
                            recentPanelIdsState.value = DesktopConfig.normalizePanelIds(
                                ids,
                                DesktopConfig.MAX_RECENT_PANEL_IDS,
                            )
                        },
                        onThemeModeChanged = { newMode ->
                            themeModeState.value = newMode
                        },
                        trayAvailable = tray != null,
                        closeToTray = closeToTrayState.value,
                        reminderEnabled = reminderEnabledState.value,
                        reminderLeadMinutes = reminderLeadMinutesState.value,
                        reminderSilence = reminderSilenceState.value,
                        nextCourse = nextCourse,
                        onCloseToTrayChanged = { closeToTrayState.value = it },
                        onReminderEnabledChanged = { reminderEnabledState.value = it },
                        onReminderLeadChanged = { reminderLeadMinutesState.value = it },
                        onReminderSilenceChanged = { reminderSilenceState.value = it.normalized() },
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
                        logger = hostLogger,
                        hasSharedCasProfile = { webLoginService.hasSharedProfile },
                        onClearSharedCasProfile = { webLoginService.clearSharedProfile() },
                        writeConsentAccepted = writeConsentVersionState.value >= writeConsentService.currentVersion,
                        writeConsentVersion = writeConsentService.currentVersion,
                        writeConsentSummary = writeConsentService.consentSummary(),
                        onAcceptWriteConsent = { writeConsentService.accept() },
                        onRevokeWriteConsent = { writeConsentService.revoke() },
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
                    performShutdown()
                    exitProcess(1)
                }
                println("SMOKE_OK")
                performShutdown()
                exitProcess(0)
            }
        }
    }
}

internal fun defaultAccountDir(): File = File(resolveDataDir(), "account").apply { mkdirs() }

internal fun resolveDesktopLogFile(
    osName: String = System.getProperty("os.name", ""),
    env: Map<String, String> = System.getenv(),
    userHome: String = System.getProperty("user.home", "."),
): File? = runCatching {
    val logDir = DesktopPaths.resolveLogDir(osName, env, userHome).toFile()
    logDir.mkdirs()
    File(logDir, "desktop.log")
}.getOrNull()

internal class DesktopFileAndConsoleLogger(
    private val logFile: File?,
) : DesktopLogger {
    private val lock = Any()

    fun resetSession(header: String) {
        val target = logFile ?: return
        synchronized(lock) {
            runCatching {
                target.parentFile?.mkdirs()
                target.writeText("${Instant.now()} $header\n", Charsets.UTF_8)
            }
        }
    }

    fun diagnosticTail(): List<String> = synchronized(lock) {
        logFile?.let { safeDesktopLogTail(it) }.orEmpty()
    }

    fun diagnosticDirectory(): File? = logFile?.parentFile

    fun clearDiagnosticLog() {
        val target = checkNotNull(logFile) { "日志不可用" }
        synchronized(lock) { if (target.exists()) target.writeText("", Charsets.UTF_8) }
    }

    fun logLine(line: String) {
        writeEntry(line, null)
    }

    override fun info(message: String) {
        println("INFO  $message")
        writeEntry("INFO  $message", null)
    }

    override fun warn(message: String, error: Throwable?) {
        println("WARN  $message")
        error?.printStackTrace()
        writeEntry("WARN  $message", error)
    }

    override fun error(message: String, error: Throwable?) {
        println("ERROR $message")
        error?.printStackTrace()
        writeEntry("ERROR $message", error)
    }

    private fun writeEntry(line: String, error: Throwable?) {
        val target = logFile ?: return
        val stack = if (error != null) {
            StringWriter().also { sw ->
                error.printStackTrace(PrintWriter(sw))
            }.toString()
        } else {
            null
        }
        val payload = buildString {
            append(Instant.now().toString())
            append(' ')
            append(line)
            append('\n')
            if (stack != null) {
                append(stack)
                if (!stack.endsWith('\n')) append('\n')
            }
        }
        synchronized(lock) {
            runCatching {
                target.parentFile?.mkdirs()
                target.appendText(payload, Charsets.UTF_8)
            }
        }
    }
}

internal fun runSmokeMarket(
    host: DesktopPluginHost,
    pluginsDir: File,
    indexUrl: String,
    targetPluginId: String? = null,
    logger: DesktopLogger? = null,
    client: DesktopMarketClient = DesktopMarketClient(),
    resolver: DesktopMarketResolver = DesktopMarketResolver(DESKTOP_API_VERSION),
    out: (String) -> Unit = ::println,
): Boolean {
    fun emitSuccess(line: String) {
        out(line)
        logger?.info(line)
    }

    fun emitFailure(id: String, reason: String, error: Throwable? = null) {
        val cleanReason = reason.replace('\r', ' ').replace('\n', ' ').trim()
        val line = "SMOKE_MARKET_FAIL id=$id reason=$cleanReason"
        out(line)
        logger?.error(line, error)
    }

    val index = try {
        client.fetchIndex(indexUrl)
    } catch (t: Throwable) {
        emitFailure(targetPluginId ?: "*", t.message ?: t.javaClass.simpleName, t)
        return false
    }

    val initialPreviews = resolver.previewAll(index, host.installedInfo())
    val targetIds: List<String> = if (targetPluginId != null) {
        val match = initialPreviews.firstOrNull { it.plugin.id == targetPluginId }
        if (match == null) {
            emitFailure(targetPluginId, "plugin not found in index")
            return false
        }
        if (!match.canInstall) {
            val detail = match.errorSummaries.joinToString("; ").ifBlank {
                "incompatible with host API v$DESKTOP_API_VERSION"
            }
            emitFailure(targetPluginId, detail)
            return false
        }
        listOf(targetPluginId)
    } else {
        val compatible = initialPreviews.filter { it.hostCompatible }
        if (compatible.isEmpty()) {
            emitFailure("*", "no compatible desktop plugins found in index")
            return false
        }
        compatible.map { it.plugin.id }
    }

    var allSucceeded = true
    for (id in targetIds) {
        try {
            val currentPreview = resolver.previewAll(index, host.installedInfo())
                .firstOrNull { it.plugin.id == id }
                ?: throw DesktopMarketException("plugin disappeared from index: $id")
            if (!currentPreview.canInstall) {
                val detail = currentPreview.errorSummaries.joinToString("; ").ifBlank {
                    "resolution failed for $id"
                }
                throw DesktopMarketException(detail)
            }
            if (targetPluginId == null && currentPreview.installStatus == MarketInstallStatus.INSTALLED_SAME) {
                emitSuccess("SMOKE_MARKET_OK id=$id version=${currentPreview.plugin.version} alreadyInstalled=true")
                continue
            }
            val plan = requireNotNull(currentPreview.plan)
            val outcome = client.installPlan(host, pluginsDir, plan)
            val installedSummary = outcome.plugins.joinToString(",") { "${it.id}@${it.version}" }
            emitSuccess("SMOKE_MARKET_OK id=$id version=${currentPreview.plugin.version} plan=$installedSummary")
        } catch (t: Throwable) {
            emitFailure(id, t.message ?: t.javaClass.simpleName, t)
            allSucceeded = false
        }
    }
    return allSucceeded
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

internal fun recordRecentPanelId(current: List<String>, panelId: String): List<String> =
    DesktopConfig.normalizePanelIds(
        listOf(panelId) + current.filterNot { it == panelId },
        DesktopConfig.MAX_RECENT_PANEL_IDS,
    )

private fun captureScreenshot(frame: java.awt.Frame, path: String) {
    val image = Robot().createScreenCapture(Rectangle(frame.bounds))
    val target = File(path)
    target.parentFile?.mkdirs()
    ImageIO.write(image, "png", target)
    println("SMOKE_SCREENSHOT ${target.absolutePath} ${image.width}x${image.height} exists=${target.isFile}")
}
