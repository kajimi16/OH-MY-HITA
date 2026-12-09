package com.stupidtree.hita.desktop.hiagent

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.kit.DesktopPluginScope
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

class HiAgentController(
    private val client: HiAgentClient,
    private val sessionStore: HiAgentSessionStore,
    private val logger: DesktopLogger,
    private val webLoginService: DesktopWebLoginService? = null,
    private val baseUrl: String = HiAgentClient.DEFAULT_BASE_URL,
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
    private val executor: ExecutorService? = null,
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(HiAgentUiState) -> Unit>()
    private val scope: DesktopPluginScope? = if (executor == null) {
        DesktopPluginScope(name = "desktop-hiagent", dispatcher = Dispatchers.IO, logger = logger)
    } else {
        null
    }

    @Volatile
    private var currentSession: HiAgentSession? = null

    @Volatile
    private var currentGatewayToken: HiAgentGatewayToken? = null

    @Volatile
    private var state: HiAgentUiState = HiAgentUiState()

    val webLoginAvailable: Boolean get() = webLoginService?.available == true
    val webLoginBrowserName: String? get() = webLoginService?.browserName

    val gatewayService: HiAgentGatewayService = object : HiAgentGatewayService {
        override fun isAuthenticated(): Boolean =
            currentSession != null && !state.sessionExpired

        override fun cachedGatewayToken(): HiAgentGatewayToken? =
            currentGatewayToken

        override fun requestGatewayToken(appKey: String, forceRefresh: Boolean): Result<HiAgentGatewayToken> {
            val session = currentSession
                ?: return Result.failure(HiAgentClient.HiAgentException.SessionExpired("尚未登录校内智能体平台"))
            val cached = currentGatewayToken
            if (!forceRefresh && cached != null && cached.appKey == appKey && !cached.isLikelyExpired()) {
                return Result.success(cached)
            }
            return runCatching {
                val (updatedSession, issued) = executeWithCsrfRecovery(session) { active ->
                    client.fetchAigwToken(active, appKey = appKey)
                }
                persistActiveSession(updatedSession)
                currentGatewayToken = issued
                updateState {
                    it.copy(
                        csrfReady = true,
                        gatewayToken = issued,
                        errorMessage = null,
                    )
                }
                issued
            }.onFailure { err ->
                if (err is HiAgentClient.HiAgentException.SessionExpired) {
                    updateState { it.copy(sessionExpired = true) }
                }
            }
        }

        override fun maskedTokenPreview(): String =
            currentGatewayToken?.maskedPreview() ?: "未获取"

        override fun gatewayEndpointUrl(): String =
            "${baseUrl.trimEnd('/')}/api/bypass/app/aigw/v1"
    }

    init {
        restoreSavedSession()
    }

    fun currentState(): HiAgentUiState = state

    fun addListener(listener: (HiAgentUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (HiAgentUiState) -> HiAgentUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        listeners.forEach { runCatching { it(next) } }
    }

    private fun restoreSavedSession() {
        val saved = runCatching { sessionStore.load() }.getOrNull() ?: return
        currentSession = saved
        val restoredUser = if (!saved.userName.isNullOrBlank() || !saved.displayName.isNullOrBlank()) {
            HiAgentUserInfo(
                tenantId = saved.tenantId,
                tenantName = saved.tenantName,
                userName = saved.userName,
                displayName = saved.displayName,
                roleName = saved.roleName,
            )
        } else {
            null
        }
        updateState {
            it.copy(
                loggedIn = true,
                sessionExpired = false,
                csrfReady = saved.csrfToken.isNotBlank(),
                verifiedAtText = formatTimestamp(saved.verifiedAtMillis),
                userInfo = restoredUser,
                infoMessage = "已恢复本地 HiAgent 会话，可点击「刷新广场」加载校内智能体列表。",
            )
        }
    }

    fun openAutoLogin() {
        val service = webLoginService
        if (service == null || !service.available) {
            updateState {
                it.copy(errorMessage = "当前环境不可用浏览器弹窗登录，请展开「手动凭据」粘贴 Cookie 与 x-csrf-token")
            }
            return
        }
        runAsync("正在通过统一身份认证登录 agent.hit.edu.cn…") {
            when (val result = service.login(buildWebLoginRequest())) {
                is DesktopWebLoginResult.Completed -> handleWebLoginCompleted(result)
                DesktopWebLoginResult.Cancelled -> updateState {
                    it.copy(infoMessage = "已取消校内智能体平台登录。")
                }
                is DesktopWebLoginResult.Unavailable -> updateState {
                    it.copy(errorMessage = "桌面独立登录窗口不可用：${result.reason}")
                }
                is DesktopWebLoginResult.Failed -> updateState {
                    it.copy(errorMessage = "登录未完成：${result.reason}")
                }
            }
        }
    }

    private fun handleWebLoginCompleted(result: DesktopWebLoginResult.Completed) {
        if (result.cookies.isEmpty()) {
            throw HiAgentClient.HiAgentException.Protocol("独立登录窗未捕获到 agent.hit.edu.cn 会话 Cookie")
        }
        val csrf = result.cookies[HiAgentClient.CSRF_COOKIE_NAME].orEmpty()
        val candidate = HiAgentSession(
            baseUrl = baseUrl,
            cookies = result.cookies,
            csrfToken = csrf,
            verifiedAtMillis = System.currentTimeMillis(),
        )
        verifyAndActivateSession(candidate)
    }

    fun submitManualCredentials(rawCookieHeader: String, explicitCsrfToken: String = "") {
        val bundle = try {
            HiAgentClient.parseManualCookies(rawCookieHeader, explicitCsrfToken)
        } catch (err: IllegalArgumentException) {
            updateState { it.copy(errorMessage = err.message ?: "手动凭据格式无效") }
            return
        }
        if (bundle.cookies.isEmpty() && bundle.csrfToken.isBlank()) {
            updateState { it.copy(errorMessage = "请输入 agent.hit.edu.cn 请求中的 Cookie 或 x-csrf-token") }
            return
        }
        runAsync("正在校验 CSRF 握手与登录态…") {
            val candidate = HiAgentSession(
                baseUrl = baseUrl,
                cookies = bundle.cookies,
                csrfToken = bundle.csrfToken,
                verifiedAtMillis = System.currentTimeMillis(),
            )
            verifyAndActivateSession(candidate)
        }
    }

    fun refreshPlaza(
        categoryCode: String? = state.selectedCategoryCode,
        search: String = state.searchQuery,
    ) {
        val session = requireActiveSession() ?: return
        runAsync("正在加载校内官方智能体广场…") {
            val (afterUser, userInfo) = executeWithCsrfRecovery(session) { active ->
                client.fetchSelfInfo(active)
            }
            val (afterCats, categories) = executeWithCsrfRecovery(afterUser) { active ->
                client.listCategories(active)
            }
            val (afterApps, page) = executeWithCsrfRecovery(afterCats) { active ->
                client.listApps(active, categoryCode = categoryCode, search = search)
            }
            val finalSession = afterApps.copy(
                verifiedAtMillis = System.currentTimeMillis(),
                userName = userInfo.userName,
                displayName = userInfo.displayName,
                roleName = userInfo.roleName,
                tenantId = userInfo.tenantId,
                tenantName = userInfo.tenantName,
            )
            persistActiveSession(finalSession)

            val preferredId = state.selectedAgent?.appId?.takeIf { id -> page.items.any { it.appId == id } }
                ?: page.items.firstOrNull()?.appId
            val loadedBundle = preferredId?.let { id -> loadAgentDetailAndConversation(finalSession, id) }
            val selectedSummary = preferredId?.let { id -> page.items.firstOrNull { it.appId == id } }

            updateState { prev ->
                prev.copy(
                    loggedIn = true,
                    sessionExpired = false,
                    csrfReady = finalSession.csrfToken.isNotBlank(),
                    verifiedAtText = formatTimestamp(finalSession.verifiedAtMillis),
                    userInfo = userInfo,
                    categories = categories,
                    selectedCategoryCode = categoryCode,
                    searchQuery = search,
                    agentsTotal = page.total,
                    agents = page.items,
                    selectedAgent = selectedSummary ?: prev.selectedAgent,
                    selectedAgentDetail = loadedBundle?.first ?: if (preferredId == null) null else prev.selectedAgentDetail,
                    activeConversationId = loadedBundle?.second?.conversationId ?: if (preferredId == null) null else prev.activeConversationId,
                    messages = loadedBundle?.let { buildInitialMessages(it.first, it.second) }
                        ?: if (preferredId == null) emptyList() else prev.messages,
                    suggestedFollowUps = loadedBundle?.first?.openQueries ?: emptyList(),
                    infoMessage = "已同步 ${page.items.size} 个校内智能体（共 ${page.total} 个）。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectCategory(categoryCode: String?) {
        val normalized = categoryCode?.trim()?.takeIf { it.isNotEmpty() && !it.equals("ALL", ignoreCase = true) }
        updateState { it.copy(selectedCategoryCode = normalized) }
        val session = currentSession ?: return
        runAsync("正在筛选智能体分类…") {
            val (updated, page) = executeWithCsrfRecovery(session) { active ->
                client.listApps(active, categoryCode = normalized, search = state.searchQuery)
            }
            persistActiveSession(updated)
            updateState {
                it.copy(
                    sessionExpired = false,
                    csrfReady = true,
                    selectedCategoryCode = normalized,
                    agentsTotal = page.total,
                    agents = page.items,
                    infoMessage = "当前分类共 ${page.items.size} 个智能体。",
                    errorMessage = null,
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        updateState { it.copy(searchQuery = query) }
    }

    fun searchAgents(query: String = state.searchQuery) {
        val clean = query.trim()
        updateState { it.copy(searchQuery = clean) }
        val session = currentSession ?: return
        runAsync("正在检索校内智能体…") {
            val (updated, page) = executeWithCsrfRecovery(session) { active ->
                client.listApps(active, categoryCode = state.selectedCategoryCode, search = clean)
            }
            persistActiveSession(updated)
            updateState {
                it.copy(
                    sessionExpired = false,
                    csrfReady = true,
                    agentsTotal = page.total,
                    agents = page.items,
                    infoMessage = "检索到 ${page.items.size} 个智能体。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectAgent(appId: String) {
        val session = requireActiveSession() ?: return
        val summary = state.agents.firstOrNull { it.appId == appId }
        runAsync("正在加载智能体配置与对话历史…") {
            val (detail, conversation, updatedSession) = loadAgentDetailAndConversationWithSession(session, appId)
            persistActiveSession(updatedSession)
            val initialMessages = buildInitialMessages(detail, conversation)
            updateState {
                it.copy(
                    sessionExpired = false,
                    csrfReady = true,
                    selectedAgent = summary ?: it.selectedAgent,
                    selectedAgentDetail = detail,
                    activeConversationId = conversation?.conversationId,
                    messages = initialMessages,
                    suggestedFollowUps = detail.openQueries,
                    infoMessage = "已切换到「${detail.name}」" +
                        (detail.modelName.takeIf { m -> m.isNotBlank() }?.let { m -> "（$m）" }.orEmpty()),
                    errorMessage = null,
                )
            }
        }
    }

    fun startNewConversation() {
        val session = requireActiveSession() ?: return
        val appId = state.selectedAgentDetail?.appId ?: state.selectedAgent?.appId
        if (appId.isNullOrBlank()) {
            updateState { it.copy(errorMessage = "请先在左侧选择一个校内智能体") }
            return
        }
        runAsync("正在创建新对话…") {
            val (updated, newConvId) = executeWithCsrfRecovery(session) { active ->
                client.createConversation(active, appId)
            }
            persistActiveSession(updated)
            val detail = state.selectedAgentDetail
            val greeting = detail?.openMessage?.takeIf { it.isNotBlank() }?.let { openMsg ->
                listOf(
                    HiAgentChatMessage(
                        id = "open-${UUID.randomUUID()}",
                        role = HiAgentChatRole.ASSISTANT,
                        content = openMsg,
                    ),
                )
            }.orEmpty()
            updateState {
                it.copy(
                    sessionExpired = false,
                    csrfReady = true,
                    activeConversationId = newConvId,
                    messages = greeting,
                    suggestedFollowUps = detail?.openQueries.orEmpty(),
                    infoMessage = "已新建对话会话。",
                    errorMessage = null,
                )
            }
        }
    }

    fun sendChatMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return
        val session = requireActiveSession() ?: return
        val appId = state.selectedAgentDetail?.appId ?: state.selectedAgent?.appId
        if (appId.isNullOrBlank()) {
            updateState { it.copy(errorMessage = "请先在左侧选择一个校内智能体再发起对话") }
            return
        }
        if (state.chatBusy || closed.get()) return

        val userMsg = HiAgentChatMessage(
            id = "u-${UUID.randomUUID()}",
            role = HiAgentChatRole.USER,
            content = prompt,
        )
        val existingConvId = state.activeConversationId
        updateState {
            it.copy(
                chatBusy = true,
                messages = it.messages + userMsg,
                errorMessage = null,
                infoMessage = null,
            )
        }

        dispatchBackground {
            try {
                val (afterConv, convId) = if (!existingConvId.isNullOrBlank()) {
                    session to existingConvId
                } else {
                    executeWithCsrfRecovery(session) { active ->
                        client.createConversation(active, appId)
                    }
                }
                val (afterChat, reply) = executeWithCsrfRecovery(afterConv) { active ->
                    client.chatQueryInAppCenter(active, appId, convId, prompt)
                }
                persistActiveSession(afterChat)
                val assistantMsg = HiAgentChatMessage(
                    id = "a-${UUID.randomUUID()}",
                    role = HiAgentChatRole.ASSISTANT,
                    content = reply.answer,
                )
                updateState { prev ->
                    prev.copy(
                        sessionExpired = false,
                        csrfReady = true,
                        activeConversationId = reply.conversationId,
                        messages = prev.messages + assistantMsg,
                        suggestedFollowUps = if (reply.suggestedQuestions.isNotEmpty()) {
                            reply.suggestedQuestions
                        } else {
                            prev.suggestedFollowUps
                        },
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (expired: HiAgentClient.HiAgentException.SessionExpired) {
                updateState {
                    it.copy(
                        sessionExpired = true,
                        errorMessage = expired.message ?: "会话已过期，请重新登录",
                    )
                }
            } catch (csrfErr: HiAgentClient.HiAgentException.CsrfInvalid) {
                updateState {
                    it.copy(
                        csrfReady = false,
                        errorMessage = csrfErr.message ?: "CSRF 校验失败（EBADCSRFTOKEN）",
                    )
                }
            } catch (t: Throwable) {
                SafeLog.warn(logger, "desktop-hiagent chat failed: ${t.javaClass.simpleName}", t)
                updateState {
                    it.copy(
                        errorMessage = SafeLog.redactForLog(t.message)
                            .ifBlank { "发送消息失败（${t.javaClass.simpleName}）" },
                    )
                }
            } finally {
                updateState { it.copy(chatBusy = false) }
            }
        }
    }

    fun refreshGatewayToken(appKey: String = state.selectedAgentDetail?.appKey.orEmpty()) {
        val session = requireActiveSession() ?: return
        if (closed.get()) return
        updateState { it.copy(gatewayBusy = true, errorMessage = null) }
        dispatchBackground {
            try {
                val (updated, issued) = executeWithCsrfRecovery(session) { active ->
                    client.fetchAigwToken(active, appKey = appKey)
                }
                persistActiveSession(updated)
                currentGatewayToken = issued
                updateState {
                    it.copy(
                        sessionExpired = false,
                        csrfReady = true,
                        gatewayToken = issued,
                        infoMessage = "已签发 AI Gateway 短期 JWT（默认脱敏显示，1 小时内有效）。",
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (expired: HiAgentClient.HiAgentException.SessionExpired) {
                updateState {
                    it.copy(
                        sessionExpired = true,
                        errorMessage = expired.message ?: "会话已过期，请重新登录",
                    )
                }
            } catch (csrfErr: HiAgentClient.HiAgentException.CsrfInvalid) {
                updateState {
                    it.copy(
                        csrfReady = false,
                        errorMessage = csrfErr.message ?: "CSRF 校验失败（EBADCSRFTOKEN）",
                    )
                }
            } catch (t: Throwable) {
                SafeLog.warn(logger, "desktop-hiagent gateway token failed: ${t.javaClass.simpleName}", t)
                updateState {
                    it.copy(
                        errorMessage = SafeLog.redactForLog(t.message)
                            .ifBlank { "获取 AI Gateway 令牌失败（${t.javaClass.simpleName}）" },
                    )
                }
            } finally {
                updateState { it.copy(gatewayBusy = false) }
            }
        }
    }

    fun setGatewayTokenRevealed(revealed: Boolean) {
        updateState { it.copy(gatewayTokenRevealed = revealed) }
    }

    fun notifyClipboardAction(message: String) {
        updateState { it.copy(infoMessage = message, errorMessage = null) }
    }

    fun openHiAgentWeb() {
        openExternalUrl(HiAgentClient.WEB_PLAZA_URL, "agent.hit.edu.cn 智能体广场")
    }

    fun openExternalUrl(url: String, label: String = "目标页面") {
        val clean = url.trim()
        val uri = runCatching { URI(clean) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        if (uri == null || (scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            updateState { it.copy(errorMessage = "拒绝打开非法链接地址") }
            return
        }
        browserOpener(clean)
            .onSuccess { updateState { it.copy(infoMessage = "已在系统浏览器中打开$label。", errorMessage = null) } }
            .onFailure { err -> updateState { it.copy(errorMessage = "无法打开浏览器：${err.message}") } }
    }

    fun logout() {
        currentSession = null
        currentGatewayToken = null
        runCatching { sessionStore.clear() }
        updateState {
            HiAgentUiState(infoMessage = "已退出并清除本地 HiAgent 会话与网关令牌。")
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            currentGatewayToken = null
            listeners.clear()
            scope?.close()
            executor?.let { runCatching { it.shutdownNow() } }
        }
    }

    private fun verifyAndActivateSession(candidate: HiAgentSession) {
        val (afterUser, userInfo) = executeWithCsrfRecovery(candidate) { active ->
            client.fetchSelfInfo(active)
        }
        val (afterCats, categories) = executeWithCsrfRecovery(afterUser) { active ->
            client.listCategories(active)
        }
        val (afterApps, page) = executeWithCsrfRecovery(afterCats) { active ->
            client.listApps(active, categoryCode = state.selectedCategoryCode, search = state.searchQuery)
        }
        val savedSession = afterApps.copy(
            verifiedAtMillis = System.currentTimeMillis(),
            userName = userInfo.userName,
            displayName = userInfo.displayName,
            roleName = userInfo.roleName,
            tenantId = userInfo.tenantId,
            tenantName = userInfo.tenantName,
        )
        persistActiveSession(savedSession)

        val firstSummary = page.items.firstOrNull()
        val loaded = firstSummary?.let { loadAgentDetailAndConversation(savedSession, it.appId) }

        updateState { prev ->
            prev.copy(
                loggedIn = true,
                sessionExpired = false,
                csrfReady = savedSession.csrfToken.isNotBlank(),
                verifiedAtText = formatTimestamp(savedSession.verifiedAtMillis),
                userInfo = userInfo,
                categories = categories,
                agentsTotal = page.total,
                agents = page.items,
                selectedAgent = firstSummary,
                selectedAgentDetail = loaded?.first,
                activeConversationId = loaded?.second?.conversationId,
                messages = loaded?.let { buildInitialMessages(it.first, it.second) }.orEmpty(),
                suggestedFollowUps = loaded?.first?.openQueries.orEmpty(),
                infoMessage = "已连接 agent.hit.edu.cn" +
                    (userInfo.displayName?.takeIf { it.isNotBlank() }?.let { "（$it · ${userInfo.roleName.orEmpty()}）" }.orEmpty()) +
                    "，加载 ${page.items.size} 个官方智能体。",
                errorMessage = null,
            )
        }
    }

    private fun loadAgentDetailAndConversation(
        session: HiAgentSession,
        appId: String,
    ): Pair<HiAgentAppDetail, HiAgentConversation?>? =
        runCatching {
            val (detail, conv, _) = loadAgentDetailAndConversationWithSession(session, appId)
            detail to conv
        }.getOrNull()

    private fun loadAgentDetailAndConversationWithSession(
        session: HiAgentSession,
        appId: String,
    ): Triple<HiAgentAppDetail, HiAgentConversation?, HiAgentSession> {
        val (afterDetail, detail) = executeWithCsrfRecovery(session) { active ->
            client.getAppDetail(active, appId)
        }
        val (afterConv, conv) = runCatching {
            val (s, c) = executeWithCsrfRecovery(afterDetail) { active ->
                client.getLastConversation(active, appId)
            }
            s to c
        }.getOrElse { err ->
            if (err is HiAgentClient.HiAgentException.SessionExpired) throw err
            afterDetail to null
        }
        return Triple(detail, conv, afterConv)
    }

    private fun buildInitialMessages(
        detail: HiAgentAppDetail,
        conversation: HiAgentConversation?,
    ): List<HiAgentChatMessage> {
        val existing = conversation?.messages.orEmpty()
        if (existing.isNotEmpty()) return existing
        val openMsg = detail.openMessage.trim()
        if (openMsg.isEmpty()) return emptyList()
        return listOf(
            HiAgentChatMessage(
                id = "open-${detail.appId}",
                role = HiAgentChatRole.ASSISTANT,
                content = openMsg,
            ),
        )
    }

    private fun <T> executeWithCsrfRecovery(
        session: HiAgentSession,
        block: (HiAgentSession) -> T,
    ): Pair<HiAgentSession, T> {
        val ensured = client.ensureCsrf(session)
        return try {
            ensured to block(ensured)
        } catch (_: HiAgentClient.HiAgentException.CsrfInvalid) {
            val refreshedBundle = client.prefetchCsrf(ensured.baseUrl, ensured.cookies)
            val refreshedSession = ensured.copy(
                cookies = refreshedBundle.cookies,
                csrfToken = refreshedBundle.csrfToken,
            )
            refreshedSession to block(refreshedSession)
        }
    }

    private fun persistActiveSession(session: HiAgentSession) {
        currentSession = session
        runCatching { sessionStore.save(session) }
            .onFailure { err ->
                SafeLog.warn(logger, "desktop-hiagent failed to persist session: ${err.javaClass.simpleName}", err)
            }
    }

    private fun requireActiveSession(): HiAgentSession? {
        val session = currentSession
        if (session == null) {
            updateState { it.copy(errorMessage = "尚未连接 agent.hit.edu.cn，请先完成 CAS 一键登录或粘贴凭据") }
            return null
        }
        return session
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        dispatchBackground {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (expired: HiAgentClient.HiAgentException.SessionExpired) {
                updateState {
                    it.copy(
                        sessionExpired = true,
                        errorMessage = expired.message ?: "HiAgent 会话已过期，请重新登录",
                        infoMessage = null,
                    )
                }
            } catch (csrfErr: HiAgentClient.HiAgentException.CsrfInvalid) {
                updateState {
                    it.copy(
                        csrfReady = false,
                        errorMessage = csrfErr.message ?: "CSRF 校验失败（EBADCSRFTOKEN）",
                        infoMessage = null,
                    )
                }
            } catch (t: Throwable) {
                SafeLog.warn(logger, "desktop-hiagent operation failed: ${t.javaClass.simpleName}", t)
                updateState {
                    it.copy(
                        errorMessage = SafeLog.redactForLog(t.message)
                            .ifBlank { "请求失败（${t.javaClass.simpleName}）" },
                        infoMessage = null,
                    )
                }
            } finally {
                updateState { it.copy(busy = false, busyMessage = null) }
            }
        }
    }

    private fun dispatchBackground(block: () -> Unit) {
        val wrapped = {
            if (!closed.get()) {
                block()
            }
        }
        if (executor != null) {
            executor.execute(wrapped)
        } else {
            scope?.launch { wrapped() }
        }
    }

    private fun formatTimestamp(millis: Long): String? {
        if (millis <= 0L) return null
        return Instant.ofEpochMilli(millis).atZone(zone).format(TIME_FORMATTER)
    }

    companion object {
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        fun buildWebLoginRequest(): DesktopWebLoginRequest = DesktopWebLoginRequest(
            title = "校内免费 AI 算力 · CAS 一键登录",
            entryUrl = HiAgentClient.CAS_LOGIN_ENTRY_URL,
            targetHosts = setOf("agent.hit.edu.cn"),
            targetPathPrefixes = setOf("/product/llm"),
            blockedPathSubstrings = setOf("/login", "/login-success", "/authserver", "/api/auth", "/logout"),
            cookieDomains = setOf("agent.hit.edu.cn"),
            requiredCookieNames = setOf(HiAgentClient.CSRF_COOKIE_NAME),
            allowedCookieNames = emptySet(),
            preferSilentCasReuse = true,
        )

        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开浏览器" }
            desktop.browse(URI(url))
        }
    }
}
