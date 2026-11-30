package com.stupidtree.hita.resolver

/** 插件 id。合法性由 [ManifestCodec] 在解析时校验。 */
data class PluginId(val value: String) {
    override fun toString(): String = value
}

/** 能力 id。版本不写进能力名，版本约束作用于提供者插件。 */
data class CapabilityId(val value: String) {
    override fun toString(): String = value
}

enum class PluginType {
    DEX, UI, APK, BUILTIN, JAR;

    companion object {
        fun fromWire(raw: String?): PluginType? = when (raw?.trim()?.lowercase()) {
            null, "" -> null
            "dex" -> DEX
            "ui" -> UI
            "apk" -> APK
            "builtin" -> BUILTIN
            "jar" -> JAR
            else -> null
        }
    }
}

/**
 * 一条依赖或冲突声明。
 *
 * 不变式：[id] 与 [capability] 恰好一个非空。构造前由 codec 校验；绕过 codec 直接
 * 构造非法值属于契约违约，抛 [IllegalArgumentException]。
 */
data class DependencySpec(
    val id: PluginId? = null,
    val capability: CapabilityId? = null,
    val range: VersionRange = VersionRange.any(),
    val optional: Boolean = false,
    val reason: String? = null,
) {
    init {
        require((id == null) != (capability == null)) {
            "dependency 必须且只能指定 id 或 capability"
        }
    }

    /** 稳定、可排序的 selector 键；用于确定性与去重。 */
    val selectorKey: String get() = id?.value ?: "cap:${capability?.value}"
}

/**
 * 清单 v2 的内存表示。v1 清单由 [ManifestCodec] 归一化到这里。
 *
 * [legacy] 为 true 表示原始清单缺版本或缺少 v2 字段；legacy 版本只能满足 `*`。
 * [legacyRequiresServices] 保留旧 dex 的运行时服务名，不参与安装期解析。
 */
data class PluginManifestV2(
    val schema: Int,
    val id: PluginId,
    val type: PluginType,
    val version: String,
    val name: String,
    val requiresApi: Int,
    val maxHostApi: Int? = null,
    val apiAbi: String? = null,
    val minSdk: Int? = null,
    val abis: Set<String> = emptySet(),
    val entryClass: String? = null,
    val composeVersion: String? = null,
    val permissions: Set<String> = emptySet(),
    val provides: Set<CapabilityId> = emptySet(),
    val dependencies: List<DependencySpec> = emptyList(),
    val conflicts: List<DependencySpec> = emptyList(),
    val replaces: Set<PluginId> = emptySet(),
    val legacyRequiresServices: Set<String> = emptySet(),
    val legacy: Boolean = false,
) {
    val semVer: SemVer? get() = SemVer.parse(version)

    /**
     * 无版本或版本不可解析时为 legacy；只能满足 `*`。
     *
     * v1 清单（无 `schema`）只要有可解析版本，仍可满足版本约束——这样存量 core 不会
     * 因为消费方写了 `^0.3.0` 就被隐式升级；未知版本才退化为 `*`。
     */
    fun isLegacyVersion(): Boolean = semVer == null
}

/** 可下载 artifact；[sha256] 为空表示该来源不能作为安装候选。 */
data class Artifact(
    val url: String?,
    val sha256: String,
    val size: Long = 0L,
) {
    val hasIntegrity: Boolean get() = !url.isNullOrBlank() && SHA256.matches(sha256)

    companion object {
        val SHA256 = Regex("^[a-fA-F0-9]{64}$")
        val NONE = Artifact(null, "", 0L)
    }
}

/** 索引里的一个候选版本。 */
data class Candidate(
    val manifest: PluginManifestV2,
    val artifact: Artifact,
    val source: String = "",
    val sourcePriority: Int = 0,
    val yanked: Boolean = false,
)

/** 宿主能力指纹；用于安装前的兼容过滤。 */
data class HostProfile(
    val api: Int,
    val apiAbi: String? = null,
    val sdkInt: Int = Int.MAX_VALUE,
    val abis: Set<String> = emptySet(),
    val composeRuntime: String? = null,
)

/**
 * 设备上已安装的插件。
 *
 * [legacy] 只在版本不可解析时为 true；有 SemVer 的旧记录仍可满足版本约束，
 * 避免安装新消费者时隐式升级已安装核心（P1 不做升级事务）。
 */
data class InstalledRecord(
    val id: PluginId,
    val version: String,
    val type: PluginType,
    val provides: Set<CapabilityId> = emptySet(),
    val enabled: Boolean = true,
    val legacy: Boolean = false,
    val conflicts: List<DependencySpec> = emptyList(),
    val replaces: Set<PluginId> = emptySet(),
)

/** 一次解析的根。P1 只有单插件；preset 在 P3 传多个。 */
data class RootRequest(
    val id: PluginId,
    val range: VersionRange = VersionRange.any(),
)

data class ResolutionPolicy(
    val installOptional: Boolean = false,
    val allowReplace: Boolean = false,
    /** 安全开关（kill switch）排除的插件。 */
    val excluded: Set<PluginId> = emptySet(),
    /** 用户显式选择的精确版本；优先于范围。 */
    val pinned: Map<PluginId, String> = emptyMap(),
    val maxDecisions: Int = 10_000,
)

data class InstallRequest(
    val roots: List<RootRequest>,
    val policy: ResolutionPolicy = ResolutionPolicy(),
)
