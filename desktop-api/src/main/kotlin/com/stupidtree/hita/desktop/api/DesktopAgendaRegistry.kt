package com.stupidtree.hita.desktop.api

/** 插件贡献的待办 / DDL 状态。 */
enum class DesktopAgendaStatus {
    PENDING,
    IN_PROGRESS,
    DONE,
    OVERDUE,
}

/**
 * 桌面插件向宿主「今日日程」贡献的单条待办 / DDL。
 *
 * 供 Grader、GeniusTA、待办与示例插件统一接入，宿主按 [dueMillis] 排序聚合并展示。
 */
data class DesktopAgendaItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val dueMillis: Long,
    val sourceLabel: String,
    val status: DesktopAgendaStatus = DesktopAgendaStatus.PENDING,
    val actionUrl: String? = null,
)

/**
 * 动态提供待办 / DDL 列表的插件提供者。
 *
 * 宿主在采集时会隔离单个提供者抛出的异常，防止故障插件影响宿主或其他插件。
 */
fun interface DesktopAgendaProvider {
    fun items(): List<DesktopAgendaItem>
}

/**
 * 桌面宿主待办 / DDL 贡献注册表（`DESKTOP_API_VERSION >= 2`）。
 *
 * 契约：
 * - [register] 绑定到当前插件生命周期；插件安装失败或卸载时自动撤销。
 * - 同一插件重复注册同一 [providerId] 覆盖自身旧提供者；不同插件冲突时先到先得。
 * - 插件内部待办数据变更后可调用 [notifyChanged] 触发宿主「今日日程」即时刷新。
 */
interface DesktopAgendaRegistry {
    fun register(providerId: String, provider: DesktopAgendaProvider)

    fun notifyChanged() {}

    fun items(): List<DesktopAgendaItem>
}

internal object NoopDesktopAgendaRegistry : DesktopAgendaRegistry {
    override fun register(providerId: String, provider: DesktopAgendaProvider) = Unit

    override fun items(): List<DesktopAgendaItem> = emptyList()
}
