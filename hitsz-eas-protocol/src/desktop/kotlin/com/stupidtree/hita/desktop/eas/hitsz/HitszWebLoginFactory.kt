package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import java.net.URI

/**
 * 深圳教务与实验中心独立浏览器登录请求工厂，统一桌面宿主与各插件的 Web 登录参数、Cookie 过滤与回退通道逻辑。
 */
object HitszWebLoginFactory {

    val BLOCKED_WEB_PATHS: Set<String> = setOf(
        "login",
        "authserver",
        "/portal",
        "/authentication/require",
        "/trust",
        "caslogin",
        "/logout",
    )

    fun allowedWebCookies(mode: HitszEasEndpointMode): Set<String> = when (mode) {
        HitszEasEndpointMode.DIRECT -> setOf("SESSION", "JSESSIONID", "route")
        HitszEasEndpointMode.PROXY -> setOf("SESSION", "JSESSIONID", "route", "sdp_user_token", "twfid")
    }

    fun hasWebSession(mode: HitszEasEndpointMode, cookies: Map<String, String>): Boolean = when (mode) {
        HitszEasEndpointMode.DIRECT ->
            !cookies["SESSION"].isNullOrBlank() || !cookies["JSESSIONID"].isNullOrBlank()
        HitszEasEndpointMode.PROXY ->
            !cookies["SESSION"].isNullOrBlank()
    }

    @JvmOverloads
    fun buildWebLoginRequest(
        mode: HitszEasEndpointMode,
        title: String? = null,
        allowLoopbackForTesting: Boolean = false,
    ): DesktopWebLoginRequest = when (mode) {
        HitszEasEndpointMode.DIRECT -> DesktopWebLoginRequest(
            title = title ?: "深圳教务 · 一键登录",
            entryUrl = HitszEasPolicy.CAS_DIRECT_LOGIN_URL,
            targetHosts = setOf(HitszEasPolicy.DIRECT_HOST),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = BLOCKED_WEB_PATHS,
            cookieDomains = setOf(HitszEasPolicy.DIRECT_HOST),
            requiredCookieNames = emptySet(),
            allowedCookieNames = allowedWebCookies(HitszEasEndpointMode.DIRECT),
            requiredCookiePath = "/",
            requireSecureCookies = false,
            allowLoopbackForTesting = allowLoopbackForTesting,
            requiredCookieAnyOf = listOf(
                setOf("SESSION"),
                setOf("JSESSIONID", "route"),
                setOf("JSESSIONID"),
            ),
            allowHttpTargetLanding = true,
        )

        HitszEasEndpointMode.PROXY -> DesktopWebLoginRequest(
            title = title ?: "深圳教务（校外代理）· 一键登录",
            entryUrl = HitszEasPolicy.PROXY_LOGIN_URL,
            targetHosts = setOf(HitszEasPolicy.PROXY_HOST),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = BLOCKED_WEB_PATHS,
            cookieDomains = setOf(HitszEasPolicy.PROXY_HOST, "hitsz.edu.cn"),
            requiredCookieNames = setOf("SESSION"),
            allowedCookieNames = allowedWebCookies(HitszEasEndpointMode.PROXY),
            requiredCookiePath = null,
            requireSecureCookies = false,
            allowLoopbackForTesting = allowLoopbackForTesting,
        )
    }

    @JvmOverloads
    fun buildLabWebLoginRequest(
        title: String = "实验中心 (LIMS) · 一键登录",
        allowLoopbackForTesting: Boolean = false,
    ): DesktopWebLoginRequest = DesktopWebLoginRequest(
        title = title,
        entryUrl = HitszEasPolicy.LAB_LOGIN_URL,
        targetHosts = setOf(HitszEasPolicy.LAB_HOST),
        targetPathPrefixes = emptySet(),
        blockedPathSubstrings = BLOCKED_WEB_PATHS,
        cookieDomains = setOf(HitszEasPolicy.LAB_HOST),
        requiredCookieNames = emptySet(),
        allowedCookieNames = emptySet(),
        requireSecureCookies = false,
        allowLoopbackForTesting = allowLoopbackForTesting,
    )

    fun resolveWebPopupBaseUrl(mode: HitszEasEndpointMode, finalUrl: String): String {
        val uri = runCatching { URI(finalUrl.trim()) }.getOrNull()
        if (uri != null && uri.host == "127.0.0.1") {
            val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: "http"
            return if (uri.port > 0) "$scheme://127.0.0.1:${uri.port}" else "$scheme://127.0.0.1"
        }
        return mode.baseUrl
    }

    fun buildCookieBaseUrlCandidates(
        cookies: Map<String, String>,
        mode: HitszEasEndpointMode,
    ): List<String> {
        val primary = HitszEasPolicy.resolveBaseUrl(cookies, mode)
        val fallback = when (primary) {
            HitszEasPolicy.DIRECT_BASE_URL -> HitszEasPolicy.PROXY_BASE_URL
            HitszEasPolicy.PROXY_BASE_URL -> HitszEasPolicy.DIRECT_BASE_URL
            else -> null
        }
        return listOfNotNull(primary, fallback)
    }
}
