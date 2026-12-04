package com.stupidtree.hita.desktop.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.ai.AiAssistantController
import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import com.stupidtree.hita.desktop.ai.model.CampusContextSnapshot
import com.stupidtree.hita.desktop.ai.model.ChatMessage
import com.stupidtree.hita.desktop.ai.model.ChatRole
import com.stupidtree.hita.desktop.ai.security.AiSecretRedactor
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val MSG_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 桌面端 AI 助手 Compose 交互面板（自适应浅色与深色主题）。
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

    val colors = MaterialTheme.colors
    val isLight = colors.isLight
    val borderColor = colors.onSurface.copy(alpha = if (isLight) 0.14f else 0.18f)
    val mutedColor = colors.onSurface.copy(alpha = 0.66f)
    val subtleSurface = if (isLight) Color(0xFFF3F6FA) else Color(0xFF232833)

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. 顶部栏：标题、模型与上下文状态徽章、快捷操作
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(10.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "AI 助手",
                            style = MaterialTheme.typography.h6,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        StatusBadge(
                            text = uiState.config.model,
                            bg = colors.primary.copy(alpha = if (isLight) 0.11f else 0.22f),
                            fg = colors.primary,
                        )
                        StatusBadge(
                            text = if (uiState.config.includeCampusContext) "已附带本地课表/日程" else "仅对话（未附带日程）",
                            bg = if (uiState.config.includeCampusContext) {
                                colors.secondary.copy(alpha = if (isLight) 0.12f else 0.22f)
                            } else {
                                colors.onSurface.copy(alpha = 0.08f)
                            },
                            fg = if (uiState.config.includeCampusContext) colors.secondary else mutedColor,
                        )
                    }
                    Text(
                        text = "OpenAI 兼容接口 · 凭据状态：${AiSecretRedactor.maskForDisplay(uiState.config.credential)}",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = {
                        controller.refreshContextPreview()
                        showContextPreview = true
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text("预览上下文", fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = { configExpanded = !configExpanded },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(if (configExpanded) "收起配置" else "配置端点", fontSize = 12.sp)
                }

                if (uiState.messages.isNotEmpty()) {
                    TextButton(
                        onClick = { controller.clearHistory() },
                        enabled = !uiState.isStreaming,
                    ) {
                        Text("新对话", fontSize = 12.sp)
                    }
                }
            }

            // 2. 可折叠配置栏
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
                    borderColor = borderColor,
                    mutedColor = mutedColor,
                    subtleSurface = subtleSurface,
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

            // 3. 提示 / 错误横幅
            val banner = uiState.bannerMessage
            if (!banner.isNullOrBlank()) {
                val bannerBg = if (uiState.bannerIsError) {
                    colors.error.copy(alpha = if (isLight) 0.10f else 0.18f)
                } else {
                    colors.primary.copy(alpha = if (isLight) 0.08f else 0.16f)
                }
                val bannerBorder = if (uiState.bannerIsError) {
                    colors.error.copy(alpha = 0.40f)
                } else {
                    colors.primary.copy(alpha = 0.30f)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bannerBg, RoundedCornerShape(8.dp))
                        .border(1.dp, bannerBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = banner,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.body2,
                        color = if (uiState.bannerIsError) colors.error else colors.onSurface,
                    )
                    TextButton(onClick = { controller.dismissBanner() }) {
                        Text("关闭", fontSize = 12.sp)
                    }
                }
            }

            // 4. 多轮对话主体区域
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(subtleSurface, RoundedCornerShape(10.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(10.dp)),
            ) {
                if (uiState.messages.isEmpty()) {
                    EmptyChatWelcome(
                        includeCampusContext = uiState.config.includeCampusContext,
                        mutedColor = mutedColor,
                        borderColor = borderColor,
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
                        contentPadding = PaddingValues(14.dp),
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
                                borderColor = borderColor,
                                mutedColor = mutedColor,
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

            // 5. 快捷提问条 + 底部输入框与发送/停止按钮
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(10.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "快捷提问：",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                    for (prompt in AiAssistantController.QUICK_STARTER_PROMPTS) {
                        QuickPromptChip(
                            label = prompt,
                            enabled = !uiState.isStreaming,
                            borderColor = borderColor,
                            onClick = {
                                draftPrompt = ""
                                controller.sendMessage(prompt)
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = draftPrompt,
                        onValueChange = { draftPrompt = it },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp, max = 120.dp)
                            .onPreviewKeyEvent { event ->
                                if (
                                    event.type == KeyEventType.KeyDown &&
                                    event.key == Key.Enter &&
                                    (event.isCtrlPressed || event.isMetaPressed) &&
                                    !uiState.isStreaming &&
                                    draftPrompt.isNotBlank()
                                ) {
                                    val toSend = draftPrompt
                                    draftPrompt = ""
                                    controller.sendMessage(toSend)
                                    true
                                } else {
                                    false
                                }
                            },
                        placeholder = {
                            Text(
                                text = "输入问题，按 Ctrl+Enter 发送（例：今天下午几点在哪上课？）",
                                style = MaterialTheme.typography.body2,
                            )
                        },
                        maxLines = 4,
                    )

                    if (uiState.isStreaming) {
                        Button(
                            onClick = { controller.stopGeneration() },
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = colors.error,
                                contentColor = colors.onError,
                            ),
                            modifier = Modifier.height(52.dp),
                        ) {
                            Text("停止生成")
                        }
                    } else {
                        Button(
                            onClick = {
                                val toSend = draftPrompt.trim()
                                if (toSend.isNotEmpty()) {
                                    draftPrompt = ""
                                    controller.sendMessage(toSend)
                                }
                            },
                            enabled = draftPrompt.isNotBlank(),
                            modifier = Modifier.height(52.dp),
                        ) {
                            Text("发送")
                        }
                    }
                }
            }
        }

        // 6. 上下文预览弹窗（面板内模态层，确保离屏渲染与桌面窗口一致稳定）
        val previewSnapshot = uiState.contextPreview
        if (showContextPreview && previewSnapshot != null) {
            ContextPreviewOverlay(
                snapshot = previewSnapshot,
                includeCampusContext = uiState.config.includeCampusContext,
                borderColor = borderColor,
                mutedColor = mutedColor,
                onToggleContext = { enabled -> controller.setIncludeCampusContext(enabled) },
                onRefresh = { controller.refreshContextPreview() },
                onClose = { showContextPreview = false },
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
    borderColor: Color,
    mutedColor: Color,
    subtleSurface: Color,
    onApplyPreset: (com.stupidtree.hita.desktop.ai.model.AiProviderPreset) -> Unit,
    onSave: () -> Unit,
    onPreviewContext: () -> Unit,
    onClearCredential: () -> Unit,
    onClearAll: () -> Unit,
) {
    val colors = MaterialTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(10.dp))
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 预设快捷切换
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("服务预设：", style = MaterialTheme.typography.caption, color = mutedColor)
            for (preset in AiEndpointConfig.PRESETS) {
                val active = baseUrl.trim().trimEnd('/').equals(preset.baseUrl, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .background(
                            if (active) colors.primary.copy(alpha = 0.14f) else subtleSurface,
                            RoundedCornerShape(6.dp),
                        )
                        .border(
                            1.dp,
                            if (active) colors.primary.copy(alpha = 0.55f) else borderColor,
                            RoundedCornerShape(6.dp),
                        )
                        .clickable { onApplyPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.caption,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) colors.primary else colors.onSurface,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                label = { Text("Base URL（兼容 /chat/completions）") },
                singleLine = true,
                modifier = Modifier.weight(1.4f),
            )
            OutlinedTextField(
                value = model,
                onValueChange = onModelChange,
                label = { Text("模型名称") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = credential,
                onValueChange = onCredentialChange,
                label = { Text("API 凭据（仅保存在插件受限目录，本地 Ollama 可留空）") },
                singleLine = true,
                visualTransformation = if (credentialVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onToggleCredentialVisible) {
                Text(if (credentialVisible) "隐藏" else "显示", fontSize = 12.sp)
            }
            if (hasSavedCredential || credential.isNotBlank()) {
                TextButton(onClick = onClearCredential) {
                    Text("清除凭据", fontSize = 12.sp, color = colors.error)
                }
            }
        }

        Divider(color = borderColor)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Switch(
                checked = includeCampusContext,
                onCheckedChange = onToggleCampusContext,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "附带本地课表与今日日程 / DDL 上下文",
                    style = MaterialTheme.typography.body2,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "开启后仅发送今日/本周课程与插件 DDL 摘要，可随时预览发送内容",
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                )
            }
            TextButton(onClick = onPreviewContext) {
                Text("查看预览", fontSize = 12.sp)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onSave) {
                Text("保存配置")
            }
            Spacer(modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = onClearAll,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            ) {
                Text("清除配置与历史", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun EmptyChatWelcome(
    includeCampusContext: Boolean,
    mutedColor: Color,
    borderColor: Color,
    onSelectPrompt: (String) -> Unit,
    onEnableContextAndPreview: () -> Unit,
) {
    val colors = MaterialTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "OH-MY-HITA 桌面 AI 助手",
            style = MaterialTheme.typography.h6,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "支持 OpenAI / DeepSeek / Moonshot / Ollama 本地兼容接口，按需结合本地课表与今日日程回答学习规划问题。",
            style = MaterialTheme.typography.body2,
            color = mutedColor,
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (!includeCampusContext) {
            OutlinedButton(onClick = onEnableContextAndPreview) {
                Text("开启课表与日程上下文并预览")
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        Column(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "试试这样问：",
                style = MaterialTheme.typography.caption,
                fontWeight = FontWeight.Medium,
                color = mutedColor,
            )
            for (prompt in AiAssistantController.QUICK_STARTER_PROMPTS) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                        .clickable { onSelectPrompt(prompt) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.body2,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "发送 →",
                        style = MaterialTheme.typography.caption,
                        color = colors.primary,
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
    borderColor: Color,
    mutedColor: Color,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val isLight = colors.isLight
    val isUser = message.role == ChatRole.USER

    val bubbleBg = when {
        message.isError -> colors.error.copy(alpha = if (isLight) 0.10f else 0.18f)
        isUser -> colors.primary.copy(alpha = if (isLight) 0.12f else 0.24f)
        else -> colors.surface
    }
    val bubbleBorder = when {
        message.isError -> colors.error.copy(alpha = 0.42f)
        isUser -> colors.primary.copy(alpha = 0.32f)
        else -> borderColor
    }
    val timeLabel = remember(message.createdAtMillis) {
        MSG_TIME_FMT.format(Instant.ofEpochMilli(message.createdAtMillis).atZone(ZoneId.systemDefault()))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 180.dp, max = if (isUser) 620.dp else 720.dp)
                .background(bubbleBg, RoundedCornerShape(10.dp))
                .border(1.dp, bubbleBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (isUser) "你" else "AI 助手",
                    style = MaterialTheme.typography.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isUser) colors.primary else colors.onSurface,
                )
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                )
                if (isUser && message.contextAttached) {
                    StatusBadge(
                        text = "含日程上下文",
                        bg = colors.secondary.copy(alpha = if (isLight) 0.12f else 0.22f),
                        fg = colors.secondary,
                    )
                }
                if (message.isStreaming) {
                    StatusBadge(
                        text = "生成中…",
                        bg = colors.primary.copy(alpha = if (isLight) 0.12f else 0.22f),
                        fg = colors.primary,
                    )
                }
            }

            if (message.isStreaming && message.content.isBlank()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
            } else {
                SelectionContainer {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.body2,
                        color = if (message.isError) colors.error else colors.onSurface,
                        lineHeight = 20.sp,
                    )
                }
                if (message.isStreaming) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }
            }

            if (!isUser && !message.isStreaming && message.content.isNotBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onCopy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(if (isCopied) "已复制" else "复制", fontSize = 11.sp)
                    }
                    if (isLastAssistant && !isStreamingGlobal) {
                        TextButton(
                            onClick = onRegenerate,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("重新生成", fontSize = 11.sp)
                        }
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
    borderColor: Color,
    mutedColor: Color,
    onToggleContext: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colors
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
                .background(colors.surface, RoundedCornerShape(12.dp))
                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                .clickable(enabled = false) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "将发送的本地上下文预览",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${snapshot.sourceNote} · 今日课程 ${snapshot.todayCourses.size} 节 · 未来课程 ${snapshot.upcomingWeekCourses.size} 节 · 待办 DDL ${snapshot.activeAgendaCount} 条",
                        style = MaterialTheme.typography.caption,
                        color = mutedColor,
                    )
                }
                TextButton(onClick = onClose) {
                    Text("关闭")
                }
            }

            Divider(color = borderColor)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(
                    checked = includeCampusContext,
                    onCheckedChange = onToggleContext,
                )
                Text(
                    text = if (includeCampusContext) "当前状态：发送消息时自动附带以下摘要" else "当前状态：已关闭（不会发送以下内容）",
                    style = MaterialTheme.typography.body2,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = onRefresh,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("刷新快照", fontSize = 12.sp)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(colors.onSurface.copy(alpha = 0.04f), RoundedCornerShape(8.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = snapshot.renderedPromptBlock,
                        style = MaterialTheme.typography.body2.copy(fontFamily = FontFamily.Monospace),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = colors.onSurface,
                    )
                }
            }

            Text(
                text = "隐私承诺：仅附带上述可见文本，不包含你的账号密码、Cookie 或 API 凭据。",
                style = MaterialTheme.typography.caption,
                color = mutedColor,
            )
        }
    }
}

@Composable
private fun QuickPromptChip(
    label: String,
    enabled: Boolean,
    borderColor: Color,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colors
    Box(
        modifier = Modifier
            .background(colors.primary.copy(alpha = if (enabled) 0.08f else 0.04f), RoundedCornerShape(14.dp))
            .border(1.dp, if (enabled) colors.primary.copy(alpha = 0.30f) else borderColor, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.caption,
            color = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.45f),
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusBadge(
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
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

private fun copyToClipboard(text: String): Boolean = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    clipboard.setContents(StringSelection(text), null)
    true
}.getOrDefault(false)
