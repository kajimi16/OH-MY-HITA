package com.stupidtree.hita.desktop

import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.JarPluginLoader
import com.stupidtree.hita.resolver.CapabilityId
import com.stupidtree.hita.resolver.InstalledRecord
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionErrorCode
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
import java.security.MessageDigest
import java.util.concurrent.Executors

class DesktopMarketTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val client = DesktopMarketClient()
    private val resolver = DesktopMarketResolver(hostApi = DESKTOP_API_VERSION)

    private fun validSha(hexChar: String): String = hexChar.repeat(64)

    @Test
    fun parsesV2IndexDesktopPluginsTrustTiersPlatformFallbackAndSkipsMalformedEntries() {
        val rawIndex = """
            {
              "plugins": [
                {
                  "schema": 2,
                  "id": "com.example.android.dex",
                  "type": "dex",
                  "name": "Android Only",
                  "version": "1.0.0",
                  "requiresApi": 15,
                  "entryClass": "com.example.AndroidPlugin",
                  "url": "https://example.org/android.dex",
                  "sha256": "${validSha("1")}"
                },
                {
                  "schema": 2,
                  "id": "com.example.cross.jvm",
                  "name": "Cross JVM Tool",
                  "platform": "jvm",
                  "version": "1.2.0",
                  "requiresApi": 2,
                  "entryClass": "com.example.CrossJvmPlugin",
                  "trustTier": "verified",
                  "description": "通过 platform=jvm 声明的桌面插件",
                  "url": "jars/cross-jvm.jar",
                  "sha256": "${validSha("2")}",
                  "size": 4096
                }
              ],
              "uiPlugins": [
                {
                  "schema": 2,
                  "id": "com.example.android.ui",
                  "type": "ui",
                  "name": "Android UI",
                  "version": "1.0.0",
                  "requiresApi": 15,
                  "entryClass": "com.example.AndroidUi",
                  "url": "https://example.org/ui.apk",
                  "sha256": "${validSha("3")}"
                }
              ],
              "desktopPlugins": [
                {
                  "id": "com.example.official.agenda",
                  "name": "官方日程同步",
                  "version": "2.1.0",
                  "requiresApi": 2,
                  "entryClass": "com.example.OfficialAgendaPlugin",
                  "trustTier": "official",
                  "description": "官方桌面日程扩展",
                  "author": "OH-MY-HITA",
                  "repo": "https://github.com/oh-my-hita/official-desktop",
                  "url": "https://example.org/official.jar",
                  "sha256": "${validSha("a")}",
                  "size": 12345,
                  "provides": ["hita.core.todo"]
                },
                {
                  "schema": 2,
                  "id": "com.example.community.notes",
                  "type": "jar",
                  "name": "社区笔记",
                  "version": "0.5.0",
                  "requiresApi": 1,
                  "entryClass": "com.example.CommunityNotesPlugin",
                  "trustTier": "community",
                  "url": "notes.jar",
                  "sha256": "${validSha("b")}"
                },
                {
                  "schema": 2,
                  "id": "com.example.malformed.badsha",
                  "type": "jar",
                  "name": "坏摘要条目",
                  "version": "1.0.0",
                  "entryClass": "com.example.Broken",
                  "url": "https://example.org/broken.jar",
                  "sha256": "not-a-valid-sha256"
                },
                "not-an-object"
              ]
            }
        """.trimIndent()

        val parsed = client.parseIndex(rawIndex, "https://registry.example.org/v2/index.json")

        assertEquals(3, parsed.plugins.size)
        assertEquals(2, parsed.skippedNonDesktopCount)
        assertEquals(2, parsed.parseWarnings.size)

        // 按信任层级排序：OFFICIAL -> VERIFIED -> COMMUNITY
        assertEquals(
            listOf(
                "com.example.official.agenda",
                "com.example.cross.jvm",
                "com.example.community.notes",
            ),
            parsed.plugins.map { it.id },
        )
        assertEquals(MarketTrustTier.OFFICIAL, parsed.plugins[0].trustTier)
        assertEquals(MarketTrustTier.VERIFIED, parsed.plugins[1].trustTier)
        assertEquals(MarketTrustTier.COMMUNITY, parsed.plugins[2].trustTier)

        // 相对地址按索引 URL 解析为绝对地址
        assertEquals("https://registry.example.org/v2/jars/cross-jvm.jar", parsed.plugins[1].artifact.url)
        assertEquals("https://registry.example.org/v2/notes.jar", parsed.plugins[2].artifact.url)
    }

    @Test
    fun rejectsMalformedRootIndexJson() {
        try {
            client.parseIndex("{not valid json", "https://example.org/index.json")
            fail("expected DesktopMarketException for invalid JSON")
        } catch (e: DesktopMarketException) {
            assertTrue(e.message!!.contains("JSON"))
        }

        try {
            client.parseIndex("[]", "https://example.org/index.json")
            fail("expected DesktopMarketException for array root")
        } catch (e: DesktopMarketException) {
            assertTrue(e.message!!.contains("JSON 对象"))
        }
    }

    @Test
    fun resolverBlocksFutureApiVersionAndPlansDependenciesAndReusesInstalled() {
        val rawIndex = """
            {
              "desktopPlugins": [
                {
                  "schema": 2,
                  "id": "com.example.future.api",
                  "type": "jar",
                  "name": "未来 API 插件",
                  "version": "1.0.0",
                  "requiresApi": ${DESKTOP_API_VERSION + 1},
                  "entryClass": "com.example.FuturePlugin",
                  "url": "https://example.org/future.jar",
                  "sha256": "${validSha("f")}"
                },
                {
                  "schema": 2,
                  "id": "com.example.core.provider",
                  "type": "jar",
                  "name": "数据提供者核心",
                  "version": "1.2.0",
                  "requiresApi": 2,
                  "entryClass": "com.example.CoreProvider",
                  "provides": ["hita.core.todo"],
                  "url": "https://example.org/core.jar",
                  "sha256": "${validSha("c")}"
                },
                {
                  "schema": 2,
                  "id": "com.example.ddl.consumer",
                  "type": "jar",
                  "name": "DDL 聚合面板",
                  "version": "1.0.0",
                  "requiresApi": 2,
                  "entryClass": "com.example.DdlConsumer",
                  "dependencies": [
                    {
                      "capability": "hita.core.todo",
                      "version": "^1.0.0",
                      "optional": false,
                      "reason": "需要待办数据源"
                    }
                  ],
                  "url": "https://example.org/consumer.jar",
                  "sha256": "${validSha("d")}"
                },
                {
                  "schema": 2,
                  "id": "com.example.missing.dep",
                  "type": "jar",
                  "name": "缺依赖插件",
                  "version": "1.0.0",
                  "requiresApi": 2,
                  "entryClass": "com.example.MissingDep",
                  "dependencies": [
                    {
                      "capability": "hita.core.eas",
                      "version": "^1.0.0",
                      "optional": false
                    }
                  ],
                  "url": "https://example.org/missing.jar",
                  "sha256": "${validSha("e")}"
                }
              ]
            }
        """.trimIndent()

        val index = client.parseIndex(rawIndex, "https://example.org/index.json")
        val byId = index.plugins.associateBy { it.id }

        // 1. requiresApi > DESKTOP_API_VERSION 被 :plugin-resolver 拦截
        val futurePreview = resolver.previewSingle(
            plugin = byId.getValue("com.example.future.api"),
            allPlugins = index.plugins,
            installedRecords = emptyList(),
        )
        assertFalse(futurePreview.hostCompatible)
        assertFalse(futurePreview.canInstall)
        assertNull(futurePreview.plan)
        assertTrue(futurePreview.errors.any { it.code == ResolutionErrorCode.HOST_API_TOO_LOW })
        assertTrue(futurePreview.errorSummaries.first().contains("API"))

        // 2. 依赖在索引中可用：拓扑序 [provider, consumer]
        val consumerPreview = resolver.previewSingle(
            plugin = byId.getValue("com.example.ddl.consumer"),
            allPlugins = index.plugins,
            installedRecords = emptyList(),
        )
        assertTrue(consumerPreview.hostCompatible)
        assertTrue(consumerPreview.canInstall)
        assertNotNull(consumerPreview.plan)
        assertEquals(
            listOf("com.example.core.provider", "com.example.ddl.consumer"),
            consumerPreview.plan!!.nodes.map { it.manifest.id.value },
        )
        assertEquals(listOf("com.example.core.provider"), consumerPreview.dependencyNodes.map { it.manifest.id.value })

        // 3. 依赖已安装在宿主中：复用本地 provider，仅安装 consumer
        val installedCore = InstalledRecord(
            id = PluginId("com.example.core.provider"),
            version = "1.2.0",
            type = PluginType.JAR,
            provides = setOf(CapabilityId("hita.core.todo")),
            enabled = true,
        )
        val consumerWithInstalledPreview = resolver.previewSingle(
            plugin = byId.getValue("com.example.ddl.consumer"),
            allPlugins = index.plugins,
            installedRecords = listOf(installedCore),
        )
        assertTrue(consumerWithInstalledPreview.canInstall)
        assertEquals(
            listOf("com.example.ddl.consumer"),
            consumerWithInstalledPreview.plan!!.nodes.map { it.manifest.id.value },
        )
        assertEquals(listOf("com.example.core.provider"), consumerWithInstalledPreview.reusedInstalledIds)

        // 4. 缺失必需 capability 被拦截
        val missingPreview = resolver.previewSingle(
            plugin = byId.getValue("com.example.missing.dep"),
            allPlugins = index.plugins,
            installedRecords = emptyList(),
        )
        assertFalse(missingPreview.canInstall)
        assertTrue(missingPreview.errors.any { it.code == ResolutionErrorCode.MISSING_CAPABILITY })
    }

    @Test
    fun mockHttpServerDownloadsVerifiesSha256HotLoadsV2PluginAndRejectsTamperedArtifacts() {
        val sampleJar = requireSamplePluginJar()
        val sampleBytes = sampleJar.readBytes()
        val sampleSha = JarPluginLoader.sha256(sampleJar)
        val tamperedBytes = sampleBytes.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        val port = server.address.port
        val baseUrl = "http://127.0.0.1:$port"

        val validIndexJson = """
            {
              "desktopPlugins": [
                {
                  "schema": 2,
                  "id": "com.stupidtree.hita.desktop.sample",
                  "type": "jar",
                  "name": "Sample Desktop Plugin",
                  "version": "2.0.0",
                  "requiresApi": 2,
                  "entryClass": "com.stupidtree.hita.desktop.sample.SampleDesktopPlugin",
                  "trustTier": "official",
                  "description": "示例桌面 v2 插件（含面板与今日待办）",
                  "url": "$baseUrl/jars/sample-desktop-plugin.jar",
                  "sha256": "$sampleSha",
                  "size": ${sampleBytes.size}
                },
                {
                  "schema": 2,
                  "id": "com.stupidtree.hita.desktop.tampered",
                  "type": "jar",
                  "name": "Tampered Plugin",
                  "version": "1.0.0",
                  "requiresApi": 2,
                  "entryClass": "com.stupidtree.hita.desktop.sample.SampleDesktopPlugin",
                  "trustTier": "community",
                  "url": "$baseUrl/jars/tampered.jar",
                  "sha256": "$sampleSha",
                  "size": ${tamperedBytes.size}
                }
              ]
            }
        """.trimIndent()

        server.createContext("/index.json") { exchange ->
            val payload = validIndexJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.createContext("/jars/sample-desktop-plugin.jar") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/java-archive")
            exchange.sendResponseHeaders(200, sampleBytes.size.toLong())
            exchange.responseBody.use { it.write(sampleBytes) }
        }
        server.createContext("/jars/tampered.jar") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/java-archive")
            exchange.sendResponseHeaders(200, tamperedBytes.size.toLong())
            exchange.responseBody.use { it.write(tamperedBytes) }
        }
        server.createContext("/missing.json") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()

        val pluginsDir = temp.newFolder("http-market-plugins")
        val host = DesktopPluginHost(pluginsDir, NoopLogger)
        try {
            // 1. 拉取索引并解析预览
            val index = client.fetchIndex("$baseUrl/index.json")
            assertEquals(2, index.plugins.size)
            val previews = resolver.previewAll(index, host.installedInfo())
            val samplePreview = previews.single { it.plugin.id == "com.stupidtree.hita.desktop.sample" }
            assertTrue(samplePreview.canInstall)
            assertEquals(MarketInstallStatus.NOT_INSTALLED, samplePreview.installStatus)

            // 2. 执行下载 + SHA-256 校验 + 热加载
            val progressLog = mutableListOf<String>()
            val outcome = client.installPlan(host, pluginsDir, samplePreview.plan!!) { progressLog += it }
            assertEquals(1, outcome.plugins.size)
            assertFalse(outcome.plugins.single().updated)
            assertTrue(progressLog.isNotEmpty())
            assertTrue(host.isInstalled("com.stupidtree.hita.desktop.sample"))
            assertTrue(host.panelEntries().any { it.entry.id == "sample.panel" })
            assertTrue(host.agendaItems().isNotEmpty())

            val stagingDir = File(pluginsDir, DesktopMarketClient.STAGING_DIR_NAME)
            assertTrue("staging dir should have no leftover temp jars", stagingDir.listFiles().orEmpty().isEmpty())

            // 3. 已安装后再次预览识别为 INSTALLED_SAME
            val afterInstallPreviews = resolver.previewAll(index, host.installedInfo())
            assertEquals(
                MarketInstallStatus.INSTALLED_SAME,
                afterInstallPreviews.single { it.plugin.id == "com.stupidtree.hita.desktop.sample" }.installStatus,
            )

            // 4. 下载被篡改的 JAR：SHA-256 校验失败、清理暂存文件、不影响已安装插件
            val tamperedPreview = afterInstallPreviews.single { it.plugin.id == "com.stupidtree.hita.desktop.tampered" }
            try {
                client.installPlan(host, pluginsDir, tamperedPreview.plan!!)
                fail("expected SHA-256 mismatch failure")
            } catch (e: DesktopMarketException) {
                assertTrue(e.message!!.contains("SHA-256"))
            }
            assertTrue("staging dir must be cleaned up on mismatch", stagingDir.listFiles().orEmpty().isEmpty())
            assertFalse(host.isInstalled("com.stupidtree.hita.desktop.tampered"))
            assertTrue("existing installed plugin must stay intact", host.isInstalled("com.stupidtree.hita.desktop.sample"))

            // 5. HTTP 404 错误清晰提示，不影响已安装插件
            try {
                client.fetchIndex("$baseUrl/missing.json")
                fail("expected HTTP 404 DesktopMarketException")
            } catch (e: DesktopMarketException) {
                assertTrue(e.message!!.contains("404"))
            }
            assertTrue(host.isInstalled("com.stupidtree.hita.desktop.sample"))

            // 6. 覆盖/更新已安装插件流程验证
            val updateOutcome = client.installPlan(host, pluginsDir, samplePreview.plan!!)
            assertTrue(updateOutcome.plugins.single().updated)
            assertTrue(host.isInstalled("com.stupidtree.hita.desktop.sample"))
            assertTrue(stagingDir.listFiles().orEmpty().isEmpty())
        } finally {
            host.close()
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test
    fun fileUriLocalFixtureSupportsOfflineFetchAndInstall() {
        val sampleJar = requireSamplePluginJar()
        val fixtureDir = temp.newFolder("local-fixture")
        val copiedJar = File(fixtureDir, "sample-desktop-plugin.jar")
        sampleJar.copyTo(copiedJar, overwrite = true)
        val sha = JarPluginLoader.sha256(copiedJar)

        val indexFile = File(fixtureDir, "index.json")
        indexFile.writeText(
            """
            {
              "desktopPlugins": [
                {
                  "schema": 2,
                  "id": "com.stupidtree.hita.desktop.sample",
                  "type": "jar",
                  "name": "Local Fixture Sample",
                  "version": "2.0.0",
                  "requiresApi": 2,
                  "entryClass": "com.stupidtree.hita.desktop.sample.SampleDesktopPlugin",
                  "trustTier": "verified",
                  "url": "sample-desktop-plugin.jar",
                  "sha256": "$sha",
                  "size": ${copiedJar.length()}
                }
              ]
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val pluginsDir = temp.newFolder("file-uri-plugins")
        val host = DesktopPluginHost(pluginsDir, NoopLogger)
        try {
            val fetched = client.fetchIndex(indexFile.toURI().toString())
            assertEquals(1, fetched.plugins.size)
            val preview = resolver.previewAll(fetched, host.installedInfo()).single()
            assertTrue(preview.canInstall)

            client.installPlan(host, pluginsDir, preview.plan!!)
            assertTrue(host.isInstalled("com.stupidtree.hita.desktop.sample"))
        } finally {
            host.close()
        }
    }

    @Test
    fun desktopMarketViewRendersOffscreenInLightAndDarkThemesAcrossStates() {
        val rawIndex = """
            {
              "plugins": [
                {
                  "schema": 2,
                  "id": "com.example.android.only",
                  "type": "dex",
                  "version": "1.0.0",
                  "requiresApi": 15,
                  "entryClass": "com.example.AndroidOnly",
                  "url": "https://example.org/a.dex",
                  "sha256": "${validSha("1")}"
                }
              ],
              "desktopPlugins": [
                {
                  "schema": 2,
                  "id": "com.example.official.sample",
                  "type": "jar",
                  "name": "官方桌面工具",
                  "version": "2.0.0",
                  "requiresApi": 2,
                  "entryClass": "com.example.OfficialSample",
                  "trustTier": "official",
                  "description": "兼容当前 Desktop API 的示例插件",
                  "author": "OH-MY-HITA",
                  "url": "https://example.org/official.jar",
                  "sha256": "${validSha("a")}",
                  "size": 20480
                },
                {
                  "schema": 2,
                  "id": "com.example.community.future",
                  "type": "jar",
                  "name": "社区前沿插件",
                  "version": "3.0.0",
                  "requiresApi": ${DESKTOP_API_VERSION + 1},
                  "entryClass": "com.example.CommunityFuture",
                  "trustTier": "community",
                  "description": "需要更高版本桌面宿主 API",
                  "url": "https://example.org/future.jar",
                  "sha256": "${validSha("b")}"
                }
              ]
            }
        """.trimIndent()
        val populatedIndex = client.parseIndex(rawIndex, "https://example.org/index.json")
        val previews = resolver.previewAll(populatedIndex, emptyList())
        val emptyIndex = client.parseIndex("""{"desktopPlugins": [], "uiPlugins": [{}]}""", "https://example.org/empty.json")

        val states = listOf(
            Triple(DesktopMarketUiState(index = populatedIndex), previews, false),
            Triple(DesktopMarketUiState(index = emptyIndex), emptyList(), false),
            Triple(DesktopMarketUiState(error = "拉取索引超时", index = null), emptyList(), true),
            Triple(
                DesktopMarketUiState(
                    index = populatedIndex,
                    installError = "请求失败（HTTP 502）：https://github.com/example/plugin.jar",
                ),
                previews,
                false,
            ),
        )

        for (mode in DesktopThemeMode.entries) {
            for ((uiState, list, custom) in states) {
                val scene = ImageComposeScene(width = 900, height = 640) {
                    DesktopTheme(mode) {
                        DesktopMarketContent(
                            state = uiState,
                            previews = list,
                            isCustomSource = custom,
                            onUrlInputChanged = {},
                            onRefresh = {},
                            onResetDefault = {},
                            onPickLocalIndex = {},
                            onSwitchToInstalled = {},
                            onRequestInstall = {},
                            onDismissInstallError = {},
                        )
                    }
                }
                try {
                    assertNotNull(scene.render())
                } finally {
                    scene.close()
                }
            }
        }
    }

    @Test
    fun marketClientUsesExpandedNetworkTimeouts() {
        assertEquals(15_000, DesktopMarketClient.DEFAULT_CONNECT_TIMEOUT_MS)
        assertEquals(60_000, DesktopMarketClient.DEFAULT_READ_TIMEOUT_MS)
    }

    @Test
    fun diagnosticLoggerWritesThreadSafelyToDesktopLogOnAllPlatforms() {
        val xdgRoot = temp.newFolder("xdg-logs")
        val winLog = resolveDesktopLogFile(
            osName = "Windows 11",
            env = mapOf("XDG_DATA_HOME" to xdgRoot.absolutePath),
            userHome = temp.root.absolutePath,
        )
        assertNotNull(winLog)
        assertEquals("desktop.log", winLog!!.name)
        assertTrue(winLog.absolutePath.startsWith(xdgRoot.absolutePath))

        val fallbackWinLog = resolveDesktopLogFile(
            osName = "Windows 11",
            env = mapOf("LOCALAPPDATA" to xdgRoot.absolutePath),
            userHome = temp.root.absolutePath,
        )
        assertNotNull(fallbackWinLog)
        assertTrue(fallbackWinLog!!.absolutePath.contains("oh-my-hita"))

        val logger = DesktopFileAndConsoleLogger(winLog)
        logger.resetSession("START version=test")
        val threads = (1..4).map { worker ->
            Thread {
                repeat(10) { idx ->
                    logger.info("worker=$worker item=$idx")
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }
        logger.error("boom", IllegalStateException("root-cause-trace"))

        val content = winLog.readText(Charsets.UTF_8)
        assertTrue(content.contains("START version=test"))
        assertTrue(content.contains("INFO  worker=4 item=9"))
        assertTrue(content.contains("ERROR boom"))
        assertTrue(content.contains("IllegalStateException: root-cause-trace"))
    }

    @Test
    fun smokeMarketInstallsAllCompatiblePluginsAndReportsFailures() {
        val jar = requireSamplePluginJar()
        val serverDir = temp.newFolder("smoke-market-repo")
        val copiedJar = File(serverDir, "sample-desktop-plugin.jar")
        jar.copyTo(copiedJar, overwrite = true)
        val sha = MessageDigest.getInstance("SHA-256")
            .digest(copiedJar.readBytes())
            .joinToString("") { "%02x".format(it) }

        val indexFile = File(serverDir, "index.json")
        indexFile.writeText(
            """
            {
              "desktopPlugins": [
                {
                  "schema": 2,
                  "id": "com.stupidtree.hita.desktop.sample",
                  "type": "jar",
                  "name": "示例桌面插件",
                  "version": "1.0.0",
                  "requiresApi": 2,
                  "entryClass": "com.stupidtree.hita.desktop.sample.SampleDesktopPlugin",
                  "trustTier": "official",
                  "url": "sample-desktop-plugin.jar",
                  "sha256": "$sha",
                  "size": ${copiedJar.length()}
                },
                {
                  "schema": 2,
                  "id": "com.example.future.incompatible",
                  "type": "jar",
                  "name": "未来 API 插件",
                  "version": "9.0.0",
                  "requiresApi": ${DESKTOP_API_VERSION + 10},
                  "entryClass": "com.example.Future",
                  "trustTier": "official",
                  "url": "sample-desktop-plugin.jar",
                  "sha256": "$sha"
                }
              ]
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val logFile = File(temp.newFolder("smoke-logs"), "desktop.log")
        val logger = DesktopFileAndConsoleLogger(logFile).apply { resetSession("START smoke-test") }
        val pluginsDir = temp.newFolder("smoke-market-plugins")
        val host = DesktopPluginHost(pluginsDir, logger)
        val outputs = mutableListOf<String>()
        try {
            val ok = runSmokeMarket(
                host = host,
                pluginsDir = pluginsDir,
                indexUrl = indexFile.toURI().toString(),
                logger = logger,
                out = { outputs += it },
            )
            assertTrue("expected compatible smoke-market run to succeed", ok)
            assertTrue(host.isInstalled("com.stupidtree.hita.desktop.sample"))
            assertFalse(host.isInstalled("com.example.future.incompatible"))
            assertTrue(outputs.any { it.startsWith("SMOKE_MARKET_OK id=com.stupidtree.hita.desktop.sample") })

            val missingOutputs = mutableListOf<String>()
            val missingOk = runSmokeMarket(
                host = host,
                pluginsDir = pluginsDir,
                indexUrl = indexFile.toURI().toString(),
                targetPluginId = "com.example.does.not.exist",
                logger = logger,
                out = { missingOutputs += it },
            )
            assertFalse(missingOk)
            assertTrue(missingOutputs.any { it.startsWith("SMOKE_MARKET_FAIL id=com.example.does.not.exist") })

            val logText = logFile.readText(Charsets.UTF_8)
            assertTrue(logText.contains("SMOKE_MARKET_OK id=com.stupidtree.hita.desktop.sample"))
            assertTrue(logText.contains("SMOKE_MARKET_FAIL id=com.example.does.not.exist"))
        } finally {
            host.close()
        }
    }

    private fun requireSamplePluginJar(): File {
        val path = requireNotNull(System.getProperty("samplePluginJar")) {
            "samplePluginJar system property is not set"
        }
        return File(path).also { assertTrue("sample JAR must exist: $path", it.isFile) }
    }

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
