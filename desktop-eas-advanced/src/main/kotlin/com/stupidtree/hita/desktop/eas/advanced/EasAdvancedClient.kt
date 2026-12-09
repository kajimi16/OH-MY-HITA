package com.stupidtree.hita.desktop.eas.advanced

import com.google.gson.JsonObject
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.PluginHttpSupport
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optStringFirst
import java.net.http.HttpClient
import java.time.Duration

data class WebCallResult<T>(
    val value: T,
    val session: EasWebSession,
)

data class MobileCallResult<T>(
    val value: T,
    val session: EasMobileSession,
)

data class LimsScheduleResult(
    val termInfo: LimsTermInfo,
    val sessions: List<LimsLabSession>,
    val excludedTheoryCount: Int,
    val excludedExamCount: Int,
    val session: LimsSession,
)

/**
 * 纯 JVM 深圳教务进阶与实验中心 LIMS HTTP 客户端。
 *
 * - Web 教务会话与 Mobile Bearer 会话严格隔离，绝不将 Web `SESSION` 发往 `/app/...`。
 * - 默认禁用自动重定向（`Redirect.NEVER`），精确捕捉 302 跳转 CAS 的会话过期。
 * - 解析 LIMS 二维数组时严禁访问第 `[14]` 列（同班学生学号列表）。
 */
