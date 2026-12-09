package com.stupidtree.hita.desktop.hiagent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.MaterialTheme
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginStatusBadge
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import javax.swing.SwingUtilities

@Suppress("UNUSED_PARAMETER")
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

    val t = pluginUiTokens()
    val connected = uiState.loggedIn && !uiState.sessionExpired

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. 顶部紧凑连接状态与操作栏（可折叠手动凭据）
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PluginBadge(
                        text = when {
                            connected -> "已连接"
                            uiState.sessionExpired -> "会话已过期"
                            else -> "未登录"
                        },
                        tone = when {
                            connected -> PluginBadgeTone.SUCCESS
                            uiState.sessionExpired -> PluginBadgeTone.DANGER
                            else -> PluginBadgeTone.WARNING
                        },
                        showDot = true,
                    )
                    if (uiState.csrfReady) {
                        PluginBadge(
                            text = "CSRF 就绪",
                            tone = PluginBadgeTone.INFO,
                        )
                    }
                    val userSummary = uiState.userInfo?.let { u ->
                        listOfNotNull(
                            u.displayName?.takeIf { it.isNotBlank() } ?: u.userName?.takeIf { it.isNotBlank() },
                            u.roleName?.takeIf { it.isNotBlank() },
                            u.tenantName?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                    }.orEmpty()
                    val statusLine = buildString {
                        append("agent.hit.edu.cn")
                        if (userSummary.isNotBlank()) append(" · ").append(userSummary)
                        uiState.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                    }
                    Text(
                        text = statusLine,
                        fontSize = 12.sp,
                        color = t.textMuted,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (connected) {
                        PluginButton(
                            text = "刷新广场",
                            onClick = { controller.refreshPlaza() },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                        )
                        PluginButton(
                            text = "打开网页",
                            onClick = { controller.openHiAgentWeb() },
                            variant = PluginButtonVariant.OUTLINE,
                        )
                        PluginButton(
                            text = "退出",
                            onClick = {
                                manualCookieInput = ""
                                manualCsrfInput = ""
                                controller.logout()
                            },
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy,
                        )
                    } else {
                        if (controller.webLoginAvailable) {
                            PluginButton(
                                text = "CAS 一键登录",
                                onClick = { controller.openAutoLogin() },
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !uiState.busy,
                            )
                        }
                        PluginButton(
                            text = "打开 agent.hit.edu.cn",
                            onClick = { controller.openHiAgentWeb() },
                            variant = PluginButtonVariant.OUTLINE,
                        )
                        PluginButton(
                            text = if (showManualLogin) "收起凭据" else "手动凭据",
                            onClick = { showManualLogin = !showManualLogin },
                            variant = PluginButtonVariant.GHOST,
                        )
                    }
                }
            }

            if (showManualLogin || (!controller.webLoginAvailable && !connected)) {
                val shape = RoundedCornerShape(10.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(shape)
                        .background(t.subtleSurface, shape)
                        .border(1.dp, t.border, shape)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "手动 Cookie / CSRF 凭据兜底：在浏览器登录 agent.hit.edu.cn 后复制请求 Cookie，缺失 CSRF 令牌时将自动预取。",
                        fontSize = 12.sp,
                        color = t.textSecondary,
                    )
                    PluginTextField(
                        value = manualCookieInput,
                        onValueChange = { manualCookieInput = it },
                        placeholder = "输入 Cookie 请求头（含 _csrf 与 x-csrf-token）",
                        label = "Cookie 请求头",
                        visualTransformation = PasswordVisualTransformation(),
                        height = 36.dp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        PluginTextField(
                            value = manualCsrfInput,
                            onValueChange = { manualCsrfInput = it },
                            placeholder = "可选，Cookie 已含时自动提取",
                            label = "x-csrf-token",
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                            height = 36.dp,
                        )
                        PluginButton(
                            text = "验证并接入",
                            onClick = { controller.submitManualCredentials(manualCookieInput, manualCsrfInput) },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy && manualCookieInput.isNotBlank(),
                            height = 36.dp,
                        )
                    }
                }
            }

            Divider(color = t.border, thickness = 1.dp)
            PluginAsyncProgressLine(busy = uiState.busy)
        }

        val bannerText = when {
            !uiState.errorMessage.isNullOrBlank() -> uiState.errorMessage
            uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage
            !uiState.infoMessage.isNullOrBlank() -> uiState.infoMessage
            else -> null
        }
        if (!bannerText.isNullOrBlank()) {
            PluginBanner(
                text = bannerText,
                tone = if (!uiState.errorMessage.isNullOrBlank()) PluginBadgeTone.DANGER else PluginBadgeTone.INFO,
            )
        }

        // 2. 主体 1.dp 垂直发丝线 Master-Detail 分栏
        val containerShape = RoundedCornerShape(10.dp)
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(containerShape)
                .background(t.canvas, containerShape)
                .border(1.dp, t.border, containerShape),
        ) {
            // 左栏：分类筛选 + 搜索 + 智能体列表
            Column(
                modifier = Modifier
                    .weight(0.39f)
                    .fillMaxHeight()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "校内官方智能体",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    Text(
                        text = "${uiState.agents.size}/${uiState.agentsTotal}",
                        fontSize = 12.sp,
                        color = t.textMuted,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PluginFilterChip(
                        text = "全部",
                        selected = uiState.selectedCategoryCode == null,
                        onClick = { controller.selectCategory(null) },
                    )
                    uiState.categories.forEach { cat ->
                        PluginFilterChip(
                            text = cat.name,
                            selected = uiState.selectedCategoryCode == cat.code,
                            onClick = { controller.selectCategory(cat.code) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginTextField(
                        value = searchDraft,
                        onValueChange = {
                            searchDraft = it
                            controller.updateSearchQuery(it)
                        },
                        placeholder = "检索智能体或模型",
                        modifier = Modifier.weight(1f),
                        height = 34.dp,
                        allowClear = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (uiState.loggedIn && !uiState.busy) {
                                    controller.searchAgents(searchDraft)
                                }
                            },
                        ),
                    )
                    PluginButton(
                        text = "搜索",
                        onClick = { controller.searchAgents(searchDraft) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = uiState.loggedIn && !uiState.busy,
                        height = 34.dp,
                    )
                }

                Divider(color = t.border, thickness = 1.dp)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (uiState.agents.isEmpty()) {
                        Text(
                            text = if (uiState.loggedIn) {
                                "暂无匹配的智能体，可尝试切换分类或刷新广场。"
                            } else {
                                "请先登录 agent.hit.edu.cn 以浏览校内 DeepSeek / Doubao 智能体。"
                            },
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = t.textMuted,
                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                        )
                    } else {
                        uiState.agents.forEach { app ->
                            val selected = uiState.selectedAgent?.appId == app.appId
                            AgentListRow(
                                app = app,
                                selected = selected,
                                onClick = { controller.selectAgent(app.appId) },
                            )
                        }
                    }
                }
            }

            // 1.dp 垂直发丝线
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(t.border),
            )

            // 右栏：当前智能体对话区 + 推荐提问胶囊 + 底部 AI Gateway 令牌条
            Column(
                modifier = Modifier
                    .weight(0.61f)
                    .fillMaxHeight(),
            ) {
                val activeApp = uiState.selectedAgentDetail
                val activeSummary = uiState.selectedAgent

                // 对话头部
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = activeApp?.name ?: activeSummary?.name ?: "请选择智能体",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = t.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val modelTag = activeApp?.modelName?.takeIf { it.isNotBlank() }
                                ?: activeSummary?.modelName?.takeIf { it.isNotBlank() }
                            if (modelTag != null) {
                                PluginBadge(
                                    text = modelTag,
                                    tone = PluginBadgeTone.INFO,
                                )
                            }
                        }
                        val subInfo = activeSummary?.description?.takeIf { it.isNotBlank() }
                            ?: "支持调用校内 DeepSeek-V3-2 / Doubao 等官方免费算力模型"
                        Text(
                            text = subInfo,
                            fontSize = 12.sp,
                            color = t.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PluginButton(
                        text = "新建对话",
                        onClick = { controller.startNewConversation() },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = uiState.loggedIn && !uiState.chatBusy && (activeApp != null || activeSummary != null),
                    )
                }

                Divider(color = t.border, thickness = 1.dp)

                // 对话画布
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(t.subtleSurface),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (uiState.messages.isEmpty()) {
                            Text(
                                text = if (uiState.loggedIn) {
                                    "选择左侧智能体后，可直接点击下方推荐提问或输入内容开始对话。"
                                } else {
                                    "登录后可直接与校内官方智能体对话。"
                                },
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = t.textMuted,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            uiState.messages.forEach { msg ->
                                HiAgentChatBubble(
                                    msg = msg,
                                    onCopy = {
                                        copyTextToClipboard(msg.content)
                                            .onSuccess { controller.notifyClipboardAction("已复制消息正文到剪贴板。") }
                                            .onFailure { controller.notifyClipboardAction("当前环境不支持剪贴板复制。") }
                                    },
                                )
                            }
                        }
                    }
                }

                // 推荐提问胶囊与输入栏
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.canvas)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (uiState.suggestedFollowUps.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            uiState.suggestedFollowUps.forEach { suggestion ->
                                PluginFilterChip(
                                    text = suggestion,
                                    selected = false,
                                    enabled = uiState.loggedIn && !uiState.chatBusy,
                                    onClick = { controller.sendChatMessage(suggestion) },
                                )
                            }
                        }
                    }

                    HiAgentComposer(
                        value = chatDraft,
                        onValueChange = { chatDraft = it },
                        enabled = uiState.loggedIn && !uiState.chatBusy,
                        busy = uiState.chatBusy,
                        onSend = {
                            val toSend = chatDraft.trim()
                            if (toSend.isNotEmpty() && uiState.loggedIn && !uiState.chatBusy) {
                                chatDraft = ""
                                controller.sendChatMessage(toSend)
                            }
                        },
                    )
                }

                Divider(color = t.border, thickness = 1.dp)

                // 底部紧凑 AI Gateway 短期 JWT 状态条
                AiGatewayStatusStrip(
                    uiState = uiState,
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
private fun HiAgentComposer(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    busy: Boolean,
    onSend: () -> Unit,
) {
    val t = pluginUiTokens()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val stroke = if (focused) t.primary else t.border

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.subtleSurface, shape)
            .border(1.dp, stroke, shape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 34.dp, max = 96.dp)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = "向智能体提问，按 Enter 或 Ctrl+Enter 发送（Shift+Enter 换行）",
                    fontSize = 13.sp,
                    color = t.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = TextStyle(
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = t.textPrimary,
                    fontFamily = MaterialTheme.typography.body1.fontFamily,
                ),
                cursorBrush = SolidColor(t.primary),
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { ev ->
                        val isSubmit = ev.type == KeyEventType.KeyDown &&
                            ev.key == Key.Enter &&
                            ((ev.isCtrlPressed || ev.isMetaPressed) || !ev.isShiftPressed)
                        if (isSubmit) {
                            if (value.isNotBlank() && enabled) {
                                onSend()
                            }
                            true
                        } else {
                            false
                        }
                    },
            )
        }

        PluginButton(
            text = if (busy) "回复中…" else "发送",
            onClick = onSend,
            variant = PluginButtonVariant.PRIMARY,
            enabled = enabled && value.isNotBlank(),
            height = 34.dp,
        )
    }
}

