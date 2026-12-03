package com.stupidtree.hitax.data.model.timetable

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** 跨端 ICS 课表元信息（纯 JVM，兼容 Android API 23+）。 */
data class IcsTimetableMeta(
    val timetableId: String? = null,
    val timetableName: String? = null,
)

/** 跨端 ICS 单条日程记录（纯 JVM，兼容 Android API 23+）。 */
data class IcsEventRecord(
    val uid: String? = null,
    val name: String,
    val place: String? = null,
    val teacher: String? = null,
    val type: String = "CLASS",
    val fromMillis: Long,
    val toMillis: Long,
    val fromNumber: Int = 0,
    val lastNumber: Int = 0,
    val subjectName: String? = null,
)

/**
 * Android 与 Desktop 共用的无损 ICS 课表编解码与去重辅助。
 *
 * 注意：此模块必须保持纯 JDK 8 / Android API 23+ 兼容，禁止引入 `java.time.*` 或 Gson。
 */
object TimetableIcsCodec {
    const val PRODID = "-//OH-MY-HITA//Timetable//ZH"
    const val SCHEMA_VERSION = 2

    private const val CRLF = "\r\n"
    private const val MAX_LINE_OCTETS = 75

    fun encode(
        meta: IcsTimetableMeta,
        events: List<IcsEventRecord>,
    ): String {
        val dateFormat = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sb = StringBuilder()
        appendFoldedLine(sb, "BEGIN:VCALENDAR")
        appendFoldedLine(sb, "PRODID:$PRODID")
        appendFoldedLine(sb, "VERSION:2.0")
        appendFoldedLine(sb, "CALSCALE:GREGORIAN")
        appendFoldedLine(sb, "X-HITA-SCHEMA:$SCHEMA_VERSION")
        meta.timetableId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            appendFoldedLine(sb, "X-HITA-TIMETABLE-ID:${escapeText(it)}")
        }
        meta.timetableName?.trim()?.takeIf { it.isNotEmpty() }?.let {
            val escaped = escapeText(it)
            appendFoldedLine(sb, "X-WR-CALNAME:$escaped")
            appendFoldedLine(sb, "X-HITA-TIMETABLE-NAME:$escaped")
        }