class EasAdvancedClient(
    internal val httpClient: HttpClient = PluginHttpSupport.buildNoRedirectClient(Duration.ofSeconds(12)),
    internal val requestTimeout: Duration = Duration.ofSeconds(15),
    private val limsReadTimeout: Duration = Duration.ofSeconds(40),
    internal val extraAllowedHosts: Set<String> = emptySet(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    internal data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
        val rotatedCookies: Map<String, String>,
    )

    // ---- Web Auth & Terms ----

    fun verifyWebSession(session: EasWebSession): WebCallResult<EasStudentProfile> {
        var resp = postWebForm(session, PATH_USER_INFO, emptyMap())
        var updated = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 404) {
            resp = postWebForm(updated, PATH_USER_ME, emptyMap())
            updated = updated.withRotatedCookies(resp.rotatedCookies)
        }
        ensureAuthenticatedResponse(resp, isWeb = true)
        val profile = parseStudentProfile(resp.body)
        return WebCallResult(
            value = profile,
            session = updated.copy(verifiedAtMillis = clockMillis(), profile = profile),
        )
    }

    fun fetchWebTerms(session: EasWebSession): WebCallResult<List<EasTerm>> {
        var resp = postWebForm(session, PATH_WEB_TERM_LIST, emptyMap(), refererPath = "/authentication/main")
        var updated = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 404) {
            resp = postWebForm(updated, PATH_WEB_TERM_FALLBACK, emptyMap(), refererPath = "/Xsxk/query/1")
            updated = updated.withRotatedCookies(resp.rotatedCookies)
        }
        ensureAuthenticatedResponse(resp, isWeb = true)
        val terms = parseTerms(resp.body)
        if (terms.isEmpty()) {
            throw EasAdvancedException.Protocol("教务未返回任何学年学期数据")
        }
        return WebCallResult(terms, updated)
    }

    // ---- Mobile Auth & Terms ----

    fun loginMobileWithCredentials(
        username: String,
        password: String,
        mobileBaseUrl: String = HitszEasPolicy.MOBILE_BASE_URL,
    ): MobileCallResult<EasStudentProfile> {
        val cleanUser = username.trim()
        require(cleanUser.isNotEmpty() && password.isNotEmpty()) { "请输入学号和密码" }
        val baseUrl = mobileBaseUrl.trimEnd('/')
        if (!HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("不允许访问非深圳教务白名单地址")
        }

        val sessionCookies = LinkedHashMap<String, String>()
        val rsaResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RSA_INIT",
            body = "",
            contentType = EAS_FORM_CONTENT_TYPE,
            headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to "01", "_lang" to "cn"),
            cookies = sessionCookies,
        )
        sessionCookies.putAll(rsaResp.rotatedCookies)

        val raskeyResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RASKEY",
            body = "",
            contentType = EAS_FORM_CONTENT_TYPE,
            headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to "06", "_lang" to "cn"),
            cookies = sessionCookies,
        )
        sessionCookies.putAll(raskeyResp.rotatedCookies)

        val rsaKeys = parseRsaPublicKeys(raskeyResp.body)
        val roleCodes = listOf("06", "01")
        var lastMessage: String? = null

        fun tryLdap(role: String, rawPass: String): MobileCallResult<EasStudentProfile>? {
            val resp = sendRawMobilePost(
                url = "$baseUrl$PATH_MOBILE_LDAP",
                body = PluginHttpSupport.encodeForm(mapOf("username" to cleanUser, "password" to rawPass)),
                contentType = EAS_FORM_CONTENT_TYPE,
                headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to role, "_lang" to "cn"),
                cookies = sessionCookies,
            )
            sessionCookies.putAll(resp.rotatedCookies)
            val root = JsonCompat.parseObject(resp.body) ?: return null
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
            val profile = EasStudentProfile(
                displayName = displayName,
                maskedStudentId = HitszCookieSanitizer.maskStudentId(stuId),
                studentIdForQuery = stuId,
                school = dataObj?.optStringFirst("bmmc"),
                studentType = studentType,
                studentTypeCode = if (pylx.startsWith("2") || pylx == "02") "2" else "1",
            )
            val session = EasMobileSession(
                baseUrl = baseUrl,
                accessToken = accessToken,
                cookies = LinkedHashMap(sessionCookies),
                verifiedAtMillis = clockMillis(),
                profile = profile,
            )
            return MobileCallResult(profile, session)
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
        throw EasAdvancedException.SessionExpired(lastMessage ?: "学号或密码错误，请重试")
    }

    fun fetchMobileTerms(session: EasMobileSession): MobileCallResult<List<EasTerm>> {
        val resp = postMobileForm(session, PATH_MOBILE_TERM_LIST, emptyMap(), roleCode = "06")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = false)
        val terms = parseTerms(resp.body)
        if (terms.isEmpty()) {
            throw EasAdvancedException.SessionExpired("移动教务登录状态已失效，请重新登录")
        }
        return MobileCallResult(terms, updated.copy(verifiedAtMillis = clockMillis()))
    }

    // ---- Exams (Web + Mobile) ----

    fun fetchWebExams(
        session: EasWebSession,
        term: EasTerm,
        studentTypeCode: String = session.profile?.studentTypeCode ?: "1",
    ): WebCallResult<List<EasExamItem>> {
        val form = linkedMapOf(
            "pxn" to term.yearCode,
            "pxq" to term.termCode,
            "pageNum" to "1",
            "pageSize" to "100",
        )
        if (studentTypeCode == "2") {
            form["ppylx"] = "2"
        }
        val resp = postWebForm(session, PATH_WEB_EXAMS, form, refererPath = "/kscxtj/queryXsksByxh")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseExams(resp.body, defaultTermKey = term.termKey, source = "Web"), updated)
    }

    fun fetchMobileExams(
        session: EasMobileSession,
        term: EasTerm,
    ): MobileCallResult<List<EasExamItem>> {
        val json = JsonObject().apply {
            addProperty("type", "json")
            addProperty("xn", term.yearCode)
            addProperty("xq", term.termCode)
            addProperty("kssjddm", "")
            addProperty("kcdmorkcmc", "")
            addProperty("pageNum", 1)
            addProperty("pageSize", 100)
        }.toString()
        val (resp, updated) = postMobileJsonWithRoleFallback(session, PATH_MOBILE_EXAMS, json, "06", "01")
        ensureAuthenticatedResponse(resp, isWeb = false)
        return MobileCallResult(parseExams(resp.body, defaultTermKey = term.termKey, source = "Mobile"), updated)
    }

    // ---- Lab LIMS (lab.hitsz.edu.cn) ----

    fun fetchLimsSchedule(
        session: LimsSession,
        termIdOverride: String? = null,
    ): LimsScheduleResult {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!HitszEasPolicy.isAllowedLabUrl(baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("不允许访问非实验中心白名单地址")
        }
        val infoResp = sendGet(
            url = "$baseUrl$PATH_LIMS_INFO",
            cookies = session.cookies,
            accept = "text/html,application/xhtml+xml,*/*",
            referer = null,
            extraHeaders = emptyMap(),
            timeout = requestTimeout,
        )
        var updated = session.withRotatedCookies(infoResp.rotatedCookies)
        ensureAuthenticatedResponse(infoResp, isWeb = true)
        val html = infoResp.body
        if (!html.contains("termId", ignoreCase = true) && !html.contains("myScheduleInfoAjax", ignoreCase = true)) {
            if (HitszEasPolicy.looksLikeLoginHtml(html) ||
                html.contains("/webapp/login", ignoreCase = true) ||
                html.contains("j_username", ignoreCase = true)
            ) {
                throw EasAdvancedException.SessionExpired("实验中心 LIMS 会话已过期，请重新登录")
            }
        }
        val parsedMeta = parseLimsHtmlMetadata(html)
        val resolvedTermId = termIdOverride?.trim()?.takeIf { it.isNotEmpty() } ?: parsedMeta.termId
        if (resolvedTermId.isBlank()) {
            throw EasAdvancedException.Protocol("未在实验中心页面中解析到 termId")
        }

        val ajaxUrl = "$baseUrl$PATH_LIMS_AJAX?termId=${easUrlEncode(resolvedTermId)}&week="
        val ajaxResp = sendGet(
            url = ajaxUrl,
            cookies = updated.cookies,
            accept = "application/json, text/javascript, */*; q=0.01",
            referer = "$baseUrl$PATH_LIMS_INFO",
            extraHeaders = mapOf("X-Requested-With" to "XMLHttpRequest"),
            timeout = limsReadTimeout,
        )
        updated = updated.withRotatedCookies(ajaxResp.rotatedCookies)
        ensureAuthenticatedResponse(ajaxResp, isWeb = true)
        val parsed = parseLimsScheduleArray(ajaxResp.body)
        val termInfo = parsedMeta.copy(termId = resolvedTermId)
        val refreshedSession = updated.copy(
            verifiedAtMillis = clockMillis(),
            termId = termInfo.termId,
            termName = termInfo.termName,
            currentWeek = termInfo.currentWeek,
        )
        return LimsScheduleResult(
            termInfo = termInfo,
            sessions = parsed.sessions,
            excludedTheoryCount = parsed.excludedTheoryCount,
            excludedExamCount = parsed.excludedExamCount,
            session = refreshedSession,
        )
    }

    companion object {
        const val PATH_USER_INFO = "/UserManager/queryxsxx"
        const val PATH_USER_ME = "/user/me"
        const val PATH_WEB_TERM_LIST = "/component/queryxnxqdata"
        const val PATH_WEB_TERM_FALLBACK = "/component/queryXnxq"
        const val PATH_WEB_EXAMS = "/kscxtj/queryXsksByxhList"

        const val PATH_CREDIT_GET_XS = "/cjgl/cjzhtjcx/cjcx/getXs"
        const val PATH_CREDIT_QUERY_FAH_MAIN = "/cjgl/cjzhtjcx/cjcx/queryfahHljdx"
        const val PATH_CREDIT_QUERY_FAH_FALLBACK = "/cjgl/cjzhtjcx/cjcx/queryfah"
        const val PATH_CREDIT_BXKQK = "/cjgl/cjzhtjcx/cjcx/queryBxkqk?sf_request_type=ajax"
        const val PATH_CREDIT_XFLBYQ = "/cjgl/cjzhtjcx/cjcx/queryXflbyq1?sf_request_type=ajax"
        const val PATH_CREDIT_MKYQ = "/cjgl/cjzhtjcx/cjcx/queryMkyq?sf_request_type=ajax"
        const val PATH_CREDIT_FAKZKZ = "/cjgl/cjzhtjcx/cjcx/queryFaKzkc?sf_request_type=ajax"

        const val PATH_PLAN_CATALOG = "/faxq/query?sf_request_type=ajax"
        const val PATH_UNDERGRAD_PLAN_COURSES = "/Njpyfakc/queryList?sf_request_type=ajax"
        const val PATH_POSTGRAD_GROUP_TREE = "/Zdxpyfakz/queryKzTree?sf_request_type=ajax"
        const val PATH_POSTGRAD_GROUP_COURSES = "/Zdxpyfakz/queryFaKzkc?sf_request_type=ajax"

        const val PATH_CALENDAR_MONTHS = "/Xiaoli/queryMonthList"
        const val PATH_COURSE_CATALOG_SEARCH = "/kck/kcxxwh/queryKcxxwhList"
        const val PATH_SCHOOL_TASK_SEARCH = "/Xsxktz/queryRwxxcxList"
        const val PATH_LOTTERY_RESULTS = "/Xsxkcq/queryCqjgcxList"

        const val PATH_FAVORITES_LIST = "/component/queryShouCang"
        const val PATH_USER_MENUS = "/user/mk"
        const val PATH_FAVORITE_PIN = "/component/shouCang"
        const val PATH_FAVORITE_UNPIN = "/component/qxshouCang"

        const val PATH_SCHEDULE_CATEGORIES = "/component/queryrclbdata"
        const val PATH_SCHEDULE_LIST = "/component/queryrcxxlist"
        const val PATH_SCHEDULE_ADD = "/component/rcxxAdd"
        const val PATH_SCHEDULE_DELETE = "/component/rcxxdel"

        const val PATH_MOBILE_RSA_INIT = "/component/queryApplicationSetting/rsa"
        const val PATH_MOBILE_RASKEY = "/c_raskey"
        const val PATH_MOBILE_LDAP = "/authentication/ldap"
        const val PATH_MOBILE_TERM_LIST = "/app/commapp/queryxnxqlist"
        const val PATH_MOBILE_EXAMS = "/app/kscx/queryKsxxByXs"
        const val PATH_MOBILE_YXKC = "/app/Xsxk/queryYxkc?_lang=zh_CN"
        const val PATH_MOBILE_KXRW = "/app/Xsxk/queryKxrw?_lang=zh_CN"
        const val PATH_MOBILE_ADD_CART = "/app/Xsxk/addGouwuche?_lang=zh_CN"

        const val PATH_LIMS_INFO = "/hitszlims/schedule/myScheduleInfo"
        const val PATH_LIMS_AJAX = "/hitszlims/schedule/myScheduleInfoAjax"

        private const val MOBILE_BASIC_AUTH = "Basic aW5jb246MTIzNDU="
    }
}
