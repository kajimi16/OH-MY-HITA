package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.PluginHttpSupport
import com.stupidtree.hita.desktop.kit.optInt
import com.stupidtree.hita.desktop.kit.optStringFirst
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpRequest
import java.time.Duration

internal const val EAS_FORM_CONTENT_TYPE = "application/x-www-form-urlencoded; charset=UTF-8"
internal const val EAS_JSON_CONTENT_TYPE = "application/json; charset=UTF-8"
private val EAS_REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
private const val EAS_DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
private const val EAS_MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/144.0.0.0 Safari/537.36"

internal fun EasAdvancedClient.postWebForm(
    session: EasWebSession,
    path: String,
    form: Map<String, String>,
    refererPath: String = "/authentication/main",
): EasAdvancedClient.RawResponse =
    sendWebPost(session, path, PluginHttpSupport.encodeForm(form), EAS_FORM_CONTENT_TYPE, refererPath)

internal fun EasAdvancedClient.postWebJson(
    session: EasWebSession,
    path: String,
    jsonBody: String,
    refererPath: String,
): EasAdvancedClient.RawResponse =
    sendWebPost(session, path, jsonBody, EAS_JSON_CONTENT_TYPE, refererPath)

private fun EasAdvancedClient.sendWebPost(
    session: EasWebSession,
    path: String,
    body: String,
    contentType: String,
    refererPath: String,
): EasAdvancedClient.RawResponse {
    val baseUrl = session.baseUrl.trimEnd('/')
    if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
        throw EasAdvancedException.Protocol("不允许访问非深圳教务白名单地址")
    }
    val cookieHeader = HitszCookieSanitizer.toHeaderValue(session.cookies, requireSessionKeys = true)
    val request = HttpRequest.newBuilder()
        .uri(URI.create("$baseUrl$path"))
        .timeout(requestTimeout)
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .header("Content-Type", contentType)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("RoleCode", "01")
        .header("Origin", baseUrl)
        .header("Referer", "$baseUrl$refererPath")
        .header("Cookie", cookieHeader)
        .header("User-Agent", EAS_DESKTOP_USER_AGENT)
        .POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8))
        .build()
    return executeRaw(request)
}

internal fun EasAdvancedClient.postMobileForm(
    session: EasMobileSession,
    path: String,
    form: Map<String, String>,
    roleCode: String,
): EasAdvancedClient.RawResponse =
    sendMobilePost(session, path, PluginHttpSupport.encodeForm(form), EAS_FORM_CONTENT_TYPE, roleCode)

internal fun EasAdvancedClient.postMobileJson(
    session: EasMobileSession,
    path: String,
    jsonBody: String,
    roleCode: String,
): EasAdvancedClient.RawResponse =
    sendMobilePost(session, path, jsonBody, EAS_JSON_CONTENT_TYPE, roleCode)

internal fun EasAdvancedClient.postMobileJsonWithRoleFallback(
    session: EasMobileSession,
    path: String,
    jsonBody: String,
    primaryRole: String = "01",
    fallbackRole: String = "06",
): Pair<EasAdvancedClient.RawResponse, EasMobileSession> {
    var resp = postMobileJson(session, path, jsonBody, roleCode = primaryRole)
    var updated = session.withRotatedCookies(resp.rotatedCookies)
    if (resp.statusCode == 401 || resp.statusCode == 403) {
        resp = postMobileJson(updated, path, jsonBody, roleCode = fallbackRole)
        updated = updated.withRotatedCookies(resp.rotatedCookies)
    }
    return resp to updated
}

private fun EasAdvancedClient.sendMobilePost(
    session: EasMobileSession,
    path: String,
    body: String,
    contentType: String,
    roleCode: String,
): EasAdvancedClient.RawResponse {
    val baseUrl = session.baseUrl.trimEnd('/')
    if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
        throw EasAdvancedException.Protocol("不允许访问非深圳教务白名单地址")
    }
    val builder = HttpRequest.newBuilder()
        .uri(URI.create("$baseUrl$path"))
        .timeout(requestTimeout)
        .header("Accept", "*/*")
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .header("Content-Type", contentType)
        .header("Authorization", "bearer ${session.accessToken.trim()}")
        .header("rolecode", roleCode)
        .header("_lang", "cn")
        .header("User-Agent", EAS_MOBILE_USER_AGENT)
    val cookieStr = formatEasCookieHeader(session.cookies)
    if (cookieStr.isNotEmpty()) builder.header("Cookie", cookieStr)
    return executeRaw(builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build())
}

