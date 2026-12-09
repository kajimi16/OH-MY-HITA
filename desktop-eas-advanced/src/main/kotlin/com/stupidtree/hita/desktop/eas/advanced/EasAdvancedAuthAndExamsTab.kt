package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun AuthManagementSection(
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
                        PluginFilterChip(
                            text = mode.label,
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
internal fun ExamsTabContent(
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
                        style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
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
                            Text(timeLine, style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary))
                            val placeLine = listOfNotNull(
                                exam.courseCode.takeIf { it.isNotBlank() },
                                exam.building.takeIf { it.isNotBlank() },
                                exam.classroom.takeIf { it.isNotBlank() },
                                exam.source.takeIf { it.isNotBlank() }?.let { "来源：$it" },
                            ).joinToString(" · ")
                            Text(placeLine, style = tnumTextStyle(fontSize = 12.sp, color = t.textMuted))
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
