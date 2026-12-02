package com.stupidtree.hita.resolver

enum class TransactionPhase {
    PREPARED,
    APPLYING,
    COMMITTING;

    companion object {
        fun fromWire(raw: String?): TransactionPhase? = values().firstOrNull {
            it.name.equals(raw?.trim(), ignoreCase = true)
        }
    }
}

/**
 * 安装前单个节点在磁盘与启用集合里的快照，供回滚与崩溃恢复精确还原。
 */
data class BeforePluginSnapshot(
    val id: PluginId,
    val type: PluginType,
    val existed: Boolean,
    val wasEnabled: Boolean,
    val version: String? = null,
    val sha256: String? = null,
    val snapshotSubdir: String? = null,
)

data class TransactionStep(
    val id: PluginId,
    val type: PluginType,
    val version: String,
    val sha256: String,
    val done: Boolean = false,
    val before: BeforePluginSnapshot,
)

/**
 * 跨重启安装事务日志（对应 `plugin-state/transaction.json`）。
 */
data class TransactionJournal(
    val schema: Int = SCHEMA_VERSION,
    val txId: String,
    val phase: TransactionPhase,
    val createdAtEpochMs: Long,
    val draftLockSha256: String? = null,
    val steps: List<TransactionStep> = emptyList(),
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

sealed interface JournalReadState {
    data object Absent : JournalReadState
    data class Corrupt(val reason: String) : JournalReadState
    data class Present(val journal: TransactionJournal) : JournalReadState
}

sealed interface RecoveryDecision {
    data object NoPendingTransaction : RecoveryDecision
    data class QuarantineCorruptJournal(val reason: String) : RecoveryDecision
    data class CleanupOnly(val txId: String) : RecoveryDecision
    data class RollbackSteps(val txId: String, val stepsReversed: List<TransactionStep>) : RecoveryDecision
    data class FinalizeCommitted(val txId: String) : RecoveryDecision
    data class RollbackAndRestoreLock(val txId: String, val stepsReversed: List<TransactionStep>) : RecoveryDecision
}

/**
 * 纯函数恢复决策器：依据 `transaction.json` 阶段与当前 `lock.json` 校验和决定恢复动作。
 */
object TransactionRecoveryPlanner {

    fun decide(journalState: JournalReadState, currentLockSha256: String?): RecoveryDecision =
        when (journalState) {
            JournalReadState.Absent -> RecoveryDecision.NoPendingTransaction
            is JournalReadState.Corrupt -> RecoveryDecision.QuarantineCorruptJournal(journalState.reason)
            is JournalReadState.Present -> {
                val j = journalState.journal
                val doneReversed = j.steps.filter { it.done }.asReversed()
                when (j.phase) {
                    TransactionPhase.PREPARED -> RecoveryDecision.CleanupOnly(j.txId)
                    TransactionPhase.APPLYING -> {
                        if (doneReversed.isEmpty()) RecoveryDecision.CleanupOnly(j.txId)
                        else RecoveryDecision.RollbackSteps(j.txId, doneReversed)
                    }
                    TransactionPhase.COMMITTING -> {
                        if (!j.draftLockSha256.isNullOrBlank() &&
                            !currentLockSha256.isNullOrBlank() &&
                            j.draftLockSha256.equals(currentLockSha256, ignoreCase = true)
                        ) {
                            RecoveryDecision.FinalizeCommitted(j.txId)
                        } else {
                            RecoveryDecision.RollbackAndRestoreLock(j.txId, doneReversed)
                        }
                    }
                }
            }
        }
}

object TransactionJournalCodec {

    fun encode(journal: TransactionJournal): String {
        val root = JsonValue.Obj(
            linkedMapOf(
                "schema" to JsonValue.Num(journal.schema.toString()),
                "txId" to JsonValue.Str(journal.txId),
                "phase" to JsonValue.Str(journal.phase.name),
                "createdAtEpochMs" to JsonValue.Num(journal.createdAtEpochMs.toString()),
                "draftLockSha256" to (journal.draftLockSha256?.let { JsonValue.Str(it) } ?: JsonValue.Null),
                "steps" to JsonValue.Arr(
                    journal.steps.map { step ->
                        JsonValue.Obj(
                            linkedMapOf(
                                "id" to JsonValue.Str(step.id.value),
                                "type" to JsonValue.Str(step.type.name.lowercase()),
                                "version" to JsonValue.Str(step.version),
                                "sha256" to JsonValue.Str(step.sha256),
                                "done" to JsonValue.Bool(step.done),
                                "before" to JsonValue.Obj(
                                    linkedMapOf(
                                        "id" to JsonValue.Str(step.before.id.value),
                                        "type" to JsonValue.Str(step.before.type.name.lowercase()),
                                        "existed" to JsonValue.Bool(step.before.existed),
                                        "wasEnabled" to JsonValue.Bool(step.before.wasEnabled),
                                        "version" to (step.before.version?.let { JsonValue.Str(it) } ?: JsonValue.Null),
                                        "sha256" to (step.before.sha256?.let { JsonValue.Str(it) } ?: JsonValue.Null),
                                        "snapshotSubdir" to (
                                            step.before.snapshotSubdir?.let { JsonValue.Str(it) } ?: JsonValue.Null
                                            ),
                                    ),
                                ),
                            ),
                        )
                    },
                ),
            ),
        )
        return Json.stringify(root)
    }

    fun decode(text: String): Result<TransactionJournal> = runCatching {
        val root = Json.parse(text).objOrNull()
            ?: throw JsonParseException("journal 根节点必须是 JSON 对象")
        val schema = root.int("schema")
            ?: throw JsonParseException("journal 缺少 schema")
        if (schema != TransactionJournal.SCHEMA_VERSION) {
            throw JsonParseException("不支持的 journal schema: $schema")
        }
        val txId = root.str("txId")?.takeIf { it.isNotBlank() }
            ?: throw JsonParseException("journal 缺少 txId")
        val phaseRaw = root.str("phase")
        val phase = TransactionPhase.fromWire(phaseRaw)
            ?: throw JsonParseException("journal phase 非法: $phaseRaw")
        val createdAt = root.long("createdAtEpochMs") ?: 0L
        val draftSha = root.str("draftLockSha256")
        val stepsArr = root.arr("steps")
            ?: throw JsonParseException("journal 缺少 steps")
        val steps = stepsArr.items.mapIndexed { idx, raw ->
            val obj = raw.objOrNull() ?: throw JsonParseException("steps[$idx] 必须是对象")
            val id = PluginId(obj.str("id") ?: throw JsonParseException("steps[$idx] 缺少 id"))
            val typeStr = obj.str("type")
            val type = PluginType.fromWire(typeStr)
                ?: throw JsonParseException("steps[$idx] 类型非法: $typeStr")
            val version = obj.str("version") ?: throw JsonParseException("steps[$idx] 缺少 version")
            val sha = obj.str("sha256") ?: throw JsonParseException("steps[$idx] 缺少 sha256")
            val done = obj.bool("done") ?: false
            val beforeObj = obj.obj("before") ?: throw JsonParseException("steps[$idx] 缺少 before")
            val beforeType = PluginType.fromWire(beforeObj.str("type")) ?: type
            val before = BeforePluginSnapshot(
                id = PluginId(beforeObj.str("id") ?: id.value),
                type = beforeType,
                existed = beforeObj.bool("existed") ?: false,
                wasEnabled = beforeObj.bool("wasEnabled") ?: false,
                version = beforeObj.str("version"),
                sha256 = beforeObj.str("sha256"),
                snapshotSubdir = beforeObj.str("snapshotSubdir"),
            )
            TransactionStep(
                id = id,
                type = type,
                version = version,
                sha256 = sha,
                done = done,
                before = before,
            )
        }
        TransactionJournal(
            schema = schema,
            txId = txId,
            phase = phase,
            createdAtEpochMs = createdAt,
            draftLockSha256 = draftSha,
            steps = steps,
        )
    }
}
