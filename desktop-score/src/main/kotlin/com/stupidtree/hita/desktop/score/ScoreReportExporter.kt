package com.stupidtree.hita.desktop.score

/**
 * 脱敏成绩报告导出器（CSV / Markdown）。
 *
 * 严格不包含学号、姓名、Cookie 等任何个人身份信息；
 * CSV 导出对以 `=`, `+`, `-`, `@` 开头的单元格执行公式注入转义。
 */
object ScoreReportExporter {

    fun toMarkdown(
        termLabel: String,
        summary: ScoreAnalyticsSummary,
        courses: List<EvaluatedCourseScore>,
        officialSummary: OfficialScoreSummary? = null,
    ): String = buildString {
        appendLine("# 成绩与 GPA 分析报告（脱敏）")
        appendLine()
        appendLine("- **范围**：$termLabel")
        appendLine("- **4.0 GPA**：${ScoreAnalytics.formatDecimal(summary.gpa40)}")
        appendLine("- **4.3 GPA**：${ScoreAnalytics.formatDecimal(summary.gpa43)}")
        appendLine("- **学分加权均分**：${ScoreAnalytics.formatDecimal(summary.weightedAverage)}")
        appendLine(
            "- **学分统计**：已获 ${ScoreAnalytics.formatCredits(summary.earnedCredits)} / " +
                "总学分 ${ScoreAnalytics.formatCredits(summary.totalCredits)}（计入 GPA ${ScoreAnalytics.formatCredits(summary.gpaCredits)}）",
        )
        appendLine(
            "- **课程统计**：共 ${summary.activeCourseCount} 门（通过 ${summary.passedCount} / " +
                "不及格 ${summary.failedCount} / 免计 ${summary.exemptCount}）",
        )
        if (summary.excludedCourseCount > 0) {
            appendLine("- **模拟 GPA 试算**：已手动排除 ${summary.excludedCourseCount} 门课程")
        }
        if (officialSummary?.hasContent == true) {
            val rankPart = officialSummary.formattedRank()?.let { " · 排名 $it" }.orEmpty()
            appendLine("- **教务官方汇总**：学分绩 ${officialSummary.gpa.ifBlank { "-" }}$rankPart")
        }
        appendLine()
        appendLine("## 成绩分布")
        appendLine()
        val distLine = ScoreBand.entries.joinToString(" | ") { band ->
            "${band.label}: ${summary.gradeDistribution[band] ?: 0}"
        }
        appendLine(distLine)
        appendLine()
        appendLine("## 课程明细")
        appendLine()
        appendLine("| 学期 | 课程代码 | 课程名称 | 学分 | 成绩 | 4.0 GPA | 性质 | 考核方式 | 考试性质 |")
        appendLine("| --- | --- | --- | ---: | ---: | ---: | --- | --- | --- |")
        for (item in courses) {
            val c = item.course
            val gpaText = if (item.countsInGpa) ScoreAnalytics.formatDecimal(item.gpa40) else "免计"
            appendLine(
                "| ${escapeMd(c.termName.ifBlank { c.termKey })} " +
                    "| ${escapeMd(c.courseCode.ifBlank { "-" })} " +
                    "| ${escapeMd(c.courseName)} " +
                    "| ${ScoreAnalytics.formatCredits(c.credits)} " +
                    "| ${escapeMd(item.displayScore)} " +
                    "| $gpaText " +
                    "| ${escapeMd(c.courseProperty.ifBlank { "-" })} " +
                    "| ${escapeMd(c.assessMethod.ifBlank { "-" })} " +
                    "| ${escapeMd(c.examNature.ifBlank { "-" })} |",
            )
        }
    }

    fun toCsv(
        termLabel: String,
        summary: ScoreAnalyticsSummary,
        courses: List<EvaluatedCourseScore>,
        officialSummary: OfficialScoreSummary? = null,
    ): String = buildString {
        appendLine("scope,gpa_4_0,gpa_4_3,weighted_avg,earned_credits,total_credits,passed_count,official_gpa,official_rank")
        appendLine(
            listOf(
                termLabel,
                ScoreAnalytics.formatDecimal(summary.gpa40),
                ScoreAnalytics.formatDecimal(summary.gpa43),
                ScoreAnalytics.formatDecimal(summary.weightedAverage),
                ScoreAnalytics.formatCredits(summary.earnedCredits),
                ScoreAnalytics.formatCredits(summary.totalCredits),
                summary.passedCount.toString(),
                officialSummary?.gpa.orEmpty(),
                officialSummary?.formattedRank().orEmpty(),
            ).joinToString(",") { escapeCsv(it) },
        )
        appendLine()
        appendLine("term,course_code,course_name,credits,score,gpa_4_0,gpa_4_3,property,category,assess_method,exam_nature")
        for (item in courses) {
            val c = item.course
            appendLine(
                listOf(
                    c.termName.ifBlank { c.termKey },
                    c.courseCode,
                    c.courseName,
                    ScoreAnalytics.formatCredits(c.credits),
                    item.displayScore,
                    if (item.countsInGpa) ScoreAnalytics.formatDecimal(item.gpa40) else "",
                    if (item.countsInGpa) ScoreAnalytics.formatDecimal(item.gpa43) else "",
                    c.courseProperty,
                    c.courseCategory,
                    c.assessMethod,
                    c.examNature,
                ).joinToString(",") { escapeCsv(it) },
            )
        }
    }

    private fun escapeMd(raw: String): String =
        raw.replace("|", "\\|").replace("\r", " ").replace("\n", " ").trim()

    private fun escapeCsv(raw: String): String {
        val cleaned = raw.replace("\r", " ").replace("\n", " ")
        val guarded = if (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@', '\t')) {
            "'$cleaned"
        } else {
            cleaned
        }
        return if (guarded.contains(',') || guarded.contains('"')) {
            "\"${guarded.replace("\"", "\"\"")}\""
        } else {
            guarded
        }
    }
}
