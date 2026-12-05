package com.stupidtree.hita.desktop.host

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaProvider
import com.stupidtree.hita.desktop.api.DesktopAgendaRegistry
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopNavRegistry
import com.stupidtree.hita.desktop.api.DesktopPanelEntry
import com.stupidtree.hita.desktop.api.DesktopPanelRegistry
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 一次服务提供者冲突；冲突不会覆盖已有提供者。 */
data class ServiceConflict(
    val service: String,
    val existingProvider: String,
    val rejectedProvider: String,
)

/** 一次导航 id 冲突；不同插件不能覆盖同一 nav id。 */
data class NavConflict(
    val navId: String,
    val existingProvider: String,
    val rejectedProvider: String,
)

/** 一次 v2 UI 面板 id 冲突；不同插件不能覆盖同一 panel id。 */
data class PanelConflict(
    val panelId: String,
    val existingProvider: String,
    val rejectedProvider: String,
)

/** 一次日程提供者 id 冲突；不同插件不能覆盖同一 provider id。 */
data class AgendaConflict(
    val providerId: String,
    val existingProvider: String,
    val rejectedProvider: String,
)

/** 已注册的桌面 v2 UI 面板快照，附带归属插件元数据供宿主标签栏与错误边界展示。 */
data class RegisteredDesktopPanel(
    val pluginId: String,
    val pluginName: String,
    val entry: DesktopPanelEntry,
)

/** 由桌面插件贡献的单条日程 / DDL 快照。 */
data class ContributedAgendaItem(
    val pluginId: String,
    val providerId: String,
    val item: DesktopAgendaItem,
)

/** 宿主已安装插件的只读快照，供 UI/诊断使用。 */
data class InstalledPluginInfo(
    val record: InstalledPluginRecord,
    val displayName: String,
    val serviceCount: Int,
    val navCount: Int,
    val panelCount: Int = 0,
    val agendaProviderCount: Int = 0,
)

/**
 * 桌面 JAR 插件的微内核。
 *
 * 契约：
 * - 所有状态读取与写入都走同一把 [ReentrantLock]；安装/卸载期间外部看不到半成品。
 * - 服务按 `ServiceKey.name` 存储；宿主全局服务优先，插件之间先到先得。
 * - 每次 `provide` / `nav.register` / `panels.register` / `agenda.register` 都登记撤销动作；
 *   install 失败或 uninstall 时逆序撤销，不留任何悬空引用。
 * - 同一插件重复注册同一服务/导航/面板/日程 key 覆盖自身旧实现，撤销时恢复注册前状态。
 * - 不同插件注册同一 nav id / panel id / agenda provider id 被拒绝并记录冲突。
 * - `installed.json` 写成功后才发布到 [installed]；安装失败不写记录、不留下服务/导航/面板/日程/classloader。
 * - `installFromJar` 只接受本地 JAR；SHA-256 校验由调用方显式传入，下载/网络不在本类。
 * - install/uninstall 钩子必须是同步的；钩子内可以重入 `service`/`provide`，但不要阻塞等待其它线程。
 */
