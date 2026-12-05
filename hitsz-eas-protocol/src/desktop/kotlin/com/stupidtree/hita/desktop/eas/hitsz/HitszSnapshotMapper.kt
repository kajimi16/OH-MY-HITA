package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

data class HitszSnapshot(
    val snapshot: TimetableSnapshotDto,
    val subjects: List<SubjectDto>,
    val events: List<EventDto>,
)

/** Convert the pure JVM EAS result to standard host DTOs without Compose or the desktop host. */
object HitszSnapshotMapper {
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

    fun toSnapshot(
        timetable: HitszTermTimetable,
        termStartDateOverride: LocalDate? = null,
        periods: List<TimePeriodDto> = TimetableDefaults.periods(),
        zone: ZoneId = DEFAULT_ZONE,
        nowMillis: Long = System.currentTimeMillis(),
    ): HitszSnapshot {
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

        return HitszSnapshot(
            snapshot = TimetableSnapshotDto(
                schemaVersion = 1,
                timetables = listOf(timetableDto),
            ),
            subjects = subjectsByName.values.toList(),
            events = sortedEvents,
        )
    }

    private fun periodAt(periods: List<TimePeriodDto>, oneBasedIndex: Int): TimePeriodDto {
        val clamped = (oneBasedIndex - 1).coerceIn(0, periods.lastIndex)
        return periods[clamped]
    }

    private fun stableUuid(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()

}
