package com.stupidtree.hita.desktop.campus

import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext

class CampusDesktopPlugin : DesktopPlugin {
    override val id = "com.stupidtree.hita.desktop.campus"
    override val displayName = "校园服务"
    override val requiresApi = DESKTOP_API_VERSION

    override fun install(ctx: DesktopPluginContext) {
        val backend = LiveCampusBackend()
        ctx.panels.registerPanel("$id.panel", displayName, order = 75) {
            CampusPanel(backend)
        }
    }
}
