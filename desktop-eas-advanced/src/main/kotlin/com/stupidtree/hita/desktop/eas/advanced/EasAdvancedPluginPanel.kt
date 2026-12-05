package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import javax.swing.SwingUtilities

private sealed interface PendingWriteAction {
    val title: String
    val detail: String

    data class PinFavorite(val qxdm: String, val name: String) : PendingWriteAction {
        override val title: String get() = "确认添加到教务首页收藏？"
        override val detail: String get() = "将向教务接口发送 POST /component/shouCang，固定快捷入口「$name ($qxdm)」。"
    }

    data class UnpinFavorite(val qxdm: String, val name: String) : PendingWriteAction {
        override val title: String get() = "确认移除教务首页收藏？"
        override val detail: String get() = "将向教务接口发送 POST /component/qxshouCang，移除快捷入口「$name ($qxdm)」。"
    }

    data class AddSchedule(
        val itemTitle: String,
        val content: String,
        val timeText: String,
        val categoryCode: String,
    ) : PendingWriteAction {
        override val title: String get() = "确认新增教务个人日程？"
        override val detail: String get() = "将向教务接口发送 POST /component/rcxxAdd：\n标题：$itemTitle\n时间：$timeText"
    }

    data class DeleteSchedule(val item: EasScheduleItem) : PendingWriteAction {
        override val title: String get() = "确认删除教务个人日程？"
        override val detail: String get() = "将向教务接口发送 POST /component/rcxxdel 删除「${item.title}（${item.timeText}）」。"
    }

    data class AddToCart(val course: MobileSelectableCourse, val modeCode: String) : PendingWriteAction {
        override val title: String get() = "确认加入选课车？"
        override val detail: String get() =
            "将向移动教务提交单次用户确认选课动作 POST /app/Xsxk/addGouwuche：\n课程：${course.courseName} (${course.courseCode})\n方式：$modeCode\n请核对无误后再确认；也可随时点击「打开原教务网页」完成操作。"
    }
}

/**
 * 「教务进阶与实验课表」桌面端交互式 Compose 面板（`DESKTOP_API_VERSION = 2`）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在未组合 UI 时提前解析 Compose Material 类。
 */
