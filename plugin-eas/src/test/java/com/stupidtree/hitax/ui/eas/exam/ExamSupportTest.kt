package com.stupidtree.hitax.ui.eas.exam

import com.stupidtree.hitax.data.model.eas.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ExamSupportTest {

    @Test
    fun shouldShowExamTypeMatchesUpstreamCampusAndTypeRules() {
        val shenzhenFinal = ExamItem().apply {
            campusName = "深圳校区"
            examType = "期末"
        }
        val shenzhenMidterm = ExamItem().apply {
            campusName = "深圳校区"
            examType = "期中"
        }
        val benbuFinal = ExamItem().apply {
            campusName = "哈尔滨本部"
            examType = "期末"
        }
        assertFalse(ExamSupport.shouldShowExamType(shenzhenFinal))
        assertTrue(ExamSupport.shouldShowExamType(shenzhenMidterm))
        assertTrue(ExamSupport.shouldShowExamType(benbuFinal))
    }

    @Test
    fun parseExamDateTimeRangeRejectsInvalidAndReversedRanges() {
        val utc = TimeZone.getTimeZone("UTC")
        assertNotNull(ExamSupport.parseExamDateTimeRange("2026-06-20", "09:00-11:00", utc))
        assertNull(ExamSupport.parseExamDateTimeRange("2026-06-20", "11:00-09:00", utc))
        assertNull(ExamSupport.parseExamDateTimeRange("", "09:00-11:00", utc))
    }

    @Test
    fun planImportDeduplicatesAgainstExistingAndWithinBatch() {
        val utc = TimeZone.getTimeZone("UTC")
        val exam1 = ExamItem().apply {
            courseName = "数据结构"
            examDate = "2026-06-20"
            examTime = "09:00-11:00"
            examLocation = "T2301"
        }
        val exam1Dup = ExamItem().apply {
            courseName = "[考试] 数据结构"
            examDate = "2026-06-20"
            examTime = "09:00-11:00"
            examLocation = "T2301"
        }
        val exam2 = ExamItem().apply {
            courseName = "操作系统"
            examDate = "2026-06-22"
            examTime = "14:00-16:00"
            examLocation = "T3204"
        }
        val invalid = ExamItem().apply {
            courseName = "无时间"
            examDate = ""
            examTime = ""
        }
        val existingEvent = ExamSupport.toExamEventItem(exam1, "t1", utc)!!
        val plan = ExamSupport.planImport(
            exams = listOf(exam1, exam1Dup, exam2, invalid),
            timetableId = "t1",
            existingEvents = listOf(existingEvent),
            timeZone = utc,
        )
        assertEquals(4, plan.totalCount)
        assertEquals(1, plan.toInsert.size)
        assertEquals("[考试] 操作系统", plan.toInsert.single().name)
        assertEquals(2, plan.duplicateCount)
        assertEquals(1, plan.invalidCount)
    }
}
