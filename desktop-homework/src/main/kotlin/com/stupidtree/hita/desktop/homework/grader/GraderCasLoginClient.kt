package com.stupidtree.hita.desktop.homework.grader

import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Grader（`grader.hitsz.edu.cn`）学校统一身份认证（`ids.hit.edu.cn` CAS）直连登录客户端。
 *
 * 协议契约：
 * - 从 `<graderOrigin>/api/login/sso?next=/` 发起，手动跟踪 3xx 重定向与分域 Cookie Jar（严禁跨域泄露 Cookie）；
 * - 抵达 `ids.hit.edu.cn/authserver/login` 后解析 `pwdEncryptSalt`、`execution`、`lt` 等表单隐藏字段，
 *   按官网 `encrypt.js` 规则（64 位随机前缀 + AES/CBC/PKCS5Padding + 16 位随机 IV）加密密码并 POST 提交；
 * - 跟随回调重定向至 `/api/auth/callback`，提取并严格通过 [GraderSessionPolicy.sessionCookie] 净化 `sessionid`；
 * - 全程使用 `Redirect.NEVER` 与主机名白名单校验，绝不落盘或打印密码、盐值、`sso_state` 或 `sessionid`。
 */
class GraderCasLoginClient(
    private val graderOrigin: String = GraderSessionPolicy.DEFAULT_ORIGIN,
    private val casOrigin: String = DEFAULT_CAS_ORIGIN,
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
) {
    private val graderUri: URI = URI(graderOrigin.trimEnd('/'))
    private val casUri: URI = URI(casOrigin.trimEnd('/'))
    private val graderHost: String = graderUri.host.lowercase()
    private val casHost: String = casUri.host.lowercase()
    private val allowedHosts: Set<String> = setOf(graderHost, casHost)

    fun loginWithCas(username: String, password: String): String {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            throw HomeworkException(HomeworkErrorCode.VALIDATION_ERROR, "请输入学号/工号和统一身份认证密码")
        }

        val cookiesByHost = LinkedHashMap<String, LinkedHashMap<String, String>>()
        val startUri = validateAllowedUri(URI("${graderOrigin.trimEnd('/')}$PATH_SSO_ENTRY"))
        val casLanding = followGetRedirects(
            initialUri = startUri,
            cookiesByHost = cookiesByHost,
            maxHops = 10,
        )

        val immediateSid = extractGraderSessionCookie(cookiesByHost)
        if (immediateSid != null) {
            return immediateSid
        }

        if (casLanding.uri.host.lowercase() != casHost) {
            throw HomeworkException(
                HomeworkErrorCode.INVALID_RESPONSE,
                "Grader SSO 未跳转至学校统一身份认证页面（${casLanding.uri.host}）",
            )
        }

        val formFields = parseCasForm(casLanding.body)
        if (formFields.captchaRequired) {
            throw HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "统一身份认证需要图形验证码，请点击「一键弹窗登录」完成认证",
            )
        }

        val encryptedPassword = encryptCasPassword(password, formFields.pwdEncryptSalt)
        val formBody = buildFormUrlEncoded(
            listOf(
                "username" to cleanUser,
                "password" to encryptedPassword,
                "captcha" to "",
                "_eventId" to formFields.eventId,
                "cllt" to formFields.cllt,
                "dllt" to formFields.dllt,
                "lt" to formFields.lt,
                "execution" to formFields.execution,
            ),
        )

        val postResult = sendRequest(
            uri = casLanding.uri,
            method = "POST",
            cookiesByHost = cookiesByHost,
            body = formBody,
            extraHeaders = mapOf(
                "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "Origin" to "${casLanding.uri.scheme}://${casLanding.uri.authority}",
                "Referer" to casLanding.uri.toString(),
            ),
        )

        val finalPage = if (postResult.statusCode in 300..399) {
            val loc = postResult.location
                ?: throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "统一身份认证重定向缺少 Location")
            val nextUri = validateAllowedUri(postResult.uri.resolve(loc))
            followGetRedirects(
                initialUri = nextUri,
                cookiesByHost = cookiesByHost,
                maxHops = 12,
                stopWhenGraderSessionReady = true,
            )
        } else {
            postResult
        }

        extractGraderSessionCookie(cookiesByHost)?.let { return it }

        if (finalPage.uri.host.lowercase() == casHost) {
            val errorTip = parseCasErrorTip(finalPage.body)
            val needsCaptcha = isCaptchaVisible(finalPage.body) ||
                errorTip.contains("验证码") ||
                errorTip.contains("captcha", ignoreCase = true)
            if (needsCaptcha) {
                throw HomeworkException(
                    HomeworkErrorCode.AUTH_EXPIRED,
                    "统一身份认证触发验证码，请改用「一键弹窗登录」完成认证",
                )
            }
            val msg = if (errorTip.isNotBlank()) {
                "统一身份认证失败：$errorTip"
            } else {
                "统一身份认证失败，请检查学号或密码"
            }
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, msg)
        }

        throw HomeworkException(
            HomeworkErrorCode.AUTH_EXPIRED,
            "未获取到 Grader 会话（sessionid），请改用「一键弹窗登录」完成认证",
        )
    }

    private data class HttpPage(
        val uri: URI,
        val statusCode: Int,
        val location: String?,
        val body: String,
    )

    private data class CasFormFields(
        val pwdEncryptSalt: String,
        val execution: String,
        val lt: String,
        val eventId: String,
        val cllt: String,
        val dllt: String,
        val captchaRequired: Boolean,
    )

    private fun followGetRedirects(
        initialUri: URI,
        cookiesByHost: MutableMap<String, LinkedHashMap<String, String>>,
        maxHops: Int,
        stopWhenGraderSessionReady: Boolean = false,
    ): HttpPage {
        var currentUri = validateAllowedUri(initialUri)
        for (hop in 0 until maxHops) {
            val page = sendRequest(uri = currentUri, method = "GET", cookiesByHost = cookiesByHost)
            if (stopWhenGraderSessionReady && extractGraderSessionCookie(cookiesByHost) != null) {
                return page
            }
            if (page.statusCode in 300..399) {
                val loc = page.location
                    ?: throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "SSO 重定向缺少 Location 头")
                currentUri = validateAllowedUri(page.uri.resolve(loc))
                continue
            }
            return page
        }
        throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "Grader 统一身份认证重定向次数过多")
    }

    private fun sendRequest(
        uri: URI,
        method: String,
        cookiesByHost: MutableMap<String, LinkedHashMap<String, String>>,
        body: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpPage {
        val validUri = validateAllowedUri(uri)
        val host = validUri.host.lowercase()
        val builder = HttpRequest.newBuilder(validUri)
            .timeout(requestTimeout)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")

        val hostCookies = cookiesByHost[host]
        if (!hostCookies.isNullOrEmpty()) {
            builder.header("Cookie", hostCookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

        if (method == "POST") {
            builder.POST(HttpRequest.BodyPublishers.ofString(body.orEmpty(), StandardCharsets.UTF_8))
        } else {
            builder.GET()
        }

        val response = try {
            httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: IOException) {
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "连接学校统一身份认证失败：${e.message}", cause = e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "连接学校统一身份认证被中断", cause = e)
        }

        val setCookies = response.headers().allValues("Set-Cookie")
        if (setCookies.isNotEmpty()) {
            val jar = cookiesByHost.getOrPut(host) { LinkedHashMap() }
            for (rawHeader in setCookies) {
                val pair = rawHeader.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val name = pair.substring(0, eq).trim()
                    val value = pair.substring(eq + 1).trim()
                    if (name.isNotEmpty()) {
                        if (value.isEmpty() || value == "\"\"") {
                            jar.remove(name)
                        } else {
                            jar[name] = value
                        }
                    }
                }
            }
        }

        val status = response.statusCode()
        if (status >= 400) {
            throw HomeworkException(
                HomeworkErrorCode.NETWORK_ERROR,
                "Grader 统一身份认证接口返回 HTTP $status",
                httpStatus = status,
            )
        }
        val location = response.headers().firstValue("Location").orElse(null)
        return HttpPage(uri = validUri, statusCode = status, location = location, body = response.body())
    }

    private fun extractGraderSessionCookie(cookiesByHost: Map<String, LinkedHashMap<String, String>>): String? {
        val rawSid = cookiesByHost[graderHost]?.get("sessionid") ?: return null
        return GraderSessionPolicy.sessionCookie("sessionid=$rawSid")
    }

    private fun validateAllowedUri(uri: URI): URI {
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
            ?: throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "重定向目标缺少主机名")
        if (host !in allowedHosts) {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "拒绝跳转到未授权域：$host")
        }
        val isLoopback = host == "127.0.0.1" || host == "localhost"
        val schemeAllowed = if (isLoopback) scheme == "http" || scheme == "https" else scheme == "https"
        if (!schemeAllowed) {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "不支持的认证协议：$scheme")
        }
        return uri
    }

    private fun parseCasForm(html: String): CasFormFields {
        val formMatch = FORM_REGEX.find(html)?.value ?: html
        val execution = extractInputValue(formMatch, byName = "execution")
            ?: throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "未在统一身份认证页解析到 execution 参数")
        val salt = extractInputValue(formMatch, byId = "pwdEncryptSalt")
            ?: extractInputValue(html, byId = "pwdEncryptSalt")
            .orEmpty()
        val lt = extractInputValue(formMatch, byName = "lt").orEmpty()
        val eventId = extractInputValue(formMatch, byName = "_eventId")?.takeIf { it.isNotBlank() } ?: "submit"
        val cllt = extractInputValue(formMatch, byName = "cllt")?.takeIf { it.isNotBlank() } ?: "userNameLogin"
        val dllt = extractInputValue(formMatch, byName = "dllt")?.takeIf { it.isNotBlank() } ?: "generalLogin"
        return CasFormFields(
            pwdEncryptSalt = salt,
            execution = execution,
            lt = lt,
            eventId = eventId,
            cllt = cllt,
            dllt = dllt,
            captchaRequired = isCaptchaVisible(formMatch),
        )
    }

    private fun extractInputValue(html: String, byName: String? = null, byId: String? = null): String? {
        for (match in INPUT_TAG_REGEX.findAll(html)) {
            val tag = match.value
            val matched = when {
                byName != null -> attrValue(tag, "name") == byName
                byId != null -> attrValue(tag, "id") == byId
                else -> false
            }
            if (matched) {
                return attrValue(tag, "value") ?: ""
            }
        }
        return null
    }

    private fun attrValue(tag: String, attr: String): String? {
        val regex = Regex("""\b${Regex.escape(attr)}\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
        val match = regex.find(tag) ?: return null
        return match.groups[1]?.value ?: match.groups[2]?.value
    }

    private fun isCaptchaVisible(html: String): Boolean {
        val captchaDivTag = CAPTCHA_DIV_REGEX.find(html)?.value ?: return false
        val classes = attrValue(captchaDivTag, "class").orEmpty()
        return !classes.split(Regex("""\s+""")).contains("hide")
    }

    private fun parseCasErrorTip(html: String): String {
        val raw = ERROR_TIP_REGEX.find(html)?.groups?.get(1)?.value ?: return ""
        return raw.replace(Regex("<[^>]+>"), " ").replace(Regex("""\s+"""), " ").trim()
    }

    private fun buildFormUrlEncoded(params: List<Pair<String, String>>): String =
        params.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, StandardCharsets.UTF_8)}=${URLEncoder.encode(v, StandardCharsets.UTF_8)}"
        }

    companion object {
        const val DEFAULT_CAS_ORIGIN = "https://ids.hit.edu.cn"
        private const val PATH_SSO_ENTRY = "/api/login/sso?next=/"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        private const val AES_CHARS = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"

        private val FORM_REGEX = Regex("""<form[^>]*\bid=["']pwdFromId["'][\s\S]*?</form>""", RegexOption.IGNORE_CASE)
        private val INPUT_TAG_REGEX = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
        private val CAPTCHA_DIV_REGEX = Regex("""<div\b[^>]*\bid=["']captchaDiv["'][^>]*>""", RegexOption.IGNORE_CASE)
        private val ERROR_TIP_REGEX = Regex(
            """<span\b[^>]*\bid=["']showErrorTip["'][^>]*>([\s\S]*?)</span>""",
            RegexOption.IGNORE_CASE,
        )

        internal fun encryptCasPassword(
            password: String,
            pwdEncryptSalt: String,
            random: SecureRandom = SecureRandom(),
        ): String {
            val cleanSalt = pwdEncryptSalt.trim()
            if (cleanSalt.isEmpty()) return password
            val plain = randomCasString(64, random) + password
            val ivBytes = randomCasString(16, random).toByteArray(StandardCharsets.UTF_8)
            val keySpec = SecretKeySpec(cleanSalt.toByteArray(StandardCharsets.UTF_8), "AES")
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(ivBytes))
            val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
            return Base64.getEncoder().encodeToString(encrypted)
        }

        private fun randomCasString(length: Int, random: SecureRandom): String = buildString(length) {
            repeat(length) {
                append(AES_CHARS[random.nextInt(AES_CHARS.length)])
            }
        }
    }
}
