package com.stupidtree.hita.desktop

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.data.IcsImportOutcome
import com.stupidtree.hita.desktop.data.IcsImporter
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hitax.data.model.timetable.TimeMath
import com.stupidtree.hitax.data.model.timetable.WEEK_MILLS
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** `$XDG_DATA_HOME/oh-my-hita`；无 XDG_DATA_HOME 时退回 `~/.local/share`。 */
fun resolveDataDir(): File {
    val xdg = System.getenv("XDG_DATA_HOME")?.trim()?.takeIf { it.isNotEmpty() }
    val base = xdg?.let(::File) ?: File(System.getProperty("user.home"), ".local/share")
    return File(base, "oh-my-hita").apply { mkdirs() }
}

fun defaultDatabaseFile(): File = File(resolveDataDir(), "hita.db")

fun defaultConfigFile(): File = File(resolveDataDir(), "desktop-config.json")

fun emptyTimetableBundle(): TimetableBundle =
    TimetableBundle(snapshot = TimetableSnapshotDto(schemaVersion = 1, timetables = emptyList()))

/**
 * 导入一个 ICS 文件并写入 SQLite。
 *
 * timetableId 使用“文件名-时间戳”，避免重复导入同名文件时与旧记录冲突。
 * 前置条件：[source] 是存在的 `.ics` 文件。
 * 后置条件：成功后数据库整表替换为本次导入的课表；失败时不写入。
 */
fun importIcsFile(store: TimetableStore, source: File): IcsImportOutcome {
    require(source.isFile) { "文件不存在：${source.absolutePath}" }
    require(source.name.endsWith(".ics", ignoreCase = true)) { "请选择 .ics 文件：${source.name}" }
    val base = source.name.replace(Regex("\\.ics$", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { "ics" }
    val timetableId = "$base-${System.currentTimeMillis()}"
    val outcome = IcsImporter().import(
        path = source.toPath(),
        timetableId = timetableId,
        timetableName = base,
    )
    store.save(outcome.bundle)
    return outcome
}

/** 一周窗口：周一 00:00 起 7 天（本地时区）。 */
data class WeekWindow(val startMillis: Long, val endMillis: Long) {
    fun contains(timestamp: Long): Boolean = timestamp in startMillis until endMillis
}

fun weekWindowFor(timestamp: Long): WeekWindow {
    val zone = ZoneId.systemDefault()
    val monday = Instant.ofEpochMilli(timestamp)
        .atZone(zone)
        .toLocalDate()
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val start = monday.atStartOfDay(zone).toInstant().toEpochMilli()
    return WeekWindow(start, start + WEEK_MILLS)
}

/** 本地星期，周一 = 0，周日 = 6。 */
fun eventDayIndex(event: EventDto): Int = TimeMath.getDow(event.from).coerceIn(1, 7) - 1

/**
 * 事件落在第几节课（0-based）。
 *
 * 优先使用导入器按本地墙钟算出的 `fromNumber`；缺失或越界时按 `from` 的本地时间回退。
 */
fun eventPeriodIndex(event: EventDto, periods: List<TimePeriodDto>): Int {
    if (periods.isEmpty()) return 0
    if (event.fromNumber in 1..periods.size) return event.fromNumber - 1
    val time = Instant.ofEpochMilli(event.from).atZone(ZoneId.systemDefault()).toLocalTime()
    val minute = time.hour * 60 + time.minute
    val containing = periods.indexOfFirst {
        it.fromHour * 60 + it.fromMinute <= minute && minute <= it.toHour * 60 + it.toMinute
    }
    if (containing >= 0) return containing
    val next = periods.indexOfFirst { it.fromHour * 60 + it.fromMinute >= minute }
    return if (next >= 0) next else periods.lastIndex
}

/** 网格单元 → 事件；同一格多个事件保持导入顺序。 */
fun timetableCells(
    events: List<EventDto>,
    periods: List<TimePeriodDto>,
    week: WeekWindow,
): Map<Pair<Int, Int>, List<EventDto>> {
    val cells = linkedMapOf<Pair<Int, Int>, MutableList<EventDto>>()
    for (event in events) {
        if (!week.contains(event.from)) continue
        val key = eventDayIndex(event) to eventPeriodIndex(event, periods)
        cells.getOrPut(key) { mutableListOf() } += event
    }
    return cells
}
