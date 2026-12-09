package com.stupidtree.hita.desktop.affairs

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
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
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AffairsController(
    private val client: AffairsClient,
    private val sessionStore: AffairsSessionStore,
    private val logger: DesktopLogger,
    private val onAgendaChanged: () -> Unit = {},
    private val webLoginService: DesktopWebLoginService? = null,
    private val baseUrlOverrides: Map<AffairsServiceKind, String> = emptyMap(),
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "desktop-affairs-worker").apply { isDaemon = true }
    },
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(AffairsUiState) -> Unit>()

    @Volatile
    private var sessionBundle: AffairsSessionBundle = AffairsSessionBundle()

    @Volatile
    private var state: AffairsUiState = AffairsUiState()

    val webLoginAvailable: Boolean get() = webLoginService?.available == true
    val webLoginBrowserName: String? get() = webLoginService?.browserName

    init {
        restoreSavedSessions()
    }

    fun currentState(): AffairsUiState = state

    fun addListener(listener: (AffairsUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (AffairsUiState) -> AffairsUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        listeners.forEach { runCatching { it(next) } }
    }

    private fun restoreSavedSessions() {
        val loaded = runCatching { sessionStore.load() }.getOrElse { AffairsSessionBundle() }
        if (loaded.isEmpty()) return
        sessionBundle = loaded
        updateState { prev ->
            prev.copy(
                xuegongAuth = loaded.xuegong?.toAuthState() ?: prev.xuegongAuth,
                ihitszAuth = loaded.ihitsz?.toAuthState() ?: prev.ihitszAuth,
                fuwuHitAuth = loaded.fuwuHit?.toAuthState() ?: prev.fuwuHitAuth,
                infoMessage = "已恢复本地学工/一站式会话，可点击「刷新」同步最新待办与审批进度。",
            )
        }
    }

    fun openAutoLogin(service: AffairsServiceKind) {
        val webLogin = webLoginService
        if (webLogin == null || !webLogin.available) {
            updateState {
                it.copy(errorMessage = "当前环境不可用内置浏览器弹窗登录，请展开「手动粘贴 Cookie」完成认证")
            }
            return
        }
        runAsync("正在拉起${service.label}统一身份认证（支持静默复用 CAS）…", service) {
            when (val result = webLogin.login(buildWebLoginRequest(service))) {
                is DesktopWebLoginResult.Completed -> {
                    if (result.cookies.isEmpty()) {
                        throw AffairsClient.AffairsException.Protocol(
                            service,
                            "登录窗未捕获到${service.label}有效会话 Cookie",
                        )
                    }
                    val base = baseUrlOverrides[service] ?: service.defaultBaseUrl
                    val candidate = AffairsDomainSession(
                        service = service,
                        baseUrl = base,
                        cookies = LinkedHashMap(result.cookies),
                        verifiedAtMillis = clock(),
                    )
                    verifyAndRefreshService(candidate)
                }
                DesktopWebLoginResult.Cancelled -> updateState {
                    it.copy(infoMessage = "已取消${service.label}登录。")
                }
                is DesktopWebLoginResult.Unavailable -> updateState {
                    it.copy(errorMessage = "桌面独立登录窗口不可用：${result.reason}")
                }
                is DesktopWebLoginResult.Failed -> updateState {
                    it.copy(errorMessage = "${service.label}登录未完成：${result.reason}")
                }
            }
        }
    }

    fun submitManualCookie(
        service: AffairsServiceKind,
        rawCookie: String,
        signKey: String? = null,
    ) {
        val parsed = try {
            AffairsClient.parseCookieInput(rawCookie)
        } catch (t: Throwable) {
            updateState { it.copy(errorMessage = t.message ?: "Cookie 格式无效") }
            return
        }
        val cleanSignKey = signKey?.trim()?.takeIf { it.isNotEmpty() }
        val base = baseUrlOverrides[service] ?: service.defaultBaseUrl
        val candidate = AffairsDomainSession(
            service = service,
            baseUrl = base,
            cookies = parsed,
            signKey = cleanSignKey,
            verifiedAtMillis = clock(),
        )
        runAsync("正在验证${service.label}会话并同步数据…", service) {
            verifyAndRefreshService(candidate)
        }
    }

    fun refreshService(service: AffairsServiceKind) {
        val existing = sessionBundle.sessionFor(service)
        if (existing == null) {
            updateState { it.copy(errorMessage = "尚未连接${service.label}，请先完成 CAS 登录或粘贴 Cookie") }
            return
        }
        runAsync("正在同步${service.label}数据…", service) {
            verifyAndRefreshService(existing)
        }
    }

    fun refreshAll() {
        val bundle = sessionBundle
        val activeServices = AffairsServiceKind.entries.filter { bundle.sessionFor(it) != null }
        if (activeServices.isEmpty()) {
            updateState { it.copy(errorMessage = "尚未连接任何子系统，请先登录学工、一站式或校本部办事大厅") }
            return
        }
        runAsync("正在同步已连接的校园服务待办与审批流…", activeServices.first()) {
            val summaries = mutableListOf<String>()
            val failures = mutableListOf<String>()
            for (svc in activeServices) {
                val sess = sessionBundle.sessionFor(svc) ?: continue
                try {
                    verifyAndRefreshServiceInternal(sess)
                    summaries += svc.label
                } catch (e: CancellationException) {
                    throw e
                } catch (expired: AffairsClient.AffairsException.SessionExpired) {
                    markServiceExpired(svc)
                    failures += "${svc.label}会话已过期"
                } catch (t: Throwable) {
                    SafeLog.warn(logger, "desktop-affairs refresh failed for ${svc.id}: ${t.javaClass.simpleName}")
                    failures += "${svc.label}同步失败（${t.message ?: t.javaClass.simpleName}）"
                }
            }
            notifyAgendaSafely()
            updateState { prev ->
                prev.copy(
                    infoMessage = if (summaries.isNotEmpty()) {
                        "已同步：${summaries.joinToString("、")}（累计待办 ${prev.totalPendingCount()} 项）。"
                    } else {
                        prev.infoMessage
                    },
                    errorMessage = failures.takeIf { it.isNotEmpty() }?.joinToString("；"),
                )
            }
        }
    }

    fun searchIhitszCatalog(query: String, pageNo: Int = 1) {
        val existing = sessionBundle.sessionFor(AffairsServiceKind.IHITSZ)
        if (existing == null) {
            updateState { it.copy(errorMessage = "尚未连接一站式服务大厅，请先完成登录") }
            return
        }
        runAsync("正在检索一站式服务目录…", AffairsServiceKind.IHITSZ) {
            val (page, updated) = client.fetchIhitszCatalog(
                session = existing,
                query = query,
                pageNo = pageNo,
            )
            persistSession(updated)
            updateState { prev ->
                val currentSnap = prev.ihitsz ?: IhitszSnapshot()
                prev.copy(
                    ihitszAuth = updated.toAuthState(),
                    ihitsz = currentSnap.copy(
                        catalogPage = page,
                        catalogQuery = query.trim(),
                    ),
                    infoMessage = "检索到 ${page.count} 项服务（当前第 ${page.pageNo}/${page.totalPages} 页）。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectIhitszBox(box: IhitszTaskBox) {
        updateState { it.copy(selectedIhitszBox = box) }
    }

    fun logoutService(service: AffairsServiceKind) {
        synchronized(lock) {
            sessionBundle = sessionBundle.withoutSession(service)
            runCatching { sessionStore.save(sessionBundle) }
        }
        updateState { prev ->
            when (service) {
                AffairsServiceKind.XUEGONG -> prev.copy(
                    xuegongAuth = ServiceAuthUiState(),
                    xuegong = null,
                    infoMessage = "已断开${service.label}并清除本地会话。",
                    errorMessage = null,
                )
                AffairsServiceKind.IHITSZ -> prev.copy(
                    ihitszAuth = ServiceAuthUiState(),
                    ihitsz = null,
                    infoMessage = "已断开${service.label}并清除本地会话。",
                    errorMessage = null,
                )
                AffairsServiceKind.FUWU_HIT -> prev.copy(
                    fuwuHitAuth = ServiceAuthUiState(),
                    fuwuHit = null,
                    infoMessage = "已断开${service.label}并清除本地会话。",
                    errorMessage = null,
                )
            }
        }
        notifyAgendaSafely()
    }

    fun openOriginalWebPage(service: AffairsServiceKind) {
        openExternalUrl(service.homeUrl, service.label)
    }

    fun openExternalUrl(url: String, label: String = "原网页", fallbackService: AffairsServiceKind? = null) {
        val resolved = resolveAbsoluteUrl(url, fallbackService)
        val uri = resolved?.let { runCatching { URI(it) }.getOrNull() }
        val scheme = uri?.scheme?.lowercase()
        if (uri == null || (scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            updateState { it.copy(errorMessage = "拒绝打开非法链接地址") }
            return
        }
        browserOpener(resolved)
            .onSuccess {
                updateState { it.copy(infoMessage = "已在系统浏览器中打开「$label」。", errorMessage = null) }
            }
            .onFailure { err ->
                updateState { it.copy(errorMessage = "无法打开浏览器：${err.message}") }
            }
    }

    /**
     * 为宿主「今日日程」提供合并后的待办与在办申请列表（`sourceLabel = "学工/一站式"`）。
     */
    fun agendaItems(nowMillis: Long = clock()): List<DesktopAgendaItem> {
        if (closed.get()) return emptyList()
        val snap = state
        val defaultDue = computeDefaultTodayDueMillis(nowMillis)
        val result = mutableListOf<DesktopAgendaItem>()

        // 1. 学工系统待办 + 进行中的审批流
        snap.xuegong?.let { xg ->
            for (todo in xg.todos) {
                if (isDoneStatus(todo.status)) continue
                result += DesktopAgendaItem(
                    id = "affairs:xuegong:todo:${todo.id}",
                    title = todo.title,
                    subtitle = listOfNotNull(
                        "学工待办",
                        todo.status.takeIf { it.isNotBlank() },
                        todo.time.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    dueMillis = defaultDue,
                    sourceLabel = AGENDA_SOURCE_LABEL,
                    status = DesktopAgendaStatus.PENDING,
                    actionUrl = resolveAbsoluteUrl(todo.url, AffairsServiceKind.XUEGONG)
                        ?: AffairsServiceKind.XUEGONG.homeUrl,
                )
            }
            for (app in xg.applications) {
                val cur = app.currentStepNum
                val total = app.totalSteps
                if (cur != null && total != null && cur >= total) continue
                result += DesktopAgendaItem(
                    id = "affairs:xuegong:app:${app.id}",
                    title = app.title,
                    subtitle = listOfNotNull(
                        "学工审批",
                        app.currentStepLabel.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    dueMillis = defaultDue,
                    sourceLabel = AGENDA_SOURCE_LABEL,
                    status = DesktopAgendaStatus.IN_PROGRESS,
                    actionUrl = resolveAbsoluteUrl(app.url, AffairsServiceKind.XUEGONG)
                        ?: AffairsServiceKind.XUEGONG.homeUrl,
                )
            }
        }

        // 2. 深圳一站式服务大厅待办
        snap.ihitsz?.let { ih ->
            for (task in ih.needTasks.items) {
                if (isDoneStatus(task.status)) continue
                result += DesktopAgendaItem(
                    id = "affairs:ihitsz:need:${task.id}",
                    title = task.title,
                    subtitle = listOfNotNull(
                        "一站式待办",
                        task.appName.takeIf { it.isNotBlank() },
                        task.status.takeIf { it.isNotBlank() },
                        task.createDate.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    dueMillis = defaultDue,
                    sourceLabel = AGENDA_SOURCE_LABEL,
                    status = DesktopAgendaStatus.PENDING,
                    actionUrl = resolveAbsoluteUrl(task.url, AffairsServiceKind.IHITSZ)
                        ?: AffairsServiceKind.IHITSZ.homeUrl,
                )
            }
        }

        // 3. 校本部联动网上办事大厅待办与进行中申请
        snap.fuwuHit?.let { fw ->
            for (task in fw.tasks) {
                if (isDoneStatus(task.status)) continue
                result += DesktopAgendaItem(
                    id = "affairs:fuwu:task:${task.id}",
                    title = task.title,
                    subtitle = listOfNotNull(
                        "校本部待办",
                        task.appName.takeIf { it.isNotBlank() },
                        task.status.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    dueMillis = defaultDue,
                    sourceLabel = AGENDA_SOURCE_LABEL,
                    status = DesktopAgendaStatus.PENDING,
                    actionUrl = resolveAbsoluteUrl(task.url, AffairsServiceKind.FUWU_HIT)
                        ?: AffairsServiceKind.FUWU_HIT.homeUrl,
                )
            }
            for (sess in fw.sessions) {
                val active = sess.status.equals("running", ignoreCase = true) ||
                    sess.status.equals("pending", ignoreCase = true) ||
                    sess.status == "审批中" ||
                    sess.status == "进行中"
                if (!active) continue
                result += DesktopAgendaItem(
                    id = "affairs:fuwu:session:${sess.id}",
                    title = sess.appName,
                    subtitle = listOfNotNull(
                        "校本部在办",
                        sess.status.takeIf { it.isNotBlank() },
                        sess.createTime.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    dueMillis = defaultDue,
                    sourceLabel = AGENDA_SOURCE_LABEL,
                    status = DesktopAgendaStatus.IN_PROGRESS,
                    actionUrl = resolveAbsoluteUrl(sess.url, AffairsServiceKind.FUWU_HIT)
                        ?: AffairsServiceKind.FUWU_HIT.homeUrl,
                )
            }
        }

        return result
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            listeners.clear()
            runCatching { executor.shutdownNow() }
        }
    }

    private fun verifyAndRefreshService(candidate: AffairsDomainSession) {
        val msg = verifyAndRefreshServiceInternal(candidate)
        notifyAgendaSafely()
        updateState { it.copy(infoMessage = msg, errorMessage = null) }
    }

    private fun verifyAndRefreshServiceInternal(candidate: AffairsDomainSession): String {
        return when (candidate.service) {
            AffairsServiceKind.XUEGONG -> {
                val (snap, updated) = client.fetchXuegongSnapshot(candidate)
                persistSession(updated)
                updateState { prev ->
                    prev.copy(
                        xuegongAuth = updated.toAuthState(),
                        xuegong = snap,
                    )
                }
                "学工系统已同步：待办 ${snap.todos.size} 项，审批流 ${snap.applications.size} 项，未读消息 ${snap.unreadCount} 条。"
            }
            AffairsServiceKind.IHITSZ -> {
                val query = state.ihitsz?.catalogQuery.orEmpty()
                val (snap, updated) = client.fetchIhitszSnapshot(candidate, catalogQuery = query)
                persistSession(updated)
                updateState { prev ->
                    prev.copy(
                        ihitszAuth = updated.toAuthState(),
                        ihitsz = snap,
                    )
                }
                "一站式服务已同步：待办 ${snap.needTasks.count} 项，目录共 ${snap.catalogPage.count} 项服务。"
            }
            AffairsServiceKind.FUWU_HIT -> {
                val (snap, updated) = client.fetchFuwuSnapshot(candidate)
                persistSession(updated)
                updateState { prev ->
                    prev.copy(
                        fuwuHitAuth = updated.toAuthState(),
                        fuwuHit = snap,
                    )
                }
                "校本部联动已同步：待办任务 ${snap.taskTotal} 项，在办申请 ${snap.runningCount} 项。"
            }
        }
    }

    private fun persistSession(updated: AffairsDomainSession) {
        synchronized(lock) {
            sessionBundle = sessionBundle.withSession(updated)
            sessionStore.save(sessionBundle)
        }
    }

    private fun markServiceExpired(service: AffairsServiceKind) {
        updateState { prev ->
            when (service) {
                AffairsServiceKind.XUEGONG -> prev.copy(
                    xuegongAuth = prev.xuegongAuth.copy(sessionExpired = true),
                )
                AffairsServiceKind.IHITSZ -> prev.copy(
                    ihitszAuth = prev.ihitszAuth.copy(sessionExpired = true),
                )
                AffairsServiceKind.FUWU_HIT -> prev.copy(
                    fuwuHitAuth = prev.fuwuHitAuth.copy(sessionExpired = true),
                )
            }
        }
    }

    private fun notifyAgendaSafely() {
        if (!closed.get()) {
            runCatching { onAgendaChanged() }
        }
    }

    private fun runAsync(busyText: String, activeService: AffairsServiceKind, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        executor.execute {
            if (closed.get()) return@execute
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (expired: AffairsClient.AffairsException.SessionExpired) {
                markServiceExpired(expired.service)
                updateState {
                    it.copy(
                        errorMessage = expired.message ?: "${expired.service.label}会话已过期，请重新登录",
                        infoMessage = null,
                    )
                }
            } catch (t: Throwable) {
                SafeLog.warn(logger, "desktop-affairs operation failed (${activeService.id}): ${t.javaClass.simpleName}")
                updateState {
                    it.copy(
                        errorMessage = t.message ?: "请求失败（${t.javaClass.simpleName}）",
                        infoMessage = null,
                    )
                }
            } finally {
                updateState { it.copy(busy = false, busyMessage = null) }
            }
        }
    }

    private fun AffairsDomainSession.toAuthState(): ServiceAuthUiState = ServiceAuthUiState(
        loggedIn = true,
        sessionExpired = false,
        verifiedAtText = formatTimestamp(verifiedAtMillis),
        userDisplayName = userDisplayName,
    )

    private fun formatTimestamp(millis: Long): String? {
        if (millis <= 0L) return null
        return Instant.ofEpochMilli(millis).atZone(zone).format(TIME_FORMATTER)
    }

    private fun computeDefaultTodayDueMillis(nowMillis: Long): Long {
        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val todayEnd = ZonedDateTime.of(
            nowZoned.toLocalDate(),
            java.time.LocalTime.of(23, 59, 0),
            zone,
        ).toInstant().toEpochMilli()
        return if (todayEnd >= nowMillis) todayEnd else todayEnd + 24L * 3600L * 1000L
    }

    private fun resolveAbsoluteUrl(raw: String?, fallbackService: AffairsServiceKind?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            return clean
        }
        val base = fallbackService?.let { baseUrlOverrides[it] ?: it.defaultBaseUrl } ?: return null
        return if (clean.startsWith("/")) "$base$clean" else "$base/$clean"
    }

    private fun isDoneStatus(status: String): Boolean {
        val s = status.trim().lowercase()
        return s in DONE_STATUS_TOKENS || "已完成" in s || "已办结" in s || "已通过" in s
    }

    companion object {
        const val AGENDA_SOURCE_LABEL = "学工/一站式"
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private val DONE_STATUS_TOKENS = setOf("done", "completed", "finished", "closed", "approved")

        private val COMMON_CAS_COOKIE_GROUPS: List<Set<String>> = listOf(
            setOf("JSESSIONID"),
            setOf("SESSION"),
            setOf("PHPSESSID"),
            setOf("eai-sess"),
            setOf("UUkey"),
            setOf("jeesite.session.id"),
            setOf("sid"),
            setOf("token"),
        )

        fun buildWebLoginRequest(service: AffairsServiceKind): DesktopWebLoginRequest = when (service) {
            AffairsServiceKind.XUEGONG -> DesktopWebLoginRequest(
                title = "学工系统 · CAS 一键登录",
                entryUrl = service.casEntryUrl,
                targetHosts = setOf(service.host),
                targetPathPrefixes = emptySet(),
                blockedPathSubstrings = setOf("authserver", "/cas", "login", "/logout"),
                cookieDomains = setOf(service.host),
                requiredCookieNames = emptySet(),
                allowedCookieNames = emptySet(),
                requiredCookieAnyOf = COMMON_CAS_COOKIE_GROUPS,
                preferSilentCasReuse = true,
            )
            AffairsServiceKind.IHITSZ -> DesktopWebLoginRequest(
                title = "深圳一站式服务大厅 · CAS 一键登录",
                entryUrl = service.casEntryUrl,
                targetHosts = setOf(service.host),
                targetPathPrefixes = setOf("/service/a"),
                blockedPathSubstrings = setOf("authserver", "login", "/logout"),
                cookieDomains = setOf(service.host),
                requiredCookieNames = emptySet(),
                allowedCookieNames = emptySet(),
                requiredCookieAnyOf = COMMON_CAS_COOKIE_GROUPS,
                preferSilentCasReuse = true,
            )
            AffairsServiceKind.FUWU_HIT -> DesktopWebLoginRequest(
                title = "校本部联动办事大厅 · CAS 一键登录",
                entryUrl = service.casEntryUrl,
                targetHosts = setOf(service.host),
                targetPathPrefixes = setOf("/fe"),
                blockedPathSubstrings = setOf("authserver", "login", "/logout"),
                cookieDomains = setOf(service.host),
                requiredCookieNames = emptySet(),
                allowedCookieNames = emptySet(),
                requiredCookieAnyOf = COMMON_CAS_COOKIE_GROUPS,
                preferSilentCasReuse = true,
            )
        }

        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开浏览器" }
            desktop.browse(URI(url))
        }
    }
}
