package com.stupidtree.hita.desktop.utsz

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class UtszLifePluginTest {

    @get:Rule
    val temp = TemporaryFolder()

    private class FakeWriteConsentService(initialAccepted: Boolean = false) : DesktopWriteConsentService {
        override val currentVersion: Int = DesktopWriteConsentService.DEFAULT_CONSENT_VERSION
        private val accepted = AtomicBoolean(initialAccepted)
        private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

        override fun isAccepted(): Boolean = accepted.get()

        override fun consentSummary(): String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH

        override fun accept() {
            if (accepted.compareAndSet(false, true)) {
                listeners.forEach { it(true) }
            }
        }

        override fun revoke() {
            if (accepted.compareAndSet(true, false)) {
                listeners.forEach { it(false) }
            }
        }

        override fun addListener(listener: (Boolean) -> Unit): () -> Unit {
            listeners += listener
            return { listeners -= listener }
        }
    }

    private fun directExecutor() = object : AbstractExecutorService() {
        override fun shutdown() {}
        override fun shutdownNow(): List<Runnable> = emptyList()
        override fun isShutdown(): Boolean = false
        override fun isTerminated(): Boolean = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) = command.run()
    }

    private fun recordingLogger(lines: MutableList<String>) = object : DesktopLogger {
        override fun info(message: String) {
            lines += "INFO:$message"
        }

        override fun warn(message: String, error: Throwable?) {
            lines += "WARN:$message"
        }

        override fun error(message: String, error: Throwable?) {
            lines += "ERROR:$message"
        }
    }

    private fun parseForm(body: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (pair in body.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8)
            val v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)
            out[k] = v
        }
        return out
    }

    private fun writeJson(ex: HttpExchange, json: String, status: Int = 200) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    @Test
    fun allFiveFeeItemsCampusCardTurnoverSportsSlicesConsentGuardAndRedaction() {
        val rawBearerToken = "example-synjones-bearer-placeholder" // pii-ok: synthetic fixture
        val rawSportsCookieVal = "example-yktwtt-session-cookie-placeholder" // pii-ok: synthetic fixture
        val syntheticIdNo = "440300200001010000" // pii-ok: synthetic fixture
        val syntheticMobile = "13800000000" // pii-ok: synthetic fixture
        val expireYktdt = AtomicBoolean(false)
        val expireYktwtt = AtomicBoolean(false)
        val seenLogs = CopyOnWriteArrayList<String>()
        val seenFeeItemIds = CopyOnWriteArrayList<Int>()
        val remoteBookingPosts = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            fun verifyYktdt(ex: HttpExchange): Boolean {
                val auth = ex.requestHeaders.getFirst("synjones-auth").orEmpty()
                val source = ex.requestHeaders.getFirst("synAccessSource").orEmpty()
                if (expireYktdt.get() || auth != "bearer $rawBearerToken" || source != "wechat-mina") {
                    writeJson(ex, """{"code":401,"success":false,"msg":"unauthorized"}""", status = 401)
                    return false
                }
                return true
            }

            fun verifyYktwtt(ex: HttpExchange): Boolean {
                val apptype = ex.requestHeaders.getFirst("Console-Apptype").orEmpty()
                val appid = ex.requestHeaders.getFirst("Console-Appid").orEmpty()
                val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
                if (expireYktwtt.get() ||
                    apptype != "WEB_H5" ||
                    appid != UtszLifeClient.DEFAULT_CONSOLE_APP_ID ||
                    !cookie.contains("SESSION=$rawSportsCookieVal")
                ) {
                    writeJson(ex, """{"code":401,"msg":"unauthorized"}""", status = 401)
                    return false
                }
                return true
            }

            server.createContext("/berserker-base/user") { ex ->
                if (!verifyYktdt(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":200,"success":true,"msg":"操作成功","data":{"id":100001,"account":"2026000001","name":"示例同学","sno":"2026000001","identityName":"学生","departmentName":"计算机学院","idNumber":"$syntheticIdNo","mobile":"$syntheticMobile"}}""",
                )
            }

            server.createContext("/berserker-app/ykt/tsm/queryCard") { ex ->
                if (!verifyYktdt(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":200,"success":true,"msg":"操作成功","data":{"retcode":"0","card":[{"account":"100001","name":"示例同学","unsettle_amount":250,"db_balance":12560,"elec_accamt":500,"lostflag":0,"freezeflag":0,"expdate":"20300701","cardtype":"STUDENT","card_name":"校园卡"}]}}""",
                )
            }

            server.createContext("/berserker-search/search/personal/turnover") { ex ->
                if (!verifyYktdt(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":200,"success":true,"msg":"操作成功","data":{"total":2,"current":1,"size":10,"pages":1,"records":[{"effectdateStr":"2026-12-04 12:15:00","cardBalance":12560,"tranamt":-1550,"resume":"荔园食堂一楼窗口消费","turnoverType":"消费","payName":"校园卡付款码","remark":"示例餐饮"},{"effectdateStr":"2026-12-03 09:00:00","cardBalance":14110,"tranamt":10000,"resume":"微信充值","turnoverType":"充值","payName":"微信支付","remark":"圈存充值"}]}}""",
                )
            }

            server.createContext("/berserker-search/statistics/turnover/sum/user") { ex ->
                if (!verifyYktdt(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":200,"success":true,"msg":"操作成功","data":{"2026-12-01":28.5,"2026-12-04":15.5}}""",
                )
            }

            server.createContext("/berserker-search/statistics/turnover/count") { ex ->
                if (!verifyYktdt(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":200,"success":true,"msg":"操作成功","data":{"income":200.0,"expenses":142.5}}""",
                )
            }

            server.createContext("/charge/feeitem/getThirdData") { ex ->
                if (!verifyYktdt(ex)) return@createContext
                val body = String(ex.requestBody.readAllBytes(), Charsets.UTF_8)
                val params = parseForm(body)
                val feeItemId = params["feeitemid"]?.toIntOrNull() ?: 0
                val type = params["type"]
                val level = params["level"]
                seenFeeItemIds += feeItemId

                if (type == "select") {
                    when (level) {
                        "0" -> writeJson(
                            ex,
                            """{"msg":"success","code":0,"map":{"total":2,"data":[{"value":"bldg-06","name":"荔园6栋"},{"value":"bldg-07","name":"荔园7栋"}]}}""",
                        )
                        "1" -> writeJson(
                            ex,
                            """{"msg":"success","code":0,"map":{"total":1,"data":[{"value":"floor-03","name":"3楼"}]}}""",
                        )
                        else -> writeJson(
                            ex,
                            """{"msg":"success","code":0,"map":{"total":1,"data":[{"value":"room-301","name":"6栋301"}]}}""",
                        )
                    }
                } else {
                    assertEquals("IEC", type)
                    assertEquals("3", level)
                    val room = params["room"].orEmpty()
                    val itemName = UtszUtilityFeeItem.fromId(feeItemId)?.shortArea ?: "unknown"
                    val balanceStr = when (feeItemId) {
                        205 -> "68.50"
                        202 -> "42.10"
                        203 -> "19.80"
                        204 -> "55.00"
                        221 -> "88.25"
                        else -> "0.00"
                    }
                    writeJson(
                        ex,
                        """{"msg":"success","code":0,"map":{"showData":{"1.房间名称":"$itemName-$room","2.当前总余额":"$balanceStr","3.房间总用电量":"124.6","4.房间总用水量":"12.4","数据更新时间":"2026-12-05 00:00:00"},"data":{"buildingName":"$itemName-$room","zye":$balanceStr,"yffye":$balanceStr,"bzdye":10.0,"bzsye":0.0,"bzzye":10.0,"zydl":124.6,"zysl":12.4,"zyje":98.2,"allocationZydl":18.2,"allocationZysl":1.5,"allocationZye":14.3,"updateDateTime":"2026-12-05 00:00:00"},"surplusCharge":"$balanceStr"}}""",
                    )
                }
            }

            server.createContext("/m/api/sport/project/list") { ex ->
                if (!verifyYktwtt(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":0,"msg":"成功","data":{"count":2,"list":[{"id":"proj-badminton","name":"羽毛球(主馆)","venueid":"venue-1","projecttype":1,"openstatus":200,"saleprice":"40","sporttype":"badminton"},{"id":"proj-tt","name":"乒乓球","venueid":"venue-1","projecttype":1,"openstatus":200,"saleprice":"25","sporttype":"tabletennis"}]}}""",
                )
            }

            server.createContext("/m/api/sport/calendar/list") { ex ->
                if (!verifyYktwtt(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":0,"msg":"成功","data":{"count":1,"list":[{"id":"cal-1","slicedate":"2026-12-06","projectid":"proj-badminton","status":200,"openstatus":200,"slicenum":20,"locknum":0,"opennum":10,"issale":200,"saletime":"2026-12-05 08:00:00"}]}}""",
                )
            }

            server.createContext("/m/api/sport/slice/list") { ex ->
                if (!verifyYktwtt(ex)) return@createContext
                val q = ex.requestURI.rawQuery.orEmpty()
                assertTrue("Expected paytype=1 in query: $q", q.contains("paytype=1"))
                assertTrue("Expected scene=1 in query: $q", q.contains("scene=1"))
                writeJson(
                    ex,
                    """{"code":0,"msg":"成功","data":{"placelist":[{"placeid":"place-1","placename":"羽毛球1号场","shortname":"1号场"},{"placeid":"place-2","placename":"羽毛球2号场","shortname":"2号场"}],"slicelist":[{"id":"slice-avail-200","placeid":"place-1","starttime":"19:00","endtime":"20:00","status":200,"finalunitpricey":4000,"stocknum":1,"paytypes":"2","freetype":0},{"id":"slice-booked-300","placeid":"place-2","starttime":"19:00","endtime":"20:00","status":300,"finalunitpricey":4000,"stocknum":0,"paytypes":"2","freetype":0}]}}""",
                )
            }

            server.createContext("/m/api/sport/order/list") { ex ->
                if (!verifyYktwtt(ex)) return@createContext
                assertEquals("POST", ex.requestMethod)
                writeJson(
                    ex,
                    """{"code":0,"msg":"成功","data":{"count":1,"list":[{"id":"ord-1","projectname":"羽毛球(主馆)","placename":"羽毛球1号场","slicedate":"2026-12-05","starttime":"18:00","endtime":"19:00","statusname":"已完成","payprice":4000}]}}""",
                )
            }

            server.createContext("/m/api/vip/member/list") { ex ->
                if (!verifyYktwtt(ex)) return@createContext
                assertEquals("POST", ex.requestMethod)
                writeJson(
                    ex,
                    """{"code":0,"msg":"成功","data":{"list":[{"id":"vip-1","no":"2026000001","mobile":"$syntheticMobile","cardid":"card-1","balanceprice":5000,"giftprice":0,"totalprice":5000,"balancepricey":50,"giftpricey":0,"totalpricey":50,"name":"学生卡","levelname":"学生"}]}}""",
                )
            }

            server.createContext("/m/api/sport/order/mock-submit") { ex ->
                if (!verifyYktwtt(ex)) return@createContext
                remoteBookingPosts.incrementAndGet()
                writeJson(ex, """{"code":0,"msg":"预约下单成功","data":{"orderid":"ord-new-1"}}""")
            }

            server.start()
            val base = "http://127.0.0.1:${server.address.port}"
            val filesDir = temp.newFolder("utsz-files")
            val store = UtszSessionStore(filesDir, extraAllowedHosts = setOf("127.0.0.1"))
            val client = UtszLifeClient(
                yktdtBaseUrl = base,
                yktwttBaseUrl = base,
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            val consent = FakeWriteConsentService(initialAccepted = false)
            var capturedLoginRequest: DesktopWebLoginRequest? = null
            val fakeWebLogin = object : DesktopWebLoginService {
                override val available: Boolean = true
                override val browserName: String = "Microsoft Edge"
                override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                    capturedLoginRequest = request
                    return DesktopWebLoginResult.Completed(
                        cookies = mapOf("SESSION" to rawSportsCookieVal),
                        finalUrl = "https://yktwtt.utsz.edu.cn/",
                    )
                }
            }
            val openedUrls = mutableListOf<String>()
            val ctrl = UtszLifeController(
                client = client,
                sessionStore = store,
                logger = recordingLogger(seenLogs),
                webLoginService = fakeWebLogin,
                writeConsentService = consent,
                yktdtBaseUrl = base,
                yktwttBaseUrl = base,
                browserOpener = { url ->
                    openedUrls += url
                    Result.success(Unit)
                },
                executor = directExecutor(),
            )

            try {
                // 1. synjones-auth 导入（自动剥离 bearer 前缀）+ 校园卡余额与流水
                ctrl.importSynjonesToken("Bearer $rawBearerToken")
                assertTrue(ctrl.currentState().synjonesConnected)
                assertFalse(ctrl.currentState().synjonesExpired)
                assertEquals("示例同学", ctrl.currentState().userProfile?.name)

                ctrl.refreshCampusCardAndBills(current = 1, size = 10, month = "2026-12")
                val cardState = ctrl.currentState()
                assertEquals(1, cardState.campusCards.size)
                val card = cardState.campusCards.single()
                assertEquals(12560L, card.dbBalanceFen)
                assertEquals("125.60", card.dbBalanceYuan)
                assertEquals("2.50", card.unsettleAmountYuan)
                assertEquals("5.00", card.elecAccamtYuan)
                assertEquals("正常", card.statusText)

                val records = cardState.turnoverPage?.records.orEmpty()
                assertEquals(2, records.size)
                assertEquals(-1550L, records[0].tranamtFen)
                assertEquals("-15.50", records[0].tranamtYuan)
                assertEquals("125.60", records[0].cardBalanceYuan)
                assertEquals("100.00", records[1].tranamtYuan)

                val stats = cardState.monthlyStats
                assertNotNull(stats)
                assertEquals("200.00", stats!!.totalIncomeYuan)
                assertEquals("142.50", stats.totalExpensesYuan)
                assertEquals(2, stats.dailySpends.size)
                assertEquals("15.50", stats.dailySpends.first { it.date == "2026-12-04" }.amountYuan)

                // 2. 宿舍级联选房 + 全校 5 种 feeitemid（含 205 荔园 6-10 栋）与房间偏好持久化
                assertEquals(205, ctrl.currentState().roomPref.feeitemid)
                ctrl.loadUtilityCascade(level = 0)
                assertEquals(2, ctrl.currentState().level0Options.size)
                ctrl.loadUtilityCascade(level = 1, building = "bldg-06")
                assertEquals(1, ctrl.currentState().level1Options.size)
                ctrl.loadUtilityCascade(level = 2, building = "bldg-06", floor = "floor-03")
                assertEquals(1, ctrl.currentState().level2Options.size)

                val expectedBalances = mapOf(
                    205 to "68.50",
                    202 to "42.10",
                    203 to "19.80",
                    204 to "55.00",
                    221 to "88.25",
                )
                for ((feeItemId, expectedBalance) in expectedBalances) {
                    ctrl.selectUtilityFeeItem(feeItemId)
                    ctrl.queryUtilityBalance(
                        feeitemid = feeItemId,
                        building = "bldg-06",
                        floor = "floor-03",
                        room = "room-301",
                    )
                    val bal = ctrl.currentState().utilityBalance
                    assertNotNull(bal)
                    assertEquals(feeItemId, bal!!.feeitemid)
                    assertEquals(expectedBalance, bal.surplusCharge)
                }
                assertTrue(seenFeeItemIds.containsAll(listOf(205, 202, 203, 204, 221)))
                val reloadedPref = store.loadRoomPreference()
                assertEquals(221, reloadedPref.feeitemid)
                assertEquals("bldg-06", reloadedPref.building)
                assertEquals("room-301", reloadedPref.room)

                // 3. 体育中心 H5 弹窗登录 + 项目/日历/场次 200 vs 300 判别 + 订单与 VIP 卡
                ctrl.openSportsWebLogin()
                assertNotNull(capturedLoginRequest)
                assertEquals(setOf(UtszLifeClient.YKTWTT_HOST), capturedLoginRequest!!.targetHosts)
                assertTrue(ctrl.currentState().sportsConnected)

                ctrl.refreshSportsOverview()
                val spState = ctrl.currentState()
                assertEquals(2, spState.sportProjects.size)
                assertEquals("2026-12-06", spState.selectedSliceDate)
                assertEquals(1, spState.sportOrders.size)
                assertEquals(1, spState.vipCards.size)
                assertEquals("50.00", spState.vipCards.single().totalYuan)

                val slices = spState.sliceMatrix?.slices.orEmpty()
                assertEquals(2, slices.size)
                val availSlice = slices.first { it.id == "slice-avail-200" }
                val bookedSlice = slices.first { it.id == "slice-booked-300" }
                assertEquals(200, availSlice.status)
                assertTrue(availSlice.isAvailable)
                assertEquals("可约 (200)", availSlice.statusLabel)
                assertEquals("40.00", availSlice.priceYuan)
                assertEquals(300, bookedSlice.status)
                assertFalse(bookedSlice.isAvailable)
                assertEquals("已占 (300)", bookedSlice.statusLabel)

                // 4. 写操作风险协议守卫：未同意前严禁提交，且拒绝 status=300 场次
                assertFalse(ctrl.isWriteConsentAccepted())
                ctrl.confirmSportBooking("proj-badminton", "2026-12-06", availSlice)
                assertTrue(ctrl.currentState().errorMessage.orEmpty().contains("风险协议"))
                assertTrue(openedUrls.isEmpty())
                assertEquals(0, remoteBookingPosts.get())

                // 同意协议后，仍拒绝 status=300 已占时段
                ctrl.acceptWriteConsent()
                assertTrue(ctrl.isWriteConsentAccepted())
                ctrl.confirmSportBooking("proj-badminton", "2026-12-06", bookedSlice)
                assertTrue(ctrl.currentState().errorMessage.orEmpty().contains("不可预约"))
                assertTrue(openedUrls.isEmpty())

                // 同意协议且 status=200 时允许受控预约确认（默认安全跳转 H5 网页）
                ctrl.confirmSportBooking("proj-badminton", "2026-12-06", availSlice)
                assertNotNull(ctrl.currentState().lastBookingResult)
                assertEquals(UtszLifeClient.DEFAULT_SPORTS_H5_URL, openedUrls.last())

                // 验证受控远程提交路径（若配置 endpoint）
                val remoteClient = UtszLifeClient(
                    yktdtBaseUrl = base,
                    yktwttBaseUrl = base,
                    extraAllowedHosts = setOf("127.0.0.1"),
                    sportsBookingEndpointPath = "/m/api/sport/order/mock-submit",
                )
                val remoteRes = remoteClient.submitSportBookingIfConfigured(
                    session = store.loadSession()!!,
                    projectId = "proj-badminton",
                    sliceDate = "2026-12-06",
                    slice = availSlice,
                )
                assertTrue(remoteRes.submittedRemote)
                assertEquals("ord-new-1", remoteRes.orderId)
                assertEquals(1, remoteBookingPosts.get())

                // 5. 令牌与敏感字段脱敏检查
                val savedSession = store.loadSession()
                assertNotNull(savedSession)
                val redactedStr = savedSession.toString()
                assertFalse("Session toString leaked synjonesToken!", redactedStr.contains(rawBearerToken))
                assertFalse("Session toString leaked yktwtt cookie!", redactedStr.contains(rawSportsCookieVal))
                assertTrue(
                    "Logs leaked sensitive fields!",
                    seenLogs.none { line ->
                        rawBearerToken in line ||
                            rawSportsCookieVal in line ||
                            syntheticIdNo in line ||
                            syntheticMobile in line
                    },
                )

                // 6. 双通道独立过期判定（仅 yktdt 过期时不影响 sportsConnected）
                expireYktdt.set(true)
                ctrl.refreshCampusCardAndBills()
                assertTrue(ctrl.currentState().synjonesExpired)
                assertFalse(ctrl.currentState().sportsExpired)
                expireYktdt.set(false)

                expireYktwtt.set(true)
                ctrl.refreshSportsOverview()
                assertTrue(ctrl.currentState().sportsExpired)
                expireYktwtt.set(false)

                // 手动 Cookie 导入与登出清理
                ctrl.importYktwttCookie("Cookie: SESSION=$rawSportsCookieVal")
                assertFalse(ctrl.currentState().sportsExpired)
                assertTrue(ctrl.currentState().sportsConnected)

                ctrl.logoutAll()
                assertFalse(ctrl.currentState().synjonesConnected)
                assertFalse(ctrl.currentState().sportsConnected)
                assertNull(store.loadSession())
            } finally {
                ctrl.close()
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun packagedPluginJarLoadsAndUninstallsCleanlyThroughHost() {
        val jarPath = System.getProperty("utszLifePluginJar")
        assertNotNull(jarPath)
        val jarFile = File(jarPath)
        assertTrue(jarFile.isFile)
        val pluginsDir = temp.newFolder("plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            val plugin = host.installFromJar(jarFile)
            assertEquals(UtszLifeDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals("utsz-life-v2", host.service(UtszLifeDesktopPlugin.CAPABILITY_SERVICE_KEY))
            val navEntry = host.navEntries().firstOrNull { it.id == UtszLifeDesktopPlugin.NAV_ID }
            assertNotNull(navEntry)
            assertEquals(310, navEntry?.order)
            val panelEntry = host.panelEntries().firstOrNull { it.entry.id == UtszLifeDesktopPlugin.PANEL_ID }
            assertNotNull(panelEntry)
            assertEquals(310, panelEntry?.entry?.order)
            assertTrue(host.uninstall(plugin.id))
            assertFalse(host.isInstalled(plugin.id))
        }
    }
}
