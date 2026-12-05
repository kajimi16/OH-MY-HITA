package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.host.DesktopPluginException
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.util.Locale
import java.util.zip.ZipException

internal data class PluginDiagnosticReport(val summary: String, val logTail: List<String>) {
    fun plainText(): String = buildString {
        appendLine("OH-MY-HITA · 开发者诊断（已脱敏）")
        appendLine(summary)
        appendLine("日志尾部")
        if (logTail.isEmpty()) append("暂无可显示日志") else append(logTail.joinToString("\n"))
    }
}

/** 不拼接任意插件提供的 ID、错误描述、栈帧名或文件名。 */
internal fun pluginDiagnosticReport(host: DesktopPluginHost, logTail: List<String>): PluginDiagnosticReport {
    val aliases = linkedMapOf<String, String>()
    fun alias(raw: String): String = aliases.getOrPut(raw) { "来源#${aliases.size + 1}" }
    val entries = mutableListOf<String>()
    fun conflict(type: String, index: Int, existing: String, rejected: String) {
        entries += "$type #${index + 1}：${alias(existing)} 占用，${alias(rejected)} 被拒绝"
    }
    val services = host.conflicts()
    val nav = host.navConflicts()
    val panels = host.panelConflicts()
    val agenda = host.agendaConflicts()
    val failures = host.failures()
    services.takeLast(20).forEachIndexed { i, v -> conflict("服务", i, v.existingProvider, v.rejectedProvider) }
    nav.takeLast(20).forEachIndexed { i, v -> conflict("导航", i, v.existingProvider, v.rejectedProvider) }
    panels.takeLast(20).forEachIndexed { i, v -> conflict("面板", i, v.existingProvider, v.rejectedProvider) }
    agenda.takeLast(20).forEachIndexed { i, v -> conflict("日程", i, v.existingProvider, v.rejectedProvider) }
    failures.entries.toList().takeLast(20).forEach { (id, failure) ->
        val chain = generateSequence(failure) { it.cause }.take(5).map(::failureKind).toList()
        entries += "${alias(id)} 加载失败：${chain.joinToString(" → ")}（${failure.stackTrace.size} 个栈帧）"
    }
    val totals = "服务 ${services.size} · 导航 ${nav.size} · 面板 ${panels.size} · 日程 ${agenda.size} · 失败 ${failures.size}"
    return PluginDiagnosticReport((listOf(totals) + entries).joinToString("\n"), logTail)
}

private fun failureKind(t: Throwable): String = when (t) {
    is DesktopPluginException -> "宿主插件错误"
    is ZipException -> "JAR 格式错误"
    is IOException -> "文件 I/O 错误"
    is ClassNotFoundException, is LinkageError -> "类装载错误"
    is IllegalArgumentException -> "参数错误"
    is IllegalStateException -> "状态错误"
    is SecurityException -> "访问受限"
    else -> "其他错误"
}

private val logHeader = Regex("""^(\d{4}-\d\d-\d\dT[0-9:.]+Z) (INFO|WARN|ERROR|START)(?: +|$)(.*)$""")

/** 日志可能包含第三方插件输出或堆栈消息，只投影时间、级别和宿主预定义事件。 */
internal fun safeDesktopLogTail(file: File, lineLimit: Int = 80): List<String> {
    if (!file.isFile) return emptyList()
    val (offset, bytes) = RandomAccessFile(file, "r").use { input ->
        val length = input.length()
        val offset = (length - 64 * 1024).coerceAtLeast(0)
        input.seek(offset)
        offset to ByteArray((length - offset).toInt()).also(input::readFully)
    }
    val content = bytes.toString(Charsets.UTF_8).let {
        if (offset > 0) it.substringAfter('\n', "") else it
    }
    return content.lineSequence().mapNotNull(::safeLogEntry).toList().takeLast(lineLimit.coerceIn(1, 200))
}

private fun safeLogEntry(line: String): String? {
    val match = logHeader.matchEntire(line) ?: return null
    val stamp = runCatching { Instant.parse(match.groupValues[1]).toString() }.getOrNull() ?: return null
    val level = match.groupValues[2].uppercase(Locale.ROOT)
    val payload = match.groupValues[3]
    val event = when {
        level == "START" -> "启动桌面应用"
        payload.startsWith("desktop plugin installed: ") -> "已安装插件"
        payload.startsWith("desktop plugin uninstalled: ") -> "已卸载插件"
        payload.startsWith("desktop plugin reload failed: ") -> "插件重载失败"
        payload.startsWith("desktop plugin install failed: ") -> "插件安装失败"
        payload.startsWith("desktop plugin uninstall hook failed: ") -> "插件卸载钩子失败"
        payload.startsWith("TLS trust stores installed: ") -> "载入 TLS 信任配置"
        else -> "详情隐藏（可能含私密数据）"
    }
    return "$stamp $level · $event"
}
