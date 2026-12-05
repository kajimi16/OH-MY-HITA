package com.stupidtree.hitax.agent.tools

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class CampusCalendarEntry(
    val type: String, val label: String, val from: String, val through: String,
    val source: String, val note: String,
)
internal data class ShuttleWindow(val start: String, val end: String, val headway: String)
internal data class CampusShuttle(
    val label: String, val from: String, val through: String, val source: String,
    val note: String, val stops: List<String>, val windows: List<ShuttleWindow>,
)

internal data class CampusReference(
    val version: String, val updated: String,
    val calendar: List<CampusCalendarEntry>, val shuttles: List<CampusShuttle>,
) {
    fun calendarResult(args: JsonObject, today: LocalDate): String {
        val start = dateArgument(args, "date", today)
        val end = dateArgument(args, "through", start)
        require(!end.isBefore(start) && ChronoUnit.DAYS.between(start, end) <= 366) { "日期范围不合法或超过 366 天" }
        val type = args.string("type").orEmpty()
        require(type.isEmpty() || type in CALENDAR_TYPES) { "校历类别不支持" }
        val matches = calendar.filter { item ->
            item.from <= end.toString() && item.through >= start.toString() &&
                (type.isEmpty() || type == item.type)
        }.sortedBy { it.from }
        return result(
            if (matches.isEmpty()) "not_available" else "published_reference",
            mapOf("from" to start.toString(), "through" to end.toString(), "entries" to matches.take(5),
                "more" to (matches.size > 5)),
            "仅覆盖已录入公告；未收录不代表没有放假、考试或调课。以校方最新公告为准。",
        )
    }

    fun shuttleResult(args: JsonObject, today: LocalDate): String {
        val date = dateArgument(args, "date", today).toString()
        val query = args.string("query").orEmpty().trim()
        require(query.length <= 48) { "站点或线路名称过长" }
        val candidates = shuttles.filter {
            query.isEmpty() || it.label.contains(query, true) || it.stops.any { stop -> stop.contains(query, true) }
        }
        val matches = candidates.filter { it.from <= date && date <= it.through }
        val history = candidates.filter { it.through < date }
            .sortedByDescending { it.through }.take(3).map { mapOf(
                "label" to it.label, "published_through" to it.through, "source" to it.source,
            ) }
        return result(
            if (matches.isEmpty()) "not_available" else "published_reference",
            mapOf("date" to date, "routes" to matches.take(3), "more" to (matches.size > 3),
                "historical_sources_not_current" to history),
            "这是公告中的计划时段，不是实时到站或确切下一班。未覆盖的日期不推算班次，也不判断停运。",
        )
    }

    private fun result(status: String, data: Map<String, Any>, caution: String): String =
        GSON.toJson(mapOf(
            "status" to status, "campus" to "哈工大深圳校区及周边", "timezone" to "Asia/Shanghai",
            "version" to version, "updated" to updated, "data" to data, "caution" to caution,
        ))

    companion object {
        private val GSON = Gson()
        private val CALENDAR_TYPES = setOf("term", "registration", "holiday", "makeup", "exam")
        private val DATE = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
        private val TIME = Regex("[0-9]{2}:[0-9]{2}")
        private val CAMPUS_ZONE = ZoneId.of("Asia/Shanghai")

        fun today(): LocalDate = LocalDate.now(CAMPUS_ZONE)

        fun decode(raw: String): CampusReference {
            // Gson 2.x 的树解析器是递归的。限制括号深度，防止短小的嵌套输入耗完栈。
            var depth = 0
            var quoted = false
            var escaped = false
            for (c in raw) {
                if (escaped) { escaped = false; continue }
                if (quoted && c == '\\') { escaped = true; continue }
                if (c == '"') quoted = !quoted
                if (!quoted) when (c) {
                    '{', '[' -> require(++depth <= 10)
                    '}', ']' -> require(--depth >= 0)
                }
            }
            require(!quoted && depth == 0 && raw.length <= CampusReferenceStore.MAX_BYTES)
            val obj = JsonParser.parseString(raw).asJsonObject
            val version = obj.required("version", 64)
            val updated = obj.required("updated", 10).also { parseDate(it) }
            val calendar = obj.rows("calendar", 100).map { row ->
                val bounds = validateBounds(row)
                CampusCalendarEntry(row.required("type", 20).also { require(it in CALENDAR_TYPES) },
                    row.required("label", 80), bounds.first, bounds.second, row.source(), row.note())
            }
            val shuttles = obj.rows("shuttles", 30).map { row ->
                val bounds = validateBounds(row)
                val stops = row.array("stops", 30).map { el ->
                    require(el.isJsonPrimitive && el.asJsonPrimitive.isString)
                    el.asString.also { require(it.isNotBlank() && it.length <= 60 && it.none(Char::isISOControl)) }
                }
                val windows = row.rows("windows", 18).map { window ->
                    val start = window.required("start", 5)
                    val end = window.required("end", 5)
                    require(start.matches(TIME) && end.matches(TIME) && LocalTime.parse(start) < LocalTime.parse(end))
                    ShuttleWindow(start, end, window.required("headway", 60))
                }.sortedBy { it.start }
                require(stops.isNotEmpty() && windows.isNotEmpty() && windows.zipWithNext().all { (a, b) -> a.end <= b.start })
                CampusShuttle(row.required("label", 80), bounds.first, bounds.second, row.source(), row.note(), stops, windows)
            }
            require(calendar.isNotEmpty() || shuttles.isNotEmpty())
            return CampusReference(version, updated, calendar, shuttles)
        }

        private fun JsonObject.note(): String = string("note").orEmpty().also {
            require(it.length <= 220 && it.none(Char::isISOControl))
        }

        private fun JsonObject.required(key: String, max: Int): String = string(key).orEmpty().also {
            require(it.isNotBlank() && it.length <= max && it.none(Char::isISOControl)) { "缺少或无法读取字段 $key" }
        }

        private fun JsonObject.array(key: String, max: Int): JsonArray = getAsJsonArray(key)?.also {
            require(it.size() <= max)
        } ?: throw IllegalArgumentException("缺少数组 $key")

        private fun JsonObject.rows(key: String, max: Int) = array(key, max).map { it.asJsonObject }

        private fun JsonObject.source(): String = required("source", 250).also { value ->
            val uri = URI(value)
            require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
                uri.port == -1 && uri.rawQuery == null)
        }

        private fun validateBounds(row: JsonObject): Pair<String, String> {
            val from = row.required("from", 10)
            val through = row.required("through", 10)
            require(parseDate(through) >= parseDate(from))
            return from to through
        }

        private fun dateArgument(args: JsonObject, key: String, fallback: LocalDate): LocalDate =
            args.string(key)?.let(::parseDate) ?: fallback

        private fun parseDate(value: String): LocalDate {
            require(value.matches(DATE)) { "日期必须是 YYYY-MM-DD" }
            return try { LocalDate.parse(value) } catch (_: java.time.DateTimeException) {
                throw IllegalArgumentException("日期不存在，请使用 YYYY-MM-DD")
            }
        }

        private fun JsonObject.string(name: String): String? {
            val element = get(name) ?: return null
            require(element.isJsonPrimitive && element.asJsonPrimitive.isString) { "$name 必须是字符串" }
            return element.asString
        }
    }
}

