package com.stupidtree.hita.desktop.affairs

/**
 * 学工与一站式待办涵盖的三套校园服务域。
 */
enum class AffairsServiceKind(
    val id: String,
    val label: String,
    val host: String,
    val defaultBaseUrl: String,
    val casEntryUrl: String,
    val homeUrl: String,
) {
    XUEGONG(
        id = "xuegong",
        label = "学工系统",
        host = "xuegong.hitsz.edu.cn",
        defaultBaseUrl = "https://xuegong.hitsz.edu.cn",
        casEntryUrl = "https://xuegong.hitsz.edu.cn/cas",
        homeUrl = "https://xuegong.hitsz.edu.cn/xs/mh",
    ),
    IHITSZ(
        id = "ihitsz",
        label = "一站式服务",
        host = "i.hitsz.edu.cn",
        defaultBaseUrl = "https://i.hitsz.edu.cn",
        casEntryUrl = "https://i.hitsz.edu.cn/service",
        homeUrl = "https://i.hitsz.edu.cn/service/a/index",
    ),
    FUWU_HIT(
        id = "fuwu_hit",
        label = "校本部联动",
        host = "fuwu.hit.edu.cn",
        defaultBaseUrl = "https://fuwu.hit.edu.cn",
        casEntryUrl = "https://fuwu.hit.edu.cn/fe/taskCenter/matterApplication",
        homeUrl = "https://fuwu.hit.edu.cn/fe/taskCenter/matterApplication",
    ),
}

/**
 * 单个校园子系统的 Cookie 会话凭据。
 *
 * 安全约束：[toString] 严格脱敏，绝不输出 Cookie 值或 `signKey` 明文。
 */
data class AffairsDomainSession(
    val service: AffairsServiceKind,
    val baseUrl: String,
    val cookies: Map<String, String>,
    val signKey: String? = null,
    val verifiedAtMillis: Long = 0L,
    val userDisplayName: String? = null,
) {
    override fun toString(): String =
        "AffairsDomainSession(service=${service.id}, baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, hasSignKey=${!signKey.isNullOrBlank()}, userDisplayName=${userDisplayName.orEmpty()}, verifiedAtMillis=$verifiedAtMillis)"
}

/**
 * 三域汇总会话包（持久化于 `affairs-session.json`）。
 *
 * 安全约束：[toString] 仅输出各子系统连接状态摘要，绝不泄露凭据明文。
 */
data class AffairsSessionBundle(
    val xuegong: AffairsDomainSession? = null,
    val ihitsz: AffairsDomainSession? = null,
    val fuwuHit: AffairsDomainSession? = null,
) {
    fun sessionFor(kind: AffairsServiceKind): AffairsDomainSession? = when (kind) {
        AffairsServiceKind.XUEGONG -> xuegong
        AffairsServiceKind.IHITSZ -> ihitsz
        AffairsServiceKind.FUWU_HIT -> fuwuHit
    }

    fun withSession(session: AffairsDomainSession): AffairsSessionBundle = when (session.service) {
        AffairsServiceKind.XUEGONG -> copy(xuegong = session)
        AffairsServiceKind.IHITSZ -> copy(ihitsz = session)
        AffairsServiceKind.FUWU_HIT -> copy(fuwuHit = session)
    }

    fun withoutSession(kind: AffairsServiceKind): AffairsSessionBundle = when (kind) {
        AffairsServiceKind.XUEGONG -> copy(xuegong = null)
        AffairsServiceKind.IHITSZ -> copy(ihitsz = null)
        AffairsServiceKind.FUWU_HIT -> copy(fuwuHit = null)
    }

    fun isEmpty(): Boolean = xuegong == null && ihitsz == null && fuwuHit == null

    override fun toString(): String =
        "AffairsSessionBundle(xuegong=$xuegong, ihitsz=$ihitsz, fuwuHit=$fuwuHit)"
}

// ============================================================================
// 学工系统（xuegong.hitsz.edu.cn）模型
// ============================================================================

data class XuegongProfile(
    val userId: String? = null,
    val name: String? = null,
    val gender: String? = null,
    val collegeCode: String? = null,
    val collegeName: String? = null,
    val grade: String? = null,
    val studentType: String? = null,
    val counselorName: String? = null,
    val isResident: String? = null,
)

data class XuegongTodoItem(
    val id: String,
    val title: String,
    val type: String = "",
    val status: String = "待处理",
    val time: String = "",
    val url: String? = null,
)

enum class ApprovalStepState {
    COMPLETED,
    CURRENT,
    UPCOMING,
}

data class XuegongApprovalStep(
    val name: String,
    val state: ApprovalStepState,
    val handler: String = "",
    val time: String = "",
    val opinion: String = "",
)

data class XuegongApplicationItem(
    val id: String,
    val type: String = "",
    val title: String,
    val currentStepLabel: String = "",
    val currentStepNum: Int? = null,
    val totalSteps: Int? = null,
    val steps: List<XuegongApprovalStep> = emptyList(),
    val url: String? = null,
)

data class XuegongScholarshipItem(
    val year: String = "",
    val name: String,
    val level: String = "",
    val amount: String = "",
    val status: String = "",
)

data class XuegongHonorItem(
    val year: String = "",
    val name: String,
    val level: String = "",
    val status: String = "",
)

data class XuegongLeaveItem(
    val id: String,
    val title: String,
    val formName: String = "",
    val deptName: String = "",
    val createdTime: String = "",
    val status: String = "",
    val handler: String = "",
    val opinion: String = "",
)

