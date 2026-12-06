package com.stupidtree.hita.desktop.score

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import javax.swing.SwingUtilities

/**
 * 桌面端成绩查询与 GPA 分析交互面板（Porcelain 2.0 / Carbon Slate 2.0）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在不组合 UI 时提前解析 Compose Material 类。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ScorePluginPanel(
    controller: ScoreController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var revealPassword by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var revealCookie by remember { mutableStateOf(false) }
    var showConnectionForm by remember { mutableStateOf(false) }
    var showManualCookie by remember(controller) { mutableStateOf(false) }
    var showJsonImportBox by remember { mutableStateOf(false) }
    var jsonFixtureInput by remember { mutableStateOf("") }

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
    val palette = remember(t.isLight) { ScoreVisualPalette.forTheme(t.isLight) }
    val connected = uiState.loggedIn && !uiState.sessionExpired

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. 粘性顶部状态与操作栏（已连接折叠为 38.dp 栏）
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
                        val (badgeText, badgeTone) = when {
                            uiState.sessionExpired -> "会话已过期" to PluginBadgeTone.DANGER
                            uiState.loggedIn -> "教务已连接" to PluginBadgeTone.SUCCESS
                            uiState.scoresByTerm.isNotEmpty() -> "离线视图" to PluginBadgeTone.INFO
                            else -> "未连接" to PluginBadgeTone.NEUTRAL
                        }
                        PluginBadge(text = badgeText, tone = badgeTone, showDot = true)
                        val profileSummary = uiState.profile?.let { p ->
                            listOfNotNull(p.displayName, p.maskedStudentId, p.school).joinToString(" · ")
                        }
                        Text(
                            text = profileSummary ?: (uiState.dataSourceLabel?.let { "数据源：$it" } ?: "本地离线存储"),
                            fontSize = 12.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = t.textSecondary,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (connected) {
                            PluginButton(
                                text = "刷新成绩",
                                onClick = { controller.refreshScores() },
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !uiState.busy,
                                height = 28.dp,
                            )
                            PluginButton(
                                text = if (showConnectionForm) "收起详情" else "会话详情",
                                onClick = { showConnectionForm = !showConnectionForm },
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                                height = 28.dp,
                            )
                            PluginButton(
                                text = "退出",
                                onClick = {
                                    cookieInput = ""
                                    showConnectionForm = false
                                    controller.logoutAndClearCredentials()
                                },
                                variant = PluginButtonVariant.DANGER_OUTLINE,
                                enabled = !uiState.busy,
                                height = 28.dp,
                            )
                        } else {
                            PluginButton(
                                text = if (showConnectionForm) "收起登录" else "学号登录",
                                onClick = { showConnectionForm = !showConnectionForm },
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !uiState.busy,
                                height = 28.dp,
                            )
                            if (uiState.sharedSessionAvailable) {
                                PluginButton(
                                    text = "复用教务会话",
                                    onClick = { controller.connectFromSharedSession() },
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    height = 28.dp,
                                )
                            }
                            if (controller.webLoginAvailable) {
                                PluginButton(
                                    text = "网页弹窗登录",
                                    onClick = { controller.openAutoLogin() },
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    height = 28.dp,
                                )
                            }
                            PluginButton(
                                text = "示例数据",
                                onClick = { controller.loadDemoDataset() },
                                variant = PluginButtonVariant.SUBTLE,
                                enabled = !uiState.busy,
                                height = 28.dp,
                            )
                            PluginButton(
                                text = if (showJsonImportBox) "关闭导入" else "导入 JSON",
                                onClick = { showJsonImportBox = !showJsonImportBox },
                                variant = PluginButtonVariant.GHOST,
                                enabled = !uiState.busy,
                                height = 28.dp,
                            )
                            if (uiState.loggedIn || uiState.scoresByTerm.isNotEmpty()) {
                                PluginButton(
                                    text = "清除数据",
                                    onClick = {
                                        cookieInput = ""
                                        controller.logoutAndClearCredentials()
                                    },
                                    variant = PluginButtonVariant.DANGER_OUTLINE,
                                    enabled = !uiState.busy,
                                    height = 28.dp,
                                )
                            }
                        }
                    }
                }

                // 展开的会话详情（已连接时）
                if (connected && showConnectionForm) {
                    PluginCard(padding = 12.dp) {
                        val profile = uiState.profile
                        Text(
                            text = buildString {
                                append("账号：")
                                append(profile?.displayName ?: "深圳教务学生")
                                profile?.maskedStudentId?.let { append("（$it）") }
                                profile?.studentType?.let { append(" · $it") }
                                profile?.school?.let { append(" · $it") }
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = t.textPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "连接通道：${uiState.connectedBaseUrl ?: uiState.endpointMode.baseUrl}" +
                                (uiState.verifiedAtText?.let { " · 上次校验：$it" } ?: ""),
                            fontSize = 12.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = t.textMuted,
                        )
                    }
                }

                // 展开的登录面板（未连接且无数据时默认展开，或手动展开）
                if (!connected && (showConnectionForm || uiState.scoresByTerm.isEmpty())) {
                    PluginCard(padding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "使用学号与统一身份认证密码登录移动教务接口（自动同步深圳教务、成绩与空教室；密码绝不落盘）。",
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
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PluginButton(
                                    text = "登录并同步成绩",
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
                                PluginButton(
                                    text = if (showManualCookie) "收起网页通道/Cookie" else "网页通道 / Cookie",
                                    variant = PluginButtonVariant.GHOST,
                                    enabled = !uiState.busy,
                                    onClick = { showManualCookie = !showManualCookie },
                                )
                            }
                            if (showManualCookie) {
                                Divider(color = t.border)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (mode in ScoreEndpointMode.entries) {
                                        PluginChoiceChip(
                                            label = mode.label,
                                            selected = uiState.endpointMode == mode,
                                            enabled = !uiState.busy,
                                            onClick = { controller.selectEndpointMode(mode) },
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PluginButton(
                                        text = "浏览器打开统一身份认证",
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
                                    placeholder = "JSESSIONID=... 或 SESSION=...",
                                    enabled = !uiState.busy,
                                    height = 36.dp,
                                    visualTransformation = if (revealCookie) VisualTransformation.None else PasswordVisualTransformation(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PluginButton(
                                        text = "验证并同步成绩",
                                        variant = PluginButtonVariant.PRIMARY,
                                        enabled = !uiState.busy && cookieInput.isNotBlank(),
                                        onClick = {
                                            val submitted = cookieInput
                                            controller.loginWithCookie(submitted)
                                            cookieInput = ""
                                            showConnectionForm = false
                                        },
                                    )
                                    PluginButton(
                                        text = if (revealCookie) "隐藏 Cookie" else "显示 Cookie",
                                        variant = PluginButtonVariant.OUTLINE,
                                        enabled = !uiState.busy,
                                        onClick = { revealCookie = !revealCookie },
                                    )
                                }
                            }
                        }
                    }
                }

                if (showJsonImportBox) {
                    PluginCard(padding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "粘贴脱敏成绩 JSON 数组或 {terms, scores, officialSummary} 对象（仅本地解析，不上传网络）：",
                                fontSize = 12.sp,
                                color = t.textSecondary,
                            )
                            PluginTextField(
                                value = jsonFixtureInput,
                                onValueChange = { jsonFixtureInput = it },
                                label = "脱敏成绩 JSON 夹具",
                                placeholder = "[{...}] 或 {\"terms\": ..., \"scores\": ...}",
                                singleLine = false,
                                enabled = !uiState.busy,
                                height = 84.dp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PluginButton(
                                    text = "解析并导入",
                                    variant = PluginButtonVariant.PRIMARY,
                                    enabled = !uiState.busy && jsonFixtureInput.isNotBlank(),
                                    onClick = {
                                        controller.importJsonFixture(jsonFixtureInput)
                                        showJsonImportBox = false
                                    },
                                )
                                PluginButton(
                                    text = "清空",
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                    onClick = { jsonFixtureInput = "" },
                                )
                            }
                        }
                    }
                }

                // 2. 粘性筛选工具栏（分段页签 + 搜索框 + 导出）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginSegmentedTabs(
                            items = remember { ScoreQueryType.entries.map { SegmentedTabItem(it, it.label) } },
                            selected = uiState.queryType,
                            onSelect = { if (!uiState.busy) controller.selectQueryType(it) },
                        )
                        PluginTextField(
                            value = uiState.searchQuery,
                            onValueChange = { controller.updateSearchQuery(it) },
                            placeholder = "搜索课程名、代码、类别或学期…",
                            modifier = Modifier.width(280.dp),
                            height = 34.dp,
                            allowClear = true,
                        )
                    }

                    if (uiState.visibleCourses.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PluginButton(
                                text = "导出 Markdown",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                                onClick = { controller.exportMarkdownReport() },
                            )
                            PluginButton(
                                text = "导出 CSV",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                                onClick = { controller.exportCsvReport() },
                            )
                        }
                    }
                }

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

            // 3. 主滚动区：GPA 总览 Hero + 学期/性质/排序条 + 课程成绩明细
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScoreHeroSummaryCard(
                    uiState = uiState,
                    palette = palette,
                    onResetExcluded = { controller.resetExcludedCourses() },
                )

                // 学期 + 性质 + 排序筛选条
                PluginCard(padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("学期", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                            PluginChoiceChip(
                                label = "全部学期",
                                selected = uiState.selectedTermKey == ScoreAnalytics.ALL_TERMS_KEY,
                                enabled = !uiState.busy,
                                onClick = { controller.selectTerm(ScoreAnalytics.ALL_TERMS_KEY) },
                            )
                            for (term in uiState.terms) {
                                val suffix = if (term.isCurrent) " · 当前" else ""
                                PluginChoiceChip(
                                    label = "${term.displayName}$suffix",
                                    selected = uiState.selectedTermKey == term.termKey,
                                    enabled = !uiState.busy,
                                    onClick = { controller.selectTerm(term.termKey) },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("性质", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                            for (prop in CoursePropertyFilter.entries) {
                                PluginChoiceChip(
                                    label = prop.label,
                                    selected = uiState.propertyFilter == prop,
                                    onClick = { controller.selectPropertyFilter(prop) },
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("排序", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                            for (sort in ScoreSortOption.entries) {
                                PluginChoiceChip(
                                    label = sort.label,
                                    selected = uiState.sortOption == sort,
                                    onClick = { controller.selectSortOption(sort) },
                                )
                            }
                        }
                    }
                }

                // 课程成绩明细列表
                PluginCard(padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "课程成绩明细（${uiState.visibleCourses.size} 门）",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                            Text(
                                text = "点击课程查看明细 · 点击左侧开关试算模拟 GPA",
                                fontSize = 11.sp,
                                color = t.textMuted,
                            )
                        }

                        if (uiState.visibleCourses.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (uiState.scoresByTerm.isEmpty()) {
                                        "暂无成绩数据。可连接深圳教务同步，或点击上方「示例数据」立即体验。"
                                    } else {
                                        "当前筛选条件下没有匹配的课程成绩。"
                                    },
                                    fontSize = 13.sp,
                                    color = t.textSecondary,
                                )
                            }
                        } else {
                            for (item in uiState.visibleCourses) {
                                val isExcluded = item.course.id in uiState.excludedCourseIds
                                CourseScoreRow(
                                    item = item,
                                    excluded = isExcluded,
                                    palette = palette,
                                    onToggleExclude = { controller.toggleCourseExcluded(item.course.id) },
                                    onClick = { controller.selectCourseDetail(item) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 单科成绩明细浮层弹窗
        uiState.selectedCourseDetail?.let { detail ->
            CourseScoreDetailOverlay(
                item = detail,
                palette = palette,
                onDismiss = { controller.selectCourseDetail(null) },
            )
        }
    }
}

@Composable
private fun ScoreHeroSummaryCard(
    uiState: ScoreUiState,
    palette: ScoreVisualPalette,
    onResetExcluded: () -> Unit,
) {
    val t = pluginUiTokens()
    val summary = uiState.summary
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "学业总览 · ${uiState.activeTermLabel}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textPrimary,
                    )
                    uiState.officialSummary?.takeIf { it.hasContent }?.let { official ->
                        val rankText = official.formattedRank()?.let { " · 专业排名 $it" }.orEmpty()
                        Text(
                            text = "教务官方学分绩：${official.gpa.ifBlank { "-" }}$rankText",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = t.primary,
                        )
                    }
                }
                if (summary.excludedCourseCount > 0) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginBadge(
                            text = "模拟 GPA：已排除 ${summary.excludedCourseCount} 门",
                            tone = PluginBadgeTone.WARNING,
                        )
                        PluginButton(
                            text = "恢复全部",
                            variant = PluginButtonVariant.OUTLINE,
                            onClick = onResetExcluded,
                            height = 28.dp,
                        )
                    }
                }
            }

            // 5 项核心 KPI 指标卡片（全部启用 tnum 等宽数字）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "4.0 GPA",
                    value = ScoreAnalytics.formatDecimal(summary.gpa40),
                    subtitle = "计入 ${summary.gpaCourseCount} 门",
                    accent = palette.excellent,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "4.3 GPA",
                    value = ScoreAnalytics.formatDecimal(summary.gpa43),
                    subtitle = "学分权重 ${ScoreAnalytics.formatCredits(summary.gpaCredits)}",
                    accent = palette.good,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "加权平均分",
                    value = ScoreAnalytics.formatDecimal(summary.weightedAverage),
                    subtitle = "百分制折算",
                    accent = t.primary,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "已修 / 总学分",
                    value = "${ScoreAnalytics.formatCredits(summary.earnedCredits)} / ${ScoreAnalytics.formatCredits(summary.totalCredits)}",
                    subtitle = "含 P/通过学分",
                    accent = t.textPrimary,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "通过门数",
                    value = "${summary.passedCount} / ${summary.activeCourseCount}",
                    subtitle = "不及格 ${summary.failedCount} · 免计 ${summary.exemptCount}",
                    accent = if (summary.failedCount > 0) palette.fail else palette.excellent,
                )
            }

            // 成绩分段分布条
            if (summary.activeCourseCount > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(t.subtleSurface, RoundedCornerShape(4.dp)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (band in ScoreBand.entries) {
                            val count = summary.gradeDistribution[band] ?: 0
                            if (count > 0) {
                                Box(
                                    modifier = Modifier
                                        .weight(count.toFloat())
                                        .fillMaxSize()
                                        .background(palette.colorFor(band), RoundedCornerShape(3.dp)),
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for (band in ScoreBand.entries) {
                            val count = summary.gradeDistribution[band] ?: 0
                            if (count > 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(palette.colorFor(band), RoundedCornerShape(4.dp)),
                                    )
                                    Text(
                                        text = "${band.label}: $count",
                                        fontSize = 11.sp,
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
    }
}

@Composable
private fun KpiMetricTile(
    modifier: Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = t.textSecondary,
        )
        Text(
            text = value,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            color = accent,
        )
        Text(
            text = subtitle,
            fontSize = 11.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            color = t.textMuted,
        )
    }
}

@Composable
private fun CourseScoreRow(
    item: EvaluatedCourseScore,
    excluded: Boolean,
    palette: ScoreVisualPalette,
    onToggleExclude: () -> Unit,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val c = item.course
    val bandColor = palette.colorFor(item.band)
    val rowAlpha = if (excluded) 0.45f else 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(t.subtleSurface.copy(alpha = if (excluded) 0.45f else 0.7f), RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 模拟 GPA 计入/排除开关
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (excluded) t.hoverSurface else bandColor.copy(alpha = 0.14f),
                    RoundedCornerShape(6.dp),
                )
                .clickable { onToggleExclude() }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = if (excluded) "已排除" else "计入",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (excluded) t.textMuted else bandColor,
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = c.courseName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary.copy(alpha = rowAlpha),
                    textDecoration = if (excluded) TextDecoration.LineThrough else TextDecoration.None,
                )
                if (c.courseProperty.isNotBlank()) {
                    PluginBadge(text = c.courseProperty, tone = PluginBadgeTone.INFO)
                }
                if (item.isRetakeOrResit) {
                    PluginBadge(text = c.examNature, tone = PluginBadgeTone.WARNING)
                }
                if (item.isDeferred) {
                    PluginBadge(text = "缓考/待定", tone = PluginBadgeTone.NEUTRAL)
                }
            }
            val meta = listOfNotNull(
                c.courseCode.takeIf { it.isNotBlank() },
                "${ScoreAnalytics.formatCredits(c.credits)} 学分",
                c.termName.takeIf { it.isNotBlank() },
                c.assessMethod.takeIf { it.isNotBlank() },
                c.courseCategory.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            Text(
                text = meta,
                fontSize = 12.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                color = t.textMuted.copy(alpha = rowAlpha),
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(bandColor.copy(alpha = 0.14f * rowAlpha), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = item.displayScore,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = bandColor.copy(alpha = rowAlpha),
                )
            }
            Text(
                text = if (item.countsInGpa) {
                    "GPA ${ScoreAnalytics.formatDecimal(item.gpa40)}"
                } else if (c.credits <= 0.0) {
                    "0 学分免计"
                } else {
                    "免计 GPA"
                },
                fontSize = 11.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                color = t.textMuted.copy(alpha = rowAlpha),
            )
        }
    }
}

@Composable
private fun CourseScoreDetailOverlay(
    item: EvaluatedCourseScore,
    palette: ScoreVisualPalette,
    onDismiss: () -> Unit,
) {
    val t = pluginUiTokens()
    val c = item.course
    val bandColor = palette.colorFor(item.band)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable { onDismiss() }
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .clip(RoundedCornerShape(12.dp))
                .background(t.card, RoundedCornerShape(12.dp))
                .border(1.dp, t.border, RoundedCornerShape(12.dp))
                .clickable(enabled = false) { }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = c.courseName,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    Text(
                        text = listOfNotNull(
                            c.courseCode.takeIf { it.isNotBlank() },
                            c.termName.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = t.textMuted,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bandColor.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = item.displayScore,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = bandColor,
                    )
                }
            }

            Divider(color = t.border)

            val detailPairs = listOf(
                "课程学分" to "${ScoreAnalytics.formatCredits(c.credits)} 学分",
                "4.0 / 4.3 绩点" to if (item.countsInGpa) {
                    "${ScoreAnalytics.formatDecimal(item.gpa40)} / ${ScoreAnalytics.formatDecimal(item.gpa43)}"
                } else {
                    "免计 GPA"
                },
                "修读性质" to c.courseProperty.ifBlank { "-" },
                "课程类别" to c.courseCategory.ifBlank { "-" },
                "考核方式" to c.assessMethod.ifBlank { "-" },
                "考试性质" to c.examNature.ifBlank { "正常考试" },
                "总学时" to (c.hours?.let { "${ScoreAnalytics.formatCredits(it)} 学时" } ?: "-"),
                "开课院系" to c.schoolName.ifBlank { "-" },
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (rowPair in detailPairs.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for ((label, value) in rowPair) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(text = label, fontSize = 11.sp, color = t.textMuted)
                                Text(
                                    text = value,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = t.textPrimary,
                                )
                            }
                        }
                    }
                }
            }

            if (c.scoreBreakdown.isNotEmpty()) {
                Divider(color = t.border)
                Text(
                    text = "分项成绩",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((partName, partScore) in c.scoreBreakdown) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(text = partName, fontSize = 11.sp, color = t.textMuted)
                            Text(
                                text = partScore,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                PluginButton(
                    text = "关闭明细",
                    variant = PluginButtonVariant.PRIMARY,
                    onClick = onDismiss,
                )
            }
        }
    }
}

/** 浅色 / 深色主题自适应语义色板。 */
private data class ScoreVisualPalette(
    val excellent: Color,
    val good: Color,
    val medium: Color,
    val pass: Color,
    val fail: Color,
    val exempt: Color,
) {
    fun colorFor(band: ScoreBand): Color = when (band) {
        ScoreBand.EXCELLENT -> excellent
        ScoreBand.GOOD -> good
        ScoreBand.MEDIUM -> medium
        ScoreBand.PASS -> pass
        ScoreBand.FAIL -> fail
        ScoreBand.EXEMPT -> exempt
    }

    companion object {
        fun forTheme(isLight: Boolean): ScoreVisualPalette = if (isLight) {
            ScoreVisualPalette(
                excellent = Color(0xFF166534),
                good = Color(0xFF1D4ED8),
                medium = Color(0xFF92400E),
                pass = Color(0xFF475569),
                fail = Color(0xFFB91C1C),
                exempt = Color(0xFF6D28D9),
            )
        } else {
            ScoreVisualPalette(
                excellent = Color(0xFF6EE7B7),
                good = Color(0xFF93C5FD),
                medium = Color(0xFFFCD34D),
                pass = Color(0xFFCBD5E1),
                fail = Color(0xFFFCA5A5),
                exempt = Color(0xFFC084FC),
            )
        }
    }
}