@Composable
internal fun EasAdvancedPluginPanel(
    controller: EasAdvancedController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var showAuthPanel by remember { mutableStateOf(false) }
    var webCookieInput by remember { mutableStateOf("") }
    var mobileUserInput by remember { mutableStateOf("") }
    var mobilePassInput by remember { mutableStateOf("") }
    var limsCookieInput by remember { mutableStateOf("") }
    var pendingWrite by remember { mutableStateOf<PendingWriteAction?>(null) }

    DisposableEffect(controller) {
        val unsubscribe = controller.addListener { next ->
            if (SwingUtilities.isEventDispatchThread()) {
                uiState = next
            } else {
                SwingUtilities.invokeLater { uiState = next }
            }
        }
        onDispose { unsubscribe() }
    }

    val isLight = MaterialTheme.colors.isLight
    val surface = MaterialTheme.colors.surface
    val onSurface = MaterialTheme.colors.onSurface
    val border = onSurface.copy(alpha = if (isLight) 0.14f else 0.22f)
    val muted = onSurface.copy(alpha = 0.66f)
    val subtleBg = onSurface.copy(alpha = if (isLight) 0.04f else 0.08f)
    val primary = MaterialTheme.colors.primary
    val errorColor = MaterialTheme.colors.error
    val okColor = if (isLight) Color(0xFF15803D) else Color(0xFF4ADE80)
    val warnColor = if (isLight) Color(0xFFB45309) else Color(0xFFFBBF24)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 顶部多鉴权连接概览栏
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "教务进阶与实验课表",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                    )
                    val profileText = uiState.profile?.let { p ->
                        listOfNotNull(p.displayName, p.maskedStudentId, p.school, p.major).joinToString(" · ")
                    } ?: "Desktop API v$apiVersion · 考试座位 · 学分审计 · 校历 · LIMS"
                    Text(text = profileText, style = MaterialTheme.typography.caption, color = muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(
                        text = when {
                            uiState.webSessionExpired -> "Web过期"
                            uiState.webLoggedIn -> "Web已连"
                            else -> "Web未连"
                        },
                        color = if (uiState.webLoggedIn && !uiState.webSessionExpired) okColor else muted,
                    )
                    StatusPill(
                        text = if (uiState.mobileLoggedIn) "mjw已连" else "mjw未连",
                        color = if (uiState.mobileLoggedIn) okColor else muted,
                    )
                    StatusPill(
                        text = if (uiState.limsLoggedIn) "LIMS已连" else "LIMS未连",
                        color = if (uiState.limsLoggedIn) okColor else muted,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { showAuthPanel = !showAuthPanel },
                    enabled = !uiState.busy,
                ) {
                    Text(if (showAuthPanel) "收起登录管理" else "登录与会话管理")
                }
                if (controller.webLoginAvailable) {
                    OutlinedButton(
                        onClick = { controller.openWebAutoLogin() },
                        enabled = !uiState.busy,
                    ) {
                        Text("CAS 弹窗登录教务")
                    }
                }
                if (uiState.sharedSessionAvailable) {
                    OutlinedButton(
                        onClick = { controller.connectFromSharedSession() },
                        enabled = !uiState.busy,
                    ) {
                        Text("复用共享会话")
                    }
                }
                OutlinedButton(
                    onClick = { controller.openOriginalEasWebPage() },
                    enabled = !uiState.busy,
                ) {
                    Text("打开原教务网页")
                }
                if (uiState.webLoggedIn || uiState.mobileLoggedIn || uiState.limsLoggedIn) {
                    OutlinedButton(
                        onClick = {
                            webCookieInput = ""
                            mobilePassInput = ""
                            limsCookieInput = ""
                            controller.logoutAllAndClear()
                        },
                        enabled = !uiState.busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor),
                    ) {
                        Text("退出并清除")
                    }
                }
            }

            if (showAuthPanel) {
                Divider(color = border)
                AuthManagementSection(
                    uiState = uiState,
                    controller = controller,
                    webCookieInput = webCookieInput,
                    onWebCookieChange = { webCookieInput = it },
                    mobileUserInput = mobileUserInput,
                    onMobileUserChange = { mobileUserInput = it },
                    mobilePassInput = mobilePassInput,
                    onMobilePassChange = { mobilePassInput = it },
                    limsCookieInput = limsCookieInput,
                    onLimsCookieChange = { limsCookieInput = it },
                    border = border,
                    subtleBg = subtleBg,
                    muted = muted,
                    primary = primary,
                    surface = surface,
                    onSurface = onSurface,
                    onClearSecrets = {
                        webCookieInput = ""
                        mobilePassInput = ""
                        limsCookieInput = ""
                    },
                )
            }

            if (uiState.terms.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("当前学期：", style = MaterialTheme.typography.caption, color = muted)
                    for (term in uiState.terms) {
                        val selected = uiState.selectedTerm?.termKey == term.termKey
                        SelectChip(
                            label = term.displayName,
                            selected = selected,
                            activeColor = primary,
                            border = border,
                            surface = surface,
                            textColor = onSurface,
                            onClick = { controller.selectTerm(term.termKey) },
                        )
                    }
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let {
                    Text(it, style = MaterialTheme.typography.caption, color = muted)
                }
            }
            uiState.infoMessage?.let {
                Text(it, style = MaterialTheme.typography.caption, color = okColor)
            }
            uiState.errorMessage?.let {
                Text(it, style = MaterialTheme.typography.caption, color = errorColor)
            }
        }

        // 2. 五大功能页签栏
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (tab in EasAdvancedTab.entries) {
                SelectChip(
                    label = tab.label,
                    selected = uiState.activeTab == tab,
                    activeColor = primary,
                    border = border,
                    surface = surface,
                    textColor = onSurface,
                    onClick = { controller.selectTab(tab) },
                )
            }
        }

        // 3. 当前页签正文
        when (uiState.activeTab) {
            EasAdvancedTab.EXAMS -> ExamsTabContent(
                uiState = uiState,
                controller = controller,
                surface = surface,
                border = border,
                subtleBg = subtleBg,
                muted = muted,
                primary = primary,
                okColor = okColor,
            )
            EasAdvancedTab.CREDITS_PLAN -> CreditsAndPlanTabContent(
                uiState = uiState,
                controller = controller,
                surface = surface,
                border = border,
                subtleBg = subtleBg,
                muted = muted,
                primary = primary,
                okColor = okColor,
                warnColor = warnColor,
                onSurface = onSurface,
            )
            EasAdvancedTab.CALENDAR_CATALOG -> CalendarAndCatalogTabContent(
                uiState = uiState,
                controller = controller,
                surface = surface,
                border = border,
                subtleBg = subtleBg,
                muted = muted,
                primary = primary,
                warnColor = warnColor,
                onSurface = onSurface,
            )
            EasAdvancedTab.LIMS -> LimsTabContent(
                uiState = uiState,
                controller = controller,
                surface = surface,
                border = border,
                subtleBg = subtleBg,
                muted = muted,
                primary = primary,
                okColor = okColor,
                onSurface = onSurface,
            )
            EasAdvancedTab.TOOLS_WRITE -> ToolsAndWriteTabContent(
                uiState = uiState,
                controller = controller,
                surface = surface,
                border = border,
                subtleBg = subtleBg,
                muted = muted,
                primary = primary,
                okColor = okColor,
                warnColor = warnColor,
                errorColor = errorColor,
                onRequestWrite = { pendingWrite = it },
            )
        }
    }

    pendingWrite?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingWrite = null },
            title = { Text(action.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(action.detail, style = MaterialTheme.typography.body2)
                    Text(
                        text = uiState.writeConsentSummary,
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        pendingWrite = null
                        controller.openOriginalEasWebPage()
                    }) {
                        Text("打开原教务网页")
                    }
                    OutlinedButton(onClick = { pendingWrite = null }) {
                        Text("取消")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingWrite = null
                        when (action) {
                            is PendingWriteAction.PinFavorite -> controller.pinFavorite(action.qxdm)
                            is PendingWriteAction.UnpinFavorite -> controller.unpinFavorite(action.qxdm)
                            is PendingWriteAction.AddSchedule -> controller.addPersonalSchedule(
                                action.itemTitle,
                                action.content,
                                action.timeText,
                                action.categoryCode,
                            )
                            is PendingWriteAction.DeleteSchedule -> controller.deletePersonalSchedule(action.item.id)
                            is PendingWriteAction.AddToCart -> controller.addMobileToSelectionCart(action.course, action.modeCode)
                        }
                    },
                ) {
                    Text("确认提交")
                }
            },
        )
    }
}

