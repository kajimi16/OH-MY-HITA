package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallExecutionTest {

    private class FakeInstaller(
        private val failOn: Set<String> = emptySet(),
        private val changed: Boolean = true,
        private val failEnable: Boolean = false,
    ) : PluginArtifactInstaller {
        val events = mutableListOf<String>()
        override fun install(node: ResolvedNode): Boolean {
            events += "install:${node.manifest.id.value}"
            if (node.manifest.id.value in failOn) error("下载失败")
            return changed
        }

        override fun uninstall(id: PluginId) {
            events += "uninstall:${id.value}"
        }

        override fun enable(id: PluginId) {
            events += "enable:${id.value}"
            if (failEnable) error("启用失败")
        }
    }

    private fun node(
        id: String,
        reason: InstallReason = InstallReason.REQUIRED,
        provides: Set<String> = emptySet(),
    ): ResolvedNode = ResolvedNode(
        manifest = TestFixtures.manifest(id = id, provides = provides),
        artifact = Artifact("https://example.invalid/$id", TestFixtures.sha()),
        reason = reason,
    )

    private fun executor(
        installer: PluginArtifactInstaller,
        verifier: RuntimeServiceVerifier = CapabilityServiceVerifier { true },
    ): DependencyInstallExecutor = DependencyInstallExecutor(installer, verifier)

    private fun plan(vararg ids: String, enable: List<PluginId> = emptyList()): ResolutionPlan =
        ResolutionPlan(
            nodes = ids.map { node(it) },
            providerOf = emptyMap(),
            enableAfterInstall = enable,
        )

    @Test
    fun installsInPlanOrder() {
        val fake = FakeInstaller()
        val outcome = executor(fake).execute(plan("com.example.a", "com.example.b"))
        assertTrue(outcome is InstallExecutionOutcome.Success)
        assertEquals(
            listOf("install:com.example.a", "install:com.example.b"),
            fake.events,
        )
    }

    @Test
    fun failureRollsBackNewlyInstalledNodesInReverse() {
        val fake = FakeInstaller(failOn = setOf("com.example.b"))
        val outcome = executor(fake).execute(plan("com.example.a", "com.example.b"))
        assertTrue(outcome is InstallExecutionOutcome.Failure)
        val failure = outcome as InstallExecutionOutcome.Failure
        assertEquals(ResolutionErrorCode.ROLLED_BACK, failure.cause.code)
        assertEquals(listOf(PluginId("com.example.a")), failure.rolledBack)
        assertEquals(
            listOf(
                "install:com.example.a",
                "install:com.example.b",
                "uninstall:com.example.a",
            ),
            fake.events,
        )
    }

    @Test
    fun unchangedInstallIsNotRolledBack() {
        val fake = FakeInstaller(failOn = setOf("com.example.b"), changed = false)
        val outcome = executor(fake).execute(plan("com.example.a", "com.example.b"))
        val failure = outcome as InstallExecutionOutcome.Failure
        assertTrue(failure.rolledBack.isEmpty())
        assertFalse(fake.events.contains("uninstall:com.example.a"))
    }

    @Test
    fun enableFailureHappensBeforeAnyInstall() {
        val fake = FakeInstaller(failEnable = true)
        val outcome = executor(fake).execute(
            plan("com.example.a", enable = listOf(PluginId("com.example.core"))),
        )
        val failure = outcome as InstallExecutionOutcome.Failure
        assertEquals(ResolutionErrorCode.INSTALL_FAILED, failure.cause.code)
        assertEquals(listOf("enable:com.example.core"), fake.events)
    }

    @Test
    fun rollbackFailureIsReported() {
        val installer = object : PluginArtifactInstaller {
            override fun install(node: ResolvedNode): Boolean {
                if (node.manifest.id.value == "com.example.b") error("boom")
                return true
            }

            override fun uninstall(id: PluginId) {
                error("rollback broken")
            }
        }
        val outcome = executor(installer).execute(plan("com.example.a", "com.example.b"))
        val failure = outcome as InstallExecutionOutcome.Failure
        assertEquals(ResolutionErrorCode.RECOVERY_REQUIRED, failure.rollbackFailures.single().code)
    }

    @Test
    fun providerDeclaringCapabilityWithoutRuntimeServiceFailsAndRollsBack() {
        val provider = node("com.example.core", provides = setOf("hita.core.timetable"))
        val rootNode = node("com.example.ui", reason = InstallReason.ROOT)
        val fake = FakeInstaller()
        val verifier = CapabilityServiceVerifier { service -> service != "hita.timetable" }
        val outcome = executor(fake, verifier).execute(
            ResolutionPlan(nodes = listOf(provider, rootNode), providerOf = emptyMap()),
        )
        val failure = outcome as InstallExecutionOutcome.Failure
        assertEquals(ResolutionErrorCode.ROLLED_BACK, failure.cause.code)
        assertTrue(failure.cause.detail.orEmpty().contains("hita.timetable"))
        assertEquals(listOf(PluginId("com.example.core")), failure.rolledBack)
        assertEquals(
            listOf("install:com.example.core", "uninstall:com.example.core"),
            fake.events,
        )
    }

    @Test
    fun providerWithRegisteredRuntimeServiceSucceeds() {
        val provider = node("com.example.core", provides = setOf("hita.core.timetable"))
        val rootNode = node("com.example.ui", reason = InstallReason.ROOT)
        val fake = FakeInstaller()
        val outcome = executor(fake, CapabilityServiceVerifier { true }).execute(
            ResolutionPlan(nodes = listOf(provider, rootNode), providerOf = emptyMap()),
        )
        assertTrue(outcome is InstallExecutionOutcome.Success)
        assertEquals(
            listOf("install:com.example.core", "install:com.example.ui"),
            fake.events,
        )
    }

    @Test
    fun preinstalledProviderIsNotRevalidated() {
        val checked = mutableListOf<String>()
        val verifier = RuntimeServiceVerifier { node ->
            checked += node.manifest.id.value
            if (node.manifest.id.value == "com.example.preinstalled") {
                listOf("hita.timetable")
            } else {
                emptyList()
            }
        }
        val fake = FakeInstaller()
        val outcome = executor(fake, verifier).execute(plan("com.example.ui"))
        assertTrue(outcome is InstallExecutionOutcome.Success)
        assertEquals(listOf("com.example.ui"), checked)
    }

    @Test
    fun capabilityServiceVerifierExpandsOnlyRequiredServices() {
        val provider = node("com.example.core", provides = setOf("hita.core.timetable"))
        assertEquals(
            listOf("hita.timetable"),
            CapabilityServiceVerifier { false }.missingServices(provider),
        )
        assertEquals(
            emptyList<String>(),
            CapabilityServiceVerifier { true }.missingServices(provider),
        )
        val routeOnly = node("com.example.ui", provides = setOf("hita.ui.score"))
        assertEquals(
            emptyList<String>(),
            CapabilityServiceVerifier { false }.missingServices(routeOnly),
        )
    }

    @Test
    fun singleFlightRejectsSecondEntrant() {
        val gate = SingleFlight()
        assertTrue(gate.tryEnter())
        assertTrue(gate.busy)
        assertFalse(gate.tryEnter())
        gate.exit()
        assertFalse(gate.busy)
        assertTrue(gate.tryEnter())
        gate.exit()
    }
}
