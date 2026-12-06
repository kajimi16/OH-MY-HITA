package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.AttachmentDownloadState
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.homework.SubmitErrorInfo
import com.stupidtree.hita.desktop.homework.grader.GraderSessionPolicy
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

private enum class PlatformFilter(val label: String) {
    ALL("全部平台"),
    GRADER("Grader"),
    GENIUSTA("GeniusTA"),
}

private enum class StatusFilter(val label: String) {
    PENDING("待提交"),
    OVERDUE_UNSUBMITTED("逾期未提交"),
    LATE_SUBMITTED("逾期已提交"),
    ON_TIME_SUBMITTED("按时已提交"),
    ALL("全部"),
}

private enum class GraderAuthMode(val label: String) {
    SSO("统一身份认证"),
    COOKIE("Cookie 会话"),
}

private enum class GeniusTaAuthMode(val label: String) {
    CREDENTIALS("账号密码"),
    COOKIE("Cookie 会话"),
}

private enum class WorkspaceTab {
    HOMEWORK,
    COURSE_DOCS,
}

private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val SHORT_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private const val TWENTY_FOUR_HOURS_MILLIS = 24L * 60 * 60 * 1000

/**
 * Grader & GeniusTA 桌面端交互式 Compose 工作台面板。
 *
 * 独立放在单独文件中，确保纯宿主加载测试在未渲染 UI 时不会提前链接 Compose Material/Foundation 类。
 */
