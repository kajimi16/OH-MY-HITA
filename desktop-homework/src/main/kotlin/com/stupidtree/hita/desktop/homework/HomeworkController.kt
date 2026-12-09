package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaClient
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaSnapshot
import com.stupidtree.hita.desktop.homework.grader.GraderCasLoginClient
import com.stupidtree.hita.desktop.homework.grader.GraderClient
import com.stupidtree.hita.desktop.homework.grader.GraderSnapshot
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import com.stupidtree.hita.desktop.homework.store.HomeworkCredentialStore
import com.stupidtree.hita.desktop.kit.DesktopPluginScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 作业与实验桌面插件的核心业务控制器（纯 JVM，零 Compose 依赖，便于独立单测与宿主加载隔离）。
 *
 * 负责：
 * - Grader 与 GeniusTA 的连接、会话持久化、登出清除与并发安全刷新；
 * - 附件安全下载状态跟踪；
 * - 实验报告上传提交、回执记录、自动刷新与「今日日程」DDL 通知。
 */
class HomeworkController(
    credentialStore: HomeworkCredentialStore,
    graderClient: GraderClient = GraderClient(),
    geniusTaClient: GeniusTaClient = GeniusTaClient(),
    logger: DesktopLogger? = null,
    onAgendaChanged: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val webLogin: DesktopWebLoginService? = null,
    graderCasLoginClient: GraderCasLoginClient = GraderCasLoginClient(),
) {
    private val shutdownFlag = AtomicBoolean(false)
    private val scope = DesktopPluginScope(
        name = "desktop-homework",
        dispatcher = Dispatchers.IO,
        logger = logger,
    )
    private val stateCoordinator = HomeworkStateCoordinator(onAgendaChanged = onAgendaChanged)
    private val syncHelper = HomeworkPlatformSyncHelper(
        credentialStore = credentialStore,
        graderClient = graderClient,
        geniusTaClient = geniusTaClient,
        graderCasLoginClient = graderCasLoginClient,
        webLogin = webLogin,
        logger = logger,
        clock = clock,
        stateCoordinator = stateCoordinator,
        isShutdown = { shutdownFlag.get() },
    )
    private val docsAndSubmitHelper = HomeworkCourseDocsAndSubmitHelper(
        graderClient = graderClient,
        geniusTaClient = geniusTaClient,
        syncHelper = syncHelper,
        stateCoordinator = stateCoordinator,
        logger = logger,
        clock = clock,
        isShutdown = { shutdownFlag.get() },
    )

    init {
        syncHelper.restoreSavedSessions()
    }

    fun currentState(): HomeworkUiState = stateCoordinator.currentState()

    fun addStateListener(listener: (HomeworkUiState) -> Unit): AutoCloseable =
        stateCoordinator.addStateListener(listener)

    /**
     * 为宿主「今日日程」生成尚未截止且未完成的作业 / 实验 DDL 条目（不包含已逾期未提交项）。
     */
    fun agendaItems(nowMillis: Long = clock()): List<DesktopAgendaItem> =
        if (shutdownFlag.get()) emptyList() else stateCoordinator.agendaItems(nowMillis)

    // ---- Grader ----

    val webLoginAvailable: Boolean get() = webLogin?.available == true
    val webLoginBrowserName: String? get() = webLogin?.browserName

    fun openGraderAutoLoginAsync(onComplete: (Result<Unit>) -> Unit = {}) {
        val service = webLogin
        if (service == null || !service.available) {
            val msg = "未检测到可用浏览器登录组件，请打开网页登录后手动粘贴 sessionid Cookie"
            stateCoordinator.updateState { it.copy(graderError = msg) }
            onComplete(Result.failure(HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, msg)))
            return
        }
        if (shutdownFlag.get() || stateCoordinator.currentState().graderSyncing) return
        submitAsync {
            val result = runCatchingNonCancellation {
                syncHelper.performGraderAutoLogin(service)
            }.onFailure { err ->
                stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = it.graderError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun loginGraderWithCasAsync(
        username: String,
        password: String,
        onComplete: (Result<Unit>) -> Unit = {},
    ) {
        if (shutdownFlag.get() || stateCoordinator.currentState().graderSyncing) return
        submitAsync {
            val result = runCatchingNonCancellation {
                loginGraderWithCasSync(username, password)
                Unit
            }.onFailure { err ->
                stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = it.graderError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun loginGraderWithCasSync(username: String, password: String): GraderSnapshot =
        syncHelper.loginGraderWithCasSync(username, password)

    fun connectGraderAsync(cookieHeader: String, onComplete: (Result<Unit>) -> Unit = {}) {
        submitAsync {
            val result = runCatchingNonCancellation {
                connectGraderSync(cookieHeader)
                Unit
            }.onFailure { err ->
                stateCoordinator.updateState { it.copy(graderSyncing = false, graderError = it.graderError ?: err.message) }
            }
            onComplete(result)
        }
    }

    fun connectGraderSync(cookieHeader: String): GraderSnapshot =
        syncHelper.connectGraderSync(cookieHeader)

    fun refreshGraderAsync() {
        submitAsync {
            runCatchingNonCancellation { refreshGraderSync() }
        }
    }

    fun refreshGraderSync(): GraderSnapshot? = syncHelper.refreshGraderSync()

    fun disconnectGrader() = syncHelper.disconnectGrader()

    // ---- GeniusTA ----

    fun loginGeniusTaAsync(username: String, password: String, onComplete: (Result<Unit>) -> Unit = {}) {
        submitAsync {
            val result = runCatchingNonCancellation {
                loginGeniusTaSync(username, password)
                Unit
            }.onFailure { err ->
                stateCoordinator.updateState {
                    it.copy(geniusTaSyncing = false, geniusTaError = it.geniusTaError ?: err.message)
                }
            }
            onComplete(result)
        }
    }

    fun loginGeniusTaSync(username: String, password: String): GeniusTaSnapshot =
        syncHelper.loginGeniusTaSync(username, password)

    fun connectGeniusTaCookieAsync(cookieHeader: String, onComplete: (Result<Unit>) -> Unit = {}) {
        submitAsync {
            val result = runCatchingNonCancellation {
                connectGeniusTaCookieSync(cookieHeader)
                Unit
            }.onFailure { err ->
                stateCoordinator.updateState {
                    it.copy(geniusTaSyncing = false, geniusTaError = it.geniusTaError ?: err.message)
                }
            }
            onComplete(result)
        }
    }

    fun connectGeniusTaCookieSync(cookieHeader: String): GeniusTaSnapshot =
        syncHelper.connectGeniusTaCookieSync(cookieHeader)

    fun refreshGeniusTaAsync() {
        submitAsync {
            runCatchingNonCancellation { refreshGeniusTaSync() }
        }
    }

    fun refreshGeniusTaSync(): GeniusTaSnapshot? = syncHelper.refreshGeniusTaSync()

    fun disconnectGeniusTa() = syncHelper.disconnectGeniusTa()

    fun refreshAllAsync() {
        if (syncHelper.graderCredential != null) refreshGraderAsync()
        if (syncHelper.geniusTaConnection != null) refreshGeniusTaAsync()
    }

    // ---- GeniusTA Course Docs ----

    fun loadCourseDocsNavigationAsync(courseId: String, forceRefresh: Boolean = false) {
        if (!forceRefresh && stateCoordinator.currentState().courseDocNavs.containsKey(courseId)) return
        if (stateCoordinator.currentState().courseDocNavLoading.contains(courseId)) return
        submitAsync {
            runCatchingNonCancellation { loadCourseDocsNavigationSync(courseId) }
        }
    }

    fun loadCourseDocsNavigationSync(courseId: String): CourseDocNavigation =
        docsAndSubmitHelper.loadCourseDocsNavigationSync(courseId)

    fun loadCourseDocDetailAsync(courseId: String, docId: String, forceRefresh: Boolean = false) {
        val cacheKey = docCacheKey(courseId, docId)
        if (!forceRefresh && stateCoordinator.currentState().courseDocDetails.containsKey(cacheKey)) return
        if (stateCoordinator.currentState().courseDocDetailLoading.contains(cacheKey)) return
        submitAsync {
            runCatchingNonCancellation { loadCourseDocDetailSync(courseId, docId) }
        }
    }

    fun loadCourseDocDetailSync(courseId: String, docId: String): CourseDocDetail =
        docsAndSubmitHelper.loadCourseDocDetailSync(courseId, docId)

    fun searchCourseDocsAsync(courseId: String, query: String) {
        submitAsync {
            runCatchingNonCancellation { searchCourseDocsSync(courseId, query) }
        }
    }

    fun searchCourseDocsSync(courseId: String, query: String): List<CourseDocSearchHit> =
        docsAndSubmitHelper.searchCourseDocsSync(courseId, query)

    fun clearCourseDocSearch(courseId: String) =
        docsAndSubmitHelper.clearCourseDocSearch(courseId)

    fun downloadCourseDocAssetAsync(
        courseId: String,
        docId: String,
        attachment: HomeworkAttachment,
        targetDir: File,
    ) {
        submitAsync {
            runCatchingNonCancellation { downloadCourseDocAssetSync(courseId, docId, attachment, targetDir) }
        }
    }

    fun downloadCourseDocAssetSync(
        courseId: String,
        docId: String,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long = SafeFileSupport.MAX_DOWNLOAD_BYTES,
    ): File = docsAndSubmitHelper.downloadCourseDocAssetSync(courseId, docId, attachment, targetDir, maxBytes)

    // ---- Attachment Download & Submission ----

    fun downloadAttachmentAsync(
        item: HomeworkItem,
        attachment: HomeworkAttachment,
        targetDir: File,
    ) {
        submitAsync {
            runCatchingNonCancellation { downloadAttachmentSync(item, attachment, targetDir) }
        }
    }

    fun downloadAttachmentSync(
        item: HomeworkItem,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long = SafeFileSupport.MAX_DOWNLOAD_BYTES,
    ): File = docsAndSubmitHelper.downloadAttachmentSync(item, attachment, targetDir, maxBytes)

    fun clearSubmitFeedback() {
        stateCoordinator.updateState { it.copy(lastReceipt = null, submitError = null) }
    }

    fun submitReportAsync(
        item: HomeworkItem,
        file: File,
        note: String? = null,
        onComplete: (Result<SubmissionReceipt>) -> Unit = {},
    ) {
        submitAsync {
            val result = runCatchingNonCancellation { submitReportSync(item, file, note) }
            onComplete(result)
        }
    }

    fun submitReportSync(
        item: HomeworkItem,
        file: File,
        note: String? = null,
        maxUploadBytes: Long = SafeFileSupport.MAX_UPLOAD_BYTES,
    ): SubmissionReceipt = docsAndSubmitHelper.submitReportSync(item, file, note, maxUploadBytes)

    /** 卸载插件时清理内存数据并关闭受管协程作用域。 */
    fun shutdown() {
        shutdownFlag.set(true)
        syncHelper.clearInMemorySessions()
        stateCoordinator.resetAll()
        runCatching { webLogin?.cancelActive() }
        scope.close()
    }

    private fun submitAsync(block: () -> Unit) {
        if (shutdownFlag.get()) return
        scope.launch {
            if (!shutdownFlag.get()) {
                block()
            }
        }
    }

    private inline fun <T> runCatchingNonCancellation(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    companion object {
        fun downloadKey(item: HomeworkItem, attachment: HomeworkAttachment): String =
            "${item.uniqueKey}:${attachment.id}"

        fun docCacheKey(courseId: String, docId: String): String = "$courseId:$docId"

        fun docDownloadKey(courseId: String, docId: String, attachment: HomeworkAttachment): String =
            "geniusta-doc:$courseId:$docId:${attachment.id}"
    }
}
