package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasClient
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasException
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasSession
import com.stupidtree.hita.desktop.eas.hitsz.HitszStudentProfile
import com.stupidtree.hita.desktop.eas.hitsz.HitszWebLoginFactory
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import java.io.File
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 宿主内置深圳教务账号与本地个人资料控制器。
 *
 * 职责：
 * - 启动时恢复持久化教务会话并立即发布至 [DesktopSharedSessionScopes.HITSZ_EAS]，供所有已安装插件免重复登录复用；
 * - 支持移动教务学号密码、宿主独立浏览器弹窗、手动 Cookie 三种登录通道（含 DIRECT <-> PROXY 自动回退）；
 * - 与插件侧共享会话总线双向同步（插件登录或退出时自动同步宿主状态）；
 * - 管理自定义头像（256x256 裁剪缩放）、昵称与签名持久化回调。
 */
internal class DesktopAccountController(
    private val accountStore: DesktopAccountStore,
    private val sharedSessionStore: DesktopSharedSessionStore,
    private val webLoginService: DesktopWebLoginService? = null,
    initialNickname: String = "",
    initialBio: String = "",
    initialAvatarVersion: Long = 0L,
    private val onProfileConfigChanged: (nickname: String, bio: String, avatarVersion: Long) -> Unit = { _, _, _ -> },
    private val easClient: HitszEasClient = HitszEasClient(),
    private val logger: DesktopLogger? = null,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "desktop-account-worker").apply { isDaemon = true }
    },
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val cookieBaseUrlCandidates: (Map<String, String>, HitszEasEndpointMode) -> List<String> =
        HitszWebLoginFactory::buildCookieBaseUrlCandidates,
    private val mobileBaseUrl: String = HitszEasPolicy.MOBILE_BASE_URL,
) : AutoCloseable {

    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(DesktopAccountUiState) -> Unit>()

    @Volatile
    private var currentSession: HitszEasSession? = null

    @Volatile
    private var loggedOutByUser: Boolean = false

    @Volatile
    private var suppressSharedClear: Boolean = false

    @Volatile
    private var state: DesktopAccountUiState

    private val sharedSessionUnsubscribe: () -> Unit

    init {
        val cleanNickname = DesktopConfig.normalizeProfileText(initialNickname, DesktopConfig.MAX_USER_NICKNAME_LENGTH)
        val cleanBio = DesktopConfig.normalizeProfileText(initialBio, DesktopConfig.MAX_USER_BIO_LENGTH)
        val initialAvatarData = loadInitialAvatarData(accountStore, initialAvatarVersion, clockMillis)
        state = DesktopAccountUiState(
            nickname = cleanNickname,
            bio = cleanBio,
            avatarData = initialAvatarData,
            webLoginAvailable = webLoginService?.available == true,
            webLoginBrowserName = webLoginService?.browserName,
            hasSharedBrowserProfile = webLoginService?.hasSharedProfile == true,
        )

        restoreSavedSession()

        sharedSessionUnsubscribe = sharedSessionStore.addListener(DesktopSharedSessionScopes.HITSZ_EAS) { incoming ->
            if (closed.get()) return@addListener
            handleIncomingSharedSession(incoming)
        }

        if (currentSession == null) {
            val initialShared = sharedSessionStore.get(DesktopSharedSessionScopes.HITSZ_EAS)
            if (initialShared != null && initialShared.sourcePluginId != HOST_SOURCE_ID) {
                syncFromSharedSession(initialShared)
            }
        }
    }

    fun currentState(): DesktopAccountUiState = state

    fun addListener(listener: (DesktopAccountUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    fun selectEndpointMode(mode: HitszEasEndpointMode) {
        updateState { it.copy(endpointMode = mode, errorMessage = null) }
    }

    fun loginWithCredentials(username: String, password: String) {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            updateState { it.copy(errorMessage = "请输入学号和密码", infoMessage = null) }
            return
        }
        if (closed.get() || state.busy) return
        loggedOutByUser = false
        SafeLog.info(logger, "logging into host HITSZ EAS via mobile LDAP credentials")
        runAsync("正在登录深圳移动教务并同步全局会话…") {
            val result = easClient.loginWithCredentials(cleanUser, password, mobileBaseUrl = mobileBaseUrl)
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            saveAndPublishSession(
                session = result.session,
                profile = result.value,
                fallbackMode = state.endpointMode,
                infoMessage = "已登录深圳教务，全局插件将自动复用该会话。",
                publishToShared = true,
            )
        }
    }

    fun loginWithWebPopup() {
        if (closed.get() || state.busy) return
        val service = webLoginService
        if (service == null || !service.available) {
            updateState {
                it.copy(
                    webLoginAvailable = false,
                    webLoginBrowserName = service?.browserName,
                    errorMessage = "未检测到可用的独立登录窗浏览器（Edge / Chrome），请改用学号密码或手动 Cookie 登录。",
                    infoMessage = null,
                )
            }
            return
        }
        loggedOutByUser = false
        val mode = state.endpointMode
        runAsync("正在等待独立登录窗完成认证…") {
            executeWebPopupLogin(
                service = service,
                easClient = easClient,
                mode = mode,
                shouldAbort = { closed.get() || Thread.currentThread().isInterrupted },
                onBusyValidating = { hasShared ->
                    updateState {
                        it.copy(
                            busyMessage = "正在校验教务会话并同步至全局插件…",
                            hasSharedBrowserProfile = hasShared,
                        )
                    }
                },
                onSuccess = { verified ->
                    saveAndPublishSession(
                        session = verified.session,
                        profile = verified.value,
                        fallbackMode = mode,
                        infoMessage = "已通过独立登录窗连接深圳教务，全局插件将自动复用会话。",
                        publishToShared = true,
                    )
                },
                onNonCompleted = { result, hasShared ->
                    updateState { it.withWebLoginNonCompleted(result, service.available, hasShared) }
                },
            )
        }
    }

    fun loginWithCookie(rawCookie: String) {
        val cookies = try {
            HitszCookieSanitizer.parseAndValidate(rawCookie)
        } catch (e: HitszEasException.InvalidCookie) {
            updateState { it.copy(errorMessage = e.message, infoMessage = null) }
            return
        }
        if (closed.get() || state.busy) return
        loggedOutByUser = false
        val currentMode = state.endpointMode
        val candidates = cookieBaseUrlCandidates(cookies, currentMode).distinct()
        if (candidates.isEmpty()) {
            updateState { it.copy(errorMessage = "未找到可用的深圳教务通道地址", infoMessage = null) }
            return
        }
        SafeLog.info(logger, "verifying host HITSZ EAS cookie (${HitszCookieSanitizer.redactForLog(cookies)})")

        runAsync("正在校验深圳教务 Cookie 并同步全局会话…") {
            val verified = verifyCookieSessionWithFallback(
                easClient = easClient,
                candidates = candidates,
                cookies = cookies,
                shouldAbort = { closed.get() || Thread.currentThread().isInterrupted },
            )
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            saveAndPublishSession(
                session = verified.session,
                profile = verified.value,
                fallbackMode = currentMode,
                infoMessage = "已连接深圳教务会话，全局插件将自动复用。",
                publishToShared = true,
            )
        }
    }

    fun refreshSession() {
        val session = currentSession
        if (session == null) {
            updateState { it.copy(errorMessage = "当前尚未登录深圳教务，请先登录。", infoMessage = null) }
            return
        }
        if (closed.get() || state.busy) return
        runAsync("正在校验并刷新深圳教务会话…") {
            val verified = easClient.verifySession(session)
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            saveAndPublishSession(
                session = verified.session,
                profile = verified.value,
                fallbackMode = state.endpointMode,
                infoMessage = "教务会话有效，已刷新并同步至全局插件。",
                publishToShared = true,
            )
        }
    }

    fun logout(clearBrowserProfile: Boolean = false) {
        loggedOutByUser = true
        currentSession = null
        val hasShared = clearLocalAndSharedBrowserSession(accountStore, webLoginService, clearBrowserProfile)
        updateState {
            it.withLoggedOutSession(
                hasSharedBrowserProfile = hasShared,
                infoMessage = if (clearBrowserProfile) {
                    "已退出教务登录并清理独立登录窗浏览器缓存。"
                } else {
                    "已退出教务登录并清除本地会话凭据。"
                },
            )
        }
        suppressSharedClear = true
        try {
            runCatching { sharedSessionStore.clear(DesktopSharedSessionScopes.HITSZ_EAS) }
        } finally {
            suppressSharedClear = false
        }
        SafeLog.info(logger, "logged out host HITSZ EAS account (clearBrowserProfile=$clearBrowserProfile)")
    }

    fun updateProfile(nickname: String, bio: String) {
        val cleanNickname = DesktopConfig.normalizeProfileText(nickname, DesktopConfig.MAX_USER_NICKNAME_LENGTH)
        val cleanBio = DesktopConfig.normalizeProfileText(bio, DesktopConfig.MAX_USER_BIO_LENGTH)
        val nextState = updateState {
            it.copy(
                nickname = cleanNickname,
                bio = cleanBio,
                infoMessage = "个人资料已保存。",
                errorMessage = null,
            )
        }
        onProfileConfigChanged(cleanNickname, cleanBio, nextState.avatarData?.version ?: 0L)
    }

    fun prepareAvatarCrop(file: File): Result<LoadedAvatarSource> {
        val result = prepareAvatarCropFromStore(accountStore, file, logger)
        result.onSuccess {
            updateState { it.copy(errorMessage = null) }
        }.onFailure { err ->
            updateState { it.copy(errorMessage = err.message, infoMessage = null) }
        }
        return result
    }

    fun uploadAvatar(file: File, crop: AvatarCropSpec = AvatarCropSpec()) {
        val result = saveAvatarFromStore(
            accountStore = accountStore,
            file = file,
            crop = crop,
            currentAvatarVersion = state.avatarData?.version ?: 0L,
            clockMillis = clockMillis,
            logger = logger,
        )
        result.onSuccess { avatarData ->
            val nextState = updateState {
                it.copy(
                    avatarData = avatarData,
                    infoMessage = "头像已更新。",
                    errorMessage = null,
                )
            }
            onProfileConfigChanged(nextState.nickname, nextState.bio, avatarData.version)
        }.onFailure { err ->
            updateState { it.copy(errorMessage = err.message, infoMessage = null) }
        }
    }

    fun resetAvatar() {
        runCatching { accountStore.clearAvatar() }
        val nextState = updateState {
            it.copy(
                avatarData = null,
                infoMessage = "已恢复默认头像。",
                errorMessage = null,
            )
        }
        onProfileConfigChanged(nextState.nickname, nextState.bio, 0L)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { sharedSessionUnsubscribe() }
            currentSession = null
            listeners.clear()
            runCatching { executor.shutdownNow() }
        }
    }

    private fun restoreSavedSession() {
        val restored = restoreStoredAccountSession(accountStore, currentSession, state.endpointMode) ?: return
        currentSession = restored.session
        updateState {
            it.withActiveSession(
                session = restored.session,
                profile = restored.profile,
                mode = restored.mode,
                verifiedAtText = formatAccountTimestamp(restored.verifiedAtMillis, zone),
            )
        }
        publishSharedSession(restored.session)
        SafeLog.info(logger, "restored host HITSZ EAS session (${HitszCookieSanitizer.redactForLog(restored.session.cookies)})")
    }

    private fun handleIncomingSharedSession(incoming: DesktopSharedSession?) {
        if (incoming == null) {
            if (!suppressSharedClear && currentSession != null) {
                currentSession = null
                loggedOutByUser = true
                runCatching { accountStore.clearSession() }
                updateState { it.withLoggedOutSession(infoMessage = "教务会话已退出登录。") }
            }
            return
        }
        if (incoming.sourcePluginId == HOST_SOURCE_ID) return
        if (matchesEasSession(currentSession, incoming)) return
        syncFromSharedSession(incoming)
    }

    private fun syncFromSharedSession(incoming: DesktopSharedSession) {
        val candidate = sanitizeIncomingSharedCandidate(incoming, mobileBaseUrl, state.endpointMode) ?: return
        loggedOutByUser = false
        runAsync("正在同步插件教务会话…") {
            val verified = easClient.verifySession(candidate)
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            saveAndPublishSession(
                session = verified.session,
                profile = verified.value,
                fallbackMode = state.endpointMode,
                infoMessage = "已同步全局教务会话。",
                publishToShared = isSharedSessionRotated(candidate, verified.session),
            )
        }
    }

    private fun saveAndPublishSession(
        session: HitszEasSession,
        profile: HitszStudentProfile,
        fallbackMode: HitszEasEndpointMode,
        infoMessage: String,
        publishToShared: Boolean,
    ) {
        val (effectiveSession, effectiveProfile, resolvedMode) = persistActiveAccountSession(
            session = session,
            profile = profile,
            currentSession = currentSession,
            fallbackMode = fallbackMode,
            accountStore = accountStore,
        )
        currentSession = effectiveSession
        if (publishToShared) publishSharedSession(effectiveSession)
        val hasShared = runCatching { webLoginService?.hasSharedProfile == true }.getOrDefault(false)
        updateState {
            it.withActiveSession(
                session = effectiveSession,
                profile = effectiveProfile,
                mode = resolvedMode,
                verifiedAtText = formatAccountTimestamp(effectiveSession.verifiedAtMillis, zone),
                hasSharedBrowserProfile = hasShared,
                infoMessage = infoMessage,
            )
        }
        SafeLog.info(
            logger,
            "host HITSZ EAS session active (mode=${resolvedMode.name}, ${HitszCookieSanitizer.redactForLog(effectiveSession.cookies)}, hasToken=${!effectiveSession.accessToken.isNullOrBlank()})",
        )
    }

    private fun publishSharedSession(session: HitszEasSession) {
        runCatching {
            sharedSessionStore.publish(buildSharedEasSession(session, HOST_SOURCE_ID, clockMillis()))
        }
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        val acquired = synchronized(lock) {
            if (closed.get() || state.busy) {
                false
            } else {
                state = state.copy(busy = true, busyMessage = busyText, errorMessage = null)
                true
            }
        }
        if (!acquired) return
        notifyListeners(state)

        try {
            executor.execute {
                if (closed.get()) {
                    updateState { it.copy(busy = false, busyMessage = null) }
                    return@execute
                }
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    updateState { it.withAccountWorkerError(t, logger) }
                } finally {
                    updateState { it.copy(busy = false, busyMessage = null) }
                }
            }
        } catch (_: RejectedExecutionException) {
            updateState { it.copy(busy = false, busyMessage = null) }
        }
    }

    private fun updateState(transform: (DesktopAccountUiState) -> DesktopAccountUiState): DesktopAccountUiState {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        notifyListeners(next)
        return next
    }

    private fun notifyListeners(next: DesktopAccountUiState) {
        for (listener in listeners) {
            runCatching { listener(next) }
        }
    }

    companion object {
        const val HOST_SOURCE_ID = "hita.desktop.host.account"
    }
}
