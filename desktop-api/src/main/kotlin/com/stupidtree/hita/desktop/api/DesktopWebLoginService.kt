package com.stupidtree.hita.desktop.api

import com.stupidtree.hita.api.ServiceKey
import java.io.Closeable

/**
 * 宿主独立浏览器登录弹窗请求。
 *
 * 契约：
 * - 宿主以临时隔离的用户目录拉起系统内建 Chromium/Edge 应用窗，绝不读取用户日常浏览器配置或历史记录；
 * - 当独立窗口导航落定到 [targetHosts]（及可选 [targetPathPrefixes]，且排除 [blockedPathSubstrings]）后，
 *   宿主只提取 [cookieDomains] 下命中 [allowedCookieNames]（空集合表示允许目标域下全部有效 Cookie）的会话条目；
 * - 所有 [requiredCookieNames] 均存在且格式合法时返回 [DesktopWebLoginResult.Completed]，随后关闭弹窗并清理临时目录。
 */
data class DesktopWebLoginRequest(
    val title: String,
    val entryUrl: String,
    val targetHosts: Set<String>,
    val targetPathPrefixes: Set<String> = emptySet(),
    val blockedPathSubstrings: Set<String> = emptySet(),
    val cookieDomains: Set<String> = targetHosts,
    val requiredCookieNames: Set<String>,
    val allowedCookieNames: Set<String> = requiredCookieNames,
    val requiredCookiePath: String? = null,
    val requireSecureCookies: Boolean = false,
    val timeoutSeconds: Int = 420,
    val windowWidth: Int = 960,
    val windowHeight: Int = 720,
    val allowLoopbackForTesting: Boolean = false,
    val requiredCookieAnyOf: List<Set<String>> = emptyList(),
    val allowHttpTargetLanding: Boolean = false,
    val preferSilentCasReuse: Boolean = true,
    val captureLocalStorageKeys: Set<String> = emptySet(),
    val captureQueryParams: Set<String> = emptySet(),
)

/** 宿主独立浏览器登录弹窗结果。 */
sealed interface DesktopWebLoginResult {
    class Completed(
        val cookies: Map<String, String>,
        val finalUrl: String,
        val localStorage: Map<String, String> = emptyMap(),
        val queryParams: Map<String, String> = emptyMap(),
    ) : DesktopWebLoginResult {
        override fun toString(): String =
            "Completed(cookieKeys=${cookies.keys.sorted()}, localStorageKeys=${localStorage.keys.sorted()}, queryParamKeys=${queryParams.keys.sorted()}, finalUrlHost=${safeHost(finalUrl)})"
    }

    data object Cancelled : DesktopWebLoginResult

    data class Unavailable(val reason: String) : DesktopWebLoginResult

    data class Failed(val reason: String) : DesktopWebLoginResult
}

private fun safeHost(url: String): String =
    runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")

/**
 * 宿主全局提供的一键浏览器登录弹窗与 Cookie 自动抓取服务（通过 [KEY] 获取）。
 *
 * 供教务、成绩、作业、校园服务等桌面插件复用，替代繁琐的手动打开 F12 复制粘贴 Cookie。
 */
interface DesktopWebLoginService : Closeable {
    val available: Boolean

    val browserName: String? get() = null

    val hasSharedProfile: Boolean get() = false

    fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult

    fun cancelActive() {}

    fun clearSharedProfile() {}

    override fun close() = cancelActive()

    companion object {
        val KEY: ServiceKey<DesktopWebLoginService> =
            ServiceKey("hita.desktop.web.login")
    }
}
