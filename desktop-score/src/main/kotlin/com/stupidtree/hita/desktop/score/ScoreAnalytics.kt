package com.stupidtree.hita.desktop.score

import java.util.Locale

/** 单门课程成绩的标准化评估结果。 */
data class EvaluatedCourseScore(
    val course: CourseScore,
    /** 用于加权平均分折算的百分制等价分（免计/缓考/未出分课程为 null）。 */
    val equivalentScore: Double?,
    /** 标准 4.0 制绩点（免计/缓考/未出分课程为 null）。 */
    val gpa40: Double?,
    /** 4.3 制绩点（免计/缓考/未出分课程为 null）。 */
    val gpa43: Double?,
    /** 是否已通过（计入已获学分）。 */
    val passed: Boolean,
    /** 是否应纳入 GPA 与加权均分计算（需同时满足 credits > 0）。 */
    val eligibleForGpa: Boolean,
    /** 是否为免计 GPA 类型（如 P/NP、通过/不通过、免修、缓考）。 */
    val isExemptGrade: Boolean,
    /** 是否为缓考 / 未出分状态。 */
    val isDeferred: Boolean,
    /** 是否为补考或重修记录。 */
    val isRetakeOrResit: Boolean,
    /** 成绩分级档位。 */
    val band: ScoreBand,
    /** 展示用成绩文本。 */
    val displayScore: String,
    /** 用于排序的数值键（未出分/免计按低优先级排在后面）。 */
    val sortKey: Double,
) {
    val countsInGpa: Boolean get() = eligibleForGpa && course.credits > 0.0
}

/** 聚合 GPA 与学分统计结果。 */
data class ScoreAnalyticsSummary(
    val totalCourseCount: Int,
    val activeCourseCount: Int,
    val excludedCourseCount: Int,
    val gpaCourseCount: Int,
    val weightedAverage: Double?,
    val gpa40: Double?,
    val gpa43: Double?,
    val totalCredits: Double,
    val earnedCredits: Double,
    val gpaCredits: Double,
    val passedCount: Int,
    val failedCount: Int,
    val exemptCount: Int,
    val gradeDistribution: Map<ScoreBand, Int>,
)

/**
 * 纯 JVM 成绩解析、GPA 折算、筛选排序与统计分析引擎。
 *
 * 边界保护：
 * - 百分制、五级制（优/良/中/及格/不及格）、字母制（A+~F）、P/NP（通过/不通过/免修）、缓考、缺考；
 * - 0 学分课程不参与加权分母，避免 NaN 或除零；
 * - 空列表或全部课程被排除时，所有均分/GPA 指标安全返回 `null`。
 */
object ScoreAnalytics {

    const val ALL_TERMS_KEY = "__ALL__"

