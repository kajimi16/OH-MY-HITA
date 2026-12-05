package com.stupidtree.hita.desktop.campusnet

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopWebLoginService

/** 桌面端「校园网与设备管理」插件（`DESKTOP_API_VERSION = 2`）。 */
class CampusNetDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "校园网与设备管理"

    @Volatile
    private var controller: CampusNetController? = null

    override fun install(ctx: DesktopPluginContext) {
        val store = CampusNetSessionStore(ctx.filesDir())
        val ctrl = CampusNetController(
            client = CampusNetClient(),
            sessionStore = store,
            logger = ctx.logger,
            webLoginService = ctx.service(DesktopWebLoginService.KEY),
        )
        controller = ctrl

        ctx.provide(CAPABILITY_SERVICE_KEY, "campusnet-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = 260,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = 260,
        ) {
            CampusNetPluginPanel(controller = ctrl, apiVersion = requiresApi)
        }
        ctx.logger.info("desktop-campus-net plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("desktop-campus-net plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.campusnet"
        const val NAV_ID = "hita.nav.campusnet"
        const val PANEL_ID = "hita.panel.campusnet"
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.campusnet")
    }
}
