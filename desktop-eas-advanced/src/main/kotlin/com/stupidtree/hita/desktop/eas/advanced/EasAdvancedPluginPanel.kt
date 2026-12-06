package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import javax.swing.SwingUtilities

private sealed interface PendingWriteAction {
    val title: String
    val detail: String

    data class PinFavorite(val qxdm: String, val name: String) : PendingWriteAction {
        override val title: String get() = "确认添加到教务首页收藏？"
        override val detail: String get() = "将固定教务首页快捷入口「$name（$qxdm）」。"
    }

    data class UnpinFavorite(val qxdm: String, val name: String) : PendingWriteAction {
        override val title: String get() = "确认移除教务首页收藏？"
        override val detail: String get() = "将移除教务首页快捷入口「$name（$qxdm）」。"
    }

    data class AddSchedule(
        val itemTitle: String,
        val content: String,
        val timeText: String,
        val categoryCode: String,
    ) : PendingWriteAction {
        override val title: String get() = "确认新增教务个人日程？"
        override val detail: String get() = "将向教务系统添加个人日程：\n标题：$itemTitle\n时间：$timeText"
    }

    data class DeleteSchedule(val item: EasScheduleItem) : PendingWriteAction {
        override val title: String get() = "确认删除教务个人日程？"
        override val detail: String get() = "将从教务系统删除「${item.title}（${item.timeText}）」。"
    }

    data class AddToCart(val course: MobileSelectableCourse, val modeCode: String) : PendingWriteAction {
        override val title: String get() = "确认加入选课车？"
        override val detail: String get() =
            "将提交单次选课车加入请求：\n课程：${course.courseName}（${course.courseCode}）\n选课方式：$modeCode\n请核对无误后再确认；也可随时打开原教务网页完成操作。"
    }
}

/**
 * 「教务进阶与实验课表」桌面端交互式 Compose 面板（Porcelain 2.0 / Carbon Slate 2.0）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在未组合 UI 时提前解析 Compose Material 类。
 */
