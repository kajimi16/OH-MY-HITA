package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportResult
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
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
    // Exams
    val exams: List<EasExamItem> = emptyList(),
    // Credits & Curriculum
    val creditProgress: CreditProgressBundle? = null,
    val selectedModuleId: String? = null,
    val selectedModuleCourses: List<CreditPlanCourseItem> = emptyList(),
    val plans: List<CurriculumPlanSummary> = emptyList(),
    val planPostgradMode: Boolean = false,
    val selectedPlan: CurriculumPlanSummary? = null,
    val postgradGroups: List<PostgradCourseGroup> = emptyList(),
    val selectedPostgradGroupId: String? = null,
    val planCourses: List<CurriculumCourseItem> = emptyList(),
    // Calendar & School-wide Search
    val calendarMonths: List<CalendarMonth> = emptyList(),
    val catalogCourses: List<CatalogCourseItem> = emptyList(),
    val schoolTasks: List<SchoolTaskItem> = emptyList(),
    val lotteryResults: List<LotteryResultItem> = emptyList(),
    // Lab LIMS
    val limsTerm: LimsTermInfo? = null,
    val limsSessions: List<LimsLabSession> = emptyList(),
    val limsExcludedTheoryCount: Int = 0,
    val limsExcludedExamCount: Int = 0,
    val limsTermStartDateInput: String = "",
    val limsImportMode: DesktopTimetableImportMode = DesktopTimetableImportMode.UPSERT,
    val lastLimsImportResult: DesktopTimetableImportResult? = null,
    // Favorites, Schedule & Mobile Selection
    val favorites: List<EasFavoriteItem> = emptyList(),
    val menuNodes: List<EasMenuNode> = emptyList(),
    val scheduleCategories: List<EasScheduleCategory> = emptyList(),
    val personalSchedules: List<EasScheduleItem> = emptyList(),
    val mobileEnrolledCourses: List<MobileEnrolledCourse> = emptyList(),
    val mobileSelectableCourses: List<MobileSelectableCourse> = emptyList(),
    // Status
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
    private val client: EasAdvancedClient,
    private val storage: EasAdvancedStorage,
    private val logger: DesktopLogger,
    private val importerProvider: () -> DesktopTimetableImporter? = { null },
    private val webLogin: DesktopWebLoginService? = null,
    private val sharedSessions: DesktopSharedSessionStore? = null,
    private val writeConsent: DesktopWriteConsentService? = null,
    private val onAgendaChanged: () -> Unit = {},
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val clipboardCopier: (String) -> Result<Unit> = ::defaultCopyToClipboard,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "desktop-eas-advanced-worker").apply { isDaemon = true }
    },
    private val zone: ZoneId = LimsTimetableMapper.DEFAULT_ZONE,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(EasAdvancedUiState) -> Unit>()

    @Volatile
    private var webSession: EasWebSession? = null

    @Volatile
    private var mobileSession: EasMobileSession? = null

    @Volatile
    private var limsSession: LimsSession? = null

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

    private fun updateState(transform: (EasAdvancedUiState) -> EasAdvancedUiState) {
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

        val mode = if (savedWeb?.baseUrl?.contains(EasAdvancedPolicy.PROXY_HOST) == true) {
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
                lastVerifiedAtText = savedWeb?.verifiedAtMillis?.takeIf { t -> t > 0L }?.let(::formatTimestamp)
                    ?: savedMobile?.verifiedAtMillis?.takeIf { t -> t > 0L }?.let(::formatTimestamp),
            )
        }
        if (savedWeb != null) {
            logger.info("restored Web EAS session (${EasAdvancedCookieSanitizer.redactForLog(savedWeb.cookies)})")
        }
        if (savedMobile != null) {
            logger.info("restored Mobile EAS token session (${EasAdvancedCookieSanitizer.redactForLog(savedMobile.cookies)})")
        }
        if (savedLims != null) {
            logger.info("restored LIMS session (${EasAdvancedCookieSanitizer.redactForLog(savedLims.cookies)})")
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

    // ---- Agenda Contribution ----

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
        runAsync("正在等待独立登录窗完成深圳教务认证…") {
            when (val result = service.login(buildWebLoginRequest(mode))) {
                is DesktopWebLoginResult.Completed -> {
                    val clean = EasAdvancedCookieSanitizer.validateEasMap(result.cookies)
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
            EasAdvancedCookieSanitizer.parseAndValidateEas(rawCookieInput)
        } catch (e: EasAdvancedException.InvalidCookie) {
            updateState { it.copy(errorMessage = e.message, infoMessage = null) }
            return
        }
        loggedOutEasByUser = false
        val baseUrl = EasAdvancedPolicy.resolveWebBaseUrl(clean, state.endpointMode)
        val fallbackBaseUrl = when (baseUrl) {
            EasAdvancedPolicy.DIRECT_BASE_URL -> EasAdvancedPolicy.PROXY_BASE_URL
            EasAdvancedPolicy.PROXY_BASE_URL -> EasAdvancedPolicy.DIRECT_BASE_URL
            else -> null
        }
        logger.info("verifying Web EAS cookie (${EasAdvancedCookieSanitizer.redactForLog(clean)})")
        runAsync("正在验证 Web 教务会话并加载学期列表…") {
            try {
                verifyAndSaveWebSession(EasWebSession(baseUrl = baseUrl, cookies = clean))
            } catch (primaryErr: EasAdvancedException.SessionExpired) {
                if (fallbackBaseUrl == null || closed.get() || Thread.currentThread().isInterrupted) {
                    throw primaryErr
                }
                try {
                    verifyAndSaveWebSession(EasWebSession(baseUrl = fallbackBaseUrl, cookies = clean))
                } catch (_: Throwable) {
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
        logger.info("logging into Mobile EAS via LDAP credentials")
        runAsync("正在登录移动教务 (mjw) 并获取学期…") {
            val loginCall = client.loginMobileWithCredentials(cleanUser, password)
            val termsCall = client.fetchMobileTerms(loginCall.session)
            val activeMobile = termsCall.session.copy(profile = loginCall.value)
            mobileSession = activeMobile
            storage.saveMobileSession(activeMobile)
            publishSharedFromSessions()
            val chosenTerm = termsCall.value.firstOrNull { it.isCurrent } ?: termsCall.value.firstOrNull()
            val mergedTerms = mergeTerms(state.terms, termsCall.value)
            updateState {
                it.copy(
                    mobileLoggedIn = true,
                    profile = it.profile ?: loginCall.value,
                    terms = mergedTerms,
                    selectedTermKey = it.selectedTermKey ?: chosenTerm?.termKey,
                    lastVerifiedAtText = formatTimestamp(activeMobile.verifiedAtMillis),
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

    private fun adoptSharedSession(shared: DesktopSharedSession, autoTriggered: Boolean) {
        if (closed.get() || state.busy) return
        val token = shared.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val rawCookies = shared.cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .associate { (k, v) -> k.trim() to v.trim() }

        if (token != null && mobileSession == null) {
            val isRealWebHost = shared.baseUrl.contains(EasAdvancedPolicy.DIRECT_HOST) ||
                shared.baseUrl.contains(EasAdvancedPolicy.PROXY_HOST)
            val mobileBase = if (!isRealWebHost && shared.baseUrl.isNotBlank()) {
                shared.baseUrl
            } else {
                EasAdvancedPolicy.MOBILE_BASE_URL
            }
            val candidateMobile = EasMobileSession(baseUrl = mobileBase, accessToken = token, cookies = rawCookies)
            runAsync("正在复用共享移动教务会话…") {
                val termsCall = client.fetchMobileTerms(candidateMobile)
                val activeMobile = termsCall.session
                mobileSession = activeMobile
                storage.saveMobileSession(activeMobile)
                val mergedTerms = mergeTerms(state.terms, termsCall.value)
                val chosen = mergedTerms.firstOrNull { it.isCurrent } ?: mergedTerms.firstOrNull()
                updateState {
                    it.copy(
                        mobileLoggedIn = true,
                        terms = mergedTerms,
                        selectedTermKey = it.selectedTermKey ?: chosen?.termKey,
                        infoMessage = if (autoTriggered) "已自动复用共享移动教务令牌。" else "已复用共享移动教务令牌。",
                        errorMessage = null,
                    )
                }
                persistCache()
            }
            return
        }

        val webCookies = runCatching { EasAdvancedCookieSanitizer.validateEasMap(rawCookies) }.getOrNull()
        if (webCookies != null && webSession == null && !shared.baseUrl.contains(EasAdvancedPolicy.MOBILE_HOST)) {
            val webBase = shared.baseUrl.takeIf { it.isNotBlank() }
                ?: EasAdvancedPolicy.resolveWebBaseUrl(webCookies, state.endpointMode)
            runAsync("正在复用共享 Web 教务会话…") {
                verifyAndSaveWebSession(EasWebSession(baseUrl = webBase, cookies = webCookies))
            }
        }
    }

    private fun verifyAndSaveWebSession(candidate: EasWebSession) {
        val verified = client.verifyWebSession(candidate)
        val termsCall = client.fetchWebTerms(verified.session)
        val activeWeb = termsCall.session.copy(profile = verified.value)
        webSession = activeWeb
        storage.saveWebSession(activeWeb)
        publishSharedFromSessions()

        val mergedTerms = mergeTerms(termsCall.value, state.terms)
        val chosen = mergedTerms.firstOrNull { it.isCurrent } ?: mergedTerms.firstOrNull()
        val inferredStart = chosen?.startDate
            ?: state.limsTermStartDateInput.takeIf { it.isNotBlank() }
            ?: LocalDate.now(zone).let(LimsTimetableMapper::normalizeToMonday).toString()

        updateState {
            it.copy(
                endpointMode = if (activeWeb.baseUrl.contains(EasAdvancedPolicy.PROXY_HOST)) {
                    EasEndpointMode.PROXY
                } else {
                    EasEndpointMode.DIRECT
                },
                webLoggedIn = true,
                webSessionExpired = false,
                webBaseUrl = activeWeb.baseUrl,
                profile = verified.value,
                terms = mergedTerms,
                selectedTermKey = it.selectedTermKey ?: chosen?.termKey,
                limsTermStartDateInput = inferredStart,
                lastVerifiedAtText = formatTimestamp(activeWeb.verifiedAtMillis),
                infoMessage = "Web 教务已连接，已加载 ${mergedTerms.size} 个学期。",
                errorMessage = null,
            )
        }
        persistCache()
    }

    fun openLimsAutoLogin() {
        val service = webLogin
        if (closed.get() || state.busy) return
        if (service == null || !service.available) {
            updateState { it.copy(errorMessage = "未检测到可用独立登录窗组件，请打开实验中心网页登录后粘贴 Cookie。") }
            return
        }
        runAsync("正在等待独立登录窗完成实验中心 (LIMS) 认证…") {
            when (val result = service.login(buildLimsLoginRequest())) {
                is DesktopWebLoginResult.Completed -> {
                    val clean = EasAdvancedCookieSanitizer.validateLimsMap(result.cookies)
                    val candidate = LimsSession(baseUrl = EasAdvancedPolicy.LAB_BASE_URL, cookies = clean)
                    fetchAndStoreLims(candidate)
                }
                DesktopWebLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消实验中心登录。") }
                is DesktopWebLoginResult.Unavailable -> updateState { it.copy(errorMessage = result.reason) }
                is DesktopWebLoginResult.Failed -> updateState { it.copy(errorMessage = result.reason) }
            }
        }
    }

    fun loginLimsWithCookie(rawCookieInput: String) {
        val clean = try {
            EasAdvancedCookieSanitizer.parseAndValidateLims(rawCookieInput)
        } catch (e: EasAdvancedException.InvalidCookie) {
            updateState { it.copy(errorMessage = e.message, infoMessage = null) }
            return
        }
        logger.info("verifying LIMS cookie (${EasAdvancedCookieSanitizer.redactForLog(clean)})")
        runAsync("正在连接实验中心 (lab.hitsz.edu.cn) 并拉取实验课表…") {
            fetchAndStoreLims(LimsSession(baseUrl = EasAdvancedPolicy.LAB_BASE_URL, cookies = clean))
        }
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
        logger.info("cleared all eas-advanced sessions and cache")
    }

    // ---- Feature 1: Exams & Seat Number + Agenda Sync ----

    fun refreshExams() {
        val term = state.selectedTerm
        if (term == null) {
            updateState { it.copy(errorMessage = "请先连接教务以获取学期列表") }
            return
        }
        val activeWeb = webSession
        val activeMobile = mobileSession
        if (activeWeb == null && activeMobile == null) {
            updateState { it.copy(errorMessage = "请先登录 Web 教务或移动教务") }
            return
        }
        runAsync("正在查询 ${term.displayName} 考试安排与座位号…") {
            val collected = mutableListOf<EasExamItem>()
            if (activeWeb != null) {
                val res = client.fetchWebExams(activeWeb, term)
                webSession = res.session
                storage.saveWebSession(res.session)
                collected += res.value
            }
            if (collected.isEmpty() && activeMobile != null) {
                val res = client.fetchMobileExams(activeMobile, term)
                mobileSession = res.session
                storage.saveMobileSession(res.session)
                collected += res.value
            }
            updateState {
                it.copy(
                    exams = collected,
                    infoMessage = "已同步 ${collected.size} 场考试安排，并更新至宿主「今日日程」。",
                    errorMessage = null,
                )
            }
            persistCache()
            onAgendaChanged()
        }
    }

    // ---- Feature 2: Credit Progress & Curriculum Plan ----

    fun refreshCreditProgress() {
        val activeWeb = webSession
        if (activeWeb == null) {
            updateState { it.copy(errorMessage = "学分进度审计需使用 Web 教务会话，请先完成 Web 登录。") }
            return
        }
        val cutoff = state.selectedTerm?.termKey.orEmpty()
        runAsync("正在审计培养方案学分进度…") {
            val res = client.fetchCreditProgress(activeWeb, cutoff)
            webSession = res.session
            storage.saveWebSession(res.session)
            val firstModId = res.value.modules.firstOrNull()?.moduleId
            val inlineList = firstModId?.let { res.value.moduleCourses[it] }.orEmpty()
            updateState {
                it.copy(
                    profile = res.session.profile ?: it.profile,
                    creditProgress = res.value,
                    selectedModuleId = firstModId,
                    selectedModuleCourses = inlineList,
                    infoMessage = "学分审计完成：已完成 ${res.value.summary.completedCredits} / 要求 ${res.value.summary.requiredCredits} 学分。",
                    errorMessage = null,
                )
            }
            persistCache()
        }
    }

    fun selectCreditModule(module: CreditModuleNode) {
        val activeWeb = webSession
        val planCode = state.creditProgress?.summary?.planCode.orEmpty()
        val cached = state.creditProgress?.moduleCourses?.get(module.moduleId)
        if (!cached.isNullOrEmpty()) {
            updateState {
                it.copy(selectedModuleId = module.moduleId, selectedModuleCourses = cached, errorMessage = null)
            }
            return
        }
        if (activeWeb == null) return
        runAsync("正在加载「${module.moduleName}」下属课程明细…") {
            val res = client.fetchCreditModuleCourses(activeWeb, module.moduleId, module.moduleName, planCode)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    selectedModuleId = module.moduleId,
                    selectedModuleCourses = res.value,
                    infoMessage = "已加载模块「${module.moduleName}」共 ${res.value.size} 门课程。",
                    errorMessage = null,
                )
            }
        }
    }

    fun loadCurriculumPlans(isPostgraduate: Boolean, grade: String = "", version: String = "") {
        val activeWeb = webSession
        if (activeWeb == null) {
            updateState { it.copy(errorMessage = "查询培养方案需先登录 Web 教务。") }
            return
        }
        runAsync("正在查询${if (isPostgraduate) "研究生" else "本科"}培养方案目录…") {
            val res = client.fetchCurriculumPlans(activeWeb, isPostgraduate, grade, version)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    planPostgradMode = isPostgraduate,
                    plans = res.value,
                    selectedPlan = res.value.firstOrNull(),
                    postgradGroups = emptyList(),
                    planCourses = emptyList(),
                    infoMessage = "已检索到 ${res.value.size} 份培养方案。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectCurriculumPlan(plan: CurriculumPlanSummary) {
        val activeWeb = webSession ?: return
        runAsync("正在加载培养方案「${plan.planName}」课程体系…") {
            if (plan.isPostgraduate) {
                val tree = client.fetchPostgradGroupTree(activeWeb, plan.fah, plan.bgid)
                webSession = tree.session
                storage.saveWebSession(tree.session)
                val firstGroup = tree.value.firstOrNull()
                val courses = if (firstGroup != null) {
                    val c = client.fetchPostgradGroupCourses(tree.session, plan.fah, plan.bgid, firstGroup.kzid)
                    webSession = c.session
                    storage.saveWebSession(c.session)
                    c.value
                } else {
                    emptyList()
                }
                updateState {
                    it.copy(
                        selectedPlan = plan,
                        postgradGroups = tree.value,
                        selectedPostgradGroupId = firstGroup?.kzid,
                        planCourses = courses,
                        infoMessage = "已加载研究生课组 ${tree.value.size} 个。",
                        errorMessage = null,
                    )
                }
            } else {
                val res = client.fetchUndergradPlanCourses(activeWeb, plan.fah, plan.bgid)
                webSession = res.session
                storage.saveWebSession(res.session)
                updateState {
                    it.copy(
                        selectedPlan = plan,
                        postgradGroups = emptyList(),
                        selectedPostgradGroupId = null,
                        planCourses = res.value,
                        infoMessage = "已加载本科培养方案共 ${res.value.size} 门课程。",
                        errorMessage = null,
                    )
                }
            }
        }
    }

    fun selectPostgradGroup(group: PostgradCourseGroup) {
        val activeWeb = webSession ?: return
        val plan = state.selectedPlan ?: return
        runAsync("正在加载课组「${group.groupName}」课程…") {
            val res = client.fetchPostgradGroupCourses(activeWeb, plan.fah, plan.bgid, group.kzid)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    selectedPostgradGroupId = group.kzid,
                    planCourses = res.value,
                    errorMessage = null,
                )
            }
        }
    }

    // ---- Feature 3: Academic Calendar & School-wide Search ----

    fun loadAcademicCalendar() {
        val activeWeb = webSession
        val term = state.selectedTerm
        if (activeWeb == null || term == null) {
            updateState { it.copy(errorMessage = "请先登录 Web 教务并选择学期。") }
            return
        }
        runAsync("正在获取 ${term.displayName} 校历…") {
            val res = client.fetchAcademicCalendar(activeWeb, term.yearCode, term.termCode)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    calendarMonths = res.value,
                    infoMessage = "已加载校历共 ${res.value.size} 个月份。",
                    errorMessage = null,
                )
            }
            persistCache()
        }
    }

    fun searchCatalogCourses(keyword: String) {
        val activeWeb = webSession
        if (activeWeb == null) {
            updateState { it.copy(errorMessage = "检索全校课程库需先登录 Web 教务。") }
            return
        }
        runAsync("正在检索全校课程库…") {
            val res = client.searchCourseCatalog(activeWeb, keyword)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    catalogCourses = res.value,
                    infoMessage = "全校课程库检索到 ${res.value.size} 条结果。",
                    errorMessage = null,
                )
            }
        }
    }

    fun searchSchoolTasks(keyword: String, level: String = "1") {
        val activeWeb = webSession
        val term = state.selectedTerm
        if (activeWeb == null || term == null) {
            updateState { it.copy(errorMessage = "检索全校课表任务需先登录 Web 教务并选择学期。") }
            return
        }
        runAsync("正在检索全校教学任务…") {
            val res = client.searchSchoolTasks(activeWeb, term, level = level, keyword = keyword)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    schoolTasks = res.value,
                    infoMessage = "全校开课检索到 ${res.value.size} 项教学任务。",
                    errorMessage = null,
                )
            }
        }
    }

    fun loadLotteryResults() {
        val activeWeb = webSession
        val term = state.selectedTerm
        if (activeWeb == null || term == null) {
            updateState { it.copy(errorMessage = "查询选课抽签结果需先登录 Web 教务并选择学期。") }
            return
        }
        runAsync("正在查询 ${term.displayName} 选课抽签结果…") {
            val res = client.fetchLotteryResults(activeWeb, term)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    lotteryResults = res.value,
                    infoMessage = "已加载 ${res.value.size} 条抽签结果。",
                    errorMessage = null,
                )
            }
        }
    }

    // ---- Feature 4: Lab LIMS Timetable & Merge to Desktop Timetable ----

    fun refreshLimsSchedule(termIdOverride: String? = null) {
        val activeLims = limsSession
        if (activeLims == null) {
            updateState { it.copy(errorMessage = "请先登录实验中心 LIMS (lab.hitsz.edu.cn)。") }
            return
        }
        runAsync("正在从实验中心拉取实验课表（LIMS 响应较慢，请稍候）…") {
            fetchAndStoreLims(activeLims, termIdOverride)
        }
    }

    private fun fetchAndStoreLims(candidate: LimsSession, termIdOverride: String? = null) {
        val res = client.fetchLimsSchedule(candidate, termIdOverride)
        limsSession = res.session
        storage.saveLimsSession(res.session)
        updateState {
            it.copy(
                limsLoggedIn = true,
                limsSessionExpired = false,
                limsTerm = res.termInfo,
                limsSessions = res.sessions,
                limsExcludedTheoryCount = res.excludedTheoryCount,
                limsExcludedExamCount = res.excludedExamCount,
                infoMessage = "实验课表已加载：${res.sessions.size} 条实验安排（已过滤理论课 ${res.excludedTheoryCount} 条、排考 ${res.excludedExamCount} 条，严格剥离第 [14] 列隐私学号）。",
                errorMessage = null,
            )
        }
        persistCache()
    }

    fun importLimsToDesktopTimetable(
        mode: DesktopTimetableImportMode = state.limsImportMode,
        termStartDateText: String = state.limsTermStartDateInput,
    ): DesktopTimetableImportResult? {
        val sessions = state.limsSessions
        if (sessions.isEmpty()) {
            updateState { it.copy(errorMessage = "暂无可导入的实验课表，请先刷新 LIMS 实验课表。") }
            return null
        }
        val importer = importerProvider()
        if (importer == null) {
            updateState { it.copy(errorMessage = "当前宿主未注册课表导入服务。") }
            return null
        }
        val startDate = runCatching { LocalDate.parse(termStartDateText.trim()) }.getOrElse {
            updateState { it.copy(errorMessage = "开学第一周日期格式无效，应为 YYYY-MM-DD。") }
            return null
        }
        val request = LimsTimetableMapper.toImportRequest(
            termInfo = state.limsTerm,
            sessions = sessions,
            termStartDate = startDate,
            mode = mode,
            zone = zone,
            nowMillis = clockMillis(),
        )
        val result = importer.importTimetable(request)
        updateState {
            it.copy(
                lastLimsImportResult = result,
                infoMessage = "已合并实验课表「${result.timetableName}」（新增 ${result.addedEvents}、更新 ${result.updatedEvents}、跳过重复 ${result.skippedDuplicates}）。",
                errorMessage = null,
            )
        }
        return result
    }

    // ---- Feature 5: Gated Write Operations + Read Tools + Browser Fallback ----

    fun acceptWriteConsent() {
        val svc = writeConsent
        if (svc == null) {
            updateState { it.copy(writeConsentAccepted = true) }
            return
        }
        svc.accept()
        updateState {
            it.copy(
                writeConsentAccepted = svc.isAccepted(),
                writeConsentSummary = svc.consentSummary(),
                infoMessage = "已确认写操作风险协议，可自主发起单次教务操作。",
                errorMessage = null,
            )
        }
    }

    fun revokeWriteConsent() {
        writeConsent?.revoke()
        updateState {
            it.copy(
                writeConsentAccepted = writeConsent?.isAccepted() ?: false,
                infoMessage = "已撤回写操作确认，所有内置写入按钮已锁定。",
            )
        }
    }

    fun refreshToolsData() {
        val activeWeb = webSession
        val activeMobile = mobileSession
        val term = state.selectedTerm
        if (activeWeb == null && activeMobile == null) {
            updateState { it.copy(errorMessage = "请先登录 Web 或移动教务。") }
            return
        }
        runAsync("正在加载收藏入口、个人日程与选课状态…") {
            var favs = state.favorites
            var menus = state.menuNodes
            var cats = state.scheduleCategories
            var schedules = state.personalSchedules
            var enrolled = state.mobileEnrolledCourses

            if (activeWeb != null) {
                var s: EasWebSession = activeWeb
                runCatching { client.fetchFavorites(s) }.getOrNull()?.let { s = it.session; favs = it.value }
                runCatching { client.fetchTopMenus(s) }.getOrNull()?.let { s = it.session; menus = it.value }
                runCatching { client.fetchScheduleCategories(s) }.getOrNull()?.let { s = it.session; cats = it.value }
                runCatching { client.fetchPersonalSchedules(s) }.getOrNull()?.let { s = it.session; schedules = it.value }
                webSession = s
                storage.saveWebSession(s)
            }
            if (activeMobile != null && term != null) {
                runCatching { client.fetchMobileEnrolledCourses(activeMobile, term) }.onSuccess {
                    mobileSession = it.session
                    storage.saveMobileSession(it.session)
                    enrolled = it.value
                }
            }
            updateState {
                it.copy(
                    favorites = favs,
                    menuNodes = menus,
                    scheduleCategories = cats,
                    personalSchedules = schedules,
                    mobileEnrolledCourses = enrolled,
                    infoMessage = "已刷新收藏（${favs.size}）、日程（${schedules.size}）与已选课程（${enrolled.size}）。",
                    errorMessage = null,
                )
            }
        }
    }

    fun searchMobileSelectableCourses(keyword: String, selectionModeCode: String = "bx-b-b") {
        val activeMobile = mobileSession
        val term = state.selectedTerm
        if (activeMobile == null || term == null) {
            updateState { it.copy(errorMessage = "检索可选课程需先登录移动教务 (mjw) 并选择学期。") }
            return
        }
        runAsync("正在检索可选课程…") {
            val res = client.fetchMobileSelectableCourses(activeMobile, term, keyword = keyword, selectionModeCode = selectionModeCode)
            mobileSession = res.session
            storage.saveMobileSession(res.session)
            updateState {
                it.copy(
                    mobileSelectableCourses = res.value,
                    infoMessage = "已检索到 ${res.value.size} 门可选课程。",
                    errorMessage = null,
                )
            }
        }
    }

    fun pinFavorite(qxdm: String) {
        if (!requireWriteConsent()) return
        val activeWeb = webSession ?: run {
            updateState { it.copy(errorMessage = "修改首页收藏需先登录 Web 教务。") }
            return
        }
        if (qxdm.isBlank()) return
        runAsync("正在添加到首页收藏…") {
            val res = client.pinFavorite(activeWeb, qxdm.trim())
            val listRes = client.fetchFavorites(res.session)
            webSession = listRes.session
            storage.saveWebSession(listRes.session)
            updateState {
                it.copy(
                    favorites = listRes.value,
                    infoMessage = res.value,
                    errorMessage = null,
                )
            }
        }
    }

    fun unpinFavorite(qxdm: String) {
        if (!requireWriteConsent()) return
        val activeWeb = webSession ?: run {
            updateState { it.copy(errorMessage = "移除首页收藏需先登录 Web 教务。") }
            return
        }
        if (qxdm.isBlank()) return
        runAsync("正在移除首页收藏…") {
            val res = client.unpinFavorite(activeWeb, qxdm.trim())
            val listRes = client.fetchFavorites(res.session)
            webSession = listRes.session
            storage.saveWebSession(listRes.session)
            updateState {
                it.copy(
                    favorites = listRes.value,
                    infoMessage = res.value,
                    errorMessage = null,
                )
            }
        }
    }

    fun addPersonalSchedule(title: String, content: String, timeText: String, categoryCode: String = "04") {
        if (!requireWriteConsent()) return
        val activeWeb = webSession ?: run {
            updateState { it.copy(errorMessage = "新增个人日程需先登录 Web 教务。") }
            return
        }
        if (title.isBlank() || timeText.isBlank()) {
            updateState { it.copy(errorMessage = "请输入日程标题与时间（如 2026-12-06 14:00:00）。") }
            return
        }
        runAsync("正在提交个人日程…") {
            val res = client.addPersonalSchedule(activeWeb, title, content, timeText, categoryCode)
            val listRes = client.fetchPersonalSchedules(res.session)
            webSession = listRes.session
            storage.saveWebSession(listRes.session)
            updateState {
                it.copy(
                    personalSchedules = listRes.value,
                    infoMessage = res.value,
                    errorMessage = null,
                )
            }
        }
    }

    fun deletePersonalSchedule(id: String) {
        if (!requireWriteConsent()) return
        val activeWeb = webSession ?: run {
            updateState { it.copy(errorMessage = "删除个人日程需先登录 Web 教务。") }
            return
        }
        if (id.isBlank()) return
        runAsync("正在删除个人日程…") {
            val res = client.deletePersonalSchedule(activeWeb, id)
            val listRes = client.fetchPersonalSchedules(res.session)
            webSession = listRes.session
            storage.saveWebSession(listRes.session)
            updateState {
                it.copy(
                    personalSchedules = listRes.value,
                    infoMessage = res.value,
                    errorMessage = null,
                )
            }
        }
    }

    fun addMobileToSelectionCart(course: MobileSelectableCourse, selectionModeCode: String = "bx-b-b") {
        if (!requireWriteConsent()) return
        val activeMobile = mobileSession
        val term = state.selectedTerm
        if (activeMobile == null || term == null) {
            updateState { it.copy(errorMessage = "加入选课车需先登录移动教务 (mjw) 并选择学期。") }
            return
        }
        runAsync("正在提交「${course.courseName}」至选课车…") {
            val res = client.addMobileToSelectionCart(activeMobile, term, course.id, selectionModeCode)
            mobileSession = res.session
            storage.saveMobileSession(res.session)
            updateState {
                it.copy(
                    infoMessage = "${course.courseName}：${res.value}",
                    errorMessage = null,
                )
            }
        }
    }

    private fun requireWriteConsent(): Boolean {
        val accepted = writeConsent?.isAccepted() ?: state.writeConsentAccepted
        if (!accepted) {
            updateState {
                it.copy(
                    writeConsentAccepted = false,
                    errorMessage = "写操作未获风险协议确认：请先阅读并同意风险提示，或点击「打开原教务网页」直接办理。",
                )
            }
            return false
        }
        return true
    }

    fun openOriginalEasWebPage() {
        val url = state.endpointMode.loginPortalUrl
        openExternalUrl(url, "教务原网页")
    }

    fun openOriginalLimsWebPage() {
        openExternalUrl(EasAdvancedPolicy.LAB_LOGIN_URL, "实验中心原网页")
    }

    private fun openExternalUrl(url: String, label: String) {
        if (!EasAdvancedPolicy.isAllowedLoginUrl(url)) {
            updateState { it.copy(errorMessage = "目标链接不在校园域名白名单内") }
            return
        }
        val res = browserOpener(url)
        if (res.isSuccess) {
            updateState { it.copy(infoMessage = "已在系统浏览器打开$label。", errorMessage = null) }
        } else {
            val copied = clipboardCopier(url).isSuccess
            val hint = if (copied) "已复制链接到剪贴板：$url" else "请手动访问：$url"
            updateState { it.copy(errorMessage = "无法自动打开浏览器，$hint") }
        }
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

    // ---- Helpers ----

    private fun publishSharedFromSessions() {
        val store = sharedSessions ?: return
        val w = webSession
        val m = mobileSession
        if (w != null) {
            runCatching {
                store.publish(
                    DesktopSharedSession(
                        scope = DesktopSharedSessionScopes.HITSZ_EAS,
                        baseUrl = w.baseUrl,
                        cookies = w.cookies,
                        sourcePluginId = EasAdvancedDesktopPlugin.PLUGIN_ID,
                        accessToken = m?.accessToken,
                    ),
                )
            }
        } else if (m != null) {
            runCatching {
                store.publish(
                    DesktopSharedSession(
                        scope = DesktopSharedSessionScopes.HITSZ_EAS,
                        baseUrl = m.baseUrl,
                        cookies = m.cookies,
                        sourcePluginId = EasAdvancedDesktopPlugin.PLUGIN_ID,
                        accessToken = m.accessToken,
                    ),
                )
            }
        }
    }

    private fun persistCache() {
        val snapshot = state
        runCatching {
            storage.saveCache(
                CachedAdvancedArchive(
                    savedAtMillis = clockMillis(),
                    terms = snapshot.terms,
                    selectedTermKey = snapshot.selectedTermKey,
                    exams = snapshot.exams,
                    creditProgress = snapshot.creditProgress,
                    calendarMonths = snapshot.calendarMonths,
                    limsTerm = snapshot.limsTerm,
                    limsSessions = snapshot.limsSessions,
                    limsTermStartDate = snapshot.limsTermStartDateInput,
                ),
            )
        }
    }

    private fun runAsync(busyMessage: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyMessage, errorMessage = null) }
        executor.execute {
            try {
                if (!closed.get()) block()
            } catch (e: EasAdvancedException.SessionExpired) {
                logger.warn("eas-advanced session expired: ${e.message}")
                updateState {
                    it.copy(
                        webSessionExpired = it.webLoggedIn,
                        errorMessage = e.message ?: "会话已过期，请重新登录",
                        infoMessage = null,
                    )
                }
            } catch (e: EasAdvancedException) {
                logger.warn("eas-advanced protocol/network error: ${e.message}")
                updateState { it.copy(errorMessage = e.message ?: "请求失败", infoMessage = null) }
            } catch (e: Exception) {
                logger.error("eas-advanced unexpected failure: ${e.javaClass.simpleName}", e)
                updateState { it.copy(errorMessage = "操作失败：${e.message ?: e.javaClass.simpleName}", infoMessage = null) }
            } finally {
                if (!closed.get()) {
                    updateState { it.copy(busy = false, busyMessage = null) }
                }
            }
        }
    }

    private fun mergeTerms(primary: List<EasTerm>, secondary: List<EasTerm>): List<EasTerm> {
        val map = LinkedHashMap<String, EasTerm>()
        for (t in primary) map[t.termKey] = t
        for (t in secondary) map.putIfAbsent(t.termKey, t)
        return map.values.sortedWith(
            compareByDescending<EasTerm> { it.isCurrent }
                .thenByDescending { it.yearCode }
                .thenByDescending { it.termCode },
        )
    }

    private fun formatTimestamp(millis: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(zone)
            .format(Instant.ofEpochMilli(millis))

    private fun buildWebLoginRequest(mode: EasEndpointMode): DesktopWebLoginRequest = when (mode) {
        EasEndpointMode.DIRECT -> DesktopWebLoginRequest(
            title = "教务进阶 · 一键登录深圳教务",
            entryUrl = EasAdvancedPolicy.CAS_DIRECT_LOGIN_URL,
            targetHosts = setOf(EasAdvancedPolicy.DIRECT_HOST),
            blockedPathSubstrings = BLOCKED_CAS_PATHS,
            cookieDomains = setOf(EasAdvancedPolicy.DIRECT_HOST),
            requiredCookieNames = emptySet(),
            allowedCookieNames = setOf("SESSION", "JSESSIONID", "route"),
            requiredCookiePath = "/",
            requireSecureCookies = false,
            requiredCookieAnyOf = listOf(setOf("SESSION"), setOf("JSESSIONID", "route"), setOf("JSESSIONID")),
            allowHttpTargetLanding = true,
            preferSilentCasReuse = true,
        )
        EasEndpointMode.PROXY -> DesktopWebLoginRequest(
            title = "教务进阶（校外代理）· 一键登录",
            entryUrl = EasAdvancedPolicy.PROXY_LOGIN_URL,
            targetHosts = setOf(EasAdvancedPolicy.PROXY_HOST),
            blockedPathSubstrings = BLOCKED_CAS_PATHS,
            cookieDomains = setOf(EasAdvancedPolicy.PROXY_HOST, "hitsz.edu.cn"),
            requiredCookieNames = setOf("SESSION"),
            allowedCookieNames = setOf("SESSION", "JSESSIONID", "route", "sdp_user_token", "twfid"),
            requireSecureCookies = false,
            preferSilentCasReuse = true,
        )
    }

    private fun buildLimsLoginRequest(): DesktopWebLoginRequest = DesktopWebLoginRequest(
        title = "实验中心 LIMS · 一键登录",
        entryUrl = EasAdvancedPolicy.LAB_LOGIN_URL,
        targetHosts = setOf(EasAdvancedPolicy.LAB_HOST),
        blockedPathSubstrings = setOf("login", "authserver", "/webapp/login", "caslogin", "/logout"),
        cookieDomains = setOf(EasAdvancedPolicy.LAB_HOST),
        requiredCookieNames = emptySet(),
        allowedCookieNames = emptySet(),
        requireSecureCookies = false,
        requiredCookieAnyOf = listOf(setOf("JSESSIONID"), setOf("SESSION")),
        preferSilentCasReuse = true,
    )

    companion object {
        private val BLOCKED_CAS_PATHS = setOf(
            "login",
            "authserver",
            "/portal",
            "/authentication/require",
            "/trust",
            "caslogin",
            "/logout",
        )
    }
}

private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
    require(EasAdvancedPolicy.isAllowedLoginUrl(url)) { "Blocked untrusted login URL" }
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    if (desktop != null && desktop.isSupported(Desktop.Action.BROWSE)) {
        desktop.browse(URI(url))
    } else {
        error("Desktop browse is not supported")
    }
}

private fun defaultCopyToClipboard(text: String): Result<Unit> = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}
