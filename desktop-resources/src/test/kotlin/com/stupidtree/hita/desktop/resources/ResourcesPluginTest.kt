package com.stupidtree.hita.desktop.resources

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

class ResourcesPluginTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun searchesTeachersIgnoresBogusTotalCountAndParsesRainAndSoftwareFixtures() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/hompage/findTeachersByName.do") { ex ->
                val query = ex.requestURI.rawQuery.orEmpty()
                val body = if (query.contains("%E6%97%A0%E5%8C%B9%E9%85%8D")) {
                    // 实测上游空结果仍会返回 totalCount=13，必须以 rows 为准
                    """{"totalCount":13,"rows":[]}"""
                } else {
                    """{"rows":[{"id":"example-teacher-001","userName":"王示例","url":"wangshili","department":"计算机科学与技术学院（深圳）"}]}"""
                }
                val bytes = body.toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            server.createContext("/wangshili") { ex ->
                val html = """
                    <html><body>
                      <div class="user-position">计算机学院（深圳）</div>
                      <div class="user-post">教授</div>
                      <div class="user-describe">分布式系统研究方向示例</div>
                      <ul class="cont"><li>邮箱：wangshili@example.edu.cn</li></ul>
                    </body></html>
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/TeacherHome/teacherBody.do") { ex ->
                val html = """
                    <ul>
                      <li data-class="tab1">研究方向</li>
                      <li data-class="ptaben">Research</li>
                    </ul>
                    <div id="tab1"><table><tr><td>操作系统与可信计算</td></tr></table></div>
                    <div id="ptaben">English only</div>
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/mooc-api/v1/lms/get_classify_list/") { ex ->
                val json = """{"success":true,"data":{"classify_list":[{"id":6196,"name":"数学课"}]}}""".toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/mooc-api/v1/lms/get_product_list/") { ex ->
                val json = """{"success":true,"data":{"count":87,"product_list":[{"id":700001,"classroom_id":[4000001],"sign":"hitsz-EXAMPLE0000001","name":"高等数学（示例课程）","short_intro":"示例公开课程简介","sell_type_name":"自主学慕课","classify_name":["数学课"],"enroll_num_v4":120,"teacher":[{"name":"王示例"}]}]}}""".toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/mooc-api/v1/lms/product/get_course_detail/") { ex ->
                val json = """{"success":true,"data":{"basic_data":{"name":"高等数学（示例课程）","short_intro":"考试课","long_intro":"<p>函数与极限示例</p>","credit":5.0,"hours":80.0,"teacher_list":[{"name":"王示例"}]}}}""".toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/soft") { ex ->
                val html = """<a href="/soft/detail/1">示例操作系统专业版</a>""".toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/soft/detail/1") { ex ->
                val html = """<script>var v={"versionid":"1001","versionName":"示例版本 64-bit","md5":"00000000000000000000000000000001","sort":1};</script>""".toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.start()

            val base = "http://127.0.0.1:${server.address.port}"
            val client = ResourcesClient(
                teacherBaseUrl = base,
                rainBaseUrl = base,
                softwareBaseUrl = base,
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            val logger = object : DesktopLogger {
                override fun info(message: String) {}
                override fun warn(message: String, error: Throwable?) {}
                override fun error(message: String, error: Throwable?) {}
            }
            val directExec = object : AbstractExecutorService() {
                override fun shutdown() {}
                override fun shutdownNow(): List<Runnable> = emptyList()
                override fun isShutdown(): Boolean = false
                override fun isTerminated(): Boolean = false
                override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
                override fun execute(command: Runnable) = command.run()
            }
            val ctrl = ResourcesController(client = client, logger = logger, executor = directExec)
            try {
                ctrl.searchTeachers("无匹配")
                assertTrue(ctrl.currentState().teachers.isEmpty())

                ctrl.searchTeachers("王示例老师")
                val state = ctrl.currentState()
                assertEquals(1, state.teachers.size)
                assertEquals("example-teacher-001", state.teachers.single().id)
                assertEquals("教授", state.selectedTeacherDetail?.post)
                assertEquals(1, state.selectedTeacherDetail?.sections?.size)

                ctrl.selectTab(ResourcesTab.RAIN_CLASSROOM)
                assertEquals(87, ctrl.currentState().rainTotalCount)
                ctrl.selectRainCourse(ctrl.currentState().rainCourses.single())
                assertEquals(5.0, ctrl.currentState().selectedRainDetail?.credit)

                ctrl.selectTab(ResourcesTab.SOFTWARE)
                val sw = ctrl.currentState().softwareItems.single()
                ctrl.selectSoftware(sw)
                assertEquals(
                    "00000000000000000000000000000001",
                    ctrl.currentState().selectedSoftwareDetail?.versions?.single()?.md5,
                )
            } finally {
                ctrl.close()
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun packagedPluginJarLoadsAndUninstallsCleanlyThroughHost() {
        val jarPath = System.getProperty("resourcesPluginJar")
        assertNotNull(jarPath)
        val jarFile = File(jarPath)
        assertTrue(jarFile.isFile)
        val pluginsDir = temp.newFolder("plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            val plugin = host.installFromJar(jarFile)
            assertEquals(ResourcesDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals("resources-v2", host.service(ResourcesDesktopPlugin.CAPABILITY_SERVICE_KEY))
            assertTrue(host.panelEntries().any { it.entry.id == ResourcesDesktopPlugin.PANEL_ID })
            assertTrue(host.uninstall(plugin.id))
            assertFalse(host.isInstalled(plugin.id))
        }
    }

    @Test
    fun parsesModernV2TeacherHomepageWithNestedDivsReversedEmailAndMetadata() {
        val samplePng = ByteArrayOutputStream().apply {
            val img = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB)
            ImageIO.write(img, "png", this)
        }.toByteArray()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/hompage/findTeachersByName.do") { ex ->
                val body = """
                    {"totalCount":2,"rows":[
                      {"id":"teacher-v2-001","userName":"陈示例","url":"chenshili","department":"电子与信息工程学院"},
                      {"id":"teacher-v2-002","userName":"陈示例","url":"szchen","department":"计算机科学与技术学院（深圳）"}
                    ]}
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/chenshili") { ex ->
                val html = """
                    <html><body>
                      <div class="user-img">
                        <img src="images/defult-login-img.jpg" data-src="file/showHP.do?d=teacher-v2-001&amp;&amp;w=200" />
                      </div>
                      <em class="user-country">中国</em>
                      <em class="user-post">教授</em>
                      <div style="display: none;" id="teacher-honor">博士生导师</div>
                      <span class="user-position">电子与信息工程学院</span>
                      <span class="user-discipline">信息与通信工程</span>
                      <span class="user-label">人工智能,图像压缩,遥感解译</span>
                      <span class="user-url">https://homepage.hit.edu.cn/chenshili</span>
                      <ul class="cont">
                        <li class="addr"><em><span class="glyphicon"></span>电话</em><div><p>0415-86400000</p></div></li>
                        <li class="addr"><em><span class="glyphicon"></span>传真</em><div><p></p></div></li>
                        <li class="addr"><em><span class="glyphicon"></span>邮箱</em><div><p class="EmailText">nc.ude.elpmaxe@ilihsnehc</p></div></li>
                        <li class="addr"><em><span class="glyphicon"></span>地址</em><div><p>一校区主楼</p></div></li>
                      </ul>
                    </body></html>
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/file/showHP.do") { ex ->
                ex.sendResponseHeaders(200, samplePng.size.toLong())
                ex.responseBody.use { it.write(samplePng) }
            }
            server.createContext("/TeacherHome/isTeacherUser.do") { ex ->
                val bytes = """{"mDate":"2026-11-30"}""".toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            server.createContext("/TeacherHome/queryUpdNum.do") { ex ->
                val bytes = """{"code":200,"teacher":{"browse":31144}}""".toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            server.createContext("/TeacherHome/teacherBody.do") { ex ->
                val rawHtml = """
                    <html><body>
                      <div class="teacherTabs" id="teacherTabs">
                        <div id="tabzh1" data-show="1" data-languageflag="zh" class="teacher_Tab teacher_Tab_zh">
                          <div class="tab_txt">基本信息</div>
                        </div>
                        <div id="tabzh2" data-show="1" data-languageflag="zh" class="teacher_Tab teacher_Tab_zh">
                          <div class="tab_txt">科学研究</div>
                        </div>
                        <div id="tabhidden" data-show="0" data-languageflag="en" class="teacher_Tab">
                          <div class="tab_txt">Hidden Tab</div>
                        </div>
                        <div id="taben1" data-show="1" data-languageflag="en" class="teacher_Tab teacher_Tab_en">
                          <div class="tab_txt">Selected Publications</div>
                        </div>
                      </div>
                      <div class="tacherContentParts">
                        <div id="tabzh1part" class="part_box">
                          <ul class="tacherContent_parts">
                            <li class="con_parts">
                              <div class="part_t"><div class="part_t_l"><em>基本信息</em></div><div class="part_r">置顶</div></div>
                              <dl><ol>
                                <div class="card_view" data-domtype="input"><div class="model_title">名称</div><div class="ol_value"></div></div>
                                <div class="card_view" data-domtype="editor_controls"><div class="editor_content">
                                  <table><tr><td><p>示例教授长期从事<span>人工智能</span>研究。</p></td></tr></table>
                                </div></div>
                              </ol></dl>
                            </li>
                            <li class="con_parts">
                              <div class="part_t"><div class="part_t_l"><em>主要任职</em></div><div class="part_r">编辑</div></div>
                              <dl><ol>
                                <div class="card_view" data-domtype="editor_controls"><div class="editor_content">
                                  <p>某专委会委员；某期刊审稿专家。</p>
                                </div></div>
                              </ol></dl>
                            </li>
                          </ul>
                        </div>
                        <div id="tabzh2part" class="part_box">
                          <ul class="tacherContent_parts">
                            <li class="con_parts">
                              <div class="part_t"><div class="part_t_l"><em>研究项目</em></div></div>
                              <dl><ol>
                                <div class="card_view" data-domtype="input"><div class="model_title">项目名称</div><div class="ol_value">面向高光谱遥感的协同感知</div></div>
                                <div class="card_view" data-domtype="editor_controls"><div class="editor_content"><p>主持多项重点项目。</p></div></div>
                              </ol></dl>
                            </li>
                          </ul>
                        </div>
                        <div id="tabhiddenpart" class="part_box">
                          <ul class="tacherContent_parts">
                            <li class="con_parts"><div class="part_t"><div class="part_t_l"><em>Hidden</em></div></div><div class="editor_content">Should skip</div></li>
                          </ul>
                        </div>
                        <div id="taben1part" class="part_box">
                          <ul class="tacherContent_parts">
                            <li class="con_parts">
                              <div class="part_t"><div class="part_t_l"><em>Papers</em></div></div>
                              <div class="editor_content"><p>Sample IEEE TGRS Paper 2026.</p></div>
                            </li>
                          </ul>
                        </div>
                      </div>
                    </body></html>
                """.trimIndent()
                val jsonPayload = com.google.gson.Gson().toJson(rawHtml).toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, jsonPayload.size.toLong())
                ex.responseBody.use { it.write(jsonPayload) }
            }
            server.start()

            val base = "http://127.0.0.1:${server.address.port}"
            val client = ResourcesClient(
                teacherBaseUrl = base,
                rainBaseUrl = base,
                softwareBaseUrl = base,
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            val teachers = client.searchTeachers("陈示例")
            assertEquals(2, teachers.size)

            val detail = client.fetchTeacherDetail(teachers.first())
            assertEquals("中国", detail.country)
            assertEquals("教授", detail.post)
            assertEquals("博士生导师", detail.honor)
            assertEquals("电子与信息工程学院", detail.position)
            assertEquals("信息与通信工程", detail.discipline)
            assertEquals("人工智能,图像压缩,遥感解译", detail.label)
            assertEquals("2026-11-30", detail.modifyDate)
            assertEquals(31144, detail.visitCount)
            assertNotNull(detail.avatarBytes)
            assertTrue(detail.avatarBytes!!.isNotEmpty())

            // 验证反转邮箱正确还原，且空传真被过滤
            assertEquals(3, detail.structuredContacts.size)
            val emailContact = detail.structuredContacts.first { it.label == "邮箱" }
            assertEquals("chenshili@example.edu.cn", emailContact.value)
            assertNull(detail.structuredContacts.firstOrNull { it.label == "传真" })

            // 验证 v2 选项卡、子板块及 data-show="0" 过滤
            assertEquals(3, detail.sections.size)
            assertEquals("基本信息", detail.sections[0].title)
            assertEquals(2, detail.sections[0].subSections.size)
            assertTrue(detail.sections[0].subSections[0].content.contains("人工智能"))
            assertEquals("主要任职", detail.sections[0].subSections[1].title)
            assertEquals("科学研究", detail.sections[1].title)
            assertTrue(detail.sections[1].content.contains("面向高光谱遥感的协同感知"))
            assertEquals("en", detail.sections[2].language)
            assertEquals("Selected Publications", detail.sections[2].title)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rendersModernMasterDetailTeacherWorkspaceInLightAndDarkThemes() {
        val samplePng = ByteArrayOutputStream().apply {
            val img = BufferedImage(48, 48, BufferedImage.TYPE_INT_ARGB)
            ImageIO.write(img, "png", this)
        }.toByteArray()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/hompage/findTeachersByName.do") { ex ->
                val body = """
                    {"rows":[
                      {"id":"t-render-1","userName":"陈示例","url":"chenshili","department":"电子与信息工程学院"},
                      {"id":"t-render-2","userName":"陈示例","url":"szchen","department":"计算机科学与技术学院（深圳）"}
                    ]}
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/chenshili") { ex ->
                val html = """
                    <html><body>
                      <div class="user-img"><img data-src="file/showHP.do?d=t-render-1" /></div>
                      <em class="user-country">中国</em>
                      <em class="user-post">教授</em>
                      <div id="teacher-honor">博士生导师</div>
                      <span class="user-position">电子与信息工程学院</span>
                      <span class="user-discipline">信息与通信工程</span>
                      <span class="user-label">人工智能,图像/视频压缩及传输,遥感图像处理</span>
                      <ul class="cont">
                        <li><em>电话</em><div><p>0415-86400000</p></div></li>
                        <li><em>邮箱</em><div><p class="EmailText">nc.ude.elpmaxe@ilihsnehc</p></div></li>
                        <li><em>地址</em><div><p>哈尔滨工业大学一校区主楼</p></div></li>
                      </ul>
                    </body></html>
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/file/showHP.do") { ex ->
                ex.sendResponseHeaders(200, samplePng.size.toLong())
                ex.responseBody.use { it.write(samplePng) }
            }
            server.createContext("/TeacherHome/isTeacherUser.do") { ex ->
                val b = """{"mDate":"2026-12-01"}""".toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong())
                ex.responseBody.use { it.write(b) }
            }
            server.createContext("/TeacherHome/queryUpdNum.do") { ex ->
                val b = """{"code":200,"teacher":{"browse":31144}}""".toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong())
                ex.responseBody.use { it.write(b) }
            }
            server.createContext("/TeacherHome/teacherBody.do") { ex ->
                val raw = """
                    <html><body>
                      <div class="teacherTabs">
                        <div id="t1" data-show="1" data-languageflag="zh" class="teacher_Tab"><div class="tab_txt">基本信息</div></div>
                        <div id="t2" data-show="1" data-languageflag="zh" class="teacher_Tab"><div class="tab_txt">科学研究</div></div>
                        <div id="t3" data-show="1" data-languageflag="en" class="teacher_Tab"><div class="tab_txt">Publications</div></div>
                      </div>
                      <div id="t1part" class="part_box"><ul class="tacherContent_parts">
                        <li class="con_parts">
                          <div class="part_t"><div class="part_t_l"><em>个人简介</em></div></div>
                          <div class="editor_content"><p>主要从事人工智能算法与应用、多维度图像编码及具身智能研究。</p></div>
                        </li>
                        <li class="con_parts">
                          <div class="part_t"><div class="part_t_l"><em>主要任职</em></div></div>
                          <div class="editor_content"><p>中国图象图形学学会专委会委员；某基金通信评议人。</p></div>
                        </li>
                      </ul></div>
                      <div id="t2part" class="part_box"><ul class="tacherContent_parts">
                        <li class="con_parts">
                          <div class="part_t"><div class="part_t_l"><em>科研项目</em></div></div>
                          <div class="editor_content"><p>主持国家自然科学基金面上项目等多项课题。</p></div>
                        </li>
                      </ul></div>
                      <div id="t3part" class="part_box"><ul class="tacherContent_parts">
                        <li class="con_parts">
                          <div class="part_t"><div class="part_t_l"><em>Selected Papers</em></div></div>
                          <div class="editor_content"><p>Example Journal Paper (2026).</p></div>
                        </li>
                      </ul></div>
                    </body></html>
                """.trimIndent()
                val jsonPayload = com.google.gson.Gson().toJson(raw).toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, jsonPayload.size.toLong())
                ex.responseBody.use { it.write(jsonPayload) }
            }
            server.start()

            val base = "http://127.0.0.1:${server.address.port}"
            val client = ResourcesClient(
                teacherBaseUrl = base,
                rainBaseUrl = base,
                softwareBaseUrl = base,
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            val logger = object : DesktopLogger {
                override fun info(message: String) {}
                override fun warn(message: String, error: Throwable?) {}
                override fun error(message: String, error: Throwable?) {}
            }
            val directExec = object : AbstractExecutorService() {
                override fun shutdown() {}
                override fun shutdownNow(): List<Runnable> = emptyList()
                override fun isShutdown(): Boolean = false
                override fun isTerminated(): Boolean = false
                override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
                override fun execute(command: Runnable) = command.run()
            }
            val ctrl = ResourcesController(client = client, logger = logger, executor = directExec)
            try {
                ctrl.searchTeachers("陈示例")
                val previewDir = File("build/ui-preview").apply { mkdirs() }
                listOf("light" to lightColors(), "dark" to darkColors()).forEach { (name, colors) ->
                    val scene = ImageComposeScene(width = 1080, height = 720) {
                        MaterialTheme(colors = colors) {
                            ProvidePluginUiTheme(isDark = name == "dark") {
                                Surface(Modifier.fillMaxSize()) {
                                    ResourcesPluginPanel(controller = ctrl, apiVersion = DESKTOP_API_VERSION)
                                }
                            }
                        }
                    }
                    try {
                        val image = scene.render(System.nanoTime())
                        val data = image.encodeToData()!!
                        val out = File(previewDir, "resources_$name.png")
                        out.writeBytes(data.bytes)
                        assertTrue(out.length() > 10_000L)
                    } finally {
                        scene.close()
                    }
                }
            } finally {
                ctrl.close()
            }
        } finally {
            server.stop(0)
        }
    }
}
