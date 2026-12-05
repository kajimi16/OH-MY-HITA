package com.stupidtree.hita.desktop.hiagent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import javax.swing.SwingUtilities

@Composable
internal fun HiAgentPluginPanel(
    controller: HiAgentController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var showManualLogin by remember { mutableStateOf(false) }
    var manualCookieInput by remember { mutableStateOf("") }
    var manualCsrfInput by remember { mutableStateOf("") }
    var searchDraft by remember(uiState.searchQuery) { mutableStateOf(uiState.searchQuery) }
    var chatDraft by remember { mutableStateOf("") }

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
    val error = MaterialTheme.colors.error
    val okColor = if (isLight) Color(0xFF15803D) else Color(0xFF4ADE80)
    val warnColor = if (isLight) Color(0xFFB45309) else Color(0xFFFBBF24)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. 顶部连接状态与登录卡片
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
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "校内免费 AI 算力（agent.hit.edu.cn）",
                            style = MaterialTheme.typography.h6,
                            fontWeight = FontWeight.Bold,
                        )
                        BadgeChip(
                            text = if (uiState.loggedIn && !uiState.sessionExpired) "已连接" else "未登录",
                            bg = if (uiState.loggedIn && !uiState.sessionExpired) {
                                okColor.copy(alpha = 0.14f)
                            } else {
                                warnColor.copy(alpha = 0.14f)
                            },
                            fg = if (uiState.loggedIn && !uiState.sessionExpired) okColor else warnColor,
                        )
                        if (uiState.csrfReady) {
                            BadgeChip(
                                text = "CSRF 就绪",
                                bg = primary.copy(alpha = 0.12f),
                                fg = primary,
                            )
                        }
                    }
                    val userSummary = uiState.userInfo?.let { u ->
                        listOfNotNull(
                            u.displayName?.takeIf { it.isNotBlank() } ?: u.userName?.takeIf { it.isNotBlank() },
                            u.roleName?.takeIf { it.isNotBlank() },
                            u.tenantName?.takeIf { it.isNotBlank() }?.let { "租户:$it" },
                        ).joinToString(" · ")
                    }.orEmpty()
                    val statusLine = buildString {
                        append("HiAgent 校内智能体与大模型广场 · Desktop API v").append(apiVersion)
                        if (userSummary.isNotBlank()) append(" · ").append(userSummary)
                        uiState.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.caption,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uiState.loggedIn && !uiState.sessionExpired) {
                        Button(onClick = { controller.refreshPlaza() }, enabled = !uiState.busy) {
                            Text("刷新广场")
                        }
                        OutlinedButton(onClick = { controller.openHiAgentWeb() }) {
                            Text("打开 agent.hit.edu.cn")
                        }
                        OutlinedButton(
                            onClick = {
                                manualCookieInput = ""
                                manualCsrfInput = ""
                                controller.logout()
                            },
                            enabled = !uiState.busy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                        ) {
                            Text("退出")
                        }
                    } else {
                        if (controller.webLoginAvailable) {
                            Button(onClick = { controller.openAutoLogin() }, enabled = !uiState.busy) {
                                Text("CAS 一键登录")
                            }
                        }
                        OutlinedButton(onClick = { controller.openHiAgentWeb() }) {
                            Text("打开 agent.hit.edu.cn")
                        }
                        TextButton(onClick = { showManualLogin = !showManualLogin }) {
                            Text(if (showManualLogin) "收起手动凭据" else "手动凭据")
                        }
                    }
                }
            }

            if (showManualLogin || !controller.webLoginAvailable && (!uiState.loggedIn || uiState.sessionExpired)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "手动 Cookie / x-csrf-token 兜底：在已登录 agent.hit.edu.cn 的浏览器开发者工具中复制请求 Cookie（含 _csrf 与 x-csrf-token），若缺失 CSRF 令牌将自动请求 GET / 预取。",
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                    OutlinedTextField(
                        value = manualCookieInput,
                        onValueChange = { manualCookieInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Cookie 请求头（如 _csrf=...; x-csrf-token=...; ...）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = manualCsrfInput,
                            onValueChange = { manualCsrfInput = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("x-csrf-token（可选，Cookie 已含时自动提取）") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Button(
                            onClick = { controller.submitManualCredentials(manualCookieInput, manualCsrfInput) },
                            enabled = !uiState.busy && manualCookieInput.isNotBlank(),
                        ) {
                            Text("验证并接入")
                        }
                    }
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.caption, color = primary)
                }
            }
            uiState.infoMessage?.let { msg ->
                Text(text = msg, style = MaterialTheme.typography.caption, color = okColor)
            }
            uiState.errorMessage?.let { msg ->
                Text(text = msg, style = MaterialTheme.typography.caption, color = error)
            }
        }

        // 2. 主体双栏区域：左侧分类筛选与智能体广场卡片；右侧实时对话区 + AI Gateway 令牌状态卡片
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 左栏：分类筛选 + 搜索 + 官方智能体卡片列表
            Column(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight()
                    .background(surface, RoundedCornerShape(10.dp))
                    .border(1.dp, border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "校内官方智能体广场（${uiState.agents.size}/${uiState.agentsTotal}）",
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.SemiBold,
                )

                // 分类筛选标签
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CategoryFilterChip(
                        label = "全部",
                        selected = uiState.selectedCategoryCode == null,
                        primary = primary,
                        border = border,
                        onClick = { controller.selectCategory(null) },
                    )
                    uiState.categories.forEach { cat ->
                        CategoryFilterChip(
                            label = cat.name,
                            selected = uiState.selectedCategoryCode == cat.code,
                            primary = primary,
                            border = border,
                            onClick = { controller.selectCategory(cat.code) },
                        )
                    }
                }

                // 搜索框
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = searchDraft,
                        onValueChange = {
                            searchDraft = it
                            controller.updateSearchQuery(it)
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text("检索智能体或模型") },
                        singleLine = true,
                    )
                    OutlinedButton(
                        onClick = { controller.searchAgents(searchDraft) },
                        enabled = uiState.loggedIn && !uiState.busy,
                    ) {
                        Text("搜索")
                    }
                }

                Divider(color = border)

                // 智能体列表
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (uiState.agents.isEmpty()) {
                        Text(
                            text = if (uiState.loggedIn) "暂无匹配的智能体，可尝试切换分类或刷新广场。" else "请先登录 agent.hit.edu.cn 以浏览校内 DeepSeek / Doubao 智能体。",
                            style = MaterialTheme.typography.body2,
                            color = muted,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        uiState.agents.forEach { app ->
                            val selected = uiState.selectedAgent?.appId == app.appId
                            AgentCardItem(
                                app = app,
                                selected = selected,
                                primary = primary,
                                border = border,
                                subtleBg = subtleBg,
                                muted = muted,
                                onClick = { controller.selectAgent(app.appId) },
                            )
                        }
                    }
                }
            }

            // 右栏：当前智能体实时对话 + 推荐提问胶囊 + AI Gateway 状态卡片
            Column(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 对话区卡片
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val activeApp = uiState.selectedAgentDetail
                    val activeSummary = uiState.selectedAgent
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = activeApp?.name ?: activeSummary?.name ?: "请选择智能体",
                                    style = MaterialTheme.typography.subtitle1,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val modelTag = activeApp?.modelName?.takeIf { it.isNotBlank() }
                                    ?: activeSummary?.modelName?.takeIf { it.isNotBlank() }
                                if (modelTag != null) {
                                    BadgeChip(
                                        text = modelTag,
                                        bg = primary.copy(alpha = 0.12f),
                                        fg = primary,
                                    )
                                }
                            }
                            val subInfo = activeSummary?.description?.takeIf { it.isNotBlank() }
                                ?: "支持调用校内 DeepSeek-V3-2 / Doubao 等官方免费算力模型"
                            Text(
                                text = subInfo,
                                style = MaterialTheme.typography.caption,
                                color = muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { controller.startNewConversation() },
                            enabled = uiState.loggedIn && !uiState.chatBusy && (activeApp != null || activeSummary != null),
                        ) {
                            Text("新建对话")
                        }
                    }

                    Divider(color = border)

                    // 对话消息流
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (uiState.messages.isEmpty()) {
                            Text(
                                text = if (uiState.loggedIn) {
                                    "选择左侧智能体后，可直接点击下方推荐提问或输入内容开始对话。"
                                } else {
                                    "登录后可直接与校内官方智能体对话。"
                                },
                                style = MaterialTheme.typography.body2,
                                color = muted,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            uiState.messages.forEach { msg ->
                                ChatBubbleItem(
                                    msg = msg,
                                    primary = primary,
                                    border = border,
                                    subtleBg = subtleBg,
                                    onSurface = onSurface,
                                    muted = muted,
                                    onCopy = {
                                        copyTextToClipboard(msg.content)
                                            .onSuccess { controller.notifyClipboardAction("已复制消息正文到剪贴板。") }
                                            .onFailure { controller.notifyClipboardAction("当前环境不支持剪贴板复制。") }
                                    },
                                )
                            }
                        }
                    }

                    // 推荐提问胶囊（OpenQuery / SuggestedQuestions）
                    if (uiState.suggestedFollowUps.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            uiState.suggestedFollowUps.forEach { suggestion ->
                                Box(
                                    modifier = Modifier
                                        .background(primary.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                                        .border(1.dp, primary.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                                        .clickable(enabled = uiState.loggedIn && !uiState.chatBusy) {
                                            controller.sendChatMessage(suggestion)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = suggestion,
                                        style = MaterialTheme.typography.caption,
                                        color = primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // 提问输入框
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = chatDraft,
                            onValueChange = { chatDraft = it },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp, max = 110.dp)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown &&
                                        ev.key == Key.Enter &&
                                        (ev.isCtrlPressed || ev.isMetaPressed)
                                    ) {
                                        val toSend = chatDraft
                                        if (toSend.isNotBlank() && uiState.loggedIn && !uiState.chatBusy) {
                                            chatDraft = ""
                                            controller.sendChatMessage(toSend)
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                },
                            label = { Text("向智能体提问（Ctrl+Enter 发送）") },
                            maxLines = 3,
                        )
                        Button(
                            onClick = {
                                val toSend = chatDraft
                                chatDraft = ""
                                controller.sendChatMessage(toSend)
                            },
                            enabled = uiState.loggedIn && !uiState.chatBusy && chatDraft.isNotBlank(),
                        ) {
                            Text(if (uiState.chatBusy) "回复中…" else "发送")
                        }
                    }
                }

                // AI Gateway 短期 JWT 与 OpenAI 兼容网关状态卡片
                AiGatewayStatusCard(
                    uiState = uiState,
                    surface = surface,
                    border = border,
                    subtleBg = subtleBg,
                    muted = muted,
                    primary = primary,
                    onRefreshToken = { controller.refreshGatewayToken() },
                    onToggleReveal = { controller.setGatewayTokenRevealed(!uiState.gatewayTokenRevealed) },
                    onCopyToken = { raw ->
                        copyTextToClipboard(raw)
                            .onSuccess { controller.notifyClipboardAction("已复制 AI Gateway 短期 JWT（请勿泄露或提交到代码仓库）。") }
                            .onFailure { controller.notifyClipboardAction("当前环境不支持剪贴板复制。") }
                    },
                )
            }
        }
    }
}

