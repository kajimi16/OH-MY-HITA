package com.stupidtree.hitax.market

import com.google.gson.GsonBuilder
import com.stupidtree.hita.kernel.PluginDiagnostics
import com.stupidtree.hita.kernel.PluginFailurePhase
import com.stupidtree.hita.kernel.PluginHost
import com.stupidtree.hita.kernel.PluginOrigin

internal enum class DiagnosticKind(val label: String) { BUILTIN("内置"), DEX("DEX"), UI("UI"), UNKNOWN("来源未知") }
internal enum class DiagnosticState(val label: String) {
    RUNNING("运行中"), AVAILABLE("可由宿主打开"), WAITING("等待依赖"), DEGRADED("降级"),
    FAILED("失败"), DISABLED("已停用"), BLOCKED("宿主安全停用"), INACTIVE("未运行"),
}
internal enum class DiagnosticTrust(val label: String) {
    BUILTIN("宿主内置"), VERIFIED("可信白名单"), UNVERIFIED("未验证"), UNKNOWN("未确定来源"),
}
internal enum class DiagnosticSubject { SERVICE, PLUGIN }
internal enum class DiagnosticReasonCode(val label: String) {
    MISSING_SERVICE("缺少服务"), MISSING_PLUGIN("缺少插件或版本不满足"),
    OPTIONAL_PLUGIN("可选插件或版本不满足"), PRESET_UNVERIFIED("未验证当前整合包"),
    INTEGRITY("文件缺失或完整性校验失败"), COMPATIBILITY("兼容检查未通过"),
    LOAD("加载失败"), INSTALL("激活失败"),
}
internal data class DiagnosticReason(
    val code: DiagnosticReasonCode,
    val target: String? = null,
    val subject: DiagnosticSubject? = null,
)
internal data class DiagnosticRecord(
    val kind: DiagnosticKind,
    val id: String,
    val version: String? = null,
    val enabled: Boolean = true,
    val blocked: Boolean = false,
    val usable: Boolean = true,
    val waiting: Boolean = false,
    val degraded: Boolean = false,
    val requires: List<String> = emptyList(),
    val pluginDependencies: List<String> = emptyList(),
    val declaredCapabilities: List<String> = emptyList(),
    val reasons: List<DiagnosticReason> = emptyList(),
)
internal data class DiagnosticRow(
    val kind: DiagnosticKind,
    val id: String,
    val version: String?,
    val state: DiagnosticState,
    val trust: DiagnosticTrust,
    val requires: List<String>,
    val provides: List<String>,
    val declaredCapabilities: List<String>,
    val reasons: List<DiagnosticReason>,
    val pluginDependencies: List<String> = emptyList(),
)
internal data class DiagnosticBinding(val service: String, val provider: String)
internal data class DiagnosticConflict(val service: String, val active: String, val rejected: String)
internal data class DiagnosticMismatch(val plugin: String, val service: String, val provider: String?)
internal data class PluginDiagnosticsReport(
    val rows: List<DiagnosticRow>,
    val bindings: List<DiagnosticBinding>,
    val conflicts: List<DiagnosticConflict>,
    val mismatches: List<DiagnosticMismatch>,
)

internal fun buildDiagnosticsReport(
    kernel: PluginDiagnostics,
    records: List<DiagnosticRecord>,
    isVerified: (String) -> Boolean,
): PluginDiagnosticsReport {
    val installed = kernel.installed.associateBy { it.id }
    val failures = kernel.failed.associateBy { it.id }
    val waiting = kernel.waiting.associateBy { it.id }
    val degraded = kernel.degraded.associateBy { it.id }
    val providers = kernel.services.groupBy { it.provider }
    val recordedNative = records.filter { it.kind != DiagnosticKind.UI }
    val nativeIds = (recordedNative.map { it.id } + installed.keys + failures.keys + waiting.keys + degraded.keys +
        kernel.conflicts.flatMap { listOf(it.existingProvider, it.rejectedProvider) }).toSet() - PluginHost.HOST_PROVIDER
    val rows = nativeIds.map { id ->
        val snap = installed[id]
        val record = recordedNative.firstOrNull { it.id == id }
        val kind = when (snap?.origin) {
            PluginOrigin.BUILTIN -> DiagnosticKind.BUILTIN
            PluginOrigin.DEX -> DiagnosticKind.DEX
            else -> record?.kind ?: DiagnosticKind.UNKNOWN
        }
        val failure = failures[id]
        val missing = (waiting[id]?.missing.orEmpty() + degraded[id]?.missing.orEmpty()).distinct().sorted()
        val reasons = missing.map { DiagnosticReason(DiagnosticReasonCode.MISSING_SERVICE, it, DiagnosticSubject.SERVICE) } +
            listOfNotNull(failure?.let { DiagnosticReason(
                when (it.phase) {
                    PluginFailurePhase.COMPATIBILITY -> DiagnosticReasonCode.COMPATIBILITY
                    PluginFailurePhase.LOAD -> DiagnosticReasonCode.LOAD
                    PluginFailurePhase.INSTALL -> DiagnosticReasonCode.INSTALL
                },
            ) }) +
            record?.reasons.orEmpty()
        val state = when {
            snap != null && id in degraded -> DiagnosticState.DEGRADED
            snap != null -> DiagnosticState.RUNNING
            record?.blocked == true -> DiagnosticState.BLOCKED
            record?.enabled == false -> DiagnosticState.DISABLED
            id in waiting -> DiagnosticState.WAITING
            failure != null || record?.usable == false -> DiagnosticState.FAILED
            else -> DiagnosticState.INACTIVE
        }
        DiagnosticRow(kind, id, snap?.version ?: record?.version, state, trust(kind, id, isVerified),
            snap?.requires ?: record?.requires.orEmpty(), providers[id].orEmpty().map { it.service }.sorted(),
            emptyList(), reasons.distinct())
    } + records.filter { it.kind == DiagnosticKind.UI }.map { r ->
        val state = when {
            r.blocked -> DiagnosticState.BLOCKED
            !r.enabled -> DiagnosticState.DISABLED
            !r.usable -> DiagnosticState.FAILED
            r.waiting -> DiagnosticState.WAITING
            r.degraded -> DiagnosticState.DEGRADED
            else -> DiagnosticState.AVAILABLE
        }
        DiagnosticRow(r.kind, r.id, r.version, state, trust(r.kind, r.id, isVerified),
            r.requires, emptyList(), r.declaredCapabilities, r.reasons.distinct(), r.pluginDependencies)
    }
    return PluginDiagnosticsReport(
        rows.sortedWith(compareBy(DiagnosticRow::kind, DiagnosticRow::id)),
        kernel.services.map { DiagnosticBinding(it.service, it.provider) }.sortedBy { it.service },
        kernel.conflicts.map { DiagnosticConflict(it.service, it.existingProvider, it.rejectedProvider) }
            .distinct().sortedWith(compareBy(DiagnosticConflict::service, DiagnosticConflict::rejected, DiagnosticConflict::active)),
        kernel.declaredProvides.map { DiagnosticMismatch(it.pluginId, it.service, it.actualProvider) }.distinct(),
    )
}

