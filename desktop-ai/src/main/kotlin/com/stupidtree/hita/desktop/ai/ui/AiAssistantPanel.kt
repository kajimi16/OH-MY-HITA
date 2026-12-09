package com.stupidtree.hita.desktop.ai.ui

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.ai.AiAssistantController
import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import com.stupidtree.hita.desktop.ai.model.AiProviderPreset
import com.stupidtree.hita.desktop.ai.model.CampusContextSnapshot
import com.stupidtree.hita.desktop.ai.model.ChatMessage
import com.stupidtree.hita.desktop.ai.model.ChatRole
import com.stupidtree.hita.desktop.ai.security.AiSecretRedactor
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val MSG_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 桌面端 AI 助手 Compose 交互面板（自适应 Porcelain 2.0 / Carbon Slate 2.0 主题）。
 *
 * 独立放在 ui 包中，确保纯宿主 JAR 校验或无 Compose Material 环境下不会提前链接 UI 类。
 */
@Composable
internal fun AiAssistantPanel(controller: AiAssistantController) {
    var uiState by remember { mutableStateOf(controller.currentState()) }
    DisposableEffect(controller) {
        val handle = controller.addStateListener { next -> uiState = next }
        onDispose { handle.close() }
    }

    var configExpanded by remember { mutableStateOf(!uiState.config.hasCredential && uiState.messages.isEmpty()) }
    var baseUrlInput by remember(uiState.config.baseUrl) { mutableStateOf(uiState.config.baseUrl) }
    var modelInput by remember(uiState.config.model) { mutableStateOf(uiState.config.model) }
    var credentialInput by remember(uiState.config.credential) { mutableStateOf(uiState.config.credential) }
    var credentialVisible by remember { mutableStateOf(false) }

    var draftPrompt by remember { mutableStateOf("") }
    var showContextPreview by remember { mutableStateOf(false) }
    var copiedMessageId by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.messages.size, uiState.messages.lastOrNull()?.content?.length) {
        if (uiState.messages.isNotEmpty()) {
            listState.scrollToItem(uiState.messages.lastIndex)
        }
    }

    val t = pluginUiTokens()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. 顶部轻量控制条（与 Shell 单层工作台衔接，不重复大标题卡片）
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PluginBadge(
                            text = uiState.config.model,
                            tone = PluginBadgeTone.INFO,
                        )
                        PluginBadge(
                            text = if (uiState.config.includeCampusContext) "已附带课表与日程" else "仅对话模式",
                            tone = if (uiState.config.includeCampusContext) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                            showDot = uiState.config.includeCampusContext,
                        )
                        Text(
                            text = "凭据：${AiSecretRedactor.maskForDisplay(uiState.config.credential)}",
                            fontSize = 12.sp,
                            color = t.textMuted,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    PluginButton(
                        text = "预览上下文",
                        onClick = {
                            controller.refreshContextPreview()
                            showContextPreview = true
                        },
                        variant = PluginButtonVariant.OUTLINE,
                    )

                    PluginButton(
                        text = if (configExpanded) "收起配置" else "配置端点",
                        onClick = { configExpanded = !configExpanded },
                        variant = PluginButtonVariant.OUTLINE,
                    )

                    if (uiState.messages.isNotEmpty()) {
                        PluginButton(
                            text = "新对话",
                            onClick = { controller.clearHistory() },
                            variant = PluginButtonVariant.GHOST,
                            enabled = !uiState.isStreaming,
                        )
                    }
                }
                Divider(color = t.border, thickness = 1.dp)
                PluginAsyncProgressLine(busy = uiState.isStreaming)
            }

            // 2. 可折叠端点配置面板
            if (configExpanded) {
                ConfigPanelCard(
                    baseUrl = baseUrlInput,
                    onBaseUrlChange = { baseUrlInput = it },
                    model = modelInput,
                    onModelChange = { modelInput = it },
                    credential = credentialInput,
                    onCredentialChange = { credentialInput = it },
                    credentialVisible = credentialVisible,
                    onToggleCredentialVisible = { credentialVisible = !credentialVisible },
                    includeCampusContext = uiState.config.includeCampusContext,
                    onToggleCampusContext = { enabled -> controller.setIncludeCampusContext(enabled) },
                    hasSavedCredential = uiState.config.hasCredential,
                    onApplyPreset = { preset ->
                        baseUrlInput = preset.baseUrl
                        modelInput = preset.defaultModel
                        controller.applyPreset(preset)
                    },
                    onSave = {
                        val ok = controller.saveConfig(
                            baseUrl = baseUrlInput,
                            model = modelInput,
                            credential = credentialInput,
                            includeCampusContext = uiState.config.includeCampusContext,
                        )
                        if (ok) {
                            configExpanded = false
                        }
                    },
                    onPreviewContext = {
                        controller.refreshContextPreview()
                        showContextPreview = true
                    },
                    onClearCredential = {
                        credentialInput = ""
                        controller.clearCredentialOnly()
                    },
                    onClearAll = {
                        credentialInput = ""
                        baseUrlInput = AiEndpointConfig.DEFAULT_BASE_URL
                        modelInput = AiEndpointConfig.DEFAULT_MODEL
                        controller.clearConfigAndHistory()
                    },
                )
            }

            // 3. 状态提示横幅
            val banner = uiState.bannerMessage
            if (!banner.isNullOrBlank()) {
                PluginBanner(
                    text = banner,
                    tone = if (uiState.bannerIsError) PluginBadgeTone.DANGER else PluginBadgeTone.INFO,
                    actionLabel = "关闭",
                    onAction = { controller.dismissBanner() },
                )
            }

            // 4. 嵌入式对话画布
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(t.subtleSurface, RoundedCornerShape(12.dp))
                    .border(1.dp, t.border, RoundedCornerShape(12.dp)),
            ) {
                if (uiState.messages.isEmpty()) {
                    EmptyChatWelcome(
                        includeCampusContext = uiState.config.includeCampusContext,
                        onSelectPrompt = { prompt ->
                            draftPrompt = ""
                            controller.sendMessage(prompt)
                        },
                        onEnableContextAndPreview = {
                            controller.setIncludeCampusContext(true)
                            controller.refreshContextPreview()
                            showContextPreview = true
                        },
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            items = uiState.messages,
                            key = { _, msg -> msg.id },
                        ) { index, message ->
                            val isLastAssistant = message.role == ChatRole.ASSISTANT &&
                                index == uiState.messages.lastIndex
                            ChatMessageBubble(
                                message = message,
                                isLastAssistant = isLastAssistant,
                                isStreamingGlobal = uiState.isStreaming,
                                isCopied = copiedMessageId == message.id,
                                onCopy = {
                                    if (copyToClipboard(message.content)) {
                                        copiedMessageId = message.id
                                    }
                                },
                                onRegenerate = { controller.regenerateLastReply() },
                            )
                        }
                    }
                }
            }

            // 5. 快捷提问条 + 圆角输入区
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "快捷提问",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = t.textMuted,
                    )
                    for (prompt in AiAssistantController.QUICK_STARTER_PROMPTS) {
                        PluginFilterChip(
                            text = prompt,
                            selected = false,
                            enabled = !uiState.isStreaming,
                            onClick = {
                                draftPrompt = ""
                                controller.sendMessage(prompt)
                            },
                        )
                    }
                }

                AiChatComposer(
                    value = draftPrompt,
                    onValueChange = { draftPrompt = it },
                    placeholder = "输入问题，按 Enter 或 Ctrl+Enter 发送（Shift+Enter 换行）",
                    isStreaming = uiState.isStreaming,
                    onSend = {
                        val toSend = draftPrompt.trim()
                        if (toSend.isNotEmpty() && !uiState.isStreaming) {
                            draftPrompt = ""
                            controller.sendMessage(toSend)
                        }
                    },
                    onStop = { controller.stopGeneration() },
                )
            }
        }

        // 6. 上下文预览弹窗
        val previewSnapshot = uiState.contextPreview
        if (showContextPreview && previewSnapshot != null) {
            ContextPreviewOverlay(
                snapshot = previewSnapshot,
                includeCampusContext = uiState.config.includeCampusContext,
                onToggleContext = { enabled -> controller.setIncludeCampusContext(enabled) },
                onRefresh = { controller.refreshContextPreview() },
                onClose = { showContextPreview = false },
            )
        }
    }
}

