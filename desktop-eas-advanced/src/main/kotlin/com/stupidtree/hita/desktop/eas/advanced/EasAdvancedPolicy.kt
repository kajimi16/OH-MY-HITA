package com.stupidtree.hita.desktop.eas.advanced

import java.net.URI

/**
 * 深圳校区教务（EAS Web / Mobile）与实验中心（GvSun LIMS）域名白名单及会话失效判定策略。
 */
object EasAdvancedPolicy {
    const val DIRECT_HOST = "jw.hitsz.edu.cn"
    const val PROXY_HOST = "jw-hitsz-edu-cn.hitsz.edu.cn"
    const val MOBILE_HOST = "mjw.hitsz.edu.cn"
    const val LAB_HOST = "lab.hitsz.edu.cn"
    const val CAS_HOST = "ids.hit.edu.cn"

    const val DIRECT_BASE_URL = "https://$DIRECT_HOST"
    const val PROXY_BASE_URL = "https://$PROXY_HOST"
    const val MOBILE_BASE_URL = "https://$MOBILE_HOST/incoSpringBoot"
    const val LAB_BASE_URL = "https://$LAB_HOST"

    const val CAS_DIRECT_LOGIN_URL =
        "https://$CAS_HOST/authserver/login?service=https%3A%2F%2F$DIRECT_HOST%2FcasLogin"
    const val PROXY_LOGIN_URL = "$PROXY_BASE_URL/authentication/main"
    const val LAB_LOGIN_URL = "$LAB_BASE_URL/hitszlims/test?PROJECT_NAME=hitszlims"

    val ALLOWED_EAS_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST, MOBILE_HOST)
    val ALLOWED_LAB_HOSTS: Set<String> = setOf(LAB_HOST)
    val ALLOWED_LOGIN_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST, LAB_HOST, CAS_HOST)

    fun isAllowedEasUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): Boolean =
        isAllowedHostUrl(url, ALLOWED_EAS_HOSTS, extraAllowedHosts)

    fun isAllowedLabUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): Boolean =
        isAllowedHostUrl(url, ALLOWED_LAB_HOSTS, extraAllowedHosts)

    fun isAllowedLoginUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return scheme == "https" && host in ALLOWED_LOGIN_HOSTS
    }

    fun resolveWebBaseUrl(cookies: Map<String, String>, preferredMode: EasEndpointMode? = null): String {
        if (preferredMode != null) {
            return preferredMode.baseUrl
        }
        val hasProxySession = !cookies["SESSION"].isNullOrBlank() && cookies["JSESSIONID"].isNullOrBlank()
        val hasDirectSession = !cookies["JSESSIONID"].isNullOrBlank()
        return when {
            hasProxySession -> PROXY_BASE_URL
            hasDirectSession -> DIRECT_BASE_URL
            else -> DIRECT_BASE_URL
        }
    }

    fun isLoginRedirectLocation(location: String?): Boolean {
        if (location.isNullOrBlank()) return false
        val lower = location.lowercase()
        return lower.contains("authserver") ||
            lower.contains("caslogin") ||
            lower.contains("/login") ||
            lower.contains("/webapp/login") ||
            lower.contains("trust.hitsz.edu.cn") ||
            lower.contains("authentication/require")
    }

    fun looksLikeLoginHtml(body: String): Boolean {
        val trimmed = body.trimStart()
        if (trimmed.isEmpty()) return false
        val startsHtml = trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            trimmed.startsWith("<script", ignoreCase = true)
        if (!startsHtml) return false
        val lower = trimmed.lowercase()
        return lower.contains("authserver") ||
            lower.contains("trust.hitsz.edu.cn") ||
            lower.contains("caslogin") ||
            lower.contains("/webapp/login") ||
            lower.contains("name=\"j_username\"") ||
            lower.contains("统一身份认证") ||
            lower.contains("login")
    }

    private fun isAllowedHostUrl(
        url: String,
        allowedHosts: Set<String>,
        extraAllowedHosts: Set<String>,
    ): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host in allowedHosts) return scheme == "https"
        return host in extraAllowedHosts && (scheme == "http" || scheme == "https")
    }
}
