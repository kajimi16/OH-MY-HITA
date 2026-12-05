package com.stupidtree.hita.desktop.resources

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 教师主页（`homepage.hit.edu.cn`）、深圳雨课堂 Pro（`course.hitsz.edu.cn`）与哈工大正版软件（`zb.hit.edu.cn`）客户端。
 *
 * 均访问公开只读接口，零第三方依赖。
 */
class ResourcesClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val teacherBaseUrl: String = TEACHER_BASE_URL,
    private val rainBaseUrl: String = RAIN_BASE_URL,
    private val softwareBaseUrl: String = SOFTWARE_BASE_URL,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {

    fun searchTeachers(rawQuery: String): List<TeacherSummary> {
        val queries = normalizeTeacherQueries(rawQuery)
        require(queries.isNotEmpty()) { "请输入教师姓名关键词" }
        val base = validateAllowedBaseUrl(teacherBaseUrl)
        val merged = LinkedHashMap<String, TeacherSummary>()

        for (q in queries) {
            val enc = urlEncode(q)
            val body = sendGet(
                url = "$base/hompage/findTeachersByName.do?userName=$enc",
                headers = mapOf(
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                    "X-Requested-With" to "XMLHttpRequest",
                ),
            )
            val root = parseJsonObject(body) ?: continue
            // 实测无结果时 totalCount 仍可能非零，必须严格以 rows 是否为空判断。
            val rows = root.getAsJsonArray("rows") ?: continue
            for (elem in rows) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val id = obj.optString("id") ?: continue
                val name = obj.optString("userName") ?: continue
                merged.putIfAbsent(
                    id,
                    TeacherSummary(
                        id = id,
                        name = name,
                        urlSlug = obj.optString("url").orEmpty(),
                        department = obj.optString("department"),
                    ),
                )
                if (merged.size >= 30) break
            }
            if (merged.size >= 30) break
        }
        return merged.values.toList()
    }

    fun fetchTeacherDetail(summary: TeacherSummary): TeacherDetail {
        val base = validateAllowedBaseUrl(teacherBaseUrl)
        val pageHtml = if (summary.urlSlug.isNotBlank()) {
            val slug = summary.urlSlug.trim('/')
            runCatching {
                sendGet(
                    url = "$base/$slug?id=${urlEncode(summary.id)}",
                    headers = mapOf("Accept" to "text/html,application/xhtml+xml"),
                )
            }.getOrDefault("")
        } else {
            ""
        }

        val bodyHtml = runCatching {
            sendPostForm(
                url = "$base/TeacherHome/teacherBody.do",
                form = mapOf("id" to summary.id),
                headers = mapOf(
                    "Accept" to "text/html,application/xhtml+xml,*/*;q=0.8",
                    "X-Requested-With" to "XMLHttpRequest",
                ),
            )
        }.getOrDefault("")

        return parseTeacherDetail(summary, pageHtml, bodyHtml)
    }

    fun fetchRainClassifies(): List<RainClassify> {
        val base = validateAllowedBaseUrl(rainBaseUrl)
        val body = sendGet(
            url = "$base/mooc-api/v1/lms/get_classify_list/?micro_id=250&has_product_classify=1&term=latest&uv_id=$RAIN_UV_ID",
            headers = rainHeaders(),
        )
        val root = parseJsonObject(body) ?: return emptyList()
        val data = root.optObject("data") ?: return emptyList()
        val list = data.getAsJsonArray("classify_list") ?: return emptyList()
        return list.mapNotNull { elem ->
            if (!elem.isJsonObject) return@mapNotNull null
            val obj = elem.asJsonObject
            val id = obj.optLong("id") ?: return@mapNotNull null
            val name = obj.optString("name") ?: return@mapNotNull null
            RainClassify(id = id, name = name)
        }
    }

    fun searchRainCourses(
        query: String = "",
        classifyId: Long? = null,
        page: Int = 1,
        pageSize: Int = 12,
    ): Pair<Int, List<RainCourseSummary>> {
        val base = validateAllowedBaseUrl(rainBaseUrl)
        val reqObj = JsonObject().apply {
            addProperty("page", page.coerceAtLeast(1))
            addProperty("page_size", pageSize.coerceIn(1, 30))
            addProperty("appid", 10000)
            addProperty("query", query.trim())
            if (classifyId != null) {
                addProperty("classify", classifyId)
            }
        }
        val body = sendPostJson(
            url = "$base/mooc-api/v1/lms/get_product_list/?term=latest&uv_id=$RAIN_UV_ID",
            jsonBody = reqObj.toString(),
            headers = rainHeaders(),
        )
        val root = parseJsonObject(body) ?: throw IOException("深圳雨课堂返回格式异常")
        val data = root.optObject("data") ?: return 0 to emptyList()
        val count = data.optInt("count") ?: 0
        val arr = data.getAsJsonArray("product_list") ?: return count to emptyList()
        val courses = arr.mapNotNull { elem ->
            if (!elem.isJsonObject) return@mapNotNull null
            val obj = elem.asJsonObject
            val productId = obj.optLong("id") ?: return@mapNotNull null
            val name = obj.optString("name") ?: return@mapNotNull null
            val classroomId = obj.optFirstArrayLong("classroom_id")
            val categories = obj.optStringArray("classify_name")
            val teacherName = extractFirstRainTeacher(obj.get("teacher"))
            RainCourseSummary(
                productId = productId,
                classroomId = classroomId,
                name = name,
                shortIntro = obj.optString("short_intro"),
                sellTypeName = obj.optString("sell_type_name"),
                teacherName = teacherName,
                categories = categories,
                enrollCount = obj.optInt("enroll_num_v4") ?: 0,
                sign = obj.optString("sign"),
            )
        }
        return count to courses
    }

    fun fetchRainCourseDetail(classroomId: Long): RainCourseDetail {
        require(classroomId > 0) { "classroomId 必须为正整数" }
        val base = validateAllowedBaseUrl(rainBaseUrl)
        val body = sendGet(
            url = "$base/mooc-api/v1/lms/product/get_course_detail/?cid=$classroomId&term=latest&uv_id=$RAIN_UV_ID",
            headers = rainHeaders(),
        )
        val root = parseJsonObject(body) ?: throw IOException("课程详情响应不是合法 JSON")
        val data = root.optObject("data") ?: throw IOException("未找到课程详情数据")
        val basic = data.optObject("basic_data") ?: data
        val teachers = mutableListOf<String>()
        basic.getAsJsonArray("teacher_list")?.forEach { t ->
            if (t.isJsonObject) {
                t.asJsonObject.optString("name")?.let { teachers += it }
            }
        }
        if (teachers.isEmpty()) {
            extractFirstRainTeacher(basic.get("teacher"))?.let { teachers += it }
        }
        return RainCourseDetail(
            classroomId = classroomId,
            name = basic.optString("name") ?: "未命名课程",
            shortIntro = basic.optString("short_intro"),
            credit = basic.optDouble("credit"),
            hours = basic.optDouble("hours"),
            teachers = teachers.distinct(),
            description = basic.optString("long_intro")?.let(::stripHtml)?.ifBlank { null },
        )
    }

    fun fetchSoftwareCatalog(categoryId: Int? = null): List<LicensedSoftwareItem> {
        val base = validateAllowedBaseUrl(softwareBaseUrl)
        val suffix = if (categoryId != null) "/soft?categoryid=$categoryId" else "/soft"
        val html = sendGet(
            url = "$base$suffix",
            headers = mapOf("Accept" to "text/html,application/xhtml+xml"),
        )
        return parseSoftwareCatalogHtml(html, categoryId)
    }

    fun fetchSoftwareDetail(item: LicensedSoftwareItem): LicensedSoftwareDetail {
        val base = validateAllowedBaseUrl(softwareBaseUrl)
        val path = item.detailPath.let { if (it.startsWith("/")) it else "/$it" }
        val html = sendGet(
            url = "$base$path",
            headers = mapOf("Accept" to "text/html,application/xhtml+xml"),
        )
        return LicensedSoftwareDetail(
            item = item,
            versions = parseSoftwareVersionsFromHtml(html),
        )
    }

    fun softwareDetailUrl(item: LicensedSoftwareItem): String {
        val base = validateAllowedBaseUrl(softwareBaseUrl)
        val path = item.detailPath.let { if (it.startsWith("/")) it else "/$it" }
        return "$base$path"
    }

    fun teacherSearchPageUrl(query: String): String {
        val base = validateAllowedBaseUrl(teacherBaseUrl)
        return "$base/search-teacher-by-phoneticize?condition=${urlEncode(query.trim())}"
    }

    fun rainCourseUrl(summary: RainCourseSummary): String {
        val base = validateAllowedBaseUrl(rainBaseUrl)
        val sign = summary.sign?.takeIf { it.isNotBlank() }
        return if (sign != null) "$base/pro/portal/course/${urlEncode(sign)}" else base
    }

    private fun validateAllowedBaseUrl(url: String): String {
        val clean = url.trim().trimEnd('/')
        val uri = URI.create(clean)
        val host = uri.host?.lowercase().orEmpty()
        val allowed = ALLOWED_HOSTS + extraAllowedHosts.map { it.lowercase() }
        require(uri.scheme in setOf("http", "https") && host in allowed) {
            "禁止访问白名单之外的地址：$host"
        }
        if ("127.0.0.1" !in extraAllowedHosts && "localhost" !in extraAllowedHosts) {
            require(uri.scheme == "https") { "正式校园接口仅允许 HTTPS" }
        }
        return clean
    }

    private fun rainHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json, text/plain, */*",
        "university-id" to RAIN_UV_ID.toString(),
        "platform-id" to "3",
        "xtbz" to "cloud",
        "terminal-type" to "web",
        "x-client" to "web",
    )

    private fun sendGet(url: String, headers: Map<String, String>): String {
        val builder = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(requestTimeout)
            .GET()
        headers.forEach { (k, v) -> builder.header(k, v) }
        val response = execute(builder.build())
        if (response.statusCode() !in 200..299) {
            throw IOException("HTTP ${response.statusCode()}（$url）")
        }
        return response.body().orEmpty()
    }

    private fun sendPostJson(url: String, jsonBody: String, headers: Map<String, String>): String {
        val builder = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(requestTimeout)
            .header("Content-Type", "application/json; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
        headers.forEach { (k, v) -> builder.header(k, v) }
        val response = execute(builder.build())
        if (response.statusCode() !in 200..299) {
            throw IOException("HTTP ${response.statusCode()}（$url）")
        }
        return response.body().orEmpty()
    }

    private fun sendPostForm(url: String, form: Map<String, String>, headers: Map<String, String>): String {
        val encodedBody = form.entries.joinToString("&") { (k, v) ->
            "${urlEncode(k)}=${urlEncode(v)}"
        }
        val builder = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(requestTimeout)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(encodedBody, StandardCharsets.UTF_8))
        headers.forEach { (k, v) -> builder.header(k, v) }
        val response = execute(builder.build())
        if (response.statusCode() !in 200..299) {
            throw IOException("HTTP ${response.statusCode()}（$url）")
        }
        return response.body().orEmpty()
    }

    private fun execute(request: HttpRequest): HttpResponse<String> = try {
        httpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw IOException("请求已取消", e)
    }

    companion object {
        const val TEACHER_BASE_URL = "https://homepage.hit.edu.cn"
        const val RAIN_BASE_URL = "https://course.hitsz.edu.cn"
        const val SOFTWARE_BASE_URL = "https://zb.hit.edu.cn"
        private const val RAIN_UV_ID = 2734

        val SOFTWARE_CATEGORIES: List<Pair<Int?, String>> = listOf(
            null to "全部",
            2 to "操作系统",
            3 to "办公软件",
            5 to "科学计算",
            6 to "开发工具",
            8 to "工程设计",
            12 to "科研绘图",
            13 to "安全工具",
        )

        private val ALLOWED_HOSTS = setOf(
            "homepage.hit.edu.cn",
            "faculty.hitsz.edu.cn",
            "course.hitsz.edu.cn",
            "zb.hit.edu.cn",
        )

        private val HONORIFIC_REGEX = Regex("""(老师|教师|teacher|先生|女士)$""", RegexOption.IGNORE_CASE)
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val WHITESPACE_REGEX = Regex("""[ \t\r\n]+""")

        fun normalizeTeacherQueries(rawQuery: String): List<String> =
            rawQuery.split(',', '，', ';', '；')
                .map { it.trim().replace(HONORIFIC_REGEX, "").trim() }
                .filter { it.isNotEmpty() }
                .distinct()

        internal fun parseTeacherDetail(
            summary: TeacherSummary,
            pageHtml: String,
            bodyHtml: String,
        ): TeacherDetail {
            val contacts = Regex("""(?is)<ul[^>]*class="[^"]*cont[^"]*"[^>]*>(.*?)</ul>""")
                .find(pageHtml)?.groupValues?.get(1)
                ?.let { ul ->
                    Regex("""(?is)<li[^>]*>(.*?)</li>""").findAll(ul)
                        .map { stripHtml(it.groupValues[1]) }
                        .filter { it.isNotBlank() }
                        .toList()
                }
                .orEmpty()

            val sections = parseTeacherBodySections(bodyHtml)
            return TeacherDetail(
                summary = summary,
                post = extractByClass(pageHtml, "user-post"),
                label = extractByClass(pageHtml, "user-label"),
                position = extractByClass(pageHtml, "user-position"),
                describe = extractByClass(pageHtml, "user-describe"),
                contacts = contacts,
                sections = sections,
            )
        }

        private fun extractByClass(html: String, cssClass: String): String? {
            if (html.isBlank()) return null
            val pattern = Regex("""(?is)<[a-z0-9]+[^>]*class="[^"]*\b${Regex.escape(cssClass)}\b[^"]*"[^>]*>(.*?)</[a-z0-9]+>""")
            return pattern.find(html)?.groupValues?.get(1)?.let(::stripHtml)?.takeIf { it.isNotBlank() }
        }

        private fun parseTeacherBodySections(bodyHtml: String): List<TeacherSection> {
            if (bodyHtml.isBlank()) return emptyList()
            val tabPattern = Regex("""(?is)<li[^>]*data-class="([^"]*tab[^"]*)"[^>]*>(.*?)</li>""")
            val results = mutableListOf<TeacherSection>()
            for (match in tabPattern.findAll(bodyHtml)) {
                val dataClass = match.groupValues[1].trim()
                if (dataClass.equals("ptaben", ignoreCase = true) || dataClass.contains("En") && dataClass.contains("pTab", ignoreCase = true)) {
                    continue
                }
                val tabTitle = stripHtml(match.groupValues[2]).ifBlank { dataClass }
                val blockPattern = Regex("""(?is)<div[^>]*id="${Regex.escape(dataClass)}"[^>]*>(.*?)</div>""")
                val rawBlock = blockPattern.find(bodyHtml)?.groupValues?.get(1).orEmpty()
                val cleaned = stripHtml(rawBlock)
                if (cleaned.isNotBlank()) {
                    results += TeacherSection(title = tabTitle, content = cleaned)
                }
            }
            return results
        }

        internal fun parseSoftwareCatalogHtml(html: String, categoryId: Int?): List<LicensedSoftwareItem> {
            val catLabel = SOFTWARE_CATEGORIES.firstOrNull { it.first == categoryId }?.second
            val pattern = Regex("""(?is)<a[^>]*href="([^"]*/soft/detail/(\d+))"[^>]*>(.*?)</a>""")
            val seen = LinkedHashMap<String, LicensedSoftwareItem>()
            for (match in pattern.findAll(html)) {
                val href = match.groupValues[1].trim()
                val softwareId = match.groupValues[2].trim()
                val rawText = stripHtml(match.groupValues[3])
                if (rawText.isBlank()) continue
                seen.putIfAbsent(
                    softwareId,
                    LicensedSoftwareItem(
                        softwareId = softwareId,
                        title = rawText,
                        detailPath = href.substringAfter(SOFTWARE_BASE_URL).ifBlank { "/soft/detail/$softwareId" },
                        category = catLabel,
                    ),
                )
            }
            return seen.values.toList()
        }

        internal fun parseSoftwareVersionsFromHtml(html: String): List<LicensedSoftwareVersion> {
            val versions = LinkedHashMap<String, LicensedSoftwareVersion>()
            val objPattern = Regex("""\{[^{}]*"versionid"\s*:\s*"?([^",}]+)"?[^{}]*\}""")
            for (match in objPattern.findAll(html)) {
                val snippet = match.value
                val obj = runCatching { JsonParser.parseString(snippet) }
                    .getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val vid = obj.optString("versionid") ?: continue
                val name = obj.optString("versionName")
                    ?: obj.optString("name")
                    ?: obj.optString("edition")
                    ?: "版本 #$vid"
                val md5 = obj.optString("md5")?.takeIf { it.matches(Regex("[0-9a-fA-F]{32}")) }
                val sort = obj.optInt("sort") ?: versions.size
                versions.putIfAbsent(vid, LicensedSoftwareVersion(vid, name, md5, sort))
            }
            return versions.values.sortedBy { it.sort }
        }

        internal fun stripHtml(raw: String): String =
            raw.replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), " ")
                .replace(Regex("""(?i)<br\s*/?>|</p>|</tr>|</li>"""), "\n")
                .replace(HTML_TAG_REGEX, " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .lines()
                .map { it.replace(WHITESPACE_REGEX, " ").trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")

        private fun extractFirstRainTeacher(elem: JsonElement?): String? {
            if (elem == null || elem.isJsonNull) return null
            if (elem.isJsonObject) return elem.asJsonObject.optString("name")
            if (elem.isJsonArray) {
                return elem.asJsonArray.firstOrNull { it.isJsonObject }?.asJsonObject?.optString("name")
            }
            return null
        }

        private fun parseJsonObject(raw: String): JsonObject? =
            runCatching { JsonParser.parseString(raw) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject

        private fun JsonObject.optObject(key: String): JsonObject? {
            val el = get(key) ?: return null
            return if (el.isJsonObject) el.asJsonObject else null
        }

        private fun JsonObject.optString(key: String): String? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive) el.asString.trim().takeIf { it.isNotEmpty() } else null
        }

        private fun JsonObject.optInt(key: String): Int? {
            val el = get(key) ?: return null
            return runCatching { if (el.isJsonPrimitive) el.asInt else null }.getOrNull()
        }

        private fun JsonObject.optLong(key: String): Long? {
            val el = get(key) ?: return null
            return runCatching { if (el.isJsonPrimitive) el.asLong else null }.getOrNull()
        }

        private fun JsonObject.optDouble(key: String): Double? {
            val el = get(key) ?: return null
            return runCatching { if (el.isJsonPrimitive) el.asDouble else null }.getOrNull()
        }

        private fun JsonObject.optFirstArrayLong(key: String): Long? {
            val arr = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            return runCatching { arr.firstOrNull()?.asLong }.getOrNull()
        }

        private fun JsonObject.optStringArray(key: String): List<String> {
            val arr = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            return arr.mapNotNull { el ->
                if (el.isJsonPrimitive) el.asString.trim().takeIf { it.isNotEmpty() } else null
            }
        }

        private fun urlEncode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)
    }
}