@Composable
private fun AiChatComposer(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isStreaming: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val t = pluginUiTokens()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val stroke = if (focused) t.primary else t.border

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.card, shape)
            .border(1.dp, stroke, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 34.dp, max = 108.dp)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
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
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        val isEnterSubmit = event.type == KeyEventType.KeyDown &&
                            event.key == Key.Enter &&
                            ((event.isCtrlPressed || event.isMetaPressed) || !event.isShiftPressed)
                        if (isEnterSubmit) {
                            if (!isStreaming && value.isNotBlank()) {
                                onSend()
                            }
                            true
                        } else {
                            false
                        }
                    },
            )
        }

        if (isStreaming) {
            PluginButton(
                text = "停止生成",
                onClick = onStop,
                variant = PluginButtonVariant.DANGER_OUTLINE,
                height = 34.dp,
            )
        } else {
            PluginButton(
                text = "发送",
                onClick = onSend,
                variant = PluginButtonVariant.PRIMARY,
                enabled = value.isNotBlank(),
                height = 34.dp,
            )
        }
    }
}

@Composable
private fun ConfigPanelCard(
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    model: String,
    onModelChange: (String) -> Unit,
    credential: String,
    onCredentialChange: (String) -> Unit,
    credentialVisible: Boolean,
    onToggleCredentialVisible: () -> Unit,
    includeCampusContext: Boolean,
    onToggleCampusContext: (Boolean) -> Unit,
    hasSavedCredential: Boolean,
    onApplyPreset: (AiProviderPreset) -> Unit,
    onSave: () -> Unit,
    onPreviewContext: () -> Unit,
    onClearCredential: () -> Unit,
    onClearAll: () -> Unit,
) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.card, shape)
            .border(1.dp, t.border, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("服务预设：", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textSecondary)
            for (preset in AiEndpointConfig.PRESETS) {
                val active = baseUrl.trim().trimEnd('/').equals(preset.baseUrl, ignoreCase = true)
                PluginFilterChip(
                    text = preset.label,
                    selected = active,
                    onClick = { onApplyPreset(preset) },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PluginTextField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                placeholder = "https://api.openai.com/v1",
                label = "服务地址（兼容 /chat/completions）",
                modifier = Modifier.weight(1.4f),
                height = 36.dp,
            )
            PluginTextField(
                value = model,
                onValueChange = onModelChange,
                placeholder = "gpt-4o-mini",
                label = "模型名称",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PluginTextField(
                value = credential,
                onValueChange = onCredentialChange,
                placeholder = "本地 Ollama 可留空",
                label = "API 凭据（仅保存在本地插件目录）",
                visualTransformation = if (credentialVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
            PluginButton(
                text = if (credentialVisible) "隐藏" else "显示",
                onClick = onToggleCredentialVisible,
                variant = PluginButtonVariant.OUTLINE,
                height = 36.dp,
            )
            if (hasSavedCredential || credential.isNotBlank()) {
                PluginButton(
                    text = "清除凭据",
                    onClick = onClearCredential,
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    height = 36.dp,
                )
            }
        }

        Divider(color = t.border, thickness = 1.dp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Switch(
                checked = includeCampusContext,
                onCheckedChange = onToggleCampusContext,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = t.primary,
                    checkedTrackColor = t.primary.copy(alpha = 0.4f),
                ),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "附带本地课表与今日日程 / DDL 上下文",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.textPrimary,
                )
                Text(
                    text = "开启后仅发送今日/本周课程与待办摘要，发送前可随时预览内容",
                    fontSize = 12.sp,
                    color = t.textMuted,
                )
            }
            PluginButton(
                text = "查看预览",
                onClick = onPreviewContext,
                variant = PluginButtonVariant.GHOST,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginButton(
                text = "保存配置",
                onClick = onSave,
                variant = PluginButtonVariant.PRIMARY,
            )
            Spacer(modifier = Modifier.weight(1f))
            PluginButton(
                text = "清除配置与历史",
                onClick = onClearAll,
                variant = PluginButtonVariant.DANGER_OUTLINE,
            )
        }
    }
}

@Composable
private fun EmptyChatWelcome(
    includeCampusContext: Boolean,
    onSelectPrompt: (String) -> Unit,
    onEnableContextAndPreview: () -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "开始你的学习与日程对话",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.textPrimary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "支持 OpenAI / DeepSeek / Moonshot / 本地 Ollama 接口，可按需结合本地课表与日程回答规划问题。",
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = t.textSecondary,
        )
        Spacer(modifier = Modifier.height(14.dp))

        if (!includeCampusContext) {
            PluginButton(
                text = "开启课表与日程上下文并预览",
                onClick = onEnableContextAndPreview,
                variant = PluginButtonVariant.OUTLINE,
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        Column(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "试试这样问：",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = t.textMuted,
            )
            for (prompt in AiAssistantController.QUICK_STARTER_PROMPTS) {
                val interaction = remember(prompt) { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val shape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (hovered) t.hoverSurface else t.card, shape)
                        .border(1.dp, if (hovered) t.borderStrong else t.border, shape)
                        .hoverable(interaction)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSelectPrompt(prompt) },
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = prompt,
                        fontSize = 13.sp,
                        color = t.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "发送 →",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = t.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: ChatMessage,
    isLastAssistant: Boolean,
    isStreamingGlobal: Boolean,
    isCopied: Boolean,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
) {
    val t = pluginUiTokens()
    val isUser = message.role == ChatRole.USER

    val bubbleBg = when {
        message.isError -> t.dangerBg
        isUser -> t.selectedSurface
        else -> t.card
    }
    val bubbleBorder = when {
        message.isError -> t.dangerText.copy(alpha = 0.35f)
        isUser -> t.primaryBorder
        else -> t.border
    }
    val timeLabel = remember(message.createdAtMillis) {
        MSG_TIME_FMT.format(Instant.ofEpochMilli(message.createdAtMillis).atZone(ZoneId.systemDefault()))
    }
    val bubbleShape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 160.dp, max = if (isUser) 600.dp else 720.dp)
                .clip(bubbleShape)
                .background(bubbleBg, bubbleShape)
                .border(1.dp, bubbleBorder, bubbleShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (isUser) "你" else "AI 助手",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isUser) t.primary else t.textPrimary,
                )
                Text(
                    text = timeLabel,
                    fontSize = 11.sp,
                    color = t.textMuted,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                if (isUser && message.contextAttached) {
                    PluginBadge(
                        text = "含日程上下文",
                        tone = PluginBadgeTone.SUCCESS,
                    )
                }
                if (message.isStreaming) {
                    PluginBadge(
                        text = "生成中…",
                        tone = PluginBadgeTone.INFO,
                    )
                }
            }

            if (message.isStreaming && message.content.isBlank()) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = t.primary,
                    backgroundColor = t.primary.copy(alpha = 0.12f),
                )
            } else {
                SelectionContainer {
                    Text(
                        text = message.content,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = if (message.isError) t.dangerText else t.textPrimary,
                    )
                }
                if (message.isStreaming) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = t.primary,
                        backgroundColor = t.primary.copy(alpha = 0.12f),
                    )
                }
            }

            if (!isUser && !message.isStreaming && message.content.isNotBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginButton(
                        text = if (isCopied) "已复制" else "复制",
                        onClick = onCopy,
                        variant = PluginButtonVariant.GHOST,
                        height = 26.dp,
                    )
                    if (isLastAssistant && !isStreamingGlobal) {
                        PluginButton(
                            text = "重新生成",
                            onClick = onRegenerate,
                            variant = PluginButtonVariant.GHOST,
                            height = 26.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextPreviewOverlay(
    snapshot: CampusContextSnapshot,
    includeCampusContext: Boolean,
    onToggleContext: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClose)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .clip(shape)
                .background(t.elevated, shape)
                .border(1.dp, t.border, shape)
                .clickable(enabled = false) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "将发送的本地上下文预览",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    Text(
                        text = "${snapshot.sourceNote} · 今日课程 ${snapshot.todayCourses.size} 节 · 未来课程 ${snapshot.upcomingWeekCourses.size} 节 · 待办 DDL ${snapshot.activeAgendaCount} 条",
                        fontSize = 12.sp,
                        color = t.textMuted,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
                PluginButton(
                    text = "关闭",
                    onClick = onClose,
                    variant = PluginButtonVariant.GHOST,
                )
            }

            Divider(color = t.border, thickness = 1.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(
                    checked = includeCampusContext,
                    onCheckedChange = onToggleContext,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = t.primary,
                        checkedTrackColor = t.primary.copy(alpha = 0.4f),
                    ),
                )
                Text(
                    text = if (includeCampusContext) "当前状态：发送消息时自动附带以下摘要" else "当前状态：已关闭（不会发送以下内容）",
                    fontSize = 13.sp,
                    color = t.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                PluginButton(
                    text = "刷新快照",
                    onClick = onRefresh,
                    variant = PluginButtonVariant.OUTLINE,
                )
            }

            val previewShape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(previewShape)
                    .background(t.subtleSurface, previewShape)
                    .border(1.dp, t.border, previewShape)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = snapshot.renderedPromptBlock,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = t.textPrimary,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }

            Text(
                text = "隐私承诺：仅附带上述可见文本，不包含你的账号密码、Cookie 或 API 凭据。",
                fontSize = 12.sp,
                color = t.textMuted,
            )
        }
    }
}

private fun copyToClipboard(text: String): Boolean = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    clipboard.setContents(StringSelection(text), null)
    true
}.getOrDefault(false)
