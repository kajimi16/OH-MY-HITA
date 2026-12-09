package com.stupidtree.hita.desktop

import androidx.compose.runtime.MutableState
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import kotlinx.coroutines.delay
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess

internal data class DesktopSmokeArgs(
    val smoke: Boolean,
    val smokeMarketUrl: String?,
    val smokeMarketPluginId: String?,
    val screenshotPath: String?,
    val screenshotEmptyPath: String?,
    val installJar: File?,
    val verifyJars: List<File>,
    val importIcs: File?,
    val uninstallSmoke: Boolean,
    val tabArg: String?,
    val panelArg: String?,
    val compactPinArg: Boolean,
    val closeAfterMillis: Long?,
)

internal fun parseDesktopSmokeArgs(args: Array<String>): DesktopSmokeArgs = DesktopSmokeArgs(
    smoke = "--smoke" in args,
    smokeMarketUrl = argValue(args, "--smoke-market"),
    smokeMarketPluginId = argValue(args, "--smoke-market-plugin"),
    screenshotPath = argValue(args, "--screenshot"),
    screenshotEmptyPath = argValue(args, "--screenshot-empty"),
    installJar = argValue(args, "--install-jar")?.let(::File),
    verifyJars = argList(args, "--verify-jars").map(::File),
    importIcs = argValue(args, "--import-ics")?.let(::File),
    uninstallSmoke = "--uninstall-smoke" in args,
    tabArg = argValue(args, "--tab"),
    panelArg = argValue(args, "--panel"),
    compactPinArg = "--compact-pin" in args,
    closeAfterMillis = argValue(args, "--close-after")?.toLongOrNull(),
)

internal fun runSmokeIcsImport(
    store: TimetableStore?,
    importIcs: File,
    initialBundle: TimetableBundle,
    startupErrors: MutableList<String>,
    hostLogger: DesktopLogger,
): TimetableBundle {
    if (store == null) {
        startupErrors += "无法导入 ${importIcs.name}：课表数据库未打开"
        return initialBundle
    }
    return runCatching { importIcsFile(store, importIcs) }
        .onSuccess { outcome ->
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
        .map { outcome -> runCatching { store.load() }.getOrDefault(outcome.bundle) }
        .getOrDefault(initialBundle)
}

internal suspend fun runCloseAfterWatcher(
    closeAfterMillis: Long,
    onQuit: () -> Unit,
) {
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
    onQuit()
}

internal suspend fun runDesktopWindowSmoke(
    host: DesktopPluginHost,
    pluginsDir: File,
    installJar: File?,
    verifyJars: List<File> = emptyList(),
    importIcs: File?,
    databaseFile: File,
    timetableState: MutableState<TimetableBundle>,
    pluginRevision: MutableState<Int>,
    screenshotPath: String?,
    screenshotEmptyPath: String?,
    uninstallSmoke: Boolean,
    performShutdown: () -> Unit,
) {
    val batchOnly = verifyJars.isNotEmpty() && screenshotPath == null && screenshotEmptyPath == null
    delay(if (batchOnly) 800 else 2500)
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

    if (verifyJars.isNotEmpty()) {
        for (jar in verifyJars) {
            val outcome = runCatching {
                val installed = installLocalJar(host, pluginsDir, jar)
                val id = installed.id
                pluginRevision.value++
                val isLoaded = host.isInstalled(id)
                val removed = host.uninstall(id)
                pluginRevision.value++
                val remaining = host.installedInfo()
                val remainingPanels = host.panelEntries().count { it.pluginId == id }
                val remainingAgenda = host.agendaItems().count { it.pluginId == id }
                check(isLoaded && removed && remaining.isEmpty() && !host.isInstalled(id) &&
                    remainingPanels == 0 && remainingAgenda == 0) {
                    "lifecycle mismatch for $id (loaded=$isLoaded removed=$removed remaining=${remaining.size})"
                }
                id
            }
            outcome.onSuccess { id ->
                println("SMOKE_VERIFY_JAR_OK id=$id jar=${jar.name}")
            }.onFailure { err ->
                println("SMOKE_FAIL verify ${jar.name}: ${err.message ?: err.javaClass.simpleName}")
                failure = true
            }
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

private fun argList(args: Array<String>, name: String): List<String> {
    val index = args.indexOf(name)
    if (index < 0) return emptyList()
    val out = mutableListOf<String>()
    for (i in (index + 1) until args.size) {
        val item = args[i]
        if (item.startsWith("--")) break
        out += item
    }
    return out
}

private fun captureScreenshot(frame: java.awt.Frame, path: String) {
    val image = Robot().createScreenCapture(Rectangle(frame.bounds))
    val target = File(path)
    target.parentFile?.mkdirs()
    ImageIO.write(image, "png", target)
    println("SMOKE_SCREENSHOT ${target.absolutePath} ${image.width}x${image.height} exists=${target.isFile}")
}
