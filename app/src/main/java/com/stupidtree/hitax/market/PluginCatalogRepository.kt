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
 * 索引读取的唯一入口：把 [MarketIndex] 归一化成解析器候选与已安装记录。
 *
 * 契约：
 * - registry v2 条目按 v2 字段解析；缺 v2 字段的旧条目走 [ManifestCodec] 的 v1 归一化，
 *   不因缺字段整体失败。
 * - 单个条目解析失败只记录 [Snapshot.errors]，不影响其它条目。
 * - 已安装记录只来自设备实际安装列表；`provides` 只取清单/索引声明，不用服务名推断。
 * - 纯映射（除 [hostProfile] 读取构建常量）；不下载、不写文件。
 */
class PluginCatalogRepository(private val gson: Gson = Gson()) {

    data class Entry(
        val candidate: Candidate,
        val dex: MarketPlugin? = null,
        val ui: UiMarketPlugin? = null,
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

    fun snapshot(
        index: MarketIndex,
        sourceUrl: String?,
        dexInstalled: List<MarketPlugin>,
        uiInstalled: List<InstalledUiPlugin>,
        dexEnabled: Set<String>,
        uiEnabled: Set<String>,
        host: HostProfile = hostProfile(),
    ): Snapshot {
        val entries = mutableListOf<Entry>()
        val errors = mutableListOf<ResolutionError>()

        index.plugins.forEach { entry ->
            entry.versionOptions().forEach { option ->
                val selected = entry.forVersion(option)
                when (val decoded = decode(dexManifest(selected), ManifestCodec.Channel.DEX)) {
                    is ManifestCodec.Result.Success -> entries += Entry(
                        candidate = Candidate(
                            manifest = decoded.decoded.manifest,
                            artifact = decoded.decoded.artifact,
                            source = sourceUrl.orEmpty(),
                            sourcePriority = 0,
                            yanked = selected.yanked ?: false,
                        ),
                        dex = selected,
                    )
                    is ManifestCodec.Result.Failure -> errors += decoded.errors
                }
            }
        }
        index.uiPlugins.forEach { entry ->
            entry.versionOptions().forEach { option ->
                val selected = entry.forVersion(option)
                when (val decoded = decode(uiManifest(selected), ManifestCodec.Channel.UI)) {
                    is ManifestCodec.Result.Success -> entries += Entry(
                        candidate = Candidate(
                            manifest = decoded.decoded.manifest,
                            artifact = decoded.decoded.artifact,
                            source = sourceUrl.orEmpty(),
                            sourcePriority = 0,
                            yanked = selected.yanked ?: false,
                        ),
                        ui = selected,
                    )
                    is ManifestCodec.Result.Failure -> errors += decoded.errors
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
