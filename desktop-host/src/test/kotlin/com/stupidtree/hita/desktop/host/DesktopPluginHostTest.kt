package com.stupidtree.hita.desktop.host

import com.stupidtree.hita.api.ServiceKey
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
    fun failedInstallRollsBackRegistrationsAndLeavesNoRecord() {
        val host = host()
        val error = assertThrows(DesktopPluginException::class.java) {
            host.install(FailingPlugin("com.example.failing", key))
        }
        assertTrue(error.message!!.contains("插件安装失败"))

        assertNull(host.service(key))
        assertTrue(host.navEntries().isEmpty())
        assertFalse(host.isInstalled("com.example.failing"))
        assertTrue(host.records().isEmpty())
        assertTrue(host.failures().containsKey("com.example.failing"))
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
        override fun install(ctx: DesktopPluginContext) {
            ctx.provide(key, "temporary")
            ctx.nav.register(DesktopNavItem(id = id, title = id))
            error("intentional install failure")
        }
    }

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
