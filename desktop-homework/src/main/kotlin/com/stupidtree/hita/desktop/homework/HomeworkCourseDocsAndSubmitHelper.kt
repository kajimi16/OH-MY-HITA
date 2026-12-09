package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaClient
import com.stupidtree.hita.desktop.homework.grader.GraderClient
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * GeniusTA 课程文档浏览/搜索/资料下载、作业附件下载及实验报告提交处理器。
 */
internal class HomeworkCourseDocsAndSubmitHelper(
    private val graderClient: GraderClient,
    private val geniusTaClient: GeniusTaClient,
    private val syncHelper: HomeworkPlatformSyncHelper,
    private val stateCoordinator: HomeworkStateCoordinator,
    private val logger: DesktopLogger?,
    private val clock: () -> Long,
    private val isShutdown: () -> Boolean,
) {
    fun loadCourseDocsNavigationSync(courseId: String): CourseDocNavigation {
        val conn = syncHelper.geniusTaConnection ?: throw HomeworkException(
            HomeworkErrorCode.AUTH_EXPIRED,
            "请先登录 GeniusTA 后查看课程资料",
        )
        stateCoordinator.updateState {
            it.copy(
                courseDocNavLoading = it.courseDocNavLoading + courseId,
                courseDocNavErrors = it.courseDocNavErrors - courseId,
            )
        }
        return try {
            val nav = geniusTaClient.fetchCourseDocNavigation(conn.session, courseId, nowMillis = clock())
            stateCoordinator.updateState {
                it.copy(
                    courseDocNavs = it.courseDocNavs + (courseId to nav),
                    courseDocNavLoading = it.courseDocNavLoading - courseId,
                    courseDocNavErrors = it.courseDocNavErrors - courseId,
                )
            }
            nav
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState {
                it.copy(
                    courseDocNavLoading = it.courseDocNavLoading - courseId,
                    courseDocNavErrors = it.courseDocNavErrors + (courseId to e.message),
                )
            }
            throw e
        } catch (e: Throwable) {
            val msg = "加载课程资料目录失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState {
                it.copy(
                    courseDocNavLoading = it.courseDocNavLoading - courseId,
                    courseDocNavErrors = it.courseDocNavErrors + (courseId to msg),
                )
            }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun loadCourseDocDetailSync(courseId: String, docId: String): CourseDocDetail {
        val conn = syncHelper.geniusTaConnection ?: throw HomeworkException(
            HomeworkErrorCode.AUTH_EXPIRED,
            "请先登录 GeniusTA 后查看课程文档",
        )
        val cacheKey = HomeworkController.docCacheKey(courseId, docId)
        val courseTitle = stateCoordinator.currentState().geniusTaCourses.firstOrNull { it.id == courseId }?.title ?: courseId
        stateCoordinator.updateState {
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
            stateCoordinator.updateState {
                it.copy(
                    courseDocDetails = it.courseDocDetails + (cacheKey to detail),
                    courseDocDetailLoading = it.courseDocDetailLoading - cacheKey,
                    courseDocDetailErrors = it.courseDocDetailErrors - cacheKey,
                )
            }
            detail
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState {
                it.copy(
                    courseDocDetailLoading = it.courseDocDetailLoading - cacheKey,
                    courseDocDetailErrors = it.courseDocDetailErrors + (cacheKey to e.message),
                )
            }
            throw e
        } catch (e: Throwable) {
            val msg = "加载课程文档详情失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState {
                it.copy(
                    courseDocDetailLoading = it.courseDocDetailLoading - cacheKey,
                    courseDocDetailErrors = it.courseDocDetailErrors + (cacheKey to msg),
                )
            }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun searchCourseDocsSync(courseId: String, query: String): List<CourseDocSearchHit> {
        val conn = syncHelper.geniusTaConnection ?: throw HomeworkException(
            HomeworkErrorCode.AUTH_EXPIRED,
            "请先登录 GeniusTA 后搜索课程资料",
        )
        if (query.isBlank()) {
            clearCourseDocSearch(courseId)
            return emptyList()
        }
        stateCoordinator.updateState { it.copy(courseDocSearching = true, courseDocSearchError = null) }
        return try {
            val hits = geniusTaClient.searchCourseDocs(
                session = conn.session,
                courseId = courseId,
                query = query,
                nowMillis = clock(),
            )
            stateCoordinator.updateState {
                it.copy(
                    courseDocSearching = false,
                    courseDocSearchError = null,
                    courseDocSearchResults = it.courseDocSearchResults + (courseId to hits),
                )
            }
            hits
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState { it.copy(courseDocSearching = false, courseDocSearchError = e.message) }
            throw e
        } catch (e: Throwable) {
            val msg = "搜索课程资料失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState { it.copy(courseDocSearching = false, courseDocSearchError = msg) }
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun clearCourseDocSearch(courseId: String) {
        stateCoordinator.updateState {
            it.copy(
                courseDocSearching = false,
                courseDocSearchError = null,
                courseDocSearchResults = it.courseDocSearchResults - courseId,
            )
        }
    }

    fun downloadCourseDocAssetSync(
        courseId: String,
        docId: String,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long,
    ): File {
        val key = HomeworkController.docDownloadKey(courseId, docId, attachment)
        stateCoordinator.setDownloadState(key, AttachmentDownloadState.Downloading(0L, attachment.sizeBytes))
        return try {
            val conn = syncHelper.geniusTaConnection ?: throw HomeworkException(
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
                stateCoordinator.setDownloadState(key, AttachmentDownloadState.Downloading(downloaded, total))
            }
            stateCoordinator.setDownloadState(key, AttachmentDownloadState.Saved(savedFile.absolutePath))
            stateCoordinator.updateState { it.copy(bannerMessage = "资料已保存至：${savedFile.absolutePath}") }
            savedFile
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.setDownloadState(key, AttachmentDownloadState.Failed(e.message))
            throw e
        } catch (e: Throwable) {
            val msg = "资料下载失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.setDownloadState(key, AttachmentDownloadState.Failed(msg))
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun downloadAttachmentSync(
        item: HomeworkItem,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long,
    ): File {
        val key = HomeworkController.downloadKey(item, attachment)
        stateCoordinator.setDownloadState(key, AttachmentDownloadState.Downloading(0L, attachment.sizeBytes))
        return try {
            val savedFile = when (item.platform) {
                HomeworkPlatform.GRADER -> {
                    val cred = syncHelper.graderCredential ?: throw HomeworkException(
                        HomeworkErrorCode.AUTH_EXPIRED,
                        "请先连接 Grader 后再下载附件",
                    )
                    graderClient.downloadAttachment(
                        cookieHeader = cred.cookieHeader,
                        attachment = attachment,
                        targetDir = targetDir,
                        maxBytes = maxBytes,
                    ) { downloaded, total ->
                        stateCoordinator.setDownloadState(key, AttachmentDownloadState.Downloading(downloaded, total))
                    }
                }
                HomeworkPlatform.GENIUSTA -> {
                    val conn = syncHelper.geniusTaConnection ?: throw HomeworkException(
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
                        stateCoordinator.setDownloadState(key, AttachmentDownloadState.Downloading(downloaded, total))
                    }
                }
            }
            stateCoordinator.setDownloadState(key, AttachmentDownloadState.Saved(savedFile.absolutePath))
            stateCoordinator.updateState { it.copy(bannerMessage = "附件已保存至：${savedFile.absolutePath}") }
            savedFile
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.setDownloadState(key, AttachmentDownloadState.Failed(e.message))
            throw e
        } catch (e: Throwable) {
            val msg = "附件下载失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.setDownloadState(key, AttachmentDownloadState.Failed(msg))
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, msg, cause = e)
        }
    }

    fun submitReportSync(
        item: HomeworkItem,
        file: File,
        note: String?,
        maxUploadBytes: Long,
    ): SubmissionReceipt {
        stateCoordinator.updateState {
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
                    val cred = syncHelper.graderCredential ?: throw HomeworkException(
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
                    val conn = syncHelper.geniusTaConnection ?: throw HomeworkException(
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

            stateCoordinator.markItemSubmittedLocally(item, receipt)
            stateCoordinator.updateState {
                it.copy(
                    submittingAssignmentKey = null,
                    lastReceipt = receipt,
                    submitError = null,
                    items = stateCoordinator.mergedItems(),
                    bannerMessage = "实验报告提交成功（回执 #${receipt.submissionId}），已同步更新「今日日程」",
                )
            }
            stateCoordinator.notifyAgendaSafely(isShutdown)
            try {
                when (item.platform) {
                    HomeworkPlatform.GRADER -> syncHelper.refreshGraderSync()
                    HomeworkPlatform.GENIUSTA -> syncHelper.refreshGeniusTaSync()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 静默触发远端刷新以对齐服务端最新状态（刷新失败不影响已成功的提交回执）
            }
            SafeLog.info(
                logger,
                "Submitted report for ${item.platform.wireName}:${item.id}, receipt=${receipt.submissionId}",
            )
            receipt
        } catch (e: CancellationException) {
            throw e
        } catch (e: HomeworkException) {
            stateCoordinator.updateState {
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
            val msg = "提交实验报告失败：${SafeLog.redactForLog(e.message).ifBlank { e.javaClass.simpleName }}"
            stateCoordinator.updateState {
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
}
