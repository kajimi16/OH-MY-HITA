package com.stupidtree.hitax.ui.eas.exam

import com.stupidtree.hitax.data.model.eas.ExamItem
import com.stupidtree.hitax.data.model.timetable.EventItem
import java.sql.Timestamp
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal data class ExamImportBatchPlan(
    val totalCount: Int,
    val toInsert: List<EventItem>,
    val duplicateCount: Int,
    val invalidCount: Int,
) {
    val skippedCount: Int get() = duplicateCount + invalidCount
}

internal object ExamSupport {

    fun shouldShowExamType(exam: ExamItem): Boolean {
        val examType = exam.examType.orEmpty().trim()
        val campusName = exam.campusName.orEmpty()
        return when {
            campusName.contains("本部") -> examType.isNotEmpty()
            examType.isNotEmpty() && examType != "期末" -> true
            else -> false
        }
    }

    fun formatDateAndTime(exam: ExamItem): String =
        buildString {
            append(exam.examDate.orEmpty().trim())
            exam.examTime?.trim()?.takeIf { it.isNotEmpty() }?.let {
                if (isNotEmpty()) append(' ')
                append(it)
            }
        }

    fun parseExamDateTimeRange(
        examDate: String?,
        examTime: String?,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Pair<Long, Long>? {
        val date = examDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val range = examTime?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = range.split("-")
        if (parts.size != 2) return null

        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { this.timeZone = timeZone }
        val timeFormat = SimpleDateFormat("HH:mm", Locale.ROOT).apply { this.timeZone = timeZone }
        val parsedDate = parseStrict(dateFormat, date) ?: return null
        val parsedStart = parseStrict(timeFormat, parts[0].trim()) ?: return null
        val parsedEnd = parseStrict(timeFormat, parts[1].trim()) ?: return null
        if (!parsedEnd.after(parsedStart)) return null

        val startClock = Calendar.getInstance(timeZone).apply { time = parsedStart }
        val endClock = Calendar.getInstance(timeZone).apply { time = parsedEnd }
        val start = Calendar.getInstance(timeZone).apply {
            time = parsedDate
            set(Calendar.HOUR_OF_DAY, startClock.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, startClock.get(Calendar.MINUTE))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = Calendar.getInstance(timeZone).apply {
            time = parsedDate
            set(Calendar.HOUR_OF_DAY, endClock.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, endClock.get(Calendar.MINUTE))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return start to end
    }

    fun toExamEventItem(
        exam: ExamItem,
        timetableId: String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): EventItem? {
        val (start, end) = parseExamDateTimeRange(exam.examDate, exam.examTime, timeZone) ?: return null
        return EventItem().apply {
            type = EventItem.TYPE.EXAM
            name = "[考试] ${normalizeExamName(exam.courseName).ifBlank { "考试" }}"
            place = exam.examLocation.orEmpty().trim()
            teacher = ""
            subjectId = ""
            this.timetableId = timetableId
            from = Timestamp(start)
            to = Timestamp(end)
            fromNumber = 0
            lastNumber = 0
        }
    }

    fun identityKey(event: EventItem): String = listOf(
        normalizeExamName(event.name),
        normalizeText(event.place),
        event.from.time.toString(),
        event.to.time.toString(),
    ).joinToString("|")

    fun planImport(
        exams: List<ExamItem>,
        timetableId: String,
        existingEvents: List<EventItem>,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): ExamImportBatchPlan {
        val existingKeys = existingEvents
            .filter { it.type == EventItem.TYPE.EXAM && it.timetableId == timetableId }
            .mapTo(mutableSetOf(), ::identityKey)
        val toInsert = mutableListOf<EventItem>()
        var duplicates = 0
        var invalid = 0
        for (exam in exams) {
            val event = toExamEventItem(exam, timetableId, timeZone)
            if (event == null) {
                invalid++
                continue
            }
            if (!existingKeys.add(identityKey(event))) {
                duplicates++
                continue
            }
            toInsert += event
        }
        return ExamImportBatchPlan(
            totalCount = exams.size,
            toInsert = toInsert,
            duplicateCount = duplicates,
            invalidCount = invalid,
        )
    }

    private fun parseStrict(format: SimpleDateFormat, value: String): Date? {
        format.isLenient = false
        val pos = ParsePosition(0)
        return format.parse(value, pos)?.takeIf { pos.index == value.length }
    }

    private fun normalizeExamName(name: String?): String =
        normalizeText(name)
            .removePrefix("[考试]")
            .removePrefix("【考试】")
            .trim()

    private fun normalizeText(value: String?): String =
        value.orEmpty().replace(Regex("\\s+"), " ").trim()
}
