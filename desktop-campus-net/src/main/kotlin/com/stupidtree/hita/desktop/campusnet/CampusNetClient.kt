package com.stupidtree.hita.desktop.campusnet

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
 * 深澜校园网认证页（`net.hitsz.edu.cn` JSONP）与 8800 自助服务台（`net.hitsz.edu.cn:8800`）纯 JVM 客户端。
 *
 * 隐私与安全红线：
 * - 严禁抓取、解析或缓存 `/users` 页面里的证件号、手机号与住址；
 * - 强制 `Redirect.NEVER` 检测会话失效（302 跳转 `/site/login` 或 CAS）。
 */
class CampusNetClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val srunBaseUrl: String = SRUN_BASE_URL,
    private val selfServiceBaseUrl: String = SELF_SERVICE_BASE_URL,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {

    sealed class CampusNetException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
        class SessionExpired(message: String) : CampusNetException(message)
        class Protocol(message: String) : CampusNetException(message)
        class Network(message: String, cause: Throwable? = null) : CampusNetException(message, cause)
    }

    fun fetchOnlineStatus(): SrunOnlineStatus {
        val base = validateAllowedBaseUrl(srunBaseUrl)
        val callback = "jQuery11240000000000000000_${System.currentTimeMillis()}"
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base/cgi-bin/rad_user_info?callback=${urlEncode(callback)}"))
                .timeout(requestTimeout)
                .header("Accept", "*/*")
                .GET()
                .build(),
        )
        if (resp.statusCode !in 200..299) {
            throw CampusNetException.Protocol("深澜状态接口返回 HTTP ${resp.statusCode}")
        }
        return parseSrunOnlineJsonp(resp.body)
    }

    fun fetch8800Home(session: Srun8800Session): Pair<Srun8800Snapshot, Srun8800Session> {
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { selfServiceBaseUrl })
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base/home"))
                .timeout(requestTimeout)
                .header("Accept", "text/html,application/xhtml+xml,*/*")
                .header("Cookie", sanitizeAndFormatCookies(session.cookies))
                .GET()
                .build(),
        )
        ensureAuthenticated(resp)
        val mergedCookies = LinkedHashMap(session.cookies)
        mergedCookies.putAll(resp.rotatedCookies)
        val snapshot = parse8800HomeHtml(resp.body)
        return snapshot to session.copy(
            baseUrl = base,
            cookies = mergedCookies,
            verifiedAtMillis = System.currentTimeMillis(),
        )
    }

    fun kick8800Device(
        session: Srun8800Session,
        csrfToken: String,
        onlineId: String,
        userMac: String,
    ): Srun8800Session {
        require(csrfToken.isNotBlank()) { "缺少 _csrf-8800 令牌，请先刷新 8800 页面" }
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { selfServiceBaseUrl })
        val form = "_csrf-8800=${urlEncode(csrfToken.trim())}"
        val url = "$base/home/delete?id=${urlEncode(onlineId)}&user_mac=${urlEncode(userMac)}"
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(requestTimeout)
                .header("Accept", "text/html,application/xhtml+xml,*/*")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("Origin", base)
                .header("Referer", "$base/home")
                .header("Cookie", sanitizeAndFormatCookies(session.cookies))
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build(),
        )
        if (resp.statusCode in setOf(401, 403)) {
            throw CampusNetException.SessionExpired("8800 自助服务会话已失效（HTTP ${resp.statusCode}）")
        }
        val loc = resp.location.orEmpty()
        if (resp.statusCode in REDIRECT_CODES && (loc.contains("login", ignoreCase = true) || loc.contains("sso", ignoreCase = true))) {
            throw CampusNetException.SessionExpired("8800 自助服务会话已过期，请重新登录")
        }
        if (resp.statusCode !in setOf(200, 302, 303)) {
            throw CampusNetException.Protocol("下线设备失败（HTTP ${resp.statusCode}）")
        }
        val mergedCookies = LinkedHashMap(session.cookies)
        mergedCookies.putAll(resp.rotatedCookies)
        return session.copy(baseUrl = base, cookies = mergedCookies, verifiedAtMillis = System.currentTimeMillis())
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
            require(uri.scheme == "https") { "校园网自助服务接口仅允许 HTTPS" }
        }
        return clean
    }

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
        val rotatedCookies: Map<String, String>,
    )

    private fun send(request: HttpRequest): RawResponse {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw CampusNetException.Network("请求被取消", e)
        } catch (e: IOException) {
            throw CampusNetException.Network("无法连接校园网服务（请确认处于校园网/内网环境）", e)
        }
        val rotated = parseSetCookieHeaders(response.headers().allValues("Set-Cookie"))
        return RawResponse(
            statusCode = response.statusCode(),
            location = response.headers().firstValue("Location").orElse(null),
            body = response.body().orEmpty(),
            rotatedCookies = rotated,
        )
    }

    private fun ensureAuthenticated(resp: RawResponse) {
        if (resp.statusCode in REDIRECT_CODES || resp.statusCode in setOf(401, 403)) {
            throw CampusNetException.SessionExpired("8800 自助服务登录状态已过期，请重新登录")
        }
        if (resp.statusCode !in 200..299) {
            throw CampusNetException.Protocol("8800 自助服务返回 HTTP ${resp.statusCode}")
        }
        if (resp.body.contains("LoginForm[username]") || resp.body.contains("/site/sso")) {
            if (!resp.body.contains("csrf-token")) {
                throw CampusNetException.SessionExpired("8800 自助服务未登录，请重新登录")
            }
        }
    }

    companion object {
        const val SRUN_BASE_URL = "https://net.hitsz.edu.cn"
        const val SELF_SERVICE_BASE_URL = "https://net.hitsz.edu.cn:8800"
        const val SELF_SERVICE_SSO_URL = "https://net.hitsz.edu.cn:8800/site/sso"
        private val ALLOWED_HOSTS = setOf("net.hitsz.edu.cn")
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val ALLOWED_COOKIES = setOf("PHPSESSID_8800", "_csrf-8800", "lang")

        fun unwrapJsonp(raw: String): String {
            val trimmed = raw.trim()
            val start = trimmed.indexOf('(')
            val end = trimmed.lastIndexOf(')')
            return if (start in 1 until end) trimmed.substring(start + 1, end).trim() else trimmed
        }

        fun parseSrunOnlineJsonp(raw: String): SrunOnlineStatus {
            val unwrapped = unwrapJsonp(raw)
            val root = runCatching { JsonParser.parseString(unwrapped) }
                .getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw CampusNetException.Protocol("深澜 JSONP 响应解析失败")
            val err = root.optString("error").orEmpty()
            val online = err == "ok" && !root.optString("online_ip").isNullOrBlank()
            return SrunOnlineStatus(
                online = online,
                statusText = if (online) "已在线" else if (err == "not_online_error") "当前设备未认证上线" else err.ifBlank { "未知状态" },
                onlineIp = root.optString("online_ip"),
                userMac = root.optString("user_mac"),
                sumBytes = root.optLong("sum_bytes") ?: 0L,
                allBytes = root.optLong("all_bytes") ?: 0L,
                sumSeconds = root.optLong("sum_seconds") ?: 0L,
                userBalance = root.optDouble("user_balance"),
                walletBalance = root.optDouble("wallet_balance"),
                productName = root.optString("products_name"),
                billingName = root.optString("billing_name"),
            )
        }

        fun parse8800HomeHtml(html: String): Srun8800Snapshot {
            val csrf = Regex("""(?is)<meta[^>]*name=["']csrf-token["'][^>]*content=["']([^"']+)["']""")
                .find(html)?.groupValues?.get(1)?.trim()
                ?: Regex("""(?is)name=["']_csrf-8800["'][^>]*value=["']([^"']+)["']""")
                    .find(html)?.groupValues?.get(1)?.trim()
                ?: ""

            val devices = mutableListOf<SrunOnlineDevice>()
            val products = mutableListOf<SrunBillingProduct>()

            val tablePattern = Regex("""(?is)<table[^>]*>(.*?)</table>""")
            val rowPattern = Regex("""(?is)<tr[^>]*>(.*?)</tr>""")
            val cellPattern = Regex("""(?is)<td[^>]*>(.*?)</td>""")
            val headerPattern = Regex("""(?is)<th[^>]*>(.*?)</th>""")

            for (tableMatch in tablePattern.findAll(html)) {
                val tableHtml = tableMatch.groupValues[1]
                val headers = headerPattern.findAll(tableHtml).map { stripHtml(it.groupValues[1]) }.toList()
                val isDeviceTable = headers.any { it.contains("MAC") } || tableHtml.contains("/home/delete?")
                val isProductTable = headers.any { it.contains("计费策略") || it.contains("产品余额") }

                for (rowMatch in rowPattern.findAll(tableHtml)) {
                    val rowHtml = rowMatch.groupValues[1]
                    val cells = cellPattern.findAll(rowHtml).map { stripHtml(it.groupValues[1]) }.toList()
                    if (cells.isEmpty()) continue
                    if (isDeviceTable && cells.size >= 6) {
                        val delMatch = Regex("""/home/delete\?id=([^&"']+)&(?:amp;)?user_mac=([^"'&\s]+)""").find(rowHtml)
                        devices += SrunOnlineDevice(
                            ip = cells[1],
                            loginTime = cells[2],
                            duration = cells[3],
                            productName = cells[4],
                            mac = cells[5],
                            onlineId = delMatch?.groupValues?.get(1),
                        )
                    } else if (isProductTable && cells.size >= 7) {
                        products += SrunBillingProduct(
                            productName = cells[0],
                            billingStrategy = cells[1],
                            usedTraffic = cells[2],
                            usedDuration = cells[3],
                            consumption = cells[4],
                            balance = cells[5],
                            checkoutDate = cells[6],
                        )
                    }
                }
            }

            return Srun8800Snapshot(
                csrfToken = csrf,
                devices = devices,
                products = products,
            )
        }

        fun parseCookieInput(rawInput: String): Map<String, String> {
            val cleaned = rawInput.trim().removePrefix("Cookie:").removePrefix("cookie:").trim()
            require(cleaned.isNotEmpty()) { "请输入 PHPSESSID_8800 或完整 Cookie 字符串" }
            require(cleaned.none { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) {
                "Cookie 包含非法控制字符"
            }
            if (!cleaned.contains('=')) {
                return linkedMapOf("PHPSESSID_8800" to cleaned)
            }
            val parsed = linkedMapOf<String, String>()
            for (part in cleaned.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name in ALLOWED_COOKIES && value.isNotEmpty()) {
                    parsed[name] = value
                }
            }
            require(!parsed["PHPSESSID_8800"].isNullOrBlank()) { "Cookie 中未包含 PHPSESSID_8800" }
            return parsed
        }

        fun sanitizeAndFormatCookies(cookies: Map<String, String>): String {
            require(cookies.isNotEmpty()) { "Cookie 不能为空" }
            val parts = cookies.entries.mapNotNull { (k, v) ->
                val cleanK = k.trim()
                val cleanV = v.trim()
                if (cleanK.isEmpty() || cleanV.isEmpty()) return@mapNotNull null
                require(cleanK.none { it.code < 0x20 || it.code == 0x7F || it == ';' }) { "非法 Cookie 名称" }
                require(cleanV.none { it.code < 0x20 || it.code == 0x7F || it == ';' }) { "非法 Cookie 值" }
                "$cleanK=$cleanV"
            }
            require(parts.isNotEmpty()) { "Cookie 不能为空" }
            return parts.joinToString("; ")
        }

        fun parseSetCookieHeaders(headers: List<String>): Map<String, String> {
            val result = linkedMapOf<String, String>()
            for (raw in headers) {
                val pair = raw.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (name in ALLOWED_COOKIES && value.isNotEmpty() &&
                    value.none { it.code < 0x20 || it.code == 0x7F || it == ';' }
                ) {
                    result[name] = value
                }
            }
            return result
        }

        private fun stripHtml(raw: String): String =
            raw.replace(Regex("""<[^>]+>"""), " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace(Regex("""\s+"""), " ")
                .trim()

        private fun urlEncode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)

        private fun JsonObject.optString(key: String): String? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive) el.asString.trim().takeIf { it.isNotEmpty() } else null
        }

        private fun JsonObject.optLong(key: String): Long? {
            val el = get(key) ?: return null
            return runCatching { if (el.isJsonPrimitive) el.asLong else null }.getOrNull()
        }

        private fun JsonObject.optDouble(key: String): Double? {
            val el = get(key) ?: return null
            return runCatching { if (el.isJsonPrimitive) el.asDouble else null }.getOrNull()
        }
    }
}
