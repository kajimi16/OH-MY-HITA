package com.stupidtree.hitax.data.model.eas

data class ScoreQueryResult(
    val items: List<CourseScoreItem> = emptyList(),
    val summary: ScoreSummary? = null
)
