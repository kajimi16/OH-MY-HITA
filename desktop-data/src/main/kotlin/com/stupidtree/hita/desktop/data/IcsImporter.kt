package com.stupidtree.hita.desktop.data

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.IcsImportResultDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hitax.data.model.timetable.TimetableIcsCodec
import java.nio.file.Files
import java.nio.file.Path
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/** ICS 输入无法解析或包含不支持的能力；不静默跳过事件。 */
class IcsImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** ICS 导入的完整产物：快照、科目、事件与服务层结果 DTO。 */
data class IcsImportOutcome(
    val bundle: TimetableBundle,
    val result: IcsImportResultDto,
)

/**
 * 桌面侧 VCALENDAR/VEVENT 导入器（兼容标准 ICS、旧版 HITA Android 导出与 schema v2 扩展属性）。
 */
class IcsImporter {

    fun import(
        text: String,
        timetableId: String,
        timetableName: String? = null,
    ): IcsImportOutcome = importInternal(
        text = text,
        requestedTimetableId = timetableId,
        fallbackTimetableId = null,
        requestedTimetableName = timetableName,
        fallbackTimetableName = null,
    )

    fun import(
        path: Path,
        timetableId: String,
        timetableName: String? = null,
    ): IcsImportOutcome {
        val text = readIcsFile(path)
        val fileBaseName = fileBaseName(path)
        return importInternal(
            text = text,
            requestedTimetableId = timetableId,
            fallbackTimetableId = null,
            requestedTimetableName = timetableName,
            fallbackTimetableName = fileBaseName,
        )
    }

    /**
     * 读取 ICS 文件并优先采用文件自身携带的 `X-HITA-TIMETABLE-ID` / `X-HITA-TIMETABLE-NAME` 元数据；
     * 缺失时回退到调用方提供的 [fallbackTimetableId] 与文件名。
     */
    fun importWithDetectedMeta(
        path: Path,
        fallbackTimetableId: String,
        timetableName: String? = null,
    ): IcsImportOutcome {
        val text = readIcsFile(path)
        val fileBaseName = fileBaseName(path)
        return importInternal(
            text = text,
            requestedTimetableId = null,
            fallbackTimetableId = fallbackTimetableId,
            requestedTimetableName = timetableName,
            fallbackTimetableName = fileBaseName,
        )
    }

    private fun readIcsFile(path: Path): String = try {
        Files.readString(path)
    } catch (e: Exception) {
        throw IcsImportException("无法读取 ICS 文件：${path.toAbsolutePath()}", e)
    }

    private fun fileBaseName(path: Path): String? =
        path.fileName?.toString()?.replace(Regex("\\.ics$", RegexOption.IGNORE_CASE), "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun importInternal(
        text: String,
        requestedTimetableId: String?,
        fallbackTimetableId: String?,
        requestedTimetableName: String?,
        fallbackTimetableName: String?,
    ): IcsImportOutcome {
        if (requestedTimetableId != null && requestedTimetableId.isBlank()) {
            throw IcsImportException("timetableId 不能为空")
        }
        if (requestedTimetableId == null && fallbackTimetableId.isNullOrBlank()) {
            throw IcsImportException("timetableId 不能为空")
        }
        val parsed = parseCalendar(text)
        if (parsed.events.isEmpty()) throw IcsImportException("VCALENDAR 中没有 VEVENT")
        val resolvedId = requestedTimetableId?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.calendarMeta.timetableId
            ?: fallbackTimetableId!!
        val resolvedName = requestedTimetableName?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.calendarMeta.timetableName
            ?: fallbackTimetableName
            ?: "ICS导入"
        return build(resolvedId, resolvedName, parsed.events, parsed.calendarMeta.separateLocation)
    }

