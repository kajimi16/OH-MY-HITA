package com.stupidtree.hita.desktop.eas.hitsz

import java.time.LocalDate

/** 深圳教务连接通道（校内直连 / 校外 Web 代理）。 */
enum class HitszEasEndpointMode(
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
    ),
}

/**
 * 深圳教务本地会话快照。
 *
 * 仅在内存及插件隔离目录 `ctx.filesDir()` 中使用，绝不输出到日志或异常消息。
 */
data class HitszEasSession(
    val baseUrl: String,
    val cookies: Map<String, String>,
    val verifiedAtMillis: Long = 0L,
    val profile: HitszStudentProfile? = null,
) {
    fun withRotatedCookies(rotated: Map<String, String>): HitszEasSession {
        if (rotated.isEmpty()) return this
        val merged = LinkedHashMap(cookies)
        merged.putAll(rotated)
        return copy(cookies = merged)
    }

    /** 避免默认 toString 意外打印 Cookie 内容。 */
    override fun toString(): String =
        "HitszEasSession(baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, verifiedAtMillis=$verifiedAtMillis)"
}

/** 教务学生非敏感摘要信息。 */
data class HitszStudentProfile(
    val displayName: String,
    val maskedStudentId: String? = null,
    val school: String? = null,
    val major: String? = null,
    val grade: String? = null,
    val studentType: String? = null,
)

/** 深圳教务学年学期条目。 */
data class HitszTerm(
    val yearCode: String,
    val termCode: String,
    val termName: String,
    val displayName: String,
    val isCurrent: Boolean = false,
    val startDate: LocalDate? = null,
) {
    val termKey: String get() = "$yearCode-$termCode"
}

/** 单条聚合后的深圳教务周课表课程记录。 */
data class HitszCourseEntry(
    val code: String = "",
    val name: String,
    val teacher: String? = null,
    val classroom: String? = null,
    /** 1 = 周一 .. 7 = 周日 */
    val dayOfWeek: Int,
    /** 1-based 起始节次 */
    val beginPeriod: Int,
    /** 持续节数（>= 1） */
    val durationPeriods: Int,
    /** 1-based 上课周次列表（升序去重） */
    val weeks: List<Int>,
)

/** 拉取到的整学期课表解析结果。 */
data class HitszTermTimetable(
    val term: HitszTerm,
    val termStartDate: LocalDate,
    val courses: List<HitszCourseEntry>,
)

/** UI 预览用的单条课程摘要。 */
data class HitszCoursePreview(
    val name: String,
    val code: String,
    val scheduleText: String,
    val teacher: String?,
    val classroom: String?,
    val occurrenceCount: Int,
)

/** 导入前展示给用户的课表预览摘要。 */
data class HitszTimetablePreview(
    val term: HitszTerm,
    val termStartDate: LocalDate,
    val uniqueCourseCount: Int,
    val totalEventCount: Int,
    val minWeek: Int,
    val maxWeek: Int,
    val courses: List<HitszCoursePreview>,
)

/** 深圳教务协议层结构化异常。 */
sealed class HitszEasException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidCookie(message: String) : HitszEasException(message)
    class SessionExpired(message: String) : HitszEasException(message)
    class Network(message: String, cause: Throwable? = null) : HitszEasException(message, cause)
    class Protocol(message: String, cause: Throwable? = null) : HitszEasException(message, cause)
}
