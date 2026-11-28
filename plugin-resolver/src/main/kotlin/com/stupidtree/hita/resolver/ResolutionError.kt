package com.stupidtree.hita.resolver

/** 设计文档 3.9 的失败码；P1 额外使用 [INSTALL_FAILED] 表示执行器下载/落盘失败。 */
enum class ResolutionErrorCode {
    INVALID_MANIFEST,
    UNKNOWN_PLUGIN,
    NO_SATISFYING_VERSION,
    MISSING_CAPABILITY,
    CONFLICT,
    CYCLE,
    TOO_COMPLEX,
    HOST_API_TOO_LOW,
    HOST_API_TOO_HIGH,
    ABI_MISMATCH,
    SDK_TOO_LOW,
    COMPOSE_MISMATCH,
    UNSUPPORTED_TYPE,
    EXCLUDED_BY_SAFETY,
    AMBIGUOUS_ARTIFACT,
    AMBIGUOUS_PROVIDER,
    BLOCKED_BY_DEPENDENTS,
    TRUST_REQUIRED,
    OFFLINE_METADATA,
    OFFLINE_ARTIFACT,
    INTEGRITY,
    BUSY,
    ROLLED_BACK,
    RECOVERY_REQUIRED,
    INSTALL_FAILED,
    INTERNAL,
}

/**
 * 结构化解析/安装错误。UI 必须展示 [code] 对应的文案，不得只显示 Throwable.message。
 */
data class ResolutionError(
    val code: ResolutionErrorCode,
    val pluginId: PluginId? = null,
    val requirement: String? = null,
    val available: List<String> = emptyList(),
    val hint: String? = null,
    val detail: String? = null,
) {
    fun message(): String = buildString {
        append(code.name)
        pluginId?.let { append(" ").append(it.value) }
        requirement?.let { append(" requirement=").append(it) }
        if (available.isNotEmpty()) append(" available=").append(available.joinToString(","))
        detail?.let { append("：").append(it) }
        hint?.let { append("（").append(it).append("）") }
    }
}

enum class ResolutionWarningCode {
    OPTIONAL_SKIPPED,
    LEGACY_MANIFEST,
    VERSION_FALLBACK,
    PROVIDER_DRIFT,
}

data class ResolutionWarning(
    val code: ResolutionWarningCode,
    val pluginId: PluginId? = null,
    val requirement: String? = null,
    val detail: String? = null,
)
