package com.stupidtree.hita.desktop

import androidx.compose.runtime.Immutable
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasCallResult
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasClient
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasException
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasSession
import com.stupidtree.hita.desktop.eas.hitsz.HitszStudentProfile
import java.io.File
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** 已编码 PNG 头像快照，按递增版本号触发 Compose 安全解码与刷新。 */
@Immutable
internal class AvatarImageData(
    val version: Long,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AvatarImageData) return false
        return version == other.version && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = version.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/** 宿主内置校园账号中心与头像 UI 状态（绝不包含原始 Cookie、Token 或密码）。 */
internal data class DesktopAccountUiState(
    val loggedIn: Boolean = false,
    val sessionExpired: Boolean = false,
    val usingMobileToken: Boolean = false,
    val endpointMode: HitszEasEndpointMode = HitszEasEndpointMode.DIRECT,
    val connectedBaseUrl: String? = null,
    val easDisplayName: String? = null,
    val maskedStudentId: String? = null,
    val department: String? = null,
    val studentType: String? = null,
    val verifiedAtText: String? = null,
    val nickname: String = "",
    val bio: String = "",
    val avatarData: AvatarImageData? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
    val webLoginAvailable: Boolean = false,
    val webLoginBrowserName: String? = null,
    val hasSharedBrowserProfile: Boolean = false,
) {
    fun effectiveDisplayName(): String =
        nickname.ifBlank { easDisplayName?.takeIf { it.isNotBlank() } ?: "未登录校园账号" }

    fun effectiveSubtitle(): String = if (loggedIn) {
        bio.ifBlank {
            listOfNotNull(maskedStudentId, department)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "教务会话已连接" }
        }
    } else {
        bio.ifBlank { "登录深圳教务 · 全局插件自动复用" }
    }
}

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
        ::defaultCookieBaseUrlCandidates,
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
        val initialAvatarBytes = runCatching { accountStore.loadAvatarBytes() }.getOrNull()
        val initialAvatarData = initialAvatarBytes?.let { bytes ->
            val version = if (initialAvatarVersion > 0L) initialAvatarVersion else clockMillis().coerceAtLeast(1L)
            AvatarImageData(version = version, bytes = bytes)
        }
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
        logger?.info("logging into host HITSZ EAS via mobile LDAP credentials")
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
            val result = service.login(buildWebLoginRequest(mode))
            val hasShared = runCatching { service.hasSharedProfile }.getOrDefault(false)
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            when (result) {
                is DesktopWebLoginResult.Completed -> {
                    val allowed = allowedWebCookies(mode)
                    val cookies = runCatching {
                        HitszCookieSanitizer.validateMap(result.cookies.filterKeys(allowed::contains))
                    }.getOrElse {
                        throw HitszEasException.InvalidCookie("未收到有效的深圳教务会话 Cookie，请重试或改用其他方式登录。")
                    }
                    if (!hasWebSession(mode, cookies)) {
                        throw HitszEasException.InvalidCookie("登录窗未返回有效的教务凭据，请完成登录后重试。")
                    }
                    val targetBaseUrl = resolveWebPopupBaseUrl(mode, result.finalUrl)
                    updateState {
                        it.copy(
                            busyMessage = "正在校验教务会话并同步至全局插件…",
                            hasSharedBrowserProfile = hasShared,
                        )
                    }
                    val verified = easClient.verifySession(
                        HitszEasSession(baseUrl = targetBaseUrl, cookies = cookies),
                    )
                    if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
                    saveAndPublishSession(
                        session = verified.session,
                        profile = verified.value,
                        fallbackMode = mode,
                        infoMessage = "已通过独立登录窗连接深圳教务，全局插件将自动复用会话。",
                        publishToShared = true,
                    )
                }

                DesktopWebLoginResult.Cancelled -> {
                    updateState {
                        it.copy(
                            infoMessage = "已取消独立窗口登录。",
                            errorMessage = null,
                            hasSharedBrowserProfile = hasShared,
                        )
                    }
                }

                is DesktopWebLoginResult.Unavailable -> {
                    updateState {
                        it.copy(
                            webLoginAvailable = service.available,
                            hasSharedBrowserProfile = hasShared,
                            errorMessage = result.reason.ifBlank { "独立登录窗当前不可用，请改用学号密码或手动 Cookie。" },
                            infoMessage = null,
                        )
                    }
                }

                is DesktopWebLoginResult.Failed -> {
                    updateState {
                        it.copy(
                            hasSharedBrowserProfile = hasShared,
                            errorMessage = result.reason.ifBlank { "独立登录窗认证失败，请重试或改用其他登录方式。" },
                            infoMessage = null,
                        )
                    }
                }
            }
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
        logger?.info("verifying host HITSZ EAS cookie (${HitszCookieSanitizer.redactForLog(cookies)})")

        runAsync("正在校验深圳教务 Cookie 并同步全局会话…") {
            val verified = try {
                easClient.verifySession(HitszEasSession(baseUrl = candidates.first(), cookies = cookies))
            } catch (primaryErr: HitszEasException.SessionExpired) {
                if (candidates.size < 2 || closed.get() || Thread.currentThread().isInterrupted) {
                    throw primaryErr
                }
                var recovered: HitszEasCallResult<HitszStudentProfile>? = null
                for (fallbackUrl in candidates.drop(1)) {
                    val attempt = runCatching {
                        easClient.verifySession(HitszEasSession(baseUrl = fallbackUrl, cookies = cookies))
                    }.getOrNull()
                    if (attempt != null) {
                        recovered = attempt
                        break
                    }
                }
                recovered ?: throw primaryErr
            }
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
        runCatching { accountStore.clearSession() }
        if (clearBrowserProfile) {
            runCatching { webLoginService?.clearSharedProfile() }
        }
        val hasShared = runCatching { webLoginService?.hasSharedProfile == true }.getOrDefault(false)
        updateState {
            it.copy(
                loggedIn = false,
                sessionExpired = false,
                usingMobileToken = false,
                connectedBaseUrl = null,
                easDisplayName = null,
                maskedStudentId = null,
                department = null,
                studentType = null,
                verifiedAtText = null,
                hasSharedBrowserProfile = hasShared,
                infoMessage = if (clearBrowserProfile) {
                    "已退出教务登录并清理独立登录窗浏览器缓存。"
                } else {
                    "已退出教务登录并清除本地会话凭据。"
                },
                errorMessage = null,
            )
        }
        suppressSharedClear = true
        try {
            runCatching { sharedSessionStore.clear(DesktopSharedSessionScopes.HITSZ_EAS) }
        } finally {
            suppressSharedClear = false
        }
        logger?.info("logged out host HITSZ EAS account (clearBrowserProfile=$clearBrowserProfile)")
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
        return try {
            val loaded = accountStore.loadSourceImageForCrop(file)
            updateState { it.copy(errorMessage = null) }
            Result.success(loaded)
        } catch (e: IllegalArgumentException) {
            val msg = e.message ?: "无法读取所选图片，请选择 PNG、JPG、BMP 或 GIF 图片。"
            updateState { it.copy(errorMessage = msg, infoMessage = null) }
            Result.failure(IllegalArgumentException(msg, e))
        } catch (t: Throwable) {
            logger?.warn("failed to prepare avatar image for crop: ${t.javaClass.simpleName}")
            val msg = "加载头像原图失败，请确认图片格式有效后重试。"
            updateState { it.copy(errorMessage = msg, infoMessage = null) }
            Result.failure(IllegalArgumentException(msg, t))
        }
    }

    fun uploadAvatar(file: File, crop: AvatarCropSpec = AvatarCropSpec()) {
        try {
            val pngBytes = accountStore.saveAvatarFromFile(file, crop)
            val nextVersion = maxOf(clockMillis(), (state.avatarData?.version ?: 0L) + 1L)
            val avatarData = AvatarImageData(version = nextVersion, bytes = pngBytes)
            val nextState = updateState {
                it.copy(
                    avatarData = avatarData,
                    infoMessage = "头像已更新。",
                    errorMessage = null,
                )
            }
            onProfileConfigChanged(nextState.nickname, nextState.bio, nextVersion)
        } catch (e: IllegalArgumentException) {
            updateState {
                it.copy(
                    errorMessage = e.message ?: "头像文件无效，请选择 PNG、JPG、BMP 或 GIF 图片。",
                    infoMessage = null,
                )
            }
        } catch (t: Throwable) {
            logger?.warn("failed to update desktop avatar: ${t.javaClass.simpleName}")
            updateState {
                it.copy(
                    errorMessage = "保存头像失败，请确认图片格式有效后重试。",
                    infoMessage = null,
                )
            }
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
        val stored = runCatching { accountStore.loadSession() }.getOrNull() ?: return
        val mode = resolveEndpointMode(stored.baseUrl, stored.endpointMode, state.endpointMode)
        val storedProfile = stored.displayName?.let { name ->
            HitszStudentProfile(
                displayName = name,
                maskedStudentId = stored.maskedStudentId,
                school = stored.department,
                studentType = stored.studentType,
            )
        }?.takeUnless(::isPlaceholderEasProfile)
        val candidate = HitszEasSession(
            baseUrl = stored.baseUrl,
            cookies = stored.cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            profile = storedProfile,
            accessToken = stored.accessToken,
        )
        val effectiveProfile = resolveEffectiveProfile(storedProfile, candidate)
        val restored = candidate.copy(profile = effectiveProfile)
        if (effectiveProfile != null && effectiveProfile != storedProfile) {
            runCatching {
                accountStore.saveSession(
                    stored.copy(
                        displayName = effectiveProfile.displayName,
                        maskedStudentId = effectiveProfile.maskedStudentId,
                        department = effectiveProfile.school,
                        studentType = effectiveProfile.studentType,
                    ),
                )
            }
        }
        currentSession = restored
        updateState {
            it.copy(
                loggedIn = true,
                sessionExpired = false,
                usingMobileToken = !restored.accessToken.isNullOrBlank(),
                endpointMode = mode,
                connectedBaseUrl = restored.baseUrl,
                easDisplayName = effectiveProfile?.displayName,
                maskedStudentId = effectiveProfile?.maskedStudentId,
                department = effectiveProfile?.school,
                studentType = effectiveProfile?.studentType,
                verifiedAtText = formatTimestamp(stored.verifiedAtMillis),
            )
        }
        publishSharedSession(restored)
        logger?.info("restored host HITSZ EAS session (${HitszCookieSanitizer.redactForLog(restored.cookies)})")
    }

    private fun handleIncomingSharedSession(incoming: DesktopSharedSession?) {
        if (incoming == null) {
            if (!suppressSharedClear && currentSession != null) {
                currentSession = null
                loggedOutByUser = true
                runCatching { accountStore.clearSession() }
                updateState {
                    it.copy(
                        loggedIn = false,
                        sessionExpired = false,
                        usingMobileToken = false,
                        connectedBaseUrl = null,
                        easDisplayName = null,
                        maskedStudentId = null,
                        department = null,
                        studentType = null,
                        verifiedAtText = null,
                        infoMessage = "教务会话已退出登录。",
                        errorMessage = null,
                    )
                }
            }
            return
        }
        if (incoming.sourcePluginId == HOST_SOURCE_ID) return
        if (matchesSession(currentSession, incoming)) return
        syncFromSharedSession(incoming)
    }

    private fun syncFromSharedSession(incoming: DesktopSharedSession) {
        val sharedToken = incoming.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCookies = if (sharedToken != null) {
            incoming.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associateTo(LinkedHashMap()) { (k, v) -> k.trim() to v.trim() }
        } else {
            runCatching { HitszCookieSanitizer.validateMap(incoming.cookies) }.getOrNull() ?: return
        }
        val baseUrl = incoming.baseUrl.trim().takeIf { it.isNotEmpty() }
            ?: if (sharedToken != null) mobileBaseUrl else HitszEasPolicy.resolveBaseUrl(cleanCookies, state.endpointMode)
        val candidate = HitszEasSession(
            baseUrl = baseUrl,
            cookies = cleanCookies,
            accessToken = sharedToken,
        )
        loggedOutByUser = false
        runAsync("正在同步插件教务会话…") {
            val verified = easClient.verifySession(candidate)
            if (closed.get() || Thread.currentThread().isInterrupted) return@runAsync
            val cookiesRotated = verified.session.cookies != cleanCookies ||
                verified.session.baseUrl != baseUrl ||
                verified.session.accessToken != sharedToken
            saveAndPublishSession(
                session = verified.session,
                profile = verified.value,
                fallbackMode = state.endpointMode,
                infoMessage = "已同步全局教务会话。",
                publishToShared = cookiesRotated,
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
        val resolvedMode = resolveEndpointMode(session.baseUrl, null, fallbackMode)
        val effectiveProfile = resolveEffectiveProfile(profile, session)
        val effectiveSession = session.copy(profile = effectiveProfile)
        val stored = StoredHostEasSession(
            baseUrl = effectiveSession.baseUrl,
            cookies = effectiveSession.cookies,
            accessToken = effectiveSession.accessToken,
            endpointMode = resolvedMode.name,
            displayName = effectiveProfile?.displayName,
            maskedStudentId = effectiveProfile?.maskedStudentId,
            department = effectiveProfile?.school,
            studentType = effectiveProfile?.studentType,
            verifiedAtMillis = effectiveSession.verifiedAtMillis,
        )
        accountStore.saveSession(stored)
        currentSession = effectiveSession
        if (publishToShared) {
            publishSharedSession(effectiveSession)
        }
        val hasShared = runCatching { webLoginService?.hasSharedProfile == true }.getOrDefault(false)
        updateState {
            it.copy(
                loggedIn = true,
                sessionExpired = false,
                usingMobileToken = !effectiveSession.accessToken.isNullOrBlank(),
                endpointMode = resolvedMode,
                connectedBaseUrl = effectiveSession.baseUrl,
                easDisplayName = effectiveProfile?.displayName,
                maskedStudentId = effectiveProfile?.maskedStudentId,
                department = effectiveProfile?.school,
                studentType = effectiveProfile?.studentType,
                verifiedAtText = formatTimestamp(effectiveSession.verifiedAtMillis),
                hasSharedBrowserProfile = hasShared,
                infoMessage = infoMessage,
                errorMessage = null,
            )
        }
        logger?.info(
            "host HITSZ EAS session active (mode=${resolvedMode.name}, ${HitszCookieSanitizer.redactForLog(effectiveSession.cookies)}, hasToken=${!effectiveSession.accessToken.isNullOrBlank()})",
        )
    }

    private fun resolveEffectiveProfile(
        incoming: HitszStudentProfile?,
        session: HitszEasSession,
    ): HitszStudentProfile? {
        if (!isPlaceholderEasProfile(incoming)) return incoming
        val existing = currentSession
        if (matchesSameCredentials(existing, session) && !isPlaceholderEasProfile(existing?.profile)) {
            return existing?.profile
        }
        return accountStore.findMatchingLegacyProfile(session.accessToken, session.cookies)
    }

    private fun publishSharedSession(session: HitszEasSession) {
        runCatching {
            sharedSessionStore.publish(
                DesktopSharedSession(
                    scope = DesktopSharedSessionScopes.HITSZ_EAS,
                    baseUrl = session.baseUrl,
                    cookies = session.cookies,
                    sourcePluginId = HOST_SOURCE_ID,
                    updatedAtMillis = clockMillis(),
                    accessToken = session.accessToken,
                ),
            )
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
                } catch (e: HitszEasException.SessionExpired) {
                    updateState {
                        it.copy(
                            sessionExpired = true,
                            errorMessage = e.message ?: "教务会话已过期，请重新登录。",
                            infoMessage = null,
                        )
                    }
                    logger?.warn("host HITSZ EAS session expired")
                } catch (e: HitszEasException) {
                    updateState {
                        it.copy(
                            errorMessage = e.message ?: "教务登录失败",
                            infoMessage = null,
                        )
                    }
                    logger?.warn("host HITSZ EAS operation failed: ${e.javaClass.simpleName}")
                } catch (t: Throwable) {
                    updateState {
                        it.copy(
                            errorMessage = "操作失败：${t.message ?: t.javaClass.simpleName}",
                            infoMessage = null,
                        )
                    }
                    logger?.error("unexpected host HITSZ EAS error: ${t.javaClass.simpleName}")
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

    private fun formatTimestamp(millis: Long): String? {
        if (millis <= 0L) return null
        return Instant.ofEpochMilli(millis)
            .atZone(zone)
            .format(TIME_FORMATTER)
    }

    companion object {
        const val HOST_SOURCE_ID = "hita.desktop.host.account"
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        private val BLOCKED_WEB_PATHS = setOf(
            "login",
            "authserver",
            "/portal",
            "/authentication/require",
            "/trust",
            "caslogin",
            "/logout",
        )

        private fun defaultCookieBaseUrlCandidates(
            cookies: Map<String, String>,
            mode: HitszEasEndpointMode,
        ): List<String> {
            val primary = HitszEasPolicy.resolveBaseUrl(cookies, mode)
            val fallback = when (primary) {
                HitszEasPolicy.DIRECT_BASE_URL -> HitszEasPolicy.PROXY_BASE_URL
                HitszEasPolicy.PROXY_BASE_URL -> HitszEasPolicy.DIRECT_BASE_URL
                else -> null
            }
            return listOfNotNull(primary, fallback)
        }

        private fun resolveEndpointMode(
            baseUrl: String,
            storedMode: String?,
            fallback: HitszEasEndpointMode,
        ): HitszEasEndpointMode = when {
            storedMode?.equals("PROXY", ignoreCase = true) == true -> HitszEasEndpointMode.PROXY
            storedMode?.equals("DIRECT", ignoreCase = true) == true -> HitszEasEndpointMode.DIRECT
            baseUrl.contains(HitszEasPolicy.PROXY_HOST) -> HitszEasEndpointMode.PROXY
            baseUrl.contains(HitszEasPolicy.DIRECT_HOST) -> HitszEasEndpointMode.DIRECT
            else -> fallback
        }

        private fun matchesSession(current: HitszEasSession?, incoming: DesktopSharedSession): Boolean {
            if (current == null) return false
            val incomingToken = incoming.accessToken?.trim()?.takeIf { it.isNotEmpty() }
            val currentToken = current.accessToken?.trim()?.takeIf { it.isNotEmpty() }
            if (incomingToken != currentToken) return false
            if (current.baseUrl != incoming.baseUrl.trim()) return false
            val incomingCookies = incoming.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
            return current.cookies == incomingCookies
        }

        private fun matchesSameCredentials(a: HitszEasSession?, b: HitszEasSession): Boolean {
            if (a == null) return false
            val aToken = a.accessToken?.trim()?.takeIf { it.isNotEmpty() }
            val bToken = b.accessToken?.trim()?.takeIf { it.isNotEmpty() }
            if (aToken != null && aToken == bToken) return true
            val aJsid = a.cookies["JSESSIONID"]?.trim()?.takeIf { it.isNotEmpty() }
            val bJsid = b.cookies["JSESSIONID"]?.trim()?.takeIf { it.isNotEmpty() }
            if (aJsid != null && aJsid == bJsid) return true
            val aSession = a.cookies["SESSION"]?.trim()?.takeIf { it.isNotEmpty() }
            val bSession = b.cookies["SESSION"]?.trim()?.takeIf { it.isNotEmpty() }
            return aSession != null && aSession == bSession
        }

        private fun allowedWebCookies(mode: HitszEasEndpointMode): Set<String> = when (mode) {
            HitszEasEndpointMode.DIRECT -> setOf("SESSION", "JSESSIONID", "route")
            HitszEasEndpointMode.PROXY -> setOf("SESSION", "JSESSIONID", "route", "sdp_user_token", "twfid")
        }

        private fun hasWebSession(mode: HitszEasEndpointMode, cookies: Map<String, String>): Boolean = when (mode) {
            HitszEasEndpointMode.DIRECT ->
                !cookies["SESSION"].isNullOrBlank() || !cookies["JSESSIONID"].isNullOrBlank()
            HitszEasEndpointMode.PROXY ->
                !cookies["SESSION"].isNullOrBlank()
        }

        private fun buildWebLoginRequest(mode: HitszEasEndpointMode): DesktopWebLoginRequest = when (mode) {
            HitszEasEndpointMode.DIRECT -> DesktopWebLoginRequest(
                title = "深圳教务 · 一键登录",
                entryUrl = HitszEasPolicy.CAS_DIRECT_LOGIN_URL,
                targetHosts = setOf(HitszEasPolicy.DIRECT_HOST),
                targetPathPrefixes = emptySet(),
                blockedPathSubstrings = BLOCKED_WEB_PATHS,
                cookieDomains = setOf(HitszEasPolicy.DIRECT_HOST),
                requiredCookieNames = emptySet(),
                allowedCookieNames = allowedWebCookies(HitszEasEndpointMode.DIRECT),
                requiredCookiePath = "/",
                requireSecureCookies = false,
                requiredCookieAnyOf = listOf(
                    setOf("SESSION"),
                    setOf("JSESSIONID", "route"),
                    setOf("JSESSIONID"),
                ),
                allowHttpTargetLanding = true,
            )

            HitszEasEndpointMode.PROXY -> DesktopWebLoginRequest(
                title = "深圳教务（校外代理）· 一键登录",
                entryUrl = HitszEasPolicy.PROXY_LOGIN_URL,
                targetHosts = setOf(HitszEasPolicy.PROXY_HOST),
                targetPathPrefixes = emptySet(),
                blockedPathSubstrings = BLOCKED_WEB_PATHS,
                cookieDomains = setOf(HitszEasPolicy.PROXY_HOST, "hitsz.edu.cn"),
                requiredCookieNames = setOf("SESSION"),
                allowedCookieNames = allowedWebCookies(HitszEasEndpointMode.PROXY),
                requiredCookiePath = null,
                requireSecureCookies = false,
            )
        }

        private fun resolveWebPopupBaseUrl(mode: HitszEasEndpointMode, finalUrl: String): String {
            val uri = runCatching { URI(finalUrl.trim()) }.getOrNull()
            if (uri != null && uri.host == "127.0.0.1") {
                val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: "http"
                return if (uri.port > 0) "$scheme://127.0.0.1:${uri.port}" else "$scheme://127.0.0.1"
            }
            return mode.baseUrl
        }
    }
}
