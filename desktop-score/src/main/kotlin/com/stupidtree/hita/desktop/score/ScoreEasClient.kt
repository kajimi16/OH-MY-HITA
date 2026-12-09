package com.stupidtree.hita.desktop.score

import com.google.gson.JsonObject
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.PluginHttpSupport
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optStringFirst
import java.net.http.HttpClient
import java.time.Duration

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
 * - 基于 [PluginHttpSupport] 与 `java.net.http.HttpClient` 实现有界读取与无自动重定向；
 * - 严格按 [HitszEasPolicy] 校验域名白名单与 [HitszCookieSanitizer] 校验 Cookie 合法性，绝不记录 Cookie 值。
 */
class ScoreEasClient(
    internal val httpClient: HttpClient = PluginHttpSupport.buildNoRedirectClient(Duration.ofSeconds(12)),
    internal val requestTimeout: Duration = Duration.ofSeconds(15),
    internal val extraAllowedHosts: Set<String> = emptySet(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {

    /** 通过移动教务 `mjw.hitsz.edu.cn/incoSpringBoot` 学号+密码登录并换取 Bearer Token。 */
    fun loginWithCredentials(
        username: String,
        password: String,
        mobileBaseUrl: String = HitszEasPolicy.MOBILE_BASE_URL,
    ): ScoreCallResult<ScoreStudentProfile> {
        val cleanUser = username.trim()
        require(cleanUser.isNotEmpty() && password.isNotEmpty()) { "请输入学号和密码" }
        val baseUrl = mobileBaseUrl.trimEnd('/')
        if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw ScoreException.Protocol("不允许访问非深圳教务白名单地址")
        }

        val sessionCookies = LinkedHashMap<String, String>()
        val rsaResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RSA_INIT",
            body = "",
            headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to "01", "_lang" to "cn"),
            cookies = sessionCookies,
        )
        sessionCookies.putAll(rsaResp.rotatedCookies)

        val raskeyResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RASKEY",
            body = "",
            headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to "06", "_lang" to "cn"),
            cookies = sessionCookies,
        )
        sessionCookies.putAll(raskeyResp.rotatedCookies)

        val rsaKeys = parseRsaPublicKeys(raskeyResp.body)
        val roleCodes = listOf("06", "01")
        var lastMessage: String? = null

        fun tryLdap(role: String, rawPass: String): ScoreCallResult<ScoreStudentProfile>? {
            val ldapResp = sendRawMobilePost(
                url = "$baseUrl$PATH_MOBILE_LDAP",
                body = PluginHttpSupport.encodeForm(mapOf("username" to cleanUser, "password" to rawPass)),
                headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to role, "_lang" to "cn"),
                cookies = sessionCookies,
            )
            sessionCookies.putAll(ldapResp.rotatedCookies)
            val root = JsonCompat.parseObject(ldapResp.body) ?: return null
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
                maskedStudentId = HitszCookieSanitizer.maskStudentId(stuId),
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
            if (HitszEasPolicy.looksLikeLoginHtml(resp.body)) return null
            extractOfficialSummary(resp.body)
        }.getOrNull()
    }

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

        fun parseStudentProfile(rawBody: String): ScoreStudentProfile = parseScoreStudentProfile(rawBody)

        fun parseTerms(rawBody: String): List<ScoreTerm> = parseScoreTerms(rawBody)

        fun parseScores(
            rawBody: String,
            defaultTermKey: String = "",
            defaultTermName: String = "",
        ): List<CourseScore> = parseScoreList(rawBody, defaultTermKey, defaultTermName)

        fun extractOfficialSummary(rawBody: String): OfficialScoreSummary? =
            parseOfficialScoreSummary(rawBody)

        fun parseImportedFixture(rawJson: String): ImportedScoreBundle =
            parseScoreImportedFixture(rawJson)

        fun demoDataset(): ImportedScoreBundle = buildScoreDemoDataset()
    }
}
