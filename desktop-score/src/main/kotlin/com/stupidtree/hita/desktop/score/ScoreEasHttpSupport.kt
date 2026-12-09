package com.stupidtree.hita.desktop.score

import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.PluginHttpSupport
import com.stupidtree.hita.desktop.kit.optInt
import java.net.URI
import java.net.http.HttpRequest

internal const val SCORE_FORM_CONTENT_TYPE = "application/x-www-form-urlencoded; charset=UTF-8"
internal const val SCORE_JSON_CONTENT_TYPE = "application/json; charset=UTF-8"
private val SCORE_REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
private const val SCORE_DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
private const val SCORE_MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/144.0.0.0 Safari/537.36"

internal data class ScoreRawResponse(
    val statusCode: Int,
    val location: String?,
    val body: String,
    val rotatedCookies: Map<String, String>,
)

internal fun ScoreEasClient.postForm(
    session: ScoreSession,
    path: String,
    form: Map<String, String>,
    refererPath: String = "/authentication/main",
    roleCode: String = "01",
): ScoreRawResponse = sendPost(
    session = session,
    path = path,
    body = PluginHttpSupport.encodeForm(form),
    contentType = SCORE_FORM_CONTENT_TYPE,
    refererPath = refererPath,
    roleCode = roleCode,
)

internal fun ScoreEasClient.postJson(
    session: ScoreSession,
    path: String,
    jsonBody: String,
    refererPath: String = "/authentication/main",
    roleCode: String = "01",
): ScoreRawResponse = sendPost(
    session = session,
    path = path,
    body = jsonBody,
    contentType = SCORE_JSON_CONTENT_TYPE,
    refererPath = refererPath,
    roleCode = roleCode,
)

private fun ScoreEasClient.sendPost(
    session: ScoreSession,
    path: String,
    body: String,
    contentType: String,
    refererPath: String,
    roleCode: String,
): ScoreRawResponse {
    val baseUrl = session.baseUrl.trimEnd('/')
    if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
        throw ScoreException.Protocol("不允许访问非深圳教务白名单地址")
    }
    val token = session.accessToken?.trim()?.takeIf { it.isNotEmpty() }
    val builder = HttpRequest.newBuilder()
        .uri(URI.create("$baseUrl$path"))
        .timeout(requestTimeout)
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .header("Content-Type", contentType)
    if (token != null) {
        builder.header("Accept", "*/*")
            .header("Authorization", "bearer $token")
            .header("rolecode", roleCode)
            .header("_lang", "cn")
            .header("User-Agent", SCORE_MOBILE_USER_AGENT)
        val cookieStr = formatCookieHeader(session.cookies)
        if (cookieStr.isNotEmpty()) builder.header("Cookie", cookieStr)
    } else {
        val cookieHeader = HitszCookieSanitizer.toHeaderValue(session.cookies, requireSessionKeys = true)
        builder.header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("RoleCode", roleCode)
            .header("Origin", baseUrl)
            .header("Referer", "$baseUrl$refererPath")
            .header("Cookie", cookieHeader)
            .header("User-Agent", SCORE_DESKTOP_USER_AGENT)
    }
    return executeRawPost(builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build())
}

internal fun ScoreEasClient.sendRawMobilePost(
    url: String,
    body: String,
    headers: Map<String, String>,
    cookies: Map<String, String>,
): ScoreRawResponse {
    val builder = HttpRequest.newBuilder()
        .uri(URI.create(url))
        .timeout(requestTimeout)
        .header("Accept", "*/*")
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .header("Content-Type", SCORE_FORM_CONTENT_TYPE)
        .header("User-Agent", SCORE_MOBILE_USER_AGENT)
    for ((k, v) in headers) builder.header(k, v)
    val cookieStr = formatCookieHeader(cookies)
    if (cookieStr.isNotEmpty()) builder.header("Cookie", cookieStr)
    return executeRawPost(builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build())
}

private fun ScoreEasClient.executeRawPost(request: HttpRequest): ScoreRawResponse {
    val result = try {
        PluginHttpSupport.execute(
            client = httpClient,
            request = request,
            rejectRedirectsWithCredentials = false,
        )
    } catch (e: PluginHttpSupport.PluginHttpException.Network) {
        if (e.cause is InterruptedException) {
            throw ScoreException.Network("成绩请求已取消", e)
        }
        throw ScoreException.Network("无法连接深圳教务，请检查校园网或代理设置：${e.message}", e)
    } catch (e: PluginHttpSupport.PluginHttpException) {
        throw ScoreException.Network("请求教务成绩接口失败：${e.message ?: e.javaClass.simpleName}", e)
    }
    return ScoreRawResponse(
        statusCode = result.statusCode,
        location = result.location,
        body = result.body,
        rotatedCookies = HitszCookieSanitizer.parseSetCookieHeaders(result.setCookieHeaders()),
    )
}

internal fun ScoreEasClient.ensureAuthenticatedResponse(resp: ScoreRawResponse) {
    if (resp.statusCode == 401 || resp.statusCode == 403) {
        throw ScoreException.SessionExpired("教务会话已过期（HTTP ${resp.statusCode}），请重新在浏览器登录并同步 Cookie")
    }
    if (resp.statusCode in SCORE_REDIRECT_CODES) {
        val hint = if (HitszEasPolicy.isLoginRedirectLocation(resp.location)) {
            "服务器已重定向至统一身份认证"
        } else {
            "服务器返回重定向（HTTP ${resp.statusCode}）"
        }
        throw ScoreException.SessionExpired("教务会话已过期（$hint），请重新登录")
    }
    if (resp.statusCode !in 200..299) {
        throw ScoreException.Protocol("深圳教务成绩接口返回异常状态（HTTP ${resp.statusCode}）")
    }
    if (HitszEasPolicy.looksLikeLoginHtml(resp.body)) {
        throw ScoreException.SessionExpired("教务会话已失效（返回登录页 HTML），请重新在浏览器登录并同步 Cookie")
    }
    val trimmed = resp.body.trim()
    if (trimmed.startsWith("{")) {
        val obj = JsonCompat.parseObject(trimmed)
        val code = obj?.optInt("code", -1) ?: -1
        if (code == 401 || code == 403) {
            throw ScoreException.SessionExpired("教务会话已过期（code=$code），请重新登录")
        }
    }
}

private fun formatCookieHeader(cookies: Map<String, String>): String =
    cookies.entries
        .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
        .joinToString("; ") { (k, v) -> "${k.trim()}=${v.trim()}" }
