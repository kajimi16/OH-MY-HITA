package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.ui.graphics.Color
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginUiTokens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class PlatformFilter(val label: String) {
    ALL("全部平台"),
    GRADER("Grader"),
    GENIUSTA("GeniusTA"),
}

internal enum class StatusFilter(val label: String) {
    PENDING("待提交"),
    OVERDUE_UNSUBMITTED("逾期未提交"),
    LATE_SUBMITTED("逾期已提交"),
    ON_TIME_SUBMITTED("按时已提交"),
    ALL("全部"),
}

internal enum class GraderAuthMode(val label: String) {
    SSO("统一身份认证"),
    COOKIE("Cookie 会话"),
}

internal enum class GeniusTaAuthMode(val label: String) {
    CREDENTIALS("账号密码"),
    COOKIE("Cookie 会话"),
}

internal enum class WorkspaceTab {
    HOMEWORK,
    COURSE_DOCS,
}

internal const val TWENTY_FOUR_HOURS_MILLIS = 24L * 60 * 60 * 1000
private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val SHORT_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

internal fun statusBadgeToneFor(item: HomeworkItem, nowMillis: Long): PluginBadgeTone = when {
    item.isLateSubmitted() -> PluginBadgeTone.WARNING
    item.submitted -> PluginBadgeTone.SUCCESS
    item.isOverdueUnsubmitted(nowMillis) -> PluginBadgeTone.DANGER
    item.dueAtMillis != null && item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS -> PluginBadgeTone.URGENT
    else -> PluginBadgeTone.INFO
}

internal fun statusAccentBarFor(
    item: HomeworkItem,
    nowMillis: Long,
    t: PluginUiTokens,
): Color = when {
    item.isLateSubmitted() -> t.warningDot
    item.submitted -> t.successDot
    item.isOverdueUnsubmitted(nowMillis) -> t.dangerDot
    item.dueAtMillis != null && item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS -> t.urgentDot
    else -> t.primary
}

internal fun sortItemsForFilter(
    items: List<HomeworkItem>,
    filter: StatusFilter,
    nowMillis: Long,
): List<HomeworkItem> = when (filter) {
    StatusFilter.PENDING -> items.sortedWith(
        compareBy<HomeworkItem> { it.dueAtMillis ?: Long.MAX_VALUE }
            .thenBy { it.courseTitle }
            .thenBy { it.title },
    )
    StatusFilter.OVERDUE_UNSUBMITTED -> items.sortedWith(
        compareByDescending<HomeworkItem> { it.dueAtMillis ?: Long.MIN_VALUE }
            .thenBy { it.courseTitle }
            .thenBy { it.title },
    )
    StatusFilter.LATE_SUBMITTED, StatusFilter.ON_TIME_SUBMITTED -> items.sortedWith(
        compareByDescending<HomeworkItem> { it.submittedAtMillis ?: it.dueAtMillis ?: Long.MIN_VALUE }
            .thenBy { it.courseTitle }
            .thenBy { it.title },
    )
    StatusFilter.ALL -> items.sortedWith(
        compareBy<HomeworkItem> { item ->
            when {
                item.isPendingUpcoming(nowMillis) -> 0
                item.isOverdueUnsubmitted(nowMillis) -> 1
                item.isLateSubmitted() -> 2
                else -> 3
            }
        }.thenComparator { a, b ->
            when {
                a.isPendingUpcoming(nowMillis) ->
                    (a.dueAtMillis ?: Long.MAX_VALUE).compareTo(b.dueAtMillis ?: Long.MAX_VALUE)
                a.isOverdueUnsubmitted(nowMillis) ->
                    (b.dueAtMillis ?: Long.MIN_VALUE).compareTo(a.dueAtMillis ?: Long.MIN_VALUE)
                else ->
                    (b.submittedAtMillis ?: b.dueAtMillis ?: Long.MIN_VALUE)
                        .compareTo(a.submittedAtMillis ?: a.dueAtMillis ?: Long.MIN_VALUE)
            }
        }.thenBy { it.courseTitle }
            .thenBy { it.title },
    )
}

internal fun compactTimelineText(item: HomeworkItem, nowMillis: Long): String {
    val due = item.dueAtMillis
    val submittedAt = item.submittedAtMillis
    return when {
        item.isLateSubmitted() -> {
            val lateDelta = if (due != null && submittedAt != null && submittedAt > due) {
                " · 超期 ${formatDurationHuman(submittedAt - due)} 后提交"
            } else {
                " · 超越截止时间后提交"
            }
            val subPart = submittedAt?.let { "提交于 ${formatShortDate(it)}" } ?: "逾期已提交"
            "$subPart$lateDelta"
        }
        item.submitted -> {
            val duePart = due?.let { " · 截止 ${formatShortDate(it)}" }.orEmpty()
            val subPart = submittedAt?.let { "按时提交于 ${formatShortDate(it)}" } ?: "按时已完成提交"
            "$subPart$duePart"
        }
        item.isOverdueUnsubmitted(nowMillis) -> {
            if (due != null && due < nowMillis) {
                "截止 ${formatShortDate(due)} · 已逾期 ${formatDurationHuman(nowMillis - due)} 未提交"
            } else {
                item.displayStatusLabel(nowMillis)
            }
        }
        else -> {
            if (due != null) {
                "截止 ${formatShortDate(due)} · 剩余 ${formatDurationHuman(due - nowMillis)}"
            } else {
                "未设置截止时间"
            }
        }
    }
}

internal fun detailedStatusSummary(item: HomeworkItem, nowMillis: Long): String {
    val due = item.dueAtMillis
    val submittedAt = item.submittedAtMillis
    return when {
        item.isLateSubmitted() -> {
            if (due != null && submittedAt != null && submittedAt > due) {
                "逾期已提交：已于 ${formatDateTime(submittedAt)} 提交，晚于截止时间 ${formatDurationHuman(submittedAt - due)}。"
            } else {
                "逾期已提交：该作业已有提交记录，但属于超截止时间后提交（迟交/补交）。"
            }
        }
        item.submitted -> {
            if (submittedAt != null) {
                "按时已提交：已于 ${formatDateTime(submittedAt)} 完成提交，无需补交。"
            } else {
                "按时已提交：系统已记录你的提交成果。"
            }
        }
        item.submissionStatus == HomeworkSubmissionStatus.CLOSED_UNSUBMITTED -> {
            "已关闭未提交：该作业未检测到提交记录，且当前通道已关闭。"
        }
        item.isOverdueUnsubmitted(nowMillis) -> {
            if (due != null && due < nowMillis) {
                "逾期未提交：截止时间（${formatDateTime(due)}）已过去 ${formatDurationHuman(nowMillis - due)}，且暂未检测到提交记录。"
            } else {
                "逾期未提交：平台标记为 ${item.displayStatusLabel(nowMillis)}，请注意是否仍支持补交。"
            }
        }
        else -> {
            if (due != null) {
                "待提交：距离截止时间（${formatDateTime(due)}）还有 ${formatDurationHuman(due - nowMillis)}。"
            } else {
                "待提交：暂未设置截止时间。"
            }
        }
    }
}

internal fun formatDurationHuman(millis: Long): String {
    val safeMillis = millis.coerceAtLeast(60_000L)
    val totalMinutes = safeMillis / 60_000L
    val hours = totalMinutes / 60L
    val days = hours / 24L
    return when {
        days >= 1L -> "$days 天"
        hours >= 1L -> "$hours 小时"
        else -> "$totalMinutes 分钟"
    }
}

internal fun formatDateTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DATE_TIME_FMT)

internal fun formatShortDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(SHORT_DATE_FMT)
