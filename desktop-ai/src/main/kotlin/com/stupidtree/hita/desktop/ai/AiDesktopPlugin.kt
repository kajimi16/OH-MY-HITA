package com.stupidtree.hita.desktop.ai

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.ai.client.OpenAiChatClient
import com.stupidtree.hita.desktop.ai.context.CampusContextCollector
import com.stupidtree.hita.desktop.ai.store.AiConfigStore
import com.stupidtree.hita.desktop.ai.store.AiHistoryStore
import com.stupidtree.hita.desktop.ai.ui.AiAssistantPanel
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme

/**
 * 桌面端 AI 助手插件入口（`DESKTOP_API_VERSION = 3`）。
 *
 * 契约：
 * - `id` 与 `META-INF/plugin.json` 完全一致；
 * - 所有导航、能力服务与 v2 交互式 Compose 面板均通过 [DesktopPluginContext] 注册，
 *   卸载或安装失败时由宿主自动撤销；
 * - UI 面板实现独立放在 `ui/AiAssistantPanel.kt`，避免纯宿主无 Compose Material 的环境提前链接 UI 类。
 */
class AiDesktopPlugin : DesktopPlugin {
    override val id: String = PLUGIN_ID

    override val requiresApi: Int = DESKTOP_API_VERSION

    override val displayName: String = "AI 助手"

    @Volatile
    private var controller: AiAssistantController? = null

    override fun install(ctx: DesktopPluginContext) {
        val pluginFilesDir = ctx.filesDir()
        val configStore = AiConfigStore(pluginFilesDir)
        val historyStore = AiHistoryStore(pluginFilesDir)
        val contextCollector = CampusContextCollector(
            agendaProvider = { ctx.agenda.items() },
            databaseFileProvider = { CampusContextCollector.defaultDatabaseFileFromPluginFilesDir(pluginFilesDir) },
        )
        val activeController = AiAssistantController(
            configStore = configStore,
            historyStore = historyStore,
            contextCollector = contextCollector,
            chatClient = OpenAiChatClient(),
            logger = ctx.logger,
        )
        controller = activeController

        // 1. 注册插件能力服务（与 META-INF/plugin.json provides 一致）
        ctx.provide(CAPABILITY_SERVICE, CAPABILITY_VERSION)

        // 2. 兼容 v1 导航元数据
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = "AI 助手",
                order = 210,
            ),
        )

        // 3. 注册 v2 交互式 Compose 对话面板
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = "AI 助手",
            order = 210,
        ) {
            ProvidePluginUiTheme {
                AiAssistantPanel(controller = activeController)
            }
        }

        ctx.logger.info("Desktop AI assistant plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.shutdown()
        controller = null
        ctx.logger.info("Desktop AI assistant plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.ai"
        const val NAV_ID = "ai.assistant.main"
        const val PANEL_ID = "ai.assistant.panel"
        const val CAPABILITY_VERSION = "desktop-ai-v2"
        val CAPABILITY_SERVICE: ServiceKey<String> = ServiceKey("hita.desktop.ai")
    }
}
