package com.stupidtree.hita.desktop.affairs

import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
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

class AffairsPluginTest {

    @get:Rule
    val temp = TemporaryFolder()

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
    fun allThreeSystemsCasLoginManualFallbackExpiryAgendaSyncAndRedaction() {
        val xuegongCookie = "xg-session-placeholder-123" // pii-ok: synthetic fixture
        val ihitszCookie = "ihitsz-session-placeholder-456" // pii-ok: synthetic fixture
        val fuwuCookie = "fuwu-session-placeholder-789" // pii-ok: synthetic fixture
        val fuwuSignKey = "fuwu-signkey-placeholder-abc" // pii-ok: synthetic fixture
        val rotatedCookie = "xg-rotated-cookie-999" // pii-ok: synthetic fixture

        val expireXuegongMode = AtomicInteger(0) // 0=ok, 1=302 CAS, 2=401, 3=json unauth
        val expireIhitsz = AtomicBoolean(false)
        val expireFuwu = AtomicBoolean(false)
        val agendaChangeCount = AtomicInteger(0)
        val seenLogs = CopyOnWriteArrayList<String>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            fun writeJson(ex: HttpExchange, json: String, status: Int = 200) {
                val bytes = json.toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
                ex.sendResponseHeaders(status, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }

            fun hasCookie(ex: HttpExchange, expectedValue: String): Boolean =
                ex.requestHeaders.getFirst("Cookie").orEmpty().contains(expectedValue)

            // ----------------------------------------------------------------
            // 1. 学工系统（xuegong.hitsz.edu.cn）Mock 端点
            // ----------------------------------------------------------------
            fun checkXuegongAuth(ex: HttpExchange): Boolean {
                when (expireXuegongMode.get()) {
                    1 -> {
                        ex.responseHeaders.add(
                            "Location",
                            "https://ids.hit.edu.cn/authserver/login?service=https%3A%2F%2Fxuegong.hitsz.edu.cn%2Fcas",
                        )
                        ex.sendResponseHeaders(302, -1)
                        ex.close()
                        return false
                    }
                    2 -> {
                        writeJson(ex, """{"isSuccess":false,"msg":"Unauthorized"}""", status = 401)
                        return false
                    }
                    3 -> {
                        writeJson(ex, """{"isSuccess":false,"msg":"用户未登录，请重新登录"}""")
                        return false
                    }
                }
                if (!hasCookie(ex, xuegongCookie)) {
                    ex.responseHeaders.add("Location", "https://ids.hit.edu.cn/authserver/login")
                    ex.sendResponseHeaders(302, -1)
                    ex.close()
                    return false
                }
                return true
            }

            server.createContext("/center/getjbxx") { ex ->
                if (!checkXuegongAuth(ex)) return@createContext
                ex.responseHeaders.add("Set-Cookie", "route=$rotatedCookie; Path=/; HttpOnly")
                writeJson(
                    ex,
                    """{"isSuccess":true,"msg":"","module":{"YHID":"2026000001","XM":"示例同学","XB":"男","XYDM":"01","XYMC":"计算机科学与技术学院","NJ":"2026","XSLB":"本科生","FDYXM":"张示例","SFZYZ":"1"}}""",
                )
            }

            server.createContext("/center/getXsdb") { ex ->
                if (!checkXuegongAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"isSuccess":true,"msg":"","module":[{"id":"xg-db-1","bt":"2026春学年家庭经济情况核对","sqlx":"资助认定","clzt":"待确认","cjsj":"2026-03-14 09:30:00","url":"/xs/zzrd"}]}""",
                )
            }

            server.createContext("/center/gettsxx") { ex ->
                if (!checkXuegongAuth(ex)) return@createContext
                writeJson(ex, """{"isSuccess":true,"msg":"","module":{"XXSL":3}}""")
            }

            server.createContext("/center/getwdsq") { ex ->
                if (!checkXuegongAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"isSuccess":true,"msg":"","module":[{"slid":"sl-2026-0001","sqlx":"jxj","sqmc":"2025-2026学年学业奖学金申请","dqhj":2,"hjhslh":{"dqhj":2,"hjh":3},"jdmx":[{"hjmc":"学生提交","clzt":"已通过","clrxm":"示例同学","clsj":"2026-03-10"},{"hjmc":"辅导员审核","clzt":"审批中","clrxm":"张示例"},{"hjmc":"学院评审","clzt":"未开始"}],"url":"/xs/jxjsqls?jg=u"}]}""",
                )
            }

            server.createContext("/xs/jxjsqls/getjxjls") { ex ->
                if (!checkXuegongAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"isSuccess":true,"msg":"","module":{"data":[{"ndmc":"2025-2026","jxjmc":"示例学业奖学金","djmc":"二等奖","je":"2000","dqhj":"已通过"}]}}""",
                )
            }

            server.createContext("/xs/rychsqls/getrychls") { ex ->
                if (!checkXuegongAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"isSuccess":true,"msg":"","module":{"data":[{"ndmc":"2025-2026","rychmc":"三好学生","djmc":"校级","dqhj":"已公示"}]}}""",
                )
            }

