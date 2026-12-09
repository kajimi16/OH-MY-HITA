package com.stupidtree.hita.desktop.campus

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.JarPluginLoader
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.jar.JarFile

class CampusHostTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun isolatedJarRegistersRendersAndUninstallsWithoutHostDependencies() {
        val jar = File(System.getProperty("campusPluginJar"))
        JarFile(jar).use { file ->
            val forbidden = file.entries().asSequence().filter { entry ->
                listOf(
                    "android/",
                    "androidx/",
                    "kotlin/",
                    "kotlinx/",
                    "com/google/gson/",
                    "com/stupidtree/hita/desktop/api/",
                    "com/stupidtree/hita/desktop/uikit/",
                    "com/stupidtree/hita/desktop/kit/",
                ).any(entry.name::startsWith)
            }.toList()
            assertTrue(forbidden.isEmpty())
        }
        val host = DesktopPluginHost(tmp.newFolder(), SilentLogger)
        try {
            val loaded = host.installFromJar(jar, JarPluginLoader.sha256(jar))
            assertEquals("com.stupidtree.hita.desktop.campus", loaded.id)
            assertEquals(3, loaded.requiresApi)
            val entry = host.panelEntries().single().entry
            assertEquals("校园服务", entry.title)
            for (colors in listOf(lightColors(), darkColors())) {
                val scene = ImageComposeScene(width = 1000, height = 700) {
                    MaterialTheme(colors = colors) { entry.content() }
                }
                try { assertNotNull(scene.render()) } finally { scene.close() }
            }
            assertTrue(host.uninstall(loaded.id))
            assertTrue(host.panelEntries().isEmpty())
            assertTrue(host.records().isEmpty())
        } finally {
            host.close()
        }
    }
}

private object SilentLogger : DesktopLogger {
    override fun info(message: String) = Unit
    override fun warn(message: String, error: Throwable?) = Unit
    override fun error(message: String, error: Throwable?) = Unit
}
