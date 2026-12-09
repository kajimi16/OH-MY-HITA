package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.eas.protocol.HitszWireFormat
import java.net.URI

/**
 * 深圳校区教务（HITSZ EAS）与实验中心（GvSun LIMS）域名及认证页面判定策略。
 *
 * 协议对齐 Android 侧 `ShenzhenWebLoginPolicy` 与 `EASource.jwBase`，纯 JVM 无 Android 依赖。
 */
object HitszEasPolicy {
    const val DIRECT_HOST = "jw.hitsz.edu.cn"
    const val PROXY_HOST = "jw-hitsz-edu-cn.hitsz.edu.cn"
    const val MOBILE_HOST = "mjw.hitsz.edu.cn"
    const val LAB_HOST = "lab.hitsz.edu.cn"
    const val CAS_HOST = "ids.hit.edu.cn"

    const val DIRECT_BASE_URL = "https://$DIRECT_HOST"
    const val PROXY_BASE_URL = "https://$PROXY_HOST"
    const val MOBILE_BASE_URL = "https://$MOBILE_HOST/incoSpringBoot"
    const val LAB_BASE_URL = "https://$LAB_HOST"

    /** 统一身份认证直接入口（完成认证后跳转回深圳教务）。 */
    const val CAS_DIRECT_LOGIN_URL =
        "https://$CAS_HOST/authserver/login?service=https%3A%2F%2F$DIRECT_HOST%2FcasLogin"

    const val DIRECT_LOGIN_URL = "$DIRECT_BASE_URL/authentication/main"
    const val PROXY_LOGIN_URL = "$PROXY_BASE_URL/authentication/main"
    const val LAB_LOGIN_URL = "$LAB_BASE_URL/hitszlims/test?PROJECT_NAME=hitszlims"

    val ALLOWED_EAS_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST, MOBILE_HOST)
    val ALLOWED_LAB_HOSTS: Set<String> = setOf(LAB_HOST)
    val ALLOWED_LOGIN_HOSTS: Set<String> = setOf(DIRECT_HOST, PROXY_HOST, LAB_HOST, CAS_HOST)

    /** 校验目标 URL 是否处于允许主机集合中，且拒绝嵌入 userinfo 与非 HTTPS 正式主机。 */
    @JvmOverloads
    fun isAllowedHost(
        url: String,
        allowedHosts: Set<String>,
        extraAllowedHosts: Set<String> = emptySet(),
        allowHttpForExtra: Boolean = true,
    ): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (uri.rawUserInfo != null) return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host in allowedHosts) {
            return scheme == "https"
        }
        if (host in extraAllowedHosts) {
            return scheme == "https" || (allowHttpForExtra && scheme == "http")
        }
        return false
    }

    /** 校验目标 URL 是否属于允许的深圳教务服务域名（可选放行测试用自定义域名）。 */
    fun isAllowedEasUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): Boolean =
        isAllowedHost(url, ALLOWED_EAS_HOSTS, extraAllowedHosts)

    /** 校验目标 URL 是否属于允许的实验中心（GvSun LIMS）域名。 */
    fun isAllowedLabUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): Boolean =
        isAllowedHost(url, ALLOWED_LAB_HOSTS, extraAllowedHosts)

    /** 校验系统浏览器打开的登录入口 URL 是否在白名单内，防止开放跳转。 */
    fun isAllowedLoginUrl(url: String): Boolean =
        isAllowedHost(url, ALLOWED_LOGIN_HOSTS)

    /** 根据偏好模式或 Cookie 形态选择直连/校外代理域名（对齐 `EASource.jwBase`）。 */
    fun resolveBaseUrl(cookies: Map<String, String>, preferredMode: HitszEasEndpointMode? = null): String {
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
            lower.contains("/webapp/login") ||
            lower.contains("trust.hitsz.edu.cn") ||
            lower.contains("authentication/require")
    }

    /** 判断响应体是否为被拦截的 HTML 登录页。 */
    fun looksLikeLoginHtml(body: String): Boolean = HitszWireFormat.looksLikeLoginHtml(body)
}
