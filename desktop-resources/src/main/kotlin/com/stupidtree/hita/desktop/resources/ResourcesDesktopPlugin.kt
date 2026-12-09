package com.stupidtree.hita.desktop.resources

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext

import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme

/** 桌面端「教师与课程资源」插件（`DESKTOP_API_VERSION = 3`）。 */
class ResourcesDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "教师与课程资源"

    @Volatile
    private var controller: ResourcesController? = null

    override fun install(ctx: DesktopPluginContext) {
        val ctrl = ResourcesController(
            client = ResourcesClient(),
            logger = ctx.logger,
        )
        controller = ctrl

        ctx.provide(CAPABILITY_SERVICE_KEY, "resources-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = 240,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = 240,
        ) {
            ProvidePluginUiTheme {
                ResourcesPluginPanel(controller = ctrl, apiVersion = requiresApi)
            }
        }
        ctx.logger.info("desktop-resources plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("desktop-resources plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.resources"
        const val NAV_ID = "hita.nav.resources"
        const val PANEL_ID = "hita.panel.resources"
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.resources")
    }
}
