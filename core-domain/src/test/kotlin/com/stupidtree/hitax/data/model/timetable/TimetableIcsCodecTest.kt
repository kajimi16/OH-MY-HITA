package com.stupidtree.hitax.data.model.timetable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableIcsCodecTest {

    @Test
    fun encodeProducesValidRfc5545LinesAndDeterministicUids() {
        val meta = IcsTimetableMeta(timetableId = "tt-2026-fall", timetableName = "2026秋季学期")
        val events = listOf(
            IcsEventRecord(
                name = "编译原理;实验",
                place = "荔园1栋,302",
                teacher = "王老师",
                type = "CLASS",
                fromMillis = 1_790_037_000_000L,
                toMillis = 1_790_040_000_000L,
                fromNumber = 1,
                lastNumber = 2,
                subjectName = "编译原理",
            ),
        )

        val first = TimetableIcsCodec.encode(meta, events)
        val second = TimetableIcsCodec.encode(meta, events)

        assertEquals(first, second)
        assertTrue(first.contains("BEGIN:VCALENDAR\r\n"))
        assertTrue(first.contains("END:VCALENDAR\r\n"))
        assertTrue(first.contains("X-HITA-SCHEMA:2\r\n"))
        assertTrue(first.contains("X-HITA-TIMETABLE-ID:tt-2026-fall\r\n"))
        assertTrue(first.contains("X-HITA-TIMETABLE-NAME:2026秋季学期\r\n"))
        assertTrue(first.contains("SUMMARY:编译原理\\;实验\r\n"))
        assertTrue(first.contains("LOCATION:荔园1栋\\,302\r\n"))
        assertTrue(first.contains("X-HITA-TEACHER:王老师\r\n"))
        assertTrue(first.contains("X-HITA-FROM-NUMBER:1\r\n"))
        assertTrue(first.contains("X-HITA-LAST-NUMBER:2\r\n"))
        first.split("\r\n").forEach { line ->
            assertTrue("Line exceeded 75 octets: $line", line.toByteArray(Charsets.UTF_8).size <= 75)
        }
    }

    @Test
    fun encodeSkipsBlankOrLiteralNullLocation() {
        val ics = TimetableIcsCodec.encode(
            IcsTimetableMeta("tt-1", "测试"),
            listOf(
                IcsEventRecord(
                    name = "体育",
                    place = "null",
                    teacher = " ",
                    fromMillis = 1_790_037_000_000L,
                    toMillis = 1_790_040_000_000L,
                ),
            ),
        )
        assertFalse(ics.contains("LOCATION:"))
        assertFalse(ics.contains("X-HITA-TEACHER:"))
    }

    @Test
    fun parseLegacyLocationHandlesCleanSingleAndCompoundStrings() {
        assertEquals("教学楼A101" to null, TimetableIcsCodec.parseLegacyLocation("教学楼A101", null))
        assertEquals("正心12" to "李老师", TimetableIcsCodec.parseLegacyLocation("正心12 李老师", null))
        assertEquals(null to null, TimetableIcsCodec.parseLegacyLocation("null ", null))
        assertEquals(null to "张老师", TimetableIcsCodec.parseLegacyLocation("null 张老师", null))
        assertEquals(null to "张老师", TimetableIcsCodec.parseLegacyLocation("null", "张老师"))
        assertEquals("正心 12" to "王老师", TimetableIcsCodec.parseLegacyLocation("正心 12", "王老师"))
    }
}
