package com.stupidtree.hita.desktop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DesktopConfigStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun missingFileReturnsDefaults() {
        val path = temp.root.toPath().resolve("nested/desktop-config.json")
        val result = DesktopConfigStore(path).loadWithStatus()

        assertNull(result.recoveredFromError)
        assertEquals(DesktopConfig(), result.config)
        assertEquals(DesktopThemeMode.LIGHT, result.config.themeMode)
        assertEquals(800, result.config.windowWidthDp)
        assertEquals(600, result.config.windowHeightDp)
        assertEquals(DesktopConfig.TAB_TIMETABLE, result.config.lastTab)
        assertEquals(DesktopConfig.DEFAULT_MARKET_INDEX_URL, result.config.marketIndexUrl)
        assertFalse(result.config.alwaysOnTop)
        assertFalse(result.config.compactPinMode)
    }

    @Test
    fun blankFileReturnsDefaultsWithoutBackup() {
        val dir = temp.newFolder("blank").toPath()
        val path = dir.resolve("desktop-config.json")
        Files.writeString(path, "   \n\t ")

        val result = DesktopConfigStore(path).loadWithStatus()

        assertNull(result.recoveredFromError)
        assertEquals(DesktopConfig(), result.config)
        assertTrue(Files.isRegularFile(path))
    }

    @Test
    fun saveAndReloadPersistsAppearanceWindowAndReminderSettings() {
        val path = temp.root.toPath().resolve("config/oh-my-hita/desktop-config.json")
        val expected = DesktopConfig(
            themeMode = DesktopThemeMode.DARK,
            windowWidthDp = 1280,
            windowHeightDp = 760,
            lastTab = DesktopConfig.TAB_PLUGINS,
            closeToTray = true,
            reminderEnabled = true,
            reminderLeadMinutes = 5,
        )

        DesktopConfigStore(path).save(expected)
        val loaded = DesktopConfigStore(path).load()

        assertTrue(Files.isRegularFile(path))
        assertEquals(expected, loaded)
    }

    @Test
    fun todayTabRoundTripsAndOutOfRangeNormalizesToDefault() {
        val path = temp.root.toPath().resolve("today-tab.json")
        val todayConfig = DesktopConfig(lastTab = DesktopConfig.TAB_TODAY)
        DesktopConfigStore(path).save(todayConfig)
        assertEquals(DesktopConfig.TAB_TODAY, DesktopConfigStore(path).load().lastTab)

        assertEquals(DesktopConfig.TAB_TIMETABLE, DesktopConfig(lastTab = 3).normalized().lastTab)
        assertEquals(DesktopConfig.TAB_TIMETABLE, DesktopConfig(lastTab = -1).normalized().lastTab)
    }

    @Test
    fun partialAndCaseInsensitiveJsonFieldsAreHandledSafely() {
        val path = temp.root.toPath().resolve("partial.json")
        Files.writeString(
            path,
            """
            {
              "themeMode": "DARK",
              "windowWidthDp": 1024
            }
            """.trimIndent(),
        )

        val loaded = DesktopConfigStore(path).load()

        assertEquals(DesktopThemeMode.DARK, loaded.themeMode)
        assertEquals(1024, loaded.windowWidthDp)
        assertEquals(DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP, loaded.windowHeightDp)
        assertEquals(DesktopConfig.TAB_TIMETABLE, loaded.lastTab)
        assertFalse(loaded.closeToTray)
        assertFalse(loaded.reminderEnabled)
        assertEquals(10, loaded.reminderLeadMinutes)
        assertEquals(DesktopConfig.DEFAULT_MARKET_INDEX_URL, loaded.marketIndexUrl)
        assertFalse(loaded.alwaysOnTop)
        assertFalse(loaded.compactPinMode)
    }

    @Test
    fun alwaysOnTopAndCompactPinModeRoundTripAndStayCompatibleWithLegacyJson() {
        val legacyPath = temp.root.toPath().resolve("legacy-desktop-config.json")
        Files.writeString(
            legacyPath,
            """
            {
              "themeMode": "light",
              "windowWidthDp": 960,
              "windowHeightDp": 640,
              "lastTab": 2,
              "closeToTray": true,
              "reminderEnabled": true,
              "reminderLeadMinutes": 15,
              "marketIndexUrl": "https://example.org/index.json"
            }
            """.trimIndent(),
        )
        val legacyResult = DesktopConfigStore(legacyPath).loadWithStatus()
        assertNull(legacyResult.recoveredFromError)
        assertFalse(legacyResult.config.alwaysOnTop)
        assertFalse(legacyResult.config.compactPinMode)
        assertEquals(960, legacyResult.config.windowWidthDp)
        assertEquals(640, legacyResult.config.windowHeightDp)
        assertEquals(DesktopConfig.TAB_TODAY, legacyResult.config.lastTab)

        val pinPath = temp.root.toPath().resolve("pin-desktop-config.json")
        val pinnedCompact = DesktopConfig(
            themeMode = DesktopThemeMode.DARK,
            windowWidthDp = 1120,
            windowHeightDp = 720,
            lastTab = DesktopConfig.TAB_TODAY,
            alwaysOnTop = true,
            compactPinMode = true,
        )
        DesktopConfigStore(pinPath).save(pinnedCompact)
        val reloaded = DesktopConfigStore(pinPath).loadWithStatus()
        assertNull(reloaded.recoveredFromError)
        assertEquals(pinnedCompact, reloaded.config)
        assertTrue(reloaded.config.alwaysOnTop)
        assertTrue(reloaded.config.compactPinMode)

        val pinnedNormal = pinnedCompact.copy(compactPinMode = false)
        DesktopConfigStore(pinPath).save(pinnedNormal)
        val reloadedNormal = DesktopConfigStore(pinPath).load()
        assertTrue(reloadedNormal.alwaysOnTop)
        assertFalse(reloadedNormal.compactPinMode)
    }

    @Test
    fun marketIndexUrlRoundTripsAndNormalizesUnsupportedValues() {
        val path = temp.root.toPath().resolve("market-url.json")
        val customHttps = "https://example.org/registry/index.json"
        DesktopConfigStore(path).save(DesktopConfig(marketIndexUrl = "  $customHttps  "))
        assertEquals(customHttps, DesktopConfigStore(path).load().marketIndexUrl)

        val localFixture = "file:///tmp/oh-my-hita/index.json"
        DesktopConfigStore(path).save(DesktopConfig(marketIndexUrl = localFixture))
        assertEquals(localFixture, DesktopConfigStore(path).load().marketIndexUrl)

        assertEquals(
            DesktopConfig.DEFAULT_MARKET_INDEX_URL,
            DesktopConfig(marketIndexUrl = "   ").normalized().marketIndexUrl,
        )
        assertEquals(
            DesktopConfig.DEFAULT_MARKET_INDEX_URL,
            DesktopConfig(marketIndexUrl = "javascript:alert(1)").normalized().marketIndexUrl,
        )
        assertEquals(
            DesktopConfig.DEFAULT_MARKET_INDEX_URL,
            DesktopConfig(marketIndexUrl = "not-a-url").normalized().marketIndexUrl,
        )
    }

    @Test
    fun invalidValuesAreNormalizedToSafeBounds() {
        val path = temp.root.toPath().resolve("bounds.json")
        Files.writeString(
            path,
            """
            {
              "themeMode": "neon-unknown",
              "windowWidthDp": 120,
              "windowHeightDp": -50,
              "lastTab": 99,
              "reminderLeadMinutes": 999
            }
            """.trimIndent(),
        )

        val loaded = DesktopConfigStore(path).load()

        assertEquals(DesktopThemeMode.LIGHT, loaded.themeMode)
        assertEquals(DesktopConfig.MIN_WINDOW_WIDTH_DP, loaded.windowWidthDp)
        assertEquals(DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP, loaded.windowHeightDp)
        assertEquals(DesktopConfig.TAB_TIMETABLE, loaded.lastTab)
        assertEquals(10, loaded.reminderLeadMinutes)

        DesktopConfigStore(path).save(
            DesktopConfig(
                themeMode = DesktopThemeMode.DARK,
                windowWidthDp = 99999,
                windowHeightDp = 0,
                lastTab = -3,
            ),
        )
        val reloaded = DesktopConfigStore(path).load()
        assertEquals(DesktopThemeMode.DARK, reloaded.themeMode)
        assertEquals(DesktopConfig.MAX_WINDOW_WIDTH_DP, reloaded.windowWidthDp)
        assertEquals(DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP, reloaded.windowHeightDp)
        assertEquals(DesktopConfig.TAB_TIMETABLE, reloaded.lastTab)
    }

    @Test
    fun corruptJsonIsBackedUpAndFallsBackToDefaults() {
        val dir = temp.newFolder("corrupt").toPath()
        val path = dir.resolve("desktop-config.json")
        Files.writeString(path, "{broken-json")

        val result = DesktopConfigStore(path).loadWithStatus()

        assertNotNull(result.recoveredFromError)
        assertEquals(DesktopConfig(), result.config)
        assertFalse(Files.exists(path))
        val backups = Files.list(dir).use { stream ->
            stream.filter { it.fileName.toString().startsWith("desktop-config.json.corrupt-") }.toList()
        }
        assertEquals(1, backups.size)
        assertEquals("{broken-json", Files.readString(backups.first()))
    }

    @Test
    fun concurrentWritesUseUniqueTempFilesAndLeaveValidJson() {
        val dir = temp.newFolder("concurrent").toPath()
        val path = dir.resolve("desktop-config.json")
        val store = DesktopConfigStore(path)
        val threads = 8
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(threads)
        try {
            val futures = (0 until threads).map { index ->
                executor.submit<Unit> {
                    start.await(5, TimeUnit.SECONDS)
                    store.save(
                        DesktopConfig(
                            themeMode = if (index % 2 == 0) DesktopThemeMode.LIGHT else DesktopThemeMode.DARK,
                            windowWidthDp = 800 + index * 20,
                            windowHeightDp = 600 + index * 10,
                            lastTab = index % 2,
                        ),
                    )
                }
            }
            start.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }

            val loaded = store.load()
            assertTrue(loaded.windowWidthDp in 800..940)
            assertTrue(loaded.windowHeightDp in 600..670)
            assertTrue(loaded.lastTab in DesktopConfig.VALID_TAB_RANGE)
            val tempFiles: List<Path> = Files.list(dir).use { stream ->
                stream.filter {
                    val name = it.fileName.toString()
                    name.startsWith("desktop-config.json.") && name.endsWith(".tmp")
                }.toList()
            }
            assertTrue(tempFiles.isEmpty())
        } finally {
            executor.shutdownNow()
        }
    }
}
