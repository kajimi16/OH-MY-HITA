package com.stupidtree.hita.desktop.eas.advanced

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.optArray
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optStringFirst
import java.math.BigInteger
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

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

internal fun parseSimpleMessage(rawBody: String): String? =
    JsonCompat.parseObject(rawBody)?.optStringFirst("msg", "message")

internal fun extractPayloadObject(rawBody: String): JsonObject? {
    val obj = JsonCompat.parseObject(rawBody) ?: return null
    return obj.optObject("content") ?: obj.optObject("data") ?: obj
}

internal fun extractArray(rawBody: String): JsonArray? {
    val elem = JsonCompat.parseElement(rawBody) ?: return null
    return extractArray(elem)
}

internal fun extractArray(elem: JsonElement): JsonArray? {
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

internal fun JsonArray.stringAt(index: Int): String {
    if (index !in 0 until size()) return ""
    val el = get(index) ?: return ""
    if (el.isJsonNull || !el.isJsonPrimitive) return ""
    return runCatching { el.asString }.getOrDefault("").trim()
}

internal fun JsonArray.intAt(index: Int): Int? {
    if (index !in 0 until size()) return null
    val el = get(index) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    return runCatching { el.asInt }.getOrNull() ?: runCatching { el.asString.trim().toInt() }.getOrNull()
}

internal fun JsonObject.optDoubleFirst(vararg keys: String): Double? {
    for (key in keys) {
        val el = get(key) ?: continue
        if (el.isJsonNull || !el.isJsonPrimitive) continue
        val d = runCatching { el.asDouble }.getOrNull()
            ?: runCatching { el.asString.trim().toDouble() }.getOrNull()
        if (d != null && d.isFinite()) return d
    }
    return null
}

internal fun JsonObject.optIntNullable(vararg keys: String): Int? {
    for (key in keys) {
        val el = get(key) ?: continue
        if (el.isJsonNull || !el.isJsonPrimitive) continue
        val i = runCatching { el.asInt }.getOrNull()
            ?: runCatching { el.asString.trim().toInt() }.getOrNull()
        if (i != null) return i
    }
    return null
}

internal fun parseStudentProfile(rawBody: String): EasStudentProfile {
    val root = JsonCompat.parseObject(rawBody)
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
        maskedStudentId = HitszCookieSanitizer.maskStudentId(rawStuId),
        studentIdForQuery = rawStuId,
        xjid = xjid,
        school = school,
        major = major,
        grade = grade,
        studentType = studentType,
        studentTypeCode = studentTypeCode,
    )
}

internal fun parseTerms(rawBody: String): List<EasTerm> {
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

internal fun parseExams(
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
        val stableId = "$termKey|${courseCode.ifBlank { courseName }}|$examDate|$timeRange|$index"
        out += EasExamItem(
            id = stableId,
            termKey = termKey,
            courseCode = courseCode,
            courseName = courseName,
            courseNameEn = courseNameEn,
            weekNumber = obj.optIntNullable("DJZ", "djz"),
            dayOfWeek = obj.optIntNullable("XQJ", "xqj"),
            dayName = obj.optStringFirst("XQJMC", "xqjmc").orEmpty().trim(),
            examDate = examDate,
            periodName = obj.optStringFirst("KSSJDMC", "kssjdmc").orEmpty().trim(),
            timeRange = timeRange,
            building = obj.optStringFirst("JXLMC", "jxlmc").orEmpty().trim(),
            classroom = obj.optStringFirst("CDMC", "cdmc", "JXCDMC", "jxcdmc").orEmpty().trim(),
            campus = obj.optStringFirst("XIAOQUBMC", "xiaoqubmc", "XQMC").orEmpty().trim(),
            seatNumber = obj.optStringFirst("ZWH", "zwh").orEmpty().trim(),
            source = source,
        )
    }
    return out.sortedWith(compareBy<EasExamItem> { it.examDate }.thenBy { it.timeRange }.thenBy { it.courseName })
}

internal fun parseCreditProgress(
    bxkRaw: String,
    xflbRaw: String,
    mkRaw: String,
    planCode: String = "",
): CreditProgressBundle {
    val bxkRoot = JsonCompat.parseObject(bxkRaw)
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

    val xflbObj = JsonCompat.parseObject(xflbRaw)
    val xflbContent = xflbObj?.optObject("content") ?: xflbObj
    val xflbArr = xflbContent?.optObject("xflbyq")?.optArray("list")
        ?: bxkContent?.optObject("xflbyq")?.optArray("list")
        ?: extractArray(xflbRaw)
        ?: JsonArray()
    val categories = xflbArr.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val name = o.optStringFirst("kclbmc", "KCLBMC", "kcxzmc").orEmpty().trim()
        if (name.isEmpty()) return@mapNotNull null
        CreditCategoryProgress(
            categoryCode = o.optStringFirst("kclbdm", "KCLBDM").orEmpty(),
            categoryName = name,
            propertyName = o.optStringFirst("kcxzmc", "KCXZMC").orEmpty(),
            requiredCredits = o.optDoubleFirst("yqwcxf", "YQWCXF") ?: 0.0,
            completedCredits = o.optDoubleFirst("ywcxf", "YWCXF") ?: 0.0,
            remainingCredits = o.optDoubleFirst("wwcxf", "WWCXF") ?: 0.0,
            completedHours = o.optDoubleFirst("ywcxs", "YWCXS") ?: 0.0,
        )
    }

    val mkObj = JsonCompat.parseObject(mkRaw)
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
        val passed = when (o.optStringFirst("sftg", "SFTG")) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
        val key = id.ifEmpty { name }
        modules += CreditModuleNode(
            moduleId = key,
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
        o.optArray("mkkcset")?.let { moduleCourses[key] = parseCreditCourseArray(it) }
    }

    val inlineCourses = bxkContent?.optObject("fakzkc")?.optArray("list")
    if (inlineCourses != null && moduleCourses.isEmpty()) {
        val parsedInline = parseCreditCourseArray(inlineCourses)
        if (parsedInline.isNotEmpty()) moduleCourses["default"] = parsedInline
    }

    return CreditProgressBundle(summary, categories, modules, moduleCourses)
}

