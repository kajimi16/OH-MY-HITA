package com.stupidtree.hitax.market

import android.os.Build
import com.google.gson.Gson
import com.stupidtree.hita.api.HITA_API_VERSION
import com.stupidtree.hita.resolver.Candidate
import com.stupidtree.hita.resolver.CapabilityId
import com.stupidtree.hita.resolver.DependencySpec
import com.stupidtree.hita.resolver.HostProfile
import com.stupidtree.hita.resolver.InstalledRecord
import com.stupidtree.hita.resolver.ManifestCodec
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionError
import com.stupidtree.hita.resolver.SemVer
import com.stupidtree.hita.resolver.VersionRange
import com.stupidtree.hitax.BuildConfig
import com.stupidtree.hitax.uiplugin.InstalledUiPlugin

/**
 * 索引读取与多源聚合的唯一入口：把一个或多个 [MarketIndex] 归一化成解析器候选、
 * 已安装记录以及去重后的合并市场视图。
 *
 * 契约：
 * - registry v2 条目按 v2 字段解析；缺 v2 字段的旧条目走 [ManifestCodec] 的 v1 归一化，
 *   不因缺字段整体失败。
 * - 多源合并按 `priority` 升序（0 = 默认官方源，1..N = 已启用自定义源）进行；
 *   同 id 插件只保留最高优先级源（防自定义源劫持官方插件 id，也避免 `AMBIGUOUS_ARTIFACT`），
 *   同时允许自定义源的社区插件无缝解析官方源提供的 `hita.core.*` 依赖。
 * - 单个条目解析失败只记录 [Snapshot.errors]，不影响其它条目。
 * - 已安装记录只来自设备实际安装列表；`provides` 只取清单/索引声明，不用服务名推断。
 * - 纯映射（除 [hostProfile] 读取构建常量）；不下载、不写文件。
 */
class PluginCatalogRepository(private val gson: Gson = Gson()) {

    /** 单个已加载插件源及其优先级（0 = 默认官方源，1..N = 自定义源）。 */
    data class IndexedSource(
        val index: MarketIndex,
        val sourceUrl: String?,
        val indexBase: String? = sourceUrl,
        val priority: Int = 0,
        val sourceName: String = "",
        val isCustom: Boolean = priority > 0,
    )

    /** 合并后每个插件 id 对应的来源归属，用于相对 URL 解析、图标加载与风险提示。 */
    data class SourceOrigin(
        val sourceName: String,
        val sourceUrl: String,
        val indexBase: String?,
        val priority: Int,
        val isCustom: Boolean,
    )

    data class MergedCatalog(
        val index: MarketIndex,
        val originsByPluginId: Map<String, SourceOrigin>,
        val sources: List<IndexedSource>,
    ) {
        fun originOf(pluginId: String): SourceOrigin? = originsByPluginId[pluginId]
    }

    data class Entry(
        val candidate: Candidate,
        val dex: MarketPlugin? = null,
        val ui: UiMarketPlugin? = null,
        val indexBase: String? = null,
        val sourceUrl: String? = null,
    )

    data class Snapshot(
        val entries: List<Entry>,
        val installed: List<InstalledRecord>,
        val errors: List<ResolutionError>,
    ) {
        fun entryFor(id: PluginId, version: String): Entry? = entries.firstOrNull {
            it.candidate.manifest.id == id && it.candidate.manifest.version == version
        }

        fun candidate(id: PluginId, version: String): Candidate? = entryFor(id, version)?.candidate

        fun candidates(): List<Candidate> = entries.map { it.candidate }
    }

    /**
     * 合并多个已启用插件源的展示索引：按 `priority` 升序去重，高优先级源（官方源 `0`）优先胜出。
     */
    fun mergeCatalog(sources: List<IndexedSource>): MergedCatalog {
        val ordered = sources.sortedBy { it.priority }
        val plugins = mutableListOf<MarketPlugin>()
        val uiPlugins = mutableListOf<UiMarketPlugin>()
        val presets = mutableListOf<MarketPreset>()
        val origins = LinkedHashMap<String, SourceOrigin>()

        val seenDexIds = LinkedHashSet<String>()
        val seenUiIds = LinkedHashSet<String>()
        val seenPresetIds = LinkedHashSet<String>()

        ordered.forEach { source ->
            val origin = SourceOrigin(
                sourceName = source.sourceName,
                sourceUrl = source.sourceUrl.orEmpty(),
                indexBase = source.indexBase,
                priority = source.priority,
                isCustom = source.isCustom,
            )
            source.index.plugins.forEach { plugin ->
                if (seenDexIds.add(plugin.id)) {
                    plugins += plugin
                    origins.putIfAbsent(plugin.id, origin)
                }
            }
            source.index.uiPlugins.forEach { ui ->
                if (seenUiIds.add(ui.id)) {
                    uiPlugins += ui
                    origins.putIfAbsent(ui.id, origin)
                }
            }
            source.index.presets.orEmpty().forEach { preset ->
                if (seenPresetIds.add(preset.id)) {
                    presets += preset
                    origins.putIfAbsent(preset.id, origin)
                }
            }
        }

        return MergedCatalog(
            index = MarketIndex(
                plugins = plugins,
                uiPlugins = uiPlugins,
                presets = presets.takeIf { it.isNotEmpty() },
            ),
            originsByPluginId = origins,
            sources = ordered,
        )
    }

