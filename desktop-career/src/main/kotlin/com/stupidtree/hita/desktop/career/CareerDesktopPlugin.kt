package com.stupidtree.hita.desktop.career

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext

import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme

/** 桌面端「就业宣讲与讲座」插件（`DESKTOP_API_VERSION = 3`）。 */
class CareerDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "就业宣讲与讲座"

    @Volatile
    private var controller: CareerController? = null

    override fun install(ctx: DesktopPluginContext) {
        val ctrl = CareerController(
            client = CareerClient(),
            logger = ctx.logger,
            onAgendaChanged = { ctx.agenda.notifyChanged() },
        )
        controller = ctrl

        ctx.provide(CAPABILITY_SERVICE_KEY, "career-v2")
        ctx.agenda.register(AGENDA_PROVIDER_ID) { ctrl.agendaItems() }
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = 250,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = 250,
        ) {
            ProvidePluginUiTheme {
                CareerPluginPanel(controller = ctrl, apiVersion = requiresApi)
            }
        }
        ctx.logger.info("desktop-career plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("desktop-career plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.career"
        const val NAV_ID = "hita.nav.career"
        const val PANEL_ID = "hita.panel.career"
        const val AGENDA_PROVIDER_ID = "hita.desktop.career.talks"
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.career")
    }
}
