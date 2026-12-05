package com.stupidtree.hita.desktop.hiagent

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 哈尔滨工业大学智能体开发平台（`https://agent.hit.edu.cn` / HiAgent）纯 JVM 协议客户端。
 *
 * 覆盖：
 * - 双重提交 CSRF 握手（`GET /` 获取 `_csrf` 与 `x-csrf-token` Cookie，并在 `/api/...` 请求头携带
 *   `x-csrf-token`、`x-top-region: cn-north-1`、`accept-language: zh`）；
 * - 登录态探测（`GET /api/auth/checkLogin`）、CAS SSO 跳转（`POST /api/auth/login`）与用户信息
 *   （`POST /api/iam?Action=GetSelfInfo&Version=2024-12-25`）；
 * - 校内智能体广场分类、列表、详情、会话恢复、新建会话与对话接口（`/api/app?Action=...&Version=2023-08-01`）；
 * - 火山 AI Gateway 短期 JWT 签发（`POST /api/bypass/app/aigw/v1/token?provider=volc`）。
 */
class HiAgentClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(25),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson = Gson()

    sealed class HiAgentException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
        class SessionExpired(message: String) : HiAgentException(message)
        class CsrfInvalid(message: String) : HiAgentException(message)
        class Protocol(message: String) : HiAgentException(message)
        class Network(message: String, cause: Throwable? = null) : HiAgentException(message, cause)
    }

    /**
     * 请求 `GET /` 预取 `_csrf` 与 `x-csrf-token` Cookie（同时保留服务端附加的其它会话 Cookie）。
     */
    fun prefetchCsrf(
        targetBaseUrl: String = baseUrl,
        existingCookies: Map<String, String> = emptyMap(),
    ): HiAgentCsrfBundle {
        val base = validateAllowedBaseUrl(targetBaseUrl, extraAllowedHosts)
        val mergedCookies = LinkedHashMap(existingCookies)
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("$base/"))
            .timeout(requestTimeout)
            .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            .header("accept-language", HEADER_ACCEPT_LANGUAGE)
            .GET()
        serializeCookies(mergedCookies).takeIf { it.isNotEmpty() }?.let {
            builder.header("Cookie", it)
        }
        val resp = send(builder.build())
        if (resp.statusCode in REDIRECT_CODES) {
            val loc = resp.location.orEmpty()
            if ("authserver" in loc.lowercase()) {
                throw HiAgentException.SessionExpired("智能体平台要求重新通过统一身份认证登录")
            }
        }
        if (resp.statusCode >= 400) {
            throw HiAgentException.Protocol("CSRF 预取失败（HTTP ${resp.statusCode}）")
        }
        for (rawSetCookie in resp.setCookies) {
            val pair = parseSetCookieNameValue(rawSetCookie) ?: continue
            mergedCookies[pair.first] = pair.second
        }
        val csrfToken = mergedCookies[CSRF_COOKIE_NAME]?.trim().orEmpty()
        if (csrfToken.isEmpty()) {
            throw HiAgentException.Protocol("GET / 未返回 $CSRF_COOKIE_NAME Cookie")
        }
        return HiAgentCsrfBundle(cookies = mergedCookies, csrfToken = csrfToken)
    }

    /**
     * 确保会话携带有效 CSRF Cookie 与 `x-csrf-token`；若缺失则自动调用 [prefetchCsrf] 补齐。
     */
    fun ensureCsrf(session: HiAgentSession): HiAgentSession {
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { baseUrl }, extraAllowedHosts)
        val hasHeaderToken = session.csrfToken.isNotBlank()
        val hasCookieToken = !session.cookies[CSRF_COOKIE_NAME].isNullOrBlank()
        val hasCsrfSecret = !session.cookies[CSRF_SECRET_COOKIE_NAME].isNullOrBlank()
        if (hasHeaderToken && hasCookieToken && hasCsrfSecret) {
            return if (session.baseUrl == base) session else session.copy(baseUrl = base)
        }
        val bundle = prefetchCsrf(base, session.cookies)
        return session.copy(
            baseUrl = base,
            cookies = bundle.cookies,
            csrfToken = bundle.csrfToken,
        )
    }

    fun checkLogin(session: HiAgentSession): Boolean {
        val active = ensureCsrf(session)
        val resp = sendApiGet(active, "/api/auth/checkLogin")
        val root = parseTopEnvelope(resp)
        val result = root.getAsJsonObjectOrNull("Result") ?: return false
        return result.entrySet().isNotEmpty()
    }

    fun initiateCasLogin(
        session: HiAgentSession? = null,
        targetBaseUrl: String = session?.baseUrl?.ifBlank { baseUrl } ?: baseUrl,
        redirectUrl: String = DEFAULT_REDIRECT_URL,
    ): String {
        val base = validateAllowedBaseUrl(targetBaseUrl, extraAllowedHosts)
        val seedSession = ensureCsrf(
            session ?: HiAgentSession(baseUrl = base, cookies = emptyMap(), csrfToken = ""),
        )
        val body = gson.toJson(
            mapOf(
                "SSO" to "CAS",
                "IdpID" to "1",
                "RedirectUrl" to redirectUrl,
            ),
        )
        val resp = sendApiPost(seedSession, "/api/auth/login", body)
        if (resp.statusCode == 403 && isBadCsrfResponse(resp.body)) {
            throw HiAgentException.CsrfInvalid("CSRF 校验失败（EBADCSRFTOKEN）")
        }
        if (resp.statusCode !in 200..299) {
            throw HiAgentException.Protocol("发起 CAS 登录失败（HTTP ${resp.statusCode}）")
        }
        val root = parseJsonObject(resp.body, "CAS 登录初始化响应")
        return root.string("redirect_uri")
            ?: root.getAsJsonObjectOrNull("Result")?.string("redirect_uri")
            ?: throw HiAgentException.Protocol("CAS 登录初始化未返回 redirect_uri")
    }

    fun fetchSelfInfo(session: HiAgentSession): HiAgentUserInfo {
        val active = ensureCsrf(session)
        val root = postTopRpc(active, "/api/iam?Action=GetSelfInfo&Version=$IAM_VERSION", "{}")
        val result = root.getAsJsonObjectOrNull("Result")
            ?: throw HiAgentException.Protocol("GetSelfInfo 缺少 Result")
        val user = result.getAsJsonObjectOrNull("User")
            ?: throw HiAgentException.SessionExpired("尚未登录或会话已失效（缺少 User 信息）")
        return HiAgentUserInfo(
            id = user.string("ID"),
            tenantId = user.string("TenantID"),
            tenantName = user.string("TenantName"),
            userName = user.string("UserName"),
            displayName = user.string("DisplayName"),
            roleName = user.string("RoleName"),
            source = user.string("Source"),
            status = user.int("Status"),
        )
    }

    fun listCategories(session: HiAgentSession): List<HiAgentCategory> {
        val active = ensureCsrf(session)
        val root = postTopRpc(active, "/api/app?Action=ListAppCenterCategory&Version=$APP_VERSION", "{}")
        val result = root.getAsJsonObjectOrNull("Result")
            ?: throw HiAgentException.Protocol("ListAppCenterCategory 缺少 Result")
        val arr = result.getAsJsonArrayOrNull("Categories") ?: JsonArray()
        return arr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val code = obj.string("CategoryCode")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = obj.string("CategoryName")?.trim()?.takeIf { it.isNotEmpty() } ?: code
            HiAgentCategory(code = code, name = name)
        }
    }

    fun listApps(
        session: HiAgentSession,
        categoryCode: String? = null,
        search: String? = null,
        pageNumber: Int = 1,
        pageSize: Int = 30,
    ): HiAgentAppPage {
        val active = ensureCsrf(session)
        val filter = linkedMapOf<String, Any>()
        categoryCode?.trim()?.takeIf { it.isNotEmpty() && !it.equals("ALL", ignoreCase = true) }?.let {
            filter["CategoryCode"] = it
        }
        search?.trim()?.takeIf { it.isNotEmpty() }?.let {
            filter["Search"] = it
        }
        val payload = linkedMapOf<String, Any>(
            "ListOpt" to mapOf(
                "PageNumber" to pageNumber.coerceAtLeast(1),
                "PageSize" to pageSize.coerceIn(1, 100),
            ),
            "Filter" to filter,
        )
        val root = postTopRpc(active, "/api/app?Action=ListAppCenter&Version=$APP_VERSION", gson.toJson(payload))
        val result = root.getAsJsonObjectOrNull("Result")
            ?: throw HiAgentException.Protocol("ListAppCenter 缺少 Result")
        val total = result.int("Total") ?: 0
        val itemsArr = result.getAsJsonArrayOrNull("Items") ?: JsonArray()
        val items = itemsArr.mapNotNull { elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val appId = obj.string("AppID")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val cats = (obj.getAsJsonArrayOrNull("CategoryList") ?: JsonArray()).mapNotNull { cElem ->
                val cObj = cElem.asJsonObjectOrNull() ?: return@mapNotNull null
                val code = cObj.string("CategoryCode") ?: return@mapNotNull null
                val name = cObj.string("CategoryName") ?: code
                HiAgentCategory(code = code, name = name)
            }
            HiAgentAppSummary(
                appId = appId,
                name = obj.string("Name") ?: appId,
                description = obj.string("Description").orEmpty(),
                appType = obj.string("AppType") ?: "Chat",
                authType = obj.string("AuthType").orEmpty(),
                modelId = obj.string("ModelID").orEmpty(),
                modelName = obj.string("ModelName").orEmpty(),
                categories = cats,
                isFavorite = obj.boolean("IsFavorite") ?: false,
                workspaceId = obj.string("WorkspaceID").orEmpty(),
                agentMode = obj.string("AgentMode").orEmpty(),
                useCount = obj.int("UseCount") ?: 0,
                chatCount = obj.int("ChatCount") ?: 0,
                submitUserName = obj.string("SubmitUserName").orEmpty(),
                submitTime = obj.string("SubmitTime").orEmpty(),
            )
        }
        return HiAgentAppPage(total = if (total > 0) total else items.size, items = items)
    }

    fun getAppDetail(session: HiAgentSession, appId: String): HiAgentAppDetail {
        val cleanAppId = appId.trim()
        require(cleanAppId.isNotEmpty()) { "AppID 不能为空" }
        val active = ensureCsrf(session)
        val body = gson.toJson(mapOf("AppID" to cleanAppId))
        val root = postTopRpc(active, "/api/app?Action=GetAppCenterDetail&Version=$APP_VERSION", body)
        val result = root.getAsJsonObjectOrNull("Result")
            ?: throw HiAgentException.Protocol("GetAppCenterDetail 缺少 Result")
        val cfg = result.getAsJsonObjectOrNull("ChatConfigInfo") ?: JsonObject()
        val openQueries = (cfg.getAsJsonArrayOrNull("OpenQuery") ?: JsonArray())
            .mapNotNull { it.asStringOrNull()?.trim()?.takeIf { q -> q.isNotEmpty() } }
        return HiAgentAppDetail(
            appId = cfg.string("AppID") ?: cleanAppId,
            name = cfg.string("Name") ?: cleanAppId,
            agentMode = result.string("AgentMode").orEmpty(),
            appWorkspaceId = result.string("AppWorkspaceID").orEmpty(),
            appType = result.string("AppType") ?: "Chat",
            openMessage = cfg.string("OpenMessage").orEmpty(),
            openQueries = openQueries,
            modelName = cfg.string("ModelName").orEmpty(),
            appKey = cfg.string("AppKey").orEmpty(),
            suggestEnabled = cfg.boolean("SuggestEnabled") ?: false,
            httpRunnable = cfg.boolean("HTTPRunnable") ?: false,
            apiRunnable = cfg.boolean("APIRunnable") ?: false,
            websdkRunnable = cfg.boolean("WebsdkRunnable") ?: false,
            mcpRunnable = cfg.boolean("MCPRunnable") ?: false,
        )
    }

    fun getLastConversation(session: HiAgentSession, appId: String): HiAgentConversation {
        val cleanAppId = appId.trim()
        require(cleanAppId.isNotEmpty()) { "AppID 不能为空" }
        val active = ensureCsrf(session)
        val body = gson.toJson(mapOf("AppID" to cleanAppId))
        val root = postTopRpc(active, "/api/app?Action=GetAppCenterLastConversation&Version=$APP_VERSION", body)
        val result = root.getAsJsonObjectOrNull("Result")
            ?: throw HiAgentException.Protocol("GetAppCenterLastConversation 缺少 Result")
        val convId = result.string("AppConversationID")
            ?: result.string("ConversationID")
            ?: result.getAsJsonObjectOrNull("Conversation")?.string("ID")
            ?: result.getAsJsonObjectOrNull("Conversation")?.string("AppConversationID")
        val rawMessages = result.getAsJsonArrayOrNull("Messages") ?: JsonArray()
        val parsed = ArrayList<HiAgentChatMessage>()
        rawMessages.forEachIndexed { index, elem ->
            val obj = elem.asJsonObjectOrNull() ?: return@forEachIndexed
            val explicitRole = obj.string("Role") ?: obj.string("Sender") ?: obj.string("Type")
            if (explicitRole != null) {
                val content = obj.string("Content")
                    ?: obj.string("Text")
                    ?: obj.string("Answer")
                    ?: obj.string("Query")
                    ?: return@forEachIndexed
                if (content.isNotBlank()) {
                    val role = when {
                        explicitRole.equals("user", ignoreCase = true) ||
                            explicitRole.equals("human", ignoreCase = true) -> HiAgentChatRole.USER
                        explicitRole.equals("system", ignoreCase = true) -> HiAgentChatRole.SYSTEM
                        else -> HiAgentChatRole.ASSISTANT
                    }
                    parsed += HiAgentChatMessage(
                        id = obj.string("ID") ?: "hist-$index",
                        role = role,
                        content = content,
                    )
                }
            } else {
                val q = obj.string("Query")?.takeIf { it.isNotBlank() }
                val a = (obj.string("Answer") ?: obj.string("Content"))?.takeIf { it.isNotBlank() }
                if (q != null) {
                    parsed += HiAgentChatMessage(id = "hist-q-$index", role = HiAgentChatRole.USER, content = q)
                }
                if (a != null) {
                    parsed += HiAgentChatMessage(id = "hist-a-$index", role = HiAgentChatRole.ASSISTANT, content = a)
                }
            }
        }
        return HiAgentConversation(
            conversationId = convId?.takeIf { it.isNotBlank() },
            appId = cleanAppId,
            messages = parsed,
        )
    }

    fun createConversation(session: HiAgentSession, appId: String): String {
        val cleanAppId = appId.trim()
        require(cleanAppId.isNotEmpty()) { "AppID 不能为空" }
        val active = ensureCsrf(session)
        val body = gson.toJson(mapOf("AppID" to cleanAppId))
        val root = postTopRpc(active, "/api/app?Action=CreateConversation&Version=$APP_VERSION", body)
        val result = root.getAsJsonObjectOrNull("Result")
            ?: throw HiAgentException.Protocol("CreateConversation 缺少 Result")
        val convId = result.string("AppConversationID")
            ?: result.string("ConversationID")
            ?: result.string("ID")
            ?: result.getAsJsonObjectOrNull("Conversation")?.let { c ->
                c.string("AppConversationID") ?: c.string("ConversationID") ?: c.string("ID")
            }
        return convId?.takeIf { it.isNotBlank() }
            ?: throw HiAgentException.Protocol("CreateConversation 未返回有效会话 ID")
    }

    fun chatQueryInAppCenter(
        session: HiAgentSession,
        appId: String,
        conversationId: String,
        query: String,
    ): HiAgentChatReply {
        val cleanAppId = appId.trim()
        val cleanConvId = conversationId.trim()
        val cleanQuery = query.trim()
        require(cleanAppId.isNotEmpty()) { "AppID 不能为空" }
        require(cleanConvId.isNotEmpty()) { "会话 ID 不能为空" }
        require(cleanQuery.isNotEmpty()) { "提问内容不能为空" }

        val active = ensureCsrf(session)
        val body = gson.toJson(
            mapOf(
                "AppID" to cleanAppId,
                "AppConversationID" to cleanConvId,
                "Query" to cleanQuery,
            ),
        )
        val resp = sendApiPost(active, "/api/app?Action=ChatQueryInAppCenter&Version=$APP_VERSION", body)
        checkHttpFailures(resp)

        val trimmed = resp.body.trim()
        if (trimmed.isEmpty()) {
            throw HiAgentException.Protocol("ChatQueryInAppCenter 返回空响应")
        }
        if (resp.contentType.contains("text/event-stream", ignoreCase = true) || isSsePayload(trimmed)) {
            return parseSseChatResponse(trimmed, fallbackConversationId = cleanConvId)
        }

        val root = parseTopEnvelope(resp)
        val result = root.getAsJsonObjectOrNull("Result")
            ?: throw HiAgentException.Protocol("ChatQueryInAppCenter 缺少 Result")
        val resolvedConvId = result.string("AppConversationID")
            ?: result.string("ConversationID")
            ?: cleanConvId
        val answer = extractAnswerText(result)
            ?: throw HiAgentException.Protocol("ChatQueryInAppCenter 未返回回复正文")
        val suggestions = (result.getAsJsonArrayOrNull("SuggestedQuestions") ?: JsonArray())
            .mapNotNull { it.asStringOrNull()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        return HiAgentChatReply(
            conversationId = resolvedConvId,
            answer = answer,
            suggestedQuestions = suggestions,
        )
    }

    /**
     * 获取短期 AI Gateway JWT（`/api/bypass/app/aigw/v1/token?provider=volc`）。
     *
     * 安全约束：严禁在日志或异常消息中输出任何原始 JWT 字符串。
     */
    fun fetchAigwToken(
        session: HiAgentSession,
        appKey: String = "",
        provider: String = DEFAULT_AIGW_PROVIDER,
    ): HiAgentGatewayToken {
        val active = ensureCsrf(session)
        val cleanProvider = provider.trim().ifEmpty { DEFAULT_AIGW_PROVIDER }
        val body = gson.toJson(mapOf("AppKey" to appKey))
        val resp = sendApiPost(
            active,
            "/api/bypass/app/aigw/v1/token?provider=${urlEncode(cleanProvider)}",
            body,
        )
        checkHttpFailures(resp)
        val root = parseJsonObject(resp.body, "AI Gateway Token 响应")
        checkTopMetadataError(root)
        val rawToken = root.string("Token")
            ?: root.getAsJsonObjectOrNull("Result")?.string("Token")
            ?: throw HiAgentException.Protocol("AI Gateway 未返回 Token")
        val cleanToken = rawToken.trim()
        if (cleanToken.isEmpty() || cleanToken.any { it == '\r' || it == '\n' }) {
            throw HiAgentException.Protocol("AI Gateway 返回了无效的 Token 格式")
        }
        val expiresIn = root.long("ExpiresIn")
            ?: root.getAsJsonObjectOrNull("Result")?.long("ExpiresIn")
            ?: 3600L
        return HiAgentGatewayToken(
            provider = cleanProvider,
            token = cleanToken,
            appKey = appKey,
            issuedAtMillis = System.currentTimeMillis(),
            expiresInSeconds = expiresIn,
        )
    }

    private fun postTopRpc(session: HiAgentSession, pathAndQuery: String, jsonBody: String): JsonObject {
        val resp = sendApiPost(session, pathAndQuery, jsonBody)
        return parseTopEnvelope(resp)
    }

    private fun sendApiGet(session: HiAgentSession, pathAndQuery: String): RawResponse {
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { baseUrl }, extraAllowedHosts)
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("$base$pathAndQuery"))
            .timeout(requestTimeout)
            .header("Accept", "application/json, text/plain, */*")
            .header("accept-language", HEADER_ACCEPT_LANGUAGE)
            .header("x-top-region", HEADER_TOP_REGION)
            .header("Origin", base)
            .header("Referer", "$base$DEFAULT_REDIRECT_URL")
            .GET()
        applyAuthHeaders(builder, session)
        return send(builder.build())
    }

    private fun sendApiPost(session: HiAgentSession, pathAndQuery: String, jsonBody: String): RawResponse {
        val base = validateAllowedBaseUrl(session.baseUrl.ifBlank { baseUrl }, extraAllowedHosts)
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("$base$pathAndQuery"))
            .timeout(requestTimeout)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("accept-language", HEADER_ACCEPT_LANGUAGE)
            .header("x-top-region", HEADER_TOP_REGION)
            .header("Origin", base)
            .header("Referer", "$base$DEFAULT_REDIRECT_URL")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
        applyAuthHeaders(builder, session)
        return send(builder.build())
    }

    private fun applyAuthHeaders(builder: HttpRequest.Builder, session: HiAgentSession) {
        val csrf = session.csrfToken.ifBlank { session.cookies[CSRF_COOKIE_NAME].orEmpty() }.trim()
        val cookies = LinkedHashMap(session.cookies)
        if (csrf.isNotEmpty() && cookies[CSRF_COOKIE_NAME].isNullOrBlank()) {
            cookies[CSRF_COOKIE_NAME] = csrf
        }
        val cookieHeader = serializeCookies(cookies)
        if (cookieHeader.isNotEmpty()) {
            builder.header("Cookie", cookieHeader)
        }
        if (csrf.isNotEmpty()) {
            builder.header(CSRF_HEADER_NAME, csrf)
        }
    }

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val contentType: String,
        val setCookies: List<String>,
        val body: String,
    )

    private fun send(request: HttpRequest): RawResponse {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw HiAgentException.Network("请求被取消", e)
        } catch (e: IOException) {
            throw HiAgentException.Network("无法连接校内智能体平台（请确认处于校园网或 VPN 环境）", e)
        }
        return RawResponse(
            statusCode = response.statusCode(),
            location = response.headers().firstValue("Location").orElse(null),
            contentType = response.headers().firstValue("Content-Type").orElse(""),
            setCookies = response.headers().allValues("Set-Cookie"),
            body = response.body().orEmpty(),
        )
    }

    private fun checkHttpFailures(resp: RawResponse) {
        if (resp.statusCode in REDIRECT_CODES) {
            val loc = resp.location.orEmpty().lowercase()
            if ("login" in loc || "authserver" in loc) {
                throw HiAgentException.SessionExpired("智能体平台会话已过期，请重新完成 CAS 登录")
            }
            throw HiAgentException.SessionExpired("智能体平台返回重定向（HTTP ${resp.statusCode}），需要重新登录")
        }
        if (resp.statusCode == 403) {
            if (isBadCsrfResponse(resp.body)) {
                throw HiAgentException.CsrfInvalid("CSRF 令牌缺失或校验失败（EBADCSRFTOKEN）")
            }
            throw HiAgentException.SessionExpired("智能体平台拒绝访问（HTTP 403），请重新认证")
        }
        if (resp.statusCode == 401) {
            throw HiAgentException.SessionExpired("智能体平台登录态已失效（HTTP 401），请重新登录")
        }
        if (resp.statusCode !in 200..299) {
            val detail = runCatching {
                val obj = JsonParser.parseString(resp.body).asJsonObject
                obj.getAsJsonObjectOrNull("ResponseMetadata")
                    ?.getAsJsonObjectOrNull("Error")
                    ?.let { err -> listOfNotNull(err.string("Code"), err.string("Message")).joinToString(": ") }
                    ?: obj.string("message")
            }.getOrNull()?.takeIf { it.isNotBlank() }
            throw HiAgentException.Protocol(
                detail?.let { "智能体平台返回 HTTP ${resp.statusCode}（$it）" }
                    ?: "智能体平台接口返回 HTTP ${resp.statusCode}",
            )
        }
    }

    private fun parseTopEnvelope(resp: RawResponse): JsonObject {
        checkHttpFailures(resp)
        val trimmed = resp.body.trim()
        if (trimmed.isEmpty()) {
            throw HiAgentException.Protocol("智能体平台接口返回空响应")
        }
        if (trimmed.startsWith("<")) {
            val lower = trimmed.lowercase()
            if ("authserver" in lower || "login" in lower) {
                throw HiAgentException.SessionExpired("智能体平台返回登录页面，会话已过期")
            }
            if ("atrust" in lower) {
                throw HiAgentException.Protocol("请求被校园 VPN/aTrust 网关拦截，请先完成网关认证")
            }
            throw HiAgentException.Protocol("智能体平台接口返回了非 JSON 页面")
        }
        val root = parseJsonObject(trimmed, "TOP RPC 响应")
        checkTopMetadataError(root)
        return root
    }

    private fun checkTopMetadataError(root: JsonObject) {
        val err = root.getAsJsonObjectOrNull("ResponseMetadata")?.getAsJsonObjectOrNull("Error") ?: return
        val code = err.string("Code").orEmpty()
        val message = err.string("Message").orEmpty()
        val combined = "$code $message".lowercase()
        if ("unauthorized" in combined || "unauthenticated" in combined || "expired" in combined || "invalidtoken" in combined) {
            throw HiAgentException.SessionExpired(message.ifBlank { "智能体平台登录态已失效，请重新登录" })
        }
        throw HiAgentException.Protocol(
            listOfNotNull(code.takeIf { it.isNotBlank() }, message.takeIf { it.isNotBlank() })
                .joinToString(": ")
                .ifBlank { "智能体平台返回业务错误" },
        )
    }

    private fun parseJsonObject(raw: String, label: String): JsonObject =
        try {
            JsonParser.parseString(raw.trim()).asJsonObject
        } catch (_: Throwable) {
            throw HiAgentException.Protocol("$label JSON 解析失败")
        }

    private fun parseSseChatResponse(raw: String, fallbackConversationId: String): HiAgentChatReply {
        val buffer = StringBuilder()
        var resolvedConvId = fallbackConversationId
        val suggestions = ArrayList<String>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("data:")) continue
            val payload = line.removePrefix("data:").trim()
            if (payload.isEmpty() || payload == "[DONE]") continue
            val obj = runCatching { JsonParser.parseString(payload).asJsonObject }.getOrNull()
            if (obj == null) {
                buffer.append(payload)
                continue
            }
            val scope = obj.getAsJsonObjectOrNull("Result") ?: obj
            (scope.string("AppConversationID") ?: scope.string("ConversationID"))
                ?.takeIf { it.isNotBlank() }
                ?.let { resolvedConvId = it }
            val piece = extractAnswerText(scope)
            if (!piece.isNullOrEmpty()) {
                buffer.append(piece)
            }
            scope.getAsJsonArrayOrNull("SuggestedQuestions")?.forEach { elem ->
                elem.asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() && it !in suggestions }?.let {
                    suggestions += it
                }
            }
        }
        val finalAnswer = buffer.toString().trim()
        if (finalAnswer.isEmpty()) {
            throw HiAgentException.Protocol("流式对话未解析出有效回复内容")
        }
        return HiAgentChatReply(
            conversationId = resolvedConvId,
            answer = finalAnswer,
            suggestedQuestions = suggestions,
        )
    }

    private fun extractAnswerText(obj: JsonObject): String? {
        val direct = obj.string("Answer")
            ?: obj.string("answer")
            ?: obj.string("Content")
            ?: obj.string("content")
            ?: obj.string("Delta")
            ?: obj.string("delta")
            ?: obj.string("Reply")
            ?: obj.string("Text")
            ?: obj.string("Message")
        if (!direct.isNullOrEmpty()) return direct
        val msgObj = obj.getAsJsonObjectOrNull("Message") ?: obj.getAsJsonObjectOrNull("message")
        val nestedMsg = msgObj?.let { it.string("Content") ?: it.string("content") }
        if (!nestedMsg.isNullOrEmpty()) return nestedMsg
        val choices = obj.getAsJsonArrayOrNull("Choices") ?: obj.getAsJsonArrayOrNull("choices")
        val firstChoice = choices?.firstOrNull()?.asJsonObjectOrNull()
        return firstChoice?.getAsJsonObjectOrNull("message")?.string("content")
            ?: firstChoice?.getAsJsonObjectOrNull("Message")?.string("Content")
            ?: firstChoice?.getAsJsonObjectOrNull("delta")?.string("content")
    }

    private fun isBadCsrfResponse(body: String): Boolean {
        val lower = body.lowercase()
        if ("ebadcsrftoken" in lower || "invalid csrf token" in lower) return true
        val code = runCatching { JsonParser.parseString(body.trim()).asJsonObject.string("code") }.getOrNull()
        return code.equals(CSRF_ERROR_CODE, ignoreCase = true)
    }

    private fun isSsePayload(trimmed: String): Boolean =
        trimmed.startsWith("data:") || trimmed.startsWith("event:") || "\ndata:" in trimmed

    companion object {
        const val DEFAULT_BASE_URL = "https://agent.hit.edu.cn"
        const val DEFAULT_REDIRECT_URL = "/product/llm"
        const val WEB_PLAZA_URL = "https://agent.hit.edu.cn/product/llm/mall/application"
        const val CAS_LOGIN_ENTRY_URL =
            "https://ids.hit.edu.cn/authserver/login?service=https%3A%2F%2Fagent.hit.edu.cn%2Fapi%2Fauth%2Fcallback"
        const val AIGW_BASE_URL = "https://agent.hit.edu.cn/api/bypass/app/aigw/v1"

        const val CSRF_COOKIE_NAME = "x-csrf-token"
        const val CSRF_SECRET_COOKIE_NAME = "_csrf"
        const val CSRF_HEADER_NAME = "x-csrf-token"
        const val HEADER_TOP_REGION = "cn-north-1"
        const val HEADER_ACCEPT_LANGUAGE = "zh"
        const val CSRF_ERROR_CODE = "EBADCSRFTOKEN"

        const val IAM_VERSION = "2024-12-25"
        const val APP_VERSION = "2023-08-01"
        const val DEFAULT_AIGW_PROVIDER = "volc"

        private val ALLOWED_HOSTS = setOf("agent.hit.edu.cn")
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        fun validateAllowedBaseUrl(url: String, extraAllowedHosts: Set<String> = emptySet()): String {
            val clean = url.trim().trimEnd('/')
            val uri = runCatching { URI.create(clean) }.getOrElse {
                throw HiAgentException.Protocol("智能体平台地址格式无效")
            }
            val host = uri.host?.lowercase().orEmpty()
            val allowed = ALLOWED_HOSTS + extraAllowedHosts.map { it.trim().lowercase() }
            if (host !in allowed) {
                throw HiAgentException.Protocol("禁止访问白名单之外的智能体主机：$host")
            }
            val scheme = uri.scheme?.lowercase().orEmpty()
            val loopbackAllowed = "127.0.0.1" in extraAllowedHosts || "localhost" in extraAllowedHosts
            if (loopbackAllowed) {
                require(scheme == "http" || scheme == "https") { "仅支持 http/https 协议" }
            } else {
                require(scheme == "https") { "智能体平台接口仅允许 HTTPS 协议" }
            }
            return clean
        }

        /**
         * 解析用户手动粘贴的 Cookie 字符串（如 `Cookie: _csrf=...; x-csrf-token=...; sid=...`）与可选 `x-csrf-token`。
         */
        fun parseManualCookies(rawCookieInput: String, explicitCsrfToken: String = ""): HiAgentCsrfBundle {
            val stripped = rawCookieInput.trim()
                .removePrefix("Cookie:")
                .removePrefix("cookie:")
                .trim()
            val cookies = LinkedHashMap<String, String>()
            for (segment in stripped.split(';')) {
                val part = segment.trim()
                if (part.isEmpty()) continue
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty() &&
                    name.none { it == '\r' || it == '\n' } &&
                    value.none { it == '\r' || it == '\n' }
                ) {
                    cookies[name] = value
                }
            }
            val explicit = explicitCsrfToken.trim().also {
                require(it.none { ch -> ch == '\r' || ch == '\n' }) { "x-csrf-token 包含非法换行符" }
            }
            val resolvedCsrf = explicit.ifEmpty { cookies[CSRF_COOKIE_NAME].orEmpty() }
            if (resolvedCsrf.isNotEmpty() && cookies[CSRF_COOKIE_NAME].isNullOrBlank()) {
                cookies[CSRF_COOKIE_NAME] = resolvedCsrf
            }
            return HiAgentCsrfBundle(cookies = cookies, csrfToken = resolvedCsrf)
        }

        private fun parseSetCookieNameValue(headerValue: String): Pair<String, String>? {
            val firstSegment = headerValue.substringBefore(';').trim()
            val eq = firstSegment.indexOf('=')
            if (eq <= 0) return null
            val name = firstSegment.substring(0, eq).trim()
            val value = firstSegment.substring(eq + 1).trim()
            if (name.isEmpty() || value.isEmpty()) return null
            return name to value
        }

        private fun serializeCookies(cookies: Map<String, String>): String =
            cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .joinToString("; ") { (k, v) -> "$k=$v" }

        private fun urlEncode(raw: String): String =
            URLEncoder.encode(raw, StandardCharsets.UTF_8)

        private fun JsonObject.string(key: String): String? =
            get(key)?.asStringOrNull()

        private fun JsonObject.int(key: String): Int? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isNumber -> runCatching { prim.asInt }.getOrNull()
                prim.isString -> prim.asString.trim().toIntOrNull()
                else -> null
            }
        }

        private fun JsonObject.long(key: String): Long? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isNumber -> runCatching { prim.asLong }.getOrNull()
                prim.isString -> prim.asString.trim().toLongOrNull()
                else -> null
            }
        }

        private fun JsonObject.boolean(key: String): Boolean? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isBoolean -> prim.asBoolean
                prim.isString -> prim.asString.trim().equals("true", ignoreCase = true) || prim.asString.trim() == "1"
                prim.isNumber -> prim.asInt != 0
                else -> null
            }
        }

        private fun JsonObject.getAsJsonObjectOrNull(key: String): JsonObject? =
            get(key)?.asJsonObjectOrNull()

        private fun JsonObject.getAsJsonArrayOrNull(key: String): JsonArray? {
            val elem = get(key) ?: return null
            return if (elem.isJsonArray) elem.asJsonArray else null
        }

        private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
            if (isJsonObject) asJsonObject else null

        private fun JsonElement.asStringOrNull(): String? {
            if (isJsonNull || !isJsonPrimitive) return null
            val prim = asJsonPrimitive
            return when {
                prim.isString -> prim.asString
                prim.isNumber -> prim.asNumber.toString()
                prim.isBoolean -> prim.asBoolean.toString()
                else -> null
            }
        }
    }
}