private fun trust(kind: DiagnosticKind, id: String, isVerified: (String) -> Boolean): DiagnosticTrust = when {
    kind == DiagnosticKind.BUILTIN -> DiagnosticTrust.BUILTIN
    isVerified(id) -> DiagnosticTrust.VERIFIED
    kind == DiagnosticKind.UNKNOWN -> DiagnosticTrust.UNKNOWN
    else -> DiagnosticTrust.UNVERIFIED
}

// Only strict identifiers are rendered; arbitrary metadata text, URIs and paths are never echoed.
private val displayIdentifier = Regex("[A-Za-z0-9_:-]+(?:\\.[A-Za-z0-9_:-]+)*")
internal fun safeDiagnosticLabel(value: String): String =
    if (value.length <= 120 && displayIdentifier.matches(value)) value else "（标识已隐藏）"

/** A positive allowlist: structured state and anonymous relationship keys, no raw metadata at all. */
internal fun PluginDiagnosticsReport.redactedJson(hostApi: Int): String {
    val plugins = linkedMapOf<String, String>()
    val services = linkedMapOf<String, String>()
    val capabilities = linkedMapOf<String, String>()
    fun plugin(id: String, ui: Boolean = false): String =
        if (!ui && id == PluginHost.HOST_PROVIDER) "host"
        else plugins.getOrPut((if (ui) "ui:" else "native:") + id) { "plugin-${plugins.size + 1}" }
    fun service(id: String) = services.getOrPut(id) { "service-${services.size + 1}" }
    fun capability(id: String) = capabilities.getOrPut(id) { "capability-${capabilities.size + 1}" }
    val structured = linkedMapOf(
        "schemaVersion" to 1,
        "hostApi" to hostApi,
        "plugins" to rows.map { r ->
            linkedMapOf(
                "id" to plugin(r.id, r.kind == DiagnosticKind.UI),
                "kind" to r.kind.name.lowercase(),
                "state" to r.state.name.lowercase(),
                "trust" to r.trust.name.lowercase(),
                "requires" to r.requires.map(::service),
                "provides" to r.provides.map(::service),
                "pluginDependencies" to r.pluginDependencies.map { plugin(it, ui = true) },
                "declaredCapabilities" to r.declaredCapabilities.map(::capability),
                "reasons" to r.reasons.map { reason ->
                    val alias = reason.target?.let {
                        when (reason.subject) {
                            DiagnosticSubject.SERVICE -> service(it)
                            DiagnosticSubject.PLUGIN -> plugin(it, r.kind == DiagnosticKind.UI)
                            null -> null
                        }
                    }
                    mapOf("code" to reason.code.name.lowercase(), "target" to alias)
                },
            )
        },
        "bindings" to bindings.map { mapOf("service" to service(it.service), "provider" to plugin(it.provider)) },
        "conflicts" to conflicts.map {
            mapOf("service" to service(it.service), "active" to plugin(it.active), "rejected" to plugin(it.rejected))
        },
        "declarationMismatches" to mismatches.map {
            mapOf("plugin" to plugin(it.plugin), "service" to service(it.service), "provider" to it.provider?.let { provider -> plugin(provider) })
        },
    )
    return GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(structured)
}