@Composable
private fun AuthManagementSection(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    webCookieInput: String,
    onWebCookieChange: (String) -> Unit,
    mobileUserInput: String,
    onMobileUserChange: (String) -> Unit,
    mobilePassInput: String,
    onMobilePassChange: (String) -> Unit,
    limsCookieInput: String,
    onLimsCookieChange: (String) -> Unit,
    border: Color,
    subtleBg: Color,
    muted: Color,
    primary: Color,
    surface: Color,
    onSurface: Color,
    onClearSecrets: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Web EAS 通道与手动 Cookie
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(subtleBg, RoundedCornerShape(8.dp))
                .border(1.dp, border, RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("1) Web 教务（考试座位 / 学分审计 / 培养方案 / 校历 / 收藏日程）", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (mode in EasEndpointMode.entries) {
                    SelectChip(
                        label = mode.label,
                        selected = uiState.endpointMode == mode,
                        activeColor = primary,
                        border = border,
                        surface = surface,
                        textColor = onSurface,
                        onClick = { controller.selectEndpointMode(mode) },
                    )
                }
            }
            OutlinedTextField(
                value = webCookieInput,
                onValueChange = onWebCookieChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !uiState.busy,
                label = { Text("手动粘贴 Web 教务 Cookie（JSESSIONID / SESSION）") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val raw = webCookieInput
                        onClearSecrets()
                        controller.loginWebWithCookie(raw)
                    },
                    enabled = !uiState.busy && webCookieInput.isNotBlank(),
                ) {
                    Text("验证 Web Cookie")
                }
                OutlinedButton(onClick = { controller.openOriginalEasWebPage() }) {
                    Text("打开原教务网页")
                }
            }
        }

        // Mobile mjw 凭据登录
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(subtleBg, RoundedCornerShape(8.dp))
                .border(1.dp, border, RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("2) 移动教务 mjw（可选：用于 /app/kscx 与 /app/Xsxk 选课车）", fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = mobileUserInput,
                    onValueChange = onMobileUserChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !uiState.busy,
                    label = { Text("学号") },
                )
                OutlinedTextField(
                    value = mobilePassInput,
                    onValueChange = onMobilePassChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !uiState.busy,
                    label = { Text("统一认证密码") },
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
            Button(
                onClick = {
                    val u = mobileUserInput
                    val p = mobilePassInput
                    onMobilePassChange("")
                    controller.loginMobileWithCredentials(u, p)
                },
                enabled = !uiState.busy && mobileUserInput.isNotBlank() && mobilePassInput.isNotBlank(),
            ) {
                Text("登录移动教务 mjw")
            }
        }

        // Lab LIMS 独立登录
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(subtleBg, RoundedCornerShape(8.dp))
                .border(1.dp, border, RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("3) 实验中心 LIMS（lab.hitsz.edu.cn 独立会话）", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (controller.webLoginAvailable) {
                    Button(onClick = { controller.openLimsAutoLogin() }, enabled = !uiState.busy) {
                        Text("CAS 弹窗登录 LIMS")
                    }
                }
                OutlinedButton(onClick = { controller.openOriginalLimsWebPage() }) {
                    Text("打开实验中心网页")
                }
            }
            OutlinedTextField(
                value = limsCookieInput,
                onValueChange = onLimsCookieChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !uiState.busy,
                label = { Text("手动粘贴 lab.hitsz.edu.cn Cookie") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Button(
                onClick = {
                    val raw = limsCookieInput
                    onLimsCookieChange("")
                    controller.loginLimsWithCookie(raw)
                },
                enabled = !uiState.busy && limsCookieInput.isNotBlank(),
            ) {
                Text("验证 LIMS Cookie")
            }
        }
    }
}

@Composable
private fun ExamsTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    surface: Color,
    border: Color,
    subtleBg: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(10.dp))
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("个人考试安排与座位号 (ZWH)", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
                Text(
                    "已同步 ${uiState.exams.size} 场考试至宿主「今日日程」(hita.desktop.eas.advanced.exams)",
                    style = MaterialTheme.typography.caption,
                    color = muted,
                )
            }
            Button(onClick = { controller.refreshExams() }, enabled = !uiState.busy) {
                Text("刷新考试安排")
            }
        }

        if (uiState.exams.isEmpty()) {
            Text("暂无考试记录。请确保已连接 Web 教务或移动教务，并点击「刷新考试安排」。", color = muted)
        } else {
            for (exam in uiState.exams) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(exam.courseName, fontWeight = FontWeight.SemiBold)
                        val timeLine = listOfNotNull(
                            exam.examDate.takeIf { it.isNotBlank() },
                            exam.dayName.takeIf { it.isNotBlank() },
                            exam.weekNumber?.let { "第${it}周" },
                            exam.timeRange.takeIf { it.isNotBlank() },
                            exam.periodName.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        Text(timeLine, style = MaterialTheme.typography.caption, color = muted)
                        val placeLine = listOfNotNull(
                            exam.courseCode.takeIf { it.isNotBlank() },
                            exam.building.takeIf { it.isNotBlank() },
                            exam.classroom.takeIf { it.isNotBlank() },
                            "来源:${exam.source}",
                        ).joinToString(" · ")
                        Text(placeLine, style = MaterialTheme.typography.caption, color = muted)
                    }
                    StatusPill(
                        text = if (exam.seatNumber.isNotBlank()) "座位 ${exam.seatNumber}" else "待排座",
                        color = if (exam.seatNumber.isNotBlank()) primary else okColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun CreditsAndPlanTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    surface: Color,
    border: Color,
    subtleBg: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    warnColor: Color,
    onSurface: Color,
) {
    var gradeInput by remember { mutableStateOf(uiState.profile?.grade.orEmpty()) }
    var versionInput by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 学分进度审计
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("学分进度审计 (Web EAS)", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
                Button(onClick = { controller.refreshCreditProgress() }, enabled = !uiState.busy) {
                    Text("刷新学分进度")
                }
            }

            val cp = uiState.creditProgress
            if (cp == null) {
                Text("尚未加载学分进度。登录 Web 教务后点击「刷新学分进度」。", color = muted)
            } else {
                val s = cp.summary
                val progress = if (s.requiredCredits > 0.0) {
                    (s.completedCredits / s.requiredCredits).toFloat().coerceIn(0f, 1f)
                } else {
                    0f
                }
                Text(
                    "总要求 ${s.requiredCredits} 学分（${s.requiredCourses} 门） · 已完成 ${s.completedCredits} 学分 · 未完成 ${s.remainingCredits} 学分" +
                        (s.officialGpa?.let { " · 学分绩 $it" } ?: "") +
                        (if (s.rank != null && s.cohortSize != null) " · 排名 ${s.rank}/${s.cohortSize}" else ""),
                    style = MaterialTheme.typography.body2,
                )
                LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth())

                if (cp.categories.isNotEmpty()) {
                    Text("学分类别要求：", fontWeight = FontWeight.SemiBold)
                    for (cat in cp.categories) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(subtleBg, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${cat.categoryName} (${cat.propertyName.ifBlank { "-" }})")
                            Text("已修 ${cat.completedCredits} / 要求 ${cat.requiredCredits} (余 ${cat.remainingCredits})", color = muted)
                        }
                    }
                }

                if (cp.modules.isNotEmpty()) {
                    Text("培养方案模块课组（点击查看课程明细）：", fontWeight = FontWeight.SemiBold)
                    for (mod in cp.modules) {
                        val selected = uiState.selectedModuleId == mod.moduleId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) primary.copy(alpha = 0.1f) else subtleBg, RoundedCornerShape(6.dp))
                                .border(1.dp, if (selected) primary else border, RoundedCornerShape(6.dp))
                                .clickable { controller.selectCreditModule(mod) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(mod.moduleName, fontWeight = FontWeight.Medium)
                            val badge = when (mod.passed) {
                                true -> "已达标"
                                false -> "未达标"
                                null -> "${mod.completedCredits}/${mod.requiredCredits} 学分"
                            }
                            Text(badge, color = if (mod.passed == true) okColor else warnColor)
                        }
                    }
                }

                if (uiState.selectedModuleCourses.isNotEmpty()) {
                    Text("模块课程明细（${uiState.selectedModuleCourses.size} 门）：", fontWeight = FontWeight.SemiBold)
                    for (c in uiState.selectedModuleCourses.take(30)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(subtleBg, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${c.courseCode} ${c.courseName} (${c.credits}学分)")
                            Text(
                                text = if (c.taken) "已修 ${c.score.ifBlank { "-" }}" else "未修",
                                color = if (c.taken) okColor else muted,
                            )
                        }
                    }
                }
            }
        }

        // 本研培养方案查询
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("本研培养方案浏览 (faxq / Njpyfakc / Zdxpyfakz)", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = gradeInput,
                    onValueChange = { gradeInput = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("年级代码（可选，如 2026）") },
                )
                OutlinedTextField(
                    value = versionInput,
                    onValueChange = { versionInput = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("版本号（可选）") },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { controller.loadCurriculumPlans(isPostgraduate = false, grade = gradeInput, version = versionInput) },
                    enabled = !uiState.busy,
                ) {
                    Text("查询本科培养方案")
                }
                OutlinedButton(
                    onClick = { controller.loadCurriculumPlans(isPostgraduate = true, grade = gradeInput, version = versionInput) },
                    enabled = !uiState.busy,
                ) {
                    Text("查询研究生培养方案")
                }
            }

            if (uiState.plans.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (plan in uiState.plans.take(15)) {
                        SelectChip(
                            label = plan.planName,
                            selected = uiState.selectedPlan?.fah == plan.fah,
                            activeColor = primary,
                            border = border,
                            surface = surface,
                            textColor = onSurface,
                            onClick = { controller.selectCurriculumPlan(plan) },
                        )
                    }
                }
            }

            if (uiState.postgradGroups.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (g in uiState.postgradGroups) {
                        SelectChip(
                            label = "${g.groupName} (${g.requiredCredits}学分)",
                            selected = uiState.selectedPostgradGroupId == g.kzid,
                            activeColor = primary,
                            border = border,
                            surface = surface,
                            textColor = onSurface,
                            onClick = { controller.selectPostgradGroup(g) },
                        )
                    }
                }
            }

            if (uiState.planCourses.isNotEmpty()) {
                Text("方案课程共 ${uiState.planCourses.size} 门：", fontWeight = FontWeight.SemiBold)
                for (c in uiState.planCourses.take(40)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${c.courseCode} ${c.courseName}")
                        Text(
                            "${c.credits}学分 · ${c.propertyName.ifBlank { c.categoryName }} · ${c.suggestedTerm.ifBlank { "-" }}",
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarAndCatalogTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    surface: Color,
    border: Color,
    subtleBg: Color,
    muted: Color,
    primary: Color,
    warnColor: Color,
    onSurface: Color,
) {
    var keyword by remember { mutableStateOf("") }
    var taskLevel by remember { mutableStateOf("1") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 校历
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("学期校历 (Xiaoli/queryMonthList)", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
                Button(onClick = { controller.loadAcademicCalendar() }, enabled = !uiState.busy) {
                    Text("加载本学期校历")
                }
            }
            if (uiState.calendarMonths.isEmpty()) {
                Text("点击「加载本学期校历」查看教学周次与节假日安排。", color = muted)
            } else {
                for (m in uiState.calendarMonths) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(8.dp))
                            .border(1.dp, border, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("${m.monthName}（${m.startDate} ~ ${m.endDate}）", fontWeight = FontWeight.SemiBold)
                        for (w in m.weeks) {
                            val notes = w.days.mapNotNull { d ->
                                when {
                                    d.note.isNotBlank() -> "${d.date} ${d.note}"
                                    d.isHoliday -> "${d.date} 节假日"
                                    else -> null
                                }
                            }
                            val rangeText = if (w.days.isNotEmpty()) {
                                "${w.days.first().date} ~ ${w.days.last().date}"
                            } else {
                                ""
                            }
                            Text(
                                text = "第${w.weekNumber}周：$rangeText" +
                                    if (notes.isNotEmpty()) " · ${notes.joinToString("；")}" else "",
                                style = MaterialTheme.typography.caption,
                                color = if (notes.isNotEmpty()) warnColor else muted,
                            )
                        }
                    }
                }
            }
        }

        // 全校课程库 / 全校课表任务 / 抽签结果
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("全校课程库 / 全校开课 / 选课抽签结果", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("课程名称或代码关键词") },
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = { controller.searchCatalogCourses(keyword) }, enabled = !uiState.busy) {
                    Text("检索课程库")
                }
                Button(onClick = { controller.searchSchoolTasks(keyword, taskLevel) }, enabled = !uiState.busy) {
                    Text("检索全校任务")
                }
                SelectChip(
                    label = if (taskLevel == "1") "任务级别：本科" else "任务级别：研究生",
                    selected = true,
                    activeColor = primary,
                    border = border,
                    surface = surface,
                    textColor = onSurface,
                    onClick = { taskLevel = if (taskLevel == "1") "2" else "1" },
                )
                OutlinedButton(onClick = { controller.loadLotteryResults() }, enabled = !uiState.busy) {
                    Text("查看抽签结果")
                }
            }

            if (uiState.schoolTasks.isNotEmpty()) {
                Text("全校教学任务 (${uiState.schoolTasks.size})：", fontWeight = FontWeight.SemiBold)
                for (t in uiState.schoolTasks.take(30)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                    ) {
                        Text("${t.courseCode} ${t.courseName} · ${t.teacher.ifBlank { "-" }}", fontWeight = FontWeight.Medium)
                        Text(
                            listOfNotNull(
                                t.scheduleText.takeIf { it.isNotBlank() },
                                t.classroom.takeIf { it.isNotBlank() },
                                if (t.capacity != null && t.enrolled != null) "已选 ${t.enrolled}/${t.capacity}" else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                    }
                }
            }

            if (uiState.catalogCourses.isNotEmpty()) {
                Text("全校课程库 (${uiState.catalogCourses.size})：", fontWeight = FontWeight.SemiBold)
                for (c in uiState.catalogCourses.take(30)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${c.courseCode} ${c.courseName}")
                        Text("${c.credits}学分 · ${c.schoolName}", style = MaterialTheme.typography.caption, color = muted)
                    }
                }
            }

            if (uiState.lotteryResults.isNotEmpty()) {
                Text("选课抽签结果 (${uiState.lotteryResults.size})：", fontWeight = FontWeight.SemiBold)
                for (l in uiState.lotteryResults.take(30)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${l.courseCode} ${l.courseName}", fontWeight = FontWeight.Medium)
                            Text("${l.teacher} · ${l.scheduleText} · ${l.place}", style = MaterialTheme.typography.caption, color = muted)
                        }
                        StatusPill(
                            text = "${l.status.ifBlank { "未知" }} (${l.enrolled ?: 0}/${l.capacity ?: 0})",
                            color = primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LimsTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    surface: Color,
    border: Color,
    subtleBg: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    onSurface: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(10.dp))
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("实验中心 LIMS 课表 (lab.hitsz.edu.cn)", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
                Text(
                    "自动过滤 -paikao 排考与 [理] 理论课；严格屏蔽第 [14] 列学生学号，绝不读取、缓存或展示。",
                    style = MaterialTheme.typography.caption,
                    color = muted,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { controller.refreshLimsSchedule() }, enabled = !uiState.busy) {
                    Text("刷新实验课表")
                }
                OutlinedButton(onClick = { controller.openOriginalLimsWebPage() }) {
                    Text("打开实验中心网页")
                }
            }
        }

        uiState.limsTerm?.let { term ->
            Text(
                "当前实验学期：${term.termName} (termId=${term.termId})" +
                    (term.currentWeek?.let { " · 当前第 $it 周" } ?: "") +
                    " · 已过滤理论课 ${uiState.limsExcludedTheoryCount} 条、排考 ${uiState.limsExcludedExamCount} 条",
                style = MaterialTheme.typography.caption,
                color = okColor,
            )
        }

        // 合并导入到宿主课表
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(subtleBg, RoundedCornerShape(8.dp))
                .border(1.dp, border, RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("合并导入到桌面端课表", fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = uiState.limsTermStartDateInput,
                onValueChange = { controller.updateLimsTermStartDate(it) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("第 1 周周一日期（YYYY-MM-DD）") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SelectChip(
                    label = "UPSERT 增量合并",
                    selected = uiState.limsImportMode == DesktopTimetableImportMode.UPSERT,
                    activeColor = primary,
                    border = border,
                    surface = surface,
                    textColor = onSurface,
                    onClick = { controller.selectLimsImportMode(DesktopTimetableImportMode.UPSERT) },
                )
                SelectChip(
                    label = "REPLACE 替换实验课表",
                    selected = uiState.limsImportMode == DesktopTimetableImportMode.REPLACE_TIMETABLE,
                    activeColor = primary,
                    border = border,
                    surface = surface,
                    textColor = onSurface,
                    onClick = { controller.selectLimsImportMode(DesktopTimetableImportMode.REPLACE_TIMETABLE) },
                )
                Button(
                    onClick = { controller.importLimsToDesktopTimetable() },
                    enabled = !uiState.busy && uiState.importerAvailable && uiState.limsSessions.isNotEmpty(),
                ) {
                    Text("合并到桌面课表")
                }
            }
            uiState.lastLimsImportResult?.let { res ->
                Text(
                    "导入结果：${res.timetableName}（新增 ${res.addedEvents}、更新 ${res.updatedEvents}、跳过重复 ${res.skippedDuplicates}）",
                    style = MaterialTheme.typography.caption,
                    color = okColor,
                )
            }
        }

        if (uiState.limsSessions.isEmpty()) {
            Text("暂无实验课记录。请在「登录与会话管理」完成 LIMS 登录并刷新。", color = muted)
        } else {
            for (s in uiState.limsSessions) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(s.courseName, fontWeight = FontWeight.SemiBold)
                        Text(
                            "周${s.dayOfWeek} 第${s.beginPeriod}-${s.endPeriod}节 · 第${s.weekExpression}周 · 实验室 ${s.room} · 教师 ${s.teacher}",
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                        Text("${s.classCode} · ${s.department}", style = MaterialTheme.typography.caption, color = muted)
                    }
                    StatusPill(text = s.room.ifBlank { "实验室" }, color = primary)
                }
            }
        }
    }
}