internal fun EasAdvancedClient.sendRawMobilePost(
    url: String,
    body: String,
    contentType: String,
    headers: Map<String, String>,
    cookies: Map<String, String>,
): EasAdvancedClient.RawResponse {
    val builder = HttpRequest.newBuilder()
        .uri(URI.create(url))
        .timeout(requestTimeout)
        .header("Accept", "*/*")
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .header("Content-Type", contentType)
        .header("User-Agent", EAS_MOBILE_USER_AGENT)
    for ((k, v) in headers) builder.header(k, v)
    val cookieStr = formatEasCookieHeader(cookies)
    if (cookieStr.isNotEmpty()) builder.header("Cookie", cookieStr)
    return executeRaw(builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build())
}

internal fun EasAdvancedClient.sendGet(
    url: String,
    cookies: Map<String, String>,
    accept: String,
    referer: String?,
    extraHeaders: Map<String, String>,
    timeout: Duration,
): EasAdvancedClient.RawResponse {
    val cookieHeader = HitszCookieSanitizer.toHeaderValue(cookies, requireSessionKeys = false)
    val builder = HttpRequest.newBuilder()
        .uri(URI.create(url))
        .timeout(timeout)
        .header("Accept", accept)
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .header("Cookie", cookieHeader)
        .header("User-Agent", EAS_DESKTOP_USER_AGENT)
    if (!referer.isNullOrBlank()) builder.header("Referer", referer)
    for ((k, v) in extraHeaders) builder.header(k, v)
    return executeRaw(builder.GET().build())
}

private fun EasAdvancedClient.executeRaw(request: HttpRequest): EasAdvancedClient.RawResponse {
    val result = try {
        PluginHttpSupport.execute(
            client = httpClient,
            request = request,
            rejectRedirectsWithCredentials = false,
        )
    } catch (e: PluginHttpSupport.PluginHttpException.Network) {
        if (e.cause is InterruptedException) {
            throw EasAdvancedException.Network("请求已取消", e)
        }
        throw EasAdvancedException.Network("网络连接失败，请检查校园网或代理：${e.message}", e)
    } catch (e: PluginHttpSupport.PluginHttpException) {
        throw EasAdvancedException.Network("请求接口失败：${e.message ?: e.javaClass.simpleName}", e)
    }
    return EasAdvancedClient.RawResponse(
        statusCode = result.statusCode,
        location = result.location,
        body = result.body,
        rotatedCookies = HitszCookieSanitizer.parseSetCookieHeaders(result.setCookieHeaders()),
    )
}

internal fun EasAdvancedClient.ensureAuthenticatedResponse(resp: EasAdvancedClient.RawResponse, isWeb: Boolean) {
    if (resp.statusCode == 401 || resp.statusCode == 403) {
        throw EasAdvancedException.SessionExpired("会话已过期（HTTP ${resp.statusCode}），请重新登录")
    }
    if (resp.statusCode in EAS_REDIRECT_CODES) {
        val hint = if (HitszEasPolicy.isLoginRedirectLocation(resp.location)) {
            "服务器重定向至统一身份认证"
        } else {
            "服务器返回重定向（HTTP ${resp.statusCode}）"
        }
        throw EasAdvancedException.SessionExpired("会话已过期（$hint），请重新登录")
    }
    if (resp.statusCode !in 200..299) {
        throw EasAdvancedException.Protocol("教务接口返回异常状态（HTTP ${resp.statusCode}）")
    }
    if (HitszEasPolicy.looksLikeLoginHtml(resp.body)) {
        throw EasAdvancedException.SessionExpired("会话已失效（返回登录页 HTML），请重新登录")
    }
    val trimmed = resp.body.trim()
    if (trimmed.startsWith("{")) {
        val obj = JsonCompat.parseObject(trimmed)
        val code = obj?.optInt("code", -1) ?: -1
        if (code == 401 || code == 403) {
            throw EasAdvancedException.SessionExpired("会话已过期（code=$code），请重新登录")
        }
        if (!isWeb && code == 500 && obj?.optStringFirst("msg")?.contains("token", ignoreCase = true) == true) {
            throw EasAdvancedException.SessionExpired("移动教务 Token 无效或已过期")
        }
    }
}

internal fun formatEasCookieHeader(cookies: Map<String, String>): String =
    cookies.entries
        .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
        .joinToString("; ") { (k, v) -> "${k.trim()}=${v.trim()}" }

internal fun easUrlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)
