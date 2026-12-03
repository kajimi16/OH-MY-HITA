package com.stupidtree.hita.desktop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

class DesktopPathsTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun detectOsMapsCommonPlatforms() {
        assertEquals(DesktopOs.WINDOWS, DesktopPaths.detectOs("Windows 11"))
        assertEquals(DesktopOs.MACOS, DesktopPaths.detectOs("Mac OS X"))
        assertEquals(DesktopOs.MACOS, DesktopPaths.detectOs(" Darwin "))
        assertEquals(DesktopOs.LINUX, DesktopPaths.detectOs("Linux"))
    }

    @Test
    fun xdgDataHomeOverridesAllPlatformsWhenNonBlank() {
        val customXdg = temp.newFolder("xdg-root").toPath().toString()
        val expected = Path.of(customXdg, DesktopPaths.APP_DIR_NAME)

        assertEquals(
            expected,
            DesktopPaths.resolveDataDir(
                osName = "Windows 11",
                env = mapOf("XDG_DATA_HOME" to "  $customXdg  ", "LOCALAPPDATA" to """C:\Ignored"""),
                userHome = """C:\Users\alice""",
            ),
        )
        assertEquals(
            expected,
            DesktopPaths.resolveDataDir(
                osName = "Linux",
                env = mapOf("XDG_DATA_HOME" to customXdg),
                userHome = "/home/alice",
            ),
        )
        assertEquals(
            expected,
            DesktopPaths.resolveDataDir(
                osName = "Mac OS X",
                env = mapOf("XDG_DATA_HOME" to customXdg),
                userHome = "/Users/alice",
            ),
        )
    }

    @Test
    fun windowsPrefersLocalAppDataThenAppDataThenUserHomeFallback() {
        val localAppData = DesktopPaths.resolveDataDir(
            osName = "Windows 11",
            env = mapOf(
                "XDG_DATA_HOME" to "   ",
                "LOCALAPPDATA" to """C:\Users\stu\AppData\Local""",
                "APPDATA" to """C:\Users\stu\AppData\Roaming""",
            ),
            userHome = """C:\Users\stu""",
        )
        assertEquals(Path.of("""C:\Users\stu\AppData\Local""", DesktopPaths.APP_DIR_NAME), localAppData)

        val roamingFallback = DesktopPaths.resolveDataDir(
            osName = "Windows 10",
            env = mapOf(
                "LOCALAPPDATA" to "",
                "APPDATA" to """C:\Users\stu\AppData\Roaming""",
            ),
            userHome = """C:\Users\stu""",
        )
        assertEquals(Path.of("""C:\Users\stu\AppData\Roaming""", DesktopPaths.APP_DIR_NAME), roamingFallback)

        val homeFallback = DesktopPaths.resolveDataDir(
            osName = "Windows 11",
            env = emptyMap(),
            userHome = """C:\Users\stu""",
        )
        assertEquals(Path.of("""C:\Users\stu""", "AppData", "Local", DesktopPaths.APP_DIR_NAME), homeFallback)
    }

    @Test
    fun linuxAndMacUsePlatformStandardDirectories() {
        val linux = DesktopPaths.resolveDataDir(
            osName = "Linux",
            env = emptyMap(),
            userHome = "/home/stu",
        )
        assertEquals(Path.of("/home/stu", ".local", "share", DesktopPaths.APP_DIR_NAME), linux)

        val mac = DesktopPaths.resolveDataDir(
            osName = "Mac OS X",
            env = emptyMap(),
            userHome = "/Users/stu",
        )
        assertEquals(Path.of("/Users/stu", "Library", "Application Support", DesktopPaths.APP_DIR_NAME), mac)
    }

    @Test
    fun macDataAndLogsUseLibraryDirectoriesUnlessIsolated() {
        val home = temp.newFolder("mac-home").toPath()
        val isolated = temp.newFolder("isolated").toPath()
        val homeName = home.toString()
        assertEquals(home.resolve("Library/Application Support/oh-my-hita"),
            DesktopPaths.resolveDataDir("Darwin", emptyMap(), homeName))
        assertEquals(home.resolve("Library/Logs/oh-my-hita"),
            DesktopPaths.resolveLogDir("Darwin", mapOf("XDG_DATA_HOME" to " "), homeName))
        assertEquals(isolated.resolve("oh-my-hita/logs"),
            DesktopPaths.resolveLogDir("Darwin", mapOf("XDG_DATA_HOME" to isolated.toString()), homeName))
    }

    @Test
    fun resolvedDirectoryAndChildPathsAreWritable() {
        val base = temp.newFolder("win-local-appdata").toPath()
        val dataDir = DesktopPaths.resolveDataDir(
            osName = "Windows 11",
            env = mapOf("LOCALAPPDATA" to base.toString()),
            userHome = base.toString(),
        )
        Files.createDirectories(dataDir)
        val configPath = DesktopPaths.configFile(dataDir)
        val dbPath = DesktopPaths.databaseFile(dataDir)
        val pluginsPath = DesktopPaths.pluginsDir(dataDir)

        assertEquals(dataDir.resolve("desktop-config.json"), configPath)
        assertEquals(dataDir.resolve("hita.db"), dbPath)
        assertEquals(dataDir.resolve("plugins"), pluginsPath)

        Files.writeString(configPath, "{}")
        assertTrue(Files.isRegularFile(configPath))
    }
}
