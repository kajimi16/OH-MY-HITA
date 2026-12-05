package com.stupidtree.hita.desktop.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.jar.JarFile

class StandaloneSdkJarTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun independentlyBuiltPluginRegistersAndUnregistersItsPanelAndAgenda() {
        val path = System.getProperty("desktopSdkPluginJar")
        // The end-to-end SDK verifier builds this outside the host's multiproject checkout.
        assumeNotNull(path)
        val jar = File(checkNotNull(path))
        JarFile(jar).use { archive ->
            val forbidden = listOf("com/stupidtree/hita/", "android/", "androidx/", "org/jetbrains/compose/", "kotlin/")
            assertTrue(archive.entries().asSequence().none { entry -> forbidden.any(entry.name::startsWith) })
        }

        val host = DesktopPluginHost(temp.newFolder("plugins"))
        val installed = host.installFromJar(jar, JarPluginLoader.sha256(jar))
        assertEquals("com.example.hita.hello", installed.id)
        assertEquals(listOf("hello.panel"), host.panelEntries().map { it.entry.id })
        assertEquals(listOf("hello.demo"), host.agendaItems().map { it.item.id })
        assertTrue(host.uninstall(installed.id))
        assertTrue(host.panelEntries().isEmpty())
        assertTrue(host.agendaItems().isEmpty())
    }
}