    private fun build(
        timetableId: String,
        timetableName: String,
        rawEvents: List<RawEvent>,
        separateLocation: Boolean,
    ): IcsImportOutcome {
        val sorted = rawEvents.sortedWith(compareBy<RawEvent> { it.start }.thenBy { it.end })
        val subjects = LinkedHashMap<String, SubjectDto>()
        val seenUids = HashSet<String>()
        val seenCanonicalKeys = HashSet<String>()
        val periods = TimetableDefaults.periods()
        val events = mutableListOf<EventDto>()

        for ((index, input) in sorted.withIndex()) {
            // 新版 OH-MY-HITA 的 LOCATION 是标准地址字段，教师单独保存；旧版仍需拆分。
            val (place, teacher) = if (separateLocation) {
                TimetableIcsCodec.sanitizeField(input.location) to TimetableIcsCodec.sanitizeField(input.teacher)
            } else {
                TimetableIcsCodec.parseLegacyLocation(input.location, input.teacher)
            }
            val raw = input.copy(location = place, teacher = teacher)
            val uid = raw.uid?.takeIf { it.isNotBlank() }
            val canonicalKey = TimetableIcsCodec.canonicalEventKey(
                fromMillis = raw.start,
                toMillis = raw.end,
                name = raw.summary,
                place = raw.location,
                teacher = raw.teacher,
            )
            if (uid != null && !seenUids.add(uid)) continue
            if (!seenCanonicalKeys.add(canonicalKey)) continue

            val subjectKeyName = raw.subjectName?.takeIf { it.isNotBlank() } ?: raw.summary
            val subject = subjects.getOrPut(subjectKeyName) {
                SubjectDto(
                    id = stableId("$timetableId|subject|$subjectKeyName"),
                    name = subjectKeyName,
                    timetableId = timetableId,
                    type = "COM_A",
                    teacher = raw.teacher,
                    createdAt = 0,
                    color = 0,
                )
            }
            val id = uid ?: stableId(
                "$timetableId|$index|${raw.start}|${raw.end}|${raw.summary}|${raw.location.orEmpty()}",
            )
            val fallbackPeriods = periodNumbers(raw.start, raw.end)
            val fromNumber = raw.fromNumber?.takeIf { it in 1..periods.size } ?: fallbackPeriods.first
            val lastNumber = raw.lastNumber?.takeIf { it in 1..periods.size } ?: fallbackPeriods.second

            events += EventDto(
                id = id,
                type = raw.type,
                name = raw.summary,
                place = raw.location,
                teacher = raw.teacher,
                subjectId = subject.id,
                timetableId = timetableId,
                from = raw.start,
                to = raw.end,
                fromNumber = fromNumber,
                lastNumber = lastNumber,
                createdAt = 0,
                color = 0,
            )
        }

        val timetable = TimetableDto(
            id = timetableId,
            name = timetableName,
            startTime = events.minOf { it.from },
            endTime = events.maxOf { it.to },
            createdAt = 0,
            periods = periods,
            providerId = "ics",
        )
        val bundle = TimetableBundle(
            snapshot = TimetableSnapshotDto(
                schemaVersion = 1,
                timetables = listOf(timetable),
            ),
            subjects = subjects.values.toList(),
            events = events,
        )
        return IcsImportOutcome(
            bundle = bundle,
            result = IcsImportResultDto(
                timetableId = timetableId,
                timetableName = timetableName,
                importedCount = events.size,
            ),
        )
    }

