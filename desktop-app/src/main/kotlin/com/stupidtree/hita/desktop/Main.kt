package com.stupidtree.hita.desktop

import androidx.compose.foundation.layout.padding
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Scaffold
import androidx.compose.material.SnackbarHost
import androidx.compose.material.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import kotlinx.coroutines.delay
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val smoke = "--smoke" in args
    val screenshotPath = argValue(args, "--screenshot")
    val screenshotEmptyPath = argValue(args, "--screenshot-empty")
    val installJar = argValue(args, "--install-jar")?.let(::File)
    val importIcs = argValue(args, "--import-ics")?.let(::File)
    val uninstallSmoke = "--uninstall-smoke" in args
    val initialTab = if (argValue(args, "--tab") == "plugins") 1 else 0
    val closeAfterMillis = argValue(args, "--close-after")?.toLongOrNull()

    val pluginsDir = resolvePluginsDir()
    val host = DesktopPluginHost(pluginsDir)
    val startupErrors = restoreInstalled(host, pluginsDir).toMutableList()
    if (installJar != null) {
        runCatching { installLocalJar(host, pluginsDir, installJar) }
            .onSuccess { println("SMOKE_INSTALL id=${it.id}") }
            .onFailure {
                startupErrors += "安装 ${installJar.name} 失败：${it.message ?: it.javaClass.simpleName}"
            }
    }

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
    val pluginRevision = mutableStateOf(0)

    println("PLUGIN_DIR ${pluginsDir.absolutePath}")
    println(
        "DB_FILE ${databaseFile.absolutePath} exists=${databaseFile.isFile} " +
            "events=${loadedBundle.events.size}",
    )
    println(
        "SMOKE_START app=$APP_NAME version=${BuildInfo.version} " +
            "jdk=${System.getProperty("java.version")} " +
            "headless=${java.awt.GraphicsEnvironment.isHeadless()} " +
            "installed=${host.installedInfo().size} events=${loadedBundle.events.size}",
    )

    application {
        Window(
            onCloseRequest = {
                runCatching { host.stop() }
                    .onFailure { System.err.println("plugin host stop failed: ${it.message}") }
                runCatching { store?.close() }
                    .onFailure { System.err.println("timetable store close failed: ${it.message}") }
                exitApplication()
            },
            title = APP_NAME,
            state = rememberWindowState(width = 800.dp, height = 600.dp),
        ) {
            MaterialTheme {
                val snackbar = remember { SnackbarHostState() }
                LaunchedEffect(Unit) {
                    startupErrors.firstOrNull()?.let { snackbar.showSnackbar(it) }
                }
                Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { innerPadding ->
                    Shell(
                        host = host,
                        pluginsDir = pluginsDir,
                        timetable = timetableState.value,
                        store = store,
                        revision = pluginRevision.value,
                        startupErrors = startupErrors,
                        snackbar = snackbar,
                        initialTab = initialTab,
                        onPluginsChanged = { pluginRevision.value++ },
                        onTimetableChanged = { timetableState.value = it },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }

        if (closeAfterMillis != null) {
            LaunchedEffect(closeAfterMillis) {
                delay(closeAfterMillis)
                val frame = java.awt.Window.getWindows()
                    .filterIsInstance<java.awt.Frame>()
                    .firstOrNull()
                if (frame == null) {
                    println("CLOSE_FAIL no AWT frame")
                    exitProcess(1)
                }
                println("CLOSE_EVENT title='${frame.title}'")
                Thread {
                    Thread.sleep(3000)
                    println("CLOSE_FORCE_EXIT")
                    exitProcess(0)
                }.apply { isDaemon = true }.start()
                frame.dispatchEvent(
                    java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_CLOSING),
                )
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
                        "showing=${frame.isShowing} displayable=${frame.isDisplayable}",
                )

                val before = host.installedInfo()
                println(
                    "SMOKE_PLUGINS_BEFORE count=${before.size} " +
                        before.joinToString("; ") {
                            "${it.record.id} v=${it.record.version} entry=${it.record.entryClass} " +
                                "services=${it.serviceCount} nav=${it.navCount}"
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
                        println(
                            "SMOKE_PLUGINS_AFTER_UNINSTALL removed=$removed count=${after.size} " +
                                "stillInstalled=${host.isInstalled(id)}",
                        )
                        if (!removed || after.isNotEmpty() || host.isInstalled(id)) {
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

private fun captureScreenshot(frame: java.awt.Frame, path: String) {
    val image = Robot().createScreenCapture(Rectangle(frame.bounds))
    val target = File(path)
    target.parentFile?.mkdirs()
    ImageIO.write(image, "png", target)
    println("SMOKE_SCREENSHOT ${target.absolutePath} ${image.width}x${image.height} exists=${target.isFile}")
}
