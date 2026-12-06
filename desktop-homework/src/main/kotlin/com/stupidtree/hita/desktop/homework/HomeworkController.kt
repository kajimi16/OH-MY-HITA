package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaClient
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaConnection
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaCourse
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaSnapshot
import com.stupidtree.hita.desktop.homework.grader.GraderCasLoginClient
import com.stupidtree.hita.desktop.homework.grader.GraderClient
import com.stupidtree.hita.desktop.homework.grader.GraderSessionPolicy
import com.stupidtree.hita.desktop.homework.grader.GraderSnapshot
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import com.stupidtree.hita.desktop.homework.store.HomeworkCredentialStore
import com.stupidtree.hita.desktop.homework.store.StoredGraderCredential
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

sealed class AttachmentDownloadState {
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long?) : AttachmentDownloadState()
    data class Saved(val savedPath: String) : AttachmentDownloadState()
    data class Failed(val message: String) : AttachmentDownloadState()
}

data class SubmitErrorInfo(
    val assignmentKey: String,
    val code: HomeworkErrorCode,
    val message: String,
    val requiresReauth: Boolean,
)

data class HomeworkUiState(
    val graderConnected: Boolean = false,
    val graderAccountName: String? = null,
    val graderSyncing: Boolean = false,
    val graderLastSyncMillis: Long? = null,
    val graderError: String? = null,
    val geniusTaConnected: Boolean = false,
    val geniusTaAccountName: String? = null,
    val geniusTaSyncing: Boolean = false,
    val geniusTaLastSyncMillis: Long? = null,
    val geniusTaError: String? = null,
    val items: List<HomeworkItem> = emptyList(),
    val geniusTaCourses: List<GeniusTaCourse> = emptyList(),
    val courseDocNavs: Map<String, CourseDocNavigation> = emptyMap(),
    val courseDocNavLoading: Set<String> = emptySet(),
    val courseDocNavErrors: Map<String, String> = emptyMap(),
    val courseDocDetails: Map<String, CourseDocDetail> = emptyMap(),
    val courseDocDetailLoading: Set<String> = emptySet(),
    val courseDocDetailErrors: Map<String, String> = emptyMap(),
    val courseDocSearchResults: Map<String, List<CourseDocSearchHit>> = emptyMap(),
    val courseDocSearching: Boolean = false,
    val courseDocSearchError: String? = null,
    val downloadStates: Map<String, AttachmentDownloadState> = emptyMap(),
    val submittingAssignmentKey: String? = null,
    val lastReceipt: SubmissionReceipt? = null,
    val submitError: SubmitErrorInfo? = null,
    val bannerMessage: String? = null,
) {
    fun unfinishedCount(): Int = items.count { it.published && !it.submitted }

    fun pendingUpcomingCount(nowMillis: Long = System.currentTimeMillis()): Int =
        items.count { it.published && it.isPendingUpcoming(nowMillis) }

    fun overdueUnsubmittedCount(nowMillis: Long = System.currentTimeMillis()): Int =
        items.count { it.published && it.isOverdueUnsubmitted(nowMillis) }

    fun lateSubmittedCount(): Int = items.count { it.published && it.isLateSubmitted() }

    fun onTimeSubmittedCount(): Int = items.count { it.published && it.submitted && !it.isLateSubmitted() }

    fun agendaCandidateCount(): Int = items.count { it.published && !it.submitted && it.dueAtMillis != null }
}

/**
 * 作业与实验桌面插件的核心业务控制器（纯 JVM，零 Compose 依赖，便于独立单测与宿主加载隔离）。
 *
 * 负责：
 * - Grader 与 GeniusTA 的连接、会话持久化、登出清除与并发安全刷新；
 * - 附件安全下载状态跟踪；
 * - 实验报告上传提交、回执记录、自动刷新与「今日日程」DDL 通知。
 */
