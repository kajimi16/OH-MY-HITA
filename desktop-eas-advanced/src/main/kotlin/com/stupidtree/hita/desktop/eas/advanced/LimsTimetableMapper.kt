package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportRequest
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/**
 * 将实验中心 LIMS 课表映射为宿主 `DesktopTimetableImportRequest`，以及将考试安排映射为 `DesktopAgendaItem`。
 */
object LimsTimetableMapper {

    val DEFAULT_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val LAB_PALETTE = intArrayOf(
        0xFF00897B.toInt(),
        0xFF0277BD.toInt(),
        0xFF5C6BC0.toInt(),
        0xFFEF6C00.toInt(),
        0xFF6A1B9A.toInt(),
        0xFF2E7D32.toInt(),
    )

    fun normalizeToMonday(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /**
     * 解析 LIMS 周次表达式（支持 `"11"`、`"3,5,7-9"`、`"10-17"` 及全角逗号/横杠，有效范围 `1..33`）。
     */
    fun parseWeeksExpression(raw: String): List<Int> {
        val normalized = raw
            .replace('，', ',')
            .replace('、', ',')
            .replace('；', ',')
            .replace('－', '-')
            .replace('—', '-')
            .replace('–', '-')
            .replace('～', '-')
            .replace('~', '-')
            .replace("第", "")
            .replace("周", "")
            .trim()
        if (normalized.isEmpty()) return emptyList()
        val out = sortedSetOf<Int>()
        for (part in normalized.split(',')) {
            val token = part.trim()
            if (token.isEmpty()) continue
            val dashIdx = token.indexOf('-')
            if (dashIdx > 0) {
                val start = token.substring(0, dashIdx).trim().toIntOrNull()
                val end = token.substring(dashIdx + 1).trim().toIntOrNull()
                if (start != null && end != null && start in 1..33 && end in start..33) {
                    for (w in start..end) out += w
                }
            } else {
                val single = token.toIntOrNull()
                if (single != null && single in 1..33) {
                    out += single
                }
            }
        }
        return out.toList()
    }

    fun toImportRequest(
        termInfo: LimsTermInfo?,
        sessions: List<LimsLabSession>,
        termStartDate: LocalDate,
        mode: DesktopTimetableImportMode = DesktopTimetableImportMode.UPSERT,
        periods: List<TimePeriodDto> = TimetableDefaults.periods(),
        zone: ZoneId = DEFAULT_ZONE,
        nowMillis: Long = System.currentTimeMillis(),
        activateImported: Boolean = false,
        targetTimetableIdOverride: String? = null,
    ): DesktopTimetableImportRequest {
        require(periods.isNotEmpty()) { "课时结构 periods 不能为空" }
        val startMonday = normalizeToMonday(termStartDate)
        val rawTermId = termInfo?.termId?.trim()?.takeIf { it.isNotEmpty() } ?: "default"
        val safeTermSlug = rawTermId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val timetableId = targetTimetableIdOverride?.takeIf { it.isNotBlank() } ?: "hitsz-lims-$safeTermSlug"
        val termDisplay = termInfo?.termName?.trim()?.takeIf { it.isNotEmpty() } ?: rawTermId

        val subjectsByName = LinkedHashMap<String, SubjectDto>()
        val events = mutableListOf<EventDto>()
        val seenEventKeys = HashSet<String>()

        for (session in sessions) {
            val subject = subjectsByName.getOrPut(session.courseName) {
                val color = LAB_PALETTE[subjectsByName.size % LAB_PALETTE.size]
                SubjectDto(
                    id = stableUuid("$timetableId|lims-subject|${session.courseName}"),
                    name = session.courseName,
                    timetableId = timetableId,
                    type = "COM_A",
                    code = extractCourseCode(session.classCode),
                    school = session.department.ifBlank { null },
                    teacher = session.teacher.ifBlank { null },
                    createdAt = nowMillis,
                    color = color,
                )
            }

            val begin = session.beginPeriod.coerceIn(1, periods.size)
            val end = session.endPeriod.coerceIn(begin, periods.size)
            val duration = (end - begin + 1).coerceAtLeast(1)
            val startPeriod = periods[begin - 1]
            val endPeriod = periods[end - 1]

            for (week in session.weeks.filter { it in 1..33 }.distinct().sorted()) {
                val dedupKey = "${session.classCode}|$week|${session.dayOfWeek}|$begin"
                if (!seenEventKeys.add(dedupKey)) continue

                val date = startMonday
                    .plusWeeks((week - 1).toLong())
                    .plusDays((session.dayOfWeek - 1).toLong())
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

                events += EventDto(
                    id = stableUuid("lims|$timetableId|$dedupKey|${session.room}"),
                    type = "CLASS",
                    name = session.courseName,
                    place = session.room.trim().takeIf { it.isNotEmpty() && it != "-" },
                    teacher = session.teacher.trim().takeIf { it.isNotEmpty() && it != "-" },
                    subjectId = subject.id,
                    timetableId = timetableId,
                    from = fromMillis,
                    to = toMillis,
                    fromNumber = begin,
                    lastNumber = duration,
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
            name = "实验课表 · $termDisplay",
            code = "lims-$safeTermSlug",
            startTime = termStartMillis,
            endTime = maxOf(termStartMillis, endMillis),
            createdAt = nowMillis,
            periods = periods,
            providerId = EasAdvancedDesktopPlugin.PLUGIN_ID,
        )

        return DesktopTimetableImportRequest(
            snapshot = TimetableSnapshotDto(schemaVersion = 1, timetables = listOf(timetableDto)),
            subjects = subjectsByName.values.toList(),
            events = sortedEvents,
            mode = mode,
            activateImported = activateImported,
        )
    }

    fun toExamAgendaItems(
        exams: List<EasExamItem>,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = DEFAULT_ZONE,
    ): List<DesktopAgendaItem> {
        val out = mutableListOf<DesktopAgendaItem>()
        for (exam in exams) {
            val date = runCatching { LocalDate.parse(exam.examDate.trim()) }.getOrNull() ?: continue
            val (startTime, endTime) = parseTimeRange(exam.timeRange)
            val startMillis = date.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
            val endMillis = date.atTime(endTime).atZone(zone).toInstant().toEpochMilli()
            val seatPart = exam.seatNumber.trim().takeIf { it.isNotEmpty() }?.let { "座位 $it" }
            val placePart = listOfNotNull(
                exam.building.trim().takeIf { it.isNotEmpty() },
                exam.classroom.trim().takeIf { it.isNotEmpty() },
            ).distinct().joinToString(" ")
                .takeIf { it.isNotEmpty() }
            val subtitle = listOfNotNull(
                seatPart,
                placePart,
                exam.timeRange.trim().takeIf { it.isNotEmpty() },
                exam.periodName.trim().takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
            val status = if (endMillis < nowMillis) DesktopAgendaStatus.DONE else DesktopAgendaStatus.PENDING
            out += DesktopAgendaItem(
                id = "eas.exam.${exam.id}",
                title = "考试：${exam.courseName}",
                subtitle = subtitle.ifBlank { null },
                dueMillis = startMillis,
                sourceLabel = "教务考试",
                status = status,
                actionUrl = "${HitszEasPolicy.DIRECT_BASE_URL}/authentication/main",
            )
        }
        return out.sortedWith(compareBy<DesktopAgendaItem> { it.dueMillis }.thenBy { it.id })
    }

    internal fun parseTimeRange(raw: String): Pair<LocalTime, LocalTime> {
        val match = Regex("(\\d{1,2}:\\d{2})\\s*[-~～至]+\\s*(\\d{1,2}:\\d{2})").find(raw)
        if (match != null) {
            val start = parseLocalTime(match.groupValues[1])
            val end = parseLocalTime(match.groupValues[2])
            if (start != null && end != null) {
                return start to (if (end.isBefore(start)) start.plusHours(2) else end)
            }
        }
        val single = Regex("(\\d{1,2}:\\d{2})").find(raw)?.let { parseLocalTime(it.groupValues[1]) }
        val start = single ?: LocalTime.of(9, 0)
        return start to start.plusHours(2)
    }

    private fun parseLocalTime(text: String): LocalTime? {
        val parts = text.split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val m = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        return LocalTime.of(h, m)
    }

    private fun extractCourseCode(classCode: String): String? {
        val parts = classCode.split('-').map { it.trim() }.filter { it.isNotEmpty() }
        // 形如 2025-2026-2-EE1001-01
        return if (parts.size >= 4) parts[3] else null
    }

    private fun stableUuid(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
}
