package com.stupidtree.hita.desktop.score

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 成绩插件交互状态快照（绝不包含原始 Cookie 值）。 */
data class ScoreUiState(
    val endpointMode: ScoreEndpointMode = ScoreEndpointMode.DIRECT,
    val loggedIn: Boolean = false,
    val sessionExpired: Boolean = false,
    val connectedBaseUrl: String? = null,
    val profile: ScoreStudentProfile? = null,
    val verifiedAtText: String? = null,
    val dataSourceLabel: String? = null,
    val terms: List<ScoreTerm> = emptyList(),
    /** 当前选中的学期 Key；`ScoreAnalytics.ALL_TERMS_KEY` 表示「全部学期」。 */
    val selectedTermKey: String = ScoreAnalytics.ALL_TERMS_KEY,
    val queryType: ScoreQueryType = ScoreQueryType.ALL,
    val propertyFilter: CoursePropertyFilter = CoursePropertyFilter.ALL,
    val searchQuery: String = "",
    val sortOption: ScoreSortOption = ScoreSortOption.SCORE_DESC,
    val scoresByTerm: Map<String, List<CourseScore>> = emptyMap(),
    val officialSummary: OfficialScoreSummary? = null,
    val excludedCourseIds: Set<String> = emptySet(),
    val visibleCourses: List<EvaluatedCourseScore> = emptyList(),
    val summary: ScoreAnalyticsSummary = ScoreAnalytics.summarize(emptyList()),
    val selectedCourseDetail: EvaluatedCourseScore? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val sharedSessionAvailable: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
) {
    val activeTermLabel: String
        get() = if (selectedTermKey == ScoreAnalytics.ALL_TERMS_KEY) {
            "全部学期"
        } else {
            terms.firstOrNull { it.termKey == selectedTermKey }?.displayName ?: selectedTermKey
        }
}

/**
 * 桌面端成绩与 GPA 插件控制器（纯 JVM，无 Compose UI 依赖，便于全链路单测）。
 */
