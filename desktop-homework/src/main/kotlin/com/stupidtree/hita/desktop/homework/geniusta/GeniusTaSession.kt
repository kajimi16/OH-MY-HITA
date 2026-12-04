package com.stupidtree.hita.desktop.homework.geniusta

import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

fun isGeniusTaId(value: String): Boolean = value.length in 1..256 && value.all {
    it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_'
}

fun isValidGeniusTaCookieValue(value: String): Boolean = value.length in 1..4096 && value.all {
    // RFC 6265 cookie-octet: no controls, whitespace, semicolons, or quotes.
    it == '!' || it in '#'..'+' || it in '-'..':' || it in '<'..'[' || it in ']'..'~'
}

/**
 * GeniusTA 独立会话凭证（`gta_prod_session_<id>` + `X-GeniusTA-Session`）。
 */
data class GeniusTaSession(
    val id: String,
    val cookieValue: String,
    val expiresAt: Long,
) {
    init {
        require(isGeniusTaId(id)) { "Invalid GeniusTA session id" }
        require(isValidGeniusTaCookieValue(cookieValue)) { "Invalid GeniusTA cookie value" }
    }

    fun expired(nowMillis: Long = System.currentTimeMillis()): Boolean = expiresAt <= nowMillis

    fun cookieHeader(): String = "${cookieName(id)}=$cookieValue"

    companion object {
        const val COOKIE_PREFIX = "gta_prod_session_"

        fun cookieName(id: String): String = "$COOKIE_PREFIX$id"
    }
}

data class GeniusTaConnection(
    val accountId: String,
    val accountName: String,
    val session: GeniusTaSession,
)

/**
 * 严格的 GeniusTA Cookie 解析与属性校验策略（零第三方库依赖）。
 */
object GeniusTaCookiePolicy {
    const val DEFAULT_ORIGIN = "https://geniusta.hitsz.edu.cn:10086"
    private const val DEFAULT_MANUAL_COOKIE_TTL_MILLIS = 7L * 24 * 60 * 60 * 1000

    data class ParsedSetCookie(
        val name: String,
        val value: String,
        val secure: Boolean,
        val httpOnly: Boolean,
        val path: String?,
        val domain: String?,
        val expiresAtMillis: Long?,
    )

    /**
     * 校验登录响应中的 `Set-Cookie` 头：
     * - 必须且只能有一个 `gta_prod_session_<sessionId>`；
     * - 必须带 `HttpOnly`、`Path=/`；
     * - 当 [requireSecure] 为 true（HTTPS）时必须带 `Secure`；
     * - 若指定了 `Domain`，必须与 [expectedHost] 一致。
     */
    fun extractLoginSessionCookie(
        setCookieHeaders: List<String>,
        sessionId: String,
        expectedHost: String,
        requireSecure: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ): ParsedSetCookie {
        val targetName = GeniusTaSession.cookieName(sessionId)
        val parsedList = setCookieHeaders.mapNotNull { parseSetCookieLine(it, nowMillis) }
            .filter { it.name == targetName }
        val cookie = parsedList.singleOrNull()
            ?: throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 登录响应缺少唯一的会话 Cookie")

        if (!cookie.httpOnly) {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 会话 Cookie 缺少 HttpOnly 属性")
        }
        if (requireSecure && !cookie.secure) {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 会话 Cookie 缺少 Secure 属性")
        }
        if (cookie.path != "/") {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 会话 Cookie Path 不为 /")
        }
        val cookieDomain = cookie.domain?.trimStart('.')
        if (cookieDomain != null && !cookieDomain.equals(expectedHost, ignoreCase = true)) {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 会话 Cookie Domain 与源站不匹配")
        }
        if (!isValidGeniusTaCookieValue(cookie.value)) {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 会话 Cookie 值格式非法")
        }
        return cookie
    }

    /**
     * 从用户粘贴的浏览器 Cookie 头或单个 `gta_prod_session_<id>=<value>` 中严格提取唯一会话。
     */
    fun parseUserCookieHeader(
        header: String,
        nowMillis: Long = System.currentTimeMillis(),
        defaultTtlMillis: Long = DEFAULT_MANUAL_COOKIE_TTL_MILLIS,
    ): GeniusTaSession? {
        if (header.isEmpty() || header.any { it.code < 0x20 || it.code > 0x7e }) return null
        val matches = header.split(';')
            .map { it.trim() }
            .filter { it.startsWith(GeniusTaSession.COOKIE_PREFIX) && it.contains('=') }
        val single = matches.singleOrNull() ?: return null
        val name = single.substringBefore('=')
        val value = single.substringAfter('=', "")
        val sessionId = name.removePrefix(GeniusTaSession.COOKIE_PREFIX)
        if (!isGeniusTaId(sessionId) || !isValidGeniusTaCookieValue(value)) return null
        return GeniusTaSession(
            id = sessionId,
            cookieValue = value,
            expiresAt = nowMillis + defaultTtlMillis,
        )
    }

    internal fun parseSetCookieLine(header: String, nowMillis: Long): ParsedSetCookie? {
        if (header.isBlank() || header.any { it.code < 0x20 || it.code > 0x7e }) return null
        val parts = header.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val nameValue = parts.first()
        val eq = nameValue.indexOf('=')
        if (eq <= 0) return null
        val name = nameValue.substring(0, eq).trim()
        val value = nameValue.substring(eq + 1).trim()

        var secure = false
        var httpOnly = false
        var path: String? = null
        var domain: String? = null
        var maxAgeExpires: Long? = null
        var expiresHeader: Long? = null

        for (attr in parts.drop(1)) {
            val attrEq = attr.indexOf('=')
            val attrName = (if (attrEq >= 0) attr.substring(0, attrEq) else attr).trim().lowercase(Locale.ROOT)
            val attrVal = if (attrEq >= 0) attr.substring(attrEq + 1).trim() else ""
            when (attrName) {
                "secure" -> secure = true
                "httponly" -> httpOnly = true
                "path" -> path = attrVal
                "domain" -> domain = attrVal.lowercase(Locale.ROOT)
                "max-age" -> {
                    val seconds = attrVal.toLongOrNull()
                    if (seconds != null) {
                        maxAgeExpires = if (seconds <= 0L) Long.MIN_VALUE else nowMillis + seconds * 1000L
                    }
                }
                "expires" -> {
                    expiresHeader = runCatching {
                        ZonedDateTime.parse(attrVal, DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toInstant()
                            .toEpochMilli()
                    }.getOrNull()
                }
            }
        }
        return ParsedSetCookie(
            name = name,
            value = value,
            secure = secure,
            httpOnly = httpOnly,
            path = path,
            domain = domain,
            expiresAtMillis = maxAgeExpires ?: expiresHeader,
        )
    }
}