internal object CampusReferenceStore {
    const val MAX_BYTES = 64 * 1024
    private const val ASSET = "campus_reference_hitsz.json"

    private fun file(context: Context) = AtomicFile(File(context.filesDir, ASSET))

    fun load(context: Context): CampusReference {
        val local = file(context)
        val input = try { local.openRead() } catch (_: java.io.FileNotFoundException) {
            context.assets.open(ASSET)
        }
        return input.use { CampusReference.decode(read(it).toString(Charsets.UTF_8)) }
    }

    fun importSnapshot(context: Context, input: InputStream): CampusReference {
        val bytes = input.use { read(it) }
        val reference = CampusReference.decode(bytes.toString(Charsets.UTF_8))
        val local = file(context)
        val output = local.startWrite()
        try {
            output.write(bytes)
            local.finishWrite(output)
        } catch (failure: Exception) {
            local.failWrite(output)
            throw failure
        }
        return reference
    }

    fun reset(context: Context) = file(context).delete()

    internal fun read(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_BYTES) { "校园参考资料超过 64 KiB" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}

internal fun ReActToolRegistry.registerCampusReferenceTools(
    load: (ReActToolInput) -> CampusReference = { CampusReferenceStore.load(it.application) },
    today: () -> LocalDate = { CampusReference.today() },
) {
    fun query(execute: CampusReference.(JsonObject, LocalDate) -> String) = SuspendingReActTool { input ->
        withContext(Dispatchers.IO) { load(input).execute(input.arguments, today()) }
    }
    register(ToolSpec(
        name = "query_campus_calendar",
        description = "按日期查询哈工大深圳校历、假期调休及考试日期；只用返回的资料和出处，不把缺失记录当作没有安排。",
        parameters = listOf(
            ToolParam("date", description = "查询开始日期 YYYY-MM-DD，不填为北京时间今天"),
            ToolParam("through", description = "可选结束日期 YYYY-MM-DD（含）"),
            ToolParam("type", description = "可选校历类别", enumValues = listOf("term", "registration", "holiday", "makeup", "exam")),
        ),
        maxObservationChars = 12_000,
        tool = query(CampusReference::calendarResult),
    ))
    register(ToolSpec(
        name = "query_campus_shuttle",
        description = "查询深圳校区及周边校巴已公布的服务时段；不提供实时到站或根据过期资料猜测下一班。",
        parameters = listOf(
            ToolParam("date", description = "日期 YYYY-MM-DD，不填为北京时间今天"),
            ToolParam("query", description = "线路或站名关键词，可省略"),
        ),
        maxObservationChars = 27_000,
        tool = query(CampusReference::shuttleResult),
    ))
}
