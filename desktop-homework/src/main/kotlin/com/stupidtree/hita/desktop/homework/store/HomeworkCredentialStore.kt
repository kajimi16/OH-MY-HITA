package com.stupidtree.hita.desktop.homework.store

import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaConnection
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaSession
import com.stupidtree.hita.desktop.homework.grader.GraderSessionPolicy
import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File

data class StoredGraderCredential(
    val accountId: String,
    val accountName: String,
    val cookieHeader: String,
)

data class StoredCredentials(
    val grader: StoredGraderCredential? = null,
    val geniusTa: GeniusTaConnection? = null,
)

/**
 * 仅在插件私有 `ctx.filesDir()` 下保存会话凭据，并收敛文件访问权限。
 *
 * 安全契约：
 * - 绝不持久化 GeniusTA 明文密码，仅保存验证通过的会话凭证；
 * - 通过 [AtomicJsonFileStore] 原子写盘并设置仅当前用户可读写权限；
 * - 双平台均退出时直接覆写零字节并删除凭据文件，不留残留；
 * - 任何路径下均不向日志输出 Cookie 或会话值。
 */
class HomeworkCredentialStore(private val filesDir: File) {
    private val lock = Any()

    private data class StoredGraderRecord(
        val accountId: String? = null,
        val accountName: String? = null,
        val cookieHeader: String? = null,
    )

    private data class StoredGeniusTaRecord(
        val accountId: String? = null,
        val accountName: String? = null,
        val sessionId: String? = null,
        val cookieValue: String? = null,
        val expiresAt: Long? = null,
    )

    private data class StoredFilePayload(
        val grader: StoredGraderRecord? = null,
        val geniusTa: StoredGeniusTaRecord? = null,
    )

    private val store = AtomicJsonFileStore(
        path = File(filesDir, FILE_NAME).toPath(),
        clazz = StoredFilePayload::class.java,
        defaultValue = { StoredFilePayload() },
        ownerOnly = true,
    )

    fun load(): StoredCredentials = synchronized(lock) {
        val raw = store.load()
        StoredCredentials(
            grader = parseGrader(raw.grader),
            geniusTa = parseGeniusTa(raw.geniusTa),
        )
    }

    fun saveGrader(credential: StoredGraderCredential) = synchronized(lock) {
        val validCookie = GraderSessionPolicy.sessionCookie(credential.cookieHeader)
            ?: throw IllegalArgumentException("Invalid Grader cookie")
        val current = load()
        writeLocked(current.copy(grader = credential.copy(cookieHeader = validCookie)))
    }

    fun saveGeniusTa(connection: GeniusTaConnection) = synchronized(lock) {
        val current = load()
        writeLocked(current.copy(geniusTa = connection))
    }

    fun clearGrader() = synchronized(lock) {
        val current = load()
        writeLocked(current.copy(grader = null))
    }

    fun clearGeniusTa() = synchronized(lock) {
        val current = load()
        writeLocked(current.copy(geniusTa = null))
    }

    fun clearAll() = synchronized(lock) {
        store.delete()
    }

    fun credentialFile(): File = store.path.toFile()

    private fun writeLocked(credentials: StoredCredentials) {
        if (credentials.grader == null && credentials.geniusTa == null) {
            store.delete()
            return
        }
        store.save(
            StoredFilePayload(
                grader = credentials.grader?.let { g ->
                    StoredGraderRecord(
                        accountId = g.accountId,
                        accountName = g.accountName,
                        cookieHeader = g.cookieHeader,
                    )
                },
                geniusTa = credentials.geniusTa?.let { gta ->
                    StoredGeniusTaRecord(
                        accountId = gta.accountId,
                        accountName = gta.accountName,
                        sessionId = gta.session.id,
                        cookieValue = gta.session.cookieValue,
                        expiresAt = gta.session.expiresAt,
                    )
                },
            ),
        )
    }

    private fun parseGrader(obj: StoredGraderRecord?): StoredGraderCredential? {
        if (obj == null) return null
        val accountId = obj.accountId?.takeIf { it.isNotBlank() } ?: return null
        val accountName = obj.accountName?.takeIf { it.isNotBlank() } ?: accountId
        val rawCookie = obj.cookieHeader ?: return null
        val validCookie = GraderSessionPolicy.sessionCookie(rawCookie) ?: return null
        return StoredGraderCredential(
            accountId = accountId,
            accountName = accountName,
            cookieHeader = validCookie,
        )
    }

    private fun parseGeniusTa(obj: StoredGeniusTaRecord?): GeniusTaConnection? {
        if (obj == null) return null
        val accountId = obj.accountId?.takeIf { it.isNotBlank() } ?: return null
        val accountName = obj.accountName?.takeIf { it.isNotBlank() } ?: accountId
        val sessionId = obj.sessionId ?: return null
        val cookieValue = obj.cookieValue ?: return null
        val expiresAt = obj.expiresAt ?: return null
        val session = runCatching { GeniusTaSession(sessionId, cookieValue, expiresAt) }.getOrNull()
            ?: return null
        return GeniusTaConnection(accountId = accountId, accountName = accountName, session = session)
    }

    companion object {
        private const val FILE_NAME = "credentials.json"
    }
}
