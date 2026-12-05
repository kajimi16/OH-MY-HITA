package com.stupidtree.hita.desktop.utsz

import com.stupidtree.hita.desktop.api.DesktopWriteConsentService

/**
 * 深圳大学城一卡通与体育中心双通道会话凭据。
 *
 * 安全约束：[toString] 严格脱敏，绝不输出 [synjonesToken] 或 [yktwttCookies] 的明文值。
 */
data class UtszSession(
    val yktdtBaseUrl: String = UtszLifeClient.DEFAULT_YKTDT_BASE_URL,
    val yktwttBaseUrl: String = UtszLifeClient.DEFAULT_YKTWTT_BASE_URL,
    val synjonesToken: String? = null,
    val yktwttCookies: Map<String, String> = emptyMap(),
    val consoleAppId: String = UtszLifeClient.DEFAULT_CONSOLE_APP_ID,
    val verifiedAtMillis: Long = 0L,
    val sportsVerifiedAtMillis: Long = 0L,
    val userName: String? = null,
    val studentId: String? = null,
) {
    val hasSynjonesToken: Boolean get() = !synjonesToken.isNullOrBlank()
    val hasSportsSession: Boolean get() = yktwttCookies.isNotEmpty()

    override fun toString(): String =
        "UtszSession(" +
            "yktdtBaseUrl=$yktdtBaseUrl, " +
            "yktwttBaseUrl=$yktwttBaseUrl, " +
            "hasSynjonesToken=$hasSynjonesToken, " +
            "yktwttCookieKeys=${yktwttCookies.keys.sorted()}, " +
            "userName=${userName.orEmpty()}, " +
            "verifiedAtMillis=$verifiedAtMillis, " +
            "sportsVerifiedAtMillis=$sportsVerifiedAtMillis)"
}

/**
 * 宿舍水电费房间偏好，安全持久化于插件 `filesDir` 中。
 */
data class UtszRoomPreference(
    val feeitemid: Int = UtszUtilityFeeItem.LIYUAN_6_10.feeItemId,
    val campus: String = "",
    val campusName: String = "",
    val building: String = "",
    val buildingName: String = "",
    val floor: String = "",
    val floorName: String = "",
    val room: String = "",
    val roomName: String = "",
)

/**
 * 全校 5 种宿舍水电费项目枚举（对应 `yktdt.utsz.edu.cn` 的 `charge/feeitem` 协议）。
 */
enum class UtszUtilityFeeItem(
    val feeItemId: Int,
    val title: String,
    val shortArea: String,
) {
    LIYUAN_6_10(205, "哈工大荔园 6-10 栋公寓楼水电费", "荔园 6-10 栋"),
    GRAD_ELECTRICITY(202, "研究生公寓楼电表缴费", "研究生公寓电费"),
    GRAD_WATER(203, "研究生公寓楼水表缴费", "研究生公寓水费"),
    DESIGN_ACADEMY(204, "哈工大国际设计学院公寓水电缴费", "国际设计学院水电"),
    INTL_CAMPUS(221, "深圳大学城国际校区水电费缴费", "国际校区水电"),
    ;

    companion object {
        fun fromId(feeItemId: Int): UtszUtilityFeeItem? =
            entries.firstOrNull { it.feeItemId == feeItemId }
    }
}

data class UtszCascadeOption(
    val value: String,
    val name: String,
)

data class UtszUtilityBalance(
    val feeitemid: Int,
    val feeItemName: String,
    val roomName: String,
    val surplusCharge: String,
    val totalBalanceYuan: String? = null,
    val prepaidBalanceYuan: String? = null,
    val subsidyElecYuan: String? = null,
    val subsidyWaterYuan: String? = null,
    val subsidyTotalYuan: String? = null,
    val totalElecKwh: String? = null,
    val totalWaterTon: String? = null,
    val totalUsageAmountYuan: String? = null,
    val allocationElecKwh: String? = null,
    val allocationWaterTon: String? = null,
    val allocationAmountYuan: String? = null,
    val updateDateTime: String = "",
    val showData: Map<String, String> = emptyMap(),
)

data class UtszUserProfile(
    val name: String = "",
    val studentId: String = "",
    val identityName: String = "",
    val departmentName: String = "",
)

data class UtszCampusCard(
    val account: String,
    val name: String,
    val cardName: String,
    val cardType: String,
    val dbBalanceFen: Long,
    val dbBalanceYuan: String,
    val unsettleAmountFen: Long,
    val unsettleAmountYuan: String,
    val elecAccamtFen: Long,
    val elecAccamtYuan: String,
    val lostFlag: Int,
    val freezeFlag: Int,
    val expDate: String,
) {
    val isNormal: Boolean get() = lostFlag == 0 && freezeFlag == 0

    val statusText: String
        get() = when {
            lostFlag != 0 && freezeFlag != 0 -> "已挂失且冻结"
            lostFlag != 0 -> "已挂失"
            freezeFlag != 0 -> "已冻结"
            else -> "正常"
        }
}

