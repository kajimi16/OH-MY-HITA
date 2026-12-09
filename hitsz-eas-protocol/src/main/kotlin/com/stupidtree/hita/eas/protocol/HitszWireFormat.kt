package com.stupidtree.hita.eas.protocol

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** The wire date is ISO text so Android API 23 does not load any java.time types. */
data class HitszWireTerm(
    val yearCode: String,
    val termCode: String,
    val termName: String,
    val displayName: String,
    val isCurrent: Boolean,
    val startDate: String?,
) {
    val termKey: String get() = "$yearCode-$termCode"
}

/** 单条聚合后的深圳教务周课表课程记录。 */
data class HitszCourseEntry(
    val code: String = "",
    val name: String,
    val teacher: String? = null,
    val classroom: String? = null,
    /** 1 = 周一 .. 7 = 周日 */
    val dayOfWeek: Int,
    /** 1-based 起始节次 */
    val beginPeriod: Int,
    /** 持续节数（>= 1） */
    val durationPeriods: Int,
    /** 1-based 上课周次列表（升序去重） */
    val weeks: List<Int>,
)

/** Transport-free Shenzhen EAS wire rules used by both runtime plugins. */
object HitszWireFormat {
    fun responseCode(raw: String): Int? =
        parseJsonElement(raw)?.takeIf { it.isJsonObject }?.asJsonObject?.optInt("code", -1)?.takeIf { it != -1 }

    fun isExpired(status: Int, body: String): Boolean =
        status in setOf(301, 302, 303, 307, 308, 401, 403) ||
            responseCode(body) in setOf(401, 403) || looksLikeLoginHtml(body)

    fun looksLikeLoginHtml(body: String): Boolean {
        val normalized = body.removePrefix("\uFEFF").trimStart().lowercase()
        if (normalized.isEmpty()) return false
        val startsHtml = normalized.startsWith("<!doctype") ||
            normalized.startsWith("<html") ||
            normalized.startsWith("<script")
        return startsHtml && listOf(
            "authserver",
            "caslogin",
            "trust.hitsz.edu.cn",
            "/webapp/login",
            "name=\"j_username\"",
            "统一身份认证",
            "login",
        ).any(normalized::contains)
    }

    fun parseTerms(rawBody: String, sortForDesktop: Boolean = true): List<HitszWireTerm>? {
        val arr = extractArray(rawBody) ?: return null
        val terms = mutableListOf<HitszWireTerm>()
        val seen = HashSet<String>()
        for (elem in arr) {
            if (!elem.isJsonObject) continue
            val obj = elem.asJsonObject
            val yearCode = obj.optStringFirst("XN", "xn", "xndm", "XNDM").orEmpty().trim()
            val termCode = obj.optStringFirst("XQ", "xq", "xqdm", "XQDM").orEmpty().trim()
            if (yearCode.isEmpty() || termCode.isEmpty()) continue
            val termName = obj.optStringFirst("XNXQMC", "xnxqmc", "XQMC", "xqmc", "mc", "name").orEmpty().trim()
            val displayName = buildTermDisplayName(yearCode, termName.ifEmpty { termCodeLabel(termCode) })
            val currentRaw = obj.optStringFirst("SFDQXQ", "sfdqxq", "dqxq", "DQXQ", "isCurrent").orEmpty().trim()
            val isCurrent = currentRaw == "1" || currentRaw.equals("true", ignoreCase = true)
            val startDate = obj.optStringFirst("KSRQ", "ksrq", "startDate", "STARTDATE")
                ?.trim()?.take(10)
            val term = HitszWireTerm(
                yearCode = yearCode,
                termCode = termCode,
                termName = termName.ifEmpty { termCodeLabel(termCode) },
                displayName = displayName,
                isCurrent = isCurrent,
                startDate = startDate,
            )
            if (seen.add(term.termKey)) {
                terms += term
            }
        }
        if (!sortForDesktop) return terms
        return terms.sortedWith(
            compareByDescending<HitszWireTerm> { it.isCurrent }
                .thenByDescending { it.yearCode }
                .thenByDescending { it.termCode },
        )
    }


