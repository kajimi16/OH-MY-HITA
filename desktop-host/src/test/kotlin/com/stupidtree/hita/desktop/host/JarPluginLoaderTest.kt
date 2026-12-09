package com.stupidtree.hita.desktop.host

import androidx.compose.material.MaterialTheme
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import com.example.v3plugin.V3SdkTestPlugin
import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import com.stupidtree.hita.desktop.uikit.PluginUiTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    fun jarRequiringFutureApiOrBundlingHostOrComposeIsRejected() {
        val dir = temp.newFolder("plugins-v3-guard")
        val host = DesktopPluginHost(dir, NoopLogger)

        val futureApiJar = jarWithManifest(sampleJar(), manifest(requiresApi = DESKTOP_API_VERSION + 1))
        assertThrows(DesktopPluginException::class.java) { host.installFromJar(futureApiJar) }

        for (forbiddenEntry in listOf(
            "androidx/compose/runtime/BundledFake.class",
            "com/stupidtree/hita/desktop/uikit/BundledFake.class",
            "com/stupidtree/hita/desktop/kit/BundledFake.class",
        )) {
            val bundledJar = jarWithExtraEntry(
                sampleJar(),
                forbiddenEntry,
                byteArrayOf(0, 1, 2, 3),
            )
            assertThrows(DesktopPluginException::class.java) { host.installFromJar(bundledJar) }
        }
        assertTrue(host.records().isEmpty())
    }

    @Test
    fun v1AndV2JarsStillLoadCleanlyUnderV3Host() {
        for (apiVer in listOf(1, 2)) {
            val dir = temp.newFolder("plugins-compat-v$apiVer")
            val host = DesktopPluginHost(dir, NoopLogger)
            val jar = jarWithManifest(sampleJar(), manifest(requiresApi = apiVer))
            val plugin = host.installFromJar(jar)
            assertEquals(sampleId, plugin.id)
            assertTrue(host.uninstall(sampleId))
            host.close()
        }
    }

    @Test
    fun v3JarUsingHostUiKitAndPluginKitLoadsExecutesAndRendersComposeScene() {
        val dir = temp.newFolder("plugins-v3-sdk")
        val host = DesktopPluginHost(dir, NoopLogger)
        val v3Jar = packageV3SdkTestJar()

        try {
            val loaded = host.installFromJar(v3Jar, JarPluginLoader.sha256(v3Jar))
            assertEquals(V3SdkTestPlugin.PLUGIN_ID, loaded.id)
            assertEquals(DESKTOP_API_VERSION, loaded.requiresApi)
            // 插件类必须由隔离的子 URLClassLoader 加载，而 SDK 类由宿主父加载器提供
            assertNotSame(DesktopPluginHost::class.java.classLoader, loaded.javaClass.classLoader)
            assertSame(
                AtomicJsonFileStore::class.java.classLoader,
                loaded.javaClass.classLoader.loadClass(AtomicJsonFileStore::class.java.name).classLoader,
            )
            assertSame(
                PluginUiTokens::class.java.classLoader,
                loaded.javaClass.classLoader.loadClass(PluginUiTokens::class.java.name).classLoader,
            )

            assertEquals("v3-ready:7:ok:3:a=1:20****01", host.service(V3SdkTestPlugin.SERVICE_KEY))
            assertEquals(listOf("v3.nav"), host.navEntries().map { it.id })
            val panel = host.panelEntries().single { it.entry.id == V3SdkTestPlugin.PANEL_ID }
            val scene = ImageComposeScene(width = 800, height = 600) {
                MaterialTheme(colors = lightColors()) {
                    panel.entry.content()
                }
            }
            try {
                assertNotNull(scene.render())
            } finally {
                scene.close()
            }

            assertTrue(host.uninstall(V3SdkTestPlugin.PLUGIN_ID))
            assertNull(host.service(V3SdkTestPlugin.SERVICE_KEY))
            assertTrue(host.panelEntries().isEmpty())
        } finally {
            host.close()
        }
    }

    private fun packageV3SdkTestJar(): File {
        val codeSource = File(V3SdkTestPlugin::class.java.protectionDomain.codeSource.location.toURI())
        val pkgDir = File(codeSource, "com/example/v3plugin")
        assertTrue("compiled test classes missing at ${pkgDir.absolutePath}", pkgDir.isDirectory)
        val classFiles = pkgDir.listFiles { file -> file.isFile && file.name.endsWith(".class") }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue("no class files found for V3SdkTestPlugin", classFiles.isNotEmpty())

        val target = temp.newFile("v3-sdk-test-${System.nanoTime()}.jar")
        val manifestJson = manifest(
            id = V3SdkTestPlugin.PLUGIN_ID,
            entryClass = V3SdkTestPlugin::class.java.name,
            requiresApi = DESKTOP_API_VERSION,
        )
        JarOutputStream(target.outputStream()).use { output ->
            output.putNextEntry(JarEntry(JarPluginLoader.MANIFEST_PATH))
            output.write(manifestJson.toByteArray(Charsets.UTF_8))
            output.closeEntry()
            for (classFile in classFiles) {
                output.putNextEntry(JarEntry("com/example/v3plugin/${classFile.name}"))
                classFile.inputStream().use { it.copyTo(output) }
                output.closeEntry()
            }
        }
        return target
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
