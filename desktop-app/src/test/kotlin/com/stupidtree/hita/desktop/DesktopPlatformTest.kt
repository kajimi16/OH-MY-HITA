package com.stupidtree.hita.desktop

import androidx.compose.ui.input.key.Key
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopOs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopPlatformTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun windowsPrefersYaHeiAndBoldVariant() {
        val fontDir = temp.newFolder("win-fonts")
        val regular = File(fontDir, "msyh.ttc").apply { writeText("stub-regular") }
        val bold = File(fontDir, "msyhbd.ttc").apply { writeText("stub-bold") }
        File(fontDir, "Deng.ttf").writeText("stub-deng")

        val resolved = resolveCjkFontFiles(
            osName = "Windows 11",
            env = mapOf("WINDIR" to temp.root.absolutePath),
            extraDirs = listOf(fontDir),
        )

        assertNotNull(resolved)
        assertEquals(regular, resolved!!.regular)
        assertEquals(bold, resolved.bold)
    }

    @Test
    fun windowsFallsBackToDengXianFromWinDirEnv() {
        val winDir = temp.newFolder("CustomWin")
        val fontsDir = File(winDir, "Fonts").apply { mkdirs() }
        val deng = File(fontsDir, "Deng.ttf").apply { writeText("stub-deng") }

        val resolved = resolveCjkFontFiles(
            osName = "Windows 10",
            env = mapOf("WINDIR" to winDir.absolutePath),
        )

        assertNotNull(resolved)
        assertEquals(deng, resolved!!.regular)
        assertNull(resolved.bold)
    }

    @Test
    fun missingFontsDirectoryReturnsNullGracefully() {
        val emptyRoot = temp.newFolder("empty-win")
        val resolved = resolveCjkFontFiles(
            osName = "Windows 11",
            env = mapOf("WINDIR" to emptyRoot.absolutePath),
        )
        assertNull(resolved)
    }

    @Test
    fun macPrefersPingFangAndExposesHiraginoAsFallback() {
        val first = temp.newFolder("mac-first")
        val second = temp.newFolder("mac-second")
        val hiragino = File(first, "Hiragino Sans GB.ttc").apply { writeText("stub-hiragino") }
        val regular = File(second, "PingFangSC-Regular.otf").apply { writeText("stub-pingfang") }
        val bold = File(second, "PingFangSC-Semibold.otf").apply { writeText("stub-bold") }
        assertEquals(CjkFontFiles(regular, bold),
            resolveCjkFontFiles("Darwin", emptyMap(), listOf(first, second)))
        regular.delete()
        bold.delete()
        assertEquals(CjkFontFiles(hiragino),
            resolveCjkFontFiles("Darwin", emptyMap(), listOf(first, second), useSystemDirs = false))
    }

    @Test
    fun macCommandShortcutsMatchTheirDisplayedLabels() {
        assertEquals("⌘", desktopShortcutModifier(DesktopOs.MACOS))
        assertEquals("Ctrl+", desktopShortcutModifier(DesktopOs.WINDOWS))
        org.junit.Assert.assertTrue(shortcutSummaryText(desktopShortcutModifier(DesktopOs.MACOS)).contains("⌘I"))
        assertEquals(TimetableShortcutAction.IMPORT_ICS,
            resolveShortcutAction(Key.I, false, true, false, false, DesktopConfig.TAB_TIMETABLE))
        assertEquals(TimetableShortcutAction.SWITCH_TAB_TIMETABLE,
            resolveShortcutAction(Key.One, false, true, false, false, DesktopConfig.TAB_PLUGINS))
    }

    @Test
    fun desktopWindowIconLoadsFromStagedResource() {
        val icon = loadDesktopWindowIcon()
        assertNotNull(icon)
    }

    @Test
    fun clampWindowPlacementPreservesValidPositionOnSingleAndNegativeSecondaryMonitors() {
        val primary = DesktopScreenBounds(0, 0, 1920, 1040)
        val leftSecondary = DesktopScreenBounds(-1920, 0, 1920, 1080)
        val screens = listOf(primary, leftSecondary)

        val onPrimary = clampWindowPlacement(
            savedX = 240,
            savedY = 160,
            savedWidth = 800,
            savedHeight = 600,
            screens = screens,
        )
        assertEquals(SafeWindowPlacement(240, 160, 800, 600, clamped = false, usedDefaultCenter = false), onPrimary)

        // 左侧副屏负坐标应完整保留，不误判为越界。
        val onLeftSecondary = clampWindowPlacement(
            savedX = -1500,
            savedY = 120,
            savedWidth = 900,
            savedHeight = 640,
            screens = screens,
        )
        assertEquals(
            SafeWindowPlacement(-1500, 120, 900, 640, clamped = false, usedDefaultCenter = false),
            onLeftSecondary,
        )

        // 左侧副屏边缘部分超出时仅钳制回左侧副屏内部。
        val clippedOnLeft = clampWindowPlacement(
            savedX = -2100,
            savedY = -30,
            savedWidth = 900,
            savedHeight = 640,
            screens = screens,
        )
        assertEquals(-1920, clippedOnLeft.x)
        assertEquals(0, clippedOnLeft.y)
        assertEquals(900, clippedOnLeft.width)
        assertEquals(640, clippedOnLeft.height)
        assertTrue(clippedOnLeft.clamped)
        assertFalse(clippedOnLeft.usedDefaultCenter)
    }

    @Test
    fun clampWindowPlacementFallsBackToPrimaryCenterWhenSecondaryMonitorDisconnects() {
        val primaryOnly = listOf(DesktopScreenBounds(0, 0, 1920, 1040))

        // 原窗口位于已断开的左侧副屏，完全不可见 -> 自动回退到主屏居中。
        val disconnectedLeft = clampWindowPlacement(
            savedX = -1500,
            savedY = 120,
            savedWidth = 800,
            savedHeight = 600,
            screens = primaryOnly,
        )
        assertEquals(560, disconnectedLeft.x)
        assertEquals(220, disconnectedLeft.y)
        assertEquals(800, disconnectedLeft.width)
        assertEquals(600, disconnectedLeft.height)
        assertTrue(disconnectedLeft.clamped)
        assertTrue(disconnectedLeft.usedDefaultCenter)

        // 配置被篡改到极远坐标 -> 同样回退主屏居中。
        val tampered = clampWindowPlacement(
            savedX = 9999,
            savedY = 8888,
            savedWidth = 800,
            savedHeight = 600,
            screens = primaryOnly,
        )
        assertEquals(560, tampered.x)
        assertEquals(220, tampered.y)
        assertTrue(tampered.clamped)
        assertTrue(tampered.usedDefaultCenter)
    }

    @Test
    fun clampWindowPlacementShrinksOversizedWindowAndHandlesNullOrHeadlessScreens() {
        val smallScreen = listOf(DesktopScreenBounds(0, 24, 1366, 744))
        val oversized = clampWindowPlacement(
            savedX = 100,
            savedY = 100,
            savedWidth = 2560,
            savedHeight = 1440,
            screens = smallScreen,
        )
        assertEquals(0, oversized.x)
        assertEquals(24, oversized.y)
        assertEquals(1366, oversized.width)
        assertEquals(744, oversized.height)
        assertTrue(oversized.clamped)

        // 首次启动无保存坐标 -> 保留 null 交给 Compose 居中，但尺寸仍钳制在屏幕内。
        val noSavedCoords = clampWindowPlacement(
            savedX = null,
            savedY = null,
            savedWidth = 1800,
            savedHeight = 900,
            screens = smallScreen,
        )
        assertNull(noSavedCoords.x)
        assertNull(noSavedCoords.y)
        assertEquals(1366, noSavedCoords.width)
        assertEquals(744, noSavedCoords.height)
        assertTrue(noSavedCoords.usedDefaultCenter)

        // Headless 空屏幕集合不崩溃并安全回退居中。
        val headless = clampWindowPlacement(
            savedX = 200,
            savedY = 200,
            savedWidth = 800,
            savedHeight = 600,
            screens = emptyList(),
        )
        assertNull(headless.x)
        assertNull(headless.y)
        assertEquals(800, headless.width)
        assertEquals(600, headless.height)
        assertTrue(headless.usedDefaultCenter)
    }

    @Test
    fun resolvesSemiboldAndMediumFontVariantsWhenPresent() {
        val winDir = temp.newFolder("win-sb")
        val winReg = File(winDir, "msyh.ttc").apply { writeText("stub-reg") }
        val winSb = File(winDir, "msyhsb.ttc").apply { writeText("stub-sb") }
        val winBd = File(winDir, "msyhbd.ttc").apply { writeText("stub-bd") }
        val winResolved = resolveCjkFontFiles("Windows 11", emptyMap(), listOf(winDir), useSystemDirs = false)
        assertEquals(CjkFontFiles(regular = winReg, bold = winBd, semibold = winSb), winResolved)

        val macDir = temp.newFolder("mac-med")
        val macReg = File(macDir, "PingFangSC-Regular.otf").apply { writeText("stub-reg") }
        val macMed = File(macDir, "PingFangSC-Medium.otf").apply { writeText("stub-med") }
        val macSb = File(macDir, "PingFangSC-Semibold.otf").apply { writeText("stub-sb") }
        val macResolved = resolveCjkFontFiles("Darwin", emptyMap(), listOf(macDir), useSystemDirs = false)
        assertEquals(CjkFontFiles(regular = macReg, bold = macSb, semibold = macMed), macResolved)

        val linuxDir = temp.newFolder("linux-med")
        val linuxReg = File(linuxDir, "NotoSansCJK-Regular.ttc").apply { writeText("stub-reg") }
        val linuxMed = File(linuxDir, "NotoSansCJK-Medium.ttc").apply { writeText("stub-med") }
        val linuxBd = File(linuxDir, "NotoSansCJK-Bold.ttc").apply { writeText("stub-bd") }
        val linuxResolved = resolveCjkFontFiles("Linux", emptyMap(), listOf(linuxDir), useSystemDirs = false)
        assertEquals(CjkFontFiles(regular = linuxReg, bold = linuxBd, semibold = linuxMed), linuxResolved)
    }
}
