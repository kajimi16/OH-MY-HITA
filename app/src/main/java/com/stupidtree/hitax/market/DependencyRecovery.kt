package com.stupidtree.hitax.market

import android.content.Context
import android.util.Log
import com.stupidtree.hita.kernel.PluginHost
import com.stupidtree.hita.resolver.BeforePluginSnapshot
import com.stupidtree.hita.resolver.CapabilityId
import com.stupidtree.hita.resolver.DiskPluginState
import com.stupidtree.hita.resolver.JournalReadState
import com.stupidtree.hita.resolver.LockDrift
import com.stupidtree.hita.resolver.LockedHost
import com.stupidtree.hita.resolver.Lockfile
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.RecoveryDecision
import com.stupidtree.hita.resolver.TransactionJournalCodec
import com.stupidtree.hita.resolver.TransactionRecoveryPlanner
import com.stupidtree.hitax.uiplugin.UiPluginManager
import java.io.File

/**
 * 恢复引擎与宿主存储/文件系统的窄接口，方便不依赖 Android Framework 做完整单元测试。
 */
interface RecoveryOps {
    fun restoreStep(before: BeforePluginSnapshot, txnDir: File)
    fun scanDiskPlugins(): List<DiskPluginState>
    fun quarantinePlugin(id: PluginId, quarantineDir: File)
    fun cleanupStaging()
    fun currentHost(): LockedHost
}

data class RecoveryReport(
    val decision: RecoveryDecision,
    val rolledBack: List<PluginId> = emptyList(),
    val rollbackFailures: List<String> = emptyList(),
    val restoredLockFromBackup: Boolean = false,
    val drifts: List<LockDrift> = emptyList(),
    val quarantinedIds: List<PluginId> = emptyList(),
    val journalCorrupt: Boolean = false,
)

/**
 * 崩溃恢复与无网磁盘对账引擎（P2）。
 *
 * 契约：
 * - 不联网、不下载、不自动卸载合法插件、不调用 `purgeData()`。
 * - 先处理未完成 `transaction.json`，再把 `lock.json` 与磁盘实际状态对齐收敛。
 */
class DependencyRecoveryEngine(
    private val stateDir: File,
    private val lockfileStore: LockfileStore,
    private val ops: RecoveryOps,
) {

    private val journalFile: File = File(stateDir, InstallTransaction.JOURNAL_NAME)
    private val txnRoot: File = File(stateDir, InstallTransaction.TXN_DIR_NAME)
    private val quarantineRoot: File = File(stateDir, InstallTransaction.QUARANTINE_DIR_NAME)

    fun recover(): RecoveryReport {
        ops.cleanupStaging()

        val initialLockRead = lockfileStore.read()
        val initialLockSha = (initialLockRead as? LockfileStore.ReadResult.Ok)?.sha256
        var restoredBackup = (initialLockRead as? LockfileStore.ReadResult.Ok)?.restoredFromBackup == true

        val journalState = readJournalState()
        val decision = TransactionRecoveryPlanner.decide(journalState, initialLockSha)
        val rolledBack = mutableListOf<PluginId>()
        val rollbackFailures = mutableListOf<String>()
        var journalCorrupt = false

        when (decision) {
            RecoveryDecision.NoPendingTransaction -> Unit
            is RecoveryDecision.QuarantineCorruptJournal -> {
                journalCorrupt = true
                quarantineCorruptJournal()
            }
            is RecoveryDecision.CleanupOnly -> {
                cleanupTransaction(decision.txId)
            }
            is RecoveryDecision.FinalizeCommitted -> {
                cleanupTransaction(decision.txId)
            }
            is RecoveryDecision.RollbackSteps -> {
                val txnDir = File(txnRoot, decision.txId)
                decision.stepsReversed.forEach { step ->
                    val err = runCatching { ops.restoreStep(step.before, txnDir) }.exceptionOrNull()
                    if (err == null) {
                        rolledBack += step.id
                    } else {
                        rollbackFailures += "${step.id.value}: ${err.message ?: err.javaClass.simpleName}"
                    }
                }
                if (rollbackFailures.isEmpty()) {
                    cleanupTransaction(decision.txId)
                }
            }
            is RecoveryDecision.RollbackAndRestoreLock -> {
                val txnDir = File(txnRoot, decision.txId)
                decision.stepsReversed.forEach { step ->
                    val err = runCatching { ops.restoreStep(step.before, txnDir) }.exceptionOrNull()
                    if (err == null) {
                        rolledBack += step.id
                    } else {
                        rollbackFailures += "${step.id.value}: ${err.message ?: err.javaClass.simpleName}"
                    }
                }
                if (lockfileStore.restoreBackup()) {
                    restoredBackup = true
                }
                if (rollbackFailures.isEmpty()) {
                    cleanupTransaction(decision.txId)
                }
            }
        }

        val currentHost = ops.currentHost()
        val postLockRead = lockfileStore.read()
        val baseLock = when (postLockRead) {
            is LockfileStore.ReadResult.Ok -> {
                if (postLockRead.restoredFromBackup) restoredBackup = true
                postLockRead.lockfile
            }
            LockfileStore.ReadResult.Empty,
            is LockfileStore.ReadResult.Corrupt,
            -> Lockfile.empty(currentHost)
        }

        val diskPlugins = ops.scanDiskPlugins()
        val reconciliation = baseLock.reconcileWithDisk(diskPlugins, currentHost)

        reconciliation.quarantineIds.forEach { id ->
            runCatching { ops.quarantinePlugin(id, File(quarantineRoot, id.value)) }
        }

        val shouldWriteLock = postLockRead !is LockfileStore.ReadResult.Ok || reconciliation.changed
        if (shouldWriteLock && (reconciliation.lockfile.plugins.isNotEmpty() || lockfileStore.lockFile.isFile)) {
            lockfileStore.write(reconciliation.lockfile)
        }

        return RecoveryReport(
            decision = decision,
            rolledBack = rolledBack,
            rollbackFailures = rollbackFailures,
            restoredLockFromBackup = restoredBackup,
            drifts = reconciliation.drifts,
            quarantinedIds = reconciliation.quarantineIds,
            journalCorrupt = journalCorrupt,
        )
    }

    private fun readJournalState(): JournalReadState {
        if (!journalFile.isFile) return JournalReadState.Absent
        val text = runCatching { journalFile.readText(Charsets.UTF_8) }.getOrNull()
            ?: return JournalReadState.Corrupt("无法读取 transaction.json")
        val decoded = TransactionJournalCodec.decode(text)
        return if (decoded.isSuccess) {
            JournalReadState.Present(decoded.getOrThrow())
        } else {
            JournalReadState.Corrupt(decoded.exceptionOrNull()?.message ?: "transaction.json 格式损坏")
        }
    }

    private fun cleanupTransaction(txId: String) {
        runCatching { journalFile.delete() }
        runCatching { File(txnRoot, txId).deleteRecursively() }
    }

    private fun quarantineCorruptJournal() {
        quarantineRoot.mkdirs()
        if (journalFile.isFile) {
            val dest = File(quarantineRoot, "transaction-corrupt-${System.currentTimeMillis()}.json")
            if (!journalFile.renameTo(dest)) {
                runCatching {
                    journalFile.copyTo(dest, overwrite = true)
                    journalFile.delete()
                }
            }
        }
        if (txnRoot.exists()) {
            val destTxn = File(quarantineRoot, "txn-${System.currentTimeMillis()}")
            if (!txnRoot.renameTo(destTxn)) {
                runCatching { txnRoot.deleteRecursively() }
            }
        }
    }
}

