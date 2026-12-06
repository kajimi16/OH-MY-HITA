package com.stupidtree.hita.desktop.campus

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate

internal enum class RoomOccupancyKind(val shortLabel: String, val label: String) {
    CLASS("排", "排课"),
    EXAM("考", "考试"),
    BORROW("借", "借用"),
    OTHER("占", "占用"),
}

internal data class RoomSlotOccupancy(
    val kind: RoomOccupancyKind,
    val rawMark: String,
    val borrowFlag: Boolean = false,
)

internal enum class RoomViewFilter(val label: String) {
    FREE_ONLY("仅看空闲"),
    ALL("全部教室"),
    BORROWED("被借用"),
    OCCUPIED("全部占用"),
}

internal data class TermCalendar(val xn: String, val xq: String, val week1Monday: LocalDate)
internal data class TermWeekSlot(val xn: String, val xq: String, val week: Int, val dayOfWeek: Int)

internal data class RoomDetailEntry(
    val roomCode: String,
    val weekday: Int,
    val period: Int,
    val weeks: Set<Int>,
    val kind: RoomOccupancyKind,
    val title: String?,
    val borrower: String?,
    val phone: String?,
    val reason: String?,
    val teacher: String?,
    val courseCode: String?,
    val rawText: String,
)

internal data class RoomDetailResult(
    val room: Room,
    val termLabel: String?,
    val week: Int?,
    val dayOfWeek: Int,
    val entries: List<RoomDetailEntry>,
)

internal data class Building(val id: String, val name: String)
internal data class Room(
    val name: String,
    val free: Set<Int>,
    val occupied: Map<Int, RoomSlotOccupancy> = emptyMap(),
    val capacity: Int? = null,
    val borrowable: Boolean? = null,
    val detailed: Boolean = false,
    val id: String = name,
)
internal data class Library(val inLibrary: Int, val visitedToday: Int, val occupied: Int, val available: Int)
internal data class Pod(val id: Int, val name: String, val area: String, val windows: List<String>)
internal enum class CampusFailure { SESSION, NETWORK, RESPONSE }
internal class CampusQueryException(val kind: CampusFailure) : Exception()

internal fun availableRooms(rooms: List<Room>, first: Int, last: Int, keyword: String): List<Room> =
    filterRooms(rooms, RoomViewFilter.FREE_ONLY, first, last, keyword)

internal fun filterRooms(
    rooms: List<Room>,
    filter: RoomViewFilter,
    first: Int,
    last: Int,
    keyword: String,
): List<Room> {
    require(first in 1..12 && last in first..12)
    val query = keyword.trim()
    return rooms.filter { room ->
        if (!room.name.contains(query, ignoreCase = true)) return@filter false
        when (filter) {
            RoomViewFilter.FREE_ONLY -> (first..last).all(room.free::contains)
            RoomViewFilter.ALL -> true
            RoomViewFilter.BORROWED -> (first..last).any { room.occupied[it]?.kind == RoomOccupancyKind.BORROW }
            RoomViewFilter.OCCUPIED -> (first..last).any { it in room.occupied }
        }
    }.sortedWith(compareBy<Room>({ roomDigits(it.name) }, { it.name }))
}

internal fun formatPeriodRanges(periods: Collection<Int>): String = formatRangeList(periods, 1..12)

internal fun formatWeekRanges(weeks: Collection<Int>): String = formatRangeList(weeks, 1..48)

internal fun filterRoomDetails(
    entries: List<RoomDetailEntry>,
    week: Int?,
    dayOfWeek: Int?,
    allSemester: Boolean,
): List<RoomDetailEntry> {
    if (allSemester) {
        return entries.sortedWith(
            compareBy<RoomDetailEntry>({ it.weekday }, { it.period }, { it.kind.ordinal }, { it.rawText }),
        )
    }
    return entries.filter { entry ->
        (dayOfWeek == null || entry.weekday == dayOfWeek) &&
            (week == null || entry.weeks.isEmpty() || week in entry.weeks)
    }.sortedWith(compareBy<RoomDetailEntry>({ it.period }, { it.kind.ordinal }, { it.rawText }))
}

