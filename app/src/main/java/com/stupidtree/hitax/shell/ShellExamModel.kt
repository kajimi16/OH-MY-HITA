package com.stupidtree.hitax.shell

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.stupidtree.hitax.data.model.eas.ExamItem
import com.stupidtree.hitax.data.model.eas.TermItem
import com.stupidtree.hitax.data.model.timetable.EventItem
import java.sql.Timestamp
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal enum class ShellExamType(val label: String) {
    ALL("全部"),
    MIDTERM("期中"),
    FINAL("期末"),
}

internal data class ShellExamDisplay(
    val item: ExamItem,
    val isMemo: Boolean,
)

internal data class ShellExamImportPlan(
    val totalCount: Int,
    val toInsert: List<EventItem>,
    val duplicateCount: Int,
    val invalidCount: Int,
) {
    val skippedCount: Int get() = duplicateCount + invalidCount
}

internal object ShellExamModel {

    private val gson = Gson()
    private val memoListType = object : TypeToken<List<ExamItem>>() {}.type

    fun serializeMemos(memos: List<ExamItem>): String = gson.toJson(memos)

    fun deserializeMemos(raw: String?): MutableList<ExamItem> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return mutableListOf()
        return runCatching {
            val parsed: List<ExamItem>? = gson.fromJson(text, memoListType)
            parsed?.toMutableList() ?: mutableListOf()
        }.getOrElse { mutableListOf() }
    }

    fun mergeAndFilter(
        remoteExams: List<ExamItem>,
        memos: List<ExamItem>,
        term: TermItem?,
        examType: ShellExamType,
    ): List<ShellExamDisplay> {
        val combined = buildList {
            remoteExams.forEach { add(ShellExamDisplay(it, isMemo = false)) }
            memos.forEach { add(ShellExamDisplay(it, isMemo = true)) }
        }
        return combined.filter { entry ->
            matchTerm(entry.item, term) && matchType(entry.item.examType, examType)
        }
    }

    fun matchTerm(item: ExamItem, term: TermItem?): Boolean {
        if (term == null) return true
        val raw = (item.termName ?: "").trim()
        if (raw.isBlank()) {
            val examDate = (item.examDate ?: "").trim()
            val year = Regex("(\\d{4})").find(examDate)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (year != null) {
                val years = Regex("(\\d{4})")
                    .findAll(term.yearCode)
                    .mapNotNull { it.value.toIntOrNull() }
                    .toList()
                if (years.isNotEmpty()) {
                    val min = years.minOrNull() ?: year
                    val max = years.maxOrNull() ?: year
                    return year in min..max
                }
            }
            return true
        }
        val compact = raw.replace("\\s".toRegex(), "")
        val targetName = term.name.replace("\\s".toRegex(), "")
        if (compact == targetName) return true
        val code = term.getCode().replace("\\s".toRegex(), "")
        if (compact == code) return true
        val yearName = term.yearName.replace("\\s".toRegex(), "")
        val termName = term.termName.replace("\\s".toRegex(), "")
        return yearName.isNotBlank() && compact.contains(yearName) && compact.contains(termName)
    }

    fun matchType(examType: String?, type: ShellExamType): Boolean {
        if (type == ShellExamType.ALL) return true
        val raw = (examType ?: "").trim()
        if (raw.isBlank()) return true
        return when (type) {
            ShellExamType.MIDTERM -> raw.contains("期中")
            ShellExamType.FINAL -> raw.contains("期末")
            ShellExamType.ALL -> true
        }
    }

    fun shouldShowExamType(exam: ExamItem): Boolean {
        val examType = exam.examType.orEmpty().trim()
        val campusName = exam.campusName.orEmpty()
        return when {
            campusName.contains("本部") -> examType.isNotEmpty()
            examType.isNotEmpty() && examType != "期末" -> true
            else -> false
        }
    }

    fun formatDateAndTime(exam: ExamItem): String = buildString {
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
    ): ShellExamImportPlan {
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
        return ShellExamImportPlan(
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

internal class ShellExamMemoStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun load(): List<ExamItem> = ShellExamModel.deserializeMemos(prefs.getString(KEY_MEMOS, null))

    fun save(memos: List<ExamItem>) {
        prefs.edit().putString(KEY_MEMOS, ShellExamModel.serializeMemos(memos)).apply()
    }

    fun upsert(item: ExamItem): List<ExamItem> {
        val current = ShellExamModel.deserializeMemos(prefs.getString(KEY_MEMOS, null))
        val idx = current.indexOfFirst { it.memoId == item.memoId }
        if (idx >= 0) current[idx] = item else current.add(item)
        save(current)
        return current
    }

    fun delete(memoId: String): List<ExamItem> {
        val updated = ShellExamModel.deserializeMemos(prefs.getString(KEY_MEMOS, null))
            .filterNot { it.memoId == memoId }
        save(updated)
        return updated
    }

    companion object {
        private const val PREF_NAME = "shell_exam_memo"
        private const val KEY_MEMOS = "shell_exam_memo_list"
    }
}
