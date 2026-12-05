package com.stupidtree.hita.desktop.portal

/**
 * 深圳综合信息门户（`dxcdp.hitsz.edu.cn`）会话凭据。
 *
 * 安全约束：[toString] 严格脱敏，绝不输出 [token] 明文。
 */
data class PortalSession(
    val baseUrl: String,
    val token: String,
    val verifiedAtMillis: Long = 0L,
    val userName: String? = null,
    val loginName: String? = null,
) {
    override fun toString(): String =
        "PortalSession(baseUrl=$baseUrl, hasToken=${token.isNotBlank()}, userName=${userName.orEmpty()}, verifiedAtMillis=$verifiedAtMillis)"
}

data class PortalUserProfile(
    val id: String? = null,
    val loginName: String? = null,
    val name: String? = null,
    val userType: String? = null,
    val department: String? = null,
    val office: String? = null,
)

data class CampusCardSummary(
    val balanceFen: Long?,
    val balanceYuan: String,
    val cardStatus: String,
    val updatedTime: String,
    val yesterdaySpending: String? = null,
    val weekSpending: String? = null,
    val monthSpending: String? = null,
)

data class CampusCardTransaction(
    val amountFen: Long?,
    val amountYuan: String,
    val effectDate: String,
    val merchantName: String,
    val transactionName: String,
)

data class CampusCardTransactionsPage(
    val total: Int,
    val pageNum: Int,
    val pageSize: Int,
    val items: List<CampusCardTransaction>,
)

enum class PortalNewsCategory(
    val endpoint: String,
    val label: String,
) {
    WORK_NOTICE("workNotice", "工作通知"),
    NEWS("news", "校区要闻"),
    SYNTHESIZE_NEWS("synthesizeNews", "综合新闻"),
    MEETING_ACTIVITIES("meetingActivities", "会议活动"),
    ANNOUNCEMENT_PUBLICITY("announcementPublicity", "公告公示"),
    INFORMATION("information", "校园资讯"),
}

data class PortalNewsItem(
    val id: String? = null,
    val title: String,
    val department: String,
    val publishTime: String,
    val url: String? = null,
)

data class PortalBookBorrow(
    val bookName: String,
    val borrowDate: String,
    val dueDate: String,
    val status: String,
)

data class PortalBookBorrowPage(
    val total: Int,
    val pageNum: Int,
    val items: List<PortalBookBorrow>,
)

data class PortalMyApplyItem(
    val id: String? = null,
    val title: String,
    val status: String,
    val time: String,
    val url: String? = null,
)

data class PortalMyApplyPage(
    val total: Int,
    val pageNum: Int,
    val pageSize: Int,
    val items: List<PortalMyApplyItem>,
)

data class PortalAppEntrance(
    val id: String,
    val name: String,
    val type: String,
    val url: String,
    val deptName: String,
    val visitsCount: Int = 0,
)

data class BadmintonCourt(
    val id: String,
    val name: String,
    val location: String = "",
    val status: String = "",
)

data class BadmintonUserInfo(
    val name: String,
    val personId: String,
    val unitName: String,
    val contact: String,
)

data class BadmintonTimeBlock(
    val startTime: String,
    val endTime: String,
)

data class BadmintonSlot(
    val hour: Int,
    val startTime: String,
    val endTime: String,
    val bookingTime: String,
    val available: Boolean,
    val reason: String? = null,
)

data class BadmintonDaySchedule(
    val date: String,
    val isAvail: Boolean,
    val occupiedTimes: List<String>,
    val timeBlocks: List<BadmintonTimeBlock>,
    val slots: List<BadmintonSlot>,
)

data class BadmintonCaptchaChallenge(
    val token: String,
    val bgDataUri: String,
    val sliderDataUri: String,
    val width: Int,
    val y: Int,
    val blockSize: Int,
) {
    override fun toString(): String =
        "BadmintonCaptchaChallenge(hasToken=${token.isNotBlank()}, width=$width, y=$y, blockSize=$blockSize)"
}

data class BadmintonBookingPayload(
    val applyName: String,
    val personId: String,
    val applyUnitName: String,
    val contact: String,
    val bdmId: String,
    val bdmName: String,
    val bookingDate: String,
    val bookingTime: String,
    val bookingCategory: String = "1",
)

data class BadmintonBookingResult(
    val applyId: String? = null,
    val status: String? = null,
    val message: String,
)

enum class PortalTab(val label: String) {
    CARD("校园卡"),
    NEWS("校园资讯"),
    LIFE("借阅与办事"),
    APPS("校内应用"),
    BADMINTON("羽毛球预约"),
}

data class PortalUiState(
    val loggedIn: Boolean = false,
    val sessionExpired: Boolean = false,
    val verifiedAtText: String? = null,
    val userProfile: PortalUserProfile? = null,
    val cardSummary: CampusCardSummary? = null,
    val transactionsPage: CampusCardTransactionsPage? = null,
    val selectedNewsCategory: PortalNewsCategory = PortalNewsCategory.WORK_NOTICE,
    val newsByCategory: Map<PortalNewsCategory, List<PortalNewsItem>> = emptyMap(),
    val newsPageNum: Int = 1,
    val bookBorrows: PortalBookBorrowPage? = null,
    val applyStatusFilter: String = "0",
    val myApplies: PortalMyApplyPage? = null,
    val allApps: List<PortalAppEntrance> = emptyList(),
    val hotApps: List<PortalAppEntrance> = emptyList(),
    val badmintonUser: BadmintonUserInfo? = null,
    val badmintonCourts: List<BadmintonCourt> = emptyList(),
    val selectedCourtId: String? = null,
    val badmintonDays: List<BadmintonDaySchedule> = emptyList(),
    val badmintonCaptcha: BadmintonCaptchaChallenge? = null,
    val badmintonCaptchaVerified: Boolean = false,
    val writeConsentAccepted: Boolean = false,
    val lastBookingResult: BadmintonBookingResult? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)
