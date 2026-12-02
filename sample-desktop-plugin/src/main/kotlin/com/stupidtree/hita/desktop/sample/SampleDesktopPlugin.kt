package com.stupidtree.hita.desktop.sample

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext

/**
 * 桌面 JAR 插件最小示例：照着这个类改，就能写出自己的第一个插件。
 *
 * 完整步骤见教程 `docs/desktop-first-plugin.md`；只看本文件的话，记住三点：
 * 1. 入口类必须实现 [DesktopPlugin]，且 `id` 要与 `META-INF/plugin.json` 里的 `id` 完全一致；
 * 2. `requiresApi` 直接引用 [DESKTOP_API_VERSION] 常量，不要手写数字；
 * 3. `install` 里的注册一律走 [DesktopPluginContext]，宿主负责在卸载/失败时回滚。
 */
class SampleDesktopPlugin : DesktopPlugin {
    /** 插件全局唯一 id，建议用反向域名；必须与 plugin.json 的 `id` 一致，否则宿主拒绝加载。 */
    override val id: String = "com.stupidtree.hita.desktop.sample"

    /** 依赖的桌面 API 版本：引用常量即可，契约升级时跟着源码一起走。高于宿主版本时拒绝加载。 */
    override val requiresApi: Int = DESKTOP_API_VERSION

    /** 插件页展示的人类可读名称。 */
    override val displayName: String = "Sample Desktop Plugin"

    /**
     * 安装入口：宿主加载插件后调用。
     * 这里只做两件示范事——提供一个服务、注册一个导航项。
     * 注意：不要在这里做耗时操作；抛异常会导致本次安装整体回滚。
     */
    override fun install(ctx: DesktopPluginContext) {
        // 向宿主提供一个字符串服务；其他插件或宿主可用 service(GREETING_KEY) 取到它。
        // 卸载时宿主按相反顺序自动撤销，不用手动清理。
        ctx.provide(GREETING_KEY, "hello from sample desktop plugin")
        // 在桌面应用注册一个导航项：order 越小越靠前，500 是示例的排序值。
        ctx.nav.register(
            com.stupidtree.hita.desktop.api.DesktopNavItem(
                id = "sample.greeting",
                title = "Sample Plugin",
                order = 500,
            ),
        )
        ctx.logger.info("sample plugin installed")
    }

    /**
     * 卸载入口：宿主在撤销注册前调用。
     * 本示例没有需要手动释放的资源，只记一行日志；
     * 如需关闭线程、文件句柄等，请在这里处理。
     */
    override fun uninstall(ctx: DesktopPluginContext) {
        ctx.logger.info("sample plugin uninstalled")
    }

    companion object {
        /**
         * 示例服务 key：用 [ServiceKey] 声明服务类型（这里是 [String]），
         * 是插件之间共享能力的唯一方式，不要跨插件直接共享类与实例。
         */
        val GREETING_KEY = ServiceKey<String>("sample.desktop.greeting")
    }
}
