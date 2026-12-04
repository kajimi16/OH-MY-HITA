package com.stupidtree.hita.desktop.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreAnalyticsAndExportTest {

    @Test
    fun evaluatesNumericFiveTierLetterExemptAndEdgeGrades() {
        val c96 = ScoreAnalytics.evaluate(CourseScore(id = "1", courseName = "高等数学", credits = 4.0, rawScore = "96"))
        assertEquals(4.0, c96.gpa40!!, 1e-6)
        assertEquals(4.3, c96.gpa43!!, 1e-6)
        assertTrue(c96.passed)
        assertTrue(c96.countsInGpa)
        assertEquals(ScoreBand.EXCELLENT, c96.band)

        val c85 = ScoreAnalytics.evaluate(CourseScore(id = "2", courseName = "线性代数", credits = 3.0, rawScore = "85.5"))
        assertEquals(3.7, c85.gpa40!!, 1e-6)
        assertEquals(3.7, c85.gpa43!!, 1e-6)
        assertEquals("85.5", c85.displayScore)
        assertEquals(ScoreBand.GOOD, c85.band)

        val cFail = ScoreAnalytics.evaluate(CourseScore(id = "3", courseName = "电路基础", credits = 2.0, rawScore = "54"))
        assertEquals(0.0, cFail.gpa40!!, 1e-6)
        assertFalse(cFail.passed)
        assertTrue(cFail.countsInGpa)
        assertEquals(ScoreBand.FAIL, cFail.band)

        val cYou = ScoreAnalytics.evaluate(CourseScore(id = "4", courseName = "课程设计", credits = 2.0, rawScore = "优"))
        assertEquals(95.0, cYou.equivalentScore!!, 1e-6)
        assertEquals(4.0, cYou.gpa40!!, 1e-6)
        assertEquals(4.3, cYou.gpa43!!, 1e-6)
        assertTrue(cYou.passed)
        assertEquals(ScoreBand.EXCELLENT, cYou.band)

        val cLiang = ScoreAnalytics.evaluate(CourseScore(id = "5", courseName = "金工实习", credits = 1.5, rawScore = "良"))
        assertEquals(85.0, cLiang.equivalentScore!!, 1e-6)
        assertEquals(3.7, cLiang.gpa40!!, 1e-6)

        val cZhong = ScoreAnalytics.evaluate(CourseScore(id = "6", courseName = "工程实训", credits = 1.0, rawScore = "中"))
        assertEquals(75.0, cZhong.equivalentScore!!, 1e-6)
        assertEquals(2.7, cZhong.gpa40!!, 1e-6)

        val cPassGrade = ScoreAnalytics.evaluate(CourseScore(id = "7", courseName = "形势与政策", credits = 1.0, rawScore = "及格"))
        assertEquals(65.0, cPassGrade.equivalentScore!!, 1e-6)
        assertEquals(1.5, cPassGrade.gpa40!!, 1e-6)
        assertTrue(cPassGrade.passed)

        val cFailGrade = ScoreAnalytics.evaluate(CourseScore(id = "8", courseName = "实验课", credits = 1.0, rawScore = "不及格"))
        assertEquals(0.0, cFailGrade.gpa40!!, 1e-6)
        assertFalse(cFailGrade.passed)
        assertEquals(ScoreBand.FAIL, cFailGrade.band)

        val cPassP = ScoreAnalytics.evaluate(CourseScore(id = "9", courseName = "体育", credits = 1.0, rawScore = "P"))
        assertTrue(cPassP.passed)
        assertFalse(cPassP.countsInGpa)
        assertTrue(cPassP.isExemptGrade)
        assertNull(cPassP.gpa40)
        assertEquals(ScoreBand.EXEMPT, cPassP.band)

        val cNp = ScoreAnalytics.evaluate(CourseScore(id = "10", courseName = "体测", credits = 0.5, rawScore = "NP"))
        assertFalse(cNp.passed)
        assertFalse(cNp.countsInGpa)
        assertTrue(cNp.isExemptGrade)

        val cDeferred = ScoreAnalytics.evaluate(
            CourseScore(id = "11", courseName = "离散数学", credits = 3.0, rawScore = "缓考", examNature = "缓考"),
        )
        assertFalse(cDeferred.passed)
        assertFalse(cDeferred.countsInGpa)
        assertTrue(cDeferred.isDeferred)

        val cZeroCredit = ScoreAnalytics.evaluate(
            CourseScore(id = "12", courseName = "安全讲座", credits = 0.0, rawScore = "92"),
        )
        assertTrue(cZeroCredit.passed)
        assertFalse(cZeroCredit.countsInGpa)

        val cLetterBPlus = ScoreAnalytics.evaluate(
            CourseScore(id = "13", courseName = "Academic Writing", credits = 2.0, rawScore = "B+"),
        )
        assertEquals(87.0, cLetterBPlus.equivalentScore!!, 1e-6)
        assertEquals(3.3, cLetterBPlus.gpa40!!, 1e-6)
    }

    @Test
    fun summarizesExactCreditWeightedAverageGpaAndHandlesZeroCreditAndEmptyGuards() {
        val empty = ScoreAnalytics.summarize(emptyList())
        assertEquals(0, empty.totalCourseCount)
        assertNull(empty.weightedAverage)
        assertNull(empty.gpa40)
        assertNull(empty.gpa43)
        assertEquals(0.0, empty.totalCredits, 1e-6)
        assertEquals(0.0, empty.earnedCredits, 1e-6)

        val zeroCreditOnly = ScoreAnalytics.summarize(
            listOf(
                CourseScore(id = "z1", courseName = "零学分课", credits = 0.0, rawScore = "95"),
                CourseScore(id = "z2", courseName = "免计课", credits = 1.0, rawScore = "P"),
            ),
        )
        assertNull(zeroCreditOnly.weightedAverage)
        assertNull(zeroCreditOnly.gpa40)
        assertEquals(1.0, zeroCreditOnly.totalCredits, 1e-6)
        assertEquals(1.0, zeroCreditOnly.earnedCredits, 1e-6)
        assertEquals(2, zeroCreditOnly.passedCount)

        val courses = listOf(
            CourseScore(id = "a", courseName = "课程A", credits = 4.0, rawScore = "95", courseProperty = "必修"),
            CourseScore(id = "b", courseName = "课程B", credits = 2.0, rawScore = "80", courseProperty = "限选"),
            CourseScore(id = "c", courseName = "课程C", credits = 1.0, rawScore = "P", courseProperty = "任选"),
            CourseScore(id = "d", courseName = "课程D", credits = 0.0, rawScore = "90", courseProperty = "任选"),
        )
        val summary = ScoreAnalytics.summarize(courses)
        // GPA credits = 4 + 2 = 6; weighted avg = (95*4 + 80*2) / 6 = 540 / 6 = 90.0
        // GPA 4.0 = (4.0*4 + 3.0*2) / 6 = 22 / 6 = 3.6666...
        // GPA 4.3 = (4.3*4 + 3.0*2) / 6 = 23.2 / 6 = 3.8666...
        assertEquals(90.0, summary.weightedAverage!!, 1e-6)
        assertEquals(22.0 / 6.0, summary.gpa40!!, 1e-6)
        assertEquals(23.2 / 6.0, summary.gpa43!!, 1e-6)
        assertEquals(7.0, summary.totalCredits, 1e-6)
        assertEquals(7.0, summary.earnedCredits, 1e-6)
        assertEquals(6.0, summary.gpaCredits, 1e-6)
        assertEquals(4, summary.passedCount)
        assertEquals(0, summary.failedCount)
        assertEquals(2, summary.exemptCount)

        // What-If 排除课程B后，仅剩课程A计入 GPA
        val simulated = ScoreAnalytics.summarize(courses, excludedIds = setOf("b"))
        assertEquals(1, simulated.excludedCourseCount)
        assertEquals(95.0, simulated.weightedAverage!!, 1e-6)
        assertEquals(4.0, simulated.gpa40!!, 1e-6)
        assertEquals(4.3, simulated.gpa43!!, 1e-6)
    }

    @Test
    fun filtersByQueryTypePropertySearchAndSortsProperly() {
        val list = listOf(
            CourseScore(
                id = "1",
                courseCode = "CS101",
                courseName = "数据结构",
                credits = 4.0,
                rawScore = "92",
                courseProperty = "必修",
                termKey = "2025-2026-1",
                examNature = "正常考试",
            ),
            CourseScore(
                id = "2",
                courseCode = "CS102",
                courseName = "离散数学",
                credits = 3.0,
                rawScore = "78",
                courseProperty = "必修",
                termKey = "2025-2026-1",
                examNature = "重修",
            ),
            CourseScore(
                id = "3",
                courseCode = "GE201",
                courseName = "艺术鉴赏",
                credits = 1.5,
                rawScore = "98",
                courseProperty = "任选",
                termKey = "2025-2026-2",
                examNature = "正常考试",
            ),
        )

        val normalOnly = ScoreAnalytics.filterAndSort(list, queryType = ScoreQueryType.NORMAL)
        assertEquals(listOf("3", "1"), normalOnly.map { it.course.id })

        val requiredOnly = ScoreAnalytics.filterAndSort(
            list,
            queryType = ScoreQueryType.ALL,
            propertyFilter = CoursePropertyFilter.REQUIRED,
            sortOption = ScoreSortOption.SCORE_ASC,
        )
        assertEquals(listOf("2", "1"), requiredOnly.map { it.course.id })

        val searched = ScoreAnalytics.filterAndSort(list, searchQuery = "CS101")
        assertEquals(1, searched.size)
        assertEquals("数据结构", searched.single().course.courseName)

        val byTerm = ScoreAnalytics.filterAndSort(list, sortOption = ScoreSortOption.TERM_DESC)
        assertEquals("3", byTerm.first().course.id)
    }

    @Test
    fun exportsAnonymizedMarkdownAndFormulaSafeCsv() {
        val courses = listOf(
            CourseScore(
                id = "c1",
                courseCode = "CS3001",
                courseName = "=SUM(A1:A2)测试课",
                credits = 3.0,
                rawScore = "91",
                courseProperty = "必修",
                termKey = "2025-2026-2",
                termName = "2025-2026 春季学期",
                assessMethod = "考试",
            ),
        )
        val evaluated = ScoreAnalytics.filterAndSort(courses)
        val summary = ScoreAnalytics.summarize(courses)
        val official = OfficialScoreSummary(gpa = "3.88", rank = "5", total = "120")

        val md = ScoreReportExporter.toMarkdown("全部学期", summary, evaluated, official)
        assertTrue(md.contains("# 成绩与 GPA 分析报告（脱敏）"))
        assertTrue(md.contains("4.00"))
        assertTrue(md.contains("5 / 120"))
        assertTrue(md.contains("CS3001"))

        val csv = ScoreReportExporter.toCsv("全部学期", summary, evaluated, official)
        assertNotNull(csv)
        // 确认 CSV 公式注入前缀被单引号安全转义
        assertTrue(csv.contains("'=SUM(A1:A2)测试课"))
        assertTrue(csv.contains("3.88"))
    }
}