    fun evaluate(course: CourseScore): EvaluatedCourseScore {
        val raw = course.rawScore.trim()
        val nature = course.examNature.trim()
        val isRetakeOrResit = nature.contains("重修") ||
            nature.contains("补考") ||
            raw.contains("重修") ||
            raw.contains("补考")

        if (nature.contains("缓考") || raw.equals("缓考", ignoreCase = true) || raw.equals("DEFERRED", ignoreCase = true)) {
            return EvaluatedCourseScore(
                course = course,
                equivalentScore = null,
                gpa40 = null,
                gpa43 = null,
                passed = false,
                eligibleForGpa = false,
                isExemptGrade = true,
                isDeferred = true,
                isRetakeOrResit = isRetakeOrResit,
                band = ScoreBand.EXEMPT,
                displayScore = raw.ifEmpty { "缓考" },
                sortKey = -20.0,
            )
        }

        if (raw.isEmpty() || raw == "-" || raw == "--" || raw == "未录入" || raw == "待公布") {
            return EvaluatedCourseScore(
                course = course,
                equivalentScore = null,
                gpa40 = null,
                gpa43 = null,
                passed = false,
                eligibleForGpa = false,
                isExemptGrade = true,
                isDeferred = true,
                isRetakeOrResit = isRetakeOrResit,
                band = ScoreBand.EXEMPT,
                displayScore = raw.ifEmpty { "-" },
                sortKey = -25.0,
            )
        }

        val parsedNumeric = course.numericScore ?: raw.toDoubleOrNull()
        if (parsedNumeric != null) {
            if (parsedNumeric < 0.0 || parsedNumeric.isNaN() || parsedNumeric.isInfinite()) {
                return EvaluatedCourseScore(
                    course = course,
                    equivalentScore = null,
                    gpa40 = null,
                    gpa43 = null,
                    passed = false,
                    eligibleForGpa = false,
                    isExemptGrade = true,
                    isDeferred = true,
                    isRetakeOrResit = isRetakeOrResit,
                    band = ScoreBand.EXEMPT,
                    displayScore = "-",
                    sortKey = -25.0,
                )
            }
            val clamped = parsedNumeric.coerceIn(0.0, 100.0)
            val passed = clamped >= 60.0
            val gpa40 = numericToGpa40(clamped)
            val gpa43 = numericToGpa43(clamped)
            val display = if (clamped % 1.0 == 0.0) clamped.toInt().toString() else String.format(Locale.US, "%.1f", clamped)
            return EvaluatedCourseScore(
                course = course,
                equivalentScore = clamped,
                gpa40 = gpa40,
                gpa43 = gpa43,
                passed = passed,
                eligibleForGpa = true,
                isExemptGrade = false,
                isDeferred = false,
                isRetakeOrResit = isRetakeOrResit,
                band = bandForNumeric(clamped),
                displayScore = display,
                sortKey = clamped,
            )
        }

        val upper = raw.uppercase(Locale.ROOT)
        // P / NP / 通过 / 不通过 / 免修：免计 GPA，其中通过计入已获学分
        if (upper in setOf("P", "PASS", "通过", "免修", "免听", "EXEMPT", "CR")) {
            return EvaluatedCourseScore(
                course = course,
                equivalentScore = null,
                gpa40 = null,
                gpa43 = null,
                passed = true,
                eligibleForGpa = false,
                isExemptGrade = true,
                isDeferred = false,
                isRetakeOrResit = isRetakeOrResit,
                band = ScoreBand.EXEMPT,
                displayScore = raw,
                sortKey = -5.0,
            )
        }
        if (upper in setOf("NP", "NO PASS", "NOPASS", "不通过", "FAIL_NP", "NC")) {
            return EvaluatedCourseScore(
                course = course,
                equivalentScore = null,
                gpa40 = null,
                gpa43 = null,
                passed = false,
                eligibleForGpa = false,
                isExemptGrade = true,
                isDeferred = false,
                isRetakeOrResit = isRetakeOrResit,
                band = ScoreBand.EXEMPT,
                displayScore = raw,
                sortKey = -10.0,
            )
        }

        // 缺考 / 旷考 / 违纪：按 0 分不及格处理
        if (raw.contains("缺考") || raw.contains("旷考") || raw.contains("作弊") || raw.contains("违纪")) {
            return EvaluatedCourseScore(
                course = course,
                equivalentScore = 0.0,
                gpa40 = 0.0,
                gpa43 = 0.0,
                passed = false,
                eligibleForGpa = true,
                isExemptGrade = false,
                isDeferred = false,
                isRetakeOrResit = isRetakeOrResit,
                band = ScoreBand.FAIL,
                displayScore = raw,
                sortKey = 0.0,
            )
        }

        // 五级制与字母制等级映射
        val gradeMapping = mapNonNumericGrade(raw, upper)
        if (gradeMapping != null) {
            return EvaluatedCourseScore(
                course = course,
                equivalentScore = gradeMapping.equivalentScore,
                gpa40 = gradeMapping.gpa40,
                gpa43 = gradeMapping.gpa43,
                passed = gradeMapping.passed,
                eligibleForGpa = true,
                isExemptGrade = false,
                isDeferred = false,
                isRetakeOrResit = isRetakeOrResit,
                band = gradeMapping.band,
                displayScore = raw,
                sortKey = gradeMapping.equivalentScore,
            )
        }

        // 兜底：无法识别的文本成绩视为免计，避免误算
        return EvaluatedCourseScore(
            course = course,
            equivalentScore = null,
            gpa40 = null,
            gpa43 = null,
            passed = false,
            eligibleForGpa = false,
            isExemptGrade = true,
            isDeferred = false,
            isRetakeOrResit = isRetakeOrResit,
            band = ScoreBand.EXEMPT,
            displayScore = raw,
            sortKey = -15.0,
        )
    }

