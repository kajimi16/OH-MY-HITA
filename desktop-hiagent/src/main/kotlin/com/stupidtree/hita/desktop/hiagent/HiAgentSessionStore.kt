package com.stupidtree.hita.desktop.hiagent

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * 校内免费 AI 算力插件本地隔离会话存储（`hiagent-session.json`）。
 *
 * 安全约束：
 * - 文件仅落盘于宿主分配的插件目录 [filesDir]；
 * - 写入时收敛为仅当前用户可读写权限（POSIX 0600 / Windows owner-only best-effort）；
 * - 清除时先零字节覆写再删除，避免会话 Cookie 或 CSRF 令牌残留；
 * - 短期 AI Gateway JWT 仅保留于内存，不落盘；
 * - [toString] 严格脱敏，绝不输出任何会话字段。
 */
class HiAgentSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson: Gson = GsonBuilder().create()
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)

    private data class StoredSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val csrfToken: String? = null,
        val verifiedAtMillis: Long = 0L,
        val userName: String? = null,
        val displayName: String? = null,
        val roleName: String? = null,
        val tenantId: String? = null,
        val tenantName: String? = null,
    )

    fun save(session: HiAgentSession) {
        val cleanBase = HiAgentClient.validateAllowedBaseUrl(session.baseUrl, extraAllowedHosts)
        val cleanCookies = sanitizeCookies(session.cookies)
        val cleanCsrf = sanitizeToken(session.csrfToken.ifBlank { cleanCookies[HiAgentClient.CSRF_COOKIE_NAME].orEmpty() })
        val mergedCookies = if (cleanCsrf.isNotBlank() && cleanCookies[HiAgentClient.CSRF_COOKIE_NAME].isNullOrBlank()) {
            cleanCookies + (HiAgentClient.CSRF_COOKIE_NAME to cleanCsrf)
        } else {
            cleanCookies
        }
        val payload = gson.toJson(
            StoredSession(
                schema = 1,
                baseUrl = cleanBase,
                cookies = mergedCookies,
                csrfToken = cleanCsrf,
                verifiedAtMillis = session.verifiedAtMillis,
                userName = session.userName,
                displayName = session.displayName,
                roleName = session.roleName,
                tenantId = session.tenantId,
                tenantName = session.tenantName,
            ),
        )
        writeOwnerOnlyAtomically(sessionFile, payload)
    }

    fun load(): HiAgentSession? {
        if (!sessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(sessionFile.readText(Charsets.UTF_8), StoredSession::class.java)
        }.getOrNull() ?: return null
        val baseUrl = stored.baseUrl?.let { raw ->
            runCatching { HiAgentClient.validateAllowedBaseUrl(raw, extraAllowedHosts) }.getOrNull()
        } ?: return null
        val cookies = sanitizeCookies(stored.cookies.orEmpty())
        val csrf = sanitizeToken(stored.csrfToken ?: cookies[HiAgentClient.CSRF_COOKIE_NAME].orEmpty())
        if (cookies.isEmpty() && csrf.isBlank()) return null
        return HiAgentSession(
            baseUrl = baseUrl,
            cookies = cookies,
            csrfToken = csrf,
            verifiedAtMillis = stored.verifiedAtMillis,
            userName = stored.userName,
            displayName = stored.displayName,
            roleName = stored.roleName,
            tenantId = stored.tenantId,
            tenantName = stored.tenantName,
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

    override fun toString(): String =
        "HiAgentSessionStore(hasSessionFile=${sessionFile.isFile})"

    private fun sanitizeCookies(raw: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in raw) {
            val cleanK = k.trim()
            val cleanV = v.trim()
            if (cleanK.isNotEmpty() && cleanV.isNotEmpty() &&
                cleanK.none { it == '\r' || it == '\n' || it == ';' || it == '=' } &&
                cleanV.none { it == '\r' || it == '\n' || it == ';' }
            ) {
                out[cleanK] = cleanV
            }
        }
        return out
    }

    private fun sanitizeToken(raw: String): String {
        val clean = raw.trim()
        require(clean.none { it == '\r' || it == '\n' }) { "CSRF 令牌包含非法字符" }
        return clean
    }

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
        const val SESSION_FILE_NAME = "hiagent-session.json"
    }
}
