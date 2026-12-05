package com.stupidtree.hita.desktop.resources

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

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
}
