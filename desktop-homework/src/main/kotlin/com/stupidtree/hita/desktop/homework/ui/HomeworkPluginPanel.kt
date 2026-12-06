package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextButton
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

internal data class HomeworkVisualTokens(
    val border: Color,
    val muted: Color,
    val primary: Color,
    val error: Color,
    val warning: Color,
    val urgent: Color,
    val success: Color,
    val subtleSurface: Color,
)

@Composable
private fun rememberHomeworkVisualTokens(): HomeworkVisualTokens {
    val isLight = MaterialTheme.colors.isLight
    val onSurface = MaterialTheme.colors.onSurface
    return HomeworkVisualTokens(
        border = onSurface.copy(alpha = 0.14f),
        muted = onSurface.copy(alpha = 0.64f),
        primary = MaterialTheme.colors.primary,
        error = MaterialTheme.colors.error,
        warning = if (isLight) Color(0xFFB45309) else Color(0xFFFBBF24),
        urgent = if (isLight) Color(0xFFEA580C) else Color(0xFFFB923C),
        success = if (isLight) Color(0xFF15803D) else Color(0xFF4ADE80),
        subtleSurface = onSurface.copy(alpha = 0.035f),
    )
}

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

    val tokens = rememberHomeworkVisualTokens()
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
                .let { mod -> if (splitWorkspace) mod else mod.verticalScroll(rememberScrollState()) }
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. 顶部工具栏：标题 + 双视图切换 + 双平台会话状态胶囊 + 刷新
            WorkspaceHeaderBar(
                uiState = uiState,
                workspaceTab = workspaceTab,
                onSelectTab = { workspaceTab = it },
                pendingCount = pendingCount,
                overdueUnsubmittedCount = overdueUnsubmittedCount,
                lateSubmittedCount = lateSubmittedCount,
                showAccountPanel = showAccountPanel,
                tokens = tokens,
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.primary.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.primary.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        activeBanner,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.body2,
                        color = MaterialTheme.colors.onSurface,
                    )
                    if (browserHint != null) {
                        TextButton(onClick = { browserHint = null }) { Text("关闭") }
                    }
                }
            }

            // 2. 折叠式账号与登录面板（未连接任意平台或点击「账号管理」时展开）
            if (showAccountPanel) {
                AccountsAndLoginDrawer(
                    controller = controller,
                    uiState = uiState,
                    tokens = tokens,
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
                    tokens = tokens,
                    modifier = if (splitWorkspace) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth(),
                    onOpenGeniusTaLogin = {
                        showAccountPanel = true
                        showGeniusTaConnect = true
                    },
                    onOpenInBrowser = { url -> browserHint = openExternalBrowser(url) },
                )
            } else {
            // 3. 四象限状态概览 KPI 卡片（点击直接切换对应状态视图，清晰区分「逾期未提交」vs「逾期已提交」）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SummaryKpiCard(
                    modifier = Modifier.weight(1f),
                    title = "待提交",
                    count = pendingCount,
                    hint = if (urgentSoonCount > 0) "$urgentSoonCount 项 24h 内截止" else "尚未过期",
                    accent = tokens.primary,
                    selected = statusFilter == StatusFilter.PENDING,
                    tokens = tokens,
                    onClick = {
                        userPickedStatusFilter = true
                        statusFilter = StatusFilter.PENDING
                    },
                )
                SummaryKpiCard(
                    modifier = Modifier.weight(1f),
                    title = "逾期未提交",
                    count = overdueUnsubmittedCount,
                    hint = if (overdueUnsubmittedCount > 0) "已超截止时间且未交" else "无逾期未交",
                    accent = tokens.error,
                    selected = statusFilter == StatusFilter.OVERDUE_UNSUBMITTED,
                    tokens = tokens,
                    onClick = {
                        userPickedStatusFilter = true
                        statusFilter = StatusFilter.OVERDUE_UNSUBMITTED
                    },
                )
                SummaryKpiCard(
                    modifier = Modifier.weight(1f),
                    title = "逾期已提交",
                    count = lateSubmittedCount,
                    hint = "超截止时间后补交",
                    accent = tokens.warning,
                    selected = statusFilter == StatusFilter.LATE_SUBMITTED,
                    tokens = tokens,
                    onClick = {
                        userPickedStatusFilter = true
                        statusFilter = StatusFilter.LATE_SUBMITTED
                    },
                )
                SummaryKpiCard(
                    modifier = Modifier.weight(1f),
                    title = "按时已提交",
                    count = onTimeSubmittedCount,
                    hint = "截止前已完成提交",
                    accent = tokens.success,
                    selected = statusFilter == StatusFilter.ON_TIME_SUBMITTED,
                    tokens = tokens,
                    onClick = {
                        userPickedStatusFilter = true
                        statusFilter = StatusFilter.ON_TIME_SUBMITTED
                    },
                )
            }

            // 4. 筛选与搜索栏（全量课程可横向滚动，避免只截前 6 门课）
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
                tokens = tokens,
            )

            // 5. 作业与实验主体内容区：宽屏左列表 + 右详情双栏，窄屏紧凑单栏
            if (!uiState.graderConnected && !uiState.geniusTaConnected && uiState.items.isEmpty()) {
                EmptyBox(
                    title = "尚未连接任何作业平台",
                    description = "在上方展开并登录 Grader 或 GeniusTA 后，可一站式管理待交作业、查看逾期区分、下载附件并直接提交实验报告。",
                    tokens = tokens,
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
                EmptyBox(
                    title = emptyTitle,
                    description = if (uiState.items.isNotEmpty()) {
                        "可以点击上方状态卡片切换查看其他分组，或清空搜索词与课程筛选。"
                    } else {
                        "已连接平台暂无已发布作业记录，可点击右上角「刷新全部」重试。"
                    },
                    tokens = tokens,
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
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 左栏：紧凑可扫视的作业卡片列表
                    Column(
                        modifier = Modifier
                            .weight(0.43f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (item in filteredItems) {
                            CompactHomeworkRowCard(
                                item = item,
                                selected = selectedItem?.uniqueKey == item.uniqueKey,
                                nowMillis = now,
                                tokens = tokens,
                                onClick = { selectedItemKey = item.uniqueKey },
                            )
                        }
                    }

                    // 右栏：当前选中作业的完整详情、附件与提交工作区
                    Box(
                        modifier = Modifier
                            .weight(0.57f)
                            .fillMaxHeight()
                            .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
                            .border(1.dp, tokens.border, RoundedCornerShape(10.dp)),
                    ) {
                        val active = selectedItem
                        if (active != null) {
                            HomeworkDetailPane(
                                item = active,
                                uiState = uiState,
                                nowMillis = now,
                                tokens = tokens,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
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
                                .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
                                .border(1.dp, tokens.border, RoundedCornerShape(10.dp)),
                        ) {
                            HomeworkDetailPane(
                                item = item,
                                uiState = uiState,
                                nowMillis = now,
                                tokens = tokens,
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
                tokens = tokens,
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
private fun WorkspaceHeaderBar(
    uiState: HomeworkUiState,
    workspaceTab: WorkspaceTab,
    onSelectTab: (WorkspaceTab) -> Unit,
    pendingCount: Int,
    overdueUnsubmittedCount: Int,
    lateSubmittedCount: Int,
    showAccountPanel: Boolean,
    tokens: HomeworkVisualTokens,
    onToggleAccounts: () -> Unit,
    onClickGraderPill: () -> Unit,
    onClickGeniusTaPill: () -> Unit,
    onRefreshAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "作业与实验工作台",
                    style = MaterialTheme.typography.h6,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier
                        .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                        .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WorkspaceTabChip(
                        label = "作业与实验",
                        selected = workspaceTab == WorkspaceTab.HOMEWORK,
                        tokens = tokens,
                        onClick = { onSelectTab(WorkspaceTab.HOMEWORK) },
                    )
                    WorkspaceTabChip(
                        label = if (uiState.geniusTaCourses.isNotEmpty()) {
                            "课程资料 (${uiState.geniusTaCourses.size})"
                        } else {
                            "课程资料"
                        },
                        selected = workspaceTab == WorkspaceTab.COURSE_DOCS,
                        tokens = tokens,
                        onClick = { onSelectTab(WorkspaceTab.COURSE_DOCS) },
                    )
                }
            }
            Text(
                if (workspaceTab == WorkspaceTab.COURSE_DOCS) {
                    "GeniusTA 课程文档与学习资料 · 共 ${uiState.geniusTaCourses.size} 门已加入课程"
                } else {
                    "共 ${uiState.items.size} 项 · 待提交 $pendingCount · 逾期未提交 $overdueUnsubmittedCount · 逾期已提交 $lateSubmittedCount · 日程 DDL ${uiState.agendaCandidateCount()} 条"
                },
                style = MaterialTheme.typography.caption,
                color = tokens.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        AccountStatusPill(
            platform = "Grader",
            connected = uiState.graderConnected,
            accountName = uiState.graderAccountName,
            syncing = uiState.graderSyncing,
            hasError = !uiState.graderError.isNullOrBlank(),
            tokens = tokens,
            onClick = onClickGraderPill,
        )
        AccountStatusPill(
            platform = "GeniusTA",
            connected = uiState.geniusTaConnected,
            accountName = uiState.geniusTaAccountName,
            syncing = uiState.geniusTaSyncing,
            hasError = !uiState.geniusTaError.isNullOrBlank(),
            tokens = tokens,
            onClick = onClickGeniusTaPill,
        )
        OutlinedButton(onClick = onToggleAccounts) {
            Text(if (showAccountPanel) "收起账号" else "账号管理")
        }
        Button(
            onClick = onRefreshAll,
            enabled = (uiState.graderConnected || uiState.geniusTaConnected) &&
                !uiState.graderSyncing && !uiState.geniusTaSyncing,
        ) {
            Text(if (uiState.graderSyncing || uiState.geniusTaSyncing) "同步中…" else "刷新全部")
        }
    }
}

@Composable
private fun AccountStatusPill(
    platform: String,
    connected: Boolean,
    accountName: String?,
    syncing: Boolean,
    hasError: Boolean,
    tokens: HomeworkVisualTokens,
    onClick: () -> Unit,
) {
    val dotColor = when {
        hasError -> tokens.error
        syncing -> tokens.primary
        connected -> tokens.success
        else -> tokens.muted.copy(alpha = 0.45f)
    }
    val text = when {
        syncing -> "$platform 同步中"
        connected && !accountName.isNullOrBlank() -> "$platform · $accountName"
        connected -> "$platform · 已连接"
        else -> "$platform · 未连接"
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(tokens.subtleSurface, RoundedCornerShape(99.dp))
            .border(1.dp, if (hasError) tokens.error.copy(alpha = 0.5f) else tokens.border, RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).background(dotColor, CircleShape))
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AccountsAndLoginDrawer(
    controller: HomeworkController,
    uiState: HomeworkUiState,
    tokens: HomeworkVisualTokens,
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "平台账号与连接",
                style = MaterialTheme.typography.subtitle2,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (uiState.graderConnected || uiState.geniusTaConnected) {
                TextButton(onClick = onCloseDrawer) { Text("收起账号栏") }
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
                tokens = tokens,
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
                tokens = tokens,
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
                    .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, tokens.primary.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "连接 Grader",
                        style = MaterialTheme.typography.subtitle2,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    GraderAuthMode.values().forEach { mode ->
                        FilterChipButton(
                            label = mode.label,
                            selected = graderAuthMode == mode,
                            tokens = tokens,
                            onClick = { onGraderAuthModeChange(mode) },
                        )
                    }
                }
                if (graderAuthMode == GraderAuthMode.SSO) {
                    Text(
                        "使用学校统一身份认证（ids.hit.edu.cn）学号与密码直连换取 Grader 会话，明文密码仅本次鉴权使用，绝不落盘。",
                        style = MaterialTheme.typography.caption,
                        color = tokens.muted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = graderUsername,
                            onValueChange = onGraderUsernameChange,
                            label = { Text("学号 / 工号") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = graderPassword,
                            onValueChange = onGraderPasswordChange,
                            label = { Text("统一身份认证密码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                controller.loginGraderWithCasAsync(graderUsername.trim(), graderPassword) { res ->
                                    if (res.isSuccess) {
                                        onGraderPasswordChange("")
                                        onGraderCookieInputChange("")
                                        if (showGraderConnect) onToggleGraderConnect()
                                    }
                                }
                            },
                            enabled = graderUsername.isNotBlank() &&
                                graderPassword.isNotEmpty() &&
                                !uiState.graderSyncing,
                        ) {
                            Text(if (uiState.graderSyncing) "认证中…" else "统一身份认证登录并同步")
                        }
                        if (controller.webLoginAvailable) {
                            OutlinedButton(
                                onClick = {
                                    controller.openGraderAutoLoginAsync { res ->
                                        if (res.isSuccess) {
                                            onGraderPasswordChange("")
                                            onGraderCookieInputChange("")
                                            if (showGraderConnect) onToggleGraderConnect()
                                        }
                                    }
                                },
                                enabled = !uiState.graderSyncing,
                            ) {
                                Text(if (uiState.graderSyncing) "等待登录中…" else "一键弹窗登录")
                            }
                        }
                        OutlinedButton(onClick = onToggleGraderConnect) { Text("收起") }
                    }
                } else {
                    Text(
                        "请先在浏览器登录 https://grader.hitsz.edu.cn，复制 sessionid 的值，或粘贴 sessionid=... / Cookie: sessionid=... 到下方。凭据仅保存在插件私有目录且限制权限。",
                        style = MaterialTheme.typography.caption,
                        color = tokens.muted,
                    )
                    OutlinedTextField(
                        value = graderCookieInput,
                        onValueChange = onGraderCookieInputChange,
                        label = { Text("Grader sessionid 或 Cookie（sessionid=...）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                controller.connectGraderAsync(graderCookieInput.trim()) { res ->
                                    if (res.isSuccess) {
                                        onGraderCookieInputChange("")
                                        if (showGraderConnect) onToggleGraderConnect()
                                    }
                                }
                            },
                            enabled = graderCookieInput.isNotBlank() && !uiState.graderSyncing,
                        ) {
                            Text(if (uiState.graderSyncing) "验证中…" else "验证并同步")
                        }
                        OutlinedButton(onClick = onToggleGraderConnect) { Text("收起") }
                    }
                }
            }
        }

        if (showGeniusTaConnect) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, tokens.primary.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "连接 GeniusTA",
                        style = MaterialTheme.typography.subtitle2,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    GeniusTaAuthMode.values().forEach { mode ->
                        FilterChipButton(
                            label = mode.label,
                            selected = geniusTaAuthMode == mode,
                            tokens = tokens,
                            onClick = { onGeniusTaAuthModeChange(mode) },
                        )
                    }
                }
                if (geniusTaAuthMode == GeniusTaAuthMode.CREDENTIALS) {
                    Text(
                        "仅向 https://geniusta.hitsz.edu.cn:10086/api/v1/auth/login 发送认证换取独立会话，明文密码不会落盘保存。",
                        style = MaterialTheme.typography.caption,
                        color = tokens.muted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = geniusTaUsername,
                            onValueChange = onGeniusTaUsernameChange,
                            label = { Text("学号 / 邮箱") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = geniusTaPassword,
                            onValueChange = onGeniusTaPasswordChange,
                            label = { Text("密码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                controller.loginGeniusTaAsync(geniusTaUsername.trim(), geniusTaPassword) { res ->
                                    if (res.isSuccess) {
                                        onGeniusTaPasswordChange("")
                                        if (showGeniusTaConnect) onToggleGeniusTaConnect()
                                    }
                                }
                            },
                            enabled = geniusTaUsername.isNotBlank() &&
                                geniusTaPassword.isNotEmpty() &&
                                !uiState.geniusTaSyncing,
                        ) {
                            Text(if (uiState.geniusTaSyncing) "登录中…" else "登录并同步")
                        }
                        OutlinedButton(onClick = onToggleGeniusTaConnect) { Text("收起") }
                    }
                } else {
                    Text(
                        "粘贴包含 gta_prod_session_<会话ID>=<值> 的浏览器 Cookie。",
                        style = MaterialTheme.typography.caption,
                        color = tokens.muted,
                    )
                    OutlinedTextField(
                        value = geniusTaCookieInput,
                        onValueChange = onGeniusTaCookieInputChange,
                        label = { Text("GeniusTA Cookie（gta_prod_session_...）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                controller.connectGeniusTaCookieAsync(geniusTaCookieInput.trim()) { res ->
                                    if (res.isSuccess) {
                                        onGeniusTaCookieInputChange("")
                                        if (showGeniusTaConnect) onToggleGeniusTaConnect()
                                    }
                                }
                            },
                            enabled = geniusTaCookieInput.isNotBlank() && !uiState.geniusTaSyncing,
                        ) {
                            Text(if (uiState.geniusTaSyncing) "验证中…" else "验证并同步")
                        }
                        OutlinedButton(onClick = onToggleGeniusTaConnect) { Text("收起") }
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
    tokens: HomeworkVisualTokens,
    onConnectClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    connectLabel: String? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
) {
    val badgeAccent = if (connected) tokens.success else tokens.muted
    Column(
        modifier = modifier
            .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.subtitle2,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            StatusBadge(text = if (connected) "已连接" else "未连接", accent = badgeAccent)
        }
        Text(
            if (connected && !accountName.isNullOrBlank()) {
                val syncText = lastSyncMillis?.let { " · 同步于 ${formatDateTime(it)}" } ?: ""
                "账号：$accountName$syncText"
            } else {
                subtitle
            },
            style = MaterialTheme.typography.caption,
            color = tokens.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (syncing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
        }
        if (!error.isNullOrBlank()) {
            Text(
                error,
                style = MaterialTheme.typography.caption,
                color = tokens.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onConnectClick, enabled = !syncing) {
                Text(if (connected) "更新会话" else (connectLabel ?: "连接"))
            }
            if (connected) {
                OutlinedButton(onClick = onRefreshClick, enabled = !syncing) { Text("刷新") }
                TextButton(onClick = onDisconnectClick, enabled = !syncing) {
                    Text("退出", color = tokens.error)
                }
            } else if (extraActionLabel != null && onExtraAction != null) {
                TextButton(onClick = onExtraAction, enabled = !syncing) { Text(extraActionLabel) }
            }
        }
    }
}

@Composable
private fun SummaryKpiCard(
    modifier: Modifier,
    title: String,
    count: Int,
    hint: String,
    accent: Color,
    selected: Boolean,
    tokens: HomeworkVisualTokens,
    onClick: () -> Unit,
) {
    val bg = if (selected) accent.copy(alpha = 0.11f) else MaterialTheme.colors.surface
    val borderColor = if (selected) accent else tokens.border
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg, RoundedCornerShape(10.dp))
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(34.dp)
                .background(accent, RoundedCornerShape(99.dp)),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.caption,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) accent else tokens.muted,
                    maxLines = 1,
                )
                Text(
                    count.toString(),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
            }
            Text(
                hint,
                style = MaterialTheme.typography.caption,
                color = tokens.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
    tokens: HomeworkVisualTokens,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("状态", style = MaterialTheme.typography.caption, color = tokens.muted)
                StatusFilter.values().forEach { sf ->
                    FilterChipButton(
                        label = sf.label,
                        selected = statusFilter == sf,
                        tokens = tokens,
                        onClick = { onStatusFilterChange(sf) },
                    )
                }
            }
            Divider(modifier = Modifier.height(18.dp).width(1.dp), color = tokens.border)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("平台", style = MaterialTheme.typography.caption, color = tokens.muted)
                PlatformFilter.values().forEach { pf ->
                    FilterChipButton(
                        label = pf.label,
                        selected = platformFilter == pf,
                        tokens = tokens,
                        onClick = { onPlatformFilterChange(pf) },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("搜索标题、课程或说明…", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.width(230.dp),
            )
            if (searchQuery.isNotEmpty()) {
                TextButton(onClick = { onSearchQueryChange("") }) { Text("清空") }
            }
        }

        if (courseCounts.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("课程", style = MaterialTheme.typography.caption, color = tokens.muted)
                FilterChipButton(
                    label = "全部课程 ($totalInStatus)",
                    selected = selectedCourse == null,
                    tokens = tokens,
                    onClick = { onCourseSelect(null) },
                )
                for ((course, count) in courseCounts) {
                    FilterChipButton(
                        label = "$course ($count)",
                        selected = selectedCourse == course,
                        tokens = tokens,
                        onClick = { onCourseSelect(if (selectedCourse == course) null else course) },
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
    tokens: HomeworkVisualTokens,
    onClick: () -> Unit,
) {
    val accent = statusAccentFor(item, nowMillis, tokens)
    val bg = if (selected) accent.copy(alpha = 0.08f) else MaterialTheme.colors.surface
    val border = if (selected) accent else tokens.border
    val statusLabel = item.displayStatusLabel(nowMillis)
    val isUrgentSoon = item.isPendingUpcoming(nowMillis) &&
        item.dueAtMillis != null &&
        item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp))
            .border(if (selected) 1.5.dp else 1.dp, border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(42.dp)
                .background(accent, RoundedCornerShape(99.dp)),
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
                    style = MaterialTheme.typography.body1,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isUrgentSoon) {
                    StatusBadge(text = "24h 内", accent = tokens.urgent)
                }
                StatusBadge(text = statusLabel, accent = accent)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.courseTitle,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.caption,
                    color = tokens.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.attachments.isNotEmpty()) {
                    Text(
                        text = "${item.attachments.size} 附件",
                        style = MaterialTheme.typography.caption,
                        color = tokens.primary,
                    )
                }
                Text(
                    text = item.platform.displayName,
                    style = MaterialTheme.typography.caption,
                    color = tokens.muted,
                )
            }
            Text(
                text = compactTimelineText(item, nowMillis),
                style = MaterialTheme.typography.caption,
                color = if (item.isOverdueUnsubmitted(nowMillis) || isUrgentSoon) accent else tokens.muted,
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
    tokens: HomeworkVisualTokens,
    modifier: Modifier,
    onDownloadAttachment: (HomeworkAttachment) -> Unit,
    onOpenSubmit: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
) {
    val accent = statusAccentFor(item, nowMillis, tokens)
    val statusLabel = item.displayStatusLabel(nowMillis)
    val statusDescription = detailedStatusSummary(item, nowMillis)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 标题与平台/状态标签
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusBadge(text = item.platform.displayName, accent = tokens.primary)
                StatusBadge(text = statusLabel, accent = accent)
                item.submissionId?.let { subId ->
                    StatusBadge(text = "提交 #$subId", accent = tokens.muted)
                }
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.h6,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = item.courseTitle,
                style = MaterialTheme.typography.body2,
                color = tokens.muted,
            )
        }

        // 状态说明横幅（重点区分「逾期未提交」和「逾期已提交」）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(accent.copy(alpha = 0.09f), RoundedCornerShape(8.dp))
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Text(
                text = statusDescription,
                style = MaterialTheme.typography.body2,
                fontWeight = FontWeight.Medium,
                color = accent,
            )
        }

        // 2x2 结构化元信息卡
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "截止时间",
                    value = item.dueAtMillis?.let(::formatDateTime) ?: "未设置截止时间",
                    tokens = tokens,
                )
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "当前状态",
                    value = statusLabel,
                    valueColor = accent,
                    tokens = tokens,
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
                    tokens = tokens,
                )
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "所属平台与编号",
                    value = "${item.platform.displayName} · 作业 #${item.id}",
                    tokens = tokens,
                )
            }
        }

        // 作业要求说明
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "作业与实验说明",
                style = MaterialTheme.typography.caption,
                fontWeight = FontWeight.SemiBold,
                color = tokens.muted,
            )
            Text(
                text = item.description?.takeIf { it.isNotBlank() } ?: "平台未填写文字说明。",
                style = MaterialTheme.typography.body2,
                color = if (item.description.isNullOrBlank()) tokens.muted else MaterialTheme.colors.onSurface,
            )
        }

        // 附件列表
        if (item.attachments.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "附件与实验资料（${item.attachments.size}）",
                    style = MaterialTheme.typography.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.muted,
                )
                for (att in item.attachments) {
                    val dlKey = HomeworkController.downloadKey(item, att)
                    val dlState = uiState.downloadStates[dlKey]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val sizeLabel = att.sizeBytes?.let { " (${SafeFileSupport.formatByteSize(it)})" } ?: ""
                            Text(
                                "${att.name}$sizeLabel",
                                style = MaterialTheme.typography.body2,
                                fontWeight = FontWeight.Medium,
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
                                    Text(progressText, style = MaterialTheme.typography.caption, color = tokens.primary)
                                }
                                is AttachmentDownloadState.Saved -> {
                                    Text(
                                        "已保存：${dlState.savedPath}",
                                        style = MaterialTheme.typography.caption,
                                        color = tokens.success,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                is AttachmentDownloadState.Failed -> {
                                    Text(
                                        dlState.message,
                                        style = MaterialTheme.typography.caption,
                                        color = tokens.error,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                null -> Unit
                            }
                        }
                        OutlinedButton(
                            onClick = { onDownloadAttachment(att) },
                            enabled = dlState !is AttachmentDownloadState.Downloading,
                        ) {
                            Text(if (dlState is AttachmentDownloadState.Failed) "重试下载" else "下载附件")
                        }
                    }
                }
            }
        }

        // 操作区
        Divider(color = tokens.border)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (item.canSubmit) {
                Button(onClick = onOpenSubmit) {
                    Text(if (item.submitted) "重新提交实验报告" else "提交实验报告")
                }
            } else {
                Text(
                    "该作业当前已关闭提交通道",
                    style = MaterialTheme.typography.caption,
                    color = tokens.muted,
                )
            }
            Spacer(Modifier.weight(1f))
            item.webUrl?.let { url ->
                OutlinedButton(onClick = { onOpenInBrowser(url) }) {
                    Text("在浏览器打开")
                }
            }
        }
    }
}

