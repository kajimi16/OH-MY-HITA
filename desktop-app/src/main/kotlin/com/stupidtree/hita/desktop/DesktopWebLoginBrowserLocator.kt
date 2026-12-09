package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryFlag
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** 探测到的系统 Chromium/Edge 浏览器可执行文件。 */
internal data class DetectedBrowser(
    val name: String,
    val executable: Path,
)

/**
 * 定位系统已安装的 Edge / Chrome / Chromium。
 *
 * 绝不捆绑浏览器二进制，也不读取日常浏览器用户数据目录。
 */
internal object ChromiumBrowserLocator {
    private const val OVERRIDE_ENV = "HITA_DESKTOP_BROWSER_PATH"

    fun locate(
        os: DesktopOs = DesktopPaths.detectOs(),
        env: Map<String, String> = System.getenv(),
        extraCandidates: List<DetectedBrowser> = emptyList(),
    ): DetectedBrowser? {
        val overridePath = env[OVERRIDE_ENV]?.trim()?.takeIf { it.isNotEmpty() }
        if (overridePath != null) {
            val path = Path.of(overridePath)
            if (isUsableExecutable(path, os)) {
                return DetectedBrowser(name = friendlyName(path.fileName.toString()), executable = path)
            }
        }
        for (candidate in extraCandidates) {
            if (isUsableExecutable(candidate.executable, os)) return candidate
        }
        for (candidate in defaultCandidates(os, env)) {
            if (isUsableExecutable(candidate.executable, os)) return candidate
        }
        return null
    }

    internal fun defaultCandidates(os: DesktopOs, env: Map<String, String>): List<DetectedBrowser> = when (os) {
        DesktopOs.WINDOWS -> {
            val roots = listOfNotNull(
                env["ProgramFiles(x86)"]?.takeIf { it.isNotBlank() },
                env["ProgramFiles"]?.takeIf { it.isNotBlank() },
                env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() },
            ).distinct()
            buildList {
                for (root in roots) {
                    add(DetectedBrowser("Microsoft Edge", Path.of(root, "Microsoft", "Edge", "Application", "msedge.exe")))
                }
                for (root in roots) {
                    add(DetectedBrowser("Google Chrome", Path.of(root, "Google", "Chrome", "Application", "chrome.exe")))
                }
                for (root in roots) {
                    add(DetectedBrowser("Brave", Path.of(root, "BraveSoftware", "Brave-Browser", "Application", "brave.exe")))
                }
            }
        }

        DesktopOs.MACOS -> listOf(
            DetectedBrowser("Microsoft Edge", Path.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge")),
            DetectedBrowser("Google Chrome", Path.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")),
            DetectedBrowser("Chromium", Path.of("/Applications/Chromium.app/Contents/MacOS/Chromium")),
            DetectedBrowser("Brave", Path.of("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser")),
        )

        DesktopOs.LINUX -> {
            val binaries = listOf(
                "microsoft-edge" to "Microsoft Edge",
                "microsoft-edge-stable" to "Microsoft Edge",
                "google-chrome" to "Google Chrome",
                "google-chrome-stable" to "Google Chrome",
                "chromium" to "Chromium",
                "chromium-browser" to "Chromium",
                "brave-browser" to "Brave",
            )
            val pathDirs = env["PATH"]?.split(':')?.filter { it.isNotBlank() }.orEmpty()
            val fixedDirs = listOf("/usr/bin", "/usr/local/bin", "/snap/bin")
            val dirs = (pathDirs + fixedDirs).distinct()
            buildList {
                for ((bin, displayName) in binaries) {
                    for (dir in dirs) {
                        add(DetectedBrowser(displayName, Path.of(dir, bin)))
                    }
                }
            }
        }
    }

    private fun isUsableExecutable(path: Path, os: DesktopOs): Boolean {
        if (!Files.isRegularFile(path)) return false
        return os == DesktopOs.WINDOWS || Files.isExecutable(path)
    }

    private fun friendlyName(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            "edge" in lower -> "Microsoft Edge"
            "chrome" in lower -> "Google Chrome"
            "chromium" in lower -> "Chromium"
            "brave" in lower -> "Brave"
            else -> fileName
        }
    }
}

/** 隔离浏览器配置目录、命令行参数与子进程生命周期管理。 */
internal object WebLoginProfileFs {

    private val TRANSIENT_PROFILE_FILES = setOf(
        "DevToolsActivePort",
        "SingletonLock",
        "SingletonSocket",
        "SingletonCookie",
    )

