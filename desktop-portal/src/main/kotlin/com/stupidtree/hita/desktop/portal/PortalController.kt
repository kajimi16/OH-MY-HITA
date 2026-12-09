package com.stupidtree.hita.desktop.portal

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import java.awt.Desktop
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class PortalController(
    private val client: PortalClient,
    private val sessionStore: PortalSessionStore,
    private val logger: DesktopLogger,
    private val webLoginService: DesktopWebLoginService? = null,
    private val writeConsentService: DesktopWriteConsentService? = null,
    private val baseUrl: String = PortalClient.DEFAULT_BASE_URL,
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "desktop-portal-worker").apply { isDaemon = true }
    },
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(PortalUiState) -> Unit>()

    @Volatile
    private var currentSession: PortalSession? = null

    @Volatile
    private var state: PortalUiState = PortalUiState(
        writeConsentAccepted = writeConsentService?.isAccepted() == true,
    )

    private val consentUnsubscribe: (() -> Unit)? = writeConsentService?.addListener { accepted ->
        updateState { it.copy(writeConsentAccepted = accepted) }
    }

    val webLoginAvailable: Boolean get() = webLoginService?.available == true
    val webLoginBrowserName: String? get() = webLoginService?.browserName

    init {
        restoreSavedSession()
    }

    fun currentState(): PortalUiState = state

    fun addListener(listener: (PortalUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (PortalUiState) -> PortalUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        listeners.forEach { runCatching { it(next) } }
    }

    private fun restoreSavedSession() {
        val saved = runCatching { sessionStore.load() }.getOrNull() ?: return
        currentSession = saved
        val restoredProfile = if (!saved.userName.isNullOrBlank() || !saved.loginName.isNullOrBlank()) {
            PortalUserProfile(name = saved.userName, loginName = saved.loginName)
        } else {
            null
        }
        updateState {
            it.copy(
                loggedIn = true,
                sessionExpired = false,
                verifiedAtText = formatTimestamp(saved.verifiedAtMillis),
                userProfile = restoredProfile,
                infoMessage = "已恢复本地门户会话，可点击「刷新数据」读取最新校园卡、资讯与场馆信息。",
            )
        }
    }

    fun isWriteConsentAccepted(): Boolean = writeConsentService?.isAccepted() == true

    fun writeConsentSummary(): String =
        writeConsentService?.consentSummary() ?: DesktopWriteConsentService.RISK_DISCLAIMER_ZH

    fun acceptWriteConsent() {
        val service = writeConsentService
        if (service == null) {
            updateState { it.copy(errorMessage = "当前宿主未提供写操作风险协议服务") }
            return
        }
        service.accept()
        updateState {
            it.copy(
                writeConsentAccepted = service.isAccepted(),
                infoMessage = "已同意写操作风险协议，可进行内置预约操作。",
                errorMessage = null,
            )
        }
    }

    fun openAutoLogin() {
        val service = webLoginService
        if (service == null || !service.available) {
            updateState { it.copy(errorMessage = "当前环境不可用浏览器弹窗登录，请展开手动凭据粘贴 token 或回调链接") }
            return
        }
        runAsync("正在打开独立统一身份认证登录窗…") {
            when (val result = service.login(buildWebLoginRequest())) {
                is DesktopWebLoginResult.Completed -> handleWebLoginCompleted(result)
                DesktopWebLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消门户登录。") }
                is DesktopWebLoginResult.Unavailable -> updateState {
                    it.copy(errorMessage = "桌面独立登录窗口不可用：${result.reason}")
                }
                is DesktopWebLoginResult.Failed -> updateState {
                    it.copy(errorMessage = "门户登录未完成：${result.reason}")
                }
            }
        }
    }

    private fun handleWebLoginCompleted(result: DesktopWebLoginResult.Completed) {
        val ticket = result.queryParams["t"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: PortalClient.extractTicketFromInput(result.finalUrl)
        if (!ticket.isNullOrBlank()) {
            val exchanged = client.exchangeTicket(ticket, targetBaseUrl = baseUrl)
            verifyAndActivateSession(exchanged)
            return
        }
        val localToken = result.localStorage.entries
            .firstOrNull { (k, v) -> k.lowercase() in LOCAL_STORAGE_TOKEN_KEYS && v.isNotBlank() }
            ?.value
            ?: result.localStorage.values.firstOrNull { it.isNotBlank() }
        if (!localToken.isNullOrBlank()) {
            val cleanToken = PortalClient.unwrapTokenValue(localToken)
            verifyAndActivateSession(
                PortalSession(
                    baseUrl = baseUrl,
                    token = cleanToken,
                    verifiedAtMillis = System.currentTimeMillis(),
                ),
            )
            return
        }
        throw PortalClient.PortalException.Protocol("独立登录窗未捕获到 CAS 票据 t 或门户 token")
    }

    fun submitManualCredential(rawInput: String, treatAsTicket: Boolean = false) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            updateState { it.copy(errorMessage = "请输入 token 或包含 ?t= 的回调链接") }
            return
        }
        runAsync("正在验证门户凭据…") {
            val extractedTicket = PortalClient.extractTicketFromInput(trimmed)
            val candidate = if (treatAsTicket || extractedTicket != null) {
                val ticket = extractedTicket ?: trimmed
                client.exchangeTicket(ticket, targetBaseUrl = baseUrl)
            } else {
                val cleanToken = PortalClient.unwrapTokenValue(trimmed)
                PortalSession(
                    baseUrl = baseUrl,
                    token = cleanToken,
                    verifiedAtMillis = System.currentTimeMillis(),
                )
            }
            verifyAndActivateSession(candidate)
        }
    }

    fun refreshAll() {
        val session = requireActiveSession() ?: return
        runAsync("正在同步校园卡、资讯、借阅与校内应用…") {
            verifyAndActivateSession(session)
        }
    }

    fun refreshCard(
        pageNum: Int = 1,
        pageSize: Int = 20,
        beginTime: String? = null,
        endTime: String? = null,
    ) {
        val session = requireActiveSession() ?: return
        runAsync("正在查询校园卡余额与消费流水…") {
            val summary = client.fetchCardSummary(session, includeSpending = true)
            val txPage = client.fetchCardTransactions(
                session = session,
                pageNum = pageNum,
                pageSize = pageSize,
                beginTime = beginTime,
                endTime = endTime,
            )
            updateState {
                it.copy(
                    sessionExpired = false,
                    cardSummary = summary,
                    transactionsPage = txPage,
                    infoMessage = "校园卡余额 ￥${summary.balanceYuan}（${summary.cardStatus}），共 ${txPage.total} 条流水。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectNewsCategory(category: PortalNewsCategory, pageNum: Int = 1, pageSize: Int = 15) {
        val session = requireActiveSession() ?: return
        runAsync("正在加载${category.label}…") {
            val items = client.fetchNewsFeed(session, category, pageNum = pageNum, pageSize = pageSize)
            updateState {
                it.copy(
                    sessionExpired = false,
                    selectedNewsCategory = category,
                    newsPageNum = pageNum.coerceAtLeast(1),
                    newsByCategory = it.newsByCategory + (category to items),
                    infoMessage = "已加载「${category.label}」第 ${pageNum.coerceAtLeast(1)} 页（${items.size} 条）。",
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshLife(applyStatus: String = state.applyStatusFilter, pageNum: Int = 1, pageSize: Int = 20) {
        val session = requireActiveSession() ?: return
        val normalizedStatus = if (applyStatus == "1") "1" else "0"
        runAsync("正在查询图书借阅与办事申请…") {
            val borrows = client.fetchBookBorrows(session, pageNum = pageNum, pageSize = pageSize)
            val applies = client.fetchMyApplies(session, status = normalizedStatus, pageNum = pageNum, pageSize = pageSize)
            updateState {
                it.copy(
                    sessionExpired = false,
                    bookBorrows = borrows,
                    applyStatusFilter = normalizedStatus,
                    myApplies = applies,
                    infoMessage = "图书借阅 ${borrows.items.size} 条，办事申请 ${applies.items.size} 条。",
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshApps() {
        val session = requireActiveSession() ?: return
        runAsync("正在加载校内应用目录…") {
            val hot = runCatching { client.fetchHotAppEntrances(session) }.getOrElse { err ->
                if (err is PortalClient.PortalException.SessionExpired) throw err
                emptyList()
            }
            val all = client.fetchAppEntrances(session)
            updateState {
                it.copy(
                    sessionExpired = false,
                    hotApps = hot,
                    allApps = all,
                    infoMessage = "已加载 ${all.size} 个校内应用入口（热门 ${hot.size} 个）。",
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshBadminton(courtId: String? = state.selectedCourtId) {
        val session = requireActiveSession() ?: return
        runAsync("正在查询羽毛球场地与可预约时段…") {
            val courts = client.fetchBadmintonCourts(session)
            val bizUser = runCatching { client.fetchBadmintonUserInfo(session) }.getOrElse { err ->
                if (err is PortalClient.PortalException.SessionExpired) throw err
                null
            }
            val targetId = courtId?.takeIf { id -> courts.any { it.id == id } } ?: courts.firstOrNull()?.id
            val days = if (targetId != null) {
                client.fetchBadmintonOptionalTimes(session, targetId)
            } else {
                emptyList()
            }
            updateState {
                it.copy(
                    sessionExpired = false,
                    badmintonUser = bizUser ?: it.badmintonUser,
                    badmintonCourts = courts,
                    selectedCourtId = targetId,
                    badmintonDays = days,
                    infoMessage = "已加载 ${courts.size} 片羽毛球场地。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectBadmintonCourt(courtId: String) {
        val session = requireActiveSession() ?: return
        runAsync("正在查询场地可预约时段…") {
            val days = client.fetchBadmintonOptionalTimes(session, courtId)
            updateState {
                it.copy(
                    sessionExpired = false,
                    selectedCourtId = courtId,
                    badmintonDays = days,
                    infoMessage = "已切换场地并刷新 ${days.size} 天时段。",
                    errorMessage = null,
                )
            }
        }
    }

    fun requestBadmintonCaptcha() {
        val session = requireActiveSession() ?: return
        if (!ensureWriteConsent("获取预约滑块验证码")) return
        runAsync("正在获取人工滑块验证码…") {
            val challenge = client.fetchBadmintonCaptcha(session)
            updateState {
                it.copy(
                    badmintonCaptcha = challenge,
                    badmintonCaptchaVerified = false,
                    infoMessage = "请手动拖动滑块完成拼图校验后提交预约。",
                    errorMessage = null,
                )
            }
        }
    }

    fun clearBadmintonCaptcha() {
        updateState { it.copy(badmintonCaptcha = null, badmintonCaptchaVerified = false) }
    }

    fun saveBadmintonDraft(payload: BadmintonBookingPayload) {
        val session = requireActiveSession() ?: return
        if (!ensureWriteConsent("暂存羽毛球预约草稿")) return
        runAsync("正在暂存羽毛球预约草稿…") {
            val result = client.saveBadmintonDraft(session, payload)
            updateState {
                it.copy(
                    lastBookingResult = result,
                    infoMessage = "草稿已保存：${result.message}${result.applyId?.let { id -> "（单号 $id）" }.orEmpty()}",
                    errorMessage = null,
                )
            }
        }
    }

    fun verifyAndConfirmBadmintonBooking(
        payload: BadmintonBookingPayload,
        captchaToken: String,
        captchaX: Int,
    ) {
        val session = requireActiveSession() ?: return
        if (!ensureWriteConsent("提交羽毛球场地预约")) return
        runAsync("正在校验滑块并提交羽毛球场地预约…") {
            client.verifyBadmintonCaptcha(session, captchaToken, captchaX)
            val result = client.confirmBadmintonBooking(session, payload, captchaToken, captchaX)
            val refreshedDays = runCatching {
                client.fetchBadmintonOptionalTimes(session, payload.bdmId)
            }.getOrNull()
            updateState {
                it.copy(
                    badmintonCaptcha = null,
                    badmintonCaptchaVerified = true,
                    lastBookingResult = result,
                    badmintonDays = refreshedDays ?: it.badmintonDays,
                    infoMessage = "${result.message}${result.applyId?.let { id -> "（预约单号 $id）" }.orEmpty()}",
                    errorMessage = null,
                )
            }
        }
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

    fun openBadmintonBizPortal() {
        openExternalUrl(PortalClient.BIZ_PORTAL_URL, "羽毛球预约网页（/biz/）")
    }

    fun openPortalHome() {
        openExternalUrl(PortalClient.PORTAL_ENTRY_URL, "综合信息门户")
    }

    fun logout() {
        currentSession = null
        runCatching { sessionStore.clear() }
        updateState { prev ->
            PortalUiState(
                writeConsentAccepted = prev.writeConsentAccepted,
                infoMessage = "已退出并清除本地门户会话。",
            )
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { consentUnsubscribe?.invoke() }
            listeners.clear()
            runCatching { executor.shutdownNow() }
        }
    }

    private fun verifyAndActivateSession(candidate: PortalSession) {
        val profile = runCatching { client.fetchUserProfile(candidate) }.getOrElse { err ->
            if (err is PortalClient.PortalException.SessionExpired) throw err
            null
        }
        val cardSummary = client.fetchCardSummary(candidate, includeSpending = true)
        val transactions = runCatching {
            client.fetchCardTransactions(candidate, pageNum = 1, pageSize = 20)
        }.getOrElse { err ->
            if (err is PortalClient.PortalException.SessionExpired) throw err
            null
        }
        val savedSession = candidate.copy(
            verifiedAtMillis = System.currentTimeMillis(),
            userName = profile?.name,
            loginName = profile?.loginName,
        )
        sessionStore.save(savedSession)
        currentSession = savedSession

        val initialNews = runCatching {
            client.fetchNewsFeed(savedSession, PortalNewsCategory.WORK_NOTICE, pageNum = 1, pageSize = 15)
        }.getOrNull()

        updateState { prev ->
            prev.copy(
                loggedIn = true,
                sessionExpired = false,
                verifiedAtText = formatTimestamp(savedSession.verifiedAtMillis),
                userProfile = profile ?: prev.userProfile,
                cardSummary = cardSummary,
                transactionsPage = transactions ?: prev.transactionsPage,
                newsByCategory = if (initialNews != null) {
                    prev.newsByCategory + (PortalNewsCategory.WORK_NOTICE to initialNews)
                } else {
                    prev.newsByCategory
                },
                infoMessage = "门户已连接${profile?.name?.let { "：$it" }.orEmpty()}，校园卡余额 ￥${cardSummary.balanceYuan}。",
                errorMessage = null,
            )
        }
    }

    private fun requireActiveSession(): PortalSession? {
        val session = currentSession
        if (session == null) {
            updateState { it.copy(errorMessage = "尚未登录综合信息门户，请先完成 CAS 登录") }
            return null
        }
        return session
    }

    private fun ensureWriteConsent(actionName: String): Boolean {
        val accepted = writeConsentService?.isAccepted() == true
        updateState { it.copy(writeConsentAccepted = accepted) }
        if (!accepted) {
            updateState {
                it.copy(
                    errorMessage = "请先阅读并同意《写操作风险协议》后再执行「$actionName」，或点击「浏览器打开预约页」。",
                )
            }
            return false
        }
        return true
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        executor.execute {
            if (closed.get()) return@execute
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (expired: PortalClient.PortalException.SessionExpired) {
                updateState {
                    it.copy(
                        sessionExpired = true,
                        errorMessage = expired.message ?: "门户会话已过期，请重新登录",
                        infoMessage = null,
                    )
                }
            } catch (t: Throwable) {
                SafeLog.warn(logger, "desktop-portal operation failed: ${t.javaClass.simpleName}")
                updateState {
                    it.copy(
                        errorMessage = t.message ?: "请求失败（${t.javaClass.simpleName}）",
                        infoMessage = null,
                    )
                }
            } finally {
                updateState { it.copy(busy = false, busyMessage = null) }
            }
        }
    }

    private fun formatTimestamp(millis: Long): String? {
        if (millis <= 0L) return null
        return Instant.ofEpochMilli(millis).atZone(zone).format(TIME_FORMATTER)
    }

    companion object {
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private val LOCAL_STORAGE_TOKEN_KEYS = setOf("token", "admin-token", "portaltoken", "access_token")

        fun buildWebLoginRequest(): DesktopWebLoginRequest = DesktopWebLoginRequest(
            title = "综合信息门户 · CAS 一键登录",
            entryUrl = PortalClient.PORTAL_ENTRY_URL,
            targetHosts = setOf("dxcdp.hitsz.edu.cn"),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = setOf("login", "authserver", "/logout"),
            cookieDomains = setOf("dxcdp.hitsz.edu.cn"),
            requiredCookieNames = emptySet(),
            allowedCookieNames = emptySet(),
            preferSilentCasReuse = true,
            captureQueryParams = setOf("t"),
        )

        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开浏览器" }
            desktop.browse(URI(url))
        }
    }
}
