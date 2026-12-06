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

internal data class Building(val id: String, val name: String)
internal data class Room(
    val name: String,
    val free: Set<Int>,
    val occupied: Map<Int, RoomSlotOccupancy> = emptyMap(),
    val capacity: Int? = null,
    val borrowable: Boolean? = null,
    val detailed: Boolean = false,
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

internal fun formatPeriodRanges(periods: Collection<Int>): String {
    val sorted = periods.asSequence().filter { it in 1..12 }.distinct().sorted().toList()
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
