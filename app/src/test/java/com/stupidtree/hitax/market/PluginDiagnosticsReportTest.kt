package com.stupidtree.hitax.market

import com.google.gson.JsonParser
import com.stupidtree.hita.kernel.PluginConflict
import com.stupidtree.hita.kernel.PluginDeclaredProvides
import com.stupidtree.hita.kernel.PluginDegraded
import com.stupidtree.hita.kernel.PluginDiagnostics
import com.stupidtree.hita.kernel.PluginFailure
import com.stupidtree.hita.kernel.PluginFailurePhase
import com.stupidtree.hita.kernel.PluginOrigin
import com.stupidtree.hita.kernel.PluginServiceBinding
import com.stupidtree.hita.kernel.PluginSnapshot
import com.stupidtree.hita.kernel.PluginWaiting
import org.junit.Assert.*
import org.junit.Test

class PluginDiagnosticsReportTest {
    private val emptyKernel = PluginDiagnostics(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

    @Test
    fun kernelTruthOverridesMetadataAndKeepsFailuresConflictsAndMissingServicesDistinct() {
        val kernel = emptyKernel.copy(
            installed = listOf(
                PluginSnapshot("builtin", 15, PluginOrigin.BUILTIN),
                PluginSnapshot("active", 15, PluginOrigin.DEX, "1.0", listOf("missing"), listOf("claimed")),
            ),
            waiting = listOf(PluginWaiting("waiting", listOf("missing"))),
            failed = listOf(PluginFailure("failed", PluginFailurePhase.COMPATIBILITY, "private raw exception")),
            conflicts = listOf(PluginConflict("provided", "active", "failed")),
            degraded = listOf(PluginDegraded("active", listOf("missing"))),
            services = listOf(PluginServiceBinding("provided", "active")),
            declaredProvides = listOf(PluginDeclaredProvides("active", "claimed", null)),
        )
        val report = buildDiagnosticsReport(kernel, listOf(
            DiagnosticRecord(DiagnosticKind.DEX, "waiting"), DiagnosticRecord(DiagnosticKind.DEX, "failed"),
            DiagnosticRecord(DiagnosticKind.DEX, "paused", enabled = false),
            DiagnosticRecord(DiagnosticKind.DEX, "blocked", enabled = false, blocked = true),
            DiagnosticRecord(DiagnosticKind.DEX, "on.disk"),
        )) { it == "waiting" }
        val rows = report.rows.associateBy { it.id }
        assertEquals(DiagnosticState.RUNNING, rows.getValue("builtin").state)
        assertEquals(DiagnosticState.DEGRADED, rows.getValue("active").state)
        assertEquals(DiagnosticState.WAITING, rows.getValue("waiting").state)
        assertEquals(DiagnosticState.FAILED, rows.getValue("failed").state)
        assertEquals(DiagnosticState.DISABLED, rows.getValue("paused").state)
        assertEquals(DiagnosticState.BLOCKED, rows.getValue("blocked").state)
        assertEquals(DiagnosticState.INACTIVE, rows.getValue("on.disk").state)
        assertEquals(DiagnosticTrust.BUILTIN, rows.getValue("builtin").trust)
        assertEquals(DiagnosticTrust.VERIFIED, rows.getValue("waiting").trust)
        assertEquals(DiagnosticTrust.UNVERIFIED, rows.getValue("failed").trust)
        assertEquals(listOf("provided"), rows.getValue("active").provides)
        assertEquals(listOf("missing"), rows.getValue("active").reasons.map { it.target })
        assertEquals(DiagnosticReasonCode.COMPATIBILITY, rows.getValue("failed").reasons.single().code)
        assertEquals(listOf(DiagnosticConflict("provided", "active", "failed")), report.conflicts)
        assertEquals(listOf(DiagnosticMismatch("active", "claimed", null)), report.mismatches)
    }

    @Test
    fun uiInstallIsNotRuntimeActivationAndUnusableFilesOverrideDependencyWarnings() {
        val report = buildDiagnosticsReport(emptyKernel, listOf(
            DiagnosticRecord(DiagnosticKind.UI, "available", declaredCapabilities = listOf("main.tab")),
            DiagnosticRecord(DiagnosticKind.UI, "waiting", waiting = true, degraded = true),
            DiagnosticRecord(DiagnosticKind.UI, "degraded", degraded = true),
            DiagnosticRecord(DiagnosticKind.UI, "bad.file", usable = false, waiting = true),
            DiagnosticRecord(DiagnosticKind.UI, "blocked", blocked = true),
            DiagnosticRecord(DiagnosticKind.UI, "disabled", enabled = false),
        )) { false }
        val byId = report.rows.associateBy { it.id }
        assertEquals(DiagnosticState.AVAILABLE, byId.getValue("available").state)
        assertTrue(byId.getValue("available").provides.isEmpty())
        assertEquals(listOf("main.tab"), byId.getValue("available").declaredCapabilities)
        assertEquals(DiagnosticState.WAITING, byId.getValue("waiting").state)
        assertEquals(DiagnosticState.FAILED, byId.getValue("bad.file").state)
        assertEquals(DiagnosticState.DEGRADED, byId.getValue("degraded").state)
        assertEquals(DiagnosticState.BLOCKED, byId.getValue("blocked").state)
        assertEquals(DiagnosticState.DISABLED, byId.getValue("disabled").state)
    }

    @Test
    fun exportDoesNotContainRawIdentifiersPathsVersionsOrExceptionsAndKeepsEdgesLinked() {
        val rawId = "synthetic.external.fictional"
        val rawService = "fixture.service.unpublished"
        val rawPath = "/test-only/internal/diagnostic.src"
        val rawVersion = "hidden.fixture.version"
        val kernel = emptyKernel.copy(
            installed = listOf(PluginSnapshot(rawId, 15, PluginOrigin.DEX, rawVersion)),
            failed = listOf(PluginFailure("synthetic.failed", PluginFailurePhase.LOAD, rawPath)),
            waiting = listOf(PluginWaiting("synthetic.waiting", listOf(rawService))),
            services = listOf(PluginServiceBinding(rawService, rawId)),
        )
        val report = buildDiagnosticsReport(kernel, listOf(DiagnosticRecord(DiagnosticKind.UI, rawId))) { false }
        val body = report.redactedJson(15)
        for (privateValue in listOf(rawId, rawService, rawPath, rawVersion, "synthetic.failed", "synthetic.waiting")) {
            assertFalse("export leaked a fixture field", body.contains(privateValue))
        }
        val result = JsonParser.parseString(body).asJsonObject
        val rows = result.getAsJsonArray("plugins").map { it.asJsonObject }
        val dex = rows.single { it.get("kind").asString == "dex" }
        val ui = rows.single { it.get("kind").asString == "ui" }
        val provider = result.getAsJsonArray("bindings")[0].asJsonObject
        val waiting = rows.single { it.get("state").asString == "waiting" }
        assertNotEquals(dex.get("id"), ui.get("id"))
        assertEquals(dex.get("id"), provider.get("provider"))
        assertEquals(waiting.getAsJsonArray("reasons")[0].asJsonObject.get("target"), provider.get("service"))
        assertEquals(body, report.redactedJson(15))
        assertEquals("（标识已隐藏）", safeDiagnosticLabel("https://example.invalid/diagnostics"))
    }
}
