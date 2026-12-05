package com.stupidtree.hita.desktop.portal

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * 校园门户插件本地隔离会话存储（`portal-session.json`）。
 *
 * 安全约束：
 * - 文件仅落盘于宿主分配的插件目录 [filesDir]；
 * - 写入时收敛为仅当前用户可读写权限（POSIX 0600 / Windows owner-only best-effort）；
 * - 清除时先零字节覆写再删除，避免令牌残留。
 */
class PortalSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson: Gson = GsonBuilder().create()
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)

    private data class StoredSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val token: String? = null,
        val verifiedAtMillis: Long = 0L,
        val userName: String? = null,
        val loginName: String? = null,
    )

    fun save(session: PortalSession) {
        val cleanBase = PortalClient.validateAllowedBaseUrl(session.baseUrl, extraAllowedHosts)
        val cleanToken = PortalClient.unwrapTokenValue(session.token)
        val payload = gson.toJson(
            StoredSession(
                schema = 1,
                baseUrl = cleanBase,
                token = cleanToken,
                verifiedAtMillis = session.verifiedAtMillis,
                userName = session.userName,
                loginName = session.loginName,
            ),
        )
        writeOwnerOnlyAtomically(sessionFile, payload)
    }

    fun load(): PortalSession? {
        if (!sessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(sessionFile.readText(Charsets.UTF_8), StoredSession::class.java)
        }.getOrNull() ?: return null
        val baseUrl = stored.baseUrl?.let { raw ->
            runCatching { PortalClient.validateAllowedBaseUrl(raw, extraAllowedHosts) }.getOrNull()
        } ?: return null
        val token = stored.token?.let { raw ->
            runCatching { PortalClient.unwrapTokenValue(raw) }.getOrNull()
        } ?: return null
        return PortalSession(
            baseUrl = baseUrl,
            token = token,
            verifiedAtMillis = stored.verifiedAtMillis,
            userName = stored.userName,
            loginName = stored.loginName,
        )
    }

    fun clear(): Boolean {
        if (!sessionFile.exists()) return false
        runCatching {
            val len = sessionFile.length().coerceIn(0L, 1024L * 1024L).toInt()
            if (len > 0) {
                sessionFile.writeBytes(ByteArray(len))
            }
        }
        return runCatching { Files.deleteIfExists(sessionFile.toPath()) }.getOrDefault(false)
    }

    fun sessionFilePath(): File = sessionFile

    private fun writeOwnerOnlyAtomically(target: File, content: String) {
        val parent = target.parentFile ?: filesDir
        parent.mkdirs()
        restrictDirPermissions(parent)

        val tmp = File(parent, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        restrictFilePermissions(tmp)
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        restrictFilePermissions(target)
    }

    private fun restrictFilePermissions(file: File) {
        val posixApplied = runCatching {
            Files.setPosixFilePermissions(
                file.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
            true
        }.getOrDefault(false)
        if (!posixApplied) {
            runCatching {
                file.setReadable(false, false)
                file.setWritable(false, false)
                file.setExecutable(false, false)
                file.setReadable(true, true)
                file.setWritable(true, true)
            }
        }
    }

    private fun restrictDirPermissions(dir: File) {
        runCatching {
            Files.setPosixFilePermissions(
                dir.toPath(),
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE,
                ),
            )
        }
    }

    companion object {
        const val SESSION_FILE_NAME = "portal-session.json"
    }
}
