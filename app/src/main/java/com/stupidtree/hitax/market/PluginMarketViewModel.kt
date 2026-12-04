package com.stupidtree.hitax.market

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import com.google.gson.Gson
import com.stupidtree.hita.api.HITA_API_VERSION
import com.stupidtree.hita.resolver.InstallReason
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionError
import com.stupidtree.hita.resolver.ResolutionErrorCode
import com.stupidtree.hitax.BuildConfig
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.plugin.BuiltinPluginManager
import com.stupidtree.hitax.plugin.PluginPrefs
import com.stupidtree.hitax.uiplugin.InstalledUiPlugin
import com.stupidtree.hitax.uiplugin.UiPluginManager
import java.io.File
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 插件市场的状态与操作。Fragment 只负责渲染。
 */
class PluginMarketViewModel(application: Application) : AndroidViewModel(application) {

    data class Item(
        val entry: MarketPlugin,
        val installed: Boolean,
        val enabled: Boolean,
        val update: Boolean = false,
        val localOnly: Boolean = false,
        val installedVersion: String? = null,
    )

    private data class IndexReadResult(
        val index: MarketIndex,
        val base: String?,
        val fromCache: Boolean,
        val cachedAtMillis: Long? = null,
    )

    data class SwitchProgress(val percent: Int, val message: String)

    data class PresetSwitchTarget(val presetId: String, val shell: String?)

    private val installer = PluginInstaller(application, (application as HApplication).pluginHost)
    private val executor = Executors.newSingleThreadExecutor()
    private val gson = Gson()

    val items = MutableLiveData<List<Item>>(emptyList())
    val message = MutableLiveData<String?>(null)
    val status = MutableLiveData<String?>(null)
    /** 部分自定义源读取失败时的非致命警告（官方插件仍正常展示）。 */
    val sourceWarning = MutableLiveData<String?>(null)
    /** 远端拉取失败并回退到本地 [IndexCache] 时的顶部横幅状态。 */
    val offlineCacheState = MutableLiveData(OfflineCacheBannerState.HIDDEN)
    /** 已装插件可更新汇总（跳过本地侧载插件）。 */
    val updateSummary = MutableLiveData(MarketUpdateSummary.EMPTY)
    /** 是否正在执行显式「检查全部更新」。 */
    val checkingUpdates = MutableLiveData(false)
    /** 最近一次检查更新的结果（供更新汇总栏展示可读摘要或失败原因）。 */
    val updateCheckOutcome = MutableLiveData<UpdateCheckOutcome?>(null)
    /** 通过本地侧载安装的插件 id 集合。 */
    val localInstalledIds = MutableLiveData<Set<String>>(emptySet())
    /** 本地导入文件解析完成后的预览，供 Fragment 弹出确认弹窗。 */
    val localImportPreview = MutableLiveData<LocalPluginInspection?>(null)
    val loading = MutableLiveData(true)
    val loadError = MutableLiveData<String?>(null)
    val apkPlugins = MutableLiveData<List<ApkPlugin>>(emptyList())

    private val builtin = BuiltinPluginManager(application)

    /** 内置插件（可卸载/恢复）。 */
    val builtinPlugins = MutableLiveData<List<BuiltinPluginManager.Row>>(emptyList())

    /** 内置插件变更后需要重建界面（tab / 导航项集合已变）。 */
    val reloadUi = MutableLiveData(false)

    private val uiPluginManager = UiPluginManager(application)

    /**
     * 界面插件 prepare 阶段的 staging 根目录。
     * 放在 filesDir 而不是 cacheDir：Android 的 installd 会在 cache 超配额时
     * 异步清理 cache/ui-staging，大整合包下载中途会触发 ENOENT。
     */
    private val uiStagingRoot = File(application.filesDir, "ui-staging")
    private val localImportRoot = File(application.filesDir, "local-import-staging")

    init {
        // 清理旧版本遗留在 cache 的 staging。
        File(application.cacheDir, "ui-staging").deleteRecursively()
        localImportRoot.deleteRecursively()
    }

    /** 运行时界面插件（Compose 容器，独立 APK）。 */
    val uiPlugins = MutableLiveData<List<InstalledUiPlugin>>(emptyList())

    /** 索引里可安装 / 可更新的界面插件。 */
    val availableUiPlugins = MutableLiveData<List<UiMarketPlugin>>(emptyList())

    /** 索引里的整合包（可选字段）。 */
    val presets = MutableLiveData<List<MarketPreset>>(emptyList())

    /** 当前生效的整合包 id；切换成功后更新。 */
    val activePresetId = MutableLiveData<String?>(PresetStateStore.activeId(application))

    /** 0–100 的切换进度；null 表示没有正在进行的切换。 */
    val applyProgress = MutableLiveData<SwitchProgress?>(null)

    /** 一次性成功事件：市场据此启动目标 UI 并关闭自己。 */
    val presetSwitch = MutableLiveData<PresetSwitchTarget?>(null)

    fun consumePresetSwitch() {
        presetSwitch.value = null
    }

    /** 索引是否已完成一次读取（成功或失败），用于区分“还在加载”和“没有预设”。 */
    val presetsLoaded = MutableLiveData(false)

    /** 可选插件源（默认源 + 自定义源）。 */
    val sources = MutableLiveData<List<MarketSource>>(emptyList())

    /** 其它来源（非当前源）里可更新的插件数量。 */
    val pendingUpdates = MutableLiveData(0)
    val pluginStats = MutableLiveData<Map<String, MarketStat>>(emptyMap())
    private val apkRepository = ApkPluginRepository(application)
    private val trustStore = PluginTrustStore(application)
    private val dependencyCatalog = PluginCatalogRepository()
    private val dependencyManager by lazy {
        PluginDependencyManager(
            getApplication(),
            installer,
            (getApplication() as HApplication).pluginHost,
            uiPluginManager,
            trustStore,
            dependencyCatalog,
        )
    }

    /** 最近一次成功读取的合并索引与多源归属；单插件安装的依赖解析必须基于同一份快照。 */
    @Volatile
    private var lastIndex: MarketIndex? = null

    @Volatile
    private var lastMergedCatalog: PluginCatalogRepository.MergedCatalog? = null

    @Volatile
    private var pendingDependencyInstall: PendingDependencyInstall? = null

    data class DependencyConfirmation(
        val pluginName: String,
        val dependencies: List<String>,
        val unverified: List<String>,
    )

    /** 未验证 required 依赖需要用户二次确认；Fragment 负责展示。 */
    val dependencyConfirmation = MutableLiveData<DependencyConfirmation?>(null)

    private data class PendingDependencyInstall(
        val job: PluginDependencyManager.Job,
        val name: String,
        val unverified: List<String>,
    )

    /** 当前默认索引位置（远端 URL 或本地目录），供相对地址解析。 */
    @Volatile
    private var lastIndexBase: String? = null

    fun indexBase(): String? = lastIndexBase

    fun originOf(pluginId: String): PluginCatalogRepository.SourceOrigin? =
        lastMergedCatalog?.originOf(pluginId)

    fun indexBaseFor(pluginId: String): String? =
        originOf(pluginId)?.indexBase ?: lastIndexBase

    fun isFromCustomSource(pluginId: String): Boolean =
        originOf(pluginId)?.isCustom == true

