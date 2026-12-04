package com.stupidtree.hita.kernel

import com.stupidtree.hita.api.HITA_API_VERSION
import com.stupidtree.hita.api.Plugin
import com.stupidtree.hita.api.PluginContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DexClassLoaderRegistryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    class SampleTestPlugin : Plugin {
        override val id: String = "test.runtime.plugin"
        override val displayName: String = "Test Runtime Plugin"
        override val requiresApi: Int = HITA_API_VERSION
        override fun install(ctx: PluginContext) = Unit
    }

    class NotAPlugin

    private class CloseableTestClassLoader(
        parent: ClassLoader = DexClassLoaderRegistryTest::class.java.classLoader!!,
    ) : ClassLoader(parent), AutoCloseable {
        var closeCount: Int = 0
            private set

        override fun close() {
            closeCount++
        }
    }

    private class NonCloseableTestClassLoader(
        parent: ClassLoader = DexClassLoaderRegistryTest::class.java.classLoader!!,
    ) : ClassLoader(parent)

    @Test
    fun prepareReadOnlyCodeFileMarksWritableFileReadOnly() {
        val dex = tmp.newFile("writable.dex").apply { writeText("dex-bytes") }
        try {
            assertTrue(dex.canWrite())
            val isReadOnly = DexClassLoaderRegistry.prepareReadOnlyCodeFile(dex)
            assertTrue(isReadOnly)
            assertFalse(dex.canWrite())
        } finally {
            dex.setWritable(true)
        }
    }

    @Test
    fun requireReadOnlyCodeFileRejectsStillWritableFileOnAndroid14To16() {
        val realFile = tmp.newFile("stuck-writable.dex").apply { writeText("dex-bytes") }
        val stubbornWritable = object : File(realFile.absolutePath) {
            override fun isFile(): Boolean = true
            override fun canWrite(): Boolean = true
            override fun setReadOnly(): Boolean = false
        }

        val error = assertThrows(IllegalStateException::class.java) {
            DexClassLoaderRegistry.requireReadOnlyCodeFile(stubbornWritable, sdkInt = 36)
        }
        assertTrue(error.message.orEmpty().contains("只读"))

        val warnings = mutableListOf<String>()
        DexClassLoaderRegistry.requireReadOnlyCodeFile(
            stubbornWritable,
            sdkInt = 33,
            logger = { msg, _ -> warnings += msg },
        )
        assertEquals(1, warnings.size)
    }

    @Test
    fun acquireReusesLoaderForSamePluginPathAndSha256() {
        val dex = tmp.newFile("reused.dex").apply { writeText("v1") }
        try {
            var createdCount = 0
            val registry = DexClassLoaderRegistry(
                loaderFactory = { file, _, parent, _ ->
                    assertFalse("codeFile must be read-only before ClassLoader creation", file.canWrite())
                    createdCount++
                    CloseableTestClassLoader(parent)
                },
            )
            val sha = PluginLoader.sha256(dex)
            val parent = javaClass.classLoader!!

            val first = registry.acquire("ui.demo", dex, sha, tmp.newFolder("oat1"), parent, sdkInt = 36)
            val second = registry.acquire("ui.demo", dex, sha, tmp.newFolder("oat2"), parent, sdkInt = 36)

            assertFalse(first.reused)
            assertTrue(second.reused)
            assertSame(first.classLoader, second.classLoader)
            assertEquals(1, createdCount)
            assertEquals(1, registry.activeCount())
            assertEquals(0, registry.retiredCount())
        } finally {
            dex.setWritable(true)
        }
    }

    @Test
    fun acquireClosesPreviousCloseableLoaderOnUpgrade() {
        val dex = tmp.newFile("upgrade.dex").apply { writeText("v1") }
        try {
            val created = mutableListOf<CloseableTestClassLoader>()
            val registry = DexClassLoaderRegistry(
                loaderFactory = { _, _, parent, _ ->
                    CloseableTestClassLoader(parent).also { created += it }
                },
            )
            val parent = javaClass.classLoader!!

            val v1 = registry.acquire("ui.demo", dex, "sha-v1", null, parent, sdkInt = 36)
            val v2 = registry.acquire("ui.demo", dex, "sha-v2", null, parent, sdkInt = 36)

            assertFalse(v2.reused)
            assertEquals(2, created.size)
            assertEquals(1, created[0].closeCount)
            assertEquals(0, created[1].closeCount)
            assertSame(created[1], v2.classLoader)
            assertEquals(1, registry.activeCount())
            assertEquals(0, registry.retiredCount())
            assertTrue(v1.classLoader !== v2.classLoader)
        } finally {
            dex.setWritable(true)
        }
    }

    @Test
    fun nonCloseableLoaderIsBoundedRetainedOnReleaseToAvoidFinalizeChurn() {
        val dex = tmp.newFile("non-closeable.dex").apply { writeText("dex") }
        try {
            val registry = DexClassLoaderRegistry(
                loaderFactory = { _, _, parent, _ -> NonCloseableTestClassLoader(parent) },
                maxRetiredRetained = 2,
            )
            val parent = javaClass.classLoader!!

            registry.acquire("p", dex, "sha-1", null, parent, sdkInt = 36)
            registry.acquire("p", dex, "sha-2", null, parent, sdkInt = 36)
            assertEquals(1, registry.retiredCount())

            registry.acquire("p", dex, "sha-3", null, parent, sdkInt = 36)
            assertEquals(2, registry.retiredCount())

            registry.release("p")
            assertEquals(0, registry.activeCount())
            assertEquals(2, registry.retiredCount())
        } finally {
            dex.setWritable(true)
        }
    }

    @Test
    fun pluginLoaderMarksDexReadOnlyAndClosesLoaderOnHostUninstall() {
        val dex = tmp.newFile("sample.dex").apply { writeText("fake-dex") }
        try {
            val created = mutableListOf<CloseableTestClassLoader>()
            var sawReadOnlyAtCreate = false
            val registry = DexClassLoaderRegistry(
                loaderFactory = { file, _, parent, _ ->
                    sawReadOnlyAtCreate = !file.canWrite()
                    CloseableTestClassLoader(parent).also { created += it }
                },
            )
            val host = PluginHost(tmp.newFolder("plugins"))
            val loader = PluginLoader(
                host = host,
                hostClassLoader = javaClass.classLoader!!,
                classLoaderRegistry = registry,
            )

            val plugin = loader.loadAndInstall(
                dexFile = dex,
                entryClassName = SampleTestPlugin::class.java.name,
                optimizedDir = tmp.newFolder("opt"),
                meta = PluginArtifactMeta("test.runtime.plugin", requiresApi = HITA_API_VERSION),
                sdkInt = 36,
            )

            assertTrue(sawReadOnlyAtCreate)
            assertFalse(dex.canWrite())
            assertTrue(host.isInstalled(plugin.id))
            assertTrue(registry.isActive(plugin.id))
            assertEquals(1, created.size)
            assertEquals(0, created[0].closeCount)

            host.uninstall(plugin.id)

            assertFalse(host.isInstalled(plugin.id))
            assertFalse(registry.isActive(plugin.id))
            assertEquals(1, created[0].closeCount)
        } finally {
            dex.setWritable(true)
        }
    }

    @Test
    fun pluginLoaderReleasesAndClosesLoaderOnClassNotFoundOrBadEntryType() {
        val dex = tmp.newFile("broken.dex").apply { writeText("broken-dex") }
        try {
            val created = mutableListOf<CloseableTestClassLoader>()
            val registry = DexClassLoaderRegistry(
                loaderFactory = { _, _, parent, _ ->
                    CloseableTestClassLoader(parent).also { created += it }
                },
            )
            val host = PluginHost(tmp.newFolder("plugins-broken"))
            val loader = PluginLoader(
                host = host,
                hostClassLoader = javaClass.classLoader!!,
                classLoaderRegistry = registry,
            )

            assertThrows(IllegalStateException::class.java) {
                loader.loadAndInstall(
                    dexFile = dex,
                    entryClassName = "com.example.DoesNotExistPlugin",
                    optimizedDir = tmp.newFolder("opt-missing"),
                    meta = PluginArtifactMeta("missing.entry", requiresApi = HITA_API_VERSION),
                    sdkInt = 36,
                )
            }
            assertEquals(0, registry.activeCount())
            assertEquals(1, created.size)
            assertEquals(1, created[0].closeCount)

            assertThrows(IllegalStateException::class.java) {
                loader.loadAndInstall(
                    dexFile = dex,
                    entryClassName = NotAPlugin::class.java.name,
                    optimizedDir = tmp.newFolder("opt-cast"),
                    meta = PluginArtifactMeta("bad.cast", requiresApi = HITA_API_VERSION),
                    sdkInt = 36,
                )
            }
            assertEquals(0, registry.activeCount())
            assertEquals(2, created.size)
            assertEquals(1, created[1].closeCount)
        } finally {
            dex.setWritable(true)
        }
    }
}