class HomeworkController(
    private val credentialStore: HomeworkCredentialStore,
    private val graderClient: GraderClient = GraderClient(),
    private val geniusTaClient: GeniusTaClient = GeniusTaClient(),
    private val logger: DesktopLogger? = null,
    private val onAgendaChanged: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val webLogin: DesktopWebLoginService? = null,
    private val graderCasLoginClient: GraderCasLoginClient = GraderCasLoginClient(),
) {
    private val stateLock = Any()
    private val shutdownFlag = AtomicBoolean(false)
    private val stateRef = AtomicReference(HomeworkUiState())
    private val listeners = CopyOnWriteArrayList<(HomeworkUiState) -> Unit>()

    @Volatile
    private var graderCredential: StoredGraderCredential? = null

    @Volatile
    private var geniusTaConnection: GeniusTaConnection? = null

    private val graderItems = AtomicReference<List<HomeworkItem>>(emptyList())
    private val geniusTaItems = AtomicReference<List<HomeworkItem>>(emptyList())

    private val executor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "ohmyhita-desktop-homework").apply { isDaemon = true }
    }

    init {
        val loaded = credentialStore.load()
        graderCredential = loaded.grader
        geniusTaConnection = loaded.geniusTa?.takeUnless { it.session.expired(clock()) }
        updateState {
            it.copy(
                graderConnected = graderCredential != null,
                graderAccountName = graderCredential?.accountName,
                geniusTaConnected = geniusTaConnection != null,
                geniusTaAccountName = geniusTaConnection?.accountName,
            )
        }
    }

    fun currentState(): HomeworkUiState = stateRef.get()

    fun addStateListener(listener: (HomeworkUiState) -> Unit): AutoCloseable {
        listeners += listener
        listener(stateRef.get())
        return AutoCloseable { listeners.remove(listener) }
    }

    /**
     * 为宿主「今日日程」生成全部未完成且含截止时间的作业 / 实验 DDL 条目。
     */
    fun agendaItems(nowMillis: Long = clock()): List<DesktopAgendaItem> {
        if (shutdownFlag.get()) return emptyList()
        val allItems = stateRef.get().items
        return allItems
            .asSequence()
            .filter { it.published && !it.submitted && it.dueAtMillis != null }
            .map { item ->
                val dueMillis = item.dueAtMillis!!
                val status = when {
                    item.submissionStatus == HomeworkSubmissionStatus.CLOSED_UNSUBMITTED -> DesktopAgendaStatus.OVERDUE
                    dueMillis < nowMillis -> DesktopAgendaStatus.OVERDUE
                    else -> DesktopAgendaStatus.PENDING
                }
                val subtitle = buildString {
                    append(item.courseTitle)
                    append(" · ")
                    append(item.submissionStatus.label)
                }
                DesktopAgendaItem(
                    id = "homework.${item.platform.wireName}.${item.id}",
                    title = item.title,
                    subtitle = subtitle,
                    dueMillis = dueMillis,
                    sourceLabel = item.platform.displayName,
                    status = status,
                    actionUrl = item.webUrl,
                )
            }
            .sortedWith(compareBy<DesktopAgendaItem> { it.dueMillis }.thenBy { it.id })
            .toList()
    }

    // ---- Grader ----

    val webLoginAvailable: Boolean get() = webLogin?.available == true
    val webLoginBrowserName: String? get() = webLogin?.browserName

    fun openGraderAutoLoginAsync(onComplete: (Result<Unit>) -> Unit = {}) {
        val service = webLogin
        if (service == null || !service.available) {
            val msg = "未检测到可用浏览器登录组件，请打开网页登录后手动粘贴 sessionid Cookie"
            updateState { it.copy(graderError = msg) }
            onComplete(Result.failure(HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, msg)))
            return
        }
        if (shutdownFlag.get() || stateRef.get().graderSyncing) return
        submitAsync {
            updateState { it.copy(graderSyncing = true, graderError = null, bannerMessage = "正在等待 Grader 登录窗完成认证…") }
            val result = runCatching {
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
                        updateState { it.copy(graderSyncing = false, bannerMessage = "已取消 Grader 独立登录。") }
                    }
                    is DesktopWebLoginResult.Unavailable -> {
                        updateState { it.copy(graderSyncing = false, graderError = login.reason, bannerMessage = null) }
                        throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, login.reason)
                    }
                    is DesktopWebLoginResult.Failed -> {
                        updateState { it.copy(graderSyncing = false, graderError = login.reason, bannerMessage = null) }
                        throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, login.reason)
                    }
                }
                Unit
            }.onFailure { err ->
                updateState { it.copy(graderSyncing = false, graderError = it.graderError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun loginGraderWithCasAsync(
        username: String,
        password: String,
        onComplete: (Result<Unit>) -> Unit = {},
    ) {
        if (shutdownFlag.get() || stateRef.get().graderSyncing) return
        submitAsync {
            val result = runCatching {
                loginGraderWithCasSync(username, password)
                Unit
            }.onFailure { err ->
                updateState { it.copy(graderSyncing = false, graderError = it.graderError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun loginGraderWithCasSync(username: String, password: String): GraderSnapshot {
        updateState {
            it.copy(
                graderSyncing = true,
                graderError = null,
                bannerMessage = "正在通过统一身份认证登录 Grader…",
            )
        }
        return try {
            val sanitizedCookie = graderCasLoginClient.loginWithCas(username, password)
            connectGraderSync(sanitizedCookie)
        } catch (e: HomeworkException) {
            updateState { it.copy(graderSyncing = false, graderError = e.message, bannerMessage = null) }
            throw e
        } catch (e: Throwable) {
            val msg = "Grader 统一身份认证失败：${e.message ?: e.javaClass.simpleName}"
            updateState { it.copy(graderSyncing = false, graderError = msg, bannerMessage = null) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun connectGraderAsync(cookieHeader: String, onComplete: (Result<Unit>) -> Unit = {}) {
        submitAsync {
            val result = runCatching {
                connectGraderSync(cookieHeader)
                Unit
            }.onFailure { err ->
                updateState { it.copy(graderSyncing = false, graderError = it.graderError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun connectGraderSync(cookieHeader: String): GraderSnapshot {
        updateState { it.copy(graderSyncing = true, graderError = null, bannerMessage = null) }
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
            graderItems.set(snapshot.items)
            updateState {
                it.copy(
                    graderConnected = true,
                    graderAccountName = snapshot.account.name,
                    graderSyncing = false,
                    graderLastSyncMillis = now,
                    graderError = null,
                    items = mergedItems(),
                    bannerMessage = "Grader 已连接并同步 ${snapshot.items.size} 项作业",
                )
            }
            notifyAgendaSafely()
            logger?.info("Grader synced ${snapshot.items.size} assignments")
            snapshot
        } catch (e: HomeworkException) {
            updateState { it.copy(graderSyncing = false, graderError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "Grader 连接失败：${e.message ?: e.javaClass.simpleName}"
            updateState { it.copy(graderSyncing = false, graderError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun refreshGraderAsync() {
        submitAsync {
            runCatching { refreshGraderSync() }
        }
    }

    fun refreshGraderSync(): GraderSnapshot? {
        val cred = graderCredential ?: return null
        updateState { it.copy(graderSyncing = true, graderError = null) }
        return try {
            val now = clock()
            val snapshot = graderClient.fetchSnapshot(
                cookieHeader = cred.cookieHeader,
                expectedAccountId = cred.accountId,
                nowMillis = now,
            )
            graderItems.set(snapshot.items)
            updateState {
                it.copy(
                    graderConnected = true,
                    graderAccountName = snapshot.account.name,
                    graderSyncing = false,
                    graderLastSyncMillis = now,
                    graderError = null,
                    items = mergedItems(),
                )
            }
            notifyAgendaSafely()
            snapshot
        } catch (e: HomeworkException) {
            updateState { it.copy(graderSyncing = false, graderError = e.message) }
            throw e
        }
    }

    fun disconnectGrader() {
        graderCredential = null
        credentialStore.clearGrader()
        graderItems.set(emptyList())
        updateState {
            it.copy(
                graderConnected = false,
                graderAccountName = null,
                graderSyncing = false,
                graderLastSyncMillis = null,
                graderError = null,
                items = mergedItems(),
                bannerMessage = "已退出 Grader 并清除本地凭据",
            )
        }
        notifyAgendaSafely()
        logger?.info("Grader disconnected and local credentials cleared")
    }

    // ---- GeniusTA ----

    fun loginGeniusTaAsync(username: String, password: String, onComplete: (Result<Unit>) -> Unit = {}) {
        submitAsync {
            val result = runCatching {
                loginGeniusTaSync(username, password)
                Unit
            }.onFailure { err ->
                updateState { it.copy(geniusTaSyncing = false, geniusTaError = it.geniusTaError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun loginGeniusTaSync(username: String, password: String): GeniusTaSnapshot {
        updateState { it.copy(geniusTaSyncing = true, geniusTaError = null, bannerMessage = null) }
        return try {
            val now = clock()
            val connection = geniusTaClient.login(username, password, nowMillis = now)
            val snapshot = geniusTaClient.fetchSnapshot(connection, nowMillis = now)
            credentialStore.saveGeniusTa(connection)
            geniusTaConnection = connection
            geniusTaItems.set(snapshot.items)
            updateState {
                it.copy(
                    geniusTaConnected = true,
                    geniusTaAccountName = snapshot.account.name,
                    geniusTaSyncing = false,
                    geniusTaLastSyncMillis = now,
                    geniusTaError = null,
                    items = mergedItems(),
                    geniusTaCourses = snapshot.courses,
                    bannerMessage = "GeniusTA 已登录并同步 ${snapshot.items.size} 项作业",
                )
            }
            notifyAgendaSafely()
            logger?.info("GeniusTA synced ${snapshot.items.size} assignments")
            snapshot
        } catch (e: HomeworkException) {
            updateState { it.copy(geniusTaSyncing = false, geniusTaError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "GeniusTA 登录失败：${e.message ?: e.javaClass.simpleName}"
            updateState { it.copy(geniusTaSyncing = false, geniusTaError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun connectGeniusTaCookieAsync(cookieHeader: String, onComplete: (Result<Unit>) -> Unit = {}) {
        submitAsync {
            val result = runCatching {
                connectGeniusTaCookieSync(cookieHeader)
                Unit
            }.onFailure { err ->
                updateState { it.copy(geniusTaSyncing = false, geniusTaError = it.geniusTaError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun connectGeniusTaCookieSync(cookieHeader: String): GeniusTaSnapshot {
        updateState { it.copy(geniusTaSyncing = true, geniusTaError = null, bannerMessage = null) }
        return try {
            val now = clock()
            val connection = geniusTaClient.connectWithCookie(cookieHeader, nowMillis = now)
            val snapshot = geniusTaClient.fetchSnapshot(connection, nowMillis = now)
            credentialStore.saveGeniusTa(connection)
            geniusTaConnection = connection
            geniusTaItems.set(snapshot.items)
            updateState {
                it.copy(
                    geniusTaConnected = true,
                    geniusTaAccountName = snapshot.account.name,
                    geniusTaSyncing = false,
                    geniusTaLastSyncMillis = now,
                    geniusTaError = null,
                    items = mergedItems(),
                    geniusTaCourses = snapshot.courses,
                    bannerMessage = "GeniusTA Cookie 已连接并同步 ${snapshot.items.size} 项作业",
                )
            }
            notifyAgendaSafely()
            logger?.info("GeniusTA synced ${snapshot.items.size} assignments via cookie")
            snapshot
        } catch (e: HomeworkException) {
            updateState { it.copy(geniusTaSyncing = false, geniusTaError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "GeniusTA 连接失败：${e.message ?: e.javaClass.simpleName}"
            updateState { it.copy(geniusTaSyncing = false, geniusTaError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun refreshGeniusTaAsync() {
        submitAsync {
            runCatching { refreshGeniusTaSync() }
        }
    }

    fun refreshGeniusTaSync(): GeniusTaSnapshot? {
        val conn = geniusTaConnection ?: return null
        updateState { it.copy(geniusTaSyncing = true, geniusTaError = null) }
        return try {
            val now = clock()
            val snapshot = geniusTaClient.fetchSnapshot(conn, nowMillis = now)
            geniusTaItems.set(snapshot.items)
            updateState {
                it.copy(
                    geniusTaConnected = true,
                    geniusTaAccountName = snapshot.account.name,
                    geniusTaSyncing = false,
                    geniusTaLastSyncMillis = now,
                    geniusTaError = null,
                    items = mergedItems(),
                    geniusTaCourses = snapshot.courses,
                )
            }
            notifyAgendaSafely()
            snapshot
        } catch (e: HomeworkException) {
            updateState { it.copy(geniusTaSyncing = false, geniusTaError = e.message) }
            throw e
        }
    }

    fun disconnectGeniusTa() {
        geniusTaConnection = null
        credentialStore.clearGeniusTa()
        geniusTaItems.set(emptyList())
        updateState {
            it.copy(
                geniusTaConnected = false,
                geniusTaAccountName = null,
                geniusTaSyncing = false,
                geniusTaLastSyncMillis = null,
                geniusTaError = null,
                items = mergedItems(),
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
        notifyAgendaSafely()
        logger?.info("GeniusTA disconnected and local credentials cleared")
    }

    fun refreshAllAsync() {
        if (graderCredential != null) refreshGraderAsync()
        if (geniusTaConnection != null) refreshGeniusTaAsync()
    }

    // ---- GeniusTA Course Docs ----

    fun loadCourseDocsNavigationAsync(courseId: String, forceRefresh: Boolean = false) {
        if (!forceRefresh && stateRef.get().courseDocNavs.containsKey(courseId)) return
        if (stateRef.get().courseDocNavLoading.contains(courseId)) return
        submitAsync {
            runCatching { loadCourseDocsNavigationSync(courseId) }
        }
    }

    fun loadCourseDocsNavigationSync(courseId: String): CourseDocNavigation {
        val conn = geniusTaConnection ?: throw HomeworkException(
            HomeworkErrorCode.AUTH_EXPIRED,
            "请先登录 GeniusTA 后查看课程资料",
        )
        updateState {
            it.copy(
                courseDocNavLoading = it.courseDocNavLoading + courseId,
                courseDocNavErrors = it.courseDocNavErrors - courseId,
            )
        }
        return try {
            val nav = geniusTaClient.fetchCourseDocNavigation(conn.session, courseId, nowMillis = clock())
            updateState {
                it.copy(
                    courseDocNavs = it.courseDocNavs + (courseId to nav),
                    courseDocNavLoading = it.courseDocNavLoading - courseId,
                    courseDocNavErrors = it.courseDocNavErrors - courseId,
                )
            }
            nav
        } catch (e: HomeworkException) {
            updateState {
                it.copy(
                    courseDocNavLoading = it.courseDocNavLoading - courseId,
                    courseDocNavErrors = it.courseDocNavErrors + (courseId to e.message),
                )
            }
            throw e
        } catch (e: Throwable) {
            val msg = "加载课程资料目录失败：${e.message ?: e.javaClass.simpleName}"
            updateState {
                it.copy(
                    courseDocNavLoading = it.courseDocNavLoading - courseId,
                    courseDocNavErrors = it.courseDocNavErrors + (courseId to msg),
                )
            }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun loadCourseDocDetailAsync(courseId: String, docId: String, forceRefresh: Boolean = false) {
        val cacheKey = docCacheKey(courseId, docId)
        if (!forceRefresh && stateRef.get().courseDocDetails.containsKey(cacheKey)) return
        if (stateRef.get().courseDocDetailLoading.contains(cacheKey)) return
        submitAsync {
            runCatching { loadCourseDocDetailSync(courseId, docId) }
        }
    }

    fun loadCourseDocDetailSync(courseId: String, docId: String): CourseDocDetail {
        val conn = geniusTaConnection ?: throw HomeworkException(
            HomeworkErrorCode.AUTH_EXPIRED,
            "请先登录 GeniusTA 后查看课程文档",
        )
        val cacheKey = docCacheKey(courseId, docId)
        val courseTitle = stateRef.get().geniusTaCourses.firstOrNull { it.id == courseId }?.title ?: courseId
        updateState {
            it.copy(
                courseDocDetailLoading = it.courseDocDetailLoading + cacheKey,
                courseDocDetailErrors = it.courseDocDetailErrors - cacheKey,
            )
        }
        return try {
            val detail = geniusTaClient.fetchPublishedCourseDoc(
                session = conn.session,
                courseId = courseId,
                courseTitle = courseTitle,
                docId = docId,
                nowMillis = clock(),
            )
            updateState {
                it.copy(
                    courseDocDetails = it.courseDocDetails + (cacheKey to detail),
                    courseDocDetailLoading = it.courseDocDetailLoading - cacheKey,
                    courseDocDetailErrors = it.courseDocDetailErrors - cacheKey,
                )
            }
            detail
        } catch (e: HomeworkException) {
            updateState {
                it.copy(
                    courseDocDetailLoading = it.courseDocDetailLoading - cacheKey,
                    courseDocDetailErrors = it.courseDocDetailErrors + (cacheKey to e.message),
                )
            }
            throw e
        } catch (e: Throwable) {
            val msg = "加载课程文档详情失败：${e.message ?: e.javaClass.simpleName}"
            updateState {
                it.copy(
                    courseDocDetailLoading = it.courseDocDetailLoading - cacheKey,
                    courseDocDetailErrors = it.courseDocDetailErrors + (cacheKey to msg),
                )
            }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun searchCourseDocsAsync(courseId: String, query: String) {
        submitAsync {
            runCatching { searchCourseDocsSync(courseId, query) }
        }
    }

    fun searchCourseDocsSync(courseId: String, query: String): List<CourseDocSearchHit> {
        val conn = geniusTaConnection ?: throw HomeworkException(
            HomeworkErrorCode.AUTH_EXPIRED,
            "请先登录 GeniusTA 后搜索课程资料",
        )
        if (query.isBlank()) {
            clearCourseDocSearch(courseId)
            return emptyList()
        }
        updateState { it.copy(courseDocSearching = true, courseDocSearchError = null) }
        return try {
            val hits = geniusTaClient.searchCourseDocs(
                session = conn.session,
                courseId = courseId,
                query = query,
                nowMillis = clock(),
            )
            updateState {
                it.copy(
                    courseDocSearching = false,
                    courseDocSearchError = null,
                    courseDocSearchResults = it.courseDocSearchResults + (courseId to hits),
                )
            }
            hits
        } catch (e: HomeworkException) {
            updateState { it.copy(courseDocSearching = false, courseDocSearchError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "搜索课程资料失败：${e.message ?: e.javaClass.simpleName}"
            updateState { it.copy(courseDocSearching = false, courseDocSearchError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun clearCourseDocSearch(courseId: String) {
        updateState {
            it.copy(
                courseDocSearching = false,
                courseDocSearchError = null,
                courseDocSearchResults = it.courseDocSearchResults - courseId,
            )
        }
    }

    fun downloadCourseDocAssetAsync(
        courseId: String,
        docId: String,
        attachment: HomeworkAttachment,
        targetDir: File,
    ) {
        submitAsync {
            runCatching { downloadCourseDocAssetSync(courseId, docId, attachment, targetDir) }
        }
    }

    fun downloadCourseDocAssetSync(
        courseId: String,
        docId: String,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long = SafeFileSupport.MAX_DOWNLOAD_BYTES,
    ): File {
        val key = docDownloadKey(courseId, docId, attachment)
        setDownloadState(key, AttachmentDownloadState.Downloading(0L, attachment.sizeBytes))
        return try {
            val conn = geniusTaConnection ?: throw HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "请先登录 GeniusTA 后再下载资料",
            )
            val savedFile = geniusTaClient.downloadAttachment(
                session = conn.session,
                attachment = attachment,
                targetDir = targetDir,
                maxBytes = maxBytes,
                nowMillis = clock(),
            ) { downloaded, total ->
                setDownloadState(key, AttachmentDownloadState.Downloading(downloaded, total))
            }
            setDownloadState(key, AttachmentDownloadState.Saved(savedFile.absolutePath))
            updateState { it.copy(bannerMessage = "资料已保存至：${savedFile.absolutePath}") }
            savedFile
        } catch (e: HomeworkException) {
            setDownloadState(key, AttachmentDownloadState.Failed(e.message))
            throw e
        } catch (e: Throwable) {
            val msg = "资料下载失败：${e.message ?: e.javaClass.simpleName}"
            setDownloadState(key, AttachmentDownloadState.Failed(msg))
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    // ---- Attachment Download ----

    fun downloadAttachmentAsync(
        item: HomeworkItem,
        attachment: HomeworkAttachment,
        targetDir: File,
    ) {
        submitAsync {
            runCatching { downloadAttachmentSync(item, attachment, targetDir) }
        }
    }

    fun downloadAttachmentSync(
        item: HomeworkItem,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long = SafeFileSupport.MAX_DOWNLOAD_BYTES,
    ): File {
        val key = downloadKey(item, attachment)
        setDownloadState(key, AttachmentDownloadState.Downloading(0L, attachment.sizeBytes))
        return try {
            val savedFile = when (item.platform) {
                HomeworkPlatform.GRADER -> {
                    val cred = graderCredential ?: throw HomeworkException(
                        HomeworkErrorCode.AUTH_EXPIRED,
                        "请先连接 Grader 后再下载附件",
                    )
                    graderClient.downloadAttachment(
                        cookieHeader = cred.cookieHeader,
                        attachment = attachment,
                        targetDir = targetDir,
                        maxBytes = maxBytes,
                    ) { downloaded, total ->
                        setDownloadState(key, AttachmentDownloadState.Downloading(downloaded, total))
                    }
                }
                HomeworkPlatform.GENIUSTA -> {
                    val conn = geniusTaConnection ?: throw HomeworkException(
                        HomeworkErrorCode.AUTH_EXPIRED,
                        "请先登录 GeniusTA 后再下载附件",
                    )
                    geniusTaClient.downloadAttachment(
                        session = conn.session,
                        attachment = attachment,
                        targetDir = targetDir,
                        maxBytes = maxBytes,
                        nowMillis = clock(),
                    ) { downloaded, total ->
                        setDownloadState(key, AttachmentDownloadState.Downloading(downloaded, total))
                    }
                }
            }
            setDownloadState(key, AttachmentDownloadState.Saved(savedFile.absolutePath))
            updateState { it.copy(bannerMessage = "附件已保存至：${savedFile.absolutePath}") }
            savedFile
        } catch (e: HomeworkException) {
            setDownloadState(key, AttachmentDownloadState.Failed(e.message))
            throw e
        } catch (e: Throwable) {
            val msg = "附件下载失败：${e.message ?: e.javaClass.simpleName}"
            setDownloadState(key, AttachmentDownloadState.Failed(msg))
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    // ---- Lab Report Submission ----

    fun clearSubmitFeedback() {
        updateState { it.copy(lastReceipt = null, submitError = null) }
    }

    fun submitReportAsync(
        item: HomeworkItem,
        file: File,
        note: String? = null,
        onComplete: (Result<SubmissionReceipt>) -> Unit = {},
    ) {
        submitAsync {
            val result = runCatching { submitReportSync(item, file, note) }
            onComplete(result)
        }
    }

    fun submitReportSync(
        item: HomeworkItem,
        file: File,
        note: String? = null,
        maxUploadBytes: Long = SafeFileSupport.MAX_UPLOAD_BYTES,
    ): SubmissionReceipt {
        updateState {
            it.copy(
                submittingAssignmentKey = item.uniqueKey,
                lastReceipt = null,
                submitError = null,
                bannerMessage = null,
            )
        }
        return try {
            val receipt = when (item.platform) {
                HomeworkPlatform.GRADER -> {
                    val cred = graderCredential ?: throw HomeworkException(
                        HomeworkErrorCode.AUTH_EXPIRED,
                        "Grader 会话未连接，请先连接 Cookie",
                    )
                    graderClient.submitReport(
                        cookieHeader = cred.cookieHeader,
                        assignmentId = item.id,
                        file = file,
                        note = note,
                        maxUploadBytes = maxUploadBytes,
                    )
                }
                HomeworkPlatform.GENIUSTA -> {
                    val conn = geniusTaConnection ?: throw HomeworkException(
                        HomeworkErrorCode.AUTH_EXPIRED,
                        "GeniusTA 会话未连接，请先登录",
                    )
                    geniusTaClient.submitReport(
                        session = conn.session,
                        courseId = item.courseId,
                        assignmentId = item.id,
                        file = file,
                        note = note,
                        maxUploadBytes = maxUploadBytes,
                        nowMillis = clock(),
                    )
                }
            }

            // 立即更新本地该作业状态，并尝试向远端静默刷新最新列表
            markItemSubmittedLocally(item, receipt)
            updateState {
                it.copy(
                    submittingAssignmentKey = null,
                    lastReceipt = receipt,
                    submitError = null,
                    items = mergedItems(),
                    bannerMessage = "实验报告提交成功（回执 #${receipt.submissionId}），已同步更新「今日日程」",
                )
            }
            notifyAgendaSafely()
            // 静默触发远端刷新以对齐服务端最新状态（刷新失败不影响已成功的提交回执）
            runCatching {
                when (item.platform) {
                    HomeworkPlatform.GRADER -> refreshGraderSync()
                    HomeworkPlatform.GENIUSTA -> refreshGeniusTaSync()
                }
            }
            logger?.info("Submitted report for ${item.platform.wireName}:${item.id}, receipt=${receipt.submissionId}")
            receipt
        } catch (e: HomeworkException) {
            updateState {
                it.copy(
                    submittingAssignmentKey = null,
                    submitError = SubmitErrorInfo(
                        assignmentKey = item.uniqueKey,
                        code = e.code,
                        message = e.message,
                        requiresReauth = e.requiresReauth,
                    ),
                )
            }
            throw e
        } catch (e: Throwable) {
            val msg = "提交实验报告失败：${e.message ?: e.javaClass.simpleName}"
            updateState {
                it.copy(
                    submittingAssignmentKey = null,
                    submitError = SubmitErrorInfo(
                        assignmentKey = item.uniqueKey,
                        code = HomeworkErrorCode.NETWORK_ERROR,
                        message = msg,
                        requiresReauth = false,
                    ),
                )
            }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    /** 卸载插件时清理内存数据并关闭后台线程池。 */
    fun shutdown() {
        shutdownFlag.set(true)
        graderItems.set(emptyList())
        geniusTaItems.set(emptyList())
        graderCredential = null
        geniusTaConnection = null
        updateState { HomeworkUiState() }
        listeners.clear()
        runCatching { webLogin?.cancelActive() }
        runCatching { executor.shutdownNow() }
    }

    private fun markItemSubmittedLocally(item: HomeworkItem, receipt: SubmissionReceipt) {
        val targetRef = when (item.platform) {
            HomeworkPlatform.GRADER -> graderItems
            HomeworkPlatform.GENIUSTA -> geniusTaItems
        }
        val updated = targetRef.get().map { existing ->
            if (existing.id == item.id) {
                val isLate = existing.dueAtMillis != null && receipt.submittedAtMillis > existing.dueAtMillis
                existing.copy(
                    submitted = true,
                    submissionStatus = if (isLate) {
                        HomeworkSubmissionStatus.LATE_SUBMITTED
                    } else {
                        HomeworkSubmissionStatus.SUBMITTED
                    },
                    submissionId = receipt.submissionId,
                    submittedAtMillis = receipt.submittedAtMillis,
                )
            } else {
                existing
            }
        }
        targetRef.set(updated)
    }

    private fun mergedItems(): List<HomeworkItem> {
        val combined = graderItems.get() + geniusTaItems.get()
        return combined.sortedWith(
            compareBy<HomeworkItem> { it.submitted }
                .thenBy { it.dueAtMillis ?: Long.MAX_VALUE }
                .thenBy { it.courseTitle }
                .thenBy { it.title },
        )
    }

    private fun setDownloadState(key: String, status: AttachmentDownloadState) {
        updateState { state ->
            state.copy(downloadStates = state.downloadStates + (key to status))
        }
    }

    private fun updateState(transform: (HomeworkUiState) -> HomeworkUiState) {
        val next = synchronized(stateLock) {
            val updated = transform(stateRef.get())
            stateRef.set(updated)
            updated
        }
        for (listener in listeners) {
            runCatching { listener(next) }
        }
    }

    private fun notifyAgendaSafely() {
        if (!shutdownFlag.get()) {
            runCatching { onAgendaChanged() }
        }
    }

    private fun submitAsync(block: () -> Unit) {
        if (shutdownFlag.get()) return
        runCatching { executor.execute(block) }
    }

    companion object {
        fun downloadKey(item: HomeworkItem, attachment: HomeworkAttachment): String =
            "${item.uniqueKey}:${attachment.id}"

        fun docCacheKey(courseId: String, docId: String): String = "$courseId:$docId"

        fun docDownloadKey(courseId: String, docId: String, attachment: HomeworkAttachment): String =
            "geniusta-doc:$courseId:$docId:${attachment.id}"
    }
}
