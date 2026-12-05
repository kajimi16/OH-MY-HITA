package com.stupidtree.hita.desktop.affairs

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopWebLoginService

/**
 * 桌面端「学工与一站式待办」插件入口（`DESKTOP_API_VERSION = 2`）。
 *
 * 契约：
 * - 统一聚合学工系统（`xuegong.hitsz.edu.cn`）、深圳一站式服务大厅（`i.hitsz.edu.cn`）与
 *   校本部联动网上办事大厅（`fuwu.hit.edu.cn`）；
 * - 将三域活跃待办与审批流同步至宿主「今日日程」（`hita.desktop.affairs.todos`）。
 */
class AffairsDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "学工与一站式待办"

    @Volatile
    private var controller: AffairsController? = null

    override fun install(ctx: DesktopPluginContext) {
        val store = AffairsSessionStore(ctx.filesDir())
        val activeController = AffairsController(
            client = AffairsClient(),
            sessionStore = store,
            logger = ctx.logger,
            onAgendaChanged = { ctx.agenda.notifyChanged() },
            webLoginService = ctx.service(DesktopWebLoginService.KEY),
        )
        controller = activeController

        ctx.provide(CAPABILITY_SERVICE_KEY, "affairs-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = PLUGIN_ORDER,
            ),
        )
        ctx.agenda.register(AGENDA_PROVIDER_ID) {
            activeController.agendaItems()
        }
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = PLUGIN_ORDER,
        ) {
            AffairsPluginPanel(controller = activeController, apiVersion = requiresApi)
        }
        ctx.logger.info("desktop-affairs plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("desktop-affairs plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.affairs"
        const val NAV_ID = "hita.nav.affairs"
        const val PANEL_ID = "hita.panel.affairs"
        const val AGENDA_PROVIDER_ID = "hita.desktop.affairs.todos"
        const val PLUGIN_ORDER = 290
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.affairs")
    }
}