/**
 * Android 宿主启动恢复入口：在 `PluginInstaller.restore()` 之前调用。
 */
object DependencyRecovery {
    private const val TAG = "DependencyRecovery"

    fun recover(context: Context, host: PluginHost): RecoveryReport {
        val stateDir = File(context.filesDir, "plugin-state")
        val lockStore = LockfileStore(stateDir)
        val dexInstaller = PluginInstaller(context, host)
        val uiManager = UiPluginManager(context)

        val ops = object : RecoveryOps {
            override fun restoreStep(before: BeforePluginSnapshot, txnDir: File) {
                when (before.type) {
                    PluginType.DEX -> dexInstaller.restoreFromBefore(before, txnDir)
                    PluginType.UI -> uiManager.restoreFromBefore(before, txnDir)
                    else -> Unit
                }
            }

            override fun scanDiskPlugins(): List<DiskPluginState> {
                val result = mutableListOf<DiskPluginState>()
                dexInstaller.rawInstalledRecords().forEach { rec ->
                    val valid = dexInstaller.isArtifactValid(rec)
                    result += DiskPluginState(
                        id = PluginId(rec.id),
                        version = rec.version,
                        type = PluginType.DEX,
                        sha256 = if (valid) rec.sha256 else null,
                        artifactValid = valid,
                        entryClass = rec.entryClass,
                        provides = rec.provides.orEmpty().map { CapabilityId(it) }.toSet(),
                    )
                }
                uiManager.rawRecords().forEach { rec ->
                    val valid = uiManager.isUsable(rec)
                    result += DiskPluginState(
                        id = PluginId(rec.id),
                        version = rec.version,
                        type = PluginType.UI,
                        sha256 = if (valid) rec.sha256 else null,
                        artifactValid = valid,
                        entryClass = rec.entryClass,
                        provides = rec.capabilities.map { CapabilityId(it) }.toSet(),
                    )
                }
                return result
            }

            override fun quarantinePlugin(id: PluginId, quarantineDir: File) {
                dexInstaller.quarantine(id.value, File(quarantineDir, "dex"))
                uiManager.quarantine(id.value, File(quarantineDir, "ui"))
            }

            override fun cleanupStaging() {
                dexInstaller.cleanupStaging()
                File(context.filesDir, "ui-dependency-staging").deleteRecursively()
            }

            override fun currentHost(): LockedHost {
                val profile = PluginCatalogRepository.hostProfile()
                return LockedHost(api = profile.api, apiAbi = profile.apiAbi)
            }
        }

        val report = DependencyRecoveryEngine(stateDir, lockStore, ops).recover()
        if (report.decision != RecoveryDecision.NoPendingTransaction ||
            report.drifts.isNotEmpty() ||
            report.journalCorrupt
        ) {
            Log.i(
                TAG,
                "recover decision=${report.decision} rolledBack=${report.rolledBack.size} " +
                    "drifts=${report.drifts.size} quarantined=${report.quarantinedIds.size}",
            )
        }
        return report
    }
}
