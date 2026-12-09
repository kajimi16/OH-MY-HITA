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

data class TeacherContact(
    val label: String,
    val value: String,
)

data class TeacherSubSection(
    val title: String,
    val content: String,
)

data class TeacherSection(
    val title: String,
    val content: String,
    val language: String = "zh",
    val subSections: List<TeacherSubSection> = emptyList(),
)

data class TeacherDetail(
    val summary: TeacherSummary,
    val post: String? = null,
    val label: String? = null,
    val position: String? = null,
    val describe: String? = null,
    val contacts: List<String> = emptyList(),
    val sections: List<TeacherSection> = emptyList(),
    val honor: String? = null,
    val discipline: String? = null,
    val country: String? = null,
    val homepageUrl: String? = null,
    val modifyDate: String? = null,
    val visitCount: Int? = null,
    val avatarBytes: ByteArray? = null,
    val structuredContacts: List<TeacherContact> = emptyList(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TeacherDetail) return false
        return summary == other.summary &&
            post == other.post &&
            label == other.label &&
            position == other.position &&
            describe == other.describe &&
            contacts == other.contacts &&
            sections == other.sections &&
            honor == other.honor &&
            discipline == other.discipline &&
            country == other.country &&
            homepageUrl == other.homepageUrl &&
            modifyDate == other.modifyDate &&
            visitCount == other.visitCount &&
            (avatarBytes contentEquals other.avatarBytes) &&
            structuredContacts == other.structuredContacts
    }

    override fun hashCode(): Int {
        var result = summary.hashCode()
        result = 31 * result + (post?.hashCode() ?: 0)
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + (position?.hashCode() ?: 0)
        result = 31 * result + (describe?.hashCode() ?: 0)
        result = 31 * result + contacts.hashCode()
        result = 31 * result + sections.hashCode()
        result = 31 * result + (honor?.hashCode() ?: 0)
        result = 31 * result + (discipline?.hashCode() ?: 0)
        result = 31 * result + (country?.hashCode() ?: 0)
        result = 31 * result + (homepageUrl?.hashCode() ?: 0)
        result = 31 * result + (modifyDate?.hashCode() ?: 0)
        result = 31 * result + (visitCount ?: 0)
        result = 31 * result + (avatarBytes?.contentHashCode() ?: 0)
        result = 31 * result + structuredContacts.hashCode()
        return result
    }
}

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
