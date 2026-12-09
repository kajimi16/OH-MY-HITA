package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasCallResult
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ACCOUNT_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun formatAccountTimestamp(millis: Long, zone: ZoneId): String? {
    if (millis <= 0L) return null
    return Instant.ofEpochMilli(millis).atZone(zone).format(ACCOUNT_TIME_FORMATTER)
}

internal fun resolveAccountEndpointMode(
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

internal fun matchesEasSession(current: HitszEasSession?, incoming: DesktopSharedSession): Boolean {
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

internal fun matchesSameEasCredentials(a: HitszEasSession?, b: HitszEasSession): Boolean {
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

internal fun resolveEffectiveEasProfile(
    incoming: HitszStudentProfile?,
    session: HitszEasSession,
    currentSession: HitszEasSession?,
    accountStore: DesktopAccountStore,
): HitszStudentProfile? {
    if (!isPlaceholderEasProfile(incoming)) return incoming
    if (matchesSameEasCredentials(currentSession, session) && !isPlaceholderEasProfile(currentSession?.profile)) {
        return currentSession?.profile
    }
    return accountStore.findMatchingLegacyProfile(session.accessToken, session.cookies)
}

internal fun sanitizeIncomingSharedCandidate(
    incoming: DesktopSharedSession,
    mobileBaseUrl: String,
    fallbackMode: HitszEasEndpointMode,
): HitszEasSession? {
    val sharedToken = incoming.accessToken?.trim()?.takeIf { it.isNotEmpty() }
    val cleanCookies = if (sharedToken != null) {
        incoming.cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .associateTo(LinkedHashMap()) { (k, v) -> k.trim() to v.trim() }
    } else {
        runCatching { HitszCookieSanitizer.validateMap(incoming.cookies) }.getOrNull() ?: return null
    }
    val baseUrl = incoming.baseUrl.trim().takeIf { it.isNotEmpty() }
        ?: if (sharedToken != null) mobileBaseUrl else HitszEasPolicy.resolveBaseUrl(cleanCookies, fallbackMode)
    return HitszEasSession(
        baseUrl = baseUrl,
        cookies = cleanCookies,
        accessToken = sharedToken,
    )
}

internal fun buildSharedEasSession(
    session: HitszEasSession,
    sourcePluginId: String,
    updatedAtMillis: Long,
): DesktopSharedSession = DesktopSharedSession(
    scope = DesktopSharedSessionScopes.HITSZ_EAS,
    baseUrl = session.baseUrl,
    cookies = session.cookies,
    sourcePluginId = sourcePluginId,
    updatedAtMillis = updatedAtMillis,
    accessToken = session.accessToken,
)

internal fun DesktopAccountUiState.withLoggedOutSession(
    hasSharedBrowserProfile: Boolean = this.hasSharedBrowserProfile,
    infoMessage: String? = null,
): DesktopAccountUiState = copy(
    loggedIn = false,
    sessionExpired = false,
    usingMobileToken = false,
    connectedBaseUrl = null,
    easDisplayName = null,
    maskedStudentId = null,
    department = null,
    studentType = null,
    verifiedAtText = null,
    hasSharedBrowserProfile = hasSharedBrowserProfile,
    infoMessage = infoMessage,
    errorMessage = null,
)

internal fun DesktopAccountUiState.withActiveSession(
    session: HitszEasSession,
    profile: HitszStudentProfile?,
    mode: HitszEasEndpointMode,
    verifiedAtText: String?,
    hasSharedBrowserProfile: Boolean = this.hasSharedBrowserProfile,
    infoMessage: String? = this.infoMessage,
): DesktopAccountUiState = copy(
    loggedIn = true,
    sessionExpired = false,
    usingMobileToken = !session.accessToken.isNullOrBlank(),
    endpointMode = mode,
    connectedBaseUrl = session.baseUrl,
    easDisplayName = profile?.displayName,
    maskedStudentId = profile?.maskedStudentId,
    department = profile?.school,
    studentType = profile?.studentType,
    verifiedAtText = verifiedAtText,
    hasSharedBrowserProfile = hasSharedBrowserProfile,
    infoMessage = infoMessage,
    errorMessage = null,
)

internal data class RestoredAccountSession(
    val session: HitszEasSession,
    val profile: HitszStudentProfile?,
    val mode: HitszEasEndpointMode,
    val verifiedAtMillis: Long,
)

internal fun loadInitialAvatarData(
    accountStore: DesktopAccountStore,
    initialAvatarVersion: Long,
    clockMillis: () -> Long,
): AvatarImageData? {
    val bytes = runCatching { accountStore.loadAvatarBytes() }.getOrNull() ?: return null
    val version = if (initialAvatarVersion > 0L) initialAvatarVersion else clockMillis().coerceAtLeast(1L)
    return AvatarImageData(version = version, bytes = bytes)
}

internal fun restoreStoredAccountSession(
    accountStore: DesktopAccountStore,
    currentSession: HitszEasSession?,
    fallbackMode: HitszEasEndpointMode,
): RestoredAccountSession? {
    val stored = runCatching { accountStore.loadSession() }.getOrNull() ?: return null
    val mode = resolveAccountEndpointMode(stored.baseUrl, stored.endpointMode, fallbackMode)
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
    val effectiveProfile = resolveEffectiveEasProfile(storedProfile, candidate, currentSession, accountStore)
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
    return RestoredAccountSession(
        session = restored,
        profile = effectiveProfile,
        mode = mode,
        verifiedAtMillis = stored.verifiedAtMillis,
    )
}

internal fun buildStoredHostEasSession(
    session: HitszEasSession,
    profile: HitszStudentProfile?,
    mode: HitszEasEndpointMode,
): StoredHostEasSession = StoredHostEasSession(
    baseUrl = session.baseUrl,
    cookies = session.cookies,
    accessToken = session.accessToken,
    endpointMode = mode.name,
    displayName = profile?.displayName,
    maskedStudentId = profile?.maskedStudentId,
    department = profile?.school,
    studentType = profile?.studentType,
    verifiedAtMillis = session.verifiedAtMillis,
)

internal fun extractValidatedWebPopupSession(
    mode: HitszEasEndpointMode,
    completed: DesktopWebLoginResult.Completed,
): HitszEasSession {
    val allowed = HitszWebLoginFactory.allowedWebCookies(mode)
    val cookies = runCatching {
        HitszCookieSanitizer.validateMap(completed.cookies.filterKeys(allowed::contains))
    }.getOrElse {
        throw HitszEasException.InvalidCookie("未收到有效的深圳教务会话 Cookie，请重试或改用其他方式登录。")
    }
    if (!HitszWebLoginFactory.hasWebSession(mode, cookies)) {
        throw HitszEasException.InvalidCookie("登录窗未返回有效的教务凭据，请完成登录后重试。")
    }
    val targetBaseUrl = HitszWebLoginFactory.resolveWebPopupBaseUrl(mode, completed.finalUrl)
    return HitszEasSession(baseUrl = targetBaseUrl, cookies = cookies)
}

internal fun verifyCookieSessionWithFallback(
    easClient: HitszEasClient,
    candidates: List<String>,
    cookies: Map<String, String>,
    shouldAbort: () -> Boolean,
): HitszEasCallResult<HitszStudentProfile> {
    return try {
        easClient.verifySession(HitszEasSession(baseUrl = candidates.first(), cookies = cookies))
    } catch (primaryErr: HitszEasException.SessionExpired) {
        if (candidates.size < 2 || shouldAbort()) {
            throw primaryErr
        }
        var recovered: HitszEasCallResult<HitszStudentProfile>? = null
        for (fallbackUrl in candidates.drop(1)) {
            if (shouldAbort()) break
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
}

internal fun prepareAvatarCropFromStore(
    accountStore: DesktopAccountStore,
    file: File,
    logger: DesktopLogger?,
): Result<LoadedAvatarSource> {
    return try {
        Result.success(accountStore.loadSourceImageForCrop(file))
    } catch (e: IllegalArgumentException) {
        val msg = e.message ?: "无法读取所选图片，请选择 PNG、JPG、BMP 或 GIF 图片。"
        Result.failure(IllegalArgumentException(msg, e))
    } catch (e: CancellationException) {
        throw e
    } catch (t: Exception) {
        SafeLog.warn(logger, "failed to prepare avatar image for crop: ${t.javaClass.simpleName}")
        Result.failure(IllegalArgumentException("加载头像原图失败，请确认图片格式有效后重试。", t))
    }
}

internal fun saveAvatarFromStore(
    accountStore: DesktopAccountStore,
    file: File,
    crop: AvatarCropSpec,
    currentAvatarVersion: Long,
    clockMillis: () -> Long,
    logger: DesktopLogger?,
): Result<AvatarImageData> {
    return try {
        val pngBytes = accountStore.saveAvatarFromFile(file, crop)
        val nextVersion = maxOf(clockMillis(), currentAvatarVersion + 1L)
        Result.success(AvatarImageData(version = nextVersion, bytes = pngBytes))
    } catch (e: IllegalArgumentException) {
        val msg = e.message ?: "头像文件无效，请选择 PNG、JPG、BMP 或 GIF 图片。"
        Result.failure(IllegalArgumentException(msg, e))
    } catch (e: CancellationException) {
        throw e
    } catch (t: Exception) {
        SafeLog.warn(logger, "failed to update desktop avatar: ${t.javaClass.simpleName}")
        Result.failure(IllegalArgumentException("保存头像失败，请确认图片格式有效后重试。", t))
    }
}

internal fun DesktopAccountUiState.withWebLoginNonCompleted(
    result: DesktopWebLoginResult,
    serviceAvailable: Boolean,
    hasShared: Boolean,
): DesktopAccountUiState = when (result) {
    DesktopWebLoginResult.Cancelled -> copy(
        infoMessage = "已取消独立窗口登录。",
        errorMessage = null,
        hasSharedBrowserProfile = hasShared,
    )

    is DesktopWebLoginResult.Unavailable -> copy(
        webLoginAvailable = serviceAvailable,
        hasSharedBrowserProfile = hasShared,
        errorMessage = result.reason.ifBlank { "独立登录窗当前不可用，请改用学号密码或手动 Cookie。" },
        infoMessage = null,
    )

    is DesktopWebLoginResult.Failed -> copy(
        hasSharedBrowserProfile = hasShared,
        errorMessage = result.reason.ifBlank { "独立登录窗认证失败，请重试或改用其他登录方式。" },
        infoMessage = null,
    )

    is DesktopWebLoginResult.Completed -> this
}

internal fun isSharedSessionRotated(candidate: HitszEasSession, verified: HitszEasSession): Boolean =
    verified.cookies != candidate.cookies ||
        verified.baseUrl != candidate.baseUrl ||
        verified.accessToken != candidate.accessToken

internal fun DesktopAccountUiState.withAccountWorkerError(
    error: Throwable,
    logger: DesktopLogger?,
): DesktopAccountUiState = when (error) {
    is HitszEasException.SessionExpired -> {
        SafeLog.warn(logger, "host HITSZ EAS session expired")
        copy(
            sessionExpired = true,
            errorMessage = error.message ?: "教务会话已过期，请重新登录。",
            infoMessage = null,
        )
    }

    is HitszEasException -> {
        SafeLog.warn(logger, "host HITSZ EAS operation failed: ${error.javaClass.simpleName}")
        copy(
            errorMessage = error.message ?: "教务登录失败",
            infoMessage = null,
        )
    }

    else -> {
        SafeLog.error(logger, "unexpected host HITSZ EAS error: ${error.javaClass.simpleName}")
        copy(
            errorMessage = "操作失败：${error.message ?: error.javaClass.simpleName}",
            infoMessage = null,
        )
    }
}

internal fun executeWebPopupLogin(
    service: DesktopWebLoginService,
    easClient: HitszEasClient,
    mode: HitszEasEndpointMode,
    shouldAbort: () -> Boolean,
    onBusyValidating: (hasShared: Boolean) -> Unit,
    onSuccess: (HitszEasCallResult<HitszStudentProfile>) -> Unit,
    onNonCompleted: (DesktopWebLoginResult, Boolean) -> Unit,
) {
    val result = service.login(HitszWebLoginFactory.buildWebLoginRequest(mode))
    val hasShared = runCatching { service.hasSharedProfile }.getOrDefault(false)
    if (shouldAbort()) return
    when (result) {
        is DesktopWebLoginResult.Completed -> {
            val candidateSession = extractValidatedWebPopupSession(mode, result)
            onBusyValidating(hasShared)
            val verified = easClient.verifySession(candidateSession)
            if (shouldAbort()) return
            onSuccess(verified)
        }

        DesktopWebLoginResult.Cancelled,
        is DesktopWebLoginResult.Unavailable,
        is DesktopWebLoginResult.Failed -> onNonCompleted(result, hasShared)
    }
}

internal fun persistActiveAccountSession(
    session: HitszEasSession,
    profile: HitszStudentProfile,
    currentSession: HitszEasSession?,
    fallbackMode: HitszEasEndpointMode,
    accountStore: DesktopAccountStore,
): Triple<HitszEasSession, HitszStudentProfile?, HitszEasEndpointMode> {
    val resolvedMode = resolveAccountEndpointMode(session.baseUrl, null, fallbackMode)
    val effectiveProfile = resolveEffectiveEasProfile(profile, session, currentSession, accountStore)
    val effectiveSession = session.copy(profile = effectiveProfile)
    accountStore.saveSession(buildStoredHostEasSession(effectiveSession, effectiveProfile, resolvedMode))
    return Triple(effectiveSession, effectiveProfile, resolvedMode)
}

internal fun clearLocalAndSharedBrowserSession(
    accountStore: DesktopAccountStore,
    webLoginService: DesktopWebLoginService?,
    clearBrowserProfile: Boolean,
): Boolean {
    runCatching { accountStore.clearSession() }
    if (clearBrowserProfile) {
        runCatching { webLoginService?.clearSharedProfile() }
    }
    return runCatching { webLoginService?.hasSharedProfile == true }.getOrDefault(false)
}

