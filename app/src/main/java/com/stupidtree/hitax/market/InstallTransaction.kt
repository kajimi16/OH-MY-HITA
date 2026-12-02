package com.stupidtree.hitax.market

import com.stupidtree.hita.resolver.BeforePluginSnapshot
import com.stupidtree.hita.resolver.InstallExecutionOutcome
import com.stupidtree.hita.resolver.LockedHost
import com.stupidtree.hita.resolver.Lockfile
import com.stupidtree.hita.resolver.LockfileCodec
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.ResolutionError
import com.stupidtree.hita.resolver.ResolutionErrorCode
import com.stupidtree.hita.resolver.ResolutionPlan
import com.stupidtree.hita.resolver.ResolvedNode
import com.stupidtree.hita.resolver.RuntimeServiceVerifier
import com.stupidtree.hita.resolver.TransactionJournal
import com.stupidtree.hita.resolver.TransactionJournalCodec
import com.stupidtree.hita.resolver.TransactionPhase
import com.stupidtree.hita.resolver.TransactionStep
import java.io.File
import java.util.UUID

/**
 * 事务与具体插件安装器之间的窄接口，便于在纯 JVM 测试中完整模拟崩溃与回滚。
 */
interface TransactionTargetOps {
    fun captureBefore(node: ResolvedNode, txnDir: File): BeforePluginSnapshot
    fun installNode(node: ResolvedNode): Boolean
    fun enableNode(id: PluginId)
    fun disableNode(id: PluginId) {}
    fun restoreBefore(before: BeforePluginSnapshot, txnDir: File)
}

/**
 * 跨插件原子安装事务（P2）。
 *
 * 状态机：PREPARED -> APPLYING -> VERIFYING -> COMMITTING -> COMMITTED；
 * 任一步失败即按已执行步骤逆序还原旧快照，若回滚本身失败则保留 journal 并返回 RECOVERY_REQUIRED。
 */