@Suppress("UNUSED_PARAMETER")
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

    val t = pluginUiTokens()
    val anyConnected = uiState.webLoggedIn || uiState.mobileLoggedIn || uiState.limsLoggedIn

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部粘性区域：38.dp 多鉴权状态栏 + SegmentedTabs + 学期筛选 + 2.dp 非抖动进度条
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.subtleSurface, RoundedCornerShape(10.dp))
                    .border(1.dp, t.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginBadge(
                        text = when {
                            uiState.webSessionExpired -> "网页过期"
                            uiState.webLoggedIn -> "网页已连"
                            else -> "网页未连"
                        },
                        tone = when {
                            uiState.webSessionExpired -> PluginBadgeTone.DANGER
                            uiState.webLoggedIn -> PluginBadgeTone.SUCCESS
                            else -> PluginBadgeTone.NEUTRAL
                        },
                        showDot = true,
                    )
                    PluginBadge(
                        text = if (uiState.mobileLoggedIn) "移动已连" else "移动未连",
                        tone = if (uiState.mobileLoggedIn) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                        showDot = true,
                    )
                    PluginBadge(
                        text = if (uiState.limsLoggedIn) "实验中心已连" else "实验中心未连",
                        tone = if (uiState.limsLoggedIn) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                        showDot = true,
                    )
                    val profileText = uiState.profile?.let { p ->
                        listOfNotNull(p.displayName, p.maskedStudentId, p.school, p.major).joinToString(" · ")
                    } ?: "考试座位 · 学分审计 · 校历 · 实验课表"
                    Text(
                        text = profileText,
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textSecondary,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (controller.webLoginAvailable && !uiState.webLoggedIn) {
                        PluginButton(
                            text = "弹窗登录教务",
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                            height = 28.dp,
                            onClick = { controller.openWebAutoLogin() },
                        )
                    }
                    PluginButton(
                        text = if (showAuthPanel) "收起会话管理" else "会话管理",
                        variant = if (anyConnected) PluginButtonVariant.OUTLINE else PluginButtonVariant.SUBTLE,
                        enabled = !uiState.busy,
                        height = 28.dp,
                        onClick = { showAuthPanel = !showAuthPanel },
                    )
                    if (uiState.sharedSessionAvailable) {
                        PluginButton(
                            text = "复用共享会话",
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                            onClick = { controller.connectFromSharedSession() },
                        )
                    }
                    PluginButton(
                        text = "原教务网页",
                        variant = PluginButtonVariant.GHOST,
                        enabled = !uiState.busy,
                        height = 28.dp,
                        onClick = { controller.openOriginalEasWebPage() },
                    )
                    if (anyConnected) {
                        PluginButton(
                            text = "退出",
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                            onClick = {
                                webCookieInput = ""
                                mobilePassInput = ""
                                limsCookieInput = ""
                                controller.logoutAllAndClear()
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginSegmentedTabs(
                    items = remember { EasAdvancedTab.entries.map { SegmentedTabItem(it, it.label) } },
                    selected = uiState.activeTab,
                    onSelect = { controller.selectTab(it) },
                )

                if (uiState.terms.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("学期", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                        for (term in uiState.terms) {
                            PluginChoiceChip(
                                label = term.displayName,
                                selected = uiState.selectedTerm?.termKey == term.termKey,
                                onClick = { controller.selectTerm(term.termKey) },
                            )
                        }
                    }
                }
            }

            PluginAsyncProgressLine(busy = uiState.busy)
            if (uiState.busy && uiState.busyMessage != null) {
                Text(uiState.busyMessage!!, fontSize = 11.sp, color = t.textMuted)
            }
            uiState.infoMessage?.let { PluginBanner(text = it, tone = PluginBadgeTone.INFO) }
            uiState.errorMessage?.let { PluginBanner(text = it, tone = PluginBadgeTone.DANGER) }
        }

        // 主体滚动区
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showAuthPanel) {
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
                    onClearSecrets = {
                        webCookieInput = ""
                        mobilePassInput = ""
                        limsCookieInput = ""
                    },
                )
            }

            when (uiState.activeTab) {
                EasAdvancedTab.EXAMS -> ExamsTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.CREDITS_PLAN -> CreditsAndPlanTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.CALENDAR_CATALOG -> CalendarAndCatalogTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.LIMS -> LimsTabContent(uiState = uiState, controller = controller)
                EasAdvancedTab.TOOLS_WRITE -> ToolsAndWriteTabContent(
                    uiState = uiState,
                    controller = controller,
                    onRequestWrite = { pendingWrite = it },
                )
            }
        }
    }

    pendingWrite?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingWrite = null },
            backgroundColor = t.card,
            contentColor = t.textPrimary,
            title = { Text(action.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(action.detail, fontSize = 13.sp, lineHeight = 19.sp, color = t.textPrimary)
                    Text(
                        text = uiState.writeConsentSummary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = t.textMuted,
                    )
                }
            },
            dismissButton = {
                Row(
                    modifier = Modifier.padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PluginButton(
                        text = "打开原教务网页",
                        variant = PluginButtonVariant.OUTLINE,
                        onClick = {
                            pendingWrite = null
                            controller.openOriginalEasWebPage()
                        },
                    )
                    PluginButton(
                        text = "取消",
                        variant = PluginButtonVariant.GHOST,
                        onClick = { pendingWrite = null },
                    )
                }
            },
            confirmButton = {
                Row(modifier = Modifier.padding(end = 8.dp, bottom = 8.dp)) {
                    PluginButton(
                        text = "确认提交",
                        variant = PluginButtonVariant.PRIMARY,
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
                    )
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
    onClearSecrets: () -> Unit,
) {
    val t = pluginUiTokens()
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "账号与会话管理",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
            )

            // 1. 网页教务通道
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "1. 网页教务（考试座位 · 学分审计 · 培养方案 · 校历 · 收藏日程）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in EasEndpointMode.entries) {
                        PluginChoiceChip(
                            label = mode.label,
                            selected = uiState.endpointMode == mode,
                            onClick = { controller.selectEndpointMode(mode) },
                        )
                    }
                }
                PluginTextField(
                    value = webCookieInput,
                    onValueChange = onWebCookieChange,
                    label = "手动粘贴网页教务 Cookie",
                    placeholder = "JSESSIONID=... 或 SESSION=...",
                    enabled = !uiState.busy,
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (controller.webLoginAvailable) {
                        PluginButton(
                            text = "弹窗登录网页教务",
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                            onClick = { controller.openWebAutoLogin() },
                        )
                    }
                    PluginButton(
                        text = "验证网页 Cookie",
                        variant = if (controller.webLoginAvailable) PluginButtonVariant.OUTLINE else PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy && webCookieInput.isNotBlank(),
                        onClick = {
                            val raw = webCookieInput
                            onClearSecrets()
                            controller.loginWebWithCookie(raw)
                        },
                    )
                    PluginButton(
                        text = "打开原教务网页",
                        variant = PluginButtonVariant.GHOST,
                        onClick = { controller.openOriginalEasWebPage() },
                    )
                }
            }

            // 2. 移动教务账号
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "2. 移动教务账号（可选：用于考试查询与选课车）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginTextField(
                        value = mobileUserInput,
                        onValueChange = onMobileUserChange,
                        label = "学号",
                        placeholder = "请输入学号",
                        modifier = Modifier.weight(1f),
                        enabled = !uiState.busy,
                        height = 36.dp,
                    )
                    PluginTextField(
                        value = mobilePassInput,
                        onValueChange = onMobilePassChange,
                        label = "统一认证密码",
                        placeholder = "请输入密码",
                        modifier = Modifier.weight(1f),
                        enabled = !uiState.busy,
                        height = 36.dp,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
                Row {
                    PluginButton(
                        text = "登录移动教务",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy && mobileUserInput.isNotBlank() && mobilePassInput.isNotBlank(),
                        onClick = {
                            val u = mobileUserInput
                            val p = mobilePassInput
                            onMobilePassChange("")
                            controller.loginMobileWithCredentials(u, p)
                        },
                    )
                }
            }

            // 3. 实验中心独立登录
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "3. 实验中心（独立会话）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (controller.webLoginAvailable) {
                        PluginButton(
                            text = "弹窗登录实验中心",
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                            onClick = { controller.openLimsAutoLogin() },
                        )
                    }
                    PluginButton(
                        text = "打开实验中心网页",
                        variant = PluginButtonVariant.OUTLINE,
                        onClick = { controller.openOriginalLimsWebPage() },
                    )
                }
                PluginTextField(
                    value = limsCookieInput,
                    onValueChange = onLimsCookieChange,
                    label = "手动粘贴实验中心 Cookie",
                    placeholder = "粘贴浏览器会话 Cookie",
                    enabled = !uiState.busy,
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row {
                    PluginButton(
                        text = "验证实验中心 Cookie",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && limsCookieInput.isNotBlank(),
                        onClick = {
                            val raw = limsCookieInput
                            onLimsCookieChange("")
                            controller.loginLimsWithCookie(raw)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExamsTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
) {
    val t = pluginUiTokens()
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("个人考试安排与座位号", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    Text(
                        text = "已同步 ${uiState.exams.size} 场考试至「今日日程」",
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textSecondary,
                    )
                }
                PluginButton(
                    text = "刷新考试安排",
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy,
                    onClick = { controller.refreshExams() },
                )
            }

            if (uiState.exams.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(t.subtleSurface, RoundedCornerShape(8.dp))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("暂无考试记录。请确保已连接网页教务或移动教务，并点击「刷新考试安排」。", fontSize = 13.sp, color = t.textSecondary)
                }
            } else {
                for (exam in uiState.exams) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(exam.courseName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                            val timeLine = listOfNotNull(
                                exam.examDate.takeIf { it.isNotBlank() },
                                exam.dayName.takeIf { it.isNotBlank() },
                                exam.weekNumber?.let { "第${it}周" },
                                exam.timeRange.takeIf { it.isNotBlank() },
                                exam.periodName.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            Text(
                                text = timeLine,
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textSecondary,
                            )
                            val placeLine = listOfNotNull(
                                exam.courseCode.takeIf { it.isNotBlank() },
                                exam.building.takeIf { it.isNotBlank() },
                                exam.classroom.takeIf { it.isNotBlank() },
                                exam.source.takeIf { it.isNotBlank() }?.let { "来源：$it" },
                            ).joinToString(" · ")
                            Text(
                                text = placeLine,
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textMuted,
                            )
                        }
                        PluginBadge(
                            text = if (exam.seatNumber.isNotBlank()) "座位 ${exam.seatNumber}" else "待排座",
                            tone = if (exam.seatNumber.isNotBlank()) PluginBadgeTone.INFO else PluginBadgeTone.SUCCESS,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditsAndPlanTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
) {
    val t = pluginUiTokens()
    var gradeInput by remember { mutableStateOf(uiState.profile?.grade.orEmpty()) }
    var versionInput by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 学分进度审计
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("学分进度审计", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    PluginButton(
                        text = "刷新学分进度",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.refreshCreditProgress() },
                    )
                }

                val cp = uiState.creditProgress
                if (cp == null) {
                    Text("尚未加载学分进度。连接网页教务后点击「刷新学分进度」。", fontSize = 13.sp, color = t.textSecondary)
                } else {
                    val s = cp.summary
                    val progress = if (s.requiredCredits > 0.0) {
                        (s.completedCredits / s.requiredCredits).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Text(
                        text = "总要求 ${s.requiredCredits} 学分（${s.requiredCourses} 门） · 已完成 ${s.completedCredits} 学分 · 未完成 ${s.remainingCredits} 学分" +
                            (s.officialGpa?.let { " · 学分绩 $it" } ?: "") +
                            (if (s.rank != null && s.cohortSize != null) " · 排名 ${s.rank}/${s.cohortSize}" else ""),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textPrimary,
                    )
                    LinearProgressIndicator(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = t.primary,
                        backgroundColor = t.subtleSurface,
                    )

                    if (cp.categories.isNotEmpty()) {
                        Text("学分类别要求", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                        for (cat in cp.categories) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("${cat.categoryName}（${cat.propertyName.ifBlank { "-" }}）", fontSize = 12.sp, color = t.textPrimary)
                                Text(
                                    text = "已修 ${cat.completedCredits} / 要求 ${cat.requiredCredits}（余 ${cat.remainingCredits}）",
                                    fontSize = 12.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = t.textSecondary,
                                )
                            }
                        }
                    }

                    if (cp.modules.isNotEmpty()) {
                        Text("培养方案模块课组（点击查看课程明细）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                        for (mod in cp.modules) {
                            val selected = uiState.selectedModuleId == mod.moduleId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) t.selectedSurface else t.subtleSurface, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (selected) t.primary.copy(alpha = 0.45f) else t.border, RoundedCornerShape(8.dp))
                                    .clickable { controller.selectCreditModule(mod) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = mod.moduleName,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) t.primary else t.textPrimary,
                                )
                                val (badgeText, badgeTone) = when (mod.passed) {
                                    true -> "已达标" to PluginBadgeTone.SUCCESS
                                    false -> "未达标" to PluginBadgeTone.WARNING
                                    null -> "${mod.completedCredits}/${mod.requiredCredits} 学分" to PluginBadgeTone.NEUTRAL
                                }
                                PluginBadge(text = badgeText, tone = badgeTone)
                            }
                        }
                    }

                    if (uiState.selectedModuleCourses.isNotEmpty()) {
                        Text(
                            text = "模块课程明细（${uiState.selectedModuleCourses.size} 门）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = t.textPrimary,
                        )
                        for (c in uiState.selectedModuleCourses.take(30)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${c.courseCode} ${c.courseName}（${c.credits}学分）",
                                    fontSize = 12.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = t.textPrimary,
                                )
                                PluginBadge(
                                    text = if (c.taken) "已修 ${c.score.ifBlank { "-" }}" else "未修",
                                    tone = if (c.taken) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 本研培养方案查询
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("本研培养方案浏览", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginTextField(
                        value = gradeInput,
                        onValueChange = { gradeInput = it },
                        label = "年级代码（可选）",
                        placeholder = "如 2026",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginTextField(
                        value = versionInput,
                        onValueChange = { versionInput = it },
                        label = "版本号（可选）",
                        placeholder = "留空默认当前",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "查询本科培养方案",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.loadCurriculumPlans(isPostgraduate = false, grade = gradeInput, version = versionInput) },
                    )
                    PluginButton(
                        text = "查询研究生培养方案",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = { controller.loadCurriculumPlans(isPostgraduate = true, grade = gradeInput, version = versionInput) },
                    )
                }

                if (uiState.plans.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (plan in uiState.plans.take(15)) {
                            PluginChoiceChip(
                                label = plan.planName,
                                selected = uiState.selectedPlan?.fah == plan.fah,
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
                            PluginChoiceChip(
                                label = "${g.groupName}（${g.requiredCredits}学分）",
                                selected = uiState.selectedPostgradGroupId == g.kzid,
                                onClick = { controller.selectPostgradGroup(g) },
                            )
                        }
                    }
                }

                if (uiState.planCourses.isNotEmpty()) {
                    Text(
                        text = "方案课程共 ${uiState.planCourses.size} 门",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textPrimary,
                    )
                    for (c in uiState.planCourses.take(40)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${c.courseCode} ${c.courseName}",
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                            Text(
                                text = "${c.credits}学分 · ${c.propertyName.ifBlank { c.categoryName }} · ${c.suggestedTerm.ifBlank { "-" }}",
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textSecondary,
                            )
                        }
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
) {
    val t = pluginUiTokens()
    var keyword by remember { mutableStateOf("") }
    var taskLevel by remember { mutableStateOf("1") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 校历
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("学期校历", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    PluginButton(
                        text = "加载本学期校历",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.loadAcademicCalendar() },
                    )
                }
                if (uiState.calendarMonths.isEmpty()) {
                    Text("点击「加载本学期校历」查看教学周次与节假日安排。", fontSize = 13.sp, color = t.textSecondary)
                } else {
                    for (m in uiState.calendarMonths) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "${m.monthName}（${m.startDate} ~ ${m.endDate}）",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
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
                                    fontSize = 12.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = if (notes.isNotEmpty()) t.warningText else t.textSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 全校课程库 / 全校课表任务 / 抽签结果
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("全校课程库 · 全校开课 · 抽签结果", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                PluginTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = "课程名称或代码关键词",
                    placeholder = "输入课程名或课程号检索",
                    height = 36.dp,
                    allowClear = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginButton(
                        text = "检索课程库",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.searchCatalogCourses(keyword) },
                    )
                    PluginButton(
                        text = "检索全校任务",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = { controller.searchSchoolTasks(keyword, taskLevel) },
                    )
                    PluginChoiceChip(
                        label = if (taskLevel == "1") "培养层次：本科" else "培养层次：研究生",
                        selected = true,
                        onClick = { taskLevel = if (taskLevel == "1") "2" else "1" },
                    )
                    PluginButton(
                        text = "查看抽签结果",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = { controller.loadLotteryResults() },
                    )
                }

                if (uiState.schoolTasks.isNotEmpty()) {
                    Text(
                        text = "全校教学任务（${uiState.schoolTasks.size}）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textPrimary,
                    )
                    for (task in uiState.schoolTasks.take(30)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "${task.courseCode} ${task.courseName} · ${task.teacher.ifBlank { "-" }}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                            Text(
                                text = listOfNotNull(
                                    task.scheduleText.takeIf { it.isNotBlank() },
                                    task.classroom.takeIf { it.isNotBlank() },
                                    if (task.capacity != null && task.enrolled != null) "已选 ${task.enrolled}/${task.capacity}" else null,
                                ).joinToString(" · "),
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textSecondary,
                            )
                        }
                    }
                }

                if (uiState.catalogCourses.isNotEmpty()) {
                    Text(
                        text = "全校课程库（${uiState.catalogCourses.size}）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textPrimary,
                    )
                    for (c in uiState.catalogCourses.take(30)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${c.courseCode} ${c.courseName}",
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                            Text(
                                text = "${c.credits}学分 · ${c.schoolName}",
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textSecondary,
                            )
                        }
                    }
                }

                if (uiState.lotteryResults.isNotEmpty()) {
                    Text(
                        text = "选课抽签结果（${uiState.lotteryResults.size}）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textPrimary,
                    )
                    for (l in uiState.lotteryResults.take(30)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${l.courseCode} ${l.courseName}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = t.textPrimary,
                                )
                                Text(
                                    text = "${l.teacher} · ${l.scheduleText} · ${l.place}",
                                    fontSize = 12.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = t.textSecondary,
                                )
                            }
                            PluginBadge(
                                text = "${l.status.ifBlank { "未知" }} (${l.enrolled ?: 0}/${l.capacity ?: 0})",
                                tone = PluginBadgeTone.INFO,
                            )
                        }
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
) {
    val t = pluginUiTokens()
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("实验中心课表", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    Text(
                        text = "自动过滤理论课与排考记录，仅保留实验排课",
                        fontSize = 12.sp,
                        color = t.textSecondary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "刷新实验课表",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.refreshLimsSchedule() },
                    )
                    PluginButton(
                        text = "打开实验中心网页",
                        variant = PluginButtonVariant.OUTLINE,
                        onClick = { controller.openOriginalLimsWebPage() },
                    )
                }
            }

            uiState.limsTerm?.let { term ->
                PluginBanner(
                    text = "当前实验学期：${term.termName}" +
                        (term.currentWeek?.let { " · 当前第 $it 周" } ?: "") +
                        " · 已过滤理论课 ${uiState.limsExcludedTheoryCount} 条、排考 ${uiState.limsExcludedExamCount} 条",
                    tone = PluginBadgeTone.SUCCESS,
                )
            }

            // 合并导入到桌面课表
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("合并导入到桌面课表", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                PluginTextField(
                    value = uiState.limsTermStartDateInput,
                    onValueChange = { controller.updateLimsTermStartDate(it) },
                    label = "第 1 周周一日期",
                    placeholder = "YYYY-MM-DD",
                    height = 36.dp,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginChoiceChip(
                        label = "增量合并",
                        selected = uiState.limsImportMode == DesktopTimetableImportMode.UPSERT,
                        onClick = { controller.selectLimsImportMode(DesktopTimetableImportMode.UPSERT) },
                    )
                    PluginChoiceChip(
                        label = "替换实验课表",
                        selected = uiState.limsImportMode == DesktopTimetableImportMode.REPLACE_TIMETABLE,
                        onClick = { controller.selectLimsImportMode(DesktopTimetableImportMode.REPLACE_TIMETABLE) },
                    )
                    PluginButton(
                        text = "合并到桌面课表",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy && uiState.importerAvailable && uiState.limsSessions.isNotEmpty(),
                        onClick = { controller.importLimsToDesktopTimetable() },
                    )
                }
                uiState.lastLimsImportResult?.let { res ->
                    PluginBanner(
                        text = "导入结果：${res.timetableName}（新增 ${res.addedEvents}、更新 ${res.updatedEvents}、跳过重复 ${res.skippedDuplicates}）",
                        tone = PluginBadgeTone.SUCCESS,
                    )
                }
            }

            if (uiState.limsSessions.isEmpty()) {
                Text("暂无实验课记录。请在顶部「会话管理」完成实验中心登录后刷新。", fontSize = 13.sp, color = t.textSecondary)
            } else {
                for (s in uiState.limsSessions) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s.courseName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                            Text(
                                text = "周${s.dayOfWeek} 第${s.beginPeriod}-${s.endPeriod}节 · 第${s.weekExpression}周 · 实验室 ${s.room} · 教师 ${s.teacher}",
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textSecondary,
                            )
                            Text(
                                text = "${s.classCode} · ${s.department}",
                                fontSize = 11.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textMuted,
                            )
                        }
                        PluginBadge(text = s.room.ifBlank { "实验室" }, tone = PluginBadgeTone.INFO)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolsAndWriteTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    onRequestWrite: (PendingWriteAction) -> Unit,
) {
    val t = pluginUiTokens()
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
                .clip(RoundedCornerShape(10.dp))
                .background(if (uiState.writeConsentAccepted) t.successBg else t.warningBg, RoundedCornerShape(10.dp))
                .border(
                    1.dp,
                    if (uiState.writeConsentAccepted) t.successDot.copy(alpha = 0.35f) else t.warningDot.copy(alpha = 0.4f),
                    RoundedCornerShape(10.dp),
                )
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
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (uiState.writeConsentAccepted) t.successText else t.warningText,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "打开原教务网页",
                        variant = PluginButtonVariant.OUTLINE,
                        onClick = { controller.openOriginalEasWebPage() },
                    )
                    if (!uiState.writeConsentAccepted) {
                        PluginButton(
                            text = "同意风险协议并解锁",
                            variant = PluginButtonVariant.PRIMARY,
                            onClick = { controller.acceptWriteConsent() },
                        )
                    } else {
                        PluginButton(
                            text = "撤回确认",
                            variant = PluginButtonVariant.OUTLINE,
                            onClick = { controller.revokeWriteConsent() },
                        )
                    }
                }
            }
            Text(uiState.writeConsentSummary, fontSize = 12.sp, color = t.textSecondary)
        }

        // 首页收藏与个人日程
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("首页收藏与个人日程", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    PluginButton(
                        text = "刷新收藏与日程",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.refreshToolsData() },
                    )
                }

                Text(
                    text = "我的首页收藏（${uiState.favorites.size}）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = t.textPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    PluginTextField(
                        value = customQxdm,
                        onValueChange = { customQxdm = it },
                        label = "快捷入口编号",
                        placeholder = "如 1803",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginButton(
                        text = "添加收藏",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && uiState.writeConsentAccepted && customQxdm.isNotBlank(),
                        height = 36.dp,
                        onClick = { onRequestWrite(PendingWriteAction.PinFavorite(customQxdm.trim(), customQxdm.trim())) },
                    )
                }
                for (fav in uiState.favorites) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${fav.name}（${fav.qxdm}）",
                            fontSize = 13.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = t.textPrimary,
                        )
                        PluginButton(
                            text = "取消收藏",
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy && uiState.writeConsentAccepted,
                            height = 28.dp,
                            onClick = { onRequestWrite(PendingWriteAction.UnpinFavorite(fav.qxdm, fav.name)) },
                        )
                    }
                }

                Divider(color = t.border)

                Text(
                    text = "个人自定义日程（${uiState.personalSchedules.size}）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = t.textPrimary,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginTextField(
                        value = schedTitle,
                        onValueChange = { schedTitle = it },
                        label = "日程标题",
                        placeholder = "请输入日程标题",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginTextField(
                        value = schedTime,
                        onValueChange = { schedTime = it },
                        label = "时间",
                        placeholder = "YYYY-MM-DD HH:mm:ss",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    PluginTextField(
                        value = schedContent,
                        onValueChange = { schedContent = it },
                        label = "备注内容（可选）",
                        placeholder = "补充地点或说明",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginButton(
                        text = "新增日程",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && uiState.writeConsentAccepted && schedTitle.isNotBlank() && schedTime.isNotBlank(),
                        height = 36.dp,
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
                    )
                }
                for (item in uiState.personalSchedules) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = "${item.timeText} ${item.content}",
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textSecondary,
                            )
                        }
                        PluginButton(
                            text = "删除",
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy && uiState.writeConsentAccepted,
                            height = 28.dp,
                            onClick = { onRequestWrite(PendingWriteAction.DeleteSchedule(item)) },
                        )
                    }
                }
            }
        }

        // 移动教务选课车
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("移动教务选课与选课车", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Text(
                    text = "仅支持单次用户主动确认提交（禁止自动刷课或轮询抢课）。需先登录移动教务并同意写操作风险协议。",
                    fontSize = 12.sp,
                    color = t.textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    PluginTextField(
                        value = cartKeyword,
                        onValueChange = { cartKeyword = it },
                        label = "检索可选课程关键词",
                        placeholder = "课程名称或代码",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginTextField(
                        value = selectionModeCode,
                        onValueChange = { selectionModeCode = it },
                        label = "选课方式代码",
                        placeholder = "如 bx-b-b",
                        modifier = Modifier.weight(0.55f),
                        height = 36.dp,
                    )
                    PluginButton(
                        text = "查询可选",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy && uiState.mobileLoggedIn,
                        height = 36.dp,
                        onClick = { controller.searchMobileSelectableCourses(cartKeyword, selectionModeCode) },
                    )
                }
                if (uiState.mobileEnrolledCourses.isNotEmpty()) {
                    Text(
                        text = "当前已选课程（${uiState.mobileEnrolledCourses.size} 门）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textPrimary,
                    )
                    for (c in uiState.mobileEnrolledCourses.take(15)) {
                        Text(
                            text = "· ${c.courseCode} ${c.courseName}（${c.credits}学分 · ${c.teacher}）",
                            fontSize = 12.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = t.textSecondary,
                        )
                    }
                }
                for (course in uiState.mobileSelectableCourses.take(25)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${course.courseCode} ${course.courseName}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                            Text(
                                text = "${course.credits}学分 · ${course.teacher} · ${course.schoolName}",
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textSecondary,
                            )
                        }
                        PluginButton(
                            text = "加入选课车",
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !uiState.busy && uiState.mobileLoggedIn && uiState.writeConsentAccepted,
                            height = 28.dp,
                            onClick = { onRequestWrite(PendingWriteAction.AddToCart(course, selectionModeCode)) },
                        )
                    }
                }
            }
        }
    }
}
