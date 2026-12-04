package com.stupidtree.hita.desktop.campus

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal data class Building(val id: String, val name: String)
internal data class Room(val name: String, val free: Set<Int>)
internal data class Library(val inLibrary: Int, val visitedToday: Int, val occupied: Int, val available: Int)
internal data class Pod(val id: Int, val name: String, val area: String, val windows: List<String>)
internal enum class CampusFailure { SESSION, NETWORK, RESPONSE }
internal class CampusQueryException(val kind: CampusFailure) : Exception()

internal fun availableRooms(rooms: List<Room>, first: Int, last: Int, keyword: String): List<Room> {
    require(first in 1..12 && last in first..12)
    return rooms.filter { room ->
        (first..last).all(room.free::contains) && room.name.contains(keyword.trim(), ignoreCase = true)
    }.sortedWith(compareBy<Room>({ roomDigits(it.name) }, { it.name }))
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
            val free = (1..6).flatMap { pair ->
                val status = row.string("DJ$pair")
                if (status != null && (status.isEmpty() || status == "0")) {
                    listOf(pair * 2 - 1, pair * 2)
                } else emptyList()
            }.toSet()
            Room(name, free)
        }.groupBy { it.name }.map { (name, rows) ->
            Room(name, rows.map { it.free }.reduce { a, b -> a intersect b })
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
