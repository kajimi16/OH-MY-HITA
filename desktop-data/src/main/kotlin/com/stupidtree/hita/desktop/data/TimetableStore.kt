package com.stupidtree.hita.desktop.data

import com.google.gson.Gson
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/**
 * 桌面课表 SQLite 存储。
 *
 * 契约：
 * - 数据库文件路径由调用方传入；父目录不存在时创建。
 * - 每次 [save] 是一个全量替换事务：先清空 events/subjects/timetables，再按外键顺序写入。
 *   任一条写入失败（约束/外键/类型）回滚，旧数据保持不变。
 * - 表字段与 core-api DTO 对齐；timetables.periods_json 保存 [TimePeriodDto] 列表。
 * - 读取按稳定顺序返回，避免 UI 因查询顺序抖动。
 * - 同一个 store 的公开方法串行执行；SQLite Connection 不跨线程共享。
 */
class TimetableStore(private val databasePath: Path) : AutoCloseable {

    private val gson = Gson()
    private val connection: Connection

    init {
        databasePath.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        connection = DriverManager.getConnection("jdbc:sqlite:${databasePath.toAbsolutePath()}")
        connection.createStatement().use { statement ->
            statement.execute("PRAGMA journal_mode=WAL")
            statement.execute("PRAGMA foreign_keys=ON")
        }
        createSchema()
    }

    @Synchronized
    fun save(bundle: TimetableBundle) {
        save(bundle.snapshot, bundle.subjects, bundle.events, bundle.eventDetails)
    }

    @Synchronized
    fun update(transform: (TimetableBundle) -> TimetableBundle): TimetableBundle {
        save(transform(load()))
        return load()
    }

