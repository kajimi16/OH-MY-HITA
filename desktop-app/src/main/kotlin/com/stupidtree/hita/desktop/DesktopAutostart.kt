package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

/** 外部系统命令执行结果（用于 Windows 用户态 `HKCU` 注册表读写，便于单测注入替身）。 */
data class DesktopCommandResult(
    val exitCode: Int,
    val output: String = "",
)

/** 可注入的外部命令执行器；生产走 [ProcessBuilder]，单元测试使用纯内存替身而不触碰宿主机注册表。 */
fun interface DesktopCommandRunner {
    fun run(command: List<String>): DesktopCommandResult
}

/** 生产环境默认命令执行器（带超时保护，避免挂起）。 */
object ProcessBuilderCommandRunner : DesktopCommandRunner {
    private const val TIMEOUT_SECONDS = 5L

    override fun run(command: List<String>): DesktopCommandResult {
        if (command.isEmpty()) return DesktopCommandResult(exitCode = -1, output = "empty command")
        return runCatching {
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return DesktopCommandResult(exitCode = -1, output = "command timed out")
            }
            val output = runCatching {
                process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrDefault("")
            DesktopCommandResult(exitCode = process.exitValue(), output = output.trim())
        }.getOrElse { error ->
            DesktopCommandResult(exitCode = -1, output = error.message ?: error.javaClass.simpleName)
        }
    }
}

/** 当前运行环境的开机自启可用性。 */
sealed class AutostartAvailability {
    data class Supported(val executablePath: String) : AutostartAvailability()
    data class Unsupported(val reason: String) : AutostartAvailability()

    val isSupported: Boolean get() = this is Supported
}

/** 开机自启写入/清理操作结果。 */
sealed class AutostartResult {
    data class Success(val enabled: Boolean, val detail: String) : AutostartResult()
    data class Failure(val reason: String) : AutostartResult()

    val isSuccess: Boolean get() = this is Success
}

/**
 * 跨平台用户态开机自启管理器（零管理员权限、仅用户显式启用时写入、关闭时幂等清理）。
 *
 * 平台策略：
 * - **Windows**：写入当前用户 `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`（通过 `reg.exe` 执行，无需 UAC/管理员权限）。
 * - **macOS**：写入 `~/Library/LaunchAgents/io.github.kajimi16.ohmyhita.desktop.plist`。
 * - **Linux**：按 XDG Autostart 规范写入 `$XDG_CONFIG_HOME/autostart/ohmyhita-desktop.desktop`（默认 `~/.config/autostart/ohmyhita-desktop.desktop`）。
 */
