package com.stupidtree.hita.desktop.eas.hitsz

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.stupidtree.hita.eas.protocol.HitszWireFormat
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
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Base64
import javax.crypto.Cipher

/** 教务 HTTP 响应与可能轮换后的会话快照。 */
data class HitszEasCallResult<T>(
    val value: T,
    val session: HitszEasSession,
)

/**
 * 深圳教务（HITSZ EAS）纯 JVM HTTP 协议客户端。
 *
 * 仅依赖 JDK 17 标准库 `java.net.http.HttpClient` 与宿主暴露的 Gson，零额外运行时依赖。
 * 默认禁用自动重定向（`Redirect.NEVER`），以便精确捕获 302 跳转统一身份认证的会话过期状态。
 */
class HitszEasClient(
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
        mobileBaseUrl: String = HitszEasPolicy.MOBILE_BASE_URL,
    ): HitszEasCallResult<HitszStudentProfile> {
        val cleanUser = username.trim()
        require(cleanUser.isNotEmpty() && password.isNotEmpty()) { "请输入学号和密码" }
        val baseUrl = mobileBaseUrl.trimEnd('/')
        if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw HitszEasException.Protocol("不允许访问非深圳教务白名单地址")
        }

        val sessionCookies = LinkedHashMap<String, String>()
        val rsaResp = sendRawPost(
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

        val raskeyResp = sendRawPost(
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

        fun tryLdap(role: String, rawPass: String): HitszEasCallResult<HitszStudentProfile>? {
            val ldapResp = sendRawPost(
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
            val root = parseJsonElement(ldapResp.body)?.takeIf { it.isJsonObject }?.asJsonObject
                ?: return null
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
            val pylx = dataObj?.optStringFirst("pylx")
            val studentType = when (pylx) {
                "1", "01" -> "本科生"
                "2", "02" -> "研究生"
                else -> pylx?.takeIf { it.isNotBlank() }
            }
            val profile = HitszStudentProfile(
                displayName = displayName,
                maskedStudentId = HitszCookieSanitizer.maskStudentId(stuId),
                school = dataObj?.optStringFirst("bmmc"),
                studentType = studentType,
            )
            val easSession = HitszEasSession(
                baseUrl = baseUrl,
                cookies = LinkedHashMap(sessionCookies),
                verifiedAtMillis = clockMillis(),
                profile = profile,
                accessToken = accessToken,
            )
            return HitszEasCallResult(value = profile, session = easSession)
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
        throw HitszEasException.SessionExpired(lastMessage ?: "学号或密码错误，请重试")
    }

    /** 校验当前 Cookie 或 Bearer Token 会话是否有效，并解析非敏感学生信息摘要。 */
    fun verifySession(session: HitszEasSession): HitszEasCallResult<HitszStudentProfile> {
        if (!session.accessToken.isNullOrBlank()) {
            val resp = postMobileForm(session, PATH_MOBILE_TERM_LIST, emptyMap())
            val updatedSession = session.withRotatedCookies(resp.rotatedCookies)
            ensureAuthenticatedResponse(resp)
            val terms = parseTerms(resp.body)
            if (terms.isEmpty()) {
                throw HitszEasException.SessionExpired("教务登录状态已失效，请重新登录")
            }
            val profile = updatedSession.profile ?: HitszStudentProfile(displayName = "已连接深圳教务")
            return HitszEasCallResult(
                value = profile,
                session = updatedSession.copy(
                    verifiedAtMillis = clockMillis(),
                    profile = profile,
                ),
            )
        }
        val resp = postForm(session, PATH_USER_INFO, emptyMap())
        val updatedSession = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 404) {
            // 部分环境下 UserManager/queryxsxx 不可用时，回退至学期列表接口做会话有效性校验
            val fallback = postForm(updatedSession, PATH_TERM_LIST, emptyMap())
            val fallbackSession = updatedSession.withRotatedCookies(fallback.rotatedCookies)
            ensureAuthenticatedResponse(fallback)
            val terms = parseTerms(fallback.body)
            if (terms.isEmpty()) {
                throw HitszEasException.SessionExpired("教务会话未生效或已过期，请重新登录")
            }
            val profile = HitszStudentProfile(displayName = "已连接深圳教务")
            return HitszEasCallResult(
                value = profile,
                session = fallbackSession.copy(
                    verifiedAtMillis = clockMillis(),
                    profile = profile,
                ),
            )
        }
        ensureAuthenticatedResponse(resp)
        val profile = parseStudentProfile(resp.body)
        return HitszEasCallResult(
            value = profile,
            session = updatedSession.copy(
                verifiedAtMillis = clockMillis(),
                profile = profile,
            ),
        )
    }

    /** 拉取深圳教务学年学期列表。 */
    fun fetchTerms(session: HitszEasSession): HitszEasCallResult<List<HitszTerm>> {
        if (!session.accessToken.isNullOrBlank()) {
            val resp = postMobileForm(session, PATH_MOBILE_TERM_LIST, emptyMap())
            val updatedSession = session.withRotatedCookies(resp.rotatedCookies)
            ensureAuthenticatedResponse(resp)
            val terms = parseTerms(resp.body)
            if (terms.isEmpty()) {
                throw HitszEasException.Protocol("教务未返回任何学年学期数据")
            }
            return HitszEasCallResult(value = terms, session = updatedSession)
        }
        val resp = postForm(session, PATH_TERM_LIST, emptyMap())
        val updatedSession = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp)
        val terms = parseTerms(resp.body)
        if (terms.isEmpty()) {
            throw HitszEasException.Protocol("教务未返回任何学年学期数据")
        }
        return HitszEasCallResult(value = terms, session = updatedSession)
    }

    /** 拉取指定学期的总课表并解析为统一课程列表。 */
    fun fetchTermTimetable(
        session: HitszEasSession,
        term: HitszTerm,
    ): HitszEasCallResult<HitszTermTimetable> {
        if (!session.accessToken.isNullOrBlank()) {
            return fetchMobileTermTimetable(session, term)
        }
        val resp = postForm(
            session = session,
            path = PATH_TERM_TIMETABLE,
            form = linkedMapOf(
                "xn" to term.yearCode,
                "xq" to term.termCode,
                "xnxq" to term.termKey,
            ),
            refererPath = "/xszykb/queryxszykb",
        )
        val updatedSession = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp)
        val parsed = parseTimetable(resp.body, term)
        return HitszEasCallResult(value = parsed, session = updatedSession)
    }

    private fun fetchMobileTermTimetable(
        session: HitszEasSession,
        term: HitszTerm,
    ): HitszEasCallResult<HitszTermTimetable> {
        var activeSession = session
        val merged = LinkedHashMap<String, MutableCourseAccumulator>()
        var discoveredStartDate: LocalDate? = term.startDate
        var emptyWeeks = 0

        for (week in 1..25) {
            val payload = JsonObject().apply {
                addProperty("xn", term.yearCode)
                addProperty("xq", term.termCode)
                addProperty("zc", week.toString())
                addProperty("type", "json")
            }.toString()
            val resp = postMobileJson(activeSession, PATH_MOBILE_WEEK_TIMETABLE, payload)
            activeSession = activeSession.withRotatedCookies(resp.rotatedCookies)
            ensureAuthenticatedResponse(resp)

            val parsedWeek = parseTimetable(resp.body, term, weekHint = week)
            if (week == 1 && discoveredStartDate == null && parsedWeek.termStartDate != inferTermStartDate(term)) {
                discoveredStartDate = parsedWeek.termStartDate
            } else if (discoveredStartDate == null) {
                extractTermStartDate(resp.body)?.let { discoveredStartDate = it }
            }
            if (parsedWeek.courses.isEmpty()) {
                emptyWeeks++
                if (week > 8 && emptyWeeks >= 4) break
                continue
            }
            emptyWeeks = 0
            for (course in parsedWeek.courses) {
                upsertCourse(merged, course)
            }
        }

        val courses = merged.values
            .map { it.toCourseEntry() }
            .sortedWith(compareBy<HitszCourseEntry> { it.dayOfWeek }.thenBy { it.beginPeriod }.thenBy { it.name })
        val startDate = normalizeToMonday(discoveredStartDate ?: inferTermStartDate(term))
        return HitszEasCallResult(
            value = HitszTermTimetable(
                term = term,
                termStartDate = startDate,
                courses = courses,
            ),
            session = activeSession,
        )
    }

    /** Read one teaching week using the same verified term source and preserving its original week number. */
    fun fetchWeekTimetable(
        session: HitszEasSession,
        term: HitszTerm,
        week: Int,
    ): HitszEasCallResult<HitszTermTimetable> {
        require(week in 1..30) { "教学周须在 1..30 内" }
        val result = fetchTermTimetable(session, term)
        val selected = result.value.courses.filter { week in it.weeks }.map { it.copy(weeks = listOf(week)) }
        return result.copy(value = result.value.copy(courses = selected))
    }

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
        val rotatedCookies: Map<String, String>,
    )

    private fun postMobileForm(
        session: HitszEasSession,
        path: String,
        form: Map<String, String>,
        roleCode: String = "06",
    ): RawResponse {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw HitszEasException.Protocol("不允许访问非深圳教务白名单地址")
        }
        val token = session.accessToken?.takeIf { it.isNotBlank() }
            ?: throw HitszEasException.SessionExpired("缺少教务访问令牌，请重新登录")
        val formBody = form.entries.joinToString("&") { (k, v) ->
            "${urlEncode(k)}=${urlEncode(v)}"
        }
        return sendRawPost(
            url = "$baseUrl$path",
            body = formBody,
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
            headers = mapOf(
                "Authorization" to "bearer $token",
                "rolecode" to roleCode,
                "_lang" to "cn",
            ),
            cookies = session.cookies,
        )
    }

    private fun postMobileJson(
        session: HitszEasSession,
        path: String,
        jsonBody: String,
        roleCode: String = "06",
    ): RawResponse {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw HitszEasException.Protocol("不允许访问非深圳教务白名单地址")
        }
        val token = session.accessToken?.takeIf { it.isNotBlank() }
            ?: throw HitszEasException.SessionExpired("缺少教务访问令牌，请重新登录")
        return sendRawPost(
            url = "$baseUrl$path",
            body = jsonBody,
            contentType = "application/json; charset=UTF-8",
            headers = mapOf(
                "Authorization" to "bearer $token",
                "rolecode" to roleCode,
                "_lang" to "cn",
            ),
            cookies = session.cookies,
        )
    }

    private fun sendRawPost(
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
        if (cookies.isNotEmpty()) {
            val cookieStr = cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .joinToString("; ") { (k, v) -> "$k=$v" }
            if (cookieStr.isNotEmpty()) {
                builder.header("Cookie", cookieStr)
            }
        }
        val request = builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build()
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw HitszEasException.Network("教务请求被取消", e)
        } catch (e: IOException) {
            throw HitszEasException.Network("无法连接深圳教务，请检查网络或校园网设置：${e.message ?: e.javaClass.simpleName}", e)
        } catch (e: Exception) {
            throw HitszEasException.Network("请求深圳教务失败：${e.javaClass.simpleName}", e)
        }
        val rotated = HitszCookieSanitizer.parseSetCookieHeaders(response.headers().allValues("Set-Cookie"))
        val location = response.headers().firstValue("Location").orElse(null)
        return RawResponse(
            statusCode = response.statusCode(),
            location = location,
            body = response.body().orEmpty(),
            rotatedCookies = rotated,
        )
    }

    private fun postForm(
        session: HitszEasSession,
        path: String,
        form: Map<String, String>,
        refererPath: String = "/authentication/main",
    ): RawResponse {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw HitszEasException.Protocol("不允许访问非深圳教务白名单地址")
        }
        val cookieHeader = HitszCookieSanitizer.toHeaderValue(session.cookies)
        val formBody = form.entries.joinToString("&") { (k, v) ->
            "${urlEncode(k)}=${urlEncode(v)}"
        }
        val request = HttpRequest.newBuilder()
            .uri(URI.create("$baseUrl$path"))
            .timeout(requestTimeout)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("RoleCode", "01")
            .header("Origin", baseUrl)
            .header("Referer", "$baseUrl$refererPath")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Cookie", cookieHeader)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .POST(HttpRequest.BodyPublishers.ofString(formBody, Charsets.UTF_8))
            .build()

        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw HitszEasException.Network("教务请求被取消", e)
        } catch (e: IOException) {
            throw HitszEasException.Network("无法连接深圳教务，请检查校园网或代理设置：${e.message ?: e.javaClass.simpleName}", e)
        } catch (e: Exception) {
            throw HitszEasException.Network("请求深圳教务失败：${e.javaClass.simpleName}", e)
        }

        val rotated = HitszCookieSanitizer.parseSetCookieHeaders(response.headers().allValues("Set-Cookie"))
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
            throw HitszEasException.SessionExpired("教务会话已过期（HTTP ${resp.statusCode}），请重新在浏览器登录并同步 Cookie")
        }
        if (resp.statusCode in REDIRECT_CODES) {
            val hint = if (HitszEasPolicy.isLoginRedirectLocation(resp.location)) {
                "服务器已重定向至统一身份认证"
            } else {
                "服务器返回重定向（HTTP ${resp.statusCode}）"
            }
            throw HitszEasException.SessionExpired("教务会话已过期（$hint），请重新登录")
        }
        if (resp.statusCode !in 200..299) {
            throw HitszEasException.Protocol("深圳教务接口返回异常状态（HTTP ${resp.statusCode}）")
        }
        if (HitszEasPolicy.looksLikeLoginHtml(resp.body)) {
            throw HitszEasException.SessionExpired("教务会话已失效（返回登录页 HTML），请重新在浏览器登录并同步 Cookie")
        }
        if (HitszWireFormat.isExpired(resp.statusCode, resp.body)) {
            throw HitszEasException.SessionExpired("教务会话已过期，请重新登录")
        }
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    companion object {
        const val PATH_USER_INFO = "/UserManager/queryxsxx"
        const val PATH_TERM_LIST = "/component/queryxnxqlist"
        const val PATH_TERM_TIMETABLE = "/xszykb/queryxszykbzong"
        const val PATH_MOBILE_RSA_INIT = "/component/queryApplicationSetting/rsa"
        const val PATH_MOBILE_RASKEY = "/c_raskey"
        const val PATH_MOBILE_LDAP = "/authentication/ldap"
        const val PATH_MOBILE_TERM_LIST = "/app/commapp/queryxnxqlist"
        const val PATH_MOBILE_WEEK_TIMETABLE = "/app/Kbcx/query"

        private const val MOBILE_BASIC_AUTH = "Basic aW5jb246MTIzNDU="
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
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

        private fun extractTermStartDate(rawBody: String): LocalDate? {
            val rootObj = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val contentArr = rootObj.optArray("content") ?: return null
            for (elem in contentArr) {
                if (!elem.isJsonObject) continue
                extractStartDateFromRqList(elem.asJsonObject.optArray("rqList"))?.let { return it }
            }
            return null
        }

        fun parseStudentProfile(rawBody: String): HitszStudentProfile {
            val root = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw HitszEasException.Protocol("用户信息响应不是合法 JSON")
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
            val studentType = when (pylx) {
                "1", "01" -> "本科生"
                "2", "02" -> "研究生"
                else -> pylx?.takeIf { it.isNotBlank() }
            }
            return HitszStudentProfile(
                displayName = name,
                maskedStudentId = HitszCookieSanitizer.maskStudentId(rawStuId),
                school = school,
                major = major,
                grade = grade,
                studentType = studentType,
            )
        }

        fun parseTerms(rawBody: String): List<HitszTerm> =
            HitszWireFormat.parseTerms(rawBody).orEmpty().map { term ->
                HitszTerm(term.yearCode, term.termCode, term.termName, term.displayName, term.isCurrent,
                    term.startDate?.let(::parseLocalDateOrNull))
            }

        fun parseTimetable(rawBody: String, term: HitszTerm, weekHint: Int? = null): HitszTermTimetable {
            val root = parseJsonElement(rawBody)
                ?: throw HitszEasException.Protocol("课表响应不是合法 JSON")
            val merged = LinkedHashMap<String, MutableCourseAccumulator>()
            var discoveredStartDate: LocalDate? = term.startDate

            // 兼容 1：kbcx 嵌套结构 { content: [{ rqList: [{RQ: ...}], kcxxList: [...] }] }
            if (root.isJsonObject) {
                val rootObj = root.asJsonObject
                if (discoveredStartDate == null) {
                    discoveredStartDate = rootObj.optStringFirst("ksrq", "KSRQ", "startDate")
                        ?.let(::parseLocalDateOrNull)
                }
                val contentArr = rootObj.optArray("content")
                if (contentArr != null) {
                    for (elem in contentArr) {
                        if (!elem.isJsonObject) continue
                        val block = elem.asJsonObject
                        if (discoveredStartDate == null) {
                            discoveredStartDate = extractStartDateFromRqList(block.optArray("rqList"))
                        }
                        val kcxxList = block.optArray("kcxxList")
                        if (kcxxList != null) {
                            for (kcElem in kcxxList) {
                                if (!kcElem.isJsonObject) continue
                                parseKcxxItem(kcElem.asJsonObject, weekHint)?.let { upsertCourse(merged, it) }
                            }
                        }
                    }
                }
            }

            // 兼容 2：xszykb 总课表行数组（直接数组或包裹在 content / data / rows / list / result 中）
            if (merged.isEmpty()) {
                val rows = extractArray(root)
                if (rows != null) {
                    for (elem in rows) {
                        if (!elem.isJsonObject) continue
                        val row = elem.asJsonObject
                        if (discoveredStartDate == null) {
                            discoveredStartDate = row.optStringFirst("KSRQ", "ksrq", "startDate")
                                ?.let(::parseLocalDateOrNull)
                        }
                        val parsed = HitszWireFormat.parseFlatCourse(row) ?: parseKcxxItem(row, weekHint)
                        if (parsed != null) {
                            upsertCourse(merged, parsed)
                        }
                    }
                }
            }

            val courses = merged.values
                .map { it.toCourseEntry() }
                .sortedWith(compareBy<HitszCourseEntry> { it.dayOfWeek }.thenBy { it.beginPeriod }.thenBy { it.name })

            val startDate = normalizeToMonday(discoveredStartDate ?: inferTermStartDate(term))
            return HitszTermTimetable(
                term = term,
                termStartDate = startDate,
                courses = courses,
            )
        }

        private data class MutableCourseAccumulator(
            var code: String,
            val name: String,
            val teacher: String?,
            val classroom: String?,
            val dayOfWeek: Int,
            val beginPeriod: Int,
            val durationPeriods: Int,
            val weeks: MutableSet<Int>,
        ) {
            fun toCourseEntry() = HitszCourseEntry(
                code = code,
                name = name,
                teacher = teacher,
                classroom = classroom,
                dayOfWeek = dayOfWeek,
                beginPeriod = beginPeriod,
                durationPeriods = durationPeriods,
                weeks = weeks.sorted(),
            )
        }

        private fun upsertCourse(
            target: MutableMap<String, MutableCourseAccumulator>,
            incoming: HitszCourseEntry,
        ) {
            val key = listOf(
                incoming.name.trim(),
                incoming.dayOfWeek.toString(),
                incoming.beginPeriod.toString(),
                incoming.durationPeriods.toString(),
                incoming.teacher.orEmpty().trim(),
                incoming.classroom.orEmpty().trim(),
            ).joinToString("|")
            val existing = target[key]
            if (existing == null) {
                target[key] = MutableCourseAccumulator(
                    code = incoming.code,
                    name = incoming.name,
                    teacher = incoming.teacher,
                    classroom = incoming.classroom,
                    dayOfWeek = incoming.dayOfWeek,
                    beginPeriod = incoming.beginPeriod,
                    durationPeriods = incoming.durationPeriods,
                    weeks = incoming.weeks.toMutableSet(),
                )
            } else {
                existing.weeks.addAll(incoming.weeks)
                if (existing.code.isBlank() && incoming.code.isNotBlank()) {
                    existing.code = incoming.code
                }
            }
        }

        private fun parseKcxxItem(kc: JsonObject, defaultWeekHint: Int? = null): HitszCourseEntry? {
            val dow = kc.optInt("XQJ", kc.optInt("xqj", -1))
            val ksjc = kc.optInt("KSJC", kc.optInt("ksjc", -1))
            val jsjc = kc.optInt("JSJC", kc.optInt("jsjc", -1))
            if (dow !in 1..7 || ksjc <= 0) return null

            val kbxx = kc.optStringFirst("KBXX", "kbxx").orEmpty()
            val name = kc.optStringFirst("KCMC", "kcmc")
                ?.takeIf { it.isNotBlank() }
                ?: kbxx.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            if (name.isBlank()) return null

            val code = kc.optStringFirst("KCDM", "kcdm").orEmpty()
            val classroom = kc.optStringFirst("JXCDMC", "jxcdmc", "CDMC", "cdmc")
                ?.takeIf { it.isNotBlank() }
                ?: extractClassroomFromKbxx(kbxx)
            val teacher = kc.optStringFirst("SKJS", "skjs", "JSXM", "jsxm", "RKJS", "rkjs")
                ?.takeIf { it.isNotBlank() }
                ?: extractTeacherFromKbxx(name, kbxx)
            val zcRaw = kc.optStringFirst("ZC", "zc", "ZCM", "zcm").orEmpty()
            val weekHint = defaultWeekHint ?: kc.optInt("WEEK", -1).takeIf { it > 0 }
            val weeks = parseWeeks(zcRaw, kbxx).ifEmpty {
                if (weekHint != null) listOf(weekHint) else listOf(1)
            }
            val duration = if (jsjc >= ksjc) jsjc - ksjc + 1 else 1
            return HitszCourseEntry(
                code = code,
                name = name,
                teacher = teacher,
                classroom = classroom,
                dayOfWeek = dow,
                beginPeriod = ksjc,
                durationPeriods = duration,
                weeks = weeks,
            )
        }

        private fun extractStartDateFromRqList(rqList: JsonArray?): LocalDate? {
            if (rqList == null) return null
            for (elem in rqList) {
                if (!elem.isJsonObject) continue
                val rq = elem.asJsonObject.optStringFirst("RQ", "rq") ?: continue
                parseLocalDateOrNull(rq)?.let { return it }
            }
            return null
        }

        internal fun parseWeeks(zcRaw: String, textHint: String = ""): List<Int> =
            HitszWireFormat.parseWeeks(zcRaw, textHint)

        private fun extractClassroomFromKbxx(kbxx: String): String? {
            if (kbxx.isBlank()) return null
            val lines = kbxx.split('\n').map { it.trim() }.filter { it.isNotBlank() }
            val bracket = Regex("\\[([^\\]]+)]")
            for (line in lines.asReversed()) {
                val hit = bracket.find(line)?.groupValues?.getOrNull(1)?.trim()
                if (!hit.isNullOrBlank() && !hit.contains("周")) return hit
            }
            return null
        }

        private fun extractTeacherFromKbxx(courseName: String, kbxx: String): String? {
            val lines = kbxx.split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .filterNot { it.contains("[") && it.contains("]") }
                .filterNot { it.replace(" ", "") == courseName.replace(" ", "") }
            if (lines.isEmpty()) return null
            return lines.joinToString(" / ")
                .replace(Regex("^(教师|老师|Teacher)[:： ]*"), "")
                .trim()
                .takeIf { it.isNotEmpty() }
        }

        fun inferTermStartDate(term: HitszTerm): LocalDate {
            val years = Regex("(\\d{4})").findAll(term.yearCode).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
            val startYear = years.firstOrNull() ?: LocalDate.now().year
            val nextYear = years.getOrNull(1) ?: (startYear + 1)
            val anchor = when (term.termCode.trim()) {
                "1" -> LocalDate.of(startYear, 9, 1)
                "2" -> LocalDate.of(nextYear, 2, 24)
                "3" -> LocalDate.of(nextYear, 7, 1)
                else -> LocalDate.of(startYear, 9, 1)
            }
            return normalizeToMonday(anchor)
        }

        fun normalizeToMonday(date: LocalDate): LocalDate =
            date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        private fun parseLocalDateOrNull(raw: String): LocalDate? {
            val cleaned = raw.trim().take(10)
            return runCatching { LocalDate.parse(cleaned) }.getOrNull()
        }

        private fun parseJsonElement(raw: String) = HitszWireFormat.parseJsonElement(raw)

        private fun extractArray(root: JsonElement) = HitszWireFormat.extractArray(root)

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

        private fun JsonObject.optInt(key: String, default: Int): Int {
            val elem = get(key) ?: return default
            if (elem.isJsonNull || !elem.isJsonPrimitive) return default
            return runCatching { elem.asInt }.getOrElse {
                runCatching { elem.asString.trim().toInt() }.getOrDefault(default)
            }
        }
    }
}
