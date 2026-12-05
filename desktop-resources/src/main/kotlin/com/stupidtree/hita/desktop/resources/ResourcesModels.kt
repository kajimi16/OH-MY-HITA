package com.stupidtree.hita.desktop.resources

enum class ResourcesTab(val label: String) {
    TEACHERS("教师检索"),
    RAIN_CLASSROOM("深圳雨课堂"),
    SOFTWARE("正版软件"),
}

data class TeacherSummary(
    val id: String,
    val name: String,
    val urlSlug: String,
    val department: String?,
) {
    fun profileUrl(baseUrl: String): String {
        val cleanBase = baseUrl.trimEnd('/')
        val slug = urlSlug.trim('/')
        return if (slug.isNotEmpty()) "$cleanBase/$slug?id=$id" else "$cleanBase/search-teacher-by-phoneticize?condition=$name"
    }
}

data class TeacherSection(
    val title: String,
    val content: String,
)

data class TeacherDetail(
    val summary: TeacherSummary,
    val post: String? = null,
    val label: String? = null,
    val position: String? = null,
    val describe: String? = null,
    val contacts: List<String> = emptyList(),
    val sections: List<TeacherSection> = emptyList(),
)

data class RainClassify(
    val id: Long,
    val name: String,
)

data class RainCourseSummary(
    val productId: Long,
    val classroomId: Long?,
    val name: String,
    val shortIntro: String?,
    val sellTypeName: String?,
    val teacherName: String?,
    val categories: List<String> = emptyList(),
    val enrollCount: Int = 0,
    val sign: String? = null,
)

data class RainCourseDetail(
    val classroomId: Long,
    val name: String,
    val shortIntro: String?,
    val credit: Double?,
    val hours: Double?,
    val teachers: List<String> = emptyList(),
    val description: String? = null,
)

data class LicensedSoftwareItem(
    val softwareId: String,
    val title: String,
    val detailPath: String,
    val category: String? = null,
)

data class LicensedSoftwareVersion(
    val versionId: String,
    val versionName: String,
    val md5: String?,
    val sort: Int,
)

data class LicensedSoftwareDetail(
    val item: LicensedSoftwareItem,
    val versions: List<LicensedSoftwareVersion> = emptyList(),
)

data class ResourcesUiState(
    val activeTab: ResourcesTab = ResourcesTab.TEACHERS,
    val teacherQuery: String = "",
    val teachers: List<TeacherSummary> = emptyList(),
    val selectedTeacherDetail: TeacherDetail? = null,
    val rainQuery: String = "",
    val rainClassifies: List<RainClassify> = emptyList(),
    val selectedClassifyId: Long? = null,
    val rainCourses: List<RainCourseSummary> = emptyList(),
    val rainTotalCount: Int = 0,
    val selectedRainDetail: RainCourseDetail? = null,
    val selectedSoftwareCategory: Int? = null,
    val softwareItems: List<LicensedSoftwareItem> = emptyList(),
    val selectedSoftwareDetail: LicensedSoftwareDetail? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)
