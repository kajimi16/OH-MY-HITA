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
import java.time.LocalTime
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
        assertEquals(DesktopConfig.DEFAULT_WINDOW_WIDTH_DP, result.config.windowWidthDp)
        assertEquals(DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP, result.config.windowHeightDp)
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
    fun oldConfigsAndInvalidQuietHoursRemainSafe() {
        val path = temp.root.toPath().resolve("desktop-config.json")
        val store = DesktopConfigStore(path)
        Files.writeString(path, """{"reminderEnabled":true,"reminderLeadMinutes":5}""")
        assertEquals(DesktopReminderSilence(), store.load().reminderSilence)
        assertTrue(store.load().reminderEnabled)
        for ((start, end) in listOf("24:00" to "07:30", "22:30" to "", "07:30" to "07:30", "7:30" to "08:00")) {
            Files.writeString(
                path,
                """{"reminderQuietStart":"$start","reminderQuietEnd":"$end","reminderMuteWeekends":true}""",
            )
            assertEquals(DesktopReminderSilence(muteWeekends = true), store.load().reminderSilence)
        }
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
            reminderSilence = DesktopReminderSilence(LocalTime.of(22, 30), LocalTime.of(7, 30), muteWeekends = true),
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
    fun windowCoordinatesAutostartAndCustomShortcutsRoundTripAndStayBackwardsCompatible() {
        val legacyPath = temp.root.toPath().resolve("legacy-no-issue87-fields.json")
        Files.writeString(
            legacyPath,
            """
            {
              "themeMode": "dark",
              "windowWidthDp": 1000,
              "windowHeightDp": 700,
              "lastTab": 0,
              "alwaysOnTop": true,
              "compactPinMode": false
            }
            """.trimIndent(),
        )
        val legacyLoaded = DesktopConfigStore(legacyPath).loadWithStatus()
        assertNull(legacyLoaded.recoveredFromError)
        assertNull(legacyLoaded.config.windowX)
        assertNull(legacyLoaded.config.windowY)
        assertFalse(legacyLoaded.config.autostartEnabled)
        assertTrue(legacyLoaded.config.customShortcuts.isEmpty())

        val modernPath = temp.root.toPath().resolve("modern-desktop-config.json")
        val modern = DesktopConfig(
            themeMode = DesktopThemeMode.DARK,
            windowWidthDp = 1180,
            windowHeightDp = 760,
            lastTab = DesktopConfig.TAB_TODAY,
            windowX = -1440,
            windowY = 120,
            autostartEnabled = true,
            customShortcuts = mapOf(
                "PREV_WEEK" to "Alt+Left",
                "TODAY" to "Mod+T",
                "TOGGLE_SHORTCUT_HELP" to "Mod+H",
            ),
        )
        DesktopConfigStore(modernPath).save(modern)
        val reloaded = DesktopConfigStore(modernPath).loadWithStatus()
        assertNull(reloaded.recoveredFromError)
        assertEquals(modern, reloaded.config)
        assertEquals(-1440, reloaded.config.windowX)
        assertEquals(120, reloaded.config.windowY)
        assertTrue(reloaded.config.autostartEnabled)
        assertEquals("Alt+Left", reloaded.config.customShortcuts["PREV_WEEK"])
    }

    @Test
    fun windowCoordsAndCustomShortcutsAreSanitizedOnNormalization() {
        // 仅存在一半坐标时回退为 null，避免半残坐标。
        val halfX = DesktopConfig(windowX = 120, windowY = null).normalized()
        assertNull(halfX.windowX)
        assertNull(halfX.windowY)

        val halfY = DesktopConfig(windowX = null, windowY = 240).normalized()
        assertNull(halfY.windowX)
        assertNull(halfY.windowY)

        // 极端越界坐标被钳制在安全整数区间内。
        val extreme = DesktopConfig(windowX = -999999, windowY = 999999).normalized()
        assertEquals(DesktopConfig.MIN_WINDOW_COORD, extreme.windowX)
        assertEquals(DesktopConfig.MAX_WINDOW_COORD, extreme.windowY)

        // 异常快捷键映射（空键、空值、null 值、控制字符）在加载时安全过滤。
        val path = temp.root.toPath().resolve("dirty-shortcuts.json")
        Files.writeString(
            path,
            """
            {
              "customShortcuts": {
                " prev_week ": " Alt+Left ",
                "": "Mod+A",
                "NEXT_WEEK": "   ",
                "TODAY": null,
                "IMPORT_ICS": "Mod+I\nInjected"
              }
            }
            """.trimIndent(),
        )
        val loaded = DesktopConfigStore(path).loadWithStatus()
        assertNull(loaded.recoveredFromError)
        assertEquals(mapOf("PREV_WEEK" to "Alt+Left"), loaded.config.customShortcuts)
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

    @Test
    fun writeActionsConsentVersionDefaultsToZeroAndRoundTripsSafely() {
        val legacyPath = temp.root.toPath().resolve("legacy-consent.json")
        Files.writeString(legacyPath, """{"themeMode":"light"}""")
        val legacyLoaded = DesktopConfigStore(legacyPath).load()
        assertEquals(0, legacyLoaded.writeActionsConsentVersion)

        val negativePath = temp.root.toPath().resolve("negative-consent.json")
        Files.writeString(negativePath, """{"writeActionsConsentVersion":-3}""")
        assertEquals(0, DesktopConfigStore(negativePath).load().writeActionsConsentVersion)

        val consentPath = temp.root.toPath().resolve("consent.json")
        DesktopConfigStore(consentPath).save(DesktopConfig(writeActionsConsentVersion = 1))
        assertEquals(1, DesktopConfigStore(consentPath).load().writeActionsConsentVersion)

        DesktopConfigStore(consentPath).save(DesktopConfig(writeActionsConsentVersion = 0))
        assertEquals(0, DesktopConfigStore(consentPath).load().writeActionsConsentVersion)
    }

    @Test
    fun pinnedAndRecentPanelIdsRoundTripAreCappedAndStayBackwardsCompatible() {
        val legacyPath = temp.root.toPath().resolve("legacy-panels.json")
        Files.writeString(legacyPath, """{"themeMode":"light"}""")
        val legacy = DesktopConfigStore(legacyPath).load()
        assertTrue(legacy.pinnedPanelIds.isEmpty())
        assertTrue(legacy.recentPanelIds.isEmpty())

        val dirtyPath = temp.root.toPath().resolve("dirty-panels.json")
        Files.writeString(
            dirtyPath,
            """
            {
              "pinnedPanelIds": [" p1 ", "", "p1", "p2", "p3", "p4", "p5", "p6", "p7", "p8", "p9", "bad\nctrl"],
              "recentPanelIds": [null, "r1", "r2", "r2", "r3", "r4", "r5", "r6"]
            }
            """.trimIndent(),
        )
        val sanitized = DesktopConfigStore(dirtyPath).load()
        assertEquals(listOf("p1", "p2", "p3", "p4", "p5", "p6", "p7", "p8"), sanitized.pinnedPanelIds)
        assertEquals(listOf("r1", "r2", "r3", "r4", "r5"), sanitized.recentPanelIds)

        val roundTripPath = temp.root.toPath().resolve("panels.json")
        val cfg = DesktopConfig(
            pinnedPanelIds = listOf("homework.main", "score.main"),
            recentPanelIds = listOf("campus.main", "homework.main"),
        )
        DesktopConfigStore(roundTripPath).save(cfg)
        assertEquals(cfg, DesktopConfigStore(roundTripPath).load())
    }

    @Test
    fun profileFieldsRoundTripAreSanitizedAndStayBackwardsCompatible() {
        val legacyPath = temp.root.toPath().resolve("legacy-profile.json")
        Files.writeString(legacyPath, """{"themeMode":"dark"}""")
        val legacy = DesktopConfigStore(legacyPath).load()
        assertEquals("", legacy.userNickname)
        assertEquals("", legacy.userBio)
        assertEquals(0L, legacy.avatarUpdatedAtMillis)

        val dirtyPath = temp.root.toPath().resolve("dirty-profile.json")
        val longNickname = "  演示昵称\n\u0000" + "A".repeat(40) + "  "
        val longBio = "\t计算机学院\r\n" + "B".repeat(100) + " "
        val sanitizedConfig = DesktopConfig(
            userNickname = longNickname,
            userBio = longBio,
            avatarUpdatedAtMillis = -42L,
        ).normalized()
        assertEquals(DesktopConfig.MAX_USER_NICKNAME_LENGTH, sanitizedConfig.userNickname.length)
        assertFalse(sanitizedConfig.userNickname.any { it.isISOControl() })
        assertTrue(sanitizedConfig.userNickname.startsWith("演示昵称AAAA"))
        assertEquals(DesktopConfig.MAX_USER_BIO_LENGTH, sanitizedConfig.userBio.length)
        assertFalse(sanitizedConfig.userBio.any { it.isISOControl() })
        assertTrue(sanitizedConfig.userBio.startsWith("计算机学院BBBB"))
        assertEquals(0L, sanitizedConfig.avatarUpdatedAtMillis)

        DesktopConfigStore(dirtyPath).save(sanitizedConfig)
        val reloadedSanitized = DesktopConfigStore(dirtyPath).load()
        assertEquals(sanitizedConfig, reloadedSanitized)

        val roundTripPath = temp.root.toPath().resolve("profile.json")
        val expected = DesktopConfig(
            userNickname = "小哈同学",
            userBio = "2024级 · 计算机学院",
            avatarUpdatedAtMillis = 1_760_000_123_456L,
        )
        DesktopConfigStore(roundTripPath).save(expected)
        assertEquals(expected, DesktopConfigStore(roundTripPath).load())
    }
}
