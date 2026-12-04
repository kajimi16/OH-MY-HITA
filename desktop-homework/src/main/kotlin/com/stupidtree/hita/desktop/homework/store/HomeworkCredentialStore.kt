package com.stupidtree.hita.desktop.homework.store

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaConnection
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaSession
import com.stupidtree.hita.desktop.homework.grader.GraderSessionPolicy
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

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
 * - 写入时先落临时文件并设置仅当前用户可读写（POSIX `600` / Windows owner-only），再原子替换；
 * - 双平台均退出时直接删除凭据文件，不留残留；
 * - 任何路径下均不向日志输出 Cookie 或会话值。
 */
class HomeworkCredentialStore(private val filesDir: File) {
    private val lock = Any()
    private val gson = Gson()
    private val file: File get() = File(filesDir, FILE_NAME)

    fun load(): StoredCredentials = synchronized(lock) {
        val target = file
        if (!target.isFile) return StoredCredentials()
        return runCatching {
            val text = target.readText(StandardCharsets.UTF_8)
            val root = JsonParser.parseString(text).asJsonObject
            val grader = parseGrader(root.getAsJsonObject("grader"))
            val geniusTa = parseGeniusTa(root.getAsJsonObject("geniusTa"))
            StoredCredentials(grader = grader, geniusTa = geniusTa)
        }.getOrElse { StoredCredentials() }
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
        runCatching { file.delete() }
    }

    fun credentialFile(): File = file

    private fun writeLocked(credentials: StoredCredentials) {
        if (credentials.grader == null && credentials.geniusTa == null) {
            runCatching { file.delete() }
            return
        }
        if (!filesDir.exists()) {
            filesDir.mkdirs()
        }
        restrictDirectoryPermissions(filesDir)

        val root = JsonObject()
        credentials.grader?.let { g ->
            root.add(
                "grader",
                JsonObject().apply {
                    addProperty("accountId", g.accountId)
                    addProperty("accountName", g.accountName)
                    addProperty("cookieHeader", g.cookieHeader)
                },
            )
        }
        credentials.geniusTa?.let { gta ->
            root.add(
                "geniusTa",
                JsonObject().apply {
                    addProperty("accountId", gta.accountId)
                    addProperty("accountName", gta.accountName)
                    addProperty("sessionId", gta.session.id)
                    addProperty("cookieValue", gta.session.cookieValue)
                    addProperty("expiresAt", gta.session.expiresAt)
                },
            )
        }

        val tmp = File(filesDir, ".$FILE_NAME.${UUID.randomUUID()}.tmp")
        try {
            tmp.writeText(gson.toJson(root), StandardCharsets.UTF_8)
            restrictFilePermissions(tmp)
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            restrictFilePermissions(file)
        } finally {
            if (tmp.exists()) {
                runCatching { tmp.delete() }
            }
        }
    }

    private fun parseGrader(obj: JsonObject?): StoredGraderCredential? {
        if (obj == null) return null
        val accountId = obj.get("accountId")?.asString?.takeIf { it.isNotBlank() } ?: return null
        val accountName = obj.get("accountName")?.asString?.takeIf { it.isNotBlank() } ?: accountId
        val rawCookie = obj.get("cookieHeader")?.asString ?: return null
        val validCookie = GraderSessionPolicy.sessionCookie(rawCookie) ?: return null
        return StoredGraderCredential(
            accountId = accountId,
            accountName = accountName,
            cookieHeader = validCookie,
        )
    }

    private fun parseGeniusTa(obj: JsonObject?): GeniusTaConnection? {
        if (obj == null) return null
        val accountId = obj.get("accountId")?.asString?.takeIf { it.isNotBlank() } ?: return null
        val accountName = obj.get("accountName")?.asString?.takeIf { it.isNotBlank() } ?: accountId
        val sessionId = obj.get("sessionId")?.asString ?: return null
        val cookieValue = obj.get("cookieValue")?.asString ?: return null
        val expiresAt = obj.get("expiresAt")?.asLong ?: return null
        val session = runCatching { GeniusTaSession(sessionId, cookieValue, expiresAt) }.getOrNull()
            ?: return null
        return GeniusTaConnection(accountId = accountId, accountName = accountName, session = session)
    }

    private fun restrictFilePermissions(target: File) {
        val posixApplied = runCatching {
            Files.setPosixFilePermissions(target.toPath(), PosixFilePermissions.fromString("rw-------"))
            true
        }.getOrDefault(false)
        if (!posixApplied) {
            runCatching {
                target.setReadable(false, false)
                target.setWritable(false, false)
                target.setExecutable(false, false)
                target.setReadable(true, true)
                target.setWritable(true, true)
            }
        }
    }

    private fun restrictDirectoryPermissions(dir: File) {
        runCatching {
            Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------"))
        }
    }

    companion object {
        private const val FILE_NAME = "credentials.json"
    }
}
