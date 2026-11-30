package com.stupidtree.hita.desktop.sample

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext

class SampleDesktopPlugin : DesktopPlugin {
    override val id: String = "com.stupidtree.hita.desktop.sample"
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "Sample Desktop Plugin"

    override fun install(ctx: DesktopPluginContext) {
        ctx.provide(GREETING_KEY, "hello from sample desktop plugin")
        ctx.nav.register(
            com.stupidtree.hita.desktop.api.DesktopNavItem(
                id = "sample.greeting",
                title = "Sample Plugin",
                order = 500,
            ),
        )
        ctx.logger.info("sample plugin installed")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        ctx.logger.info("sample plugin uninstalled")
    }

    companion object {
        val GREETING_KEY = ServiceKey<String>("sample.desktop.greeting")
    }
}
