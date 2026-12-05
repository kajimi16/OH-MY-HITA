package com.stupidtree.hita.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.host.DesktopPluginException
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider

class PluginToolboxTest {
    @get:Rule val directory = TemporaryFolder()
    private val id = "org.example.fixture"
    private val key = ServiceKey<String>("fixture.reload.greeting")

    @Test fun localReloadUsesOriginalSourceAndRollbackRestoresServiceAndDiskRecord() {
        val plugins = directory.newFolder("plugins")
        val source = File(directory.root, "live.jar")
        fixtureJar("1.0.0", "first").copyTo(source)
        val ledger = InstalledPluginStore(File(plugins, "installed.json"))
        val log = File(directory.root, "diagnostics.log")
        val logger = DesktopFileAndConsoleLogger(log)
        DesktopPluginHost(plugins, logger).use { host ->
            installLocalJar(host, plugins, source)
            val first = host.records().single()
            assertEquals(source.absolutePath, first.localSource)
            assertEquals("first", host.service(key))

            fixtureJar("1.1.0", "second").copyTo(source, overwrite = true)
            reloadLocalJar(host, plugins, id)
            val second = host.records().single()
            assertEquals("second", host.service(key))
            assertEquals("1.1.0", second.version)
            assertNotEquals(first.sha256, second.sha256)
            assertFalse(File(first.jar!!).exists())

            fixtureJar("1.2.0", "partial", failInstall = true).copyTo(source, overwrite = true)
            assertThrows(DesktopPluginException::class.java) { reloadLocalJar(host, plugins, id) }
            assertEquals("second", host.service(key))
            assertEquals(second, ledger.read().single())
            assertEquals(second, host.records().single())
            assertNotNull(host.failures()[id])
            assertEquals(1, File(plugins, "jars").listFiles()!!.size)

            source.writeText("not a JAR")
            assertThrows(Exception::class.java) { reloadLocalJar(host, plugins, id) }
            assertEquals("second", host.service(key))
            assertEquals(second, ledger.read().single())
        }
        DesktopPluginHost(plugins, logger).use { reopened ->
            assertTrue(restoreInstalled(reopened, plugins).isEmpty())
            assertEquals("second", reopened.service(key))
            assertEquals(source.absolutePath, reopened.records().single().localSource)
        }
    }

    @Test fun marketInstallDoesNotRememberTransientFileAsReloadSource() {
        val plugins = directory.newFolder("market")
        val snapshot = fixtureJar("1.0.0", "market")
        DesktopPluginHost(plugins, DesktopFileAndConsoleLogger(null)).use { host ->
            installLocalJar(host, plugins, snapshot, rememberSource = false)
            assertEquals(null, host.records().single().localSource)
            assertThrows(IllegalArgumentException::class.java) { reloadLocalJar(host, plugins, id) }
            assertEquals("market", host.service(key))
        }
    }

    @Test fun reportProjectsOnlyFixedCategoriesAndCanClearTail() {
        val plugins = directory.newFolder("diagnostics")
        val log = File(directory.root, "desktop.log")
        val logger = DesktopFileAndConsoleLogger(log)
        val secret = "fixture" + "-private-value"
        logger.resetSession("START $secret")
        logger.info("desktop plugin installed: $secret")
        logger.warn("https://example.org/?secret=$secret", IllegalArgumentException(secret))
        DesktopPluginHost(plugins, logger).use { host ->
            fun plugin(pluginId: String, body: DesktopPluginContext.() -> Unit) = object : DesktopPlugin {
                override val id = pluginId
                override val displayName = pluginId
                override val requiresApi = 2
                override fun install(ctx: DesktopPluginContext) { ctx.body() }
            }
            fun DesktopPluginContext.contribute() {
                provide(key, secret)
                nav.register(DesktopNavItem("fixture.nav", secret))
                panels.registerPanel("fixture.panel", secret) {}
                agenda.register("fixture.agenda") { emptyList() }
            }
            host.install(plugin("org.example.owner") { contribute() })
            host.install(plugin("org.example.rejected") { contribute() })
            assertThrows(DesktopPluginException::class.java) {
                host.install(plugin("org.example.bad") { throw IllegalStateException(secret) })
            }
            val report = pluginDiagnosticReport(host, logger.diagnosticTail()).plainText()
            for (category in listOf("服务", "导航", "面板", "日程")) {
                assertTrue(report.contains("$category #1：来源#1 占用，来源#2 被拒绝"))
            }
            assertTrue(report.contains("宿主插件错误 → 状态错误"))
            assertTrue(report.contains("已安装插件"))
            for (private in listOf(secret, "org.example.owner", "org.example.bad", "example.org", key.name)) {
                assertFalse(report.contains(private))
            }
            assertEquals(1, safeDesktopLogTail(log, 1).size)
            logger.clearDiagnosticLog()
            assertTrue(logger.diagnosticTail().isEmpty())
        }
    }

