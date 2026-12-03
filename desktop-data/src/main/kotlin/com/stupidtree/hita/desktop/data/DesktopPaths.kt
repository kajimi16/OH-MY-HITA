package com.stupidtree.hita.desktop.data

import java.nio.file.Path

/** 桌面端运行操作系统家族。 */
enum class DesktopOs {
    WINDOWS,
    MACOS,
    LINUX,
}

/**
 * 跨平台桌面应用数据目录解析。
 *
 * 优先级：
 * 1. 若环境变量 `XDG_DATA_HOME` 非空，所有平台统一走 `$XDG_DATA_HOME/oh-my-hita`（保留测试与 smoke 隔离覆盖能力）；
 * 2. Windows 走 `%LOCALAPPDATA%\oh-my-hita`，缺失时退回 `%APPDATA%\oh-my-hita` 或 `<user.home>\AppData\Local\oh-my-hita`；
 * 3. macOS 走 `~/Library/Application Support/oh-my-hita`；
 * 4. Linux / 其他平台走 `~/.local/share/oh-my-hita`。
 */
object DesktopPaths {

    const val APP_DIR_NAME = "oh-my-hita"

    fun detectOs(osName: String = System.getProperty("os.name", "")): DesktopOs {
        val lower = osName.trim().lowercase()
        return when {
            // Darwin contains "win"; match the macOS names before Windows.
            "mac" in lower || "darwin" in lower -> DesktopOs.MACOS
            "win" in lower -> DesktopOs.WINDOWS
            else -> DesktopOs.LINUX
        }
    }

    fun resolveDataDir(
        osName: String = System.getProperty("os.name", ""),
        env: Map<String, String> = System.getenv(),
        userHome: String = System.getProperty("user.home", "."),
    ): Path {
        val xdg = env["XDG_DATA_HOME"]?.trim()?.takeIf { it.isNotEmpty() }
        if (xdg != null) {
            return Path.of(xdg, APP_DIR_NAME)
        }
        val home = userHome.trim().ifEmpty { "." }
        return when (detectOs(osName)) {
            DesktopOs.WINDOWS -> {
                val base = env["LOCALAPPDATA"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: env["APPDATA"]?.trim()?.takeIf { it.isNotEmpty() }
                if (base != null) {
                    Path.of(base, APP_DIR_NAME)
                } else {
                    Path.of(home, "AppData", "Local", APP_DIR_NAME)
                }
            }
            DesktopOs.MACOS -> Path.of(home, "Library", "Application Support", APP_DIR_NAME)
            DesktopOs.LINUX -> Path.of(home, ".local", "share", APP_DIR_NAME)
        }
    }

    /**
     * macOS 的常规日志放在 ~/Library/Logs/oh-my-hita；显式指定 XDG_DATA_HOME
     * 时与数据一起隔离，避免开发与 smoke 写入个人目录。
     */
    fun resolveLogDir(
        osName: String = System.getProperty("os.name", ""),
        env: Map<String, String> = System.getenv(),
        userHome: String = System.getProperty("user.home", "."),
    ): Path {
        val home = userHome.trim().ifEmpty { "." }
        if (detectOs(osName) == DesktopOs.MACOS && env["XDG_DATA_HOME"].isNullOrBlank()) {
            return Path.of(home, "Library", "Logs", APP_DIR_NAME)
        }
        return resolveDataDir(osName, env, home).resolve("logs")
    }

    fun pluginsDir(dataDir: Path): Path = dataDir.resolve("plugins")

    fun databaseFile(dataDir: Path): Path = dataDir.resolve("hita.db")

    fun configFile(dataDir: Path): Path = dataDir.resolve("desktop-config.json")
}