    @Synchronized
    fun save(
        snapshot: TimetableSnapshotDto,
        subjects: List<SubjectDto> = emptyList(),
        events: List<EventDto> = emptyList(),
        eventDetails: Map<String, DesktopEventDetails> = emptyMap(),
    ) {
        val previousAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            connection.createStatement().use { statement ->
                statement.executeUpdate("DELETE FROM events")
                statement.executeUpdate("DELETE FROM subjects")
                statement.executeUpdate("DELETE FROM timetables")
            }
            insertTimetables(snapshot.timetables)
            insertSubjects(subjects)
            insertEvents(events)
            if (eventDetails.isNotEmpty()) {
                connection.prepareStatement(
                    "INSERT INTO desktop_event_details(event_id, note, manual) VALUES (?, ?, ?)",
                ).use { statement ->
                    eventDetails.forEach { (id, details) ->
                        statement.setString(1, id)
                        statement.setString(2, details.note)
                        statement.setBoolean(3, details.manual)
                        statement.addBatch()
                    }
                    statement.executeBatch()
                }
            }
            connection.commit()
        } catch (t: Throwable) {
            runCatching { connection.rollback() }
            throw t
        } finally {
            connection.autoCommit = previousAutoCommit
        }
    }

    @Synchronized
    fun load(): TimetableBundle = TimetableBundle(
        snapshot = loadSnapshot(),
        subjects = loadSubjects(),
        events = loadEvents(),
        eventDetails = loadEventDetails(),
    )

    @Synchronized
    fun loadSnapshot(): TimetableSnapshotDto {
        val timetables = mutableListOf<TimetableDto>()
        connection.prepareStatement(
            """
            SELECT id, name, code, start_time, end_time, created_at, provider_id, periods_json
            FROM timetables
            ORDER BY start_time, id
            """.trimIndent(),
        ).use { statement ->
            statement.executeQuery().use { rs ->
                while (rs.next()) {
                    timetables += TimetableDto(
                        id = rs.getString("id"),
                        name = rs.getString("name"),
                        code = rs.getString("code"),
                        startTime = rs.getLong("start_time"),
                        endTime = rs.getLong("end_time"),
                        createdAt = rs.getLong("created_at"),
                        periods = decodePeriods(rs.getString("id"), rs.getString("periods_json")),
                        providerId = rs.getString("provider_id"),
                    )
                }
            }
        }
        return TimetableSnapshotDto(schemaVersion = SCHEMA_VERSION, timetables = timetables)
    }

    @Synchronized
    fun loadSubjects(timetableId: String? = null): List<SubjectDto> {
        val sql = buildString {
            append(
                """
                SELECT id, name, timetable_id, type, field, select_category, nature, credit,
                       school, count_in_spa, code, subject_key, teacher, external_course_id,
                       task_number, selection_request_id, created_at, color
                FROM subjects
                """.trimIndent(),
            )
            if (timetableId != null) append("\nWHERE timetable_id = ?")
            append("\nORDER BY name, id")
        }
        val result = mutableListOf<SubjectDto>()
        connection.prepareStatement(sql).use { statement ->
            if (timetableId != null) statement.setString(1, timetableId)
            statement.executeQuery().use { rs ->
                while (rs.next()) {
                    result += SubjectDto(
                        id = rs.getString("id"),
                        name = rs.getString("name") ?: "",
                        timetableId = rs.getString("timetable_id") ?: "",
                        type = rs.getString("type") ?: "COM_A",
                        field = rs.getString("field"),
                        selectCategory = rs.getString("select_category"),
                        nature = rs.getString("nature"),
                        credit = rs.getDouble("credit").toFloat(),
                        school = rs.getString("school"),
                        countInSpa = rs.getInt("count_in_spa") != 0,
                        code = rs.getString("code"),
                        key = rs.getString("subject_key"),
                        teacher = rs.getString("teacher"),
                        externalCourseId = rs.getString("external_course_id"),
                        taskNumber = rs.getString("task_number"),
                        selectionRequestId = rs.getString("selection_request_id"),
                        createdAt = rs.getLong("created_at"),
                        color = rs.getInt("color"),
                    )
                }
            }
        }
        return result
    }

    @Synchronized
    fun loadEvents(timetableId: String? = null): List<EventDto> {
        val sql = buildString {
            append(
                """
                SELECT id, type, name, place, teacher, subject_id, timetable_id, from_ts, to_ts,
                       from_number, last_number, created_at, color
                FROM events
                """.trimIndent(),
            )
            if (timetableId != null) append("\nWHERE timetable_id = ?")
            append("\nORDER BY from_ts, id")
        }
        val result = mutableListOf<EventDto>()
        connection.prepareStatement(sql).use { statement ->
            if (timetableId != null) statement.setString(1, timetableId)
            statement.executeQuery().use { rs ->
                while (rs.next()) {
                    result += EventDto(
                        id = rs.getString("id"),
                        type = rs.getString("type") ?: "OTHER",
                        name = rs.getString("name") ?: "",
                        place = rs.getString("place"),
                        teacher = rs.getString("teacher"),
                        subjectId = rs.getString("subject_id") ?: "",
                        timetableId = rs.getString("timetable_id") ?: "",
                        from = rs.getLong("from_ts"),
                        to = rs.getLong("to_ts"),
                        fromNumber = rs.getInt("from_number"),
                        lastNumber = rs.getInt("last_number"),
                        createdAt = rs.getLong("created_at"),
                        color = rs.getInt("color"),
                    )
                }
            }
        }
        return result
    }

    private fun loadEventDetails(): Map<String, DesktopEventDetails> =
        connection.prepareStatement("SELECT event_id, note, manual FROM desktop_event_details").use { statement ->
            statement.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) {
                        put(rs.getString("event_id"), DesktopEventDetails(rs.getString("note"), rs.getBoolean("manual")))
                    }
                }
            }
        }

    @Synchronized
    override fun close() {
        connection.close()
    }

    private fun createSchema() {
        connection.createStatement().use { statement ->
            statement.execute(
                """
                CREATE TABLE IF NOT EXISTS schema_version (
                    version INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            statement.execute(
                """
                CREATE TABLE IF NOT EXISTS timetables (
                    id TEXT PRIMARY KEY,
                    name TEXT,
                    code TEXT,
                    start_time INTEGER NOT NULL,
                    end_time INTEGER NOT NULL,
                    created_at INTEGER NOT NULL,
                    provider_id TEXT,
                    periods_json TEXT NOT NULL
                )
                """.trimIndent(),
            )
            statement.execute(
                """
                CREATE TABLE IF NOT EXISTS subjects (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    timetable_id TEXT NOT NULL,
                    type TEXT NOT NULL,
                    field TEXT,
                    select_category TEXT,
                    nature TEXT,
                    credit REAL NOT NULL,
                    school TEXT,
                    count_in_spa INTEGER NOT NULL,
                    code TEXT,
                    subject_key TEXT,
                    teacher TEXT,
                    external_course_id TEXT,
                    task_number TEXT,
                    selection_request_id TEXT,
                    created_at INTEGER NOT NULL,
                    color INTEGER NOT NULL,
                    FOREIGN KEY(timetable_id) REFERENCES timetables(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            statement.execute(
                """
                CREATE TABLE IF NOT EXISTS events (
                    id TEXT PRIMARY KEY,
                    type TEXT NOT NULL,
                    name TEXT NOT NULL,
                    place TEXT,
                    teacher TEXT,
                    subject_id TEXT,
                    timetable_id TEXT NOT NULL,
                    from_ts INTEGER NOT NULL,
                    to_ts INTEGER NOT NULL,
                    from_number INTEGER NOT NULL,
                    last_number INTEGER NOT NULL,
                    created_at INTEGER NOT NULL,
                    color INTEGER NOT NULL,
                    FOREIGN KEY(timetable_id) REFERENCES timetables(id) ON DELETE CASCADE,
                    FOREIGN KEY(subject_id) REFERENCES subjects(id) ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            // 加法表：旧 v1 课表数据库可直接打开；共享 DTO 与版本保持不变。
            statement.execute(
                """
                CREATE TABLE IF NOT EXISTS desktop_event_details (
                    event_id TEXT PRIMARY KEY,
                    note TEXT NOT NULL,
                    manual INTEGER NOT NULL,
                    FOREIGN KEY(event_id) REFERENCES events(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
        }

        val version = connection.createStatement().use { statement ->
            statement.executeQuery("SELECT version FROM schema_version LIMIT 1").use { rs ->
                if (rs.next()) rs.getInt(1) else null
            }
        }
        when {
            version == null -> connection.prepareStatement(
                "INSERT INTO schema_version(version) VALUES (?)",
            ).use { it.setInt(1, SCHEMA_VERSION); it.executeUpdate() }
            version != SCHEMA_VERSION -> throw IllegalStateException(
                "不支持的桌面数据库版本：$version，期望 $SCHEMA_VERSION",
            )
        }
    }

    private fun insertTimetables(timetables: List<TimetableDto>) {
        if (timetables.isEmpty()) return
        connection.prepareStatement(
            """
            INSERT INTO timetables(
                id, name, code, start_time, end_time, created_at, provider_id, periods_json
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { statement ->
            timetables.forEach { dto ->
                statement.setString(1, dto.id)
                statement.setString(2, dto.name)
                statement.setString(3, dto.code)
                statement.setLong(4, dto.startTime)
                statement.setLong(5, dto.endTime)
                statement.setLong(6, dto.createdAt)
                statement.setString(7, dto.providerId)
                statement.setString(8, gson.toJson(dto.periods))
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }

    private fun insertSubjects(subjects: List<SubjectDto>) {
        if (subjects.isEmpty()) return
        connection.prepareStatement(
            """
            INSERT INTO subjects(
                id, name, timetable_id, type, field, select_category, nature, credit, school,
                count_in_spa, code, subject_key, teacher, external_course_id, task_number,
                selection_request_id, created_at, color
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { statement ->
            subjects.forEach { dto ->
                statement.setString(1, dto.id)
                statement.setString(2, dto.name)
                statement.setString(3, dto.timetableId)
                statement.setString(4, dto.type)
                statement.setString(5, dto.field)
                statement.setString(6, dto.selectCategory)
                statement.setString(7, dto.nature)
                statement.setDouble(8, dto.credit.toDouble())
                statement.setString(9, dto.school)
                statement.setInt(10, if (dto.countInSpa) 1 else 0)
                statement.setString(11, dto.code)
                statement.setString(12, dto.key)
                statement.setString(13, dto.teacher)
                statement.setString(14, dto.externalCourseId)
                statement.setString(15, dto.taskNumber)
                statement.setString(16, dto.selectionRequestId)
                statement.setLong(17, dto.createdAt)
                statement.setInt(18, dto.color)
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }

    private fun insertEvents(events: List<EventDto>) {
        if (events.isEmpty()) return
        connection.prepareStatement(
            """
            INSERT INTO events(
                id, type, name, place, teacher, subject_id, timetable_id, from_ts, to_ts,
                from_number, last_number, created_at, color
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { statement ->
            events.forEach { dto ->
                statement.setString(1, dto.id)
                statement.setString(2, dto.type)
                statement.setString(3, dto.name)
                statement.setString(4, dto.place)
                statement.setString(5, dto.teacher)
                statement.setString(6, dto.subjectId.takeIf { it.isNotBlank() })
                statement.setString(7, dto.timetableId)
                statement.setLong(8, dto.from)
                statement.setLong(9, dto.to)
                statement.setInt(10, dto.fromNumber)
                statement.setInt(11, dto.lastNumber)
                statement.setLong(12, dto.createdAt)
                statement.setInt(13, dto.color)
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }

    private fun decodePeriods(timetableId: String, json: String?): List<TimePeriodDto> {
        if (json.isNullOrBlank()) {
            throw TimetableStoreException("课表 $timetableId 的 periods_json 为空")
        }
        val periods = try {
            gson.fromJson(json, Array<TimePeriodDto>::class.java)
        } catch (e: RuntimeException) {
            throw TimetableStoreException(
                "课表 $timetableId 的 periods_json 无法解析：${e.message}",
                e,
            )
        }
        if (periods == null || periods.isEmpty()) {
            throw TimetableStoreException("课表 $timetableId 的 periods_json 不是非空数组")
        }
        return periods.toList()
    }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}
