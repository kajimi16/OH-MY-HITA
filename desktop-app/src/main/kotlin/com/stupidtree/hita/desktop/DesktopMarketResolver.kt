package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import com.stupidtree.hita.desktop.host.JarPluginLoader
import com.stupidtree.hita.resolver.CandidateIndex
import com.stupidtree.hita.resolver.CapabilityCatalog
import com.stupidtree.hita.resolver.DependencyResolver
import com.stupidtree.hita.resolver.HostProfile
import com.stupidtree.hita.resolver.InstallReason
import com.stupidtree.hita.resolver.InstallRequest
import com.stupidtree.hita.resolver.InstalledRecord
import com.stupidtree.hita.resolver.ManifestCodec
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionError
import com.stupidtree.hita.resolver.ResolutionErrorCode
import com.stupidtree.hita.resolver.ResolutionPlan
import com.stupidtree.hita.resolver.ResolutionPolicy
import com.stupidtree.hita.resolver.ResolutionResult
import com.stupidtree.hita.resolver.ResolutionWarning
import com.stupidtree.hita.resolver.RootRequest
import com.stupidtree.hita.resolver.SemVer
import java.io.File
import java.util.jar.JarFile

/** 市场插件相对当前宿主的已安装状态。 */
internal enum class MarketInstallStatus {
    NOT_INSTALLED,
    INSTALLED_SAME,
    UPGRADE_AVAILABLE,
    INSTALLED_NEWER,
}

/** 单个桌面市场插件经 `:plugin-resolver` 校验与依赖解析后的预览快照。 */
internal data class DesktopMarketPluginPreview(
    val plugin: DesktopMarketPlugin,
    val hostApi: Int,
    val installStatus: MarketInstallStatus,
    val installedVersion: String?,
    val hostCompatible: Boolean,
    val plan: ResolutionPlan?,
    val errors: List<ResolutionError>,
    val errorSummaries: List<String>,
    val warnings: List<ResolutionWarning>,
) {
    val canInstall: Boolean
        get() = hostCompatible && plan != null && errors.isEmpty()

    /** 除目标插件外需要一并安装的依赖节点。 */
    val dependencyNodes
        get() = plan?.nodes?.filter { it.reason != InstallReason.ROOT }.orEmpty()

    /** 已由宿主已安装插件复用的依赖 id 列表。 */
    val reusedInstalledIds: List<String>
        get() = plan?.satisfiedByInstalled?.keys?.map { it.value }?.sorted().orEmpty()
}

/**
 * 桌面市场与 `:plugin-resolver` 桥接层：
 * - 将宿主已安装 JAR 记录映射为 [InstalledRecord]（附带 JAR 内清单的 provides/conflicts）。
 * - 构造 `supportedTypes = setOf(PluginType.JAR)` 的 [CandidateIndex] 与 `HostProfile(api = hostApi)`。
 * - 计算每个市场条目的 API 兼容性与依赖解析计划预览。
 */
