package com.stupidtree.hita.desktop.hiagent

import com.google.gson.JsonParser
import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.host.DesktopPluginHost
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
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class HiAgentPluginTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun directExecutor() = object : AbstractExecutorService() {
        override fun shutdown() {}
        override fun shutdownNow(): List<Runnable> = emptyList()
        override fun isShutdown(): Boolean = false
        override fun isTerminated(): Boolean = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) = command.run()
    }

    private fun recordingLogger(lines: MutableList<String>) = object : DesktopLogger {
        override fun info(message: String) {
            lines += "INFO:$message"
        }

        override fun warn(message: String, error: Throwable?) {
            lines += "WARN:$message"
        }

        override fun error(message: String, error: Throwable?) {
            lines += "ERROR:$message"
        }
    }

    @Test
    fun csrfHandshakeBadCsrfDetectionPlazaChatGatewayRedactionAndCasLoginFlow() {
        val logLines = CopyOnWriteArrayList<String>()
        val openedUrls = CopyOnWriteArrayList<String>()

        val csrfSecret = "example-csrf-secret-value" // pii-ok: synthetic fixture
        val initialCsrfToken = "example-csrf-token-001" // pii-ok: synthetic fixture
        val rotatedCsrfToken = "example-csrf-token-002" // pii-ok: synthetic fixture
        val sessionCookieValue = "example-hiagent-session-cookie" // pii-ok: synthetic fixture
        val syntheticJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJleGFtcGxlIn0.sig123456" // pii-ok: synthetic fixture

        val activeCsrf = AtomicInteger(1)
        val forceCsrfFailure = AtomicBoolean(false)
        val forceExpired = AtomicBoolean(false)
        val sseMode = AtomicBoolean(false)
        val rootHits = AtomicInteger(0)
        val createdConversationCount = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            fun writeJson(ex: HttpExchange, json: String, status: Int = 200) {
                val bytes = json.toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
                ex.sendResponseHeaders(status, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }

            fun writeSse(ex: HttpExchange, sseBody: String) {
                val bytes = sseBody.toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }

            fun parseCookies(ex: HttpExchange): Map<String, String> {
                val raw = ex.requestHeaders.getFirst("Cookie").orEmpty()
                val out = LinkedHashMap<String, String>()
                for (seg in raw.split(';')) {
                    val idx = seg.indexOf('=')
                    if (idx > 0) {
                        out[seg.substring(0, idx).trim()] = seg.substring(idx + 1).trim()
                    }
                }
                return out
            }

            fun currentExpectedCsrf(): String =
                if (activeCsrf.get() == 1) initialCsrfToken else rotatedCsrfToken

            fun requireCsrfAndSession(ex: HttpExchange): Boolean {
                val region = ex.requestHeaders.getFirst("x-top-region")
                val lang = ex.requestHeaders.getFirst("accept-language")
                assertEquals("cn-north-1", region)
                assertEquals("zh", lang)

                val cookies = parseCookies(ex)
                val headerCsrf = ex.requestHeaders.getFirst("x-csrf-token").orEmpty()
                val expectedCsrf = currentExpectedCsrf()
                if (forceCsrfFailure.get() ||
                    headerCsrf.isBlank() ||
                    cookies["_csrf"] != csrfSecret ||
                    cookies["x-csrf-token"] != headerCsrf ||
                    headerCsrf != expectedCsrf
                ) {
                    writeJson(ex, """{"code":"EBADCSRFTOKEN","message":"invalid csrf token"}""", status = 403)
                    return false
                }
                if (forceExpired.get() || cookies["hia_sid"] != sessionCookieValue) {
                    writeJson(
                        ex,
                        """{"ResponseMetadata":{"Error":{"Code":"Unauthorized","Message":"session expired"}}}""",
                        status = 401,
                    )
                    return false
                }
                return true
            }

            server.createContext("/") { ex ->
                val path = ex.requestURI.path
                when (path) {
                    "/" -> {
                        rootHits.incrementAndGet()
                        val token = currentExpectedCsrf()
                        ex.responseHeaders.add("Set-Cookie", "_csrf=$csrfSecret; Path=/; HttpOnly")
                        ex.responseHeaders.add("Set-Cookie", "x-csrf-token=$token; Path=/")
                        val html = "<!doctype html><html><body>HiAgent</body></html>".toByteArray(Charsets.UTF_8)
                        ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                        ex.sendResponseHeaders(200, html.size.toLong())
                        ex.responseBody.use { it.write(html) }
                    }

                    "/api/auth/checkLogin" -> {
                        if (!requireCsrfAndSession(ex)) return@createContext
                        writeJson(ex, """{"ResponseMetadata":{},"Result":{"UserName":"2026000001"}}""")
                    }

                    "/api/iam" -> {
                        if (!requireCsrfAndSession(ex)) return@createContext
                        val query = ex.requestURI.rawQuery.orEmpty()
                        assertTrue(query.contains("Action=GetSelfInfo"))
                        assertTrue(query.contains("Version=2024-12-25"))
                        writeJson(
                            ex,
                            """
                            {
                              "ResponseMetadata":{"RequestId":"req-iam-1","Action":"GetSelfInfo","Version":"2024-12-25","Service":"iam","Region":"cn-north-1"},
                              "Result":{
                                "User":{
                                  "ID":"user-example-0001",
                                  "TenantID":"1000000000",
                                  "TenantName":"dev",
                                  "UserName":"2026000001",
                                  "DisplayName":"示例同学",
                                  "Source":"CAS",
                                  "Status":1,
                                  "RoleName":"TenantVisitor"
                                }
                              }
                            }
                            """.trimIndent(),
                        )
                    }

                    "/api/app" -> {
                        if (!requireCsrfAndSession(ex)) return@createContext
                        val query = ex.requestURI.rawQuery.orEmpty()
                        val bodyStr = ex.requestBody.bufferedReader(Charsets.UTF_8).readText()
                        val bodyJson = JsonParser.parseString(bodyStr.ifBlank { "{}" }).asJsonObject
                        when {
                            query.contains("Action=ListAppCenterCategory") -> {
                                writeJson(
                                    ex,
                                    """
                                    {
                                      "ResponseMetadata":{"Action":"ListAppCenterCategory","Version":"2023-08-01"},
                                      "Result":{
                                        "Categories":[
                                          {"CategoryCode":"ywwd","CategoryName":"专项业务智能体"},
                                          {"CategoryCode":"jxfw","CategoryName":"教学服务智能体"},
                                          {"CategoryCode":"jgfw","CategoryName":"机构智能体"},
                                          {"CategoryCode":"test","CategoryName":"其他类别"}
                                        ]
                                      }
                                    }
                                    """.trimIndent(),
                                )
                            }

                            query.contains("Action=ListAppCenter") -> {
                                val filter = bodyJson.getAsJsonObject("Filter")
                                val catFilter = filter?.get("CategoryCode")?.asString
                                val searchFilter = filter?.get("Search")?.asString
                                val allItems = listOf(
                                    """
                                    {
                                      "AppID":"app-example-001",
                                      "AuthType":"Private",
                                      "Name":"校园信息化示例助手",
                                      "AppType":"Chat",
                                      "Description":"提供校园信息化与网络服务答疑",
                                      "CategoryList":[{"CategoryCode":"jgfw","CategoryName":"机构智能体"}],
                                      "ModelID":"model-1",
                                      "ModelName":"Doubao-Seed-2-0-mini",
                                      "IsFavorite":false,
                                      "WorkspaceID":"ws-1",
                                      "AgentMode":"Single",
                                      "UseCount":59,
                                      "ChatCount":129
                                    }
                                    """.trimIndent(),
                                    """
                                    {
                                      "AppID":"app-example-002",
                                      "AuthType":"Private",
                                      "Name":"学术论文与编程助手",
                                      "AppType":"Chat",
                                      "Description":"基于 DeepSeek-V3-2 的科研助手",
                                      "CategoryList":[{"CategoryCode":"ywwd","CategoryName":"专项业务智能体"}],
                                      "ModelID":"model-2",
                                      "ModelName":"DeepSeek-V3-2",
                                      "IsFavorite":true,
                                      "WorkspaceID":"ws-2",
                                      "AgentMode":"Single",
                                      "UseCount":88,
                                      "ChatCount":210
                                    }
                                    """.trimIndent(),
                                    """
                                    {
                                      "AppID":"app-example-003",
                                      "AuthType":"Private",
                                      "Name":"课程答疑助教",
                                      "AppType":"Chat",
                                      "Description":"教学服务专用智能体",
                                      "CategoryList":[{"CategoryCode":"jxfw","CategoryName":"教学服务智能体"}],
                                      "ModelID":"model-3",
                                      "ModelName":"Doubao-1-5-pro-32k",
                                      "IsFavorite":false,
                                      "WorkspaceID":"ws-3",
                                      "AgentMode":"Single",
                                      "UseCount":33,
                                      "ChatCount":64
                                    }
                                    """.trimIndent(),
                                )
                                val filtered = allItems.filter { raw ->
                                    val obj = JsonParser.parseString(raw).asJsonObject
                                    val catOk = catFilter.isNullOrBlank() ||
                                        obj.getAsJsonArray("CategoryList")
                                            .any { it.asJsonObject.get("CategoryCode").asString == catFilter }
                                    val searchOk = searchFilter.isNullOrBlank() ||
                                        obj.get("Name").asString.contains(searchFilter, ignoreCase = true) ||
                                        obj.get("ModelName").asString.contains(searchFilter, ignoreCase = true)
                                    catOk && searchOk
                                }
                                writeJson(
                                    ex,
                                    """{"ResponseMetadata":{"Action":"ListAppCenter","Version":"2023-08-01"},"Result":{"Total":${filtered.size},"Items":[${filtered.joinToString(",")}]}}""",
                                )
                            }

                            query.contains("Action=GetAppCenterDetail") -> {
                                val appId = bodyJson.get("AppID").asString
                                val model = when (appId) {
                                    "app-example-002" -> "DeepSeek-V3-2"
                                    "app-example-003" -> "Doubao-1-5-pro-32k"
                                    else -> "Doubao-Seed-2-0-mini"
                                }
                                writeJson(
                                    ex,
                                    """
                                    {
                                      "ResponseMetadata":{"Action":"GetAppCenterDetail","Version":"2023-08-01"},
                                      "Result":{
                                        "AgentMode":"Single",
                                        "AppWorkspaceID":"ws-1",
                                        "AppType":"Chat",
                                        "ChatConfigInfo":{
                                          "AppID":"$appId",
                                          "Name":"示例智能体-$appId",
                                          "OpenMessage":"你好，欢迎使用校内免费 AI 算力。",
                                          "OpenQuery":["如何办理校园卡？","如何连接校园网？"],
                                          "SuggestEnabled":true,
                                          "ModelName":"$model",
                                          "AppKey":"appkey-example-001",
                                          "HTTPRunnable":true,
                                          "APIRunnable":true,
                                          "WebsdkRunnable":true,
                                          "MCPRunnable":false
                                        }
                                      }
                                    }
                                    """.trimIndent(),
                                )
                            }

                            query.contains("Action=GetAppCenterLastConversation") -> {
                                val appId = bodyJson.get("AppID").asString
                                writeJson(
                                    ex,
                                    """{"ResponseMetadata":{"Action":"GetAppCenterLastConversation"},"Result":{"Inputs":null,"Messages":[],"AppInfo":{"AppID":"$appId"}}}""",
                                )
                            }

                            query.contains("Action=CreateConversation") -> {
                                val count = createdConversationCount.incrementAndGet()
                                writeJson(
                                    ex,
                                    """{"ResponseMetadata":{"Action":"CreateConversation"},"Result":{"AppConversationID":"conv-example-$count"}}""",
                                )
                            }

                            query.contains("Action=ChatQueryInAppCenter") -> {
                                val convId = bodyJson.get("AppConversationID").asString
                                val q = bodyJson.get("Query").asString
                                if (sseMode.get()) {
                                    writeSse(
                                        ex,
                                        """
                                        data: {"Result":{"AppConversationID":"$convId","Answer":"流式回复："}}
                                        data: {"Result":{"AppConversationID":"$convId","Answer":"已收到「$q」","SuggestedQuestions":["继续追问"]}}
                                        data: [DONE]
                                        """.trimIndent(),
                                    )
                                } else {
                                    writeJson(
                                        ex,
                                        """
                                        {
                                          "ResponseMetadata":{"Action":"ChatQueryInAppCenter"},
                                          "Result":{
                                            "AppConversationID":"$convId",
                                            "Answer":"回复：$q（校内算力回答）",
                                            "SuggestedQuestions":["查看更多校园指南"]
                                          }
                                        }
                                        """.trimIndent(),
                                    )
                                }
                            }

                            else -> writeJson(ex, """{"ResponseMetadata":{"Error":{"Code":"UnknownAction","Message":"unsupported"}}}""", status = 400)
                        }
                    }

                    "/api/bypass/app/aigw/v1/token" -> {
                        if (!requireCsrfAndSession(ex)) return@createContext
                        assertTrue(ex.requestURI.rawQuery.orEmpty().contains("provider=volc"))
                        writeJson(ex, """{"Token":"$syntheticJwt"}""")
                    }

                    else -> writeJson(ex, """{"message":"not found"}""", status = 404)
                }
            }
            server.start()
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = HiAgentClient(
                baseUrl = baseUrl,
                extraAllowedHosts = setOf("127.0.0.1"),
            )

            // 1. 直接验证 CSRF 预取与 EBADCSRFTOKEN 403 检测
            val csrfBundle = client.prefetchCsrf(baseUrl, mapOf("hia_sid" to sessionCookieValue))
            assertEquals(initialCsrfToken, csrfBundle.csrfToken)
            assertEquals(csrfSecret, csrfBundle.cookies["_csrf"])
            assertFalse(csrfBundle.toString().contains(initialCsrfToken))
            assertFalse(csrfBundle.toString().contains(csrfSecret))

            val badSession = HiAgentSession(
                baseUrl = baseUrl,
                cookies = mapOf("_csrf" to csrfSecret, "x-csrf-token" to "wrong-token", "hia_sid" to sessionCookieValue),
                csrfToken = "wrong-token",
            )
            try {
                client.fetchSelfInfo(badSession)
                fail("Expected CsrfInvalid on EBADCSRFTOKEN 403")
            } catch (expected: HiAgentClient.HiAgentException.CsrfInvalid) {
                assertTrue(expected.message.orEmpty().contains("EBADCSRFTOKEN"))
            }

            // 2. 验证 shared CAS 登录请求与控制器端到端流程
            val capturedRequests = CopyOnWriteArrayList<DesktopWebLoginRequest>()
            val fakeWebLogin = object : DesktopWebLoginService {
                override val available: Boolean = true
                override val browserName: String = "Microsoft Edge"
                override val hasSharedProfile: Boolean = true
                override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
                    capturedRequests += request
                    return DesktopWebLoginResult.Completed(
                        cookies = mapOf(
                            "hia_sid" to sessionCookieValue,
                            "x-csrf-token" to initialCsrfToken,
                            "_csrf" to csrfSecret,
                        ),
                        finalUrl = "https://agent.hit.edu.cn/product/llm",
                    )
                }
            }

            val filesDir = temp.newFolder("hiagent-files")
            val store = HiAgentSessionStore(filesDir, extraAllowedHosts = setOf("127.0.0.1"))
            val ctrl = HiAgentController(
                client = client,
                sessionStore = store,
                logger = recordingLogger(logLines),
                webLoginService = fakeWebLogin,
                baseUrl = baseUrl,
                browserOpener = { url ->
                    openedUrls += url
                    Result.success(Unit)
                },
                executor = directExecutor(),
            )

            try {
                assertTrue(ctrl.webLoginAvailable)
                assertEquals("Microsoft Edge", ctrl.webLoginBrowserName)

                // 执行一键 CAS 登录
                ctrl.openAutoLogin()
                val req = capturedRequests.single()
                assertTrue(req.preferSilentCasReuse)
                assertEquals(setOf("agent.hit.edu.cn"), req.targetHosts)
                assertEquals(setOf("/product/llm"), req.targetPathPrefixes)
                assertEquals(setOf("agent.hit.edu.cn"), req.cookieDomains)
                assertEquals(setOf("x-csrf-token"), req.requiredCookieNames)
                assertTrue(req.allowedCookieNames.isEmpty())

                val stateAfterLogin = ctrl.currentState()
                assertTrue(stateAfterLogin.loggedIn)
                assertTrue(stateAfterLogin.csrfReady)
                assertFalse(stateAfterLogin.sessionExpired)
                assertEquals("TenantVisitor", stateAfterLogin.userInfo?.roleName)
                assertEquals("1000000000", stateAfterLogin.userInfo?.tenantId)
                assertEquals("dev", stateAfterLogin.userInfo?.tenantName)
                assertEquals(4, stateAfterLogin.categories.size)
                assertEquals(3, stateAfterLogin.agents.size)
                assertEquals("app-example-001", stateAfterLogin.selectedAgent?.appId)
                assertEquals(listOf("如何办理校园卡？", "如何连接校园网？"), stateAfterLogin.suggestedFollowUps)
                assertEquals("你好，欢迎使用校内免费 AI 算力。", stateAfterLogin.messages.firstOrNull()?.content)

                // 3. 分类筛选与搜索
                ctrl.selectCategory("ywwd")
                assertEquals(1, ctrl.currentState().agents.size)
                assertEquals("DeepSeek-V3-2", ctrl.currentState().agents.single().modelName)

                ctrl.selectCategory(null)
                ctrl.searchAgents("Doubao-1-5-pro-32k")
                assertEquals(1, ctrl.currentState().agents.size)
                assertEquals("app-example-003", ctrl.currentState().agents.single().appId)

                // 4. 切换智能体 & 新建会话 & JSON + SSE 对话
                ctrl.selectCategory(null)
                ctrl.searchAgents("")
                ctrl.selectAgent("app-example-002")
                assertEquals("DeepSeek-V3-2", ctrl.currentState().selectedAgentDetail?.modelName)

                ctrl.sendChatMessage("请帮我总结这篇论文")
                assertEquals("conv-example-1", ctrl.currentState().activeConversationId)
                assertTrue(ctrl.currentState().messages.any { it.content.contains("回复：请帮我总结这篇论文") })

                sseMode.set(true)
                ctrl.startNewConversation()
                assertEquals("conv-example-2", ctrl.currentState().activeConversationId)
                ctrl.sendChatMessage("继续补充实验部分")
                assertTrue(ctrl.currentState().messages.any { it.content == "流式回复：已收到「继续补充实验部分」" })

                // 5. CSRF 轮转后自动通过 GET / 恢复
                activeCsrf.set(2)
                val beforeRootHits = rootHits.get()
                ctrl.refreshPlaza()
                assertTrue(rootHits.get() > beforeRootHits)
                assertTrue(ctrl.currentState().csrfReady)
                assertNull(ctrl.currentState().errorMessage)

                // 6. AIGW JWT 签发与严格脱敏检查
                ctrl.refreshGatewayToken()
                val gwToken = ctrl.currentState().gatewayToken
                assertNotNull(gwToken)
                assertEquals("volc", gwToken?.provider)
                assertFalse(gwToken.toString().contains(syntheticJwt))
                assertTrue(gwToken?.maskedPreview().orEmpty().contains("••••••"))
                assertFalse(ctrl.currentState().gatewayTokenRevealed)

                val svc = ctrl.gatewayService
                assertTrue(svc.isAuthenticated())
                assertTrue(svc.maskedTokenPreview().contains("••••••"))
                assertEquals("$baseUrl/api/bypass/app/aigw/v1", svc.gatewayEndpointUrl())
                val fetchedViaSvc = svc.requestGatewayToken(appKey = "", forceRefresh = false)
                assertTrue(fetchedViaSvc.isSuccess)
                assertFalse(fetchedViaSvc.getOrThrow().toString().contains(syntheticJwt))

                // 确保磁盘会话与日志中均不泄露 JWT / Cookie / CSRF 明文
                val persisted = store.load()
                assertNotNull(persisted)
                assertFalse(persisted.toString().contains(sessionCookieValue))
                assertFalse(persisted.toString().contains(rotatedCsrfToken))
                assertFalse(store.toString().contains(sessionCookieValue))
                val sessionJsonText = store.sessionFilePath().readText(Charsets.UTF_8)
                assertFalse(sessionJsonText.contains(syntheticJwt))
                assertTrue(logLines.none { line ->
                    syntheticJwt in line || sessionCookieValue in line || initialCsrfToken in line || rotatedCsrfToken in line
                })

                // 7. 持续 EBADCSRFTOKEN 403 时显式报错
                forceCsrfFailure.set(true)
                ctrl.refreshGatewayToken()
                assertFalse(ctrl.currentState().csrfReady)
                assertTrue(ctrl.currentState().errorMessage.orEmpty().contains("EBADCSRFTOKEN"))
                forceCsrfFailure.set(false)

                // 8. 401 会话过期判定与手动凭据兜底
                forceExpired.set(true)
                ctrl.refreshPlaza()
                assertTrue(ctrl.currentState().sessionExpired)

                forceExpired.set(false)
                ctrl.submitManualCredentials("Cookie: hia_sid=$sessionCookieValue")
                assertFalse(ctrl.currentState().sessionExpired)
                assertTrue(ctrl.currentState().loggedIn)
                assertTrue(ctrl.currentState().csrfReady)

                // 9. 打开网页广场 & 退出清理
                ctrl.openHiAgentWeb()
                assertEquals(HiAgentClient.WEB_PLAZA_URL, openedUrls.last())

                ctrl.logout()
                assertFalse(ctrl.currentState().loggedIn)
                assertNull(ctrl.currentState().gatewayToken)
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
        val jarPath = System.getProperty("hiAgentPluginJar")
        assertNotNull(jarPath)
        val jarFile = File(jarPath)
        assertTrue(jarFile.isFile)
        val pluginsDir = temp.newFolder("plugins")
        DesktopPluginHost(pluginsDir).use { host ->
            val plugin = host.installFromJar(jarFile)
            assertEquals(HiAgentDesktopPlugin.PLUGIN_ID, plugin.id)
            assertEquals("hiagent-v2", host.service(HiAgentDesktopPlugin.CAPABILITY_SERVICE_KEY))
            val gatewayKey = ServiceKey<Any>(HiAgentDesktopPlugin.GATEWAY_SERVICE_KEY.name)
            val gatewaySvc = host.service(gatewayKey)
            assertNotNull(gatewaySvc)
            assertEquals(false, gatewaySvc!!.javaClass.getMethod("isAuthenticated").invoke(gatewaySvc))
            assertEquals(
                "https://agent.hit.edu.cn/api/bypass/app/aigw/v1",
                gatewaySvc.javaClass.getMethod("gatewayEndpointUrl").invoke(gatewaySvc),
            )

            val navEntry = host.navEntries().firstOrNull { it.id == HiAgentDesktopPlugin.NAV_ID }
            assertNotNull(navEntry)
            assertEquals(300, navEntry?.order)

            val panelEntry = host.panelEntries().firstOrNull { it.entry.id == HiAgentDesktopPlugin.PANEL_ID }
            assertNotNull(panelEntry)
            assertEquals(300, panelEntry?.entry?.order)

            assertTrue(host.uninstall(plugin.id))
            assertFalse(host.isInstalled(plugin.id))
            assertNull(host.service(HiAgentDesktopPlugin.CAPABILITY_SERVICE_KEY))
            assertNull(host.service(gatewayKey))
        }
    }
}
