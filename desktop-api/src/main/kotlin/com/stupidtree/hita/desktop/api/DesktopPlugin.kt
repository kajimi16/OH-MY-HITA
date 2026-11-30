package com.stupidtree.hita.desktop.api

/**
 * 桌面插件契约版本。
 *
 * 破坏 [DesktopPlugin]、[DesktopPluginContext]、[DesktopNavRegistry] 的公开签名时递增；
 * 纯加法不需要递增。与 Android 的 `HITA_API_VERSION` 独立。
 */
const val DESKTOP_API_VERSION = 1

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
