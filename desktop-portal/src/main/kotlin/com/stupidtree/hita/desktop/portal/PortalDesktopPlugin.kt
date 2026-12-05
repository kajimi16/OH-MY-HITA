package com.stupidtree.hita.desktop.portal

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService

/** 桌面端「校园门户与生活」插件入口（`DESKTOP_API_VERSION = 2`）。 */
class PortalDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "校园门户与生活"

    @Volatile
    private var controller: PortalController? = null

    override fun install(ctx: DesktopPluginContext) {
        val store = PortalSessionStore(ctx.filesDir())
        val ctrl = PortalController(
            client = PortalClient(),
            sessionStore = store,
            logger = ctx.logger,
            webLoginService = ctx.service(DesktopWebLoginService.KEY),
            writeConsentService = ctx.service(DesktopWriteConsentService.KEY),
        )
        controller = ctrl

        ctx.provide(CAPABILITY_SERVICE_KEY, "portal-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = 270,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = 270,
        ) {
            PortalPluginPanel(controller = ctrl, apiVersion = requiresApi)
        }
        ctx.logger.info("desktop-portal plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("desktop-portal plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.portal"
        const val NAV_ID = "hita.nav.portal"
        const val PANEL_ID = "hita.panel.portal"
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.portal")
    }
}
