package com.stupidtree.hita.desktop.ai.context

import com.stupidtree.hita.desktop.ai.model.CampusAgendaEntry
import com.stupidtree.hita.desktop.ai.model.CampusContextSnapshot
import com.stupidtree.hita.desktop.ai.model.CampusCourseSnapshot
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import java.io.File
import java.sql.DriverManager
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties

/**
 * 本地课表（只读 SQLite 快照）与宿主 `DesktopAgendaRegistry` 日程/DDL 上下文采集器。
 *
 * 隐私与安全契约：
 * - 仅在用户显式开启「附带本地课表与日程上下文」时由控制器调用，或用于「预览上下文」弹窗；
 * - 对宿主 `hita.db` 严格只读（`open_mode=1` + `PRAGMA query_only=ON`），绝不写入或创建数据库；
 * - 若宿主 `hita.db` 不存在或 SQLite JDBC 驱动不可用，自动降级为仅聚合 `ctx.agenda.items()`，不抛异常。
 */
class CampusContextCollector(
    private val agendaProvider: () -> List<DesktopAgendaItem>,
    private val databaseFileProvider: () -> File? = { null },
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {

    fun collect(): CampusContextSnapshot {
        val nowMillis = clockMillis()
        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val today = nowZdt.toLocalDate()
        val startOfTodayMillis = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endOfTodayMillis = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endOfWeekMillis = today.plusDays(7).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val agendaItems = runCatching { agendaProvider() }.getOrDefault(emptyList())
        val agendaEntries = normalizeAgenda(agendaItems, nowMillis)

        val timetableRead = readTimetableReadOnly(
            nowMillis = nowMillis,
            startOfTodayMillis = startOfTodayMillis,
            endOfTodayMillis = endOfTodayMillis,
            endOfWeekMillis = endOfWeekMillis,
        )

        val dateLabel = "${today.year}年${today.monthValue}月${today.dayOfMonth}日"
        val weekdayLabel = weekdayName(today.dayOfWeek)
        val currentTimeLabel = TIME_FMT.format(nowZdt)

        val sourceNote = when {
            timetableRead.available && agendaEntries.isNotEmpty() ->
                "已聚合本地课表（只读）与宿主日程/DDL"
            timetableRead.available ->
                "已聚合本地课表（只读），当前无插件日程/DDL"
            agendaEntries.isNotEmpty() ->
                "已聚合宿主日程/DDL（本地课表暂不可用）"
            else ->
                "当前暂无可读取的本地课表与日程/DDL"
        }

        val renderedBlock = renderContextBlock(
            nowMillis = nowMillis,
            dateLabel = dateLabel,
            weekdayLabel = weekdayLabel,
            currentTimeLabel = currentTimeLabel,
            timetableName = timetableRead.timetableName,
            timetableAvailable = timetableRead.available,
            todayCourses = timetableRead.todayCourses,
            upcomingWeekCourses = timetableRead.upcomingWeekCourses,
            agendaEntries = agendaEntries,
        )

        return CampusContextSnapshot(
            generatedAtMillis = nowMillis,
            dateLabel = dateLabel,
            weekdayLabel = weekdayLabel,
            currentTimeLabel = currentTimeLabel,
            timetableName = timetableRead.timetableName,
            todayCourses = timetableRead.todayCourses,
            upcomingWeekCourses = timetableRead.upcomingWeekCourses,
            agendaEntries = agendaEntries,
            timetableAvailable = timetableRead.available,
            sourceNote = sourceNote,
            renderedPromptBlock = renderedBlock,
        )
    }

    fun buildSystemPrompt(snapshot: CampusContextSnapshot): String = buildString {
        appendLine("你是 OH-MY-HITA 桌面端校园学习与日程助手，回答简洁、准确、条理清晰，默认使用中文。")
        appendLine("以下是用户主动授权附带的本地课表与近期日程/DDL 快照，请严格基于其中的真实信息作答；如果快照里没有提及某项课程或截止时间，请明确说明，不要编造。")
        appendLine()
        append(snapshot.renderedPromptBlock)
    }.trim()

    private fun normalizeAgenda(
        items: List<DesktopAgendaItem>,
        nowMillis: Long,
    ): List<CampusAgendaEntry> = items
        .map { item ->
            val effective = when {
                item.status == DesktopAgendaStatus.DONE -> DesktopAgendaStatus.DONE
                item.dueMillis < nowMillis -> DesktopAgendaStatus.OVERDUE
                else -> item.status
            }
            CampusAgendaEntry(item = item, effectiveStatus = effective)
        }
        .sortedWith(
            compareBy<CampusAgendaEntry>(
                { statusRank(it.effectiveStatus) },
                { it.item.dueMillis },
                { it.item.title },
            ),
        )

    private fun statusRank(status: DesktopAgendaStatus): Int = when (status) {
        DesktopAgendaStatus.OVERDUE -> 0
        DesktopAgendaStatus.IN_PROGRESS -> 1
        DesktopAgendaStatus.PENDING -> 2
        DesktopAgendaStatus.DONE -> 3
    }

    private data class TimetableReadResult(
        val available: Boolean,
        val timetableName: String?,
        val todayCourses: List<CampusCourseSnapshot>,
        val upcomingWeekCourses: List<CampusCourseSnapshot>,
    )

    private fun readTimetableReadOnly(
        nowMillis: Long,
        startOfTodayMillis: Long,
        endOfTodayMillis: Long,
        endOfWeekMillis: Long,
    ): TimetableReadResult {
        val dbFile = runCatching { databaseFileProvider() }.getOrNull()
        if (dbFile == null || !dbFile.isFile || !dbFile.canRead()) {
            return TimetableReadResult(false, null, emptyList(), emptyList())
        }

        return runCatching {
            val props = Properties().apply {
                // SQLITE_OPEN_READONLY = 1，确保绝不写入或创建 WAL 文件。
                setProperty("open_mode", "1")
            }
            val url = "jdbc:sqlite:${dbFile.absolutePath}"
            DriverManager.getConnection(url, props).use { conn ->
                conn.createStatement().use { stmt ->
                    runCatching { stmt.execute("PRAGMA query_only = ON") }
                    runCatching { stmt.execute("PRAGMA busy_timeout = 1000") }
                }

                data class TimetableMeta(val id: String, val name: String, val startTime: Long, val endTime: Long)
                val timetables = mutableListOf<TimetableMeta>()
                conn.prepareStatement(
                    "SELECT id, name, start_time, end_time FROM timetables ORDER BY start_time DESC, id ASC",
                ).use { ps ->
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            timetables += TimetableMeta(
                                id = rs.getString("id") ?: continue,
                                name = rs.getString("name")?.takeIf { it.isNotBlank() } ?: "未命名课表",
                                startTime = rs.getLong("start_time"),
                                endTime = rs.getLong("end_time"),
                            )
                        }
                    }
                }

                val active = timetables.firstOrNull { nowMillis in it.startTime..it.endTime }
                    ?: timetables.firstOrNull()

                val courses = mutableListOf<CampusCourseSnapshot>()
                val sql = buildString {
                    append(
                        """
                        SELECT name, place, teacher, from_ts, to_ts, from_number, last_number, type
                        FROM events
                        WHERE to_ts > ? AND from_ts < ?
                        """.trimIndent(),
                    )
                    if (active != null) {
                        append("\nAND timetable_id = ?")
                    }
                    append("\nORDER BY from_ts ASC, id ASC")
                }

                conn.prepareStatement(sql).use { ps ->
                    ps.setLong(1, startOfTodayMillis)
                    ps.setLong(2, endOfWeekMillis)
                    if (active != null) {
                        ps.setString(3, active.id)
                    }
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            courses += CampusCourseSnapshot(
                                name = rs.getString("name")?.takeIf { it.isNotBlank() } ?: "未命名课程",
                                place = rs.getString("place")?.takeIf { it.isNotBlank() },
                                teacher = rs.getString("teacher")?.takeIf { it.isNotBlank() },
                                fromMillis = rs.getLong("from_ts"),
                                toMillis = rs.getLong("to_ts"),
                                fromNumber = rs.getInt("from_number"),
                                lastNumber = rs.getInt("last_number"),
                                type = rs.getString("type")?.takeIf { it.isNotBlank() } ?: "CLASS",
                            )
                        }
                    }
                }

                val todayCourses = courses.filter { it.toMillis > startOfTodayMillis && it.fromMillis < endOfTodayMillis }
                val upcomingWeek = courses.filter { it.fromMillis >= endOfTodayMillis }.take(MAX_UPCOMING_COURSES)
                TimetableReadResult(
                    available = true,
                    timetableName = active?.name,
                    todayCourses = todayCourses,
                    upcomingWeekCourses = upcomingWeek,
                )
            }
        }.getOrElse {
            TimetableReadResult(false, null, emptyList(), emptyList())
        }
    }

    private fun renderContextBlock(
        nowMillis: Long,
        dateLabel: String,
        weekdayLabel: String,
        currentTimeLabel: String,
        timetableName: String?,
        timetableAvailable: Boolean,
        todayCourses: List<CampusCourseSnapshot>,
        upcomingWeekCourses: List<CampusCourseSnapshot>,
        agendaEntries: List<CampusAgendaEntry>,
    ): String = buildString {
        appendLine("【当前时间】$dateLabel $weekdayLabel $currentTimeLabel")
        if (!timetableName.isNullOrBlank()) {
            appendLine("【当前课表】$timetableName")
        }

        appendLine()
        appendLine("【今日课程安排】")
        if (!timetableAvailable) {
            appendLine("- （本地课表数据库不可用或尚未导入课表）")
        } else if (todayCourses.isEmpty()) {
            appendLine("- 今日暂无课程安排")
        } else {
            for (course in todayCourses) {
                val status = when {
                    course.toMillis <= nowMillis -> "已结束"
                    course.fromMillis <= nowMillis -> "进行中"
                    else -> "待上课"
                }
                appendLine("- ${formatCourseLine(course, includeDate = false)} [$status]")
            }
        }

        if (upcomingWeekCourses.isNotEmpty()) {
            appendLine()
            appendLine("【未来 6 天课程摘要（最多 $MAX_UPCOMING_COURSES 条）】")
            for (course in upcomingWeekCourses) {
                appendLine("- ${formatCourseLine(course, includeDate = true)}")
            }
        }

        appendLine()
        appendLine("【近期日程与作业 DDL】")
        val limitedAgenda = agendaEntries.take(MAX_AGENDA_ITEMS)
        if (limitedAgenda.isEmpty()) {
            appendLine("- 当前无插件贡献的待办或 DDL")
        } else {
            for (entry in limitedAgenda) {
                val item = entry.item
                val dueZdt = Instant.ofEpochMilli(item.dueMillis).atZone(zoneId)
                val dueLabel = DATE_TIME_FMT.format(dueZdt)
                val statusLabel = when (entry.effectiveStatus) {
                    DesktopAgendaStatus.OVERDUE -> "已逾期"
                    DesktopAgendaStatus.IN_PROGRESS -> "进行中"
                    DesktopAgendaStatus.PENDING -> "待完成"
                    DesktopAgendaStatus.DONE -> "已完成"
                }
                val subtitlePart = item.subtitle?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                appendLine("- [$statusLabel] ${item.title}$subtitlePart | 截止：$dueLabel | 来源：${item.sourceLabel}")
            }
        }
    }.trim()

    private fun formatCourseLine(course: CampusCourseSnapshot, includeDate: Boolean): String {
        val fromZdt = Instant.ofEpochMilli(course.fromMillis).atZone(zoneId)
        val toZdt = Instant.ofEpochMilli(course.toMillis).atZone(zoneId)
        val prefix = if (includeDate) {
            "${MONTH_DAY_FMT.format(fromZdt)} ${weekdayName(fromZdt.dayOfWeek)} "
        } else {
            ""
        }
        val timeRange = "${TIME_FMT.format(fromZdt)}-${TIME_FMT.format(toZdt)}"
        val periodPart = if (course.fromNumber > 0 && course.lastNumber > 0) {
            val endPeriod = course.fromNumber + course.lastNumber - 1
            " 第${course.fromNumber}-${endPeriod}节"
        } else {
            ""
        }
        val placePart = course.place?.let { " @ $it" }.orEmpty()
        val teacherPart = course.teacher?.let { "（$it）" }.orEmpty()
        return "$prefix$timeRange$periodPart ${course.name}$placePart$teacherPart"
    }

    private fun weekdayName(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> "星期一"
        DayOfWeek.TUESDAY -> "星期二"
        DayOfWeek.WEDNESDAY -> "星期三"
        DayOfWeek.THURSDAY -> "星期四"
        DayOfWeek.FRIDAY -> "星期五"
        DayOfWeek.SATURDAY -> "星期六"
        DayOfWeek.SUNDAY -> "星期日"
    }

    companion object {
        private const val MAX_UPCOMING_COURSES = 20
        private const val MAX_AGENDA_ITEMS = 25
        private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val MONTH_DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
        private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        /**
         * 基于宿主 `DesktopPluginHost` 默认目录约定（`<dataDir>/plugins/<pluginId>`）解析只读 `hita.db`。
         */
        fun defaultDatabaseFileFromPluginFilesDir(pluginFilesDir: File): File? {
            val pluginsDir = pluginFilesDir.parentFile ?: return null
            val dataDir = pluginsDir.parentFile ?: return null
            return File(dataDir, "hita.db").takeIf { it.isFile }
        }
    }
}
