package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.api.DesktopWebLoginService

/**
 * 深圳教务桌面端插件入口（`DESKTOP_API_VERSION = 2`）。
 *
 * 契约：
 * - `id` 与 `META-INF/plugin.json` 完全一致；
 * - 全部 Compose 面板、导航项与服务均通过 [DesktopPluginContext] 注册，卸载/失败由宿主自动回滚；
 * - 本地凭据仅落盘于 `ctx.filesDir()`，日志绝不输出 Cookie 或个人敏感信息。
 */
class HitszEasDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID

    override val requiresApi: Int = DESKTOP_API_VERSION

    override val displayName: String = "深圳教务"

    @Volatile
    private var controller: HitszEasController? = null

    override fun install(ctx: DesktopPluginContext) {
        val store = HitszSessionStore(ctx.filesDir())
        val client = HitszEasClient()
        val webLogin = ctx.service(DesktopWebLoginService.KEY)
        val embeddedLogin = CompositeHitszEmbeddedLogin(
            buildList {
                add(NativeHitszEmbeddedLogin())
                if (webLogin != null) {
                    add(HostWebLoginHitszEmbeddedLogin(webLogin))
                }
            },
        )
        val easController = HitszEasController(
            client = client,
            sessionStore = store,
            importerProvider = { ctx.service(DesktopTimetableImporter.KEY) },
            logger = ctx.logger,
            embeddedLogin = embeddedLogin,
            sharedSessions = ctx.service(DesktopSharedSessionStore.KEY),
        )
        controller = easController

        ctx.provide(CAPABILITY_SERVICE_KEY, "hitsz-eas-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = 200,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = 200,
        ) {
            HitszEasPluginPanel(
                controller = easController,
                apiVersion = requiresApi,
            )
        }

        val importerReady = ctx.service(DesktopTimetableImporter.KEY) != null
        ctx.logger.info("HITSZ EAS desktop plugin installed (api=$requiresApi, importerReady=$importerReady)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("HITSZ EAS desktop plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.eas.hitsz"
        const val NAV_ID = "hitsz.eas.nav"
        const val PANEL_ID = "hitsz.eas.panel"
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.eas.hitsz")
    }
}
