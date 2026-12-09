package com.stupidtree.hita.desktop.api

/**
 * 桌面插件契约版本。
 *
 * - v1：服务提供/消费（`ServiceKey`）与导航元数据（[DesktopNavItem]）。
 * - v2：新增交互式 Compose UI 面板（[DesktopPanelRegistry]）、今日日程 / DDL 贡献点
 *   （[DesktopAgendaRegistry]）以及宿主课表导入服务（[DesktopTimetableImporter]）；
 *   完全向后兼容 `requiresApi = 1` 的旧桌面插件。
 * - v3：宿主提供共享 UI 组件库（`:desktop-ui-kit`，`com.stupidtree.hita.desktop.uikit.*`）
 *   与插件基础设施库（`:desktop-plugin-kit`，`com.stupidtree.hita.desktop.kit.*`）；
 *   完全向后兼容 `requiresApi = 1` 与 `requiresApi = 2` 的桌面插件。
 *
 * 破坏公开契约或引入新能力基线时递增，与 Android 的 `HITA_API_VERSION` 独立。
 */
const val DESKTOP_API_VERSION = 3

/**
 * 一个纯 JVM 桌面插件。
 *
 * 契约：
 * - 插件只依赖 `:desktop-api`（以及它导出的 `:core-api`），不依赖宿主实现。
 * - [install] 中的一切注册必须通过 [DesktopPluginContext] 完成，宿主负责回滚。
 * - [install] 抛异常时，宿主撤销本次注册、关闭 classloader，并记录失败。
 * - [uninstall] 在注册撤销前调用；默认无操作。
 */
interface DesktopPlugin {
    /** 全局唯一 id，建议反向域名。 */
    val id: String

    /** 依赖的 [DESKTOP_API_VERSION]；高于宿主版本时拒绝加载。 */
    val requiresApi: Int get() = 1

    /** 人类可读名称。 */
    val displayName: String get() = id

    fun install(ctx: DesktopPluginContext)

    fun uninstall(ctx: DesktopPluginContext) {}
}
