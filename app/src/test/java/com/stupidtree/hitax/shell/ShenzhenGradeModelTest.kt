package com.stupidtree.hitax.shell

import com.stupidtree.hita.api.ScoreEntry
import com.stupidtree.hitax.data.model.eas.TermItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShenzhenGradeModelTest {

    @Test
    fun computeGradeSummaryIgnoresNonNumericAndZeroCreditEntries() {
        val summary = computeGradeSummary(
            listOf(
                ScoreEntry("高等数学", credits = 4, score = 90, termName = "2026春"),
                ScoreEntry("大学物理", credits = 2, score = 75, termName = "2026春"),
                ScoreEntry("已选未出分", credits = 3, score = -1, termName = "2026春"),
                ScoreEntry("零学分讲座", credits = 0, score = 95, termName = "2026春"),
            ),
        )
        assertEquals(4, summary.courseCount)
        assertEquals(6.0, summary.includedCredits, 0.001)
        assertEquals(85.0, summary.weightedAverage!!, 0.001)
        assertTrue(summary.hasNumericScores)
    }

    @Test
    fun computeGradeSummaryReturnsNullAverageWhenNoNumericScores() {
        val summary = computeGradeSummary(
            listOf(ScoreEntry("未出分课程", credits = 3, score = -1)),
        )
        assertEquals(1, summary.courseCount)
        assertEquals(0.0, summary.includedCredits, 0.001)
        assertNull(summary.weightedAverage)
        assertFalse(summary.hasNumericScores)
    }

    @Test
    fun formatFullTermNameFormatsYearAndSeason() {
        val spring = TermItem("2025-2026", "2025-2026学年", "2", "春季")
        val autumn = TermItem("2025-2026", "2025-2026学年", "1", "")
        assertEquals("2025-2026 春季", formatFullTermName(spring))
        assertEquals("2025-2026 秋季", formatFullTermName(autumn))
    }

    @Test
    fun isShenzhenScorePublishedChecksValidNumericRange() {
        assertTrue(isShenzhenScorePublished(ScoreEntry("A", 2, 0)))
        assertTrue(isShenzhenScorePublished(ScoreEntry("B", 2, 100)))
        assertFalse(isShenzhenScorePublished(ScoreEntry("C", 2, -1)))
    }
}
