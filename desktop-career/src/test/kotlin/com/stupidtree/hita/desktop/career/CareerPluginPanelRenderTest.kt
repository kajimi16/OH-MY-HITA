package com.stupidtree.hita.desktop.career

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme
import com.sun.net.httpserver.HttpServer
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

class CareerPluginPanelRenderTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun packagedPanelRendersAcrossLightDarkAndNarrowWideConstraints() {
        val jarPath = System.getProperty("careerPluginJar")
        assertNotNull("careerPluginJar system property is not set", jarPath)
        val jarFile = File(jarPath)
        assertTrue("plugin JAR not found: $jarPath", jarFile.isFile)

        val pluginsDir = temp.newFolder("host-plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            host.installFromJar(jarFile)
            val panel = host.panelEntries().single { it.entry.id == CareerDesktopPlugin.PANEL_ID }
            for (isDark in listOf(false, true)) {
                val colors = if (isDark) darkColors() else lightColors()
                for ((width, height) in listOf(900 to 700, 1200 to 760)) {
                    renderOffscreen(width = width, height = height) {
                        MaterialTheme(colors = colors) {
                            panel.entry.content()
                        }
                    }
                }
            }
        }
    }

    @Test
    fun careerPluginPanelRendersAllTabsAcrossThemesAndWidths() {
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
                            "id": "job-talk-render-001",
                            "zczphmc": "示例科技有限公司2026秋季专场宣讲会",
                            "dwmc": "示例科技有限公司",
                            "dwhymc": "软件与信息技术服务业",
                            "dwgmmc": "1000-4999人",
                            "zphrq": "2026-10-15",
                            "kssj": "19:00",
                            "jssj": "21:00",
                            "zphcd": "活动中心示例报告厅",
                            "rnrs": "150",
                            "jbxs": "线下宣讲"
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
                          "id": "job-post-render-001",
                          "dwmc": "示例科技有限公司",
                          "zpxxmc": "2026届软件工程与系统研发校招（示例）",
                          "zplx": "0",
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
                          "sfzd": 1
                        }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/zhxy-szxszyfzpt/listTzgg") { ex ->
                val json = """{"isSuccess":true,"msg":"","module":[{"id":"n1","fbxxbt":"秋季双选会入场须知（示例）","fbsj":"2026/09/15","sfzd":1,"tzurl":"/news/1"}]}""".toByteArray()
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
            val controller = CareerController(
                client = client,
                logger = logger,
                clockMillis = { nowMillis },
                executor = directExec,
                initialYearMonth = "2026-10",
            )
            try {
                for (tab in CareerTab.entries) {
                    controller.selectTab(tab)
                    for (isDark in listOf(false, true)) {
                        val colors = if (isDark) darkColors() else lightColors()
                        for ((width, height) in listOf(640 to 480, 900 to 700, 1200 to 760)) {
                            renderOffscreen(width = width, height = height) {
                                MaterialTheme(colors = colors) {
                                    ProvidePluginUiTheme(isDark = isDark) {
                                        CareerPluginPanel(
                                            controller = controller,
                                            apiVersion = DESKTOP_API_VERSION,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                controller.close()
            }
        } finally {
            server.stop(0)
        }
    }

    private fun renderOffscreen(
        width: Int,
        height: Int,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val scene = ImageComposeScene(width = width, height = height, content = content)
        try {
            assertNotNull(scene.render())
        } finally {
            scene.close()
        }
    }
}
