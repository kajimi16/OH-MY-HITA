package com.stupidtree.hita.resolver


/**
 * 候选索引：把候选、已安装记录与宿主指纹整理成可确定性查询的结构。
 *
 * 契约：
 * - 构造时只保留 `supportedTypes` 中的类型，并继续排除 APK 与缺少 sha256 的候选。
 *   默认 `setOf(DEX, UI)` 保持 Android 现有行为；桌面调用方显式传 `setOf(JAR)`。
 * - 同一 id 的候选按设计 3.2 排序：已安装且启用 > 已安装 > 版本高 > 非 yanked
 *   > sourcePriority 小 > id > sha256。所有查询不依赖输入列表顺序。
 * - [hostFailure] 只返回第一个不兼容原因；调用方仍能看到全部候选。
 */
class CandidateIndex private constructor(
    val host: HostProfile,
    val catalog: CapabilityCatalog,
    private val byId: Map<PluginId, List<Candidate>>,
    private val byCapability: Map<CapabilityId, List<Candidate>>,
    val installed: Map<PluginId, InstalledRecord>,
) {

    fun candidates(id: PluginId): List<Candidate> = byId[id].orEmpty()

    fun installedRecord(id: PluginId): InstalledRecord? = installed[id]

    /** 满足范围与 pinned 的候选，按确定性顺序返回。 */
    fun candidatesFor(id: PluginId, range: VersionRange, pinned: String? = null): List<Candidate> {
        val pinnedVersion = pinned?.let { SemVer.parse(it) }
        return candidates(id).filter { candidate ->
            val semVer = candidate.manifest.semVer ?: return@filter range.isAny() && pinned == null
            if (pinnedVersion != null) {
                semVer == pinnedVersion
            } else {
                range.contains(semVer)
            }
        }
    }

    /** 提供某 capability 的候选（服务型与路由型都用它）。 */
    fun providers(capability: CapabilityId): List<Candidate> = byCapability[capability].orEmpty()

    fun installedProviders(capability: CapabilityId): List<InstalledRecord> =
        installed.values
            .filter { capability in it.provides }
            .sortedWith(
                compareByDescending<InstalledRecord> { it.enabled }
                    .thenByDescending { SemVer.parse(it.version) ?: SemVer.LEGACY }
                    .thenBy { it.id.value },
            )

    /** 已安装记录能否满足约束；版本不可解析时只满足 `*`。 */
    fun installedSatisfies(record: InstalledRecord, range: VersionRange): Boolean {
        val semVer = SemVer.parse(record.version)
        return if (semVer == null || record.legacy) range.isAny() else range.contains(semVer)
    }

    fun isExcluded(id: PluginId, policy: ResolutionPolicy): Boolean = id in policy.excluded

    /** 同 id 同版本出现不同 sha 时，拒绝按字典序猜。 */
    fun hasAmbiguousArtifact(id: PluginId, version: String): Boolean =
        candidates(id)
            .filter { it.manifest.version == version }
            .map { it.artifact.sha256.lowercase() }
            .distinct()
            .size > 1

    fun hostFailure(candidate: Candidate): ResolutionErrorCode? {
        val manifest = candidate.manifest
        return when {
            manifest.requiresApi > host.api -> ResolutionErrorCode.HOST_API_TOO_LOW
            manifest.maxHostApi != null && host.api > manifest.maxHostApi ->
                ResolutionErrorCode.HOST_API_TOO_HIGH
            !manifest.apiAbi.isNullOrBlank() && !host.apiAbi.isNullOrBlank() &&
                manifest.apiAbi != host.apiAbi -> ResolutionErrorCode.ABI_MISMATCH
            manifest.minSdk != null && host.sdkInt < manifest.minSdk ->
                ResolutionErrorCode.SDK_TOO_LOW
            !manifest.composeVersion.isNullOrBlank() &&
                !host.composeRuntime.isNullOrBlank() &&
                manifest.composeVersion != host.composeRuntime ->
                ResolutionErrorCode.COMPOSE_MISMATCH
            manifest.type == PluginType.DEX && manifest.entryClass.isNullOrBlank() ->
                ResolutionErrorCode.INVALID_MANIFEST
            manifest.type == PluginType.JAR && manifest.entryClass.isNullOrBlank() ->
                ResolutionErrorCode.INVALID_MANIFEST
            else -> null
        }
    }

    companion object {
        val DEFAULT_SUPPORTED_TYPES: Set<PluginType> = setOf(PluginType.DEX, PluginType.UI)

        fun build(
            candidates: List<Candidate>,
            installed: List<InstalledRecord>,
            host: HostProfile,
            catalog: CapabilityCatalog = CapabilityCatalog.DEFAULT,
            supportedTypes: Set<PluginType> = DEFAULT_SUPPORTED_TYPES,
        ): CandidateIndex {
            val usable = candidates.filter {
                it.artifact.hasIntegrity &&
                    it.manifest.type != PluginType.APK &&
                    it.manifest.type in supportedTypes
            }
            val byId = usable.groupBy { it.manifest.id }
                .mapValues { (id, list) -> list.sortedWith(candidateComparator(installed, id)) }
            val byCapability = mutableMapOf<CapabilityId, MutableList<Candidate>>()
            usable.forEach { candidate ->
                candidate.manifest.provides.forEach { capability ->
                    byCapability.getOrPut(capability) { mutableListOf() } += candidate
                }
            }
            val sortedByCapability = byCapability.mapValues { (_, list) ->
                list.sortedWith(candidateComparator(installed, null))
            }
            val installedById = installed.associateBy { it.id }
            return CandidateIndex(host, catalog, byId, sortedByCapability, installedById)
        }

        private fun candidateComparator(
            installed: List<InstalledRecord>,
            expectedId: PluginId?,
        ): Comparator<Candidate> {
            val installedById = installed.associateBy { it.id }
            return Comparator { a, b ->
                val ia = installedById[a.manifest.id]
                val ib = installedById[b.manifest.id]
                if ((ia != null) != (ib != null)) return@Comparator if (ia != null) -1 else 1
                if (ia != null && ib != null && ia.enabled != ib.enabled) {
                    return@Comparator if (ia.enabled) -1 else 1
                }
                val va = a.manifest.semVer ?: SemVer.LEGACY
                val vb = b.manifest.semVer ?: SemVer.LEGACY
                val versionCmp = vb.compareTo(va)
                if (versionCmp != 0) return@Comparator versionCmp
                if (a.yanked != b.yanked) return@Comparator if (!a.yanked) -1 else 1
                if (a.sourcePriority != b.sourcePriority) {
                    return@Comparator a.sourcePriority.compareTo(b.sourcePriority)
                }
                if (expectedId == null) {
                    val idCmp = a.manifest.id.value.compareTo(b.manifest.id.value)
                    if (idCmp != 0) return@Comparator idCmp
                }
                a.artifact.sha256.lowercase().compareTo(b.artifact.sha256.lowercase())
            }
        }
    }
}
