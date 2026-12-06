package com.stupidtree.hita.desktop.homework.model

/** 支持的作业与实验平台。 */
enum class HomeworkPlatform(
    val wireName: String,
    val displayName: String,
    val defaultOrigin: String,
) {
    GRADER("grader", "Grader", "https://grader.hitsz.edu.cn"),
    GENIUSTA("geniusta", "GeniusTA", "https://geniusta.hitsz.edu.cn:10086"),
}

/** 作业 / 实验提交状态。 */
enum class HomeworkSubmissionStatus(val label: String) {
    NOT_SUBMITTED("未提交"),
    SUBMITTED("已提交"),
    LATE_SUBMITTED("逾期已提交"),
    LATE_UNSUBMITTED("逾期未提交"),
    MAKEUP_UNSUBMITTED("补交未提交"),
    CLOSED_UNSUBMITTED("已关闭未提交"),
    OVERDUE("逾期未提交"),
    ;

    val isSubmitted: Boolean get() = this == SUBMITTED || this == LATE_SUBMITTED

    val isOverdueUnsubmitted: Boolean
        get() = this == OVERDUE ||
            this == LATE_UNSUBMITTED ||
            this == MAKEUP_UNSUBMITTED ||
            this == CLOSED_UNSUBMITTED
}

/** 课程作业 / 实验附件资源。 */
data class HomeworkAttachment(
    val id: String,
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long? = null,
    val contentType: String? = null,
)

/** 统一的作业 / 实验条目模型（Grader 与 GeniusTA 公共视图）。 */
data class HomeworkItem(
    val platform: HomeworkPlatform,
    val id: String,
    val courseId: String,
    val courseTitle: String,
    val title: String,
    val description: String? = null,
    val dueAtMillis: Long? = null,
    val published: Boolean = true,
    val submissionStatus: HomeworkSubmissionStatus = HomeworkSubmissionStatus.NOT_SUBMITTED,
    val submitted: Boolean = false,
    val submissionId: String? = null,
    val submittedAtMillis: Long? = null,
    val attachments: List<HomeworkAttachment> = emptyList(),
    val webUrl: String? = null,
) {
    val uniqueKey: String get() = "${platform.wireName}:$id"

    val canSubmit: Boolean
        get() = published && submissionStatus != HomeworkSubmissionStatus.CLOSED_UNSUBMITTED

    fun isLateSubmitted(): Boolean =
        submitted && (
            submissionStatus == HomeworkSubmissionStatus.LATE_SUBMITTED ||
                (dueAtMillis != null && submittedAtMillis != null && submittedAtMillis > dueAtMillis)
            )

    fun isOverdueUnsubmitted(nowMillis: Long): Boolean =
        !submitted && (
            submissionStatus.isOverdueUnsubmitted ||
                (dueAtMillis != null && dueAtMillis < nowMillis)
            )

    fun isPendingUpcoming(nowMillis: Long): Boolean =
        !submitted && !isOverdueUnsubmitted(nowMillis)

    fun displayStatusLabel(nowMillis: Long): String = when {
        isLateSubmitted() -> HomeworkSubmissionStatus.LATE_SUBMITTED.label
        submitted -> "按时已提交"
        submissionStatus == HomeworkSubmissionStatus.CLOSED_UNSUBMITTED ->
            HomeworkSubmissionStatus.CLOSED_UNSUBMITTED.label
        submissionStatus == HomeworkSubmissionStatus.MAKEUP_UNSUBMITTED ->
            HomeworkSubmissionStatus.MAKEUP_UNSUBMITTED.label
        isOverdueUnsubmitted(nowMillis) -> HomeworkSubmissionStatus.OVERDUE.label
        else -> "待提交"
    }
}

/** 实验报告上传提交成功后的服务端回执。 */
data class SubmissionReceipt(
    val platform: HomeworkPlatform,
    val assignmentId: String,
    val submissionId: String,
    val submittedAtMillis: Long,
    val status: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val message: String? = null,
)

/** 结构化错误码，供 UI 渲染可操作恢复提示。 */
enum class HomeworkErrorCode {
    AUTH_EXPIRED,
    PERMISSION_DENIED,
    FILE_TOO_LARGE,
    OVERDUE_OR_CLOSED,
    VALIDATION_ERROR,
    RATE_LIMITED,
    NETWORK_ERROR,
    INVALID_RESPONSE,
    PATH_SECURITY_ERROR,
}

/** 插件统一业务异常；消息绝不包含任何凭据、密码或 Cookie 原文。 */
class HomeworkException(
    val code: HomeworkErrorCode,
    override val message: String,
    val httpStatus: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    val requiresReauth: Boolean
        get() = code == HomeworkErrorCode.AUTH_EXPIRED
}
