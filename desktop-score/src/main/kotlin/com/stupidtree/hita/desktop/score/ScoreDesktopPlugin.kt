package com.stupidtree.hita.desktop.score

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginService

/**
 * 桌面端成绩查询与 GPA 分析插件入口（`DESKTOP_API_VERSION = 2`）。
 *
 * 契约：
 * - `id` 与 `META-INF/plugin.json` 完全一致；
 * - 全部 Compose 面板、导航项与服务均通过 [DesktopPluginContext] 注册，卸载/失败由宿主自动回滚；
 * - 本地凭据与离线成绩缓存仅落盘于 `ctx.filesDir()`，日志绝不输出 Cookie 或个人敏感信息。
 */
class ScoreDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID

    override val requiresApi: Int = DESKTOP_API_VERSION

    override val displayName: String = "成绩与 GPA"

    @Volatile
    private var controller: ScoreController? = null

    override fun install(ctx: DesktopPluginContext) {
        val storage = ScoreStorage(ctx.filesDir())
        val client = ScoreEasClient()
        val scoreController = ScoreController(
            client = client,
            storage = storage,
            logger = ctx.logger,
            webLogin = ctx.service(DesktopWebLoginService.KEY),
            sharedSessions = ctx.service(DesktopSharedSessionStore.KEY),
        )
        controller = scoreController

        ctx.provide(CAPABILITY_SERVICE_KEY, "hita-score-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = 210,
            ),
        )
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = 210,
        ) {
            ScorePluginPanel(
                controller = scoreController,
                apiVersion = requiresApi,
            )
        }

        ctx.logger.info("Score & GPA desktop plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("Score & GPA desktop plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.score"
        const val NAV_ID = "score.nav"
        const val PANEL_ID = "score.panel"
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.score")
    }
}
