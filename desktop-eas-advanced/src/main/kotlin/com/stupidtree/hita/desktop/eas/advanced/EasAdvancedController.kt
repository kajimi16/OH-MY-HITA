package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasException
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.eas.hitsz.HitszWebLoginFactory
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

enum class EasAdvancedTab(val label: String) {
    EXAMS("考试与座位"),
    CREDITS_PLAN("学分与培养方案"),
    CALENDAR_CATALOG("校历与全校课表"),
    LIMS("实验课表 LIMS"),
    TOOLS_WRITE("快捷工具与选课"),
}

data class EasAdvancedUiState(
    val activeTab: EasAdvancedTab = EasAdvancedTab.EXAMS,
    val endpointMode: EasEndpointMode = EasEndpointMode.DIRECT,
    val webLoggedIn: Boolean = false,
    val webSessionExpired: Boolean = false,
    val webBaseUrl: String? = null,
    val mobileLoggedIn: Boolean = false,
    val limsLoggedIn: Boolean = false,
    val limsSessionExpired: Boolean = false,
    val profile: EasStudentProfile? = null,
    val sharedSessionAvailable: Boolean = false,
    val importerAvailable: Boolean = false,
    val writeConsentAccepted: Boolean = false,
    val writeConsentSummary: String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
    val terms: List<EasTerm> = emptyList(),
    val selectedTermKey: String? = null,
    val exams: List<EasExamItem> = emptyList(),
    val creditProgress: CreditProgressBundle? = null,
    val selectedModuleId: String? = null,
    val selectedModuleCourses: List<CreditPlanCourseItem> = emptyList(),
    val plans: List<CurriculumPlanSummary> = emptyList(),
    val planPostgradMode: Boolean = false,
    val selectedPlan: CurriculumPlanSummary? = null,
    val postgradGroups: List<PostgradCourseGroup> = emptyList(),
    val selectedPostgradGroupId: String? = null,
    val planCourses: List<CurriculumCourseItem> = emptyList(),
    val calendarMonths: List<CalendarMonth> = emptyList(),
    val catalogCourses: List<CatalogCourseItem> = emptyList(),
    val schoolTasks: List<SchoolTaskItem> = emptyList(),
    val lotteryResults: List<LotteryResultItem> = emptyList(),
    val limsTerm: LimsTermInfo? = null,
    val limsSessions: List<LimsLabSession> = emptyList(),
    val limsExcludedTheoryCount: Int = 0,
    val limsExcludedExamCount: Int = 0,
    val limsTermStartDateInput: String = "",
    val limsImportMode: DesktopTimetableImportMode = DesktopTimetableImportMode.UPSERT,
    val lastLimsImportResult: com.stupidtree.hita.desktop.api.DesktopTimetableImportResult? = null,
    val favorites: List<EasFavoriteItem> = emptyList(),
    val menuNodes: List<EasMenuNode> = emptyList(),
    val scheduleCategories: List<EasScheduleCategory> = emptyList(),
    val personalSchedules: List<EasScheduleItem> = emptyList(),
    val mobileEnrolledCourses: List<MobileEnrolledCourse> = emptyList(),
    val mobileSelectableCourses: List<MobileSelectableCourse> = emptyList(),
    val lastVerifiedAtText: String? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
) {
    val selectedTerm: EasTerm?
        get() = terms.firstOrNull { it.termKey == selectedTermKey } ?: terms.firstOrNull()
}

/**
 * 教务进阶与实验课表控制器（纯 JVM，不依赖 Compose，方便无头测试）。
 */
