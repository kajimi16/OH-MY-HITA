package com.stupidtree.hita.desktop.api

/** 桌面侧导航贡献项；首版只有文本与排序，图标/路由由 UI 阶段补充。 */
data class DesktopNavItem(
    val id: String,
    val title: String,
    val order: Int = 100,
)

/**
 * 插件可注册的导航贡献点。
 *
 * 注册随插件卸载撤销；同一插件重复注册同一 id 覆盖自身旧项。
 */
interface DesktopNavRegistry {
    fun register(item: DesktopNavItem)

    fun entries(): List<DesktopNavItem>
}