    @Test fun developerDrawerExpandsFromItsVisiblePointerTarget() {
        val plugins = directory.newFolder("ui")
        DesktopPluginHost(plugins).use { host ->
            var panelHeight = 0
            val scene = ImageComposeScene(700, 340, density = Density(1f)) {
                DesktopTheme(DesktopThemeMode.LIGHT) {
                    DesktopPluginDiagnosticsPanel(host, logger = null, revision = 1,
                        modifier = Modifier.onSizeChanged { panelHeight = it.height })
                }
            }
            try {
                scene.render().close()
                val collapsedHeight = panelHeight
                assertTrue(collapsedHeight > 0)
                val point = Offset(65f, 25f)
                scene.sendPointerEvent(PointerEventType.Move, point)
                scene.sendPointerEvent(PointerEventType.Press, point, button = PointerButton.Primary)
                scene.sendPointerEvent(PointerEventType.Release, point, button = PointerButton.Primary)
                scene.render().close()
                assertTrue("expanded panel must occupy more than the button", panelHeight > collapsedHeight + 20)
            } finally {
                scene.close()
            }
        }
    }

    private fun fixtureJar(version: String, value: String, failInstall: Boolean = false): File {
        val build = directory.newFolder()
        val src = File(build, "FixturePlugin.java")
        src.writeText("""
            package fixture;
            import com.stupidtree.hita.api.ServiceKey;
            import com.stupidtree.hita.desktop.api.DesktopPlugin;
            import com.stupidtree.hita.desktop.api.DesktopPluginContext;
            public final class FixturePlugin implements DesktopPlugin {
                public String getId() { return "$id"; }
                public String getDisplayName() { return "Fixture"; }
                public int getRequiresApi() { return 2; }
                public void install(DesktopPluginContext context) {
                    context.provide(new ServiceKey<String>("fixture.reload.greeting"), "$value");
                    ${if (failInstall) "throw new IllegalStateException(\"fixture throw after registration\");" else ""}
                }
                public void uninstall(DesktopPluginContext context) {}
            }
        """.trimIndent())
        val classpath = listOf(DesktopPlugin::class.java, ServiceKey::class.java, Unit::class.java)
            .map { File(it.protectionDomain.codeSource.location.toURI()).path }.distinct().joinToString(File.pathSeparator)
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
            "-classpath", classpath, "-d", build.path, src.path))
        return File(build, "$version.jar").also { jar ->
            JarOutputStream(jar.outputStream()).use { out ->
                fun entry(name: String, data: ByteArray) {
                    out.putNextEntry(JarEntry(name))
                    out.write(data)
                    out.closeEntry()
                }
                entry("fixture/FixturePlugin.class", File(build, "fixture/FixturePlugin.class").readBytes())
                entry("META-INF/plugin.json", """
                    {"schema":2,"id":"$id","type":"jar","name":"Fixture","version":"$version",
                     "requiresApi":2,"entryClass":"fixture.FixturePlugin","provides":["fixture.reload.greeting"]}
                """.trimIndent().toByteArray())
            }
        }
    }
}
