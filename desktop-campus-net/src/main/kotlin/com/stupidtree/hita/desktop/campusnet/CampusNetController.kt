package com.stupidtree.hita.desktop.campusnet

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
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

class CampusNetController(
    private val client: CampusNetClient,
    private val sessionStore: CampusNetSessionStore,
    private val logger: DesktopLogger,
    private val webLoginService: DesktopWebLoginService? = null,
    private val selfServiceBaseUrl: String = CampusNetClient.SELF_SERVICE_BASE_URL,
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "desktop-campusnet-worker").apply { isDaemon = true }
    },
    autoRefreshOnInit: Boolean = false,
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(CampusNetUiState) -> Unit>()

    @Volatile
    private var currentSession: Srun8800Session? = null

    @Volatile
    private var state: CampusNetUiState = CampusNetUiState()

    val webLoginAvailable: Boolean get() = webLoginService?.available == true
    val webLoginBrowserName: String? get() = webLoginService?.browserName

    init {
        restoreSavedSession()
        if (autoRefreshOnInit) {
            refreshOnlineStatus()
        }
    }

    fun currentState(): CampusNetUiState = state

    fun addListener(listener: (CampusNetUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (CampusNetUiState) -> CampusNetUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        listeners.forEach { runCatching { it(next) } }
    }

    private fun restoreSavedSession() {
        val saved = runCatching { sessionStore.load() }.getOrNull() ?: return
        currentSession = saved
        updateState {
            it.copy(
                loggedIn8800 = true,
                sessionExpired8800 = false,
                verifiedAtText = formatTimestamp(saved.verifiedAtMillis),
                infoMessage = "已恢复本地 8800 自助服务会话，可点击「刷新设备与套餐」读取最新在线设备。",
            )
        }
    }

    fun refreshOnlineStatus() {
        runAsync("正在查询深澜校园网认证状态…") {
            val status = client.fetchOnlineStatus()
            updateState {
                it.copy(
                    srunStatus = status,
                    srunError = null,
                    infoMessage = "深澜状态：${status.statusText}",
                )
            }
        }
    }

    fun openAutoLogin() {
        val service = webLoginService
        if (service == null || !service.available) {
            updateState { it.copy(errorMessage = "当前环境不可用浏览器弹窗登录，请先在手动面板填入 PHPSESSID_8800") }
            return
        }
        runAsync("正在打开独立 8800 自助服务登录窗（请使用统一身份认证完成登录）…") {
            when (val result = service.login(buildWebLoginRequest())) {
                is DesktopWebLoginResult.Completed -> {
                    val allowed = result.cookies.filterKeys { it in ALLOWED_WEB_COOKIES }
                    val clean = CampusNetClient.parseCookieInput(
                        allowed.entries.joinToString("; ") { "${it.key}=${it.value}" },
                    )
                    verifyAndSaveSession(Srun8800Session(baseUrl = selfServiceBaseUrl, cookies = clean))
                }
                DesktopWebLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消 8800 登录。") }
                is DesktopWebLoginResult.Unavailable -> updateState {
                    it.copy(errorMessage = "桌面独立登录窗口不可用：${result.reason}")
                }
                is DesktopWebLoginResult.Failed -> updateState {
                    it.copy(errorMessage = "8800 登录未完成：${result.reason}")
                }
            }
        }
    }

    fun submitCookie(rawCookie: String) {
        val parsed = try {
            CampusNetClient.parseCookieInput(rawCookie)
        } catch (t: Throwable) {
            updateState { it.copy(errorMessage = t.message ?: "Cookie 格式不合法") }
            return
        }
        runAsync("正在验证 8800 自助服务会话…") {
            verifyAndSaveSession(Srun8800Session(baseUrl = selfServiceBaseUrl, cookies = parsed))
        }
    }

    fun refresh8800Dashboard() {
        val session = currentSession
        if (session == null) {
            updateState { it.copy(errorMessage = "尚未登录 8800 自助服务台") }
            return
        }
        runAsync("正在刷新 8800 在线设备与套餐余额…") {
            verifyAndSaveSession(session)
        }
    }

    fun kickDevice(device: SrunOnlineDevice) {
        val session = currentSession
        val csrf = state.snapshot8800?.csrfToken.orEmpty()
        val id = device.onlineId
        if (session == null || csrf.isBlank() || id.isNullOrBlank()) {
            updateState { it.copy(errorMessage = "缺少会话或下线凭据，请先刷新 8800 页面") }
            return
        }
        runAsync("正在下线设备 ${device.ip}（${device.mac}）…") {
            val rotated = client.kick8800Device(session, csrf, id, device.mac)
            val (refreshed, savedSession) = client.fetch8800Home(rotated)
            sessionStore.save(savedSession)
            currentSession = savedSession
            updateState {
                it.copy(
                    loggedIn8800 = true,
                    sessionExpired8800 = false,
                    snapshot8800 = refreshed,
                    verifiedAtText = formatTimestamp(savedSession.verifiedAtMillis),
                    infoMessage = "已请求下线 ${device.ip}，当前剩余 ${refreshed.devices.size} 台在线设备。",
                    errorMessage = null,
                )
            }
        }
    }

    fun logout8800() {
        currentSession = null
        runCatching { sessionStore.clear() }
        updateState {
            it.copy(
                loggedIn8800 = false,
                sessionExpired8800 = false,
                snapshot8800 = null,
                verifiedAtText = null,
                infoMessage = "已清除本地 8800 自助服务会话。",
                errorMessage = null,
            )
        }
    }

    fun openPortal() = openUrl(CampusNetClient.SRUN_BASE_URL, "深澜校园网认证页")
    fun open8800Portal() = openUrl(CampusNetClient.SELF_SERVICE_SSO_URL, "8800 自助服务台")

    private fun openUrl(url: String, label: String) {
        browserOpener(url)
            .onSuccess { updateState { it.copy(infoMessage = "已在浏览器中打开$label。") } }
            .onFailure { err -> updateState { it.copy(errorMessage = "无法打开浏览器：${err.message}") } }
    }

    private fun verifyAndSaveSession(candidate: Srun8800Session) {
        val (snapshot, updatedSession) = client.fetch8800Home(candidate)
        sessionStore.save(updatedSession)
        currentSession = updatedSession
        updateState {
            it.copy(
                loggedIn8800 = true,
                sessionExpired8800 = false,
                snapshot8800 = snapshot,
                verifiedAtText = formatTimestamp(updatedSession.verifiedAtMillis),
                infoMessage = "8800 已连接：当前在线 ${snapshot.devices.size} 台设备，共 ${snapshot.products.size} 个计费套餐。",
                errorMessage = null,
            )
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            listeners.clear()
            runCatching { executor.shutdownNow() }
        }
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        executor.execute {
            if (closed.get()) return@execute
            try {
                block()
            } catch (e: CampusNetClient.CampusNetException.SessionExpired) {
                updateState {
                    it.copy(
                        sessionExpired8800 = true,
                        errorMessage = e.message ?: "8800 会话已过期，请重新登录",
                        infoMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                SafeLog.warn(logger, "desktop-campus-net operation failed: ${t.javaClass.simpleName}")
                updateState {
                    it.copy(
                        srunError = t.message,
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
        private val ALLOWED_WEB_COOKIES = setOf("PHPSESSID_8800", "_csrf-8800", "lang")

        fun buildWebLoginRequest(): DesktopWebLoginRequest = DesktopWebLoginRequest(
            title = "校园网 8800 自助服务台 · 一键登录",
            entryUrl = CampusNetClient.SELF_SERVICE_SSO_URL,
            targetHosts = setOf("net.hitsz.edu.cn"),
            targetPathPrefixes = setOf("/home"),
            blockedPathSubstrings = setOf("login", "authserver", "/site/sso", "/logout"),
            cookieDomains = setOf("net.hitsz.edu.cn"),
            requiredCookieNames = setOf("PHPSESSID_8800"),
            allowedCookieNames = ALLOWED_WEB_COOKIES,
            requiredCookiePath = null,
            requireSecureCookies = false,
        )

        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开浏览器" }
            desktop.browse(URI(url))
        }
    }
}