@Composable
private fun MetadataTile(
    modifier: Modifier,
    label: String,
    value: String,
    tokens: HomeworkVisualTokens,
    valueColor: Color = MaterialTheme.colors.onSurface,
) {
    Column(
        modifier = modifier
            .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.caption, color = tokens.muted)
        Text(
            value,
            style = MaterialTheme.typography.body2,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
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
    submitError: com.stupidtree.hita.desktop.homework.SubmitErrorInfo?,
    tokens: HomeworkVisualTokens,
    onNoteChanged: (String) -> Unit,
    onPickFile: () -> Unit,
    onConfirmSubmit: () -> Unit,
    onReauthRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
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
                .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
                .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                .clickable(enabled = false, onClick = {})
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "提交实验报告确认",
                style = MaterialTheme.typography.h6,
                fontWeight = FontWeight.SemiBold,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.subtleSurface, RoundedCornerShape(6.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("目标平台：${item.platform.displayName}", style = MaterialTheme.typography.body2)
                Text("所属课程：${item.courseTitle}", style = MaterialTheme.typography.body2)
                Text("目标作业：${item.title}", style = MaterialTheme.typography.body2, fontWeight = FontWeight.Medium)
                Text(
                    "截止时间：${item.dueAtMillis?.let(::formatDateTime) ?: "未设置"}",
                    style = MaterialTheme.typography.body2,
                    color = tokens.muted,
                )
            }

            if (deadlineWarning != null) {
                Text(
                    deadlineWarning,
                    style = MaterialTheme.typography.caption,
                    color = tokens.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.error.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                        .border(1.dp, tokens.error.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                        .padding(8.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = onPickFile, enabled = !submitting) {
                    Text(if (selectedFile == null) "选择本地文件" else "重新选择文件")
                }
                Column(modifier = Modifier.weight(1f)) {
                    if (selectedFile != null) {
                        Text(
                            "${selectedFile.name}（${SafeFileSupport.formatByteSize(selectedFile.length())}）",
                            style = MaterialTheme.typography.body2,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            selectedFile.absolutePath,
                            style = MaterialTheme.typography.caption,
                            color = tokens.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            "支持 PDF、Markdown、ZIP / TAR.GZ 等实验报告与归档文件（单文件上限 50 MB）",
                            style = MaterialTheme.typography.caption,
                            color = tokens.muted,
                        )
                    }
                }
            }

            if (!validationError.isNullOrBlank()) {
                Text(validationError, style = MaterialTheme.typography.caption, color = tokens.error)
            }

            OutlinedTextField(
                value = note,
                onValueChange = onNoteChanged,
                label = { Text("提交备注（可选）") },
                singleLine = true,
                enabled = !submitting,
                visualTransformation = VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(),
            )

            if (submitting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("正在上传提交实验报告，请稍候…", style = MaterialTheme.typography.caption, color = tokens.muted)
            }

            if (receipt != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.success.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                        .border(1.dp, tokens.success.copy(alpha = 0.40f), RoundedCornerShape(6.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        "提交成功回执",
                        style = MaterialTheme.typography.subtitle2,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.success,
                    )
                    Text("提交编号：#${receipt.submissionId}", style = MaterialTheme.typography.body2)
                    Text("服务端时间：${formatDateTime(receipt.submittedAtMillis)}", style = MaterialTheme.typography.body2)
                    Text("提交状态：${receipt.status}", style = MaterialTheme.typography.body2)
                    Text(
                        "文件：${receipt.fileName}（${SafeFileSupport.formatByteSize(receipt.fileSizeBytes)}）",
                        style = MaterialTheme.typography.caption,
                        color = tokens.muted,
                    )
                    receipt.message?.let {
                        Text("说明：$it", style = MaterialTheme.typography.caption, color = tokens.muted)
                    }
                }
            }

            if (submitError != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.error.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                        .border(1.dp, tokens.error.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "提交失败：${submitError.message}",
                        style = MaterialTheme.typography.body2,
                        color = tokens.error,
                    )
                    if (submitError.requiresReauth) {
                        OutlinedButton(onClick = onReauthRequested) {
                            Text("前往重新连接 ${item.platform.displayName}")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, enabled = !submitting) {
                    Text(if (receipt != null) "完成" else "取消")
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onConfirmSubmit,
                    enabled = !submitting && selectedFile != null && validationError == null,
                ) {
                    Text(if (submitError != null) "重试提交" else "确认提交实验报告")
                }
            }
        }
    }
}

@Composable
private fun WorkspaceTabChip(
    label: String,
    selected: Boolean,
    tokens: HomeworkVisualTokens,
    onClick: () -> Unit,
) {
    val bg = if (selected) tokens.primary else Color.Transparent
    val fg = if (selected) Color.White else MaterialTheme.colors.onSurface
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.caption,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun FilterChipButton(
    label: String,
    selected: Boolean,
    tokens: HomeworkVisualTokens,
    onClick: () -> Unit,
) {
    val bg = if (selected) tokens.primary.copy(alpha = 0.13f) else Color.Transparent
    val border = if (selected) tokens.primary else tokens.border
    val fg = if (selected) tokens.primary else MaterialTheme.colors.onSurface
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg, RoundedCornerShape(6.dp))
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.caption,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun StatusBadge(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .background(accent.copy(alpha = 0.13f), RoundedCornerShape(4.dp))
            .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            fontWeight = FontWeight.Medium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun EmptyBox(
    title: String,
    description: String,
    tokens: HomeworkVisualTokens,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.body2, color = tokens.muted)
        if (actionLabel != null && onAction != null) {
            OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

private fun statusAccentFor(
    item: HomeworkItem,
    nowMillis: Long,
    tokens: HomeworkVisualTokens,
): Color = when {
    item.isLateSubmitted() -> tokens.warning
    item.submitted -> tokens.success
    item.isOverdueUnsubmitted(nowMillis) -> tokens.error
    item.dueAtMillis != null && item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS -> tokens.urgent
    else -> tokens.primary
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
