package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportResult
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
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

/** 深圳教务插件交互状态快照（绝不包含原始 Cookie 值）。 */
data class HitszEasUiState(
    val endpointMode: HitszEasEndpointMode = HitszEasEndpointMode.DIRECT,
    val loggedIn: Boolean = false,
    val sessionExpired: Boolean = false,
    val usingMobileToken: Boolean = false,
    val connectedBaseUrl: String? = null,
    val profile: HitszStudentProfile? = null,
    val verifiedAtText: String? = null,
    val terms: List<HitszTerm> = emptyList(),
    val selectedTerm: HitszTerm? = null,
    val termStartDateInput: String = "",
    val preview: HitszTimetablePreview? = null,
    val importMode: DesktopTimetableImportMode = DesktopTimetableImportMode.UPSERT,
    val importerAvailable: Boolean = false,
    val sharedSessionAvailable: Boolean = false,
    val lastImportResult: DesktopTimetableImportResult? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)

/**
 * 深圳教务桌面端插件控制器。
 *
 * 协调浏览器登录、Cookie 校验与持久化、学期/课表拉取以及宿主 `DesktopTimetableImporter` 调用。
 * 纯 JVM 实现，不依赖 Compose Material，便于无头单测覆盖全链路。
 */
class HitszEasController(
    private val client: HitszEasClient,
    private val sessionStore: HitszSessionStore,
    private val importerProvider: () -> DesktopTimetableImporter?,
    private val logger: DesktopLogger,
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val clipboardCopier: (String) -> Result<Unit> = ::defaultCopyToClipboard,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hitsz-eas-worker").apply { isDaemon = true }
    },
    private val zone: ZoneId = HitszTimetableMapper.DEFAULT_ZONE,
    private val embeddedLogin: HitszEmbeddedLogin = NativeHitszEmbeddedLogin(),
    private val sharedSessions: DesktopSharedSessionStore? = null,
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(HitszEasUiState) -> Unit>()

    @Volatile
    private var currentSession: HitszEasSession? = null

    @Volatile
    private var currentTimetable: HitszTermTimetable? = null

    @Volatile
    private var loggedOutByUser: Boolean = false

    @Volatile
    private var state: HitszEasUiState = HitszEasUiState(
        importerAvailable = importerProvider() != null,
    )

    private val sharedSessionUnsubscribe: () -> Unit

    init {
        restoreSavedSession()
        val initialShared = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)
        if (initialShared != null) {
            updateState { it.copy(sharedSessionAvailable = true) }
        }
        sharedSessionUnsubscribe = sharedSessions?.addListener(DesktopSharedSessionScopes.HITSZ_EAS) { incoming ->
            if (closed.get()) return@addListener
            updateState { it.copy(sharedSessionAvailable = incoming != null) }
            if (incoming != null &&
                incoming.sourcePluginId != HitszEasDesktopPlugin.PLUGIN_ID &&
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

    fun currentState(): HitszEasUiState = state

    fun addListener(listener: (HitszEasUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (HitszEasUiState) -> HitszEasUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        for (listener in listeners) {
            runCatching { listener(next) }
        }
    }

    private fun restoreSavedSession() {
        val saved = runCatching { sessionStore.load() }.getOrNull() ?: return
        currentSession = saved
        val mode = if (saved.baseUrl.contains(HitszEasPolicy.PROXY_HOST)) {
            HitszEasEndpointMode.PROXY
        } else {
            HitszEasEndpointMode.DIRECT
        }
        updateState {
            it.copy(
                endpointMode = mode,
                loggedIn = true,
                sessionExpired = false,
                usingMobileToken = !saved.accessToken.isNullOrBlank(),
                connectedBaseUrl = saved.baseUrl,
                profile = saved.profile ?: HitszStudentProfile(displayName = "已恢复本地会话"),
                verifiedAtText = formatTimestamp(saved.verifiedAtMillis),
                infoMessage = "已从本地安全目录恢复教务会话，可点击「刷新状态 / 学期」同步最新学期。",
            )
        }
        publishSharedSession(saved)
        SafeLog.info(logger, "restored local HITSZ EAS session (${HitszCookieSanitizer.redactForLog(saved.cookies)})")
    }

    fun selectEndpointMode(mode: HitszEasEndpointMode) {
        updateState { it.copy(endpointMode = mode, errorMessage = null) }
    }

    fun selectImportMode(mode: DesktopTimetableImportMode) {
        updateState { it.copy(importMode = mode) }
    }

    fun openBrowserLogin() {
        val url = state.endpointMode.loginPortalUrl
        if (!HitszEasPolicy.isAllowedLoginUrl(url)) {
            updateState { it.copy(errorMessage = "登录入口地址不在深圳教务白名单内") }
            return
        }
        val result = browserOpener(url)
        if (result.isSuccess) {
            updateState {
                it.copy(
                    infoMessage = "已在系统浏览器打开深圳统一身份认证，完成登录后请复制教务页面的 Cookie 粘贴到下方。",
                    errorMessage = null,
                )
            }
            SafeLog.info(logger, "opened system browser for HITSZ login (mode=${state.endpointMode.name})")
        } else {
            val copyFallback = clipboardCopier(url)
            val fallbackHint = if (copyFallback.isSuccess) {
                "已自动复制登录链接到剪贴板，请手动粘贴到浏览器打开。"
            } else {
                "请手动在浏览器访问：$url"
            }
            updateState {
                it.copy(
                    infoMessage = null,
                    errorMessage = "无法自动唤起系统浏览器：$fallbackHint",
                )
            }
            SafeLog.warn(logger, "failed to open system browser; provided fallback URL hint")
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

    fun loginWithCredentials(username: String, password: String) {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            updateState { it.copy(errorMessage = "请输入学号和密码", infoMessage = null) }
            return
        }
        if (closed.get() || state.busy) return
        loggedOutByUser = false
        SafeLog.info(logger, "logging into HITSZ EAS via mobile LDAP credentials")
        runAsync("正在登录深圳移动教务并拉取学期列表…") {
            val loginResult = client.loginWithCredentials(cleanUser, password)
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            verifyAndLoadTerms(loginResult.session)
            val session = currentSession
            val term = state.selectedTerm
            if (session != null && term != null && !closed.get()) {
                updateState { it.copy(busyMessage = "正在加载当前学期课表预览…") }
                loadTimetablePreview(session, term, null)
            }
        }
    }

    fun loginWithCookie(rawCookieInput: String) {
        val cookies = try {
            HitszCookieSanitizer.parseAndValidate(rawCookieInput)
        } catch (e: HitszEasException.InvalidCookie) {
            updateState { it.copy(errorMessage = e.message, infoMessage = null) }
            return
        }
        loggedOutByUser = false
        val candidates = HitszWebLoginFactory.buildCookieBaseUrlCandidates(cookies, state.endpointMode)
        val baseUrl = candidates.first()
        val fallbackBaseUrl = candidates.getOrNull(1)
        SafeLog.info(logger, "verifying HITSZ EAS cookie (${HitszCookieSanitizer.redactForLog(cookies)})")

        runAsync("正在验证深圳教务会话并拉取学期列表…") {
            try {
                verifyAndLoadTerms(HitszEasSession(baseUrl = baseUrl, cookies = cookies))
            } catch (primaryErr: HitszEasException.SessionExpired) {
                if (fallbackBaseUrl == null || closed.get() || Thread.currentThread().isInterrupted) {
                    throw primaryErr
                }
                try {
                    verifyAndLoadTerms(HitszEasSession(baseUrl = fallbackBaseUrl, cookies = cookies))
                } catch (_: Throwable) {
                    throw primaryErr
                }
            }
        }
    }

    val embeddedLoginAvailable: Boolean get() = embeddedLogin.available
    val embeddedLoginBrowserName: String? get() = embeddedLogin.browserName

    fun connectFromSharedSession(autoTriggered: Boolean = false) {
        val shared = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)
        if (shared == null) {
            if (!autoTriggered) {
                updateState { it.copy(errorMessage = "当前没有可复用的教务会话，请先一键登录。", infoMessage = null) }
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
            runCatching { HitszCookieSanitizer.validateMap(shared.cookies) }.getOrNull() ?: return
        }
        val baseUrl = shared.baseUrl.takeIf { it.isNotBlank() }
            ?: if (sharedToken != null) HitszEasPolicy.MOBILE_BASE_URL
            else HitszEasPolicy.resolveBaseUrl(clean, state.endpointMode)
        val mode = if (baseUrl.contains(HitszEasPolicy.PROXY_HOST)) {
            HitszEasEndpointMode.PROXY
        } else {
            HitszEasEndpointMode.DIRECT
        }
        updateState { it.copy(endpointMode = mode) }
        val candidate = HitszEasSession(baseUrl = baseUrl, cookies = clean, accessToken = sharedToken)
        runAsync("正在同步已登录的深圳教务会话…") { verifyAndLoadTerms(candidate) }
    }

    fun openEmbeddedLogin() {
        if (closed.get() || state.busy) return
        if (!embeddedLogin.available) {
            updateState { it.copy(errorMessage = "未检测到可用登录窗组件，请使用系统浏览器登录。", infoMessage = null) }
            return
        }
        loggedOutByUser = false
        val mode = state.endpointMode
        runAsync("正在等待独立登录窗完成认证…") {
            when (val result = embeddedLogin.open(mode)) {
                is EmbeddedLoginResult.Completed -> {
                    if (closed.get()) return@runAsync
                    val cookies = HitszCookieSanitizer.validateMap(result.cookies)
                    if (!HitszWebLoginFactory.hasWebSession(mode, cookies) ||
                        !cookies.keys.all(HitszWebLoginFactory.allowedWebCookies(mode)::contains)) {
                        throw HitszEasException.InvalidCookie("未收到有效的教务会话，请改用系统浏览器。")
                    }
                    updateState { it.copy(busyMessage = "正在验证深圳教务会话并拉取学期列表…") }
                    verifyAndLoadTerms(HitszEasSession(baseUrl = mode.baseUrl, cookies = cookies))
                    val session = currentSession
                    val term = state.selectedTerm
                    if (session != null && term != null && !closed.get()) {
                        updateState { it.copy(busyMessage = "正在加载当前学期课表预览…") }
                        loadTimetablePreview(session, term, null)
                    }
                }
                EmbeddedLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消独立窗口登录。") }
                EmbeddedLoginResult.Unavailable, EmbeddedLoginResult.Failed -> updateState {
                    it.copy(errorMessage = "未能完成独立窗口登录，可改用系统浏览器并粘贴 Cookie。", infoMessage = null)
                }
            }
        }
    }

    private fun verifyAndLoadTerms(candidate: HitszEasSession) {
        val verified = client.verifySession(candidate)
        val termsResult = runCatching { client.fetchTerms(verified.session) }
        val finalSession = termsResult.getOrNull()?.session ?: verified.session
        if (closed.get() || Thread.currentThread().isInterrupted) return
        sessionStore.save(finalSession)
        currentSession = finalSession
        currentTimetable = null
        publishSharedSession(finalSession)

        val terms = termsResult.getOrNull()?.value.orEmpty()
        val selected = terms.firstOrNull { it.isCurrent } ?: terms.firstOrNull()
        val defaultStartDate = selected?.let {
            (it.startDate ?: HitszEasClient.inferTermStartDate(it)).toString()
        }.orEmpty()
        val usingMobile = !finalSession.accessToken.isNullOrBlank()
        val termsError = termsResult.exceptionOrNull()
        val legacyTerms404 = !usingMobile && isLegacy404ProtocolError(termsError)

        val resolvedMode = when {
            finalSession.baseUrl.contains(HitszEasPolicy.PROXY_HOST) -> HitszEasEndpointMode.PROXY
            finalSession.baseUrl.contains(HitszEasPolicy.DIRECT_HOST) -> HitszEasEndpointMode.DIRECT
            else -> state.endpointMode
        }

        updateState {
            it.copy(
                endpointMode = resolvedMode,
                loggedIn = true,
                sessionExpired = legacyTerms404,
                usingMobileToken = usingMobile,
                connectedBaseUrl = finalSession.baseUrl,
                profile = verified.value,
                verifiedAtText = formatTimestamp(finalSession.verifiedAtMillis),
                terms = terms,
                selectedTerm = selected,
                termStartDateInput = defaultStartDate,
                preview = null,
                lastImportResult = null,
                infoMessage = when {
                    legacyTerms404 -> null
                    terms.isNotEmpty() -> "深圳教务连接成功，已加载 ${terms.size} 个学期。"
                    else -> "深圳教务连接成功，请点击「刷新状态 / 学期」重试加载学期列表。"
                },
                errorMessage = if (legacyTerms404) {
                    LEGACY_404_MIGRATION_MESSAGE
                } else {
                    termsError?.message
                },
            )
        }
        SafeLog.info(logger, "HITSZ EAS session verified and stored (terms=${terms.size})")
    }

    fun refreshSessionAndTerms() {
        val session = currentSession
        if (session == null) {
            updateState { it.copy(errorMessage = "尚未登录深圳教务，请先使用学号和密码登录") }
            return
        }
        runAsync("正在刷新深圳教务会话与学期列表…") {
            val (verified, termsResult) = try {
                val verifiedCall = client.verifySession(session)
                val termsCall = client.fetchTerms(verifiedCall.session)
                verifiedCall to termsCall
            } catch (e: HitszEasException.Protocol) {
                if (session.accessToken.isNullOrBlank() && isLegacy404ProtocolError(e)) {
                    throw HitszEasException.SessionExpired(LEGACY_404_MIGRATION_MESSAGE)
                }
                throw e
            }
            val updatedSession = termsResult.session
            sessionStore.save(updatedSession)
            currentSession = updatedSession
            publishSharedSession(updatedSession)

            val terms = termsResult.value
            val prevKey = state.selectedTerm?.termKey
            val selected = terms.firstOrNull { it.termKey == prevKey }
                ?: terms.firstOrNull { it.isCurrent }
                ?: terms.firstOrNull()
            val startDateInput = selected?.let {
                (it.startDate ?: HitszEasClient.inferTermStartDate(it)).toString()
            }.orEmpty()

            updateState {
                it.copy(
                    loggedIn = true,
                    sessionExpired = false,
                    usingMobileToken = !updatedSession.accessToken.isNullOrBlank(),
                    connectedBaseUrl = updatedSession.baseUrl,
                    profile = verified.value,
                    verifiedAtText = formatTimestamp(updatedSession.verifiedAtMillis),
                    terms = terms,
                    selectedTerm = selected,
                    termStartDateInput = startDateInput,
                    infoMessage = "会话有效，已刷新 ${terms.size} 个学期。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectTerm(term: HitszTerm) {
        currentTimetable = null
        val defaultStart = (term.startDate ?: HitszEasClient.inferTermStartDate(term)).toString()
        updateState {
            it.copy(
                selectedTerm = term,
                termStartDateInput = defaultStart,
                preview = null,
                lastImportResult = null,
                errorMessage = null,
            )
        }
    }

    fun updateTermStartDateInput(dateText: String) {
        val trimmed = dateText.trim()
        val parsedDate = runCatching { LocalDate.parse(trimmed) }.getOrNull()
        val existingTimetable = currentTimetable
        val updatedPreview = if (parsedDate != null && existingTimetable != null) {
            HitszTimetableMapper.buildPreview(existingTimetable, termStartDateOverride = parsedDate)
        } else {
            state.preview
        }
        updateState {
            it.copy(
                termStartDateInput = dateText,
                preview = updatedPreview,
                errorMessage = if (trimmed.isNotEmpty() && parsedDate == null && trimmed.length >= 10) {
                    "第一周日期格式应为 YYYY-MM-DD（例如 2026-09-07）"
                } else {
                    null
                },
            )
        }
    }

    fun fetchTimetablePreview() {
        val session = currentSession
        if (session == null) {
            updateState { it.copy(errorMessage = "请先登录深圳教务") }
            return
        }
        val term = state.selectedTerm
        if (term == null) {
            updateState { it.copy(errorMessage = "请先选择要拉取的学期") }
            return
        }
        val customStartDate = parseStartDateInputOrNull(state.termStartDateInput)
        runAsync("正在拉取《${term.displayName}》课表…") {
            loadTimetablePreview(session, term, customStartDate)
        }
    }

    private fun loadTimetablePreview(
        session: HitszEasSession,
        term: HitszTerm,
        customStartDate: LocalDate?,
    ) {
        val result = client.fetchTermTimetable(session, term)
        val updatedSession = result.session
        if (closed.get() || Thread.currentThread().isInterrupted) return
        sessionStore.save(updatedSession)
        currentSession = updatedSession

        val timetable = result.value
        currentTimetable = timetable
        val effectiveStart = customStartDate ?: timetable.termStartDate
        val preview = HitszTimetableMapper.buildPreview(timetable, termStartDateOverride = effectiveStart)
        updateState {
            it.copy(
                sessionExpired = false,
                termStartDateInput = preview.termStartDate.toString(),
                preview = preview,
                lastImportResult = null,
                infoMessage = if (preview.totalEventCount > 0) {
                    "已解析《${term.displayName}》：${preview.uniqueCourseCount} 门课程，共 ${preview.totalEventCount} 节排课。"
                } else {
                    "《${term.displayName}》暂未查询到排课记录，可切换其他学期重试。"
                },
                errorMessage = null,
            )
        }
        SafeLog.info(
            logger,
            "fetched HITSZ timetable term=${term.termKey}, courses=${preview.uniqueCourseCount}, events=${preview.totalEventCount}",
        )
    }

    fun importCurrentTimetable() {
        val timetable = currentTimetable
        if (timetable == null || timetable.courses.isEmpty()) {
            updateState { it.copy(errorMessage = "当前没有可导入的课程，请先拉取课表预览") }
            return
        }
        val importer = importerProvider()
        if (importer == null) {
            updateState {
                it.copy(
                    importerAvailable = false,
                    errorMessage = "宿主未注册 DesktopTimetableImporter 服务，当前版本桌面端暂不支持直接写入课表",
                )
            }
            return
        }
        val startDateOverride = parseStartDateInputOrNull(state.termStartDateInput)
        if (state.termStartDateInput.isNotBlank() && startDateOverride == null) {
            updateState { it.copy(errorMessage = "第一周日期格式无效，请使用 YYYY-MM-DD（例如 2026-09-07）") }
            return
        }
        val mode = state.importMode
        runAsync("正在写入宿主桌面课表…") {
            val request = HitszTimetableMapper.toImportRequest(
                timetable = timetable,
                mode = mode,
                termStartDateOverride = startDateOverride,
                zone = zone,
            )
            val importResult = importer.importTimetable(request)
            updateState {
                it.copy(
                    importerAvailable = true,
                    lastImportResult = importResult,
                    infoMessage = "已导入《${importResult.timetableName}》：新增 ${importResult.addedEvents} 节，" +
                        "更新 ${importResult.updatedEvents} 节，跳过重复 ${importResult.skippedDuplicates} 节；「课表」与「今日日程」已刷新。",
                    errorMessage = null,
                )
            }
            SafeLog.info(
                logger,
                "imported HITSZ timetable id=${importResult.timetableId}, added=${importResult.addedEvents}, " +
                    "updated=${importResult.updatedEvents}, skipped=${importResult.skippedDuplicates}",
            )
        }
    }

    fun switchToCredentialLogin() {
        loggedOutByUser = false
        currentSession = null
        currentTimetable = null
        runCatching { sessionStore.clear() }
        runCatching { sharedSessions?.clear(DesktopSharedSessionScopes.HITSZ_EAS) }
        updateState {
            HitszEasUiState(
                endpointMode = it.endpointMode,
                importerAvailable = importerProvider() != null,
                sharedSessionAvailable = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS) != null,
                infoMessage = "已切换到学号与统一身份认证密码登录（移动教务直连接口）。",
            )
        }
    }

    fun logoutAndClearCredentials() {
        loggedOutByUser = true
        currentSession = null
        currentTimetable = null
        runCatching { sessionStore.clear() }
        runCatching { sharedSessions?.clear(DesktopSharedSessionScopes.HITSZ_EAS) }
        updateState {
            HitszEasUiState(
                endpointMode = it.endpointMode,
                importerAvailable = importerProvider() != null,
                sharedSessionAvailable = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS) != null,
                infoMessage = "已退出登录并彻底清除本地教务会话凭据。",
            )
        }
        SafeLog.info(logger, "cleared local HITSZ EAS credentials and session state")
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { sharedSessionUnsubscribe() }
            currentSession = null
            currentTimetable = null
            listeners.clear()
            runCatching { embeddedLogin.close() }
            runCatching { executor.shutdownNow() }
        }
    }

    private fun publishSharedSession(session: HitszEasSession) {
        val store = sharedSessions ?: return
        runCatching {
            store.publish(
                DesktopSharedSession(
                    scope = DesktopSharedSessionScopes.HITSZ_EAS,
                    baseUrl = session.baseUrl,
                    cookies = session.cookies,
                    sourcePluginId = HitszEasDesktopPlugin.PLUGIN_ID,
                    accessToken = session.accessToken,
                ),
            )
        }
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        executor.execute {
            if (closed.get()) return@execute
            try {
                block()
            } catch (e: HitszEasException.SessionExpired) {
                updateState {
                    it.copy(
                        sessionExpired = true,
                        errorMessage = e.message ?: "教务会话已过期，请重新登录并同步 Cookie",
                        infoMessage = null,
                    )
                }
                SafeLog.warn(logger, "HITSZ EAS session expired")
            } catch (e: HitszEasException) {
                updateState {
                    it.copy(
                        errorMessage = e.message ?: "教务操作失败",
                        infoMessage = null,
                    )
                }
                SafeLog.warn(logger, "HITSZ EAS operation failed: ${e.javaClass.simpleName}")
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                updateState {
                    it.copy(
                        errorMessage = "操作失败：${t.message ?: t.javaClass.simpleName}",
                        infoMessage = null,
                    )
                }
                SafeLog.error(logger, "unexpected HITSZ EAS controller error: ${t.javaClass.simpleName}")
            } finally {
                updateState { it.copy(busy = false, busyMessage = null) }
            }
        }
    }

    private fun parseStartDateInputOrNull(raw: String): LocalDate? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        return runCatching { LocalDate.parse(cleaned) }.getOrNull()
    }

    private fun formatTimestamp(millis: Long): String? {
        if (millis <= 0L) return null
        return Instant.ofEpochMilli(millis)
            .atZone(zone)
            .format(TIME_FORMATTER)
    }

    companion object {
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private const val LEGACY_404_MIGRATION_MESSAGE =
            "当前本地保存的是旧版网页 Cookie 会话，教务 Web 端学期接口已返回 HTTP 404；请直接在下方使用「学号 + 统一身份认证密码」登录移动教务接口。"

        private fun isLegacy404ProtocolError(error: Throwable?): Boolean =
            error is HitszEasException.Protocol && error.message?.contains("404") == true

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
