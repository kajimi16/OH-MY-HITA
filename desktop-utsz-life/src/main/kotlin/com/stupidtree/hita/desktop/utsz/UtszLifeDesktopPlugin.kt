package com.stupidtree.hita.desktop.utsz

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService

/** 桌面端「大学城水电与体育」插件入口（`DESKTOP_API_VERSION = 2`，`order = 310`）。 */
class UtszLifeDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "大学城水电与体育"

    @Volatile
    private var controller: UtszLifeController? = null

    override fun install(ctx: DesktopPluginContext) {
        val store = UtszSessionStore(ctx.filesDir())
        val ctrl = UtszLifeController(
            client = UtszLifeClient(),
            sessionStore = store,
            logger = ctx.logger,
            webLoginService = ctx.service(DesktopWebLoginService.KEY),
            writeConsentService = ctx.service(DesktopWriteConsentService.KEY),
        )
        controller = ctrl

        ctx.provide(CAPABILITY_SERVICE_KEY, "utsz-life-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = 310,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = 310,
        ) {
            UtszLifePluginPanel(controller = ctrl, apiVersion = requiresApi)
        }
        ctx.logger.info("desktop-utsz-life plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("desktop-utsz-life plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.utsz"
        const val NAV_ID = "hita.nav.utsz"
        const val PANEL_ID = "hita.panel.utsz"
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.utsz")
    }
}