class DesktopAutostartManager(
    private val os: DesktopOs = DesktopPaths.detectOs(),
    private val userHome: Path = Path.of(System.getProperty("user.home", ".")),
    private val env: Map<String, String> = System.getenv(),
    private val executablePath: String? = detectPackagedExecutable(os = os, env = env),
    private val commandRunner: DesktopCommandRunner = ProcessBuilderCommandRunner,
) {

    fun availability(): AutostartAvailability {
        val path = executablePath?.trim()?.takeIf { it.isNotEmpty() }
            ?: return AutostartAvailability.Unsupported(
                "当前为开发运行环境（未检测到已打包可执行程序），安装打包版本后可开启开机自启",
            )
        if (containsUnsafeControlChars(path)) {
            return AutostartAvailability.Unsupported("可执行程序路径包含非法控制字符，无法配置开机自启")
        }
        return AutostartAvailability.Supported(path)
    }

    /** macOS LaunchAgent plist 目标路径。 */
    fun macOsPlistPath(): Path =
        userHome.resolve("Library").resolve("LaunchAgents").resolve(MACOS_PLIST_FILENAME)

    /** Linux XDG autostart `.desktop` 目标路径。 */
    fun linuxDesktopEntryPath(): Path {
        val xdgConfig = env["XDG_CONFIG_HOME"]?.trim()?.takeIf { it.isNotEmpty() }
        val baseDir = if (xdgConfig != null) Path.of(xdgConfig) else userHome.resolve(".config")
        return baseDir.resolve("autostart").resolve(LINUX_DESKTOP_FILENAME)
    }

    /** 查询当前平台下开机自启项是否已存在。异常时安全返回 `false`。 */
    fun isEnabled(): Boolean = runCatching {
        when (os) {
            DesktopOs.WINDOWS -> {
                val res = commandRunner.run(windowsQueryCommand())
                res.exitCode == 0 && res.output.contains(WINDOWS_REG_VALUE_NAME, ignoreCase = true)
            }
            DesktopOs.MACOS -> Files.isRegularFile(macOsPlistPath())
            DesktopOs.LINUX -> Files.isRegularFile(linuxDesktopEntryPath())
        }
    }.getOrDefault(false)

    /** 幂等启用或关闭开机自启。 */
    fun setEnabled(enabled: Boolean): AutostartResult =
        if (enabled) enable() else disable()

    fun enable(): AutostartResult {
        val avail = availability()
        if (avail is AutostartAvailability.Unsupported) {
            return AutostartResult.Failure(avail.reason)
        }
        val execPath = (avail as AutostartAvailability.Supported).executablePath
        return when (os) {
            DesktopOs.WINDOWS -> enableWindows(execPath)
            DesktopOs.MACOS -> enableMacOs(execPath)
            DesktopOs.LINUX -> enableLinux(execPath)
        }
    }

    fun disable(): AutostartResult = when (os) {
        DesktopOs.WINDOWS -> disableWindows()
        DesktopOs.MACOS -> disableFileEntry(macOsPlistPath(), "已关闭 macOS 开机自启")
        DesktopOs.LINUX -> disableFileEntry(linuxDesktopEntryPath(), "已关闭 Linux 开机自启")
    }

    private fun enableWindows(execPath: String): AutostartResult {
        val command = windowsAddCommand(execPath)
        val result = commandRunner.run(command)
        return if (result.exitCode == 0) {
            AutostartResult.Success(enabled = true, detail = "已写入当前用户开机启动项（HKCU Run）")
        } else {
            AutostartResult.Failure(
                "写入 Windows 开机自启失败（退出码 ${result.exitCode}）" +
                    result.output.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty(),
            )
        }
    }

    private fun disableWindows(): AutostartResult {
        val query = commandRunner.run(windowsQueryCommand())
        if (query.exitCode != 0) {
            // 启动项本就不存在，按幂等成功处理。
            return AutostartResult.Success(enabled = false, detail = "已关闭 Windows 开机自启")
        }
        val delete = commandRunner.run(windowsDeleteCommand())
        return if (delete.exitCode == 0) {
            AutostartResult.Success(enabled = false, detail = "已移除当前用户开机启动项（HKCU Run）")
        } else {
            AutostartResult.Failure(
                "移除 Windows 开机自启失败（退出码 ${delete.exitCode}）" +
                    delete.output.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty(),
            )
        }
    }

    private fun enableMacOs(execPath: String): AutostartResult = runCatching {
        val target = macOsPlistPath()
        writeUtf8Atomically(target, renderMacOsLaunchAgentPlist(execPath))
        AutostartResult.Success(enabled = true, detail = "已写入 LaunchAgent（${target.fileName}）")
    }.getOrElse { error ->
        AutostartResult.Failure("写入 macOS LaunchAgent 失败：${error.message ?: error.javaClass.simpleName}")
    }

    private fun enableLinux(execPath: String): AutostartResult = runCatching {
        val target = linuxDesktopEntryPath()
        writeUtf8Atomically(target, renderLinuxDesktopEntry(execPath))
        AutostartResult.Success(enabled = true, detail = "已写入 XDG 自启项（${target.fileName}）")
    }.getOrElse { error ->
        AutostartResult.Failure("写入 Linux XDG 自启项失败：${error.message ?: error.javaClass.simpleName}")
    }

    private fun disableFileEntry(target: Path, successMessage: String): AutostartResult = runCatching {
        Files.deleteIfExists(target)
        AutostartResult.Success(enabled = false, detail = successMessage)
    }.getOrElse { error ->
        AutostartResult.Failure("移除开机自启文件失败：${error.message ?: error.javaClass.simpleName}")
    }

    private fun writeUtf8Atomically(target: Path, content: String) {
        val absolute = target.toAbsolutePath()
        val parent = absolute.parent ?: Path.of(".").toAbsolutePath()
        Files.createDirectories(parent)
        val fileName = absolute.fileName?.toString() ?: "autostart"
        val temp = Files.createTempFile(parent, "$fileName.", ".tmp")
        try {
            Files.writeString(temp, content, Charsets.UTF_8)
            try {
                Files.move(
                    temp,
                    absolute,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(temp) }
            throw t
        }
    }

    companion object {
        const val WINDOWS_RUN_KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""
        const val WINDOWS_REG_VALUE_NAME = "OhMyHitaDesktop"
        const val MACOS_AGENT_LABEL = "io.github.kajimi16.ohmyhita.desktop"
        const val MACOS_PLIST_FILENAME = "$MACOS_AGENT_LABEL.plist"
        const val LINUX_DESKTOP_FILENAME = "ohmyhita-desktop.desktop"

        /**
         * 探测已打包桌面可执行文件路径；在 Gradle 开发态（`java`/`javaw` 启动）下返回 `null`。
         */
        fun detectPackagedExecutable(
            os: DesktopOs = DesktopPaths.detectOs(),
            properties: Map<String, String> = mapOf(
                "jpackage.app-path" to System.getProperty("jpackage.app-path", ""),
            ),
            env: Map<String, String> = System.getenv(),
            pathExists: (Path) -> Boolean = { Files.isRegularFile(it) },
        ): String? {
            val jpackagePath = properties["jpackage.app-path"]?.trim().orEmpty()
            if (jpackagePath.isNotEmpty() && !containsUnsafeControlChars(jpackagePath)) {
                val candidate = runCatching { Path.of(jpackagePath) }.getOrNull()
                if (candidate != null && pathExists(candidate)) {
                    return candidate.toAbsolutePath().toString()
                }
            }
            if (os == DesktopOs.LINUX) {
                val appImage = env["APPIMAGE"]?.trim().orEmpty()
                if (appImage.isNotEmpty() && !containsUnsafeControlChars(appImage)) {
                    val candidate = runCatching { Path.of(appImage) }.getOrNull()
                    if (candidate != null && pathExists(candidate)) {
                        return candidate.toAbsolutePath().toString()
                    }
                }
            }
            return null
        }

        fun windowsAddCommand(executablePath: String): List<String> {
            val sanitized = executablePath.replace("\"", "")
            return listOf(
                "reg",
                "add",
                WINDOWS_RUN_KEY,
                "/v",
                WINDOWS_REG_VALUE_NAME,
                "/t",
                "REG_SZ",
                "/d",
                "\"$sanitized\"",
                "/f",
            )
        }

        fun windowsDeleteCommand(): List<String> = listOf(
            "reg",
            "delete",
            WINDOWS_RUN_KEY,
            "/v",
            WINDOWS_REG_VALUE_NAME,
            "/f",
        )

        fun windowsQueryCommand(): List<String> = listOf(
            "reg",
            "query",
            WINDOWS_RUN_KEY,
            "/v",
            WINDOWS_REG_VALUE_NAME,
        )

        fun renderMacOsLaunchAgentPlist(executablePath: String): String {
            val escaped = escapeXml(executablePath)
            return buildString {
                appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
                appendLine(
                    """<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">""",
                )
                appendLine("""<plist version="1.0">""")
                appendLine("""<dict>""")
                appendLine("""    <key>Label</key>""")
                appendLine("""    <string>$MACOS_AGENT_LABEL</string>""")
                appendLine("""    <key>ProgramArguments</key>""")
                appendLine("""    <array>""")
                appendLine("""        <string>$escaped</string>""")
                appendLine("""    </array>""")
                appendLine("""    <key>RunAtLoad</key>""")
                appendLine("""    <true/>""")
                appendLine("""    <key>KeepAlive</key>""")
                appendLine("""    <false/>""")
                appendLine("""</dict>""")
                appendLine("""</plist>""")
            }
        }

        fun renderLinuxDesktopEntry(executablePath: String): String {
            val escapedExec = escapeXdgExecArg(executablePath)
            return buildString {
                appendLine("[Desktop Entry]")
                appendLine("Type=Application")
                appendLine("Version=1.0")
                appendLine("Name=$APP_NAME")
                appendLine("Comment=OH-MY-HITA 桌面课表与日程助手")
                appendLine("Exec=\"$escapedExec\"")
                appendLine("Terminal=false")
                appendLine("X-GNOME-Autostart-enabled=true")
            }
        }

        private fun escapeXml(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }

        private fun escapeXdgExecArg(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\', '"', '`', '$' -> {
                        append('\\')
                        append(ch)
                    }
                    else -> append(ch)
                }
            }
        }

        private fun containsUnsafeControlChars(value: String): Boolean =
            value.any { it == '\r' || it == '\n' || it == '\u0000' || it.isISOControl() }
    }
}
