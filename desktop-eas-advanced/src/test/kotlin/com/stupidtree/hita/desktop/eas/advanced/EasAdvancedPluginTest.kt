package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportRequest
import com.stupidtree.hita.desktop.api.DesktopTimetableImportResult
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasException
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.JarPluginLoader
import com.stupidtree.hita.resolver.ManifestCodec
import com.stupidtree.hita.resolver.PluginType
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.jar.JarFile

class EasAdvancedPluginTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun webAndMobileExamsSyncToAgendaWithSeatNumbers() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(EasAdvancedClient.PATH_USER_INFO) { ex ->
            replyJson(ex, """{"xm":"示例同学","xh":"2026000001","yxmc":"计算机学院","nj":"2026","pylx":"1"}""")
        }
        server.createContext(EasAdvancedClient.PATH_WEB_TERM_LIST) { ex ->
            replyJson(ex, """[{"XN":"2025-2026","XQ":"2","XNXQMC":"2025-2026春季学期","SFDQXQ":"1","KSRQ":"2026-02-23"}]""")
        }
        server.createContext(EasAdvancedClient.PATH_WEB_EXAMS) { ex ->
            replyJson(
                ex,
                """
                {
                  "total": 2,
                  "list": [
                    {
                      "XN":"2025-2026","XQ":"2","KCDM":"COMP2001","KCMC":"操作系统",
                      "DJZ":18,"XQJ":1,"XQJMC":"星期一","KSRQ":"2026-06-22",
                      "KSSJDMC":"期末考试","KSJTSJ":"09:00-11:00","JXLMC":"T2教学楼","CDMC":"T2301","ZWH":"18"
                    },
                    {
                      "XN":"2025-2026","XQ":"2","KCDM":"MATH1001","KCMC":"高等数学（上）",
                      "DJZ":18,"XQJ":3,"XQJMC":"星期三","KSRQ":"2026-06-24",
                      "KSSJDMC":"期末考试","KSJTSJ":"14:30-16:30","JXLMC":"T3教学楼","CDMC":"T3204","ZWH":"09"
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        server.createContext(EasAdvancedClient.PATH_MOBILE_TERM_LIST) { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("bearer ")) {
                replyJson(ex, """{"code":401,"msg":"unauthorized"}""", status = 401)
                return@createContext
            }
            replyJson(ex, """{"code":200,"content":[{"XN":"2025-2026","XQ":"2","XNXQMC":"2025-2026春季学期","SFDQXQ":"1"}]}""")
        }
        server.createContext(EasAdvancedClient.PATH_MOBILE_EXAMS) { ex ->
            replyJson(
                ex,
                """
                {
                  "code": 200,
                  "content": {
                    "list": [
                      {
                        "KCMC":"移动端补考科目","KSRQ":"2026-06-30","KSJTSJ":"10:00-12:00",
                        "KSSJDMC":"期末考试","JXLMC":"T4教学楼","JXCDMC":"T4102","ZWH":"22"
                      }
                    ]
                  }
                }
                """.trimIndent(),
            )
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val storage = EasAdvancedStorage(temp.newFolder("exams-store"), extraAllowedHosts = setOf("127.0.0.1"))
            val agendaUpdates = AtomicInteger(0)
            // 2026-06-23 12:00 Asia/Shanghai: 第 1 场已结束(DONE)，第 2 场未开始(PENDING)
            val fixedNow = LocalDate.of(2026, 6, 23).atTime(12, 0).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
            val sharedStore = InMemorySharedSessionStore()
            val controller = EasAdvancedController(
                client = EasAdvancedClient(extraAllowedHosts = setOf("127.0.0.1"), clockMillis = { fixedNow }),
                storage = storage,
                logger = NoopLogger,
                sharedSessions = sharedStore,
                onAgendaChanged = { agendaUpdates.incrementAndGet() },
                executor = DirectExecutorService(),
                clockMillis = { fixedNow },
            )

            val webStorage = EasAdvancedStorage(temp.newFolder("exams-web-store"), extraAllowedHosts = setOf("127.0.0.1"))
            webStorage.saveWebSession(
                EasWebSession(
                    baseUrl = baseUrl,
                    cookies = mapOf("JSESSIONID" to "test-web-sid-001", "route" to "r1"),
                    verifiedAtMillis = fixedNow,
                ),
            )
            webStorage.saveCache(
                CachedAdvancedArchive(
                    terms = listOf(EasTerm("2025-2026", "2", "春季", "2025-2026春季学期", isCurrent = true, startDate = "2026-02-23")),
                    selectedTermKey = "2025-2026-2",
                ),
            )
            val ctrlWithWeb = EasAdvancedController(
                client = EasAdvancedClient(extraAllowedHosts = setOf("127.0.0.1"), clockMillis = { fixedNow }),
                storage = webStorage,
                logger = NoopLogger,
                onAgendaChanged = { agendaUpdates.incrementAndGet() },
                executor = DirectExecutorService(),
                clockMillis = { fixedNow },
            )
            ctrlWithWeb.refreshExams()
            assertEquals(2, ctrlWithWeb.currentState().exams.size)
            assertEquals("18", ctrlWithWeb.currentState().exams[0].seatNumber)
            assertEquals("09", ctrlWithWeb.currentState().exams[1].seatNumber)
            assertEquals(18, ctrlWithWeb.currentState().exams[0].weekNumber)

            // 验证 Web 考试日程状态判定 (DONE vs PENDING)
            val webAgenda = ctrlWithWeb.examAgendaItems(nowMillis = fixedNow)
            assertEquals(2, webAgenda.size)
            assertEquals(DesktopAgendaStatus.DONE, webAgenda[0].status)
            assertTrue(webAgenda[0].subtitle.orEmpty().contains("座位 18"))
            assertEquals(DesktopAgendaStatus.PENDING, webAgenda[1].status)
            assertTrue(webAgenda[1].subtitle.orEmpty().contains("座位 09"))

            // 验证从 DesktopSharedSessionStore 复用移动端 mjw token 拉取考试并推送到日程
            sharedStore.publish(
                DesktopSharedSession(
                    scope = DesktopSharedSessionScopes.HITSZ_EAS,
                    baseUrl = baseUrl,
                    cookies = mapOf("JSESSIONID" to "test-mjw-sid"),
                    sourcePluginId = "com.stupidtree.hita.desktop.score",
                    accessToken = "test-mobile-token-999",
                ),
            )
            assertTrue(controller.currentState().mobileLoggedIn)
            controller.refreshExams()
            assertEquals(1, controller.currentState().exams.size)
            assertEquals("22", controller.currentState().exams.first().seatNumber)
            assertTrue(agendaUpdates.get() >= 1)

            val mobileAgenda = controller.examAgendaItems(nowMillis = fixedNow)
            assertEquals(1, mobileAgenda.size)
            assertTrue(mobileAgenda.first().title.contains("移动端补考科目"))
            assertTrue(mobileAgenda.first().subtitle.orEmpty().contains("座位 22"))
            assertEquals(DesktopAgendaStatus.PENDING, mobileAgenda.first().status)

            ctrlWithWeb.close()
            controller.close()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun creditProgressCurriculumCalendarAndSchoolSearchParseCorrectly() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(EasAdvancedClient.PATH_USER_INFO) { ex ->
            replyJson(ex, """{"xm":"示例同学","xh":"2026000001","yxmc":"计算机学院","nj":"2026","pylx":"1"}""")
        }
        server.createContext(EasAdvancedClient.PATH_CREDIT_GET_XS) { ex ->
            replyJson(ex, """{"code":200,"content":{"xjid":"XJ202601","nj":"2026","yxmc":"计算机学院","zymc":"计算机科学与技术"}}""")
        }
        server.createContext(EasAdvancedClient.PATH_CREDIT_QUERY_FAH_MAIN) { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext(EasAdvancedClient.PATH_CREDIT_QUERY_FAH_FALLBACK) { ex ->
            replyJson(ex, """{"BGID":"0","FAH":"FAH2026CS01","PYFADM":"FAH2026CS01"}""")
        }
        server.createContext("/cjgl/cjzhtjcx/cjcx/queryBxkqk") { ex ->
            replyJson(ex, """{"code":200,"content":{"yqmsxf":{"YQXF":160.0,"YQMS":58,"XFJ":92.11,"PM":12,"ZYRS":160},"ywcxf":96.5,"wwcxf":63.5,"ywcms":34,"wwcms":24}}""")
        }
        server.createContext("/cjgl/cjzhtjcx/cjcx/queryXflbyq1") { ex ->
            replyJson(ex, """{"code":200,"content":{"xflbyq":{"list":[{"kclbdm":"GGJC","kclbmc":"公共基础课","kcxzmc":"必修","yqwcxf":48.0,"ywcxf":48.0,"wwcxf":0.0,"ywcxs":768}]}}}""")
        }
        server.createContext("/cjgl/cjzhtjcx/cjcx/queryMkyq") { ex ->
            replyJson(ex, """{"code":200,"content":{"mkyq":{"list":[{"kzid":"MK-CS-SYS","kzmc":"计算机系统模块","kclbdm":"ZYHX","yqxdxf":16.0,"wc_xf":12.0,"sftg":"0"}]}}}""")
        }
        server.createContext("/cjgl/cjzhtjcx/cjcx/queryFaKzkc") { ex ->
            replyJson(ex, """{"code":200,"content":{"fakzkc":{"list":[{"kcdm":"COMP2026","kcmc":"操作系统","kclbmc":"专业核心课","kcxzmc":"必修","xf":4.0,"zxs":64,"sfxd":"1","zzcj":"93","sfjg":"1","xdxnxq":"2025-2026-2"}]}}}""")
        }
        server.createContext("/faxq/query") { ex ->
            replyJson(ex, """{"content":{"pages":1,"list":[{"fah":"FAH2026CS01","bgid":"BG2026CS01","njdm":"2026","zyname":"计算机科学与技术","bbh":"2026版"}]}}""")
        }
        server.createContext("/Njpyfakc/queryList") { ex ->
            replyJson(ex, """{"total":1,"list":[{"kcid":"KC20260001","kcdm":"COMP1001","kcmc":"数据结构与算法","xf":4.0,"zxs":64,"kcxzmc":"专业必修","jyxnxq":"2026-2027-1"}]}""")
        }
        server.createContext("/Zdxpyfakz/queryKzTree") { ex ->
            replyJson(ex, """{"code":200,"content":[{"kzid":"KZ-G1","fkzid":"0","kzmc":"学位公共课","kzlxmc":"必修","yqxdxf":6.0,"yqxdms":2,"yqxdxs":96}]}""")
        }
        server.createContext("/Zdxpyfakz/queryFaKzkc") { ex ->
            replyJson(ex, """{"code":200,"content":{"list":[{"kcdm":"GRAD1001","kcmc":"矩阵分析","xf":3.0,"zxs":48,"kzid":"KZ-G1","kzmc":"学位公共课"}]}}""")
        }
        server.createContext(EasAdvancedClient.PATH_CALENDAR_MONTHS) { ex ->
            replyJson(ex, """{"code":200,"content":[{"yf":"2026-02","yfmc":"2026年2月","ksrq":"2026-02-23","jsrq":"2026-02-28","zcList":[{"zc":"1","rqList":[{"rq":"2026-02-23","xq":"1","sfjjr":"0","bz":"开学第一天"}]}]}]}""")
        }
        server.createContext(EasAdvancedClient.PATH_COURSE_CATALOG_SEARCH) { ex ->
            replyJson(ex, """{"code":200,"content":{"list":[{"kcid":"KC1","kcdm":"COMP1001","kcmc":"数据结构","kkyxmc":"计算机学院","xf":4.0}]}}""")
        }
        server.createContext(EasAdvancedClient.PATH_SCHOOL_TASK_SEARCH) { ex ->
            replyJson(ex, """{"code":200,"content":{"list":[{"id":"T1","rwh":"2025-2026-2-COMP1001-01","kcdm":"COMP1001","kcmc":"数据结构","dgjsmc":"张老师","sksj":"周一 1-2节","skdd":"T2301","xf":4.0,"zrl":120,"yxzrs":115}]}}""")
        }
        server.createContext(EasAdvancedClient.PATH_LOTTERY_RESULTS) { ex ->
            replyJson(ex, """{"code":200,"content":{"xkxxList":[{"kcdm":"PE2001","kcmc":"羽毛球","skjs":"刘教练","cqzt":"中签","cqyxj":"1","zrl":40,"yxzrs":38,"sksj":"周三 7-8节","skdd":"体育馆"}]}}""")
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = EasAdvancedClient(extraAllowedHosts = setOf("127.0.0.1"))
            val session = EasWebSession(baseUrl = baseUrl, cookies = mapOf("JSESSIONID" to "test-sid-credit"))
            val verified = client.verifyWebSession(session).session

            val cp = client.fetchCreditProgress(verified, "2025-2026-2")
            assertEquals("FAH2026CS01", cp.value.summary.planCode)
            assertEquals(160.0, cp.value.summary.requiredCredits, 1e-6)
            assertEquals(96.5, cp.value.summary.completedCredits, 1e-6)
            assertEquals(92.11, cp.value.summary.officialGpa!!, 1e-6)
            assertEquals(1, cp.value.categories.size)
            assertEquals(1, cp.value.modules.size)

            val modCourses = client.fetchCreditModuleCourses(cp.session, "MK-CS-SYS", "计算机系统模块", "FAH2026CS01")
            assertEquals(1, modCourses.value.size)
            assertTrue(modCourses.value.first().taken)
            assertEquals("93", modCourses.value.first().score)

            val plans = client.fetchCurriculumPlans(cp.session, isPostgraduate = false)
            assertEquals(1, plans.value.size)
            val ugCourses = client.fetchUndergradPlanCourses(plans.session, "FAH2026CS01", "BG2026CS01")
            assertEquals("数据结构与算法", ugCourses.value.single().courseName)

            val pgGroups = client.fetchPostgradGroupTree(plans.session, "FAH2026G01", "BG1")
            assertEquals("学位公共课", pgGroups.value.single().groupName)
            val pgCourses = client.fetchPostgradGroupCourses(plans.session, "FAH2026G01", "BG1", "KZ-G1")
            assertEquals("矩阵分析", pgCourses.value.single().courseName)

            val cal = client.fetchAcademicCalendar(plans.session, "2025-2026", "2")
            assertEquals("2026年2月", cal.value.single().monthName)
            assertEquals("开学第一天", cal.value.single().weeks.single().days.single().note)

            val cat = client.searchCourseCatalog(plans.session, "数据结构")
            assertEquals("COMP1001", cat.value.single().courseCode)

            val tasks = client.searchSchoolTasks(plans.session, EasTerm("2025-2026", "2", "春季", "春季"), keyword = "数据结构")
            assertEquals("张老师", tasks.value.single().teacher)

            val lottery = client.fetchLotteryResults(plans.session, EasTerm("2025-2026", "2", "春季", "春季"))
            assertEquals("中签", lottery.value.single().status)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun limsStripsColumn14PrivacyIdsExcludesPaikaoAndTheoryAndMergesTimetable() {
        val secretStudentIds = "SECRET_2026999888,SECRET_2026999777"
        var capturedAjaxQuery = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(EasAdvancedClient.PATH_LIMS_INFO) { ex ->
            val html = """
                <html><body>
                  <select id="termId">
                    <option value="term-old">2025秋</option>
                    <option value="term-2026s" selected>2026春</option>
                  </select>
                  <select id="week">
                    <option value="4" selected>第4周</option>
                  </select>
                </body></html>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.createContext(EasAdvancedClient.PATH_LIMS_AJAX) { ex ->
            capturedAjaxQuery = ex.requestURI.rawQuery.orEmpty()
            val payload = """
                [
                  [
                    "2025-2026-2-EE1001-01",
                    "数字逻辑设计实验",
                    "电子与信息工程学院",
                    "-",
                    3,
                    5,
                    6,
                    "3,5-6",
                    9,
                    "王示例",
                    "-",
                    "L301",
                    "2026级示例1班",
                    32,
                    "$secretStudentIds"
                  ],
                  [
                    "2025-2026-2-MATH1001-paikao",
                    "高等数学期末排考",
                    "理学院",
                    "-",
                    1,
                    1,
                    2,
                    "18",
                    18,
                    "李示例",
                    "-",
                    "T2301",
                    "2026级示例1班",
                    60,
                    "$secretStudentIds"
                  ],
                  [
                    "2025-2026-2-COMP1001-01",
                    "[理]数据结构与算法",
                    "计算机科学与技术学院",
                    "-",
                    2,
                    3,
                    4,
                    "1-16",
                    16,
                    "李示例",
                    "-",
                    "G102",
                    "2026级示例1班",
                    55,
                    "$secretStudentIds"
                  ]
                ]
            """.trimIndent()
            replyJson(ex, payload)
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val logs = CopyOnWriteArrayList<String>()
            val logger = object : DesktopLogger {
                override fun info(message: String) { logs += message }
                override fun warn(message: String, error: Throwable?) { logs += message }
                override fun error(message: String, error: Throwable?) { logs += message }
            }
            val filesDir = temp.newFolder("lims-files")
            val storage = EasAdvancedStorage(filesDir, extraAllowedHosts = setOf("127.0.0.1"))
            val secretCookie = "test-lims-secret-cookie-abc"
            val initialLims = LimsSession(baseUrl = baseUrl, cookies = mapOf("JSESSIONID" to secretCookie))
            storage.saveLimsSession(initialLims)

            val importRequests = mutableListOf<DesktopTimetableImportRequest>()
            val fakeImporter = object : DesktopTimetableImporter {
                override fun importTimetable(request: DesktopTimetableImportRequest): DesktopTimetableImportResult {
                    importRequests += request
                    return DesktopTimetableImportResult(
                        timetableId = request.snapshot.timetables.first().id,
                        timetableName = request.snapshot.timetables.first().name.orEmpty(),
                        addedEvents = request.events.size,
                        updatedEvents = 0,
                        skippedDuplicates = 0,
                    )
                }
            }

            val controller = EasAdvancedController(
                client = EasAdvancedClient(extraAllowedHosts = setOf("127.0.0.1")),
                storage = storage,
                logger = logger,
                importerProvider = { fakeImporter },
                executor = DirectExecutorService(),
            )
            controller.refreshLimsSchedule()

            assertTrue("Query must preserve empty week= param: $capturedAjaxQuery", capturedAjaxQuery.contains("termId=term-2026s") && capturedAjaxQuery.contains("week="))
            val st = controller.currentState()
            assertEquals(1, st.limsSessions.size)
            assertEquals(1, st.limsExcludedExamCount)
            assertEquals(1, st.limsExcludedTheoryCount)
            val lab = st.limsSessions.single()
            assertEquals("数字逻辑设计实验", lab.courseName)
            assertEquals(listOf(3, 5, 6), lab.weeks)
            assertEquals("L301", lab.room)

            // 导入桌面课表 (UPSERT + REPLACE_TIMETABLE)
            val resUpsert = controller.importLimsToDesktopTimetable(
                mode = DesktopTimetableImportMode.UPSERT,
                termStartDateText = "2026-02-23",
            )
            assertNotNull(resUpsert)
            assertEquals(3, resUpsert!!.addedEvents)
            val resReplace = controller.importLimsToDesktopTimetable(
                mode = DesktopTimetableImportMode.REPLACE_TIMETABLE,
                termStartDateText = "2026-02-23",
            )
            assertNotNull(resReplace)
            assertEquals(DesktopTimetableImportMode.REPLACE_TIMETABLE, importRequests[1].mode)

            // 隐私红线核验：第 [14] 列学号与原始 Cookie 绝不可出现在磁盘缓存、日志、状态或导入事件中
            val cacheText = File(filesDir, EasAdvancedStorage.CACHE_FILE).readText(Charsets.UTF_8)
            assertFalse(cacheText.contains("SECRET_2026999"))
            assertTrue(logs.none { it.contains("SECRET_2026999") || it.contains(secretCookie) })
            assertFalse(initialLims.toString().contains(secretCookie))
            assertFalse(importRequests.toString().contains("SECRET_2026999"))

            controller.close()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun writeConsentGateBlocksWritesUntilAcceptedAndBrowserFallbackWorks() {
        val writeHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(EasAdvancedClient.PATH_FAVORITE_PIN) { ex ->
            writeHits.incrementAndGet()
            replyJson(ex, """{"code":200,"content":null,"msg":null}""")
        }
        server.createContext(EasAdvancedClient.PATH_FAVORITE_UNPIN) { ex ->
            writeHits.incrementAndGet()
            replyJson(ex, """{"code":200,"content":null,"msg":null}""")
        }
        server.createContext(EasAdvancedClient.PATH_FAVORITES_LIST) { ex ->
            replyJson(ex, """[{"qxdm":"1803","qxmc":"校历查询","url":"/Xiaoli/query"}]""")
        }
        server.createContext(EasAdvancedClient.PATH_SCHEDULE_ADD) { ex ->
            writeHits.incrementAndGet()
            replyJson(ex, """{"GJHCZZTM":"0","jg":"1"}""")
        }
        server.createContext(EasAdvancedClient.PATH_SCHEDULE_DELETE) { ex ->
            writeHits.incrementAndGet()
            replyJson(ex, """{"GJHCZZTM":"0","jg":"1"}""")
        }
        server.createContext(EasAdvancedClient.PATH_SCHEDULE_LIST) { ex ->
            replyJson(ex, """[{"ID":"rc-1","BT":"测试日程","NR":"内容","SJ":"2026-12-06 14:00","LB":"04"}]""")
        }
        server.createContext("/app/Xsxk/addGouwuche") { ex ->
            writeHits.incrementAndGet()
            replyJson(ex, """{"code":200,"content":{"jg":"1","message":"选课成功"}}""")
        }
        server.createContext(EasAdvancedClient.PATH_MOBILE_TERM_LIST) { ex ->
            replyJson(ex, """{"code":200,"content":[{"XN":"2025-2026","XQ":"2","XNXQMC":"春季","SFDQXQ":"1"}]}""")
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val storage = EasAdvancedStorage(temp.newFolder("consent-store"), extraAllowedHosts = setOf("127.0.0.1"))
            storage.saveWebSession(EasWebSession(baseUrl = baseUrl, cookies = mapOf("JSESSIONID" to "test-web-consent")))
            storage.saveMobileSession(EasMobileSession(baseUrl = baseUrl, accessToken = "test-mobile-consent"))
            storage.saveCache(
                CachedAdvancedArchive(
                    terms = listOf(EasTerm("2025-2026", "2", "春季", "春季", isCurrent = true)),
                    selectedTermKey = "2025-2026-2",
                ),
            )

            val consent = InMemoryWriteConsentService()
            val openedUrls = mutableListOf<String>()
            val controller = EasAdvancedController(
                client = EasAdvancedClient(extraAllowedHosts = setOf("127.0.0.1")),
                storage = storage,
                logger = NoopLogger,
                sharedSessions = InMemorySharedSessionStore().apply {
                    publish(
                        DesktopSharedSession(
                            scope = DesktopSharedSessionScopes.HITSZ_EAS,
                            baseUrl = baseUrl,
                            cookies = emptyMap(),
                            sourcePluginId = "other",
                            accessToken = "test-mobile-consent",
                        ),
                    )
                },
                writeConsent = consent,
                browserOpener = { url -> openedUrls += url; Result.success(Unit) },
                executor = DirectExecutorService(),
            )

            // 1. 未同意风险协议前，一切写操作均被严厉拦截，绝不触达服务端
            assertFalse(controller.currentState().writeConsentAccepted)
            val dummyCourse = MobileSelectableCourse(id = "course-task-1", courseCode = "COMP1", courseName = "测试课")
            controller.pinFavorite("1803")
            controller.unpinFavorite("1803")
            controller.addPersonalSchedule("测试", "内容", "2026-12-06 14:00:00")
            controller.deletePersonalSchedule("rc-1")
            controller.addMobileToSelectionCart(dummyCourse)
            assertEquals(0, writeHits.get())
            assertTrue(controller.currentState().errorMessage.orEmpty().contains("风险协议"))

            // 2. 始终可打开原教务网页
            controller.openOriginalEasWebPage()
            assertEquals(listOf(HitszEasPolicy.CAS_DIRECT_LOGIN_URL), openedUrls)

            // 3. 同意协议后，允许逐次发起写入，完成后写入计数增长
            controller.acceptWriteConsent()
            assertTrue(controller.currentState().writeConsentAccepted)
            controller.pinFavorite("1803")
            controller.unpinFavorite("1803")
            controller.addPersonalSchedule("测试", "内容", "2026-12-06 14:00:00")
            controller.deletePersonalSchedule("rc-1")
            controller.addMobileToSelectionCart(dummyCourse)
            assertEquals(5, writeHits.get())

            // 4. 撤回协议后再次拦截
            controller.revokeWriteConsent()
            assertFalse(controller.currentState().writeConsentAccepted)
            controller.pinFavorite("1803")
            assertEquals(5, writeHits.get())

            controller.close()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cookieSanitizerRejectsInjectionAndSessionsRedactSecrets() {
        try {
            HitszCookieSanitizer.parseAndValidate("JSESSIONID=abc\r\nX-Injected: 1", requireSessionKeys = true)
            fail("Expected CRLF rejection")
        } catch (_: HitszEasException.InvalidCookie) {
            // expected
        }
        val webSession = EasWebSession(
            baseUrl = HitszEasPolicy.DIRECT_BASE_URL,
            cookies = mapOf("JSESSIONID" to "secret-web-token-123"),
        )
        val mobileSession = EasMobileSession(
            accessToken = "secret-bearer-token-456",
            cookies = mapOf("route" to "secret-route-789"),
        )
        val limsSession = LimsSession(
            cookies = mapOf("JSESSIONID" to "secret-lims-token-000"),
        )
        assertFalse(webSession.toString().contains("secret-web-token-123"))
        assertFalse(mobileSession.toString().contains("secret-bearer-token-456"))
        assertFalse(mobileSession.toString().contains("secret-route-789"))
        assertFalse(limsSession.toString().contains("secret-lims-token-000"))
    }

    @Test
    fun builtPluginJarLoadsViaDesktopHostRendersLightAndDarkAndRollsBackOnUninstall() {
        val jar = builtPluginJar()

        // 1. 校验 JAR 内绝不打包宿主契约、Compose、Gson 或 Kotlin stdlib
        JarFile(jar).use { jarFile ->
            val forbidden = jarFile.entries().asSequence()
                .map { it.name }
                .filter { name ->
                    name.endsWith(".class") && (
                        name.startsWith("com/stupidtree/hita/desktop/api/") ||
                            name.startsWith("com/stupidtree/hita/desktop/uikit/") ||
                            name.startsWith("com/stupidtree/hita/desktop/kit/") ||
                            name.startsWith("com/stupidtree/hita/api/") ||
                            name.startsWith("androidx/compose/") ||
                            name.startsWith("org/jetbrains/compose/") ||
                            name.startsWith("com/google/gson/") ||
                            name.startsWith("kotlin/")
                        )
                }
                .toList()
            assertTrue("plugin JAR must not bundle host/runtime classes: $forbidden", forbidden.isEmpty())
        }

        // 2. 真实宿主加载 + 注入全局服务 + 验证注册与离屏渲染 + 卸载回滚
        val pluginsDir = temp.newFolder("host-plugins")
        val host = DesktopPluginHost(pluginsDir, NoopLogger)
        host.provideGlobal(DesktopWriteConsentService.KEY, InMemoryWriteConsentService())
        host.provideGlobal(DesktopSharedSessionStore.KEY, InMemorySharedSessionStore())
        host.provideGlobal(
            DesktopTimetableImporter.KEY,
            object : DesktopTimetableImporter {
                override fun importTimetable(request: DesktopTimetableImportRequest): DesktopTimetableImportResult =
                    DesktopTimetableImportResult("id", request.snapshot.timetables.first().name.orEmpty(), 0, 0, 0)
            },
        )
        host.provideGlobal(
            DesktopWebLoginService.KEY,
            object : DesktopWebLoginService {
                override val available: Boolean = true
                override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult = DesktopWebLoginResult.Cancelled
            },
        )

        try {
            val sha = JarPluginLoader.sha256(jar)
            val loaded = host.installFromJar(jar, sha)
            assertEquals(EasAdvancedDesktopPlugin.PLUGIN_ID, loaded.id)
            assertEquals(3, loaded.requiresApi)
            assertEquals("hita-eas-advanced-v2", host.service(EasAdvancedDesktopPlugin.CAPABILITY_SERVICE_KEY))
            val nav = host.navEntries().single { it.id == EasAdvancedDesktopPlugin.NAV_ID }
            assertEquals(EasAdvancedDesktopPlugin.PLUGIN_ORDER, nav.order)

            val panel = host.panelEntries().single { it.entry.id == EasAdvancedDesktopPlugin.PANEL_ID }
            assertEquals("教务进阶与实验课表", panel.entry.title)
            assertEquals(EasAdvancedDesktopPlugin.PLUGIN_ORDER, panel.entry.order)

            // 验证考试日程提供者已注册
            assertTrue(host.records().any { it.id == EasAdvancedDesktopPlugin.PLUGIN_ID })
            assertTrue(host.agendaItems().isEmpty())

            // 3. 浅色与深色离屏渲染
            for (colors in listOf(lightColors(), darkColors())) {
                val scene = ImageComposeScene(width = 1080, height = 800) {
                    MaterialTheme(colors = colors) {
                        panel.entry.content()
                    }
                }
                try {
                    assertNotNull(scene.render())
                } finally {
                    scene.close()
                }
            }

            // 4. 卸载后所有注册项必须干净回滚
            assertTrue(host.uninstall(EasAdvancedDesktopPlugin.PLUGIN_ID))
            assertFalse(host.isInstalled(EasAdvancedDesktopPlugin.PLUGIN_ID))
            assertNull(host.service(EasAdvancedDesktopPlugin.CAPABILITY_SERVICE_KEY))
            assertTrue(host.navEntries().isEmpty())
            assertTrue(host.panelEntries().isEmpty())
            assertTrue(host.records().isEmpty())
        } finally {
            host.close()
        }
    }

    @Test
    fun registryManifestSampleDecodesCleanlyWithPluginResolver() {
        val sampleFile = File("registry-manifest.sample.json").takeIf { it.isFile }
            ?: File("desktop-eas-advanced/registry-manifest.sample.json")
        assertTrue("registry-manifest.sample.json should exist", sampleFile.isFile)
        val result = ManifestCodec().decode(sampleFile.readText(Charsets.UTF_8), ManifestCodec.Channel.JAR)
        assertTrue("manifest decode failed: $result", result is ManifestCodec.Result.Success)
        val decoded = (result as ManifestCodec.Result.Success).decoded
        assertEquals(EasAdvancedDesktopPlugin.PLUGIN_ID, decoded.manifest.id.value)
        assertEquals(PluginType.JAR, decoded.manifest.type)
        assertEquals(3, decoded.manifest.requiresApi)
        assertEquals(
            "com.stupidtree.hita.desktop.eas.advanced.EasAdvancedDesktopPlugin",
            decoded.manifest.entryClass,
        )
    }

    @Test
    fun webPolicyRespectsExplicitDirectModeForSessionCookie() {
        assertEquals(
            HitszEasPolicy.DIRECT_BASE_URL,
            HitszEasPolicy.resolveBaseUrl(mapOf("SESSION" to "mock-01"), HitszEasEndpointMode.DIRECT),
        )
        assertEquals(
            HitszEasPolicy.PROXY_BASE_URL,
            HitszEasPolicy.resolveBaseUrl(mapOf("SESSION" to "mock-01"), HitszEasEndpointMode.PROXY),
        )
        assertEquals(
            HitszEasPolicy.PROXY_BASE_URL,
            HitszEasPolicy.resolveBaseUrl(mapOf("SESSION" to "mock-01"), preferredMode = null),
        )
    }

    private fun builtPluginJar(): File {
        val path = System.getProperty("easAdvancedPluginJar")
            ?: error("easAdvancedPluginJar system property is not set")
        return File(path).also { assertTrue("plugin JAR not found: $path", it.isFile) }
    }

    private fun replyJson(ex: HttpExchange, json: String, status: Int = 200) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json; charset=UTF-8")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private class DirectExecutorService : AbstractExecutorService() {
        @Volatile
        private var shutdown = false
        override fun shutdown() { shutdown = true }
        override fun shutdownNow(): MutableList<Runnable> { shutdown = true; return mutableListOf() }
        override fun isShutdown(): Boolean = shutdown
        override fun isTerminated(): Boolean = shutdown
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) { if (!shutdown) command.run() }
    }

    private class InMemorySharedSessionStore : DesktopSharedSessionStore {
        private val map = LinkedHashMap<String, DesktopSharedSession>()
        private val listeners = mutableMapOf<String, CopyOnWriteArrayList<(DesktopSharedSession?) -> Unit>>()

        override fun get(scope: String): DesktopSharedSession? = map[scope]

        override fun publish(session: DesktopSharedSession) {
            map[session.scope] = session
            listeners[session.scope]?.forEach { it(session) }
        }

        override fun clear(scope: String) {
            map.remove(scope)
            listeners[scope]?.forEach { it(null) }
        }

        override fun addListener(scope: String, listener: (DesktopSharedSession?) -> Unit): () -> Unit {
            val list = listeners.getOrPut(scope) { CopyOnWriteArrayList() }
            list += listener
            return { list -= listener }
        }
    }

    private class InMemoryWriteConsentService : DesktopWriteConsentService {
        private var accepted = false
        private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()
        override val currentVersion: Int = DesktopWriteConsentService.DEFAULT_CONSENT_VERSION
        override fun isAccepted(): Boolean = accepted
        override fun consentSummary(): String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH
        override fun accept() {
            accepted = true
            listeners.forEach { it(true) }
        }
        override fun revoke() {
            accepted = false
            listeners.forEach { it(false) }
        }
        override fun addListener(listener: (Boolean) -> Unit): () -> Unit {
            listeners += listener
            return { listeners -= listener }
        }
    }

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