class InstallTransaction(
    private val stateDir: File,
    private val lockfileStore: LockfileStore,
    private val ops: TransactionTargetOps,
    private val verifier: RuntimeServiceVerifier,
    private val txIdFactory: () -> String = { UUID.randomUUID().toString().replace("-", "").take(12) },
    private val clockMs: () -> Long = System::currentTimeMillis,
) {

    private val journalFile: File = File(stateDir, JOURNAL_NAME)

    fun execute(
        plan: ResolutionPlan,
        host: LockedHost,
        sourceUrl: String? = null,
        onPhase: (TransactionPhase, Int) -> Unit = { _, _ -> },
    ): InstallExecutionOutcome {
        val txId = txIdFactory()
        val txnDir = File(File(stateDir, TXN_DIR_NAME), txId)
        txnDir.deleteRecursively()
        check(txnDir.mkdirs() || txnDir.exists()) { "无法创建事务快照目录" }

        val steps = plan.nodes.map { node ->
            val before = ops.captureBefore(node, txnDir)
            TransactionStep(
                id = node.manifest.id,
                type = node.manifest.type,
                version = node.manifest.version,
                sha256 = node.artifact.sha256,
                done = false,
                before = before,
            )
        }.toMutableList()

        var journal = TransactionJournal(
            txId = txId,
            phase = TransactionPhase.PREPARED,
            createdAtEpochMs = clockMs(),
            steps = steps,
        )
        flushJournal(journal)
        onPhase(TransactionPhase.PREPARED, 0)

        // 先启用已安装但停用的 required provider：失败时还未修改磁盘文件，无副作用。
        val enabledBeforeInstall = mutableListOf<PluginId>()
        for (id in plan.enableAfterInstall) {
            val err = runCatching { ops.enableNode(id) }.exceptionOrNull()
            if (err != null) {
                enabledBeforeInstall.asReversed().forEach { runCatching { ops.disableNode(it) } }
                cleanupTxnArtifacts(txnDir)
                return InstallExecutionOutcome.Failure(
                    ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        id,
                        detail = "启用依赖失败：${err.message ?: err.javaClass.simpleName}",
                    ),
                )
            }
            enabledBeforeInstall += id
        }

        journal = journal.copy(phase = TransactionPhase.APPLYING)
        flushJournal(journal)

        val mutatedIds = mutableListOf<PluginId>()
        for (idx in plan.nodes.indices) {
            val node = plan.nodes[idx]
            val changed = try {
                ops.installNode(node)
            } catch (t: Throwable) {
                return rollbackFailure(
                    journal = journal,
                    txnDir = txnDir,
                    enabledBeforeInstall = enabledBeforeInstall,
                    restoreLock = false,
                    cause = ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        node.manifest.id,
                        detail = t.message ?: t.javaClass.simpleName,
                    ),
                )
            }
            if (changed) mutatedIds += node.manifest.id

            val missing = try {
                verifier.missingServices(node)
            } catch (t: Throwable) {
                steps[idx] = steps[idx].copy(done = true)
                journal = journal.copy(steps = steps.toList())
                flushJournal(journal)
                return rollbackFailure(
                    journal = journal,
                    txnDir = txnDir,
                    enabledBeforeInstall = enabledBeforeInstall,
                    restoreLock = false,
                    cause = ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        node.manifest.id,
                        detail = "运行时服务校验失败：${t.message ?: t.javaClass.simpleName}",
                    ),
                )
            }

            steps[idx] = steps[idx].copy(done = true)
            journal = journal.copy(steps = steps.toList())
            flushJournal(journal)
            onPhase(TransactionPhase.APPLYING, idx + 1)

            if (missing.isNotEmpty()) {
                return rollbackFailure(
                    journal = journal,
                    txnDir = txnDir,
                    enabledBeforeInstall = enabledBeforeInstall,
                    restoreLock = false,
                    cause = ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        node.manifest.id,
                        requirement = node.manifest.provides
                            .filterNot { it.value.startsWith("hita.ui.") }
                            .joinToString(",") { it.value },
                        detail = "manifest 声明提供 capability，但宿主缺少运行时服务：" +
                            missing.joinToString("、"),
                        hint = "检查插件是否真正注册了对应 ServiceKey",
                    ),
                )
            }
        }

        val currentLock = when (val read = lockfileStore.read()) {
            is LockfileStore.ReadResult.Ok -> read.lockfile
            else -> Lockfile.empty(host)
        }
        val nextLock = currentLock.applyPlan(plan, host, sourceUrl)
        val draftSha = LockfileStore.sha256OfText(LockfileCodec.encode(nextLock))

        journal = journal.copy(phase = TransactionPhase.COMMITTING, draftLockSha256 = draftSha)
        flushJournal(journal)
        onPhase(TransactionPhase.COMMITTING, plan.nodes.size)

        val writeError = runCatching { lockfileStore.write(nextLock) }.exceptionOrNull()
        if (writeError != null) {
            return rollbackFailure(
                journal = journal,
                txnDir = txnDir,
                enabledBeforeInstall = enabledBeforeInstall,
                restoreLock = true,
                cause = ResolutionError(
                    ResolutionErrorCode.INSTALL_FAILED,
                    detail = "写入 lock.json 失败：${writeError.message ?: writeError.javaClass.simpleName}",
                ),
            )
        }

        cleanupTxnArtifacts(txnDir)
        return InstallExecutionOutcome.Success(mutatedIds)
    }

    private fun flushJournal(journal: TransactionJournal) {
        LockfileStore.writeAtomicText(journalFile, TransactionJournalCodec.encode(journal))
    }

    private fun cleanupTxnArtifacts(txnDir: File) {
        runCatching { journalFile.delete() }
        runCatching { txnDir.deleteRecursively() }
    }

    private fun rollbackFailure(
        journal: TransactionJournal,
        txnDir: File,
        enabledBeforeInstall: List<PluginId>,
        restoreLock: Boolean,
        cause: ResolutionError,
    ): InstallExecutionOutcome.Failure {
        val rolledBack = mutableListOf<PluginId>()
        val rollbackFailures = mutableListOf<ResolutionError>()

        journal.steps.filter { it.done }.asReversed().forEach { step ->
            val err = runCatching { ops.restoreBefore(step.before, txnDir) }.exceptionOrNull()
            if (err == null) {
                rolledBack += step.id
            } else {
                rollbackFailures += ResolutionError(
                    ResolutionErrorCode.RECOVERY_REQUIRED,
                    step.id,
                    detail = "回滚失败：${err.message ?: err.javaClass.simpleName}",
                )
            }
        }

        enabledBeforeInstall.asReversed().forEach { id ->
            runCatching { ops.disableNode(id) }
        }

        if (restoreLock) {
            runCatching { lockfileStore.restoreBackup() }
        }

        if (rollbackFailures.isEmpty()) {
            cleanupTxnArtifacts(txnDir)
        }

        val finalCode = if (rollbackFailures.isEmpty()) {
            ResolutionErrorCode.ROLLED_BACK
        } else {
            ResolutionErrorCode.RECOVERY_REQUIRED
        }
        return InstallExecutionOutcome.Failure(
            cause = cause.copy(
                code = finalCode,
                detail = "${cause.code.name}: ${cause.detail.orEmpty()}",
            ),
            rolledBack = rolledBack,
            rollbackFailures = rollbackFailures,
        )
    }

    companion object {
        const val JOURNAL_NAME = "transaction.json"
        const val TXN_DIR_NAME = "txn"
        const val QUARANTINE_DIR_NAME = "quarantine"
    }
}
