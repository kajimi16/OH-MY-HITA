package com.stupidtree.hita.desktop.api

import androidx.compose.runtime.Composable

/**
 * 桌面 v2 UI 插件面板贡献项。
 *
 * - [id] 在所有已安装插件间全局唯一，作为宿主标签页路由标识。
 * - [title] 展示在桌面宿主顶部标签栏。
 * - [order] 排序权重，越小越靠前；同权重按 [id] 字典序稳定排列。
 * - [content] 由桌面宿主在安全错误边界内渲染；Compose 运行时由宿主提供（插件侧仅 `compileOnly`）。
 */
data class DesktopPanelEntry(
    val id: String,
    val title: String,
    val order: Int = 100,
    val content: @Composable () -> Unit,
)

/**
 * 桌面 UI 插件面板注册表（`DESKTOP_API_VERSION >= 2`）。
 *
 * 契约：
 * - 所有注册在插件安装失败或卸载时由宿主按逆序自动撤销。
 * - 同一插件重复注册同一 [DesktopPanelEntry.id] 覆盖自身旧面板，卸载时恢复注册前状态。
 * - 不同插件注册同一 [DesktopPanelEntry.id] 时先到先得，后来者被拒绝并记录冲突。
 */
interface DesktopPanelRegistry {
    fun register(panel: DesktopPanelEntry)

    fun registerPanel(
        id: String,
        title: String,
        order: Int = 100,
        content: @Composable () -> Unit,
    ) = register(DesktopPanelEntry(id = id, title = title, order = order, content = content))

    fun entries(): List<DesktopPanelEntry>
}

internal object NoopDesktopPanelRegistry : DesktopPanelRegistry {
    override fun register(panel: DesktopPanelEntry) = Unit

    override fun entries(): List<DesktopPanelEntry> = emptyList()
}
