package com.stupidtree.hita.desktop.eas.hitsz

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopTimetableImportRequest
import com.stupidtree.hita.desktop.api.DesktopTimetableImportResult
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.JarPluginLoader
import com.stupidtree.hita.resolver.ManifestCodec
import com.stupidtree.hita.resolver.PluginType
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile

class HitszEasPluginIntegrationTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun controllerCompletesLoginPreviewImportAndWipeWithoutLoggingCookies() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(HitszEasClient.PATH_USER_INFO) { ex ->
            val body = """{"xm":"演示同学","xh":"20990009","yxmc":"计算机学院","pylx":"1"}"""
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_TERM_LIST) { ex ->
            val body = """[{"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋季学期","SFDQXQ":"1","KSRQ":"2026-09-07"}]"""
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_TERM_TIMETABLE) { ex ->
            val body = """
                [
                  {
                    "KEY": "xq1_jc1",
                    "KSJC": 1,
                    "JSJC": 2,
                    "SKSJ": "编译原理\n[赵老师][1-2周][T3-305]",
                    "ZC": "0110",
                    "RWH": "2026-2027-1-CS4001-01"
                  }
                ]
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val logs = mutableListOf<String>()
            val logger = object : DesktopLogger {
                override fun info(message: String) { logs += message }
                override fun warn(message: String, error: Throwable?) { logs += message }
                override fun error(message: String, error: Throwable?) { logs += message }
            }
            val importedRequests = mutableListOf<DesktopTimetableImportRequest>()
            val fakeImporter = object : DesktopTimetableImporter {
                override fun importTimetable(request: DesktopTimetableImportRequest): DesktopTimetableImportResult {
                    importedRequests += request
                    return DesktopTimetableImportResult(
                        timetableId = request.snapshot.timetables.single().id,
                        timetableName = request.snapshot.timetables.single().name.orEmpty(),
                        addedEvents = request.events.size,
                        updatedEvents = 0,
                        skippedDuplicates = 0,
                    )
                }
            }
            val filesDir = temp.newFolder("eas-files")
            val store = HitszSessionStore(filesDir, extraAllowedHosts = setOf("127.0.0.1"))
            val client = HitszEasClient(extraAllowedHosts = setOf("127.0.0.1"))

            // 预写入指向本地 Mock 服务的测试会话，验证恢复、刷新、拉取预览、导入与清除凭据全流程
            val secretCookie = "test-never-log-this-cookie-value-999"
            store.save(
                HitszEasSession(
                    baseUrl = baseUrl,
                    cookies = mapOf("JSESSIONID" to secretCookie, "route" to "test-route-999"),
                    verifiedAtMillis = 1_760_000_000_000L,
                ),
            )

            val openedUrls = mutableListOf<String>()
            val controller = HitszEasController(
                client = client,
                sessionStore = store,
                importerProvider = { fakeImporter },
                logger = logger,
                browserOpener = { url -> openedUrls += url; Result.success(Unit) },
                clipboardCopier = { Result.success(Unit) },
                executor = DirectExecutorService(),
            )

            assertTrue(controller.currentState().loggedIn)
            controller.openBrowserLogin()
            assertEquals(listOf(HitszEasPolicy.CAS_DIRECT_LOGIN_URL), openedUrls)

            controller.refreshSessionAndTerms()
            assertEquals("演示同学", controller.currentState().profile?.displayName)
            assertEquals("20****09", controller.currentState().profile?.maskedStudentId)
            assertEquals(1, controller.currentState().terms.size)

            controller.fetchTimetablePreview()
            val preview = controller.currentState().preview
            assertNotNull(preview)
            assertEquals(1, preview!!.uniqueCourseCount)
            assertEquals(2, preview.totalEventCount)

            controller.importCurrentTimetable()
            assertEquals(1, importedRequests.size)
            assertEquals(2, controller.currentState().lastImportResult?.addedEvents)

            // 严禁任何日志包含原始 Cookie 值
            assertTrue(logs.none { it.contains(secretCookie) })

            controller.logoutAndClearCredentials()
            assertFalse(controller.currentState().loggedIn)
            assertNull(store.load())
            controller.close()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun controllerHandlesExpiredSessionAndMissingImporterGracefully() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(HitszEasClient.PATH_USER_INFO) { ex ->
            val body = """{"code":401,"msg":"expired"}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(401, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(HitszEasClient.PATH_TERM_TIMETABLE) { ex ->
            val body = """[{"KEY":"xq2_jc3","KSJC":3,"JSJC":4,"SKSJ":"算法\n[陈老师][1-2周][T2-201]","ZC":"0110"}]"""
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val store = HitszSessionStore(temp.newFolder("eas-edge"), extraAllowedHosts = setOf("127.0.0.1"))
            store.save(
                HitszEasSession(
                    baseUrl = baseUrl,
                    cookies = mapOf("JSESSIONID" to "test-expired-cookie-1", "route" to "test-route-1"),
                ),
            )
            val controller = HitszEasController(
                client = HitszEasClient(extraAllowedHosts = setOf("127.0.0.1")),
                sessionStore = store,
                importerProvider = { null },
                logger = NoopLogger,
                executor = DirectExecutorService(),
            )

            // 1. 401 会话过期应标记 sessionExpired 且不抛异常
            controller.refreshSessionAndTerms()
            assertTrue(controller.currentState().sessionExpired)
            assertTrue(controller.currentState().errorMessage.orEmpty().contains("过期"))

            // 2. 宿主未提供 DesktopTimetableImporter 时给出清晰错误提示
            controller.selectTerm(HitszTerm("2026-2027", "1", "秋季学期", "2026-2027 秋季学期"))
            controller.fetchTimetablePreview()
            assertNotNull(controller.currentState().preview)
            controller.importCurrentTimetable()
            assertTrue(controller.currentState().errorMessage.orEmpty().contains("DesktopTimetableImporter"))
            controller.close()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun builtPluginJarLoadsViaDesktopHostRendersLightAndDarkAndRollsBackOnUninstall() {
        val jar = builtPluginJar()

        // 1. 校验 JAR 内部绝不打包宿主契约、Compose 运行时、Gson 或 Kotlin stdlib 类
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

        // 2. 通过真实的 DesktopPluginHost + JarPluginLoader 安装、校验面板/服务/导航、离屏渲染并卸载回滚
        val pluginsDir = temp.newFolder("host-plugins")
        val host = DesktopPluginHost(pluginsDir, NoopLogger)
        try {
            val sha = JarPluginLoader.sha256(jar)
            val loaded = host.installFromJar(jar, sha)
            assertEquals(HitszEasDesktopPlugin.PLUGIN_ID, loaded.id)
            assertEquals(3, loaded.requiresApi)
            assertEquals("hitsz-eas-v2", host.service(HitszEasDesktopPlugin.CAPABILITY_SERVICE_KEY))
            assertEquals(listOf(HitszEasDesktopPlugin.NAV_ID), host.navEntries().map { it.id })
            val panel = host.panelEntries().single { it.entry.id == HitszEasDesktopPlugin.PANEL_ID }
            assertEquals("深圳教务", panel.entry.title)

            // 3. 在浅色与深色主题下离屏渲染真实隔离类加载器加载的 Compose Desktop 面板
            for (colors in listOf(lightColors(), darkColors())) {
                val scene = ImageComposeScene(width = 900, height = 700) {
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
            assertTrue(host.uninstall(HitszEasDesktopPlugin.PLUGIN_ID))
            assertFalse(host.isInstalled(HitszEasDesktopPlugin.PLUGIN_ID))
            assertNull(host.service(HitszEasDesktopPlugin.CAPABILITY_SERVICE_KEY))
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
            ?: File("desktop-eas-hitsz/registry-manifest.sample.json")
        assertTrue("registry-manifest.sample.json should exist", sampleFile.isFile)
        val result = ManifestCodec().decode(sampleFile.readText(Charsets.UTF_8), ManifestCodec.Channel.JAR)
        assertTrue("manifest decode failed: $result", result is ManifestCodec.Result.Success)
        val decoded = (result as ManifestCodec.Result.Success).decoded
        assertEquals(HitszEasDesktopPlugin.PLUGIN_ID, decoded.manifest.id.value)
        assertEquals(PluginType.JAR, decoded.manifest.type)
        assertEquals(2, decoded.manifest.requiresApi)
        assertEquals("com.stupidtree.hita.desktop.eas.hitsz.HitszEasDesktopPlugin", decoded.manifest.entryClass)
    }

    private fun builtPluginJar(): File {
        val path = System.getProperty("easPluginJar")
            ?: error("easPluginJar system property is not set")
        return File(path).also { assertTrue("plugin JAR not found: $path", it.isFile) }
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

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
