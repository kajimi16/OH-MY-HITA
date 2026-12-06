package com.stupidtree.hita.desktop.homework.grader

import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import com.stupidtree.hita.desktop.homework.net.HomeworkHttpClient
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import java.io.File
import java.net.URI

data class GraderSnapshot(
    val account: GraderAccount,
    val courses: List<GraderCourse>,
    val items: List<HomeworkItem>,
)

/**
 * Grader 纯 JVM HTTP 客户端。
 *
 * 特性：
 * - 严格按 [GraderSessionPolicy] 仅发送 `sessionid=<value>` Cookie；
 * - 强制 `Redirect.NEVER` 与同源校验，防止会话泄露；
 * - 支持会话校验、课程/作业/附件列表拉取、防路径穿越附件下载与实验报告 multipart 上传提交。
 */
class GraderClient(
    baseOrigin: String = GraderSessionPolicy.DEFAULT_ORIGIN,
    private val http: HomeworkHttpClient = HomeworkHttpClient(),
) {
    private val originUri: URI = URI(baseOrigin.trimEnd('/'))
    private val originString: String = baseOrigin.trimEnd('/')

    fun verifySession(cookieHeader: String): GraderAccount {
        val cookie = requireValidCookie(cookieHeader)
        return GraderParser.account(getJson("/api/auth/current_user/", cookie))
    }

    fun fetchSnapshot(
        cookieHeader: String,
        expectedAccountId: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): GraderSnapshot {
        val cookie = requireValidCookie(cookieHeader)
        val account = GraderParser.account(getJson("/api/auth/current_user/", cookie))
        if (expectedAccountId != null && account.id != expectedAccountId) {
            throw HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "Grader 登录账号已变化，请重新验证会话",
            )
        }
        val courses = GraderParser.courses(getJson("/api/courses/?all=true", cookie))
        val rawAssignments = mutableListOf<GraderAssignment>()
        for (course in courses) {
            // 课程 ID 经过严格正整数校验，绝不拼接远端任意 URL。
            rawAssignments += GraderParser.assignments(
                getJson("/api/assignments/?course=${course.id}", cookie),
                course,
            )
        }
        val uniqueAssignments = GraderParser.unique(rawAssignments)
        val submissions = GraderParser.submissions(getJson("/api/submissions/", cookie))
        val latestByAssignment = linkedMapOf<String, GraderSubmissionRecord>()
        for (record in submissions) {
            val prev = latestByAssignment[record.assignmentId]
            if (prev == null || (record.submittedAtMillis ?: 0L) >= (prev.submittedAtMillis ?: 0L)) {
                latestByAssignment[record.assignmentId] = record
            }
        }

        val items = uniqueAssignments.map { assignment ->
            val sub = latestByAssignment[assignment.id]
            val submitted = sub != null
            val isLateSubmission = submitted &&
                assignment.dueAtMillis != null &&
                sub?.submittedAtMillis != null &&
                sub.submittedAtMillis > assignment.dueAtMillis
            val status = when {
                isLateSubmission -> HomeworkSubmissionStatus.LATE_SUBMITTED
                submitted -> HomeworkSubmissionStatus.SUBMITTED
                assignment.dueAtMillis != null && assignment.dueAtMillis < nowMillis ->
                    HomeworkSubmissionStatus.OVERDUE
                else -> HomeworkSubmissionStatus.NOT_SUBMITTED
            }
            HomeworkItem(
                platform = HomeworkPlatform.GRADER,
                id = assignment.id,
                courseId = assignment.courseId,
                courseTitle = assignment.courseTitle,
                title = assignment.title,
                description = assignment.description,
                dueAtMillis = assignment.dueAtMillis,
                published = assignment.published,
                submissionStatus = status,
                submitted = submitted,
                submissionId = sub?.id,
                submittedAtMillis = sub?.submittedAtMillis,
                attachments = assignment.attachments,
                webUrl = "$originString/assignments/${assignment.id}",
            )
        }
        return GraderSnapshot(account = account, courses = courses, items = items)
    }

    fun downloadAttachment(
        cookieHeader: String,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long = SafeFileSupport.MAX_DOWNLOAD_BYTES,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): File {
        val cookie = requireValidCookie(cookieHeader)
        val safeTarget = SafeFileSupport.resolveSafeDownloadTarget(targetDir, attachment.name)
        return http.downloadToFile(
            baseOrigin = originUri,
            urlOrPath = attachment.downloadUrl,
            targetFile = safeTarget,
            headers = mapOf(
                "Cookie" to cookie,
                "Accept" to "*/*",
            ),
            maxBytes = maxBytes,
            onProgress = onProgress,
        )
    }

    fun submitReport(
        cookieHeader: String,
        assignmentId: String,
        file: File,
        note: String? = null,
        maxUploadBytes: Long = SafeFileSupport.MAX_UPLOAD_BYTES,
    ): SubmissionReceipt {
        val cookie = requireValidCookie(cookieHeader)
        if (!GraderSessionPolicy.isPositiveNumericId(assignmentId)) {
            throw HomeworkException(HomeworkErrorCode.VALIDATION_ERROR, "Grader 作业 ID 非法")
        }
        SafeFileSupport.validateUploadFile(file, maxUploadBytes)

        val fields = linkedMapOf("assignment" to assignmentId)
        note?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["comment"] = it }
        val payload = HomeworkHttpClient.buildMultipartPayload(
            fileFieldName = "file",
            file = file,
            formFields = fields,
        )
        val result = http.postMultipart(
            baseOrigin = originUri,
            pathOrUrl = "/api/assignments/$assignmentId/submissions/",
            payload = payload,
            headers = mapOf(
                "Cookie" to cookie,
                "Accept" to "application/json",
                "Origin" to originString,
                "Referer" to "$originString/assignments/$assignmentId",
            ),
        )
        return when {
            result.statusCode in 200..299 -> GraderParser.submissionReceipt(
                json = result.body,
                assignmentId = assignmentId,
                fileName = file.name,
                fileSizeBytes = file.length(),
            )
            else -> throw mapSubmitError(result.statusCode, result.body)
        }
    }

    private fun getJson(path: String, cookie: String): String {
        val result = http.getText(
            baseOrigin = originUri,
            pathOrUrl = path,
            headers = mapOf(
                "Cookie" to cookie,
                "Accept" to "application/json",
            ),
        )
        return when {
            result.statusCode in 200..299 -> result.body
            result.statusCode == 401 || result.statusCode in 300..399 -> throw HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "Grader 会话已过期，请重新获取并粘贴 sessionid Cookie",
                httpStatus = result.statusCode,
            )
            result.statusCode == 403 -> throw HomeworkException(
                HomeworkErrorCode.PERMISSION_DENIED,
                GraderParser.extractErrorDetail(result.body) ?: "Grader 拒绝访问（HTTP 403），请确认账号权限或会话有效",
                httpStatus = result.statusCode,
            )
            result.statusCode == 429 -> throw HomeworkException(
                HomeworkErrorCode.RATE_LIMITED,
                "Grader 请求过于频繁（HTTP 429），请稍后重试",
                httpStatus = result.statusCode,
            )
            else -> throw HomeworkException(
                HomeworkErrorCode.NETWORK_ERROR,
                "Grader 请求失败（HTTP ${result.statusCode}）",
                httpStatus = result.statusCode,
            )
        }
    }

    private fun mapSubmitError(status: Int, body: String): HomeworkException {
        val detail = GraderParser.extractErrorDetail(body)
        val lowerDetail = detail?.lowercase().orEmpty()
        return when {
            status == 401 || status in 300..399 -> HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "Grader 会话已过期，请重新连接 Cookie 后再次提交",
                httpStatus = status,
            )
            status == 403 -> HomeworkException(
                HomeworkErrorCode.PERMISSION_DENIED,
                detail ?: "无权提交该作业或提交入口已关闭（HTTP 403）",
                httpStatus = status,
            )
            status == 413 -> HomeworkException(
                HomeworkErrorCode.FILE_TOO_LARGE,
                detail ?: "提交文件超过 Grader 服务端大小限制（HTTP 413）",
                httpStatus = status,
            )
            status == 400 || status == 409 || status == 422 -> {
                val isOverdue = lowerDetail.contains("overdue") ||
                    lowerDetail.contains("deadline") ||
                    lowerDetail.contains("closed") ||
                    lowerDetail.contains("late") ||
                    detail?.contains("截止") == true ||
                    detail?.contains("关闭") == true ||
                    detail?.contains("逾期") == true
                if (isOverdue) {
                    HomeworkException(
                        HomeworkErrorCode.OVERDUE_OR_CLOSED,
                        detail ?: "该作业已截止或不再接受提交",
                        httpStatus = status,
                    )
                } else {
                    HomeworkException(
                        HomeworkErrorCode.VALIDATION_ERROR,
                        detail ?: "提交校验失败（HTTP $status），请检查文件格式与内容",
                        httpStatus = status,
                    )
                }
            }
            status == 429 -> HomeworkException(
                HomeworkErrorCode.RATE_LIMITED,
                "提交过于频繁（HTTP 429），请稍后重试",
                httpStatus = status,
            )
            else -> HomeworkException(
                HomeworkErrorCode.NETWORK_ERROR,
                detail ?: "Grader 提交失败（HTTP $status），请稍后重试",
                httpStatus = status,
            )
        }
    }

    private fun requireValidCookie(cookieHeader: String): String =
        GraderSessionPolicy.sessionCookie(cookieHeader)
            ?: throw HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "Grader Cookie 格式无效：请粘贴 sessionid 的值或 sessionid=<值>（不含控制字符或空格）",
            )
}
