package com.stupidtree.hita.desktop

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.data.DesktopPaths
import com.stupidtree.hita.desktop.data.DesktopTimetableActions
import com.stupidtree.hita.desktop.data.IcsImportOutcome
import com.stupidtree.hita.desktop.data.IcsImporter
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableMergeResult
import com.stupidtree.hita.desktop.data.TimetableMergeStrategy
import com.stupidtree.hita.desktop.data.TimetableMerger
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.data.TimetableTransferCodec
import com.stupidtree.hitax.data.model.timetable.TimeMath
import com.stupidtree.hitax.data.model.timetable.WEEK_MILLS
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/** 应用数据目录：优先 `XDG_DATA_HOME`，否则按平台走 `%LOCALAPPDATA%` / `Application Support` / `~/.local/share`。 */
fun resolveDataDir(): File = DesktopPaths.resolveDataDir().toFile().apply { mkdirs() }

fun defaultDatabaseFile(): File = DesktopPaths.databaseFile(resolveDataDir().toPath()).toFile()

fun defaultConfigFile(): File = DesktopPaths.configFile(resolveDataDir().toPath()).toFile()

fun emptyTimetableBundle(): TimetableBundle =
    TimetableBundle(snapshot = TimetableSnapshotDto(schemaVersion = 1, timetables = emptyList()))

/**
 * 导入一个 ICS 文件并通过去重合并写入 SQLite（保持与 `--import-ics` smoke 签名兼容）。
 *
 * 前置条件：[source] 是存在的 `.ics` 文件。
 * 后置条件：相同课程自动去重跳过，变更字段原地更新，新事件写入 SQLite；失败时不写入。
 */
fun importIcsFile(store: TimetableStore, source: File): IcsImportOutcome {
    require(source.isFile) { "文件不存在：${source.absolutePath}" }
    require(source.name.endsWith(".ics", ignoreCase = true)) { "请选择 .ics 文件：${source.name}" }
    val base = source.name.replace(Regex("\\.ics$", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { "ics" }
    val stableFallbackId = "ics-${UUID.nameUUIDFromBytes(base.toByteArray(Charsets.UTF_8))}"
    val parsed = IcsImporter().importWithDetectedMeta(
        path = source.toPath(),
        fallbackTimetableId = stableFallbackId,
    )
    val existing = store.load()
    val merged = TimetableMerger.merge(
        existing = existing,
        incoming = parsed.bundle,
        strategy = TimetableMergeStrategy.UPSERT,
    )
    store.save(merged.bundle)
    return IcsImportOutcome(
        bundle = merged.bundle,
        result = parsed.result.copy(
            timetableId = merged.timetableId,
            timetableName = merged.timetableName,
            importedCount = merged.addedEvents + merged.updatedEvents + merged.skippedDuplicates,
        ),
    )
}

/**
 * 导入 `.ics` 或 `.json` 跨端课表文件并与桌面现有课表执行增量去重合并。
 */
fun importTimetableFile(
    store: TimetableStore,
    source: File,
    strategy: TimetableMergeStrategy = TimetableMergeStrategy.UPSERT,
): TimetableMergeResult {
    require(source.isFile) { "文件不存在：${source.absolutePath}" }
    val lowerName = source.name.lowercase()
    val incoming = when {
        lowerName.endsWith(".ics") -> {
            val base = source.name.replace(Regex("\\.ics$", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { "ics" }
            val fallbackId = "ics-${UUID.nameUUIDFromBytes(base.toByteArray(Charsets.UTF_8))}"
            IcsImporter().importWithDetectedMeta(source.toPath(), fallbackId).bundle
        }
        lowerName.endsWith(".json") -> {
            TimetableTransferCodec.importJson(Files.readString(source.toPath()))
        }
        else -> throw IllegalArgumentException("请选择 .ics 或 .json 课表文件：${source.name}")
    }
    val existing = store.load()
    val merged = TimetableMerger.merge(existing, incoming, strategy)
    store.save(merged.bundle)
    return merged
}

/** 导出当前桌面课表为标准 `.ics` 或无损 `.json` 快照。 */
fun exportTimetableFile(
    bundle: TimetableBundle,
    target: File,
    timetableId: String? = null,
    overwrite: Boolean = true,
) {
    val selected = timetableId?.let { DesktopTimetableActions.filterTo(bundle, it) } ?: bundle
    val content = when (target.extension.lowercase()) {
        "json" -> TimetableTransferCodec.exportJson(selected)
        "ics" -> TimetableTransferCodec.exportIcs(selected, timetableId)
        else -> throw IllegalArgumentException("请选择 .ics 或 .json 导出格式")
    }
    target.parentFile?.mkdirs()
    if (overwrite) Files.writeString(target.toPath(), content)
    else try {
        Files.writeString(target.toPath(), content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
    } catch (_: java.nio.file.FileAlreadyExistsException) {
        throw IllegalArgumentException("文件已存在，请选择其他名称")
    }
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
