package com.stupidtree.hita.desktop.eas.hitsz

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import javax.swing.SwingUtilities

/**
 * 深圳教务桌面端插件交互式 Compose Desktop 面板（`DESKTOP_API_VERSION = 2`）。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在未进入 UI 组合时提前解析 Material/Foundation 类。
 * 全部配色通过 `MaterialTheme.colors` 动态获取，自动适配浅色与深色主题。
 */
@Composable
internal fun HitszEasPluginPanel(
    controller: HitszEasController,
    apiVersion: Int,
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

    val surfaceColor = MaterialTheme.colors.surface
    val borderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.16f)
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.68f)
    val primaryColor = MaterialTheme.colors.primary
    val secondaryColor = MaterialTheme.colors.secondary
    val errorColor = MaterialTheme.colors.error

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部标题与状态概览
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surfaceColor, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "深圳教务（HITSZ EAS）",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "纯 JVM 桌面插件 · Desktop API v$apiVersion · 凭据隔离保存于插件专属目录",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                }
                val (badgeLabel, badgeColor) = when {
                    uiState.sessionExpired -> "会话已过期" to errorColor
                    uiState.loggedIn -> "已连接" to secondaryColor
                    else -> "未登录" to mutedColor
                }
                Box(
                    modifier = Modifier
                        .background(badgeColor.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .border(1.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                    )
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let {
                    Text(text = it, style = MaterialTheme.typography.caption)
                }
            }

            uiState.infoMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(secondaryColor.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                        .padding(10.dp),
                ) {
                    Text(text = msg, style = MaterialTheme.typography.body2, color = MaterialTheme.colors.onSurface)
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

        // 卡片 1：认证状态与系统浏览器登录 / Cookie 同步
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surfaceColor, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (uiState.loggedIn && !uiState.sessionExpired) "1. 教务会话状态" else "1. 深圳统一身份认证与 Cookie 同步",
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.SemiBold,
            )

            if (uiState.loggedIn && !uiState.sessionExpired) {
                val profile = uiState.profile
                Text(
                    text = buildString {
                        append("当前账号：")
                        append(profile?.displayName ?: "深圳教务学生")
                        profile?.maskedStudentId?.let { append("（$it）") }
                        profile?.studentType?.let { append(" · $it") }
                    },
                    style = MaterialTheme.typography.body1,
                    fontWeight = FontWeight.Medium,
                )
                val detailParts = listOfNotNull(
                    profile?.school?.takeIf { it.isNotBlank() },
                    profile?.major?.takeIf { it.isNotBlank() },
                    profile?.grade?.takeIf { it.isNotBlank() }?.let { "${it}级" },
                )
                if (detailParts.isNotEmpty()) {
                    Text(
                        text = detailParts.joinToString(" · "),
                        style = MaterialTheme.typography.body2,
                        color = mutedColor,
                    )
                }
                Text(
                    text = "服务通道：${if (uiState.usingMobileToken) "移动教务直连（${uiState.connectedBaseUrl ?: HitszEasPolicy.MOBILE_BASE_URL}）" else uiState.connectedBaseUrl ?: uiState.endpointMode.baseUrl}" +
                        (uiState.verifiedAtText?.let { " · 上次校验：$it" } ?: ""),
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                )
                if (!uiState.usingMobileToken) {
                    Text(
                        text = "当前为旧版网页 Cookie 会话；若刷新学期返回 HTTP 404，请点击下方「切换学号密码登录」使用移动教务直连接口。",
                        style = MaterialTheme.typography.body2,
                        color = mutedColor,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uiState.usingMobileToken) {
                        Button(
                            onClick = { controller.refreshSessionAndTerms() },
                            enabled = !uiState.busy,
                        ) {
                            Text("刷新状态 / 学期")
                        }
                    } else {
                        Button(
                            onClick = {
                                cookieInput = ""
                                controller.switchToCredentialLogin()
                            },
                            enabled = !uiState.busy,
                        ) {
                            Text("切换学号密码登录")
                        }
                        OutlinedButton(
                            onClick = { controller.refreshSessionAndTerms() },
                            enabled = !uiState.busy,
                        ) {
                            Text("刷新状态 / 学期")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            cookieInput = ""
                            controller.logoutAndClearCredentials()
                        },
                        enabled = !uiState.busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor),
                    ) {
                        Text("退出并清除凭据")
                    }
                }
            } else {
                Text(
                    text = "推荐直接用学号和统一身份认证密码登录（移动教务直连接口，登录一次自动同步到「成绩」与「空教室」；密码仅本次鉴权使用，绝不落盘）。",
                    style = MaterialTheme.typography.body2,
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

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            val user = usernameInput
                            val pass = passwordInput
                            passwordInput = ""
                            controller.loginWithCredentials(user, pass)
                        },
                        enabled = !uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank(),
                    ) {
                        Text("登录深圳教务")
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
                    if (controller.embeddedLoginAvailable) {
                        OutlinedButton(
                            onClick = { controller.openEmbeddedLogin() },
                            enabled = !uiState.busy,
                        ) {
                            Text("网页弹窗登录")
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
                    Divider(color = borderColor)
                    Text(
                        text = "网页通道说明：校内/校外网页接口路径与移动教务不同，如需通过浏览器通道登录请在此切换入口。",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (mode in HitszEasEndpointMode.entries) {
                            val selected = uiState.endpointMode == mode
                            Box(
                                modifier = Modifier
                                    .background(
                                        if (selected) primaryColor.copy(alpha = 0.14f) else surfaceColor,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) primaryColor else borderColor,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .clickable(enabled = !uiState.busy) { controller.selectEndpointMode(mode) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.caption,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) primaryColor else MaterialTheme.colors.onSurface,
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { controller.openBrowserLogin() },
                            enabled = !uiState.busy,
                        ) {
                            Text("在浏览器打开深圳统一身份认证")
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
                        label = { Text("粘贴浏览器教务 Cookie（如 JSESSIONID=...; route=... 或 SESSION=...）") },
                        visualTransformation = if (revealCookie) VisualTransformation.None else PasswordVisualTransformation(),
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                val submitted = cookieInput
                                controller.loginWithCookie(submitted)
                                cookieInput = ""
                            },
                            enabled = !uiState.busy && cookieInput.isNotBlank(),
                        ) {
                            Text("验证并保存会话")
                        }
                        OutlinedButton(
                            onClick = { revealCookie = !revealCookie },
                            enabled = !uiState.busy,
                        ) {
                            Text(if (revealCookie) "隐藏输入" else "显示输入")
                        }
                        if (uiState.loggedIn) {
                            OutlinedButton(
                                onClick = {
                                    cookieInput = ""
                                    passwordInput = ""
                                    controller.logoutAndClearCredentials()
                                },
                                enabled = !uiState.busy,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor),
                            ) {
                                Text("退出并清除凭据")
                            }
                        }
                    }
                }
            }
        }

        // 卡片 2：学期选择与课表预览
        if (uiState.loggedIn && !uiState.sessionExpired) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(surfaceColor, RoundedCornerShape(8.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "2. 学期选择与课表预览",
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.SemiBold,
                )

                if (uiState.terms.isEmpty()) {
                    Text(
                        text = "尚未拉取学期列表，请点击上方「刷新状态 / 学期」。",
                        style = MaterialTheme.typography.body2,
                        color = mutedColor,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "选择目标学期：",
                            style = MaterialTheme.typography.caption,
                            color = mutedColor,
                        )
                        for (term in uiState.terms.take(8)) {
                            val selected = uiState.selectedTerm?.termKey == term.termKey
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (selected) primaryColor.copy(alpha = 0.12f) else surfaceColor,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) primaryColor else borderColor,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .clickable(enabled = !uiState.busy) { controller.selectTerm(term) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = term.displayName,
                                    style = MaterialTheme.typography.body2,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) primaryColor else MaterialTheme.colors.onSurface,
                                )
                                if (term.isCurrent) {
                                    Text(
                                        text = "当前学期",
                                        style = MaterialTheme.typography.caption,
                                        color = secondaryColor,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = uiState.termStartDateInput,
                            onValueChange = { controller.updateTermStartDateInput(it) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            enabled = !uiState.busy,
                            label = { Text("第一周周一日期（YYYY-MM-DD）") },
                        )
                        Button(
                            onClick = { controller.fetchTimetablePreview() },
                            enabled = !uiState.busy && uiState.selectedTerm != null,
                        ) {
                            Text("拉取课表预览")
                        }
                    }
                }

                uiState.preview?.let { preview ->
                    Divider(color = borderColor)
                    Text(
                        text = "预览摘要：${preview.term.displayName} · ${preview.uniqueCourseCount} 门课 · " +
                            "共 ${preview.totalEventCount} 节排课 · 第 ${preview.minWeek}-${preview.maxWeek} 周 · " +
                            "起始周一 ${preview.termStartDate}",
                        style = MaterialTheme.typography.body2,
                        fontWeight = FontWeight.Medium,
                    )
                    if (preview.courses.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (course in preview.courses.take(12)) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            MaterialTheme.colors.onSurface.copy(alpha = 0.04f),
                                            RoundedCornerShape(6.dp),
                                        )
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = if (course.code.isNotBlank()) "${course.name}（${course.code}）" else course.name,
                                        style = MaterialTheme.typography.body2,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    val meta = listOfNotNull(
                                        course.scheduleText,
                                        course.classroom?.takeIf { it.isNotBlank() },
                                        course.teacher?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.caption,
                                        color = mutedColor,
                                    )
                                }
                            }
                            if (preview.courses.size > 12) {
                                Text(
                                    text = "… 还有 ${preview.courses.size - 12} 条课程排课记录将在导入时一并写入",
                                    style = MaterialTheme.typography.caption,
                                    color = mutedColor,
                                )
                            }
                        }
                    }
                }
            }

            // 卡片 3：一键导入桌面课表
            uiState.preview?.takeIf { it.totalEventCount > 0 }?.let { preview ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surfaceColor, RoundedCornerShape(8.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "3. 一键导入到桌面课表",
                        style = MaterialTheme.typography.subtitle1,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (uiState.importerAvailable) {
                            "通过宿主 DesktopTimetableImporter 写入本地 SQLite，导入后「课表」与「今日日程」自动刷新。"
                        } else {
                            "警告：当前宿主未提供 DesktopTimetableImporter 服务，暂无法写入课表。"
                        },
                        style = MaterialTheme.typography.body2,
                        color = if (uiState.importerAvailable) mutedColor else errorColor,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val modes = listOf(
                            DesktopTimetableImportMode.UPSERT to "增量合并（保留手工日程）",
                            DesktopTimetableImportMode.REPLACE_TIMETABLE to "替换本学期课表",
                        )
                        for ((mode, label) in modes) {
                            val selected = uiState.importMode == mode
                            Box(
                                modifier = Modifier
                                    .background(
                                        if (selected) primaryColor.copy(alpha = 0.14f) else surfaceColor,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) primaryColor else borderColor,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .clickable(enabled = !uiState.busy) { controller.selectImportMode(mode) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.caption,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) primaryColor else MaterialTheme.colors.onSurface,
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { controller.importCurrentTimetable() },
                            enabled = !uiState.busy && uiState.importerAvailable,
                        ) {
                            Text("导入到桌面课表（${preview.totalEventCount} 节）")
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    uiState.lastImportResult?.let { result ->
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "最近导入：《${result.timetableName}》 新增 ${result.addedEvents} · 更新 ${result.updatedEvents} · 跳过重复 ${result.skippedDuplicates}",
                            style = MaterialTheme.typography.caption,
                            color = secondaryColor,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
