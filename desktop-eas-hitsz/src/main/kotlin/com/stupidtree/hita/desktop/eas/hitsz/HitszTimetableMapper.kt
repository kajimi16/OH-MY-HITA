package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportRequest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/**
 * 将深圳教务解析结果映射为宿主 `DesktopTimetableImporter` 标准化 DTO 与导入前预览模型。
 *
 * 所有 ID 均为基于学期/课程/排课时间生成的确定性 ID，保证重复 `UPSERT` 严格幂等去重。
 */
object HitszTimetableMapper {

    const val PROVIDER_ID = "com.stupidtree.hita.desktop.eas.hitsz"
    val DEFAULT_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val SUBJECT_PALETTE = intArrayOf(
        0xFF3F51B5.toInt(),
        0xFF00897B.toInt(),
        0xFF5C6BC0.toInt(),
        0xFF2E7D32.toInt(),
        0xFF0277BD.toInt(),
        0xFF6A1B9A.toInt(),
        0xFFEF6C00.toInt(),
        0xFFC62828.toInt(),
    )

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
        require(periods.isNotEmpty()) { "课时结构 periods 不能为空" }
        val startMonday = HitszEasClient.normalizeToMonday(termStartDateOverride ?: timetable.termStartDate)
        val timetableId = "hitsz-eas-${timetable.term.yearCode}-${timetable.term.termCode}"

        val subjectsByName = LinkedHashMap<String, SubjectDto>()
        val events = mutableListOf<EventDto>()

        for (course in timetable.courses) {
            val subject = subjectsByName.getOrPut(course.name) {
                val color = SUBJECT_PALETTE[subjectsByName.size % SUBJECT_PALETTE.size]
                SubjectDto(
                    id = stableUuid("$timetableId|subject|${course.name}"),
                    name = course.name,
                    timetableId = timetableId,
                    type = "COM_A",
                    code = course.code.ifBlank { null },
                    teacher = course.teacher,
                    createdAt = nowMillis,
                    color = color,
                )
            }

            val startPeriod = periodAt(periods, course.beginPeriod)
            val endPeriodIndex = (course.beginPeriod + course.durationPeriods - 1).coerceAtLeast(course.beginPeriod)
            val endPeriod = periodAt(periods, endPeriodIndex)

            for (week in course.weeks.filter { it > 0 }.distinct().sorted()) {
                val date = startMonday
                    .plusWeeks((week - 1).toLong())
                    .plusDays((course.dayOfWeek - 1).toLong())
                val fromMillis = date
                    .atTime(LocalTime.of(startPeriod.fromHour, startPeriod.fromMinute))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
                val toMillis = date
                    .atTime(LocalTime.of(endPeriod.toHour, endPeriod.toMinute))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()

                val eventSeed = "$timetableId|w$week|d${course.dayOfWeek}|p${course.beginPeriod}|l${course.durationPeriods}|${course.name}|${course.classroom.orEmpty()}"
                events += EventDto(
                    id = stableUuid(eventSeed),
                    type = "CLASS",
                    name = course.name,
                    place = course.classroom?.trim()?.takeIf { it.isNotEmpty() },
                    teacher = course.teacher?.trim()?.takeIf { it.isNotEmpty() },
                    subjectId = subject.id,
                    timetableId = timetableId,
                    from = fromMillis,
                    to = toMillis,
                    fromNumber = course.beginPeriod,
                    lastNumber = course.durationPeriods,
                    createdAt = nowMillis,
                    color = subject.color,
                )
            }
        }

        val sortedEvents = events.sortedWith(compareBy<EventDto> { it.from }.thenBy { it.id })
        val termStartMillis = startMonday.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMillis = sortedEvents.maxOfOrNull { it.to }
            ?: startMonday.plusWeeks(18).atTime(23, 59).atZone(zone).toInstant().toEpochMilli()

        val timetableDto = TimetableDto(
            id = timetableId,
            name = timetable.term.displayName,
            code = timetable.term.termKey,
            startTime = termStartMillis,
            endTime = maxOf(termStartMillis, endMillis),
            createdAt = nowMillis,
            periods = periods,
            providerId = PROVIDER_ID,
        )

        return DesktopTimetableImportRequest(
            snapshot = TimetableSnapshotDto(
                schemaVersion = 1,
                timetables = listOf(timetableDto),
            ),
            subjects = subjectsByName.values.toList(),
            events = sortedEvents,
            mode = mode,
            activateImported = activateImported,
        )
    }

    private fun periodAt(periods: List<TimePeriodDto>, oneBasedIndex: Int): TimePeriodDto {
        val clamped = (oneBasedIndex - 1).coerceIn(0, periods.lastIndex)
        return periods[clamped]
    }

    private fun stableUuid(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()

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
