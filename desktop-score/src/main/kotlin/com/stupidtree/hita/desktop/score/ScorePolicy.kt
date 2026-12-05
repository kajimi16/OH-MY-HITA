package com.stupidtree.hita.desktop.score

import java.net.URI

/**
 * 深圳校区教务（HITSZ EAS）域名白名单与会话失效判定策略。
 */
object ScorePolicy {
    const val DIRECT_HOST = "jw.hitsz.edu.cn"
    const val PROXY_HOST = "jw-hitsz-edu-cn.hitsz.edu.cn"
    const val MOBILE_HOST = "mjw.hitsz.edu.cn"
    const val CAS_HOST = "ids.hit.edu.cn"

    const val DIRECT_BASE_URL = "https://$DIRECT_HOST"
    const val PROXY_BASE_URL = "https://$PROXY_HOST"
    const val MOBILE_BASE_URL = "https://$MOBILE_HOST/incoSpringBoot"

    const val CAS_DIRECT_LOGIN_URL =
        "https://$CAS_HOST/authserver/login?service=https%3A%2F%2F$DIRECT_HOST%2FcasLogin"

    const val PROXY_LOGIN_URL = "$PROXY_BASE_URL/authentication/main"

    val ALLOWED_EAS_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST, MOBILE_HOST)
    val ALLOWED_LOGIN_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST, CAS_HOST)

    /** 校验目标 URL 是否属于允许的深圳教务域名（测试可通过 extraAllowedHosts 放行 127.0.0.1）。 */
    fun isAllowedEasUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host in ALLOWED_EAS_HOSTS) {
            return scheme == "https"
        }
        return host in extraAllowedHosts && (scheme == "http" || scheme == "https")
    }

    /** 校验浏览器登录入口 URL 是否在白名单内，防止开放跳转。 */
    fun isAllowedLoginUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return scheme == "https" && host in ALLOWED_LOGIN_HOSTS
    }

    /** 按偏好模式或 Cookie 形态自动选择直连/校外代理域名。 */
    fun resolveBaseUrl(cookies: Map<String, String>, preferredMode: ScoreEndpointMode? = null): String {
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

    /** 判断重定向 Location 是否指向统一身份认证/登录页。 */
    fun isLoginRedirectLocation(location: String?): Boolean {
        if (location.isNullOrBlank()) return false
        val lower = location.lowercase()
        return lower.contains("authserver") ||
            lower.contains("caslogin") ||
            lower.contains("/login") ||
            lower.contains("trust.hitsz.edu.cn") ||
            lower.contains("authentication/require")
    }

    /** 判断响应体是否为被拦截的 HTML 登录页。 */
    fun looksLikeLoginHtml(body: String): Boolean {
        val trimmed = body.trimStart()
        if (trimmed.isEmpty()) return false
        val startsHtml = trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true)
        if (!startsHtml) return false
        val lower = trimmed.lowercase()
        return lower.contains("authserver") ||
            lower.contains("trust.hitsz.edu.cn") ||
            lower.contains("caslogin") ||
            lower.contains("统一身份认证") ||
            lower.contains("login")
    }
}
