package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportRequest
import com.stupidtree.hita.desktop.api.DesktopTimetableImportResult
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.data.DesktopPaths
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableMergeResult
import com.stupidtree.hita.desktop.data.TimetableMergeStrategy
import com.stupidtree.hita.desktop.data.TimetableMerger
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginStore
import java.io.File
import java.nio.file.Files

/** 应用插件目录：优先 `XDG_DATA_HOME`，否则按平台落盘到 `oh-my-hita/plugins`。 */
fun resolvePluginsDir(): File = DesktopPaths.pluginsDir(DesktopPaths.resolveDataDir()).toFile().apply { mkdirs() }

/**
 * 把用户选择的 JAR 复制进插件目录后安装，使 installed.json 指向稳定副本。
 *
 * 前置条件：[source] 是存在的 `.jar` 文件。
 * 后置条件：成功时返回已安装插件，记录中的 jar 路径位于 [pluginsDir]/jars。
 * 违约处理：复制后安装失败会删除刚复制的文件，并把原异常抛给调用方。
 */
fun installLocalJar(
    host: DesktopPluginHost,
    pluginsDir: File,
    source: File,
    expectedSha256: String? = null,
    rememberSource: Boolean = true,
): DesktopPlugin {
    require(source.isFile) { "文件不存在：${source.absolutePath}" }
    require(source.name.endsWith(".jar", ignoreCase = true)) { "请选择 .jar 文件：${source.name}" }
    return stagePluginJar(pluginsDir, source) { target ->
        host.installFromJar(target, expectedSha256, localSource = source.absoluteFile.takeIf { rememberSource })
    }
}

/** 按用户原来选中的 JAR 路径读入新构建；始终用宿主缓存副本作为恢复基线。 */
internal fun reloadLocalJar(host: DesktopPluginHost, pluginsDir: File, id: String): DesktopPlugin {
    val previous = host.records().singleOrNull { it.id == id }
    val source = previous?.localSource?.let(::File)
        ?: throw IllegalArgumentException("未记录本地 JAR 来源；旧版安装的插件可重新选择文件安装")
    require(source.isFile) { "本地 JAR 已移动或删除" }
    require(source.extension.equals("jar", ignoreCase = true)) { "本地来源不是 JAR" }
    val previousJar = previous.jar?.let(::File)
    return stagePluginJar(pluginsDir, source) { target ->
        val updated = host.reloadLocalJar(id, target)
        // 只回收本次更新换下来的缓存，不碰用户的源文件或其他插件。
        runCatching {
            val jars = File(pluginsDir, "jars").canonicalFile
            if (previousJar?.canonicalFile?.parentFile == jars && previousJar.canonicalFile != source.canonicalFile) {
                Files.deleteIfExists(previousJar.toPath())
            }
        }
        updated
    }
}

private inline fun <T> stagePluginJar(pluginsDir: File, source: File, use: (File) -> T): T {
    val jarsDir = File(pluginsDir, "jars").apply { mkdirs() }
    val target = Files.createTempFile(jarsDir.toPath(), "desktop-plugin-", ".jar").toFile()
    return try {
        source.copyTo(target, overwrite = true)
        use(target)
    } catch (error: Throwable) {
        runCatching { target.delete() }
        throw error
    }
}

/** 按 installed.json 重新安装上次成功的插件；返回逐条失败原因，不中断其余插件。 */
fun restoreInstalled(host: DesktopPluginHost, pluginsDir: File): List<String> {
    val errors = mutableListOf<String>()
    for (record in InstalledPluginStore(File(pluginsDir, "installed.json")).read()) {
        if (host.isInstalled(record.id)) continue
        val jar = record.jar?.let(::File)
        if (jar == null || !jar.isFile) {
            errors += "${record.id}: 插件 JAR 不存在（${record.jar ?: "未记录路径"}）"
            continue
        }
        runCatching { host.installFromJar(jar, record.sha256, record.localSource?.let(::File)) }
            .onFailure { errors += "${record.id}: ${it.message ?: it.javaClass.simpleName}" }
    }
    return errors
}

/**
 * 宿主全局课表导入服务实现：将插件提交的标准化课表快照通过 [TimetableMerger] 写入 SQLite 并刷新界面。
 */
internal class HostDesktopTimetableImporter(
    private val store: TimetableStore,
    private val onUpdated: (TimetableBundle, String?) -> Unit = { _, _ -> },
) : DesktopTimetableImporter {
    override fun importTimetable(request: DesktopTimetableImportRequest): DesktopTimetableImportResult {
        val incoming = TimetableBundle(
            snapshot = request.snapshot,
            subjects = request.subjects,
            events = request.events,
        )
        val strategy = when (request.mode) {
            DesktopTimetableImportMode.UPSERT -> TimetableMergeStrategy.UPSERT
            DesktopTimetableImportMode.REPLACE_TIMETABLE -> TimetableMergeStrategy.REPLACE_TIMETABLE
            DesktopTimetableImportMode.REPLACE_ALL -> TimetableMergeStrategy.REPLACE_ALL
        }
        var mergeResult: TimetableMergeResult? = null
        val updated = store.update { existing ->
            TimetableMerger.merge(existing, incoming, strategy).also { mergeResult = it }.bundle
        }
        val merged = checkNotNull(mergeResult)
        onUpdated(updated, if (request.activateImported) merged.timetableId else null)
        return DesktopTimetableImportResult(
            timetableId = merged.timetableId,
            timetableName = merged.timetableName,
            addedEvents = merged.addedEvents,
            updatedEvents = merged.updatedEvents,
            skippedDuplicates = merged.skippedDuplicates,
        )
    }
}