        val usedUids = HashSet<String>()
        for (raw in events) {
            val cleanName = raw.name.trim().ifEmpty { "未命名课程" }
            val cleanPlace = sanitizeField(raw.place)
            val cleanTeacher = sanitizeField(raw.teacher)
            val cleanType = raw.type.trim().uppercase(Locale.US).ifEmpty { "CLASS" }
            val baseUid = raw.uid?.trim()?.takeIf { it.isNotEmpty() }
                ?: deterministicUid(meta.timetableId, raw)
            var uid = baseUid
            var collision = 1
            while (!usedUids.add(uid)) {
                uid = "$baseUid-$collision"
                collision++
            }

            appendFoldedLine(sb, "BEGIN:VEVENT")
            appendFoldedLine(sb, "UID:$uid")
            appendFoldedLine(sb, "DTSTART:${dateFormat.format(Date(raw.fromMillis))}")
            appendFoldedLine(sb, "DTEND:${dateFormat.format(Date(raw.toMillis))}")
            appendFoldedLine(sb, "SUMMARY:${escapeText(cleanName)}")
            if (cleanPlace != null) {
                appendFoldedLine(sb, "LOCATION:${escapeText(cleanPlace)}")
            }
            if (cleanTeacher != null) {
                appendFoldedLine(sb, "DESCRIPTION:${escapeText("教师：$cleanTeacher")}")
                appendFoldedLine(sb, "X-HITA-TEACHER:${escapeText(cleanTeacher)}")
            }
            appendFoldedLine(sb, "X-HITA-TYPE:$cleanType")
            raw.subjectName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                appendFoldedLine(sb, "X-HITA-SUBJECT:${escapeText(it)}")
            }
            if (raw.fromNumber > 0) {
                appendFoldedLine(sb, "X-HITA-FROM-NUMBER:${raw.fromNumber}")
            }
            if (raw.lastNumber > 0) {
                appendFoldedLine(sb, "X-HITA-LAST-NUMBER:${raw.lastNumber}")
            }
            appendFoldedLine(sb, "BEGIN:VALARM")
            appendFoldedLine(sb, "ACTION:DISPLAY")
            appendFoldedLine(sb, "TRIGGER:-PT10M")
            appendFoldedLine(sb, "SUMMARY:${escapeText("课程提醒")}")
            appendFoldedLine(sb, "DESCRIPTION:${escapeText("${cleanName}马上就要开始啦！")}")
            appendFoldedLine(sb, "END:VALARM")
            appendFoldedLine(sb, "END:VEVENT")
        }

        appendFoldedLine(sb, "END:VCALENDAR")
        return sb.toString()
    }

    fun deterministicUid(
        timetableId: String?,
        record: IcsEventRecord,
    ): String {
        val seed = listOf(
            timetableId?.trim().orEmpty(),
            normalizeText(record.name),
            record.fromMillis.toString(),
            record.toMillis.toString(),
            normalizeText(sanitizeField(record.place)),
            normalizeText(sanitizeField(record.teacher)),
        ).joinToString("|")
        return "${UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8))}@ohmyhita"
    }

    /**
     * 规范化事件去重键：让没有稳定 UID 或来自旧版随机 UID 导出的相同课程也能正确去重。
     */
    fun canonicalEventKey(
        fromMillis: Long,
        toMillis: Long,
        name: String,
        place: String? = null,
        teacher: String? = null,
    ): String {
        return listOf(
            fromMillis.toString(),
            toMillis.toString(),
            normalizeText(name),
            normalizeText(sanitizeField(place)),
            normalizeText(sanitizeField(teacher)),
        ).joinToString("|")
    }

    /**
     * 兼容旧版 Android ICS 将 `LOCATION` 拼成 `"<教室> <教师>"` 以及 `"null "` 的写法。
     */
    fun parseLegacyLocation(
        rawLocation: String?,
        explicitTeacher: String? = null,
    ): Pair<String?, String?> {
        val cleanTeacher = sanitizeField(explicitTeacher)
        val trimmedRaw = rawLocation?.trim().orEmpty()
        val rawLower = trimmedRaw.lowercase(Locale.US)
        if (cleanTeacher == null && rawLower.startsWith("null ")) {
            val remainder = sanitizeField(trimmedRaw.substring(5))
            return null to remainder
        }
        val cleanRaw = sanitizeLocationRaw(rawLocation)
        if (cleanTeacher != null) {
            return cleanRaw to cleanTeacher
        }
        if (cleanRaw == null) {
            return null to null
        }
        val spaceIndex = cleanRaw.indexOf(' ')
        if (spaceIndex <= 0) {
            return cleanRaw to null
        }
        val placePart = sanitizeField(cleanRaw.substring(0, spaceIndex))
        val teacherPart = sanitizeField(cleanRaw.substring(spaceIndex + 1))
        return placePart to teacherPart
    }

    fun sanitizeField(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) {
            return null
        }
        return trimmed
    }

    private fun sanitizeLocationRaw(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
        val cleaned = if (trimmed.startsWith("null ", ignoreCase = true)) {
            trimmed.substring(5).trim()
        } else {
            trimmed
        }
        return if (cleaned.isEmpty() || cleaned.equals("null", ignoreCase = true)) null else cleaned
    }

    fun escapeText(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace("\n", "\\n")
        .replace(";", "\\;")
        .replace(",", "\\,")

    fun unescapeText(value: String): String {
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

    private fun normalizeText(value: String?): String =
        value?.trim()?.replace(Regex("\\s+"), " ")?.lowercase(Locale.US).orEmpty()

    private fun appendFoldedLine(sb: StringBuilder, line: String) {
        val bytes = line.toByteArray(Charsets.UTF_8)
        if (bytes.size <= MAX_LINE_OCTETS) {
            sb.append(line).append(CRLF)
            return
        }
        var first = true
        var currentBytes = 0
        var i = 0
        while (i < line.length) {
            val codePoint = line.codePointAt(i)
            val charCount = Character.charCount(codePoint)
            val substr = line.substring(i, i + charCount)
            val octetLen = substr.toByteArray(Charsets.UTF_8).size
            val limit = if (first) MAX_LINE_OCTETS else MAX_LINE_OCTETS - 1
            if (currentBytes + octetLen > limit && currentBytes > 0) {
                sb.append(CRLF).append(' ')
                first = false
                currentBytes = 0
            }
            sb.append(substr)
            currentBytes += octetLen
            i += charCount
        }
        sb.append(CRLF)
    }
}
