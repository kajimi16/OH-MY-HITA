package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasException
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.eas.hitsz.HitszWebLoginFactory
import com.stupidtree.hita.desktop.kit.SafeLog
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun EasAdvancedController.adoptSharedSession(shared: DesktopSharedSession, autoTriggered: Boolean) {
    if (closed.get() || currentState().busy) return
    val token = shared.accessToken?.trim()?.takeIf { it.isNotEmpty() }
    val rawCookies = shared.cookies.entries
        .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
        .associate { (k, v) -> k.trim() to v.trim() }

    if (token != null && mobileSession == null) {
        val isRealWebHost = shared.baseUrl.contains(HitszEasPolicy.DIRECT_HOST) ||
            shared.baseUrl.contains(HitszEasPolicy.PROXY_HOST)
        val mobileBase = if (!isRealWebHost && shared.baseUrl.isNotBlank()) {
            shared.baseUrl
        } else {
            HitszEasPolicy.MOBILE_BASE_URL
        }
        val candidateMobile = EasMobileSession(baseUrl = mobileBase, accessToken = token, cookies = rawCookies)
        runAsync("正在复用共享移动教务会话…") {
            val termsCall = client.fetchMobileTerms(candidateMobile)
            val activeMobile = termsCall.session
            mobileSession = activeMobile
            storage.saveMobileSession(activeMobile)
            val mergedTerms = mergeEasTerms(currentState().terms, termsCall.value)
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

    val webCookies = runCatching { HitszCookieSanitizer.validateMap(rawCookies, requireSessionKeys = true) }.getOrNull()
    if (webCookies != null && webSession == null && !shared.baseUrl.contains(HitszEasPolicy.MOBILE_HOST)) {
        val webBase = shared.baseUrl.takeIf { it.isNotBlank() }
            ?: HitszEasPolicy.resolveBaseUrl(webCookies, currentState().endpointMode.toHitszMode())
        runAsync("正在复用共享 Web 教务会话…") {
            verifyAndSaveWebSession(EasWebSession(baseUrl = webBase, cookies = webCookies))
        }
    }
}

internal fun EasAdvancedController.verifyAndSaveWebSession(candidate: EasWebSession) {
    val verified = client.verifyWebSession(candidate)
    val termsCall = client.fetchWebTerms(verified.session)
    val activeWeb = termsCall.session.copy(profile = verified.value)
    webSession = activeWeb
    storage.saveWebSession(activeWeb)
    publishSharedFromSessions()

    val current = currentState()
    val mergedTerms = mergeEasTerms(termsCall.value, current.terms)
    val chosen = mergedTerms.firstOrNull { it.isCurrent } ?: mergedTerms.firstOrNull()
    val inferredStart = chosen?.startDate
        ?: current.limsTermStartDateInput.takeIf { it.isNotBlank() }
        ?: LocalDate.now(zone).let(LimsTimetableMapper::normalizeToMonday).toString()

    updateState {
        it.copy(
            endpointMode = if (activeWeb.baseUrl.contains(HitszEasPolicy.PROXY_HOST)) {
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
            lastVerifiedAtText = formatEasTimestamp(activeWeb.verifiedAtMillis, zone),
            infoMessage = "Web 教务已连接，已加载 ${mergedTerms.size} 个学期。",
            errorMessage = null,
        )
    }
    persistCache()
}

fun EasAdvancedController.openLimsAutoLogin() {
    val service = webLogin
    if (closed.get() || currentState().busy) return
    if (service == null || !service.available) {
        updateState { it.copy(errorMessage = "未检测到可用独立登录窗组件，请打开实验中心网页登录后粘贴 Cookie。") }
        return
    }
    val request = HitszWebLoginFactory.buildLabWebLoginRequest().copy(
        blockedPathSubstrings = setOf("login", "authserver", "/webapp/login", "caslogin", "/logout"),
        requiredCookieAnyOf = listOf(setOf("JSESSIONID"), setOf("SESSION")),
        preferSilentCasReuse = true,
    )
    runAsync("正在等待独立登录窗完成实验中心 (LIMS) 认证…") {
        when (val result = service.login(request)) {
            is DesktopWebLoginResult.Completed -> {
                val clean = HitszCookieSanitizer.validateMap(result.cookies, requireSessionKeys = false)
                fetchAndStoreLims(LimsSession(baseUrl = HitszEasPolicy.LAB_BASE_URL, cookies = clean))
            }
            DesktopWebLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消实验中心登录。") }
            is DesktopWebLoginResult.Unavailable -> updateState { it.copy(errorMessage = result.reason) }
            is DesktopWebLoginResult.Failed -> updateState { it.copy(errorMessage = result.reason) }
        }
    }
}

fun EasAdvancedController.loginLimsWithCookie(rawCookieInput: String) {
    val clean = try {
        HitszCookieSanitizer.parseAndValidate(rawCookieInput, requireSessionKeys = false)
    } catch (e: HitszEasException.InvalidCookie) {
        updateState { it.copy(errorMessage = e.message, infoMessage = null) }
        return
    }
    SafeLog.info(logger, "verifying LIMS cookie (${HitszCookieSanitizer.redactForLog(clean)})")
    runAsync("正在连接实验中心 (lab.hitsz.edu.cn) 并拉取实验课表…") {
        fetchAndStoreLims(LimsSession(baseUrl = HitszEasPolicy.LAB_BASE_URL, cookies = clean))
    }
}

internal fun EasAdvancedController.publishSharedFromSessions() {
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

internal fun EasAdvancedController.persistCache() {
    val snapshot = currentState()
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

internal fun mergeEasTerms(primary: List<EasTerm>, secondary: List<EasTerm>): List<EasTerm> {
    val map = LinkedHashMap<String, EasTerm>()
    for (t in primary) map[t.termKey] = t
    for (t in secondary) map.putIfAbsent(t.termKey, t)
    return map.values.sortedWith(
        compareByDescending<EasTerm> { it.isCurrent }
            .thenByDescending { it.yearCode }
            .thenByDescending { it.termCode },
    )
}

internal fun formatEasTimestamp(millis: Long, zone: java.time.ZoneId): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(zone)
        .format(Instant.ofEpochMilli(millis))

internal fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
    require(HitszEasPolicy.isAllowedLoginUrl(url)) { "Blocked untrusted login URL" }
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    if (desktop != null && desktop.isSupported(Desktop.Action.BROWSE)) {
        desktop.browse(URI(url))
    } else {
        error("Desktop browse is not supported")
    }
}

internal fun defaultCopyToClipboard(text: String): Result<Unit> = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}