internal class DesktopMarketResolver(
    private val hostApi: Int = DESKTOP_API_VERSION,
    private val catalog: CapabilityCatalog = CapabilityCatalog.DEFAULT,
    private val codec: ManifestCodec = ManifestCodec(catalog),
    private val resolver: DependencyResolver = DependencyResolver(catalog),
) {

    fun toInstalledRecords(installed: List<InstalledPluginInfo>): List<InstalledRecord> =
        installed.map { info ->
            val manifestFromJar = info.record.jar
                ?.let(::File)
                ?.takeIf { it.isFile }
                ?.let { readManifestFromJar(it) }
            val semVer = SemVer.parse(info.record.version)
            InstalledRecord(
                id = PluginId(info.record.id),
                version = info.record.version,
                type = PluginType.JAR,
                provides = manifestFromJar?.provides.orEmpty(),
                enabled = true,
                legacy = semVer == null,
                conflicts = manifestFromJar?.conflicts.orEmpty(),
                replaces = manifestFromJar?.replaces.orEmpty(),
            )
        }

    fun previewAll(
        index: DesktopMarketIndex,
        installed: List<InstalledPluginInfo>,
    ): List<DesktopMarketPluginPreview> {
        val installedRecords = toInstalledRecords(installed)
        val installedById = installed.associateBy { it.record.id }
        val candidateIndex = CandidateIndex.build(
            candidates = index.plugins.map { it.candidate },
            installed = installedRecords,
            host = HostProfile(api = hostApi),
            catalog = catalog,
            supportedTypes = setOf(PluginType.JAR),
        )
        return index.plugins.map { plugin ->
            previewSingle(plugin, candidateIndex, installedById[plugin.id])
        }
    }

    fun previewSingle(
        plugin: DesktopMarketPlugin,
        allPlugins: List<DesktopMarketPlugin>,
        installedRecords: List<InstalledRecord>,
        installedSha256: String? = null,
    ): DesktopMarketPluginPreview {
        val candidateIndex = CandidateIndex.build(
            candidates = allPlugins.map { it.candidate },
            installed = installedRecords,
            host = HostProfile(api = hostApi),
            catalog = catalog,
            supportedTypes = setOf(PluginType.JAR),
        )
        val installedRecord = installedRecords.firstOrNull { it.id == plugin.manifest.id }
        val installStatus = computeInstallStatus(
            candidateVersion = plugin.version,
            candidateSha256 = plugin.artifact.sha256,
            installedVersion = installedRecord?.version,
            installedSha256 = installedSha256,
        )
        return resolveForPlugin(plugin, candidateIndex, installStatus, installedRecord?.version)
    }

    private fun previewSingle(
        plugin: DesktopMarketPlugin,
        candidateIndex: CandidateIndex,
        installedInfo: InstalledPluginInfo?,
    ): DesktopMarketPluginPreview {
        val installStatus = computeInstallStatus(
            candidateVersion = plugin.version,
            candidateSha256 = plugin.artifact.sha256,
            installedVersion = installedInfo?.record?.version,
            installedSha256 = installedInfo?.record?.sha256,
        )
        return resolveForPlugin(plugin, candidateIndex, installStatus, installedInfo?.record?.version)
    }

    private fun resolveForPlugin(
        plugin: DesktopMarketPlugin,
        candidateIndex: CandidateIndex,
        installStatus: MarketInstallStatus,
        installedVersion: String?,
    ): DesktopMarketPluginPreview {
        val hostCompatible = plugin.requiresApi in 1..hostApi &&
            (plugin.maxHostApi == null || hostApi <= plugin.maxHostApi!!)

        if (!plugin.artifact.hasIntegrity) {
            val error = ResolutionError(
                code = ResolutionErrorCode.INTEGRITY,
                pluginId = plugin.manifest.id,
                detail = "缺少有效的下载地址或 64 位 SHA-256 摘要",
            )
            return DesktopMarketPluginPreview(
                plugin = plugin,
                hostApi = hostApi,
                installStatus = installStatus,
                installedVersion = installedVersion,
                hostCompatible = hostCompatible,
                plan = null,
                errors = listOf(error),
                errorSummaries = listOf(formatError(error, plugin, hostApi)),
                warnings = emptyList(),
            )
        }

        if (plugin.candidate.yanked) {
            val error = ResolutionError(
                code = ResolutionErrorCode.NO_SATISFYING_VERSION,
                pluginId = plugin.manifest.id,
                detail = "该版本已被索引源撤回（yanked）",
            )
            return DesktopMarketPluginPreview(
                plugin = plugin,
                hostApi = hostApi,
                installStatus = installStatus,
                installedVersion = installedVersion,
                hostCompatible = hostCompatible,
                plan = null,
                errors = listOf(error),
                errorSummaries = listOf(formatError(error, plugin, hostApi)),
                warnings = emptyList(),
            )
        }

        val request = InstallRequest(
            roots = listOf(RootRequest(plugin.manifest.id)),
            policy = ResolutionPolicy(
                pinned = mapOf(plugin.manifest.id to plugin.version),
            ),
        )
        return when (val result = resolver.resolve(candidateIndex, request)) {
            is ResolutionResult.Success -> DesktopMarketPluginPreview(
                plugin = plugin,
                hostApi = hostApi,
                installStatus = installStatus,
                installedVersion = installedVersion,
                hostCompatible = hostCompatible,
                plan = result.plan,
                errors = emptyList(),
                errorSummaries = emptyList(),
                warnings = result.plan.warnings,
            )
            is ResolutionResult.Failure -> DesktopMarketPluginPreview(
                plugin = plugin,
                hostApi = hostApi,
                installStatus = installStatus,
                installedVersion = installedVersion,
                hostCompatible = hostCompatible,
                plan = null,
                errors = result.errors,
                errorSummaries = result.errors.map { formatError(it, plugin, hostApi) },
                warnings = emptyList(),
            )
        }
    }

    private fun readManifestFromJar(jar: File) = runCatching {
        JarFile(jar).use { file ->
            val entry = file.getJarEntry(JarPluginLoader.MANIFEST_PATH) ?: return@use null
            val text = file.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            (codec.decode(text, ManifestCodec.Channel.JAR) as? ManifestCodec.Result.Success)?.decoded?.manifest
        }
    }.getOrNull()

    companion object {
        fun computeInstallStatus(
            candidateVersion: String,
            candidateSha256: String,
            installedVersion: String?,
            installedSha256: String?,
        ): MarketInstallStatus {
            if (installedVersion == null) return MarketInstallStatus.NOT_INSTALLED
            val candidateSemVer = SemVer.parse(candidateVersion)
            val installedSemVer = SemVer.parse(installedVersion)
            if (candidateSemVer != null && installedSemVer != null) {
                val cmp = candidateSemVer.compareTo(installedSemVer)
                return when {
                    cmp > 0 -> MarketInstallStatus.UPGRADE_AVAILABLE
                    cmp < 0 -> MarketInstallStatus.INSTALLED_NEWER
                    !installedSha256.isNullOrBlank() &&
                        !installedSha256.equals(candidateSha256, ignoreCase = true) ->
                        MarketInstallStatus.UPGRADE_AVAILABLE
                    else -> MarketInstallStatus.INSTALLED_SAME
                }
            }
            return if (candidateVersion == installedVersion) {
                MarketInstallStatus.INSTALLED_SAME
            } else {
                MarketInstallStatus.UPGRADE_AVAILABLE
            }
        }

        fun formatError(
            error: ResolutionError,
            plugin: DesktopMarketPlugin,
            hostApi: Int,
        ): String = when (error.code) {
            ResolutionErrorCode.HOST_API_TOO_LOW -> {
                val target = error.pluginId?.value?.takeIf { it != plugin.id }?.let { "依赖 $it " } ?: ""
                "${target}需要更高的桌面宿主 API（插件要求 v${plugin.requiresApi}，当前宿主 v$hostApi）"
            }
            ResolutionErrorCode.HOST_API_TOO_HIGH ->
                "插件最高仅支持 Desktop API v${plugin.maxHostApi ?: "?"}（当前宿主 v$hostApi）"
            ResolutionErrorCode.MISSING_CAPABILITY ->
                "缺少所需能力：${error.requirement ?: "未知能力"}${error.hint?.let { "（$it）" } ?: ""}"
            ResolutionErrorCode.UNKNOWN_PLUGIN ->
                "找不到所需插件或能力：${error.pluginId?.value ?: error.requirement ?: "未知"}"
            ResolutionErrorCode.NO_SATISFYING_VERSION ->
                "无满足版本约束 ${error.requirement ?: ""} 的候选${error.detail?.let { "：$it" } ?: ""}"
            ResolutionErrorCode.CONFLICT ->
                "与现有插件冲突：${error.detail ?: error.requirement ?: error.pluginId?.value ?: ""}"
            ResolutionErrorCode.CYCLE ->
                "存在循环依赖：${error.requirement ?: error.detail ?: ""}"
            ResolutionErrorCode.AMBIGUOUS_ARTIFACT ->
                "同版本存在多个不同 SHA-256 产物，已拒绝自动选择"
            ResolutionErrorCode.AMBIGUOUS_PROVIDER ->
                "存在多个互斥能力提供者（${error.requirement ?: ""}）：${error.available.joinToString(", ")}"
            ResolutionErrorCode.INTEGRITY ->
                error.detail ?: "插件缺少有效下载地址或 SHA-256 摘要"
            else -> error.message()
        }
    }
}