    /** 从持久化同步当前整合包；首启在别的 ViewModel 应用后，市场需要重新读取。 */
    fun syncActivePreset() {
        activePresetId.value = PresetStateStore.activeId(ctx())
    }

    private fun cacheDirFor(url: String): File {
        val name = java.security.MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return File(cacheDir, name)
    }

    private val cacheDir: File = File(application.filesDir, "market-cache")

    init {
        refresh()
    }

    /** 一键检查已安装插件更新：重新拉取已启用源索引并反馈可读检查结果。 */
    fun checkUpdates() {
        checkingUpdates.postValue(true)
        refresh(explicitUpdateCheck = true)
    }

    /** 索引可能在远端，读取放到后台线程；按优先级聚合全部已启用插件源。 */
    fun refresh(explicitUpdateCheck: Boolean = false) {
        loading.postValue(true)
        loadError.postValue(null)
        sourceWarning.postValue(null)
        status.postValue(if (explicitUpdateCheck) "正在检查已装插件更新…" else "正在读取插件索引…")
        presetsLoaded.postValue(false)
        executor.execute {
            ensureDemoIndex()
            apkPlugins.postValue(
                runCatching { apkRepository.discover() }
                    .onFailure { android.util.Log.e("PluginMarket", "discover apk plugins failed", it) }
                    .getOrDefault(emptyList())
            )
            builtinPlugins.postValue(builtin.rows())
            val allSources = MarketSources.all(ctx())
            sources.postValue(allSources)
            val enabledSources = MarketSources.enabledSources(ctx())
            val uiInstalledList = uiPluginManager.installed()
            uiPlugins.postValue(uiInstalledList)
            availableUiPlugins.postValue(emptyList())
            val installedList = installer.installed()
            val installed = installedList.map { it.id }.toSet()
            val enabled = installedList.filter { installer.isEnabled(it.id) }.map { it.id }.toSet()
            val installedVersions = installedList.associate { it.id to it.version }
            val localIds = MarketSources.localInstalledIds(ctx())
            localInstalledIds.postValue(localIds)

            val loadedSources = mutableListOf<PluginCatalogRepository.IndexedSource>()
            val failedCustomNames = mutableListOf<String>()
            val offlineTimestamps = mutableListOf<Long>()
            val offlineSourceNames = mutableListOf<String>()
            var anyOffline = false
            var firstError: Throwable? = null

            enabledSources.forEachIndexed { priority, source ->
                val isCustom = priority > 0
                runCatching { readIndex(source) }
                    .onSuccess { result ->
                        if (result.fromCache) {
                            anyOffline = true
                            offlineSourceNames += source.name
                            result.cachedAtMillis?.takeIf { it > 0L }?.let { offlineTimestamps += it }
                        }
                        loadedSources += PluginCatalogRepository.IndexedSource(
                            index = result.index,
                            sourceUrl = source.url,
                            indexBase = result.base,
                            priority = priority,
                            sourceName = source.name,
                            isCustom = isCustom,
                        )
                    }
                    .onFailure { error ->
                        if (firstError == null) firstError = error
                        android.util.Log.w(
                            "PluginMarket",
                            "readIndex failed for ${source.name} (${source.url}): ${error.message}",
                        )
                        if (isCustom) {
                            failedCustomNames += source.name
                        } else {
                            failedCustomNames += source.name
                        }
                    }
            }

            if (loadedSources.isNotEmpty()) {
                val merged = dependencyCatalog.mergeCatalog(loadedSources)
                val index = merged.index
                lastMergedCatalog = merged
                lastIndexBase = loadedSources.first().indexBase
                lastIndex = index

                val marketDexIds = index.plugins.map { it.id }.toSet()
                val dexItems = index.plugins.map {
                    val installedVer = installedVersions[it.id]
                    Item(
                        entry = it,
                        installed = it.id in installed,
                        enabled = it.id in enabled,
                        update = installedVer != null &&
                            it.id !in localIds &&
                            PluginVersion.isNewer(it.version, installedVer),
                        localOnly = false,
                        installedVersion = installedVer,
                    )
                } + installedList
                    .filter { it.id !in marketDexIds }
                    .map {
                        Item(
                            entry = it,
                            installed = true,
                            enabled = it.id in enabled,
                            update = false,
                            localOnly = true,
                            installedVersion = it.version,
                        )
                    }

                items.postValue(dexItems)
                availableUiPlugins.postValue(index.uiPlugins)
                presets.postValue(index.presets.orEmpty())
                backfillLayoutIfNeeded(index.presets.orEmpty())
                presetsLoaded.postValue(true)

                val warningText = if (failedCustomNames.isNotEmpty()) {
                    ctx().getString(
                        com.stupidtree.hitax.R.string.market_source_partial_error,
                        failedCustomNames.joinToString("、"),
                    )
                } else {
                    null
                }
                sourceWarning.postValue(warningText)
                val bannerState = OfflineCacheBannerState.from(
                    anyFromCache = anyOffline,
                    cachedTimestamps = offlineTimestamps,
                    offlineSourceNames = offlineSourceNames,
                )
                offlineCacheState.postValue(bannerState)
                status.postValue(
                    when {
                        warningText != null -> warningText
                        anyOffline -> "网络不可用，正在显示缓存索引"
                        else -> null
                    },
                )
                val pendingOutside = countUpdatesOutsideActive()
                pendingUpdates.postValue(pendingOutside)
                val summary = MarketUpdateSummary.compute(
                    installedUi = uiInstalledList,
                    availableUi = index.uiPlugins,
                    installedDex = installedList,
                    availableDex = index.plugins,
                    localInstalledIds = localIds,
                    externalUpdatableCount = pendingOutside,
                )
                updateSummary.postValue(summary)
                val outcome = if (anyOffline) {
                    UpdateCheckOutcome.Offline(summary, bannerState.cachedAtMillis)
                } else {
                    UpdateCheckOutcome.Success(summary, System.currentTimeMillis())
                }
                if (explicitUpdateCheck) {
                    updateCheckOutcome.postValue(outcome)
                    message.postValue(outcome.formatFeedbackMessage())
                    checkingUpdates.postValue(false)
                } else {
                    // 联网或缓存刷新完成后同步最新检查摘要，清除过时的失败态。
                    updateCheckOutcome.postValue(outcome)
                }
                loading.postValue(false)
            } else {
                val localOnlyDex = installedList.map {
                    Item(
                        entry = it,
                        installed = true,
                        enabled = it.id in enabled,
                        update = false,
                        localOnly = true,
                        installedVersion = it.version,
                    )
                }
                items.postValue(localOnlyDex)
                availableUiPlugins.postValue(emptyList())
                presets.postValue(emptyList())
                presetsLoaded.postValue(true)
                offlineCacheState.postValue(OfflineCacheBannerState.HIDDEN)
                val summary = MarketUpdateSummary.compute(
                    installedUi = uiInstalledList,
                    availableUi = emptyList(),
                    installedDex = installedList,
                    availableDex = emptyList(),
                    localInstalledIds = localIds,
                    externalUpdatableCount = 0,
                )
                updateSummary.postValue(summary)
                val errMsg = firstError?.message ?: "未知错误"
                loadError.postValue(errMsg)
                status.postValue("读取索引失败：$errMsg")
                if (explicitUpdateCheck) {
                    val failure = UpdateCheckOutcome.Failure(errMsg)
                    updateCheckOutcome.postValue(failure)
                    message.postValue(failure.formatFeedbackMessage())
                    checkingUpdates.postValue(false)
                }
                loading.postValue(false)
            }
        }
    }

