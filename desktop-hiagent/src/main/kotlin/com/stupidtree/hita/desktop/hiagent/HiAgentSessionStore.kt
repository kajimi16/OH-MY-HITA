package com.stupidtree.hita.desktop.hiagent

import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File

/**
 * 校内免费 AI 算力插件本地隔离会话存储（`hiagent-session.json`）。
 *
 * 安全约束：
 * - 文件仅落盘于宿主分配的插件目录 [filesDir]；
 * - 通过 [AtomicJsonFileStore] 原子写盘并收敛为仅当前用户可读写权限；
 * - 清除时先零字节覆写再删除，避免会话 Cookie 或 CSRF 令牌残留；
 * - 短期 AI Gateway JWT 仅保留于内存，不落盘；
 * - [toString] 严格脱敏，绝不输出任何会话字段。
 */
class HiAgentSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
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

    private val store = AtomicJsonFileStore(
        path = sessionFile.toPath(),
        clazz = StoredSession::class.java,
        defaultValue = { StoredSession() },
        ownerOnly = true,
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
        store.save(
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
    }

    fun load(): HiAgentSession? {
        if (!sessionFile.isFile) return null
        val stored = store.load()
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

    fun clear(): Boolean = store.delete()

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

    companion object {
        const val SESSION_FILE_NAME = "hiagent-session.json"
    }
}
