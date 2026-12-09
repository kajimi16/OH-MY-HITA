package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun GraderConnectForm(
    controller: HomeworkController,
    syncing: Boolean,
    authMode: GraderAuthMode,
    onAuthModeChange: (GraderAuthMode) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    cookieInput: String,
    onCookieInputChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val t = pluginUiTokens()
    val submitCas: () -> Unit = {
        controller.loginGraderWithCasAsync(username.trim(), password) { res ->
            if (res.isSuccess) {
                onPasswordChange("")
                onCookieInputChange("")
                onClose()
            }
        }
    }
    val submitCookie: () -> Unit = {
        controller.connectGraderAsync(cookieInput.trim()) { res ->
            if (res.isSuccess) {
                onCookieInputChange("")
                onClose()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "连接 Grader",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
                modifier = Modifier.weight(1f),
            )
            GraderAuthMode.entries.forEach { mode ->
                PluginFilterChip(
                    text = mode.label,
                    selected = authMode == mode,
                    onClick = { onAuthModeChange(mode) },
                )
            }
        }
        if (authMode == GraderAuthMode.SSO) {
            Text(
                text = "使用学校统一身份认证（ids.hit.edu.cn）学号与密码直连换取 Grader 会话，明文密码仅本次鉴权使用，绝不落盘。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = t.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PluginTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    label = "学号 / 工号",
                    placeholder = "请输入学号或工号",
                    height = 36.dp,
                    modifier = Modifier.weight(1f),
                )
                PluginTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    label = "统一身份认证密码",
                    placeholder = "请输入统一身份认证密码",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f),
                    onSubmit = { if (username.isNotBlank() && password.isNotEmpty() && !syncing) submitCas() },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = if (syncing) "认证中…" else "统一身份认证登录并同步",
                    onClick = submitCas,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = username.isNotBlank() && password.isNotEmpty() && !syncing,
                    height = 32.dp,
                )
                if (controller.webLoginAvailable) {
                    PluginButton(
                        text = if (syncing) "等待登录中…" else "一键弹窗登录",
                        onClick = {
                            controller.openGraderAutoLoginAsync { res ->
                                if (res.isSuccess) {
                                    onPasswordChange("")
                                    onCookieInputChange("")
                                    onClose()
                                }
                            }
                        },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !syncing,
                        height = 32.dp,
                    )
                }
                PluginButton(text = "收起", onClick = onClose, variant = PluginButtonVariant.GHOST, height = 32.dp)
            }
        } else {
            Text(
                text = "请先在浏览器登录 https://grader.hitsz.edu.cn，复制 sessionid 的值，或粘贴 sessionid=... 到下方。凭据仅保存在插件私有目录且限制权限。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = t.textSecondary,
            )
            PluginTextField(
                value = cookieInput,
                onValueChange = onCookieInputChange,
                label = "Grader sessionid 或 Cookie（sessionid=...）",
                placeholder = "粘贴 sessionid 值或完整 Cookie",
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                onSubmit = { if (cookieInput.isNotBlank() && !syncing) submitCookie() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = if (syncing) "验证中…" else "验证并同步",
                    onClick = submitCookie,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = cookieInput.isNotBlank() && !syncing,
                    height = 32.dp,
                )
                PluginButton(text = "收起", onClick = onClose, variant = PluginButtonVariant.GHOST, height = 32.dp)
            }
        }
    }
}

@Composable
internal fun GeniusTaConnectForm(
    controller: HomeworkController,
    syncing: Boolean,
    authMode: GeniusTaAuthMode,
    onAuthModeChange: (GeniusTaAuthMode) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    cookieInput: String,
    onCookieInputChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val t = pluginUiTokens()
    val submitCredentials: () -> Unit = {
        controller.loginGeniusTaAsync(username.trim(), password) { res ->
            if (res.isSuccess) {
                onPasswordChange("")
                onClose()
            }
        }
    }
    val submitCookie: () -> Unit = {
        controller.connectGeniusTaCookieAsync(cookieInput.trim()) { res ->
            if (res.isSuccess) {
                onCookieInputChange("")
                onClose()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "连接 GeniusTA",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
                modifier = Modifier.weight(1f),
            )
            GeniusTaAuthMode.entries.forEach { mode ->
                PluginFilterChip(
                    text = mode.label,
                    selected = authMode == mode,
                    onClick = { onAuthModeChange(mode) },
                )
            }
        }
        if (authMode == GeniusTaAuthMode.CREDENTIALS) {
            Text(
                text = "向 https://geniusta.hitsz.edu.cn:10086/api/v1/auth/login 发送认证换取独立会话，明文密码不会落盘保存。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = t.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PluginTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    label = "学号 / 邮箱",
                    placeholder = "请输入学号或邮箱",
                    height = 36.dp,
                    modifier = Modifier.weight(1f),
                )
                PluginTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    label = "密码",
                    placeholder = "请输入登录密码",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f),
                    onSubmit = { if (username.isNotBlank() && password.isNotEmpty() && !syncing) submitCredentials() },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = if (syncing) "登录中…" else "登录并同步",
                    onClick = submitCredentials,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = username.isNotBlank() && password.isNotEmpty() && !syncing,
                    height = 32.dp,
                )
                PluginButton(text = "收起", onClick = onClose, variant = PluginButtonVariant.GHOST, height = 32.dp)
            }
        } else {
            Text(
                text = "粘贴包含 gta_prod_session_<会话ID>=<值> 的浏览器 Cookie。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = t.textSecondary,
            )
            PluginTextField(
                value = cookieInput,
                onValueChange = onCookieInputChange,
                label = "GeniusTA Cookie（gta_prod_session_...）",
                placeholder = "粘贴浏览器 Cookie",
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                onSubmit = { if (cookieInput.isNotBlank() && !syncing) submitCookie() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = if (syncing) "验证中…" else "验证并同步",
                    onClick = submitCookie,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = cookieInput.isNotBlank() && !syncing,
                    height = 32.dp,
                )
                PluginButton(text = "收起", onClick = onClose, variant = PluginButtonVariant.GHOST, height = 32.dp)
            }
        }
    }
}
