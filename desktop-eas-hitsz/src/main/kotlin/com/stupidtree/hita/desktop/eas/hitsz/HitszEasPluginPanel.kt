package com.stupidtree.hita.desktop.eas.hitsz

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import javax.swing.SwingUtilities

/**
 * 深圳教务桌面端插件交互式 Compose 面板（Porcelain 2.0 / Carbon Slate 2.0）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在未进入 UI 组合时提前解析 Material/Foundation 类。
 */
@Composable
internal fun HitszEasPluginPanel(
    controller: HitszEasController,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var revealPassword by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var revealCookie by remember { mutableStateOf(false) }
    var showManualCookie by remember(controller) { mutableStateOf(false) }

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
    val connected = uiState.loggedIn && !uiState.sessionExpired
    val hasPreview = (uiState.preview?.totalEventCount ?: 0) > 0

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部粘性区域：38.dp 连接状态条 + 3 步流程指示 + 2.dp 非抖动进度条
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val (badgeLabel, badgeTone) = when {
                        uiState.sessionExpired -> "会话已过期" to PluginBadgeTone.DANGER
                        uiState.loggedIn -> "已连接" to PluginBadgeTone.SUCCESS
                        else -> "未登录" to PluginBadgeTone.NEUTRAL
                    }
                    PluginBadge(text = badgeLabel, tone = badgeTone, showDot = true)
                    val summaryText = if (connected) {
                        val profile = uiState.profile
                        listOfNotNull(
                            profile?.displayName ?: "深圳教务学生",
                            profile?.maskedStudentId,
                            profile?.school,
                            profile?.major,
                            profile?.grade?.takeIf { it.isNotBlank() }?.let { "${it}级" },
                        ).joinToString(" · ")
                    } else {
                        "登录一次，自动同步至「成绩」与「空教室」"
                    }
                    Text(
                        text = summaryText,
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textSecondary,
                    )
                }

                if (connected) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!uiState.usingMobileToken) {
                            PluginButton(
                                text = "切换学号登录",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                                height = 28.dp,
                                onClick = {
                                    cookieInput = ""
                                    controller.switchToCredentialLogin()
                                },
                            )
                        }
                        PluginButton(
                            text = "刷新状态 / 学期",
                            variant = if (uiState.terms.isEmpty()) PluginButtonVariant.PRIMARY else PluginButtonVariant.OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                            onClick = { controller.refreshSessionAndTerms() },
                        )
                        PluginButton(
                            text = "退出",
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                            onClick = {
                                cookieInput = ""
                                controller.logoutAndClearCredentials()
                            },
                        )
                    }
                }
            }

            StepProgressionStrip(
                step1Done = connected,
                step2Done = hasPreview,
                step3Done = uiState.lastImportResult != null,
            )

            PluginAsyncProgressLine(busy = uiState.busy)
            if (uiState.busy && uiState.busyMessage != null) {
                Text(
                    text = uiState.busyMessage!!,
                    fontSize = 11.sp,
                    color = t.textMuted,
                )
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
            if (!connected) {
                PluginCard(padding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "1. 深圳统一身份认证",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        Text(
                            text = "推荐直接用学号和统一身份认证密码登录移动教务接口（密码仅本次鉴权使用，绝不落盘）。",
                            fontSize = 12.sp,
                            color = t.textSecondary,
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PluginTextField(
                                value = usernameInput,
                                onValueChange = { usernameInput = it },
                                label = "学号",
                                placeholder = "请输入学号",
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.busy,
                                height = 36.dp,
                            )
                            PluginTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                label = "统一身份认证密码",
                                placeholder = "请输入密码",
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.busy,
                                height = 36.dp,
                                visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PluginButton(
                                text = "登录深圳教务",
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank(),
                                onClick = {
                                    val user = usernameInput
                                    val pass = passwordInput
                                    passwordInput = ""
                                    controller.loginWithCredentials(user, pass)
                                },
                            )
                            PluginButton(
                                text = if (revealPassword) "隐藏密码" else "显示密码",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                                onClick = { revealPassword = !revealPassword },
                            )
                            if (uiState.sharedSessionAvailable) {
                                PluginButton(
                                    text = "复用已登录会话",
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    onClick = { controller.connectFromSharedSession() },
                                )
                            }
                            if (controller.embeddedLoginAvailable) {
                                PluginButton(
                                    text = "网页弹窗登录",
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    onClick = { controller.openEmbeddedLogin() },
                                )
                            }
                            PluginButton(
                                text = if (showManualCookie) "收起网页通道/Cookie" else "网页通道 / Cookie",
                                variant = PluginButtonVariant.GHOST,
                                enabled = !uiState.busy,
                                onClick = { showManualCookie = !showManualCookie },
                            )
                        }

                        if (showManualCookie) {
                            Divider(color = t.border)
                            Text(
                                text = "校内/校外网页通道与移动教务不同，如需通过浏览器登录请在此切换入口：",
                                fontSize = 12.sp,
                                color = t.textMuted,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (mode in HitszEasEndpointMode.entries) {
                                    PluginFilterChip(
                                        text = mode.label,
                                        selected = uiState.endpointMode == mode,
                                        enabled = !uiState.busy,
                                        onClick = { controller.selectEndpointMode(mode) },
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PluginButton(
                                    text = "在浏览器打开统一身份认证",
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    onClick = { controller.openBrowserLogin() },
                                )
                                PluginButton(
                                    text = "复制登录链接",
                                    variant = PluginButtonVariant.GHOST,
                                    enabled = !uiState.busy,
                                    onClick = { controller.copyLoginUrl() },
                                )
                            }
                            PluginTextField(
                                value = cookieInput,
                                onValueChange = { cookieInput = it },
                                label = "粘贴浏览器教务 Cookie",
                                placeholder = "JSESSIONID=...; route=... 或 SESSION=...",
                                enabled = !uiState.busy,
                                height = 36.dp,
                                visualTransformation = if (revealCookie) VisualTransformation.None else PasswordVisualTransformation(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PluginButton(
                                    text = "验证并保存会话",
                                    variant = PluginButtonVariant.PRIMARY,
                                    enabled = !uiState.busy && cookieInput.isNotBlank(),
                                    onClick = {
                                        val submitted = cookieInput
                                        controller.loginWithCookie(submitted)
                                        cookieInput = ""
                                    },
                                )
                                PluginButton(
                                    text = if (revealCookie) "隐藏输入" else "显示输入",
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    onClick = { revealCookie = !revealCookie },
                                )
                                if (uiState.loggedIn) {
                                    PluginButton(
                                        text = "退出并清除凭据",
                                        variant = PluginButtonVariant.DANGER_OUTLINE,
                                        enabled = !uiState.busy,
                                        onClick = {
                                            cookieInput = ""
                                            passwordInput = ""
                                            controller.logoutAndClearCredentials()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                if (!uiState.usingMobileToken) {
                    PluginBanner(
                        text = "当前为网页会话；若无法刷新学期列表，请点击顶部「切换学号登录」使用移动教务直连接口。",
                        tone = PluginBadgeTone.WARNING,
                    )
                }

                // Step 2：学期选择与课表预览（Chip 网格代替堆叠长列表）
                PluginCard(padding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "2. 学期选择与课表预览",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )

                        if (uiState.terms.isEmpty()) {
                            Text(
                                text = "尚未拉取学期列表，请点击顶部「刷新状态 / 学期」。",
                                fontSize = 13.sp,
                                color = t.textSecondary,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("选择目标学期", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textSecondary)
                                val visibleTerms = uiState.terms.take(8)
                                for (rowTerms in visibleTerms.chunked(2)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        for (term in rowTerms) {
                                            val selected = uiState.selectedTerm?.termKey == term.termKey
                                            TermChoiceChip(
                                                label = term.displayName,
                                                selected = selected,
                                                enabled = !uiState.busy,
                                                badge = if (term.isCurrent) "当前" else null,
                                                modifier = Modifier.weight(1f),
                                                onClick = { controller.selectTerm(term) },
                                            )
                                        }
                                        if (rowTerms.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PluginTextField(
                                    value = uiState.termStartDateInput,
                                    onValueChange = { controller.updateTermStartDateInput(it) },
                                    label = "第一周周一日期",
                                    placeholder = "YYYY-MM-DD",
                                    modifier = Modifier.weight(1f),
                                    enabled = !uiState.busy,
                                    height = 36.dp,
                                )
                                PluginButton(
                                    text = "拉取课表预览",
                                    variant = PluginButtonVariant.PRIMARY,
                                    enabled = !uiState.busy && uiState.selectedTerm != null,
                                    height = 36.dp,
                                    onClick = { controller.fetchTimetablePreview() },
                                )
                            }
                        }

                        uiState.preview?.let { preview ->
                            Divider(color = t.border)
                            Text(
                                text = "预览摘要：${preview.term.displayName} · ${preview.uniqueCourseCount} 门课 · " +
                                    "共 ${preview.totalEventCount} 节排课 · 第 ${preview.minWeek}-${preview.maxWeek} 周 · " +
                                    "起始周一 ${preview.termStartDate}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                            if (preview.courses.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (course in preview.courses.take(12)) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                                .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = if (course.code.isNotBlank()) "${course.name}（${course.code}）" else course.name,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                style = TextStyle(fontFeatureSettings = "tnum"),
                                                color = t.textPrimary,
                                            )
                                            val meta = listOfNotNull(
                                                course.scheduleText,
                                                course.classroom?.takeIf { it.isNotBlank() },
                                                course.teacher?.takeIf { it.isNotBlank() },
                                            ).joinToString(" · ")
                                            Text(
                                                text = meta,
                                                fontSize = 12.sp,
                                                style = TextStyle(fontFeatureSettings = "tnum"),
                                                color = t.textSecondary,
                                            )
                                        }
                                    }
                                    if (preview.courses.size > 12) {
                                        Text(
                                            text = "… 还有 ${preview.courses.size - 12} 条课程排课记录将在导入时一并写入",
                                            fontSize = 11.sp,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                            color = t.textMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 3：一键导入到桌面课表
                uiState.preview?.takeIf { it.totalEventCount > 0 }?.let { preview ->
                    PluginCard(padding = 16.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "3. 一键导入到桌面课表",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = t.textPrimary,
                            )
                            Text(
                                text = if (uiState.importerAvailable) {
                                    "导入后将自动写入本地课表并同步刷新「学期课表」与「今日日程」。"
                                } else {
                                    "当前暂未就绪本地课表导入服务，暂无法写入课表。"
                                },
                                fontSize = 12.sp,
                                color = if (uiState.importerAvailable) t.textSecondary else t.dangerText,
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val modes = listOf(
                                    DesktopTimetableImportMode.UPSERT to "增量合并（保留手工日程）",
                                    DesktopTimetableImportMode.REPLACE_TIMETABLE to "替换本学期课表",
                                )
                                for ((mode, label) in modes) {
                                    PluginFilterChip(
                                        text = label,
                                        selected = uiState.importMode == mode,
                                        enabled = !uiState.busy,
                                        onClick = { controller.selectImportMode(mode) },
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PluginButton(
                                    text = "导入到桌面课表（${preview.totalEventCount} 节）",
                                    variant = PluginButtonVariant.PRIMARY,
                                    enabled = !uiState.busy && uiState.importerAvailable,
                                    onClick = { controller.importCurrentTimetable() },
                                )
                            }

                            uiState.lastImportResult?.let { result ->
                                PluginBanner(
                                    text = "最近导入：《${result.timetableName}》 新增 ${result.addedEvents} · 更新 ${result.updatedEvents} · 跳过重复 ${result.skippedDuplicates}",
                                    tone = PluginBadgeTone.SUCCESS,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepProgressionStrip(
    step1Done: Boolean,
    step2Done: Boolean,
    step3Done: Boolean,
) {
    val t = pluginUiTokens()
    val steps = listOf(
        Triple("1", "教务连接", step1Done to true),
        Triple("2", "学期与预览", step2Done to step1Done),
        Triple("3", "导入课表", step3Done to step2Done),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { idx, (num, title, flags) ->
            val (done, active) = flags
            val bg = when {
                done -> t.successBg
                active -> t.selectedSurface
                else -> t.subtleSurface
            }
            val border = when {
                done -> t.successDot.copy(alpha = 0.35f)
                active -> t.primary.copy(alpha = 0.35f)
                else -> t.border
            }
            val fg = when {
                done -> t.successText
                active -> t.primary
                else -> t.textMuted
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg, RoundedCornerShape(8.dp))
                    .border(1.dp, border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .background(fg.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (done) "✓" else num,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = fg,
                    )
                }
                Text(
                    text = title,
                    fontSize = 12.sp,
                    fontWeight = if (active || done) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
            if (idx < steps.lastIndex) {
                Text("→", fontSize = 12.sp, color = t.textMuted)
            }
        }
    }
}

@Composable
private fun TermChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    badge: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> t.selectedSurface
        hovered && enabled -> t.hoverSurface
        else -> t.card
    }
    val border = if (selected) t.primary.copy(alpha = 0.45f) else t.border
    val fg = when {
        !enabled -> t.textMuted
        selected -> t.primary
        else -> t.textPrimary
    }
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .then(
                if (enabled) {
                    Modifier.hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = tnumTextStyle(
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(t.successBg, RoundedCornerShape(999.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    text = badge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.successText,
                )
            }
        }
    }
}
