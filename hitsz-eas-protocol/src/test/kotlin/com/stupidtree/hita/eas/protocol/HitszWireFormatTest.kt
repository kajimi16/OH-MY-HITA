package com.stupidtree.hita.eas.protocol

import com.stupidtree.hita.desktop.eas.hitsz.HitszEasClient
import com.stupidtree.hita.desktop.eas.hitsz.HitszSnapshotMapper
import com.stupidtree.hita.desktop.eas.hitsz.HitszTerm
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HitszWireFormatTest {
    @Test fun sessionExpiryRecognizesRedirectHtmlAndJsonButNotAnOrdinaryEmptyResponse() {
        assertTrue(HitszWireFormat.isExpired(302, ""))
        assertTrue(HitszWireFormat.isExpired(200, "\uFEFF <html>统一身份认证</html>"))
        assertTrue(HitszWireFormat.isExpired(200, """{"code":"403"}"""))
        assertFalse(HitszWireFormat.isExpired(200, """{"code":200,"content":[]}"""))
        assertEquals(200, HitszWireFormat.responseCode("""{"code":"200"}"""))
    }

    @Test fun termEnvelopeDeduplicatesAndPreservesAndroidServerOrder() {
        val input = """{"data":{"rows":[{"XN":"2040-2041","XQ":"1"},
            {"xn":"2040-2041","xq":"2","isCurrent":true,"startDate":"2041-02-25T00:00:00"},
            {"XN":"2040-2041","XQ":"2"},{"XN":"2040-2041"}]}}"""
        assertEquals(listOf("1", "2"), HitszWireFormat.parseTerms(input, false)!!.map { it.termCode })
        val desktop = HitszWireFormat.parseTerms(input)!!
        assertEquals(listOf("2", "1"), desktop.map { it.termCode })
        assertEquals("2041-02-25", desktop.first().startDate)
        assertNull(HitszWireFormat.parseTerms("<html>error</html>"))
    }

    @Test fun scheduleRowUsesDateIndependentWeekBitsAndPlatformFallback() {
        val input = """{"KEY":"xq3_jc4","JSJC":5,"KCMC":"Synthetic Algebra","SKJS":"Test Teacher","JXCDMC":"Demo 101","ZC":"011010"}"""
        val row = HitszWireFormat.parseJsonElement(input)!!.asJsonObject
        val course = HitszWireFormat.parseFlatCourse(row)!!
        assertEquals("Synthetic Algebra", course.name)
        assertEquals(3, course.dayOfWeek)
        assertEquals(4, course.beginPeriod)
        assertEquals(2, course.durationPeriods)
        assertEquals(listOf(1, 2, 4), course.weeks)
        assertEquals(listOf(1, 3, 5), HitszWireFormat.parseWeeks("1-5单周"))
        row.remove("ZC")
        assertEquals(listOf(7), HitszWireFormat.parseFlatCourse(row, listOf(7))!!.weeks)
        assertEquals(emptyList<Int>(), HitszWireFormat.parseFlatCourse(row, emptyList())!!.weeks)
    }

    @Test fun pureJvmSnapshotProducesStableIdsAndHostDtos() {
        val term = HitszTerm("2040-2041", "1", "Autumn", "Autumn", startDate = LocalDate.of(2040, 9, 3))
        val body = """{"content":[{"KEY":"xq2_jc1","KSJC":1,"JSJC":2,"KCMC":"Synthetic Algebra","ZC":"011"}]}"""
        val parsed = HitszEasClient.parseTimetable(body, term)
        val first = HitszSnapshotMapper.toSnapshot(parsed, zone = ZoneId.of("Asia/Shanghai"), nowMillis = 42)
        val second = HitszSnapshotMapper.toSnapshot(parsed, zone = ZoneId.of("Asia/Shanghai"), nowMillis = 43)
        assertEquals(1, first.snapshot.timetables.size)
        assertEquals(1, first.subjects.size)
        assertEquals(2, first.events.size)
        assertEquals(first.events.map { it.id }, second.events.map { it.id })
        assertEquals(listOf("CLASS", "CLASS"), first.events.map { it.type })
        assertEquals(7 * 24 * 60 * 60 * 1000L, first.events[1].from - first.events[0].from)
    }
}
