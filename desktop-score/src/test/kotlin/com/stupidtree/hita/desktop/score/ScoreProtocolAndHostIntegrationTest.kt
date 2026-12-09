package com.stupidtree.hita.desktop.score

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.api.DesktopLogger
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
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.jar.JarFile

class ScoreProtocolAndHostIntegrationTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun clientFetchesTermsScoresSummaryAndHandlesSessionExpiry() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()

        val expireMode = AtomicInteger(0) // 0=ok, 1=401, 2=302-cas

        server.createContext(ScoreEasClient.PATH_USER_INFO) { ex ->
            when (expireMode.get()) {
                1 -> {
                    val body = """{"code":401,"msg":"expired"}""".toByteArray(Charsets.UTF_8)
                    ex.sendResponseHeaders(401, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
                2 -> {
                    ex.responseHeaders.add("Location", "https://ids.hit.edu.cn/authserver/login")
                    ex.sendResponseHeaders(302, -1)
                    ex.close()
                }
                else -> {
                    ex.responseHeaders.add("Set-Cookie", "JSESSIONID=test-rotated-sid-2026; Path=/; HttpOnly")
                    val body = """{"xm":"演示同学","xh":"20990011","yxmc":"计算机学院","pylx":"1"}"""
                        .toByteArray(Charsets.UTF_8)
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            }
        }
        server.createContext(ScoreEasClient.PATH_TERM_LIST) { ex ->
            val body = """
                [
                  {"XN":"2025-2026","XQ":"2","XNXQMC":"2025-2026春季学期","SFDQXQ":"1"},
                  {"XN":"2025-2026","XQ":"1","XNXQMC":"2025-2026秋季学期","SFDQXQ":"0"}
                ]
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/app/cjgl/xscjList") { ex ->
            val reqText = ex.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val body = if (reqText.contains("\"xq\":\"2\"")) {
                """
                {
                  "code": 200,
                  "content": [
                    {"kcdm":"CS301","kcmc":"操作系统","xf":"4","zf":"94","kcxz":"必修","kclb":"专业核心","khfs":"考试","pscj":"95","qmcj":"93"},
                    {"kcdm":"CS302","kcmc":"软件工程","xf":"2.5","zf":"优","kcxz":"限选","kclb":"实践","khfs":"考查"},
                    {"kcdm":"PE101","kcmc":"体能训练","xf":"1","zf":"P","kcxz":"必修","khfs":"考查"},
                    {"kcdm":"CS303","kcmc":"算法补考","xf":"2","zf":"72","kcxz":"必修","ksxz":"补考","khfs":"考试"}
                  ]
                }
                """.trimIndent().toByteArray(Charsets.UTF_8)
            } else {
                """
                {
                  "code": 200,
                  "content": [
                    {"kcdm":"CS201","kcmc":"数据结构","xf":"3.5","zf":"88","kcxz":"必修","khfs":"考试"}
                  ]
                }
                """.trimIndent().toByteArray(Charsets.UTF_8)
            }
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_SCORE_SUMMARY) { ex ->
            val body = """{"code":200,"content":{"xfj":{"XFJ":"3.85","RANK":"11","ZYZRS":"150"}}}"""
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = ScoreEasClient(extraAllowedHosts = setOf("127.0.0.1"))
            val initialSession = ScoreSession(
                baseUrl = baseUrl,
                cookies = mapOf("JSESSIONID" to "test-initial-sid-111", "route" to "test-route-1"),
            )

            // 1. 正常验证 + Cookie 轮换 + 学期 + 成绩 + 官方学分绩
            val verified = client.verifySession(initialSession)
            assertEquals("演示同学", verified.value.displayName)
            assertEquals("20****11", verified.value.maskedStudentId)
            assertEquals("test-rotated-sid-2026", verified.session.cookies["JSESSIONID"])

            val termsCall = client.fetchTerms(verified.session)
            assertEquals(2, termsCall.value.size)
            assertTrue(termsCall.value.first().isCurrent)

            val scoresCall = client.fetchTermScores(termsCall.session, termsCall.value.first(), ScoreQueryType.ALL)
            assertEquals(4, scoresCall.value.items.size)
            assertEquals("95", scoresCall.value.items.first().scoreBreakdown["平时成绩"])
            assertEquals("3.85", scoresCall.value.officialSummary?.gpa)
            assertEquals("11 / 150", scoresCall.value.officialSummary?.formattedRank())

            // 2. 401 过期识别
            expireMode.set(1)
            try {
                client.verifySession(verified.session)
                fail("Expected SessionExpired on HTTP 401")
            } catch (_: ScoreException.SessionExpired) {
                // expected
            }

            // 3. 302 跳转 CAS 识别
            expireMode.set(2)
            try {
                client.verifySession(verified.session)
                fail("Expected SessionExpired on HTTP 302 CAS redirect")
            } catch (e: ScoreException.SessionExpired) {
                assertTrue(e.message.orEmpty().contains("统一身份认证"))
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun controllerCompletesSyncFilterSimulateExportAndWipeWithoutLoggingSecrets() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext(ScoreEasClient.PATH_USER_INFO) { ex ->
            val body = """{"xm":"测试学生","xh":"20990022","yxmc":"计算机学院","pylx":"1"}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_TERM_LIST) { ex ->
            val body = """[{"XN":"2025-2026","XQ":"2","XNXQMC":"2025-2026春季学期","SFDQXQ":"1"}]"""
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/app/cjgl/xscjList") { ex ->
            val body = """
                {
                  "code": 200,
                  "content": [
                    {"kcdm":"CS401","kcmc":"编译原理","xf":"3.5","zf":"95","kcxz":"必修","khfs":"考试"},
                    {"kcdm":"CS402","kcmc":"计算机图形学","xf":"2.5","zf":"82","kcxz":"限选","khfs":"考试"},
                    {"kcdm":"CS403","kcmc":"重修示例课","xf":"2","zf":"70","kcxz":"必修","ksxz":"重修","khfs":"考试"}
                  ]
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext(ScoreEasClient.PATH_SCORE_SUMMARY) { ex ->
            val body = """{"code":200,"content":{"xfj":{"XFJ":"3.76","RANK":"18","ZYZRS":"160"}}}"""
                .toByteArray(Charsets.UTF_8)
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
            val filesDir = temp.newFolder("score-ctrl")
            val storage = ScoreStorage(filesDir, extraAllowedHosts = setOf("127.0.0.1"))
            val secretCookie = "test-never-log-score-cookie-888"
            storage.saveSession(
                ScoreSession(
                    baseUrl = baseUrl,
                    cookies = mapOf("JSESSIONID" to secretCookie, "route" to "test-route-8"),
                    verifiedAtMillis = 1_760_000_000_000L,
                ),
            )

            val clipboardCaptured = mutableListOf<String>()
            val controller = ScoreController(
                client = ScoreEasClient(extraAllowedHosts = setOf("127.0.0.1")),
                storage = storage,
                logger = logger,
                browserOpener = { Result.success(Unit) },
                clipboardCopier = { text -> clipboardCaptured += text; Result.success(Unit) },
                executor = DirectExecutorService(),
            )

            assertTrue(controller.currentState().loggedIn)
            controller.refreshScores()
            assertEquals(3, controller.currentState().visibleCourses.size)
            assertEquals("3.76", controller.currentState().officialSummary?.gpa)

            // 切换到「正考」过滤掉重修课
            controller.selectQueryType(ScoreQueryType.NORMAL)
            assertEquals(2, controller.currentState().visibleCourses.size)

            // 模拟排除一门课后 GPA 变化
            val toExclude = controller.currentState().visibleCourses.last().course.id
            controller.toggleCourseExcluded(toExclude)
            assertEquals(1, controller.currentState().summary.excludedCourseCount)
            assertEquals(4.0, controller.currentState().summary.gpa40!!, 1e-6)
            assertEquals(4.3, controller.currentState().summary.gpa43!!, 1e-6)

            // 导出脱敏 Markdown 与 CSV
            val md = controller.exportMarkdownReport()
            val csv = controller.exportCsvReport()
            assertTrue(md.contains("编译原理"))
            assertTrue(csv.contains("CS401"))
            assertEquals(2, clipboardCaptured.size)

            // 严禁日志出现原始 Cookie 值
            assertTrue(logs.none { it.contains(secretCookie) })

            // 一键退出并清除凭据与缓存
            controller.logoutAndClearCredentials()
            assertFalse(controller.currentState().loggedIn)
            assertTrue(controller.currentState().visibleCourses.isEmpty())
            assertNull(storage.loadSession())
            assertNull(storage.loadCache())

            // 离线 JSON 夹具导入
            val fixtureJson = """
                {
                  "sourceLabel": "离线夹具",
                  "scores": [
                    {"kcdm":"AI101","kcmc":"机器学习基础","xf":3.0,"zf":"93","kcxz":"限选","termKey":"2026-2027-1","termName":"2026-2027 秋季学期"}
                  ]
                }
            """.trimIndent()
            controller.importJsonFixture(fixtureJson)
            assertEquals(1, controller.currentState().visibleCourses.size)
            assertEquals(4.0, controller.currentState().summary.gpa40!!, 1e-6)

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

        // 2. 通过真实的 DesktopPluginHost + JarPluginLoader 安装、校验面板/服务/导航、深浅色离屏渲染与卸载回滚
        val pluginsDir = temp.newFolder("host-plugins")
        val host = DesktopPluginHost(pluginsDir, NoopLogger)
        try {
            val sha = JarPluginLoader.sha256(jar)
            val loaded = host.installFromJar(jar, sha)
            assertEquals(ScoreDesktopPlugin.PLUGIN_ID, loaded.id)
            assertEquals(3, loaded.requiresApi)
            assertEquals("hita-score-v2", host.service(ScoreDesktopPlugin.CAPABILITY_SERVICE_KEY))
            assertEquals(listOf(ScoreDesktopPlugin.NAV_ID), host.navEntries().map { it.id })
            val panel = host.panelEntries().single { it.entry.id == ScoreDesktopPlugin.PANEL_ID }
            assertEquals("成绩与 GPA", panel.entry.title)

            // 3. 在浅色与深色主题下离屏渲染真实隔离类加载器加载的 Compose Desktop 面板
            for (colors in listOf(lightColors(), darkColors())) {
                val scene = ImageComposeScene(width = 1040, height = 780) {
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

            // 4. 直接渲染含脱敏示例数据与单科明细弹窗的浅/深色面板，确保无渲染异常
            val previewStorage = ScoreStorage(temp.newFolder("preview-render"))
            val previewController = ScoreController(
                client = ScoreEasClient(),
                storage = previewStorage,
                logger = NoopLogger,
                executor = DirectExecutorService(),
            )
            previewController.loadDemoDataset()
            previewController.selectCourseDetail(previewController.currentState().visibleCourses.first())
            try {
                for (colors in listOf(lightColors(), darkColors())) {
                    val scene = ImageComposeScene(width = 1040, height = 780) {
                        MaterialTheme(colors = colors) {
                            ScorePluginPanel(controller = previewController, apiVersion = 2)
                        }
                    }
                    try {
                        assertNotNull(scene.render())
                    } finally {
                        scene.close()
                    }
                }
            } finally {
                previewController.close()
            }

            // 5. 卸载后所有注册项必须干净回滚
            assertTrue(host.uninstall(ScoreDesktopPlugin.PLUGIN_ID))
            assertFalse(host.isInstalled(ScoreDesktopPlugin.PLUGIN_ID))
            assertNull(host.service(ScoreDesktopPlugin.CAPABILITY_SERVICE_KEY))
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
            ?: File("desktop-score/registry-manifest.sample.json")
        assertTrue("registry-manifest.sample.json should exist", sampleFile.isFile)
        val result = ManifestCodec().decode(sampleFile.readText(Charsets.UTF_8), ManifestCodec.Channel.JAR)
        assertTrue("manifest decode failed: $result", result is ManifestCodec.Result.Success)
        val decoded = (result as ManifestCodec.Result.Success).decoded
        assertEquals(ScoreDesktopPlugin.PLUGIN_ID, decoded.manifest.id.value)
        assertEquals(PluginType.JAR, decoded.manifest.type)
        assertEquals(3, decoded.manifest.requiresApi)
        assertEquals("com.stupidtree.hita.desktop.score.ScoreDesktopPlugin", decoded.manifest.entryClass)
    }

    private fun builtPluginJar(): File {
        val path = System.getProperty("scorePluginJar")
            ?: error("scorePluginJar system property is not set")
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
