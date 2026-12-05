package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

private enum class PlatformFilter(val label: String) {
    ALL("全部平台"),
    GRADER("Grader"),
    GENIUSTA("GeniusTA"),
}

private enum class StatusFilter(val label: String) {
    UNSUBMITTED("未提交"),
    SUBMITTED("已提交"),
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

private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private const val TWENTY_FOUR_HOURS_MILLIS = 24L * 60 * 60 * 1000

/**
 * Grader & GeniusTA 桌面端交互式 Compose 面板。
 *
 * 独立放在单独文件中，确保纯宿主加载测试在未渲染 UI 时不会提前链接 Compose Material/Foundation 类。
 */
@Composable
internal fun HomeworkPluginPanel(controller: HomeworkController) {
    var uiState by remember { mutableStateOf(controller.currentState()) }
    DisposableEffect(controller) {
        val handle = controller.addStateListener { next -> uiState = next }
        onDispose { handle.close() }
    }

    // 若本地已保存会话但尚未拉取数据，面板首次展示时自动静默刷新一次
    LaunchedEffect(controller) {
        if ((uiState.graderConnected || uiState.geniusTaConnected) && uiState.items.isEmpty()) {
            controller.refreshAllAsync()
        }
    }

    var platformFilter by remember { mutableStateOf(PlatformFilter.ALL) }
    var statusFilter by remember { mutableStateOf(StatusFilter.UNSUBMITTED) }
    var selectedCourse by remember { mutableStateOf<String?>(null) }

    var showGraderConnect by remember { mutableStateOf(false) }
    var showGeniusTaConnect by remember { mutableStateOf(false) }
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

    val borderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.16f)
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.68f)

    val availableCourses = remember(uiState.items, platformFilter) {
        uiState.items
            .asSequence()
            .filter { item ->
                when (platformFilter) {
                    PlatformFilter.ALL -> true
                    PlatformFilter.GRADER -> item.platform == HomeworkPlatform.GRADER
                    PlatformFilter.GENIUSTA -> item.platform == HomeworkPlatform.GENIUSTA
                }
            }
            .map { it.courseTitle }
            .distinct()
            .sorted()
            .toList()
    }
    if (selectedCourse != null && selectedCourse !in availableCourses) {
        selectedCourse = null
    }

    val filteredItems = remember(uiState.items, platformFilter, statusFilter, selectedCourse) {
        uiState.items.filter { item ->
            val matchPlatform = when (platformFilter) {
                PlatformFilter.ALL -> true
                PlatformFilter.GRADER -> item.platform == HomeworkPlatform.GRADER
                PlatformFilter.GENIUSTA -> item.platform == HomeworkPlatform.GENIUSTA
            }
            val matchStatus = when (statusFilter) {
                StatusFilter.UNSUBMITTED -> !item.submitted
                StatusFilter.SUBMITTED -> item.submitted
                StatusFilter.ALL -> true
            }
            val matchCourse = selectedCourse == null || item.courseTitle == selectedCourse
            matchPlatform && matchStatus && matchCourse
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部标题与同步摘要
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "作业与实验（Grader & GeniusTA）",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "共 ${uiState.items.size} 项作业 · 未提交 ${uiState.unfinishedCount()} 项 · 已同步至「今日日程」${uiState.agendaCandidateCount()} 条 DDL",
                        style = MaterialTheme.typography.body2,
                        color = mutedColor,
                    )
                }
                OutlinedButton(
                    onClick = { controller.refreshAllAsync() },
                    enabled = (uiState.graderConnected || uiState.geniusTaConnected) &&
                        !uiState.graderSyncing && !uiState.geniusTaSyncing,
                ) {
                    Text("刷新全部")
                }
            }

            // 提示横幅
            val activeBanner = browserHint ?: uiState.bannerMessage
            if (!activeBanner.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.primary.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colors.primary.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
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

            // 平台连接栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                    borderColor = borderColor,
                    mutedColor = mutedColor,
                    onConnectClick = { showGraderConnect = !showGraderConnect },
                    onRefreshClick = { controller.refreshGraderAsync() },
                    onDisconnectClick = {
                        showGraderConnect = false
                        graderPassword = ""
                        graderCookieInput = ""
                        controller.disconnectGrader()
                    },
                    extraActionLabel = if (controller.webLoginAvailable) "一键弹窗登录" else "打开网页",
                    onExtraAction = {
                        if (controller.webLoginAvailable) {
                            controller.openGraderAutoLoginAsync { res ->
                                if (res.isSuccess) {
                                    graderPassword = ""
                                    graderCookieInput = ""
                                    showGraderConnect = false
                                }
                            }
                        } else {
                            browserHint = openExternalBrowser(GraderSessionPolicy.DEFAULT_ORIGIN)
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
                    borderColor = borderColor,
                    mutedColor = mutedColor,
                    onConnectClick = { showGeniusTaConnect = !showGeniusTaConnect },
                    onRefreshClick = { controller.refreshGeniusTaAsync() },
                    onDisconnectClick = {
                        showGeniusTaConnect = false
                        geniusTaPassword = ""
                        geniusTaCookieInput = ""
                        controller.disconnectGeniusTa()
                    },
                )
            }

            // Grader 统一身份认证 / Cookie 连接面板
            if (showGraderConnect) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colors.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "连接 Grader",
                            style = MaterialTheme.typography.subtitle1,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        GraderAuthMode.values().forEach { mode ->
                            FilterChipButton(
                                label = mode.label,
                                selected = graderAuthMode == mode,
                                onClick = { graderAuthMode = mode },
                            )
                        }
                    }
                    if (graderAuthMode == GraderAuthMode.SSO) {
                        Text(
                            "使用学校统一身份认证（ids.hit.edu.cn）学号与密码直连换取 Grader 会话，明文密码仅本次鉴权使用，绝不落盘。",
                            style = MaterialTheme.typography.caption,
                            color = mutedColor,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = graderUsername,
                                onValueChange = { graderUsername = it },
                                label = { Text("学号 / 工号") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = graderPassword,
                                onValueChange = { graderPassword = it },
                                label = { Text("统一身份认证密码") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val user = graderUsername.trim()
                                    val pass = graderPassword
                                    controller.loginGraderWithCasAsync(user, pass) { res ->
                                        if (res.isSuccess) {
                                            graderPassword = ""
                                            graderCookieInput = ""
                                            showGraderConnect = false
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
                                                graderPassword = ""
                                                graderCookieInput = ""
                                                showGraderConnect = false
                                            }
                                        }
                                    },
                                    enabled = !uiState.graderSyncing,
                                ) {
                                    Text(if (uiState.graderSyncing) "等待登录中…" else "一键弹窗登录")
                                }
                            }
                            OutlinedButton(onClick = { showGraderConnect = false }) {
                                Text("收起")
                            }
                        }
                    } else {
                        Text(
                            "请先在浏览器登录 https://grader.hitsz.edu.cn，复制 sessionid 的值，或粘贴 sessionid=... / Cookie: sessionid=... 到下方。凭据仅保存在插件私有目录且限制权限。",
                            style = MaterialTheme.typography.caption,
                            color = mutedColor,
                        )
                        OutlinedTextField(
                            value = graderCookieInput,
                            onValueChange = { graderCookieInput = it },
                            label = { Text("Grader sessionid 或 Cookie（sessionid=...）") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val cookie = graderCookieInput.trim()
                                    controller.connectGraderAsync(cookie) { res ->
                                        if (res.isSuccess) {
                                            graderCookieInput = ""
                                            showGraderConnect = false
                                        }
                                    }
                                },
                                enabled = graderCookieInput.isNotBlank() && !uiState.graderSyncing,
                            ) {
                                Text(if (uiState.graderSyncing) "验证中…" else "验证并同步")
                            }
                            OutlinedButton(onClick = { showGraderConnect = false }) {
                                Text("收起")
                            }
                        }
                    }
                }
            }

            // GeniusTA 登录 / Cookie 连接面板
            if (showGeniusTaConnect) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colors.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "连接 GeniusTA",
                            style = MaterialTheme.typography.subtitle1,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        GeniusTaAuthMode.values().forEach { mode ->
                            FilterChipButton(
                                label = mode.label,
                                selected = geniusTaAuthMode == mode,
                                onClick = { geniusTaAuthMode = mode },
                            )
                        }
                    }
                    if (geniusTaAuthMode == GeniusTaAuthMode.CREDENTIALS) {
                        Text(
                            "仅向 https://geniusta.hitsz.edu.cn:10086/api/v1/auth/login 发送认证换取独立会话，明文密码不会落盘保存。",
                            style = MaterialTheme.typography.caption,
                            color = mutedColor,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = geniusTaUsername,
                                onValueChange = { geniusTaUsername = it },
                                label = { Text("学号 / 邮箱") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = geniusTaPassword,
                                onValueChange = { geniusTaPassword = it },
                                label = { Text("密码") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val user = geniusTaUsername.trim()
                                    val pass = geniusTaPassword
                                    controller.loginGeniusTaAsync(user, pass) { res ->
                                        if (res.isSuccess) {
                                            geniusTaPassword = ""
                                            showGeniusTaConnect = false
                                        }
                                    }
                                },
                                enabled = geniusTaUsername.isNotBlank() &&
                                    geniusTaPassword.isNotEmpty() &&
                                    !uiState.geniusTaSyncing,
                            ) {
                                Text(if (uiState.geniusTaSyncing) "登录中…" else "登录并同步")
                            }
                            OutlinedButton(onClick = { showGeniusTaConnect = false }) {
                                Text("收起")
                            }
                        }
                    } else {
                        Text(
                            "粘贴包含 gta_prod_session_<会话ID>=<值> 的浏览器 Cookie。",
                            style = MaterialTheme.typography.caption,
                            color = mutedColor,
                        )
                        OutlinedTextField(
                            value = geniusTaCookieInput,
                            onValueChange = { geniusTaCookieInput = it },
                            label = { Text("GeniusTA Cookie（gta_prod_session_...）") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val cookie = geniusTaCookieInput.trim()
                                    controller.connectGeniusTaCookieAsync(cookie) { res ->
                                        if (res.isSuccess) {
                                            geniusTaCookieInput = ""
                                            showGeniusTaConnect = false
                                        }
                                    }
                                },
                                enabled = geniusTaCookieInput.isNotBlank() && !uiState.geniusTaSyncing,
                            ) {
                                Text(if (uiState.geniusTaSyncing) "验证中…" else "验证并同步")
                            }
                            OutlinedButton(onClick = { showGeniusTaConnect = false }) {
                                Text("收起")
                            }
                        }
                    }
                }
            }

            // 筛选栏（平台 / 状态 / 课程）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("平台：", style = MaterialTheme.typography.caption, color = mutedColor)
                    PlatformFilter.values().forEach { pf ->
                        FilterChipButton(
                            label = pf.label,
                            selected = platformFilter == pf,
                            onClick = { platformFilter = pf },
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("状态：", style = MaterialTheme.typography.caption, color = mutedColor)
                    StatusFilter.values().forEach { sf ->
                        FilterChipButton(
                            label = sf.label,
                            selected = statusFilter == sf,
                            onClick = { statusFilter = sf },
                        )
                    }
                }
                if (availableCourses.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("课程：", style = MaterialTheme.typography.caption, color = mutedColor)
                        FilterChipButton(
                            label = "全部课程",
                            selected = selectedCourse == null,
                            onClick = { selectedCourse = null },
                        )
                        availableCourses.take(6).forEach { course ->
                            FilterChipButton(
                                label = course,
                                selected = selectedCourse == course,
                                onClick = { selectedCourse = course },
                            )
                        }
                    }
                }
            }

            // 作业与实验资源列表
            if (!uiState.graderConnected && !uiState.geniusTaConnected) {
                EmptyBox(
                    text = "尚未连接任何作业平台 · 请在上方连接 Grader 或 GeniusTA，同步后即可浏览作业附件、提交实验报告并将 DDL 自动加入「今日日程」。",
                    borderColor = borderColor,
                    mutedColor = mutedColor,
                )
            } else if (filteredItems.isEmpty()) {
                EmptyBox(
                    text = "当前筛选条件下暂无作业或实验记录。",
                    borderColor = borderColor,
                    mutedColor = mutedColor,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (item in filteredItems) {
                        HomeworkItemCard(
                            item = item,
                            uiState = uiState,
                            borderColor = borderColor,
                            mutedColor = mutedColor,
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
                        )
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
private fun PlatformConnectionCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    connected: Boolean,
    accountName: String?,
    syncing: Boolean,
    lastSyncMillis: Long?,
    error: String?,
    borderColor: Color,
    mutedColor: Color,
    onConnectClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    connectLabel: String? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
) {
    val badgeAccent = if (connected) MaterialTheme.colors.secondary else mutedColor
    Column(
        modifier = modifier
            .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            StatusBadge(
                text = if (connected) "已连接" else "未连接",
                accent = badgeAccent,
            )
        }
        Text(
            if (connected && !accountName.isNullOrBlank()) {
                val syncText = lastSyncMillis?.let { " · 上次同步 ${formatDateTime(it)}" } ?: ""
                "账号：$accountName$syncText"
            } else {
                subtitle
            },
            style = MaterialTheme.typography.caption,
            color = mutedColor,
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
                color = MaterialTheme.colors.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onConnectClick, enabled = !syncing) {
                Text(if (connected) "更新会话" else (connectLabel ?: "连接"))
            }
            if (connected) {
                OutlinedButton(onClick = onRefreshClick, enabled = !syncing) {
                    Text("刷新")
                }
                TextButton(onClick = onDisconnectClick, enabled = !syncing) {
                    Text("退出并清除凭据", color = MaterialTheme.colors.error)
                }
            } else if (extraActionLabel != null && onExtraAction != null) {
                TextButton(onClick = onExtraAction) {
                    Text(extraActionLabel)
                }
            }
        }
    }
}

