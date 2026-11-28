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

    private fun node(id: String, reason: InstallReason = InstallReason.REQUIRED): ResolvedNode =
        ResolvedNode(
            manifest = TestFixtures.manifest(id = id),
            artifact = Artifact("https://example.invalid/$id", TestFixtures.sha()),
            reason = reason,
        )

    private fun plan(vararg ids: String, enable: List<PluginId> = emptyList()): ResolutionPlan =
        ResolutionPlan(
            nodes = ids.map { node(it) },
            providerOf = emptyMap(),
            enableAfterInstall = enable,
        )

    @Test
    fun installsInPlanOrder() {
        val fake = FakeInstaller()
        val outcome = DependencyInstallExecutor(fake).execute(plan("com.example.a", "com.example.b"))
        assertTrue(outcome is InstallExecutionOutcome.Success)
        assertEquals(
            listOf("install:com.example.a", "install:com.example.b"),
            fake.events,
        )
    }

    @Test
    fun failureRollsBackNewlyInstalledNodesInReverse() {
        val fake = FakeInstaller(failOn = setOf("com.example.b"))
        val outcome = DependencyInstallExecutor(fake).execute(plan("com.example.a", "com.example.b"))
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
        val outcome = DependencyInstallExecutor(fake).execute(plan("com.example.a", "com.example.b"))
        val failure = outcome as InstallExecutionOutcome.Failure
        assertTrue(failure.rolledBack.isEmpty())
        assertFalse(fake.events.contains("uninstall:com.example.a"))
    }

    @Test
    fun enableFailureHappensBeforeAnyInstall() {
        val fake = FakeInstaller(failEnable = true)
        val outcome = DependencyInstallExecutor(fake).execute(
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
        val outcome = DependencyInstallExecutor(installer).execute(plan("com.example.a", "com.example.b"))
        val failure = outcome as InstallExecutionOutcome.Failure
        assertEquals(ResolutionErrorCode.RECOVERY_REQUIRED, failure.rollbackFailures.single().code)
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
