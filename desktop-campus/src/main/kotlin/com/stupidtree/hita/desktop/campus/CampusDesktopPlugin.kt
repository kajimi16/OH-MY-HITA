package com.stupidtree.hita.desktop.campus

import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginService

class CampusDesktopPlugin : DesktopPlugin {
    override val id = "com.stupidtree.hita.desktop.campus"
    override val displayName = "校园服务"
    override val requiresApi = DESKTOP_API_VERSION

    @Volatile
    private var webLogin: DesktopWebLoginService? = null

    override fun install(ctx: DesktopPluginContext) {
        val backend = LiveCampusBackend()
        val loginService = ctx.service(DesktopWebLoginService.KEY)
        val sharedSessions = ctx.service(DesktopSharedSessionStore.KEY)
        webLogin = loginService
        ctx.panels.registerPanel("$id.panel", displayName, order = 75) {
            CampusPanel(backend, webLogin = loginService, sharedSessions = sharedSessions)
        }
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        runCatching { webLogin?.cancelActive() }
        webLogin = null
    }
}