    fun parseFlatCourse(row: JsonObject, fallbackWeeks: List<Int> = (1..16).toList()): HitszCourseEntry? {
        val ksjc = row.optInt("KSJC", row.optInt("ksjc", -1))
        val jsjc = row.optInt("JSJC", row.optInt("jsjc", -1))
        val key = row.optStringFirst("KEY", "key").orEmpty()
        val dowFromKey = Regex("xq(\\d+)_", RegexOption.IGNORE_CASE)
            .find(key)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        val dow = dowFromKey ?: row.optInt("XQJ", row.optInt("xqj", -1))
        val periodFromKey = Regex("jc(\\d+)", RegexOption.IGNORE_CASE)
            .find(key)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        val effectiveKsjc = if (ksjc > 0) ksjc else (periodFromKey ?: -1)
        if (dow !in 1..7 || effectiveKsjc <= 0) return null

        val sksj = row.optStringFirst("SKSJ", "sksj").orEmpty().trim()
        val explicitName = row.optStringFirst("KCMC", "kcmc").orEmpty().trim()
        val name = explicitName.ifEmpty { extractXszykbName(sksj) }
        if (name.isBlank()) return null

        val (sksjTeacher, sksjClassroom) = extractTeacherAndClassroomFromSksj(sksj)
        val teacher = row.optStringFirst("SKJS", "skjs", "JSXM", "jsxm", "RKJS", "rkjs")
            ?.takeIf { it.isNotBlank() } ?: sksjTeacher
        val classroom = row.optStringFirst("JXCDMC", "jxcdmc", "CDMC", "cdmc", "JSMC", "jsmc")
            ?.takeIf { it.isNotBlank() } ?: sksjClassroom

        val code = row.optStringFirst("KCDM", "kcdm")
            ?.takeIf { it.isNotBlank() }
            ?: extractCourseCodeFromRwh(row.optStringFirst("RWH", "rwh").orEmpty())

        val zcRaw = row.optStringFirst("ZC", "zc", "ZCM", "zcm").orEmpty()
        val weeks = parseWeeks(zcRaw, sksj).ifEmpty { fallbackWeeks }
        val effectiveJsjc = if (jsjc >= effectiveKsjc) jsjc else effectiveKsjc
        val duration = (effectiveJsjc - effectiveKsjc + 1).coerceAtLeast(1)

        return HitszCourseEntry(
            code = code,
            name = name,
            teacher = teacher,
            classroom = classroom,
            dayOfWeek = dow,
            beginPeriod = effectiveKsjc,
            durationPeriods = duration,
            weeks = weeks,
        )
    }


