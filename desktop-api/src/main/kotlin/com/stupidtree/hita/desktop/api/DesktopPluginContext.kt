package com.stupidtree.hita.desktop.api

import com.stupidtree.hita.api.ServiceKey
import java.io.File

/** 宿主提供给插件的最小日志接口；实现由宿主决定输出位置。 */
interface DesktopLogger {
    fun info(message: String)

    fun warn(message: String, error: Throwable? = null)

    fun error(message: String, error: Throwable? = null)
}

/**
 * 桌面插件唯一的宿主入口。
 *
 * 契约：
 * - [provide] 注册的服务在插件卸载时按相反顺序撤销。
 * - 宿主全局服务优先；插件之间先提供者胜出，后来者被拒绝并记录冲突。
 * - 同一插件重复注册同一 key 覆盖自身旧实现，卸载时恢复到注册前。
 * - [filesDir] 位于宿主插件根目录下，调用时确保存在。
 * - [logger] 自动带插件 id 前缀，不把异常栈直接写到标准输出。
 */
interface DesktopPluginContext {
    fun <T : Any> service(key: ServiceKey<T>): T?

    fun <T : Any> provide(key: ServiceKey<T>, impl: T)

    fun filesDir(): File

    val logger: DesktopLogger

    val nav: DesktopNavRegistry

    /** v2 交互式 Compose UI 面板注册表；提供默认空实现以保持 v1 自定义上下文兼容。 */
    val panels: DesktopPanelRegistry
        get() = NoopDesktopPanelRegistry

    /** v2 今日日程 / DDL 贡献注册表；提供默认空实现以保持 v1 自定义上下文兼容。 */
    val agenda: DesktopAgendaRegistry
        get() = NoopDesktopAgendaRegistry
}
