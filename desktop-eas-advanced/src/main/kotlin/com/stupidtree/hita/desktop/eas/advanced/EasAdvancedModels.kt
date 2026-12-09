package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy

/** 深圳教务 Web 通道（校内直连 / 校外 Web 代理）。 */
enum class EasEndpointMode(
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

/** 学生非敏感基础档案（供展示与学分审计上下文请求参数使用，不输出原始敏感字段）。 */
data class EasStudentProfile(
    val displayName: String,
    val maskedStudentId: String? = null,
    val studentIdForQuery: String? = null,
    val xjid: String? = null,
    val school: String? = null,
    val major: String? = null,
    val grade: String? = null,
    val studentType: String? = null,
    val studentTypeCode: String = "1",
) {
    override fun toString(): String =
        "EasStudentProfile(displayName=$displayName, maskedStudentId=$maskedStudentId, school=$school, major=$major, grade=$grade, studentTypeCode=$studentTypeCode)"
}

/** Web 教务（jw.hitsz.edu.cn / jw-hitsz-edu-cn.hitsz.edu.cn）Cookie 会话。 */
data class EasWebSession(
    val baseUrl: String,
    val cookies: Map<String, String>,
    val verifiedAtMillis: Long = 0L,
    val profile: EasStudentProfile? = null,
) {
    fun withRotatedCookies(rotated: Map<String, String>): EasWebSession {
        if (rotated.isEmpty()) return this
        val merged = LinkedHashMap(cookies)
        merged.putAll(rotated)
        return copy(cookies = merged)
    }

    override fun toString(): String =
        "EasWebSession(baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, verifiedAtMillis=$verifiedAtMillis)"
}

/** 移动教务（mjw.hitsz.edu.cn/incoSpringBoot）Bearer Token 会话。 */
data class EasMobileSession(
    val baseUrl: String = HitszEasPolicy.MOBILE_BASE_URL,
    val accessToken: String,
    val cookies: Map<String, String> = emptyMap(),
    val verifiedAtMillis: Long = 0L,
    val profile: EasStudentProfile? = null,
) {
    fun withRotatedCookies(rotated: Map<String, String>): EasMobileSession {
        if (rotated.isEmpty()) return this
        val merged = LinkedHashMap(cookies)
        merged.putAll(rotated)
        return copy(cookies = merged)
    }

    override fun toString(): String =
        "EasMobileSession(baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, hasAccessToken=${accessToken.isNotBlank()}, verifiedAtMillis=$verifiedAtMillis)"
}

/** 实验中心 LIMS（lab.hitsz.edu.cn）独立 Cookie 会话。 */
data class LimsSession(
    val baseUrl: String = HitszEasPolicy.LAB_BASE_URL,
    val cookies: Map<String, String>,
    val verifiedAtMillis: Long = 0L,
    val termId: String? = null,
    val termName: String? = null,
    val currentWeek: Int? = null,
) {
    fun withRotatedCookies(rotated: Map<String, String>): LimsSession {
        if (rotated.isEmpty()) return this
        val merged = LinkedHashMap(cookies)
        merged.putAll(rotated)
        return copy(cookies = merged)
    }

    override fun toString(): String =
        "LimsSession(baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, termId=$termId, verifiedAtMillis=$verifiedAtMillis)"
}

data class EasTerm(
    val yearCode: String,
    val termCode: String,
    val termName: String,
    val displayName: String,
    val isCurrent: Boolean = false,
    val startDate: String? = null,
) {
    val termKey: String get() = "$yearCode-$termCode"
    val compactTermKey: String get() = "${yearCode}${termCode}"
}

/** 考试安排条目（兼容 Web 座位号 ZWH 与 Mobile 端点）。 */
data class EasExamItem(
    val id: String,
    val termKey: String,
    val courseCode: String = "",
    val courseName: String,
    val courseNameEn: String = "",
    val weekNumber: Int? = null,
    val dayOfWeek: Int? = null,
    val dayName: String = "",
    val examDate: String,
    val periodName: String = "",
    val timeRange: String = "",
    val building: String = "",
    val classroom: String = "",
    val campus: String = "",
    val seatNumber: String = "",
    val source: String = "Web",
)

/** 学分进度总体汇总。 */
data class CreditProgressSummary(
    val planCode: String = "",
    val requiredCredits: Double = 0.0,
    val requiredCourses: Int = 0,
    val completedCredits: Double = 0.0,
    val remainingCredits: Double = 0.0,
    val completedCourses: Int = 0,
    val remainingCourses: Int = 0,
    val officialGpa: Double? = null,
    val rank: Int? = null,
    val cohortSize: Int? = null,
)

data class CreditCategoryProgress(
    val categoryCode: String,
    val categoryName: String,
    val propertyName: String = "",
    val requiredCredits: Double = 0.0,
    val completedCredits: Double = 0.0,
    val remainingCredits: Double = 0.0,
    val completedHours: Double = 0.0,
)

data class CreditModuleNode(
    val moduleId: String,
    val parentId: String = "",
    val moduleName: String,
    val categoryCode: String = "",
    val requiredCredits: Double = 0.0,
    val completedCredits: Double = 0.0,
    val remainingCredits: Double = 0.0,
    val requiredCourses: Int? = null,
    val completedCourses: Int? = null,
    val passed: Boolean? = null,
)

data class CreditPlanCourseItem(
    val courseCode: String,
    val courseName: String,
    val categoryName: String = "",
    val propertyName: String = "",
    val credits: Double = 0.0,
    val hours: Double = 0.0,
    val taken: Boolean = false,
    val passed: Boolean? = null,
    val score: String = "",
    val termKey: String = "",
)

data class CreditProgressBundle(
    val summary: CreditProgressSummary,
    val categories: List<CreditCategoryProgress>,
    val modules: List<CreditModuleNode>,
    val moduleCourses: Map<String, List<CreditPlanCourseItem>> = emptyMap(),
)

/** 培养方案目录条目。 */
data class CurriculumPlanSummary(
    val fah: String,
    val bgid: String,
    val planName: String,
    val majorName: String = "",
    val schoolName: String = "",
    val grade: String = "",
    val version: String = "",
    val isPostgraduate: Boolean = false,
)

data class CurriculumCourseItem(
    val courseId: String = "",
    val courseCode: String,
    val courseName: String,
    val courseNameEn: String = "",
    val credits: Double = 0.0,
    val totalHours: Double = 0.0,
    val assessMethod: String = "",
    val propertyName: String = "",
    val categoryName: String = "",
    val suggestedTerm: String = "",
    val groupId: String = "",
    val groupName: String = "",
)

data class PostgradCourseGroup(
    val kzid: String,
    val parentId: String = "",
    val groupName: String,
    val groupTypeName: String = "",
    val requiredCredits: Double = 0.0,
    val requiredCourses: Int = 0,
    val requiredHours: Double = 0.0,
)

/** 校历按月/按周/按日模型。 */
data class CalendarDay(
    val date: String,
    val dayOfWeek: Int,
    val isHoliday: Boolean = false,
    val note: String = "",
)

data class CalendarWeek(
    val weekNumber: Int,
    val days: List<CalendarDay>,
)

data class CalendarMonth(
    val monthCode: String,
    val monthName: String,
    val startDate: String,
    val endDate: String,
    val weeks: List<CalendarWeek>,
)

/** 全校课程库 / 全校课表任务 / 选课抽签结果。 */
data class CatalogCourseItem(
    val courseId: String = "",
    val courseCode: String,
    val courseName: String,
    val courseNameEn: String = "",
    val schoolName: String = "",
    val credits: Double = 0.0,
    val hours: Double = 0.0,
    val propertyName: String = "",
    val categoryName: String = "",
)

data class SchoolTaskItem(
    val taskId: String,
    val taskCode: String = "",
    val courseCode: String,
    val courseName: String,
    val teacher: String = "",
    val scheduleText: String = "",
    val classroom: String = "",
    val schoolName: String = "",
    val credits: Double = 0.0,
    val capacity: Int? = null,
    val enrolled: Int? = null,
)

data class LotteryResultItem(
    val courseCode: String,
    val courseName: String,
    val teacher: String = "",
    val status: String = "",
    val priority: String = "",
    val capacity: Int? = null,
    val enrolled: Int? = null,
    val scheduleText: String = "",
    val place: String = "",
)

/** 实验中心 LIMS 元信息与课程条目（严禁包含任何 [14] 列学生学号数据）。 */
data class LimsTermInfo(
    val termId: String,
    val termName: String,
    val currentWeek: Int? = null,
)

data class LimsLabSession(
    val classCode: String,
    val courseName: String,
    val department: String,
    val dayOfWeek: Int,
    val beginPeriod: Int,
    val endPeriod: Int,
    val weeks: List<Int>,
    val weekExpression: String,
    val teacher: String,
    val room: String,
)

/** 首页收藏、个人日程与移动选课模型。 */
data class EasFavoriteItem(
    val qxdm: String,
    val name: String,
    val nameEn: String = "",
    val url: String = "",
)

data class EasMenuNode(
    val qxdm: String,
    val name: String,
    val url: String = "",
)

data class EasScheduleCategory(
    val code: String,
    val name: String,
    val colorHex: String = "",
)

data class EasScheduleItem(
    val id: String,
    val title: String,
    val content: String = "",
    val timeText: String = "",
    val categoryCode: String = "",
    val colorHex: String = "",
)

data class MobileEnrolledCourse(
    val id: String,
    val courseCode: String,
    val courseName: String,
    val schoolName: String = "",
    val credits: Double = 0.0,
    val propertyName: String = "",
    val teacher: String = "",
)

data class MobileSelectableCourse(
    val id: String,
    val courseId: String = "",
    val taskCode: String = "",
    val courseCode: String,
    val courseName: String,
    val schoolName: String = "",
    val credits: Double = 0.0,
    val categoryName: String = "",
    val teacher: String = "",
)

/** 本地离线缓存（绝不包含 Cookie、Token 或 LIMS 第 [14] 列学号）。 */
data class CachedAdvancedArchive(
    val schema: Int = 1,
    val savedAtMillis: Long = 0L,
    val terms: List<EasTerm> = emptyList(),
    val selectedTermKey: String? = null,
    val exams: List<EasExamItem> = emptyList(),
    val creditProgress: CreditProgressBundle? = null,
    val calendarMonths: List<CalendarMonth> = emptyList(),
    val limsTerm: LimsTermInfo? = null,
    val limsSessions: List<LimsLabSession> = emptyList(),
    val limsTermStartDate: String? = null,
)

sealed class EasAdvancedException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidCookie(message: String) : EasAdvancedException(message)
    class SessionExpired(message: String) : EasAdvancedException(message)
    class ConsentRequired(message: String) : EasAdvancedException(message)
    class Network(message: String, cause: Throwable? = null) : EasAdvancedException(message, cause)
    class Protocol(message: String, cause: Throwable? = null) : EasAdvancedException(message, cause)
}
