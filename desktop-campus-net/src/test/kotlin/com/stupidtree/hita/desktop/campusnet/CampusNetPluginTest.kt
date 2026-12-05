package com.stupidtree.hita.desktop.campusnet

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class CampusNetPluginTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun parsesSrunJsonpManages8800DevicesAndHandlesPopupLoginAndSessionExpiry() {
        val kicked = AtomicBoolean(false)
        val expireNextHome = AtomicBoolean(false)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/cgi-bin/rad_user_info") { ex ->
                val body = """jQuery11240000000000000000_1700000000000({"error":"ok","online_ip":"10.0.0.1","user_mac":"00:11:22:33:44:55","sum_bytes":1073741824,"all_bytes":53687091200,"sum_seconds":3660,"user_balance":25.5,"wallet_balance":25.5,"products_name":"校园网默认产品（示例）","billing_name":"校园网学生标准计费"})""".toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/home") { ex ->
                if (expireNextHome.get()) {
                    ex.responseHeaders.add("Location", "/site/login")
                    ex.sendResponseHeaders(302, 0)
                    ex.responseBody.close()
                    return@createContext
                }
                val deviceRow = if (!kicked.get()) {
                    """<tr><td>2026000001</td><td>10.0.0.1</td><td>2026-12-05 08:30:00</td><td>05:20:00</td><td>校园网默认产品（示例）</td><td>00:11:22:33:44:55</td><td><a href="/home/delete?id=990001&amp;user_mac=00%3A11%3A22%3A33%3A44%3A55">下线</a></td></tr>"""
                } else {
                    ""
                }
                val html = """
                    <!DOCTYPE html>
                    <html>
                      <head><meta name="csrf-token" content="example-csrf-8800-placeholder"></head>
                      <body>
                        <table>
                          <thead><tr><th>用户名</th><th>IP地址</th><th>上线时间</th><th>已用时长</th><th>产品名称</th><th>MAC地址</th><th>操作</th></tr></thead>
                          <tbody>$deviceRow</tbody>
                        </table>
                        <table>
                          <thead><tr><th>产品名称</th><th>计费策略</th><th>已用流量</th><th>已用时长</th><th>消费额</th><th>产品余额</th><th>结算日期</th></tr></thead>
                          <tbody><tr><td>校园网默认产品（示例）</td><td>默认按流量/包月</td><td>1.00 GB</td><td>05:20:00</td><td>0.00</td><td>25.50</td><td>2026-12-31</td></tr></tbody>
                        </table>
                      </body>
                    </html>
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
            server.createContext("/home/delete") { ex ->
                val body = String(ex.requestBody.readAllBytes(), Charsets.UTF_8)
                assertTrue(body.contains("_csrf-8800=example-csrf-8800-placeholder"))
                kicked.set(true)
                ex.responseHeaders.add("Location", "/home")
                ex.sendResponseHeaders(302, 0)
                ex.responseBody.close()
            }
            server.start()

            val base = "http://127.0.0.1:${server.address.port}"
            val client = CampusNetClient(
                srunBaseUrl = base,
                selfServiceBaseUrl = base,
                extraAllowedHosts = setOf("127.0.0.1"),
            )
            val store = CampusNetSessionStore(temp.newFolder("net-files"))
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
            var capturedRequest: DesktopWebLoginRequest? = null
            val fakeWebLogin = object : DesktopWebLoginService {
                override val available: Boolean = true
                override val browserName: String = "Microsoft Edge"
                override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                    capturedRequest = request
                    return DesktopWebLoginResult.Completed(
                        cookies = mapOf(
                            "PHPSESSID_8800" to "example-session-placeholder", // pii-ok: synthetic fixture
                            "CASTGC" to "drop-me", // pii-ok: synthetic fixture
                        ),
                        finalUrl = "https://net.hitsz.edu.cn:8800/home",
                    )
                }
            }
            val ctrl = CampusNetController(
                client = client,
                sessionStore = store,
                logger = logger,
                webLoginService = fakeWebLogin,
                selfServiceBaseUrl = base,
                executor = directExec,
            )
            try {
                ctrl.refreshOnlineStatus()
                val srun = ctrl.currentState().srunStatus
                assertNotNull(srun)
                assertTrue(srun!!.online)
                assertEquals("10.0.0.1", srun.onlineIp)
                assertEquals("1.00 GB", srun.usedTrafficText)

                ctrl.openAutoLogin()
                assertEquals(setOf("net.hitsz.edu.cn"), capturedRequest?.targetHosts)
                assertTrue(ctrl.currentState().loggedIn8800)
                val devices = ctrl.currentState().snapshot8800?.devices.orEmpty()
                assertEquals(1, devices.size)
                assertEquals("990001", devices.single().onlineId)

                val saved = store.load()
                assertNotNull(saved)
                assertFalse(saved.toString().contains("example-session-placeholder"))

                ctrl.kickDevice(devices.single())
                assertTrue(kicked.get())
                assertEquals(0, ctrl.currentState().snapshot8800?.devices?.size)

                expireNextHome.set(true)
                ctrl.refresh8800Dashboard()
                assertTrue(ctrl.currentState().sessionExpired8800)

                ctrl.logout8800()
                assertFalse(ctrl.currentState().loggedIn8800)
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
        val jarPath = System.getProperty("campusNetPluginJar")
        assertNotNull(jarPath)
        val jarFile = File(jarPath)
        assertTrue(jarFile.isFile)
        val pluginsDir = temp.newFolder("plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            val plugin = host.installFromJar(jarFile)
            assertEquals(CampusNetDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals("campusnet-v2", host.service(CampusNetDesktopPlugin.CAPABILITY_SERVICE_KEY))
            assertTrue(host.panelEntries().any { it.entry.id == CampusNetDesktopPlugin.PANEL_ID })
            assertTrue(host.uninstall(plugin.id))
            assertFalse(host.isInstalled(plugin.id))
        }
    }
}
