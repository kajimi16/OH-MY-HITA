package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService

/**
 * 桌面端「教务进阶与实验课表」插件入口（`DESKTOP_API_VERSION = 3`）。
 *
 * 契约：
 * - `id` 与 `META-INF/plugin.json` 完全一致；
 * - 全部 Compose 面板、导航项、考试日程提供者（`hita.desktop.eas.advanced.exams`）与能力键均通过 [DesktopPluginContext] 注册；
 * - 写入动作（选课车 / 首页收藏 / 个人日程）严格受 [DesktopWriteConsentService] 门控；
 * - 严禁读取、存储、日志或展示 LIMS 第 `[14]` 列学号隐私字段。
 */
class EasAdvancedDesktopPlugin : DesktopPlugin {

    override val id: String = PLUGIN_ID

    override val requiresApi: Int = DESKTOP_API_VERSION

    override val displayName: String = "教务进阶与实验课表"

    @Volatile
    private var controller: EasAdvancedController? = null

    override fun install(ctx: DesktopPluginContext) {
        val storage = EasAdvancedStorage(ctx.filesDir())
        val client = EasAdvancedClient()
        val activeController = EasAdvancedController(
            client = client,
            storage = storage,
            logger = ctx.logger,
            importerProvider = { ctx.service(DesktopTimetableImporter.KEY) },
            webLogin = ctx.service(DesktopWebLoginService.KEY),
            sharedSessions = ctx.service(DesktopSharedSessionStore.KEY),
            writeConsent = ctx.service(DesktopWriteConsentService.KEY),
            onAgendaChanged = { ctx.agenda.notifyChanged() },
        )
        controller = activeController

        ctx.provide(CAPABILITY_SERVICE_KEY, "hita-eas-advanced-v2")
        ctx.nav.register(
            DesktopNavItem(
                id = NAV_ID,
                title = displayName,
                order = PLUGIN_ORDER,
            ),
        )
        ctx.agenda.register(EXAMS_AGENDA_PROVIDER_ID) {
            activeController.examAgendaItems()
        }
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = displayName,
            order = PLUGIN_ORDER,
        ) {
            EasAdvancedPluginPanel(
                controller = activeController,
                apiVersion = requiresApi,
            )
        }

        ctx.logger.info("EAS Advanced & Lab LIMS plugin installed (api=$requiresApi)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        controller?.close()
        controller = null
        ctx.logger.info("EAS Advanced & Lab LIMS plugin uninstalled")
    }

    companion object {
        const val PLUGIN_ID = "com.stupidtree.hita.desktop.eas.advanced"
        const val NAV_ID = "eas.advanced.nav"
        const val PANEL_ID = "eas.advanced.panel"
        const val EXAMS_AGENDA_PROVIDER_ID = "hita.desktop.eas.advanced.exams"
        const val PLUGIN_ORDER = 280
        val CAPABILITY_SERVICE_KEY = ServiceKey<String>("hita.desktop.eas.advanced")
    }
}
