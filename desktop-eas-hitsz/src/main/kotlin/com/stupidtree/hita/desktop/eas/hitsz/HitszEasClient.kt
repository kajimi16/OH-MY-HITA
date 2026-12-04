package com.stupidtree.hita.desktop.eas.hitsz

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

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

    /** 校验当前 Cookie 会话是否有效，并解析非敏感学生信息摘要。 */
    fun verifySession(session: HitszEasSession): HitszEasCallResult<HitszStudentProfile> {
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

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
        val rotatedCookies: Map<String, String>,
    )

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
        val trimmed = resp.body.trim()
        if (trimmed.startsWith("{")) {
            val obj = parseJsonElement(trimmed)?.takeIf { it.isJsonObject }?.asJsonObject
            val code = obj?.optInt("code", -1) ?: -1
            if (code == 401 || code == 403) {
                throw HitszEasException.SessionExpired("教务会话已过期（code=$code），请重新登录")
            }
        }
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    companion object {
        const val PATH_USER_INFO = "/UserManager/queryxsxx"
        const val PATH_TERM_LIST = "/component/queryxnxqlist"
        const val PATH_TERM_TIMETABLE = "/xszykb/queryxszykbzong"

        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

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

        fun parseTerms(rawBody: String): List<HitszTerm> {
            val arr = extractArray(rawBody) ?: return emptyList()
            val terms = mutableListOf<HitszTerm>()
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
                    ?.let(::parseLocalDateOrNull)
                val term = HitszTerm(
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
            return terms.sortedWith(
                compareByDescending<HitszTerm> { it.isCurrent }
                    .thenByDescending { it.yearCode }
                    .thenByDescending { it.termCode },
            )
        }

        fun parseTimetable(rawBody: String, term: HitszTerm): HitszTermTimetable {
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
                                parseKcxxItem(kcElem.asJsonObject)?.let { upsertCourse(merged, it) }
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
                        val parsed = parseXszykbRow(row) ?: parseKcxxItem(row)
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

        private fun parseXszykbRow(row: JsonObject): HitszCourseEntry? {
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
            val weeks = parseWeeks(zcRaw, sksj).ifEmpty { (1..16).toList() }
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

        private fun parseKcxxItem(kc: JsonObject): HitszCourseEntry? {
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
            val weekHint = kc.optInt("WEEK", -1).takeIf { it > 0 }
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

        internal fun parseWeeks(zcRaw: String, textHint: String = ""): List<Int> {
            val zc = zcRaw.trim()
            // 1. 位掩码形态（例如 "011111111111111110"，索引 1 对应第 1 周，对齐 EASource.parseWeeksFromZc）
            if (zc.length >= 2 && zc.all { it == '0' || it == '1' }) {
                val weeks = mutableListOf<Int>()
                for (i in 1 until zc.length) {
                    if (zc[i] == '1') weeks += i
                }
                if (weeks.isNotEmpty()) return weeks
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
}