data class UtszTurnoverRecord(
    val time: String,
    val summary: String,
    val turnoverType: String,
    val payName: String,
    val remark: String,
    val tranamtFen: Long,
    val tranamtYuan: String,
    val cardBalanceFen: Long?,
    val cardBalanceYuan: String?,
)

data class UtszTurnoverPage(
    val total: Int,
    val current: Int,
    val size: Int,
    val pages: Int,
    val records: List<UtszTurnoverRecord>,
)

data class UtszDailySpend(
    val date: String,
    val amountYuan: String,
)

data class UtszMonthlyStats(
    val month: String,
    val dailySpends: List<UtszDailySpend>,
    val totalIncomeYuan: String? = null,
    val totalExpensesYuan: String? = null,
)

data class UtszSportProject(
    val id: String,
    val name: String,
    val venueId: String = "",
    val projectType: Int = 1,
    val openStatus: Int = 200,
    val salePrice: String = "",
    val sportType: String = "",
    val venueName: String = "",
) {
    val isOpen: Boolean get() = openStatus == 200
}

data class UtszSportCalendarDay(
    val id: String,
    val sliceDate: String,
    val projectId: String,
    val status: Int,
    val openStatus: Int,
    val isSale: Int,
    val sliceNum: Int,
    val lockNum: Int,
    val openNum: Int,
    val saleTime: String = "",
    val week: String = "",
) {
    val isBookable: Boolean get() = isSale == 200 && openStatus == 200
}

data class UtszSportPlace(
    val placeId: String,
    val placeName: String,
    val shortName: String = "",
    val groupName: String = "",
)

data class UtszSportSlice(
    val id: String,
    val placeId: String,
    val placeName: String,
    val startTime: String,
    val endTime: String,
    val status: Int,
    val stockNum: Int? = null,
    val priceFen: Long? = null,
    val priceYuan: String = "",
    val closeMemo: String = "",
    val payTypes: String = "",
    val freeType: Int = 0,
) {
    /**
     * 规范约定：`status == 200`（且库存未清零）代表可预约；`status == 300` 代表已占用不可约。
     */
    val isAvailable: Boolean get() = status == 200 && (stockNum == null || stockNum > 0)

    val statusLabel: String
        get() = when {
            isAvailable -> "可约 (200)"
            status == 300 -> "已占 (300)"
            else -> "不可约 ($status)"
        }
}

data class UtszSportSliceMatrix(
    val projectId: String,
    val sliceDate: String,
    val places: List<UtszSportPlace>,
    val slices: List<UtszSportSlice>,
)

data class UtszSportOrder(
    val id: String,
    val title: String,
    val placeName: String = "",
    val date: String = "",
    val timeRange: String = "",
    val statusText: String = "",
    val priceYuan: String = "",
)

data class UtszSportVipCard(
    val id: String,
    val cardNo: String,
    val name: String,
    val levelName: String,
    val balanceYuan: String,
    val giftYuan: String,
    val totalYuan: String,
)

data class UtszBookingResult(
    val submittedRemote: Boolean,
    val orderId: String? = null,
    val message: String,
)

enum class UtszLifeTab(val label: String) {
    UTILITY("宿舍水电"),
    CARD("校园卡与账单"),
    SPORTS("大学城体育"),
    AUTH("令牌与指南"),
}

data class UtszUiState(
    val synjonesConnected: Boolean = false,
    val synjonesExpired: Boolean = false,
    val sportsConnected: Boolean = false,
    val sportsExpired: Boolean = false,
    val verifiedAtText: String? = null,
    val sportsVerifiedAtText: String? = null,
    val userProfile: UtszUserProfile? = null,
    // 水电
    val roomPref: UtszRoomPreference = UtszRoomPreference(),
    val level0Options: List<UtszCascadeOption> = emptyList(),
    val level1Options: List<UtszCascadeOption> = emptyList(),
    val level2Options: List<UtszCascadeOption> = emptyList(),
    val utilityBalance: UtszUtilityBalance? = null,
    // 校园卡与流水
    val campusCards: List<UtszCampusCard> = emptyList(),
    val turnoverPage: UtszTurnoverPage? = null,
    val monthlyStats: UtszMonthlyStats? = null,
    // 体育中心
    val sportProjects: List<UtszSportProject> = emptyList(),
    val selectedProjectId: String? = null,
    val sportCalendarDays: List<UtszSportCalendarDay> = emptyList(),
    val selectedSliceDate: String? = null,
    val sliceMatrix: UtszSportSliceMatrix? = null,
    val sportOrders: List<UtszSportOrder> = emptyList(),
    val vipCards: List<UtszSportVipCard> = emptyList(),
    val writeConsentAccepted: Boolean = false,
    val writeConsentSummary: String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
    val lastBookingResult: UtszBookingResult? = null,
    // 状态
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)
