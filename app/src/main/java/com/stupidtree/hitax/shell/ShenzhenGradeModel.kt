package com.stupidtree.hitax.shell

import com.stupidtree.hita.api.ScoreEntry
import com.stupidtree.hitax.data.model.eas.TermItem
import com.stupidtree.hitax.utils.TermNameFormatter
import java.util.Locale

internal data class GradeSummaryMetrics(
    val weightedAverage: Double?,
    val courseCount: Int,
    val includedCredits: Double,
    val hasNumericScores: Boolean,
)

internal fun computeGradeSummary(entries: List<ScoreEntry>): GradeSummaryMetrics {
    val scored = entries.mapNotNull { entry ->
        val credits = entry.credits.takeIf { it > 0 }?.toDouble() ?: return@mapNotNull null
        val score = entry.score.takeIf { it in 0..100 }?.toDouble() ?: return@mapNotNull null
        credits to score
    }
    val includedCredits = scored.sumOf { it.first }
    val weightedAverage = scored
        .takeIf { it.isNotEmpty() && includedCredits > 0.0 }
        ?.let { items -> items.sumOf { (credits, score) -> credits * score } / includedCredits }
    return GradeSummaryMetrics(
        weightedAverage = weightedAverage,
        courseCount = entries.size,
        includedCredits = includedCredits,
        hasNumericScores = scored.isNotEmpty(),
    )
}

internal fun formatGradeValue(value: Double): String = String.format(Locale.CHINA, "%.1f", value)

internal fun formatFullTermName(term: TermItem): String {
    val year = term.yearCode.trim().ifBlank { term.yearName.trim() }
    val source = listOf(term.termName, term.name).joinToString(" ")
    val season = when {
        source.contains("春") -> "春季"
        source.contains("夏") -> "夏季"
        source.contains("秋") -> "秋季"
        source.contains("冬") -> "冬季"
        source.contains("寒") -> "寒假"
        term.termCode == "1" -> "秋季"
        term.termCode == "2" -> "春季"
        term.termCode == "3" -> "夏季"
        term.termCode == "4" -> "冬季"
        else -> TermNameFormatter.shortTermName(term.termName, term.name)
    }
    return listOf(year, season).filter { it.isNotBlank() }.joinToString(" ")
}

internal fun isShenzhenScorePublished(entry: ScoreEntry): Boolean = entry.score in 0..100