    /** 标准 4.0 制分段折算（兼容主流高校与 HITSZ 4.0 折算标准）。 */
    fun numericToGpa40(score: Double): Double = when {
        score >= 90.0 -> 4.0
        score >= 85.0 -> 3.7
        score >= 82.0 -> 3.3
        score >= 78.0 -> 3.0
        score >= 75.0 -> 2.7
        score >= 72.0 -> 2.3
        score >= 68.0 -> 2.0
        score >= 64.0 -> 1.5
        score >= 60.0 -> 1.0
        else -> 0.0
    }

    /** 4.3 制分段折算（95+ 对应 4.3）。 */
    fun numericToGpa43(score: Double): Double = when {
        score >= 95.0 -> 4.3
        score >= 90.0 -> 4.0
        score >= 85.0 -> 3.7
        score >= 82.0 -> 3.3
        score >= 78.0 -> 3.0
        score >= 75.0 -> 2.7
        score >= 72.0 -> 2.3
        score >= 68.0 -> 2.0
        score >= 64.0 -> 1.5
        score >= 60.0 -> 1.0
        else -> 0.0
    }

    fun bandForNumeric(score: Double): ScoreBand = when {
        score >= 90.0 -> ScoreBand.EXCELLENT
        score >= 80.0 -> ScoreBand.GOOD
        score >= 70.0 -> ScoreBand.MEDIUM
        score >= 60.0 -> ScoreBand.PASS
        else -> ScoreBand.FAIL
    }

