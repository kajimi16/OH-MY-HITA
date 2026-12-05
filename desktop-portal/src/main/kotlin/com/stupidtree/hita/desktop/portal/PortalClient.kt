package com.stupidtree.hita.desktop.portal

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 深圳综合信息门户（`https://dxcdp.hitsz.edu.cn`）纯 JVM 协议客户端。
 *
 * 覆盖：
 * - 两段式鉴权：`GET /portal-api/ssologin?t=<ticket>`（带 `Referer: https://dxcdp.hitsz.edu.cn/portal/`）换取 `token`；
 * - 校园卡余额/汇总/分页流水（`fen -> yuan`）；
 * - 6 类官方资讯 JSON、图书借阅、我的办事申请、校内应用入口；
 * - 羽毛球场地查询、用户信息与人工滑块校验后的预约写接口（`/api/...`）。
 */
class PortalClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson = Gson()

    sealed class PortalException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
        class SessionExpired(message: String) : PortalException(message)
        class Protocol(message: String) : PortalException(message)
        class Network(message: String, cause: Throwable? = null) : PortalException(message, cause)
    }

    fun exchangeTicket(ticket: String, targetBaseUrl: String = baseUrl): PortalSession {
        val cleanTicket = ticket.trim()
        require(cleanTicket.isNotEmpty()) { "CAS 票据 t 不能为空" }
        val base = validateAllowedBaseUrl(targetBaseUrl, extraAllowedHosts)
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base/portal-api/ssologin?t=${urlEncode(cleanTicket)}"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Referer", "$base/portal/")
                .GET()
                .build(),
        )
        val envelope = parseSuccessEnvelope(resp)
        val rawToken = envelope.get("data")?.asStringOrNull()
            ?: throw PortalException.Protocol("ssologin 未返回有效 token")
        val cleanToken = unwrapTokenValue(rawToken)
        return PortalSession(
            baseUrl = base,
            token = cleanToken,
            verifiedAtMillis = System.currentTimeMillis(),
        )
    }

    fun fetchUserProfile(session: PortalSession): PortalUserProfile {
        val obj = getPortalJson(session, "/portal-api/system/getUserInfo")
        val data = obj.getAsJsonObjectOrNull("data")
            ?: throw PortalException.Protocol("用户信息响应缺少 data")
        return PortalUserProfile(
            id = data.string("id"),
            loginName = data.string("loginName") ?: data.string("zgh"),
            name = data.string("name") ?: data.string("xm"),
            userType = data.string("userType"),
            department = data.string("bmmc"),
            office = data.string("office"),
        )
    }

    fun fetchCardSummary(session: PortalSession, includeSpending: Boolean = true): CampusCardSummary {
        val summaryObj = getPortalJson(session, "/portal-api/index/getBillSummaryBySno")
        val data = summaryObj.getAsJsonObjectOrNull("data")
            ?: throw PortalException.Protocol("校园卡余额响应缺少 data")
        val balanceElem = data.get("cardbalance")
            ?: throw PortalException.Protocol("校园卡余额响应缺少 cardbalance")
        val balanceFen = parseFenValue(balanceElem)
        val balanceYuan = formatFenToYuan(balanceElem)
            ?: throw PortalException.Protocol("校园卡余额格式异常")
        val cardStatus = data.string("flagname") ?: "未知"
        val updatedTime = data.string("procdatetime").orEmpty()

        var yesterday: String? = null
        var week: String? = null
        var month: String? = null
        if (includeSpending) {
            try {
                val spendingObj = getPortalJson(session, "/portal-api/index/getCountYkt")
                val sp = spendingObj.getAsJsonObjectOrNull("data")
                if (sp != null) {
                    yesterday = sp.string("yesterdayAmount")
                    week = sp.string("weekAmount")
                    month = sp.string("monthAmount")
                }
            } catch (expired: PortalException.SessionExpired) {
                throw expired
            } catch (_: PortalException) {
                // 文档约定：消费汇总为附加信息，失败时静默降级。
            }
        }

        return CampusCardSummary(
            balanceFen = balanceFen,
            balanceYuan = balanceYuan,
            cardStatus = cardStatus,
            updatedTime = updatedTime,
            yesterdaySpending = yesterday,
            weekSpending = week,
            monthSpending = month,
        )
    }

    fun fetchCardTransactions(
        session: PortalSession,
        pageNum: Int = 1,
        pageSize: Int = 20,
        beginTime: String? = null,
        endTime: String? = null,
    ): CampusCardTransactionsPage {
        val safePage = pageNum.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val query = buildString {
            append("status=1&pageNum=").append(safePage)
            append("&pageSize=").append(safeSize)
            beginTime?.trim()?.takeIf { it.isNotEmpty() }?.let {
                append("&beginTime=").append(urlEncode(it))
            }
            endTime?.trim()?.takeIf { it.isNotEmpty() }?.let {
                append("&endTime=").append(urlEncode(it))
            }
        }
        val obj = getPortalJson(session, "/portal-api/index/getBillDetailList?$query")
        val total = obj.int("total") ?: 0
        val rows = obj.getAsJsonArrayOrNull("rows") ?: JsonArray()
        val items = rows.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val amountElem = row.get("tranamt")
            val amountFen = amountElem?.let(::parseFenValue)
            val amountYuan = amountElem?.let(::formatFenToYuan) ?: "0.00"
            CampusCardTransaction(
                amountFen = amountFen,
                amountYuan = amountYuan,
                effectDate = row.string("effectdate").orEmpty(),
                merchantName = row.string("mercname") ?: row.string("tranname") ?: "未知商户",
                transactionName = row.string("tranname").orEmpty(),
            )
        }
        return CampusCardTransactionsPage(
            total = total,
            pageNum = safePage,
            pageSize = safeSize,
            items = items,
        )
    }

    fun fetchNewsFeed(
        session: PortalSession,
        category: PortalNewsCategory,
        pageNum: Int = 1,
        pageSize: Int = 15,
    ): List<PortalNewsItem> {
        val safePage = pageNum.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val obj = getPortalJson(
            session,
            "/portal-api/info/${category.endpoint}?pageNum=$safePage&pageSize=$safeSize",
        )
        val data = obj.getAsJsonArrayOrNull("data") ?: return emptyList()
        return data.mapNotNull { parseNewsElement(it) }
    }

    fun fetchBookBorrows(
        session: PortalSession,
        pageNum: Int = 1,
        pageSize: Int = 20,
    ): PortalBookBorrowPage {
        val safePage = pageNum.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val obj = getPortalJson(
            session,
            "/portal-api/index/getBookDetailList?pageNum=$safePage&pageSize=$safeSize",
        )
        val total = obj.int("total") ?: 0
        val page = obj.int("pageNum") ?: safePage
        val rows = obj.getAsJsonArrayOrNull("rows") ?: JsonArray()
        val items = rows.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val title = row.string("bookName") ?: row.string("title") ?: return@mapNotNull null
            PortalBookBorrow(
                bookName = title,
                borrowDate = row.string("borrowDate").orEmpty(),
                dueDate = row.string("dueDate") ?: row.string("returnDate").orEmpty(),
                status = row.string("status").orEmpty(),
            )
        }
        return PortalBookBorrowPage(total = total, pageNum = page, items = items)
    }

    fun fetchMyApplies(
        session: PortalSession,
        status: String = "0",
        pageNum: Int = 1,
        pageSize: Int = 20,
    ): PortalMyApplyPage {
        val safeStatus = if (status == "1") "1" else "0"
        val safePage = pageNum.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val obj = getPortalJson(
            session,
            "/portal-api/personal/myApply?status=$safeStatus&pageNum=$safePage&pageSize=$safeSize",
        )
        val data = obj.getAsJsonObjectOrNull("data")
        val list = data?.getAsJsonArrayOrNull("list")
            ?: obj.getAsJsonArrayOrNull("rows")
            ?: JsonArray()
        val total = data?.int("total") ?: obj.int("total") ?: list.size()
        val page = data?.int("pageNum") ?: safePage
        val size = data?.int("pageSize") ?: safeSize
        val items = list.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val title = row.string("title")
                ?: row.string("serviceName")
                ?: row.string("appName")
                ?: row.string("procName")
                ?: row.string("name")
                ?: row.string("applyName")
                ?: "未命名申请"
            val itemStatus = row.string("statusName")
                ?: row.string("nodeName")
                ?: row.string("state")
                ?: row.string("status")
                ?: if (safeStatus == "1") "已完成" else "进行中"
            val time = row.string("applyTime")
                ?: row.string("createTime")
                ?: row.string("updateTime")
                ?: row.string("time")
                ?: ""
            PortalMyApplyItem(
                id = row.string("id") ?: row.string("applyId") ?: row.string("procInstId"),
                title = title,
                status = itemStatus,
                time = time,
                url = row.string("url") ?: row.string("entrance"),
            )
        }
        return PortalMyApplyPage(total = total, pageNum = page, pageSize = size, items = items)
    }

    fun fetchAppEntrances(session: PortalSession): List<PortalAppEntrance> =
        parseAppEntrances(getPortalJson(session, "/portal-api/index/getAppEntrances"))

    fun fetchHotAppEntrances(session: PortalSession): List<PortalAppEntrance> =
        parseAppEntrances(getPortalJson(session, "/portal-api/index/getHotAppEntrances"))

    fun fetchBadmintonCourts(session: PortalSession): List<BadmintonCourt> {
        val obj = getBizJson(session, "/api/dspBdmResource/list")
        val rows = obj.getAsJsonArrayOrNull("rows")
            ?: obj.getAsJsonArrayOrNull("data")
            ?: return emptyList()
        return rows.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = row.string("id") ?: return@mapNotNull null
            val name = row.string("bdmName") ?: row.string("name") ?: id
            BadmintonCourt(
                id = id,
                name = name,
                location = row.string("location").orEmpty(),
                status = row.string("status").orEmpty(),
            )
        }
    }

    fun fetchBadmintonUserInfo(session: PortalSession): BadmintonUserInfo {
        val obj = getBizJson(session, "/api/system/getUserInfo")
        val data = obj.getAsJsonObjectOrNull("data")
            ?: throw PortalException.Protocol("业务用户信息响应缺少 data")
        return BadmintonUserInfo(
            name = data.string("xm") ?: data.string("name").orEmpty(),
            personId = data.string("zgh") ?: data.string("loginName").orEmpty(),
            unitName = data.string("bmmc").orEmpty(),
            contact = data.string("contact")
                ?: data.string("phone")
                ?: data.string("mobile")
                ?: "",
        )
    }

    fun fetchBadmintonOptionalTimes(session: PortalSession, bdmId: String): List<BadmintonDaySchedule> {
        require(bdmId.isNotBlank()) { "bdmId 不能为空" }
        val obj = getBizJson(session, "/api/dspApproveApplyBdm/getOptionalTime?bdmId=${urlEncode(bdmId.trim())}")
        val data = obj.getAsJsonArrayOrNull("data") ?: return emptyList()
        return data.mapNotNull { elem ->
            val dayObj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val date = dayObj.string("date") ?: return@mapNotNull null
            val isAvail = dayObj.boolean("isAvail") ?: false
            val occupied = (dayObj.getAsJsonArrayOrNull("data") ?: JsonArray())
                .mapNotNull { item -> item.asJsonObjectOrNull()?.string("occupationTime") }
            val blocks = (dayObj.getAsJsonArrayOrNull("timeBlocks") ?: JsonArray())
                .mapNotNull { blockElem ->
                    val block = blockElem.asJsonObjectOrNull() ?: return@mapNotNull null
                    val start = block.string("startTime") ?: return@mapNotNull null
                    val end = block.string("endTime") ?: return@mapNotNull null
                    BadmintonTimeBlock(startTime = start, endTime = end)
                }
            BadmintonDaySchedule(
                date = date,
                isAvail = isAvail,
                occupiedTimes = occupied,
                timeBlocks = blocks,
                slots = computeBadmintonSlots(isAvail, occupied, blocks),
            )
        }
    }

    fun fetchBadmintonCaptcha(session: PortalSession): BadmintonCaptchaChallenge {
        val obj = getBizJson(session, "/api/dspApproveApplyBdm/captcha")
        val data = obj.getAsJsonObjectOrNull("data")
            ?: throw PortalException.Protocol("验证码接口未返回 data")
        val token = data.string("token")
            ?: throw PortalException.Protocol("验证码接口未返回 token")
        return BadmintonCaptchaChallenge(
            token = token,
            bgDataUri = data.string("bg").orEmpty(),
            sliderDataUri = data.string("slider").orEmpty(),
            width = data.int("width") ?: 320,
            y = data.int("y") ?: 0,
            blockSize = data.int("blockSize") ?: 52,
        )
    }

    fun verifyBadmintonCaptcha(session: PortalSession, captchaToken: String, x: Int): String {
        require(captchaToken.isNotBlank()) { "验证码 token 不能为空" }
        val body = gson.toJson(mapOf("token" to captchaToken, "x" to x))
        val obj = postBizJson(session, "/api/dspApproveApplyBdm/captchaVerify", body)
        return obj.string("msg") ?: "验证成功"
    }

    fun saveBadmintonDraft(session: PortalSession, payload: BadmintonBookingPayload): BadmintonBookingResult {
        val obj = postBizJson(session, "/api/dspApproveApplyBdm/saveBdmInfo", gson.toJson(payload))
        val data = obj.getAsJsonObjectOrNull("data")
        return BadmintonBookingResult(
            applyId = data?.string("applyId") ?: data?.string("id"),
            status = data?.string("status") ?: "DRAFT",
            message = obj.string("msg") ?: "草稿保存成功",
        )
    }

    fun confirmBadmintonBooking(
        session: PortalSession,
        payload: BadmintonBookingPayload,
        captchaToken: String,
        captchaX: Int,
    ): BadmintonBookingResult {
        require(captchaToken.isNotBlank()) { "请先完成人工滑块验证码" }
        val bodyMap = linkedMapOf<String, Any>(
            "applyName" to payload.applyName,
            "personId" to payload.personId,
            "applyUnitName" to payload.applyUnitName,
            "contact" to payload.contact,
            "bdmId" to payload.bdmId,
            "bdmName" to payload.bdmName,
            "bookingDate" to payload.bookingDate,
            "bookingTime" to payload.bookingTime,
            "bookingCategory" to payload.bookingCategory,
            "captchaToken" to captchaToken,
            "captchaX" to captchaX,
        )
        val obj = postBizJson(session, "/api/dspApproveApplyBdm/confirmBdmInfo", gson.toJson(bodyMap))
        val data = obj.getAsJsonObjectOrNull("data")
        return BadmintonBookingResult(
            applyId = data?.string("applyId") ?: data?.string("id"),
            status = data?.string("status") ?: "CONFIRMED",
            message = obj.string("msg") ?: "预约提交成功",
        )
    }

    private fun parseAppEntrances(obj: JsonObject): List<PortalAppEntrance> {
        val data = obj.getAsJsonArrayOrNull("data") ?: return emptyList()
        return data.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val name = row.string("name") ?: return@mapNotNull null
            val url = row.string("url").orEmpty()
            PortalAppEntrance(
                id = row.string("id") ?: name,
                name = name,
                type = row.string("type").orEmpty(),
                url = url,
                deptName = row.string("deptName").orEmpty(),
                visitsCount = row.int("visitsCount") ?: 0,
            )
        }
    }

    private fun parseNewsElement(elem: JsonElement): PortalNewsItem? {
        if (elem.isJsonArray) {
            val arr = elem.asJsonArray
            val title = arr.getOrNull(0)?.asStringOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val dept = arr.getOrNull(1)?.asStringOrNull().orEmpty()
            val time = arr.getOrNull(2)?.asStringOrNull().orEmpty()
            val url = arr.getOrNull(3)?.asStringOrNull()
            return PortalNewsItem(
                title = title,
                department = dept,
                publishTime = time,
                url = url,
            )
        }
        val obj = elem.asJsonObjectOrNull() ?: return null
        val title = obj.string("title") ?: obj.string("name") ?: return null
        return PortalNewsItem(
            id = obj.string("id"),
            title = title,
            department = obj.string("department") ?: obj.string("deptName") ?: obj.string("source").orEmpty(),
            publishTime = obj.string("publishTime") ?: obj.string("time") ?: obj.string("date").orEmpty(),
            url = obj.string("url") ?: obj.string("link"),
        )
    }

    private fun getPortalJson(session: PortalSession, pathAndQuery: String): JsonObject {
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { baseUrl }, extraAllowedHosts)
        val token = unwrapTokenValue(session.token)
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base$pathAndQuery"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Referer", "$base/portal/")
                .header("token", token)
                .GET()
                .build(),
        )
        return parseSuccessEnvelope(resp)
    }

    private fun getBizJson(session: PortalSession, pathAndQuery: String): JsonObject {
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { baseUrl }, extraAllowedHosts)
        val token = unwrapTokenValue(session.token)
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base$pathAndQuery"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", base)
                .header("Referer", "$base/biz/")
                .header("token", token)
                .GET()
                .build(),
        )
        return parseSuccessEnvelope(resp)
    }

    private fun postBizJson(session: PortalSession, pathAndQuery: String, jsonBody: String): JsonObject {
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { baseUrl }, extraAllowedHosts)
        val token = unwrapTokenValue(session.token)
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base$pathAndQuery"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Origin", base)
                .header("Referer", "$base/biz/")
                .header("token", token)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build(),
        )
        return parseSuccessEnvelope(resp)
    }

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
    )

    private fun send(request: HttpRequest): RawResponse {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw PortalException.Network("请求被取消", e)
        } catch (e: IOException) {
            throw PortalException.Network("无法连接综合信息门户（请确认处于校园网或 VPN 环境）", e)
        }
        return RawResponse(
            statusCode = response.statusCode(),
            location = response.headers().firstValue("Location").orElse(null),
            body = response.body().orEmpty(),
        )
    }

    private fun parseSuccessEnvelope(resp: RawResponse): JsonObject {
        if (resp.statusCode in REDIRECT_CODES) {
            val loc = resp.location.orEmpty()
            if (loc.contains("login", ignoreCase = true) || loc.contains("authserver", ignoreCase = true)) {
                throw PortalException.SessionExpired("门户会话已过期，请重新登录")
            }
            throw PortalException.SessionExpired("门户返回重定向（HTTP ${resp.statusCode}），需要重新认证")
        }
        if (resp.statusCode in setOf(401, 403)) {
            throw PortalException.SessionExpired("门户登录凭据已失效（HTTP ${resp.statusCode}），请重新登录")
        }
        if (resp.statusCode !in 200..299) {
            throw PortalException.Protocol("门户接口返回 HTTP ${resp.statusCode}")
        }
        val trimmed = resp.body.trim()
        if (trimmed.isEmpty()) {
            throw PortalException.Protocol("门户接口返回空响应")
        }
        if (trimmed.startsWith("<")) {
            val lower = trimmed.lowercase()
            if ("authserver" in lower || "login" in lower) {
                throw PortalException.SessionExpired("门户返回登录页面，会话已过期")
            }
            if ("atrust" in lower) {
                throw PortalException.Protocol("请求被校园 VPN/aTrust 网关拦截，请先完成网关认证")
            }
            throw PortalException.Protocol("门户接口返回了非 JSON 页面")
        }
        val root = try {
            JsonParser.parseString(trimmed).asJsonObject
        } catch (t: Throwable) {
            throw PortalException.Protocol("门户 JSON 解析失败")
        }
        val code = root.int("code")
        val msg = root.string("msg").orEmpty()
        if (code == 401 || isTokenMissingMessage(code, msg)) {
            throw PortalException.SessionExpired(
                msg.ifBlank { "门户 token 已失效或缺失，请重新登录" },
            )
        }
        if (code != null && code != 0 && code != 200) {
            throw PortalException.Protocol(msg.ifBlank { "门户接口返回错误码 $code" })
        }
        return root
    }

    private fun isTokenMissingMessage(code: Int?, msg: String): Boolean {
        if (code != 500) return false
        return msg.contains("参数缺失") ||
            msg.contains("token", ignoreCase = true) ||
            msg.contains("登录") ||
            msg.contains("认证") ||
            msg.contains("失效") ||
            msg.contains("过期")
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://dxcdp.hitsz.edu.cn"
        const val PORTAL_ENTRY_URL =
            "https://ids.hit.edu.cn/authserver/login?service=https%3A%2F%2Fdxcdp.hitsz.edu.cn%3A443%2Fportal-api%2Flogin_cas"
        const val BIZ_PORTAL_URL = "https://dxcdp.hitsz.edu.cn/biz/"

        private val ALLOWED_HOSTS = setOf("dxcdp.hitsz.edu.cn")
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        fun validateAllowedBaseUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): String {
            val clean = url.trim().trimEnd('/')
            val uri = runCatching { URI.create(clean) }.getOrElse {
                throw PortalException.Protocol("门户地址格式无效")
            }
            val host = uri.host?.lowercase().orEmpty()
            val allowed = ALLOWED_HOSTS + extraAllowedHosts.map { it.trim().lowercase() }
            if (host !in allowed) {
                throw PortalException.Protocol("禁止访问白名单之外的门户主机：$host")
            }
            val scheme = uri.scheme?.lowercase().orEmpty()
            val loopbackAllowed = "127.0.0.1" in extraAllowedHosts || "localhost" in extraAllowedHosts
            if (loopbackAllowed) {
                require(scheme == "http" || scheme == "https") { "仅支持 http/https 协议" }
            } else {
                require(scheme == "https") { "门户接口仅允许 HTTPS 协议" }
            }
            return clean
        }

        fun unwrapTokenValue(raw: String): String {
            val trimmed = raw.trim()
            require(trimmed.isNotEmpty()) { "token 不能为空" }
            val unwrapped = if (trimmed.startsWith("{")) {
                runCatching {
                    val obj = JsonParser.parseString(trimmed).asJsonObject
                    obj.string("value") ?: obj.string("token")
                }.getOrNull()?.trim().orEmpty()
            } else if (trimmed.startsWith("token=", ignoreCase = true)) {
                trimmed.substringAfter('=').trim()
            } else {
                trimmed
            }
            require(unwrapped.isNotEmpty()) { "未能解析出有效的 token 值" }
            require(unwrapped.none { it == '\r' || it == '\n' }) { "token 包含非法换行符" }
            return unwrapped
        }

        /**
         * 从用户粘贴的回调 URL、`t=...` 片段或 Hash 路由中提取 CAS ticket `t`。
         */
        fun extractTicketFromInput(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
                uri.rawQuery?.let { q ->
                    findQueryParam(q, "t")?.let { return it }
                }
                uri.rawFragment?.let { frag ->
                    val qIdx = frag.indexOf('?')
                    val seg = if (qIdx >= 0) frag.substring(qIdx + 1) else frag
                    findQueryParam(seg, "t")?.let { return it }
                }
                return null
            }
            if (trimmed.startsWith("t=", ignoreCase = true) || "&t=" in trimmed || "?t=" in trimmed) {
                val seg = trimmed.substringAfter('?').trim()
                return findQueryParam(seg, "t")
            }
            if (trimmed.startsWith("ticket=", ignoreCase = true)) {
                return trimmed.substringAfter('=').trim().takeIf { it.isNotEmpty() }
            }
            return null
        }

        private fun findQueryParam(querySegment: String, targetKey: String): String? {
            for (pair in querySegment.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val key = runCatching { URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8) }
                    .getOrDefault(pair.substring(0, eq))
                    .trim()
                if (key == targetKey) {
                    val value = runCatching { URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8) }
                        .getOrDefault(pair.substring(eq + 1))
                        .trim()
                    if (value.isNotEmpty()) return value
                }
            }
            return null
        }

        fun parseFenValue(elem: JsonElement?): Long? {
            val raw = elem?.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching {
                BigDecimal(raw).setScale(0, RoundingMode.HALF_UP).longValueExact()
            }.getOrNull()
        }

        fun formatFenToYuan(elem: JsonElement?): String? {
            val raw = elem?.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return formatFenStringToYuan(raw)
        }

        fun formatFenStringToYuan(rawFen: String): String? {
            val cleaned = rawFen.trim()
            if (cleaned.isEmpty()) return null
            return runCatching {
                BigDecimal(cleaned)
                    .divide(BigDecimal(100), 2, RoundingMode.HALF_UP)
                    .toPlainString()
            }.getOrNull()
        }

        /**
         * 羽毛球整点可预约时段计算（`08:00`–`21:00`，即 `hh in 8..21`）。
         *
         * 仅当同时满足以下三项时可预约：
         * 1. `isAvail` 为真；
         * 2. `"%02d:00:00"` 不在 `occupiedTimes` 中；
         * 3. 区间 `[hh*60, (hh+1)*60)` 不与 `timeBlocks` 中任何 `[startTime, endTime)` 重叠。
         */
        fun computeBadmintonSlots(
            isAvail: Boolean,
            occupiedTimes: List<String>,
            timeBlocks: List<BadmintonTimeBlock>,
        ): List<BadmintonSlot> {
            val normalizedOccupied = occupiedTimes.mapNotNull(::normalizeOccupationTime).toSet()
            val blockIntervals = timeBlocks.mapNotNull { block ->
                val startMin = parseHhMmMinutes(block.startTime) ?: return@mapNotNull null
                val endMin = parseHhMmMinutes(block.endTime) ?: return@mapNotNull null
                if (endMin > startMin) startMin to endMin else null
            }

            return (8..21).map { hh ->
                val bookingTime = "%02d:00:00".format(hh)
                val startTime = "%02d:00".format(hh)
                val endTime = "%02d:00".format(hh + 1)
                val slotStartMin = hh * 60
                val slotEndMin = (hh + 1) * 60

                val reason = when {
                    !isAvail -> "当日未开放"
                    bookingTime in normalizedOccupied -> "已被预约"
                    blockIntervals.any { (bStart, bEnd) -> bStart < slotEndMin && bEnd > slotStartMin } -> "时段屏蔽"
                    else -> null
                }
                BadmintonSlot(
                    hour = hh,
                    startTime = startTime,
                    endTime = endTime,
                    bookingTime = bookingTime,
                    available = reason == null,
                    reason = reason,
                )
            }
        }

        private fun normalizeOccupationTime(raw: String): String? {
            val parts = raw.trim().split(':')
            if (parts.size < 2) return null
            val hh = parts[0].toIntOrNull() ?: return null
            val mm = parts[1].toIntOrNull() ?: return null
            val ss = parts.getOrNull(2)?.toIntOrNull() ?: 0
            return "%02d:%02d:%02d".format(hh, mm, ss)
        }

        private fun parseHhMmMinutes(raw: String): Int? {
            val parts = raw.trim().split(':')
            if (parts.size < 2) return null
            val hh = parts[0].toIntOrNull() ?: return null
            val mm = parts[1].toIntOrNull() ?: return null
            if (hh !in 0..24 || mm !in 0..59) return null
            return hh * 60 + mm
        }

        private fun urlEncode(raw: String): String =
            URLEncoder.encode(raw, StandardCharsets.UTF_8)

        private fun JsonObject.string(key: String): String? =
            get(key)?.asStringOrNull()

        private fun JsonObject.int(key: String): Int? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isNumber -> runCatching { prim.asInt }.getOrNull()
                prim.isString -> prim.asString.trim().toIntOrNull()
                else -> null
            }
        }

        private fun JsonObject.boolean(key: String): Boolean? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isBoolean -> prim.asBoolean
                prim.isString -> prim.asString.trim().equals("true", ignoreCase = true) || prim.asString.trim() == "1"
                prim.isNumber -> prim.asInt != 0
                else -> null
            }
        }

        private fun JsonObject.getAsJsonObjectOrNull(key: String): JsonObject? =
            get(key)?.asJsonObjectOrNull()

        private fun JsonObject.getAsJsonArrayOrNull(key: String): JsonArray? {
            val elem = get(key) ?: return null
            return if (elem.isJsonArray) elem.asJsonArray else null
        }

        private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
            if (isJsonObject) asJsonObject else null

        private fun JsonElement.asStringOrNull(): String? {
            if (isJsonNull || !isJsonPrimitive) return null
            val prim = asJsonPrimitive
            return when {
                prim.isString -> prim.asString
                prim.isNumber -> prim.asNumber.toString()
                prim.isBoolean -> prim.asBoolean.toString()
                else -> null
            }
        }

        private fun JsonArray.getOrNull(index: Int): JsonElement? =
            if (index in 0 until size()) get(index) else null
    }
}
