package com.stupidtree.hita.desktop.eas.hitsz

import java.time.LocalDate

/** UI 预览用的单条课程摘要。 */
data class HitszCoursePreview(
    val name: String,
    val code: String,
    val scheduleText: String,
    val teacher: String?,
    val classroom: String?,
    val occurrenceCount: Int,
)

/** 导入前展示给用户的课表预览摘要。 */
data class HitszTimetablePreview(
    val term: HitszTerm,
    val termStartDate: LocalDate,
    val uniqueCourseCount: Int,
    val totalEventCount: Int,
    val minWeek: Int,
    val maxWeek: Int,
    val courses: List<HitszCoursePreview>,
)
