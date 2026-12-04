package com.stupidtree.hitax.market

import com.stupidtree.hita.kernel.PluginDiagnostics
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.plugin.PluginCatalog
import com.stupidtree.hitax.plugin.PluginPrefs
import com.stupidtree.hitax.uiplugin.UiPluginManager

/** Read local records only: no market refresh, class loading, install, or upload. */
internal fun collectPluginDiagnostics(app: HApplication, kernel: PluginDiagnostics): PluginDiagnosticsReport {
    val safety = CompositionStore.killSwitches(app)
    val trust = PluginTrustStore(app)
    val dex = PluginInstaller(app, app.pluginHost)
    val disabled = dex.disabledIds()
    val ui = UiPluginManager(app)
    val rawUi = ui.rawRecords()
    val validUi = rawUi.filter(ui::isUsable).associateBy { it.id }
    val services = kernel.services.map { it.service }.toSet()
    val activePreset = PresetStateStore.activeId(app)

    val builtins = PluginCatalog.entries(app).map {
        DiagnosticRecord(DiagnosticKind.BUILTIN, it.id,
            enabled = !PluginPrefs.isDisabled(app, it.id),
            blocked = CompositionTarget(CompositionKind.BUILTIN, it.id) in safety)
    }
    val dexRecords = dex.installed().map {
        DiagnosticRecord(DiagnosticKind.DEX, it.id, it.version,
            enabled = it.id !in disabled,
            blocked = CompositionTarget(CompositionKind.DEX, it.id) in safety,
            requires = it.requires.orEmpty().sorted())
    }
    val eligible = validUi.mapValues { (_, dep) ->
        dep.copy(enabled = dep.enabled && CompositionTarget(CompositionKind.UI, dep.id) !in safety)
    }
    val uiRecords = rawUi.map { record ->
        val usable = record.id in validUi
        val compat = ui.compatibilityFrom(record, eligible, services::contains, activePreset)
        val reasons = compat.issues.map {
            when (it.kind) {
                UiPluginManager.DependencyIssueKind.MISSING_SERVICE ->
                    DiagnosticReason(DiagnosticReasonCode.MISSING_SERVICE, it.target, DiagnosticSubject.SERVICE)
                UiPluginManager.DependencyIssueKind.MISSING_PLUGIN ->
                    DiagnosticReason(DiagnosticReasonCode.MISSING_PLUGIN, it.target, DiagnosticSubject.PLUGIN)
                UiPluginManager.DependencyIssueKind.OPTIONAL_PLUGIN ->
                    DiagnosticReason(DiagnosticReasonCode.OPTIONAL_PLUGIN, it.target, DiagnosticSubject.PLUGIN)
                UiPluginManager.DependencyIssueKind.PRESET_UNVERIFIED ->
                    DiagnosticReason(DiagnosticReasonCode.PRESET_UNVERIFIED)
            }
        } + listOfNotNull(DiagnosticReason(DiagnosticReasonCode.INTEGRITY).takeUnless { usable })
        DiagnosticRecord(DiagnosticKind.UI, record.id, record.version,
            enabled = record.enabled, blocked = CompositionTarget(CompositionKind.UI, record.id) in safety,
            usable = usable, waiting = !compat.satisfied, degraded = compat.degraded,
            requires = record.requiresServices.orEmpty().sorted(),
            pluginDependencies = record.requiresPlugins.orEmpty().map { it.id }.distinct().sorted(),
            declaredCapabilities = record.capabilities.sorted(), reasons = reasons)
    }
    return buildDiagnosticsReport(kernel, builtins + dexRecords + uiRecords, trust::isVerified)
}
