package com.stupidtree.hita.desktop.kit

import com.stupidtree.hita.desktop.api.DesktopLogger
import java.net.URI

/**
 * 脱敏日志工具：确保 Cookie、Bearer Token、API Key、URL 敏感查询参数与完整学号绝不写入日志。
 */
object SafeLog {

    private val BEARER_PATTERN = Regex("(?i)\\b(Bearer)\\s+[A-Za-z0-9._~+/=-]{6,}")
    private val COOKIE_HEADER_PATTERN = Regex("(?i)(Cookie|Set-Cookie)\\s*:\\s*([^\\r\\n]+)")
    private val SESSION_KV_PATTERN = Regex(
        "(?i)\\b(JSESSIONID|SESSION|CASTGC|MOD_AUTH_CAS|wengine_vpn_ticket|sdp_user_token|twfid|sign-key)\\s*=\\s*([^;\\s&]+)",
    )
    private val QUERY_SECRET_PATTERN = Regex(
        "(?i)([?&](?:ticket|token|access_token|id_token|code|password|passwd|pwd|secret)=)([^&#\\s]+)",
    )
    private val API_KEY_PATTERN = Regex("\\b(?:sk-[A-Za-z0-9_-]{10,}|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{16,})")

    fun redactForLog(cookies: Map<String, String>): String {
        val keys = cookies.keys.sorted().joinToString(",")
        return "count=${cookies.size}, keys=[$keys]"
    }

    fun redactForLog(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var out = raw
        out = BEARER_PATTERN.replace(out) { "${it.groupValues[1]} <redacted>" }
        out = COOKIE_HEADER_PATTERN.replace(out) { "${it.groupValues[1]}: <redacted>" }
        out = SESSION_KV_PATTERN.replace(out) { "${it.groupValues[1]}=<redacted>" }
        out = QUERY_SECRET_PATTERN.replace(out) { "${it.groupValues[1]}<redacted>" }
        out = API_KEY_PATTERN.replace(out) { "<redacted-key>" }
        return out
    }

    fun maskStudentId(rawStudentId: String?): String? {
        val clean = rawStudentId?.trim().orEmpty()
        if (clean.isEmpty()) return null
        if (clean.length <= 4) return "***"
        return "${clean.take(2)}${"*".repeat((clean.length - 4).coerceAtLeast(2))}${clean.takeLast(2)}"
    }

    fun safeHost(url: String?): String? =
        url?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { URI(raw).host?.takeIf { it.isNotBlank() } }.getOrNull()
        }

    fun info(logger: DesktopLogger?, message: String) {
        logger?.info(redactForLog(message))
    }

    fun warn(logger: DesktopLogger?, message: String, error: Throwable? = null) {
        logger?.warn(redactForLog(message), error)
    }

    fun error(logger: DesktopLogger?, message: String, error: Throwable? = null) {
        logger?.error(redactForLog(message), error)
    }
}
