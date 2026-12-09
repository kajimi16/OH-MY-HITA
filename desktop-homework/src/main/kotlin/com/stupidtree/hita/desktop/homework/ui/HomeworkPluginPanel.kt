package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginCalloutBanner
import com.stupidtree.hita.desktop.uikit.PluginEmptyState
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import java.io.File
import javax.swing.SwingUtilities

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
        statusScopedBase.groupingBy { it.courseTitle }.eachCount().entries.sortedBy { it.key }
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

    val openSubmitModal: (HomeworkItem) -> Unit = { item ->
        controller.clearSubmitFeedback()
        submitTarget = item
        selectedUploadFile = null
        uploadValidationError = null
        submitNote = ""
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val splitWorkspace = maxWidth >= 820.dp && maxHeight >= 460.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .let { mod -> if (splitWorkspace) mod else mod.verticalScroll(rememberScrollState()) },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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

            val activeBanner = browserHint ?: uiState.bannerMessage
            if (!activeBanner.isNullOrBlank()) {
                PluginCalloutBanner(
                    text = activeBanner,
                    tone = PluginBadgeTone.INFO,
                    actionLabel = if (browserHint != null) "关闭" else null,
                    onAction = if (browserHint != null) ({ browserHint = null }) else null,
                )
            }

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
                HomeworkKpiStrip(
                    splitWorkspace = splitWorkspace,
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
                        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(t.border))
                        Box(modifier = Modifier.weight(0.60f).fillMaxHeight()) {
                            selectedItem?.let { active ->
                                HomeworkDetailPane(
                                    item = active,
                                    uiState = uiState,
                                    nowMillis = now,
                                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                                    onDownloadAttachment = { att ->
                                        chooseSaveDirectory("选择附件保存目录")?.let { dir ->
                                            controller.downloadAttachmentAsync(active, att, dir)
                                        }
                                    },
                                    onOpenSubmit = { openSubmitModal(active) },
                                    onOpenInBrowser = { url -> browserHint = openExternalBrowser(url) },
                                )
                            }
                        }
                    }
                } else {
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
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    onDownloadAttachment = { att ->
                                        chooseSaveDirectory("选择附件保存目录")?.let { dir ->
                                            controller.downloadAttachmentAsync(item, att, dir)
                                        }
                                    },
                                    onOpenSubmit = { openSubmitModal(item) },
                                    onOpenInBrowser = { url -> browserHint = openExternalBrowser(url) },
                                )
                            }
                        }
                    }
                }
            }
        }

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
                    selectedUploadFile?.let { file -> controller.submitReportAsync(target, file, submitNote) }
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
