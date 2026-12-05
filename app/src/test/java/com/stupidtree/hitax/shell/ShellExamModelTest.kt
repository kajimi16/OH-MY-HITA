package com.stupidtree.hitax.shell

import com.stupidtree.hitax.data.model.eas.ExamItem
import com.stupidtree.hitax.data.model.eas.TermItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ShellExamModelTest {

    @Test
    fun serializeAndDeserializeMemosPreservesFields() {
        val memo = ExamItem().apply {
            memoId = "memo-1"
            courseName = "编译原理"
            examDate = "2026-06-25"
            examTime = "09:00-11:00"
            examLocation = "T2101"
            examType = "期中"
            termName = "2025-2026春季"
            campusName = "深圳校区"
        }
        val json = ShellExamModel.serializeMemos(listOf(memo))
        val restored = ShellExamModel.deserializeMemos(json)
        assertEquals(1, restored.size)
        assertEquals("memo-1", restored.single().memoId)
        assertEquals("编译原理", restored.single().courseName)
        assertEquals("T2101", restored.single().examLocation)
    }

    @Test
    fun mergeAndFilterSeparatesMemosAndFiltersByTermAndType() {
        val springTerm = TermItem("2025-2026", "2025-2026学年", "2", "春季")
        val autumnTerm = TermItem("2025-2026", "2025-2026学年", "1", "秋季")

        val remoteMidterm = ExamItem().apply {
            courseName = "数据结构"
            examType = "期中"
            termName = "2025-2026学年春季"
        }
        val remoteFinal = ExamItem().apply {
            courseName = "计算机网络"
            examType = "期末"
            termName = "2025-2026学年春季"
        }
        val otherTermExam = ExamItem().apply {
            courseName = "高数"
            examType = "期末"
            termName = "2025-2026学年秋季"
        }
        val localMemo = ExamItem().apply {
            memoId = "memo-2"
            courseName = "自习模拟考"
            examType = "期中"
            termName = ""
            examDate = "2026-05-10"
        }

        val allSpring = ShellExamModel.mergeAndFilter(
            remoteExams = listOf(remoteMidterm, remoteFinal, otherTermExam),
            memos = listOf(localMemo),
            term = springTerm,
            examType = ShellExamType.ALL,
        )
        assertEquals(3, allSpring.size)
        assertFalse(allSpring[0].isMemo)
        assertFalse(allSpring[1].isMemo)
        assertTrue(allSpring[2].isMemo)

        val midtermSpring = ShellExamModel.mergeAndFilter(
            remoteExams = listOf(remoteMidterm, remoteFinal, otherTermExam),
            memos = listOf(localMemo),
            term = springTerm,
            examType = ShellExamType.MIDTERM,
        )
        assertEquals(listOf("数据结构", "自习模拟考"), midtermSpring.map { it.item.courseName })

        val finalAutumn = ShellExamModel.mergeAndFilter(
            remoteExams = listOf(remoteMidterm, remoteFinal, otherTermExam),
            memos = emptyList(),
            term = autumnTerm,
            examType = ShellExamType.FINAL,
        )
        assertEquals(listOf("高数"), finalAutumn.map { it.item.courseName })
    }

    @Test
    fun shouldShowExamTypeMatchesUpstreamRules() {
        val szFinal = ExamItem().apply { campusName = "深圳校区"; examType = "期末" }
        val szMidterm = ExamItem().apply { campusName = "深圳校区"; examType = "期中" }
        val benbuFinal = ExamItem().apply { campusName = "哈尔滨本部"; examType = "期末" }
        assertFalse(ShellExamModel.shouldShowExamType(szFinal))
        assertTrue(ShellExamModel.shouldShowExamType(szMidterm))
        assertTrue(ShellExamModel.shouldShowExamType(benbuFinal))
    }

    @Test
    fun parseExamDateTimeRangeAndPlanImportDeduplicateProperly() {
        val utc = TimeZone.getTimeZone("UTC")
        assertNotNull(ShellExamModel.parseExamDateTimeRange("2026-06-20", "09:00-11:00", utc))
        assertNull(ShellExamModel.parseExamDateTimeRange("2026-06-20", "11:00-09:00", utc))

        val e1 = ExamItem().apply {
            courseName = "数据结构"
            examDate = "2026-06-20"
            examTime = "09:00-11:00"
            examLocation = "T2301"
        }
        val e1Dup = ExamItem().apply {
            courseName = "[考试] 数据结构"
            examDate = "2026-06-20"
            examTime = "09:00-11:00"
            examLocation = "T2301"
        }
        val e2 = ExamItem().apply {
            courseName = "操作系统"
            examDate = "2026-06-22"
            examTime = "14:00-16:00"
            examLocation = "T3204"
        }
        val invalid = ExamItem().apply {
            courseName = "待定"
            examDate = ""
            examTime = ""
        }
        val existing = ShellExamModel.toExamEventItem(e1, "t1", utc)!!
        val plan = ShellExamModel.planImport(
            exams = listOf(e1, e1Dup, e2, invalid),
            timetableId = "t1",
            existingEvents = listOf(existing),
            timeZone = utc,
        )
        assertEquals(4, plan.totalCount)
        assertEquals(1, plan.toInsert.size)
        assertEquals("[考试] 操作系统", plan.toInsert.single().name)
        assertEquals(2, plan.duplicateCount)
        assertEquals(1, plan.invalidCount)
    }
}