class ScoreController(
    private val client: ScoreEasClient,
    private val storage: ScoreStorage,
    private val logger: DesktopLogger,
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val clipboardCopier: (String) -> Result<Unit> = ::defaultCopyToClipboard,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "desktop-score-worker").apply { isDaemon = true }
    },
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val webLogin: DesktopWebLoginService? = null,
    private val sharedSessions: DesktopSharedSessionStore? = null,
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(ScoreUiState) -> Unit>()

    @Volatile
    private var currentSession: ScoreSession? = null

    @Volatile
    private var loggedOutByUser: Boolean = false

    @Volatile
    private var state: ScoreUiState = ScoreUiState()

    private val sharedSessionUnsubscribe: () -> Unit

    init {
        restoreLocalState()
        val initialShared = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)
        if (initialShared != null) {
            updateState { it.copy(sharedSessionAvailable = true) }
        }
        sharedSessionUnsubscribe = sharedSessions?.addListener(DesktopSharedSessionScopes.HITSZ_EAS) { incoming ->
            if (closed.get()) return@addListener
            updateState { it.copy(sharedSessionAvailable = incoming != null) }
            if (incoming != null &&
                incoming.sourcePluginId != ScoreDesktopPlugin.PLUGIN_ID &&
                !loggedOutByUser &&
                currentSession == null &&
                !state.busy
            ) {
                connectFromSharedSession(autoTriggered = true)
            }
        } ?: {}
        if (currentSession == null && initialShared != null && !loggedOutByUser) {
            connectFromSharedSession(autoTriggered = true)
        }
    }

    fun currentState(): ScoreUiState = state

    fun addListener(listener: (ScoreUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (ScoreUiState) -> ScoreUiState) {
        val next = synchronized(lock) {
            val raw = transform(state)
            state = recomputeAnalytics(raw)
            state
        }
        for (listener in listeners) {
            runCatching { listener(next) }
        }
    }

    private fun recomputeAnalytics(raw: ScoreUiState): ScoreUiState {
        val scopedCourses = if (raw.selectedTermKey == ScoreAnalytics.ALL_TERMS_KEY) {
            raw.scoresByTerm.values.flatten()
        } else {
            raw.scoresByTerm[raw.selectedTermKey].orEmpty()
        }
        val filtered = ScoreAnalytics.filterAndSort(
            courses = scopedCourses,
            queryType = raw.queryType,
            propertyFilter = raw.propertyFilter,
            searchQuery = raw.searchQuery,
            sortOption = raw.sortOption,
        )
        val summary = ScoreAnalytics.summarize(
            courses = filtered.map { it.course },
            excludedIds = raw.excludedCourseIds,
        )
        return raw.copy(
            visibleCourses = filtered,
            summary = summary,
        )
    }

    private fun restoreLocalState() {
        val savedSession = runCatching { storage.loadSession() }.getOrNull()
        val savedCache = runCatching { storage.loadCache() }.getOrNull()
        if (savedSession != null) {
            currentSession = savedSession
            val mode = if (savedSession.baseUrl.contains(ScorePolicy.PROXY_HOST)) {
                ScoreEndpointMode.PROXY
            } else {
                ScoreEndpointMode.DIRECT
            }
            val cachedTerms = savedCache?.terms.orEmpty()
            val defaultTermKey = cachedTerms.firstOrNull { it.isCurrent }?.termKey
                ?: cachedTerms.firstOrNull()?.termKey
                ?: ScoreAnalytics.ALL_TERMS_KEY
            updateState {
                it.copy(
                    endpointMode = mode,
                    loggedIn = true,
                    sessionExpired = false,
                    connectedBaseUrl = savedSession.baseUrl,
                    profile = savedSession.profile ?: ScoreStudentProfile(displayName = "已恢复本地会话"),
                    verifiedAtText = formatTimestamp(savedSession.verifiedAtMillis),
                    dataSourceLabel = savedCache?.sourceLabel?.takeIf { s -> s.isNotBlank() } ?: "深圳教务本地缓存",
                    terms = cachedTerms,
                    selectedTermKey = defaultTermKey,
                    scoresByTerm = savedCache?.scoresByTerm.orEmpty(),
                    officialSummary = savedCache?.officialSummary,
                    infoMessage = "已恢复本地教务会话，可点击「刷新成绩」同步最新数据。",
                )
            }
            publishSharedSession(savedSession)
            logger.info("restored score session (${ScoreCookieSanitizer.redactForLog(savedSession.cookies)})")
        } else if (savedCache != null && savedCache.scoresByTerm.isNotEmpty()) {
            val defaultTermKey = savedCache.terms.firstOrNull { it.isCurrent }?.termKey
                ?: ScoreAnalytics.ALL_TERMS_KEY
            updateState {
                it.copy(
                    dataSourceLabel = savedCache.sourceLabel.ifBlank { "本地离线缓存" },
                    terms = savedCache.terms,
                    selectedTermKey = defaultTermKey,
                    scoresByTerm = savedCache.scoresByTerm,
                    officialSummary = savedCache.officialSummary,
                    infoMessage = "已从本地离线缓存加载成绩记录（${savedCache.sourceLabel.ifBlank { "离线" }}）。",
                )
            }
            logger.info("restored offline score cache (terms=${savedCache.terms.size})")
        }
    }

    fun selectEndpointMode(mode: ScoreEndpointMode) {
        updateState { it.copy(endpointMode = mode, errorMessage = null) }
    }

    fun openBrowserLogin() {
        val url = state.endpointMode.loginPortalUrl
        if (!ScorePolicy.isAllowedLoginUrl(url)) {
            updateState { it.copy(errorMessage = "登录入口地址不在深圳教务白名单内") }
            return
        }
        val result = browserOpener(url)
        if (result.isSuccess) {
            updateState {
                it.copy(
                    infoMessage = "已在系统浏览器打开深圳统一身份认证，完成后请复制教务页面的 Cookie 粘贴到下方。",
                    errorMessage = null,
                )
            }
            logger.info("opened browser for HITSZ score login (mode=${state.endpointMode.name})")
        } else {
            val copyFallback = clipboardCopier(url)
            val hint = if (copyFallback.isSuccess) {
                "已自动复制登录链接到剪贴板，请手动粘贴到浏览器打开。"
            } else {
                "请手动在浏览器访问：$url"
            }
            updateState {
                it.copy(infoMessage = null, errorMessage = "无法自动唤起浏览器：$hint")
            }
        }
    }

    fun copyLoginUrl() {
        val url = state.endpointMode.loginPortalUrl
        val result = clipboardCopier(url)
        if (result.isSuccess) {
            updateState { it.copy(infoMessage = "已复制登录链接到剪贴板：$url", errorMessage = null) }
        } else {
            updateState { it.copy(errorMessage = "复制剪贴板失败，请手动访问：$url") }
        }
    }

    val webLoginAvailable: Boolean get() = webLogin?.available == true
    val webLoginBrowserName: String? get() = webLogin?.browserName

    fun openAutoLogin() {
        val service = webLogin
        if (closed.get() || state.busy) return
        if (service == null || !service.available) {
            updateState { it.copy(errorMessage = "未检测到可用浏览器登录组件，请改用系统浏览器手动粘贴 Cookie。", infoMessage = null) }
            return
        }
        loggedOutByUser = false
        val mode = state.endpointMode
        runAsync("正在等待独立登录窗完成教务认证…") {
            when (val result = service.login(buildLoginRequest(mode))) {
                is DesktopWebLoginResult.Completed -> {
                    if (closed.get()) return@runAsync
                    val clean = ScoreCookieSanitizer.validateMap(result.cookies)
                    updateState { it.copy(busyMessage = "正在验证教务会话并拉取学期与成绩…") }
                    verifyAndSyncFromCookies(clean, mode, baseUrlOverride = mode.baseUrl)
                }
                DesktopWebLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消独立窗口登录。") }
                is DesktopWebLoginResult.Unavailable -> updateState {
                    it.copy(errorMessage = result.reason, infoMessage = null)
                }
                is DesktopWebLoginResult.Failed -> updateState {
                    it.copy(errorMessage = result.reason, infoMessage = null)
                }
            }
        }
    }

    fun loginWithCredentials(username: String, password: String) {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            updateState { it.copy(errorMessage = "请输入学号和密码", infoMessage = null) }
            return
        }
        if (closed.get() || state.busy) return
        loggedOutByUser = false
        logger.info("logging into score plugin via mobile LDAP credentials")
        runAsync("正在登录深圳移动教务并同步成绩…") {
            val loginCall = client.loginWithCredentials(cleanUser, password)
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            verifyAndSyncFromSession(loginCall.session)
        }
    }

    fun connectFromSharedSession(autoTriggered: Boolean = false) {
        val shared = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)
        if (shared == null) {
            if (!autoTriggered) {
                updateState { it.copy(errorMessage = "当前没有可复用的教务会话，请先登录教务。", infoMessage = null) }
            }
            return
        }
        if (closed.get() || state.busy) return
        if (!autoTriggered) loggedOutByUser = false
        val sharedToken = shared.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val clean = if (sharedToken != null) {
            shared.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
        } else {
            runCatching { ScoreCookieSanitizer.validateMap(shared.cookies) }.getOrNull() ?: return
        }
        val mode = if (shared.baseUrl.contains(ScorePolicy.PROXY_HOST)) {
            ScoreEndpointMode.PROXY
        } else {
            ScoreEndpointMode.DIRECT
        }
        val baseUrl = shared.baseUrl.takeIf { it.isNotBlank() }
            ?: if (sharedToken != null) ScorePolicy.MOBILE_BASE_URL
            else ScorePolicy.resolveBaseUrl(clean, mode)
        updateState { it.copy(endpointMode = mode) }
        runAsync("正在复用已连接的深圳教务会话同步成绩…") {
            verifyAndSyncFromSession(ScoreSession(baseUrl = baseUrl, cookies = clean, accessToken = sharedToken))
        }
    }

    fun loginWithCookie(rawCookieInput: String) {
        val cookies = try {
            ScoreCookieSanitizer.parseAndValidate(rawCookieInput)
        } catch (e: ScoreException.InvalidCookie) {
            updateState { it.copy(errorMessage = e.message, infoMessage = null) }
            return
        }
        loggedOutByUser = false
        logger.info("verifying score cookie (${ScoreCookieSanitizer.redactForLog(cookies)})")

        runAsync("正在验证教务会话并拉取学期与成绩…") {
            verifyAndSyncFromCookies(cookies, state.endpointMode)
        }
    }

    private fun verifyAndSyncFromCookies(
        cookies: Map<String, String>,
        preferredMode: ScoreEndpointMode,
        baseUrlOverride: String? = null,
    ) {
        val baseUrl = baseUrlOverride?.takeIf { it.isNotBlank() }
            ?: ScorePolicy.resolveBaseUrl(cookies, preferredMode)
        val fallbackBaseUrl = if (baseUrlOverride == null) {
            when (baseUrl) {
                ScorePolicy.DIRECT_BASE_URL -> ScorePolicy.PROXY_BASE_URL
                ScorePolicy.PROXY_BASE_URL -> ScorePolicy.DIRECT_BASE_URL
                else -> null
            }
        } else {
            null
        }
        try {
            verifyAndSyncFromSession(ScoreSession(baseUrl = baseUrl, cookies = cookies))
        } catch (primaryErr: ScoreException.SessionExpired) {
            if (fallbackBaseUrl == null || closed.get() || Thread.currentThread().isInterrupted) {
                throw primaryErr
            }
            try {
                verifyAndSyncFromSession(ScoreSession(baseUrl = fallbackBaseUrl, cookies = cookies))
            } catch (_: Throwable) {
                throw primaryErr
            }
        }
    }

    private fun verifyAndSyncFromSession(candidate: ScoreSession) {
        val verified = client.verifySession(candidate)
        val termsCall = client.fetchTerms(verified.session)
        var activeSession = termsCall.session
        val terms = termsCall.value
        val selectedTerm = terms.firstOrNull { it.isCurrent } ?: terms.firstOrNull()
        val scoresByTerm = LinkedHashMap<String, List<CourseScore>>()
        var officialSummary: OfficialScoreSummary? = null

        if (selectedTerm != null) {
            val scoreCall = client.fetchTermScores(activeSession, selectedTerm, state.queryType)
            activeSession = scoreCall.session
            scoresByTerm[selectedTerm.termKey] = scoreCall.value.items
            officialSummary = scoreCall.value.officialSummary
        }

        if (closed.get() || Thread.currentThread().isInterrupted) return
        storage.saveSession(activeSession)
        storage.saveCache(
            CachedScoreArchive(
                savedAtMillis = clockMillis(),
                sourceLabel = "深圳教务在线同步",
                terms = terms,
                scoresByTerm = scoresByTerm,
                officialSummary = officialSummary,
            ),
        )
        currentSession = activeSession
        publishSharedSession(activeSession)

        val count = selectedTerm?.let { scoresByTerm[it.termKey]?.size ?: 0 } ?: 0
        val resolvedMode = when {
            activeSession.baseUrl.contains(ScorePolicy.PROXY_HOST) -> ScoreEndpointMode.PROXY
            activeSession.baseUrl.contains(ScorePolicy.DIRECT_HOST) -> ScoreEndpointMode.DIRECT
            else -> state.endpointMode
        }
        updateState {
            it.copy(
                endpointMode = resolvedMode,
                loggedIn = true,
                sessionExpired = false,
                connectedBaseUrl = activeSession.baseUrl,
                profile = verified.value,
                verifiedAtText = formatTimestamp(activeSession.verifiedAtMillis),
                dataSourceLabel = "深圳教务在线同步",
                terms = terms,
                selectedTermKey = selectedTerm?.termKey ?: ScoreAnalytics.ALL_TERMS_KEY,
                scoresByTerm = scoresByTerm,
                officialSummary = officialSummary,
                excludedCourseIds = emptySet(),
                selectedCourseDetail = null,
                infoMessage = "教务连接成功，已加载 ${terms.size} 个学期，当前学期共 $count 门成绩。",
                errorMessage = null,
            )
        }
        logger.info("score session verified (terms=${terms.size}, currentTermScores=$count)")
    }

    fun refreshScores() {
        val session = currentSession
        if (session == null) {
            updateState { it.copy(errorMessage = "当前处于离线模式，请先输入教务 Cookie 或载入脱敏示例数据") }
            return
        }
        val targetTermKey = state.selectedTermKey
        val queryType = state.queryType
        runAsync("正在从深圳教务同步最新成绩…") {
            val (verified, termsCall) = try {
                val v = client.verifySession(session)
                val t = client.fetchTerms(v.session)
                v to t
            } catch (e: ScoreException.Protocol) {
                if (session.accessToken.isNullOrBlank() && e.message?.contains("404") == true) {
                    throw ScoreException.SessionExpired(
                        "当前本地保存的是旧版网页 Cookie 会话（接口返回 HTTP 404），请点击「学号密码登录」接入移动教务接口。",
                    )
                }
                throw e
            }
            var activeSession = termsCall.session
            val terms = termsCall.value
            val updatedScores = LinkedHashMap(state.scoresByTerm)
            var latestOfficial: OfficialScoreSummary? = state.officialSummary

            try {
                if (targetTermKey == ScoreAnalytics.ALL_TERMS_KEY) {
                    for (term in terms) {
                        val resp = client.fetchTermScores(activeSession, term, queryType)
                        activeSession = resp.session
                        updatedScores[term.termKey] = resp.value.items
                        if (resp.value.officialSummary?.hasContent == true) {
                            latestOfficial = resp.value.officialSummary
                        }
                    }
                } else {
                    val targetTerm = terms.firstOrNull { it.termKey == targetTermKey }
                        ?: terms.firstOrNull { it.isCurrent }
                        ?: terms.firstOrNull()
                    if (targetTerm != null) {
                        val resp = client.fetchTermScores(activeSession, targetTerm, queryType)
                        activeSession = resp.session
                        updatedScores[targetTerm.termKey] = resp.value.items
                        if (resp.value.officialSummary?.hasContent == true) {
                            latestOfficial = resp.value.officialSummary
                        }
                    }
                }
            } catch (e: ScoreException.Protocol) {
                if (session.accessToken.isNullOrBlank() && e.message?.contains("404") == true) {
                    throw ScoreException.SessionExpired(
                        "当前本地保存的是旧版网页 Cookie 会话（接口返回 HTTP 404），请点击「学号密码登录」接入移动教务接口。",
                    )
                }
                throw e
            }

            storage.saveSession(activeSession)
            storage.saveCache(
                CachedScoreArchive(
                    savedAtMillis = clockMillis(),
                    sourceLabel = "深圳教务在线同步",
                    terms = terms,
                    scoresByTerm = updatedScores,
                    officialSummary = latestOfficial,
                ),
            )
            currentSession = activeSession
            publishSharedSession(activeSession)

            val resolvedKey = if (targetTermKey == ScoreAnalytics.ALL_TERMS_KEY) {
                ScoreAnalytics.ALL_TERMS_KEY
            } else {
                terms.firstOrNull { it.termKey == targetTermKey }?.termKey
                    ?: terms.firstOrNull { it.isCurrent }?.termKey
                    ?: ScoreAnalytics.ALL_TERMS_KEY
            }
            val totalLoaded = if (resolvedKey == ScoreAnalytics.ALL_TERMS_KEY) {
                updatedScores.values.sumOf { it.size }
            } else {
                updatedScores[resolvedKey]?.size ?: 0
            }

            updateState {
                it.copy(
                    loggedIn = true,
                    sessionExpired = false,
                    connectedBaseUrl = activeSession.baseUrl,
                    profile = verified.value,
                    verifiedAtText = formatTimestamp(activeSession.verifiedAtMillis),
                    dataSourceLabel = "深圳教务在线同步",
                    terms = terms,
                    selectedTermKey = resolvedKey,
                    scoresByTerm = updatedScores,
                    officialSummary = latestOfficial,
                    infoMessage = "成绩刷新完成，当前视图共 $totalLoaded 门课程。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectTerm(termKey: String) {
        updateState {
            it.copy(
                selectedTermKey = termKey,
                selectedCourseDetail = null,
                errorMessage = null,
            )
        }
        val session = currentSession ?: return
        if (state.sessionExpired) return

        val needsFetch = if (termKey == ScoreAnalytics.ALL_TERMS_KEY) {
            state.terms.any { it.termKey !in state.scoresByTerm }
        } else {
            termKey !in state.scoresByTerm
        }
        if (needsFetch) {
            fetchMissingTermsForSelection(session, termKey, state.queryType)
        }
    }

    fun selectQueryType(queryType: ScoreQueryType) {
        if (state.queryType == queryType) return
        updateState { it.copy(queryType = queryType, errorMessage = null) }
        val session = currentSession ?: return
        if (state.sessionExpired) return
        // 在线模式下切换「正考 / 全部」时重新拉取当前选中范围
        val termKey = state.selectedTermKey
        val termsToFetch = if (termKey == ScoreAnalytics.ALL_TERMS_KEY) {
            state.terms
        } else {
            listOfNotNull(state.terms.firstOrNull { it.termKey == termKey })
        }
        if (termsToFetch.isEmpty()) return
        runAsync("正在切换为「${queryType.label}」成绩…") {
            var activeSession = session
            val updatedScores = LinkedHashMap(state.scoresByTerm)
            var latestOfficial = state.officialSummary
            for (term in termsToFetch) {
                val resp = client.fetchTermScores(activeSession, term, queryType)
                activeSession = resp.session
                updatedScores[term.termKey] = resp.value.items
                if (resp.value.officialSummary?.hasContent == true) {
                    latestOfficial = resp.value.officialSummary
                }
            }
            storage.saveSession(activeSession)
            storage.saveCache(
                CachedScoreArchive(
                    savedAtMillis = clockMillis(),
                    sourceLabel = "深圳教务在线同步",
                    terms = state.terms,
                    scoresByTerm = updatedScores,
                    officialSummary = latestOfficial,
                ),
            )
            currentSession = activeSession
            updateState {
                it.copy(
                    scoresByTerm = updatedScores,
                    officialSummary = latestOfficial,
                    infoMessage = "已切换为「${queryType.label}」视图。",
                    errorMessage = null,
                )
            }
        }
    }

    private fun fetchMissingTermsForSelection(
        session: ScoreSession,
        termKey: String,
        queryType: ScoreQueryType,
    ) {
        val missing = if (termKey == ScoreAnalytics.ALL_TERMS_KEY) {
            state.terms.filter { it.termKey !in state.scoresByTerm }
        } else {
            listOfNotNull(state.terms.firstOrNull { it.termKey == termKey })
        }
        if (missing.isEmpty()) return
        runAsync("正在拉取所选学期成绩…") {
            var activeSession = session
            val updatedScores = LinkedHashMap(state.scoresByTerm)
            var latestOfficial = state.officialSummary
            for (term in missing) {
                val resp = client.fetchTermScores(activeSession, term, queryType)
                activeSession = resp.session
                updatedScores[term.termKey] = resp.value.items
                if (resp.value.officialSummary?.hasContent == true) {
                    latestOfficial = resp.value.officialSummary
                }
            }
            storage.saveSession(activeSession)
            storage.saveCache(
                CachedScoreArchive(
                    savedAtMillis = clockMillis(),
                    sourceLabel = "深圳教务在线同步",
                    terms = state.terms,
                    scoresByTerm = updatedScores,
                    officialSummary = latestOfficial,
                ),
            )
            currentSession = activeSession
            updateState {
                it.copy(
                    scoresByTerm = updatedScores,
                    officialSummary = latestOfficial,
                    infoMessage = "已加载所选学期成绩。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectPropertyFilter(filter: CoursePropertyFilter) {
        updateState { it.copy(propertyFilter = filter) }
    }

    fun updateSearchQuery(query: String) {
        updateState { it.copy(searchQuery = query) }
    }

    fun selectSortOption(option: ScoreSortOption) {
        updateState { it.copy(sortOption = option) }
    }

    fun toggleCourseExcluded(courseId: String) {
        updateState { current ->
            val next = LinkedHashSet(current.excludedCourseIds)
            if (!next.add(courseId)) {
                next.remove(courseId)
            }
            current.copy(excludedCourseIds = next)
        }
    }

    fun resetExcludedCourses() {
        updateState {
            it.copy(
                excludedCourseIds = emptySet(),
                infoMessage = "已恢复全部课程计入 GPA。",
            )
        }
    }

    fun selectCourseDetail(course: EvaluatedCourseScore?) {
        updateState { it.copy(selectedCourseDetail = course) }
    }

    fun loadDemoDataset() {
        val bundle = ScoreEasClient.demoDataset()
        applyImportedBundle(bundle)
    }

    fun importJsonFixture(rawJson: String) {
        val bundle = try {
            ScoreEasClient.parseImportedFixture(rawJson)
        } catch (e: ScoreException.ImportError) {
            updateState { it.copy(errorMessage = e.message, infoMessage = null) }
            return
        }
        applyImportedBundle(bundle)
    }

    private fun applyImportedBundle(bundle: ImportedScoreBundle) {
        val archive = CachedScoreArchive(
            savedAtMillis = clockMillis(),
            sourceLabel = bundle.sourceLabel,
            terms = bundle.terms,
            scoresByTerm = bundle.scoresByTerm,
            officialSummary = bundle.officialSummary,
        )
        runCatching { storage.saveCache(archive) }
        val totalCount = bundle.scoresByTerm.values.sumOf { it.size }
        updateState {
            it.copy(
                dataSourceLabel = bundle.sourceLabel,
                terms = bundle.terms,
                selectedTermKey = ScoreAnalytics.ALL_TERMS_KEY,
                scoresByTerm = bundle.scoresByTerm,
                officialSummary = bundle.officialSummary,
                excludedCourseIds = emptySet(),
                selectedCourseDetail = null,
                infoMessage = "已载入「${bundle.sourceLabel}」：${bundle.terms.size} 个学期，共 $totalCount 门课程（仅脱敏数据）。",
                errorMessage = null,
            )
        }
        logger.info("loaded score bundle (terms=${bundle.terms.size}, courses=$totalCount)")
    }

    fun exportMarkdownReport(): String {
        val snapshot = state
        val markdown = ScoreReportExporter.toMarkdown(
            termLabel = snapshot.activeTermLabel,
            summary = snapshot.summary,
            courses = snapshot.visibleCourses,
            officialSummary = snapshot.officialSummary,
        )
        val savedFile = runCatching { storage.saveReportExport("score-report.md", markdown) }.getOrNull()
        val copied = clipboardCopier(markdown).isSuccess
        val hint = buildString {
            append("已生成脱敏 Markdown 报告")
            if (copied) append("并复制到剪贴板")
            if (savedFile != null) append("（已保存至 ${savedFile.name}）")
            append("。")
        }
        updateState { it.copy(infoMessage = hint, errorMessage = null) }
        return markdown
    }

    fun exportCsvReport(): String {
        val snapshot = state
        val csv = ScoreReportExporter.toCsv(
            termLabel = snapshot.activeTermLabel,
            summary = snapshot.summary,
            courses = snapshot.visibleCourses,
            officialSummary = snapshot.officialSummary,
        )
        val savedFile = runCatching { storage.saveReportExport("score-report.csv", csv) }.getOrNull()
        val copied = clipboardCopier(csv).isSuccess
        val hint = buildString {
            append("已生成脱敏 CSV 成绩表")
            if (copied) append("并复制到剪贴板")
            if (savedFile != null) append("（已保存至 ${savedFile.name}）")
            append("。")
        }
        updateState { it.copy(infoMessage = hint, errorMessage = null) }
        return csv
    }

    fun logoutAndClearCredentials() {
        loggedOutByUser = true
        currentSession = null
        runCatching { storage.clearAll() }
        runCatching { sharedSessions?.clear(DesktopSharedSessionScopes.HITSZ_EAS) }
        updateState {
            ScoreUiState(
                endpointMode = it.endpointMode,
                sharedSessionAvailable = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS) != null,
                infoMessage = "已退出并彻底清除本地教务凭据与离线成绩缓存。",
            )
        }
        logger.info("cleared local score credentials and cache")
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { sharedSessionUnsubscribe() }
            currentSession = null
            listeners.clear()
            runCatching { webLogin?.cancelActive() }
            runCatching { executor.shutdownNow() }
        }
    }

    private fun publishSharedSession(session: ScoreSession) {
        val store = sharedSessions ?: return
        runCatching {
            store.publish(
                DesktopSharedSession(
                    scope = DesktopSharedSessionScopes.HITSZ_EAS,
                    baseUrl = session.baseUrl,
                    cookies = session.cookies,
                    sourcePluginId = ScoreDesktopPlugin.PLUGIN_ID,
                    accessToken = session.accessToken,
                ),
            )
        }
    }

    private fun buildLoginRequest(mode: ScoreEndpointMode): DesktopWebLoginRequest = when (mode) {
        ScoreEndpointMode.DIRECT -> DesktopWebLoginRequest(
            title = "成绩与 GPA · 一键登录深圳教务",
            entryUrl = ScorePolicy.CAS_DIRECT_LOGIN_URL,
            targetHosts = setOf(ScorePolicy.DIRECT_HOST),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = setOf("login", "authserver", "/portal", "/authentication/require", "/trust", "caslogin", "/logout"),
            cookieDomains = setOf(ScorePolicy.DIRECT_HOST),
            requiredCookieNames = emptySet(),
            allowedCookieNames = setOf("SESSION", "JSESSIONID", "route"),
            requiredCookiePath = "/",
            requireSecureCookies = false,
            requiredCookieAnyOf = listOf(
                setOf("SESSION"),
                setOf("JSESSIONID", "route"),
                setOf("JSESSIONID"),
            ),
            allowHttpTargetLanding = true,
        )

        ScoreEndpointMode.PROXY -> DesktopWebLoginRequest(
            title = "成绩与 GPA（校外代理）· 一键登录",
            entryUrl = ScorePolicy.PROXY_LOGIN_URL,
            targetHosts = setOf(ScorePolicy.PROXY_HOST),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = setOf("login", "authserver", "/portal", "/authentication/require", "/trust", "caslogin", "/logout"),
            cookieDomains = setOf(ScorePolicy.PROXY_HOST, "hitsz.edu.cn"),
            requiredCookieNames = setOf("SESSION"),
            allowedCookieNames = setOf("SESSION", "JSESSIONID", "route", "sdp_user_token", "twfid"),
            requiredCookiePath = null,
            requireSecureCookies = false,
        )
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        executor.execute {
            if (closed.get()) return@execute
            try {
                block()
            } catch (e: ScoreException.SessionExpired) {
                updateState {
                    it.copy(
                        sessionExpired = true,
                        errorMessage = e.message ?: "教务会话已过期，请重新登录并同步 Cookie",
                        infoMessage = null,
                    )
                }
                logger.warn("score session expired")
            } catch (e: ScoreException) {
                updateState {
                    it.copy(
                        errorMessage = e.message ?: "成绩查询失败",
                        infoMessage = null,
                    )
                }
                logger.warn("score operation failed: ${e.javaClass.simpleName}")
            } catch (t: Throwable) {
                updateState {
                    it.copy(
                        errorMessage = "操作失败：${t.message ?: t.javaClass.simpleName}",
                        infoMessage = null,
                    )
                }
                logger.error("unexpected score controller error: ${t.javaClass.simpleName}")
            } finally {
                updateState { it.copy(busy = false, busyMessage = null) }
            }
        }
    }

    private fun formatTimestamp(millis: Long): String? {
        if (millis <= 0L) return null
        return Instant.ofEpochMilli(millis)
            .atZone(zone)
            .format(TIME_FORMATTER)
    }

    companion object {
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开默认浏览器" }
            desktop.browse(URI(url))
        }

        private fun defaultCopyToClipboard(text: String): Result<Unit> = runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
        }
    }
}