    /**
     * 存量补写：老版本宿主、或索引尚未发布 tabs 时装过整合包的用户，
     * 本地只有 preset_id、没有 tabs_json。索引补上 tabs 后在这里补写一次，
     * 避免必须手动重新应用整合包才能看到新布局。
     */
    fun refreshPluginStats(ids: List<String>) {
        if (ids.isEmpty()) return
        executor.execute {
            val url = URL(
                com.stupidtree.hitax.BuildConfig.USAGE_BASE_URL.trimEnd('/') + "/api/market/stats?ids=" +
                    URLEncoder.encode(ids.take(50).joinToString(","), "UTF-8")
            )
            runCatching {
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 8_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("Accept", "application/json")
                try {
                    if (conn.responseCode !in 200..299) return@runCatching
                    val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val stats = root.optJSONObject("stats") ?: return@runCatching
                    val out = LinkedHashMap<String, MarketStat>()
                    stats.keys().forEach { id ->
                        val obj = stats.optJSONObject(id) ?: return@forEach
                        out[id] = MarketStat(
                            downloads = obj.optLong("downloads", 0),
                            activeUsers = obj.optLong("activeUsers", 0),
                        )
                    }
                    pluginStats.postValue(out)
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    private fun backfillLayoutIfNeeded(presets: List<MarketPreset>) {
        val activeId = PresetStateStore.activeId(ctx()) ?: return
        val tabs = PresetLayoutSync.tabsToBackfill(activeId, PresetLayoutStore.tabs(ctx()), presets) ?: return
        PresetLayoutStore.save(ctx(), activeId, tabs)
        reloadUi.postValue(true)
    }

    /** 统计安装来源不在当前启用源列表中、且非本地侧载、但在原来源里有新版本的插件数量。 */
    private fun countUpdatesOutsideActive(): Int {
        val enabledUrls = MarketSources.enabledSources(ctx()).map { it.url }.toSet()
        val ui = uiPluginManager.installed()
            .filterNot { MarketSources.isLocalInstall(ctx(), it.id) }
        val dex = installer.installed()
            .filterNot { MarketSources.isLocalInstall(ctx(), it.id) }
        val sources = (ui.map { it.id } + dex.map { it.id })
            .mapNotNull { id -> sourceForRemote(id) }
            .filter { it.url.isNotBlank() && it.url !in enabledUrls }
            .distinctBy { it.url }
        var count = 0
        sources.forEach { source ->
            val result = runCatching { readIndex(source) }.getOrNull() ?: return@forEach
            ui.filter { sourceForRemote(it.id)?.url == source.url }.forEach { installed ->
                val entry = result.index.uiPlugins.firstOrNull { it.id == installed.id }
                if (entry != null && PluginVersion.isNewer(entry.version, installed.version)) count++
            }
            dex.filter { sourceForRemote(it.id)?.url == source.url }.forEach { installed ->
                val entry = result.index.plugins.firstOrNull { it.id == installed.id }
                if (entry != null && PluginVersion.isNewer(entry.version, installed.version)) count++
            }
        }
        return count
    }

    private fun sourceForRemote(id: String): MarketSource? {
        val recorded = MarketSources.installSource(ctx(), id)
        if (recorded == MarketSources.LOCAL_INSTALL_SOURCE) return null
        return if (recorded.isNullOrBlank()) MarketSources.defaultSource() else MarketSource("recorded", recorded)
    }

    fun activeSource(): MarketSource = MarketSources.defaultSource()

    fun toggleSource(source: MarketSource, enabled: Boolean) {
        MarketSources.setEnabled(ctx(), source, enabled)
        sources.postValue(MarketSources.all(ctx()))
        refresh()
    }

    fun selectSource(source: MarketSource) {
        MarketSources.setActive(ctx(), source)
        refresh()
    }

    fun addSource(name: String, url: String): String? {
        val error = MarketSources.add(ctx(), name, url)
        if (error == null) {
            sources.postValue(MarketSources.all(ctx()))
            refresh()
        }
        return error
    }

    fun removeSource(source: MarketSource) {
        MarketSources.remove(ctx(), source)
        sources.postValue(MarketSources.all(ctx()))
        refresh()
    }

    private fun ctx(): Application = getApplication()

    fun supported(plugin: ApkPlugin): Boolean = apkRepository.supported(plugin)

    fun isVerified(id: String): Boolean = trustStore.isVerified(id)

    fun install(entry: MarketPlugin) {
        executor.execute { installDex(entry, setOf(entry.id)) }
    }

    /**
     * 单插件 dex 安装：先解析 required 闭包，再按拓扑序安装；optional 不自动装。
     *
     * 根插件已在 Fragment 完成信任确认，因此默认把根 id 放进 `confirmed`；
     * required 依赖里的未验证 dex 仍会触发 [dependencyConfirmation]。
     */
    private fun installDex(entry: MarketPlugin, confirmed: Set<String>) {
        val index = lastIndex
        if (index == null) {
            // 索引尚未加载：退回旧路径，保持旧行为。
            val beforeNav = navIds()
            val error = runCatching { installDexBlocking(entry) }.exceptionOrNull()
            if (error == null && navIds() != beforeNav) reloadUi.postValue(true)
            post(error?.let { "安装失败：${it.message}" } ?: "已安装 ${entry.name}")
            return
        }
        val origin = originOf(entry.id)
        val job = PluginDependencyManager.Job(
            rootId = entry.id,
            rootVersion = entry.version,
            type = PluginType.DEX,
            index = index,
            indexBase = origin?.indexBase ?: lastIndexBase,
            sourceUrl = origin?.sourceUrl ?: activeSource().url,
            sources = lastMergedCatalog?.sources,
        )
        runInstallJob(job, entry.name, confirmed, isUiRoot = false)
    }

    private fun installDexBlocking(entry: MarketPlugin) {
        val minApi = entry.minHostApi ?: 1
        require(minApi <= HITA_API_VERSION) {
            "插件需要宿主 API $minApi，当前 ${HITA_API_VERSION}"
        }
        val origin = originOf(entry.id)
        installer.install(entry, origin?.indexBase ?: lastIndexBase)
        MarketSources.recordInstall(ctx(), entry.id, origin?.sourceUrl ?: activeSource().url)
    }

    fun uninstall(entry: MarketPlugin) {
        executor.execute {
            val beforeNav = navIds()
            val error = runCatching { installer.uninstall(entry.id) }.exceptionOrNull()
            if (error == null && navIds() != beforeNav) reloadUi.postValue(true)
            post(error?.let { "卸载失败：${it.message}" } ?: "已卸载 ${entry.name}")
        }
    }

    fun uninstallBuiltin(row: BuiltinPluginManager.Row, purgeData: Boolean) {
        executor.execute {
            val error = runCatching { builtin.uninstall(row.id, purgeData) }.exceptionOrNull()
            message.postValue(error?.let { "卸载失败：${it.message}" } ?: "已卸载 ${row.name}")
            builtinPlugins.postValue(builtin.rows())
            sources.postValue(MarketSources.all(ctx()))
            uiPlugins.postValue(uiPluginManager.installed())
            if (error == null) reloadUi.postValue(true)
        }
    }

    /** 开关语义：启用=安装，停用=卸载但保留数据；变更后重建界面。 */
    fun setBuiltinEnabled(row: BuiltinPluginManager.Row, enabled: Boolean) {
        executor.execute {
            CompositionStore.clearPresetDisabled(
                ctx(),
                CompositionTarget(CompositionKind.BUILTIN, row.id),
            )
            val error = runCatching { builtin.setEnabled(row.id, enabled) }.exceptionOrNull()
            message.postValue(error?.let { "操作失败：${it.message}" } ?: null)
            builtinPlugins.postValue(builtin.rows())
            if (error == null) reloadUi.postValue(true)
        }
    }

    fun setUiPluginEnabled(plugin: InstalledUiPlugin, enabled: Boolean) {
        executor.execute {
            CompositionStore.clearPresetDisabled(
                ctx(),
                CompositionTarget(CompositionKind.UI, plugin.id),
            )
            uiPluginManager.setEnabled(plugin.id, enabled)
            uiPlugins.postValue(uiPluginManager.installed())
            if (hasMainTab(plugin)) reloadUi.postValue(true)
        }
    }

    private fun hasMainTab(plugin: InstalledUiPlugin): Boolean =
        com.stupidtree.hita.api.RuntimeUiService.CAP_MAIN_TAB in plugin.capabilities ||
            !plugin.mainTabs.isNullOrEmpty()

    private fun navIds(): Set<String> =
        (ctx() as HApplication).pluginHost.nav.entries().map { it.id }.toSet()

    /** 停用保留已下载文件，只从内核卸载；启用重新装载。 */
    fun setMarketEnabled(entry: MarketPlugin, enabled: Boolean) {
        executor.execute {
            CompositionStore.clearPresetDisabled(
                ctx(),
                CompositionTarget(CompositionKind.DEX, entry.id),
            )
            val error = runCatching { installer.setEnabled(entry.id, enabled) }.exceptionOrNull()
            message.postValue(error?.let { "操作失败：${it.message}" } ?: null)
            refresh()
        }
    }

    fun setApkEnabled(packageName: String, enabled: Boolean) {
        PluginPrefs.setDisabled(getApplication(), "apk:$packageName", !enabled)
    }

    fun installBuiltin(row: BuiltinPluginManager.Row) {
        executor.execute {
            val error = runCatching { builtin.install(row.id) }.exceptionOrNull()
            message.postValue(error?.let { "启用失败：${it.message}" } ?: "已启用 ${row.name}")
            builtinPlugins.postValue(builtin.rows())
            sources.postValue(MarketSources.all(ctx()))
            uiPlugins.postValue(uiPluginManager.installed())
            if (error == null) reloadUi.postValue(true)
        }
    }


    /** 从市场索引安装/更新界面插件（相对 URL 按索引地址解析）。 */
    fun installUiPluginFromUrl(entry: UiMarketPlugin, indexBase: String?) {
        executor.execute { installUi(entry, indexBase, emptySet()) }
    }

    private fun installUi(entry: UiMarketPlugin, indexBase: String?, confirmed: Set<String>) {
        val app = getApplication<Application>()
        val index = lastIndex
        val origin = originOf(entry.id)
        val effectiveBase = origin?.indexBase ?: indexBase ?: lastIndexBase
        val effectiveSourceUrl = origin?.sourceUrl ?: activeSource().url
        if (index == null) {
            val error = runCatching { installUiBlocking(entry, effectiveBase, sourceUrl = effectiveSourceUrl) }.exceptionOrNull()
            message.postValue(
                error?.let { app.getString(com.stupidtree.hitax.R.string.plugin_ui_install_failed, it.message ?: "") }
                    ?: app.getString(com.stupidtree.hitax.R.string.plugin_ui_installed, entry.name),
            )
            uiPlugins.postValue(uiPluginManager.installed())
            return
        }
        val job = PluginDependencyManager.Job(
            rootId = entry.id,
            rootVersion = entry.version,
            type = PluginType.UI,
            index = index,
            indexBase = effectiveBase,
            sourceUrl = effectiveSourceUrl,
            sources = lastMergedCatalog?.sources,
        )
        runInstallJob(job, entry.name, confirmed, isUiRoot = true)
    }

    /** 执行一次依赖事务并统一把结果转成进度与消息。必须在单线程 executor 内调用。 */
    private fun runInstallJob(
        job: PluginDependencyManager.Job,
        name: String,
        confirmed: Set<String>,
        isUiRoot: Boolean,
    ) {
        val app = getApplication<Application>()
        applyProgress.postValue(SwitchProgress(30, "正在解析插件依赖…"))
        val beforeNav = navIds()
        val onProgress: (String) -> Unit = { text ->
            applyProgress.postValue(SwitchProgress(55, text))
        }
        when (val outcome = dependencyManager.install(job, confirmed, onProgress)) {
            is PluginDependencyManager.Outcome.Success -> {
                applyProgress.postValue(null)
                val dependencies = outcome.plan.nodes
                    .filter { it.reason != InstallReason.ROOT }
                    .joinToString("、") { "${it.manifest.name} ${it.manifest.version}" }
                val afterUi = uiPluginManager.installed()
                uiPlugins.postValue(afterUi)
                val touchedUiIds = outcome.plan.nodes
                    .filter { it.manifest.type == PluginType.UI }
                    .map { it.manifest.id.value }
                    .toSet()
                val touchedMainTab = afterUi.any { it.id in touchedUiIds && hasMainTab(it) }
                if (touchedMainTab || navIds() != beforeNav) reloadUi.postValue(true)
                val base = if (isUiRoot) {
                    app.getString(com.stupidtree.hitax.R.string.plugin_ui_installed, name)
                } else {
                    "已安装 $name"
                }
                post(if (dependencies.isEmpty()) base else "$base（自动安装依赖：$dependencies）")
            }
            is PluginDependencyManager.Outcome.ConfirmationRequired -> {
                applyProgress.postValue(null)
                pendingDependencyInstall = PendingDependencyInstall(
                    job = job,
                    name = name,
                    unverified = outcome.unverified.map { it.value },
                )
                val required = outcome.plan.nodes
                    .filter { it.reason != InstallReason.ROOT }
                    .map { "${it.manifest.name} ${it.manifest.version}" }
                dependencyConfirmation.postValue(
                    DependencyConfirmation(
                        pluginName = name,
                        dependencies = required,
                        unverified = outcome.unverified.map { it.value },
                    ),
                )
                message.postValue(
                    "安装 $name 需要确认未验证依赖：" +
                        outcome.unverified.joinToString("、") { it.value },
                )
            }
            is PluginDependencyManager.Outcome.Failure -> {
                applyProgress.postValue(null)
                uiPlugins.postValue(uiPluginManager.installed())
                post("安装失败：" + dependencyErrorsText(outcome.errors))
            }
        }
    }

    /** 用户确认未验证依赖后继续安装。 */
    fun confirmDependencyInstall() {
        val pending = pendingDependencyInstall ?: return
        pendingDependencyInstall = null
        dependencyConfirmation.value = null
        executor.execute {
            runInstallJob(
                pending.job,
                pending.name,
                (pending.unverified + pending.job.rootId).toSet(),
                isUiRoot = pending.job.type == PluginType.UI,
            )
        }
    }

    fun cancelDependencyInstall() {
        pendingDependencyInstall = null
        dependencyConfirmation.value = null
        applyProgress.value = null
    }

    private fun dependencyErrorsText(errors: List<ResolutionError>): String =
        errors.joinToString("；") { error ->
            val id = error.pluginId?.value
            when (error.code) {
                ResolutionErrorCode.INVALID_MANIFEST -> "${id ?: "插件"} 清单无效"
                ResolutionErrorCode.UNKNOWN_PLUGIN -> "索引缺少 ${id ?: error.requirement}"
                ResolutionErrorCode.NO_SATISFYING_VERSION ->
                    "${id ?: error.requirement} 没有满足 ${error.requirement} 的版本"
                ResolutionErrorCode.MISSING_CAPABILITY -> "没有插件提供 ${error.requirement}"
                ResolutionErrorCode.CONFLICT -> "冲突：${error.detail ?: error.requirement}"
                ResolutionErrorCode.CYCLE -> "循环依赖：${error.requirement.orEmpty()}"
                ResolutionErrorCode.HOST_API_TOO_LOW -> "${id ?: "插件"} 需要更高宿主版本"
                ResolutionErrorCode.HOST_API_TOO_HIGH -> "${id ?: "插件"} 不支持当前宿主版本"
                ResolutionErrorCode.ABI_MISMATCH -> "${id ?: "插件"} 基于旧 ABI，需更新版本"
                ResolutionErrorCode.SDK_TOO_LOW -> "${id ?: "插件"} 需要更高 Android 版本"
                ResolutionErrorCode.COMPOSE_MISMATCH -> "${id ?: "插件"} 的 Compose 版本与宿主不一致"
                ResolutionErrorCode.EXCLUDED_BY_SAFETY -> "${id ?: "插件"} 已被宿主安全开关停用"
                ResolutionErrorCode.AMBIGUOUS_PROVIDER -> "依赖提供者冲突：${error.requirement}"
                ResolutionErrorCode.AMBIGUOUS_ARTIFACT -> "${id ?: "插件"} 在不同源上校验值不一致"
                ResolutionErrorCode.BUSY -> "另一个安装正在进行"
                ResolutionErrorCode.ROLLED_BACK -> "安装失败，已回滚：${error.detail.orEmpty()}"
                ResolutionErrorCode.INSTALL_FAILED -> "${id ?: "插件"} 安装失败：${error.detail.orEmpty()}"
                ResolutionErrorCode.RECOVERY_REQUIRED -> "回滚未完成：${error.detail.orEmpty()}"
                else -> error.message()
            }
        }

    /**
     * 准备阶段：下载界面插件 APK 到 staging 并校验 sha256；不触碰已安装版本。
     */
    private fun prepareUi(entry: UiMarketPlugin, indexBase: String?): File {
        require(entry.sha256.matches(Regex("^[a-fA-F0-9]{64}$"))) {
            "索引缺少有效的 sha256，拒绝安装"
        }
        val minApi = entry.minHostApi ?: 1
        require(minApi <= HITA_API_VERSION) {
            "插件需要宿主 API $minApi，当前 ${HITA_API_VERSION}"
        }
        val dir = File(uiStagingRoot, entry.id)
        dir.deleteRecursively()
        dir.mkdirs()
        val file = File(dir, "plugin.apk")
        try {
            PluginFetch.download(entry.url, indexBase, file)
            val actual = uiPluginManager.sha256Of(file)
            require(actual.equals(entry.sha256, ignoreCase = true)) {
                "sha256 校验失败：期望 ${entry.sha256}，实际 $actual"
            }
            return file
        } catch (t: Throwable) {
            dir.deleteRecursively()
            throw t
        }
    }

    /** 把已准备好的文件装进 ui_plugins 并记录来源；不访问网络。 */
    private fun attachUi(
        entry: UiMarketPlugin,
        file: File,
        reloadOnMainTab: Boolean = true,
        sourceUrl: String = activeSource().url,
    ): InstalledUiPlugin {
        val installed = uiPluginManager.installFile(file, entry.sha256)
        MarketSources.recordInstall(ctx(), installed.id, sourceUrl)
        if (reloadOnMainTab && hasMainTab(installed)) reloadUi.postValue(true)
        return installed
    }

    /** 兼容包装：prepare + attach，并清理 staging。 */
    private fun installUiBlocking(
        entry: UiMarketPlugin,
        indexBase: String?,
        reloadOnMainTab: Boolean = true,
        sourceUrl: String = activeSource().url,
    ): InstalledUiPlugin {
        val file = prepareUi(entry, indexBase)
        return try {
            attachUi(entry, file, reloadOnMainTab, sourceUrl)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }


    /**
     * 应用整合包：按清单安装缺失插件；已安装的跳过。
     * 已停用的内置插件会重新启用；未受信任的 dex 插件不会静默安装。
     */
    fun applyPreset(preset: MarketPreset) {
        executor.execute {
            fun fail(text: String) {
                applyProgress.postValue(null)
                message.postValue(text)
            }
            val switchStartedAt = android.os.SystemClock.elapsedRealtime()
            applyProgress.postValue(SwitchProgress(5, "正在准备切换…"))
            val minHost = preset.minHostApi ?: 1
            if (minHost > HITA_API_VERSION) {
                fail("整合包需要宿主 API $minHost，当前 $HITA_API_VERSION")
                return@execute
            }
            if (preset.refs().isEmpty()) {
                fail("整合包没有插件清单，已取消")
                return@execute
            }
            val invalidKinds = preset.refs()
                .map { it.normalizedKind() }
                .filterNot { it in setOf("ui", "dex", "builtin") }
                .distinct()
            if (invalidKinds.isNotEmpty()) {
                fail("整合包含未知插件类型：${invalidKinds.joinToString()}")
                return@execute
            }
            applyProgress.postValue(SwitchProgress(15, "正在计算组合差异…"))
            // 在单线程执行器内读取，连续点击时第二次能看到第一次刚写入的 active preset。
            val activeId = PresetStateStore.activeId(ctx())
            val previous = previousPresetFor(
                activeId = activeId,
                nextId = preset.id,
                live = activeId?.let { id -> presets.value?.firstOrNull { it.id == id } },
                saved = CompositionStore.savedPreset(ctx()),
            )
            val ui = availableUiPlugins.value.orEmpty().associateBy { it.id }
            val dex = items.value.orEmpty().associateBy { it.entry.id }
            val installedUi = uiPluginManager.installed().associateBy { it.id }
            val installedDex = installer.installed().associateBy { it.id }
            val builtins = builtin.rows().associateBy { it.id }
            // 应用整合包是显式启用请求：目标里的必选插件即使当前被停用，也应由本次
            // 对账重新启用。否则 HITA-L/CUTE 自动停用的旧 UI 会被误判成 USER 停用，
            // 导致切回 HITA Android 时 requiredDisabled 直接中止。
            val requiredRefs = preset.refs().filter { it.isRequired() }
            fun requiredIds(kind: String): Set<String> = requiredRefs
                .filter { it.normalizedKind() == kind }
                .map { it.id }
                .toSet()
            val requiredUi = requiredIds("ui")
            val requiredDex = requiredIds("dex")
            val requiredBuiltin = requiredIds("builtin")
            val userDisabled = mapOf(
                CompositionKind.UI to CompositionStore.effectiveUserDisabled(
                    ctx(),
                    CompositionKind.UI,
                    installedUi.values.filterNot { it.enabled }.map { it.id }.toSet(),
                ).filterNot { it in requiredUi }.toSet(),
                CompositionKind.DEX to CompositionStore.effectiveUserDisabled(
                    ctx(),
                    CompositionKind.DEX,
                    installedDex.keys.filterNot { installer.isEnabled(it) }.toSet(),
                ).filterNot { it in requiredDex }.toSet(),
                CompositionKind.BUILTIN to CompositionStore.effectiveUserDisabled(
                    ctx(),
                    CompositionKind.BUILTIN,
                    builtins.keys.filter { PluginPrefs.isDisabled(ctx(), it) }.toSet(),
                ).filterNot { it in requiredBuiltin }.toSet(),
            )
            val plan = CompositionResolver.resolve(
                baseIds = builtins.keys,
                next = preset,
                previous = previous,
                available = mapOf(
                    CompositionKind.UI to ui.keys,
                    CompositionKind.DEX to dex.keys,
                    CompositionKind.BUILTIN to builtins.keys,
                ),
                installed = mapOf(
                    CompositionKind.UI to installedUi.keys,
                    CompositionKind.DEX to installedDex.keys,
                    CompositionKind.BUILTIN to builtins.values
                        .filter { it.installed }
                        .map { it.id }
                        .toSet(),
                ),
                userDisabled = userDisabled,
                killSwitches = CompositionStore.killSwitches(ctx()),
            )
            val requiredMissing = plan.blockingRequiredMissing()
            if (requiredMissing.isNotEmpty()) {
                fail(
                    "整合包缺少必选插件：" + requiredMissing.joinToString {
                        "${it.id}（${it.kind.name.lowercase()}）"
                    },
                )
                return@execute
            }
            val requiredDisabled = plan.blockingRequiredDisabled()
            if (requiredDisabled.isNotEmpty()) {
                fail(
                    "整合包必选插件被停用：" + requiredDisabled.joinToString {
                        "${it.id}（${it.source.name.lowercase()}）"
                    },
                )
                return@execute
            }
            val state = CompositionState(
                installed = mapOf(
                    CompositionKind.UI to installedUi.keys,
                    CompositionKind.DEX to installedDex.keys,
                    CompositionKind.BUILTIN to builtins.values
                        .filter { it.installed }
                        .map { it.id }
                        .toSet(),
                ),
                enabled = mapOf(
                    CompositionKind.UI to installedUi.values
                        .filter { it.enabled }
                        .map { it.id }
                        .toSet(),
                    CompositionKind.DEX to installedDex.keys
                        .filter { installer.isEnabled(it) }
                        .toSet(),
                    CompositionKind.BUILTIN to builtins.values
                        .filter { it.installed }
                        .map { it.id }
                        .toSet(),
                ),
            )
            CompositionStore.record(ctx(), plan, state)
            applyProgress.postValue(SwitchProgress(35, "正在安装/启用目标插件…"))

            // 准备阶段只下载/校验/落 staging；任何必选失败都在 reconcile 之前中止。
            val artifacts = mutableMapOf<CompositionTarget, PreparedArtifact>()
            val prepareTotal = CompositionReconciler.actions(plan, state)
                .filterIsInstance<CompositionAction.Install>()
                .count { it.kind != CompositionKind.BUILTIN }
            val prepareIndex = AtomicInteger(0)
            val materializer = object : CompositionMaterializer {
                override fun prepare(
                    kind: CompositionKind,
                    id: String,
                ): Result<PreparedArtifact> = runCatching {
                    val index = prepareIndex.incrementAndGet()
                    applyProgress.postValue(
                        SwitchProgress(35, "正在下载/校验插件 $index/$prepareTotal：$id…"),
                    )
                    when (kind) {
                        CompositionKind.UI -> {
                            val entry = ui[id] ?: error("索引缺失")
                            val file = prepareUi(entry, indexBaseFor(entry.id))
                            PreparedArtifact.Ui(entry, file, entry.sha256)
                        }
                        CompositionKind.DEX -> {
                            val entry = dex[id]?.entry ?: error("索引缺失")
                            if (!trustStore.isVerified(entry.id)) {
                                error("未受信任，需手动安装")
                            }
                            installer.prepare(entry, indexBaseFor(entry.id))
                        }
                        CompositionKind.BUILTIN -> error("内置插件不需要 artifact")
                    }
                }.onSuccess { artifacts[CompositionTarget(kind, id)] = it }
                    .onFailure { android.util.Log.e("PluginApply", "prepare failed ${kind.name}:$id", it) }

                override fun cleanup() {
                    runCatching { installer.cleanupStaging() }
                    artifacts.values.filterIsInstance<PreparedArtifact.Ui>()
                        .forEach { it.file.parentFile?.deleteRecursively() }
                    artifacts.clear()
                }
            }

            val compositionExecutor = object : CompositionExecutor {
                override fun install(kind: CompositionKind, id: String): Result<Boolean> {
                    return when (kind) {
                        CompositionKind.UI -> {
                            val artifact = artifacts[CompositionTarget(kind, id)]
                                as? PreparedArtifact.Ui
                                ?: return Result.failure(IllegalStateException("界面插件未准备"))
                            runCatching {
                                attachUi(
                                    artifact.entry,
                                    artifact.file,
                                    reloadOnMainTab = false,
                                    sourceUrl = originOf(artifact.entry.id)?.sourceUrl ?: activeSource().url,
                                )
                            }.map { hasMainTab(it) }
                        }
                        CompositionKind.DEX -> {
                            val artifact = artifacts[CompositionTarget(kind, id)]
                                as? PreparedArtifact.Dex
                                ?: return Result.failure(IllegalStateException("插件未准备"))
                            val before = navIds()
                            runCatching { installer.attach(artifact); navIds() != before }
                        }
                        CompositionKind.BUILTIN -> runCatching {
                            builtin.setEnabled(id, true).getOrThrow()
                            true
                        }
                    }.onFailure { android.util.Log.e("PluginApply", "install failed ${kind.name}:$id", it) }
                }

                override fun enable(kind: CompositionKind, id: String): Result<Boolean> = when (kind) {
                    CompositionKind.UI -> {
                        val row = installedUi[id]
                            ?: uiPluginManager.installed().firstOrNull { it.id == id }
                        if (row != null && uiPluginManager.setEnabled(id, true)) {
                            Result.success(hasMainTab(row))
                        } else {
                            Result.failure(IllegalStateException("启用失败"))
                        }
                    }
                    CompositionKind.DEX -> {
                        val before = navIds()
                        runCatching {
                            installer.setEnabled(id, true)
                            navIds() != before
                        }
                    }
                    CompositionKind.BUILTIN -> builtin.setEnabled(id, true).map { true }
                }

                override fun restore(
                    kind: CompositionKind,
                    id: String,
                    installed: Boolean,
                    enabled: Boolean,
                ): Result<Boolean> = when (kind) {
                    CompositionKind.UI -> runCatching {
                        if (!installed) {
                            uiPluginManager.uninstall(id)
                            true
                        } else {
                            uiPluginManager.setEnabled(id, enabled)
                        }
                    }
                    CompositionKind.DEX -> runCatching {
                        if (!installed) {
                            installer.uninstall(id)
                            true
                        } else if (installer.isEnabled(id) == enabled) {
                            false
                        } else {
                            installer.setEnabled(id, enabled)
                            true
                        }
                    }
                    CompositionKind.BUILTIN -> runCatching {
                        if (!installed) {
                            builtin.uninstall(id, purge = false).getOrThrow()
                            true
                        } else {
                            builtin.setEnabled(id, enabled).getOrThrow()
                            true
                        }
                    }
                }

                override fun disable(kind: CompositionKind, id: String): Result<Boolean> = when (kind) {
                    CompositionKind.UI ->
                        if (uiPluginManager.setEnabled(id, false)) {
                            Result.success(true)
                        } else {
                            Result.failure(IllegalStateException("停用失败"))
                        }
                    CompositionKind.DEX -> {
                        val before = navIds()
                        runCatching {
                            installer.setEnabled(id, false)
                            navIds() != before
                        }
                    }
                    CompositionKind.BUILTIN -> builtin.setEnabled(id, false).map { true }
                }
            }
            applyProgress.postValue(SwitchProgress(55, "正在停用旧组合并启用新组合…"))
            val report = CompositionReconciler.executePrepared(
                plan = plan.forPresetApplication(),
                state = state,
                materializer = materializer,
                executor = compositionExecutor,
            )
            CompositionStore.recordResult(ctx(), plan, state, report)
            applyProgress.postValue(SwitchProgress(85, "正在保存组合状态…"))
            val installed = report.installed
            val enabled = report.enabled
            val skipped = report.skipped
            val disabledOld = report.disabled
            val targetShell = PresetStateStore.shellForPreset(preset.id, preset.shell)
            val reloadNeeded = report.reloadNeeded || previous?.shell != targetShell
            val failures = report.failures
            val optionalFailures = report.optionalFailures
            if (report.canActivate) {
                // active preset / shell / tabs 必须一次提交；否则冷启动可能读到半状态。
                val committed = PresetStateStore.saveUi(
                    ctx(),
                    preset.id,
                    targetShell,
                    preset.tabs,
                )
                if (!committed) {
                    fail("切换失败：无法保存整合包状态，已保留旧组合")
                    refresh()
                    return@execute
                }
                CompositionStore.savePreset(ctx(), preset)
                activePresetId.postValue(preset.id)
                // 切换通常很快；至少让用户看到进度窗口，避免一闪而过。
                val remain = 650 - (android.os.SystemClock.elapsedRealtime() - switchStartedAt)
                if (remain > 0) Thread.sleep(remain)
                applyProgress.postValue(SwitchProgress(100, "正在切换界面…"))
                // HITA-Android 的 shell 是宿主映射出来的，不要只按 preset.shell 判断。
                presetSwitch.postValue(
                    PresetSwitchTarget(preset.id, PresetStateStore.activeShell(ctx())),
                )
            } else {
                applyProgress.postValue(null)
            }

            val summary = buildString {
                append("整合包 ${preset.name}：安装 $installed")
                if (enabled > 0) append("，启用 $enabled")
                append("，跳过 $skipped")
                if (disabledOld > 0) append("，停用旧组合 $disabledOld")
                if (report.rolledBack > 0) append("，回滚 ${report.rolledBack}")
                val allFailures = failures + optionalFailures + report.rollbackFailures
                if (allFailures.isNotEmpty()) append("，失败 ${allFailures.size}")
            }
            val allFailures = report.allFailures
            message.postValue(if (allFailures.isEmpty()) summary else summary + "；" + allFailures.joinToString("；"))
            if (reloadNeeded && !report.canActivate) reloadUi.postValue(true)
            refresh()
        }
    }

    /** 一键更新：每个插件优先回到它安装时的索引源解析新版本，跳过本地侧载插件。 */
    fun updateAll() {
        executor.execute {
            val app = getApplication<Application>()
            val defaultSrc = MarketSources.defaultSource()
            val uiInstalled = uiPluginManager.installed()
                .filterNot { MarketSources.isLocalInstall(app, it.id) }
            val dexInstalled = installer.installed()
                .filterNot { MarketSources.isLocalInstall(app, it.id) }

            fun sourceOf(id: String): MarketSource {
                val recorded = MarketSources.installSource(app, id)
                return if (recorded.isNullOrBlank()) defaultSrc else MarketSource("recorded", recorded)
            }

            val sources = (uiInstalled.map { it.id } + dexInstalled.map { it.id })
                .map { sourceOf(it) }
                .distinctBy { it.url }
            val indexes = sources.associate { source ->
                source.url to runCatching { readIndex(source) }.getOrNull()
            }

            var ok = 0
            var fail = 0
            uiInstalled.forEach { installed ->
                val source = sourceOf(installed.id)
                val result = indexes[source.url] ?: return@forEach
                val entry = result.index.uiPlugins.firstOrNull { it.id == installed.id }
                    ?: return@forEach
                if (!PluginVersion.isNewer(entry.version, installed.version)) return@forEach
                runCatching {
                    val file = prepareUi(entry, result.base ?: source.url)
                    try {
                        attachUi(entry, file, reloadOnMainTab = false, sourceUrl = source.url)
                    } finally {
                        file.parentFile?.deleteRecursively()
                    }
                }.onSuccess { ok++ }.onFailure { fail++ }
            }
            dexInstalled.forEach { installed ->
                val source = sourceOf(installed.id)
                val result = indexes[source.url] ?: return@forEach
                val entry = result.index.plugins.firstOrNull { it.id == installed.id }
                    ?: return@forEach
                if (!PluginVersion.isNewer(entry.version, installed.version)) return@forEach
                runCatching {
                    val minApi = entry.minHostApi ?: 1
                    require(minApi <= HITA_API_VERSION) {
                        "插件需要宿主 API $minApi，当前 ${HITA_API_VERSION}"
                    }
                    installer.install(entry, result.base ?: source.url)
                }.onSuccess { ok++ }.onFailure { fail++ }
            }
            uiPlugins.postValue(uiPluginManager.installed())
            val updatedMainTab = uiInstalled.any { installed ->
                hasMainTab(installed) &&
                    (indexes[sourceOf(installed.id).url]?.index?.uiPlugins
                        ?.firstOrNull { it.id == installed.id }
                        ?.let { PluginVersion.isNewer(it.version, installed.version) } == true)
            }
            if (updatedMainTab) reloadUi.postValue(true)
            message.postValue(
                when {
                    ok == 0 && fail == 0 -> "没有可更新的插件"
                    fail == 0 -> "已更新 $ok 个插件"
                    else -> "更新完成：成功 $ok，失败 $fail"
                }
            )
            refresh()
        }
    }

    /**
     * 本地导入阶段 1：把 SAF 选择的 `.apk`/`.dex` 拷贝到应用私有 staging 并检查元数据与 API 兼容。
     * 不执行插件代码，检查完成后通过 [localImportPreview] 交给 Fragment 弹确认弹窗。
     */
    fun inspectLocalPlugin(uri: Uri, displayName: String) {
        val kind = LocalPluginInspector.detectKind(displayName)
        if (kind == null) {
            message.postValue(ctx().getString(com.stupidtree.hitax.R.string.market_import_local_unsupported))
            return
        }
        executor.execute {
            localImportRoot.deleteRecursively()
            localImportRoot.mkdirs()
            val ext = if (kind == LocalPluginKind.UI_APK) ".apk" else ".dex"
            val staged = File(localImportRoot, "import-${System.currentTimeMillis()}$ext")
            runCatching {
                val input = ctx().contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("无法读取所选文件")
                input.use { stream ->
                    staged.outputStream().use { out -> stream.copyTo(out) }
                }
                val baseInspection = LocalPluginInspector.inspect(staged, displayName, HITA_API_VERSION)
                if (baseInspection.kind == LocalPluginKind.DEX && !baseInspection.hasEmbeddedManifest) {
                    val pluginClasses = installer.discoverPluginEntryClasses(
                        staged,
                        baseInspection.candidateEntryClasses,
                    )
                    if (pluginClasses.isNotEmpty()) {
                        val best = pluginClasses.first()
                        baseInspection.copy(
                            entryClass = best,
                            candidateEntryClasses = pluginClasses,
                        )
                    } else {
                        baseInspection
                    }
                } else {
                    baseInspection
                }
            }.onSuccess { inspection ->
                localImportPreview.postValue(inspection)
            }.onFailure { error ->
                localImportRoot.deleteRecursively()
                message.postValue("本地导入检查失败：${error.message ?: "未知错误"}")
            }
        }
    }

    /** 本地导入阶段 2：用户确认后执行安全安装，并将安装来源记录为 `"local"`。 */
    fun confirmLocalImport(inspection: LocalPluginInspection, entryClassOverride: String? = null) {
        localImportPreview.value = null
        executor.execute {
            try {
                when (inspection.kind) {
                    LocalPluginKind.UI_APK -> {
                        val installed = uiPluginManager.installFile(inspection.file, inspection.sha256)
                        MarketSources.recordInstall(
                            ctx(),
                            installed.id,
                            MarketSources.LOCAL_INSTALL_SOURCE,
                        )
                        uiPlugins.postValue(uiPluginManager.installed())
                        if (hasMainTab(installed)) reloadUi.postValue(true)
                        post("已从本地导入界面插件：${installed.name} v${installed.version}")
                    }
                    LocalPluginKind.DEX -> {
                        val resolvedEntryClass = entryClassOverride?.trim()?.takeIf { it.isNotEmpty() }
                            ?: inspection.entryClass
                        require(resolvedEntryClass.isNotBlank()) {
                            ctx().getString(com.stupidtree.hitax.R.string.market_import_local_entry_required)
                        }
                        val beforeNav = navIds()
                        val entry = MarketPlugin(
                            id = inspection.id,
                            name = inspection.name,
                            version = inspection.version,
                            apiVersion = inspection.requiresApi,
                            url = inspection.displayName,
                            sha256 = inspection.sha256,
                            entryClass = resolvedEntryClass,
                            size = inspection.fileSize,
                            minHostApi = inspection.minHostApi ?: inspection.requiresApi,
                            maxHostApi = inspection.maxHostApi,
                            apiAbi = inspection.apiAbi,
                            minSdk = inspection.minSdk,
                            requires = inspection.requires,
                            provides = inspection.provides,
                            requiresApi = inspection.requiresApi,
                            trustTier = "community",
                        )
                        val installed = installer.installLocal(
                            sourceDex = inspection.file,
                            entry = entry,
                            discoverFromPlugin = !inspection.hasEmbeddedManifest,
                        )
                        MarketSources.recordInstall(
                            ctx(),
                            installed.id,
                            MarketSources.LOCAL_INSTALL_SOURCE,
                        )
                        if (navIds() != beforeNav) reloadUi.postValue(true)
                        post("已从本地导入逻辑插件：${installed.name} v${installed.version}")
                    }
                }
            } catch (t: Throwable) {
                message.postValue("本地导入失败：${t.message ?: "未知错误"}")
            } finally {
                localImportRoot.deleteRecursively()
            }
        }
    }

    fun cancelLocalImport() {
        localImportPreview.value = null
        executor.execute { localImportRoot.deleteRecursively() }
    }

    fun uninstallUiPlugin(plugin: InstalledUiPlugin) {
        executor.execute {
            runCatching { uiPluginManager.uninstall(plugin.id) }
            uiPlugins.postValue(uiPluginManager.installed())
            if (hasMainTab(plugin)) reloadUi.postValue(true)
            message.postValue("已卸载 ${plugin.name}")
        }
    }

    fun consumeReloadUi() {
        reloadUi.value = false
    }

    /** 消息只消费一次，避免旋转屏幕后重复弹。 */
    fun consumeMessage() {
        message.value = null
    }

    private fun post(text: String) {
        message.postValue(text)
        refresh()
    }

    /**
     * @return 索引内容、解析相对地址的基准、是否来自本地缓存、以及缓存保存时间戳。
     * 远端读取失败时回退到上次成功缓存，缓存也没有才抛错。
     */
    private fun readIndex(): IndexReadResult =
        readIndex(MarketSources.active(ctx()))

    private fun readIndex(source: MarketSource): IndexReadResult {
        val ctx = getApplication<Application>()
        if (source.url.isBlank()) {
            val file = File(ctx.filesDir, "market/index.json")
            if (!file.isFile) {
                // 空壳首次启动：内置索引已被 ensureDemoIndex 释放；仍缺失时回退官方源。
                ensureDemoIndex()
            }
            if (!file.isFile) {
                throw IllegalStateException("市场索引缺失，请在设置中添加官方源")
            }
            return IndexReadResult(
                index = gson.fromJson(file.readText(), MarketIndex::class.java),
                base = file.parentFile?.absolutePath,
                fromCache = false,
            )
        }
        val cache = cacheDirFor(source.url)
        return runCatching {
            val text = fetchIndex(source.url)
            IndexCache.save(cache, source.url, text)
            IndexReadResult(
                index = gson.fromJson(text, MarketIndex::class.java),
                base = source.url,
                fromCache = false,
            )
        }.getOrElse { error ->
            val cached = IndexCache.load(cache) ?: throw error
            IndexReadResult(
                index = gson.fromJson(cached.raw, MarketIndex::class.java),
                base = cached.base,
                fromCache = true,
                cachedAtMillis = cached.savedAt.takeIf { it > 0L },
            )
        }
    }

    private fun fetchIndex(url: String): String {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** 离线演示：未配置远端索引且本地没有索引或内置索引已升级时，释放内置索引与示例插件。 */
    private fun ensureDemoIndex() {
        // 演示插件只随 debug 包分发；正式包的市场应有真实索引。
        if (!BuildConfig.DEBUG) return
        if (BuildConfig.PLUGIN_INDEX_URL.isNotBlank()) return
        val ctx = getApplication<Application>()
        val dir = File(ctx.filesDir, "market")
        dir.mkdirs()
        runCatching {
            val bundledBytes = ctx.assets.open("market/index.json").use { it.readBytes() }
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(bundledBytes)
                .joinToString("") { "%02x".format(it) }
            val indexFile = File(dir, "index.json")
            val hashFile = File(dir, "index.bundled.sha256")
            val currentHash = if (hashFile.isFile) hashFile.readText().trim() else ""
            if (!indexFile.isFile || currentHash != digest) {
                indexFile.writeBytes(bundledBytes)
                hashFile.writeText(digest)
            }
        }
        runCatching {
            val demoDex = File(dir, "plugin.dex")
            if (!demoDex.isFile) {
                ctx.assets.open("market/plugin.dex").use { input ->
                    demoDex.outputStream().use { input.copyTo(it) }
                }
            }
        }
    }
}
