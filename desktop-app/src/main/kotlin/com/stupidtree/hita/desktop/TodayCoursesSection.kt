package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun TodayCoursesColumn(
    snapshot: TodayAgendaSnapshot,
    onJumpToTimetable: () -> Unit,
) {
    AgendaSectionHeader(
        title = "今日时间线",
        countLabel = "${snapshot.courses.size} 项",
        actionLabel = "打开课表",
        onAction = onJumpToTimetable,
    )
    if (snapshot.courses.isEmpty()) {
        DesktopEmptyState(
            icon = DesktopIcons.Clock,
            title = "今日暂无课程或日程",
            subtitle = "可在「学期课表」导入 .ics / .json，或点击新建日程添加安排。",
            actionLabel = "前往课表",
            onAction = onJumpToTimetable,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (course in snapshot.courses) {
                TodayCourseCard(
                    course = course,
                    onClick = onJumpToTimetable,
                )
            }
        }
    }
}

@Composable
private fun TodayCourseCard(
    course: TodayCourseItem,
    onClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val courseSwatch = courseColorFor(course.event.name, palette.isDark)
    val finished = course.status == TodayCourseStatus.FINISHED
    val ongoing = course.status == TodayCourseStatus.ONGOING
    val statusBarColor = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successDot
        TodayCourseStatus.UPCOMING -> courseSwatch.accentBar
        TodayCourseStatus.FINISHED -> palette.borderStrong
    }
    val statusBadgeText = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successText
        TodayCourseStatus.UPCOMING -> palette.infoText
        TodayCourseStatus.FINISHED -> palette.textMuted
    }
    val statusBadgeBg = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successBg
        TodayCourseStatus.UPCOMING -> palette.infoBg
        TodayCourseStatus.FINISHED -> palette.subtleSurface
    }
    val statusDotColor = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.successDot
        TodayCourseStatus.UPCOMING -> palette.infoDot
        TodayCourseStatus.FINISHED -> null
    }
    val cardBg = if (ongoing) courseSwatch.background else palette.card
    val cardBorder = if (ongoing) courseSwatch.border else palette.border

    DesktopCard(
        backgroundColor = cardBg,
        borderColor = cardBorder,
        padding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.width(86.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = course.timeRangeLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TabularNumeralStyle,
                    color = if (finished) palette.textMuted else palette.textPrimary,
                    maxLines = 1,
                )
                course.periodLabel?.let {
                    Text(it, fontSize = 11.sp, style = TabularNumeralStyle, color = palette.textMuted, maxLines = 1)
                }
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(
                        color = statusBarColor,
                        shape = RoundedCornerShape(999.dp),
                    ),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = course.event.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (finished) palette.textMuted else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    course.event.place?.takeIf { it.isNotBlank() }?.let { "@$it" },
                    course.event.teacher?.takeIf { it.isNotBlank() },
                    course.detailHint,
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        fontSize = 12.sp,
                        style = TabularNumeralStyle,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            DesktopBadge(
                text = course.statusLabel,
                accent = statusBadgeText,
                backgroundColor = statusBadgeBg,
                dotColor = statusDotColor,
            )
        }
    }
}

@Composable
internal fun CompactTodayCourseRow(
    course: TodayCourseItem,
    onClick: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val courseSwatch = courseColorFor(course.event.name, palette.isDark)
    val accent = when (course.status) {
        TodayCourseStatus.ONGOING -> palette.secondary
        TodayCourseStatus.UPCOMING -> courseSwatch.accentBar
        TodayCourseStatus.FINISHED -> palette.textMuted
    }
    val finished = course.status == TodayCourseStatus.FINISHED
    DesktopCard(
        backgroundColor = if (course.status == TodayCourseStatus.ONGOING) courseSwatch.background else palette.card,
        borderColor = if (course.status == TodayCourseStatus.ONGOING) courseSwatch.border else palette.border,
        padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(if (finished) palette.borderStrong else accent, RoundedCornerShape(999.dp)),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = course.event.name,
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (finished) palette.textMuted else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    DesktopBadge(text = course.statusLabel, accent = accent)
                }
                val meta = listOfNotNull(
                    course.timeRangeLabel,
                    course.periodLabel,
                    course.event.place?.takeIf { it.isNotBlank() },
                    course.detailHint,
                ).joinToString(" · ")
                Text(
                    text = meta,
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
