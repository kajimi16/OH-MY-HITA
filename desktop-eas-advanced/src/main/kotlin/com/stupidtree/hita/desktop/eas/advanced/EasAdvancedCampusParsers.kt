package com.stupidtree.hita.desktop.eas.advanced

import com.google.gson.JsonArray
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.optArray
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optStringFirst

internal fun parseCalendarMonths(rawBody: String): List<CalendarMonth> {
    val root = JsonCompat.parseElement(rawBody)
    val arr = when {
        root?.isJsonObject == true -> {
            val o = root.asJsonObject
            o.optObject("monthList")?.optArray("content") ?: extractArray(root)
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
            val days = rqArr.mapNotNull { dElem ->
                val dobj = dElem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val date = dobj.optStringFirst("rq", "RQ").orEmpty().trim()
                if (date.isEmpty()) return@mapNotNull null
                CalendarDay(
                    date = date,
                    dayOfWeek = dobj.optIntNullable("xq", "XQ") ?: 1,
                    isHoliday = dobj.optStringFirst("sfjjr", "SFJJR") == "1",
                    note = dobj.optStringFirst("bz", "BZ").orEmpty().trim(),
                )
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

internal fun parseCatalogCourses(rawBody: String): List<CatalogCourseItem> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
        if (name.isEmpty()) return@mapNotNull null
        CatalogCourseItem(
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
    }.orEmpty()

internal fun parseSchoolTasks(rawBody: String): List<SchoolTaskItem> {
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

internal fun parseLotteryResults(rawBody: String): List<LotteryResultItem> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
        if (name.isEmpty()) return@mapNotNull null
        LotteryResultItem(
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
    }.orEmpty()

internal fun parseFavorites(rawBody: String): List<EasFavoriteItem> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val qxdm = o.optStringFirst("qxdm", "QXDM").orEmpty().trim()
        val name = o.optStringFirst("qxmc", "QXMC", "bt", "BT").orEmpty().trim()
        if (qxdm.isEmpty() || name.isEmpty()) return@mapNotNull null
        EasFavoriteItem(
            qxdm = qxdm,
            name = name,
            nameEn = o.optStringFirst("qxmc_en", "QXMC_EN").orEmpty().trim(),
            url = o.optStringFirst("url", "URL").orEmpty().trim(),
        )
    }.orEmpty()

internal fun parseMenuNodes(rawBody: String): List<EasMenuNode> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val qxdm = o.optStringFirst("qxdm", "QXDM", "id", "dm").orEmpty().trim()
        val name = o.optStringFirst("qxmc", "QXMC", "mc", "name", "bt").orEmpty().trim()
        if (qxdm.isEmpty() || name.isEmpty()) return@mapNotNull null
        EasMenuNode(
            qxdm = qxdm,
            name = name,
            url = o.optStringFirst("url", "URL").orEmpty().trim(),
        )
    }.orEmpty()

internal fun parseScheduleCategories(rawBody: String): List<EasScheduleCategory> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val dm = o.optStringFirst("DM", "dm").orEmpty().trim()
        val mc = o.optStringFirst("MC", "mc").orEmpty().trim()
        if (dm.isEmpty() || mc.isEmpty()) return@mapNotNull null
        EasScheduleCategory(
            code = dm,
            name = mc,
            colorHex = o.optStringFirst("COLOR", "color").orEmpty().trim(),
        )
    }.orEmpty()

internal fun parseScheduleItems(rawBody: String): List<EasScheduleItem> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val id = o.optStringFirst("ID", "id").orEmpty().trim()
        val title = o.optStringFirst("BT", "bt", "KCMC", "kcmc").orEmpty().trim()
        if (id.isEmpty() || title.isEmpty()) return@mapNotNull null
        EasScheduleItem(
            id = id,
            title = title,
            content = o.optStringFirst("NR", "nr").orEmpty().trim(),
            timeText = o.optStringFirst("SJ", "sj").orEmpty().trim(),
            categoryCode = o.optStringFirst("LB", "lb").orEmpty().trim(),
            colorHex = o.optStringFirst("COLOR", "color").orEmpty().trim(),
        )
    }.orEmpty()

internal fun parseMobileEnrolledCourses(rawBody: String): List<MobileEnrolledCourse> {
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

internal fun parseMobileSelectableCourses(rawBody: String): List<MobileSelectableCourse> {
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

internal fun parseLimsHtmlMetadata(html: String): LimsTermInfo {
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

internal data class ParsedLimsSchedule(
    val sessions: List<LimsLabSession>,
    val excludedTheoryCount: Int,
    val excludedExamCount: Int,
)

/**
 * 解析 LIMS 二维数组课表。
 *
 * 隐私红线：本方法仅读取索引 0, 1, 2, 4, 5, 6, 7, 9, 11，绝不读取、复制、缓存或展示第 `[14]` 列学号信息。
 */
internal fun parseLimsScheduleArray(rawBody: String): ParsedLimsSchedule {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) {
        return ParsedLimsSchedule(emptyList(), excludedTheoryCount = 0, excludedExamCount = 0)
    }
    if (!trimmed.startsWith("[")) {
        if (HitszEasPolicy.looksLikeLoginHtml(trimmed)) {
            throw EasAdvancedException.SessionExpired("实验中心 LIMS 会话已失效，请重新登录")
        }
        throw EasAdvancedException.Protocol("实验中心返回格式异常，预期为二维 JSON 数组")
    }
    val root = JsonCompat.parseArray(trimmed)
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
