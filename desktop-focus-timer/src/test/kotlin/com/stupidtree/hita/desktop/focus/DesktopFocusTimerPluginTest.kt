package com.stupidtree.hita.desktop.focus

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopNavRegistry
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import java.io.File
import java.util.function.Function
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopFocusTimerPluginTest {
    @Test
    fun contributesIdleTimerServiceAndNavigationWithoutStartingTheClock() {
        val services = mutableMapOf<String, Any>()
        val items = mutableListOf<DesktopNavItem>()
        val ctx = object : DesktopPluginContext {
            override fun <T : Any> service(key: ServiceKey<T>): T? = null
            override fun <T : Any> provide(key: ServiceKey<T>, impl: T) {
                services[key.name] = impl
            }
            override fun filesDir(): File = error("install has no filesystem side effects")
            override val logger: DesktopLogger get() = error("no logging needed for install")
            override val nav = object : DesktopNavRegistry {
                override fun register(item: DesktopNavItem) { items += item }
                override fun entries() = items.toList()
            }
        }
        DesktopFocusTimerPlugin().install(ctx)

        assertEquals("desktop.focus.timer", items.single().id)
        @Suppress("UNCHECKED_CAST")
        val control = services.getValue("hita.desktop.focus.control") as Function<String, String>
        assertEquals("idle 1/4 1500s stopped", control.apply("status"))
        assertEquals("focus", control.apply("start").substringBefore(" "))
        assertEquals("stopped", control.apply("pause").substringAfterLast(" "))
        assertEquals("running", control.apply("resume").substringAfterLast(" "))
        assertEquals("idle 1/4 1500s stopped", control.apply("reset"))
    }
}
