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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities

/**
 * 桌面端成绩查询与 GPA 分析交互面板（`DESKTOP_API_VERSION = 2`）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在不组合 UI 时提前解析 Compose Material 类。
 * 全部容器与文字颜色通过 `MaterialTheme.colors` 与 `isLight` 动态适配浅色与深色主题。
 */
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

    val isLight = MaterialTheme.colors.isLight
    val surfaceColor = MaterialTheme.colors.surface
    val onSurface = MaterialTheme.colors.onSurface
    val borderColor = onSurface.copy(alpha = if (isLight) 0.14f else 0.22f)
    val mutedColor = onSurface.copy(alpha = 0.66f)
    val subtleBg = onSurface.copy(alpha = if (isLight) 0.04f else 0.08f)
    val primaryColor = MaterialTheme.colors.primary
    val secondaryColor = MaterialTheme.colors.secondary
    val errorColor = MaterialTheme.colors.error
    val palette = remember(isLight) { ScoreVisualPalette.forTheme(isLight) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 顶部连接与状态栏
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(surfaceColor, RoundedCornerShape(10.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "成绩查询与 GPA 分析",
                            style = MaterialTheme.typography.h6,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "纯 JVM 桌面插件 · Desktop API v$apiVersion" +
                                (uiState.dataSourceLabel?.let { " · 数据源：$it" } ?: " · 本地隔离存储"),
                            style = MaterialTheme.typography.caption,
                            color = mutedColor,
                        )
                    }
                    val (badgeText, badgeColor) = when {
                        uiState.sessionExpired -> "会话已过期" to errorColor
                        uiState.loggedIn -> "教务已连接" to palette.excellent
                        uiState.scoresByTerm.isNotEmpty() -> "离线视图" to palette.good
                        else -> "未连接" to mutedColor
                    }
                    StatusPill(text = badgeText, color = badgeColor)
                }

                // 紧凑操作栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (uiState.loggedIn && !uiState.sessionExpired) {
                        Button(
                            onClick = { controller.refreshScores() },
                            enabled = !uiState.busy,
                        ) {
                            Text("刷新成绩")
                        }
                        OutlinedButton(
                            onClick = { showConnectionForm = !showConnectionForm },
                            enabled = !uiState.busy,
                        ) {
                            Text(if (showConnectionForm) "收起会话详情" else "会话详情")
                        }
                        OutlinedButton(
                            onClick = {
                                cookieInput = ""
                                showConnectionForm = false
                                controller.logoutAndClearCredentials()
                            },
                            enabled = !uiState.busy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor),
                        ) {
                            Text("退出并清除凭据")
                        }
                    } else {
                        Button(
                            onClick = { showConnectionForm = !showConnectionForm },
                            enabled = !uiState.busy,
                        ) {
                            Text(if (showConnectionForm) "收起登录面板" else "学号密码登录")
                        }
                        if (uiState.sharedSessionAvailable) {
                            OutlinedButton(
                                onClick = { controller.connectFromSharedSession() },
                                enabled = !uiState.busy,
                            ) {
                                Text("复用教务会话")
                            }
                        }
                        if (controller.webLoginAvailable) {
                            OutlinedButton(
                                onClick = { controller.openAutoLogin() },
                                enabled = !uiState.busy,
                            ) {
                                Text("网页弹窗登录")
                            }
                        }
                        OutlinedButton(
                            onClick = { controller.loadDemoDataset() },
                            enabled = !uiState.busy,
                        ) {
                            Text("载入脱敏示例数据")
                        }
                        OutlinedButton(
                            onClick = { showJsonImportBox = !showJsonImportBox },
                            enabled = !uiState.busy,
                        ) {
                            Text(if (showJsonImportBox) "关闭 JSON 导入" else "导入脱敏 JSON")
                        }
                        if (uiState.loggedIn || uiState.scoresByTerm.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    cookieInput = ""
                                    controller.logoutAndClearCredentials()
                                },
                                enabled = !uiState.busy,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor),
                            ) {
                                Text("清除本地数据")
                            }
                        }
                    }
                }

                if (uiState.loggedIn && !uiState.sessionExpired && showConnectionForm) {
                    Divider(color = borderColor)
                    val profile = uiState.profile
                    Text(
                        text = buildString {
                            append("账号：")
                            append(profile?.displayName ?: "深圳教务学生")
                            profile?.maskedStudentId?.let { append("（$it）") }
                            profile?.studentType?.let { append(" · $it") }
                            profile?.school?.let { append(" · $it") }
                        },
                        style = MaterialTheme.typography.body2,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "通道：${uiState.connectedBaseUrl ?: uiState.endpointMode.baseUrl}" +
                            (uiState.verifiedAtText?.let { " · 上次校验：$it" } ?: ""),
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                }

                if ((!uiState.loggedIn || uiState.sessionExpired) && (showConnectionForm || uiState.scoresByTerm.isEmpty())) {
                    Divider(color = borderColor)
                    Text(
                        text = "推荐直接用学号和统一身份认证密码登录移动教务接口（一次登录，自动同步「深圳教务」「成绩」「空教室」；密码绝不落盘）。",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = usernameInput,
                            onValueChange = { usernameInput = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            enabled = !uiState.busy,
                            label = { Text("学号") },
                        )
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            enabled = !uiState.busy,
                            label = { Text("统一身份认证密码") },
                            visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val user = usernameInput
                                val pass = passwordInput
                                passwordInput = ""
                                controller.loginWithCredentials(user, pass)
                            },
                            enabled = !uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank(),
                        ) {
                            Text("登录并同步成绩")
                        }
                        OutlinedButton(
                            onClick = { revealPassword = !revealPassword },
                            enabled = !uiState.busy,
                        ) {
                            Text(if (revealPassword) "隐藏密码" else "显示密码")
                        }
                        if (uiState.sharedSessionAvailable) {
                            OutlinedButton(
                                onClick = { controller.connectFromSharedSession() },
                                enabled = !uiState.busy,
                            ) {
                                Text("复用已登录会话")
                            }
                        }
                        OutlinedButton(
                            onClick = { showManualCookie = !showManualCookie },
                            enabled = !uiState.busy,
                        ) {
                            Text(if (showManualCookie) "收起网页通道/Cookie" else "网页通道 / Cookie")
                        }
                    }
                    if (showManualCookie) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (mode in ScoreEndpointMode.entries) {
                                FilterChip(
                                    label = mode.label,
                                    selected = uiState.endpointMode == mode,
                                    activeColor = primaryColor,
                                    borderColor = borderColor,
                                    surfaceColor = surfaceColor,
                                    textColor = onSurface,
                                    enabled = !uiState.busy,
                                    onClick = { controller.selectEndpointMode(mode) },
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (controller.webLoginAvailable) {
                                Button(
                                    onClick = { controller.openAutoLogin() },
                                    enabled = !uiState.busy,
                                ) {
                                    Text("网页弹窗登录")
                                }
                            }
                            OutlinedButton(
                                onClick = { controller.openBrowserLogin() },
                                enabled = !uiState.busy,
                            ) {
                                Text("浏览器打开统一身份认证")
                            }
                            OutlinedButton(
                                onClick = { controller.copyLoginUrl() },
                                enabled = !uiState.busy,
                            ) {
                                Text("复制登录链接")
                            }
                        }
                        OutlinedTextField(
                            value = cookieInput,
                            onValueChange = { cookieInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !uiState.busy,
                            label = { Text("粘贴浏览器教务 Cookie（JSESSIONID=... 或 SESSION=...）") },
                            visualTransformation = if (revealCookie) VisualTransformation.None else PasswordVisualTransformation(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val submitted = cookieInput
                                    controller.loginWithCookie(submitted)
                                    cookieInput = ""
                                    showConnectionForm = false
                                },
                                enabled = !uiState.busy && cookieInput.isNotBlank(),
                            ) {
                                Text("验证并同步成绩")
                            }
                            OutlinedButton(
                                onClick = { revealCookie = !revealCookie },
                                enabled = !uiState.busy,
                            ) {
                                Text(if (revealCookie) "隐藏 Cookie" else "显示 Cookie")
                            }
                        }
                    }
                }

                if (showJsonImportBox) {
                    Divider(color = borderColor)
                    Text(
                        text = "粘贴脱敏成绩 JSON 数组或 {terms, scores, officialSummary} 对象（仅本地解析，不上传网络）：",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                    OutlinedTextField(
                        value = jsonFixtureInput,
                        onValueChange = { jsonFixtureInput = it },
                        modifier = Modifier.fillMaxWidth().height(110.dp),
                        enabled = !uiState.busy,
                        label = { Text("脱敏成绩 JSON 夹具") },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                controller.importJsonFixture(jsonFixtureInput)
                                showJsonImportBox = false
                            },
                            enabled = !uiState.busy && jsonFixtureInput.isNotBlank(),
                        ) {
                            Text("解析并导入")
                        }
                        OutlinedButton(
                            onClick = { jsonFixtureInput = "" },
                            enabled = !uiState.busy,
                        ) {
                            Text("清空")
                        }
                    }
                }

                if (uiState.busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    uiState.busyMessage?.let {
                        Text(text = it, style = MaterialTheme.typography.caption, color = mutedColor)
                    }
                }
                uiState.infoMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(secondaryColor.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                            .padding(10.dp),
                    ) {
                        Text(text = msg, style = MaterialTheme.typography.body2, color = onSurface)
                    }
                }
                uiState.errorMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(errorColor.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                            .border(1.dp, errorColor.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                            .padding(10.dp),
                    ) {
                        Text(text = msg, style = MaterialTheme.typography.body2, color = errorColor)
                    }
                }
            }

            // 2. GPA 与学分总览 Hero 卡片
            ScoreHeroSummaryCard(
                uiState = uiState,
                palette = palette,
                surfaceColor = surfaceColor,
                subtleBg = subtleBg,
                borderColor = borderColor,
                onSurface = onSurface,
                mutedColor = mutedColor,
                primaryColor = primaryColor,
                onResetExcluded = { controller.resetExcludedCourses() },
            )

            // 3. 学期选择、考试类型切换、性质筛选、搜索与排序工具栏
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(surfaceColor, RoundedCornerShape(10.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "学期与筛选条件",
                        style = MaterialTheme.typography.subtitle1,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (qType in ScoreQueryType.entries) {
                            FilterChip(
                                label = qType.label,
                                selected = uiState.queryType == qType,
                                activeColor = primaryColor,
                                borderColor = borderColor,
                                surfaceColor = surfaceColor,
                                textColor = onSurface,
                                enabled = !uiState.busy,
                                onClick = { controller.selectQueryType(qType) },
                            )
                        }
                        if (uiState.visibleCourses.isNotEmpty()) {
                            Spacer(modifier = Modifier.width(4.dp))
                            FilterChip(
                                label = "导出 Markdown",
                                selected = false,
                                activeColor = secondaryColor,
                                borderColor = borderColor,
                                surfaceColor = surfaceColor,
                                textColor = onSurface,
                                enabled = !uiState.busy,
                                onClick = { controller.exportMarkdownReport() },
                            )
                            FilterChip(
                                label = "导出 CSV",
                                selected = false,
                                activeColor = secondaryColor,
                                borderColor = borderColor,
                                surfaceColor = surfaceColor,
                                textColor = onSurface,
                                enabled = !uiState.busy,
                                onClick = { controller.exportCsvReport() },
                            )
                        }
                    }
                }

                // 学期选择器
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        label = "全部学期",
                        selected = uiState.selectedTermKey == ScoreAnalytics.ALL_TERMS_KEY,
                        activeColor = primaryColor,
                        borderColor = borderColor,
                        surfaceColor = surfaceColor,
                        textColor = onSurface,
                        enabled = !uiState.busy,
                        onClick = { controller.selectTerm(ScoreAnalytics.ALL_TERMS_KEY) },
                    )
                    for (term in uiState.terms) {
                        val suffix = if (term.isCurrent) " · 当前" else ""
                        FilterChip(
                            label = "${term.displayName}$suffix",
                            selected = uiState.selectedTermKey == term.termKey,
                            activeColor = primaryColor,
                            borderColor = borderColor,
                            surfaceColor = surfaceColor,
                            textColor = onSurface,
                            enabled = !uiState.busy,
                            onClick = { controller.selectTerm(term.termKey) },
                        )
                    }
                }

                // 课程性质筛选 + 排序
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = "性质：", style = MaterialTheme.typography.caption, color = mutedColor)
                    for (prop in CoursePropertyFilter.entries) {
                        FilterChip(
                            label = prop.label,
                            selected = uiState.propertyFilter == prop,
                            activeColor = secondaryColor,
                            borderColor = borderColor,
                            surfaceColor = surfaceColor,
                            textColor = onSurface,
                            enabled = true,
                            onClick = { controller.selectPropertyFilter(prop) },
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "排序：", style = MaterialTheme.typography.caption, color = mutedColor)
                    for (sort in ScoreSortOption.entries) {
                        FilterChip(
                            label = sort.label,
                            selected = uiState.sortOption == sort,
                            activeColor = primaryColor,
                            borderColor = borderColor,
                            surfaceColor = surfaceColor,
                            textColor = onSurface,
                            enabled = true,
                            onClick = { controller.selectSortOption(sort) },
                        )
                    }
                }

                // 课程搜索框
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = { controller.updateSearchQuery(it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("搜索课程名、课程代码、课程类别或学期…") },
                )
            }

            // 4. 课程成绩明细列表
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(surfaceColor, RoundedCornerShape(10.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "课程成绩明细（${uiState.visibleCourses.size} 门）",
                        style = MaterialTheme.typography.subtitle1,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "点击任意课程查看完整明细 · 点击左侧开关可排除课程试算模拟 GPA",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                }

                if (uiState.visibleCourses.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(8.dp))
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (uiState.scoresByTerm.isEmpty()) {
                                "暂无成绩数据。可连接深圳教务同步，或点击上方「载入脱敏示例数据」立即体验。"
                            } else {
                                "当前筛选条件下没有匹配的课程成绩。"
                            },
                            style = MaterialTheme.typography.body2,
                            color = mutedColor,
                        )
                    }
                } else {
                    for (item in uiState.visibleCourses) {
                        val isExcluded = item.course.id in uiState.excludedCourseIds
                        CourseScoreRow(
                            item = item,
                            excluded = isExcluded,
                            palette = palette,
                            borderColor = borderColor,
                            subtleBg = subtleBg,
                            onSurface = onSurface,
                            mutedColor = mutedColor,
                            onToggleExclude = { controller.toggleCourseExcluded(item.course.id) },
                            onClick = { controller.selectCourseDetail(item) },
                        )
                    }
                }
            }
        }

        // 5. 单科成绩明细浮层弹窗
        uiState.selectedCourseDetail?.let { detail ->
            CourseScoreDetailOverlay(
                item = detail,
                palette = palette,
                surfaceColor = surfaceColor,
                borderColor = borderColor,
                subtleBg = subtleBg,
                onSurface = onSurface,
                mutedColor = mutedColor,
                onDismiss = { controller.selectCourseDetail(null) },
            )
        }
    }
}

