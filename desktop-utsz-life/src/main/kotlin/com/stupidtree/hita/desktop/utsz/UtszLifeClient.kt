package com.stupidtree.hita.desktop.utsz

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 深圳大学城一卡通（`yktdt.utsz.edu.cn`）与大学城体育中心（`yktwtt.utsz.edu.cn`）纯 JVM 协议客户端。
 *
 * 严格遵循 `docs/07-utsz-wechat-miniapp.md` 与 `openapi/utsz-miniapp.openapi.json`：
 * - `yktdt` 使用请求头 `synjones-auth: bearer <access_token>` 与 `synAccessSource: wechat-mina`；
 * - 金额单位区分：`queryCard` / `turnover` / `finalunitpricey` 为整数分，统计汇总为浮点数元；
 * - 体育中心时段状态：`status == 200`（且库存大于 0）为可约，`status == 300` 为已占；
 * - 脱敏红线：绝不在内存对象、缓存或日志中保留身份证号、手机号、邮箱、付款条形码或凭据明文。
 */
class UtszLifeClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val yktdtBaseUrl: String = DEFAULT_YKTDT_BASE_URL,
    private val yktwttBaseUrl: String = DEFAULT_YKTWTT_BASE_URL,
    private val extraAllowedHosts: Set<String> = emptySet(),
    private val sportsBookingEndpointPath: String? = null,
) {
    private val gson = Gson()

    enum class AuthDomain {
        YKTDT,
        YKTWTT,
    }

    sealed class UtszException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
        class SessionExpired(val domain: AuthDomain, message: String) : UtszException(message)
        class Protocol(message: String) : UtszException(message)
        class Network(message: String, cause: Throwable? = null) : UtszException(message, cause)
    }

    fun fetchUserProfile(session: UtszSession): UtszUserProfile {
        val root = getYktdtJson(session, "/berserker-base/user?synAccessSource=$SYN_ACCESS_SOURCE")
        val data = root.getAsJsonObjectOrNull("data")
            ?: throw UtszException.Protocol("用户信息响应缺少 data")
        return UtszUserProfile(
            name = data.string("name").orEmpty(),
            studentId = data.string("sno") ?: data.string("account").orEmpty(),
            identityName = data.string("identityName").orEmpty(),
            departmentName = data.string("departmentName").orEmpty(),
        )
    }

    fun fetchCampusCards(session: UtszSession): List<UtszCampusCard> {
        val root = getYktdtJson(session, "/berserker-app/ykt/tsm/queryCard?synAccessSource=$SYN_ACCESS_SOURCE")
        val data = root.getAsJsonObjectOrNull("data")
            ?: throw UtszException.Protocol("校园卡查询响应缺少 data")
        val retcode = data.string("retcode")
        if (!retcode.isNullOrBlank() && retcode != "0") {
            throw UtszException.Protocol(data.string("errmsg")?.takeIf { it.isNotBlank() } ?: "校园卡查询失败（retcode=$retcode）")
        }
        val cards = data.getAsJsonArrayOrNull("card") ?: return emptyList()
        return cards.mapNotNull { elem ->
            val card = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val dbFen = card.long("db_balance") ?: 0L
            val unsettleFen = card.long("unsettle_amount") ?: 0L
            val elecFen = card.long("elec_accamt") ?: 0L
            UtszCampusCard(
                account = card.string("account").orEmpty(),
                name = card.string("name").orEmpty(),
                cardName = card.string("card_name") ?: card.string("card_name_en") ?: "校园卡",
                cardType = card.string("cardtype").orEmpty(),
                dbBalanceFen = dbFen,
                dbBalanceYuan = formatFenLongToYuan(dbFen),
                unsettleAmountFen = unsettleFen,
                unsettleAmountYuan = formatFenLongToYuan(unsettleFen),
                elecAccamtFen = elecFen,
                elecAccamtYuan = formatFenLongToYuan(elecFen),
                lostFlag = card.int("lostflag") ?: 0,
                freezeFlag = card.int("freezeflag") ?: 0,
                expDate = card.string("expdate").orEmpty(),
            )
        }
    }

    fun fetchTurnoverPage(
        session: UtszSession,
        current: Int = 1,
        size: Int = 10,
        timeFrom: String? = null,
        timeTo: String? = null,
        type: String? = null,
    ): UtszTurnoverPage {
        val safeCurrent = current.coerceAtLeast(1)
        val safeSize = size.coerceIn(1, 50)
        val query = buildString {
            append("current=").append(safeCurrent)
            append("&size=").append(safeSize)
            append("&synAccessSource=").append(SYN_ACCESS_SOURCE)
            timeFrom?.trim()?.takeIf { it.isNotEmpty() }?.let { append("&timeFrom=").append(urlEncode(it)) }
            timeTo?.trim()?.takeIf { it.isNotEmpty() }?.let { append("&timeTo=").append(urlEncode(it)) }
            type?.trim()?.takeIf { it.isNotEmpty() }?.let { append("&type=").append(urlEncode(it)) }
        }
        val root = getYktdtJson(session, "/berserker-search/search/personal/turnover?$query")
        val data = root.getAsJsonObjectOrNull("data")
            ?: throw UtszException.Protocol("消费流水响应缺少 data")
        val recordsArr = data.getAsJsonArrayOrNull("records") ?: JsonArray()
        val records = recordsArr.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val tranamtFen = row.long("tranamt") ?: 0L
            val cardBalFen = row.long("cardBalance") ?: row.long("cardbal")
            val time = row.string("effectdateStr")
                ?: row.string("jndatetimeStr")
                ?: row.string("effectdate")
                ?: row.string("jndatetime")
                ?: ""
            val summary = row.string("resume")
                ?: row.string("mercname")
                ?: row.string("remark")
                ?: row.string("turnoverType")
                ?: row.string("tranname")
                ?: "校园卡交易"
            UtszTurnoverRecord(
                time = time,
                summary = summary,
                turnoverType = row.string("turnoverType") ?: row.string("tranname").orEmpty(),
                payName = row.string("payName").orEmpty(),
                remark = row.string("remark").orEmpty(),
                tranamtFen = tranamtFen,
                tranamtYuan = formatFenLongToYuan(tranamtFen),
                cardBalanceFen = cardBalFen,
                cardBalanceYuan = cardBalFen?.let(::formatFenLongToYuan),
            )
        }
        return UtszTurnoverPage(
            total = data.int("total") ?: records.size,
            current = data.int("current") ?: safeCurrent,
            size = data.int("size") ?: safeSize,
            pages = data.int("pages") ?: 1,
            records = records,
        )
    }

    fun fetchMonthlyStats(
        session: UtszSession,
        month: String,
        timeFrom: String? = null,
        timeTo: String? = null,
    ): UtszMonthlyStats {
        val cleanMonth = month.trim()
        require(cleanMonth.isNotEmpty()) { "月份不能为空（格式 YYYY-MM）" }
        val sumRoot = getYktdtJson(
            session,
            "/berserker-search/statistics/turnover/sum/user?dateStr=${urlEncode(cleanMonth)}&dateType=month&type=2&synAccessSource=$SYN_ACCESS_SOURCE",
        )
        val dataObj = sumRoot.getAsJsonObjectOrNull("data") ?: JsonObject()
        val dailySpends = dataObj.entrySet()
            .mapNotNull { (dateKey, valueElem) ->
                val formatted = formatYuanElement(valueElem) ?: return@mapNotNull null
                UtszDailySpend(date = dateKey, amountYuan = formatted)
            }
            .sortedByDescending { it.date }

        var totalIncome: String? = null
        var totalExpenses: String? = null
        if (!timeFrom.isNullOrBlank() && !timeTo.isNullOrBlank()) {
            try {
                val countRoot = getYktdtJson(
                    session,
                    "/berserker-search/statistics/turnover/count?timeFrom=${urlEncode(timeFrom)}&timeTo=${urlEncode(timeTo)}&synAccessSource=$SYN_ACCESS_SOURCE",
                )
                val countData = countRoot.getAsJsonObjectOrNull("data")
                if (countData != null) {
                    totalIncome = formatYuanElement(countData.get("income"))
                    totalExpenses = formatYuanElement(countData.get("expenses"))
                }
            } catch (expired: UtszException.SessionExpired) {
                throw expired
            } catch (_: UtszException) {
                // 收支汇总接口作为辅助统计，失败时静默降级
            }
        }

        return UtszMonthlyStats(
            month = cleanMonth,
            dailySpends = dailySpends,
            totalIncomeYuan = totalIncome,
            totalExpensesYuan = totalExpenses,
        )
    }

    fun queryUtilityCascade(
        session: UtszSession,
        feeitemid: Int,
        level: Int,
        campus: String = "",
        building: String = "",
        floor: String = "",
    ): List<UtszCascadeOption> {
        require(UtszUtilityFeeItem.fromId(feeitemid) != null) { "不支持的水电 feeitemid: $feeitemid" }
        val formParams = linkedMapOf(
            "feeitemid" to feeitemid.toString(),
            "type" to "select",
            "level" to level.toString(),
        )
        campus.trim().takeIf { it.isNotEmpty() }?.let { formParams["campus"] = it }
        building.trim().takeIf { it.isNotEmpty() }?.let { formParams["building"] = it }
        floor.trim().takeIf { it.isNotEmpty() }?.let { formParams["floor"] = it }

        val root = postYktdtForm(session, "/charge/feeitem/getThirdData", formParams)
        val mapObj = root.getAsJsonObjectOrNull("map")
            ?: throw UtszException.Protocol("水电级联查询响应缺少 map")
        val dataArr = mapObj.getAsJsonArrayOrNull("data") ?: return emptyList()
        return dataArr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val value = obj.string("value") ?: obj.string("id") ?: obj.string("code") ?: return@mapNotNull null
            val name = obj.string("name") ?: obj.string("label") ?: obj.string("title") ?: value
            UtszCascadeOption(value = value, name = name)
        }
    }

    fun queryUtilityBalance(
        session: UtszSession,
        feeitemid: Int,
        building: String,
        floor: String = "",
        room: String,
        campus: String = "",
    ): UtszUtilityBalance {
        val item = UtszUtilityFeeItem.fromId(feeitemid)
            ?: throw IllegalArgumentException("不支持的水电 feeitemid: $feeitemid")
        val cleanRoom = room.trim()
        require(cleanRoom.isNotEmpty()) { "房间标识 room 不能为空" }

        val formParams = linkedMapOf(
            "feeitemid" to feeitemid.toString(),
            "type" to "IEC",
            "level" to "3",
            "building" to building.trim(),
            "floor" to floor.trim(),
            "room" to cleanRoom,
        )
        campus.trim().takeIf { it.isNotEmpty() }?.let { formParams["campus"] = it }

        val root = postYktdtForm(session, "/charge/feeitem/getThirdData", formParams)
        val mapObj = root.getAsJsonObjectOrNull("map")
            ?: throw UtszException.Protocol("水电余额查询响应缺少 map")
        val showDataObj = mapObj.getAsJsonObjectOrNull("showData")
        val showData = linkedMapOf<String, String>()
        showDataObj?.entrySet()?.forEach { (k, v) ->
            v.asStringOrNull()?.let { showData[k] = it }
        }
        val dataObj = mapObj.getAsJsonObjectOrNull("data")

        val surplus = mapObj.string("surplusCharge")?.takeIf { it.isNotBlank() }
            ?: formatYuanElement(dataObj?.get("zye"))
            ?: showData["2.当前总余额"]
            ?: "0.00"
        val resolvedRoomName = dataObj?.string("buildingName")
            ?: dataObj?.string("aliasName")
            ?: dataObj?.string("roomName")
            ?: showData["1.房间名称"]
            ?: cleanRoom

        return UtszUtilityBalance(
            feeitemid = feeitemid,
            feeItemName = item.title,
            roomName = resolvedRoomName,
            surplusCharge = surplus,
            totalBalanceYuan = formatYuanElement(dataObj?.get("zye")) ?: surplus,
            prepaidBalanceYuan = formatYuanElement(dataObj?.get("yffye")),
            subsidyElecYuan = formatYuanElement(dataObj?.get("bzdye")),
            subsidyWaterYuan = formatYuanElement(dataObj?.get("bzsye")),
            subsidyTotalYuan = formatYuanElement(dataObj?.get("bzzye")),
            totalElecKwh = dataObj?.string("zydl") ?: showData["3.房间总用电量"],
            totalWaterTon = dataObj?.string("zysl") ?: showData["4.房间总用水量"],
            totalUsageAmountYuan = formatYuanElement(dataObj?.get("zyje")) ?: showData["5.房间总用金额"],
            allocationElecKwh = dataObj?.string("allocationZydl") ?: showData["6.分摊总用电量"],
            allocationWaterTon = dataObj?.string("allocationZysl") ?: showData["7.分摊总用水量"],
            allocationAmountYuan = formatYuanElement(dataObj?.get("allocationZye")) ?: showData["8.分摊总用金额"],
            updateDateTime = dataObj?.string("updateDateTime") ?: showData["数据更新时间"].orEmpty(),
            showData = showData,
        )
    }

    fun fetchSportProjects(
        session: UtszSession,
        projectType: Int = 1,
        page: Int = 1,
        pageSize: Int = 20,
    ): List<UtszSportProject> {
        val root = getYktwttJson(
            session,
            "/m/api/sport/project/list?projecttype=$projectType&page=${page.coerceAtLeast(1)}&pagesize=${pageSize.coerceIn(1, 100)}",
        )
        val arr = extractDataArray(root, "list")
        return arr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = obj.string("id") ?: return@mapNotNull null
            val name = obj.string("name") ?: id
            UtszSportProject(
                id = id,
                name = name,
                venueId = obj.string("venueid").orEmpty(),
                projectType = obj.int("projecttype") ?: projectType,
                openStatus = obj.int("openstatus") ?: 200,
                salePrice = obj.string("saleprice").orEmpty(),
                sportType = obj.string("sporttype").orEmpty(),
                venueName = obj.string("venueName").orEmpty(),
            )
        }
    }

    fun fetchSportCalendar(
        session: UtszSession,
        projectId: String,
    ): List<UtszSportCalendarDay> {
        require(projectId.isNotBlank()) { "projectid 不能为空" }
        val root = getYktwttJson(
            session,
            "/m/api/sport/calendar/list?projectid=${urlEncode(projectId.trim())}",
        )
        val arr = extractDataArray(root, "list")
        return arr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val sliceDate = obj.string("slicedate") ?: obj.string("date") ?: return@mapNotNull null
            UtszSportCalendarDay(
                id = obj.string("id") ?: sliceDate,
                sliceDate = sliceDate,
                projectId = obj.string("projectid") ?: projectId,
                status = obj.int("status") ?: 200,
                openStatus = obj.int("openstatus") ?: 200,
                isSale = obj.int("issale") ?: 200,
                sliceNum = obj.int("slicenum") ?: 0,
                lockNum = obj.int("locknum") ?: 0,
                openNum = obj.int("opennum") ?: 0,
                saleTime = obj.string("saletime").orEmpty(),
                week = obj.string("week").orEmpty(),
            )
        }
    }

    fun fetchSportSlices(
        session: UtszSession,
        projectId: String,
        sliceDate: String,
        payType: String = "1",
        scene: String = "1",
    ): UtszSportSliceMatrix {
        require(projectId.isNotBlank()) { "projectid 不能为空" }
        require(sliceDate.isNotBlank()) { "slicedate 不能为空" }
        val query = buildString {
            append("projectid=").append(urlEncode(projectId.trim()))
            append("&slicedate=").append(urlEncode(sliceDate.trim()))
            append("&paytype=").append(urlEncode(payType.trim()))
            append("&scene=").append(urlEncode(scene.trim()))
        }
        val root = getYktwttJson(session, "/m/api/sport/slice/list?$query")
        val data = root.getAsJsonObjectOrNull("data")
            ?: throw UtszException.Protocol("场次矩阵响应缺少 data")

        val placeArr = data.getAsJsonArrayOrNull("placelist") ?: JsonArray()
        val places = placeArr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val placeId = obj.string("placeid") ?: obj.string("id") ?: return@mapNotNull null
            val placeName = obj.string("placename") ?: obj.string("name") ?: placeId
            UtszSportPlace(
                placeId = placeId,
                placeName = placeName,
                shortName = obj.string("shortname").orEmpty(),
                groupName = obj.string("groupname").orEmpty(),
            )
        }
        val placeNamesById = places.associate { it.placeId to it.placeName }

        val sliceArr = data.getAsJsonArrayOrNull("slicelist") ?: JsonArray()
        val slices = sliceArr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = obj.string("id") ?: return@mapNotNull null
            val placeId = obj.string("placeid").orEmpty()
            val status = obj.int("status") ?: 300
            val stockNum = obj.int("stocknum")
            val priceFen = obj.long("finalunitpricey") ?: obj.long("promotionalpricey")
            val priceYuan = priceFen?.let(::formatFenLongToYuan)
                ?: formatYuanElement(obj.get("price"))
                ?: ""
            UtszSportSlice(
                id = id,
                placeId = placeId,
                placeName = placeNamesById[placeId] ?: placeId,
                startTime = obj.string("starttime").orEmpty(),
                endTime = obj.string("endtime").orEmpty(),
                status = status,
                stockNum = stockNum,
                priceFen = priceFen,
                priceYuan = priceYuan,
                closeMemo = obj.string("closememo").orEmpty(),
                payTypes = obj.string("paytypes").orEmpty(),
                freeType = obj.int("freetype") ?: 0,
            )
        }

        return UtszSportSliceMatrix(
            projectId = projectId,
            sliceDate = sliceDate,
            places = places,
            slices = slices,
        )
    }

    fun fetchSportOrders(
        session: UtszSession,
        page: Int = 1,
        pageSize: Int = 10,
    ): List<UtszSportOrder> {
        val body = gson.toJson(mapOf("page" to page.coerceAtLeast(1), "pagesize" to pageSize.coerceIn(1, 50)))
        val root = postYktwttJson(session, "/m/api/sport/order/list", body)
        val arr = extractDataArray(root, "list")
        return arr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = obj.string("id") ?: obj.string("orderno") ?: return@mapNotNull null
            val start = obj.string("starttime").orEmpty()
            val end = obj.string("endtime").orEmpty()
            val timeRange = if (start.isNotBlank() && end.isNotBlank()) "$start-$end" else start
            val priceYuan = obj.long("payprice")?.let(::formatFenLongToYuan)
                ?: obj.long("totalprice")?.let(::formatFenLongToYuan)
                ?: formatYuanElement(obj.get("price"))
                ?: ""
            UtszSportOrder(
                id = id,
                title = obj.string("projectname") ?: obj.string("title") ?: obj.string("name") ?: "场馆订单",
                placeName = obj.string("placename").orEmpty(),
                date = obj.string("slicedate") ?: obj.string("date").orEmpty(),
                timeRange = timeRange,
                statusText = obj.string("statusname") ?: obj.string("status").orEmpty(),
                priceYuan = priceYuan,
            )
        }
    }

    fun fetchVipCards(
        session: UtszSession,
        isPay: Int = 1,
    ): List<UtszSportVipCard> {
        val body = gson.toJson(mapOf("ispay" to isPay))
        val root = postYktwttJson(session, "/m/api/vip/member/list", body)
        val arr = extractDataArray(root, "list")
        return arr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = obj.string("id") ?: obj.string("cardid") ?: return@mapNotNull null
            // 隐私要求：绝不解析或保留会员卡中的 mobile 字段
            val balanceYuan = formatYuanElement(obj.get("balancepricey"))
                ?: obj.long("balanceprice")?.let(::formatFenLongToYuan)
                ?: "0.00"
            val giftYuan = formatYuanElement(obj.get("giftpricey"))
                ?: obj.long("giftprice")?.let(::formatFenLongToYuan)
                ?: "0.00"
            val totalYuan = formatYuanElement(obj.get("totalpricey"))
                ?: obj.long("totalprice")?.let(::formatFenLongToYuan)
                ?: balanceYuan
            UtszSportVipCard(
                id = id,
                cardNo = obj.string("no").orEmpty(),
                name = obj.string("name") ?: "体育会员卡",
                levelName = obj.string("levelname").orEmpty(),
                balanceYuan = balanceYuan,
                giftYuan = giftYuan,
                totalYuan = totalYuan,
            )
        }
    }

    /**
     * 受控体育中心预约提交。
     *
     * 注：`docs/07-utsz-wechat-miniapp.md` 与 `openapi/utsz-miniapp.openapi.json` 目前仅收录只读接口，
     * 未公开生产环境订场写接口路径；因此默认保持 `sportsBookingEndpointPath = null`，
     * 在确认弹窗通过后由控制器回退打开 H5 原网页完成下单，绝不向未知路径盲目发 POST。
     */
    fun submitSportBookingIfConfigured(
        session: UtszSession,
        projectId: String,
        sliceDate: String,
        slice: UtszSportSlice,
    ): UtszBookingResult {
        require(slice.isAvailable) { "该时段不可预约（status=${slice.status}）" }
        val endpoint = sportsBookingEndpointPath?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UtszBookingResult(
                submittedRemote = false,
                orderId = null,
                message = "协议规范未包含订场写接口，请在打开的体育中心 H5 页面确认下单。",
            )
        val payload = linkedMapOf<String, Any>(
            "projectid" to projectId,
            "slicedate" to sliceDate,
            "placeid" to slice.placeId,
            "sliceid" to slice.id,
        )
        val root = postYktwttJson(session, endpoint, gson.toJson(payload))
        val data = root.getAsJsonObjectOrNull("data")
        return UtszBookingResult(
            submittedRemote = true,
            orderId = data?.string("orderid") ?: data?.string("id"),
            message = root.string("msg")?.takeIf { it.isNotBlank() } ?: "预约请求已提交",
        )
    }

    private fun getYktdtJson(session: UtszSession, pathAndQuery: String): JsonObject {
        val base = validateAllowedBaseUrl(session.yktdtBaseUrl.ifBlank { yktdtBaseUrl }, YKTDT_HOST, extraAllowedHosts)
        val rawToken = session.synjonesToken?.takeIf { it.isNotBlank() }
            ?: throw UtszException.SessionExpired(AuthDomain.YKTDT, "尚未配置 synjones-auth 令牌")
        val cleanToken = normalizeSynjonesToken(rawToken)
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base$pathAndQuery"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("synjones-auth", "bearer $cleanToken")
                .header("synAccessSource", SYN_ACCESS_SOURCE)
                .GET()
                .build(),
            domain = AuthDomain.YKTDT,
        )
        return parseYktdtEnvelope(resp)
    }

    private fun postYktdtForm(
        session: UtszSession,
        path: String,
        formParams: Map<String, String>,
    ): JsonObject {
        val base = validateAllowedBaseUrl(session.yktdtBaseUrl.ifBlank { yktdtBaseUrl }, YKTDT_HOST, extraAllowedHosts)
        val rawToken = session.synjonesToken?.takeIf { it.isNotBlank() }
            ?: throw UtszException.SessionExpired(AuthDomain.YKTDT, "尚未配置 synjones-auth 令牌")
        val cleanToken = normalizeSynjonesToken(rawToken)
        val formBody = formParams.entries.joinToString("&") { (k, v) ->
            "${urlEncode(k)}=${urlEncode(v)}"
        }
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base$path"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("synjones-auth", "bearer $cleanToken")
                .header("synAccessSource", SYN_ACCESS_SOURCE)
                .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
                .build(),
            domain = AuthDomain.YKTDT,
        )
        return parseYktdtEnvelope(resp)
    }

    private fun getYktwttJson(session: UtszSession, pathAndQuery: String): JsonObject {
        val base = validateAllowedBaseUrl(session.yktwttBaseUrl.ifBlank { yktwttBaseUrl }, YKTWTT_HOST, extraAllowedHosts)
        if (session.yktwttCookies.isEmpty()) {
            throw UtszException.SessionExpired(AuthDomain.YKTWTT, "尚未配置 yktwtt.utsz.edu.cn 会话 Cookie")
        }
        val cookieHeader = formatCookieHeader(session.yktwttCookies)
        val consoleHost = runCatching { URI.create(base).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: YKTWTT_HOST
        val appId = session.consoleAppId.ifBlank { DEFAULT_CONSOLE_APP_ID }
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base$pathAndQuery"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Console-Apptype", CONSOLE_APPTYPE)
                .header("Console-Appid", appId)
                .header("Console-Host", consoleHost)
                .header("Cookie", cookieHeader)
                .GET()
                .build(),
            domain = AuthDomain.YKTWTT,
        )
        return parseYktwttEnvelope(resp)
    }

    private fun postYktwttJson(session: UtszSession, path: String, jsonBody: String): JsonObject {
        val base = validateAllowedBaseUrl(session.yktwttBaseUrl.ifBlank { yktwttBaseUrl }, YKTWTT_HOST, extraAllowedHosts)
        if (session.yktwttCookies.isEmpty()) {
            throw UtszException.SessionExpired(AuthDomain.YKTWTT, "尚未配置 yktwtt.utsz.edu.cn 会话 Cookie")
        }
        val cookieHeader = formatCookieHeader(session.yktwttCookies)
        val consoleHost = runCatching { URI.create(base).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: YKTWTT_HOST
        val appId = session.consoleAppId.ifBlank { DEFAULT_CONSOLE_APP_ID }
        val resp = send(
            HttpRequest.newBuilder()
                .uri(URI.create("$base$path"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Console-Apptype", CONSOLE_APPTYPE)
                .header("Console-Appid", appId)
                .header("Console-Host", consoleHost)
                .header("Cookie", cookieHeader)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build(),
            domain = AuthDomain.YKTWTT,
        )
        return parseYktwttEnvelope(resp)
    }

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
    )

    private fun send(request: HttpRequest, domain: AuthDomain): RawResponse {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw UtszException.Network("请求被取消", e)
        } catch (e: IOException) {
            val target = if (domain == AuthDomain.YKTDT) "一卡通服务 (yktdt)" else "体育中心 (yktwtt)"
            throw UtszException.Network("无法连接$target，请检查网络或代理状态", e)
        }
        return RawResponse(
            statusCode = response.statusCode(),
            location = response.headers().firstValue("Location").orElse(null),
            body = response.body().orEmpty(),
        )
    }

    private fun parseYktdtEnvelope(resp: RawResponse): JsonObject {
        val root = parseCommonJson(resp, AuthDomain.YKTDT)
        val code = root.int("code")
        val success = root.boolean("success")
        val msg = root.string("msg") ?: root.string("message").orEmpty()
        if (code == 401 || code == 403 || isAuthFailureMessage(msg)) {
            throw UtszException.SessionExpired(AuthDomain.YKTDT, msg.ifBlank { "synjones-auth 令牌已失效，请重新导入" })
        }
        if (success == false || (code != null && code != 0 && code != 200)) {
            throw UtszException.Protocol(msg.ifBlank { "yktdt 接口返回错误（code=$code）" })
        }
        return root
    }

    private fun parseYktwttEnvelope(resp: RawResponse): JsonObject {
        val root = parseCommonJson(resp, AuthDomain.YKTWTT)
        val code = root.int("code")
        val msg = root.string("msg") ?: root.string("message").orEmpty()
        if (code == 401 || code == 403 || isAuthFailureMessage(msg)) {
            throw UtszException.SessionExpired(AuthDomain.YKTWTT, msg.ifBlank { "体育中心会话已失效，请重新登录" })
        }
        if (code != null && code != 0 && code != 200) {
            throw UtszException.Protocol(msg.ifBlank { "yktwtt 接口返回错误（code=$code）" })
        }
        return root
    }

    private fun parseCommonJson(resp: RawResponse, domain: AuthDomain): JsonObject {
        val label = if (domain == AuthDomain.YKTDT) "一卡通服务" else "体育中心"
        if (resp.statusCode in REDIRECT_CODES) {
            val loc = resp.location.orEmpty()
            if ("oauth" in loc.lowercase() || "login" in loc.lowercase() || "auth" in loc.lowercase()) {
                throw UtszException.SessionExpired(domain, "$label 会话已过期（重定向至认证页）")
            }
            throw UtszException.SessionExpired(domain, "$label 返回重定向（HTTP ${resp.statusCode}），需要重新认证")
        }
        if (resp.statusCode in setOf(401, 403)) {
            throw UtszException.SessionExpired(domain, "$label 凭据已失效（HTTP ${resp.statusCode}），请重新配置")
        }
        if (resp.statusCode !in 200..299) {
            throw UtszException.Protocol("$label 接口返回 HTTP ${resp.statusCode}")
        }
        val trimmed = resp.body.trim()
        if (trimmed.isEmpty()) {
            throw UtszException.Protocol("$label 接口返回空响应")
        }
        if (trimmed.startsWith("<")) {
            val lower = trimmed.lowercase()
            if ("oauth" in lower || "login" in lower || "authserver" in lower) {
                throw UtszException.SessionExpired(domain, "$label 返回登录页，会话已失效")
            }
            throw UtszException.Protocol("$label 接口返回了非 JSON 页面")
        }
        return try {
            JsonParser.parseString(trimmed).asJsonObject
        } catch (_: Throwable) {
            throw UtszException.Protocol("$label JSON 解析失败")
        }
    }

    private fun isAuthFailureMessage(msg: String): Boolean {
        if (msg.isBlank()) return false
        val lower = msg.lowercase()
        return "unauthorized" in lower ||
            "invalid token" in lower ||
            "token expired" in lower ||
            "未登录" in msg ||
            "未认证" in msg ||
            "凭据" in msg ||
            "过期" in msg ||
            "失效" in msg
    }

    private fun extractDataArray(root: JsonObject, listKey: String): JsonArray {
        val dataElem = root.get("data") ?: return JsonArray()
        if (dataElem.isJsonArray) return dataElem.asJsonArray
        val dataObj = dataElem.asJsonObjectOrNull() ?: return JsonArray()
        return dataObj.getAsJsonArrayOrNull(listKey) ?: JsonArray()
    }

    companion object {
        const val YKTDT_HOST = "yktdt.utsz.edu.cn"
        const val YKTWTT_HOST = "yktwtt.utsz.edu.cn"
        const val DEFAULT_YKTDT_BASE_URL = "https://yktdt.utsz.edu.cn"
        const val DEFAULT_YKTWTT_BASE_URL = "https://yktwtt.utsz.edu.cn"
        const val DEFAULT_SPORTS_H5_URL = "https://yktwtt.utsz.edu.cn/"
        const val DEFAULT_CONSOLE_APP_ID = "d3d4at566n42vmcpjdl0"
        const val CONSOLE_APPTYPE = "WEB_H5"
        const val SYN_ACCESS_SOURCE = "wechat-mina"

        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val COOKIE_ATTR_NAMES = setOf(
            "path",
            "domain",
            "expires",
            "max-age",
            "secure",
            "httponly",
            "samesite",
            "priority",
        )

        fun validateAllowedBaseUrl(
            url: String,
            defaultHost: String,
            extraAllowedHosts: Set<String> = emptySet(),
        ): String {
            val clean = url.trim().trimEnd('/')
            val uri = runCatching { URI.create(clean) }.getOrElse {
                throw UtszException.Protocol("服务地址格式无效")
            }
            val host = uri.host?.lowercase().orEmpty()
            val allowed = setOf(defaultHost.lowercase()) + extraAllowedHosts.map { it.trim().lowercase() }
            if (host !in allowed) {
                throw UtszException.Protocol("禁止访问白名单之外的主机：$host")
            }
            val scheme = uri.scheme?.lowercase().orEmpty()
            val loopbackAllowed = "127.0.0.1" in extraAllowedHosts || "localhost" in extraAllowedHosts
            if (loopbackAllowed) {
                require(scheme == "http" || scheme == "https") { "仅支持 http/https 协议" }
            } else {
                require(scheme == "https") { "仅允许 HTTPS 协议访问大学城接口" }
            }
            return clean
        }

        /**
         * 规范化导入的 `synjones-auth` 令牌：
         * - 支持纯 JWT/令牌、带 `bearer ` / `Bearer ` 前缀、带 `synjones-auth:` 头名，或 JSON 片段；
         * - 剥离 `bearer ` 前缀并校验无控制字符。
         */
        fun normalizeSynjonesToken(raw: String): String {
            var current = raw.trim()
            require(current.isNotEmpty()) { "synjones-auth 令牌不能为空" }
            if (current.startsWith("{")) {
                val parsed = runCatching {
                    val obj = JsonParser.parseString(current).asJsonObject
                    obj.string("access_token")
                        ?: obj.string("synjones-auth")
                        ?: obj.string("token")
                        ?: obj.string("value")
                        ?: obj.getAsJsonObjectOrNull("data")?.string("access_token")
                }.getOrNull()?.trim().orEmpty()
                if (parsed.isNotEmpty()) {
                    current = parsed
                }
            }
            if (current.startsWith("synjones-auth:", ignoreCase = true)) {
                current = current.substringAfter(':').trim()
            }
            if (current.regionMatches(0, "bearer ", 0, 7, ignoreCase = true)) {
                current = current.substring(7).trim()
            }
            require(current.isNotEmpty()) { "未能解析出有效的 synjones-auth 令牌" }
            require(current.none { it == '\r' || it == '\n' }) { "令牌包含非法换行符" }
            return current
        }

        fun parseCookieInput(raw: String): Map<String, String> {
            var trimmed = raw.trim()
            if (trimmed.startsWith("cookie:", ignoreCase = true)) {
                trimmed = trimmed.substringAfter(':').trim()
            }
            require(trimmed.isNotEmpty()) { "yktwtt 会话 Cookie 不能为空" }
            require(trimmed.none { it == '\r' || it == '\n' }) { "Cookie 包含非法换行符" }

            val parsed = LinkedHashMap<String, String>()
            for (part in trimmed.split(';')) {
                val seg = part.trim()
                if (seg.isEmpty()) continue
                val eq = seg.indexOf('=')
                if (eq <= 0) continue
                val key = seg.substring(0, eq).trim()
                val value = seg.substring(eq + 1).trim()
                if (key.isEmpty() || value.isEmpty()) continue
                if (key.lowercase() in COOKIE_ATTR_NAMES) continue
                parsed[key] = value
            }
            require(parsed.isNotEmpty()) { "未能解析出有效的 Cookie 键值对（格式如 SESSION=...）" }
            return sanitizeCookieMap(parsed)
        }

        fun sanitizeCookieMap(cookies: Map<String, String>): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for ((k, v) in cookies) {
                val ck = k.trim()
                val cv = v.trim()
                if (ck.isEmpty() || cv.isEmpty()) continue
                require(ck.none { it == '\r' || it == '\n' || it == ';' || it == '=' }) { "非法 Cookie 名称" }
                require(cv.none { it == '\r' || it == '\n' || it == ';' }) { "非法 Cookie 值" }
                out[ck] = cv
            }
            require(out.isNotEmpty()) { "Cookie 集合不能为空" }
            return out
        }

        fun formatCookieHeader(cookies: Map<String, String>): String =
            sanitizeCookieMap(cookies).entries.joinToString("; ") { (k, v) -> "$k=$v" }

        fun formatFenLongToYuan(fen: Long): String =
            BigDecimal.valueOf(fen)
                .divide(BigDecimal(100), 2, RoundingMode.HALF_UP)
                .toPlainString()

        fun formatYuanElement(elem: JsonElement?): String? {
            val raw = elem?.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching {
                BigDecimal(raw).setScale(2, RoundingMode.HALF_UP).toPlainString()
            }.getOrNull()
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

        private fun JsonObject.long(key: String): Long? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isNumber -> runCatching { prim.asLong }.getOrNull()
                prim.isString -> prim.asString.trim().toLongOrNull()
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
    }
}
