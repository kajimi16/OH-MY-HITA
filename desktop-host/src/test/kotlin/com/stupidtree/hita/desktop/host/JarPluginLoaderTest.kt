package com.stupidtree.hita.desktop.host

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DesktopLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

class JarPluginLoaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val key = ServiceKey<String>("sample.desktop.greeting")
    private val sampleId = "com.stupidtree.hita.desktop.sample"
    private val sampleClass = "com.stupidtree.hita.desktop.sample.SampleDesktopPlugin"

    @Test
    fun sampleJarLoadsServiceAndUninstallsCleanly() {
        val dir = temp.newFolder("plugins")
        val host = DesktopPluginHost(dir, NoopLogger)
        val jar = sampleJar()
        val sha = JarPluginLoader.sha256(jar)

        val plugin = host.installFromJar(jar, sha)
        assertEquals(sampleId, plugin.id)
        assertEquals("hello from sample desktop plugin", host.service(key))
        assertTrue(host.isInstalled(sampleId))
        assertEquals(listOf("sample.greeting"), host.navEntries().map { it.id })
        assertEquals(listOf("sample.panel"), host.panelEntries().map { it.entry.id })
        assertEquals(listOf("sample.ddl.demo"), host.agendaItems().map { it.item.id })
        assertTrue(File(dir, "installed.json").isFile)
        assertTrue(File(dir, "installed.json").readText().contains(sampleId))

        assertTrue(host.uninstall(sampleId))
        assertNull(host.service(key))
        assertTrue(host.navEntries().isEmpty())
        assertTrue(host.panelEntries().isEmpty())
        assertTrue(host.agendaItems().isEmpty())
        assertTrue(host.records().isEmpty())
        assertFalse(host.isInstalled(sampleId))
    }

    @Test
    fun sampleJarDoesNotBundleHostContractsOrComposeRuntime() {
        JarFile(sampleJar()).use { jar ->
            val bundledForbidden = jar.entries().asSequence()
                .map { it.name }
                .filter { name ->
                    name.startsWith("androidx/compose/") ||
                        name.startsWith("org/jetbrains/compose/") ||
                        name.startsWith("com/stupidtree/hita/desktop/api/") ||
                        name.startsWith("com/stupidtree/hita/api/")
                }
                .toList()
            assertTrue("sample jar should not bundle host/compose classes: $bundledForbidden", bundledForbidden.isEmpty())
        }
    }

    @Test
    fun jarRequiringFutureApiOrBundlingComposeIsRejected() {
        val dir = temp.newFolder("plugins-v2-guard")
        val host = DesktopPluginHost(dir, NoopLogger)

        val futureApiJar = jarWithManifest(sampleJar(), manifest(requiresApi = 3))
        assertThrows(DesktopPluginException::class.java) { host.installFromJar(futureApiJar) }

        val bundledComposeJar = jarWithExtraEntry(
            sampleJar(),
            "androidx/compose/runtime/BundledFake.class",
            byteArrayOf(0, 1, 2, 3),
        )
        assertThrows(DesktopPluginException::class.java) { host.installFromJar(bundledComposeJar) }
        assertTrue(host.records().isEmpty())
    }

    @Test
    fun badShaFailsWithoutInstalling() {
        val dir = temp.newFolder("plugins")
        val host = DesktopPluginHost(dir, NoopLogger)

        assertThrows(DesktopPluginException::class.java) {
            host.installFromJar(sampleJar(), "0".repeat(64))
        }
        assertNull(host.service(key))
        assertTrue(host.records().isEmpty())
        assertFalse(File(dir, "installed.json").exists())
    }

    @Test
    fun invalidIdFailsWithoutInstalling() {
        val dir = temp.newFolder("plugins")
        val host = DesktopPluginHost(dir, NoopLogger)
        val jar = jarWithManifest(
            sampleJar(),
            manifest(id = "../bad", entryClass = sampleClass),
        )

        assertThrows(DesktopPluginException::class.java) { host.installFromJar(jar) }
        assertNull(host.service(key))
        assertTrue(host.records().isEmpty())
    }

    @Test
    fun missingEntryClassFailsWithoutInstalling() {
        val dir = temp.newFolder("plugins")
        val host = DesktopPluginHost(dir, NoopLogger)
        val jar = jarWithManifest(sampleJar(), manifest(entryClass = null))

        assertThrows(DesktopPluginException::class.java) { host.installFromJar(jar) }
        assertNull(host.service(key))
        assertTrue(host.records().isEmpty())
    }

    @Test
    fun entryClassNotImplementingDesktopPluginFails() {
        val dir = temp.newFolder("plugins")
        val host = DesktopPluginHost(dir, NoopLogger)
        val jar = jarWithManifest(
            sampleJar(),
            manifest(entryClass = "java.lang.String"),
        )

        assertThrows(DesktopPluginException::class.java) { host.installFromJar(jar) }
        assertNull(host.service(key))
        assertTrue(host.records().isEmpty())
    }

    @Test
    fun manifestIdMismatchFailsWithoutInstalling() {
        val dir = temp.newFolder("plugins")
        val host = DesktopPluginHost(dir, NoopLogger)
        val jar = jarWithManifest(
            sampleJar(),
            manifest(id = "com.example.other", entryClass = sampleClass),
        )

        assertThrows(DesktopPluginException::class.java) { host.installFromJar(jar) }
        assertNull(host.service(key))
        assertTrue(host.records().isEmpty())
    }

    private fun sampleJar(): File {
        val path = System.getProperty("samplePluginJar")
            ?: error("samplePluginJar 未设置；应由 Gradle test 任务传入")
        return File(path).also { assertTrue("sample jar 不存在：$path", it.isFile) }
    }

    private fun manifest(
        id: String = sampleId,
        entryClass: String? = sampleClass,
        requiresApi: Int = 2,
    ): String {
        val fields = mutableListOf(
            "\"schema\": 2",
            "\"id\": \"$id\"",
            "\"type\": \"jar\"",
            "\"name\": \"Sample\"",
            "\"version\": \"2.0.0\"",
            "\"requiresApi\": $requiresApi",
        )
        if (entryClass != null) fields += "\"entryClass\": \"$entryClass\""
        return "{ ${fields.joinToString(",")} }"
    }

    private fun jarWithExtraEntry(source: File, entryName: String, bytes: ByteArray): File {
        val target = temp.newFile("plugin-extra-${System.nanoTime()}.jar")
        JarFile(source).use { input ->
            JarOutputStream(target.outputStream()).use { output ->
                input.entries().asSequence()
                    .filter { !it.isDirectory }
                    .forEach { entry ->
                        output.putNextEntry(JarEntry(entry.name))
                        input.getInputStream(entry).use { it.copyTo(output) }
                        output.closeEntry()
                    }
                output.putNextEntry(JarEntry(entryName))
                output.write(bytes)
                output.closeEntry()
            }
        }
        return target
    }

    private fun jarWithManifest(source: File, manifestJson: String): File {
        val target = temp.newFile("plugin-${System.nanoTime()}.jar")
        JarFile(source).use { input ->
            JarOutputStream(target.outputStream()).use { output ->
                input.entries().asSequence()
                    .filter { !it.isDirectory && it.name != JarPluginLoader.MANIFEST_PATH }
                    .forEach { entry ->
                        output.putNextEntry(JarEntry(entry.name))
                        input.getInputStream(entry).use { it.copyTo(output) }
                        output.closeEntry()
                    }
                output.putNextEntry(JarEntry(JarPluginLoader.MANIFEST_PATH))
                output.write(manifestJson.toByteArray(Charsets.UTF_8))
                output.closeEntry()
            }
        }
        return target
    }

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
