package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.data.DesktopOs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class DesktopAutostartTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun windowsAutostartUsesHkcuRunViaInjectedCommandRunnerAndIsIdempotent() {
        var installedValue: String? = null
        val executedCommands = mutableListOf<List<String>>()
        val fakeRunner = DesktopCommandRunner { command ->
            executedCommands += command
            when (command.getOrNull(1)) {
                "add" -> {
                    val dataIndex = command.indexOf("/d")
                    installedValue = if (dataIndex >= 0) command.getOrNull(dataIndex + 1) else ""
                    DesktopCommandResult(exitCode = 0, output = "The operation completed successfully.")
                }
                "query" -> {
                    if (installedValue != null) {
                        DesktopCommandResult(
                            exitCode = 0,
                            output = "${DesktopAutostartManager.WINDOWS_REG_VALUE_NAME}    REG_SZ    $installedValue",
                        )
                    } else {
                        DesktopCommandResult(exitCode = 1, output = "ERROR: The system was unable to find the specified registry key or value.")
                    }
                }
                "delete" -> {
                    if (installedValue != null) {
                        installedValue = null
                        DesktopCommandResult(exitCode = 0, output = "The operation completed successfully.")
                    } else {
                        DesktopCommandResult(exitCode = 1, output = "ERROR: Not found.")
                    }
                }
                else -> DesktopCommandResult(exitCode = 1, output = "unsupported")
            }
        }

        val exePath = """C:\Program Files\OH-MY-HITA Desktop\ohmyhita-desktop.exe"""
        val manager = DesktopAutostartManager(
            os = DesktopOs.WINDOWS,
            userHome = temp.root.toPath(),
            executablePath = exePath,
            commandRunner = fakeRunner,
        )

        assertTrue(manager.availability().isSupported)
        assertFalse(manager.isEnabled())

        val enableResult = manager.enable()
        assertTrue(enableResult is AutostartResult.Success)
        assertTrue((enableResult as AutostartResult.Success).enabled)
        assertEquals(
            listOf(
                "reg",
                "add",
                DesktopAutostartManager.WINDOWS_RUN_KEY,
                "/v",
                DesktopAutostartManager.WINDOWS_REG_VALUE_NAME,
                "/t",
                "REG_SZ",
                "/d",
                "\"$exePath\"",
                "/f",
            ),
            executedCommands.last(),
        )
        assertTrue(manager.isEnabled())

        val disableFirst = manager.disable()
        assertTrue(disableFirst is AutostartResult.Success)
        assertFalse((disableFirst as AutostartResult.Success).enabled)
        assertFalse(manager.isEnabled())

        // 重复关闭应保持幂等成功，不会误发删除命令或报错。
        val commandsBeforeRepeatDisable = executedCommands.size
        val disableSecond = manager.disable()
        assertTrue(disableSecond is AutostartResult.Success)
        assertEquals(commandsBeforeRepeatDisable + 1, executedCommands.size)
        assertEquals("query", executedCommands.last()[1])
    }

    @Test
    fun windowsAutostartReportsFailureWhenRegistryCommandFails() {
        val failingRunner = DesktopCommandRunner {
            DesktopCommandResult(exitCode = 5, output = "Access denied")
        }
        val manager = DesktopAutostartManager(
            os = DesktopOs.WINDOWS,
            userHome = temp.root.toPath(),
            executablePath = """C:\Apps\ohmyhita-desktop.exe""",
            commandRunner = failingRunner,
        )

        val res = manager.enable()
        assertTrue(res is AutostartResult.Failure)
        assertTrue((res as AutostartResult.Failure).reason.contains("Access denied"))
    }

    @Test
    fun macOsAutostartWritesValidEscapedLaunchAgentPlistAndRemovesIdempotently() {
        val home = temp.newFolder("mac-home").toPath()
        val execPath = "/Applications/OH-MY-HITA & Friends.app/Contents/MacOS/ohmyhita-desktop"
        val manager = DesktopAutostartManager(
            os = DesktopOs.MACOS,
            userHome = home,
            executablePath = execPath,
        )

        val expectedPath = home.resolve("Library/LaunchAgents/io.github.kajimi16.ohmyhita.desktop.plist")
        assertEquals(expectedPath, manager.macOsPlistPath())
        assertFalse(manager.isEnabled())

        val enabled = manager.enable()
        assertTrue(enabled is AutostartResult.Success)
        assertTrue(manager.isEnabled())
        assertTrue(Files.isRegularFile(expectedPath))

        val content = Files.readString(expectedPath, Charsets.UTF_8)
        assertTrue(content.contains("<string>io.github.kajimi16.ohmyhita.desktop</string>"))
        assertTrue(content.contains("<string>/Applications/OH-MY-HITA &amp; Friends.app/Contents/MacOS/ohmyhita-desktop</string>"))
        assertTrue(content.contains("<key>RunAtLoad</key>"))
        assertTrue(content.contains("<true/>"))

        val disabled = manager.disable()
        assertTrue(disabled is AutostartResult.Success)
        assertFalse(manager.isEnabled())
        assertFalse(Files.exists(expectedPath))

        // 幂等再次关闭不抛异常。
        assertTrue(manager.disable() is AutostartResult.Success)
    }

    @Test
    fun linuxAutostartWritesValidXdgDesktopEntryAndRespectsXdgConfigHome() {
        val home = temp.newFolder("linux-home").toPath()
        val xdgConfig = temp.newFolder("xdg-config").toPath()
        val execPath = "/opt/ohmyhita/bin/ohmyhita-desktop"

        val defaultManager = DesktopAutostartManager(
            os = DesktopOs.LINUX,
            userHome = home,
            env = emptyMap(),
            executablePath = execPath,
        )
        assertEquals(
            home.resolve(".config/autostart/ohmyhita-desktop.desktop"),
            defaultManager.linuxDesktopEntryPath(),
        )

        val xdgManager = DesktopAutostartManager(
            os = DesktopOs.LINUX,
            userHome = home,
            env = mapOf("XDG_CONFIG_HOME" to xdgConfig.toString()),
            executablePath = execPath,
        )
        val expectedXdgPath = xdgConfig.resolve("autostart/ohmyhita-desktop.desktop")
        assertEquals(expectedXdgPath, xdgManager.linuxDesktopEntryPath())
        assertFalse(xdgManager.isEnabled())

        assertTrue(xdgManager.enable() is AutostartResult.Success)
        assertTrue(xdgManager.isEnabled())
        val content = Files.readString(expectedXdgPath, Charsets.UTF_8)
        assertTrue(content.contains("[Desktop Entry]"))
        assertTrue(content.contains("Type=Application"))
        assertTrue(content.contains("Name=$APP_NAME"))
        assertTrue(content.contains("Exec=\"/opt/ohmyhita/bin/ohmyhita-desktop\""))
        assertTrue(content.contains("Terminal=false"))
        assertTrue(content.contains("X-GNOME-Autostart-enabled=true"))

        assertTrue(xdgManager.disable() is AutostartResult.Success)
        assertFalse(xdgManager.isEnabled())
        assertFalse(Files.exists(expectedXdgPath))
        assertTrue(xdgManager.disable() is AutostartResult.Success)
    }

    @Test
    fun devModeWithoutPackagedExecutableDisablesAutostartGracefully() {
        val noExe = DesktopAutostartManager.detectPackagedExecutable(
            os = DesktopOs.WINDOWS,
            properties = emptyMap(),
            env = emptyMap(),
        )
        assertNull(noExe)

        var runnerCalled = false
        val manager = DesktopAutostartManager(
            os = DesktopOs.WINDOWS,
            userHome = temp.root.toPath(),
            executablePath = null,
            commandRunner = {
                runnerCalled = true
                DesktopCommandResult(0)
            },
        )
        val availability = manager.availability()
        assertTrue(availability is AutostartAvailability.Unsupported)
        val result = manager.enable()
        assertTrue(result is AutostartResult.Failure)
        assertFalse("dev mode enable must not invoke OS commands", runnerCalled)

        // 真实存在的 jpackage / AppImage 路径可被正确识别。
        val fakeExe = temp.newFile("ohmyhita-desktop.exe").toPath()
        assertNotNull(
            DesktopAutostartManager.detectPackagedExecutable(
                os = DesktopOs.WINDOWS,
                properties = mapOf("jpackage.app-path" to fakeExe.toString()),
                env = emptyMap(),
            ),
        )
        val fakeAppImage = temp.newFile("ohmyhita-desktop.AppImage").toPath()
        assertNotNull(
            DesktopAutostartManager.detectPackagedExecutable(
                os = DesktopOs.LINUX,
                properties = emptyMap(),
                env = mapOf("APPIMAGE" to fakeAppImage.toString()),
            ),
        )

        // 含控制字符的路径应被拒绝。
        val unsafeManager = DesktopAutostartManager(
            os = DesktopOs.LINUX,
            userHome = temp.root.toPath(),
            executablePath = "/opt/app\nExec=evil",
        )
        assertTrue(unsafeManager.availability() is AutostartAvailability.Unsupported)
        assertTrue(unsafeManager.enable() is AutostartResult.Failure)
    }
}