    /** 单源兼容入口；内部委托给多源 [snapshot]。 */
    fun snapshot(
        index: MarketIndex,
        sourceUrl: String?,
        dexInstalled: List<MarketPlugin>,
        uiInstalled: List<InstalledUiPlugin>,
        dexEnabled: Set<String>,
        uiEnabled: Set<String>,
        host: HostProfile = hostProfile(),
    ): Snapshot = snapshot(
        sources = listOf(
            IndexedSource(
                index = index,
                sourceUrl = sourceUrl,
                indexBase = sourceUrl,
                priority = 0,
                isCustom = false,
            ),
        ),
        dexInstalled = dexInstalled,
        uiInstalled = uiInstalled,
        dexEnabled = dexEnabled,
        uiEnabled = uiEnabled,
        host = host,
    )

    /**
     * 多源聚合快照：将所有已启用源的候选合并为一份 [Snapshot]。
     *
     * 去重策略：按 `priority` 升序遍历，若高优先级源已声明某个插件 id，则忽略低优先级源的同 id 条目，
     * 保证官方核心插件不被自定义源覆盖，同时允许自定义源的社区插件依赖官方源提供的 `hita.core.*` 能力。
     */
    fun snapshot(
        sources: List<IndexedSource>,
        dexInstalled: List<MarketPlugin>,
        uiInstalled: List<InstalledUiPlugin>,
        dexEnabled: Set<String>,
        uiEnabled: Set<String>,
        host: HostProfile = hostProfile(),
    ): Snapshot {
        val entries = mutableListOf<Entry>()
        val errors = mutableListOf<ResolutionError>()
        val claimedIds = LinkedHashSet<String>()

        sources.sortedBy { it.priority }.forEach { source ->
            val sourceUrl = source.sourceUrl.orEmpty()
            val indexBase = source.indexBase ?: source.sourceUrl
            val priority = source.priority.coerceAtLeast(0)

            source.index.plugins.forEach { entry ->
                if (!claimedIds.add(entry.id)) return@forEach
                val seenVersions = HashSet<String>()
                entry.versionOptions().forEach { option ->
                    if (!seenVersions.add(option.version)) return@forEach
                    val selected = entry.forVersion(option)
                    when (val decoded = decode(dexManifest(selected), ManifestCodec.Channel.DEX)) {
                        is ManifestCodec.Result.Success -> entries += Entry(
                            candidate = Candidate(
                                manifest = decoded.decoded.manifest,
                                artifact = decoded.decoded.artifact,
                                source = sourceUrl,
                                sourcePriority = priority,
                                yanked = selected.yanked ?: false,
                            ),
                            dex = selected,
                            indexBase = indexBase,
                            sourceUrl = sourceUrl,
                        )
                        is ManifestCodec.Result.Failure -> errors += decoded.errors
                    }
                }
            }
            source.index.uiPlugins.forEach { entry ->
                if (!claimedIds.add(entry.id)) return@forEach
                val seenVersions = HashSet<String>()
                entry.versionOptions().forEach { option ->
                    if (!seenVersions.add(option.version)) return@forEach
                    val selected = entry.forVersion(option)
                    when (val decoded = decode(uiManifest(selected), ManifestCodec.Channel.UI)) {
                        is ManifestCodec.Result.Success -> entries += Entry(
                            candidate = Candidate(
                                manifest = decoded.decoded.manifest,
                                artifact = decoded.decoded.artifact,
                                source = sourceUrl,
                                sourcePriority = priority,
                                yanked = selected.yanked ?: false,
                            ),
                            ui = selected,
                            indexBase = indexBase,
                            sourceUrl = sourceUrl,
                        )
                        is ManifestCodec.Result.Failure -> errors += decoded.errors
                    }
                }
            }
        }

        val installed = mutableListOf<InstalledRecord>()
        val seen = mutableSetOf<PluginId>()
        dexInstalled.forEach { record ->
            val id = PluginId(record.id)
            if (!seen.add(id)) return@forEach
            installed += InstalledRecord(
                id = id,
                version = record.version,
                type = PluginType.DEX,
                provides = record.provides.orEmpty().map { CapabilityId(it) }.toSet(),
                enabled = record.id in dexEnabled,
                legacy = SemVer.parse(record.version) == null,
                conflicts = record.conflicts.toSpecs(),
                replaces = record.replaces.orEmpty().map { PluginId(it) }.toSet(),
            )
        }
        uiInstalled.forEach { record ->
            val id = PluginId(record.id)
            if (!seen.add(id)) return@forEach
            installed += InstalledRecord(
                id = id,
                version = record.version,
                type = PluginType.UI,
                provides = record.capabilities.orEmpty().map { CapabilityId(it) }.toSet(),
                enabled = record.id in uiEnabled,
                legacy = SemVer.parse(record.version) == null,
            )
        }
        return Snapshot(entries, installed, errors)
    }

