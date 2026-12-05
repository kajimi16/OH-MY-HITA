package com.stupidtree.hita.desktop.career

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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

class CareerPluginTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun loadsPublicCareerEndpointsSyncsAgendaAndExcludesPrivateContactFields() {
        val zone = ZoneId.of("Asia/Shanghai")
        val nowMillis = LocalDate.of(2026, 10, 10).atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/zhxy-szxszyfzpt/listZczphxx") { ex ->
                val json = """
                    {
                      "isSuccess": true,
                      "msg": "",
                      "module": {
                        "date": ["2026-10-15"],
                        "zczph": [
                          {
                            "id": "job-talk-example-001",
                            "zczphmc": "示例科技有限公司2026秋季专场宣讲会",
                            "dwmc": "示例科技有限公司",
                            "dwhymc": "软件与信息技术服务业",
                            "dwgmmc": "1000-4999人",
                            "zphrq": "2026-10-15",
                            "kssj": "19:00",
                            "jssj": "21:00",
                            "zphcd": "活动中心示例报告厅",
                            "rnrs": "150",
                            "jbxs": "线下宣讲",
                            "lxr": "张三示例",
                            "lxdh": "13800000000",
                            "lxrsj": "13800000001",
                            "sqr": "李四示例",
                            "sqrsjh": "13900000000"
                          }
                        ]
                      }
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/zhxy-szxszyfzpt/listZpxx") { ex ->
                val json = """
                    {
                      "isSuccess": true,
                      "msg": "",
                      "module": [
                        {
                          "id": "job-post-example-001",
                          "dwmc": "示例科技有限公司",
                          "zpxxmc": "2026届软件工程与系统研发校招（示例）",
                          "zplx": "0",
                          "dwhy": "软件和信息技术服务业",
                          "dwgm": "1000-4999人",
                          "dwxz": "高新技术企业",
                          "gzddshengmc": "广东省",
                          "gzddmc": "深圳市",
                          "bkxlyq": "1",
                          "ssxlyq": "1",
                          "bsxlyq": "0",
                          "zpksrq": "2026-09-01",
                          "zpjsrq": "2026-12-31",
                          "jltdfs": "网申系统投递",
                          "fbsj": "2026-09-10",
                          "sfzd": 1,
                          "lxr": "私有联系人不应保留",
                          "lxdh": "0755-99999999"
                        }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/zhxy-szxszyfzpt/listTzgg") { ex ->
                val json = """{"isSuccess":true,"msg":"","module":[{"id":"n1","fbxxbt":"秋季双选会入场须知（示例）","fbsj":"2026/09/15","sfzd":1,"tzurl":""}]}""".toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/news/jzlt/list.htm") { ex ->
                val html = """
                    <ul>
                      <li>
                        <a href="/news/2026/1204/c15a00001/page.htm">示例学术前沿讲座：分布式系统与可信计算</a>
                        <span>2026-12-04</span>
                      </li>
                    </ul>
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.start()

            val base = "http://127.0.0.1:${server.address.port}"
            val client = CareerClient(
                jobBaseUrl = base,
                campusWebBaseUrl = base,
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            var agendaRefreshes = 0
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
            val ctrl = CareerController(
                client = client,
                logger = logger,
                onAgendaChanged = { agendaRefreshes++ },
                clockMillis = { nowMillis },
                executor = directExec,
                initialYearMonth = "2026-10",
            )
            try {
                ctrl.refreshTalks("2026-10")
                assertEquals(1, ctrl.currentState().talks.size)
                assertEquals(1, ctrl.agendaItems().size)
                assertEquals("宣讲会", ctrl.agendaItems().single().sourceLabel)
                assertEquals(1, agendaRefreshes)
                assertFalse(ctrl.currentState().talks.toString().contains("13800000000"))

                ctrl.selectTab(CareerTab.RECRUITMENTS)
                val job = ctrl.currentState().recruitments.single()
                assertEquals(listOf("本科", "硕士"), job.degreeTags)
                assertFalse(job.toString().contains("私有联系人"))

                ctrl.selectTab(CareerTab.NOTICES)
                assertEquals("秋季双选会入场须知（示例）", ctrl.currentState().notices.single().title)

                ctrl.selectTab(CareerTab.LECTURES)
                val lec = ctrl.currentState().lectures.single()
                assertTrue(lec.title.contains("分布式系统"))
                assertEquals("2026-12-04", lec.publishDate)
            } finally {
                ctrl.close()
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun packagedPluginJarLoadsAndUninstallsCleanlyThroughHost() {
        val jarPath = System.getProperty("careerPluginJar")
        assertNotNull(jarPath)
        val jarFile = File(jarPath)
        assertTrue(jarFile.isFile)
        val pluginsDir = temp.newFolder("plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            val plugin = host.installFromJar(jarFile)
            assertEquals(CareerDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals("career-v2", host.service(CareerDesktopPlugin.CAPABILITY_SERVICE_KEY))
            assertTrue(host.panelEntries().any { it.entry.id == CareerDesktopPlugin.PANEL_ID })
            assertTrue(host.uninstall(plugin.id))
            assertFalse(host.isInstalled(plugin.id))
        }
    }
}