@Composable
private fun ToolsAndWriteTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    surface: Color,
    border: Color,
    subtleBg: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    warnColor: Color,
    errorColor: Color,
    onRequestWrite: (PendingWriteAction) -> Unit,
) {
    var schedTitle by remember { mutableStateOf("") }
    var schedContent by remember { mutableStateOf("") }
    var schedTime by remember { mutableStateOf("2026-12-06 14:00:00") }
    var cartKeyword by remember { mutableStateOf("") }
    var selectionModeCode by remember { mutableStateOf("bx-b-b") }
    var customQxdm by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 风险协议门控卡片
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (uiState.writeConsentAccepted) okColor.copy(alpha = 0.07f) else warnColor.copy(alpha = 0.09f),
                    RoundedCornerShape(10.dp),
                )
                .border(1.dp, if (uiState.writeConsentAccepted) okColor else warnColor, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (uiState.writeConsentAccepted) "写操作风险协议已确认（仍需逐次弹窗二次确认）" else "写操作已锁定：需先确认风险协议",
                    fontWeight = FontWeight.Bold,
                    color = if (uiState.writeConsentAccepted) okColor else warnColor,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { controller.openOriginalEasWebPage() }) {
                        Text("打开原教务网页")
                    }
                    if (!uiState.writeConsentAccepted) {
                        Button(onClick = { controller.acceptWriteConsent() }) {
                            Text("同意风险协议并解锁")
                        }
                    } else {
                        OutlinedButton(onClick = { controller.revokeWriteConsent() }) {
                            Text("撤回确认")
                        }
                    }
                }
            }
            Text(uiState.writeConsentSummary, style = MaterialTheme.typography.caption, color = muted)
        }

        // 首页收藏与个人日程
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("首页收藏与个人日程 (Web EAS)", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
                Button(onClick = { controller.refreshToolsData() }, enabled = !uiState.busy) {
                    Text("刷新收藏与日程")
                }
            }

            // 收藏管理
            Text("我的首页收藏 (${uiState.favorites.size})：", fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = customQxdm,
                    onValueChange = { customQxdm = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("菜单权限代码 qxdm（如 1803）") },
                )
                Button(
                    onClick = { onRequestWrite(PendingWriteAction.PinFavorite(customQxdm.trim(), customQxdm.trim())) },
                    enabled = !uiState.busy && uiState.writeConsentAccepted && customQxdm.isNotBlank(),
                ) {
                    Text("添加收藏")
                }
            }
            for (fav in uiState.favorites) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${fav.name} (${fav.qxdm})")
                    OutlinedButton(
                        onClick = { onRequestWrite(PendingWriteAction.UnpinFavorite(fav.qxdm, fav.name)) },
                        enabled = !uiState.busy && uiState.writeConsentAccepted,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor),
                    ) {
                        Text("取消收藏")
                    }
                }
            }

            Divider(color = border)

            // 个人日程
            Text("个人自定义日程 (${uiState.personalSchedules.size})：", fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = schedTitle,
                    onValueChange = { schedTitle = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("日程标题") },
                )
                OutlinedTextField(
                    value = schedTime,
                    onValueChange = { schedTime = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("时间 (YYYY-MM-DD HH:mm:ss)") },
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = schedContent,
                    onValueChange = { schedContent = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("备注内容（可选）") },
                )
                Button(
                    onClick = {
                        onRequestWrite(
                            PendingWriteAction.AddSchedule(
                                itemTitle = schedTitle.trim(),
                                content = schedContent.trim(),
                                timeText = schedTime.trim(),
                                categoryCode = uiState.scheduleCategories.firstOrNull()?.code ?: "04",
                            ),
                        )
                    },
                    enabled = !uiState.busy && uiState.writeConsentAccepted && schedTitle.isNotBlank() && schedTime.isNotBlank(),
                ) {
                    Text("新增日程")
                }
            }
            for (item in uiState.personalSchedules) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, fontWeight = FontWeight.Medium)
                        Text("${item.timeText} ${item.content}", style = MaterialTheme.typography.caption, color = muted)
                    }
                    OutlinedButton(
                        onClick = { onRequestWrite(PendingWriteAction.DeleteSchedule(item)) },
                        enabled = !uiState.busy && uiState.writeConsentAccepted,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor),
                    ) {
                        Text("删除")
                    }
                }
            }
        }

        // 移动教务选课车（仅当 mjw 令牌就绪时可发起单次用户确认操作）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("移动教务选课与选课车 (mjw /app/Xsxk)", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
            Text(
                "仅支持单次用户主动确认提交（严禁任何自动刷课/轮询/抢课）。需先登录移动教务 mjw 且已同意写操作风险协议。",
                style = MaterialTheme.typography.caption,
                color = muted,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cartKeyword,
                    onValueChange = { cartKeyword = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("检索可选课程关键词") },
                )
                OutlinedTextField(
                    value = selectionModeCode,
                    onValueChange = { selectionModeCode = it },
                    modifier = Modifier.weight(0.6f),
                    singleLine = true,
                    label = { Text("选课方式代码") },
                )
                Button(
                    onClick = { controller.searchMobileSelectableCourses(cartKeyword, selectionModeCode) },
                    enabled = !uiState.busy && uiState.mobileLoggedIn,
                ) {
                    Text("查询可选")
                }
            }
            if (uiState.mobileEnrolledCourses.isNotEmpty()) {
                Text("当前已选课程（${uiState.mobileEnrolledCourses.size} 门）：", fontWeight = FontWeight.SemiBold)
                for (c in uiState.mobileEnrolledCourses.take(15)) {
                    Text(
                        "· ${c.courseCode} ${c.courseName} (${c.credits}学分 · ${c.teacher})",
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                }
            }
            for (course in uiState.mobileSelectableCourses.take(25)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${course.courseCode} ${course.courseName}", fontWeight = FontWeight.Medium)
                        Text(
                            "${course.credits}学分 · ${course.teacher} · ${course.schoolName}",
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                    }
                    Button(
                        onClick = { onRequestWrite(PendingWriteAction.AddToCart(course, selectionModeCode)) },
                        enabled = !uiState.busy && uiState.mobileLoggedIn && uiState.writeConsentAccepted,
                    ) {
                        Text("加入选课车")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .border(1.dp, color.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}

@Composable
private fun SelectChip(
    label: String,
    selected: Boolean,
    activeColor: Color,
    border: Color,
    surface: Color,
    textColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .background(if (selected) activeColor.copy(alpha = 0.15f) else surface, RoundedCornerShape(6.dp))
            .border(1.dp, if (selected) activeColor else border, RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.caption,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) activeColor else textColor,
        )
    }
}