    private fun decode(text: String, channel: ManifestCodec.Channel) =
        codec.decode(text, channel)

    private val codec = ManifestCodec()

    private fun dexManifest(entry: MarketPlugin): String = gson.toJson(
        linkedMapOf<String, Any?>(
            "schema" to entry.schema,
            "id" to entry.id,
            "type" to "dex",
            "name" to entry.name,
            "version" to entry.version,
            "requiresApi" to entry.requiresApi,
            "apiVersion" to entry.apiVersion,
            "minHostApi" to entry.minHostApi,
            "maxHostApi" to entry.maxHostApi,
            "apiAbi" to entry.apiAbi,
            "minSdk" to entry.minSdk,
            "entryClass" to entry.entryClass,
            "permissions" to entry.permissions,
            "provides" to entry.provides.orEmpty().toList(),
            "dependencies" to entry.dependencies.toWire(),
            "conflicts" to entry.conflicts.toWire(),
            "replaces" to entry.replaces,
            "requires" to entry.requires.orEmpty().toList(),
            "url" to entry.url,
            "sha256" to entry.sha256,
            "size" to entry.size,
            "yanked" to entry.yanked,
        ),
    )

    private fun uiManifest(entry: UiMarketPlugin): String = gson.toJson(
        linkedMapOf<String, Any?>(
            "schema" to entry.schema,
            "id" to entry.id,
            "type" to "ui",
            "name" to entry.name,
            "version" to entry.version,
            "requiresApi" to entry.requiresApi,
            "minHostApi" to entry.minHostApi,
            "maxHostApi" to entry.maxHostApi,
            "apiAbi" to entry.apiAbi,
            "minSdk" to entry.minSdk,
            "entryClass" to null,
            "composeVersion" to entry.composeVersion,
            "permissions" to entry.permissions,
            "provides" to entry.provides,
            "capabilities" to entry.capabilities,
            "dependencies" to entry.dependencies.toWire(),
            "conflicts" to entry.conflicts.toWire(),
            "replaces" to entry.replaces,
            "requires" to entry.requires?.let { linkedMapOf("services" to it.toList()) },
            "url" to entry.url,
            "sha256" to entry.sha256,
            "size" to entry.size,
            "yanked" to entry.yanked,
        ),
    )

    private fun List<MarketDependency>?.toWire(): List<Map<String, Any?>>? = this?.map { dep ->
        linkedMapOf<String, Any?>(
            "id" to dep.id,
            "capability" to dep.capability,
            "version" to dep.version,
            "optional" to dep.optional,
            "reason" to dep.reason,
        )
    }

    private fun List<MarketDependency>?.toSpecs(): List<DependencySpec> = this.orEmpty().mapNotNull { dep ->
        val id = dep.id?.let { PluginId(it) }
        val capability = dep.capability?.let { CapabilityId(it) }
        if ((id == null) == (capability == null)) return@mapNotNull null
        val range = VersionRange.parse(dep.version.takeUnless { it.isNullOrBlank() } ?: "*")
            .getOrNull() ?: return@mapNotNull null
        DependencySpec(
            id = id,
            capability = capability,
            range = range,
            optional = dep.optional ?: false,
            reason = dep.reason,
        )
    }

    companion object {
        fun hostProfile(): HostProfile = HostProfile(
            api = HITA_API_VERSION,
            apiAbi = BuildConfig.API_ABI.takeIf { it.isNotBlank() },
            sdkInt = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS.toSet(),
            composeRuntime = BuildConfig.COMPOSE_RUNTIME_VERSION.takeIf { it.isNotBlank() },
        )
    }
}
