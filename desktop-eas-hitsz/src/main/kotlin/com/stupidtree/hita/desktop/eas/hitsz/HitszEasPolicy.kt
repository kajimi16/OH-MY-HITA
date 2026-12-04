package com.stupidtree.hita.desktop.eas.hitsz

import java.net.URI

/**
 * 深圳校区教务（HITSZ EAS）域名与认证页面判定策略。
 *
 * 协议对齐 Android 侧 `ShenzhenWebLoginPolicy` 与 `EASource.jwBase`，纯 JVM 无 Android 依赖。
 */
object HitszEasPolicy {
    const val DIRECT_HOST = "jw.hitsz.edu.cn"
    const val PROXY_HOST = "jw-hitsz-edu-cn.hitsz.edu.cn"
    const val CAS_HOST = "ids.hit.edu.cn"

    const val DIRECT_BASE_URL = "https://$DIRECT_HOST"
    const val PROXY_BASE_URL = "https://$PROXY_HOST"

    /** 统一身份认证直接入口（完成认证后跳转回深圳教务）。 */
    const val CAS_DIRECT_LOGIN_URL =
        "https://$CAS_HOST/authserver/login?service=https%3A%2F%2F$DIRECT_HOST%2FcasLogin"

    const val DIRECT_LOGIN_URL = "$DIRECT_BASE_URL/authentication/main"
    const val PROXY_LOGIN_URL = "$PROXY_BASE_URL/authentication/main"

    val ALLOWED_EAS_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST)
    val ALLOWED_LOGIN_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST, CAS_HOST)

    /** 校验目标 URL 是否属于允许的深圳教务服务域名（可选放行测试用自定义域名）。 */
    fun isAllowedEasUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host in ALLOWED_EAS_HOSTS) {
            return scheme == "https"
        }
        return host in extraAllowedHosts && (scheme == "http" || scheme == "https")
    }

    /** 校验系统浏览器打开的登录入口 URL 是否在白名单内，防止开放跳转。 */
    fun isAllowedLoginUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return scheme == "https" && host in ALLOWED_LOGIN_HOSTS
    }

    /** 根据 Cookie 形态选择直连或校外代理域名（对齐 `EASource.jwBase`）。 */
    fun resolveBaseUrl(cookies: Map<String, String>, preferredMode: HitszEasEndpointMode? = null): String {
        val hasProxySession = !cookies["SESSION"].isNullOrBlank() && cookies["JSESSIONID"].isNullOrBlank()
        val hasDirectSession = !cookies["JSESSIONID"].isNullOrBlank()
        return when {
            hasProxySession -> PROXY_BASE_URL
            hasDirectSession -> DIRECT_BASE_URL
            preferredMode != null -> preferredMode.baseUrl
            else -> DIRECT_BASE_URL
        }
    }

    /** 判定页面 URL 与当前 Cookie 是否已进入深圳教务已认证态（对齐 `ShenzhenWebLoginPolicy`）。 */
    fun isAuthenticatedPage(url: String, cookies: Map<String, String>): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host.orEmpty().lowercase()
        if (host !in ALLOWED_EAS_HOSTS) return false
        val path = uri.path.orEmpty().lowercase()
        if (path.contains("login") ||
            path.contains("authserver") ||
            path.contains("authentication/require") ||
            path.contains("trust") ||
            path.contains("/portal")
        ) {
            return false
        }
        val academic =
            path.contains("authentication/main") ||
                path.contains("student_index") ||
                path.contains("user/me") ||
                path.contains("xszykb") ||
                path.contains("xsxk")
        val hasSession = !cookies["SESSION"].isNullOrBlank() ||
            (!cookies["JSESSIONID"].isNullOrBlank() && !cookies["route"].isNullOrBlank())
        return academic && hasSession
    }

    /** 判断重定向 Location 是否指向统一身份认证/登录页（会话过期）。 */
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
