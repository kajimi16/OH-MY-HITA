package com.stupidtree.hita.desktop.eas.advanced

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
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val limsReadTimeout: Duration = Duration.ofSeconds(40),
    private val extraAllowedHosts: Set<String> = emptySet(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {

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
        mobileBaseUrl: String = EasAdvancedPolicy.MOBILE_BASE_URL,
    ): MobileCallResult<EasStudentProfile> {
        val cleanUser = username.trim()
        require(cleanUser.isNotEmpty() && password.isNotEmpty()) { "请输入学号和密码" }
        val baseUrl = mobileBaseUrl.trimEnd('/')
        if (!EasAdvancedPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("不允许访问非深圳教务白名单地址")
        }

        val sessionCookies = LinkedHashMap<String, String>()
        val rsaResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RSA_INIT",
            body = "",
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
            headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to "01", "_lang" to "cn"),
            cookies = sessionCookies,
        )
        sessionCookies.putAll(rsaResp.rotatedCookies)

        val raskeyResp = sendRawMobilePost(
            url = "$baseUrl$PATH_MOBILE_RASKEY",
            body = "",
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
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
                body = "username=${urlEncode(cleanUser)}&password=${urlEncode(rawPass)}",
                contentType = "application/x-www-form-urlencoded; charset=UTF-8",
                headers = mapOf("Authorization" to MOBILE_BASIC_AUTH, "rolecode" to role, "_lang" to "cn"),
                cookies = sessionCookies,
            )
            sessionCookies.putAll(resp.rotatedCookies)
            val root = parseJsonElement(resp.body)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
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
                maskedStudentId = EasAdvancedCookieSanitizer.maskStudentId(stuId),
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
        var resp = postMobileJson(session, PATH_MOBILE_EXAMS, json, roleCode = "06")
        var updated = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 401 || resp.statusCode == 403) {
            resp = postMobileJson(updated, PATH_MOBILE_EXAMS, json, roleCode = "01")
            updated = updated.withRotatedCookies(resp.rotatedCookies)
        }
        ensureAuthenticatedResponse(resp, isWeb = false)
        return MobileCallResult(parseExams(resp.body, defaultTermKey = term.termKey, source = "Mobile"), updated)
    }

    // ---- Credit Progress Audit ----

    fun fetchCreditProgress(
        session: EasWebSession,
        cutoffTermKey: String = "",
    ): WebCallResult<CreditProgressBundle> {
        var active = session
        var profile = active.profile ?: verifyWebSession(active).also { active = it.session }.value
        val stuQueryId = profile.studentIdForQuery?.takeIf { it.isNotBlank() } ?: profile.xjid.orEmpty()
        var xjid = profile.xjid.orEmpty()
        var nj = profile.grade.orEmpty()
        val pylx = profile.studentTypeCode.ifBlank { "1" }

        if (xjid.isBlank() && stuQueryId.isNotBlank()) {
            val xsResp = postWebJson(
                active,
                PATH_CREDIT_GET_XS,
                JsonObject().apply { addProperty("xjidorxh", stuQueryId) }.toString(),
                refererPath = "/cjgl/grcjcx/cjxqList",
            )
            active = active.withRotatedCookies(xsResp.rotatedCookies)
            if (xsResp.statusCode in 200..299 && !EasAdvancedPolicy.looksLikeLoginHtml(xsResp.body)) {
                val xsObj = extractPayloadObject(xsResp.body)
                xjid = xsObj?.optStringFirst("xjid", "XJID") ?: xjid
                nj = xsObj?.optStringFirst("nj", "NJ", "njdm", "NJDM") ?: nj
                profile = profile.copy(
                    xjid = xjid.ifBlank { profile.xjid },
                    grade = nj.ifBlank { profile.grade },
                    school = xsObj?.optStringFirst("yxmc", "YXMC") ?: profile.school,
                    major = xsObj?.optStringFirst("zymc", "ZYMC") ?: profile.major,
                )
                active = active.copy(profile = profile)
            }
        }

        val effectiveXjid = xjid.ifBlank { stuQueryId }
        val effectiveXh = stuQueryId.ifBlank { effectiveXjid }

        var fah = ""
        if (effectiveXh.isNotBlank()) {
            val fahForm = linkedMapOf("xh" to effectiveXh, "pylx" to pylx, "falxdm" to "1")
            var fahResp = postWebForm(active, PATH_CREDIT_QUERY_FAH_MAIN, fahForm, refererPath = "/cjgl/grcjcx/cjxqList")
            active = active.withRotatedCookies(fahResp.rotatedCookies)
            if (fahResp.statusCode == 404 || fahResp.statusCode >= 500) {
                fahResp = postWebForm(active, PATH_CREDIT_QUERY_FAH_FALLBACK, fahForm, refererPath = "/cjgl/grcjcx/cjxqList")
                active = active.withRotatedCookies(fahResp.rotatedCookies)
            }
            if (fahResp.statusCode in 200..299 && !EasAdvancedPolicy.looksLikeLoginHtml(fahResp.body)) {
                val fahObj = extractPayloadObject(fahResp.body)
                fah = fahObj?.optStringFirst("FAH", "fah", "PYFADM", "pyfadm").orEmpty()
            }
        }

        val bxkPayload = JsonObject().apply {
            addProperty("xjid", effectiveXjid)
            add("zyfxdm", null)
            addProperty("pylx", pylx)
            addProperty("fah", fah)
            addProperty("xh", effectiveXh)
            addProperty("nj", nj)
            addProperty("jzxnxq", cutoffTermKey)
        }.toString()
        val bxkResp = postWebJson(active, PATH_CREDIT_BXKQK, bxkPayload, refererPath = "/cjgl/grcjcx/cjxqList")
        active = active.withRotatedCookies(bxkResp.rotatedCookies)
        ensureAuthenticatedResponse(bxkResp, isWeb = true)

        val xflbPayload = JsonObject().apply {
            addProperty("xjid", effectiveXjid)
            add("zyfxdm", null)
            addProperty("pylx", pylx)
            addProperty("fah", fah)
            addProperty("current", 1)
            addProperty("pageSize", 100)
        }.toString()
        val xflbResp = postWebJson(active, PATH_CREDIT_XFLBYQ, xflbPayload, refererPath = "/cjgl/grcjcx/cjxqList")
        active = active.withRotatedCookies(xflbResp.rotatedCookies)
        ensureAuthenticatedResponse(xflbResp, isWeb = true)

        val mkPayload = JsonObject().apply {
            addProperty("xjid", effectiveXjid)
            add("zyfxdm", null)
            addProperty("pylx", pylx)
            addProperty("fah", fah)
        }.toString()
        val mkResp = postWebJson(active, PATH_CREDIT_MKYQ, mkPayload, refererPath = "/cjgl/grcjcx/cjxqList")
        active = active.withRotatedCookies(mkResp.rotatedCookies)
        ensureAuthenticatedResponse(mkResp, isWeb = true)

        val bundle = parseCreditProgress(
            bxkRaw = bxkResp.body,
            xflbRaw = xflbResp.body,
            mkRaw = mkResp.body,
            planCode = fah,
        )
        return WebCallResult(bundle, active)
    }

    fun fetchCreditModuleCourses(
        session: EasWebSession,
        moduleId: String,
        moduleName: String,
        planCode: String,
    ): WebCallResult<List<CreditPlanCourseItem>> {
        val profile = session.profile
        val payload = JsonObject().apply {
            addProperty("kzid", moduleId)
            addProperty("kzlx", "0")
            addProperty("kzmc", moduleName)
            addProperty("xjid", profile?.xjid ?: profile?.studentIdForQuery.orEmpty())
            addProperty("nj", profile?.grade.orEmpty())
            addProperty("pylx", profile?.studentTypeCode ?: "1")
            addProperty("fah", planCode)
            add("zyfxdm", null)
        }.toString()
        val resp = postWebJson(session, PATH_CREDIT_FAKZKZ, payload, refererPath = "/cjgl/grcjcx/cjxqList")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseCreditModuleCourses(resp.body), updated)
    }

    // ---- Curriculum Plan ----

    fun fetchCurriculumPlans(
        session: EasWebSession,
        isPostgraduate: Boolean = false,
        grade: String = "",
        version: String = "",
    ): WebCallResult<List<CurriculumPlanSummary>> {
        val form = linkedMapOf(
            "sf_request_type" to "ajax",
            "falx" to if (isPostgraduate) "2" else "3",
            "pylb" to if (isPostgraduate) "2" else "1",
            "njdm" to grade,
            "bbh" to version,
            "pageNum" to "1",
            "pageSize" to "200",
        )
        val resp = postWebForm(session, PATH_PLAN_CATALOG, form, refererPath = "/faxq/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseCurriculumPlans(resp.body, isPostgraduate), updated)
    }

    fun fetchUndergradPlanCourses(
        session: EasWebSession,
        fah: String,
        bgid: String,
    ): WebCallResult<List<CurriculumCourseItem>> {
        val form = linkedMapOf(
            "pylx" to "1",
            "pylb" to "1",
            "fah" to fah,
            "bgid" to bgid,
            "pageNum" to "1",
            "pageSize" to "500",
        )
        val resp = postWebForm(session, PATH_UNDERGRAD_PLAN_COURSES, form, refererPath = "/faxq/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseCurriculumCourses(resp.body), updated)
    }

    fun fetchPostgradGroupTree(
        session: EasWebSession,
        fah: String,
        bgid: String,
    ): WebCallResult<List<PostgradCourseGroup>> {
        val form = linkedMapOf(
            "fah" to fah,
            "bgid" to bgid,
            "pylb" to "2",
            "sfcx" to "",
        )
        val resp = postWebForm(session, PATH_POSTGRAD_GROUP_TREE, form, refererPath = "/faxq/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parsePostgradGroups(resp.body), updated)
    }

    fun fetchPostgradGroupCourses(
        session: EasWebSession,
        fah: String,
        bgid: String,
        kzid: String,
        zyfx: String = "",
    ): WebCallResult<List<CurriculumCourseItem>> {
        val form = linkedMapOf(
            "pylx" to "2",
            "pylb" to "2",
            "fah" to fah,
            "bgid" to bgid,
            "kzid" to kzid,
            "zyfx" to zyfx,
            "pageNum" to "1",
            "pageSize" to "500",
        )
        val resp = postWebForm(session, PATH_POSTGRAD_GROUP_COURSES, form, refererPath = "/faxq/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseCurriculumCourses(resp.body), updated)
    }

    // ---- Academic Calendar & School-wide Search ----

    fun fetchAcademicCalendar(
        session: EasWebSession,
        yearCode: String,
        termCode: String,
    ): WebCallResult<List<CalendarMonth>> {
        val form = linkedMapOf("xn" to yearCode, "xq" to termCode)
        val resp = postWebForm(session, PATH_CALENDAR_MONTHS, form, refererPath = "/Xiaoli/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseCalendarMonths(resp.body), updated)
    }

    fun searchCourseCatalog(
        session: EasWebSession,
        keyword: String,
        pageNum: Int = 1,
        pageSize: Int = 50,
    ): WebCallResult<List<CatalogCourseItem>> {
        val form = linkedMapOf(
            "kcdmorkcmc" to keyword.trim(),
            "kcmc" to keyword.trim(),
            "pageNum" to pageNum.toString(),
            "pageSize" to pageSize.toString(),
        )
        val resp = postWebForm(session, PATH_COURSE_CATALOG_SEARCH, form, refererPath = "/kck/kcxxwh/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseCatalogCourses(resp.body), updated)
    }

    fun searchSchoolTasks(
        session: EasWebSession,
        term: EasTerm,
        level: String = "1",
        keyword: String = "",
        pageNum: Int = 1,
        pageSize: Int = 50,
    ): WebCallResult<List<SchoolTaskItem>> {
        val form = linkedMapOf(
            "p_xn" to term.yearCode,
            "p_xq" to term.termCode,
            "p_xnxq" to term.compactTermKey,
            "mxpylx" to level,
            "p_chaxunpylx" to level,
            "p_gjz" to keyword.trim(),
            "pageNum" to pageNum.toString(),
            "pageSize" to pageSize.toString(),
        )
        val resp = postWebForm(session, PATH_SCHOOL_TASK_SEARCH, form, refererPath = "/Xsxktz/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseSchoolTasks(resp.body), updated)
    }

    fun fetchLotteryResults(
        session: EasWebSession,
        term: EasTerm,
        pageNum: Int = 1,
        pageSize: Int = 100,
    ): WebCallResult<List<LotteryResultItem>> {
        val form = linkedMapOf(
            "p_xn" to term.yearCode,
            "p_xq" to term.termCode,
            "p_xnxq" to term.compactTermKey,
            "pageNum" to pageNum.toString(),
            "pageSize" to pageSize.toString(),
        )
        val resp = postWebForm(session, PATH_LOTTERY_RESULTS, form, refererPath = "/Xsxkcq/query")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseLotteryResults(resp.body), updated)
    }

    // ---- Web Favorites & Personal Schedule (Read + Gated Write) ----

    fun fetchFavorites(session: EasWebSession): WebCallResult<List<EasFavoriteItem>> {
        val resp = postWebForm(session, PATH_FAVORITES_LIST, emptyMap(), refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseFavorites(resp.body), updated)
    }

    fun fetchTopMenus(session: EasWebSession): WebCallResult<List<EasMenuNode>> {
        val resp = postWebForm(session, PATH_USER_MENUS, emptyMap(), refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseMenuNodes(resp.body), updated)
    }

    fun pinFavorite(session: EasWebSession, qxdm: String): WebCallResult<String> {
        val resp = postWebForm(session, PATH_FAVORITE_PIN, mapOf("qxdm" to qxdm), refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseSimpleMessage(resp.body) ?: "已添加到首页收藏", updated)
    }

    fun unpinFavorite(session: EasWebSession, qxdm: String): WebCallResult<String> {
        val resp = postWebForm(session, PATH_FAVORITE_UNPIN, mapOf("qxdm" to qxdm), refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseSimpleMessage(resp.body) ?: "已取消首页收藏", updated)
    }

    fun fetchScheduleCategories(session: EasWebSession): WebCallResult<List<EasScheduleCategory>> {
        val resp = postWebForm(session, PATH_SCHEDULE_CATEGORIES, emptyMap(), refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseScheduleCategories(resp.body), updated)
    }

    fun fetchPersonalSchedules(session: EasWebSession): WebCallResult<List<EasScheduleItem>> {
        val resp = postWebForm(session, PATH_SCHEDULE_LIST, emptyMap(), refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult(parseScheduleItems(resp.body), updated)
    }

    fun addPersonalSchedule(
        session: EasWebSession,
        title: String,
        content: String,
        timeText: String,
        categoryCode: String = "04",
    ): WebCallResult<String> {
        val form = linkedMapOf(
            "bt" to title.trim(),
            "nr" to content.trim(),
            "sj" to timeText.trim(),
            "lb" to categoryCode.ifBlank { "04" },
            "sfxs" to "1",
        )
        val resp = postWebForm(session, PATH_SCHEDULE_ADD, form, refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        val obj = parseJsonElement(resp.body)?.takeIf { it.isJsonObject }?.asJsonObject
        val jg = obj?.optStringFirst("jg", "JG")
        if (jg == "-1") {
            throw EasAdvancedException.Protocol(obj.optStringFirst("msg", "message") ?: "新增个人日程失败")
        }
        return WebCallResult("已新增个人日程：$title", updated)
    }

    fun deletePersonalSchedule(session: EasWebSession, id: String): WebCallResult<String> {
        val resp = postWebForm(session, PATH_SCHEDULE_DELETE, mapOf("id" to id), refererPath = "/authentication/main")
        val updated = session.withRotatedCookies(resp.rotatedCookies)
        ensureAuthenticatedResponse(resp, isWeb = true)
        return WebCallResult("已删除个人日程", updated)
    }

    // ---- Mobile Selection Cart (mjw Bearer) ----

    fun fetchMobileEnrolledCourses(
        session: EasMobileSession,
        term: EasTerm,
        selectionModeCode: String = "yixuan",
    ): MobileCallResult<List<MobileEnrolledCourse>> {
        val pylx = session.profile?.studentTypeCode ?: "1"
        val json = JsonObject().apply {
            addProperty("RoleCode", "01")
            addProperty("p_pylx", pylx)
            addProperty("p_xn", term.yearCode)
            addProperty("p_xq", term.termCode)
            addProperty("p_xnxq", term.compactTermKey)
            addProperty("p_gjz", "")
            addProperty("p_kc_gjz", "")
            addProperty("p_xkfsdm", selectionModeCode)
        }.toString()
        var resp = postMobileJson(session, PATH_MOBILE_YXKC, json, roleCode = "01")
        var updated = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 401 || resp.statusCode == 403) {
            resp = postMobileJson(updated, PATH_MOBILE_YXKC, json, roleCode = "06")
            updated = updated.withRotatedCookies(resp.rotatedCookies)
        }
        ensureAuthenticatedResponse(resp, isWeb = false)
        return MobileCallResult(parseMobileEnrolledCourses(resp.body), updated)
    }

    fun fetchMobileSelectableCourses(
        session: EasMobileSession,
        term: EasTerm,
        keyword: String = "",
        selectionModeCode: String = "bx-b-b",
        pageNum: Int = 1,
        pageSize: Int = 30,
    ): MobileCallResult<List<MobileSelectableCourse>> {
        val pylx = session.profile?.studentTypeCode ?: "1"
        val json = JsonObject().apply {
            addProperty("RoleCode", "01")
            addProperty("p_pylx", pylx)
            addProperty("p_xn", term.yearCode)
            addProperty("p_xq", term.termCode)
            addProperty("p_xnxq", term.compactTermKey)
            addProperty("p_gjz", keyword.trim())
            addProperty("p_kc_gjz", keyword.trim())
            addProperty("p_xkfsdm", selectionModeCode)
            addProperty("pageNum", pageNum)
            addProperty("pageSize", pageSize)
        }.toString()
        var resp = postMobileJson(session, PATH_MOBILE_KXRW, json, roleCode = "01")
        var updated = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 401 || resp.statusCode == 403) {
            resp = postMobileJson(updated, PATH_MOBILE_KXRW, json, roleCode = "06")
            updated = updated.withRotatedCookies(resp.rotatedCookies)
        }
        ensureAuthenticatedResponse(resp, isWeb = false)
        return MobileCallResult(parseMobileSelectableCourses(resp.body), updated)
    }

    fun addMobileToSelectionCart(
        session: EasMobileSession,
        term: EasTerm,
        courseTaskId: String,
        selectionModeCode: String = "bx-b-b",
    ): MobileCallResult<String> {
        val pylx = session.profile?.studentTypeCode ?: "1"
        val json = JsonObject().apply {
            addProperty("RoleCode", "01")
            addProperty("p_pylx", pylx)
            addProperty("p_xn", term.yearCode)
            addProperty("p_xq", term.termCode)
            addProperty("p_xkfsdm", selectionModeCode)
            addProperty("p_xktjz", "rwtjzyx")
            addProperty("p_id", courseTaskId)
        }.toString()
        var resp = postMobileJson(session, PATH_MOBILE_ADD_CART, json, roleCode = "01")
        var updated = session.withRotatedCookies(resp.rotatedCookies)
        if (resp.statusCode == 401 || resp.statusCode == 403) {
            resp = postMobileJson(updated, PATH_MOBILE_ADD_CART, json, roleCode = "06")
            updated = updated.withRotatedCookies(resp.rotatedCookies)
        }
        ensureAuthenticatedResponse(resp, isWeb = false)
        val root = parseJsonElement(resp.body)?.takeIf { it.isJsonObject }?.asJsonObject
        val content = root?.optObject("content") ?: root
        val jg = content?.optStringFirst("jg", "JG")
        val msg = content?.optStringFirst("message", "msg") ?: root?.optStringFirst("msg")
        if (jg == "-1") {
            throw EasAdvancedException.Protocol(msg ?: "加入选课车失败（jg=-1）")
        }
        return MobileCallResult(msg ?: "已加入选课车", updated)
    }

    // ---- Lab LIMS (lab.hitsz.edu.cn) ----

    fun fetchLimsSchedule(
        session: LimsSession,
        termIdOverride: String? = null,
    ): LimsScheduleResult {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!EasAdvancedPolicy.isAllowedLabUrl(baseUrl, extraAllowedHosts)) {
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
            if (EasAdvancedPolicy.looksLikeLoginHtml(html) ||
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

        val ajaxUrl = "$baseUrl$PATH_LIMS_AJAX?termId=${urlEncode(resolvedTermId)}&week="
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

    // ---- HTTP helpers ----

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
        val rotatedCookies: Map<String, String>,
    )

    private fun postWebForm(
        session: EasWebSession,
        path: String,
        form: Map<String, String>,
        refererPath: String = "/authentication/main",
    ): RawResponse {
        val formBody = form.entries.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        return sendWebPost(session, path, formBody, "application/x-www-form-urlencoded; charset=UTF-8", refererPath)
    }

    private fun postWebJson(
        session: EasWebSession,
        path: String,
        jsonBody: String,
        refererPath: String,
    ): RawResponse = sendWebPost(session, path, jsonBody, "application/json; charset=UTF-8", refererPath)

    private fun sendWebPost(
        session: EasWebSession,
        path: String,
        body: String,
        contentType: String,
        refererPath: String,
    ): RawResponse {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!EasAdvancedPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("不允许访问非深圳教务白名单地址")
        }
        val cookieHeader = EasAdvancedCookieSanitizer.toHeaderValue(session.cookies, requireEasKeys = true)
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
            .header("User-Agent", DESKTOP_USER_AGENT)
            .POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8))
            .build()
        return executeRaw(request)
    }

    private fun postMobileForm(
        session: EasMobileSession,
        path: String,
        form: Map<String, String>,
        roleCode: String,
    ): RawResponse {
        val formBody = form.entries.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        return sendMobilePost(session, path, formBody, "application/x-www-form-urlencoded; charset=UTF-8", roleCode)
    }

    private fun postMobileJson(
        session: EasMobileSession,
        path: String,
        jsonBody: String,
        roleCode: String,
    ): RawResponse = sendMobilePost(session, path, jsonBody, "application/json; charset=UTF-8", roleCode)

    private fun sendMobilePost(
        session: EasMobileSession,
        path: String,
        body: String,
        contentType: String,
        roleCode: String,
    ): RawResponse {
        val baseUrl = session.baseUrl.trimEnd('/')
        if (!EasAdvancedPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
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
            .header("User-Agent", MOBILE_USER_AGENT)
        val cookieStr = session.cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .joinToString("; ") { (k, v) -> "$k=$v" }
        if (cookieStr.isNotEmpty()) {
            builder.header("Cookie", cookieStr)
        }
        return executeRaw(builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build())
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
        for ((k, v) in headers) builder.header(k, v)
        val cookieStr = cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .joinToString("; ") { (k, v) -> "$k=$v" }
        if (cookieStr.isNotEmpty()) builder.header("Cookie", cookieStr)
        return executeRaw(builder.POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8)).build())
    }

    private fun sendGet(
        url: String,
        cookies: Map<String, String>,
        accept: String,
        referer: String?,
        extraHeaders: Map<String, String>,
        timeout: Duration,
    ): RawResponse {
        val cookieHeader = EasAdvancedCookieSanitizer.toHeaderValue(cookies, requireEasKeys = false)
        val builder = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(timeout)
            .header("Accept", accept)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Cookie", cookieHeader)
            .header("User-Agent", DESKTOP_USER_AGENT)
        if (!referer.isNullOrBlank()) {
            builder.header("Referer", referer)
        }
        for ((k, v) in extraHeaders) {
            builder.header(k, v)
        }
        return executeRaw(builder.GET().build())
    }

    private fun executeRaw(request: HttpRequest): RawResponse {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw EasAdvancedException.Network("请求已取消", e)
        } catch (e: IOException) {
            throw EasAdvancedException.Network("网络连接失败，请检查校园网或代理：${e.message ?: e.javaClass.simpleName}", e)
        } catch (e: Exception) {
            throw EasAdvancedException.Network("请求接口失败：${e.javaClass.simpleName}", e)
        }
        val rotated = EasAdvancedCookieSanitizer.parseSetCookieHeaders(response.headers().allValues("Set-Cookie"))
        val location = response.headers().firstValue("Location").orElse(null)
        return RawResponse(
            statusCode = response.statusCode(),
            location = location,
            body = response.body().orEmpty(),
            rotatedCookies = rotated,
        )
    }

    private fun ensureAuthenticatedResponse(resp: RawResponse, isWeb: Boolean) {
        if (resp.statusCode == 401 || resp.statusCode == 403) {
            throw EasAdvancedException.SessionExpired("会话已过期（HTTP ${resp.statusCode}），请重新登录")
        }
        if (resp.statusCode in REDIRECT_CODES) {
            val hint = if (EasAdvancedPolicy.isLoginRedirectLocation(resp.location)) {
                "服务器重定向至统一身份认证"
            } else {
                "服务器返回重定向（HTTP ${resp.statusCode}）"
            }
            throw EasAdvancedException.SessionExpired("会话已过期（$hint），请重新登录")
        }
        if (resp.statusCode !in 200..299) {
            throw EasAdvancedException.Protocol("教务接口返回异常状态（HTTP ${resp.statusCode}）")
        }
        if (EasAdvancedPolicy.looksLikeLoginHtml(resp.body)) {
            throw EasAdvancedException.SessionExpired("会话已失效（返回登录页 HTML），请重新登录")
        }
        val trimmed = resp.body.trim()
        if (trimmed.startsWith("{")) {
            val obj = parseJsonElement(trimmed)?.takeIf { it.isJsonObject }?.asJsonObject
            val code = obj?.optInt("code", -1) ?: -1
            if (code == 401 || code == 403) {
                throw EasAdvancedException.SessionExpired("会话已过期（code=$code），请重新登录")
            }
            if (!isWeb && code == 500 && obj?.optStringFirst("msg")?.contains("token", ignoreCase = true) == true) {
                throw EasAdvancedException.SessionExpired("移动教务 Token 无效或已过期")
            }
        }
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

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
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/144.0.0.0 Safari/537.36"

        // ---- Parsers ----

        fun parseStudentProfile(rawBody: String): EasStudentProfile {
            val root = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw EasAdvancedException.Protocol("用户信息响应不是合法 JSON")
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
            val xjid = candidates.firstNotNullOfOrNull { it.optStringFirst("xjid", "XJID") }
            val school = candidates.firstNotNullOfOrNull {
                it.optStringFirst("yxmc", "YXMC", "bmmc", "BMMC", "xy", "XY", "school")
            }
            val major = candidates.firstNotNullOfOrNull { it.optStringFirst("zymc", "ZYMC", "major") }
            val grade = candidates.firstNotNullOfOrNull { it.optStringFirst("nj", "NJ", "njdm", "NJDM", "njmc") }
            val pylx = candidates.firstNotNullOfOrNull { it.optStringFirst("pylx", "PYLX", "pyccm", "xslx") }
            val (studentType, studentTypeCode) = when (pylx) {
                "1", "01" -> "本科生" to "1"
                "2", "02" -> "研究生" to "2"
                else -> (pylx?.takeIf { it.isNotBlank() }) to "1"
            }
            return EasStudentProfile(
                displayName = name,
                maskedStudentId = EasAdvancedCookieSanitizer.maskStudentId(rawStuId),
                studentIdForQuery = rawStuId,
                xjid = xjid,
                school = school,
                major = major,
                grade = grade,
                studentType = studentType,
                studentTypeCode = studentTypeCode,
            )
        }

        fun parseTerms(rawBody: String): List<EasTerm> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<EasTerm>()
            val seen = HashSet<String>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val year = obj.optStringFirst("XN", "xn", "xndm", "XNDM").orEmpty().trim()
                val term = obj.optStringFirst("XQ", "xq", "xqdm", "XQDM").orEmpty().trim()
                if (year.isEmpty() || term.isEmpty()) continue
                val termName = obj.optStringFirst("XNXQMC", "xnxqmc", "XQMC", "xqmc", "mc").orEmpty().trim()
                val label = termName.ifEmpty {
                    when (term) {
                        "1" -> "$year 秋季学期"
                        "2" -> "$year 春季学期"
                        "3" -> "$year 夏季学期"
                        else -> "$year-$term"
                    }
                }
                val currentRaw = obj.optStringFirst("SFDQXQ", "sfdqxq", "dqxq", "DQXQ", "isCurrent").orEmpty().trim()
                val isCurrent = currentRaw == "1" || currentRaw.equals("true", ignoreCase = true)
                val startDate = obj.optStringFirst("KSRQ", "ksrq")?.takeIf { it.isNotBlank() }
                val item = EasTerm(
                    yearCode = year,
                    termCode = term,
                    termName = termName,
                    displayName = label,
                    isCurrent = isCurrent,
                    startDate = startDate,
                )
                if (seen.add(item.termKey)) out += item
            }
            return out.sortedWith(
                compareByDescending<EasTerm> { it.isCurrent }
                    .thenByDescending { it.yearCode }
                    .thenByDescending { it.termCode },
            )
        }

        fun parseExams(
            rawBody: String,
            defaultTermKey: String = "",
            source: String = "Web",
        ): List<EasExamItem> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<EasExamItem>()
            for ((index, elem) in arr.withIndex()) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val courseName = obj.optStringFirst("KCMC", "kcmc", "courseName").orEmpty().trim()
                if (courseName.isEmpty()) continue
                val courseCode = obj.optStringFirst("KCDM", "kcdm").orEmpty().trim()
                val courseNameEn = obj.optStringFirst("KCMC_EN", "kcmc_en").orEmpty().trim()
                val xn = obj.optStringFirst("XN", "xn").orEmpty().trim()
                val xq = obj.optStringFirst("XQ", "xq").orEmpty().trim()
                val termKey = if (xn.isNotEmpty() && xq.isNotEmpty()) "$xn-$xq" else defaultTermKey
                val examDate = obj.optStringFirst("KSRQ", "ksrq").orEmpty().trim()
                val timeRange = obj.optStringFirst("KSJTSJ", "ksjtsj").orEmpty().trim()
                val seatNumber = obj.optStringFirst("ZWH", "zwh").orEmpty().trim()
                val building = obj.optStringFirst("JXLMC", "jxlmc").orEmpty().trim()
                val classroom = obj.optStringFirst("CDMC", "cdmc", "JXCDMC", "jxcdmc").orEmpty().trim()
                val campus = obj.optStringFirst("XIAOQUBMC", "xiaoqubmc", "XQMC").orEmpty().trim()
                val periodName = obj.optStringFirst("KSSJDMC", "kssjdmc").orEmpty().trim()
                val dayName = obj.optStringFirst("XQJMC", "xqjmc").orEmpty().trim()
                val weekNumber = obj.optIntNullable("DJZ", "djz")
                val dayOfWeek = obj.optIntNullable("XQJ", "xqj")
                val stableId = "${termKey}|${courseCode.ifBlank { courseName }}|${examDate}|${timeRange}|$index"
                out += EasExamItem(
                    id = stableId,
                    termKey = termKey,
                    courseCode = courseCode,
                    courseName = courseName,
                    courseNameEn = courseNameEn,
                    weekNumber = weekNumber,
                    dayOfWeek = dayOfWeek,
                    dayName = dayName,
                    examDate = examDate,
                    periodName = periodName,
                    timeRange = timeRange,
                    building = building,
                    classroom = classroom,
                    campus = campus,
                    seatNumber = seatNumber,
                    source = source,
                )
            }
            return out.sortedWith(compareBy<EasExamItem> { it.examDate }.thenBy { it.timeRange }.thenBy { it.courseName })
        }

        fun parseCreditProgress(
            bxkRaw: String,
            xflbRaw: String,
            mkRaw: String,
            planCode: String = "",
        ): CreditProgressBundle {
            val bxkRoot = parseJsonElement(bxkRaw)?.takeIf { it.isJsonObject }?.asJsonObject
            val bxkContent = bxkRoot?.optObject("content") ?: bxkRoot
            val yqmsxf = bxkContent?.optObject("yqmsxf")

            val summary = CreditProgressSummary(
                planCode = planCode,
                requiredCredits = yqmsxf?.optDoubleFirst("YQXF", "yqxf") ?: 0.0,
                requiredCourses = yqmsxf?.optIntNullable("YQMS", "yqms") ?: 0,
                completedCredits = bxkContent?.optDoubleFirst("ywcxf", "YWCXF") ?: 0.0,
                remainingCredits = bxkContent?.optDoubleFirst("wwcxf", "WWCXF") ?: 0.0,
                completedCourses = bxkContent?.optIntNullable("ywcms", "YWCMS") ?: 0,
                remainingCourses = bxkContent?.optIntNullable("wwcms", "WWCMS") ?: 0,
                officialGpa = yqmsxf?.optDoubleFirst("XFJ", "xfj"),
                rank = yqmsxf?.optIntNullable("PM", "pm"),
                cohortSize = yqmsxf?.optIntNullable("ZYRS", "zyrs", "ZYZRS"),
            )

            val xflbObj = parseJsonElement(xflbRaw)?.takeIf { it.isJsonObject }?.asJsonObject
            val xflbContent = xflbObj?.optObject("content") ?: xflbObj
            val xflbArr = xflbContent?.optObject("xflbyq")?.optArray("list")
                ?: bxkContent?.optObject("xflbyq")?.optArray("list")
                ?: extractArray(xflbRaw)
                ?: JsonArray()
            val categories = mutableListOf<CreditCategoryProgress>()
            for (elem in xflbArr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kclbmc", "KCLBMC", "kcxzmc").orEmpty().trim()
                if (name.isEmpty()) continue
                categories += CreditCategoryProgress(
                    categoryCode = o.optStringFirst("kclbdm", "KCLBDM").orEmpty(),
                    categoryName = name,
                    propertyName = o.optStringFirst("kcxzmc", "KCXZMC").orEmpty(),
                    requiredCredits = o.optDoubleFirst("yqwcxf", "YQWCXF") ?: 0.0,
                    completedCredits = o.optDoubleFirst("ywcxf", "YWCXF") ?: 0.0,
                    remainingCredits = o.optDoubleFirst("wwcxf", "WWCXF") ?: 0.0,
                    completedHours = o.optDoubleFirst("ywcxs", "YWCXS") ?: 0.0,
                )
            }

            val mkObj = parseJsonElement(mkRaw)?.takeIf { it.isJsonObject }?.asJsonObject
            val mkContent = mkObj?.optObject("content") ?: mkObj
            val mkArr = mkContent?.optObject("mkyq")?.optArray("list")
                ?: bxkContent?.optObject("mkyq")?.optArray("list")
                ?: extractArray(mkRaw)
                ?: JsonArray()
            val modules = mutableListOf<CreditModuleNode>()
            val moduleCourses = LinkedHashMap<String, List<CreditPlanCourseItem>>()
            for (elem in mkArr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val id = o.optStringFirst("kzid", "KZID", "mkdm", "MKDM").orEmpty().trim()
                val name = o.optStringFirst("kzmc", "KZMC", "mkmc", "MKMC").orEmpty().trim()
                if (name.isEmpty()) continue
                val reqXf = o.optDoubleFirst("yqxdxf", "YQXDXF", "yqwcxf", "YQWCXF") ?: 0.0
                val doneXf = o.optDoubleFirst("wc_xf", "WC_XF", "ywcxf", "YWCXF") ?: 0.0
                val remXf = o.optDoubleFirst("wwcxf", "WWCXF") ?: (reqXf - doneXf).coerceAtLeast(0.0)
                val sftg = o.optStringFirst("sftg", "SFTG")
                val passed = when (sftg) {
                    "1", "true" -> true
                    "0", "false" -> false
                    else -> null
                }
                modules += CreditModuleNode(
                    moduleId = id.ifEmpty { name },
                    parentId = o.optStringFirst("fkzid", "FKZID").orEmpty(),
                    moduleName = name,
                    categoryCode = o.optStringFirst("kclbdm", "KCLBDM").orEmpty(),
                    requiredCredits = reqXf,
                    completedCredits = doneXf,
                    remainingCredits = remXf,
                    requiredCourses = o.optIntNullable("yqxdms", "YQXDMS"),
                    completedCourses = o.optIntNullable("wc_ms", "WC_MS"),
                    passed = passed,
                )
                val nestedCourses = o.optArray("mkkcset")
                if (nestedCourses != null) {
                    moduleCourses[id.ifEmpty { name }] = parseCreditCourseArray(nestedCourses)
                }
            }

            // 若 bxkContent 直接附带了示例/预加载 fakzkc.list（如 fixture），一并收入
            val inlineCourses = bxkContent?.optObject("fakzkc")?.optArray("list")
            if (inlineCourses != null && moduleCourses.isEmpty()) {
                val parsedInline = parseCreditCourseArray(inlineCourses)
                if (parsedInline.isNotEmpty()) {
                    moduleCourses["default"] = parsedInline
                }
            }

            return CreditProgressBundle(
                summary = summary,
                categories = categories,
                modules = modules,
                moduleCourses = moduleCourses,
            )
        }

        fun parseCreditModuleCourses(rawBody: String): List<CreditPlanCourseItem> {
            val root = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject
            val content = root?.optObject("content") ?: root
            val arr = content?.optObject("fakzkc")?.optArray("list")
                ?: extractArray(rawBody)
                ?: return emptyList()
            return parseCreditCourseArray(arr)
        }

        private fun parseCreditCourseArray(arr: JsonArray): List<CreditPlanCourseItem> {
            val out = mutableListOf<CreditPlanCourseItem>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
                if (name.isEmpty()) continue
                val sfxd = o.optStringFirst("sfxd", "SFXD")
                val score = o.optStringFirst("zzcj", "ZZCJ", "zpcj", "ZPCJ").orEmpty().trim()
                val sfjg = o.optStringFirst("sfjg", "SFJG")
                val taken = sfxd == "1" || score.isNotEmpty()
                val passed = when (sfjg) {
                    "1", "true" -> true
                    "0", "false" -> false
                    else -> null
                }
                out += CreditPlanCourseItem(
                    courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
                    courseName = name,
                    categoryName = o.optStringFirst("kclbmc", "KCLBMC").orEmpty().trim(),
                    propertyName = o.optStringFirst("kcxzmc", "KCXZMC").orEmpty().trim(),
                    credits = o.optDoubleFirst("xf", "XF") ?: 0.0,
                    hours = o.optDoubleFirst("zxs", "ZXS", "xszxs") ?: 0.0,
                    taken = taken,
                    passed = passed,
                    score = score,
                    termKey = o.optStringFirst("xdxnxq", "XDXNXQ").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseCurriculumPlans(rawBody: String, isPostgraduate: Boolean): List<CurriculumPlanSummary> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<CurriculumPlanSummary>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val fah = o.optStringFirst("fah", "FAH", "pyfah").orEmpty().trim()
                if (fah.isEmpty()) continue
                val major = o.optStringFirst("zymc", "ZYMC", "zyname").orEmpty().trim()
                val grade = o.optStringFirst("njdm", "NJDM", "nj").orEmpty().trim()
                val planName = o.optStringFirst("famc", "FAMC", "pyfamc")
                    ?.takeIf { it.isNotBlank() }
                    ?: listOfNotNull(
                        grade.takeIf { it.isNotEmpty() }?.let { "${it}级" },
                        major.takeIf { it.isNotEmpty() },
                    ).joinToString(" ").ifBlank { fah }
                out += CurriculumPlanSummary(
                    fah = fah,
                    bgid = o.optStringFirst("bgid", "BGID").orEmpty().trim(),
                    planName = planName,
                    majorName = major,
                    schoolName = o.optStringFirst("yxmc", "YXMC").orEmpty().trim(),
                    grade = grade,
                    version = o.optStringFirst("bbh", "BBH").orEmpty().trim(),
                    isPostgraduate = isPostgraduate,
                )
            }
            return out
        }

        fun parseCurriculumCourses(rawBody: String): List<CurriculumCourseItem> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<CurriculumCourseItem>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
                if (name.isEmpty()) continue
                out += CurriculumCourseItem(
                    courseId = o.optStringFirst("kcid", "KCID").orEmpty().trim(),
                    courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
                    courseName = name,
                    courseNameEn = o.optStringFirst("kcmc_en", "KCMC_EN").orEmpty().trim(),
                    credits = o.optDoubleFirst("xf", "XF") ?: 0.0,
                    totalHours = o.optDoubleFirst("zxs", "ZXS", "xszxs", "XSZXS") ?: 0.0,
                    assessMethod = o.optStringFirst("khfsmc", "KHFSMC", "khfs").orEmpty().trim(),
                    propertyName = o.optStringFirst("kcxzmc", "KCXZMC", "kcxz").orEmpty().trim(),
                    categoryName = o.optStringFirst("kclbmc", "KCLBMC", "kclb").orEmpty().trim(),
                    suggestedTerm = o.optStringFirst("tjkkxnxq", "jyxnxq", "JYXNXQ").orEmpty().trim(),
                    groupId = o.optStringFirst("kzid", "KZID").orEmpty().trim(),
                    groupName = o.optStringFirst("kzmc", "KZMC").orEmpty().trim(),
                )
            }
            return out
        }

        fun parsePostgradGroups(rawBody: String): List<PostgradCourseGroup> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<PostgradCourseGroup>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val kzid = o.optStringFirst("kzid", "KZID").orEmpty().trim()
                val name = o.optStringFirst("kzmc", "KZMC").orEmpty().trim()
                if (kzid.isEmpty() || name.isEmpty()) continue
                out += PostgradCourseGroup(
                    kzid = kzid,
                    parentId = o.optStringFirst("fkzid", "FKZID").orEmpty().trim(),
                    groupName = name,
                    groupTypeName = o.optStringFirst("kzlxmc", "KZLXMC").orEmpty().trim(),
                    requiredCredits = o.optDoubleFirst("yqxdxf", "YQXDXF") ?: 0.0,
                    requiredCourses = o.optIntNullable("yqxdms", "YQXDMS") ?: 0,
                    requiredHours = o.optDoubleFirst("yqxdxs", "YQXDXS") ?: 0.0,
                )
            }
            return out
        }

        fun parseCalendarMonths(rawBody: String): List<CalendarMonth> {
            val root = parseJsonElement(rawBody)
            val arr = when {
                root?.isJsonObject == true -> {
                    val o = root.asJsonObject
                    o.optObject("monthList")?.optArray("content")
                        ?: extractArray(root)
                }
                else -> extractArray(rawBody)
            } ?: return emptyList()

            val months = mutableListOf<CalendarMonth>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val mo = elem.asJsonObject
                val monthCode = mo.optStringFirst("yf", "YF").orEmpty().trim()
                val monthName = mo.optStringFirst("yfmc", "YFMC").orEmpty().trim().ifBlank { monthCode }
                if (monthName.isEmpty()) continue
                val zcArr = mo.optArray("zcList") ?: JsonArray()
                val weeks = mutableListOf<CalendarWeek>()
                for (wElem in zcArr) {
                    if (!wElem.isJsonObject) continue
                    val wo = wElem.asJsonObject
                    val zc = wo.optIntNullable("zc", "ZC") ?: continue
                    val rqArr = wo.optArray("rqList") ?: JsonArray()
                    val days = mutableListOf<CalendarDay>()
                    for (dElem in rqArr) {
                        if (!dElem.isJsonObject) continue
                        val dobj = dElem.asJsonObject
                        val date = dobj.optStringFirst("rq", "RQ").orEmpty().trim()
                        if (date.isEmpty()) continue
                        val dow = dobj.optIntNullable("xq", "XQ") ?: 1
                        val holiday = dobj.optStringFirst("sfjjr", "SFJJR") == "1"
                        val note = dobj.optStringFirst("bz", "BZ").orEmpty().trim()
                        days += CalendarDay(date = date, dayOfWeek = dow, isHoliday = holiday, note = note)
                    }
                    weeks += CalendarWeek(weekNumber = zc, days = days)
                }
                months += CalendarMonth(
                    monthCode = monthCode,
                    monthName = monthName,
                    startDate = mo.optStringFirst("ksrq", "KSRQ").orEmpty().trim(),
                    endDate = mo.optStringFirst("jsrq", "JSRQ").orEmpty().trim(),
                    weeks = weeks,
                )
            }
            return months
        }

        fun parseCatalogCourses(rawBody: String): List<CatalogCourseItem> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<CatalogCourseItem>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
                if (name.isEmpty()) continue
                out += CatalogCourseItem(
                    courseId = o.optStringFirst("kcid", "KCID", "id").orEmpty().trim(),
                    courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
                    courseName = name,
                    courseNameEn = o.optStringFirst("kcmc_en", "KCMC_EN").orEmpty().trim(),
                    schoolName = o.optStringFirst("kkyxmc", "KKYXMC", "yxmc", "YXMC").orEmpty().trim(),
                    credits = o.optDoubleFirst("xf", "XF") ?: 0.0,
                    hours = o.optDoubleFirst("zxs", "ZXS", "xs", "XS") ?: 0.0,
                    propertyName = o.optStringFirst("kcxzmc", "KCXZMC", "kcxz").orEmpty().trim(),
                    categoryName = o.optStringFirst("kclbmc", "KCLBMC", "kclb").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseSchoolTasks(rawBody: String): List<SchoolTaskItem> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<SchoolTaskItem>()
            for ((index, elem) in arr.withIndex()) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
                if (name.isEmpty()) continue
                out += SchoolTaskItem(
                    taskId = o.optStringFirst("id", "ID", "rwid", "RWID") ?: "task-$index",
                    taskCode = o.optStringFirst("rwh", "RWH").orEmpty().trim(),
                    courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
                    courseName = name,
                    teacher = o.optStringFirst("dgjsmc", "DGJSMC", "skjs", "SKJS", "jsxm").orEmpty().trim(),
                    scheduleText = o.optStringFirst("sksj", "SKSJ").orEmpty().trim(),
                    classroom = o.optStringFirst("skdd", "SKDD", "cdmc", "CDMC").orEmpty().trim(),
                    schoolName = o.optStringFirst("kkyxmc", "KKYXMC", "yxmc").orEmpty().trim(),
                    credits = o.optDoubleFirst("xf", "XF") ?: 0.0,
                    capacity = o.optIntNullable("zrl", "ZRL", "rl"),
                    enrolled = o.optIntNullable("yxzrs", "YXZRS", "yxrs"),
                )
            }
            return out
        }

        fun parseLotteryResults(rawBody: String): List<LotteryResultItem> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<LotteryResultItem>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
                if (name.isEmpty()) continue
                out += LotteryResultItem(
                    courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
                    courseName = name,
                    teacher = o.optStringFirst("skjs", "SKJS", "dgjsmc", "DGJSMC").orEmpty().trim(),
                    status = o.optStringFirst("cqzt", "CQZT", "cqztmc").orEmpty().trim(),
                    priority = o.optStringFirst("cqyxj", "CQYXJ").orEmpty().trim(),
                    capacity = o.optIntNullable("zrl", "ZRL"),
                    enrolled = o.optIntNullable("yxzrs", "YXZRS"),
                    scheduleText = o.optStringFirst("sksj", "SKSJ").orEmpty().trim(),
                    place = o.optStringFirst("skdd", "SKDD").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseFavorites(rawBody: String): List<EasFavoriteItem> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<EasFavoriteItem>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val qxdm = o.optStringFirst("qxdm", "QXDM").orEmpty().trim()
                val name = o.optStringFirst("qxmc", "QXMC", "bt", "BT").orEmpty().trim()
                if (qxdm.isEmpty() || name.isEmpty()) continue
                out += EasFavoriteItem(
                    qxdm = qxdm,
                    name = name,
                    nameEn = o.optStringFirst("qxmc_en", "QXMC_EN").orEmpty().trim(),
                    url = o.optStringFirst("url", "URL").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseMenuNodes(rawBody: String): List<EasMenuNode> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<EasMenuNode>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val qxdm = o.optStringFirst("qxdm", "QXDM", "id", "dm").orEmpty().trim()
                val name = o.optStringFirst("qxmc", "QXMC", "mc", "name", "bt").orEmpty().trim()
                if (qxdm.isEmpty() || name.isEmpty()) continue
                out += EasMenuNode(
                    qxdm = qxdm,
                    name = name,
                    url = o.optStringFirst("url", "URL").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseScheduleCategories(rawBody: String): List<EasScheduleCategory> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<EasScheduleCategory>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val dm = o.optStringFirst("DM", "dm").orEmpty().trim()
                val mc = o.optStringFirst("MC", "mc").orEmpty().trim()
                if (dm.isEmpty() || mc.isEmpty()) continue
                out += EasScheduleCategory(
                    code = dm,
                    name = mc,
                    colorHex = o.optStringFirst("COLOR", "color").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseScheduleItems(rawBody: String): List<EasScheduleItem> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<EasScheduleItem>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val id = o.optStringFirst("ID", "id").orEmpty().trim()
                val title = o.optStringFirst("BT", "bt", "KCMC", "kcmc").orEmpty().trim()
                if (id.isEmpty() || title.isEmpty()) continue
                out += EasScheduleItem(
                    id = id,
                    title = title,
                    content = o.optStringFirst("NR", "nr").orEmpty().trim(),
                    timeText = o.optStringFirst("SJ", "sj").orEmpty().trim(),
                    categoryCode = o.optStringFirst("LB", "lb").orEmpty().trim(),
                    colorHex = o.optStringFirst("COLOR", "color").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseMobileEnrolledCourses(rawBody: String): List<MobileEnrolledCourse> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<MobileEnrolledCourse>()
            for ((index, elem) in arr.withIndex()) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
                if (name.isEmpty()) continue
                out += MobileEnrolledCourse(
                    id = o.optStringFirst("id", "ID", "rwh") ?: "yx-$index",
                    courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
                    courseName = name,
                    schoolName = o.optStringFirst("kkyxmc", "KKYXMC").orEmpty().trim(),
                    credits = o.optDoubleFirst("xf", "XF") ?: 0.0,
                    propertyName = o.optStringFirst("kcxzmc", "KCXZMC").orEmpty().trim(),
                    teacher = o.optStringFirst("DGJSMC", "SKJS", "skjs").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseMobileSelectableCourses(rawBody: String): List<MobileSelectableCourse> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val out = mutableListOf<MobileSelectableCourse>()
            for ((index, elem) in arr.withIndex()) {
                if (!elem.isJsonObject) continue
                val o = elem.asJsonObject
                val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
                if (name.isEmpty()) continue
                out += MobileSelectableCourse(
                    id = o.optStringFirst("id", "ID") ?: "kx-$index",
                    courseId = o.optStringFirst("kcid", "KCID").orEmpty().trim(),
                    taskCode = o.optStringFirst("rwh", "RWH").orEmpty().trim(),
                    courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
                    courseName = name,
                    schoolName = o.optStringFirst("kkyxmc", "KKYXMC").orEmpty().trim(),
                    credits = o.optDoubleFirst("xf", "XF") ?: 0.0,
                    categoryName = o.optStringFirst("kclbmc", "KCLBMC").orEmpty().trim(),
                    teacher = o.optStringFirst("DGJSMC", "SKJS", "skjs").orEmpty().trim(),
                )
            }
            return out
        }

        fun parseLimsHtmlMetadata(html: String): LimsTermInfo {
            val selectMatch = Regex(
                "<select[^>]*id\\s*=\\s*[\"']termId[\"'][^>]*>(.*?)</select>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ).find(html)
            var termId = ""
            var termName = ""
            if (selectMatch != null) {
                val options = Regex(
                    "<option([^>]*)>(.*?)</option>",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
                ).findAll(selectMatch.groupValues[1]).toList()
                val chosen = options.firstOrNull { it.groupValues[1].contains("selected", ignoreCase = true) }
                    ?: options.lastOrNull()
                if (chosen != null) {
                    val valMatch = Regex("value\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                        .find(chosen.groupValues[1])
                    termId = valMatch?.groupValues?.get(1)?.trim().orEmpty()
                    termName = chosen.groupValues[2].replace(Regex("<[^>]+>"), "").trim()
                }
            }

            var currentWeek: Int? = null
            val weekSelectMatch = Regex(
                "<select[^>]*id\\s*=\\s*[\"']week[\"'][^>]*>(.*?)</select>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ).find(html)
            if (weekSelectMatch != null) {
                val chosenWeek = Regex(
                    "<option([^>]*)>(.*?)</option>",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
                ).findAll(weekSelectMatch.groupValues[1])
                    .firstOrNull { it.groupValues[1].contains("selected", ignoreCase = true) }
                if (chosenWeek != null) {
                    val valMatch = Regex("value\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                        .find(chosenWeek.groupValues[1])
                    currentWeek = valMatch?.groupValues?.get(1)?.trim()?.toIntOrNull()
                }
            }

            return LimsTermInfo(
                termId = termId,
                termName = termName.ifBlank { termId },
                currentWeek = currentWeek,
            )
        }

        data class ParsedLimsSchedule(
            val sessions: List<LimsLabSession>,
            val excludedTheoryCount: Int,
            val excludedExamCount: Int,
        )

        /**
         * 解析 LIMS 二维数组课表。
         *
         * 隐私红线：本方法仅读取索引 0, 1, 2, 4, 5, 6, 7, 9, 11，绝不读取、复制、缓存或展示第 `[14]` 列学号信息。
         */
        fun parseLimsScheduleArray(rawBody: String): ParsedLimsSchedule {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) {
                return ParsedLimsSchedule(emptyList(), excludedTheoryCount = 0, excludedExamCount = 0)
            }
            if (!trimmed.startsWith("[")) {
                if (EasAdvancedPolicy.looksLikeLoginHtml(trimmed)) {
                    throw EasAdvancedException.SessionExpired("实验中心 LIMS 会话已失效，请重新登录")
                }
                throw EasAdvancedException.Protocol("实验中心返回格式异常，预期为二维 JSON 数组")
            }
            val root = parseJsonElement(trimmed)?.takeIf { it.isJsonArray }?.asJsonArray
                ?: throw EasAdvancedException.Protocol("实验中心课表响应不是合法 JSON 数组")

            val out = mutableListOf<LimsLabSession>()
            var excludedExam = 0
            var excludedTheory = 0
            val seen = HashSet<String>()

            for (elem in root) {
                if (!elem.isJsonArray) continue
                val row = elem.asJsonArray
                if (row.size() < 12) continue

                val classCode = row.stringAt(0)
                val courseName = row.stringAt(1)
                if (classCode.endsWith("-paikao", ignoreCase = true)) {
                    excludedExam++
                    continue
                }
                if (courseName.startsWith("[理]")) {
                    excludedTheory++
                    continue
                }
                if (courseName.isEmpty()) continue

                val department = row.stringAt(2)
                val dayOfWeek = row.intAt(4) ?: continue
                if (dayOfWeek !in 1..7) continue
                val beginPeriod = row.intAt(5)?.takeIf { it >= 1 } ?: continue
                val rawEnd = row.intAt(6) ?: beginPeriod
                val endPeriod = if (rawEnd < beginPeriod) beginPeriod else rawEnd
                val weekExpr = row.stringAt(7)
                val weeks = LimsTimetableMapper.parseWeeksExpression(weekExpr)
                if (weeks.isEmpty()) continue
                val teacher = row.stringAt(9)
                val room = row.stringAt(11)
                // 注意：严禁访问 row.get(14) 及以上隐私列！

                val dedupKey = "$classCode|${weeks.joinToString(",")}|$dayOfWeek|$beginPeriod"
                if (!seen.add(dedupKey)) continue

                out += LimsLabSession(
                    classCode = classCode,
                    courseName = courseName,
                    department = department,
                    dayOfWeek = dayOfWeek,
                    beginPeriod = beginPeriod,
                    endPeriod = endPeriod,
                    weeks = weeks,
                    weekExpression = weekExpr,
                    teacher = teacher,
                    room = room,
                )
            }
            return ParsedLimsSchedule(
                sessions = out.sortedWith(compareBy<LimsLabSession> { it.dayOfWeek }.thenBy { it.beginPeriod }.thenBy { it.courseName }),
                excludedTheoryCount = excludedTheory,
                excludedExamCount = excludedExam,
            )
        }

        private fun parseSimpleMessage(rawBody: String): String? {
            val obj = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            return obj.optStringFirst("msg", "message")
        }

        private fun extractPayloadObject(rawBody: String): JsonObject? {
            val obj = parseJsonElement(rawBody)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            return obj.optObject("content") ?: obj.optObject("data") ?: obj
        }

        private fun extractArray(rawBody: String): JsonArray? {
            val elem = parseJsonElement(rawBody) ?: return null
            return extractArray(elem)
        }

        private fun extractArray(elem: JsonElement): JsonArray? {
            if (elem.isJsonArray) return elem.asJsonArray
            if (!elem.isJsonObject) return null
            val obj = elem.asJsonObject
            for (key in ARRAY_KEYS) {
                obj.optArray(key)?.let { return it }
            }
            for (wrapperKey in listOf("content", "data", "result")) {
                val child = obj.get(wrapperKey) ?: continue
                if (child.isJsonArray) return child.asJsonArray
                if (child.isJsonObject) {
                    val childObj = child.asJsonObject
                    for (key in ARRAY_KEYS) {
                        childObj.optArray(key)?.let { return it }
                    }
                    for ((_, nested) in childObj.entrySet()) {
                        if (nested.isJsonArray) return nested.asJsonArray
                    }
                }
            }
            return null
        }

        private val ARRAY_KEYS = listOf(
            "list",
            "yxkcList",
            "rwList",
            "xkxxList",
            "xkgwcList",
            "content",
            "data",
            "rows",
            "items",
        )

        private fun parseJsonElement(raw: String): JsonElement? =
            runCatching { JsonParser.parseString(raw) }.getOrNull()

        private fun JsonArray.stringAt(index: Int): String {
            if (index !in 0 until size()) return ""
            val el = get(index) ?: return ""
            if (el.isJsonNull || !el.isJsonPrimitive) return ""
            return runCatching { el.asString }.getOrDefault("").trim()
        }

        private fun JsonArray.intAt(index: Int): Int? {
            if (index !in 0 until size()) return null
            val el = get(index) ?: return null
            if (el.isJsonNull || !el.isJsonPrimitive) return null
            return runCatching { el.asInt }.getOrNull() ?: runCatching { el.asString.trim().toInt() }.getOrNull()
        }

        private fun JsonObject.optObject(key: String): JsonObject? {
            val el = get(key) ?: return null
            return if (el.isJsonObject) el.asJsonObject else null
        }

        private fun JsonObject.optArray(key: String): JsonArray? {
            val el = get(key) ?: return null
            return if (el.isJsonArray) el.asJsonArray else null
        }

        private fun JsonObject.optStringFirst(vararg keys: String): String? {
            for (key in keys) {
                val el = get(key) ?: continue
                if (el.isJsonNull || !el.isJsonPrimitive) continue
                val str = runCatching { el.asString }.getOrNull()?.trim()
                if (!str.isNullOrEmpty()) return str
            }
            return null
        }

        private fun JsonObject.optDoubleFirst(vararg keys: String): Double? {
            for (key in keys) {
                val el = get(key) ?: continue
                if (el.isJsonNull || !el.isJsonPrimitive) continue
                val d = runCatching { el.asDouble }.getOrNull()
                    ?: runCatching { el.asString.trim().toDouble() }.getOrNull()
                if (d != null && d.isFinite()) return d
            }
            return null
        }

        private fun JsonObject.optInt(key: String, default: Int): Int {
            val el = get(key) ?: return default
            if (el.isJsonNull || !el.isJsonPrimitive) return default
            return runCatching { el.asInt }.getOrNull()
                ?: runCatching { el.asString.trim().toInt() }.getOrNull()
                ?: default
        }

        private fun JsonObject.optIntNullable(vararg keys: String): Int? {
            for (key in keys) {
                val el = get(key) ?: continue
                if (el.isJsonNull || !el.isJsonPrimitive) continue
                val i = runCatching { el.asInt }.getOrNull()
                    ?: runCatching { el.asString.trim().toInt() }.getOrNull()
                if (i != null) return i
            }
            return null
        }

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
    }
}
