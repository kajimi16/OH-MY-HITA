package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportRequest
import java.time.LocalDate
import java.time.ZoneId

/**
 * 将深圳教务解析结果映射为宿主 `DesktopTimetableImporter` 标准化 DTO 与导入前预览模型。
 *
 * 所有 ID 均为基于学期/课程/排课时间生成的确定性 ID，保证重复 `UPSERT` 严格幂等去重。
 */
object HitszTimetableMapper {

    const val PROVIDER_ID = HitszSnapshotMapper.PROVIDER_ID
    val DEFAULT_ZONE: ZoneId = HitszSnapshotMapper.DEFAULT_ZONE

    fun buildPreview(
        timetable: HitszTermTimetable,
        termStartDateOverride: LocalDate? = null,
    ): HitszTimetablePreview {
        val startDate = HitszEasClient.normalizeToMonday(termStartDateOverride ?: timetable.termStartDate)
        val uniqueNames = linkedSetOf<String>()
        var totalEvents = 0
        var minWeek = Int.MAX_VALUE
        var maxWeek = 0

        val coursePreviews = timetable.courses.map { entry ->
            uniqueNames += entry.name
            val validWeeks = entry.weeks.filter { it > 0 }.distinct().sorted()
            totalEvents += validWeeks.size
            if (validWeeks.isNotEmpty()) {
                minWeek = minOf(minWeek, validWeeks.first())
                maxWeek = maxOf(maxWeek, validWeeks.last())
            }
            val endPeriod = entry.beginPeriod + entry.durationPeriods - 1
            val periodLabel = if (entry.durationPeriods <= 1) {
                "第${entry.beginPeriod}节"
            } else {
                "第${entry.beginPeriod}-${endPeriod}节"
            }
            val weekLabel = formatWeeksRange(validWeeks)
            HitszCoursePreview(
                name = entry.name,
                code = entry.code,
                scheduleText = "${weekdayLabel(entry.dayOfWeek)} $periodLabel · $weekLabel",
                teacher = entry.teacher,
                classroom = entry.classroom,
                occurrenceCount = validWeeks.size,
            )
        }

        return HitszTimetablePreview(
            term = timetable.term,
            termStartDate = startDate,
            uniqueCourseCount = uniqueNames.size,
            totalEventCount = totalEvents,
            minWeek = if (minWeek == Int.MAX_VALUE) 0 else minWeek,
            maxWeek = maxWeek,
            courses = coursePreviews,
        )
    }

    fun toImportRequest(
        timetable: HitszTermTimetable,
        mode: DesktopTimetableImportMode = DesktopTimetableImportMode.UPSERT,
        termStartDateOverride: LocalDate? = null,
        periods: List<TimePeriodDto> = TimetableDefaults.periods(),
        zone: ZoneId = DEFAULT_ZONE,
        nowMillis: Long = System.currentTimeMillis(),
        activateImported: Boolean = true,
    ): DesktopTimetableImportRequest {
        val dto = HitszSnapshotMapper.toSnapshot(timetable, termStartDateOverride, periods, zone, nowMillis)
        return DesktopTimetableImportRequest(dto.snapshot, dto.subjects, dto.events, mode, activateImported)
    }

    internal fun weekdayLabel(dow: Int): String = when (dow) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> "周$dow"
    }

    internal fun formatWeeksRange(weeks: List<Int>): String {
        if (weeks.isEmpty()) return "未指定周次"
        val sorted = weeks.distinct().sorted()
        val ranges = mutableListOf<String>()
        var rangeStart = sorted.first()
        var prev = sorted.first()
        for (idx in 1 until sorted.size) {
            val cur = sorted[idx]
            if (cur == prev + 1) {
                prev = cur
            } else {
                ranges += if (rangeStart == prev) "$rangeStart" else "$rangeStart-$prev"
                rangeStart = cur
                prev = cur
            }
        }
        ranges += if (rangeStart == prev) "$rangeStart" else "$rangeStart-$prev"
        return "第${ranges.joinToString(",")}周"
    }
}
