package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.optArray
import com.stupidtree.hita.desktop.kit.optBoolean
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optString
import java.net.URI
import java.net.URLDecoder

/** CDP 原始 Cookie 模型（仅在宿主内部瞬态过滤使用）。 */
internal data class CdpCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val expires: Double,
    val secure: Boolean,
    val httpOnly: Boolean,
)

/**
 * 独立浏览器登录弹窗的白名单校验、Cookie 过滤与 query/origin 策略。
 */
internal object DesktopWebLoginPolicy {

    private const val CAS_HOST = "ids.hit.edu.cn"

    fun validateRequest(request: DesktopWebLoginRequest): String? {
        val hasRequiredCookies = request.requiredCookieNames.any { it.isNotBlank() } ||
            request.requiredCookieAnyOf.any { group -> group.any { it.isNotBlank() } }
        val hasRequiredCapture = request.captureLocalStorageKeys.any { it.isNotBlank() } ||
            request.captureQueryParams.any { it.isNotBlank() }
        if (!hasRequiredCookies && !hasRequiredCapture) {
            return "登录请求未指定必需的 Cookie 键名"
        }
        if (request.targetHosts.isEmpty() || request.targetHosts.any { it.isBlank() }) {
            return "登录请求未指定目标域名"
        }
        val uri = parseUri(request.entryUrl) ?: return "登录入口地址格式无效"
        if (uri.rawUserInfo != null) return "登录入口不允许包含凭据片段"
        val scheme = uri.scheme?.lowercase() ?: return "登录入口缺少协议"
        val host = uri.host?.lowercase() ?: return "登录入口缺少主机名"
        return if (request.allowLoopbackForTesting && host == "127.0.0.1") {
            if (scheme !in setOf("http", "https")) "本地测试入口仅支持 http/https" else null
        } else {
            if (scheme != "https" || (uri.port != -1 && uri.port != 443)) {
                "仅支持默认 HTTPS 端口的校园登录入口"
            } else {
                null
            }
        }
    }

    fun isMatchingTargetUrl(url: String, request: DesktopWebLoginRequest): Boolean {
        val uri = parseUri(url) ?: return false
        if (uri.rawUserInfo != null) return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        val validScheme = if (request.allowLoopbackForTesting && host == "127.0.0.1") {
            scheme == "http" || scheme == "https"
        } else if (request.allowHttpTargetLanding) {
            (scheme == "https" && (uri.port == -1 || uri.port == 443)) ||
                (scheme == "http" && (uri.port == -1 || uri.port == 80))
        } else {
            scheme == "https" && (uri.port == -1 || uri.port == 443)
        }
        if (!validScheme) return false
        val allowedHosts = request.targetHosts.mapTo(HashSet()) { it.trim().lowercase() }
        if (host !in allowedHosts) return false

        val path = uri.path?.takeIf { it.isNotEmpty() } ?: "/"
        val lowerPath = path.lowercase()
        for (blocked in request.blockedPathSubstrings) {
            val token = blocked.trim().lowercase()
            if (token.isNotEmpty() && token in lowerPath) return false
        }
        if (request.targetPathPrefixes.isEmpty()) return true
        return request.targetPathPrefixes.any { rawPrefix ->
            val prefix = rawPrefix.trim()
            if (prefix == "/") {
                true
            } else {
                val clean = prefix.trimEnd('/')
                lowerPath == clean.lowercase() || lowerPath.startsWith("${clean.lowercase()}/")
            }
        }
    }

    fun isCasHost(host: String?): Boolean {
        val normalized = host?.trim()?.lowercase().orEmpty()
        return normalized == CAS_HOST || normalized.endsWith(".$CAS_HOST")
    }

    fun isCasLoginUrl(url: String): Boolean {
        val uri = parseUri(url) ?: return false
        if (!isCasHost(uri.host)) return false
        val path = uri.path?.trim()?.lowercase().orEmpty()
        return "/authserver/login" in path
    }

    fun isLocalStorageCaptureAllowed(url: String, request: DesktopWebLoginRequest): Boolean {
        if (!isMatchingTargetUrl(url, request)) return false
        val host = parseUri(url)?.host ?: return false
        return !isCasHost(host)
    }

    fun extractQueryParams(url: String, requestedKeys: Set<String>): Map<String, String>? {
        val cleanKeys = requestedKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (cleanKeys.isEmpty()) return emptyMap()
        val uri = parseUri(url) ?: return null
        val collected = LinkedHashMap<String, String>()
        uri.rawQuery?.takeIf { it.isNotBlank() }?.let { parseQuerySegment(it, cleanKeys, collected) }
        uri.rawFragment?.let { fragment ->
            val qIdx = fragment.indexOf('?')
            if (qIdx >= 0 && qIdx + 1 < fragment.length) {
                parseQuerySegment(fragment.substring(qIdx + 1), cleanKeys, collected)
            }
        }
        return if (cleanKeys.all { !collected[it].isNullOrEmpty() }) collected else null
    }

