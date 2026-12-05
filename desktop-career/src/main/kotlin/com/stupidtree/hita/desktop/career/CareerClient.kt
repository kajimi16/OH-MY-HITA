package com.stupidtree.hita.desktop.career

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
 * 哈工大（深圳）就业网公开接口（`job.hitsz.edu.cn`）与校区官网学术讲座（`www.hitsz.edu.cn/news/jzlt/list.htm`）客户端。
 *
 * 隐私与安全约束：
 * - 严格采用白名单字段映射，绝不解析、缓存或展示 `lxr`、`lxdh`、`lxrsj`、`sqr`、`sqrsjh` 等个人联系信息；
 * - 所有访问必须通过主站白名单校验。
 */
class CareerClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(12))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val jobBaseUrl: String = JOB_BASE_URL,
    private val campusWebBaseUrl: String = CAMPUS_WEB_BASE_URL,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {

    fun fetchTalksByMonth(yearMonth: String): List<CampusTalk> {
        val cleanMonth = yearMonth.trim()
        require(YEAR_MONTH_REGEX.matches(cleanMonth)) { "月份格式需为 YYYY-MM：$cleanMonth" }
        val base = validateAllowedBaseUrl(jobBaseUrl)
        val payload = sendPostForm(
            url = "$base/zhxy-szxszyfzpt/listZczphxx",
            form = mapOf("info" to """{"zphrq":"$cleanMonth"}"""),
        )
        val root = parseEnvelope(payload, "专场宣讲会")
        val module = root.optObject("module") ?: return emptyList()
        val list = module.getAsJsonArray("zczph") ?: return emptyList()
        return list.mapNotNull { elem ->
            if (!elem.isJsonObject) return@mapNotNull null
            val o = elem.asJsonObject
            val id = o.optString("id") ?: return@mapNotNull null
            val title = o.optString("zczphmc") ?: return@mapNotNull null
            val company = o.optString("dwmc") ?: ""
            val date = o.optString("zphrq") ?: cleanMonth
            CampusTalk(
                id = id,
                title = title,
                company = company,
                industry = o.optString("dwhymc"),
                companyScale = o.optString("dwgmmc"),
                date = date,
                startTime = o.optString("kssj"),
                endTime = o.optString("jssj"),
                venue = o.optString("zphcd"),
                capacity = o.optString("rnrs"),
                format = o.optString("jbxs"),
            )
        }
    }

    fun fetchRecruitments(jobType: String = "0"): List<JobRecruitment> {
        val cleanType = if (jobType == "1") "1" else "0"
        val base = validateAllowedBaseUrl(jobBaseUrl)
        val payload = sendPostForm(
            url = "$base/zhxy-szxszyfzpt/listZpxx",
            form = mapOf("info" to """{"zplx":"$cleanType"}"""),
        )
        val root = parseEnvelope(payload, "招聘信息")
        val arr = root.get("module")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            if (!elem.isJsonObject) return@mapNotNull null
            val o = elem.asJsonObject
            val id = o.optString("id") ?: return@mapNotNull null
            val title = o.optString("zpxxmc") ?: return@mapNotNull null
            // 白名单映射：故意忽略 lxr / lxdh / lxrsj / sqr / sqrsjh
            JobRecruitment(
                id = id,
                company = o.optString("dwmc").orEmpty(),
                title = title,
                jobType = o.optString("zplx") ?: cleanType,
                industry = o.optString("dwhy"),
                companyScale = o.optString("dwgm"),
                companyNature = o.optString("dwxz"),
                province = o.optString("gzddshengmc"),
                city = o.optString("gzddmc"),
                requiresBachelor = o.optString("bkxlyq") == "1",
                requiresMaster = o.optString("ssxlyq") == "1",
                requiresPhd = o.optString("bsxlyq") == "1",
                startDate = o.optString("zpksrq"),
                endDate = o.optString("zpjsrq"),
                applyChannel = o.optString("jltdfs"),
                publishedAt = o.optString("fbsj"),
                pinned = o.optInt("sfzd") == 1,
            )
        }
    }

    fun fetchNotices(): List<CareerNotice> {
        val base = validateAllowedBaseUrl(jobBaseUrl)
        val payload = sendPostForm(
            url = "$base/zhxy-szxszyfzpt/listTzgg",
            form = emptyMap(),
        )
        val root = parseEnvelope(payload, "就业通知")
        val arr = root.get("module")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            if (!elem.isJsonObject) return@mapNotNull null
            val o = elem.asJsonObject
            val id = o.optString("id") ?: return@mapNotNull null
            val title = o.optString("fbxxbt") ?: return@mapNotNull null
            CareerNotice(
                id = id,
                title = title,
                publishedAt = o.optString("fbsj"),
                pinned = o.optInt("sfzd") == 1,
                targetUrl = o.optString("tzurl")?.takeIf { it.startsWith("https://") || it.startsWith("/") },
            )
        }
    }

    fun fetchAcademicLectures(): List<AcademicLecture> {
        val base = validateAllowedBaseUrl(campusWebBaseUrl)
        val html = sendGet("$base/news/jzlt/list.htm")
        return parseLecturesHtml(html, base)
    }

    fun jobPortalUrl(): String = "${validateAllowedBaseUrl(jobBaseUrl)}/zhxy-szxszyfzpt/"
    fun lecturesListUrl(): String = "${validateAllowedBaseUrl(campusWebBaseUrl)}/news/jzlt/list.htm"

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

    private fun parseEnvelope(raw: String, label: String): JsonObject {
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw IOException("$label 响应不是合法 JSON")
        val ok = root.get("isSuccess")?.takeIf { it.isJsonPrimitive }?.asBoolean
        if (ok == false) {
            val msg = root.optString("msg") ?: "服务端返回失败"
            throw IOException("$label 加载失败：$msg")
        }
        return root
    }

    private fun sendPostForm(url: String, form: Map<String, String>): String {
        val encoded = form.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, StandardCharsets.UTF_8)}=${URLEncoder.encode(v, StandardCharsets.UTF_8)}"
        }
        val request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(requestTimeout)
            .header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(encoded, StandardCharsets.UTF_8))
            .build()
        return executeText(request, url)
    }

    private fun sendGet(url: String): String {
        val request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(requestTimeout)
            .header("Accept", "text/html,application/xhtml+xml,*/*")
            .GET()
            .build()
        return executeText(request, url)
    }

    private fun executeText(request: HttpRequest, url: String): String {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("请求已取消", e)
        }
        if (response.statusCode() !in 200..299) {
            throw IOException("HTTP ${response.statusCode()}（$url）")
        }
        return response.body().orEmpty()
    }

    companion object {
        const val JOB_BASE_URL = "https://job.hitsz.edu.cn"
        const val CAMPUS_WEB_BASE_URL = "https://www.hitsz.edu.cn"
        private val YEAR_MONTH_REGEX = Regex("""\d{4}-\d{2}""")
        private val ALLOWED_HOSTS = setOf("job.hitsz.edu.cn", "www.hitsz.edu.cn")
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val DATE_REGEX = Regex("""\b\d{4}[-/.]\d{2}[-/.]\d{2}\b""")

        internal fun parseLecturesHtml(html: String, baseUrl: String): List<AcademicLecture> {
            val anchorRegex = Regex("""(?is)<a[^>]*href="([^"]*?/news/\d{4}/\d{4}/c\d+a\d+/page\.htm)"[^>]*>(.*?)</a>""")
            val seen = LinkedHashMap<String, AcademicLecture>()
            val cleanBase = baseUrl.trimEnd('/')
            for (match in anchorRegex.findAll(html)) {
                val rawHref = match.groupValues[1].trim()
                val title = match.groupValues[2].replace(HTML_TAG_REGEX, " ").replace(Regex("""\s+"""), " ").trim()
                if (title.isBlank()) continue
                val fullUrl = when {
                    rawHref.startsWith("https://") || rawHref.startsWith("http://") -> rawHref
                    rawHref.startsWith("/") -> "$cleanBase$rawHref"
                    else -> "$cleanBase/$rawHref"
                }
                val windowEnd = (match.range.last + 220).coerceAtMost(html.length)
                val dateMatch = DATE_REGEX.find(html.substring(match.range.last, windowEnd))
                    ?: Regex("""/news/(\d{4})/(\d{2})(\d{2})/""").find(rawHref)?.let { m ->
                        val norm = "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}"
                        return@let DATE_REGEX.find(norm)
                    }
                seen.putIfAbsent(
                    fullUrl,
                    AcademicLecture(
                        title = title,
                        url = fullUrl,
                        publishDate = dateMatch?.value?.replace('/', '-'),
                    ),
                )
            }
            return seen.values.toList()
        }

        private fun JsonObject.optObject(key: String): JsonObject? {
            val el: JsonElement = get(key) ?: return null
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
    }
}
