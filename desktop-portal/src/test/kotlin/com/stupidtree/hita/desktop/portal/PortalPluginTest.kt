package com.stupidtree.hita.desktop.portal

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.host.DesktopPluginHost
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
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class PortalPluginTest {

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

    @Test
    fun fullPortalProtocolWebLoginExpiryCardNewsLifeAppsBadmintonAndConsentGuard() {
        val expireNextCall = AtomicBoolean(false)
        val failSpending = AtomicBoolean(false)
        val draftSavedCount = AtomicInteger(0)
        val confirmCount = AtomicInteger(0)
        val seenLogTokens = CopyOnWriteArrayList<String>()
        val expectedToken = "example-portal-session-placeholder" // pii-ok: synthetic fixture
        val expectedTicket = "ST-example-ticket-9988" // pii-ok: synthetic fixture
        val expectedCaptchaToken = "example-captcha-token-placeholder" // pii-ok: synthetic fixture

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            fun writeJson(ex: com.sun.net.httpserver.HttpExchange, json: String, status: Int = 200) {
                val bytes = json.toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
                ex.sendResponseHeaders(status, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }

            fun requireTokenOrExpired(ex: com.sun.net.httpserver.HttpExchange): Boolean {
                val tok = ex.requestHeaders.getFirst("token")
                if (expireNextCall.get() || tok != expectedToken) {
                    writeJson(ex, """{"code":500,"msg":"参数缺失"}""")
                    return false
                }
                return true
            }

            server.createContext("/portal-api/ssologin") { ex ->
                val query = ex.requestURI.rawQuery.orEmpty()
                val referer = ex.requestHeaders.getFirst("Referer").orEmpty()
                assertTrue("Expected Referer ending with /portal/, got $referer", referer.endsWith("/portal/"))
                assertTrue("Expected ticket in query, got $query", query.contains("t=$expectedTicket"))
                writeJson(ex, """{"code":0,"msg":"success","data":"$expectedToken"}""")
            }

            server.createContext("/portal-api/system/getUserInfo") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","data":{"id":"u-01","loginName":"2026000001","name":"示例同学","userType":"student","bmmc":"计算机科学与技术学院","office":"H区"}}""",
                )
            }

            server.createContext("/portal-api/index/getBillSummaryBySno") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","data":{"cardbalance":"12580","flagname":"正常","procdatetime":"2026-03-15 12:30:00"}}""",
                )
            }

            server.createContext("/portal-api/index/getCountYkt") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                if (failSpending.get()) {
                    writeJson(ex, """{"code":503,"msg":"统计服务暂不可用"}""")
                    return@createContext
                }
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","data":{"yesterdayAmount":"24.50","weekAmount":"138.00","monthAmount":"412.60"}}""",
                )
            }

            server.createContext("/portal-api/index/getBillDetailList") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                val q = ex.requestURI.rawQuery.orEmpty()
                assertTrue(q.contains("status=1"))
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","total":2,"rows":[{"tranamt":-1450,"effectdate":"2026-03-15 12:18:05","mercname":"荔园二食堂二楼窗口","tranname":"餐费支出"},{"tranamt":"-600","effectdate":"2026/03/15 08:12:40","mercname":"荔园一食堂早餐档口","tranname":"餐费支出"}]}""",
                )
            }

            for (cat in PortalNewsCategory.entries) {
                server.createContext("/portal-api/info/${cat.endpoint}") { ex ->
                    if (!requireTokenOrExpired(ex)) return@createContext
                    val payload = if (cat == PortalNewsCategory.WORK_NOTICE) {
                        """{"code":0,"msg":"success","data":[["关于2026年春季学期课程选退课安排的通知","教务部","2026-03-01","https://info.hitsz.edu.cn/content.jsp?id=10001"]]}"""
                    } else {
                        """{"code":0,"msg":"success","data":[{"id":"${cat.endpoint}-1","title":"${cat.label}示例条目","department":"学校办公室","publishTime":"2026-03-10","url":"https://info.hitsz.edu.cn/${cat.endpoint}/1"}]}"""
                    }
                    writeJson(ex, payload)
                }
            }

            server.createContext("/portal-api/index/getBookDetailList") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","pageNum":1,"total":1,"rows":[{"bookName":"深入理解计算机系统","borrowDate":"2026-03-01","dueDate":"2026-04-01","status":"在借"}]}""",
                )
            }

            server.createContext("/portal-api/personal/myApply") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                val statusParam = if (ex.requestURI.rawQuery.orEmpty().contains("status=1")) "1" else "0"
                val label = if (statusParam == "1") "已完成" else "审批中"
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","data":{"total":1,"pageNum":1,"pageSize":20,"list":[{"id":"apply-$statusParam","title":"学籍证明申请-$statusParam","statusName":"$label","applyTime":"2026-03-12 10:00:00","url":"https://dxcdp.hitsz.edu.cn/portal/apply/$statusParam"}]}}""",
                )
            }

            server.createContext("/portal-api/index/getAppEntrances") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","data":[{"id":"app-eas-01","name":"本研教学管理与服务","type":"xxpt","url":"https://jw.hitsz.edu.cn/cas","deptName":"教务部","visitsCount":12500},{"id":"app-xg-02","name":"学工系统","type":"xxpt","url":"https://xuegong.hitsz.edu.cn/cas","deptName":"学生工作部","visitsCount":8600}]}""",
                )
            }

            server.createContext("/portal-api/index/getHotAppEntrances") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":0,"msg":"success","data":[{"id":"app-eas-01","name":"本研教学管理与服务","type":"xxpt","url":"https://jw.hitsz.edu.cn/cas","deptName":"教务部","visitsCount":12500}]}""",
                )
            }

            fun verifyBizHeaders(ex: com.sun.net.httpserver.HttpExchange) {
                val origin = ex.requestHeaders.getFirst("Origin").orEmpty()
                val referer = ex.requestHeaders.getFirst("Referer").orEmpty()
                assertTrue("Expected Origin header, got $origin", origin.startsWith("http://127.0.0.1:"))
                assertTrue("Expected Referer ending with /biz/, got $referer", referer.endsWith("/biz/"))
            }

            server.createContext("/api/dspBdmResource/list") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                verifyBizHeaders(ex)
                writeJson(
                    ex,
                    """{"code":0,"msg":"操作成功","total":2,"rows":[{"id":"bdm-court-example-01","bdmName":"1号羽毛球场","location":"综合体育馆一楼","status":"0"},{"id":"bdm-court-example-02","bdmName":"2号羽毛球场","location":"综合体育馆一楼","status":"0"}]}""",
                )
            }

            server.createContext("/api/system/getUserInfo") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                verifyBizHeaders(ex)
                writeJson(
                    ex,
                    """{"code":0,"msg":"操作成功","data":{"xm":"示例同学","zgh":"2026000001","bmmc":"计算机科学与技术学院","contact":"13800000000"}}""",
                )
            }

            server.createContext("/api/dspApproveApplyBdm/getOptionalTime") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                verifyBizHeaders(ex)
                writeJson(
                    ex,
                    """{"code":0,"msg":"操作成功","data":[{"date":"2026-12-06","isAvail":true,"data":[{"occupationTime":"09:00:00"},{"occupationTime":"10:00:00"}],"timeBlocks":[{"startTime":"12:00","endTime":"14:00"},{"startTime":"18:30","endTime":"20:00"}]},{"date":"2026-12-07","isAvail":false,"data":[],"timeBlocks":[]}]}""",
                )
            }

            server.createContext("/api/dspApproveApplyBdm/captcha") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                verifyBizHeaders(ex)
                writeJson(
                    ex,
                    """{"code":0,"msg":"操作成功","data":{"token":"$expectedCaptchaToken","bg":"data:image/png;base64,AAAA","slider":"data:image/png;base64,BBBB","width":320,"y":54,"blockSize":52}}""",
                )
            }

            server.createContext("/api/dspApproveApplyBdm/captchaVerify") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                verifyBizHeaders(ex)
                val body = String(ex.requestBody.readAllBytes(), Charsets.UTF_8)
                assertTrue(body.contains(expectedCaptchaToken))
                assertTrue(body.contains("\"x\":148"))
                writeJson(ex, """{"code":0,"msg":"验证成功"}""")
            }

            server.createContext("/api/dspApproveApplyBdm/saveBdmInfo") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                verifyBizHeaders(ex)
                val body = String(ex.requestBody.readAllBytes(), Charsets.UTF_8)
                assertTrue(body.contains("\"bookingCategory\":\"1\""))
                draftSavedCount.incrementAndGet()
                writeJson(ex, """{"code":0,"msg":"保存成功","data":{"applyId":"bdm-apply-example-001"}}""")
            }

            server.createContext("/api/dspApproveApplyBdm/confirmBdmInfo") { ex ->
                if (!requireTokenOrExpired(ex)) return@createContext
                verifyBizHeaders(ex)
                val body = String(ex.requestBody.readAllBytes(), Charsets.UTF_8)
                assertTrue(body.contains("\"captchaToken\":\"$expectedCaptchaToken\""))
                assertTrue(body.contains("\"captchaX\":148"))
                confirmCount.incrementAndGet()
                writeJson(ex, """{"code":0,"msg":"预约成功","data":{"applyId":"bdm-apply-example-001","status":"CONFIRMED"}}""")
            }

            server.start()
            val base = "http://127.0.0.1:${server.address.port}"
            val client = PortalClient(baseUrl = base, extraAllowedHosts = setOf("127.0.0.1"))
            val store = PortalSessionStore(temp.newFolder("portal-files"), extraAllowedHosts = setOf("127.0.0.1"))
            val consent = FakeWriteConsentService(initialAccepted = false)
            var capturedLoginReq: DesktopWebLoginRequest? = null
            val fakeWebLogin = object : DesktopWebLoginService {
                override val available: Boolean = true
                override val browserName: String = "Microsoft Edge"
                override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                    capturedLoginReq = request
                    return DesktopWebLoginResult.Completed(
                        cookies = emptyMap(),
                        finalUrl = "https://dxcdp.hitsz.edu.cn/portal/?t=$expectedTicket",
                        queryParams = mapOf("t" to expectedTicket),
                    )
                }
            }
            val openedUrls = mutableListOf<String>()
            val ctrl = PortalController(
                client = client,
                sessionStore = store,
                logger = recordingLogger(seenLogTokens),
                webLoginService = fakeWebLogin,
                writeConsentService = consent,
                baseUrl = base,
                browserOpener = { url ->
                    openedUrls += url
                    Result.success(Unit)
                },
                executor = directExecutor(),
            )
            try {
                // 1. 共享 CAS 一键登录（?t= -> /portal-api/ssologin 换取 token）
                ctrl.openAutoLogin()
                assertNotNull(capturedLoginReq)
                assertTrue(capturedLoginReq!!.preferSilentCasReuse)
                assertEquals(PortalClient.PORTAL_ENTRY_URL, capturedLoginReq!!.entryUrl)
                assertEquals(setOf("dxcdp.hitsz.edu.cn"), capturedLoginReq!!.targetHosts)
                assertTrue(capturedLoginReq!!.blockedPathSubstrings.containsAll(setOf("login", "authserver", "/logout")))
                assertEquals(setOf("t"), capturedLoginReq!!.captureQueryParams)

                val s1 = ctrl.currentState()
                assertTrue(s1.loggedIn)
                assertFalse(s1.sessionExpired)
                assertEquals("示例同学", s1.userProfile?.name)

                // 2. 校园卡分 -> 元转换（字符串 cardbalance / 数字与字符串 tranamt）
                assertEquals("125.80", s1.cardSummary?.balanceYuan)
                assertEquals(12580L, s1.cardSummary?.balanceFen)
                assertEquals("24.50", s1.cardSummary?.yesterdaySpending)
                val txs = s1.transactionsPage?.items.orEmpty()
                assertEquals(2, txs.size)
                assertEquals("-14.50", txs[0].amountYuan)
                assertEquals(-1450L, txs[0].amountFen)
                assertEquals("-6.00", txs[1].amountYuan)
                assertEquals(-600L, txs[1].amountFen)

                // getCountYkt 异常时静默降级
                failSpending.set(true)
                ctrl.refreshCard()
                assertEquals("125.80", ctrl.currentState().cardSummary?.balanceYuan)
                assertNull(ctrl.currentState().cardSummary?.yesterdaySpending)
                failSpending.set(false)

                // 3. 6 类校园资讯 JSON
                for (cat in PortalNewsCategory.entries) {
                    ctrl.selectNewsCategory(cat)
                    val items = ctrl.currentState().newsByCategory[cat].orEmpty()
                    assertEquals("Expected 1 item for ${cat.endpoint}", 1, items.size)
                }
                assertEquals(
                    "教务部",
                    ctrl.currentState().newsByCategory[PortalNewsCategory.WORK_NOTICE]?.single()?.department,
                )

                // 4. 图书借阅、办事申请、应用入口
                ctrl.refreshLife(applyStatus = "0")
                assertEquals("深入理解计算机系统", ctrl.currentState().bookBorrows?.items?.single()?.bookName)
                assertEquals("审批中", ctrl.currentState().myApplies?.items?.single()?.status)
                ctrl.refreshLife(applyStatus = "1")
                assertEquals("已完成", ctrl.currentState().myApplies?.items?.single()?.status)

                ctrl.refreshApps()
                assertEquals(2, ctrl.currentState().allApps.size)
                assertEquals(1, ctrl.currentState().hotApps.size)
                ctrl.openExternalUrl(ctrl.currentState().allApps.first().url, "教务")
                assertEquals("https://jw.hitsz.edu.cn/cas", openedUrls.last())

                // 5. 羽毛球场地与可预约时段计算
                ctrl.refreshBadminton()
                val badState = ctrl.currentState()
                assertEquals(2, badState.badmintonCourts.size)
                assertEquals("13800000000", badState.badmintonUser?.contact)
                assertEquals(2, badState.badmintonDays.size)
                val day1 = badState.badmintonDays[0]
                assertEquals(14, day1.slots.size) // 08:00..21:00 共 14 个时段
                val slotMap = day1.slots.associateBy { it.hour }
                assertTrue(slotMap[8]!!.available)
                assertFalse(slotMap[9]!!.available)   // occupationTime 09:00:00
                assertFalse(slotMap[10]!!.available)  // occupationTime 10:00:00
                assertTrue(slotMap[11]!!.available)
                assertFalse(slotMap[12]!!.available)  // timeBlock 12:00-14:00
                assertFalse(slotMap[13]!!.available)  // timeBlock 12:00-14:00
                assertTrue(slotMap[14]!!.available)
                assertFalse(slotMap[18]!!.available)  // timeBlock 18:30-20:00
                assertFalse(slotMap[19]!!.available)  // timeBlock 18:30-20:00
                assertTrue(slotMap[20]!!.available)   // 20:00-21:00 不与 18:30-20:00 重叠
                assertTrue(slotMap[21]!!.available)
                val day2 = badState.badmintonDays[1]
                assertTrue(day2.slots.none { it.available })

                // 6. 写操作风险协议守卫：未同意前禁止任何写操作
                val payload = BadmintonBookingPayload(
                    applyName = "示例同学",
                    personId = "2026000001",
                    applyUnitName = "计算机科学与技术学院",
                    contact = "13800000000",
                    bdmId = "bdm-court-example-01",
                    bdmName = "1号羽毛球场",
                    bookingDate = "2026-12-06",
                    bookingTime = "08:00:00",
                )
                assertFalse(ctrl.isWriteConsentAccepted())
                ctrl.saveBadmintonDraft(payload)
                ctrl.requestBadmintonCaptcha()
                ctrl.verifyAndConfirmBadmintonBooking(payload, expectedCaptchaToken, 148)
                assertEquals(0, draftSavedCount.get())
                assertEquals(0, confirmCount.get())
                assertNull(ctrl.currentState().badmintonCaptcha)
                assertTrue(ctrl.currentState().errorMessage.orEmpty().contains("风险协议"))

                // 同意协议后允许暂存与人工滑块确认预约
                ctrl.acceptWriteConsent()
                assertTrue(ctrl.isWriteConsentAccepted())
                assertTrue(ctrl.currentState().writeConsentAccepted)

                ctrl.saveBadmintonDraft(payload)
                assertEquals(1, draftSavedCount.get())
                assertEquals("bdm-apply-example-001", ctrl.currentState().lastBookingResult?.applyId)

                ctrl.requestBadmintonCaptcha()
                val challenge = ctrl.currentState().badmintonCaptcha
                assertNotNull(challenge)
                assertFalse(challenge.toString().contains(expectedCaptchaToken))

                ctrl.verifyAndConfirmBadmintonBooking(payload, challenge!!.token, 148)
                assertEquals(1, confirmCount.get())
                assertEquals("CONFIRMED", ctrl.currentState().lastBookingResult?.status)

                // 直接网页兜底按钮
                ctrl.openBadmintonBizPortal()
                assertEquals(PortalClient.BIZ_PORTAL_URL, openedUrls.last())

                // 7. 令牌脱敏与磁盘持久化检查
                val saved = store.load()
                assertNotNull(saved)
                assertFalse(saved.toString().contains(expectedToken))
                assertTrue(seenLogTokens.none { expectedToken in it || expectedCaptchaToken in it })

                // 8. HTTP 200 {"code": 500, "msg": "参数缺失"} 过期会话判定
                expireNextCall.set(true)
                ctrl.refreshCard()
                assertTrue(ctrl.currentState().sessionExpired)

                // 9. 手动粘贴 ?t= 回调链接与 JSON token 包装解包
                expireNextCall.set(false)
                ctrl.submitManualCredential("https://dxcdp.hitsz.edu.cn/portal/#/?t=$expectedTicket")
                assertFalse(ctrl.currentState().sessionExpired)
                assertTrue(ctrl.currentState().loggedIn)

                ctrl.submitManualCredential("""{"value":"$expectedToken","expire":1800000000000}""")
                assertFalse(ctrl.currentState().sessionExpired)

                ctrl.logout()
                assertFalse(ctrl.currentState().loggedIn)
                assertNull(store.load())
            } finally {
                ctrl.close()
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun packagedPluginJarLoadsAndUninstallsCleanlyThroughHost() {
        val jarPath = System.getProperty("portalPluginJar")
        assertNotNull(jarPath)
        val jarFile = File(jarPath)
        assertTrue(jarFile.isFile)
        val pluginsDir = temp.newFolder("plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            val plugin = host.installFromJar(jarFile)
            assertEquals(PortalDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals("portal-v2", host.service(PortalDesktopPlugin.CAPABILITY_SERVICE_KEY))
            val navEntry = host.navEntries().firstOrNull { it.id == PortalDesktopPlugin.NAV_ID }
            assertNotNull(navEntry)
            assertEquals(270, navEntry?.order)
            val panelEntry = host.panelEntries().firstOrNull { it.entry.id == PortalDesktopPlugin.PANEL_ID }
            assertNotNull(panelEntry)
            assertEquals(270, panelEntry?.entry?.order)
            assertTrue(host.uninstall(plugin.id))
            assertFalse(host.isInstalled(plugin.id))
        }
    }
}
