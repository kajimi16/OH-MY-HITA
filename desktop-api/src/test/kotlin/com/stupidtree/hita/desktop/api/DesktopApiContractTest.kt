package com.stupidtree.hita.desktop.api

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DesktopApiContractTest {

    @Test
    fun desktopApiVersionIsTwoAndV1DefaultsStayCompatible() {
        assertEquals(2, DESKTOP_API_VERSION)

        val v1Plugin = object : DesktopPlugin {
            override val id: String = "com.example.v1"
            override fun install(ctx: DesktopPluginContext) {
                ctx.nav.register(DesktopNavItem("v1.nav", "V1"))
            }
        }
        assertEquals(1, v1Plugin.requiresApi)
        assertEquals("com.example.v1", v1Plugin.displayName)

        // 模拟仅实现了 v1 成员的自定义上下文，验证 v2 默认属性不会破坏兼容性。
        val navItems = mutableListOf<DesktopNavItem>()
        val v1Context = object : DesktopPluginContext {
            override fun <T : Any> service(key: ServiceKey<T>): T? = null
            override fun <T : Any> provide(key: ServiceKey<T>, impl: T) = Unit
            override fun filesDir(): File = File(".")
            override val logger: DesktopLogger = object : DesktopLogger {
                override fun info(message: String) = Unit
                override fun warn(message: String, error: Throwable?) = Unit
                override fun error(message: String, error: Throwable?) = Unit
            }
            override val nav: DesktopNavRegistry = object : DesktopNavRegistry {
                override fun register(item: DesktopNavItem) {
                    navItems += item
                }

                override fun entries(): List<DesktopNavItem> = navItems.toList()
            }
        }

        v1Plugin.install(v1Context)
        assertEquals(listOf("v1.nav"), v1Context.nav.entries().map { it.id })
        assertTrue(v1Context.panels.entries().isEmpty())
        assertTrue(v1Context.agenda.items().isEmpty())
    }

    @Test
    fun panelRegistryConvenienceMethodDelegatesToRegister() {
        val registered = mutableListOf<DesktopPanelEntry>()
        val registry = object : DesktopPanelRegistry {
            override fun register(panel: DesktopPanelEntry) {
                registered += panel
            }

            override fun entries(): List<DesktopPanelEntry> = registered.toList()
        }

        registry.registerPanel(id = "demo.panel", title = "Demo", order = 42) {}

        val entry = registry.entries().single()
        assertEquals("demo.panel", entry.id)
        assertEquals("Demo", entry.title)
        assertEquals(42, entry.order)
    }

    @Test
    fun timetableImporterKeyAndAgendaDefaultsAreStable() {
        assertEquals("hita.desktop.timetable.importer", DesktopTimetableImporter.KEY.name)
        val req = DesktopTimetableImportRequest(snapshot = TimetableSnapshotDto())
        assertEquals(DesktopTimetableImportMode.UPSERT, req.mode)
        assertTrue(req.activateImported)

        val agenda = DesktopAgendaItem(
            id = "ddl-1",
            title = "编译原理实验 1",
            dueMillis = 1_700_000_000_000L,
            sourceLabel = "Grader",
        )
        assertEquals(DesktopAgendaStatus.PENDING, agenda.status)
        assertNull(agenda.subtitle)
        assertNull(agenda.actionUrl)
    }

    @Test
    fun webLoginAndSharedSessionKeysAreStableAndRedactSecrets() {
        assertEquals("hita.desktop.web.login", DesktopWebLoginService.KEY.name)
        assertEquals("hita.desktop.session.shared", DesktopSharedSessionStore.KEY.name)
        assertEquals("hitsz.eas", DesktopSharedSessionScopes.HITSZ_EAS)

        val secretValue = "fixture-secret-token-value" // pii-ok: synthetic fixture
        val result = DesktopWebLoginResult.Completed(
            cookies = mapOf("JSESSIONID" to secretValue),
            finalUrl = "https://jw.hitsz.edu.cn/authentication/main",
        )
        assertFalse(result.toString().contains(secretValue))
        assertTrue(result.toString().contains("JSESSIONID"))

        val session = DesktopSharedSession(
            scope = DesktopSharedSessionScopes.HITSZ_EAS,
            baseUrl = "https://jw.hitsz.edu.cn",
            cookies = mapOf("JSESSIONID" to secretValue),
            sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
            accessToken = "fixture-bearer-secret-999", // pii-ok: synthetic fixture
        )
        assertFalse(session.toString().contains(secretValue))
        assertFalse(session.toString().contains("fixture-bearer-secret-999"))
        assertTrue(session.toString().contains("hasAccessToken=true"))
        assertTrue(session.toString().contains("JSESSIONID"))
    }
}