private fun formatRangeList(values: Collection<Int>, bounds: IntRange): String {
    val sorted = values.asSequence().filter { it in bounds }.distinct().sorted().toList()
    if (sorted.isEmpty()) return ""
    val ranges = mutableListOf<String>()
    var start = sorted.first()
    var prev = start
    for (i in 1 until sorted.size) {
        val current = sorted[i]
        if (current == prev + 1) {
            prev = current
        } else {
            ranges += if (start == prev) "$start" else "$start–$prev"
            start = current
            prev = current
        }
    }
    ranges += if (start == prev) "$start" else "$start–$prev"
    return ranges.joinToString("、")
}

private fun roomDigits(name: String): Int =
    Regex("[0-9]+").findAll(name).lastOrNull()?.value?.toIntOrNull() ?: Int.MAX_VALUE

/** 与 Android 校园插件兼容的只读协议映射。未知/缺失状态不当成空闲。 */
internal object CampusPayload {
    fun buildings(body: String): List<Building> =
        root(body).requiredArray("content").objects().mapNotNull { row ->
            val id = row.string("DM")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val name = row.string("MC")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            Building(id, name)
        }.distinctBy { it.id }.sortedBy { it.name }.toList()

    fun rooms(body: String): List<Room> =
        root(body).requiredArray("content").objects().mapNotNull { row ->
            val name = row.string("CDMC")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val free = mutableSetOf<Int>()
            val occupied = linkedMapOf<Int, RoomSlotOccupancy>()
            for (pair in 1..6) {
                val status = row.string("DJ$pair")
                val p1 = pair * 2 - 1
                val p2 = pair * 2
                if (status != null && (status.isEmpty() || status == "0")) {
                    free += p1
                    free += p2
                } else if (status != null && status.isNotEmpty() && status != "0") {
                    val slot = RoomSlotOccupancy(RoomOccupancyKind.OTHER, rawMark = "占")
                    occupied[p1] = slot
                    occupied[p2] = slot
                }
            }
            Room(name = name, free = free, occupied = occupied, detailed = false)
        }.groupBy { it.name }.map { (name, rows) ->
            val mergedFree = rows.map { it.free }.reduce { a, b -> a intersect b }
            val mergedOccupied = rows.fold(linkedMapOf<Int, RoomSlotOccupancy>()) { acc, r ->
                acc.putAll(r.occupied)
                acc
            }.filterKeys { it !in mergedFree }
            Room(name = name, free = mergedFree, occupied = mergedOccupied, detailed = false)
        }

    fun currentTerm(body: String): Pair<String, String>? {
        val terms = root(body).optionalArray("content")?.objects()?.mapNotNull { row ->
            val xn = row.string("XN")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val xq = row.string("XQ")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            Triple(row.string("SFDQXQ") == "1", xn, xq)
        }?.toList().orEmpty()
        val chosen = terms.firstOrNull { it.first } ?: terms.lastOrNull() ?: return null
        return chosen.second to chosen.third
    }