            server.createContext("/zhxy-xgzs/xg_qjgl/qjglxs/getQjgljl") { ex ->
                if (!checkXuegongAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"isSuccess":true,"msg":"","module":{"data":[{"id":"qj-2026-0001","bt":"示例外出参加学术会议请假","bdmc":"学生请假","bmmc":"计算机科学与技术学院","cjsj":"2026-03-10 09:00:00","clzt":"已通过","clrxm":"张示例","clyj":"同意"}]}}""",
                )
            }

            // ----------------------------------------------------------------
            // 2. 深圳一站式服务大厅（i.hitsz.edu.cn）Mock 端点
            // ----------------------------------------------------------------
            fun checkIhitszAuth(ex: HttpExchange): Boolean {
                if (expireIhitsz.get() || !hasCookie(ex, ihitszCookie)) {
                    writeJson(ex, """{"code":"401","msg":"未登录"}""", status = 403)
                    return false
                }
                return true
            }

            server.createContext("/service/a/person/task/need") { ex ->
                if (!checkIhitszAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":"0","msg":"success","content":{"count":1,"pageNo":1,"pageSize":10,"list":[{"id":"task-2026-001","title":"示例办事申请单","status":"审批中","createDate":"2026-03-12 10:30:00","appName":"教务部"}]}}""",
                )
            }

            server.createContext("/service/a/person/task/done") { ex ->
                if (!checkIhitszAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":"0","msg":"success","content":{"count":1,"pageNo":1,"pageSize":10,"list":[{"id":"task-done-001","title":"在读证明电子签章","status":"已办结","createDate":"2026-03-01 14:20:00","appName":"教务部"}]}}""",
                )
            }

            server.createContext("/service/a/person/mytask") { ex ->
                if (!checkIhitszAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":"0","msg":"success","content":{"count":1,"pageNo":1,"pageSize":10,"list":[{"id":"my-task-001","title":"校园网固定IP申请","status":"审批中","createDate":"2026-03-14 16:00:00","appName":"网络与计算中心"}]}}""",
                )
            }

            server.createContext("/service/a/person/recommend") { ex ->
                if (!checkIhitszAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"code":"0","msg":"success","content":[{"id":"srv-001","name":"在读证明自助打印","appName":"教务部","way":"xsbl","role":"学生","evaluateScore":5.0}]}""",
                )
            }

            server.createContext("/service/a/service/center/list") { ex ->
                if (!checkIhitszAuth(ex)) return@createContext
                val body = String(ex.requestBody.readAllBytes(), StandardCharsets.UTF_8)
                val params = body.split('&').mapNotNull { pair ->
                    val eq = pair.indexOf('=')
                    if (eq <= 0) null
                    else URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8) to
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)
                }.toMap()
                val query = params["serviceName"].orEmpty()
                val allServices = listOf(
                    """{"id":"srv-001","name":"在读证明自助打印","appName":"教务部","way":"xsbl","role":"学生","evaluateScore":5.0}""",
                    """{"id":"srv-002","name":"校内固定IP地址申请","appName":"网络与计算中心","way":"xsbl","role":"学生","evaluateScore":4.9}""",
                )
                val matched = if (query.isBlank()) allServices else allServices.filter { it.contains(query) }
                writeJson(
                    ex,
                    """{"code":"0","msg":"success","content":{"tpage":1,"pageNo":1,"pageSize":50,"count":${matched.size},"list":[${matched.joinToString(",")}]}}""",
                )
            }

            // ----------------------------------------------------------------
            // 3. 校本部联动网上办事大厅（fuwu.hit.edu.cn）Mock 端点
            // ----------------------------------------------------------------
            fun checkFuwuAuth(ex: HttpExchange): Boolean {
                if (expireFuwu.get() || !hasCookie(ex, fuwuCookie)) {
                    writeJson(ex, """{"d":null,"e":"401","m":"请先登录"}""")
                    return false
                }
                return true
            }

            server.createContext("/site/user/baseinfo") { ex ->
                if (!checkFuwuAuth(ex)) return@createContext
                assertEquals(fuwuSignKey, ex.requestHeaders.getFirst("sign-key"))
                writeJson(
                    ex,
                    """{"e":"","m":"操作成功","d":{"uid":100001,"username":"2026000001","number":"2026000001","name":"示例同学","depart_id":101,"depart_name":"计算机科学与技术学院（深圳）","identity_type":"student"}}""",
                )
            }

            server.createContext("/site/session/list") { ex ->
                if (!checkFuwuAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"e":"","m":"操作成功","d":{"page":"1","perpage":10,"running":1,"total":1,"list":[{"id":"sess-2026-001","app_name":"校内固定IP地址申请","status":"running","create_time":"2026-03-15 10:00:00"}]}}""",
                )
            }

            server.createContext("/site/task/list") { ex ->
                if (!checkFuwuAuth(ex)) return@createContext
                val q = ex.requestURI.rawQuery.orEmpty()
                assertTrue(q.contains("task_type=1"))
                assertTrue(q.contains("query_type=1"))
                writeJson(
                    ex,
                    """{"e":"","m":"操作成功","d":{"page":1,"perpage":10,"total":1,"list":[{"id":"task-hit-001","title":"示例办事待办任务","status":"pending","create_time":"2026-03-15 11:00:00"}]}}""",
                )
            }

            server.createContext("/site/message/list") { ex ->
                if (!checkFuwuAuth(ex)) return@createContext
                writeJson(
                    ex,
                    """{"e":"","m":"操作成功","d":{"total":1,"list":[{"id":"msg-001","title":"审批进度提醒","content":"您的校内固定IP申请已进入审核","create_time":"2026-03-15 10:05:00","is_read":false}]}}""",
                )
            }

            server.start()
            val base = "http://127.0.0.1:${server.address.port}"
            val overrides = mapOf(
                AffairsServiceKind.XUEGONG to base,
                AffairsServiceKind.IHITSZ to base,
                AffairsServiceKind.FUWU_HIT to base,
            )
            val client = AffairsClient(
                baseUrlOverrides = overrides,
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            val store = AffairsSessionStore(
                filesDir = temp.newFolder("affairs-files"),
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            val capturedRequests = mutableListOf<DesktopWebLoginRequest>()
            val fakeWebLogin = object : DesktopWebLoginService {
                override val available: Boolean = true
                override val browserName: String = "Microsoft Edge"
                override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                    capturedRequests += request
                    val cookies = when {
                        AffairsServiceKind.XUEGONG.host in request.targetHosts ->
                            mapOf("JSESSIONID" to xuegongCookie)
                        AffairsServiceKind.IHITSZ.host in request.targetHosts ->
                            mapOf("JSESSIONID" to ihitszCookie)
                        else ->
                            mapOf("PHPSESSID" to fuwuCookie)
                    }
                    return DesktopWebLoginResult.Completed(
                        cookies = cookies,
                        finalUrl = request.entryUrl,
                    )
                }
            }

            val openedUrls = mutableListOf<String>()
            val ctrl = AffairsController(
                client = client,
                sessionStore = store,
                logger = recordingLogger(seenLogs),
                onAgendaChanged = { agendaChangeCount.incrementAndGet() },
                webLoginService = fakeWebLogin,
                baseUrlOverrides = overrides,
                browserOpener = { url ->
                    openedUrls += url
                    Result.success(Unit)
                },
                executor = directExecutor(),
            )
            try {
                // A. 学工系统 CAS 自动登录（preferSilentCasReuse = true）
                ctrl.openAutoLogin(AffairsServiceKind.XUEGONG)
                assertEquals(1, capturedRequests.size)
                assertTrue(capturedRequests[0].preferSilentCasReuse)
                assertEquals(setOf("xuegong.hitsz.edu.cn"), capturedRequests[0].targetHosts)

                val sAfterXg = ctrl.currentState()
                assertTrue(sAfterXg.xuegongAuth.loggedIn)
                assertFalse(sAfterXg.xuegongAuth.sessionExpired)
                assertEquals("示例同学", sAfterXg.xuegong?.profile?.name)
                assertEquals("张示例", sAfterXg.xuegong?.profile?.counselorName)
                assertEquals(3, sAfterXg.xuegong?.unreadCount)
                assertEquals(1, sAfterXg.xuegong?.todos?.size)
                assertEquals(1, sAfterXg.xuegong?.applications?.size)
                assertEquals(3, sAfterXg.xuegong?.applications?.first()?.steps?.size)
                assertEquals(ApprovalStepState.CURRENT, sAfterXg.xuegong?.applications?.first()?.steps?.get(1)?.state)
                assertEquals(1, sAfterXg.xuegong?.scholarships?.size)
                assertEquals(1, sAfterXg.xuegong?.honors?.size)
                assertEquals(1, sAfterXg.xuegong?.leaveRecords?.size)

                // B. 深圳一站式 CAS 自动登录 + 服务目录搜索
                ctrl.openAutoLogin(AffairsServiceKind.IHITSZ)
                assertEquals(2, capturedRequests.size)
                assertTrue(capturedRequests[1].preferSilentCasReuse)
                assertEquals(setOf("i.hitsz.edu.cn"), capturedRequests[1].targetHosts)
                assertEquals(1, ctrl.currentState().ihitsz?.needTasks?.count)
                assertEquals(1, ctrl.currentState().ihitsz?.doneTasks?.count)
                assertEquals(1, ctrl.currentState().ihitsz?.myTasks?.count)
                assertEquals(1, ctrl.currentState().ihitsz?.recommendedServices?.size)
                assertEquals(2, ctrl.currentState().ihitsz?.catalogPage?.count)

                ctrl.searchIhitszCatalog("固定IP")
                val filteredCat = ctrl.currentState().ihitsz?.catalogPage
                assertEquals(1, filteredCat?.count)
                assertEquals("校内固定IP地址申请", filteredCat?.items?.single()?.name)

                // C. 校本部联动：手动 Cookie + sign-key 回退
                ctrl.submitManualCookie(
                    AffairsServiceKind.FUWU_HIT,
                    "Cookie: PHPSESSID=$fuwuCookie; other=abc",
                    signKey = fuwuSignKey,
                )
                val sAfterFuwu = ctrl.currentState()
                assertTrue(sAfterFuwu.fuwuHitAuth.loggedIn)
                assertEquals("计算机科学与技术学院（深圳）", sAfterFuwu.fuwuHit?.userInfo?.departName)
                assertEquals(1, sAfterFuwu.fuwuHit?.taskTotal)
                assertEquals(1, sAfterFuwu.fuwuHit?.runningCount)
                assertEquals(1, sAfterFuwu.fuwuHit?.messageTotal)

                // D. 宿主「今日日程」联动校验（学工待办 + 学工审批 + 一站式待办 + 校本部待办 + 校本部在办 = 5 项）
                val agenda = ctrl.agendaItems()
                assertEquals(5, agenda.size)
                assertTrue(agenda.all { it.sourceLabel == "学工/一站式" })
                assertTrue(agenda.any { it.id == "affairs:xuegong:todo:xg-db-1" && it.status == DesktopAgendaStatus.PENDING })
                assertTrue(agenda.any { it.id == "affairs:xuegong:app:sl-2026-0001" && it.status == DesktopAgendaStatus.IN_PROGRESS })
                assertTrue(agenda.any { it.id == "affairs:ihitsz:need:task-2026-001" && it.status == DesktopAgendaStatus.PENDING })
                assertTrue(agenda.any { it.id == "affairs:fuwu:task:task-hit-001" && it.status == DesktopAgendaStatus.PENDING })
                assertTrue(agenda.any { it.id == "affairs:fuwu:session:sess-2026-001" && it.status == DesktopAgendaStatus.IN_PROGRESS })
                assertTrue(agendaChangeCount.get() >= 3)

                // E. 打开原网页链接校验
                ctrl.openOriginalWebPage(AffairsServiceKind.IHITSZ)
                assertEquals(AffairsServiceKind.IHITSZ.homeUrl, openedUrls.last())

                // F. 持久化、Set-Cookie 轮转、脱敏检查
                val saved = store.load()
                assertNotNull(saved.xuegong)
                assertNotNull(saved.ihitsz)
                assertNotNull(saved.fuwuHit)
                assertEquals(rotatedCookie, saved.xuegong?.cookies?.get("route"))
                val bundleStr = saved.toString()
                assertFalse(bundleStr.contains(xuegongCookie))
                assertFalse(bundleStr.contains(ihitszCookie))
                assertFalse(bundleStr.contains(fuwuCookie))
                assertFalse(bundleStr.contains(fuwuSignKey))
                assertFalse(bundleStr.contains(rotatedCookie))

                // G. 会话过期检测（302 -> CAS, 401/403, JSON 未登录）
                expireXuegongMode.set(1) // 302 -> ids.hit.edu.cn (Redirect.NEVER)
                ctrl.refreshService(AffairsServiceKind.XUEGONG)
                assertTrue(ctrl.currentState().xuegongAuth.sessionExpired)

                expireXuegongMode.set(2) // 401
                ctrl.refreshService(AffairsServiceKind.XUEGONG)
                assertTrue(ctrl.currentState().xuegongAuth.sessionExpired)

                expireXuegongMode.set(3) // JSON 未登录
                ctrl.refreshService(AffairsServiceKind.XUEGONG)
                assertTrue(ctrl.currentState().xuegongAuth.sessionExpired)

                expireIhitsz.set(true)
                ctrl.refreshService(AffairsServiceKind.IHITSZ)
                assertTrue(ctrl.currentState().ihitszAuth.sessionExpired)

                expireFuwu.set(true)
                ctrl.refreshService(AffairsServiceKind.FUWU_HIT)
                assertTrue(ctrl.currentState().fuwuHitAuth.sessionExpired)

                // 日志严格脱敏检查
                assertTrue(
                    seenLogs.none { line ->
                        xuegongCookie in line ||
                            ihitszCookie in line ||
                            fuwuCookie in line ||
                            fuwuSignKey in line ||
                            rotatedCookie in line
                    },
                )

                // H. 退出与磁盘零化清除
                ctrl.logoutService(AffairsServiceKind.XUEGONG)
                ctrl.logoutService(AffairsServiceKind.IHITSZ)
                ctrl.logoutService(AffairsServiceKind.FUWU_HIT)
                assertTrue(ctrl.agendaItems().isEmpty())
                assertTrue(store.load().isEmpty())
                assertFalse(store.sessionFilePath().exists())
            } finally {
                ctrl.close()
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun packagedPluginJarLoadsRegistersAgendaAndUninstallsCleanlyThroughHost() {
        val jarPath = System.getProperty("affairsPluginJar")
        assertNotNull(jarPath)
        val jarFile = File(jarPath)
        assertTrue(jarFile.isFile)
        val pluginsDir = temp.newFolder("plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            val plugin = host.installFromJar(jarFile)
            assertEquals(AffairsDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals("affairs-v2", host.service(AffairsDesktopPlugin.CAPABILITY_SERVICE_KEY))

            val navEntry = host.navEntries().firstOrNull { it.id == AffairsDesktopPlugin.NAV_ID }
            assertNotNull(navEntry)
            assertEquals(290, navEntry?.order)

            val panelEntry = host.panelEntries().firstOrNull { it.entry.id == AffairsDesktopPlugin.PANEL_ID }
            assertNotNull(panelEntry)
            assertEquals(290, panelEntry?.entry?.order)

            // 验证已注册 agenda provider（未登录时返回空列表但不报错）
            assertTrue(host.agendaItems().none { it.providerId == AffairsDesktopPlugin.AGENDA_PROVIDER_ID })

            assertTrue(host.uninstall(plugin.id))
            assertFalse(host.isInstalled(plugin.id))
            assertNull(host.service(AffairsDesktopPlugin.CAPABILITY_SERVICE_KEY))
        }
    }
}
