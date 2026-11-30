package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginStore
import java.io.File

/** `$XDG_DATA_HOME/oh-my-hita/plugins`；无 XDG_DATA_HOME 时退回 `~/.local/share`。 */
fun resolvePluginsDir(): File {
    val xdg = System.getenv("XDG_DATA_HOME")?.trim()?.takeIf { it.isNotEmpty() }
    val base = xdg?.let(::File) ?: File(System.getProperty("user.home"), ".local/share")
    return File(base, "oh-my-hita/plugins").apply { mkdirs() }
}

/**
 * 把用户选择的 JAR 复制进插件目录后安装，使 installed.json 指向稳定副本。
 *
 * 前置条件：[source] 是存在的 `.jar` 文件。
 * 后置条件：成功时返回已安装插件，记录中的 jar 路径位于 [pluginsDir]/jars。
 * 违约处理：复制后安装失败会删除刚复制的文件，并把原异常抛给调用方。
 */
fun installLocalJar(host: DesktopPluginHost, pluginsDir: File, source: File): DesktopPlugin {
    require(source.isFile) { "文件不存在：${source.absolutePath}" }
    require(source.name.endsWith(".jar", ignoreCase = true)) { "请选择 .jar 文件：${source.name}" }
    val jarsDir = File(pluginsDir, "jars").apply { mkdirs() }
    val target = File(jarsDir, "${System.currentTimeMillis()}-${source.name}")
    source.copyTo(target, overwrite = false)
    return try {
        host.installFromJar(target)
    } catch (t: Throwable) {
        target.delete()
        throw t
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
        runCatching { host.installFromJar(jar, record.sha256) }
            .onFailure { errors += "${record.id}: ${it.message ?: it.javaClass.simpleName}" }
    }
    return errors
}

/**
 * 关闭宿主前保留安装记录。
 *
 * [DesktopPluginHost.close] 会逐个卸载并清空 installed.json；桌面端希望“已安装”跨重启保留，
 * 因此在 close 后把关闭前的记录写回，JAR 副本仍在插件目录中。
 */
fun closeHostPreservingInstalled(host: DesktopPluginHost, pluginsDir: File) {
    val records = host.records()
    runCatching { host.close() }
        .onFailure { System.err.println("plugin host close failed: ${it.message}") }
    runCatching { InstalledPluginStore(File(pluginsDir, "installed.json")).write(records) }
        .onFailure { System.err.println("installed.json restore failed: ${it.message}") }
}