data class XuegongSnapshot(
    val profile: XuegongProfile? = null,
    val unreadCount: Int = 0,
    val todos: List<XuegongTodoItem> = emptyList(),
    val applications: List<XuegongApplicationItem> = emptyList(),
    val scholarships: List<XuegongScholarshipItem> = emptyList(),
    val honors: List<XuegongHonorItem> = emptyList(),
    val leaveRecords: List<XuegongLeaveItem> = emptyList(),
)

// ============================================================================
// 深圳一站式服务大厅（i.hitsz.edu.cn）模型
// ============================================================================

data class IhitszServiceItem(
    val id: String,
    val name: String,
    val deptName: String = "",
    val way: String = "",
    val role: String = "",
    val evaluateScore: String = "",
    val guideUrl: String = "",
)

data class IhitszTaskItem(
    val id: String,
    val title: String,
    val status: String = "",
    val createDate: String = "",
    val appName: String = "",
    val url: String? = null,
)

data class IhitszPage<T>(
    val count: Int = 0,
    val pageNo: Int = 1,
    val pageSize: Int = 20,
    val totalPages: Int = 1,
    val items: List<T> = emptyList(),
)

enum class IhitszTaskBox(val label: String) {
    NEED("我的待办"),
    DONE("我的已办"),
    MY_INITIATED("我发起的"),
}

data class IhitszSnapshot(
    val needTasks: IhitszPage<IhitszTaskItem> = IhitszPage(),
    val doneTasks: IhitszPage<IhitszTaskItem> = IhitszPage(),
    val myTasks: IhitszPage<IhitszTaskItem> = IhitszPage(),
    val recommendedServices: List<IhitszServiceItem> = emptyList(),
    val catalogPage: IhitszPage<IhitszServiceItem> = IhitszPage(),
    val catalogQuery: String = "",
)

// ============================================================================
// 联动网上办事大厅（fuwu.hit.edu.cn）模型
// ============================================================================

data class FuwuUserInfo(
    val uid: String? = null,
    val username: String? = null,
    val number: String? = null,
    val name: String? = null,
    val departId: String? = null,
    val departName: String? = null,
    val identityType: String? = null,
)

data class FuwuSessionItem(
    val id: String,
    val appName: String,
    val status: String = "",
    val createTime: String = "",
    val url: String? = null,
)

data class FuwuTaskItem(
    val id: String,
    val title: String,
    val status: String = "",
    val createTime: String = "",
    val appName: String = "",
    val url: String? = null,
)

data class FuwuMessageItem(
    val id: String,
    val title: String,
    val content: String = "",
    val createTime: String = "",
    val isRead: Boolean = false,
)

data class FuwuSnapshot(
    val userInfo: FuwuUserInfo? = null,
    val sessions: List<FuwuSessionItem> = emptyList(),
    val sessionTotal: Int = 0,
    val runningCount: Int = 0,
    val tasks: List<FuwuTaskItem> = emptyList(),
    val taskTotal: Int = 0,
    val messages: List<FuwuMessageItem> = emptyList(),
    val messageTotal: Int = 0,
)

// ============================================================================
// UI 状态与页签
// ============================================================================

enum class AffairsTab(val label: String, val service: AffairsServiceKind) {
    XUEGONG("学工系统", AffairsServiceKind.XUEGONG),
    IHITSZ("一站式服务", AffairsServiceKind.IHITSZ),
    FUWU_HIT("校本部联动", AffairsServiceKind.FUWU_HIT),
}

data class ServiceAuthUiState(
    val loggedIn: Boolean = false,
    val sessionExpired: Boolean = false,
    val verifiedAtText: String? = null,
    val userDisplayName: String? = null,
)

data class AffairsUiState(
    val xuegongAuth: ServiceAuthUiState = ServiceAuthUiState(),
    val ihitszAuth: ServiceAuthUiState = ServiceAuthUiState(),
    val fuwuHitAuth: ServiceAuthUiState = ServiceAuthUiState(),
    val xuegong: XuegongSnapshot? = null,
    val ihitsz: IhitszSnapshot? = null,
    val fuwuHit: FuwuSnapshot? = null,
    val selectedIhitszBox: IhitszTaskBox = IhitszTaskBox.NEED,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
) {
    fun authFor(service: AffairsServiceKind): ServiceAuthUiState = when (service) {
        AffairsServiceKind.XUEGONG -> xuegongAuth
        AffairsServiceKind.IHITSZ -> ihitszAuth
        AffairsServiceKind.FUWU_HIT -> fuwuHitAuth
    }

    fun pendingCountFor(service: AffairsServiceKind): Int = when (service) {
        AffairsServiceKind.XUEGONG -> {
            val snap = xuegong ?: return 0
            val todoCount = snap.todos.size
            val activeApps = snap.applications.count { app ->
                val cur = app.currentStepNum
                val total = app.totalSteps
                cur == null || total == null || cur < total
            }
            todoCount + activeApps
        }
        AffairsServiceKind.IHITSZ -> ihitsz?.needTasks?.let { maxOf(it.count, it.items.size) } ?: 0
        AffairsServiceKind.FUWU_HIT -> {
            val snap = fuwuHit ?: return 0
            val taskCount = maxOf(snap.taskTotal, snap.tasks.size)
            val runningCount = maxOf(
                snap.runningCount,
                snap.sessions.count { it.status.equals("running", ignoreCase = true) || it.status == "审批中" },
            )
            taskCount + runningCount
        }
    }

    fun totalPendingCount(): Int = AffairsServiceKind.entries.sumOf { pendingCountFor(it) }
}
