package com.stupidtree.hita.desktop.career

enum class CareerTab(val label: String) {
    TALKS("专场宣讲会"),
    RECRUITMENTS("校招与实习"),
    NOTICES("就业通知"),
    LECTURES("学术讲座"),
}

data class CampusTalk(
    val id: String,
    val title: String,
    val company: String,
    val industry: String? = null,
    val companyScale: String? = null,
    val date: String,
    val startTime: String? = null,
    val endTime: String? = null,
    val venue: String? = null,
    val capacity: String? = null,
    val format: String? = null,
) {
    val timeRangeText: String
        get() = listOfNotNull(startTime, endTime).takeIf { it.isNotEmpty() }?.joinToString("-") ?: "时间待定"
}

data class JobRecruitment(
    val id: String,
    val company: String,
    val title: String,
    val jobType: String,
    val industry: String? = null,
    val companyScale: String? = null,
    val companyNature: String? = null,
    val province: String? = null,
    val city: String? = null,
    val requiresBachelor: Boolean = false,
    val requiresMaster: Boolean = false,
    val requiresPhd: Boolean = false,
    val startDate: String? = null,
    val endDate: String? = null,
    val applyChannel: String? = null,
    val publishedAt: String? = null,
    val pinned: Boolean = false,
) {
    val degreeTags: List<String>
        get() = buildList {
            if (requiresBachelor) add("本科")
            if (requiresMaster) add("硕士")
            if (requiresPhd) add("博士")
        }
}

data class CareerNotice(
    val id: String,
    val title: String,
    val publishedAt: String? = null,
    val pinned: Boolean = false,
    val targetUrl: String? = null,
)

data class AcademicLecture(
    val title: String,
    val url: String,
    val publishDate: String? = null,
)

data class CareerUiState(
    val activeTab: CareerTab = CareerTab.TALKS,
    val yearMonth: String = "",
    val searchKeyword: String = "",
    val jobType: String = "0",
    val talks: List<CampusTalk> = emptyList(),
    val recruitments: List<JobRecruitment> = emptyList(),
    val notices: List<CareerNotice> = emptyList(),
    val lectures: List<AcademicLecture> = emptyList(),
    val agendaSyncedCount: Int = 0,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)
