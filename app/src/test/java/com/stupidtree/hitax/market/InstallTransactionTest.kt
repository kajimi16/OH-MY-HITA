package com.stupidtree.hitax.market

import com.stupidtree.hita.resolver.Artifact
import com.stupidtree.hita.resolver.BeforePluginSnapshot
import com.stupidtree.hita.resolver.CapabilityId
import com.stupidtree.hita.resolver.InstallExecutionOutcome
import com.stupidtree.hita.resolver.InstallReason
import com.stupidtree.hita.resolver.LockedHost
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginManifestV2
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionErrorCode
import com.stupidtree.hita.resolver.ResolutionPlan
import com.stupidtree.hita.resolver.ResolvedNode
import com.stupidtree.hita.resolver.RuntimeServiceVerifier
import com.stupidtree.hita.resolver.TransactionPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class InstallTransactionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val host = LockedHost(api = 15, apiAbi = "abi-15")
    private val shaA = "a".repeat(64)
    private val shaB = "b".repeat(64)

    private fun node(
        id: String,
        version: String,
        sha: String,
        type: PluginType = PluginType.DEX,
        reason: InstallReason = InstallReason.REQUIRED,
        provides: Set<String> = emptySet(),
    ) = ResolvedNode(
        manifest = PluginManifestV2(
            schema = 2,
            id = PluginId(id),
            type = type,
            version = version,
            name = id,
            requiresApi = 15,
            entryClass = "$id.Main",
            provides = provides.map { CapabilityId(it) }.toSet(),
        ),
        artifact = Artifact("https://example.com/$id", sha, 128L),
        reason = reason,
    )

    private class FakeDevice(
        initial: Map<String, Pair<String, Boolean>> = emptyMap(),
        private val failInstallId: String? = null,
    ) : TransactionTargetOps {
        val installed = initial.toMutableMap() // id -> (version, enabled)

        override fun captureBefore(node: ResolvedNode, txnDir: File): BeforePluginSnapshot {
            val existing = installed[node.manifest.id.value]
            return BeforePluginSnapshot(
                id = node.manifest.id,
                type = node.manifest.type,
                existed = existing != null,
                wasEnabled = existing?.second ?: false,
                version = existing?.first,
                sha256 = if (existing != null) "0".repeat(64) else null,
            )
        }

        override fun installNode(node: ResolvedNode): Boolean {
            if (node.manifest.id.value == failInstallId) {
                error("模拟写入失败")
            }
            installed[node.manifest.id.value] = node.manifest.version to true
            return true
        }

        override fun enableNode(id: PluginId) {
            val prev = installed[id.value] ?: error("未安装 ${id.value}")
            installed[id.value] = prev.first to true
        }

        override fun disableNode(id: PluginId) {
            val prev = installed[id.value] ?: return
            installed[id.value] = prev.first to false
        }

        override fun restoreBefore(before: BeforePluginSnapshot, txnDir: File) {
            if (!before.existed) {
                installed.remove(before.id.value)
            } else {
                installed[before.id.value] = (before.version ?: "0.0.0") to before.wasEnabled
            }
        }
    }

    @Test
    fun commitPersistsLockfileAndCleansJournalAndSnapshots() {
        val stateDir = tmp.newFolder("plugin-state")
        val lockStore = LockfileStore(stateDir)
        val device = FakeDevice()
        val phases = mutableListOf<TransactionPhase>()

        val plan = ResolutionPlan(
            nodes = listOf(
                node("com.core.eas", "0.3.5", shaA, PluginType.DEX, InstallReason.REQUIRED, setOf("hita.core.eas")),
                node("com.ui.score", "1.0.0", shaB, PluginType.UI, InstallReason.ROOT, setOf("hita.ui.score")),
            ),
            providerOf = mapOf(
                CapabilityId("hita.core.eas") to PluginId("com.core.eas"),
                CapabilityId("hita.ui.score") to PluginId("com.ui.score"),
            ),
        )

        val tx = InstallTransaction(
            stateDir = stateDir,
            lockfileStore = lockStore,
            ops = device,
            verifier = RuntimeServiceVerifier { emptyList() },
            txIdFactory = { "tx-commit-ok" },
        )
        val outcome = tx.execute(plan, host, "https://example.com/index.json") { p, _ -> phases += p }

        assertTrue(outcome is InstallExecutionOutcome.Success)
        assertEquals(listOf(TransactionPhase.PREPARED, TransactionPhase.APPLYING, TransactionPhase.APPLYING, TransactionPhase.COMMITTING), phases)
        assertFalse(File(stateDir, InstallTransaction.JOURNAL_NAME).exists())
        assertFalse(File(stateDir, "${InstallTransaction.TXN_DIR_NAME}/tx-commit-ok").exists())

        val read = lockStore.read() as LockfileStore.ReadResult.Ok
        assertEquals("0.3.5", read.lockfile.plugins[PluginId("com.core.eas")]?.version)
        assertEquals("1.0.0", read.lockfile.plugins[PluginId("com.ui.score")]?.version)
    }

    @Test
    fun failureDuringApplyRollsBackExistingOverwrittenAndNewPluginsInReverseOrder() {
        val stateDir = tmp.newFolder("plugin-state")
        val lockStore = LockfileStore(stateDir)
        val device = FakeDevice(
            initial = mapOf("com.core.eas" to ("0.3.0" to false)),
            failInstallId = "com.ui.score",
        )

        val plan = ResolutionPlan(
            nodes = listOf(
                node("com.core.eas", "0.3.5", shaA, PluginType.DEX, InstallReason.REQUIRED),
                node("com.ui.score", "1.0.0", shaB, PluginType.UI, InstallReason.ROOT),
            ),
            providerOf = emptyMap(),
        )

        val tx = InstallTransaction(
            stateDir = stateDir,
            lockfileStore = lockStore,
            ops = device,
            verifier = RuntimeServiceVerifier { emptyList() },
            txIdFactory = { "tx-rollback" },
        )
        val outcome = tx.execute(plan, host) as InstallExecutionOutcome.Failure

        assertEquals(ResolutionErrorCode.ROLLED_BACK, outcome.cause.code)
        assertEquals(listOf(PluginId("com.core.eas")), outcome.rolledBack)
        assertEquals("0.3.0" to false, device.installed["com.core.eas"])
        assertNull(device.installed["com.ui.score"])
        assertEquals(LockfileStore.ReadResult.Empty, lockStore.read())
        assertFalse(File(stateDir, InstallTransaction.JOURNAL_NAME).exists())
    }
}