@Composable
private fun ScoreHeroSummaryCard(
    uiState: ScoreUiState,
    palette: ScoreVisualPalette,
    surfaceColor: Color,
    subtleBg: Color,
    borderColor: Color,
    onSurface: Color,
    mutedColor: Color,
    primaryColor: Color,
    onResetExcluded: () -> Unit,
) {
    val summary = uiState.summary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surfaceColor, RoundedCornerShape(10.dp))
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "学业总览 · ${uiState.activeTermLabel}",
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.Bold,
                )
                uiState.officialSummary?.takeIf { it.hasContent }?.let { official ->
                    val rankText = official.formattedRank()?.let { " · 专业排名 $it" }.orEmpty()
                    Text(
                        text = "教务官方学分绩：${official.gpa.ifBlank { "-" }}$rankText",
                        style = MaterialTheme.typography.caption,
                        color = primaryColor,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (summary.excludedCourseCount > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        text = "模拟 GPA：已排除 ${summary.excludedCourseCount} 门",
                        color = palette.medium,
                    )
                    OutlinedButton(onClick = onResetExcluded) {
                        Text("恢复全部")
                    }
                }
            }
        }

        // 5 项核心 KPI 指标卡片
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
                bg = subtleBg,
                borderColor = borderColor,
                mutedColor = mutedColor,
            )
            KpiMetricTile(
                modifier = Modifier.weight(1f),
                title = "4.3 GPA",
                value = ScoreAnalytics.formatDecimal(summary.gpa43),
                subtitle = "学分权重 ${ScoreAnalytics.formatCredits(summary.gpaCredits)}",
                accent = palette.good,
                bg = subtleBg,
                borderColor = borderColor,
                mutedColor = mutedColor,
            )
            KpiMetricTile(
                modifier = Modifier.weight(1f),
                title = "加权平均分",
                value = ScoreAnalytics.formatDecimal(summary.weightedAverage),
                subtitle = "百分制折算",
                accent = primaryColor,
                bg = subtleBg,
                borderColor = borderColor,
                mutedColor = mutedColor,
            )
            KpiMetricTile(
                modifier = Modifier.weight(1f),
                title = "已修 / 总学分",
                value = "${ScoreAnalytics.formatCredits(summary.earnedCredits)} / ${ScoreAnalytics.formatCredits(summary.totalCredits)}",
                subtitle = "含 P/通过学分",
                accent = onSurface,
                bg = subtleBg,
                borderColor = borderColor,
                mutedColor = mutedColor,
            )
            KpiMetricTile(
                modifier = Modifier.weight(1f),
                title = "通过门数",
                value = "${summary.passedCount} / ${summary.activeCourseCount}",
                subtitle = "不及格 ${summary.failedCount} · 免计 ${summary.exemptCount}",
                accent = if (summary.failedCount > 0) palette.fail else palette.excellent,
                bg = subtleBg,
                borderColor = borderColor,
                mutedColor = mutedColor,
            )
        }

        // 成绩分段分布条
        if (summary.activeCourseCount > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .background(subtleBg, RoundedCornerShape(5.dp)),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (band in ScoreBand.entries) {
                        val count = summary.gradeDistribution[band] ?: 0
                        if (count > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(count.toFloat())
                                    .fillMaxSize()
                                    .background(palette.colorFor(band), RoundedCornerShape(4.dp)),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (band in ScoreBand.entries) {
                        val count = summary.gradeDistribution[band] ?: 0
                        if (count > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(8.dp)
                                        .height(8.dp)
                                        .background(palette.colorFor(band), RoundedCornerShape(4.dp)),
                                )
                                Text(
                                    text = "${band.label}: $count",
                                    style = MaterialTheme.typography.caption,
                                    color = mutedColor,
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
private fun KpiMetricTile(
    modifier: Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    bg: Color,
    borderColor: Color,
    mutedColor: Color,
) {
    Column(
        modifier = modifier
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.caption,
            color = mutedColor,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.h6,
            fontWeight = FontWeight.Bold,
            color = accent,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.caption,
            color = mutedColor,
        )
    }
}

@Composable
private fun CourseScoreRow(
    item: EvaluatedCourseScore,
    excluded: Boolean,
    palette: ScoreVisualPalette,
    borderColor: Color,
    subtleBg: Color,
    onSurface: Color,
    mutedColor: Color,
    onToggleExclude: () -> Unit,
    onClick: () -> Unit,
) {
    val c = item.course
    val bandColor = palette.colorFor(item.band)
    val rowAlpha = if (excluded) 0.45f else 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(subtleBg, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 模拟 GPA 计入/排除开关
        Box(
            modifier = Modifier
                .background(
                    if (excluded) mutedColor.copy(alpha = 0.14f) else bandColor.copy(alpha = 0.14f),
                    RoundedCornerShape(6.dp),
                )
                .border(
                    1.dp,
                    if (excluded) mutedColor.copy(alpha = 0.35f) else bandColor.copy(alpha = 0.45f),
                    RoundedCornerShape(6.dp),
                )
                .clickable { onToggleExclude() }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = if (excluded) "已排除" else "计入",
                style = MaterialTheme.typography.caption,
                fontWeight = FontWeight.Medium,
                color = if (excluded) mutedColor else bandColor,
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
                    style = MaterialTheme.typography.body1,
                    fontWeight = FontWeight.SemiBold,
                    color = onSurface.copy(alpha = rowAlpha),
                    textDecoration = if (excluded) TextDecoration.LineThrough else TextDecoration.None,
                )
                if (c.courseProperty.isNotBlank()) {
                    SmallTag(text = c.courseProperty, color = palette.good, alpha = rowAlpha)
                }
                if (item.isRetakeOrResit) {
                    SmallTag(text = c.examNature, color = palette.medium, alpha = rowAlpha)
                }
                if (item.isDeferred) {
                    SmallTag(text = "缓考/待定", color = palette.exempt, alpha = rowAlpha)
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
                style = MaterialTheme.typography.caption,
                color = mutedColor.copy(alpha = rowAlpha),
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .background(bandColor.copy(alpha = 0.16f * rowAlpha), RoundedCornerShape(8.dp))
                    .border(1.dp, bandColor.copy(alpha = 0.45f * rowAlpha), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = item.displayScore,
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.Bold,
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
                style = MaterialTheme.typography.caption,
                color = mutedColor.copy(alpha = rowAlpha),
            )
        }
    }
}

@Composable
private fun CourseScoreDetailOverlay(
    item: EvaluatedCourseScore,
    palette: ScoreVisualPalette,
    surfaceColor: Color,
    borderColor: Color,
    subtleBg: Color,
    onSurface: Color,
    mutedColor: Color,
    onDismiss: () -> Unit,
) {
    val c = item.course
    val bandColor = palette.colorFor(item.band)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable { onDismiss() }
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .background(surfaceColor, RoundedCornerShape(12.dp))
                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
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
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                        color = onSurface,
                    )
                    Text(
                        text = listOfNotNull(
                            c.courseCode.takeIf { it.isNotBlank() },
                            c.termName.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                }
                Box(
                    modifier = Modifier
                        .background(bandColor.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                        .border(1.dp, bandColor.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = item.displayScore,
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                        color = bandColor,
                    )
                }
            }

            Divider(color = borderColor)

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
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for ((label, value) in rowPair) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(subtleBg, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(text = label, style = MaterialTheme.typography.caption, color = mutedColor)
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.body2,
                                    fontWeight = FontWeight.Medium,
                                    color = onSurface,
                                )
                            }
                        }
                    }
                }
            }

            if (c.scoreBreakdown.isNotEmpty()) {
                Divider(color = borderColor)
                Text(
                    text = "分项成绩",
                    style = MaterialTheme.typography.subtitle2,
                    fontWeight = FontWeight.SemiBold,
                    color = onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((partName, partScore) in c.scoreBreakdown) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(subtleBg, RoundedCornerShape(6.dp))
                                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(text = partName, style = MaterialTheme.typography.caption, color = mutedColor)
                            Text(
                                text = partScore,
                                style = MaterialTheme.typography.body1,
                                fontWeight = FontWeight.Bold,
                                color = onSurface,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(onClick = onDismiss) {
                    Text("关闭明细")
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
private fun SmallTag(text: String, color: Color, alpha: Float) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.12f * alpha), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            color = color.copy(alpha = alpha),
        )
    }
}

@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    activeColor: Color,
    borderColor: Color,
    surfaceColor: Color,
    textColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .background(
                if (selected) activeColor.copy(alpha = 0.15f) else surfaceColor,
                RoundedCornerShape(6.dp),
            )
            .border(
                1.dp,
                if (selected) activeColor else borderColor,
                RoundedCornerShape(6.dp),
            )
            .clickable(enabled = enabled) { onClick() }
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
                excellent = Color(0xFF15803D),
                good = Color(0xFF1D4ED8),
                medium = Color(0xFFB45309),
                pass = Color(0xFF475569),
                fail = Color(0xFFB91C1C),
                exempt = Color(0xFF6D28D9),
            )
        } else {
            ScoreVisualPalette(
                excellent = Color(0xFF4ADE80),
                good = Color(0xFF60A5FA),
                medium = Color(0xFFFBBF24),
                pass = Color(0xFFCBD5E1),
                fail = Color(0xFFF87171),
                exempt = Color(0xFFC084FC),
            )
        }
    }
}
