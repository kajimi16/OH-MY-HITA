package com.stupidtree.hita.desktop.score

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

internal fun parseScoreStudentProfile(rawBody: String): ScoreStudentProfile {
    val root = JsonCompat.parseObject(rawBody)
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
    val major = candidates.firstNotNullOfOrNull { it.optStringFirst("zymc", "ZYMC", "major") }
    val grade = candidates.firstNotNullOfOrNull { it.optStringFirst("nj", "NJ", "njmc", "grade") }
    val pylx = candidates.firstNotNullOfOrNull { it.optStringFirst("pylx", "PYLX", "xslx", "studentType") }
    val (studentType, studentTypeCode) = when (pylx) {
        "1", "01" -> "本科生" to "1"
        "2", "02" -> "研究生" to "2"
        else -> (pylx?.takeIf { it.isNotBlank() }) to "1"
    }
    return ScoreStudentProfile(
        displayName = name,
        maskedStudentId = HitszCookieSanitizer.maskStudentId(rawStuId),
        school = school,
        major = major,
        grade = grade,
        studentType = studentType,
        studentTypeCode = studentTypeCode,
    )
}

internal fun parseScoreTerms(rawBody: String): List<ScoreTerm> {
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
            .orEmpty().trim()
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
        if (seen.add(term.termKey)) terms += term
    }
    return terms.sortedWith(
        compareByDescending<ScoreTerm> { it.isCurrent }
            .thenByDescending { it.yearCode }
            .thenByDescending { it.termCode },
    )
}

internal fun parseScoreList(
    rawBody: String,
    defaultTermKey: String = "",
    defaultTermName: String = "",
): List<CourseScore> {
    val root = JsonCompat.parseElement(rawBody)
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
            .orEmpty().trim()
        val numericScore = rawScore.toDoubleOrNull()?.takeIf { it >= 0.0 && it.isFinite() }
        val property = obj.optStringFirst("kcxz", "KCXZ", "kcxzmc", "KCXZMC", "courseProperty", "property")
            .orEmpty().trim()
        val category = obj.optStringFirst("kclb", "KCLB", "kclbmc", "KCLBMC", "courseCategory", "category")
            .orEmpty().trim()
        val termName = obj.optStringFirst("xnxqmc", "XNXQMC", "xnxq", "XNXQ", "termName")
            ?.takeIf { it.isNotBlank() }
            ?: defaultTermName.ifBlank { defaultTermKey }
        val termKey = obj.optStringFirst("termKey", "xnxqdm", "XNXQDM")
            ?.takeIf { it.isNotBlank() }
            ?: inferTermKey(obj, defaultTermKey, termName)
        val assessMethod = obj.optStringFirst("khfs", "KHFS", "khfsmc", "KHFSMC", "assessMethod")
            .orEmpty().trim()
        val examNature = obj.optStringFirst("ksxz", "KSXZ", "ksxzmc", "KSXZMC", "cjlx", "examNature")
            ?.takeIf { it.isNotBlank() }
            ?: "正常考试"
        val hours = obj.optDoubleFirst("xs", "XS", "zxs", "ZXS", "hours")
        val schoolName = obj.optStringFirst("kkyxmc", "KKYXMC", "kkxy", "KKXY", "schoolName")
            .orEmpty().trim()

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

internal fun parseOfficialScoreSummary(rawBody: String): OfficialScoreSummary? {
    val root = JsonCompat.parseObject(rawBody) ?: return null
    val contentObj = root.optObject("content")
    val xfj = contentObj?.optObject("xfj")
    if (xfj != null) {
        val summary = OfficialScoreSummary(
            gpa = xfj.optStringFirst("XFJ", "xfj", "gpa", "GPA").orEmpty(),
            rank = xfj.optStringFirst("RANK", "rank", "pm", "PM").orEmpty(),
            total = xfj.optStringFirst("ZYZRS", "zyzrs", "total", "zrs").orEmpty(),
        )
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
internal fun parseScoreImportedFixture(rawJson: String): ImportedScoreBundle {
    val root = JsonCompat.parseElement(rawJson)
        ?: throw ScoreException.ImportError("导入内容不是合法 JSON")
    val officialSummary = if (root.isJsonObject) parseOfficialScoreSummary(rawJson) else null
    val sourceLabel = if (root.isJsonObject) {
        root.asJsonObject.optStringFirst("sourceLabel", "title", "label") ?: "本地导入 JSON"
    } else {
        "本地导入 JSON"
    }

    val parsedTerms = if (root.isJsonObject && root.asJsonObject.optArray("terms") != null) {
        parseScoreTerms(root.asJsonObject.optArray("terms")!!.toString())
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

    val scores = parseScoreList(scoresElement.toString(), defaultTermKey = "imported", defaultTermName = "导入学期")
    if (scores.isEmpty()) {
        throw ScoreException.ImportError("未解析到任何有效课程成绩记录")
    }

    val grouped = scores.groupBy { it.termKey.ifBlank { "imported" } }
    val termMap = LinkedHashMap<String, ScoreTerm>()
    for (t in parsedTerms) termMap[t.termKey] = t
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

private fun extractArray(raw: String): JsonArray? =
    JsonCompat.parseElement(raw)?.let(::extractArray)

private fun extractArray(root: JsonElement): JsonArray? {
    if (root.isJsonArray) return root.asJsonArray
    if (!root.isJsonObject) return null
    val obj = root.asJsonObject
    val keys = listOf("content", "data", "rows", "list", "result", "scores", "items")
    for (key in keys) obj.optArray(key)?.let { return it }
    val nested = obj.optObject("content") ?: obj.optObject("data")
    if (nested != null) {
        for (key in keys) nested.optArray(key)?.let { return it }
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
