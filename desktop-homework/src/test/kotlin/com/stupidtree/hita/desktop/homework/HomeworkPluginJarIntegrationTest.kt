package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.JarPluginLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.jar.JarFile

/**
 * 真实走 `:desktop-host` 的 [JarPluginLoader] 与 [DesktopPluginHost] 验证：
 * - `desktop-homework.jar` 符合 `DESKTOP_API_VERSION = 2` 契约且不打包宿主/Compose/Kotlin/Gson 类；
 * - 安装、注册导航/面板/日程提供者与卸载回滚全部干净无残留。
 */
class HomeworkPluginJarIntegrationTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun homeworkJarLoadsIntoDesktopHostAndUninstallsCleanly() {
        val jar = homeworkJar()
        val sha = JarPluginLoader.sha256(jar)
        val hostDir = temp.newFolder("desktop-plugins")
        val host = DesktopPluginHost(hostDir, NoopLogger)

        try {
            val plugin = host.installFromJar(jar, sha)
            assertEquals(HomeworkDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals(DESKTOP_API_VERSION, plugin.requiresApi)
            assertTrue(host.isInstalled(HomeworkDesktopPlugin.PLUGIN_ID))
            assertEquals(listOf(HomeworkDesktopPlugin.NAV_ID), host.navEntries().map { it.id })
            assertEquals(listOf(HomeworkDesktopPlugin.PANEL_ID), host.panelEntries().map { it.entry.id })

            val info = host.installedInfo().single()
            assertEquals(1, info.navCount)
            assertEquals(1, info.panelCount)
            assertEquals(1, info.agendaProviderCount)
            assertTrue(host.agendaItems().isEmpty())

            assertTrue(host.uninstall(HomeworkDesktopPlugin.PLUGIN_ID))
            assertFalse(host.isInstalled(HomeworkDesktopPlugin.PLUGIN_ID))
            assertTrue(host.navEntries().isEmpty())
            assertTrue(host.panelEntries().isEmpty())
            assertTrue(host.agendaItems().isEmpty())
            assertTrue(host.records().isEmpty())
        } finally {
            host.close()
        }
    }

    @Test
    fun homeworkJarContainsZeroBundledHostComposeKotlinOrGsonClasses() {
        val forbiddenPrefixes = listOf(
            "com/stupidtree/hita/desktop/api/",
            "com/stupidtree/hita/api/",
            "androidx/compose/",
            "org/jetbrains/compose/",
            "kotlin/",
            "com/google/gson/",
        )
        JarFile(homeworkJar()).use { jar ->
            val entries = jar.entries().asSequence().map { it.name }.toList()
            assertTrue("JAR must contain META-INF/plugin.json", "META-INF/plugin.json" in entries)
            val bundledForbidden = entries.filter { name ->
                name.endsWith(".class") && forbiddenPrefixes.any { name.startsWith(it) }
            }
            assertTrue(
                "desktop-homework.jar must not bundle host/compose/kotlin/gson classes: $bundledForbidden",
                bundledForbidden.isEmpty(),
            )
        }
    }

    private fun homeworkJar(): File {
        val path = System.getProperty("homeworkPluginJar")
            ?: error("homeworkPluginJar 未设置；应由 Gradle test 任务传入")
        return File(path).also { assertTrue("desktop-homework.jar 不存在：$path", it.isFile) }
    }

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
