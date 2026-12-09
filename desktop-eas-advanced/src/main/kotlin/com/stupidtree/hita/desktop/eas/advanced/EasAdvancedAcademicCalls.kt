package com.stupidtree.hita.desktop.eas.advanced

import com.google.gson.JsonObject
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optStringFirst

// ---- Credit Progress Audit ----

fun EasAdvancedClient.fetchCreditProgress(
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
            EasAdvancedClient.PATH_CREDIT_GET_XS,
            JsonObject().apply { addProperty("xjidorxh", stuQueryId) }.toString(),
            refererPath = "/cjgl/grcjcx/cjxqList",
        )
        active = active.withRotatedCookies(xsResp.rotatedCookies)
        if (xsResp.statusCode in 200..299 && !HitszEasPolicy.looksLikeLoginHtml(xsResp.body)) {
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
        var fahResp = postWebForm(active, EasAdvancedClient.PATH_CREDIT_QUERY_FAH_MAIN, fahForm, refererPath = "/cjgl/grcjcx/cjxqList")
        active = active.withRotatedCookies(fahResp.rotatedCookies)
        if (fahResp.statusCode == 404 || fahResp.statusCode >= 500) {
            fahResp = postWebForm(active, EasAdvancedClient.PATH_CREDIT_QUERY_FAH_FALLBACK, fahForm, refererPath = "/cjgl/grcjcx/cjxqList")
            active = active.withRotatedCookies(fahResp.rotatedCookies)
        }
        if (fahResp.statusCode in 200..299 && !HitszEasPolicy.looksLikeLoginHtml(fahResp.body)) {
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
    val bxkResp = postWebJson(active, EasAdvancedClient.PATH_CREDIT_BXKQK, bxkPayload, refererPath = "/cjgl/grcjcx/cjxqList")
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
    val xflbResp = postWebJson(active, EasAdvancedClient.PATH_CREDIT_XFLBYQ, xflbPayload, refererPath = "/cjgl/grcjcx/cjxqList")
    active = active.withRotatedCookies(xflbResp.rotatedCookies)
    ensureAuthenticatedResponse(xflbResp, isWeb = true)

    val mkPayload = JsonObject().apply {
        addProperty("xjid", effectiveXjid)
        add("zyfxdm", null)
        addProperty("pylx", pylx)
        addProperty("fah", fah)
    }.toString()
    val mkResp = postWebJson(active, EasAdvancedClient.PATH_CREDIT_MKYQ, mkPayload, refererPath = "/cjgl/grcjcx/cjxqList")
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

fun EasAdvancedClient.fetchCreditModuleCourses(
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
    val resp = postWebJson(session, EasAdvancedClient.PATH_CREDIT_FAKZKZ, payload, refererPath = "/cjgl/grcjcx/cjxqList")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseCreditModuleCourses(resp.body), updated)
}

// ---- Curriculum Plan ----

fun EasAdvancedClient.fetchCurriculumPlans(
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
    val resp = postWebForm(session, EasAdvancedClient.PATH_PLAN_CATALOG, form, refererPath = "/faxq/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseCurriculumPlans(resp.body, isPostgraduate), updated)
}

fun EasAdvancedClient.fetchUndergradPlanCourses(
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
    val resp = postWebForm(session, EasAdvancedClient.PATH_UNDERGRAD_PLAN_COURSES, form, refererPath = "/faxq/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseCurriculumCourses(resp.body), updated)
}

fun EasAdvancedClient.fetchPostgradGroupTree(
    session: EasWebSession,
    fah: String,
    bgid: String,
): WebCallResult<List<PostgradCourseGroup>> {
    val form = linkedMapOf("fah" to fah, "bgid" to bgid, "pylb" to "2", "sfcx" to "")
    val resp = postWebForm(session, EasAdvancedClient.PATH_POSTGRAD_GROUP_TREE, form, refererPath = "/faxq/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parsePostgradGroups(resp.body), updated)
}

fun EasAdvancedClient.fetchPostgradGroupCourses(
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
    val resp = postWebForm(session, EasAdvancedClient.PATH_POSTGRAD_GROUP_COURSES, form, refererPath = "/faxq/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseCurriculumCourses(resp.body), updated)
}

// ---- Academic Calendar & School-wide Search ----

fun EasAdvancedClient.fetchAcademicCalendar(
    session: EasWebSession,
    yearCode: String,
    termCode: String,
): WebCallResult<List<CalendarMonth>> {
    val form = linkedMapOf("xn" to yearCode, "xq" to termCode)
    val resp = postWebForm(session, EasAdvancedClient.PATH_CALENDAR_MONTHS, form, refererPath = "/Xiaoli/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseCalendarMonths(resp.body), updated)
}

fun EasAdvancedClient.searchCourseCatalog(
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
    val resp = postWebForm(session, EasAdvancedClient.PATH_COURSE_CATALOG_SEARCH, form, refererPath = "/kck/kcxxwh/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseCatalogCourses(resp.body), updated)
}

fun EasAdvancedClient.searchSchoolTasks(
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
    val resp = postWebForm(session, EasAdvancedClient.PATH_SCHOOL_TASK_SEARCH, form, refererPath = "/Xsxktz/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseSchoolTasks(resp.body), updated)
}

fun EasAdvancedClient.fetchLotteryResults(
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
    val resp = postWebForm(session, EasAdvancedClient.PATH_LOTTERY_RESULTS, form, refererPath = "/Xsxkcq/query")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseLotteryResults(resp.body), updated)
}

// ---- Web Favorites & Personal Schedule (Read + Gated Write) ----

fun EasAdvancedClient.fetchFavorites(session: EasWebSession): WebCallResult<List<EasFavoriteItem>> {
    val resp = postWebForm(session, EasAdvancedClient.PATH_FAVORITES_LIST, emptyMap(), refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseFavorites(resp.body), updated)
}

fun EasAdvancedClient.fetchTopMenus(session: EasWebSession): WebCallResult<List<EasMenuNode>> {
    val resp = postWebForm(session, EasAdvancedClient.PATH_USER_MENUS, emptyMap(), refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseMenuNodes(resp.body), updated)
}

fun EasAdvancedClient.pinFavorite(session: EasWebSession, qxdm: String): WebCallResult<String> {
    val resp = postWebForm(session, EasAdvancedClient.PATH_FAVORITE_PIN, mapOf("qxdm" to qxdm), refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseSimpleMessage(resp.body) ?: "已添加到首页收藏", updated)
}

fun EasAdvancedClient.unpinFavorite(session: EasWebSession, qxdm: String): WebCallResult<String> {
    val resp = postWebForm(session, EasAdvancedClient.PATH_FAVORITE_UNPIN, mapOf("qxdm" to qxdm), refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseSimpleMessage(resp.body) ?: "已取消首页收藏", updated)
}

fun EasAdvancedClient.fetchScheduleCategories(session: EasWebSession): WebCallResult<List<EasScheduleCategory>> {
    val resp = postWebForm(session, EasAdvancedClient.PATH_SCHEDULE_CATEGORIES, emptyMap(), refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseScheduleCategories(resp.body), updated)
}

fun EasAdvancedClient.fetchPersonalSchedules(session: EasWebSession): WebCallResult<List<EasScheduleItem>> {
    val resp = postWebForm(session, EasAdvancedClient.PATH_SCHEDULE_LIST, emptyMap(), refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult(parseScheduleItems(resp.body), updated)
}

fun EasAdvancedClient.addPersonalSchedule(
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
    val resp = postWebForm(session, EasAdvancedClient.PATH_SCHEDULE_ADD, form, refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    val obj = JsonCompat.parseObject(resp.body)
    val jg = obj?.optStringFirst("jg", "JG")
    if (jg == "-1") {
        throw EasAdvancedException.Protocol(obj.optStringFirst("msg", "message") ?: "新增个人日程失败")
    }
    return WebCallResult("已新增个人日程：$title", updated)
}

fun EasAdvancedClient.deletePersonalSchedule(session: EasWebSession, id: String): WebCallResult<String> {
    val resp = postWebForm(session, EasAdvancedClient.PATH_SCHEDULE_DELETE, mapOf("id" to id), refererPath = "/authentication/main")
    val updated = session.withRotatedCookies(resp.rotatedCookies)
    ensureAuthenticatedResponse(resp, isWeb = true)
    return WebCallResult("已删除个人日程", updated)
}

// ---- Mobile Selection Cart (mjw Bearer) ----

fun EasAdvancedClient.fetchMobileEnrolledCourses(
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
    val (resp, updated) = postMobileJsonWithRoleFallback(session, EasAdvancedClient.PATH_MOBILE_YXKC, json)
    ensureAuthenticatedResponse(resp, isWeb = false)
    return MobileCallResult(parseMobileEnrolledCourses(resp.body), updated)
}

fun EasAdvancedClient.fetchMobileSelectableCourses(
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
    val (resp, updated) = postMobileJsonWithRoleFallback(session, EasAdvancedClient.PATH_MOBILE_KXRW, json)
    ensureAuthenticatedResponse(resp, isWeb = false)
    return MobileCallResult(parseMobileSelectableCourses(resp.body), updated)
}

fun EasAdvancedClient.addMobileToSelectionCart(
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
    val (resp, updated) = postMobileJsonWithRoleFallback(session, EasAdvancedClient.PATH_MOBILE_ADD_CART, json)
    ensureAuthenticatedResponse(resp, isWeb = false)
    val root = JsonCompat.parseObject(resp.body)
    val content = root?.optObject("content") ?: root
    val jg = content?.optStringFirst("jg", "JG")
    val msg = content?.optStringFirst("message", "msg") ?: root?.optStringFirst("msg")
    if (jg == "-1") {
        throw EasAdvancedException.Protocol(msg ?: "加入选课车失败（jg=-1）")
    }
    return MobileCallResult(msg ?: "已加入选课车", updated)
}