@Composable
private fun AiGatewayStatusCard(
    uiState: HiAgentUiState,
    surface: Color,
    border: Color,
    subtleBg: Color,
    muted: Color,
    primary: Color,
    onRefreshToken: () -> Unit,
    onToggleReveal: () -> Unit,
    onCopyToken: (String) -> Unit,
) {
    val gwToken = uiState.gatewayToken
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(10.dp))
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Volcengine AI Gateway 短期令牌（provider=volc）",
                    style = MaterialTheme.typography.subtitle2,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "网关地址：${HiAgentClient.AIGW_BASE_URL} · 默认掩码保护，仅内存保留 1 小时短期 JWT",
                    style = MaterialTheme.typography.caption,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onRefreshToken,
                    enabled = uiState.loggedIn && !uiState.gatewayBusy,
                ) {
                    Text(if (uiState.gatewayBusy) "签发中…" else "签发 / 刷新 JWT")
                }
                if (gwToken != null) {
                    OutlinedButton(onClick = onToggleReveal) {
                        Text(if (uiState.gatewayTokenRevealed) "隐藏" else "显示")
                    }
                    OutlinedButton(onClick = { onCopyToken(gwToken.token) }) {
                        Text("复制 JWT")
                    }
                }
            }
        }
        val displayToken = when {
            gwToken == null -> "未签发（点击右侧「签发 / 刷新 JWT」获取）"
            uiState.gatewayTokenRevealed -> gwToken.token
            else -> gwToken.maskedPreview()
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(subtleBg, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            SelectionContainer {
                Text(
                    text = displayToken,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = if (gwToken != null) primary else muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AgentCardItem(
    app: HiAgentAppSummary,
    selected: Boolean,
    primary: Color,
    border: Color,
    subtleBg: Color,
    muted: Color,
    onClick: () -> Unit,
) {
    val cardBg = if (selected) primary.copy(alpha = 0.08f) else subtleBg
    val cardBorder = if (selected) primary else border
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardBg, RoundedCornerShape(8.dp))
            .border(1.dp, cardBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = app.name,
                style = MaterialTheme.typography.subtitle2,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (app.modelName.isNotBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                BadgeChip(
                    text = app.modelName,
                    bg = primary.copy(alpha = 0.14f),
                    fg = primary,
                )
            }
        }
        if (app.description.isNotBlank()) {
            Text(
                text = app.description,
                style = MaterialTheme.typography.caption,
                color = muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val catNames = app.categories.joinToString(" / ") { it.name }.ifBlank { app.appType }
            Text(text = catNames, style = MaterialTheme.typography.caption, color = muted)
            Text(
                text = "使用 ${app.useCount} · 对话 ${app.chatCount}",
                style = MaterialTheme.typography.caption,
                color = muted,
            )
        }
    }
}

@Composable
private fun ChatBubbleItem(
    msg: HiAgentChatMessage,
    primary: Color,
    border: Color,
    subtleBg: Color,
    onSurface: Color,
    muted: Color,
    onCopy: () -> Unit,
) {
    val isUser = msg.role == HiAgentChatRole.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .background(
                    color = if (isUser) primary.copy(alpha = 0.12f) else subtleBg,
                    shape = RoundedCornerShape(10.dp),
                )
                .border(
                    width = 1.dp,
                    color = if (isUser) primary.copy(alpha = 0.32f) else border,
                    shape = RoundedCornerShape(10.dp),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isUser) "我" else "智能体",
                    style = MaterialTheme.typography.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isUser) primary else muted,
                )
                Text(
                    text = "复制",
                    style = MaterialTheme.typography.caption,
                    color = primary,
                    modifier = Modifier.clickable(onClick = onCopy),
                )
            }
            SelectionContainer {
                Text(
                    text = msg.content,
                    style = MaterialTheme.typography.body2,
                    color = onSurface,
                )
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(
    label: String,
    selected: Boolean,
    primary: Color,
    border: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .background(
                color = if (selected) primary.copy(alpha = 0.14f) else Color.Transparent,
                shape = RoundedCornerShape(14.dp),
            )
            .border(
                width = 1.dp,
                color = if (selected) primary else border,
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.caption,
            color = if (selected) primary else MaterialTheme.colors.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun BadgeChip(
    text: String,
    bg: Color,
    fg: Color,
) {
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            color = fg,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun copyTextToClipboard(text: String): Result<Unit> = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    clipboard.setContents(StringSelection(text), null)
}
