package com.stupidtree.hita.desktop.score

import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy

/** 深圳教务连接通道（校内直连 / 校外 Web 代理）。 */
enum class ScoreEndpointMode(
    val label: String,
    val baseUrl: String,
    val loginPortalUrl: String,
) {
    DIRECT(
        label = "校内直连 (jw.hitsz.edu.cn)",
        baseUrl = HitszEasPolicy.DIRECT_BASE_URL,
        loginPortalUrl = HitszEasPolicy.CAS_DIRECT_LOGIN_URL,
    ),
    PROXY(
        label = "校外代理 (jw-hitsz-edu-cn.hitsz.edu.cn)",
        baseUrl = HitszEasPolicy.PROXY_BASE_URL,
        loginPortalUrl = HitszEasPolicy.PROXY_LOGIN_URL,
    );

    fun toHitszMode(): HitszEasEndpointMode = when (this) {
        DIRECT -> HitszEasEndpointMode.DIRECT
        PROXY -> HitszEasEndpointMode.PROXY
    }
}

/** 成绩查询考试类型（对齐教务 `qzqmFlag` 语义）。 */
enum class ScoreQueryType(
    val label: String,
    val qzqmFlag: String,
) {
    NORMAL(label = "正考", qzqmFlag = "qm"),
    ALL(label = "全部", qzqmFlag = "all"),
}

/** 课程性质筛选类别。 */
enum class CoursePropertyFilter(val label: String) {
    ALL("全部性质"),
    REQUIRED("必修"),
    LIMITED_ELECTIVE("限选"),
    ELECTIVE("任选"),
    OTHER("其他"),
}

/** 课程列表排序方式。 */
enum class ScoreSortOption(val label: String) {
    SCORE_DESC("成绩高→低"),
    SCORE_ASC("成绩低→高"),
    CREDITS_DESC("学分高→低"),
    TERM_DESC("学期新→旧"),
    NAME_ASC("课程名"),
}

/** 成绩区间档位（用于分布统计与颜色分级）。 */
enum class ScoreBand(val label: String) {
    EXCELLENT("90+ / 优"),
    GOOD("80-89 / 良"),
    MEDIUM("70-79 / 中"),
    PASS("60-69 / 及格"),
    FAIL("<60 / 不及格"),
    EXEMPT("免计 / 缓考"),
}

/**
 * 深圳教务本地会话快照。
 *
 * 仅保存于内存及宿主分配的 `ctx.filesDir()`，绝不输出到日志或异常消息。
 */
data class ScoreSession(
    val baseUrl: String,
    val cookies: Map<String, String>,
    val verifiedAtMillis: Long = 0L,
    val profile: ScoreStudentProfile? = null,
    val accessToken: String? = null,
) {
    fun withRotatedCookies(rotated: Map<String, String>): ScoreSession {
        if (rotated.isEmpty()) return this
        val merged = LinkedHashMap(cookies)
        merged.putAll(rotated)
        return copy(cookies = merged)
    }

    /** 避免默认 toString 意外打印 Cookie 或 Bearer Token 值。 */
    override fun toString(): String =
        "ScoreSession(baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, hasAccessToken=${!accessToken.isNullOrBlank()}, verifiedAtMillis=$verifiedAtMillis)"
}

/** 教务学生非敏感摘要信息（学号已脱敏）。 */
data class ScoreStudentProfile(
    val displayName: String,
    val maskedStudentId: String? = null,
    val school: String? = null,
    val major: String? = null,
    val grade: String? = null,
    val studentType: String? = null,
    val studentTypeCode: String = "1",
)

/** 学年学期条目。 */
data class ScoreTerm(
    val yearCode: String,
    val termCode: String,
    val termName: String,
    val displayName: String,
    val isCurrent: Boolean = false,
) {
    val termKey: String get() = "$yearCode-$termCode"
}

/** 单条课程成绩记录。 */
data class CourseScore(
    val id: String,
    val courseCode: String = "",
    val courseName: String,
    val credits: Double = 0.0,
    val rawScore: String,
    val numericScore: Double? = null,
    val courseProperty: String = "",
    val courseCategory: String = "",
    val termKey: String = "",
    val termName: String = "",
    val assessMethod: String = "",
    val examNature: String = "正常考试",
    val hours: Double? = null,
    val schoolName: String = "",
    val scoreBreakdown: Map<String, String> = emptyMap(),
)

/** 教务官方返回的学分绩与排名汇总。 */
data class OfficialScoreSummary(
    val gpa: String = "",
    val rank: String = "",
    val total: String = "",
) {
    val hasContent: Boolean
        get() = gpa.isNotBlank() || rank.isNotBlank() || total.isNotBlank()

    fun formattedRank(): String? {
        val r = rank.trim()
        if (r.isEmpty()) return null
        val t = total.trim()
        return if (t.isNotEmpty()) "$r / $t" else r
    }
}

/** 单次成绩查询结果（含课程列表及可选官方汇总）。 */
data class ScoreQueryResponse(
    val items: List<CourseScore>,
    val officialSummary: OfficialScoreSummary? = null,
)

/** 本地离线成绩缓存快照（仅存脱敏后课程与汇总，不含原始 Cookie）。 */
data class CachedScoreArchive(
    val schema: Int = 1,
    val savedAtMillis: Long = 0L,
    val sourceLabel: String = "",
    val terms: List<ScoreTerm> = emptyList(),
    val scoresByTerm: Map<String, List<CourseScore>> = emptyMap(),
    val officialSummary: OfficialScoreSummary? = null,
)

/** 结构化异常类型，便于控制器区分过期、校验失败、网络错误与协议异常。 */
sealed class ScoreException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidCookie(message: String) : ScoreException(message)
    class SessionExpired(message: String) : ScoreException(message)
    class Network(message: String, cause: Throwable? = null) : ScoreException(message, cause)
    class Protocol(message: String, cause: Throwable? = null) : ScoreException(message, cause)
    class ImportError(message: String, cause: Throwable? = null) : ScoreException(message, cause)
}
