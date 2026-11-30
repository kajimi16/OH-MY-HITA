package com.stupidtree.hita.desktop.data

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.IcsImportResultDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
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
 * 最小 VCALENDAR/VEVENT 导入器。
 *
 * 支持：
 * - VCALENDAR 行展开（CRLF/LF/CR，续行以空格或 tab 开头）
 * - VEVENT 的 SUMMARY、LOCATION、DTSTART、DTEND、UID
 * - DTSTART/DTEND 的 `YYYYMMDDTHHMMSS`、尾随 `Z`、`TZID=...` 基础场景
 * - 缺失 UID 时用事件内容生成稳定 id
 *
 * 不支持（明确抛 [IcsImportException]）：
 * - DATE-only、非 `YYYYMMDDTHHMMSS` 的时间格式
 * - RRULE/RECURRENCE-ID 重复事件
 * - 缺 DTSTART/DTEND、结束早于开始、重复 UID
 *
 * 课时序号按 `TimetableDefaults.periods()` 与 JVM 默认时区计算；桌面测试固定
 * `user.timezone=Asia/Shanghai`，生产环境应保证宿主时区与课表墙钟一致。
 */
class IcsImporter {

    fun import(
        text: String,
        timetableId: String,
        timetableName: String? = null,
    ): IcsImportOutcome {
        if (timetableId.isBlank()) throw IcsImportException("timetableId 不能为空")
        val events = parseEvents(text)
        if (events.isEmpty()) throw IcsImportException("VCALENDAR 中没有 VEVENT")
        return build(timetableId, timetableName, events)
    }

    fun import(
        path: Path,
        timetableId: String,
        timetableName: String? = null,
    ): IcsImportOutcome {
        val text = try {
            Files.readString(path)
        } catch (e: Exception) {
            throw IcsImportException("无法读取 ICS 文件：${path.toAbsolutePath()}", e)
        }
        val name = timetableName?.takeIf { it.isNotBlank() }
            ?: path.fileName?.toString()?.replace(Regex("\\.ics$", RegexOption.IGNORE_CASE), "")
            ?: "ICS导入"
        return import(text, timetableId, name)
    }

    private fun build(
        timetableId: String,
        timetableName: String?,
        rawEvents: List<RawEvent>,
    ): IcsImportOutcome {
        val name = timetableName?.trim()?.takeIf { it.isNotEmpty() } ?: "ICS导入"
        val sorted = rawEvents.sortedWith(compareBy<RawEvent> { it.start }.thenBy { it.end })
        val subjects = LinkedHashMap<String, SubjectDto>()
        val usedEventIds = mutableSetOf<String>()
        val events = sorted.mapIndexed { index, raw ->
            val subject = subjects.getOrPut(raw.summary) {
                SubjectDto(
                    id = stableId("$timetableId|subject|${raw.summary}"),
                    name = raw.summary,
                    timetableId = timetableId,
                    type = "COM_A",
                    createdAt = 0,
                    color = 0,
                )
            }
            val id = raw.uid?.takeIf { it.isNotBlank() }
                ?.also {
                    if (!usedEventIds.add(it)) {
                        throw IcsImportException("重复的 UID：$it")
                    }
                }
                ?: stableId(
                    "$timetableId|$index|${raw.start}|${raw.end}|${raw.summary}|${raw.location.orEmpty()}",
                ).also {
                    if (!usedEventIds.add(it)) {
                        throw IcsImportException("无法生成唯一事件 id")
                    }
                }
            val (fromNumber, lastNumber) = periodNumbers(raw.start, raw.end)
            EventDto(
                id = id,
                type = "CLASS",
                name = raw.summary,
                place = raw.location,
                teacher = null,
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
            name = name,
            startTime = events.minOf { it.from },
            endTime = events.maxOf { it.to },
            createdAt = 0,
            periods = TimetableDefaults.periods(),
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
                timetableName = name,
                importedCount = events.size,
            ),
        )
    }

    private fun parseEvents(text: String): List<RawEvent> {
        val lines = unfold(text)
        var sawCalendar = false
        var inCalendar = false
        var inEvent = false
        var inAlarm = false
        var inTimeZone = false
        var properties = mutableListOf<Property>()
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
                    properties = mutableListOf()
                }
                line.equals("END:VEVENT", ignoreCase = true) -> {
                    if (!inEvent) throw IcsImportException("多余的 END:VEVENT")
                    result += parseEvent(properties)
                    inEvent = false
                }
                inEvent && line.equals("BEGIN:VALARM", ignoreCase = true) -> inAlarm = true
                inEvent && line.equals("END:VALARM", ignoreCase = true) -> inAlarm = false
                inEvent && inAlarm -> Unit
                inEvent && line.startsWith("BEGIN:", ignoreCase = true) ->
                    throw IcsImportException("不支持的 VEVENT 子组件：$line")
                inEvent -> properties += parseProperty(line)
                line.startsWith("BEGIN:", ignoreCase = true) &&
                    !line.equals("BEGIN:VCALENDAR", ignoreCase = true) -> {
                    throw IcsImportException("不支持的 VCALENDAR 组件：$line")
                }
            }
        }
        if (!sawCalendar) throw IcsImportException("缺少 BEGIN:VCALENDAR")
        if (inEvent) throw IcsImportException("VEVENT 未闭合")
        return result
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
        val location = unescape(
            properties.firstOrNull { it.name == "LOCATION" }?.value.orEmpty(),
        ).trim().takeIf { it.isNotEmpty() }
        val uid = properties.firstOrNull { it.name == "UID" }?.value?.trim()
        return RawEvent(start, end, summary, location, uid)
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

    private fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            if (ch == '\\' && index + 1 < value.length) {
                when (value[index + 1]) {
                    'n', 'N' -> out.append('\n')
                    ',', ';', '\\' -> out.append(value[index + 1])
                    else -> out.append(value[index + 1])
                }
                index += 2
            } else {
                out.append(ch)
                index++
            }
        }
        return out.toString()
    }

    private fun stableId(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()

    private data class RawEvent(
        val start: Long,
        val end: Long,
        val summary: String,
        val location: String?,
        val uid: String?,
    )

    private data class Property(
        val name: String,
        val params: Map<String, String>,
        val value: String,
    )

    private companion object {
        val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
        val DATE_ONLY = Regex("^\\d{8}$")
    }
}
