package com.stupidtree.hita.desktop.eas.hitsz

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * 深圳教务会话本地持久化存储。
 *
 * 安全约束：
 * - 仅保存在宿主分配的插件专属目录 [filesDir] 下的 `eas-session.json`；
 * - 写入时收敛为仅当前用户可读写权限（POSIX 0600 / Windows owner-only best-effort）；
 * - 清除凭据时先覆写文件内容再删除，防止残留。
 */
class HitszSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson: Gson = GsonBuilder().create()
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)

    private data class StoredSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
        val profile: HitszStudentProfile? = null,
        val accessToken: String? = null,
    )

    fun save(session: HitszEasSession) {
        val token = session.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCookies = if (token != null) {
            session.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
        } else {
            HitszCookieSanitizer.validateMap(session.cookies)
        }
        if (!HitszEasPolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw HitszEasException.Protocol("拒绝保存非法的教务域名会话")
        }
        filesDir.mkdirs()
        restrictDirPermissions(filesDir)

        val payload = gson.toJson(
            StoredSession(
                schema = 1,
                baseUrl = session.baseUrl,
                cookies = cleanCookies,
                verifiedAtMillis = session.verifiedAtMillis,
                profile = session.profile,
                accessToken = token,
            ),
        )
        val tmp = File(filesDir, "$SESSION_FILE_NAME.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        restrictFilePermissions(tmp)
        try {
            Files.move(
                tmp.toPath(),
                sessionFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(tmp.toPath(), sessionFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        restrictFilePermissions(sessionFile)
    }

    fun load(): HitszEasSession? {
        if (!sessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(sessionFile.readText(Charsets.UTF_8), StoredSession::class.java)
        }.getOrNull() ?: return null
        val baseUrl = stored.baseUrl?.takeIf {
            HitszEasPolicy.isAllowedEasUrl(it, extraAllowedHosts)
        } ?: return null
        val token = stored.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val rawCookies = stored.cookies.orEmpty()
        val cookies = if (token != null) {
            rawCookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
        } else {
            runCatching { HitszCookieSanitizer.validateMap(rawCookies) }.getOrNull() ?: return null
        }
        return HitszEasSession(
            baseUrl = baseUrl,
            cookies = cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            profile = stored.profile,
            accessToken = token,
        )
    }

    fun clear(): Boolean {
        if (!sessionFile.exists()) return false
        runCatching {
            val length = sessionFile.length().coerceIn(0L, 64L * 1024L).toInt()
            if (length > 0) {
                sessionFile.writeBytes(ByteArray(length))
            }
        }
        return sessionFile.delete()
    }

    fun sessionFilePath(): File = sessionFile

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
        const val SESSION_FILE_NAME = "eas-session.json"
    }
}
