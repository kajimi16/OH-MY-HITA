package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionJournalTest {

    private fun sampleStep(id: String, done: Boolean) = TransactionStep(
        id = PluginId(id),
        type = PluginType.DEX,
        version = "1.0.0",
        sha256 = "a".repeat(64),
        done = done,
        before = BeforePluginSnapshot(
            id = PluginId(id),
            type = PluginType.DEX,
            existed = true,
            wasEnabled = true,
            version = "0.9.0",
            sha256 = "b".repeat(64),
            snapshotSubdir = id,
        ),
    )

    @Test
    fun `encode and decode round-trips journal faithfully`() {
        val journal = TransactionJournal(
            txId = "tx-001",
            phase = TransactionPhase.APPLYING,
            createdAtEpochMs = 1796000000000L,
            draftLockSha256 = "c".repeat(64),
            steps = listOf(sampleStep("p1", true), sampleStep("p2", false)),
        )

        val encoded = TransactionJournalCodec.encode(journal)
        val decoded = TransactionJournalCodec.decode(encoded).getOrThrow()
        assertEquals(journal, decoded)
    }

    @Test
    fun `recovery planner covers all phase branches`() {
        val steps = listOf(sampleStep("p1", true), sampleStep("p2", true), sampleStep("p3", false))

        assertEquals(
            RecoveryDecision.NoPendingTransaction,
            TransactionRecoveryPlanner.decide(JournalReadState.Absent, null),
        )
        assertTrue(
            TransactionRecoveryPlanner.decide(JournalReadState.Corrupt("bad"), null)
                is RecoveryDecision.QuarantineCorruptJournal,
        )

        val prepared = TransactionJournal(txId = "tx1", phase = TransactionPhase.PREPARED, createdAtEpochMs = 1L, steps = steps)
        assertEquals(
            RecoveryDecision.CleanupOnly("tx1"),
            TransactionRecoveryPlanner.decide(JournalReadState.Present(prepared), null),
        )

        val applyingNoDone = prepared.copy(phase = TransactionPhase.APPLYING, steps = listOf(sampleStep("p1", false)))
        assertEquals(
            RecoveryDecision.CleanupOnly("tx1"),
            TransactionRecoveryPlanner.decide(JournalReadState.Present(applyingNoDone), null),
        )

        val applyingDone = prepared.copy(phase = TransactionPhase.APPLYING)
        val rollback = TransactionRecoveryPlanner.decide(JournalReadState.Present(applyingDone), null)
            as RecoveryDecision.RollbackSteps
        assertEquals(listOf(PluginId("p2"), PluginId("p1")), rollback.stepsReversed.map { it.id })

        val draftSha = "d".repeat(64)
        val committing = prepared.copy(phase = TransactionPhase.COMMITTING, draftLockSha256 = draftSha)
        assertEquals(
            RecoveryDecision.FinalizeCommitted("tx1"),
            TransactionRecoveryPlanner.decide(JournalReadState.Present(committing), draftSha.uppercase()),
        )

        val mismatch = TransactionRecoveryPlanner.decide(JournalReadState.Present(committing), "e".repeat(64))
            as RecoveryDecision.RollbackAndRestoreLock
        assertEquals(listOf(PluginId("p2"), PluginId("p1")), mismatch.stepsReversed.map { it.id })
    }
}
