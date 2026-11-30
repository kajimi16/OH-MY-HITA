package com.stupidtree.hita.desktop.host

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopNavRegistry
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import java.io.File

/** 一次服务提供者冲突；冲突不会覆盖已有提供者。 */
data class ServiceConflict(
    val service: String,
    val existingProvider: String,
    val rejectedProvider: String,
)

/**
 * 桌面 JAR 插件的微内核。
 *
 * 契约：
 * - 服务按 `ServiceKey.name` 存储；宿主全局服务优先，插件之间先到先得。
 * - 每次 `provide`/`nav.register` 都登记撤销动作；install 失败或 uninstall 时逆序撤销。
 * - 同一插件重复注册同一服务 key 覆盖自身旧实现，撤销时恢复注册前状态。
 * - 安装失败不写 `installed.json`，不留下服务/导航项/classloader。
 * - `installFromJar` 只接受本地 JAR；SHA-256 校验由调用方显式传入，下载/网络不在本类。
 */
class DesktopPluginHost(
    private val pluginsDir: File,
    private val logger: DesktopLogger = ConsoleDesktopLogger,
) {

    private data class LoadedPlugin(
        val plugin: DesktopPlugin,
        val loaded: LoadedJarPlugin?,
        val record: InstalledPluginRecord,
    )

    private val services = LinkedHashMap<String, Any>()
    private val providers = LinkedHashMap<String, String>()
    private val installed = LinkedHashMap<String, LoadedPlugin>()
    private val scopes = LinkedHashMap<String, PluginScope>()
    private val failures = LinkedHashMap<String, Throwable>()
    private val conflicts = ArrayList<ServiceConflict>()
    private val navItems = LinkedHashMap<String, DesktopNavItem>()
    private val navOwners = LinkedHashMap<String, String>()
    private val store = InstalledPluginStore(File(pluginsDir, "installed.json"))

    init {
        pluginsDir.mkdirs()
    }

    /** 取服务；未注册或类型不匹配返回 null。 */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> service(key: ServiceKey<T>): T? = services[key.name] as? T

    /** 宿主自己提供的服务；插件卸载不会移除，插件提供同名服务会被拒绝。 */
    fun <T : Any> provideGlobal(key: ServiceKey<T>, impl: T) {
        services[key.name] = impl
        providers[key.name] = HOST_PROVIDER
    }

    /** 安装一个已经实例化的插件；用于内置插件或测试。 */
    fun install(plugin: DesktopPlugin): DesktopPlugin = installInternal(plugin, null)

    /**
     * 从本地 JAR 装载并安装。
     *
     * @param expectedSha256 非空时必须与文件一致；空值只用于本地开发。
     */
    fun installFromJar(jar: File, expectedSha256: String? = null): DesktopPlugin {
        val loaded = JarPluginLoader().load(jar, expectedSha256)
        return try {
            installInternal(loaded.plugin, loaded)
        } catch (t: Throwable) {
            runCatching { loaded.classLoader.close() }
            throw t
        }
    }

    private fun installInternal(plugin: DesktopPlugin, loaded: LoadedJarPlugin?): DesktopPlugin {
        val id = plugin.id
        if (!ID_PATTERN.matches(id)) {
            throw DesktopPluginException(id, "非法插件 id：$id")
        }
        if (installed.containsKey(id)) {
            throw DesktopPluginException(id, "插件已安装：$id")
        }
        if (plugin.requiresApi > DESKTOP_API_VERSION) {
            val error = DesktopPluginException(
                id,
                "requiresApi=${plugin.requiresApi}，宿主桌面 API=$DESKTOP_API_VERSION",
            )
            failures[id] = error
            throw error
        }

        val scope = PluginScope(id)
        val record = InstalledPluginRecord(
            id = id,
            version = loaded?.manifest?.version ?: LOCAL_VERSION,
            entryClass = loaded?.manifest?.entryClass ?: plugin.javaClass.name,
            jar = loaded?.jar?.absolutePath,
            sha256 = loaded?.sha256,
        )
        scopes[id] = scope
        installed[id] = LoadedPlugin(plugin, loaded, record)
        try {
            plugin.install(scope)
            store.write(records())
            failures.remove(id)
            logger.info("desktop plugin installed: $id")
            return plugin
        } catch (t: Throwable) {
            scope.revokeAll()
            scopes.remove(id)
            installed.remove(id)
            loaded?.classLoader?.let { runCatching { it.close() } }
            val error = if (t is DesktopPluginException) t else {
                DesktopPluginException(id, "插件安装失败：${plugin.displayName}", t)
            }
            failures[id] = error
            logger.error("desktop plugin install failed: $id", error)
            throw error
        }
    }

    /** 卸载插件；未安装返回 false。卸载失败只记录，不阻断注册撤销。 */
    fun uninstall(id: String): Boolean {
        val holder = installed[id] ?: return false
        val scope = scopes[id]
        if (scope != null) {
            runCatching { holder.plugin.uninstall(scope) }
                .onFailure { logger.error("desktop plugin uninstall hook failed: $id", it) }
            scope.revokeAll()
        }
        installed.remove(id)
        scopes.remove(id)
        runCatching { holder.loaded?.classLoader?.close() }
            .onFailure { logger.warn("desktop plugin classloader close failed: $id", it) }
        runCatching { store.write(records()) }
            .onFailure { logger.error("installed.json 写入失败", it) }
        logger.info("desktop plugin uninstalled: $id")
        return true
    }

    fun isInstalled(id: String): Boolean = installed.containsKey(id)

    fun installedIds(): Set<String> = installed.keys.toSet()

    fun records(): List<InstalledPluginRecord> = installed.values.map { it.record }

    fun conflicts(): List<ServiceConflict> = conflicts.toList()

    fun failures(): Map<String, Throwable> = failures.toMap()

    fun navEntries(): List<DesktopNavItem> =
        navItems.values.sortedWith(compareBy<DesktopNavItem> { it.order }.thenBy { it.id })

    fun close() {
        installed.keys.toList().asReversed().forEach { uninstall(it) }
    }

    private fun putNav(pluginId: String, item: DesktopNavItem) {
        if (item.id.isBlank()) return
        navItems[item.id] = item
        navOwners[item.id] = pluginId
    }

    private fun undoNav(pluginId: String, item: DesktopNavItem, previous: DesktopNavItem?, previousOwner: String?) {
        if (navOwners[item.id] != pluginId) return
        if (previous == null) {
            navItems.remove(item.id)
            navOwners.remove(item.id)
        } else {
            navItems[item.id] = previous
            if (previousOwner == null) navOwners.remove(item.id) else navOwners[item.id] = previousOwner
        }
    }

    private inner class PluginScope(private val pluginId: String) : DesktopPluginContext {
        private val undoStack = ArrayList<() -> Unit>()
        private val lock = Any()
        @Volatile
        private var revoked = false

        private fun addUndo(action: () -> Unit): Boolean = synchronized(lock) {
            if (revoked) false else {
                undoStack += action
                true
            }
        }

        override fun <T : Any> service(key: ServiceKey<T>): T? = this@DesktopPluginHost.service(key)

        override fun <T : Any> provide(key: ServiceKey<T>, impl: T) {
            if (revoked) return
            val existing = providers[key.name]
            if (existing != null && existing != pluginId) {
                synchronized(conflicts) {
                    conflicts += ServiceConflict(key.name, existing, pluginId)
                }
                logger.warn(
                    "service conflict: ${key.name} kept by $existing, rejected $pluginId",
                )
                return
            }
            val previous = services.put(key.name, impl)
            val previousProvider = providers.put(key.name, pluginId)
            val registered = addUndo {
                if (providers[key.name] == pluginId) {
                    if (previous == null) {
                        services.remove(key.name)
                        providers.remove(key.name)
                    } else {
                        services[key.name] = previous
                        if (previousProvider == null) providers.remove(key.name)
                        else providers[key.name] = previousProvider
                    }
                }
            }
            if (!registered) {
                if (previous == null) {
                    services.remove(key.name)
                    providers.remove(key.name)
                } else {
                    services[key.name] = previous
                    if (previousProvider == null) providers.remove(key.name)
                    else providers[key.name] = previousProvider
                }
            }
        }

        override fun filesDir(): File =
            File(pluginsDir, pluginId).apply { mkdirs() }

        override val logger: DesktopLogger = PrefixedLogger(
            pluginId,
            this@DesktopPluginHost.logger,
        )

        override val nav: DesktopNavRegistry = object : DesktopNavRegistry {
            override fun register(item: DesktopNavItem) {
                if (revoked) return
                val previous = navItems[item.id]
                val previousOwner = navOwners[item.id]
                if (!addUndo { undoNav(pluginId, item, previous, previousOwner) }) return
                putNav(pluginId, item)
            }

            override fun entries(): List<DesktopNavItem> = navEntries()
        }

        fun revokeAll() {
            val actions = synchronized(lock) {
                if (revoked) {
                    emptyList()
                } else {
                    revoked = true
                    undoStack.toList().also { undoStack.clear() }
                }
            }
            actions.asReversed().forEach { runCatching { it() } }
        }
    }

    private class PrefixedLogger(
        private val id: String,
        private val delegate: DesktopLogger,
    ) : DesktopLogger {
        override fun info(message: String) = delegate.info("[$id] $message")
        override fun warn(message: String, error: Throwable?) = delegate.warn("[$id] $message", error)
        override fun error(message: String, error: Throwable?) = delegate.error("[$id] $message", error)
    }

    private object ConsoleDesktopLogger : DesktopLogger {
        override fun info(message: String) = println("INFO  $message")
        override fun warn(message: String, error: Throwable?) {
            println("WARN  $message")
            error?.printStackTrace()
        }

        override fun error(message: String, error: Throwable?) {
            println("ERROR $message")
            error?.printStackTrace()
        }
    }

    companion object {
        private const val HOST_PROVIDER = "<host>"
        private const val LOCAL_VERSION = "0.0.0-local"
        private val ID_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*$")
    }
}
