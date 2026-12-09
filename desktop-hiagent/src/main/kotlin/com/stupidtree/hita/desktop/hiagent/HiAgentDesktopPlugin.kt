package com.stupidtree.hita.desktop.hiagent

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme

/** 桌面端「校内免费 AI 算力」插件入口（`DESKTOP_API_VERSION = 3`）。 */
class HiAgentDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "校内免费 AI 算力"

    @Volatile
    private var controller: HiAgentController? = null

    override fun install(ctx: DesktopPluginContext) {
        val store = HiAgentSessionStore(ctx.filesDir())
        val ctrl = HiAgentController(
            client = HiAgentClient(),
            sessionStore = store,
            logger = ctx.logger,
            webLoginService = ctx.service(DesktopWebLoginService.KEY),
        )
        controller = ctrl

        ctx.provide(CAPABILITY_SERVICE_KEY, "hiagent-v2")
        ctx.provide(GATEWAY_SERVICE_KEY, ctrl.gatewayService)
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = PLUGIN_ORDER,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = PLUGIN_ORDER,
        ) {
            ProvidePluginUiTheme {
                HiAgentPluginPanel(controller = ctrl, apiVersion = requiresApi)
            }
        }
        ctx.logger.info("desktop-hiagent plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("desktop-hiagent plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.hiagent"
        const val NAV_ID = "hita.nav.hiagent"
        const val PANEL_ID = "hita.panel.hiagent"
        const val PLUGIN_ORDER = 300
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.hiagent")
        val GATEWAY_SERVICE_KEY = ServiceKey<HiAgentGatewayService>("hita.desktop.hiagent.gateway")
    }
}
