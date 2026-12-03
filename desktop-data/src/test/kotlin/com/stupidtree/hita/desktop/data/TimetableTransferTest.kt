package com.stupidtree.hita.desktop.data

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hitax.data.model.timetable.IcsEventRecord
import com.stupidtree.hitax.data.model.timetable.IcsTimetableMeta
import com.stupidtree.hitax.data.model.timetable.TimetableIcsCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime

class TimetableTransferTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun androidEncodedIcsRoundTripsLosslesslyIntoDesktopAndSqlite() {
        val ics = TimetableIcsCodec.encode(
            meta = IcsTimetableMeta(timetableId = "tt-android-1", timetableName = "2026秋季"),
            events = listOf(
                IcsEventRecord(
                    uid = "hita-event-1@ohmyhita",
                    name = "操作系统",
                    place = "T3-301",
                    teacher = "陈老师",
                    type = "CLASS",
                    fromMillis = millis(2026, 9, 1, 8, 30),
                    toMillis = millis(2026, 9, 1, 10, 15),
                    fromNumber = 1,
                    lastNumber = 2,
                    subjectName = "操作系统",
                ),
            ),
        )

        val importer = IcsImporter()
        val outcome = importer.import(ics, "tt-android-1")
        assertEquals("2026秋季", outcome.result.timetableName)
        val ev = outcome.bundle.events.single()
        assertEquals("操作系统", ev.name)
        assertEquals("T3-301", ev.place)
        assertEquals("陈老师", ev.teacher)
        assertEquals("CLASS", ev.type)
        assertEquals(1, ev.fromNumber)
        assertEquals(2, ev.lastNumber)

        val db = Files.createTempFile("transfer-ics", ".db")
        try {
            TimetableStore(db).use { store ->
                store.save(outcome.bundle)
                val reloaded = store.load()
                assertEquals(1, reloaded.events.size)
                assertEquals("陈老师", reloaded.events.single().teacher)
                assertEquals("T3-301", reloaded.events.single().place)
            }
        } finally {
            Files.deleteIfExists(db)
        }
    }

    @Test
    fun legacyAndroidIcsWithRandomUidDeduplicatesCleanlyAndUpdatesChangedLocation() {
        val importer = IcsImporter()
        val legacyFirst = """
            BEGIN:VCALENDAR
            PRODID:-//StupidTree//HITA//EN
            VERSION:2.0
            BEGIN:VEVENT
            UID:random-101@hita
            DTSTART:20260901T003000Z
            DTEND:20260901T012000Z
            SUMMARY:高等数学
            LOCATION:正心12 李老师
            END:VEVENT
            BEGIN:VEVENT
            UID:random-102@hita
            DTSTART:20260901T020000Z
            DTEND:20260901T025000Z
            SUMMARY:体育
            LOCATION:null 
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val legacySecondUpdated = """
            BEGIN:VCALENDAR
            PRODID:-//StupidTree//HITA//EN
            VERSION:2.0
            BEGIN:VEVENT
            UID:random-999@hita
            DTSTART:20260901T003000Z
            DTEND:20260901T012000Z
            SUMMARY:高等数学
            LOCATION:致知楼201 李老师
            END:VEVENT
            BEGIN:VEVENT
            UID:random-998@hita
            DTSTART:20260901T020000Z
            DTEND:20260901T025000Z
            SUMMARY:体育
            LOCATION:null 
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val firstBundle = importer.import(legacyFirst, "tt-a", "我的课表").bundle
        assertEquals(null, firstBundle.events[1].place)
        assertEquals(null, firstBundle.events[1].teacher)

        val secondBundle = importer.import(legacySecondUpdated, "tt-b", "我的课表").bundle
        val merged = TimetableMerger.merge(firstBundle, secondBundle, TimetableMergeStrategy.UPSERT)

        assertEquals("tt-a", merged.timetableId)
        assertEquals(2, merged.bundle.events.size)
        assertEquals(0, merged.addedEvents)
        assertEquals(1, merged.updatedEvents)
        assertEquals(1, merged.skippedDuplicates)
        assertEquals("致知楼201", merged.bundle.events.first { it.name == "高等数学" }.place)

        val repeatSame = TimetableMerger.merge(merged.bundle, secondBundle, TimetableMergeStrategy.UPSERT)
        assertEquals(2, repeatSame.bundle.events.size)
        assertEquals(0, repeatSame.addedEvents)
        assertEquals(0, repeatSame.updatedEvents)
        assertEquals(2, repeatSame.skippedDuplicates)
    }

    @Test
    fun jsonSnapshotRoundTripAndInvalidJsonErrorsAreExplicit() {
        val from = millis(2026, 9, 2, 10, 0)
        val to = millis(2026, 9, 2, 11, 45)
        val bundle = TimetableBundle(
            snapshot = TimetableSnapshotDto(
                schemaVersion = 1,
                timetables = listOf(
                    TimetableDto(
                        id = "tt-json",
                        name = "JSON课表",
                        startTime = from,
                        endTime = to,
                        createdAt = 100L,
                        periods = TimetableDefaults.periods(),
                    ),
                ),
            ),
            subjects = listOf(
                SubjectDto(
                    id = "sub-json",
                    name = "机器学习",
                    timetableId = "tt-json",
                    teacher = "周老师",
                ),
            ),
            events = listOf(
                EventDto(
                    id = "ev-json",
                    type = "CLASS",
                    name = "机器学习",
                    place = "主楼305",
                    teacher = "周老师",
                    subjectId = "sub-json",
                    timetableId = "tt-json",
                    from = from,
                    to = to,
                    fromNumber = 2,
                    lastNumber = 2,
                ),
            ),
        )

        val json = TimetableTransferCodec.exportJson(bundle, exportedAtMillis = 123456L)
        val imported = TimetableTransferCodec.importJson(json)
        assertEquals(1, imported.events.size)
        assertEquals("机器学习", imported.events.single().name)
        assertEquals("周老师", imported.events.single().teacher)
        assertEquals(12, imported.snapshot.timetables.single().periods.size)

        val malformed = assertThrows(TimetableTransferException::class.java) {
            TimetableTransferCodec.importJson("{not valid json")
        }
        assertTrue(malformed.message!!.contains("损坏"))

        val wrongFormat = assertThrows(TimetableTransferException::class.java) {
            TimetableTransferCodec.importJson("""{"format":"other","schemaVersion":2}""")
        }
        assertTrue(wrongFormat.message!!.contains("不支持"))

        val emptyEvents = assertThrows(TimetableTransferException::class.java) {
            TimetableTransferCodec.importJson(
                """{"format":"oh-my-hita-timetable","schemaVersion":2,"bundle":{"snapshot":{"schemaVersion":1,"timetables":[{"id":"t1","periods":[{"fromHour":8,"fromMinute":30,"toHour":9,"toMinute":20}]}]},"subjects":[],"events":[]}}""",
            )
        }
        assertTrue(emptyEvents.message!!.contains("事件"))
    }

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
}