    fun parseWeeks(zcRaw: String, textHint: String = ""): List<Int> {
        val zc = zcRaw.trim()
        // 1. 位掩码形态（例如 "011111111111111110"，索引 1 对应第 1 周，对齐 EASource.parseWeeksFromZc）
        if (zc.length >= 2 && zc.all { it == '0' || it == '1' }) {
            val weeks = mutableListOf<Int>()
            for (i in 1 until minOf(zc.length, 31)) {
                if (zc[i] == '1') weeks += i
            }
            return weeks
        }
        // 2. 文本周次表达式（如 "1-8,10-16周" / "1-15单周" / "2-16双周"）
        val fromZc = parseWeekRanges(zc)
        if (fromZc.isNotEmpty()) return fromZc

        val bracketWeekParts = Regex("\\[([^\\]]+)]")
            .findAll(textHint)
            .map { it.groupValues[1].trim() }
            .filter { it.contains("周") || it.contains("week", ignoreCase = true) }
            .toList()
        for (part in bracketWeekParts) {
            val parsed = parseWeekRanges(part)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun parseWeekRanges(expr: String): List<Int> {
        if (expr.isBlank()) return emptyList()
        val result = linkedSetOf<Int>()
        val cleaned = expr.replace("第", "").replace("Weeks", "", ignoreCase = true)
            .replace("Week", "", ignoreCase = true)
        for (segment in cleaned.split(',', '，', '、', ';')) {
            val part = segment.trim()
            if (part.isEmpty()) continue
            val oddOnly = part.contains("单")
            val evenOnly = part.contains("双")
            val rangeMatch = Regex("(\\d+)\\s*[-~—–至]\\s*(\\d+)").find(part)
            if (rangeMatch != null) {
                val start = rangeMatch.groupValues[1].toIntOrNull() ?: continue
                val end = rangeMatch.groupValues[2].toIntOrNull() ?: continue
                if (start in 1..30 && end in start..30) {
                    for (w in start..end) {
                        if (oddOnly && w % 2 == 0) continue
                        if (evenOnly && w % 2 != 0) continue
                        result += w
                    }
                }
                continue
            }
            val singleMatch = Regex("^(\\d+)\\s*周?$").find(part)
            val single = singleMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (single != null && single in 1..30) {
                result += single
            }
        }
        return result.sorted()
    }


    private fun extractXszykbName(sksj: String): String {
        if (sksj.isBlank()) return ""
        return sksj.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            ?.substringBefore("备注:")
            ?.substringBefore("[")
            ?.trim()
            .orEmpty()
    }

    private fun extractTeacherAndClassroomFromSksj(sksj: String): Pair<String?, String?> {
        if (sksj.isBlank()) return null to null
        val bracketParts = Regex("\\[([^\\]]+)]")
            .findAll(sksj)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toList()
        var teacher: String? = null
        var classroom: String? = null
        for (part in bracketParts) {
            val isWeekLike = part.contains("周") || part.contains("week", ignoreCase = true)
            val isPeriodLike = part.contains("节")
            if (isWeekLike || isPeriodLike) continue
            if (classroom == null && looksLikeClassroom(part)) {
                classroom = part
                continue
            }
            if (teacher == null && !looksLikeClassroom(part)) {
                teacher = part
            }
        }
        return teacher to classroom
    }

    private fun looksLikeClassroom(text: String): Boolean {
        if (text.isBlank()) return false
        if (text.contains("田径场") || text.contains("实验室") || text.contains("教室")) return true
        if (text.matches(Regex("^[A-Za-z]+\\d+[-_]\\d+.*$"))) return true
        if (text.matches(Regex("^[A-Za-z]\\d{2,}.*$"))) return true
        if (text.matches(Regex("^[TGHKAtghka]?\\d{3,}.*$"))) return true
        if (text.contains("楼") || text.contains("馆") || text.contains("场")) return true
        return false
    }


    private fun extractCourseCodeFromRwh(rwh: String): String {
        if (rwh.isBlank()) return ""
        val parts = rwh.split('-')
        return if (parts.size >= 5) parts[3].trim() else ""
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


    fun parseJsonElement(raw: String): JsonElement? {
        val cleaned = raw.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return null
        return runCatching { JsonParser.parseString(cleaned) }.getOrNull()
    }

    fun extractArray(raw: String): JsonArray? =
        parseJsonElement(raw)?.let(::extractArray)

    fun extractArray(root: JsonElement): JsonArray? {
        if (root.isJsonArray) return root.asJsonArray
        if (!root.isJsonObject) return null
        val obj = root.asJsonObject
        val keys = listOf("content", "data", "rows", "list", "result")
        for (key in keys) {
            obj.optArray(key)?.let { return it }
        }
        val nested = obj.optObject("data") ?: obj.optObject("content")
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

    private fun JsonObject.optInt(key: String, default: Int): Int {
        val elem = get(key) ?: return default
        if (elem.isJsonNull || !elem.isJsonPrimitive) return default
        return runCatching { elem.asInt }.getOrElse {
            runCatching { elem.asString.trim().toInt() }.getOrDefault(default)
        }
    }
}
