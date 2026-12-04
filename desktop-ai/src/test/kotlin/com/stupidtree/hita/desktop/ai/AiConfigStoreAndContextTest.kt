package com.stupidtree.hita.desktop.ai

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.ai.context.CampusContextCollector
import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import com.stupidtree.hita.desktop.ai.model.ChatMessage
import com.stupidtree.hita.desktop.ai.model.ChatRole
import com.stupidtree.hita.desktop.ai.security.AiSecretRedactor
import com.stupidtree.hita.desktop.ai.store.AiConfigStore
import com.stupidtree.hita.desktop.ai.store.AiHistoryStore
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.ZoneId
import java.time.ZonedDateTime

class AiConfigStoreAndContextTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun configStoreSavesLoadsRestrictsPermissionsAndWipesCleanly() {
        val filesDir = temp.newFolder("ai-plugin-files")
        val store = AiConfigStore(filesDir)
        val testCredential = "demo-cred-" + "alpha-77"

        val saved = AiEndpointConfig(
            baseUrl = "https://api.deepseek.com/v1/",
            model = "deepseek-chat",
            credential = testCredential,
            includeCampusContext = true,
        )
        // toString 绝不能暴露明文凭据
        assertFalse(saved.toString().contains(testCredential))
        assertTrue(saved.toString().contains("<redacted:"))

        store.save(saved)
        assertTrue(store.preferencesStorageFile().isFile)
        assertTrue(store.credentialStorageFile().isFile)
        // 偏好文件不包含凭据原文
        assertFalse(store.preferencesStorageFile().readText().contains(testCredential))

        // POSIX 系统下校验 600 权限
        runCatching {
            val perms = Files.getPosixFilePermissions(store.credentialStorageFile().toPath())
            assertEquals("rw-------", PosixFilePermissions.toString(perms))
        }

        val loaded = store.load()
        assertEquals("https://api.deepseek.com/v1", loaded.baseUrl)
        assertEquals("deepseek-chat", loaded.model)
        assertEquals(testCredential, loaded.credential)
        assertTrue(loaded.includeCampusContext)

        // 仅清除凭据：删除凭据文件但保留端点偏好
        store.clearCredential()
        assertFalse(store.credentialStorageFile().exists())
        val afterClearCred = store.load()
        assertEquals("", afterClearCred.credential)
        assertEquals("deepseek-chat", afterClearCred.model)