@Composable
private fun HomeworkItemCard(
    item: HomeworkItem,
    uiState: HomeworkUiState,
    borderColor: Color,
    mutedColor: Color,
    onDownloadAttachment: (HomeworkAttachment) -> Unit,
    onOpenSubmit: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val isOverdue = !item.submitted && item.dueAtMillis != null && item.dueAtMillis < now
    val statusAccent = when {
        item.submitted -> MaterialTheme.colors.secondary
        isOverdue || item.submissionStatus == HomeworkSubmissionStatus.CLOSED_UNSUBMITTED -> MaterialTheme.colors.error
        else -> MaterialTheme.colors.primary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                item.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            StatusBadge(text = item.platform.displayName, accent = MaterialTheme.colors.onSurface.copy(alpha = 0.65f))
            StatusBadge(text = item.submissionStatus.label, accent = statusAccent)
        }

        val dueText = item.dueAtMillis?.let { formatDeadlineWithCountdown(it, now, item.submitted) } ?: "未设置截止时间"
        Text(
            "${item.courseTitle} · 截止：$dueText",
            style = MaterialTheme.typography.body2,
            color = if (isOverdue) MaterialTheme.colors.error else mutedColor,
        )

        item.description?.takeIf { it.isNotBlank() }?.let { desc ->
            Text(
                desc,
                style = MaterialTheme.typography.body2,
                color = mutedColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (item.submitted && (item.submissionId != null || item.submittedAtMillis != null)) {
            val subInfo = listOfNotNull(
                item.submissionId?.let { "提交编号 #$it" },
                item.submittedAtMillis?.let { "提交时间 ${formatDateTime(it)}" },
            ).joinToString(" · ")
            Text(subInfo, style = MaterialTheme.typography.caption, color = MaterialTheme.colors.secondary)
        }

        if (item.attachments.isNotEmpty()) {
            Divider(color = borderColor)
            Text(
                "附件与实验资源（${item.attachments.size}）",
                style = MaterialTheme.typography.caption,
                fontWeight = FontWeight.SemiBold,
                color = mutedColor,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (att in item.attachments) {
                    val dlKey = HomeworkController.downloadKey(item, att)
                    val dlState = uiState.downloadStates[dlKey]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colors.onSurface.copy(alpha = 0.04f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val sizeLabel = att.sizeBytes?.let { " (${SafeFileSupport.formatByteSize(it)})" } ?: ""
                            Text(
                                "${att.name}$sizeLabel",
                                style = MaterialTheme.typography.body2,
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
                                    Text(progressText, style = MaterialTheme.typography.caption, color = MaterialTheme.colors.primary)
                                }
                                is AttachmentDownloadState.Saved -> {
                                    Text(
                                        "已保存：${dlState.savedPath}",
                                        style = MaterialTheme.typography.caption,
                                        color = MaterialTheme.colors.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                is AttachmentDownloadState.Failed -> {
                                    Text(
                                        dlState.message,
                                        style = MaterialTheme.typography.caption,
                                        color = MaterialTheme.colors.error,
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.canSubmit) {
                Button(onClick = onOpenSubmit) {
                    Text(if (item.submitted) "重新提交实验报告" else "提交实验报告")
                }
            } else {
                Text(
                    "该作业当前不可提交",
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                )
            }
        }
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
    onNoteChanged: (String) -> Unit,
    onPickFile: () -> Unit,
    onConfirmSubmit: () -> Unit,
    onReauthRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
    val borderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.2f)
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.7f)
    val now = System.currentTimeMillis()
    val deadlineWarning = item.dueAtMillis?.let { due ->
        when {
            due < now -> "注意：该作业已超过截止时间（${formatDateTime(due)}），服务端可能会拒绝提交或标记为迟交。"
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
                .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
                .border(1.dp, borderColor, RoundedCornerShape(10.dp))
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
                    .background(MaterialTheme.colors.onSurface.copy(alpha = 0.04f), RoundedCornerShape(6.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("目标平台：${item.platform.displayName}", style = MaterialTheme.typography.body2)
                Text("所属课程：${item.courseTitle}", style = MaterialTheme.typography.body2)
                Text("目标作业：${item.title}", style = MaterialTheme.typography.body2, fontWeight = FontWeight.Medium)
                Text(
                    "截止时间：${item.dueAtMillis?.let(::formatDateTime) ?: "未设置"}",
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                )
            }

            if (deadlineWarning != null) {
                Text(
                    deadlineWarning,
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colors.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.error.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                        .border(1.dp, MaterialTheme.colors.error.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                        .padding(8.dp),
                )
            }

            // 文件选择区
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
                            color = mutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            "支持 PDF、Markdown、ZIP / TAR.GZ 等实验报告与归档文件（单文件上限 50 MB）",
                            style = MaterialTheme.typography.caption,
                            color = mutedColor,
                        )
                    }
                }
            }

            if (!validationError.isNullOrBlank()) {
                Text(validationError, style = MaterialTheme.typography.caption, color = MaterialTheme.colors.error)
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
                Text("正在上传提交实验报告，请稍候…", style = MaterialTheme.typography.caption, color = mutedColor)
            }

            if (receipt != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.secondary.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                        .border(1.dp, MaterialTheme.colors.secondary.copy(alpha = 0.40f), RoundedCornerShape(6.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        "提交成功回执",
                        style = MaterialTheme.typography.subtitle2,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colors.secondary,
                    )
                    Text("提交编号：#${receipt.submissionId}", style = MaterialTheme.typography.body2)
                    Text("服务端时间：${formatDateTime(receipt.submittedAtMillis)}", style = MaterialTheme.typography.body2)
                    Text("提交状态：${receipt.status}", style = MaterialTheme.typography.body2)
                    Text(
                        "文件：${receipt.fileName}（${SafeFileSupport.formatByteSize(receipt.fileSizeBytes)}）",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                    receipt.message?.let {
                        Text("说明：$it", style = MaterialTheme.typography.caption, color = mutedColor)
                    }
                }
            }

            if (submitError != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.error.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                        .border(1.dp, MaterialTheme.colors.error.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "提交失败：${submitError.message}",
                        style = MaterialTheme.typography.body2,
                        color = MaterialTheme.colors.error,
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
private fun FilterChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) MaterialTheme.colors.primary.copy(alpha = 0.14f) else Color.Transparent
    val border = if (selected) MaterialTheme.colors.primary else MaterialTheme.colors.onSurface.copy(alpha = 0.2f)
    val fg = if (selected) MaterialTheme.colors.primary else MaterialTheme.colors.onSurface
    Box(
        modifier = Modifier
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
private fun StatusBadge(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .background(accent.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
            .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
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
private fun EmptyBox(text: String, borderColor: Color, mutedColor: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(18.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, style = MaterialTheme.typography.body2, color = mutedColor)
    }
}

private fun formatDateTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DATE_TIME_FMT)

private fun formatDeadlineWithCountdown(dueMillis: Long, nowMillis: Long, submitted: Boolean): String {
    val formatted = formatDateTime(dueMillis)
    if (submitted) return formatted
    val delta = dueMillis - nowMillis
    return if (delta < 0L) {
        val hours = ((-delta) / (60L * 60 * 1000)).coerceAtLeast(1L)
        "$formatted（已逾期 ${if (hours >= 24L) "${hours / 24L} 天" else "$hours 小时"}）"
    } else {
        val mins = ((delta) / (60L * 1000)).coerceAtLeast(1L)
        val rem = when {
            mins < 60L -> "$mins 分钟"
            mins < 24L * 60L -> "${mins / 60L} 小时"
            else -> "${mins / (24L * 60L)} 天"
        }
        "$formatted（剩余 $rem）"
    }
}

private fun chooseUploadFile(title: String): File? = runCatching {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isVisible = true
    val dir = dialog.directory ?: return@runCatching null
    val name = dialog.file ?: return@runCatching null
    File(dir, name)
}.getOrNull()

private fun chooseSaveDirectory(title: String): File? = runCatching {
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

private fun openExternalBrowser(url: String): String = runCatching {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI(url))
        "已在系统浏览器打开 $url，登录后请复制 sessionid Cookie 返回此处连接。"
    } else {
        "当前桌面环境不支持自动打开浏览器，请手动访问：$url"
    }
}.getOrElse {
    "无法自动拉起浏览器，请手动访问：$url"
}
