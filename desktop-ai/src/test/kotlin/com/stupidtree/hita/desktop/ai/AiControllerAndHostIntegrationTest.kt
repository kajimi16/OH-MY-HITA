package com.stupidtree.hita.desktop.ai

import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.ai.client.OpenAiChatClient
import com.stupidtree.hita.desktop.ai.context.CampusContextCollector
import com.stupidtree.hita.desktop.ai.model.ChatRole
import com.stupidtree.hita.desktop.ai.store.AiConfigStore
import com.stupidtree.hita.desktop.ai.store.AiHistoryStore
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.jar.JarFile

class AiControllerAndHostIntegrationTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun controllerStreamsReplyInjectsContextOnlyWhenEnabledAndNeverLogsCredential() {
        val capturedRequests = CopyOnWriteArrayList<String>()
        val requestCount = AtomicInteger(0)
        val testCredValue = "demo-cred-" + "never-log-77"

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/chat/completions") { ex ->
            val reqBody = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            capturedRequests += reqBody
            val seq = requestCount.incrementAndGet()
            if (seq == 3) {
                // 第 3 次模拟 401 且恶意回显凭据，校验日志与 UI 均不泄露
                val errBody = """{"error":{"message":"Auth rejected for $testCredValue"}}"""
                    .toByteArray(StandardCharsets.UTF_8)
                ex.sendResponseHeaders(401, errBody.size.toLong())
                ex.responseBody.use { it.write(errBody) }
                return@createContext
            }
            ex.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            ex.sendResponseHeaders(200, 0)
            ex.responseBody.use { out ->
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"收到第$seq 轮：\"}}]}\n\n".toByteArray(StandardCharsets.UTF_8))
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"建议先写 OS Lab 3。\"}}]}\n\n".toByteArray(StandardCharsets.UTF_8))
                out.write("data: [DONE]\n\n".toByteArray(StandardCharsets.UTF_8))
            }
        }
        server.start()

        try {
            val logs = CopyOnWriteArrayList<String>()
            val logger = object : DesktopLogger {
                override fun info(message: String) { logs += message }
                override fun warn(message: String, error: Throwable?) { logs += "$message ${error?.message.orEmpty()}" }
                override fun error(message: String, error: Throwable?) { logs += "$message ${error?.message.orEmpty()}" }
            }
            val filesDir = temp.newFolder("ai-ctrl-files")
            val configStore = AiConfigStore(filesDir)
            val historyStore = AiHistoryStore(filesDir)
            val collector = CampusContextCollector(
                agendaProvider = {
                    listOf(
                        DesktopAgendaItem(
                            id = "ddl-os",
                            title = "OS Lab 3",
                            dueMillis = System.currentTimeMillis() + 3_600_000L,
                            sourceLabel = "Grader",
                            status = DesktopAgendaStatus.PENDING,
                        ),
                    )
                },
            )

            val controller = AiAssistantController(
                configStore = configStore,
                historyStore = historyStore,
                contextCollector = collector,
                chatClient = OpenAiChatClient(),
                logger = logger,
                executor = DirectExecutorService(),
            )

            val baseUrl = "http://127.0.0.1:${server.address.port}/v1"

            // 1. 默认隐私模式（includeCampusContext = false）：不附带日程上下文
            assertTrue(controller.saveConfig(baseUrl, "gpt-4o-mini", testCredValue, includeCampusContext = false))
            controller.sendMessage("你好，介绍一下自己")
            assertFalse(capturedRequests[0].contains("OS Lab 3"))
            assertEquals(2, controller.currentState().messages.size)
            assertEquals("收到第1 轮：建议先写 OS Lab 3。", controller.currentState().messages.last().content)

            // 2. 显式开启上下文注入后：系统提示词应包含 OS Lab 3
            controller.setIncludeCampusContext(true)
            controller.sendMessage("本周最紧急的 DDL 是什么？")
            assertTrue(capturedRequests[1].contains("OS Lab 3"))
            assertEquals(4, controller.currentState().messages.size)
            assertTrue(controller.currentState().messages[2].contextAttached)

            // 3. 第 3 轮触发 401 错误并回显凭据：验证日志与 UI 均脱敏
            controller.sendMessage("再帮我看看明天的课")
            assertTrue(controller.currentState().bannerIsError)
            assertTrue(controller.currentState().bannerMessage.orEmpty().contains("401"))
            assertFalse(controller.currentState().bannerMessage.orEmpty().contains(testCredValue))
            assertTrue(
                "Logs must never contain raw credential: $logs",
                logs.none { it.contains(testCredValue) },
            )

            // 4. 一键清除配置与历史
            controller.clearConfigAndHistory()
            assertTrue(controller.currentState().messages.isEmpty())
            assertFalse(controller.currentState().config.hasCredential)
            assertFalse(configStore.credentialStorageFile().exists())
            assertFalse(historyStore.storageFile().exists())

            controller.shutdown()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun builtAiPluginJarPassesHygieneLoadsInHostRendersLightAndDarkAndRollsBackOnUninstall() {
        val jar = builtPluginJar()

        // 1. 验证 JAR 卫生：含 META-INF/plugin.json 且零宿主/Compose/Kotlin/Gson/SQLite 类
        val manifestText = JarFile(jar).use { jarFile ->
            val entries = jarFile.entries().asSequence().map { it.name }.toList()
            assertTrue("JAR must contain META-INF/plugin.json", "META-INF/plugin.json" in entries)

            val forbiddenPrefixes = listOf(
                "com/stupidtree/hita/desktop/api/",
                "com/stupidtree/hita/api/",
                "androidx/compose/",
                "org/jetbrains/compose/",
                "com/google/gson/",
                "kotlin/",
                "org/sqlite/",
            )
            val bundledForbidden = entries.filter { name ->
                name.endsWith(".class") && forbiddenPrefixes.any { name.startsWith(it) }
            }
            assertTrue(
                "desktop-ai.jar must not bundle host/compose/kotlin/gson/sqlite classes: $bundledForbidden",
                bundledForbidden.isEmpty(),
            )
            jarFile.getInputStream(jarFile.getEntry("META-INF/plugin.json"))
                .bufferedReader(StandardCharsets.UTF_8)
                .use { it.readText() }
        }

        // 2. 验证 plugin.json 符合 schema v2 与 resolver 规范
        val decodedResult = ManifestCodec().decode(manifestText, ManifestCodec.Channel.JAR)
        assertTrue("META-INF/plugin.json decode failed: $decodedResult", decodedResult is ManifestCodec.Result.Success)
        val decoded = (decodedResult as ManifestCodec.Result.Success).decoded
        assertEquals(AiDesktopPlugin.PLUGIN_ID, decoded.manifest.id.value)
        assertEquals(PluginType.JAR, decoded.manifest.type)
        assertEquals(DESKTOP_API_VERSION, decoded.manifest.requiresApi)
        assertEquals("com.stupidtree.hita.desktop.ai.AiDesktopPlugin", decoded.manifest.entryClass)

        // 3. 真实通过 DesktopPluginHost + JarPluginLoader 安装
        val pluginsDir = temp.newFolder("host-plugins")
        val host = DesktopPluginHost(pluginsDir, NoopLogger)
        try {
            val sha = JarPluginLoader.sha256(jar)
            val loaded = host.installFromJar(jar, sha)
            assertEquals(AiDesktopPlugin.PLUGIN_ID, loaded.id)
            assertEquals(DESKTOP_API_VERSION, loaded.requiresApi)
            assertTrue(host.isInstalled(AiDesktopPlugin.PLUGIN_ID))
            assertEquals(AiDesktopPlugin.CAPABILITY_VERSION, host.service(AiDesktopPlugin.CAPABILITY_SERVICE))
            assertEquals(listOf(AiDesktopPlugin.NAV_ID), host.navEntries().map { it.id })

            val panel = host.panelEntries().single { it.entry.id == AiDesktopPlugin.PANEL_ID }
            assertEquals("AI 助手", panel.entry.title)

            // 4. 在浅色与深色主题下真实离屏渲染隔离类加载器加载的 Compose Desktop 面板
            for (colors in listOf(lightColors(), darkColors())) {
                val scene = ImageComposeScene(width = 960, height = 720) {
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

            // 5. 卸载后验证所有服务、导航、面板与持久化记录彻底回滚
            assertTrue(host.uninstall(AiDesktopPlugin.PLUGIN_ID))
            assertFalse(host.isInstalled(AiDesktopPlugin.PLUGIN_ID))
            assertNull(host.service(AiDesktopPlugin.CAPABILITY_SERVICE))
            assertTrue(host.navEntries().isEmpty())
            assertTrue(host.panelEntries().isEmpty())
            assertTrue(host.records().isEmpty())
        } finally {
            host.close()
        }
    }

    private fun builtPluginJar(): File {
        val path = System.getProperty("aiPluginJar")
            ?: error("aiPluginJar system property is not set")
        return File(path).also { assertTrue("desktop-ai.jar not found: $path", it.isFile) }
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