    /**
     * 对一组课程计算 GPA、学分加权均分、学分汇总与成绩段分布。
     *
     * @param excludedIds 用户在模拟 GPA 试算中手动排除的课程 ID 集合
     */
    fun summarize(
        courses: List<CourseScore>,
        excludedIds: Set<String> = emptySet(),
    ): ScoreAnalyticsSummary {
        val distribution = LinkedHashMap<ScoreBand, Int>().apply {
            for (band in ScoreBand.entries) put(band, 0)
        }
        if (courses.isEmpty()) {
            return ScoreAnalyticsSummary(
                totalCourseCount = 0,
                activeCourseCount = 0,
                excludedCourseCount = 0,
                gpaCourseCount = 0,
                weightedAverage = null,
                gpa40 = null,
                gpa43 = null,
                totalCredits = 0.0,
                earnedCredits = 0.0,
                gpaCredits = 0.0,
                passedCount = 0,
                failedCount = 0,
                exemptCount = 0,
                gradeDistribution = distribution,
            )
        }

        var activeCount = 0
        var excludedCount = 0
        var gpaCourseCount = 0
        var totalCredits = 0.0
        var earnedCredits = 0.0
        var gpaCredits = 0.0
        var scoreWeightedSum = 0.0
        var gpa40WeightedSum = 0.0
        var gpa43WeightedSum = 0.0
        var passedCount = 0
        var failedCount = 0
        var exemptCount = 0

        for (course in courses) {
            if (course.id in excludedIds) {
                excludedCount++
                continue
            }
            activeCount++
            val evaluated = evaluate(course)
            val safeCredits = course.credits.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            totalCredits += safeCredits
            if (evaluated.passed) {
                passedCount++
                earnedCredits += safeCredits
            } else if (!evaluated.isExemptGrade) {
                failedCount++
            }
            if (evaluated.isExemptGrade || safeCredits <= 0.0) {
                exemptCount++
            }

            distribution[evaluated.band] = (distribution[evaluated.band] ?: 0) + 1

            if (evaluated.countsInGpa &&
                evaluated.equivalentScore != null &&
                evaluated.gpa40 != null &&
                evaluated.gpa43 != null
            ) {
                gpaCourseCount++
                gpaCredits += safeCredits
                scoreWeightedSum += evaluated.equivalentScore * safeCredits
                gpa40WeightedSum += evaluated.gpa40 * safeCredits
                gpa43WeightedSum += evaluated.gpa43 * safeCredits
            }
        }

        val weightedAvg = if (gpaCredits > 0.0) scoreWeightedSum / gpaCredits else null
        val gpa40 = if (gpaCredits > 0.0) gpa40WeightedSum / gpaCredits else null
        val gpa43 = if (gpaCredits > 0.0) gpa43WeightedSum / gpaCredits else null

        return ScoreAnalyticsSummary(
            totalCourseCount = courses.size,
            activeCourseCount = activeCount,
            excludedCourseCount = excludedCount,
            gpaCourseCount = gpaCourseCount,
            weightedAverage = weightedAvg,
            gpa40 = gpa40,
            gpa43 = gpa43,
            totalCredits = totalCredits,
            earnedCredits = earnedCredits,
            gpaCredits = gpaCredits,
            passedCount = passedCount,
            failedCount = failedCount,
            exemptCount = exemptCount,
            gradeDistribution = distribution,
        )
    }

    /** 过滤并排序课程列表（用于 UI 展示和导出）。 */
    fun filterAndSort(
        courses: List<CourseScore>,
        queryType: ScoreQueryType = ScoreQueryType.ALL,
        propertyFilter: CoursePropertyFilter = CoursePropertyFilter.ALL,
        searchQuery: String = "",
        sortOption: ScoreSortOption = ScoreSortOption.SCORE_DESC,
    ): List<EvaluatedCourseScore> {
        val needle = searchQuery.trim().lowercase(Locale.ROOT)
        val evaluated = courses.asSequence()
            .map(::evaluate)
            .filter { item ->
                if (queryType == ScoreQueryType.NORMAL && item.isRetakeOrResit) {
                    false
                } else {
                    true
                }
            }
            .filter { item -> matchesPropertyFilter(item.course.courseProperty, propertyFilter) }
            .filter { item ->
                if (needle.isEmpty()) {
                    true
                } else {
                    item.course.courseName.lowercase(Locale.ROOT).contains(needle) ||
                        item.course.courseCode.lowercase(Locale.ROOT).contains(needle) ||
                        item.course.courseCategory.lowercase(Locale.ROOT).contains(needle) ||
                        item.course.courseProperty.lowercase(Locale.ROOT).contains(needle) ||
                        item.course.termName.lowercase(Locale.ROOT).contains(needle)
                }
            }
            .toList()

        val comparator: Comparator<EvaluatedCourseScore> = when (sortOption) {
            ScoreSortOption.SCORE_DESC ->
                compareByDescending<EvaluatedCourseScore> { it.sortKey }
                    .thenByDescending { it.course.credits }
                    .thenBy { it.course.courseName }
            ScoreSortOption.SCORE_ASC ->
                compareBy<EvaluatedCourseScore> { it.sortKey }
                    .thenByDescending { it.course.credits }
                    .thenBy { it.course.courseName }
            ScoreSortOption.CREDITS_DESC ->
                compareByDescending<EvaluatedCourseScore> { it.course.credits }
                    .thenByDescending { it.sortKey }
                    .thenBy { it.course.courseName }
            ScoreSortOption.TERM_DESC ->
                compareByDescending<EvaluatedCourseScore> { it.course.termKey }
                    .thenByDescending { it.sortKey }
                    .thenBy { it.course.courseName }
            ScoreSortOption.NAME_ASC ->
                compareBy<EvaluatedCourseScore> { it.course.courseName }
                    .thenByDescending { it.course.termKey }
        }
        return evaluated.sortedWith(comparator)
    }

