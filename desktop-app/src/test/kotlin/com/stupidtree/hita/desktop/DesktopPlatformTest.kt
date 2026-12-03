package com.stupidtree.hita.desktop

import androidx.compose.ui.input.key.Key
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopOs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}