    private fun parseCalendar(text: String): ParsedCalendar {
        val lines = unfold(text)
        var sawCalendar = false
        var inCalendar = false
        var inEvent = false
        var inAlarm = false
        var inTimeZone = false
        val calendarProperties = mutableListOf<Property>()
        var eventProperties = mutableListOf<Property>()
        val result = mutableListOf<RawEvent>()

        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            if (line.isEmpty()) continue
            when {
                line.equals("BEGIN:VCALENDAR", ignoreCase = true) -> {
                    sawCalendar = true
                    inCalendar = true
                }
                line.equals("END:VCALENDAR", ignoreCase = true) -> inCalendar = false
                line.equals("BEGIN:VTIMEZONE", ignoreCase = true) -> {
                    if (!inCalendar) throw IcsImportException("VTIMEZONE 不在 VCALENDAR 内")
                    inTimeZone = true
                }
                line.equals("END:VTIMEZONE", ignoreCase = true) -> inTimeZone = false
                inTimeZone -> Unit
                line.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    if (!inCalendar) throw IcsImportException("VEVENT 不在 VCALENDAR 内")
                    if (inEvent) throw IcsImportException("嵌套 VEVENT 不受支持")
                    inEvent = true
                    eventProperties = mutableListOf()
                }
                line.equals("END:VEVENT", ignoreCase = true) -> {
                    if (!inEvent) throw IcsImportException("多余的 END:VEVENT")
                    result += parseEvent(eventProperties)
                    inEvent = false
                }
                inEvent && line.equals("BEGIN:VALARM", ignoreCase = true) -> inAlarm = true
                inEvent && line.equals("END:VALARM", ignoreCase = true) -> inAlarm = false
                inEvent && inAlarm -> Unit
                inEvent && line.startsWith("BEGIN:", ignoreCase = true) ->
                    throw IcsImportException("不支持的 VEVENT 子组件：$line")
                inEvent -> eventProperties += parseProperty(line)
                line.startsWith("BEGIN:", ignoreCase = true) &&
                    !line.equals("BEGIN:VCALENDAR", ignoreCase = true) -> {
                    throw IcsImportException("不支持的 VCALENDAR 组件：$line")
                }
                inCalendar && line.contains(':') -> calendarProperties += parseProperty(line)
            }
        }
        if (!sawCalendar) throw IcsImportException("缺少 BEGIN:VCALENDAR")
        if (inEvent) throw IcsImportException("VEVENT 未闭合")
        return ParsedCalendar(
            calendarMeta = parseCalendarMeta(calendarProperties),
            events = result,
        )
    }

    private fun parseCalendarMeta(properties: List<Property>): CalendarMeta {
        val id = TimetableIcsCodec.sanitizeField(
            properties.firstOrNull { it.name == "X-HITA-TIMETABLE-ID" }?.value?.let(::unescape),
        )
        val name = TimetableIcsCodec.sanitizeField(
            (properties.firstOrNull { it.name == "X-HITA-TIMETABLE-NAME" }
                ?: properties.firstOrNull { it.name == "X-WR-CALNAME" })?.value?.let(::unescape),
        )
        val schema = properties.firstOrNull { it.name == "X-HITA-SCHEMA" }?.value?.trim()?.toIntOrNull()
        return CalendarMeta(timetableId = id, timetableName = name, separateLocation = schema == TimetableIcsCodec.SCHEMA_VERSION)
    }

    private fun parseEvent(properties: List<Property>): RawEvent {
        if (properties.any { it.name == "RRULE" || it.name == "RECURRENCE-ID" }) {
            throw IcsImportException("不支持 RRULE/RECURRENCE-ID 重复事件")
        }
        val startProp = properties.firstOrNull { it.name == "DTSTART" }
            ?: throw IcsImportException("VEVENT 缺少 DTSTART")
        val endProp = properties.firstOrNull { it.name == "DTEND" }
            ?: throw IcsImportException("VEVENT 缺少 DTEND")
        val start = parseEpoch(startProp)
        val end = parseEpoch(endProp)
        if (end < start) throw IcsImportException("VEVENT 的 DTEND 早于 DTSTART")

        val summary = unescape(
            properties.firstOrNull { it.name == "SUMMARY" }?.value.orEmpty(),
        ).trim().ifEmpty { "未命名事件" }

        val rawLocation = properties.firstOrNull { it.name == "LOCATION" }?.value?.let(::unescape)
        val explicitTeacher = properties.firstOrNull { it.name == "X-HITA-TEACHER" }?.value?.let(::unescape)
            ?: properties.firstOrNull { it.name == "DESCRIPTION" }?.value?.let(::unescape)
                ?.let(::extractTeacherFromDescription)

        val uid = TimetableIcsCodec.sanitizeField(
            properties.firstOrNull { it.name == "UID" }?.value,
        )
        val type = properties.firstOrNull { it.name == "X-HITA-TYPE" }?.value?.trim()?.uppercase()
            ?.takeIf { it in ALLOWED_EVENT_TYPES }
            ?: "CLASS"
        val subjectName = TimetableIcsCodec.sanitizeField(
            properties.firstOrNull { it.name == "X-HITA-SUBJECT" }?.value?.let(::unescape),
        )
        val fromNumber = properties.firstOrNull { it.name == "X-HITA-FROM-NUMBER" }?.value?.trim()?.toIntOrNull()
        val lastNumber = properties.firstOrNull { it.name == "X-HITA-LAST-NUMBER" }?.value?.trim()?.toIntOrNull()

        return RawEvent(
            start = start,
            end = end,
            summary = summary,
            location = rawLocation,
            teacher = explicitTeacher,
            uid = uid,
            type = type,
            subjectName = subjectName,
            fromNumber = fromNumber,
            lastNumber = lastNumber,
        )
    }

    private fun extractTeacherFromDescription(description: String): String? {
        val trimmed = description.trim()
        if (!trimmed.startsWith("教师：")) return null
        return TimetableIcsCodec.sanitizeField(trimmed.removePrefix("教师："))
    }

    private fun parseEpoch(property: Property): Long {
        val value = property.value.trim()
        val valueType = property.params["VALUE"]?.uppercase()
        if (valueType == "DATE" || DATE_ONLY.matches(value)) {
            throw IcsImportException("不支持 DATE-only 时间：${property.name}=$value")
        }
        if (value.endsWith("Z", ignoreCase = true)) {
            val local = parseLocal(value.dropLast(1), property.name)
            return local.toInstant(ZoneOffset.UTC).toEpochMilli()
        }
        val zone = property.params["TZID"]?.let(::resolveZone) ?: ZoneId.systemDefault()
        return parseLocal(value, property.name).atZone(zone).toInstant().toEpochMilli()
    }

    private fun parseLocal(value: String, property: String): LocalDateTime = try {
        LocalDateTime.parse(value, DATE_TIME_FORMAT)
    } catch (e: DateTimeException) {
        throw IcsImportException(
            "不支持的 $property 时间格式：$value（期望 YYYYMMDDTHHMMSS）",
            e,
        )
    }

    private fun resolveZone(raw: String): ZoneId {
        val id = raw.trim().removeSurrounding("\"")
        return try {
            ZoneId.of(id)
        } catch (e: DateTimeException) {
            throw IcsImportException("无法识别 TZID：$raw", e)
        }
    }

    private fun periodNumbers(start: Long, end: Long): Pair<Int, Int> {
        val zone = ZoneId.systemDefault()
        val startMinute = minuteOfDay(Instant.ofEpochMilli(start).atZone(zone).toLocalTime())
        val endMinute = minuteOfDay(Instant.ofEpochMilli(end).atZone(zone).toLocalTime())
        val periods = TimetableDefaults.periods()
        fun indexFor(minute: Int): Int {
            val containing = periods.indexOfFirst {
                it.fromHour * 60 + it.fromMinute <= minute &&
                    minute <= it.toHour * 60 + it.toMinute
            }
            if (containing >= 0) return containing
            val next = periods.indexOfFirst {
                it.fromHour * 60 + it.fromMinute >= minute
            }
            return if (next >= 0) next else periods.lastIndex
        }
        val from = indexFor(startMinute)
        val to = maxOf(from, indexFor(endMinute))
        return (from + 1) to (to - from + 1)
    }

    private fun minuteOfDay(time: java.time.LocalTime): Int = time.hour * 60 + time.minute

    private fun unfold(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val lines = mutableListOf<String>()
        normalized.split('\n').forEach { line ->
            if ((line.startsWith(" ") || line.startsWith("\t")) && lines.isNotEmpty()) {
                lines[lines.lastIndex] = lines.last() + line.substring(1)
            } else {
                lines += line
            }
        }
        return lines
    }

    private fun parseProperty(line: String): Property {
        val colon = line.indexOf(':')
        if (colon <= 0) throw IcsImportException("非法的内容行：$line")
        val left = line.substring(0, colon)
        val value = line.substring(colon + 1)
        val parts = left.split(';')
        val name = parts.first().trim().uppercase()
        if (name.isEmpty()) throw IcsImportException("缺少属性名：$line")
        val params = parts.drop(1).mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) null else part.substring(0, eq).trim().uppercase() to
                part.substring(eq + 1).trim().removeSurrounding("\"")
        }.toMap()
        return Property(name, params, value)
    }

    private fun unescape(value: String): String = TimetableIcsCodec.unescapeText(value)

    private fun stableId(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()

    private data class CalendarMeta(
        val timetableId: String?,
        val timetableName: String?,
        val separateLocation: Boolean,
    )

    private data class ParsedCalendar(
        val calendarMeta: CalendarMeta,
        val events: List<RawEvent>,
    )

    private data class RawEvent(
        val start: Long,
        val end: Long,
        val summary: String,
        val location: String?,
        val teacher: String?,
        val uid: String?,
        val type: String,
        val subjectName: String?,
        val fromNumber: Int?,
        val lastNumber: Int?,
    )

    private data class Property(
        val name: String,
        val params: Map<String, String>,
        val value: String,
    )

    private companion object {
        val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
        val DATE_ONLY = Regex("^\\d{8}$")
        val ALLOWED_EVENT_TYPES = setOf("CLASS", "EXAM", "OTHER", "TAG")
    }
}