    private fun parseQuerySegment(
        segment: String,
        allowedKeys: Set<String>,
        out: MutableMap<String, String>,
    ) {
        for (pair in segment.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = decodeQueryComponent(pair.substring(0, eq)).trim()
            if (key !in allowedKeys) continue
            val value = decodeQueryComponent(pair.substring(eq + 1))
            if (value.isNotEmpty()) {
                out[key] = value
            }
        }
    }

    private fun decodeQueryComponent(raw: String): String =
        runCatching { URLDecoder.decode(raw, Charsets.UTF_8) }.getOrDefault(raw)

    fun extractValidCookies(
        cookies: List<CdpCookie>,
        request: DesktopWebLoginRequest,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Map<String, String>? {
        val allowedDomains = (request.cookieDomains.ifEmpty { request.targetHosts })
            .mapTo(HashSet()) { it.trim().lowercase().trimStart('.') }
        val allowedNames = request.allowedCookieNames
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val requiredPath = request.requiredCookiePath?.takeIf { it.isNotEmpty() }

        val collected = LinkedHashMap<String, String>()
        for (cookie in cookies) {
            val name = cookie.name.trim()
            val value = cookie.value
            val domain = cookie.domain.trim().lowercase().trimStart('.')
            if (domain !in allowedDomains) continue
            if (requiredPath != null && cookie.path != requiredPath) continue
            if (request.requireSecureCookies && !request.allowLoopbackForTesting && !cookie.secure) continue
            if (cookie.expires > 0.0 && cookie.expires <= nowEpochSeconds.toDouble()) continue
            if (allowedNames.isNotEmpty() && name !in allowedNames) continue
            if (!isSafeCookieName(name) || !isSafeCookieValue(value)) continue

            val existing = collected[name]
            if (existing != null && existing != value) {
                // 同名 Cookie 存在冲突值时不盲目择一，等待或判定无效。
                return null
            }
            collected[name] = value
        }

        val anyOfGroups = request.requiredCookieAnyOf
            .map { group -> group.map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
            .filter { it.isNotEmpty() }
        if (anyOfGroups.isNotEmpty()) {
            val matchedGroup = anyOfGroups.any { group -> group.all { !collected[it].isNullOrEmpty() } }
            if (!matchedGroup) return null
        } else {
            val required = request.requiredCookieNames.map { it.trim() }.filter { it.isNotEmpty() }
            if (required.isNotEmpty()) {
                if (required.any { collected[it].isNullOrEmpty() }) return null
            } else {
                val hasCaptureRequirement = request.captureLocalStorageKeys.any { it.isNotBlank() } ||
                    request.captureQueryParams.any { it.isNotBlank() }
                if (!hasCaptureRequirement) return null
            }
        }
        return collected
    }

    fun parseCdpCookies(responseBody: String): List<CdpCookie>? {
        val root = JsonCompat.parseObject(responseBody) ?: return null
        val result = root.optObject("result") ?: return null
        val cookies = result.optArray("cookies") ?: return emptyList()
        return cookies.mapNotNull { item ->
            if (!item.isJsonObject) return@mapNotNull null
            val obj = item.asJsonObject
            val name = obj.optString("name") ?: return@mapNotNull null
            val value = obj.get("value")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
            val expires = obj.get("expires")?.takeIf { it.isJsonPrimitive }
                ?.let { runCatching { it.asDouble }.getOrNull() } ?: -1.0
            CdpCookie(
                name = name,
                value = value,
                domain = obj.optString("domain").orEmpty(),
                path = obj.optString("path") ?: "/",
                expires = expires,
                secure = obj.optBoolean("secure"),
                httpOnly = obj.optBoolean("httpOnly"),
            )
        }
    }

    fun safeHost(url: String): String =
        parseUri(url)?.host.orEmpty()

    fun safeHostAndPath(url: String): String? {
        val uri = parseUri(url) ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val path = uri.path?.takeIf { it.isNotEmpty() } ?: "/"
        return "$scheme://$host$path"
    }

    private fun isSafeCookieName(name: String): Boolean =
        name.isNotEmpty() && name.length <= 256 &&
            name.all { ch -> ch.code in 0x21..0x7e && ch != '=' && ch != ';' }

    private fun isSafeCookieValue(value: String): Boolean =
        value.isNotEmpty() && value.length <= 4096 &&
            value.none { ch -> ch.code < 0x21 || ch.code > 0x7e || ch == ';' }

    private fun parseUri(url: String): URI? =
        runCatching { URI(url.trim()) }.getOrNull()
}