class DesktopPluginHost(
    private val pluginsDir: File,
    private val logger: DesktopLogger = ConsoleDesktopLogger,
) : AutoCloseable {

    private data class LoadedPlugin(
        val plugin: DesktopPlugin,
        val loaded: LoadedJarPlugin?,
        val record: InstalledPluginRecord,
    )

    private data class AgendaProviderSnapshot(
        val pluginId: String,
        val providerId: String,
        val provider: DesktopAgendaProvider,
    )

    private val lock = ReentrantLock()
    private val services = LinkedHashMap<String, Any>()
    private val providers = LinkedHashMap<String, String>()
    private val installed = LinkedHashMap<String, LoadedPlugin>()
    private val scopes = LinkedHashMap<String, PluginScope>()
    private val failures = LinkedHashMap<String, Throwable>()
    private val conflicts = ArrayList<ServiceConflict>()
    private val navConflicts = ArrayList<NavConflict>()
    private val panelConflicts = ArrayList<PanelConflict>()
    private val agendaConflicts = ArrayList<AgendaConflict>()
    private val navItems = LinkedHashMap<String, DesktopNavItem>()
    private val navOwners = LinkedHashMap<String, String>()
    private val panelItems = LinkedHashMap<String, DesktopPanelEntry>()
    private val panelOwners = LinkedHashMap<String, String>()
    private val agendaProviders = LinkedHashMap<String, DesktopAgendaProvider>()
    private val agendaOwners = LinkedHashMap<String, String>()
    private val agendaListeners = CopyOnWriteArrayList<() -> Unit>()
    private val store = InstalledPluginStore(File(pluginsDir, "installed.json"))

    init {
        pluginsDir.mkdirs()
    }

    /** 取服务；未注册或类型不匹配返回 null。 */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> service(key: ServiceKey<T>): T? = lock.withLock {
        services[key.name] as? T
    }

    /** 宿主自己提供的服务；插件卸载不会移除，插件提供同名服务会被拒绝。 */
    fun <T : Any> provideGlobal(key: ServiceKey<T>, impl: T) {
        lock.withLock {
            services[key.name] = impl
            providers[key.name] = HOST_PROVIDER
        }
    }

    /** 安装一个已经实例化的插件；用于内置插件或测试。 */
    fun install(plugin: DesktopPlugin): DesktopPlugin {
        val result = lock.withLock {
            installInternalLocked(plugin, null)
        }
        notifyAgendaListeners()
        return result
    }

    /**
     * 从本地 JAR 装载并安装。
     *
     * @param expectedSha256 非空时必须与文件一致；空值只用于本地开发。
     */
    fun installFromJar(jar: File, expectedSha256: String? = null, localSource: File? = null): DesktopPlugin {
        val loaded = try {
            JarPluginLoader().load(jar, expectedSha256)
        } catch (failure: Throwable) {
            lock.withLock {
                val failureId = (failure as? DesktopPluginException)?.pluginId ?: "unknown-jar"
                failures[failureId] = failure
                safeError("desktop plugin install failed: load")
            }
            throw failure
        }
        val result = lock.withLock {
            try {
                installInternalLocked(loaded.plugin, loaded, localSource = localSource?.absolutePath)
            } catch (t: Throwable) {
                runCatching { loaded.classLoader.close() }
                throw t
            }
        }
        notifyAgendaListeners()
        return result
    }

    /**
     * 在同一把锁内换版。候选和回滚副本均在停用旧插件之前校验；
     * 不先清空磁盘安装记录，故写入失败、候选钩子失败或崩溃后仍能冷启恢复旧版。
     */
    fun reloadLocalJar(id: String, candidateJar: File): DesktopPlugin {
        try {
            return lock.withLock {
                val previous = installed[id]?.record
                    ?: throw DesktopPluginException(id, "插件未安装")
                val original = previous.localSource
                    ?: throw DesktopPluginException(id, "只支持重新加载本地开发 JAR")
                val cached = previous.jar?.let(::File)
                    ?: throw DesktopPluginException(id, "缺少回滚副本")
                val digest = previous.sha256
                    ?: throw DesktopPluginException(id, "缺少回滚校验值")
                val loader = JarPluginLoader()
                var candidate: LoadedJarPlugin? = null
                var fallback: LoadedJarPlugin? = null
                try {
                    val next = loader.load(candidateJar).also { candidate = it }
                    if (next.plugin.id != id) throw DesktopPluginException(id, "重载候选 JAR 的插件标识不同")
                    val old = loader.load(cached, digest).also { fallback = it }
                    detachLocked(id, persist = false)
                    try {
                        val updated = installInternalLocked(next.plugin, next, localSource = original)
                        candidate = null // classloader ownership transferred to the running host.
                        updated
                    } catch (rejected: Throwable) {
                        try {
                            installInternalLocked(old.plugin, old, localSource = original, persist = false)
                            fallback = null
                        } catch (rollback: Throwable) {
                            rejected.addSuppressed(rollback)
                            throw DesktopPluginException(id, "热重载失败且未能恢复运行；重启将重试旧版", rejected)
                        }
                        throw DesktopPluginException(id, "热重载失败，已恢复旧版本", rejected)
                    }
                } catch (error: Throwable) {
                    failures[id] = error
                    safeError("desktop plugin reload failed: local")
                    throw error
                } finally {
                    runCatching { candidate?.classLoader?.close() }
                    runCatching { fallback?.classLoader?.close() }
                }
            }
        } finally {
            notifyAgendaListeners()
        }
    }

    private fun installInternalLocked(
        plugin: DesktopPlugin,
        loaded: LoadedJarPlugin?,
        localSource: String? = null,
        persist: Boolean = true,
    ): DesktopPlugin {
        val id = plugin.id
        if (!ID_PATTERN.matches(id)) {
            throw DesktopPluginException(id, "非法插件 id：$id")
        }
        if (installed.containsKey(id)) {
            throw DesktopPluginException(id, "插件已安装：$id")
        }
        if (plugin.requiresApi < 1 || plugin.requiresApi > DESKTOP_API_VERSION) {
            val error = DesktopPluginException(
                id,
                "requiresApi=${plugin.requiresApi}，宿主桌面 API=$DESKTOP_API_VERSION",
            )
            failures[id] = error
            throw error
        }

        val scope = PluginScope(id)
        scopes[id] = scope
        try {
            plugin.install(scope)
        } catch (t: Throwable) {
            throw failInstallLocked(plugin, scope, loaded, t, "插件安装失败")
        }

        val record = InstalledPluginRecord(
            id = id,
            version = loaded?.manifest?.version ?: LOCAL_VERSION,
            entryClass = loaded?.manifest?.entryClass ?: plugin.javaClass.name,
            jar = loaded?.jar?.absolutePath,
            sha256 = loaded?.sha256,
            localSource = localSource,
        )
        try {
            if (persist) store.write(recordsLocked() + record)
        } catch (t: Throwable) {
            throw failInstallLocked(plugin, scope, loaded, t, "installed.json 写入失败")
        }

        installed[id] = LoadedPlugin(plugin, loaded, record)
        failures.remove(id)
        // 已提交后才写 info；logger 失败不得反向回滚。
        runCatching { logger.info("desktop plugin installed: $id") }
        return plugin
    }

    private fun failInstallLocked(
        plugin: DesktopPlugin,
        scope: PluginScope,
        loaded: LoadedJarPlugin?,
        cause: Throwable,
        message: String,
    ): DesktopPluginException {
        runCatching { plugin.uninstall(scope) }
            .onFailure { safeWarn("desktop plugin uninstall after failed install failed: ${plugin.id}", it) }
        scope.revokeAll()
        scopes.remove(plugin.id)
        installed.remove(plugin.id)
        loaded?.classLoader?.let { runCatching { it.close() } }
        val error = if (cause is DesktopPluginException) cause else {
            val root = generateSequence(cause) { it.cause }.last()
            val rootMessage = root.message?.trim()?.takeIf { it.isNotEmpty() }?.take(160)
            val detail = if (rootMessage != null) "${root.javaClass.simpleName}: $rootMessage" else root.javaClass.simpleName
            DesktopPluginException(plugin.id, "$message：${plugin.displayName}（$detail）", cause)
        }
        failures[plugin.id] = error
        safeError("desktop plugin install failed: ${plugin.id}", error)
        return error
    }

    /** 卸载插件；未安装返回 false。卸载失败只记录，不阻断注册撤销。 */
    fun uninstall(id: String): Boolean {
        val removed = lock.withLock { detachLocked(id) }
        if (removed) notifyAgendaListeners()
        return removed
    }

    private fun detachLocked(id: String, persist: Boolean = true): Boolean {
        val holder = installed[id] ?: return false
        val scope = scopes[id]
        if (scope != null) {
            runCatching { holder.plugin.uninstall(scope) }
                .onFailure {
                    failures[id] = it
                    safeError("desktop plugin uninstall hook failed: $id", it)
                }
            scope.revokeAll()
        }
        installed.remove(id)
        scopes.remove(id)
        runCatching { holder.loaded?.classLoader?.close() }
            .onFailure { safeWarn("desktop plugin classloader close failed: $id", it) }
        if (persist) runCatching { store.write(recordsLocked()) }
            .onFailure { safeError("installed.json 写入失败", it) }
        runCatching { logger.info("desktop plugin uninstalled: $id") }
        return true
    }

    fun isInstalled(id: String): Boolean = lock.withLock { installed.containsKey(id) }

    fun installedIds(): Set<String> = lock.withLock { installed.keys.toSet() }

    fun records(): List<InstalledPluginRecord> = lock.withLock { recordsLocked() }

    fun installedInfo(): List<InstalledPluginInfo> = lock.withLock {
        installed.values
            .map { holder ->
                val id = holder.record.id
                InstalledPluginInfo(
                    record = holder.record,
                    displayName = holder.plugin.displayName,
                    serviceCount = providers.count { it.value == id },
                    navCount = navOwners.count { it.value == id },
                    panelCount = panelOwners.count { it.value == id },
                    agendaProviderCount = agendaOwners.count { it.value == id },
                )
            }
            .sortedBy { it.record.id }
    }

    fun conflicts(): List<ServiceConflict> = lock.withLock { conflicts.toList() }

    fun navConflicts(): List<NavConflict> = lock.withLock { navConflicts.toList() }

    fun panelConflicts(): List<PanelConflict> = lock.withLock { panelConflicts.toList() }

    fun agendaConflicts(): List<AgendaConflict> = lock.withLock { agendaConflicts.toList() }

    fun failures(): Map<String, Throwable> = lock.withLock { failures.toMap() }

    fun navEntries(): List<DesktopNavItem> = lock.withLock { navEntriesLocked() }

    fun panelEntries(): List<RegisteredDesktopPanel> = lock.withLock { panelEntriesLocked() }

    /**
     * 采集所有已注册插件的待办 / DDL。
     *
     * 单个提供者抛异常会被捕获并记录日志，不影响宿主和其他插件的日程聚合。
     */
    fun agendaItems(): List<ContributedAgendaItem> {
        val snapshots = lock.withLock {
            agendaProviders.entries.mapNotNull { (providerId, provider) ->
                val owner = agendaOwners[providerId] ?: return@mapNotNull null
                AgendaProviderSnapshot(owner, providerId, provider)
            }
        }
        val collected = ArrayList<ContributedAgendaItem>()
        for (snapshot in snapshots) {
            val items = runCatching { snapshot.provider.items() }
                .onFailure {
                    safeWarn(
                        "desktop agenda provider failed: plugin=${snapshot.pluginId} provider=${snapshot.providerId}",
                        it,
                    )
                }
                .getOrNull()
                ?: continue
            for (item in items) {
                if (item.id.isBlank() || item.title.isBlank()) continue
                collected += ContributedAgendaItem(
                    pluginId = snapshot.pluginId,
                    providerId = snapshot.providerId,
                    item = item,
                )
            }
        }
        return collected.sortedWith(
            compareBy<ContributedAgendaItem> { it.item.dueMillis }
                .thenBy { it.item.id }
                .thenBy { it.pluginId },
        )
    }

    /** 监听插件待办 / DDL 变更（安装、卸载或插件主动调用 `agenda.notifyChanged()`）。 */
    fun addAgendaChangeListener(listener: () -> Unit): AutoCloseable {
        agendaListeners += listener
        return AutoCloseable { agendaListeners.remove(listener) }
    }

    /**
     * 停止宿主：撤销注册、关闭 classloader、清理内存状态。
     *
     * 契约：
     * - 不调用插件的 `uninstall` 钩子（关闭不是用户卸载）。
     * - 不改写 `installed.json`，下次启动仍可按记录恢复。
     * - 幂等；之后可用同一个 pluginsDir 新建宿主并重新安装记录中的 JAR。
     */
    fun stop() {
        lock.withLock {
            installed.keys.toList().asReversed().forEach { id ->
                val holder = installed[id] ?: return@forEach
                scopes[id]?.revokeAll()
                scopes.remove(id)
                installed.remove(id)
                runCatching { holder.loaded?.classLoader?.close() }
                    .onFailure { safeWarn("desktop plugin classloader close failed: $id", it) }
            }
            // 诊断状态可能持有插件异常栈，停止后一并释放，避免 classloader 被引用。
            failures.clear()
            conflicts.clear()
            navConflicts.clear()
            panelConflicts.clear()
            agendaConflicts.clear()
        }
        notifyAgendaListeners()
    }

    override fun close() = stop()

    private fun recordsLocked(): List<InstalledPluginRecord> =
        installed.values.map { it.record }

    private fun navEntriesLocked(): List<DesktopNavItem> =
        navItems.values.sortedWith(compareBy<DesktopNavItem> { it.order }.thenBy { it.id })

    private fun panelEntriesLocked(): List<RegisteredDesktopPanel> =
        panelItems.values
            .sortedWith(compareBy<DesktopPanelEntry> { it.order }.thenBy { it.id })
            .mapNotNull { entry ->
                val ownerId = panelOwners[entry.id] ?: return@mapNotNull null
                val ownerName = installed[ownerId]?.plugin?.displayName ?: ownerId
                RegisteredDesktopPanel(
                    pluginId = ownerId,
                    pluginName = ownerName,
                    entry = entry,
                )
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

    private fun putPanel(pluginId: String, entry: DesktopPanelEntry) {
        if (entry.id.isBlank()) return
        panelItems[entry.id] = entry
        panelOwners[entry.id] = pluginId
    }

    private fun undoPanel(
        pluginId: String,
        entry: DesktopPanelEntry,
        previous: DesktopPanelEntry?,
        previousOwner: String?,
    ) {
        if (panelOwners[entry.id] != pluginId) return
        if (previous == null) {
            panelItems.remove(entry.id)
            panelOwners.remove(entry.id)
        } else {
            panelItems[entry.id] = previous
            if (previousOwner == null) panelOwners.remove(entry.id) else panelOwners[entry.id] = previousOwner
        }
    }

    private fun putAgenda(pluginId: String, providerId: String, provider: DesktopAgendaProvider) {
        if (providerId.isBlank()) return
        agendaProviders[providerId] = provider
        agendaOwners[providerId] = pluginId
    }

    private fun undoAgenda(
        pluginId: String,
        providerId: String,
        previous: DesktopAgendaProvider?,
        previousOwner: String?,
    ) {
        if (agendaOwners[providerId] != pluginId) return
        if (previous == null) {
            agendaProviders.remove(providerId)
            agendaOwners.remove(providerId)
        } else {
            agendaProviders[providerId] = previous
            if (previousOwner == null) agendaOwners.remove(providerId) else agendaOwners[providerId] = previousOwner
        }
    }

    private fun notifyAgendaListeners() {
        for (listener in agendaListeners) {
            runCatching { listener() }
                .onFailure { safeWarn("desktop agenda listener failed", it) }
        }
    }

    private fun safeWarn(message: String, error: Throwable? = null) {
        runCatching { logger.warn(message, error) }
    }

    private fun safeError(message: String, error: Throwable? = null) {
        runCatching { logger.error(message, error) }
    }

    private inner class PluginScope(private val pluginId: String) : DesktopPluginContext {
        private val undoStack = ArrayList<() -> Unit>()
        private val undoLock = Any()
        @Volatile
        private var revoked = false

        private fun addUndo(action: () -> Unit): Boolean = synchronized(undoLock) {
            if (revoked) false else {
                undoStack += action
                true
            }
        }

        override fun <T : Any> service(key: ServiceKey<T>): T? = this@DesktopPluginHost.service(key)

        override fun <T : Any> provide(key: ServiceKey<T>, impl: T) {
            lock.withLock {
                if (revoked) return@withLock
                val existing = providers[key.name]
                if (existing != null && existing != pluginId) {
                    conflicts += ServiceConflict(key.name, existing, pluginId)
                    safeWarn(
                        "service conflict: ${key.name} kept by $existing, rejected $pluginId",
                    )
                    return@withLock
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
        }

        override fun filesDir(): File =
            File(pluginsDir, pluginId).apply { mkdirs() }

        override val logger: DesktopLogger = PrefixedLogger(
            pluginId,
            this@DesktopPluginHost.logger,
        )

        override val nav: DesktopNavRegistry = object : DesktopNavRegistry {
            override fun register(item: DesktopNavItem) {
                lock.withLock {
                    if (revoked || item.id.isBlank()) return@withLock
                    val existingOwner = navOwners[item.id]
                    if (existingOwner != null && existingOwner != pluginId) {
                        navConflicts += NavConflict(item.id, existingOwner, pluginId)
                        safeWarn(
                            "nav conflict: ${item.id} kept by $existingOwner, rejected $pluginId",
                        )
                        return@withLock
                    }
                    val previous = navItems[item.id]
                    val previousOwner = existingOwner
                    if (!addUndo { undoNav(pluginId, item, previous, previousOwner) }) return@withLock
                    putNav(pluginId, item)
                }
            }

            override fun entries(): List<DesktopNavItem> = this@DesktopPluginHost.navEntries()
        }

        override val panels: DesktopPanelRegistry = object : DesktopPanelRegistry {
            override fun register(panel: DesktopPanelEntry) {
                lock.withLock {
                    if (revoked || panel.id.isBlank()) return@withLock
                    val existingOwner = panelOwners[panel.id]
                    if (existingOwner != null && existingOwner != pluginId) {
                        panelConflicts += PanelConflict(panel.id, existingOwner, pluginId)
                        safeWarn(
                            "panel conflict: ${panel.id} kept by $existingOwner, rejected $pluginId",
                        )
                        return@withLock
                    }
                    val previous = panelItems[panel.id]
                    val previousOwner = existingOwner
                    if (!addUndo { undoPanel(pluginId, panel, previous, previousOwner) }) return@withLock
                    putPanel(pluginId, panel)
                }
            }

            override fun entries(): List<DesktopPanelEntry> =
                this@DesktopPluginHost.panelEntries().map { it.entry }
        }

        override val agenda: DesktopAgendaRegistry = object : DesktopAgendaRegistry {
            override fun register(providerId: String, provider: DesktopAgendaProvider) {
                var registered = false
                lock.withLock {
                    if (revoked || providerId.isBlank()) return@withLock
                    val existingOwner = agendaOwners[providerId]
                    if (existingOwner != null && existingOwner != pluginId) {
                        agendaConflicts += AgendaConflict(providerId, existingOwner, pluginId)
                        safeWarn(
                            "agenda conflict: $providerId kept by $existingOwner, rejected $pluginId",
                        )
                        return@withLock
                    }
                    val previous = agendaProviders[providerId]
                    val previousOwner = existingOwner
                    if (!addUndo { undoAgenda(pluginId, providerId, previous, previousOwner) }) return@withLock
                    putAgenda(pluginId, providerId, provider)
                    registered = true
                }
                if (registered && !lock.isHeldByCurrentThread) {
                    notifyAgendaListeners()
                }
            }

            override fun notifyChanged() {
                if (!revoked && !lock.isHeldByCurrentThread) {
                    notifyAgendaListeners()
                }
            }

            override fun items(): List<DesktopAgendaItem> =
                this@DesktopPluginHost.agendaItems().map { it.item }
        }

        fun revokeAll() {
            val actions = synchronized(undoLock) {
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