class EasAdvancedController(
    internal val client: EasAdvancedClient,
    internal val storage: EasAdvancedStorage,
    internal val logger: DesktopLogger,
    internal val importerProvider: () -> DesktopTimetableImporter? = { null },
    internal val webLogin: DesktopWebLoginService? = null,
    internal val sharedSessions: DesktopSharedSessionStore? = null,
    internal val writeConsent: DesktopWriteConsentService? = null,
    internal val onAgendaChanged: () -> Unit = {},
    internal val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    internal val clipboardCopier: (String) -> Result<Unit> = ::defaultCopyToClipboard,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "desktop-eas-advanced-worker").apply { isDaemon = true }
    },
    internal val zone: ZoneId = LimsTimetableMapper.DEFAULT_ZONE,
    internal val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    internal val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(EasAdvancedUiState) -> Unit>()

    @Volatile
    internal var webSession: EasWebSession? = null

    @Volatile
    internal var mobileSession: EasMobileSession? = null

    @Volatile
    internal var limsSession: LimsSession? = null

    @Volatile
    private var loggedOutEasByUser: Boolean = false

    @Volatile
    private var state: EasAdvancedUiState = EasAdvancedUiState(
        importerAvailable = importerProvider() != null,
        writeConsentAccepted = writeConsent?.isAccepted() ?: false,
        writeConsentSummary = writeConsent?.consentSummary() ?: DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
    )

    private val sharedSessionUnsubscribe: () -> Unit
    private val consentUnsubscribe: () -> Unit

    init {
        restoreLocalState()
        consentUnsubscribe = writeConsent?.addListener { accepted ->
            if (!closed.get()) {
                updateState {
                    it.copy(
                        writeConsentAccepted = accepted,
                        writeConsentSummary = writeConsent.consentSummary(),
                    )
                }
            }
        } ?: {}

        val initialShared = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)
        if (initialShared != null) {
            updateState { it.copy(sharedSessionAvailable = true) }
        }
        sharedSessionUnsubscribe = sharedSessions?.addListener(DesktopSharedSessionScopes.HITSZ_EAS) { incoming ->
            if (closed.get()) return@addListener
            updateState { it.copy(sharedSessionAvailable = incoming != null) }
            if (incoming != null &&
                incoming.sourcePluginId != EasAdvancedDesktopPlugin.PLUGIN_ID &&
                !loggedOutEasByUser
            ) {
                adoptSharedSession(incoming, autoTriggered = true)
            }
        } ?: {}

        if (initialShared != null && !loggedOutEasByUser) {
            adoptSharedSession(initialShared, autoTriggered = true)
        }
    }

    fun currentState(): EasAdvancedUiState = state

    fun addListener(listener: (EasAdvancedUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    internal fun updateState(transform: (EasAdvancedUiState) -> EasAdvancedUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        for (listener in listeners) {
            runCatching { listener(next) }
        }
    }

    private fun restoreLocalState() {
        val savedWeb = runCatching { storage.loadWebSession() }.getOrNull()
        val savedMobile = runCatching { storage.loadMobileSession() }.getOrNull()
        val savedLims = runCatching { storage.loadLimsSession() }.getOrNull()
        val savedCache = runCatching { storage.loadCache() }.getOrNull()

        webSession = savedWeb
        mobileSession = savedMobile
        limsSession = savedLims

        val mode = if (savedWeb?.baseUrl?.contains(HitszEasPolicy.PROXY_HOST) == true) {
            EasEndpointMode.PROXY
        } else {
            EasEndpointMode.DIRECT
        }
        val defaultStartDate = savedCache?.limsTermStartDate
            ?: savedCache?.terms?.firstOrNull { it.isCurrent }?.startDate
            ?: LocalDate.now(zone).let(LimsTimetableMapper::normalizeToMonday).toString()

        updateState {
            it.copy(
                endpointMode = mode,
                webLoggedIn = savedWeb != null,
                webBaseUrl = savedWeb?.baseUrl,
                mobileLoggedIn = savedMobile != null,
                limsLoggedIn = savedLims != null,
                profile = savedWeb?.profile ?: savedMobile?.profile,
                terms = savedCache?.terms.orEmpty(),
                selectedTermKey = savedCache?.selectedTermKey ?: savedCache?.terms?.firstOrNull()?.termKey,
                exams = savedCache?.exams.orEmpty(),
                creditProgress = savedCache?.creditProgress,
                calendarMonths = savedCache?.calendarMonths.orEmpty(),
                limsTerm = savedCache?.limsTerm,
                limsSessions = savedCache?.limsSessions.orEmpty(),
                limsTermStartDateInput = defaultStartDate,
                lastVerifiedAtText = savedWeb?.verifiedAtMillis?.takeIf { t -> t > 0L }?.let { formatEasTimestamp(it, zone) }
                    ?: savedMobile?.verifiedAtMillis?.takeIf { t -> t > 0L }?.let { formatEasTimestamp(it, zone) },
            )
        }
        if (savedWeb != null) {
            SafeLog.info(logger, "restored Web EAS session (${HitszCookieSanitizer.redactForLog(savedWeb.cookies)})")
        }
        if (savedMobile != null) {
            SafeLog.info(logger, "restored Mobile EAS token session (${HitszCookieSanitizer.redactForLog(savedMobile.cookies)})")
        }
        if (savedLims != null) {
            SafeLog.info(logger, "restored LIMS session (${HitszCookieSanitizer.redactForLog(savedLims.cookies)})")
        }
        if (!savedCache?.exams.isNullOrEmpty()) {
            onAgendaChanged()
        }
    }

    // ---- UI Navigation & Preferences ----

    fun selectTab(tab: EasAdvancedTab) {
        updateState { it.copy(activeTab = tab, errorMessage = null) }
    }

    fun selectEndpointMode(mode: EasEndpointMode) {
        updateState { it.copy(endpointMode = mode, errorMessage = null) }
    }

    fun selectTerm(termKey: String) {
        updateState { it.copy(selectedTermKey = termKey, errorMessage = null) }
    }

    fun updateLimsTermStartDate(text: String) {
        updateState { it.copy(limsTermStartDateInput = text) }
    }

    fun selectLimsImportMode(mode: DesktopTimetableImportMode) {
        updateState { it.copy(limsImportMode = mode) }
    }

    fun examAgendaItems(nowMillis: Long = clockMillis()): List<DesktopAgendaItem> {
        if (closed.get()) return emptyList()
        return LimsTimetableMapper.toExamAgendaItems(state.exams, nowMillis = nowMillis, zone = zone)
    }

    // ---- Multi-Auth: Web EAS (CAS / Cookie / SharedSession), Mobile mjw, Lab LIMS ----

    val webLoginAvailable: Boolean get() = webLogin?.available == true
    val webLoginBrowserName: String? get() = webLogin?.browserName

    fun openWebAutoLogin() {
        val service = webLogin
        if (closed.get() || state.busy) return
        if (service == null || !service.available) {
            updateState { it.copy(errorMessage = "未检测到可用独立登录窗组件，请点击「打开原教务网页」或粘贴 Cookie。") }
            return
        }
        loggedOutEasByUser = false
        val mode = state.endpointMode
        val title = if (mode == EasEndpointMode.PROXY) "教务进阶（校外代理）· 一键登录" else "教务进阶 · 一键登录深圳教务"
        val request = HitszWebLoginFactory.buildWebLoginRequest(mode.toHitszMode(), title = title)
            .copy(preferSilentCasReuse = true)
        runAsync("正在等待独立登录窗完成深圳教务认证…") {
            when (val result = service.login(request)) {
                is DesktopWebLoginResult.Completed -> {
                    val clean = HitszCookieSanitizer.validateMap(result.cookies, requireSessionKeys = true)
                    verifyAndSaveWebSession(EasWebSession(baseUrl = mode.baseUrl, cookies = clean))
                }
                DesktopWebLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消独立窗口登录。") }
                is DesktopWebLoginResult.Unavailable -> updateState { it.copy(errorMessage = result.reason) }
                is DesktopWebLoginResult.Failed -> updateState { it.copy(errorMessage = result.reason) }
            }
        }
    }

    fun loginWebWithCookie(rawCookieInput: String) {
        val clean = try {
            HitszCookieSanitizer.parseAndValidate(rawCookieInput, requireSessionKeys = true)
        } catch (e: HitszEasException.InvalidCookie) {
            updateState { it.copy(errorMessage = e.message, infoMessage = null) }
            return
        }
        loggedOutEasByUser = false
        val candidates = HitszWebLoginFactory.buildCookieBaseUrlCandidates(clean, state.endpointMode.toHitszMode())
        val baseUrl = candidates.first()
        val fallbackBaseUrl = candidates.getOrNull(1)
        SafeLog.info(logger, "verifying Web EAS cookie (${HitszCookieSanitizer.redactForLog(clean)})")
        runAsync("正在验证 Web 教务会话并加载学期列表…") {
            try {
                verifyAndSaveWebSession(EasWebSession(baseUrl = baseUrl, cookies = clean))
            } catch (primaryErr: EasAdvancedException.SessionExpired) {
                if (fallbackBaseUrl == null || closed.get() || Thread.currentThread().isInterrupted) {
                    throw primaryErr
                }
                try {
                    verifyAndSaveWebSession(EasWebSession(baseUrl = fallbackBaseUrl, cookies = clean))
                } catch (fallbackErr: Throwable) {
                    if (fallbackErr is CancellationException) throw fallbackErr
                    throw primaryErr
                }
            }
        }
    }

    fun loginMobileWithCredentials(username: String, password: String) {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            updateState { it.copy(errorMessage = "请输入学号和密码") }
            return
        }
        if (closed.get() || state.busy) return
        loggedOutEasByUser = false
        SafeLog.info(logger, "logging into Mobile EAS via LDAP credentials")
        runAsync("正在登录移动教务 (mjw) 并获取学期…") {
            val loginCall = client.loginMobileWithCredentials(cleanUser, password)
            val termsCall = client.fetchMobileTerms(loginCall.session)
            val activeMobile = termsCall.session.copy(profile = loginCall.value)
            mobileSession = activeMobile
            storage.saveMobileSession(activeMobile)
            publishSharedFromSessions()
            val chosenTerm = termsCall.value.firstOrNull { it.isCurrent } ?: termsCall.value.firstOrNull()
            val mergedTerms = mergeEasTerms(state.terms, termsCall.value)
            updateState {
                it.copy(
                    mobileLoggedIn = true,
                    profile = it.profile ?: loginCall.value,
                    terms = mergedTerms,
                    selectedTermKey = it.selectedTermKey ?: chosenTerm?.termKey,
                    lastVerifiedAtText = formatEasTimestamp(activeMobile.verifiedAtMillis, zone),
                    infoMessage = "移动教务 (mjw) 已连接，可执行移动端考试查询与选课车操作。",
                    errorMessage = null,
                )
            }
            persistCache()
        }
    }

    fun connectFromSharedSession(autoTriggered: Boolean = false) {
        val shared = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)
        if (shared == null) {
            if (!autoTriggered) {
                updateState { it.copy(errorMessage = "当前没有可复用的教务共享会话，请先登录教务。") }
            }
            return
        }
        if (!autoTriggered) loggedOutEasByUser = false
        adoptSharedSession(shared, autoTriggered = autoTriggered)
    }

    fun logoutAllAndClear() {
        loggedOutEasByUser = true
        webSession = null
        mobileSession = null
        limsSession = null
        runCatching { storage.clearAll() }
        runCatching { sharedSessions?.clear(DesktopSharedSessionScopes.HITSZ_EAS) }
        updateState {
            EasAdvancedUiState(
                activeTab = it.activeTab,
                endpointMode = it.endpointMode,
                importerAvailable = importerProvider() != null,
                writeConsentAccepted = writeConsent?.isAccepted() ?: false,
                writeConsentSummary = writeConsent?.consentSummary() ?: DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
                sharedSessionAvailable = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS) != null,
                infoMessage = "已清除所有教务与实验中心本地会话及离线缓存。",
            )
        }
        onAgendaChanged()
        SafeLog.info(logger, "cleared all eas-advanced sessions and cache")
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { sharedSessionUnsubscribe() }
            runCatching { consentUnsubscribe() }
            webSession = null
            mobileSession = null
            limsSession = null
            listeners.clear()
            runCatching { webLogin?.cancelActive() }
            runCatching { executor.shutdownNow() }
        }
    }

    internal fun runAsync(busyMessage: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyMessage, errorMessage = null) }
        executor.execute {
            try {
                if (!closed.get()) block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: EasAdvancedException.SessionExpired) {
                SafeLog.warn(logger, "eas-advanced session expired: ${e.message}")
                updateState {
                    it.copy(
                        webSessionExpired = it.webLoggedIn,
                        errorMessage = e.message ?: "会话已过期，请重新登录",
                        infoMessage = null,
                    )
                }
            } catch (e: HitszEasException.InvalidCookie) {
                SafeLog.warn(logger, "eas-advanced cookie invalid: ${e.message}")
                updateState { it.copy(errorMessage = e.message ?: "Cookie 无效", infoMessage = null) }
            } catch (e: EasAdvancedException) {
                SafeLog.warn(logger, "eas-advanced protocol/network error: ${e.message}")
                updateState { it.copy(errorMessage = e.message ?: "请求失败", infoMessage = null) }
            } catch (e: Exception) {
                SafeLog.error(logger, "eas-advanced unexpected failure: ${e.javaClass.simpleName}", e)
                updateState { it.copy(errorMessage = "操作失败：${e.message ?: e.javaClass.simpleName}", infoMessage = null) }
            } finally {
                if (!closed.get()) {
                    updateState { it.copy(busy = false, busyMessage = null) }
                }
            }
        }
    }
}
