package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableMergeStrategy
import com.stupidtree.hita.desktop.data.TimetableMerger
import com.stupidtree.hita.desktop.data.TimetableStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class HitszTimetableMapperAndStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun mapperProducesAccurateTimestampsPreviewAndIdempotentSqliteMerge() {
        val term = HitszTerm(
            yearCode = "2026-2027",
            termCode = "1",
            termName = "秋季学期",
            displayName = "2026-2027 秋季学期",
            isCurrent = true,
            startDate = LocalDate.of(2026, 9, 7),
        )
        val timetable = HitszTermTimetable(
            term = term,
            termStartDate = LocalDate.of(2026, 9, 7),
            courses = listOf(
                HitszCourseEntry(
                    code = "CS3001",
                    name = "操作系统",
                    teacher = "张老师",
                    classroom = "T3-201",
                    dayOfWeek = 1,
                    beginPeriod = 1,
                    durationPeriods = 2,
                    weeks = listOf(1, 2, 3),
                ),
                HitszCourseEntry(
                    code = "CS3002",
                    name = "计算机网络",
                    teacher = "李老师",
                    classroom = "G402",
                    dayOfWeek = 3,
                    beginPeriod = 5,
                    durationPeriods = 2,
                    weeks = listOf(1, 3),
                ),
            ),
        )

        val preview = HitszTimetableMapper.buildPreview(timetable)
        assertEquals(2, preview.uniqueCourseCount)
        assertEquals(5, preview.totalEventCount)
        assertEquals(1, preview.minWeek)
        assertEquals(3, preview.maxWeek)
        assertEquals("周一 第1-2节 · 第1-3周", preview.courses[0].scheduleText)
        assertEquals("周三 第5-6节 · 第1,3周", preview.courses[1].scheduleText)

        val req = HitszTimetableMapper.toImportRequest(
            timetable = timetable,
            mode = DesktopTimetableImportMode.UPSERT,
            zone = zone,
            nowMillis = 1_760_000_000_000L,
        )
        val ttDto = req.snapshot.timetables.single()
        assertEquals("hitsz-eas-2026-2027-1", ttDto.id)
        assertEquals(HitszTimetableMapper.PROVIDER_ID, ttDto.providerId)
        assertEquals(TimetableDefaults.periods(), ttDto.periods)
        assertEquals(2, req.subjects.size)
        assertEquals(5, req.events.size)

        // 第 1 周周一 1-2 节：2026-09-07 08:30 - 10:15 Asia/Shanghai
        val firstOs = req.events.first { it.name == "操作系统" }
        assertEquals(millis(2026, 9, 7, 8, 30), firstOs.from)
        assertEquals(millis(2026, 9, 7, 10, 15), firstOs.to)
        assertEquals(1, firstOs.fromNumber)
        assertEquals(2, firstOs.lastNumber)
        assertEquals("T3-201", firstOs.place)
        assertEquals("张老师", firstOs.teacher)

        // 真实写入桌面端 TimetableStore，验证首次导入与重复 UPSERT 幂等去重
        val db = temp.newFile("timetable.db")
        TimetableStore(db.toPath()).use { store ->
            val incoming = TimetableBundle(req.snapshot, req.subjects, req.events)
            var firstMerge: com.stupidtree.hita.desktop.data.TimetableMergeResult? = null
            store.update { existing ->
                TimetableMerger.merge(existing, incoming, TimetableMergeStrategy.UPSERT).also { firstMerge = it }.bundle
            }
            assertEquals(5, firstMerge!!.addedEvents)
            assertEquals(0, firstMerge!!.skippedDuplicates)

            var secondMerge: com.stupidtree.hita.desktop.data.TimetableMergeResult? = null
            store.update { existing ->
                TimetableMerger.merge(existing, incoming, TimetableMergeStrategy.UPSERT).also { secondMerge = it }.bundle
            }
            assertEquals(0, secondMerge!!.addedEvents)
            assertEquals(0, secondMerge!!.updatedEvents)
            assertEquals(5, secondMerge!!.skippedDuplicates)
        }
    }

    @Test
    fun sessionStorePersistsReloadsAndWipesCredentialsCleanly() {
        val dir = temp.newFolder("plugin-files")
        val store = HitszSessionStore(dir)
        val session = HitszEasSession(
            baseUrl = HitszEasPolicy.DIRECT_BASE_URL,
            cookies = mapOf("JSESSIONID" to "test-store-token-01", "route" to "test-route-01"),
            verifiedAtMillis = 1_760_000_000_000L,
            profile = HitszStudentProfile(displayName = "测试同学", maskedStudentId = "20****01"),
        )

        store.save(session)
        assertTrue(store.sessionFilePath().isFile)
        assertEquals(dir.canonicalPath, store.sessionFilePath().parentFile.canonicalPath)

        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals(session.baseUrl, loaded!!.baseUrl)
        assertEquals(session.cookies, loaded.cookies)
        assertEquals("测试同学", loaded.profile?.displayName)

        assertTrue(store.clear())
        assertFalse(store.sessionFilePath().exists())
        assertNull(store.load())

        // 拒绝保存非白名单域名会话
        val badHostSession = session.copy(baseUrl = "https://evil.example.com")
        assertThrows(HitszEasException.Protocol::class.java) {
            store.save(badHostSession)
        }
    }

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
}