@Composable
internal fun HomeworkPluginPanel(controller: HomeworkController) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    DisposableEffect(controller) {
        val handle = controller.addStateListener { next ->
            if (SwingUtilities.isEventDispatchThread()) {
                uiState = next
            } else {
                SwingUtilities.invokeLater { uiState = next }
            }
        }
        onDispose { handle.close() }
    }

    // 若本地已保存会话但尚未拉取数据，面板首次展示时自动静默刷新一次
    LaunchedEffect(controller) {
        if ((uiState.graderConnected || uiState.geniusTaConnected) && uiState.items.isEmpty()) {
            controller.refreshAllAsync()
        }
    }

    var workspaceTab by remember { mutableStateOf(WorkspaceTab.HOMEWORK) }
    var platformFilter by remember { mutableStateOf(PlatformFilter.ALL) }
    var statusFilter by remember { mutableStateOf(StatusFilter.PENDING) }
    var userPickedStatusFilter by remember { mutableStateOf(false) }
    var selectedCourse by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedItemKey by remember { mutableStateOf<String?>(null) }

    var showAccountPanel by remember(controller) {
        mutableStateOf(!uiState.graderConnected && !uiState.geniusTaConnected)
    }
    var showGraderConnect by remember { mutableStateOf(!uiState.graderConnected) }
    var showGeniusTaConnect by remember { mutableStateOf(!uiState.geniusTaConnected) }

    var graderAuthMode by remember { mutableStateOf(GraderAuthMode.SSO) }
    var graderUsername by remember { mutableStateOf("") }
    var graderPassword by remember { mutableStateOf("") }
    var graderCookieInput by remember { mutableStateOf("") }

    var geniusTaAuthMode by remember { mutableStateOf(GeniusTaAuthMode.CREDENTIALS) }
    var geniusTaUsername by remember { mutableStateOf("") }
    var geniusTaPassword by remember { mutableStateOf("") }
    var geniusTaCookieInput by remember { mutableStateOf("") }

    var submitTarget by remember { mutableStateOf<HomeworkItem?>(null) }
    var selectedUploadFile by remember { mutableStateOf<File?>(null) }
    var uploadValidationError by remember { mutableStateOf<String?>(null) }
    var submitNote by remember { mutableStateOf("") }
    var browserHint by remember { mutableStateOf<String?>(null) }

    val t = pluginUiTokens()
    val now = System.currentTimeMillis()

    val pendingCount = remember(uiState.items) { uiState.pendingUpcomingCount(now) }
    val overdueUnsubmittedCount = remember(uiState.items) { uiState.overdueUnsubmittedCount(now) }
    val lateSubmittedCount = remember(uiState.items) { uiState.lateSubmittedCount() }
    val onTimeSubmittedCount = remember(uiState.items) { uiState.onTimeSubmittedCount() }
    val urgentSoonCount = remember(uiState.items) {
        uiState.items.count { item ->
            item.published &&
                item.isPendingUpcoming(now) &&
                item.dueAtMillis != null &&
                item.dueAtMillis - now <= TWENTY_FOUR_HOURS_MILLIS
        }
    }

    // 首次同步完数据后，若当前没有「待提交」但存在其他项，自动切到最相关分组，避免首页空白
    LaunchedEffect(uiState.items) {
        if (!userPickedStatusFilter && uiState.items.isNotEmpty()) {
            statusFilter = when {
                pendingCount > 0 -> StatusFilter.PENDING
                overdueUnsubmittedCount > 0 -> StatusFilter.OVERDUE_UNSUBMITTED
                lateSubmittedCount > 0 -> StatusFilter.LATE_SUBMITTED
                else -> StatusFilter.ON_TIME_SUBMITTED
            }
        }
    }

    val platformAndQueryBase = remember(uiState.items, platformFilter, searchQuery) {
        val query = searchQuery.trim()
        uiState.items.filter { item ->
            val matchPlatform = when (platformFilter) {
                PlatformFilter.ALL -> true
                PlatformFilter.GRADER -> item.platform == HomeworkPlatform.GRADER
                PlatformFilter.GENIUSTA -> item.platform == HomeworkPlatform.GENIUSTA
            }
            val matchQuery = query.isEmpty() ||
                item.title.contains(query, ignoreCase = true) ||
                item.courseTitle.contains(query, ignoreCase = true) ||
                item.description.orEmpty().contains(query, ignoreCase = true)
            matchPlatform && matchQuery
        }
    }

    val statusScopedBase = remember(platformAndQueryBase, statusFilter) {
        platformAndQueryBase.filter { item ->
            when (statusFilter) {
                StatusFilter.PENDING -> item.isPendingUpcoming(now)
                StatusFilter.OVERDUE_UNSUBMITTED -> item.isOverdueUnsubmitted(now)
                StatusFilter.LATE_SUBMITTED -> item.isLateSubmitted()
                StatusFilter.ON_TIME_SUBMITTED -> item.submitted && !item.isLateSubmitted()
                StatusFilter.ALL -> true
            }
        }
    }

    val courseCounts = remember(statusScopedBase) {
        statusScopedBase
            .groupingBy { it.courseTitle }
            .eachCount()
            .entries
            .sortedBy { it.key }
    }
    val availableCourseNames = remember(courseCounts) { courseCounts.map { it.key } }
    if (selectedCourse != null && selectedCourse !in availableCourseNames) {
        selectedCourse = null
    }

    val filteredItems = remember(statusScopedBase, selectedCourse, statusFilter) {
        val base = statusScopedBase.filter { selectedCourse == null || it.courseTitle == selectedCourse }
        sortItemsForFilter(base, statusFilter, now)
    }

    val selectedItem = remember(filteredItems, selectedItemKey) {
        filteredItems.firstOrNull { it.uniqueKey == selectedItemKey } ?: filteredItems.firstOrNull()
    }
    if (selectedItem != null && selectedItem.uniqueKey != selectedItemKey) {
        selectedItemKey = selectedItem.uniqueKey
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val splitWorkspace = maxWidth >= 820.dp && maxHeight >= 460.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .let { mod -> if (splitWorkspace) mod else mod.verticalScroll(rememberScrollState()) },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. 顶部无框控制栏（36dp）+ 固定 2dp 异步进度条
            WorkspaceTopBar(
                uiState = uiState,
                workspaceTab = workspaceTab,
                onSelectTab = { workspaceTab = it },
                pendingCount = pendingCount,
                overdueUnsubmittedCount = overdueUnsubmittedCount,
                lateSubmittedCount = lateSubmittedCount,
                showAccountPanel = showAccountPanel,
                compact = !splitWorkspace,
                onToggleAccounts = { showAccountPanel = !showAccountPanel },
                onClickGraderPill = {
                    showAccountPanel = true
                    showGraderConnect = true
                },
                onClickGeniusTaPill = {
                    showAccountPanel = true
                    showGeniusTaConnect = true
                },
                onRefreshAll = { controller.refreshAllAsync() },
            )

            // 提示 / 异常横幅
            val activeBanner = browserHint ?: uiState.bannerMessage
            if (!activeBanner.isNullOrBlank()) {
                PluginCalloutBanner(
                    text = activeBanner,
                    tone = PluginBadgeTone.INFO,
                    actionLabel = if (browserHint != null) "关闭" else null,
                    onAction = if (browserHint != null) ({ browserHint = null }) else null,
                )
            }

            // 2. 折叠式账号与登录面板
            if (showAccountPanel) {
                AccountsAndLoginDrawer(
                    controller = controller,
                    uiState = uiState,
                    showGraderConnect = showGraderConnect,
                    onToggleGraderConnect = { showGraderConnect = !showGraderConnect },
                    showGeniusTaConnect = showGeniusTaConnect,
                    onToggleGeniusTaConnect = { showGeniusTaConnect = !showGeniusTaConnect },
                    graderAuthMode = graderAuthMode,
                    onGraderAuthModeChange = { graderAuthMode = it },
                    graderUsername = graderUsername,
                    onGraderUsernameChange = { graderUsername = it },
                    graderPassword = graderPassword,
                    onGraderPasswordChange = { graderPassword = it },
                    graderCookieInput = graderCookieInput,
                    onGraderCookieInputChange = { graderCookieInput = it },
                    geniusTaAuthMode = geniusTaAuthMode,
                    onGeniusTaAuthModeChange = { geniusTaAuthMode = it },
                    geniusTaUsername = geniusTaUsername,
                    onGeniusTaUsernameChange = { geniusTaUsername = it },
                    geniusTaPassword = geniusTaPassword,
                    onGeniusTaPasswordChange = { geniusTaPassword = it },
                    geniusTaCookieInput = geniusTaCookieInput,
                    onGeniusTaCookieInputChange = { geniusTaCookieInput = it },
                    onBrowserHint = { browserHint = it },
                    onCloseDrawer = { showAccountPanel = false },
                )
            }

            if (workspaceTab == WorkspaceTab.COURSE_DOCS) {
                CourseDocsWorkspace(
                    controller = controller,
                    uiState = uiState,
                    splitWorkspace = splitWorkspace,
                    modifier = if (splitWorkspace) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth(),
                    onOpenGeniusTaLogin = {
                        showAccountPanel = true
                        showGeniusTaConnect = true
                    },
                    onOpenInBrowser = { url -> browserHint = openExternalBrowser(url) },
                )
            } else {
                // 3. 四象限状态概览 KPI 卡片
                if (splitWorkspace) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KpiRowContent(
                            modifierForTile = { Modifier.weight(1f) },
                            pendingCount = pendingCount,
                            urgentSoonCount = urgentSoonCount,
                            overdueUnsubmittedCount = overdueUnsubmittedCount,
                            lateSubmittedCount = lateSubmittedCount,
                            onTimeSubmittedCount = onTimeSubmittedCount,
                            statusFilter = statusFilter,
                            onSelectStatus = { next ->
                                userPickedStatusFilter = true
                                statusFilter = next
                            },
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PluginKpiTile(
                                title = "待提交",
                                count = pendingCount,
                                hint = if (urgentSoonCount > 0) "$urgentSoonCount 项 24h 内截止" else "尚未过期",
                                accentBar = t.primary,
                                accentInk = t.primary,
                                selected = statusFilter == StatusFilter.PENDING,
                                onClick = {
                                    userPickedStatusFilter = true
                                    statusFilter = StatusFilter.PENDING
                                },
                                modifier = Modifier.weight(1f),
                            )
                            PluginKpiTile(
                                title = "逾期未提交",
                                count = overdueUnsubmittedCount,
                                hint = if (overdueUnsubmittedCount > 0) "已超截止时间且未交" else "无逾期未交",
                                accentBar = t.dangerDot,
                                accentInk = t.dangerText,
                                selected = statusFilter == StatusFilter.OVERDUE_UNSUBMITTED,
                                onClick = {
                                    userPickedStatusFilter = true
                                    statusFilter = StatusFilter.OVERDUE_UNSUBMITTED
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PluginKpiTile(
                                title = "逾期已提交",
                                count = lateSubmittedCount,
                                hint = "超截止时间后补交",
                                accentBar = t.warningDot,
                                accentInk = t.warningText,
                                selected = statusFilter == StatusFilter.LATE_SUBMITTED,
                                onClick = {
                                    userPickedStatusFilter = true
                                    statusFilter = StatusFilter.LATE_SUBMITTED
                                },
                                modifier = Modifier.weight(1f),
                            )
                            PluginKpiTile(
                                title = "按时已提交",
                                count = onTimeSubmittedCount,
                                hint = "截止前已完成提交",
                                accentBar = t.successDot,
                                accentInk = t.successText,
                                selected = statusFilter == StatusFilter.ON_TIME_SUBMITTED,
                                onClick = {
                                    userPickedStatusFilter = true
                                    statusFilter = StatusFilter.ON_TIME_SUBMITTED
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 4. 紧凑筛选与 32dp 搜索栏
                FilterAndSearchToolbar(
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    platformFilter = platformFilter,
                    onPlatformFilterChange = { platformFilter = it },
                    statusFilter = statusFilter,
                    onStatusFilterChange = { next ->
                        userPickedStatusFilter = true
                        statusFilter = next
                    },
                    selectedCourse = selectedCourse,
                    onCourseSelect = { selectedCourse = it },
                    courseCounts = courseCounts,
                    totalInStatus = statusScopedBase.size,
                    compact = !splitWorkspace,
                )

                // 5. 作业与实验主体内容区：Master-Detail 1dp 垂直分割线
                if (!uiState.graderConnected && !uiState.geniusTaConnected && uiState.items.isEmpty()) {
                    PluginEmptyState(
                        title = "尚未连接任何作业平台",
                        description = "在上方展开并登录 Grader 或 GeniusTA 后，可一站式管理待交作业、查看逾期区分、下载附件并直接提交实验报告。",
                        actionLabel = if (!showAccountPanel) "展开账号登录" else null,
                        onAction = if (!showAccountPanel) ({ showAccountPanel = true }) else null,
                    )
                } else if (filteredItems.isEmpty()) {
                    val emptyTitle = when (statusFilter) {
                        StatusFilter.PENDING -> "当前没有待提交作业"
                        StatusFilter.OVERDUE_UNSUBMITTED -> "没有逾期未提交的作业"
                        StatusFilter.LATE_SUBMITTED -> "没有逾期已提交的作业"
                        StatusFilter.ON_TIME_SUBMITTED -> "没有按时已提交的作业"
                        StatusFilter.ALL -> "当前筛选条件下暂无作业"
                    }
                    PluginEmptyState(
                        title = emptyTitle,
                        description = if (uiState.items.isNotEmpty()) {
                            "可以点击上方状态卡片切换查看其他分组，或清空搜索词与课程筛选。"
                        } else {
                            "已连接平台暂无已发布作业记录，可点击右上角「刷新全部」重试。"
                        },
                        actionLabel = if (selectedCourse != null || searchQuery.isNotBlank() || statusFilter != StatusFilter.ALL) {
                            "查看全部作业"
                        } else {
                            null
                        },
                        onAction = {
                            selectedCourse = null
                            searchQuery = ""
                            userPickedStatusFilter = true
                            statusFilter = StatusFilter.ALL
                        },
                    )
                } else if (splitWorkspace) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(t.card, RoundedCornerShape(10.dp))
                            .border(1.dp, t.border, RoundedCornerShape(10.dp)),
                    ) {
                        // 左栏：紧凑可扫视的无边框软选中作业列表
                        Column(
                            modifier = Modifier
                                .weight(0.40f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (item in filteredItems) {
                                CompactHomeworkRowCard(
                                    item = item,
                                    selected = selectedItem?.uniqueKey == item.uniqueKey,
                                    nowMillis = now,
                                    onClick = { selectedItemKey = item.uniqueKey },
                                )
                            }
                        }

                        // 1.dp 垂直分割线
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(t.border),
                        )

                        // 右栏：当前选中作业的完整详情、附件与提交工作区
                        Box(
                            modifier = Modifier
                                .weight(0.60f)
                                .fillMaxHeight(),
                        ) {
                            val active = selectedItem
                            if (active != null) {
                                HomeworkDetailPane(
                                    item = active,
                                    uiState = uiState,
                                    nowMillis = now,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(18.dp),
                                    onDownloadAttachment = { attachment ->
                                        val dir = chooseSaveDirectory("选择附件保存目录")
                                        if (dir != null) {
                                            controller.downloadAttachmentAsync(active, attachment, dir)
                                        }
                                    },
                                    onOpenSubmit = {
                                        controller.clearSubmitFeedback()
                                        submitTarget = active
                                        selectedUploadFile = null
                                        uploadValidationError = null
                                        submitNote = ""
                                    },
                                    onOpenInBrowser = { url ->
                                        browserHint = openExternalBrowser(url)
                                    },
                                )
                            }
                        }
                    }
                } else {
                    // 窄窗口回退为紧凑垂直详情列表
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (item in filteredItems) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(t.card, RoundedCornerShape(10.dp))
                                    .border(1.dp, t.border, RoundedCornerShape(10.dp)),
                            ) {
                                HomeworkDetailPane(
                                    item = item,
                                    uiState = uiState,
                                    nowMillis = now,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    onDownloadAttachment = { attachment ->
                                        val dir = chooseSaveDirectory("选择附件保存目录")
                                        if (dir != null) {
                                            controller.downloadAttachmentAsync(item, attachment, dir)
                                        }
                                    },
                                    onOpenSubmit = {
                                        controller.clearSubmitFeedback()
                                        submitTarget = item
                                        selectedUploadFile = null
                                        uploadValidationError = null
                                        submitNote = ""
                                    },
                                    onOpenInBrowser = { url ->
                                        browserHint = openExternalBrowser(url)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 实验报告提交二次确认弹窗覆盖层
        val target = submitTarget
        if (target != null) {
            SubmitReportOverlay(
                item = target,
                selectedFile = selectedUploadFile,
                validationError = uploadValidationError,
                note = submitNote,
                submitting = uiState.submittingAssignmentKey == target.uniqueKey,
                receipt = uiState.lastReceipt?.takeIf { it.assignmentId == target.id && it.platform == target.platform },
                submitError = uiState.submitError?.takeIf { it.assignmentKey == target.uniqueKey },
                onNoteChanged = { submitNote = it },
                onPickFile = {
                    val picked = chooseUploadFile("选择实验报告文件或压缩包")
                    if (picked != null) {
                        selectedUploadFile = picked
                        uploadValidationError = try {
                            SafeFileSupport.validateUploadFile(picked)
                            null
                        } catch (e: HomeworkException) {
                            e.message
                        }
                    }
                },
                onConfirmSubmit = {
                    val file = selectedUploadFile
                    if (file != null) {
                        controller.submitReportAsync(target, file, submitNote)
                    }
                },
                onReauthRequested = {
                    submitTarget = null
                    showAccountPanel = true
                    when (target.platform) {
                        HomeworkPlatform.GRADER -> showGraderConnect = true
                        HomeworkPlatform.GENIUSTA -> showGeniusTaConnect = true
                    }
                },
                onDismiss = {
                    if (uiState.submittingAssignmentKey == null) {
                        submitTarget = null
                        controller.clearSubmitFeedback()
                    }
                },
            )
        }
    }
}

@Composable
private fun KpiRowContent(
    modifierForTile: () -> Modifier,
    pendingCount: Int,
    urgentSoonCount: Int,
    overdueUnsubmittedCount: Int,
    lateSubmittedCount: Int,
    onTimeSubmittedCount: Int,
    statusFilter: StatusFilter,
    onSelectStatus: (StatusFilter) -> Unit,
) {
    val t = pluginUiTokens()
    PluginKpiTile(
        title = "待提交",
        count = pendingCount,
        hint = if (urgentSoonCount > 0) "$urgentSoonCount 项 24h 内截止" else "尚未过期",
        accentBar = t.primary,
        accentInk = t.primary,
        selected = statusFilter == StatusFilter.PENDING,
        onClick = { onSelectStatus(StatusFilter.PENDING) },
        modifier = modifierForTile(),
    )
    PluginKpiTile(
        title = "逾期未提交",
        count = overdueUnsubmittedCount,
        hint = if (overdueUnsubmittedCount > 0) "已超截止时间且未交" else "无逾期未交",
        accentBar = t.dangerDot,
        accentInk = t.dangerText,
        selected = statusFilter == StatusFilter.OVERDUE_UNSUBMITTED,
        onClick = { onSelectStatus(StatusFilter.OVERDUE_UNSUBMITTED) },
        modifier = modifierForTile(),
    )
    PluginKpiTile(
        title = "逾期已提交",
        count = lateSubmittedCount,
        hint = "超截止时间后补交",
        accentBar = t.warningDot,
        accentInk = t.warningText,
        selected = statusFilter == StatusFilter.LATE_SUBMITTED,
        onClick = { onSelectStatus(StatusFilter.LATE_SUBMITTED) },
        modifier = modifierForTile(),
    )
    PluginKpiTile(
        title = "按时已提交",
        count = onTimeSubmittedCount,
        hint = "截止前已完成提交",
        accentBar = t.successDot,
        accentInk = t.successText,
        selected = statusFilter == StatusFilter.ON_TIME_SUBMITTED,
        onClick = { onSelectStatus(StatusFilter.ON_TIME_SUBMITTED) },
        modifier = modifierForTile(),
    )
}

@Composable
private fun WorkspaceTopBar(
    uiState: HomeworkUiState,
    workspaceTab: WorkspaceTab,
    onSelectTab: (WorkspaceTab) -> Unit,
    pendingCount: Int,
    overdueUnsubmittedCount: Int,
    lateSubmittedCount: Int,
    showAccountPanel: Boolean,
    compact: Boolean,
    onToggleAccounts: () -> Unit,
    onClickGraderPill: () -> Unit,
    onClickGeniusTaPill: () -> Unit,
    onRefreshAll: () -> Unit,
) {
    val t = pluginUiTokens()
    val docsLabel = if (uiState.geniusTaCourses.isNotEmpty()) {
        "课程资料 (${uiState.geniusTaCourses.size})"
    } else {
        "课程资料"
    }
    val tabItems = remember(docsLabel) {
        listOf(
            SegmentedTabItem(WorkspaceTab.HOMEWORK, "作业与实验"),
            SegmentedTabItem(WorkspaceTab.COURSE_DOCS, docsLabel),
        )
    }
    val isSyncing = uiState.graderSyncing || uiState.geniusTaSyncing
    val statsSummary = if (workspaceTab == WorkspaceTab.COURSE_DOCS) {
        "已加入 ${uiState.geniusTaCourses.size} 门课程"
    } else {
        "待交 $pendingCount · 逾期 $overdueUnsubmittedCount · 补交 $lateSubmittedCount · 日程 ${uiState.agendaCandidateCount()}"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (!compact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PluginSegmentedTabs(
                    items = tabItems,
                    selected = workspaceTab,
                    onSelect = onSelectTab,
                )
                Text(
                    text = statsSummary,
                    style = tnumTextStyle(
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = t.textSecondary,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                AccountStatusPill(
                    platform = "Grader",
                    connected = uiState.graderConnected,
                    accountName = uiState.graderAccountName,
                    syncing = uiState.graderSyncing,
                    hasError = !uiState.graderError.isNullOrBlank(),
                    onClick = onClickGraderPill,
                )
                AccountStatusPill(
                    platform = "GeniusTA",
                    connected = uiState.geniusTaConnected,
                    accountName = uiState.geniusTaAccountName,
                    syncing = uiState.geniusTaSyncing,
                    hasError = !uiState.geniusTaError.isNullOrBlank(),
                    onClick = onClickGeniusTaPill,
                )
                PluginButton(
                    text = if (showAccountPanel) "收起账号" else "账号管理",
                    onClick = onToggleAccounts,
                    variant = PluginButtonVariant.OUTLINE,
                    height = 32.dp,
                )
                PluginButton(
                    text = if (isSyncing) "同步中…" else "刷新全部",
                    onClick = onRefreshAll,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = (uiState.graderConnected || uiState.geniusTaConnected) && !isSyncing,
                    height = 32.dp,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    PluginSegmentedTabs(
                        items = tabItems,
                        selected = workspaceTab,
                        onSelect = onSelectTab,
                    )
                    PluginButton(
                        text = if (isSyncing) "同步中…" else "刷新全部",
                        onClick = onRefreshAll,
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = (uiState.graderConnected || uiState.geniusTaConnected) && !isSyncing,
                        height = 32.dp,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AccountStatusPill(
                        platform = "Grader",
                        connected = uiState.graderConnected,
                        accountName = uiState.graderAccountName,
                        syncing = uiState.graderSyncing,
                        hasError = !uiState.graderError.isNullOrBlank(),
                        onClick = onClickGraderPill,
                    )
                    AccountStatusPill(
                        platform = "GeniusTA",
                        connected = uiState.geniusTaConnected,
                        accountName = uiState.geniusTaAccountName,
                        syncing = uiState.geniusTaSyncing,
                        hasError = !uiState.geniusTaError.isNullOrBlank(),
                        onClick = onClickGeniusTaPill,
                    )
                    PluginButton(
                        text = if (showAccountPanel) "收起账号" else "账号管理",
                        onClick = onToggleAccounts,
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        PluginAsyncProgressLine(busy = isSyncing)
        Divider(color = t.border)
    }
}

@Composable
private fun AccountStatusPill(
    platform: String,
    connected: Boolean,
    accountName: String?,
    syncing: Boolean,
    hasError: Boolean,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val (bg, fg, dot) = when {
        hasError -> Triple(t.dangerBg, t.dangerText, t.dangerDot)
        syncing -> Triple(t.infoBg, t.infoText, t.infoDot)
        connected -> Triple(t.successBg, t.successText, t.successDot)
        else -> Triple(t.subtleSurface, t.textSecondary, t.textMuted.copy(alpha = 0.65f))
    }
    val text = when {
        syncing -> "$platform 同步中"
        connected && !accountName.isNullOrBlank() -> "$platform · $accountName"
        connected -> "$platform · 已连接"
        else -> "$platform · 未连接"
    }
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (hovered) t.hoverSurface else bg, RoundedCornerShape(999.dp))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.size(6.dp).background(dot, CircleShape))
        Text(
            text = text,
            style = tnumTextStyle(
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                color = fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AccountsAndLoginDrawer(
    controller: HomeworkController,
    uiState: HomeworkUiState,
    showGraderConnect: Boolean,
    onToggleGraderConnect: () -> Unit,
    showGeniusTaConnect: Boolean,
    onToggleGeniusTaConnect: () -> Unit,
    graderAuthMode: GraderAuthMode,
    onGraderAuthModeChange: (GraderAuthMode) -> Unit,
    graderUsername: String,
    onGraderUsernameChange: (String) -> Unit,
    graderPassword: String,
    onGraderPasswordChange: (String) -> Unit,
    graderCookieInput: String,
    onGraderCookieInputChange: (String) -> Unit,
    geniusTaAuthMode: GeniusTaAuthMode,
    onGeniusTaAuthModeChange: (GeniusTaAuthMode) -> Unit,
    geniusTaUsername: String,
    onGeniusTaUsernameChange: (String) -> Unit,
    geniusTaPassword: String,
    onGeniusTaPasswordChange: (String) -> Unit,
    geniusTaCookieInput: String,
    onGeniusTaCookieInputChange: (String) -> Unit,
    onBrowserHint: (String) -> Unit,
    onCloseDrawer: () -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.card, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "平台账号与连接",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
                modifier = Modifier.weight(1f),
            )
            if (uiState.graderConnected || uiState.geniusTaConnected) {
                PluginButton(
                    text = "收起账号栏",
                    onClick = onCloseDrawer,
                    variant = PluginButtonVariant.GHOST,
                    height = 28.dp,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlatformConnectionCard(
                modifier = Modifier.weight(1f),
                title = "Grader",
                subtitle = "grader.hitsz.edu.cn · 统一身份认证 / Cookie",
                connected = uiState.graderConnected,
                accountName = uiState.graderAccountName,
                syncing = uiState.graderSyncing,
                lastSyncMillis = uiState.graderLastSyncMillis,
                error = uiState.graderError,
                onConnectClick = onToggleGraderConnect,
                onRefreshClick = { controller.refreshGraderAsync() },
                onDisconnectClick = {
                    onGraderPasswordChange("")
                    onGraderCookieInputChange("")
                    controller.disconnectGrader()
                },
                connectLabel = if (showGraderConnect) "收起登录框" else "连接 / 登录",
                extraActionLabel = if (controller.webLoginAvailable) "一键弹窗登录" else "打开网页",
                onExtraAction = {
                    if (controller.webLoginAvailable) {
                        controller.openGraderAutoLoginAsync { res ->
                            if (res.isSuccess) {
                                onGraderPasswordChange("")
                                onGraderCookieInputChange("")
                            }
                        }
                    } else {
                        onBrowserHint(openExternalBrowser(GraderSessionPolicy.DEFAULT_ORIGIN))
                    }
                },
            )
            PlatformConnectionCard(
                modifier = Modifier.weight(1f),
                title = "GeniusTA",
                subtitle = "geniusta.hitsz.edu.cn:10086 · 账号 / Cookie",
                connected = uiState.geniusTaConnected,
                accountName = uiState.geniusTaAccountName,
                syncing = uiState.geniusTaSyncing,
                lastSyncMillis = uiState.geniusTaLastSyncMillis,
                error = uiState.geniusTaError,
                onConnectClick = onToggleGeniusTaConnect,
                onRefreshClick = { controller.refreshGeniusTaAsync() },
                onDisconnectClick = {
                    onGeniusTaPasswordChange("")
                    onGeniusTaCookieInputChange("")
                    controller.disconnectGeniusTa()
                },
                connectLabel = if (showGeniusTaConnect) "收起登录框" else "连接 / 登录",
            )
        }

        if (showGraderConnect) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "连接 Grader",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    GraderAuthMode.values().forEach { mode ->
                        PluginFilterChip(
                            label = mode.label,
                            selected = graderAuthMode == mode,
                            onClick = { onGraderAuthModeChange(mode) },
                        )
                    }
                }
                if (graderAuthMode == GraderAuthMode.SSO) {
                    Text(
                        text = "使用学校统一身份认证（ids.hit.edu.cn）学号与密码直连换取 Grader 会话，明文密码仅本次鉴权使用，绝不落盘。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = t.textSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PluginTextField(
                            value = graderUsername,
                            onValueChange = onGraderUsernameChange,
                            label = "学号 / 工号",
                            placeholder = "请输入学号或工号",
                            height = 36.dp,
                            modifier = Modifier.weight(1f),
                        )
                        PluginTextField(
                            value = graderPassword,
                            onValueChange = onGraderPasswordChange,
                            label = "统一身份认证密码",
                            placeholder = "请输入统一身份认证密码",
                            height = 36.dp,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                            onSubmit = {
                                if (graderUsername.isNotBlank() && graderPassword.isNotEmpty() && !uiState.graderSyncing) {
                                    controller.loginGraderWithCasAsync(graderUsername.trim(), graderPassword) { res ->
                                        if (res.isSuccess) {
                                            onGraderPasswordChange("")
                                            onGraderCookieInputChange("")
                                            if (showGraderConnect) onToggleGraderConnect()
                                        }
                                    }
                                }
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PluginButton(
                            text = if (uiState.graderSyncing) "认证中…" else "统一身份认证登录并同步",
                            onClick = {
                                controller.loginGraderWithCasAsync(graderUsername.trim(), graderPassword) { res ->
                                    if (res.isSuccess) {
                                        onGraderPasswordChange("")
                                        onGraderCookieInputChange("")
                                        if (showGraderConnect) onToggleGraderConnect()
                                    }
                                }
                            },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = graderUsername.isNotBlank() &&
                                graderPassword.isNotEmpty() &&
                                !uiState.graderSyncing,
                            height = 32.dp,
                        )
                        if (controller.webLoginAvailable) {
                            PluginButton(
                                text = if (uiState.graderSyncing) "等待登录中…" else "一键弹窗登录",
                                onClick = {
                                    controller.openGraderAutoLoginAsync { res ->
                                        if (res.isSuccess) {
                                            onGraderPasswordChange("")
                                            onGraderCookieInputChange("")
                                            if (showGraderConnect) onToggleGraderConnect()
                                        }
                                    }
                                },
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.graderSyncing,
                                height = 32.dp,
                            )
                        }
                        PluginButton(
                            text = "收起",
                            onClick = onToggleGraderConnect,
                            variant = PluginButtonVariant.GHOST,
                            height = 32.dp,
                        )
                    }
                } else {
                    Text(
                        text = "请先在浏览器登录 https://grader.hitsz.edu.cn，复制 sessionid 的值，或粘贴 sessionid=... 到下方。凭据仅保存在插件私有目录且限制权限。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = t.textSecondary,
                    )
                    PluginTextField(
                        value = graderCookieInput,
                        onValueChange = onGraderCookieInputChange,
                        label = "Grader sessionid 或 Cookie（sessionid=...）",
                        placeholder = "粘贴 sessionid 值或完整 Cookie",
                        height = 36.dp,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        onSubmit = {
                            if (graderCookieInput.isNotBlank() && !uiState.graderSyncing) {
                                controller.connectGraderAsync(graderCookieInput.trim()) { res ->
                                    if (res.isSuccess) {
                                        onGraderCookieInputChange("")
                                        if (showGraderConnect) onToggleGraderConnect()
                                    }
                                }
                            }
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PluginButton(
                            text = if (uiState.graderSyncing) "验证中…" else "验证并同步",
                            onClick = {
                                controller.connectGraderAsync(graderCookieInput.trim()) { res ->
                                    if (res.isSuccess) {
                                        onGraderCookieInputChange("")
                                        if (showGraderConnect) onToggleGraderConnect()
                                    }
                                }
                            },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = graderCookieInput.isNotBlank() && !uiState.graderSyncing,
                            height = 32.dp,
                        )
                        PluginButton(
                            text = "收起",
                            onClick = onToggleGraderConnect,
                            variant = PluginButtonVariant.GHOST,
                            height = 32.dp,
                        )
                    }
                }
            }
        }

        if (showGeniusTaConnect) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "连接 GeniusTA",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    GeniusTaAuthMode.values().forEach { mode ->
                        PluginFilterChip(
                            label = mode.label,
                            selected = geniusTaAuthMode == mode,
                            onClick = { onGeniusTaAuthModeChange(mode) },
                        )
                    }
                }
                if (geniusTaAuthMode == GeniusTaAuthMode.CREDENTIALS) {
                    Text(
                        text = "向 https://geniusta.hitsz.edu.cn:10086/api/v1/auth/login 发送认证换取独立会话，明文密码不会落盘保存。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = t.textSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PluginTextField(
                            value = geniusTaUsername,
                            onValueChange = onGeniusTaUsernameChange,
                            label = "学号 / 邮箱",
                            placeholder = "请输入学号或邮箱",
                            height = 36.dp,
                            modifier = Modifier.weight(1f),
                        )
                        PluginTextField(
                            value = geniusTaPassword,
                            onValueChange = onGeniusTaPasswordChange,
                            label = "密码",
                            placeholder = "请输入登录密码",
                            height = 36.dp,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                            onSubmit = {
                                if (geniusTaUsername.isNotBlank() && geniusTaPassword.isNotEmpty() && !uiState.geniusTaSyncing) {
                                    controller.loginGeniusTaAsync(geniusTaUsername.trim(), geniusTaPassword) { res ->
                                        if (res.isSuccess) {
                                            onGeniusTaPasswordChange("")
                                            if (showGeniusTaConnect) onToggleGeniusTaConnect()
                                        }
                                    }
                                }
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PluginButton(
                            text = if (uiState.geniusTaSyncing) "登录中…" else "登录并同步",
                            onClick = {
                                controller.loginGeniusTaAsync(geniusTaUsername.trim(), geniusTaPassword) { res ->
                                    if (res.isSuccess) {
                                        onGeniusTaPasswordChange("")
                                        if (showGeniusTaConnect) onToggleGeniusTaConnect()
                                    }
                                }
                            },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = geniusTaUsername.isNotBlank() &&
                                geniusTaPassword.isNotEmpty() &&
                                !uiState.geniusTaSyncing,
                            height = 32.dp,
                        )
                        PluginButton(
                            text = "收起",
                            onClick = onToggleGeniusTaConnect,
                            variant = PluginButtonVariant.GHOST,
                            height = 32.dp,
                        )
                    }
                } else {
                    Text(
                        text = "粘贴包含 gta_prod_session_<会话ID>=<值> 的浏览器 Cookie。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = t.textSecondary,
                    )
                    PluginTextField(
                        value = geniusTaCookieInput,
                        onValueChange = onGeniusTaCookieInputChange,
                        label = "GeniusTA Cookie（gta_prod_session_...）",
                        placeholder = "粘贴浏览器 Cookie",
                        height = 36.dp,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        onSubmit = {
                            if (geniusTaCookieInput.isNotBlank() && !uiState.geniusTaSyncing) {
                                controller.connectGeniusTaCookieAsync(geniusTaCookieInput.trim()) { res ->
                                    if (res.isSuccess) {
                                        onGeniusTaCookieInputChange("")
                                        if (showGeniusTaConnect) onToggleGeniusTaConnect()
                                    }
                                }
                            }
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PluginButton(
                            text = if (uiState.geniusTaSyncing) "验证中…" else "验证并同步",
                            onClick = {
                                controller.connectGeniusTaCookieAsync(geniusTaCookieInput.trim()) { res ->
                                    if (res.isSuccess) {
                                        onGeniusTaCookieInputChange("")
                                        if (showGeniusTaConnect) onToggleGeniusTaConnect()
                                    }
                                }
                            },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = geniusTaCookieInput.isNotBlank() && !uiState.geniusTaSyncing,
                            height = 32.dp,
                        )
                        PluginButton(
                            text = "收起",
                            onClick = onToggleGeniusTaConnect,
                            variant = PluginButtonVariant.GHOST,
                            height = 32.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformConnectionCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    connected: Boolean,
    accountName: String?,
    syncing: Boolean,
    lastSyncMillis: Long?,
    error: String?,
    onConnectClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    connectLabel: String? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
                modifier = Modifier.weight(1f),
            )
            PluginBadge(
                text = if (connected) "已连接" else "未连接",
                tone = if (connected) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                showDot = true,
            )
        }
        Text(
            text = if (connected && !accountName.isNullOrBlank()) {
                val syncText = lastSyncMillis?.let { " · 同步于 ${formatDateTime(it)}" } ?: ""
                "账号：$accountName$syncText"
            } else {
                subtitle
            },
            style = tnumTextStyle(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = t.textSecondary,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        PluginAsyncProgressLine(busy = syncing)
        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = t.dangerText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PluginButton(
                text = if (connected) "更新会话" else (connectLabel ?: "连接"),
                onClick = onConnectClick,
                variant = PluginButtonVariant.OUTLINE,
                enabled = !syncing,
                height = 30.dp,
            )
            if (connected) {
                PluginButton(
                    text = "刷新",
                    onClick = onRefreshClick,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !syncing,
                    height = 30.dp,
                )
                PluginButton(
                    text = "退出",
                    onClick = onDisconnectClick,
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !syncing,
                    height = 30.dp,
                )
            } else if (extraActionLabel != null && onExtraAction != null) {
                PluginButton(
                    text = extraActionLabel,
                    onClick = onExtraAction,
                    variant = PluginButtonVariant.GHOST,
                    enabled = !syncing,
                    height = 30.dp,
                )
            }
        }
    }
}

@Composable
private fun FilterAndSearchToolbar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    platformFilter: PlatformFilter,
    onPlatformFilterChange: (PlatformFilter) -> Unit,
    statusFilter: StatusFilter,
    onStatusFilterChange: (StatusFilter) -> Unit,
    selectedCourse: String?,
    onCourseSelect: (String?) -> Unit,
    courseCounts: List<Map.Entry<String, Int>>,
    totalInStatus: Int,
    compact: Boolean,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (!compact) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text("状态", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                    StatusFilter.values().forEach { sf ->
                        PluginFilterChip(
                            label = sf.label,
                            selected = statusFilter == sf,
                            onClick = { onStatusFilterChange(sf) },
                        )
                    }
                }
                Box(modifier = Modifier.height(16.dp).width(1.dp).background(t.border))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text("平台", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                    PlatformFilter.values().forEach { pf ->
                        PluginFilterChip(
                            label = pf.label,
                            selected = platformFilter == pf,
                            onClick = { onPlatformFilterChange(pf) },
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                PluginTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = "搜索标题、课程或说明…",
                    height = 32.dp,
                    allowClear = true,
                    modifier = Modifier.width(230.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PluginTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = "搜索标题、课程或说明…",
                    height = 32.dp,
                    allowClear = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    StatusFilter.values().forEach { sf ->
                        PluginFilterChip(
                            label = sf.label,
                            selected = statusFilter == sf,
                            onClick = { onStatusFilterChange(sf) },
                        )
                    }
                    Box(modifier = Modifier.height(16.dp).width(1.dp).background(t.border))
                    PlatformFilter.values().forEach { pf ->
                        PluginFilterChip(
                            label = pf.label,
                            selected = platformFilter == pf,
                            onClick = { onPlatformFilterChange(pf) },
                        )
                    }
                }
            }
        }

        if (courseCounts.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("课程", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                PluginFilterChip(
                    label = "全部课程 ($totalInStatus)",
                    selected = selectedCourse == null,
                    onClick = { onCourseSelect(null) },
                    tabular = true,
                )
                for ((course, count) in courseCounts) {
                    PluginFilterChip(
                        label = "$course ($count)",
                        selected = selectedCourse == course,
                        onClick = { onCourseSelect(if (selectedCourse == course) null else course) },
                        tabular = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactHomeworkRowCard(
    item: HomeworkItem,
    selected: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val accentBar = statusAccentBarFor(item, nowMillis, t)
    val tone = statusBadgeToneFor(item, nowMillis)
    val statusLabel = item.displayStatusLabel(nowMillis)
    val isUrgentSoon = item.isPendingUpcoming(nowMillis) &&
        item.dueAtMillis != null &&
        item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS

    val bg = when {
        selected -> t.selectedSurface
        hovered -> t.hoverSurface.copy(alpha = 0.65f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(40.dp)
                .background(
                    if (selected) accentBar else accentBar.copy(alpha = 0.68f),
                    RoundedCornerShape(999.dp),
                ),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.title,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isUrgentSoon) {
                    PluginBadge(text = "24h 内", tone = PluginBadgeTone.URGENT, tabular = true)
                }
                PluginBadge(text = statusLabel, tone = tone)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.courseTitle,
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = t.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.attachments.isNotEmpty()) {
                    Text(
                        text = "${item.attachments.size} 附件",
                        style = tnumTextStyle(
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = t.primary,
                        ),
                    )
                }
                Text(
                    text = item.platform.displayName,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = t.textMuted,
                )
            }
            val timelineColor = when {
                item.isOverdueUnsubmitted(nowMillis) -> t.dangerText
                isUrgentSoon -> t.urgentText
                else -> t.textMuted
            }
            Text(
                text = compactTimelineText(item, nowMillis),
                style = tnumTextStyle(
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = timelineColor,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HomeworkDetailPane(
    item: HomeworkItem,
    uiState: HomeworkUiState,
    nowMillis: Long,
    modifier: Modifier,
    onDownloadAttachment: (HomeworkAttachment) -> Unit,
    onOpenSubmit: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
) {
    val t = pluginUiTokens()
    val tone = statusBadgeToneFor(item, nowMillis)
    val statusLabel = item.displayStatusLabel(nowMillis)
    val statusDescription = detailedStatusSummary(item, nowMillis)
    val statusInk = when (tone) {
        PluginBadgeTone.SUCCESS -> t.successText
        PluginBadgeTone.WARNING -> t.warningText
        PluginBadgeTone.URGENT -> t.urgentText
        PluginBadgeTone.DANGER -> t.dangerText
        PluginBadgeTone.INFO -> t.infoText
        PluginBadgeTone.NEUTRAL -> t.textSecondary
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 标题与平台/状态标签
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PluginBadge(text = item.platform.displayName, tone = PluginBadgeTone.INFO)
                PluginBadge(text = statusLabel, tone = tone, showDot = true)
                item.submissionId?.let { subId ->
                    PluginBadge(text = "提交 #$subId", tone = PluginBadgeTone.NEUTRAL, tabular = true)
                }
            }
            Text(
                text = item.title,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp,
                color = t.textPrimary,
            )
            Text(
                text = item.courseTitle,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = t.textSecondary,
            )
        }

        // 状态说明横幅（重点区分「逾期未提交」和「逾期已提交」）
        PluginCalloutBanner(
            text = statusDescription,
            tone = tone,
        )

        // 2x2 无框 subtleSurface 结构化元信息卡
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "截止时间",
                    value = item.dueAtMillis?.let(::formatDateTime) ?: "未设置截止时间",
                )
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "当前状态",
                    value = statusLabel,
                    valueColor = statusInk,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "提交时间",
                    value = item.submittedAtMillis?.let(::formatDateTime)
                        ?: if (item.submitted) "服务端未返回提交时间" else "尚未提交",
                )
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "所属平台与编号",
                    value = "${item.platform.displayName} · 作业 #${item.id}",
                )
            }
        }

        // 作业要求说明
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "作业与实验说明",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textSecondary,
            )
            Text(
                text = item.description?.takeIf { it.isNotBlank() } ?: "平台未填写文字说明。",
                fontSize = 14.sp,
                lineHeight = 23.sp,
                color = if (item.description.isNullOrBlank()) t.textMuted else t.textPrimary,
            )
        }

        // 附件列表
        if (item.attachments.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "附件与实验资料（${item.attachments.size}）",
                    style = tnumTextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textSecondary,
                    ),
                )
                for (att in item.attachments) {
                    val dlKey = HomeworkController.downloadKey(item, att)
                    val dlState = uiState.downloadStates[dlKey]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val sizeLabel = att.sizeBytes?.let { " (${SafeFileSupport.formatByteSize(it)})" } ?: ""
                            Text(
                                text = "${att.name}$sizeLabel",
                                style = tnumTextStyle(
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = t.textPrimary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            when (dlState) {
                                is AttachmentDownloadState.Downloading -> {
                                    val progressText = if (dlState.totalBytes != null && dlState.totalBytes > 0L) {
                                        val pct = (dlState.downloadedBytes * 100 / dlState.totalBytes).coerceIn(0, 100)
                                        "下载中 $pct%（${SafeFileSupport.formatByteSize(dlState.downloadedBytes)}）"
                                    } else {
                                        "下载中 ${SafeFileSupport.formatByteSize(dlState.downloadedBytes)}"
                                    }
                                    Text(
                                        text = progressText,
                                        style = tnumTextStyle(fontSize = 11.sp, color = t.primary),
                                    )
                                }
                                is AttachmentDownloadState.Saved -> {
                                    Text(
                                        text = "已保存：${dlState.savedPath}",
                                        fontSize = 11.sp,
                                        color = t.successText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                is AttachmentDownloadState.Failed -> {
                                    Text(
                                        text = dlState.message,
                                        fontSize = 11.sp,
                                        color = t.dangerText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                null -> Unit
                            }
                        }
                        PluginButton(
                            text = if (dlState is AttachmentDownloadState.Failed) "重试下载" else "下载附件",
                            onClick = { onDownloadAttachment(att) },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = dlState !is AttachmentDownloadState.Downloading,
                            height = 30.dp,
                        )
                    }
                }
            }
        }

        // 操作区
        Divider(color = t.border)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (item.canSubmit) {
                PluginButton(
                    text = if (item.submitted) "重新提交实验报告" else "提交实验报告",
                    onClick = onOpenSubmit,
                    variant = PluginButtonVariant.PRIMARY,
                    height = 32.dp,
                )
            } else {
                Text(
                    text = "该作业当前已关闭提交通道",
                    fontSize = 12.sp,
                    color = t.textMuted,
                )
            }
            Spacer(Modifier.weight(1f))
            item.webUrl?.let { url ->
                PluginButton(
                    text = "在浏览器打开",
                    onClick = { onOpenInBrowser(url) },
                    variant = PluginButtonVariant.OUTLINE,
                    height = 32.dp,
                )
            }
        }
    }
}

@Composable
private fun MetadataTile(
    modifier: Modifier,
    label: String,
    value: String,
    valueColor: Color = pluginUiTokens().textPrimary,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = t.textMuted,
        )
        Text(
            text = value,
            style = tnumTextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SubmitReportOverlay(
    item: HomeworkItem,
    selectedFile: File?,
    validationError: String?,
    note: String,
    submitting: Boolean,
    receipt: SubmissionReceipt?,
    submitError: SubmitErrorInfo?,
    onNoteChanged: (String) -> Unit,
    onPickFile: () -> Unit,
    onConfirmSubmit: () -> Unit,
    onReauthRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = pluginUiTokens()
    val now = System.currentTimeMillis()
    val deadlineWarning = item.dueAtMillis?.let { due ->
        when {
            due < now -> "注意：该作业已超过截止时间（${formatDateTime(due)}），提交后将记为「逾期已提交」或可能被服务端拒绝。"
            due - now <= TWENTY_FOUR_HOURS_MILLIS -> "提醒：距截止时间不足 24 小时（${formatDateTime(due)}），请核对文件后尽快提交。"
            else -> null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(enabled = !submitting, onClick = onDismiss)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .background(t.elevated, RoundedCornerShape(12.dp))
                .border(1.dp, t.border, RoundedCornerShape(12.dp))
                .clickable(enabled = false, onClick = {})
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "提交实验报告确认",
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("目标平台：${item.platform.displayName}", fontSize = 13.sp, color = t.textPrimary)
                Text("所属课程：${item.courseTitle}", fontSize = 13.sp, color = t.textPrimary)
                Text(
                    "目标作业：${item.title}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.textPrimary,
                )
                Text(
                    text = "截止时间：${item.dueAtMillis?.let(::formatDateTime) ?: "未设置"}",
                    style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                )
            }

            if (deadlineWarning != null) {
                PluginCalloutBanner(
                    text = deadlineWarning,
                    tone = if (item.dueAtMillis != null && item.dueAtMillis < now) {
                        PluginBadgeTone.DANGER
                    } else {
                        PluginBadgeTone.URGENT
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PluginButton(
                    text = if (selectedFile == null) "选择本地文件" else "重新选择文件",
                    onClick = onPickFile,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !submitting,
                    height = 32.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (selectedFile != null) {
                        Text(
                            text = "${selectedFile.name}（${SafeFileSupport.formatByteSize(selectedFile.length())}）",
                            style = tnumTextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = t.textPrimary,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = selectedFile.absolutePath,
                            fontSize = 11.sp,
                            color = t.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = "支持 PDF、Markdown、ZIP / TAR.GZ 等实验报告与归档文件（单文件上限 50 MB）",
                            style = tnumTextStyle(fontSize = 12.sp, color = t.textMuted),
                        )
                    }
                }
            }

            if (!validationError.isNullOrBlank()) {
                Text(validationError, fontSize = 12.sp, color = t.dangerText)
            }

            PluginTextField(
                value = note,
                onValueChange = onNoteChanged,
                label = "提交备注（可选）",
                placeholder = "可填写本次实验报告补充说明",
                enabled = !submitting,
                height = 36.dp,
                visualTransformation = VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(),
            )

            PluginAsyncProgressLine(busy = submitting)
            if (submitting) {
                Text("正在上传提交实验报告，请稍候…", fontSize = 12.sp, color = t.textSecondary)
            }

            if (receipt != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.successBg, RoundedCornerShape(8.dp))
                        .border(1.dp, t.successText.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "提交成功回执",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.successText,
                    )
                    Text(
                        text = "提交编号：#${receipt.submissionId}",
                        style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary),
                    )
                    Text(
                        text = "服务端时间：${formatDateTime(receipt.submittedAtMillis)}",
                        style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary),
                    )
                    Text("提交状态：${receipt.status}", fontSize = 12.sp, color = t.textPrimary)
                    Text(
                        text = "文件：${receipt.fileName}（${SafeFileSupport.formatByteSize(receipt.fileSizeBytes)}）",
                        style = tnumTextStyle(fontSize = 11.sp, color = t.textSecondary),
                    )
                    receipt.message?.let {
                        Text("说明：$it", fontSize = 11.sp, color = t.textSecondary)
                    }
                }
            }

            if (submitError != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.dangerBg, RoundedCornerShape(8.dp))
                        .border(1.dp, t.dangerText.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "提交失败：${submitError.message}",
                        fontSize = 12.sp,
                        color = t.dangerText,
                    )
                    if (submitError.requiresReauth) {
                        PluginButton(
                            text = "前往重新连接 ${item.platform.displayName}",
                            onClick = onReauthRequested,
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            height = 30.dp,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginButton(
                    text = if (receipt != null) "完成" else "取消",
                    onClick = onDismiss,
                    variant = PluginButtonVariant.GHOST,
                    enabled = !submitting,
                    height = 32.dp,
                )
                Spacer(Modifier.width(8.dp))
                PluginButton(
                    text = if (submitError != null) "重试提交" else "确认提交实验报告",
                    onClick = onConfirmSubmit,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !submitting && selectedFile != null && validationError == null,
                    height = 32.dp,
                )
            }
        }
    }
}

private fun statusBadgeToneFor(item: HomeworkItem, nowMillis: Long): PluginBadgeTone = when {
    item.isLateSubmitted() -> PluginBadgeTone.WARNING
    item.submitted -> PluginBadgeTone.SUCCESS
    item.isOverdueUnsubmitted(nowMillis) -> PluginBadgeTone.DANGER
    item.dueAtMillis != null && item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS -> PluginBadgeTone.URGENT
    else -> PluginBadgeTone.INFO
}

private fun statusAccentBarFor(
    item: HomeworkItem,
    nowMillis: Long,
    t: PluginUiTokens,
): Color = when {
    item.isLateSubmitted() -> t.warningDot
    item.submitted -> t.successDot
    item.isOverdueUnsubmitted(nowMillis) -> t.dangerDot
    item.dueAtMillis != null && item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS -> t.urgentDot
    else -> t.primary
}

private fun sortItemsForFilter(
    items: List<HomeworkItem>,
    filter: StatusFilter,
    nowMillis: Long,
): List<HomeworkItem> = when (filter) {
    StatusFilter.PENDING -> items.sortedWith(
        compareBy<HomeworkItem> { it.dueAtMillis ?: Long.MAX_VALUE }
            .thenBy { it.courseTitle }
            .thenBy { it.title },
    )
    StatusFilter.OVERDUE_UNSUBMITTED -> items.sortedWith(
        compareByDescending<HomeworkItem> { it.dueAtMillis ?: Long.MIN_VALUE }
            .thenBy { it.courseTitle }
            .thenBy { it.title },
    )
    StatusFilter.LATE_SUBMITTED, StatusFilter.ON_TIME_SUBMITTED -> items.sortedWith(
        compareByDescending<HomeworkItem> { it.submittedAtMillis ?: it.dueAtMillis ?: Long.MIN_VALUE }
            .thenBy { it.courseTitle }
            .thenBy { it.title },
    )
    StatusFilter.ALL -> items.sortedWith(
        compareBy<HomeworkItem> { item ->
            when {
                item.isPendingUpcoming(nowMillis) -> 0
                item.isOverdueUnsubmitted(nowMillis) -> 1
                item.isLateSubmitted() -> 2
                else -> 3
            }
        }.thenComparator { a, b ->
            when {
                a.isPendingUpcoming(nowMillis) ->
                    (a.dueAtMillis ?: Long.MAX_VALUE).compareTo(b.dueAtMillis ?: Long.MAX_VALUE)
                a.isOverdueUnsubmitted(nowMillis) ->
                    (b.dueAtMillis ?: Long.MIN_VALUE).compareTo(a.dueAtMillis ?: Long.MIN_VALUE)
                else ->
                    (b.submittedAtMillis ?: b.dueAtMillis ?: Long.MIN_VALUE)
                        .compareTo(a.submittedAtMillis ?: a.dueAtMillis ?: Long.MIN_VALUE)
            }
        }.thenBy { it.courseTitle }
            .thenBy { it.title },
    )
}

private fun compactTimelineText(item: HomeworkItem, nowMillis: Long): String {
    val due = item.dueAtMillis
    val submittedAt = item.submittedAtMillis
    return when {
        item.isLateSubmitted() -> {
            val lateDelta = if (due != null && submittedAt != null && submittedAt > due) {
                " · 超期 ${formatDurationHuman(submittedAt - due)} 后提交"
            } else {
                " · 超越截止时间后提交"
            }
            val subPart = submittedAt?.let { "提交于 ${formatShortDate(it)}" } ?: "逾期已提交"
            "$subPart$lateDelta"
        }
        item.submitted -> {
            val duePart = due?.let { " · 截止 ${formatShortDate(it)}" }.orEmpty()
            val subPart = submittedAt?.let { "按时提交于 ${formatShortDate(it)}" } ?: "按时已完成提交"
            "$subPart$duePart"
        }
        item.isOverdueUnsubmitted(nowMillis) -> {
            if (due != null && due < nowMillis) {
                "截止 ${formatShortDate(due)} · 已逾期 ${formatDurationHuman(nowMillis - due)} 未提交"
            } else {
                item.displayStatusLabel(nowMillis)
            }
        }
        else -> {
            if (due != null) {
                "截止 ${formatShortDate(due)} · 剩余 ${formatDurationHuman(due - nowMillis)}"
            } else {
                "未设置截止时间"
            }
        }
    }
}

private fun detailedStatusSummary(item: HomeworkItem, nowMillis: Long): String {
    val due = item.dueAtMillis
    val submittedAt = item.submittedAtMillis
    return when {
        item.isLateSubmitted() -> {
            if (due != null && submittedAt != null && submittedAt > due) {
                "逾期已提交：已于 ${formatDateTime(submittedAt)} 提交，晚于截止时间 ${formatDurationHuman(submittedAt - due)}。"
            } else {
                "逾期已提交：该作业已有提交记录，但属于超截止时间后提交（迟交/补交）。"
            }
        }
        item.submitted -> {
            if (submittedAt != null) {
                "按时已提交：已于 ${formatDateTime(submittedAt)} 完成提交，无需补交。"
            } else {
                "按时已提交：系统已记录你的提交成果。"
            }
        }
        item.submissionStatus == HomeworkSubmissionStatus.CLOSED_UNSUBMITTED -> {
            "已关闭未提交：该作业未检测到提交记录，且当前通道已关闭。"
        }
        item.isOverdueUnsubmitted(nowMillis) -> {
            if (due != null && due < nowMillis) {
                "逾期未提交：截止时间（${formatDateTime(due)}）已过去 ${formatDurationHuman(nowMillis - due)}，且暂未检测到提交记录。"
            } else {
                "逾期未提交：平台标记为 ${item.displayStatusLabel(nowMillis)}，请注意是否仍支持补交。"
            }
        }
        else -> {
            if (due != null) {
                "待提交：距离截止时间（${formatDateTime(due)}）还有 ${formatDurationHuman(due - nowMillis)}。"
            } else {
                "待提交：暂未设置截止时间。"
            }
        }
    }
}

private fun formatDurationHuman(millis: Long): String {
    val safeMillis = millis.coerceAtLeast(60_000L)
    val totalMinutes = safeMillis / 60_000L
    val hours = totalMinutes / 60L
    val days = hours / 24L
    return when {
        days >= 1L -> "$days 天"
        hours >= 1L -> "$hours 小时"
        else -> "$totalMinutes 分钟"
    }
}

private fun formatDateTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DATE_TIME_FMT)

private fun formatShortDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(SHORT_DATE_FMT)

private fun chooseUploadFile(title: String): File? = runCatching {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isVisible = true
    val dir = dialog.directory ?: return@runCatching null
    val name = dialog.file ?: return@runCatching null
    File(dir, name)
}.getOrNull()

internal fun chooseSaveDirectory(title: String): File? = runCatching {
    val chooser = JFileChooser().apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile
    } else {
        null
    }
}.getOrNull()

internal fun openExternalBrowser(url: String): String = runCatching {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI(url))
        "已在系统浏览器打开 $url"
    } else {
        "当前桌面环境不支持自动打开浏览器，请手动访问：$url"
    }
}.getOrElse {
    "无法自动拉起浏览器，请手动访问：$url"
}