    fun matchesPropertyFilter(propertyRaw: String, filter: CoursePropertyFilter): Boolean {
        val p = propertyRaw.trim()
        return when (filter) {
            CoursePropertyFilter.ALL -> true
            CoursePropertyFilter.REQUIRED -> p.contains("必修")
            CoursePropertyFilter.LIMITED_ELECTIVE -> p.contains("限选")
            CoursePropertyFilter.ELECTIVE -> p.contains("任选") || p.contains("公选") || p.contains("选修") && !p.contains("限选")
            CoursePropertyFilter.OTHER -> !p.contains("必修") && !p.contains("限选") && !p.contains("任选") && !p.contains("公选")
        }
    }

    fun formatDecimal(value: Double?, digits: Int = 2): String {
        if (value == null || !value.isFinite()) return "-"
        return String.format(Locale.US, "%.${digits}f", value)
    }

    fun formatCredits(credits: Double): String {
        if (!credits.isFinite()) return "0"
        return if (credits % 1.0 == 0.0) {
            credits.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", credits)
        }
    }

    private data class GradeSpec(
        val equivalentScore: Double,
        val gpa40: Double,
        val gpa43: Double,
        val passed: Boolean,
        val band: ScoreBand,
    )

    private fun mapNonNumericGrade(raw: String, upper: String): GradeSpec? = when {
        raw == "优" || raw == "优秀" -> GradeSpec(95.0, 4.0, 4.3, true, ScoreBand.EXCELLENT)
        raw == "良" || raw == "良好" -> GradeSpec(85.0, 3.7, 3.7, true, ScoreBand.GOOD)
        raw == "中" || raw == "中等" -> GradeSpec(75.0, 2.7, 2.7, true, ScoreBand.MEDIUM)
        raw == "及格" || raw == "合格" -> GradeSpec(65.0, 1.5, 1.5, true, ScoreBand.PASS)
        raw == "不及格" || raw == "不合格" -> GradeSpec(0.0, 0.0, 0.0, false, ScoreBand.FAIL)
        upper == "A+" -> GradeSpec(97.0, 4.0, 4.3, true, ScoreBand.EXCELLENT)
        upper == "A" -> GradeSpec(93.0, 4.0, 4.0, true, ScoreBand.EXCELLENT)
        upper == "A-" -> GradeSpec(90.0, 3.7, 3.7, true, ScoreBand.EXCELLENT)
        upper == "B+" -> GradeSpec(87.0, 3.3, 3.3, true, ScoreBand.GOOD)
        upper == "B" -> GradeSpec(83.0, 3.0, 3.0, true, ScoreBand.GOOD)
        upper == "B-" -> GradeSpec(80.0, 2.7, 2.7, true, ScoreBand.GOOD)
        upper == "C+" -> GradeSpec(77.0, 2.3, 2.3, true, ScoreBand.MEDIUM)
        upper == "C" -> GradeSpec(73.0, 2.0, 2.0, true, ScoreBand.MEDIUM)
        upper == "C-" -> GradeSpec(70.0, 1.7, 1.7, true, ScoreBand.MEDIUM)
        upper == "D+" -> GradeSpec(67.0, 1.5, 1.5, true, ScoreBand.PASS)
        upper == "D" -> GradeSpec(62.0, 1.0, 1.0, true, ScoreBand.PASS)
        upper == "F" -> GradeSpec(0.0, 0.0, 0.0, false, ScoreBand.FAIL)
        else -> null
    }
}
