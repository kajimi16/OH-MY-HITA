package com.stupidtree.hita.desktop.host

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URLClassLoader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DesktopPluginHostTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val key = ServiceKey<String>("test.desktop.value")

    private fun host() = DesktopPluginHost(temp.newFolder("plugins"), NoopLogger)

    @Test
    fun installMakesServiceAndNavVisibleAndUninstallRemovesThem() {
        val host = host()
        host.install(ServicePlugin("com.example.a", key, "a"))

        assertEquals("a", host.service(key))
        assertTrue(host.isInstalled("com.example.a"))
        assertEquals(listOf("com.example.a"), host.navEntries().map { it.id })
        assertEquals(1, host.records().size)

        assertTrue(host.uninstall("com.example.a"))
        assertNull(host.service(key))
        assertFalse(host.isInstalled("com.example.a"))
        assertTrue(host.navEntries().isEmpty())
        assertTrue(host.records().isEmpty())
    }

    @Test
    fun installedInfoReportsServiceAndNavCountsPerPlugin() {
        val host = host()
        host.install(ServicePlugin("com.example.a", key, "a"))

        val info = host.installedInfo().single()
        assertEquals("com.example.a", info.record.id)
        assertEquals("com.example.a", info.displayName)
        assertEquals(1, info.serviceCount)
        assertEquals(1, info.navCount)

        host.uninstall("com.example.a")
        assertTrue(host.installedInfo().isEmpty())
    }

    @Test
    fun duplicateProviderDoesNotOverwriteExistingService() {
        val host = host()
        host.install(ServicePlugin("com.example.a", key, "first"))
        host.install(ServicePlugin("com.example.b", key, "second"))

        assertEquals("first", host.service(key))
        assertEquals(
            listOf(ServiceConflict(key.name, "com.example.a", "com.example.b")),
            host.conflicts(),
        )

        host.uninstall("com.example.b")
        assertEquals("first", host.service(key))
        host.uninstall("com.example.a")
        assertNull(host.service(key))
    }

    @Test
    fun failedInstallRollsBackRegistrationsAndCallsUninstallOnce() {
        val host = host()
        val failing = FailingPlugin("com.example.failing", key)
        val error = assertThrows(DesktopPluginException::class.java) {
            host.install(failing)
        }
        assertTrue(error.message!!.contains("插件安装失败"))
        assertTrue(error.message!!.contains("IllegalStateException: intentional install failure"))

        assertEquals(1, failing.uninstallCalls.get())
        assertNull(host.service(key))
        assertTrue(host.navEntries().isEmpty())
        assertFalse(host.isInstalled("com.example.failing"))
        assertTrue(host.records().isEmpty())
        assertTrue(host.failures().containsKey("com.example.failing"))
    }

    @Test
    fun failedInstallSurfacesNestedLinkageErrorRootCause() {
        val host = host()
        val plugin = object : DesktopPlugin {
            override val id = "com.example.linkage"
            override val displayName = "Linkage Plugin"
            override fun install(ctx: DesktopPluginContext) {
                throw RuntimeException("wrapper", NoClassDefFoundError("java/net/http/HttpClient"))
            }
        }
        val error = assertThrows(DesktopPluginException::class.java) {
            host.install(plugin)
        }
        assertTrue(error.message!!.contains("插件安装失败：Linkage Plugin"))
        assertTrue(error.message!!.contains("NoClassDefFoundError: java/net/http/HttpClient"))
    }

    @Test
    fun concurrentInstallOfSameIdOnlyOneSucceeds() {
        val host = host()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val plugin = object : DesktopPlugin {
            override val id: String = "com.example.concurrent"
            override fun install(ctx: DesktopPluginContext) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                ctx.provide(key, "concurrent")
            }
        }
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit<Boolean> { runCatching { host.install(plugin) }.isSuccess }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val second = executor.submit<Boolean> { runCatching { host.install(plugin) }.isSuccess }
            release.countDown()
            val results = listOf(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS))
            assertEquals(1, results.count { it })
            assertEquals(1, host.records().size)
            assertEquals("concurrent", host.service(key))
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun uninstallDuringInstallWaitsForCommitAndEndsConsistent() {
        val host = host()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val plugin = object : DesktopPlugin {
            override val id: String = "com.example.install"
            override fun install(ctx: DesktopPluginContext) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                ctx.provide(key, "installed")
            }
        }
        val executor = Executors.newFixedThreadPool(2)
        try {
            val install = executor.submit<Boolean> { runCatching { host.install(plugin) }.isSuccess }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val uninstall = executor.submit<Boolean> { host.uninstall("com.example.install") }
            release.countDown()
            assertTrue(install.get(5, TimeUnit.SECONDS))
            assertTrue(uninstall.get(5, TimeUnit.SECONDS))
            assertFalse(host.isInstalled("com.example.install"))
            assertNull(host.service(key))
            assertTrue(host.records().isEmpty())
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun navConflictDoesNotOverwriteExistingItem() {
        val host = host()
        host.install(NavPlugin("com.example.a", "shared.nav", "A"))
        host.install(NavPlugin("com.example.b", "shared.nav", "B"))

        assertEquals(listOf("A"), host.navEntries().map { it.title })
        assertEquals(
            listOf(NavConflict("shared.nav", "com.example.a", "com.example.b")),
            host.navConflicts(),
        )
        host.uninstall("com.example.b")
        assertEquals(listOf("A"), host.navEntries().map { it.title })
    }

    @Test
    fun globalServiceWinsOverPluginProvider() {
        val host = host()
        host.provideGlobal(key, "host")
        host.install(ServicePlugin("com.example.a", key, "plugin"))

        assertEquals("host", host.service(key))
        assertEquals(1, host.conflicts().size)
        host.uninstall("com.example.a")
        assertEquals("host", host.service(key))
    }

    @Test
    fun stopPreservesStoreAndSkipsUninstallHook() {
        val dir = temp.newFolder("plugins-stop")
        val host = DesktopPluginHost(dir, NoopLogger)
        val plugin = RecordingPlugin("com.example.stop", key)
        host.install(plugin)
        assertEquals(1, InstalledPluginStore(File(dir, "installed.json")).read().size)

        host.stop()

        assertEquals(0, plugin.uninstallCalls.get())
        assertFalse(host.isInstalled("com.example.stop"))
        assertNull(host.service(key))
        assertTrue(host.navEntries().isEmpty())
        assertTrue(host.records().isEmpty())

        val reopened = DesktopPluginHost(dir, NoopLogger)
        assertFalse(reopened.isInstalled("com.example.stop"))
        assertEquals(
            listOf("com.example.stop"),
            InstalledPluginStore(File(dir, "installed.json")).read().map { it.id },
        )
    }

    @Test
    fun closeUsesStopSemantics() {
        val dir = temp.newFolder("plugins-close")
        val host = DesktopPluginHost(dir, NoopLogger)
        val plugin = RecordingPlugin("com.example.close", key)
        host.install(plugin)

        host.close()

        assertEquals(0, plugin.uninstallCalls.get())
        assertEquals(
            listOf("com.example.close"),
            InstalledPluginStore(File(dir, "installed.json")).read().map { it.id },
        )
    }

    @Test
    fun stopClosesJarClassLoader() {
        val jarPath = requireNotNull(System.getProperty("samplePluginJar")) {
            "samplePluginJar system property is not set"
        }
        val dir = temp.newFolder("plugins-jar-stop")
        val host = DesktopPluginHost(dir, NoopLogger)
        val plugin = host.installFromJar(File(jarPath))
        val loader = plugin.javaClass.classLoader as URLClassLoader

        host.stop()

        // 关闭后的 URLClassLoader 不再能读取 JAR 资源；已加载的类仍由 JVM 持有，直到 loader 不可达。
        assertNull(loader.getResource(JarPluginLoader.MANIFEST_PATH))
        assertEquals(
            listOf("com.stupidtree.hita.desktop.sample"),
            InstalledPluginStore(File(dir, "installed.json")).read().map { it.id },
        )
    }

    @Test
    fun uninstallStillRunsHookAndRemovesRecord() {
        val dir = temp.newFolder("plugins-uninstall")
        val host = DesktopPluginHost(dir, NoopLogger)
        val plugin = RecordingPlugin("com.example.uninstall", key)
        host.install(plugin)

        assertTrue(host.uninstall(plugin.id))

        assertEquals(1, plugin.uninstallCalls.get())
        assertTrue(InstalledPluginStore(File(dir, "installed.json")).read().isEmpty())
    }

    @Test
    fun requiresApiAcceptsV1AndV2AndRejectsFutureOrInvalidVersions() {
        val host = host()
        val v1 = object : DesktopPlugin {
            override val id = "com.example.api1"
            override val requiresApi = 1
            override fun install(ctx: DesktopPluginContext) {
                ctx.nav.register(DesktopNavItem("v1.nav", "V1"))
            }
        }
        val v2 = object : DesktopPlugin {
            override val id = "com.example.api2"
            override val requiresApi = DESKTOP_API_VERSION
            override fun install(ctx: DesktopPluginContext) {
                ctx.panels.registerPanel("v2.panel", "V2", order = 10) {}
            }
        }
        val future = object : DesktopPlugin {
            override val id = "com.example.api3"
            override val requiresApi = DESKTOP_API_VERSION + 1
            override fun install(ctx: DesktopPluginContext) = Unit
        }
        val invalid = object : DesktopPlugin {
            override val id = "com.example.api0"
            override val requiresApi = 0
            override fun install(ctx: DesktopPluginContext) = Unit
        }

        host.install(v1)
        host.install(v2)
        assertThrows(DesktopPluginException::class.java) { host.install(future) }
        assertThrows(DesktopPluginException::class.java) { host.install(invalid) }

        assertTrue(host.isInstalled("com.example.api1"))
        assertTrue(host.isInstalled("com.example.api2"))
        assertFalse(host.isInstalled("com.example.api3"))
        assertFalse(host.isInstalled("com.example.api0"))
    }

    @Test
    fun v2PanelsAndAgendaProvidersAggregateNotifyAndRollBackOnUninstall() {
        val host = host()
        val changeCount = AtomicInteger(0)
        val listener = host.addAgendaChangeListener { changeCount.incrementAndGet() }
        var toggleEnabled = true
        lateinit var capturedCtx: DesktopPluginContext

        val pluginA = object : DesktopPlugin {
            override val id = "com.example.v2.a"
            override val requiresApi = 2
            override val displayName = "Plugin A"
            override fun install(ctx: DesktopPluginContext) {
                capturedCtx = ctx
                ctx.panels.registerPanel("panel.b", "Panel B", order = 200) {}
                ctx.agenda.register("agenda.a") {
                    if (!toggleEnabled) emptyList() else listOf(
                        DesktopAgendaItem(
                            id = "ddl-later",
                            title = "Later DDL",
                            dueMillis = 2000L,
                            sourceLabel = "Plugin A",
                        ),
                    )
                }
            }
        }
        val pluginB = object : DesktopPlugin {
            override val id = "com.example.v2.b"
            override val requiresApi = 2
            override val displayName = "Plugin B"
            override fun install(ctx: DesktopPluginContext) {
                ctx.panels.registerPanel("panel.a", "Panel A", order = 50) {}
                // 冲突注册同一 panelId / providerId 应被拒绝，不影响已有插件。
                ctx.panels.registerPanel("panel.b", "Duplicate B", order = 1) {}
                ctx.agenda.register("agenda.a") { emptyList() }
                ctx.agenda.register("agenda.b") {
                    listOf(
                        DesktopAgendaItem(
                            id = "ddl-earlier",
                            title = "Earlier DDL",
                            dueMillis = 1000L,
                            sourceLabel = "Plugin B",
                            status = DesktopAgendaStatus.IN_PROGRESS,
                        ),
                    )
                }
            }
        }

        host.install(pluginA)
        host.install(pluginB)

        assertEquals(listOf("panel.a", "panel.b"), host.panelEntries().map { it.entry.id })
        assertEquals(listOf("Plugin B", "Plugin A"), host.panelEntries().map { it.pluginName })
        assertEquals(
            listOf(PanelConflict("panel.b", "com.example.v2.a", "com.example.v2.b")),
            host.panelConflicts(),
        )
        assertEquals(
            listOf(AgendaConflict("agenda.a", "com.example.v2.a", "com.example.v2.b")),
            host.agendaConflicts(),
        )
        assertEquals(listOf("ddl-earlier", "ddl-later"), host.agendaItems().map { it.item.id })

        val infoA = host.installedInfo().first { it.record.id == "com.example.v2.a" }
        assertEquals(1, infoA.panelCount)
        assertEquals(1, infoA.agendaProviderCount)

        val beforeNotify = changeCount.get()
        toggleEnabled = false
        capturedCtx.agenda.notifyChanged()
        assertEquals(beforeNotify + 1, changeCount.get())
        assertEquals(listOf("ddl-earlier"), host.agendaItems().map { it.item.id })

        assertTrue(host.uninstall("com.example.v2.a"))
        assertEquals(listOf("panel.a"), host.panelEntries().map { it.entry.id })
        assertEquals(listOf("ddl-earlier"), host.agendaItems().map { it.item.id })

        assertTrue(host.uninstall("com.example.v2.b"))
        assertTrue(host.panelEntries().isEmpty())
        assertTrue(host.agendaItems().isEmpty())
        listener.close()
    }

    @Test
    fun failedV2InstallRollsBackPanelsAndAgendaAndBrokenAgendaProviderIsIsolated() {
        val host = host()
        val failingV2 = object : DesktopPlugin {
            override val id = "com.example.v2.failing"
            override val requiresApi = 2
            override fun install(ctx: DesktopPluginContext) {
                ctx.panels.registerPanel("failing.panel", "Failing") {}
                ctx.agenda.register("failing.agenda") {
                    listOf(DesktopAgendaItem("x", "Should roll back", dueMillis = 500L, sourceLabel = "Fail"))
                }
                error("boom during v2 install")
            }
        }
        assertThrows(DesktopPluginException::class.java) { host.install(failingV2) }
        assertTrue(host.panelEntries().isEmpty())
        assertTrue(host.agendaItems().isEmpty())

        // 故障的 agenda provider 抛异常时不拖垮健康提供者。
        val brokenAgenda = object : DesktopPlugin {
            override val id = "com.example.broken.agenda"
            override val requiresApi = 2
            override fun install(ctx: DesktopPluginContext) {
                ctx.agenda.register("broken.provider") { error("provider crashed") }
            }
        }
        val healthyAgenda = object : DesktopPlugin {
            override val id = "com.example.healthy.agenda"
            override val requiresApi = 2
            override fun install(ctx: DesktopPluginContext) {
                ctx.agenda.register("healthy.provider") {
                    listOf(DesktopAgendaItem("ok-1", "Healthy Item", dueMillis = 1234L, sourceLabel = "OK"))
                }
            }
        }
        host.install(brokenAgenda)
        host.install(healthyAgenda)

        assertEquals(listOf("ok-1"), host.agendaItems().map { it.item.id })
    }

    private class RecordingPlugin(
        override val id: String,
        private val key: ServiceKey<String>,
    ) : DesktopPlugin {
        val uninstallCalls = AtomicInteger(0)

        override fun install(ctx: DesktopPluginContext) {
            ctx.provide(key, "value")
            ctx.nav.register(DesktopNavItem(id = "$id.nav", title = id))
        }

        override fun uninstall(ctx: DesktopPluginContext) {
            uninstallCalls.incrementAndGet()
        }
    }

    private class ServicePlugin(
        override val id: String,
        private val key: ServiceKey<String>,
        private val value: String,
    ) : DesktopPlugin {
        override fun install(ctx: DesktopPluginContext) {
            ctx.provide(key, value)
            ctx.nav.register(DesktopNavItem(id = id, title = id))
        }
    }

    private class FailingPlugin(
        override val id: String,
        private val key: ServiceKey<String>,
    ) : DesktopPlugin {
        val uninstallCalls = AtomicInteger(0)

        override fun install(ctx: DesktopPluginContext) {
            ctx.provide(key, "temporary")
            ctx.nav.register(DesktopNavItem(id = id, title = id))
            error("intentional install failure")
        }

        override fun uninstall(ctx: DesktopPluginContext) {
            uninstallCalls.incrementAndGet()
        }
    }

    private class NavPlugin(
        override val id: String,
        private val navId: String,
        private val title: String,
    ) : DesktopPlugin {
        override fun install(ctx: DesktopPluginContext) {
            ctx.nav.register(DesktopNavItem(id = navId, title = title))
        }
    }

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
