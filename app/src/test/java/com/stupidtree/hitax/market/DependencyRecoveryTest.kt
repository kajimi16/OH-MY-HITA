package com.stupidtree.hitax.market

import com.stupidtree.hita.resolver.BeforePluginSnapshot
import com.stupidtree.hita.resolver.CapabilityId
import com.stupidtree.hita.resolver.DiskPluginState
import com.stupidtree.hita.resolver.LockDrift
import com.stupidtree.hita.resolver.LockedHost
import com.stupidtree.hita.resolver.LockedPlugin
import com.stupidtree.hita.resolver.Lockfile
import com.stupidtree.hita.resolver.LockfileCodec
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.RecoveryDecision
import com.stupidtree.hita.resolver.TransactionJournal
import com.stupidtree.hita.resolver.TransactionJournalCodec
import com.stupidtree.hita.resolver.TransactionPhase
import com.stupidtree.hita.resolver.TransactionStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DependencyRecoveryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val host = LockedHost(api = 15, apiAbi = "abi-15")
    private val shaA = "a".repeat(64)
    private val shaB = "b".repeat(64)

    private class FakeRecoveryOps(
        private val disk: MutableList<DiskPluginState> = mutableListOf(),
        private val currentHostValue: LockedHost,
    ) : RecoveryOps {
        val restored = mutableListOf<String>()
        val quarantined = mutableListOf<PluginId>()
        var stagingCleaned = false

        override fun restoreStep(before: BeforePluginSnapshot, txnDir: File) {
            restored += before.id.value
            disk.removeAll { it.id == before.id }
            if (before.existed) {
                disk += DiskPluginState(
                    id = before.id,
                    version = before.version ?: "0.0.0",
                    type = before.type,
                    sha256 = before.sha256,
                    artifactValid = true,
                )
            }
        }

        override fun scanDiskPlugins(): List<DiskPluginState> = disk.toList()

        override fun quarantinePlugin(id: PluginId, quarantineDir: File) {
            quarantined += id
            disk.removeAll { it.id == id }
        }

        override fun cleanupStaging() {
            stagingCleaned = true
        }

        override fun currentHost(): LockedHost = currentHostValue
    }

    @Test
    fun crashMidApplyingRollsBackDoneStepsInReverseOrderAndCleansJournal() {
        val stateDir = tmp.newFolder("plugin-state")
        val lockStore = LockfileStore(stateDir)
        val txnDir = File(stateDir, "${InstallTransaction.TXN_DIR_NAME}/tx-crash").apply { mkdirs() }

        val journal = TransactionJournal(
            txId = "tx-crash",
            phase = TransactionPhase.APPLYING,
            createdAtEpochMs = 1L,
            steps = listOf(
                TransactionStep(
                    id = PluginId("core.eas"),
                    type = PluginType.DEX,
                    version = "0.3.5",
                    sha256 = shaB,
                    done = true,
                    before = BeforePluginSnapshot(
                        id = PluginId("core.eas"),
                        type = PluginType.DEX,
                        existed = true,
                        wasEnabled = true,
                        version = "0.3.0",
                        sha256 = shaA,
                    ),
                ),
                TransactionStep(
                    id = PluginId("ui.score"),
                    type = PluginType.UI,
                    version = "1.0.0",
                    sha256 = shaB,
                    done = false,
                    before = BeforePluginSnapshot(
                        id = PluginId("ui.score"),
                        type = PluginType.UI,
                        existed = false,
                        wasEnabled = false,
                    ),
                ),
            ),
        )
        LockfileStore.writeAtomicText(
            File(stateDir, InstallTransaction.JOURNAL_NAME),
            TransactionJournalCodec.encode(journal),
        )

        val disk = mutableListOf(
            DiskPluginState(PluginId("core.eas"), "0.3.5", PluginType.DEX, shaB, artifactValid = true),
        )
        val ops = FakeRecoveryOps(disk, host)
        val report = DependencyRecoveryEngine(stateDir, lockStore, ops).recover()

        assertTrue(ops.stagingCleaned)
        assertTrue(report.decision is RecoveryDecision.RollbackSteps)
        assertEquals(listOf(PluginId("core.eas")), report.rolledBack)
        assertEquals(listOf("core.eas"), ops.restored)
        assertEquals("0.3.0", disk.first { it.id == PluginId("core.eas") }.version)
        assertFalse(File(stateDir, InstallTransaction.JOURNAL_NAME).exists())
        assertFalse(txnDir.exists())
    }

    @Test
    fun crashDuringCommittingAfterLockWrittenFinalizesWithoutRollback() {
        val stateDir = tmp.newFolder("plugin-state")
        val lockStore = LockfileStore(stateDir)
        val lock = Lockfile(
            host = host,
            plugins = mapOf(
                PluginId("core.eas") to LockedPlugin(
                    id = PluginId("core.eas"),
                    version = "0.3.5",
                    type = PluginType.DEX,
                    sha256 = shaA,
                ),
            ),
        )
        val sha = lockStore.write(lock)
        val draftSha = LockfileStore.sha256OfText(LockfileCodec.encode(lock))
        assertEquals(draftSha, sha)

        val journal = TransactionJournal(
            txId = "tx-commit-done",
            phase = TransactionPhase.COMMITTING,
            createdAtEpochMs = 1L,
            draftLockSha256 = draftSha,
            steps = listOf(
                TransactionStep(
                    id = PluginId("core.eas"),
                    type = PluginType.DEX,
                    version = "0.3.5",
                    sha256 = shaA,
                    done = true,
                    before = BeforePluginSnapshot(PluginId("core.eas"), PluginType.DEX, existed = false, wasEnabled = false),
                ),
            ),
        )
        LockfileStore.writeAtomicText(
            File(stateDir, InstallTransaction.JOURNAL_NAME),
            TransactionJournalCodec.encode(journal),
        )

        val ops = FakeRecoveryOps(
            disk = mutableListOf(DiskPluginState(PluginId("core.eas"), "0.3.5", PluginType.DEX, shaA, artifactValid = true)),
            currentHostValue = host,
        )
        val report = DependencyRecoveryEngine(stateDir, lockStore, ops).recover()

        assertTrue(report.decision is RecoveryDecision.FinalizeCommitted)
        assertTrue(ops.restored.isEmpty())
        assertFalse(File(stateDir, InstallTransaction.JOURNAL_NAME).exists())
    }

    @Test
    fun corruptJournalIsQuarantinedAndMissingLockEntriesConvergeWithLegacyAdoption() {
        val stateDir = tmp.newFolder("plugin-state")
        val lockStore = LockfileStore(stateDir)
        lockStore.write(
            Lockfile(
                host = host,
                plugins = mapOf(
                    PluginId("deleted.on.disk") to LockedPlugin(
                        id = PluginId("deleted.on.disk"),
                        version = "1.0.0",
                        type = PluginType.DEX,
                        sha256 = shaA,
                        provides = setOf(CapabilityId("hita.core.gone")),
                    ),
                ),
                providerOf = mapOf(CapabilityId("hita.core.gone") to PluginId("deleted.on.disk")),
            ),
        )

        File(stateDir, InstallTransaction.JOURNAL_NAME).writeText("{corrupt-journal")

        val ops = FakeRecoveryOps(
            disk = mutableListOf(
                DiskPluginState(PluginId("legacy.plugin"), "0.1.0", PluginType.UI, shaB, artifactValid = true),
            ),
            currentHostValue = host,
        )
        val report = DependencyRecoveryEngine(stateDir, lockStore, ops).recover()

        assertTrue(report.journalCorrupt)
        assertEquals(listOf(PluginId("deleted.on.disk")), report.quarantinedIds)
        assertEquals(listOf(PluginId("deleted.on.disk")), ops.quarantined)
        assertTrue(report.drifts.any { it is LockDrift.ArtifactMissing })
        assertTrue(report.drifts.any { it is LockDrift.LegacyAdopted })

        val read = lockStore.read() as LockfileStore.ReadResult.Ok
        assertFalse(PluginId("deleted.on.disk") in read.lockfile.plugins)
        assertTrue(PluginId("legacy.plugin") in read.lockfile.plugins)
        assertTrue(read.lockfile.plugins[PluginId("legacy.plugin")]?.legacy == true)
    }
}