    fun hasPersistedProfileData(dir: Path): Boolean {
        return try {
            if (!Files.isDirectory(dir)) return false
            Files.list(dir).use { stream ->
                stream.anyMatch { entry -> entry.fileName?.toString() !in TRANSIENT_PROFILE_FILES }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    fun ensureOwnerRestrictedProfileDir(dir: Path, logger: DesktopLogger): Boolean {
        return try {
            Files.createDirectories(dir)
            val posixView = Files.getFileAttributeView(dir, PosixFileAttributeView::class.java)
            if (posixView != null) {
                try {
                    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Exception) {
                    SafeLog.warn(logger, "failed to set POSIX 0700 on shared profile dir", err)
                }
            } else {
                val aclView = Files.getFileAttributeView(dir, AclFileAttributeView::class.java)
                if (aclView != null) {
                    try {
                        val owner = Files.getOwner(dir)
                        val entry = AclEntry.newBuilder()
                            .setType(AclEntryType.ALLOW)
                            .setPrincipal(owner)
                            .setPermissions(EnumSet.allOf(AclEntryPermission::class.java))
                            .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                            .build()
                        aclView.acl = listOf(entry)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (err: Exception) {
                        SafeLog.warn(logger, "failed to restrict Windows ACL on shared profile dir", err)
                    }
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (err: Exception) {
            SafeLog.warn(logger, "web login shared profile dir create failed", err)
            false
        }
    }

    fun buildLaunchCommand(
        browser: DetectedBrowser,
        request: DesktopWebLoginRequest,
        profileDir: Path,
        headless: Boolean,
        extraLaunchArgs: List<String>,
    ): List<String> = buildList {
        val useHeadlessUrlArg = headless || extraLaunchArgs.any { it.startsWith("--headless") }
        add(browser.executable.toString())
        if (headless) {
            if (extraLaunchArgs.none { it.startsWith("--headless") }) {
                add("--headless=new")
            }
            if ("--disable-gpu" !in extraLaunchArgs) {
                add("--disable-gpu")
            }
        }
        if (!useHeadlessUrlArg) {
            add("--app=${request.entryUrl}")
            add("--window-size=${request.windowWidth.coerceIn(640, 1600)},${request.windowHeight.coerceIn(480, 1200)}")
        }
        add("--user-data-dir=${profileDir.toAbsolutePath()}")
        add("--remote-debugging-port=0")
        add("--no-first-run")
        add("--no-default-browser-check")
        add("--disable-sync")
        add("--disable-extensions")
        add("--disable-default-apps")
        add("--disable-features=msEdgeFRE,msEdgeAccountConsistency")
        addAll(extraLaunchArgs)
        if (useHeadlessUrlArg) {
            add(request.entryUrl)
        }
    }

    fun waitForProfileUnlock(profileDir: Path, timeoutMillis: Long = 2_500L) {
        val lockFiles = listOf("lockfile", "SingletonLock", "SingletonSocket", "SingletonCookie")
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        while (System.nanoTime() < deadlineNanos) {
            var anyLocked = false
            for (name in lockFiles) {
                val path = profileDir.resolve(name)
                if (!Files.exists(path)) continue
                val removed = try {
                    Files.deleteIfExists(path)
                    true
                } catch (_: Exception) {
                    false
                }
                if (!removed) {
                    anyLocked = true
                }
            }
            if (!anyLocked) return
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    fun destroyProcessTree(process: Process) {
        val descendants = try {
            process.toHandle().descendants().toList()
        } catch (_: Exception) {
            emptyList()
        }
        for (child in descendants) {
            try {
                child.destroyForcibly()
            } catch (_: Exception) {
                // 忽略已退出子进程
            }
        }
        try {
            if (process.isAlive) {
                process.destroyForcibly()
                process.waitFor(1_500L, TimeUnit.MILLISECONDS)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            // 忽略进程清理末态异常
        }
        val waitDeadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1_000L)
        for (child in descendants) {
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(waitDeadlineNanos - System.nanoTime())
            if (remainingMs <= 0) break
            try {
                if (child.isAlive) {
                    child.onExit().get(remainingMs, TimeUnit.MILLISECONDS)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            } catch (_: Exception) {
                // 忽略子进程退出等待超时或末态异常
            }
        }
    }

    fun deleteDirectoryWithRetry(dir: Path) {
        val maxAttempts = 20
        repeat(maxAttempts) { attempt ->
            val deletedAll = try {
                if (!Files.exists(dir)) return
                Files.walk(dir).use { stream ->
                    stream.sorted(Comparator.reverseOrder()).forEach { path ->
                        try {
                            Files.deleteIfExists(path)
                        } catch (_: Exception) {
                            // 锁文件释放可能稍有延迟，由外层重试处理
                        }
                    }
                }
                !Files.exists(dir)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (deletedAll) return
            if (attempt < maxAttempts - 1) {
                try {
                    Thread.sleep(250)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
    }
}