@Composable
private fun AgentListRow(
    app: HiAgentAppSummary,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val interaction = remember(app.appId) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val rowBg = when {
        selected -> t.selectedSurface
        hovered -> t.hoverSurface
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(rowBg, shape)
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 无外框软选中态：仅左侧 3.dp 指示条 + selectedSurface 柔和填充
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) t.primary else Color.Transparent),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = app.name,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) t.primary else t.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (app.modelName.isNotBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    PluginStatusBadge(
                        text = app.modelName,
                        accent = if (selected) t.primary else t.textSecondary,
                        backgroundColor = if (selected) t.card else t.subtleSurface,
                    )
                }
            }
            if (app.description.isNotBlank()) {
                Text(
                    text = app.description,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = t.textSecondary,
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
                Text(
                    text = catNames,
                    fontSize = 11.sp,
                    color = t.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "使用 ${app.useCount} · 对话 ${app.chatCount}",
                    fontSize = 11.sp,
                    color = t.textMuted,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun HiAgentChatBubble(
    msg: HiAgentChatMessage,
    onCopy: () -> Unit,
) {
    val t = pluginUiTokens()
    val isUser = msg.role == HiAgentChatRole.USER
    val bubbleShape = RoundedCornerShape(12.dp)
    val bg = if (isUser) t.selectedSurface else t.card
    val stroke = if (isUser) t.primaryBorder else t.border

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 140.dp, max = 560.dp)
                .clip(bubbleShape)
                .background(bg, bubbleShape)
                .border(1.dp, stroke, bubbleShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isUser) "你" else "智能体",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isUser) t.primary else t.textPrimary,
                )
                Spacer(modifier = Modifier.width(12.dp))
                PluginButton(
                    text = "复制",
                    onClick = onCopy,
                    variant = PluginButtonVariant.GHOST,
                    height = 24.dp,
                )
            }
            SelectionContainer {
                Text(
                    text = msg.content,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = t.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun AiGatewayStatusStrip(
    uiState: HiAgentUiState,
    onRefreshToken: () -> Unit,
    onToggleReveal: () -> Unit,
    onCopyToken: (String) -> Unit,
) {
    val t = pluginUiTokens()
    val gwToken = uiState.gatewayToken
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface.copy(alpha = 0.65f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Volcengine AI Gateway 短期令牌",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
                Text(
                    text = "网关：${HiAgentClient.AIGW_BASE_URL} · 默认掩码保护，仅内存保留 1 小时",
                    fontSize = 11.sp,
                    color = t.textMuted,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PluginButton(
                    text = if (uiState.gatewayBusy) "签发中…" else "签发 / 刷新 JWT",
                    onClick = onRefreshToken,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = uiState.loggedIn && !uiState.gatewayBusy,
                    height = 28.dp,
                )
                if (gwToken != null) {
                    PluginButton(
                        text = if (uiState.gatewayTokenRevealed) "隐藏" else "显示",
                        onClick = onToggleReveal,
                        variant = PluginButtonVariant.GHOST,
                        height = 28.dp,
                    )
                    PluginButton(
                        text = "复制 JWT",
                        onClick = { onCopyToken(gwToken.token) },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            }
        }
        val displayToken = when {
            gwToken == null -> "未签发（点击右侧「签发 / 刷新 JWT」获取）"
            uiState.gatewayTokenRevealed -> gwToken.token
            else -> gwToken.maskedPreview()
        }
        val tokenShape = RoundedCornerShape(6.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(tokenShape)
                .background(t.card, tokenShape)
                .border(1.dp, t.border, tokenShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            SelectionContainer {
                Text(
                    text = displayToken,
                    fontFamily = if (gwToken != null) FontFamily.Monospace else MaterialTheme.typography.body2.fontFamily,
                    fontSize = 12.sp,
                    color = if (gwToken != null) t.primary else t.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun copyTextToClipboard(text: String): Result<Unit> = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    clipboard.setContents(StringSelection(text), null)
}
