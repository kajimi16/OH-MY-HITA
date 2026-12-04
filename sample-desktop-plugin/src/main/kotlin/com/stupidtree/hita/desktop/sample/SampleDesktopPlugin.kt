package com.stupidtree.hita.desktop.sample

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 桌面 JAR 插件 v2 示例：展示服务注册、v1 导航兼容、v2 交互式 Compose UI 面板与今日日程 DDL 接入。
 *
 * 记住三点：
 * 1. 入口类必须实现 [DesktopPlugin]，且 `id` 要与 `META-INF/plugin.json` 里的 `id` 完全一致；
 * 2. `requiresApi` 直接引用 [DESKTOP_API_VERSION] 常量，Compose 依赖必须保持 `compileOnly`；
 * 3. `install` 里的服务、导航、面板与日程提供者一律通过 [DesktopPluginContext] 注册，宿主负责在卸载/失败时回滚。
 */
class SampleDesktopPlugin : DesktopPlugin {
    override val id: String = "com.stupidtree.hita.desktop.sample"

    override val requiresApi: Int = DESKTOP_API_VERSION

    override val displayName: String = "Sample Desktop Plugin"

    private val sampleAgendaEnabled = AtomicBoolean(true)
    private val interactionCounter = AtomicInteger(0)

    override fun install(ctx: DesktopPluginContext) {
        // 1. 服务注册（v1/v2 通用）
        ctx.provide(GREETING_KEY, "hello from sample desktop plugin")

        // 2. 导航元数据（保持与 v1 兼容）
        ctx.nav.register(
            DesktopNavItem(
                id = "sample.greeting",
                title = "Sample Plugin",
                order = 500,
            ),
        )

        // 3. v2 日程 / DDL 提供者：可在面板里实时开关，卸载时自动撤销
        ctx.agenda.register(AGENDA_PROVIDER_ID) {
            if (!sampleAgendaEnabled.get()) {
                emptyList()
            } else {
                val tonightMillis = LocalDate.now()
                    .atTime(23, 59)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                listOf(
                    DesktopAgendaItem(
                        id = SAMPLE_AGENDA_ITEM_ID,
                        title = "示例实验报告提交（Sample Plugin）",
                        subtitle = "来自 DESKTOP_API_VERSION = 2 示例插件的动态 DDL，可在「示例插件」面板中切换显示",
                        dueMillis = tonightMillis,
                        sourceLabel = "示例插件",
                        status = DesktopAgendaStatus.PENDING,
                    ),
                )
            }
        }

        // 4. v2 交互式 Compose UI 面板（Compose 运行时由宿主提供，插件侧仅 compileOnly）
        val importerAvailable = ctx.service(DesktopTimetableImporter.KEY) != null
        ctx.panels.registerPanel(
            id = PANEL_ID,
            title = "示例插件",
            order = 500,
        ) {
            SamplePluginPanel(
                pluginId = id,
                apiVersion = requiresApi,
                importerAvailable = importerAvailable,
                initialCount = interactionCounter.get(),
                initialAgendaEnabled = sampleAgendaEnabled.get(),
                onCountChanged = { interactionCounter.set(it) },
                onAgendaEnabledChanged = { enabled ->
                    sampleAgendaEnabled.set(enabled)
                    ctx.agenda.notifyChanged()
                },
            )
        }

        ctx.logger.info("sample plugin v2 installed (importerAvailable=$importerAvailable)")
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        sampleAgendaEnabled.set(false)
        ctx.logger.info("sample plugin uninstalled")
    }

    companion object {
        val GREETING_KEY = ServiceKey<String>("sample.desktop.greeting")
        const val PANEL_ID = "sample.panel"
        const val AGENDA_PROVIDER_ID = "sample.agenda"
        const val SAMPLE_AGENDA_ITEM_ID = "sample.ddl.demo"
    }
}
