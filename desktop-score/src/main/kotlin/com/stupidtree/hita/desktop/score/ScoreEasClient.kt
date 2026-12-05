package com.stupidtree.hita.desktop.score

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.math.BigInteger
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.time.Duration
import java.util.Base64
import javax.crypto.Cipher

/** 教务 HTTP 响应与可能轮换后的会话快照。 */
data class ScoreCallResult<T>(
    val value: T,
    val session: ScoreSession,
)

/** 脱敏 JSON 夹具导入解析结果。 */
data class ImportedScoreBundle(
    val sourceLabel: String,
    val terms: List<ScoreTerm>,
    val scoresByTerm: Map<String, List<CourseScore>>,
    val officialSummary: OfficialScoreSummary?,
)

/**
 * 深圳教务（HITSZ EAS）成绩与 GPA 纯 JVM HTTP 客户端。
 *
 * - 仅依赖 JDK 17 标准库 `java.net.http.HttpClient` 与宿主提供的 Gson；
 * - 默认禁用自动重定向（`Redirect.NEVER`），精确捕获 302 跳转统一身份认证的会话过期；
 * - 严格按 [ScorePolicy] 校验域名白名单与 Cookie 合法性，绝不记录 Cookie 值。
 */
class ScoreEasClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val extraAllowedHosts: Set<String> = emptySet(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {

    /** 通过移动教务 `mjw.hitsz.edu.cn/incoSpringBoot` 学号+密码登录并换取 Bearer Token。 */
    fun loginWithCredentials(
        username: String,
        password: String,
        mobileBaseUrl: String = ScorePolicy.MOBILE_BASE_URL,
    ): ScoreCallResult<ScoreStudentProfile> {
        val cleanUser = username.trim()
        require(cleanUser.isNotEmpty() && password.isNotEmpty()) { "请输入学号和密码" }
        val baseUrl = mobileBaseUrl.trimEnd('/')
        if (!ScorePolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw ScoreException.Protocol("不允许访问非深圳教务白名单地址")
        }

        val sessionCookies = LinkedHashMap<String, String>()
        val rsaResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RSA_INIT",
            body = "",
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
            headers = mapOf(
                "Authorization" to MOBILE_BASIC_AUTH,
                "rolecode" to "01",
                "_lang" to "cn",
            ),
            cookies = sessionCookies,
        )
        sessionCookies.putAll(rsaResp.rotatedCookies)

        val raskeyResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RASKEY",
            body = "",
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
            headers = mapOf(
                "Authorization" to MOBILE_BASIC_AUTH,
                "rolecode" to "06",
                "_lang" to "cn",
            ),
            cookies = sessionCookies,
        )
        sessionCookies.putAll(raskeyResp.rotatedCookies)

        val rsaKeys = parseRsaPublicKeys(raskeyResp.body)
        val roleCodes = listOf("06", "01")
        var lastMessage: String? = null

        fun tryLdap(role: String, rawPass: String): ScoreCallResult<ScoreStudentProfile>? {
            val ldapResp = sendRawMobilePost(
                url = "$baseUrl$PATH_MOBILE_LDAP",
                body = "username=${urlEncode(cleanUser)}&password=${urlEncode(rawPass)}",
                contentType = "application/x-www-form-urlencoded; charset=UTF-8",
                headers = mapOf(
                    "Authorization" to MOBILE_BASIC_AUTH,
                    "rolecode" to role,
                    "_lang" to "cn",
                ),
                cookies = sessionCookies,
            )
            sessionCookies.putAll(ldapResp.rotatedCookies)
            val root = parseJsonElement(ldapResp.body)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val accessToken = root.optStringFirst("access_token")
            if (accessToken.isNullOrBlank()) {
                val msg = root.optStringFirst("msg", "message", "error_description")
                if (!msg.isNullOrBlank()) lastMessage = msg
                return null
            }
            val dataObj = root.optObject("data")
            val infoObj = root.optObject("info")
            val displayName = dataObj?.optStringFirst("yhxm", "xm")
                ?: infoObj?.optStringFirst("xm", "yhxm")
                ?: "深圳教务学生"
            val stuId = infoObj?.optStringFirst("yhdm") ?: cleanUser
            val pylx = dataObj?.optStringFirst("pylx")?.takeIf { it.isNotBlank() } ?: "1"
            val studentType = when (pylx) {
                "1", "01" -> "本科生"
                "2", "02" -> "研究生"
                else -> pylx
            }
            val profile = ScoreStudentProfile(
                displayName = displayName,
                maskedStudentId = ScoreCookieSanitizer.maskStudentId(stuId),
                school = dataObj?.optStringFirst("bmmc"),
                studentType = studentType,
                studentTypeCode = if (pylx.startsWith("2") || pylx == "02") "2" else "1",
            )
            val session = ScoreSession(
                baseUrl = baseUrl,
                cookies = LinkedHashMap(sessionCookies),
                verifiedAtMillis = clockMillis(),
                profile = profile,
                accessToken = accessToken,
            )
            return ScoreCallResult(value = profile, session = session)
        }

        for (role in roleCodes) {
            tryLdap(role, password)?.let { return it }
        }
        for (role in roleCodes) {
            for (key in rsaKeys) {
                val encrypted = encryptRsa(password, key) ?: continue
                tryLdap(role, encrypted)?.let { return it }
            }
        }
        throw ScoreException.SessionExpired(lastMessage ?: "学号或密码错误，请重试")
    }

    /** 校验当前 Cookie 或 Bearer Token 会话是否有效并获取脱敏学生信息摘要。 */
    fun verifySession(session: ScoreSession): ScoreCallResult<ScoreStudentProfile> {
        if (!session.accessToken.isNullOrBlank()) {
            val resp = postForm(session, PATH_TERM_LIST_APP, emptyMap(), roleCode = "06")
            val updatedSession = session.withRotatedCookies(resp.rotatedCookies)
            ensureAuthenticatedResponse(resp)
            val terms = parseTerms(resp.body)
            if (terms.isEmpty()) {
                throw ScoreException.SessionExpired("教务登录状态已失效，请重新登录")
            }
            val profile = updatedSession.profile ?: ScoreStudentProfile(displayName = "已连接深圳教务")
            return ScoreCallResult(
                value = profile,
                session = updatedSession.copy(verifiedAtMillis = clockMillis(), profile = profile),
            )
        }
        val resp = postForm(session, PATH_USER_INFO, emptyMap())
        val updatedSession = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 404) {
            val fallback = postForm(updatedSession, PATH_TERM_LIST, emptyMap())
            val fallbackSession = updatedSession.withRotatedCookies(fallback.rotatedCookies)
            ensureAuthenticatedResponse(fallback)
            val terms = parseTerms(fallback.body)
            if (terms.isEmpty()) {
                throw ScoreException.SessionExpired("教务会话未生效或已过期，请重新登录")
            }
            val profile = ScoreStudentProfile(displayName = "已连接深圳教务")
            return ScoreCallResult(
                value = profile,
                session = fallbackSession.copy(verifiedAtMillis = clockMillis(), profile = profile),
            )
        }
        ensureAuthenticatedResponse(resp)
        val profile = parseStudentProfile(resp.body)
        return ScoreCallResult(
            value = profile,
            session = updatedSession.copy(verifiedAtMillis = clockMillis(), profile = profile),
        )
    }

    /** 拉取学年学期列表。 */
    fun fetchTerms(session: ScoreSession): ScoreCallResult<List<ScoreTerm>> {
        var resp = if (!session.accessToken.isNullOrBlank()) {
            postForm(session, PATH_TERM_LIST_APP, emptyMap(), roleCode = "06")
        } else {
            postForm(session, PATH_TERM_LIST, emptyMap())
        }
        var updatedSession = session.withRotatedCookies(resp.rotatedCookies)
        if (session.accessToken.isNullOrBlank() && resp.statusCode == 404) {
            resp = postForm(updatedSession, PATH_TERM_LIST_APP, emptyMap())
            updatedSession = updatedSession.withRotatedCookies(resp.rotatedCookies)
        }
        ensureAuthenticatedResponse(resp)
        val terms = parseTerms(resp.body)
        if (terms.isEmpty()) {
            throw ScoreException.Protocol("教务未返回任何学年学期数据")
        }
        return ScoreCallResult(value = terms, session = updatedSession)
    }

    /** 拉取指定学期的个人成绩列表及官方学分绩汇总。 */
    fun fetchTermScores(
        session: ScoreSession,
        term: ScoreTerm,
        queryType: ScoreQueryType = ScoreQueryType.ALL,
    ): ScoreCallResult<ScoreQueryResponse> {
        val jsonPayload = JsonObject().apply {
            addProperty("xn", term.yearCode)
            addProperty("xq", term.termCode)
            addProperty("qzqmFlag", queryType.qzqmFlag)
            addProperty("type", "json")
        }.toString()

        val role = if (!session.accessToken.isNullOrBlank()) "06" else "01"
        var resp = postJson(
            session = session,
            path = PATH_SCORE_LIST,
            jsonBody = jsonPayload,
            refererPath = "/cjgl/grcjcx/grcjcx",
            roleCode = role,
        )
        var updatedSession = session.withRotatedCookies(resp.rotatedCookies)

        if (session.accessToken.isNullOrBlank() && resp.statusCode == 404) {
            resp = postForm(
                session = updatedSession,
                path = PATH_SCORE_LIST_WEB,
                form = linkedMapOf(
                    "xn" to term.yearCode,
                    "xq" to term.termCode,
                    "xnxq" to term.termKey,
                    "qzqmFlag" to queryType.qzqmFlag,
                ),
                refererPath = "/cjgl/grcjcx/grcjcx",
            )
            updatedSession = updatedSession.withRotatedCookies(resp.rotatedCookies)
        }

        ensureAuthenticatedResponse(resp)
        var items = parseScores(resp.body, term.termKey, term.displayName)
        if (!session.accessToken.isNullOrBlank() && items.isEmpty() && queryType == ScoreQueryType.ALL) {
            val fallbackPayload = JsonObject().apply {
                addProperty("xn", term.yearCode)
                addProperty("xq", term.termCode)
                addProperty("qzqmFlag", ScoreQueryType.NORMAL.qzqmFlag)
                addProperty("type", "json")
            }.toString()
            val fallbackResp = postJson(
                session = updatedSession,
                path = PATH_SCORE_LIST,
                jsonBody = fallbackPayload,
                refererPath = "/cjgl/grcjcx/grcjcx",
                roleCode = "06",
            )
            updatedSession = updatedSession.withRotatedCookies(fallbackResp.rotatedCookies)
            ensureAuthenticatedResponse(fallbackResp)
            items = parseScores(fallbackResp.body, term.termKey, term.displayName)
            resp = fallbackResp
        }
        val inlineSummary = extractOfficialSummary(resp.body)
        val officialSummary = fetchOfficialSummaryBestEffort(updatedSession) ?: inlineSummary

        return ScoreCallResult(
            value = ScoreQueryResponse(items = items, officialSummary = officialSummary),
            session = updatedSession,
        )
    }

    /** 最佳努力拉取教务官方学分绩与专业排名（接口不可用时返回 null，不中断成绩查询）。 */
    fun fetchOfficialSummaryBestEffort(session: ScoreSession): OfficialScoreSummary? {
        return runCatching {
            val pylx = session.profile?.studentTypeCode?.ifBlank { "1" } ?: "1"
            val payload = JsonObject().apply {
                addProperty("type", "json")
                addProperty("ksxnxq", "-1-1")
                addProperty("jsxnxq", "-1-1")
                addProperty("pylx", pylx)
            }.toString()
            val resp = postJson(
                session = session,
                path = PATH_SCORE_SUMMARY,
                jsonBody = payload,
                refererPath = "/cjgl/grcjcx/grcjcx",
                roleCode = "06",
            )
            if (resp.statusCode !in 200..299) return null
            if (ScorePolicy.looksLikeLoginHtml(resp.body)) return null
            extractOfficialSummary(resp.body)
        }.getOrNull()
    }

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
        val rotatedCookies: Map<String, String>,
    )

    private fun postForm(
        session: ScoreSession,
        path: String,
        form: Map<String, String>,
        refererPath: String = "/authentication/main",
        roleCode: String = "01",
    ): RawResponse {
        val formBody = form.entries.joinToString("&") { (k, v) ->
            "${urlEncode(k)}=${urlEncode(v)}"
        }
        return sendPost(
            session = session,
            path = path,
            body = formBody,
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
            refererPath = refererPath,
            roleCode = roleCode,
        )
    }

    private fun postJson(
        session: ScoreSession,
        path: String,
        jsonBody: String,
        refererPath: String = "/authentication/main",
        roleCode: String = "01",
    ): RawResponse = sendPost(
        session = session,
        path = path,
        body = jsonBody,
        contentType = "application/json; charset=UTF-8",
        refererPath = refererPath,
        roleCode = roleCode,
    )

    private fun sendPost(
        session: ScoreSession,
        path: String,
        body: String,
        contentType: String,
        refererPath: String,
        roleCode: String,
    ): RawResponse {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!ScorePolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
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
                .header("User-Agent", MOBILE_USER_AGENT)
            val cookieStr = session.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .joinToString("; ") { (k, v) -> "$k=$v" }
            if (cookieStr.isNotEmpty()) {
                builder.header("Cookie", cookieStr)
            }
        } else {
            val cookieHeader = ScoreCookieSanitizer.toHeaderValue(session.cookies)
            builder.header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("RoleCode", roleCode)
                .header("Origin", baseUrl)
                .header("Referer", "$baseUrl$refererPath")
                .header("Cookie", cookieHeader)
                .header("User-Agent", DESKTOP_USER_AGENT)
        }
        val request = builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build()
        return executeRawPost(request)
    }

    private fun sendRawMobilePost(
        url: String,
        body: String,
        contentType: String,
        headers: Map<String, String>,
        cookies: Map<String, String>,
    ): RawResponse {
        val builder = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(requestTimeout)
            .header("Accept", "*/*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Content-Type", contentType)
            .header("User-Agent", MOBILE_USER_AGENT)
        for ((k, v) in headers) {
            builder.header(k, v)
        }
        val cookieStr = cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .joinToString("; ") { (k, v) -> "$k=$v" }
        if (cookieStr.isNotEmpty()) {
            builder.header("Cookie", cookieStr)
        }
        return executeRawPost(builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build())
    }

    private fun executeRawPost(request: HttpRequest): RawResponse {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ScoreException.Network("成绩请求已取消", e)
        } catch (e: IOException) {
            throw ScoreException.Network("无法连接深圳教务，请检查校园网或代理设置：${e.message ?: e.javaClass.simpleName}", e)
        } catch (e: Exception) {
            throw ScoreException.Network("请求教务成绩接口失败：${e.javaClass.simpleName}", e)
        }

        val rotated = ScoreCookieSanitizer.parseSetCookieHeaders(response.headers().allValues("Set-Cookie"))
        val location = response.headers().firstValue("Location").orElse(null)
        return RawResponse(
            statusCode = response.statusCode(),
            location = location,
            body = response.body().orEmpty(),
            rotatedCookies = rotated,
        )
    }

    private fun ensureAuthenticatedResponse(resp: RawResponse) {
        if (resp.statusCode == 401 || resp.statusCode == 403) {
            throw ScoreException.SessionExpired("教务会话已过期（HTTP ${resp.statusCode}），请重新在浏览器登录并同步 Cookie")
        }
        if (resp.statusCode in REDIRECT_CODES) {
            val hint = if (ScorePolicy.isLoginRedirectLocation(resp.location)) {
                "服务器已重定向至统一身份认证"
            } else {
                "服务器返回重定向（HTTP ${resp.statusCode}）"
            }
            throw ScoreException.SessionExpired("教务会话已过期（$hint），请重新登录")
        }
        if (resp.statusCode !in 200..299) {
            throw ScoreException.Protocol("深圳教务成绩接口返回异常状态（HTTP ${resp.statusCode}）")
        }
        if (ScorePolicy.looksLikeLoginHtml(resp.body)) {
            throw ScoreException.SessionExpired("教务会话已失效（返回登录页 HTML），请重新在浏览器登录并同步 Cookie")
        }
        val trimmed = resp.body.trim()
        if (trimmed.startsWith("{")) {
            val obj = parseJsonElement(trimmed)?.takeIf { it.isJsonObject }?.asJsonObject
            val code = obj?.optInt("code", -1) ?: -1
            if (code == 401 || code == 403) {
                throw ScoreException.SessionExpired("教务会话已过期（code=$code），请重新登录")
            }
        }
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    companion object {
        const val PATH_USER_INFO = "/UserManager/queryxsxx"
        const val PATH_TERM_LIST = "/component/queryxnxqlist"
        const val PATH_TERM_LIST_APP = "/app/commapp/queryxnxqlist"
        const val PATH_SCORE_LIST = "/app/cjgl/xscjList?_lang=zh_CN"
        const val PATH_SCORE_LIST_WEB = "/cjgl/grcjcx/grcjcx"
        const val PATH_SCORE_SUMMARY = "/app/cjgl/xfj"
        const val PATH_MOBILE_RSA_INIT = "/component/queryApplicationSetting/rsa"
        const val PATH_MOBILE_RASKEY = "/c_raskey"
        const val PATH_MOBILE_LDAP = "/authentication/ldap"

        private const val MOBILE_BASIC_AUTH = "Basic aW5jb246MTIzNDU="
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/144.0.0.0 Safari/537.36"

        private fun parseRsaPublicKeys(body: String): List<PublicKey> {
            val keys = mutableListOf<PublicKey>()
            val obj = parseJsonElement(body)?.takeIf { it.isJsonObject }?.asJsonObject ?: return keys
            val expRaw = obj.optStringFirst("CLIENT_RSA_EXPONENT").orEmpty()
            val modRaw = obj.optStringFirst("CLIENT_RSA_MODULUS").orEmpty()
            if (expRaw.isNotEmpty()) {
                runCatching {
                    val keyBytes = Base64.getDecoder().decode(expRaw)
                    keys += KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
                }
            }
            if (modRaw.isNotEmpty() && expRaw.isNotEmpty()) {
                for (preferHex in listOf(true, false)) {
                    val m = parseBigInt(modRaw, preferHex) ?: continue
                    val e = parseBigInt(expRaw, preferHex) ?: continue
                    runCatching {
                        keys += KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(m, e))
                    }
                }
            }
            return keys
        }

        private fun parseBigInt(raw: String, preferHex: Boolean): BigInteger? {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return null
            if (cleaned.startsWith("0x", ignoreCase = true)) {
                return runCatching { BigInteger(cleaned.substring(2), 16) }.getOrNull()
            }
            val radix = if (preferHex || !cleaned.all { it.isDigit() }) 16 else 10
            return runCatching { BigInteger(cleaned, radix) }.getOrNull()
        }

        private fun encryptRsa(plain: String, key: PublicKey): String? = runCatching {
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }.getOrNull()

        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

        fun parseStudentProfile(rawBody: String): ScoreStudentProfile {
            val root = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw ScoreException.Protocol("用户信息响应不是合法 JSON")
            val candidates = listOfNotNull(
                root.optObject("content"),
                root.optObject("data"),
                root.optObject("user"),
                root.optObject("info"),
                root,
            )
            val name = candidates.firstNotNullOfOrNull {
                it.optStringFirst("xm", "XM", "yhxm", "YHXM", "name", "displayName")
            }?.takeIf { it.isNotBlank() } ?: "深圳教务学生"
            val rawStuId = candidates.firstNotNullOfOrNull {
                it.optStringFirst("xh", "XH", "yhdm", "YHDM", "studentId", "userId")
            }
            val school = candidates.firstNotNullOfOrNull {
                it.optStringFirst("yxmc", "YXMC", "bmmc", "BMMC", "xy", "XY", "school")
            }
            val major = candidates.firstNotNullOfOrNull {
                it.optStringFirst("zymc", "ZYMC", "major")
            }
            val grade = candidates.firstNotNullOfOrNull {
                it.optStringFirst("nj", "NJ", "njmc", "grade")
            }
            val pylx = candidates.firstNotNullOfOrNull {
                it.optStringFirst("pylx", "PYLX", "xslx", "studentType")
            }
            val (studentType, studentTypeCode) = when (pylx) {
                "1", "01" -> "本科生" to "1"
                "2", "02" -> "研究生" to "2"
                else -> (pylx?.takeIf { it.isNotBlank() }) to "1"
            }
            return ScoreStudentProfile(
                displayName = name,
                maskedStudentId = ScoreCookieSanitizer.maskStudentId(rawStuId),
                school = school,
                major = major,
                grade = grade,
                studentType = studentType,
                studentTypeCode = studentTypeCode,
            )
        }

        fun parseTerms(rawBody: String): List<ScoreTerm> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val terms = mutableListOf<ScoreTerm>()
            val seen = HashSet<String>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val yearCode = obj.optStringFirst("XN", "xn", "xndm", "XNDM", "yearCode").orEmpty().trim()
                val termCode = obj.optStringFirst("XQ", "xq", "xqdm", "XQDM", "termCode").orEmpty().trim()
                if (yearCode.isEmpty() || termCode.isEmpty()) continue
                val termName = obj.optStringFirst("XNXQMC", "xnxqmc", "XQMC", "xqmc", "mc", "termName", "name")
                    .orEmpty()
                    .trim()
                val displayName = buildTermDisplayName(yearCode, termName.ifEmpty { termCodeLabel(termCode) })
                val currentRaw = obj.optStringFirst("SFDQXQ", "sfdqxq", "dqxq", "DQXQ", "isCurrent").orEmpty().trim()
                val isCurrent = currentRaw == "1" || currentRaw.equals("true", ignoreCase = true)
                val term = ScoreTerm(
                    yearCode = yearCode,
                    termCode = termCode,
                    termName = termName.ifEmpty { termCodeLabel(termCode) },
                    displayName = displayName,
                    isCurrent = isCurrent,
                )
                if (seen.add(term.termKey)) {
                    terms += term
                }
            }
            return terms.sortedWith(
                compareByDescending<ScoreTerm> { it.isCurrent }
                    .thenByDescending { it.yearCode }
                    .thenByDescending { it.termCode },
            )
        }

        fun parseScores(
            rawBody: String,
            defaultTermKey: String = "",
            defaultTermName: String = "",
        ): List<CourseScore> {
            val root = parseJsonElement(rawBody)
                ?: throw ScoreException.Protocol("成绩响应不是合法 JSON")
            val arr = extractArray(root) ?: return emptyList()
            val out = mutableListOf<CourseScore>()
            for ((index, elem) in arr.withIndex()) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val courseName = obj.optStringFirst("kcmc", "KCMC", "courseName", "name").orEmpty().trim()
                if (courseName.isEmpty()) continue
                val courseCode = obj.optStringFirst("kcdm", "KCDM", "courseCode", "code").orEmpty().trim()
                val credits = obj.optDoubleFirst("xf", "XF", "credits", "credit") ?: 0.0
                val rawScore = obj.optStringFirst("zf", "ZF", "zzcj", "ZZCJ", "cj", "CJ", "rawScore", "score")
                    .orEmpty()
                    .trim()
                val numericScore = rawScore.toDoubleOrNull()?.takeIf { it >= 0.0 && it.isFinite() }
                val property = obj.optStringFirst("kcxz", "KCXZ", "kcxzmc", "KCXZMC", "courseProperty", "property")
                    .orEmpty()
                    .trim()
                val category = obj.optStringFirst("kclb", "KCLB", "kclbmc", "KCLBMC", "courseCategory", "category")
                    .orEmpty()
                    .trim()
                val termName = obj.optStringFirst("xnxqmc", "XNXQMC", "xnxq", "XNXQ", "termName")
                    ?.takeIf { it.isNotBlank() }
                    ?: defaultTermName.ifBlank { defaultTermKey }
                val termKey = obj.optStringFirst("termKey", "xnxqdm", "XNXQDM")
                    ?.takeIf { it.isNotBlank() }
                    ?: inferTermKey(obj, defaultTermKey, termName)
                val assessMethod = obj.optStringFirst("khfs", "KHFS", "khfsmc", "KHFSMC", "assessMethod")
                    .orEmpty()
                    .trim()
                val examNature = obj.optStringFirst("ksxz", "KSXZ", "ksxzmc", "KSXZMC", "cjlx", "examNature")
                    ?.takeIf { it.isNotBlank() }
                    ?: "正常考试"
                val hours = obj.optDoubleFirst("xs", "XS", "zxs", "ZXS", "hours")
                val schoolName = obj.optStringFirst("kkyxmc", "KKYXMC", "kkxy", "KKXY", "schoolName")
                    .orEmpty()
                    .trim()

                val breakdown = linkedMapOf<String, String>()
                obj.optStringFirst("pscj", "PSCJ")?.let { breakdown["平时成绩"] = it }
                obj.optStringFirst("qzcj", "QZCJ")?.let { breakdown["期中成绩"] = it }
                obj.optStringFirst("qmcj", "QMCJ")?.let { breakdown["期末成绩"] = it }
                obj.optStringFirst("sycj", "SYCJ")?.let { breakdown["实验成绩"] = it }
                obj.optObject("scoreBreakdown")?.entrySet()?.forEach { (k, v) ->
                    if (!v.isJsonNull && v.isJsonPrimitive) {
                        val str = runCatching { v.asString }.getOrNull()?.trim()
                        if (!str.isNullOrEmpty()) breakdown[k] = str
                    }
                }

                val stableId = obj.optStringFirst("id", "ID")
                    ?.takeIf { it.isNotBlank() }
                    ?: "$termKey|$courseCode|$courseName|$examNature|$index"

                out += CourseScore(
                    id = stableId,
                    courseCode = courseCode,
                    courseName = courseName,
                    credits = credits,
                    rawScore = rawScore.ifEmpty { "-" },
                    numericScore = numericScore,
                    courseProperty = property,
                    courseCategory = category,
                    termKey = termKey,
                    termName = termName,
                    assessMethod = assessMethod,
                    examNature = examNature,
                    hours = hours,
                    schoolName = schoolName,
                    scoreBreakdown = breakdown,
                )
            }
            return out
        }

        fun extractOfficialSummary(rawBody: String): OfficialScoreSummary? {
            val root = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val contentObj = root.optObject("content")
            val xfj = contentObj?.optObject("xfj")
            if (xfj != null) {
                val gpa = xfj.optStringFirst("XFJ", "xfj", "gpa", "GPA").orEmpty()
                val rank = xfj.optStringFirst("RANK", "rank", "pm", "PM").orEmpty()
                val total = xfj.optStringFirst("ZYZRS", "zyzrs", "total", "zrs").orEmpty()
                val summary = OfficialScoreSummary(gpa = gpa, rank = rank, total = total)
                if (summary.hasContent) return summary
            }
            val candidates = listOfNotNull(
                root.optObject("officialSummary"),
                root.optObject("summary"),
                root.optObject("statistics"),
                root.optObject("data"),
                contentObj,
                root,
            )
            val gpa = candidates.firstNotNullOfOrNull {
                it.optStringFirst("xfjd", "pjxfjd", "avgxfjd", "gpa", "GPA", "xuefenji", "XFJ")
            }.orEmpty()
            val rank = candidates.firstNotNullOfOrNull {
                it.optStringFirst("pm", "rank", "RANK", "paiming", "pmj")
            }.orEmpty()
            val total = candidates.firstNotNullOfOrNull {
                it.optStringFirst("pmrs", "rank_total", "total", "zrs", "ZYZRS", "rs")
            }.orEmpty()
            val summary = OfficialScoreSummary(gpa = gpa, rank = rank, total = total)
            return if (summary.hasContent) summary else null
        }

        /** 解析用户导入的脱敏 JSON 成绩夹具（支持数组或 `{terms, scores, officialSummary}` 结构）。 */
        fun parseImportedFixture(rawJson: String): ImportedScoreBundle {
            val root = parseJsonElement(rawJson)
                ?: throw ScoreException.ImportError("导入内容不是合法 JSON")
            val officialSummary = if (root.isJsonObject) extractOfficialSummary(rawJson) else null
            val sourceLabel = if (root.isJsonObject) {
                root.asJsonObject.optStringFirst("sourceLabel", "title", "label") ?: "本地导入 JSON"
            } else {
                "本地导入 JSON"
            }

            val parsedTerms = if (root.isJsonObject && root.asJsonObject.optArray("terms") != null) {
                parseTerms(root.asJsonObject.optArray("terms")!!.toString())
            } else {
                emptyList()
            }

            val scoresElement: JsonElement = when {
                root.isJsonArray -> root
                root.isJsonObject -> {
                    val obj = root.asJsonObject
                    obj.optArray("scores")
                        ?: obj.optArray("content")
                        ?: obj.optArray("items")
                        ?: obj.optArray("data")
                        ?: throw ScoreException.ImportError("JSON 中未找到 scores / content 成绩数组")
                }
                else -> throw ScoreException.ImportError("JSON 顶层必须是对象或数组")
            }

            val scores = parseScores(scoresElement.toString(), defaultTermKey = "imported", defaultTermName = "导入学期")
            if (scores.isEmpty()) {
                throw ScoreException.ImportError("未解析到任何有效课程成绩记录")
            }

            val grouped = scores.groupBy { it.termKey.ifBlank { "imported" } }
            val termMap = LinkedHashMap<String, ScoreTerm>()
            for (t in parsedTerms) {
                termMap[t.termKey] = t
            }
            for ((key, list) in grouped) {
                if (key !in termMap) {
                    val label = list.firstNotNullOfOrNull { it.termName.takeIf { n -> n.isNotBlank() } } ?: key
                    val parts = key.split('-')
                    val year = if (parts.size >= 3) "${parts[0]}-${parts[1]}" else key
                    val termCode = if (parts.size >= 3) parts[2] else "1"
                    termMap[key] = ScoreTerm(
                        yearCode = year,
                        termCode = termCode,
                        termName = label,
                        displayName = label,
                        isCurrent = false,
                    )
                }
            }
            val finalTerms = termMap.values.sortedWith(
                compareByDescending<ScoreTerm> { it.isCurrent }
                    .thenByDescending { it.yearCode }
                    .thenByDescending { it.termCode },
            )
            return ImportedScoreBundle(
                sourceLabel = sourceLabel,
                terms = finalTerms,
                scoresByTerm = grouped,
                officialSummary = officialSummary,
            )
        }

        /** 内置脱敏多学期演示数据集（覆盖百分制、五级制、P/NP、重修、缓考与 0 学分边界）。 */
        fun demoDataset(): ImportedScoreBundle {
            val term1 = ScoreTerm("2025-2026", "1", "2025-2026秋季学期", "2025-2026 秋季学期", isCurrent = false)
            val term2 = ScoreTerm("2025-2026", "2", "2025-2026春季学期", "2025-2026 春季学期", isCurrent = true)
            val term1Scores = listOf(
                CourseScore(
                    id = "demo-1",
                    courseCode = "CS2001",
                    courseName = "数据结构与算法",
                    credits = 4.0,
                    rawScore = "94",
                    numericScore = 94.0,
                    courseProperty = "必修",
                    courseCategory = "专业核心",
                    termKey = term1.termKey,
                    termName = term1.displayName,
                    assessMethod = "考试",
                    examNature = "正常考试",
                    hours = 64.0,
                    schoolName = "计算机科学与技术学院",
                    scoreBreakdown = mapOf("平时成绩" to "96", "实验成绩" to "95", "期末成绩" to "92"),
                ),
                CourseScore(
                    id = "demo-2",
                    courseCode = "MA1012",
                    courseName = "概率论与数理统计",
                    credits = 3.0,
                    rawScore = "87",
                    numericScore = 87.0,
                    courseProperty = "必修",
                    courseCategory = "数学与自然科学",
                    termKey = term1.termKey,
                    termName = term1.displayName,
                    assessMethod = "考试",
                    examNature = "正常考试",
                    hours = 48.0,
                    schoolName = "理学院",
                    scoreBreakdown = mapOf("平时成绩" to "90", "期末成绩" to "86"),
                ),
                CourseScore(
                    id = "demo-3",
                    courseCode = "GE1008",
                    courseName = "创新设计导论",
                    credits = 1.5,
                    rawScore = "优",
                    numericScore = null,
                    courseProperty = "任选",
                    courseCategory = "通识教育",
                    termKey = term1.termKey,
                    termName = term1.displayName,
                    assessMethod = "考查",
                    examNature = "正常考试",
                    hours = 24.0,
                    schoolName = "人文与社会科学学院",
                ),
                CourseScore(
                    id = "demo-4",
                    courseCode = "PE1003",
                    courseName = "校园体能训练",
                    credits = 1.0,
                    rawScore = "P",
                    numericScore = null,
                    courseProperty = "必修",
                    courseCategory = "体育课程",
                    termKey = term1.termKey,
                    termName = term1.displayName,
                    assessMethod = "考查",
                    examNature = "正常考试",
                    hours = 32.0,
                    schoolName = "体育部",
                ),
            )
            val term2Scores = listOf(
                CourseScore(
                    id = "demo-5",
                    courseCode = "CS3002",
                    courseName = "操作系统原理",
                    credits = 3.5,
                    rawScore = "96",
                    numericScore = 96.0,
                    courseProperty = "必修",
                    courseCategory = "专业核心",
                    termKey = term2.termKey,
                    termName = term2.displayName,
                    assessMethod = "考试",
                    examNature = "正常考试",
                    hours = 56.0,
                    schoolName = "计算机科学与技术学院",
                    scoreBreakdown = mapOf("平时成绩" to "98", "实验成绩" to "96", "期末成绩" to "95"),
                ),
                CourseScore(
                    id = "demo-6",
                    courseCode = "CS3015",
                    courseName = "计算机网络",
                    credits = 3.0,
                    rawScore = "83",
                    numericScore = 83.0,
                    courseProperty = "限选",
                    courseCategory = "专业方向",
                    termKey = term2.termKey,
                    termName = term2.displayName,
                    assessMethod = "考试",
                    examNature = "正常考试",
                    hours = 48.0,
                    schoolName = "计算机科学与技术学院",
                    scoreBreakdown = mapOf("平时成绩" to "88", "期末成绩" to "81"),
                ),
                CourseScore(
                    id = "demo-7",
                    courseCode = "CS3022",
                    courseName = "编译原理实践",
                    credits = 2.0,
                    rawScore = "良",
                    numericScore = null,
                    courseProperty = "限选",
                    courseCategory = "实践环节",
                    termKey = term2.termKey,
                    termName = term2.displayName,
                    assessMethod = "考查",
                    examNature = "正常考试",
                    hours = 32.0,
                    schoolName = "计算机科学与技术学院",
                ),
                CourseScore(
                    id = "demo-8",
                    courseCode = "GE2004",
                    courseName = "学术规范与安全讲座",
                    credits = 0.0,
                    rawScore = "通过",
                    numericScore = null,
                    courseProperty = "任选",
                    courseCategory = "专题讲座",
                    termKey = term2.termKey,
                    termName = term2.displayName,
                    assessMethod = "考查",
                    examNature = "正常考试",
                    hours = 8.0,
                    schoolName = "教务部",
                ),
            )
            return ImportedScoreBundle(
                sourceLabel = "脱敏示例数据",
                terms = listOf(term2, term1),
                scoresByTerm = linkedMapOf(
                    term2.termKey to term2Scores,
                    term1.termKey to term1Scores,
                ),
                officialSummary = OfficialScoreSummary(gpa = "3.81", rank = "14", total = "168"),
            )
        }

        private fun inferTermKey(obj: JsonObject, defaultKey: String, termName: String): String {
            val xn = obj.optStringFirst("xn", "XN").orEmpty().trim()
            val xq = obj.optStringFirst("xq", "XQ").orEmpty().trim()
            if (xn.isNotEmpty() && xq.isNotEmpty()) return "$xn-$xq"
            val match = Regex("(\\d{4}-\\d{4})[-\\s]*(\\d)").find(termName)
            if (match != null) return "${match.groupValues[1]}-${match.groupValues[2]}"
            return defaultKey.ifBlank { termName }
        }

        private fun buildTermDisplayName(yearCode: String, termName: String): String {
            val year = yearCode.trim()
            val term = termName.trim()
            if (year.isEmpty()) return term
            if (term.isEmpty()) return year
            return if (term.contains(year)) term else "$year $term"
        }

        private fun termCodeLabel(termCode: String): String = when (termCode.trim()) {
            "1" -> "秋季学期"
            "2" -> "春季学期"
            "3" -> "夏季学期"
            else -> "第${termCode}学期"
        }

        private fun parseJsonElement(raw: String): JsonElement? {
            val cleaned = raw.removePrefix("\uFEFF").trim()
            if (cleaned.isEmpty()) return null
            return runCatching { JsonParser.parseString(cleaned) }.getOrNull()
        }

        private fun extractArray(raw: String): JsonArray? =
            parseJsonElement(raw)?.let(::extractArray)

        private fun extractArray(root: JsonElement): JsonArray? {
            if (root.isJsonArray) return root.asJsonArray
            if (!root.isJsonObject) return null
            val obj = root.asJsonObject
            val keys = listOf("content", "data", "rows", "list", "result", "scores", "items")
            for (key in keys) {
                obj.optArray(key)?.let { return it }
            }
            val nested = obj.optObject("content") ?: obj.optObject("data")
            if (nested != null) {
                for (key in keys) {
                    nested.optArray(key)?.let { return it }
                }
            }
            return null
        }

        private fun JsonObject.optObject(key: String): JsonObject? {
            val elem = get(key) ?: return null
            return if (elem.isJsonObject) elem.asJsonObject else null
        }

        private fun JsonObject.optArray(key: String): JsonArray? {
            val elem = get(key) ?: return null
            return if (elem.isJsonArray) elem.asJsonArray else null
        }

        private fun JsonObject.optStringFirst(vararg keys: String): String? {
            for (key in keys) {
                val elem = get(key) ?: continue
                if (elem.isJsonNull || !elem.isJsonPrimitive) continue
                val value = runCatching { elem.asString }.getOrNull()?.trim()
                if (!value.isNullOrEmpty()) return value
            }
            return null
        }

        private fun JsonObject.optDoubleFirst(vararg keys: String): Double? {
            for (key in keys) {
                val elem = get(key) ?: continue
                if (elem.isJsonNull || !elem.isJsonPrimitive) continue
                val parsed = runCatching { elem.asDouble }.getOrElse {
                    runCatching { elem.asString.trim().toDouble() }.getOrNull()
                }
                if (parsed != null && parsed.isFinite()) return parsed
            }
            return null
        }

        private fun JsonObject.optInt(key: String, default: Int): Int {
            val elem = get(key) ?: return default
            if (elem.isJsonNull || !elem.isJsonPrimitive) return default
            return runCatching { elem.asInt }.getOrElse {
                runCatching { elem.asString.trim().toInt() }.getOrDefault(default)
            }
        }
    }
}