        // 一键清除全部：两个配置文件全部物理删除
        store.clearAll()
        assertFalse(store.preferencesStorageFile().exists())
        assertFalse(store.credentialStorageFile().exists())
    }

    @Test
    fun historyStorePersistsAndClearsMultiTurnMessages() {
        val filesDir = temp.newFolder("ai-history-files")
        val store = AiHistoryStore(filesDir)
        val messages = listOf(
            ChatMessage("u-1", ChatRole.USER, "今天有什么课？", 1000L, contextAttached = true),
            ChatMessage("a-1", ChatRole.ASSISTANT, "上午有操作系统，下午有计算机网络。", 2000L),
            ChatMessage("s-1", ChatRole.SYSTEM, "不应持久化的系统提示词", 500L),
            ChatMessage("a-2", ChatRole.ASSISTANT, "半成品流式消息", 3000L, isStreaming = true),
        )

        store.save(messages)
        val reloaded = store.load()
        assertEquals(2, reloaded.size)
        assertEquals("今天有什么课？", reloaded[0].content)
        assertTrue(reloaded[0].contextAttached)
        assertEquals("上午有操作系统，下午有计算机网络。", reloaded[1].content)

        store.clear()
        assertFalse(store.storageFile().exists())
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun contextCollectorReadsLocalSqliteTimetableReadOnlyAndAggregatesAgendaDdls() {
        val dataDir = temp.newFolder("desktop-data-root")
        val dbFile = File(dataDir, "hita.db")
        val pluginFilesDir = File(dataDir, "plugins/com.stupidtree.hita.desktop.ai").apply { mkdirs() }
        val now = millis(2026, 12, 4, 10, 15)

        TimetableStore(dbFile.toPath()).use { store ->
            store.save(
                TimetableBundle(
                    snapshot = TimetableSnapshotDto(
                        schemaVersion = 1,
                        timetables = listOf(
                            TimetableDto(
                                id = "tt-2026-fall",
                                name = "2026秋季学期",
                                startTime = millis(2026, 9, 1, 0, 0),
                                endTime = millis(2026, 12, 31, 23, 59),
                                periods = TimetableDefaults.periods(),
                            ),
                        ),
                    ),
                    subjects = listOf(
                        SubjectDto(id = "sub-c-1", name = "高等数学", timetableId = "tt-2026-fall"),
                        SubjectDto(id = "sub-c-2", name = "操作系统", timetableId = "tt-2026-fall"),
                        SubjectDto(id = "sub-c-3", name = "计算机网络", timetableId = "tt-2026-fall"),
                        SubjectDto(id = "sub-c-4", name = "编译原理实验", timetableId = "tt-2026-fall"),
                    ),
                    events = listOf(
                        event("c-1", "高等数学", "T2-101", "张老师", millis(2026, 12, 4, 8, 0), millis(2026, 12, 4, 9, 45), 1, 2),
                        event("c-2", "操作系统", "T3-201", "李老师", millis(2026, 12, 4, 10, 0), millis(2026, 12, 4, 11, 45), 3, 2),
                        event("c-3", "计算机网络", "T4-305", "王老师", millis(2026, 12, 4, 14, 0), millis(2026, 12, 4, 15, 45), 5, 2),
                        event("c-4", "编译原理实验", "实训楼402", "赵老师", millis(2026, 12, 6, 10, 0), millis(2026, 12, 6, 11, 45), 3, 2),
                    ),
                ),
            )
        }

        val agenda = listOf(
            DesktopAgendaItem(
                id = "ddl-done",
                title = "已完成实验一",
                dueMillis = millis(2026, 12, 4, 8, 0),
                sourceLabel = "Grader",
                status = DesktopAgendaStatus.DONE,
            ),
            DesktopAgendaItem(
                id = "ddl-pending",
                title = "OS Lab 3 内存管理",
                subtitle = "提交源码与报告",
                dueMillis = millis(2026, 12, 4, 23, 59),
                sourceLabel = "Grader",
                status = DesktopAgendaStatus.PENDING,
            ),
            DesktopAgendaItem(
                id = "ddl-overdue",
                title = "网络抓包分析",
                dueMillis = millis(2026, 12, 4, 9, 0),
                sourceLabel = "GeniusTA",
                status = DesktopAgendaStatus.PENDING,
            ),
        )

        val resolvedDb = CampusContextCollector.defaultDatabaseFileFromPluginFilesDir(pluginFilesDir)
        assertEquals(dbFile.canonicalFile, resolvedDb?.canonicalFile)

        val collector = CampusContextCollector(
            agendaProvider = { agenda },
            databaseFileProvider = { resolvedDb },
            clockMillis = { now },
            zoneId = zone,
        )
        val snapshot = collector.collect()

        assertTrue(snapshot.timetableAvailable)
        assertEquals("2026秋季学期", snapshot.timetableName)
        assertEquals(3, snapshot.todayCourses.size)
        assertEquals(1, snapshot.upcomingWeekCourses.size)
        assertEquals(2, snapshot.activeAgendaCount)
        assertEquals(
            listOf("ddl-overdue", "ddl-pending", "ddl-done"),
            snapshot.agendaEntries.map { it.item.id },
        )

        val prompt = collector.buildSystemPrompt(snapshot)
        assertTrue(prompt.contains("2026秋季学期"))
        assertTrue(prompt.contains("高等数学"))
        assertTrue(prompt.contains("[已结束]"))
        assertTrue(prompt.contains("操作系统"))
        assertTrue(prompt.contains("[进行中]"))
        assertTrue(prompt.contains("计算机网络"))
        assertTrue(prompt.contains("[待上课]"))
        assertTrue(prompt.contains("编译原理实验"))
        assertTrue(prompt.contains("[已逾期] 网络抓包分析"))
        assertTrue(prompt.contains("OS Lab 3 内存管理（提交源码与报告）"))
    }

    @Test
    fun contextCollectorGracefullyDegradesWhenDatabaseIsMissing() {
        val collector = CampusContextCollector(
            agendaProvider = {
                listOf(
                    DesktopAgendaItem(
                        id = "ddl-1",
                        title = "软件工程周报",
                        dueMillis = millis(2026, 12, 5, 22, 0),
                        sourceLabel = "待办",
                    ),
                )
            },
            databaseFileProvider = { null },
            clockMillis = { millis(2026, 12, 4, 15, 0) },
            zoneId = zone,
        )

        val snapshot = collector.collect()
        assertFalse(snapshot.timetableAvailable)
        assertTrue(snapshot.todayCourses.isEmpty())
        assertEquals(1, snapshot.activeAgendaCount)
        assertTrue(snapshot.renderedPromptBlock.contains("软件工程周报"))
    }

    @Test
    fun redactorMasksDisplayAndScrubsBearerValues() {
        val sampleCred = "demo-cred-" + "123456"
        assertEquals("dem••••••456", AiSecretRedactor.maskForDisplay(sampleCred))
        assertEquals("未配置", AiSecretRedactor.maskForDisplay("  "))

        val raw = "HTTP error with Bearer demo-hdr-xyz99 and raw=$sampleCred"
        val scrubbed = AiSecretRedactor.redact(raw, sampleCred)
        assertFalse(scrubbed.contains(sampleCred))
        assertFalse(scrubbed.contains("demo-hdr-xyz99"))
        assertTrue(scrubbed.contains("[REDACTED]"))
    }

    private fun event(
        id: String,
        name: String,
        place: String,
        teacher: String,
        from: Long,
        to: Long,
        fromNumber: Int,
        lastNumber: Int,
    ) = EventDto(
        id = id,
        type = "CLASS",
        name = name,
        place = place,
        teacher = teacher,
        subjectId = "sub-$id",
        timetableId = "tt-2026-fall",
        from = from,
        to = to,
        fromNumber = fromNumber,
        lastNumber = lastNumber,
    )

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
}
