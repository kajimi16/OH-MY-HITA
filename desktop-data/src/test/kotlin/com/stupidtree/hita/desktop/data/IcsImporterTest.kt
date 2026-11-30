package com.stupidtree.hita.desktop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneId
import java.time.ZonedDateTime

class IcsImporterTest {

    private val importer = IcsImporter()
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun importsFixtureWithFoldedSummaryTimesAndLocations() {
        val outcome = importer.import(fixture(), "tt-ics", "测试课表")
        val bundle = outcome.bundle

        assertEquals(2, outcome.result.importedCount)
        assertEquals("测试课表", outcome.result.timetableName)
        assertEquals(2, bundle.events.size)
        assertEquals(2, bundle.subjects.size)

        val first = bundle.events.first()
        assertEquals("event-1", first.id)
        assertEquals("高等数学", first.name)
        assertEquals("教学楼A101", first.place)
        assertEquals(at(2026, 9, 1, 8, 30), first.from)
        assertEquals(at(2026, 9, 1, 9, 20), first.to)
        assertEquals(1, first.fromNumber)
        assertEquals(1, first.lastNumber)
        assertEquals("CLASS", first.type)

        val second = bundle.events[1]
        assertEquals("event-2", second.id)
        assertEquals("大学英语", second.name)
        assertEquals("教学楼B202", second.place)
        assertEquals(2, second.fromNumber)
        assertEquals(1, second.lastNumber)

        assertEquals("测试课表", bundle.snapshot.timetables.single().name)
        assertEquals(at(2026, 9, 1, 8, 30), bundle.snapshot.timetables.single().startTime)
        assertEquals(at(2026, 9, 1, 10, 15), bundle.snapshot.timetables.single().endTime)
        assertEquals(12, bundle.snapshot.timetables.single().periods.size)
    }

    @Test
    fun importsFromPathAndUsesFileNameAsTimetableName() {
        val source = javaClass.classLoader!!.getResource("fixtures/simple.ics.txt")!!.readText()
        val dir = Files.createTempDirectory("ics-path")
        val path = dir.resolve("simple.ics")
        try {
            Files.writeString(path, source)
            val outcome = importer.import(path, "tt-path")
            assertEquals(2, outcome.result.importedCount)
            assertEquals("simple", outcome.result.timetableName)
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(dir)
        }
    }

    @Test
    fun missingUidProducesStableEventId() {
        val text = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            SUMMARY:无 UID 事件
            DTSTART;TZID=Asia/Shanghai:20260902T083000
            DTEND;TZID=Asia/Shanghai:20260902T092000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val first = importer.import(text, "tt-stable").bundle.events.single().id
        val second = importer.import(text, "tt-stable").bundle.events.single().id
        assertEquals(first, second)
        assertTrue(first.isNotBlank())
    }

    @Test
    fun unsupportedDateFormatReturnsExplicitError() {
        val text = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:bad-date
            SUMMARY:坏时间
            DTSTART;TZID=Asia/Shanghai:2026-09-01T08:30:00
            DTEND;TZID=Asia/Shanghai:2026-09-01T09:20:00
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val error = assertThrows(IcsImportException::class.java) {
            importer.import(text, "tt-bad")
        }
        assertTrue(error.message!!.contains("不支持的 DTSTART 时间格式"))
    }

    @Test
    fun missingEndReturnsExplicitError() {
        val text = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:no-end
            SUMMARY:缺结束
            DTSTART;TZID=Asia/Shanghai:20260901T083000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val error = assertThrows(IcsImportException::class.java) {
            importer.import(text, "tt-no-end")
        }
        assertTrue(error.message!!.contains("DTEND"))
    }

    @Test
    fun rruleIsRejectedRatherThanSilentlyDropped() {
        val text = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:repeat
            SUMMARY:重复课
            DTSTART;TZID=Asia/Shanghai:20260901T083000
            DTEND;TZID=Asia/Shanghai:20260901T092000
            RRULE:FREQ=WEEKLY;COUNT=16
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val error = assertThrows(IcsImportException::class.java) {
            importer.import(text, "tt-repeat")
        }
        assertTrue(error.message!!.contains("RRULE"))
    }

    private fun fixture(): String =
        javaClass.classLoader!!.getResource("fixtures/simple.ics.txt")!!.readText()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
}