internal fun parseCreditModuleCourses(rawBody: String): List<CreditPlanCourseItem> {
    val root = JsonCompat.parseObject(rawBody)
    val content = root?.optObject("content") ?: root
    val arr = content?.optObject("fakzkc")?.optArray("list")
        ?: extractArray(rawBody)
        ?: return emptyList()
    return parseCreditCourseArray(arr)
}

private fun parseCreditCourseArray(arr: JsonArray): List<CreditPlanCourseItem> =
    arr.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
        if (name.isEmpty()) return@mapNotNull null
        val sfxd = o.optStringFirst("sfxd", "SFXD")
        val score = o.optStringFirst("zzcj", "ZZCJ", "zpcj", "ZPCJ").orEmpty().trim()
        val passed = when (o.optStringFirst("sfjg", "SFJG")) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
        CreditPlanCourseItem(
            courseCode = o.optStringFirst("kcdm", "KCDM").orEmpty().trim(),
            courseName = name,
            categoryName = o.optStringFirst("kclbmc", "KCLBMC").orEmpty().trim(),
            propertyName = o.optStringFirst("kcxzmc", "KCXZMC").orEmpty().trim(),
            credits = o.optDoubleFirst("xf", "XF") ?: 0.0,
            hours = o.optDoubleFirst("zxs", "ZXS", "xszxs") ?: 0.0,
            taken = sfxd == "1" || score.isNotEmpty(),
            passed = passed,
            score = score,
            termKey = o.optStringFirst("xdxnxq", "XDXNXQ").orEmpty().trim(),
        )
    }

internal fun parseCurriculumPlans(rawBody: String, isPostgraduate: Boolean): List<CurriculumPlanSummary> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val fah = o.optStringFirst("fah", "FAH", "pyfah").orEmpty().trim()
        if (fah.isEmpty()) return@mapNotNull null
        val major = o.optStringFirst("zymc", "ZYMC", "zyname").orEmpty().trim()
        val grade = o.optStringFirst("njdm", "NJDM", "nj").orEmpty().trim()
        val planName = o.optStringFirst("famc", "FAMC", "pyfamc")
            ?.takeIf { it.isNotBlank() }
            ?: listOfNotNull(
                grade.takeIf { it.isNotEmpty() }?.let { "${it}级" },
                major.takeIf { it.isNotEmpty() },
            ).joinToString(" ").ifBlank { fah }
        CurriculumPlanSummary(
            fah = fah,
            bgid = o.optStringFirst("bgid", "BGID").orEmpty().trim(),
            planName = planName,
            majorName = major,
            schoolName = o.optStringFirst("yxmc", "YXMC").orEmpty().trim(),
            grade = grade,
            version = o.optStringFirst("bbh", "BBH").orEmpty().trim(),
            isPostgraduate = isPostgraduate,
        )
    }.orEmpty()

internal fun parseCurriculumCourses(rawBody: String): List<CurriculumCourseItem> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val name = o.optStringFirst("kcmc", "KCMC").orEmpty().trim()
        if (name.isEmpty()) return@mapNotNull null
        CurriculumCourseItem(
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
    }.orEmpty()

internal fun parsePostgradGroups(rawBody: String): List<PostgradCourseGroup> =
    extractArray(rawBody)?.mapNotNull { elem ->
        val o = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val kzid = o.optStringFirst("kzid", "KZID").orEmpty().trim()
        val name = o.optStringFirst("kzmc", "KZMC").orEmpty().trim()
        if (kzid.isEmpty() || name.isEmpty()) return@mapNotNull null
        PostgradCourseGroup(
            kzid = kzid,
            parentId = o.optStringFirst("fkzid", "FKZID").orEmpty().trim(),
            groupName = name,
            groupTypeName = o.optStringFirst("kzlxmc", "KZLXMC").orEmpty().trim(),
            requiredCredits = o.optDoubleFirst("yqxdxf", "YQXDXF") ?: 0.0,
            requiredCourses = o.optIntNullable("yqxdms", "YQXDMS") ?: 0,
            requiredHours = o.optDoubleFirst("yqxdxs", "YQXDXS") ?: 0.0,
        )
    }.orEmpty()

internal fun parseRsaPublicKeys(body: String): List<PublicKey> {
    val keys = mutableListOf<PublicKey>()
    val obj = JsonCompat.parseObject(body) ?: return keys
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
            runCatching { keys += KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(m, e)) }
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

internal fun encryptRsa(plain: String, key: PublicKey): String? = runCatching {
    val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
}.getOrNull()
