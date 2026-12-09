package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaClient
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaConnection
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaSnapshot
import com.stupidtree.hita.desktop.homework.grader.GraderCasLoginClient
import com.stupidtree.hita.desktop.homework.grader.GraderClient
import com.stupidtree.hita.desktop.homework.grader.GraderSessionPolicy
import com.stupidtree.hita.desktop.homework.grader.GraderSnapshot
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.store.HomeworkCredentialStore
import com.stupidtree.hita.desktop.homework.store.StoredGraderCredential
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException

/**
 * Grader 与 GeniusTA 平台认证、同步、会话持久化与登出清理编排器。
 */
internal class HomeworkPlatformSyncHelper(
    private val credentialStore: HomeworkCredentialStore,
    private val graderClient: GraderClient,
    private val geniusTaClient: GeniusTaClient,
    private val graderCasLoginClient: GraderCasLoginClient,
    private val webLogin: DesktopWebLoginService?,
    private val logger: DesktopLogger?,
    private val clock: () -> Long,
    private val stateCoordinator: HomeworkStateCoordinator,
    private val isShutdown: () -> Boolean,
) {
    @Volatile
    var graderCredential: StoredGraderCredential? = null
        private set

    @Volatile
    var geniusTaConnection: GeniusTaConnection? = null
        private set

    fun restoreSavedSessions() {
        val loaded = credentialStore.load()
        graderCredential = loaded.grader
        geniusTaConnection = loaded.geniusTa?.takeUnless { it.session.expired(clock()) }
        stateCoordinator.updateState {
            it.copy(
                graderConnected = graderCredential != null,
                graderAccountName = graderCredential?.accountName,
                geniusTaConnected = geniusTaConnection != null,
                geniusTaAccountName = geniusTaConnection?.accountName,
            )
        }
    }

    fun clearInMemorySessions() {
        graderCredential = null
        geniusTaConnection = null
    }

    fun performGraderAutoLogin(service: DesktopWebLoginService) {
        stateCoordinator.updateState {
            it.copy(graderSyncing = true, graderError = null, bannerMessage = "正在等待 Grader 登录窗完成认证…")
        }
        val request = DesktopWebLoginRequest(
            title = "Grader · 一键登录",
            entryUrl = "${GraderSessionPolicy.DEFAULT_ORIGIN}/api/login/sso?next=/",
            targetHosts = setOf("grader.hitsz.edu.cn"),
            blockedPathSubstrings = setOf("/login", "/accounts/login", "/auth", "authserver"),
            cookieDomains = setOf("grader.hitsz.edu.cn"),
            requiredCookieNames = setOf("sessionid"),
            allowedCookieNames = setOf("sessionid"),
            requireSecureCookies = false,
        )
        when (val login = service.login(request)) {
            is DesktopWebLoginResult.Completed -> {
                val sessionId = login.cookies["sessionid"].orEmpty()
                val sanitized = GraderSessionPolicy.sessionCookie("sessionid=$sessionId")
                    ?: throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "未获取有效的 Grader sessionid")
                connectGraderSync(sanitized)
            }
            DesktopWebLoginResult.Cancelled -> {
                stateCoordinator.updateState {
                    it.copy(graderSyncing = false, bannerMessage = "已取消 Grader 独立登录。")
                }
            }
            is DesktopWebLoginResult.Unavailable -> {
                stateCoordinator.updateState {
                    it.copy(graderSyncing = false, graderError = login.reason, bannerMessage = null)
                }
                throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, login.reason)
            }
            is DesktopWebLoginResult.Failed -> {
                stateCoordinator.updateState {
                    it.copy(graderSyncing = false, graderError = login.reason, bannerMessage = null)
                }
                throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, login.reason)
            }
        }
    }

    fun loginGraderWithCasSync(username: String, password: String): GraderSnapshot {
        stateCoordinator.updateState {
            it.copy(
                graderSyncing = true,
                graderError = null,
                bannerMessage = "正在通过统一身份认证登录 Grader…",
            )
        }
        return try {
            val sanitizedCookie = graderCasLoginClient.loginWithCas(username, password)
            connectGraderSync(sanitizedCookie)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = e.message, bannerMessage = null) }
            throw e
        } catch (e: Throwable) {
            val msg = "Grader 统一身份认证失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = msg, bannerMessage = null) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun connectGraderSync(cookieHeader: String): GraderSnapshot {
        stateCoordinator.updateState { it.copy(graderSyncing = true, graderError = null, bannerMessage = null) }
        return try {
            val now = clock()
            val snapshot = graderClient.fetchSnapshot(cookieHeader = cookieHeader, nowMillis = now)
            val saved = StoredGraderCredential(
                accountId = snapshot.account.id,
                accountName = snapshot.account.name,
                cookieHeader = cookieHeader,
            )
            credentialStore.saveGrader(saved)
            graderCredential = credentialStore.load().grader ?: saved
            stateCoordinator.graderItems.set(snapshot.items)
            stateCoordinator.updateState {
                it.copy(
                    graderConnected = true,
                    graderAccountName = snapshot.account.name,
                    graderSyncing = false,
                    graderLastSyncMillis = now,
                    graderError = null,
                    items = stateCoordinator.mergedItems(),
                    bannerMessage = "Grader 已连接并同步 ${snapshot.items.size} 项作业",
                )
            }
            stateCoordinator.notifyAgendaSafely(isShutdown)
            SafeLog.info(logger, "Grader synced ${snapshot.items.size} assignments")
            snapshot
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "Grader 连接失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun refreshGraderSync(): GraderSnapshot? {
        val cred = graderCredential ?: return null
        stateCoordinator.updateState { it.copy(graderSyncing = true, graderError = null) }
        return try {
            val now = clock()
            val snapshot = graderClient.fetchSnapshot(
                cookieHeader = cred.cookieHeader,
                expectedAccountId = cred.accountId,
                nowMillis = now,
            )
            stateCoordinator.graderItems.set(snapshot.items)
            stateCoordinator.updateState {
                it.copy(
                    graderConnected = true,
                    graderAccountName = snapshot.account.name,
                    graderSyncing = false,
                    graderLastSyncMillis = now,
                    graderError = null,
                    items = stateCoordinator.mergedItems(),
                )
            }
            stateCoordinator.notifyAgendaSafely(isShutdown)
            snapshot
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = e.message) }
            throw e
        }
    }

    fun disconnectGrader() {
        graderCredential = null
        credentialStore.clearGrader()
        stateCoordinator.graderItems.set(emptyList())
        stateCoordinator.updateState {
            it.copy(
                graderConnected = false,
                graderAccountName = null,
                graderSyncing = false,
                graderLastSyncMillis = null,
                graderError = null,
                items = stateCoordinator.mergedItems(),
                bannerMessage = "已退出 Grader 并清除本地凭据",
            )
        }
        stateCoordinator.notifyAgendaSafely(isShutdown)
        SafeLog.info(logger, "Grader disconnected and local credentials cleared")
    }

    fun loginGeniusTaSync(username: String, password: String): GeniusTaSnapshot {
        stateCoordinator.updateState { it.copy(geniusTaSyncing = true, geniusTaError = null, bannerMessage = null) }
        return try {
            val now = clock()
            val connection = geniusTaClient.login(username, password, nowMillis = now)
            syncGeniusTaConnection(connection, now, "GeniusTA 已登录并同步", "GeniusTA synced")
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState { it.copy(geniusTaSyncing = false, geniusTaError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "GeniusTA 登录失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState { it.copy(geniusTaSyncing = false, geniusTaError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun connectGeniusTaCookieSync(cookieHeader: String): GeniusTaSnapshot {
        stateCoordinator.updateState { it.copy(geniusTaSyncing = true, geniusTaError = null, bannerMessage = null) }
        return try {
            val now = clock()
            val connection = geniusTaClient.connectWithCookie(cookieHeader, nowMillis = now)
            syncGeniusTaConnection(connection, now, "GeniusTA Cookie 已连接并同步", "GeniusTA synced via cookie")
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState { it.copy(geniusTaSyncing = false, geniusTaError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "GeniusTA 连接失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState { it.copy(geniusTaSyncing = false, geniusTaError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    private fun syncGeniusTaConnection(
        connection: GeniusTaConnection,
        now: Long,
        bannerPrefix: String,
        logPrefix: String,
    ): GeniusTaSnapshot {
        val snapshot = geniusTaClient.fetchSnapshot(connection, nowMillis = now)
        credentialStore.saveGeniusTa(connection)
        geniusTaConnection = connection
        stateCoordinator.geniusTaItems.set(snapshot.items)
        stateCoordinator.updateState {
            it.copy(
                geniusTaConnected = true,
                geniusTaAccountName = snapshot.account.name,
                geniusTaSyncing = false,
                geniusTaLastSyncMillis = now,
                geniusTaError = null,
                items = stateCoordinator.mergedItems(),
                geniusTaCourses = snapshot.courses,
                bannerMessage = "$bannerPrefix ${snapshot.items.size} 项作业",
            )
        }
        stateCoordinator.notifyAgendaSafely(isShutdown)
        SafeLog.info(logger, "$logPrefix ${snapshot.items.size} assignments")
        return snapshot
    }

    fun refreshGeniusTaSync(): GeniusTaSnapshot? {
        val conn = geniusTaConnection ?: return null
        stateCoordinator.updateState { it.copy(geniusTaSyncing = true, geniusTaError = null) }
        return try {
            val now = clock()
            val snapshot = geniusTaClient.fetchSnapshot(conn, nowMillis = now)
            stateCoordinator.geniusTaItems.set(snapshot.items)
            stateCoordinator.updateState {
                it.copy(
                    geniusTaConnected = true,
                    geniusTaAccountName = snapshot.account.name,
                    geniusTaSyncing = false,
                    geniusTaLastSyncMillis = now,
                    geniusTaError = null,
                    items = stateCoordinator.mergedItems(),
                    geniusTaCourses = snapshot.courses,
                )
            }
            stateCoordinator.notifyAgendaSafely(isShutdown)
            snapshot
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState { it.copy(geniusTaSyncing = false, geniusTaError = e.message) }
            throw e
        }
    }

    fun disconnectGeniusTa() {
        geniusTaConnection = null
        credentialStore.clearGeniusTa()
        stateCoordinator.geniusTaItems.set(emptyList())
        stateCoordinator.updateState {
            it.copy(
                geniusTaConnected = false,
                geniusTaAccountName = null,
                geniusTaSyncing = false,
                geniusTaLastSyncMillis = null,
                geniusTaError = null,
                items = stateCoordinator.mergedItems(),
                geniusTaCourses = emptyList(),
                courseDocNavs = emptyMap(),
                courseDocNavLoading = emptySet(),
                courseDocNavErrors = emptyMap(),
                courseDocDetails = emptyMap(),
                courseDocDetailLoading = emptySet(),
                courseDocDetailErrors = emptyMap(),
                courseDocSearchResults = emptyMap(),
                courseDocSearching = false,
                courseDocSearchError = null,
                bannerMessage = "已退出 GeniusTA 并清除本地凭据",
            )
        }
        stateCoordinator.notifyAgendaSafely(isShutdown)
        SafeLog.info(logger, "GeniusTA disconnected and local credentials cleared")
    }
}