    fun weekOneMonday(body: String): LocalDate? {
        val content = root(body).optionalArray("content")?.objects().orEmpty()
        for (obj in content) {
            val rqList = obj.optionalArray("rqList")?.objects()?.toList().orEmpty()
            if (rqList.isEmpty()) continue
            val mondayRow = rqList.firstOrNull { it.string("XQDM") == "1" } ?: rqList.first()
            val rq = mondayRow.string("RQ")?.takeIf(String::isNotBlank) ?: continue
            val parsed = runCatching { LocalDate.parse(rq) }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    fun detailedRooms(leftBody: String, rightBody: String, dayOfWeek: Int): List<Room> {
        data class LeftRoom(
            val id: String,
            val name: String,
            val capacity: Int?,
            val borrowable: Boolean?,
        )

        val leftRows = root(leftBody).requiredArray("list").objects().mapNotNull { row ->
            val id = row.string("DM")?.takeIf(String::isNotBlank)
            val name = row.string("MC")?.takeIf(String::isNotBlank) ?: id ?: return@mapNotNull null
            val key = id ?: name
            val capacity = row.string("ZWS")?.toIntOrNull()?.takeIf { it > 0 }
            val borrowable = when (row.string("SFKJ")) {
                "1" -> true
                "0" -> false
                else -> null
            }
            LeftRoom(key, name, capacity, borrowable)
        }.distinctBy { it.id }.toList()

        val rightJson = runCatching { JsonParser.parseString(rightBody) }.getOrNull()
            ?.takeIf(JsonElement::isJsonArray)?.asJsonArray ?: invalid()

        val occupiedByRoom = linkedMapOf<String, LinkedHashMap<Int, RoomSlotOccupancy>>()
        for (row in rightJson.objects()) {
            val xqj = row.string("XQJ")?.toIntOrNull() ?: continue
            if (xqj != dayOfWeek) continue
            val xj = row.string("XJ")?.toIntOrNull() ?: continue
            if (xj !in 1..12) continue
            val roomId = row.string("CDDM")?.takeIf(String::isNotBlank) ?: continue
            val slot = parseSlotOccupancy(row) ?: continue
            val roomMap = occupiedByRoom.getOrPut(roomId) { linkedMapOf() }
            val existing = roomMap[xj]
            if (existing == null || occupancyPriority(slot.kind) > occupancyPriority(existing.kind)) {
                roomMap[xj] = slot
            }
        }

        return leftRows.map { meta ->
            val occ = (occupiedByRoom[meta.id] ?: occupiedByRoom[meta.name])?.toMap().orEmpty()
            val free = (1..12).filterNot(occ::containsKey).toSet()
            Room(
                name = meta.name,
                free = free,
                occupied = occ,
                capacity = meta.capacity,
                borrowable = meta.borrowable,
                detailed = true,
                id = meta.id,
            )
        }
    }

    private fun parseSlotOccupancy(row: JsonObject): RoomSlotOccupancy? {
        val jybj = row.string("JYBJ")?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val pkbj = row.string("PKBJ")?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val jysb = row.string("JYSB") == "1"
        val rawMark = when {
            jybj == null && pkbj == null -> if (jysb) "借" else "占"
            jybj != null && pkbj != null -> when {
                jybj.contains("考") || pkbj.contains("考") -> if (pkbj.contains("考")) pkbj else jybj
                jybj.contains("借") -> jybj
                else -> pkbj
            }
            else -> jybj ?: pkbj ?: "占"
        }
        val kind = when {
            rawMark.contains("考") -> RoomOccupancyKind.EXAM
            rawMark.contains("借") -> RoomOccupancyKind.BORROW
            rawMark.contains("排") -> RoomOccupancyKind.CLASS
            else -> RoomOccupancyKind.OTHER
        }
        return RoomSlotOccupancy(
            kind = kind,
            rawMark = rawMark,
            borrowFlag = jysb || kind == RoomOccupancyKind.BORROW,
        )
    }

    private fun occupancyPriority(kind: RoomOccupancyKind): Int = when (kind) {
        RoomOccupancyKind.EXAM -> 4
        RoomOccupancyKind.BORROW -> 3
        RoomOccupancyKind.CLASS -> 2
        RoomOccupancyKind.OTHER -> 1
    }

    fun library(people: String, seats: String): Library {
        fun model(body: String): JsonObject {
            val value = root(body)
            if (value.string("success") != "true") invalid()
            return value.get("model")?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: invalid()
        }
        val entries = model(people)
        val usage = model(seats)
        return Library(
            entries.count("curInNum"), entries.count("todayInNum"),
            usage.count("haveUse"), usage.count("useAble"),
        )
    }

    fun pods(body: String): List<Pod> {
        val root = root(body)
        if ((root.optionalArray("errorList")?.size() ?: 0) > 0) invalid()
        return root.requiredArray("data").objects().mapNotNull { row ->
            if (row.string("spaceTypeId")?.toIntOrNull() !in setOf(40, 41, 42)) return@mapNotNull null
            val id = row.string("id")?.toIntOrNull() ?: return@mapNotNull null
            val name = row.string("name")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val area = row.string("areaFullName").orEmpty()
            val blocked = row.optionalArray("disabledDurationList")?.mapNotNull(::window).orEmpty()
            val windows = row.optionalArray("allowUseDurationList")?.mapNotNull(::window).orEmpty()
                .flatMap { start -> blocked.fold(listOf(start)) { open, closed -> open.flatMap { subtract(it, closed) } } }
                .distinct().sortedBy { it.first }.map { format(it.first) + "-" + format(it.second) }
            Pod(id, name, area, windows)
        }.distinctBy { it.id }.sortedWith(compareBy({ it.area }, { roomDigits(it.name) }, { it.name })).toList()
    }

    private fun window(value: JsonElement): Pair<Int, Int>? {
        val result = Regex("""(\d{2}):(\d{2})-(\d{2}):(\d{2})""")
            .matchEntire(value.takeIf(JsonElement::isJsonPrimitive)?.asString?.trim().orEmpty()) ?: return null
        val (h1, m1, h2, m2) = result.destructured.toList().map(String::toInt)
        if (h1 !in 0..23 || m1 !in 0..59 || h2 !in 0..24 || m2 !in 0..59 || (h2 == 24 && m2 != 0)) return null
        return (h1 * 60 + m1 to h2 * 60 + m2).takeIf { it.first < it.second }
    }

    private fun subtract(open: Pair<Int, Int>, closed: Pair<Int, Int>): List<Pair<Int, Int>> =
        if (closed.second <= open.first || closed.first >= open.second) listOf(open)
        else listOf(open.first to minOf(open.second, closed.first), maxOf(open.first, closed.second) to open.second)
            .filter { it.first < it.second }

    private fun format(minutes: Int): String = "%02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)
    fun webCurrentTerm(body: String): Pair<String, String>? {
        val parsed = runCatching { JsonParser.parseString(body) }.getOrNull() ?: invalid()
        val array = when {
            parsed.isJsonArray -> parsed.asJsonArray
            parsed.isJsonObject -> parsed.asJsonObject.optionalArray("content")
                ?: parsed.asJsonObject.optionalArray("list")
            else -> null
        } ?: invalid()
        val terms = array.objects().mapNotNull { row ->
            val xn = (row.string("XN") ?: row.string("xn"))?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val xq = (row.string("XQ") ?: row.string("xq"))?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val cur = row.string("SFDQXQ") ?: row.string("sfdqxq")
            val isCurrent = cur == "1" || cur.equals("true", ignoreCase = true)
            Triple(isCurrent, xn, xq)
        }.toList()
        val chosen = terms.firstOrNull { it.first } ?: terms.lastOrNull() ?: return null
        return chosen.second to chosen.third
    }

    fun roomScheduleDetails(body: String, fallbackRoomCode: String): List<RoomDetailEntry> {
        val parsed = runCatching { JsonParser.parseString(body) }.getOrNull() ?: invalid()
        val rowsArray = when {
            parsed.isJsonArray -> parsed.asJsonArray
            parsed.isJsonObject -> {
                val obj = parsed.asJsonObject
                val code = obj.string("code")?.toIntOrNull()
                val msg = listOfNotNull(obj.string("msg"), obj.longString("content", 300)).joinToString(" ")
                if (code == 500 || msg.contains("UserManagerEntity") || msg.contains("未登录") || msg.contains("登录")) {
                    throw CampusQueryException(CampusFailure.SESSION)
                }
                obj.optionalArray("content") ?: obj.optionalArray("list") ?: obj.optionalArray("rows") ?: invalid()
            }
            else -> invalid()
        }

        val out = mutableListOf<RoomDetailEntry>()
        for (row in rowsArray.objects()) {
            val (weekday, period) = extractWeekdayPeriod(row) ?: continue
            val sksj = row.longString("SKSJ").orEmpty().trim()
            val sksjEn = row.longString("SKSJ_EN")?.takeIf(String::isNotBlank)
            val roomCode = firstNonBlank(row, "CDDM", "cddm", "CDMC", "cdmc") ?: fallbackRoomCode

            val structBorrower = firstNonBlank(row, "JYR", "jyr", "SYR", "syr", "JYRMC", "SQR", "XM")
            val structPhone = firstNonBlank(row, "LXDH", "lxdh", "DH", "dh", "SJH", "sjh", "JYRLXDH", "LXFS")
            val structReason = firstNonBlank(row, "JYYY", "jyyy", "JYSY", "jysy", "SQYY", "sqyy", "YT", "yt", "HDMC", "hdmc", "JYSM", "BZ")
            val structCourse = firstNonBlank(row, "KCMC", "kcmc")
            val structCourseCode = firstNonBlank(row, "KCDM", "kcdm")
            val structTeacher = firstNonBlank(row, "JSXM", "jsxm", "SKJS", "skjs")

            val blocks = splitScheduleBlocks(sksj)
            if (blocks.isEmpty()) {
                val hasStructured = structBorrower != null || structPhone != null || structReason != null ||
                    structCourse != null || structCourseCode != null || sksjEn != null
                if (!hasStructured) continue
                val syntheticRaw = listOfNotNull(
                    structCourse ?: structReason,
                    structBorrower?.let { "借用人：$it" },
                    structPhone?.let { "联系电话：$it" },
                    structReason?.let { "借用原因：$it" },
                    structTeacher?.let { "教师：$it" },
                    sksjEn,
                ).joinToString("\n")
                val kind = when {
                    structBorrower != null || structReason != null -> RoomOccupancyKind.BORROW
                    structCourse != null || structCourseCode != null -> RoomOccupancyKind.CLASS
                    else -> RoomOccupancyKind.OTHER
                }
                out += RoomDetailEntry(
                    roomCode = roomCode,
                    weekday = weekday,
                    period = period,
                    weeks = expandWeeksFromText(sksjEn.orEmpty()),
                    kind = kind,
                    title = if (kind == RoomOccupancyKind.BORROW) (structReason ?: "教室借用") else structCourse,
                    borrower = structBorrower,
                    phone = structPhone,
                    reason = structReason ?: sksjEn,
                    teacher = structTeacher,
                    courseCode = structCourseCode,
                    rawText = syntheticRaw,
                )
                continue
            }

            for (block in blocks) {
                val kind = detectDetailKind(block, structBorrower, structReason, structCourse, structCourseCode)
                val weeks = expandWeeksFromText(block)
                val borrower = structBorrower ?: matchFirstGroup(BORROWER_REGEX, block)
                val phone = structPhone ?: matchFirstGroup(PHONE_REGEX, block)?.replace(Regex("""\s+"""), " ")?.trim()
                val explicitReason = structReason ?: matchFirstGroup(REASON_REGEX, block)
                val headline = extractHeadline(block)
                val reason = explicitReason ?: if (kind == RoomOccupancyKind.BORROW) (headline ?: sksjEn) else null
                val title = when (kind) {
                    RoomOccupancyKind.BORROW -> reason ?: "教室借用"
                    RoomOccupancyKind.EXAM -> structCourse ?: headline ?: "考试安排"
                    else -> structCourse ?: headline
                }
                val teacher = structTeacher ?: if (kind == RoomOccupancyKind.CLASS) {
                    extractTeacher(block)
                } else null
                val cleanedRaw = buildString {
                    append(block)
                    if (!sksjEn.isNullOrBlank() && blocks.size == 1 && !block.contains(sksjEn)) {
                        append('\n').append(sksjEn)
                    }
                }
                out += RoomDetailEntry(
                    roomCode = roomCode,
                    weekday = weekday,
                    period = period,
                    weeks = weeks,
                    kind = kind,
                    title = title,
                    borrower = borrower,
                    phone = phone,
                    reason = reason,
                    teacher = teacher,
                    courseCode = structCourseCode,
                    rawText = cleanedRaw,
                )
            }
        }
        return out.distinctBy { listOf(it.weekday, it.period, it.rawText, it.borrower, it.phone, it.reason) }
    }

    private fun extractWeekdayPeriod(row: JsonObject): Pair<Int, Int>? {
        val key = row.string("KEY") ?: row.string("key")
        if (key != null) {
            KEY_REGEX.matchEntire(key.trim())?.let { match ->
                val day = match.groupValues[1].toIntOrNull()
                val period = match.groupValues[2].toIntOrNull()
                if (day in 1..7 && period in 1..12) return day!! to period!!
            }
        }
        val day = (row.string("XQJ") ?: row.string("xqj"))?.toIntOrNull() ?: return null
        val period = (row.string("XJ") ?: row.string("xj"))?.toIntOrNull()
            ?: ((row.string("DJ") ?: row.string("dj"))?.toIntOrNull()?.let { it * 2 - 1 })
            ?: return null
        return if (day in 1..7 && period in 1..12) day to period else null
    }

    private fun firstNonBlank(row: JsonObject, vararg keys: String): String? {
        for (key in keys) {
            val value = row.longString(key)?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            if (value != null) return value
        }
        return null
    }

    private fun splitScheduleBlocks(sksj: String): List<String> {
        if (sksj.isBlank()) return emptyList()
        val trimmed = sksj.trim()
        val rawParts = if ("【" in trimmed) trimmed.split(BLOCK_SPLIT_REGEX) else listOf(trimmed)
        return rawParts.map { part ->
            part.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString("\n")
        }.filter(String::isNotEmpty)
    }

    private fun detectDetailKind(
        block: String,
        structBorrower: String?,
        structReason: String?,
        structCourse: String?,
        structCourseCode: String?,
    ): RoomOccupancyKind = when {
        block.startsWith("【借") || block.contains("借用") || block.contains("使用人") ||
            block.contains("借用人") || block.contains("借用原因") || block.contains("借用事由") ||
            structBorrower != null || structReason != null -> RoomOccupancyKind.BORROW
        block.startsWith("【考") || block.contains("考试") -> RoomOccupancyKind.EXAM
        block.startsWith("【本") || block.startsWith("【研") || block.startsWith("【课") ||
            structCourse != null || structCourseCode != null -> RoomOccupancyKind.CLASS
        else -> RoomOccupancyKind.OTHER
    }

    private fun expandWeeksFromText(text: String): Set<Int> {
        val weeks = linkedSetOf<Int>()
        for (match in WEEK_BRACKET_REGEX.findAll(text)) {
            val expr = match.groupValues[1]
            val oddOnly = match.groupValues[2].contains("单")
            val evenOnly = match.groupValues[2].contains("双")
            for (chunk in expr.split(',', '，', '、')) {
                val part = chunk.trim()
                if (part.isEmpty()) continue
                if ('-' in part) {
                    val bounds = part.split('-', limit = 2)
                    val a = bounds[0].trim().toIntOrNull()
                    val b = bounds.getOrNull(1)?.trim()?.toIntOrNull()
                    if (a != null && b != null) {
                        val lo = minOf(a, b).coerceIn(1, 48)
                        val hi = maxOf(a, b).coerceIn(1, 48)
                        for (w in lo..hi) {
                            if (oddOnly && w % 2 == 0) continue
                            if (evenOnly && w % 2 != 0) continue
                            weeks += w
                        }
                    }
                } else {
                    part.toIntOrNull()?.takeIf { it in 1..48 }?.let { weeks += it }
                }
            }
        }
        return weeks
    }

    private fun matchFirstGroup(regex: Regex, text: String): String? =
        regex.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)

    private fun extractHeadline(block: String): String? {
        val afterTag = TAG_HEAD_REGEX.replaceFirst(block, "").trim()
        val firstLine = afterTag.lineSequence().firstOrNull()?.trim().orEmpty()
        val stripped = firstLine
            .replace(BRACKET_META_REGEX, " ")
            .replace(PERIOD_SPAN_REGEX, " ")
            .replace(BORROWER_REGEX, " ")
            .replace(PHONE_REGEX, " ")
            .replace(REASON_LABEL_PREFIX_REGEX, " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        return stripped.takeIf(String::isNotBlank)
    }

    private fun extractTeacher(block: String): String? {
        matchFirstGroup(TEACHER_REGEX, block)?.let { return it }
        val lines = block.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        if (lines.size >= 2) {
            val second = lines[1]
            if (!second.startsWith("[") && !second.contains("周]") && !second.contains("第")) {
                return second.substringBefore('[').trim().takeIf(String::isNotBlank)
            }
        }
        return null
    }

    private val KEY_REGEX = Regex("""^xq(\d+)_jc(\d+)$""", RegexOption.IGNORE_CASE)
    private val BLOCK_SPLIT_REGEX = Regex("""(?=\n?【)""")
    private val TAG_HEAD_REGEX = Regex("""^【[^】]+】""")
    private val WEEK_BRACKET_REGEX = Regex("""\[([0-9,\-，、\s]+)([单双]?)周\]""")
    private val BRACKET_META_REGEX = Regex("""\[[^\]]+\]""")
    private val PERIOD_SPAN_REGEX = Regex("""第\s*\d+(?:\s*[-–]\s*\d+)?\s*节""")
    private val BORROWER_REGEX = Regex(
        """(?:使用人|借用人|申请人|联系人|负责人)\s*[:：]\s*(.+?)(?=\s*(?:[,，;；\n\r]|(?:联系电话|电话|手机|联系方式|借用原因|借用事由|申请原因|借用用途|事由|用途|活动名称|说明|备注)\s*[:：]|$))""",
    )
    private val PHONE_REGEX = Regex("""(?:联系电话|电话|手机|联系方式)\s*[:：]\s*([0-9+\-]{5,24}(?:\s+\d{3,8})?)""")
    private val REASON_REGEX = Regex(
        """(?:借用原因|借用事由|申请原因|借用用途|事由|用途|活动名称|说明|备注)\s*[:：]\s*(.+?)(?=\s*(?:[\n\r]|(?:使用人|借用人|申请人|联系人|负责人|联系电话|电话|手机|联系方式)\s*[:：]|$))""",
    )
    private val REASON_LABEL_PREFIX_REGEX = Regex("""(?:借用原因|借用事由|申请原因|借用用途|事由|用途|活动名称|说明|备注)\s*[:：]\s*""")
    private val TEACHER_REGEX = Regex("""(?:教师|授课教师|任课教师)\s*[:：]\s*([^\n\r,，;；\[]+)""")

    private fun JsonObject.longString(key: String, maxLen: Int = 2000): String? =
        get(key)?.takeIf(JsonElement::isJsonPrimitive)?.asString
            ?.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            ?.replace("\r\n", "\n")
            ?.trim()
            ?.take(maxLen)

    private fun JsonObject.count(key: String): Int = string(key)?.toBigDecimalOrNull()
        ?.takeIf { it.signum() >= 0 && it <= Int.MAX_VALUE.toBigDecimal() }?.toInt() ?: invalid()
    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf(JsonElement::isJsonPrimitive)?.asString?.trim()?.take(200)
    private fun JsonArray.objects() = asSequence().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
    private fun JsonObject.optionalArray(key: String): JsonArray? =
        get(key)?.takeIf(JsonElement::isJsonArray)?.asJsonArray
    private fun JsonObject.requiredArray(key: String) = optionalArray(key) ?: invalid()
    private fun root(body: String): JsonObject {
        val json = runCatching { JsonParser.parseString(body) }.getOrNull()?.takeIf(JsonElement::isJsonObject)
            ?: invalid()
        return json.asJsonObject
    }
    private fun invalid(): Nothing = throw CampusQueryException(CampusFailure.RESPONSE)
}
