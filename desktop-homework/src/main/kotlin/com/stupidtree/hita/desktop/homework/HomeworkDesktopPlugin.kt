package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.homework.store.HomeworkCredentialStore
import com.stupidtree.hita.desktop.homework.ui.HomeworkPluginPanel
import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme

/**
 * Grader & GeniusTA 桌面端插件入口（`DESKTOP_API_VERSION = 3`）。
 *
 * 契约：
 * - `id` 与 `META-INF/plugin.json` 完全一致；
 * - 所有注册（导航、v2 交互式 UI 面板、今日日程 DDL 提供者）均通过 [DesktopPluginContext] 完成，
 *   卸载或安装失败时由宿主自动撤销；
 * - UI 面板实现独立放在 `HomeworkPluginPanel.kt` 中，避免纯宿主无 Compose Material 的测试提前链接 UI 类。
 */
class HomeworkDesktopPlugin : DesktopPlugin {
    override val id: String = PLUGIN_ID

    override val requiresApi: Int = DESKTOP_API_VERSION

    override val displayName: String = "作业与实验 (Grader & GeniusTA)"

    @Volatile
    private var controller: HomeworkController? = null

    override fun install(ctx: DesktopPluginContext) {
        val store = HomeworkCredentialStore(ctx.filesDir())
        val activeController = HomeworkController(
            credentialStore = store,
            logger = ctx.logger,
            onAgendaChanged = { ctx.agenda.notifyChanged() },
            webLogin = ctx.service(DesktopWebLoginService.KEY),
        )
        controller = activeController

        // 1. 兼容 v1 导航元数据
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = "作业与实验",
                order = 200,
            ),
        )

        // 2. 注册 v2 今日日程 / DDL 提供者
        ctx.agenda.register(AGENDA_PROVIDER_ID) {
            activeController.agendaItems()
        }

        // 3. 注册 v2 交互式 Compose 面板
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = "作业与实验",
            order = 200,
        ) {
            ProvidePluginUiTheme {
                HomeworkPluginPanel(controller = activeController)
            }
        }

        ctx.logger.info("Grader & GeniusTA desktop homework plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.shutdown()
        controller = null
        ctx.logger.info("Grader & GeniusTA desktop homework plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.homework"
        const val NAV_ID = "homework.main"
        const val PANEL_ID = "homework.panel"
        const val AGENDA_PROVIDER_ID = "homework.agenda"
    }
}
