package com.stupidtree.hita.desktop.ai

import com.stupidtree.hita.desktop.ai.client.AiRequestHandle
import com.stupidtree.hita.desktop.ai.client.OpenAiChatClient
import com.stupidtree.hita.desktop.ai.context.CampusContextCollector
import com.stupidtree.hita.desktop.ai.model.AiClientException
import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import com.stupidtree.hita.desktop.ai.model.AiErrorKind
import com.stupidtree.hita.desktop.ai.model.AiProviderPreset
import com.stupidtree.hita.desktop.ai.model.CampusContextSnapshot
import com.stupidtree.hita.desktop.ai.model.ChatMessage
import com.stupidtree.hita.desktop.ai.model.ChatRole
import com.stupidtree.hita.desktop.ai.model.ChatWireMessage
import com.stupidtree.hita.desktop.ai.security.AiSecretRedactor
import com.stupidtree.hita.desktop.ai.store.AiConfigStore
import com.stupidtree.hita.desktop.ai.store.AiHistoryStore
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.kit.DesktopPluginScope
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicReference

data class AiUiState(
    val config: AiEndpointConfig = AiEndpointConfig(),
    val messages: List<ChatMessage> = emptyList(),
    val isStreaming: Boolean = false,
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
    val contextPreview: CampusContextSnapshot? = null,
)

/**
 * 桌面端 AI 助手核心控制器：管理端点配置、本地日程上下文、多轮对话历史、SSE 流式请求与生命周期释放。
 *
 * 线程安全与隐私契约：
 * - 所有网络请求在独立守护线程池执行，绝不阻塞 Compose UI 线程；
 * - 插件卸载时调用 [shutdown]，立即中断在途请求并关闭线程池；
 * - 任何写入 [logger] 或 [AiUiState.bannerMessage] 的文本均经过 [AiSecretRedactor.redact]，严禁泄露 API 凭据。
 */
class AiAssistantController(
    private val configStore: AiConfigStore,
    private val historyStore: AiHistoryStore,
    private val contextCollector: CampusContextCollector,
    private val chatClient: OpenAiChatClient = OpenAiChatClient(),
    private val logger: DesktopLogger,
    private val executor: ExecutorService? = null,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val stateLock = Any()
    private val listeners = CopyOnWriteArrayList<(AiUiState) -> Unit>()
    private val activeHandle = AtomicReference<AiRequestHandle?>(null)
    private val scope: DesktopPluginScope? = if (executor == null) {
        DesktopPluginScope(name = "desktop-ai", dispatcher = Dispatchers.IO, logger = logger)
    } else {
        null
    }

    @Volatile
    private var closed = false

    @Volatile
    private var state: AiUiState = AiUiState(
        config = configStore.load(),
        messages = historyStore.load(),
    )

    fun currentState(): AiUiState = state

    fun addStateListener(listener: (AiUiState) -> Unit): AutoCloseable {
        listeners += listener
        listener(state)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun saveConfig(
        baseUrl: String,
        model: String,
        credential: String,
        includeCampusContext: Boolean,
    ): Boolean {
        val candidate = AiEndpointConfig(
            baseUrl = baseUrl,
            model = model,
            credential = credential,
            includeCampusContext = includeCampusContext,
        ).normalized()

        val validation = runCatching {
            OpenAiChatClient.resolveCompletionsUri(candidate.baseUrl)
            if (candidate.model.isBlank()) {
                throw AiClientException(AiErrorKind.CONFIG_INVALID, message = "模型名称不能为空")
            }
        }
        if (validation.isFailure) {
            val msg = validation.exceptionOrNull()?.message ?: "端点配置无效"
            updateState { it.copy(bannerMessage = msg, bannerIsError = true) }
            return false
        }

        configStore.save(candidate)
        updateState {
            it.copy(
                config = candidate,
                bannerMessage = "已保存 AI 端点配置（模型：${candidate.model}）",
                bannerIsError = false,
            )
        }
        logger.info("AI endpoint config updated (model=${candidate.model}, context=${candidate.includeCampusContext})")
        return true
    }

    fun applyPreset(preset: AiProviderPreset) {
        val current = state.config
        val updated = current.copy(
            baseUrl = preset.baseUrl,
            model = preset.defaultModel,
        ).normalized()
        configStore.save(updated)
        updateState {
            it.copy(
                config = updated,
                bannerMessage = "已切换为 ${preset.label} 预设（${preset.defaultModel}）",
                bannerIsError = false,
            )
        }
    }

    fun setIncludeCampusContext(enabled: Boolean) {
        val updated = state.config.copy(includeCampusContext = enabled)
        configStore.save(updated)
        updateState {
            it.copy(
                config = updated,
                bannerMessage = if (enabled) {
                    "已开启本地课表与日程上下文注入（发送前可随时预览）"
                } else {
                    "已关闭本地课表与日程上下文注入"
                },
                bannerIsError = false,
            )
        }
    }

    fun clearCredentialOnly() {
        configStore.clearCredential()
        val updated = state.config.copy(credential = "")
        updateState {
            it.copy(
                config = updated,
                bannerMessage = "已从本地安全存储清除 API 凭据",
                bannerIsError = false,
            )
        }
        logger.info("AI credential cleared from local storage")
    }

    /** 一键清除所有本地配置、凭据与对话历史。 */
    fun clearConfigAndHistory() {
        stopGeneration()
        configStore.clearAll()
        historyStore.clear()
        updateState {
            AiUiState(
                config = AiEndpointConfig(),
                messages = emptyList(),
                isStreaming = false,
                bannerMessage = "已一键清除所有配置、凭据与对话历史",
                bannerIsError = false,
                contextPreview = null,
            )
        }
        logger.info("AI config, credential and chat history wiped")
    }

    fun clearHistory() {
        stopGeneration()
        historyStore.clear()
        updateState {
            it.copy(
                messages = emptyList(),
                bannerMessage = "已清空当前对话历史",
                bannerIsError = false,
            )
        }
    }

    fun refreshContextPreview(): CampusContextSnapshot {
        val snapshot = contextCollector.collect()
        updateState { it.copy(contextPreview = snapshot) }
        return snapshot
    }

    fun dismissBanner() {
        updateState { it.copy(bannerMessage = null, bannerIsError = false) }
    }

    fun sendMessage(rawUserText: String) {
        if (closed) return
        val userText = rawUserText.trim()
        if (userText.isEmpty()) return

        val snapshotState = state
        if (snapshotState.isStreaming) {
            updateState { it.copy(bannerMessage = "正在生成回复，请先等待完成或点击「停止」", bannerIsError = false) }
            return
        }

        val activeConfig = snapshotState.config.normalized()
        val uriCheck = runCatching { OpenAiChatClient.resolveCompletionsUri(activeConfig.baseUrl) }
        if (uriCheck.isFailure) {
            val msg = uriCheck.exceptionOrNull()?.message ?: "请先配置有效的 Base URL"
            updateState { it.copy(bannerMessage = msg, bannerIsError = true) }
            return
        }

        val now = clockMillis()
        val userMsg = ChatMessage(
            id = "u-${UUID.randomUUID()}",
            role = ChatRole.USER,
            content = userText,
            createdAtMillis = now,
            contextAttached = activeConfig.includeCampusContext,
        )
        val assistantMsgId = "a-${UUID.randomUUID()}"
        val placeholderAssistant = ChatMessage(
            id = assistantMsgId,
            role = ChatRole.ASSISTANT,
            content = "",
            createdAtMillis = now + 1,
            isStreaming = true,
        )

        val historyBefore = snapshotState.messages
        val updatedMessages = historyBefore + userMsg + placeholderAssistant
        updateState {
            it.copy(
                messages = updatedMessages,
                isStreaming = true,
                bannerMessage = null,
                bannerIsError = false,
            )
        }
        historyStore.save(historyBefore + userMsg)

        executeCompletionAsync(
            config = activeConfig,
            conversationHistory = historyBefore + userMsg,
            assistantMessageId = assistantMsgId,
        )
    }

    fun regenerateLastReply() {
        if (closed) return
        val snapshotState = state
        if (snapshotState.isStreaming) return

        val lastUserIdx = snapshotState.messages.indexOfLast { it.role == ChatRole.USER }
        if (lastUserIdx < 0) return

        val baseMessages = snapshotState.messages.take(lastUserIdx + 1)
        val assistantMsgId = "a-${UUID.randomUUID()}"
        val placeholder = ChatMessage(
            id = assistantMsgId,
            role = ChatRole.ASSISTANT,
            content = "",
            createdAtMillis = clockMillis(),
            isStreaming = true,
        )
        val activeConfig = snapshotState.config.normalized()
        updateState {
            it.copy(
                messages = baseMessages + placeholder,
                isStreaming = true,
                bannerMessage = null,
                bannerIsError = false,
            )
        }
        executeCompletionAsync(
            config = activeConfig,
            conversationHistory = baseMessages,
            assistantMessageId = assistantMsgId,
        )
    }

    fun stopGeneration() {
        val handle = activeHandle.getAndSet(null)
        handle?.cancel()
        if (state.isStreaming) {
            finalizeStreamingMessages(bannerMessage = "已停止生成", bannerIsError = false)
        }
    }

    fun shutdown() {
        closed = true
        activeHandle.getAndSet(null)?.cancel()
        listeners.clear()
        scope?.close()
        executor?.let { runCatching { it.shutdownNow() } }
    }

    private fun executeCompletionAsync(
        config: AiEndpointConfig,
        conversationHistory: List<ChatMessage>,
        assistantMessageId: String,
    ) {
        val handle = AiRequestHandle()
        activeHandle.getAndSet(handle)?.cancel()

        runCatching {
            val task = {
                runCompletionTask(config, conversationHistory, assistantMessageId, handle)
            }
            if (executor != null) {
                executor.execute(task)
            } else {
                scope?.launch { task() }
                    ?: error("desktop-ai scope unavailable")
            }
        }.onFailure { err ->
            activeHandle.compareAndSet(handle, null)
            val safeMsg = AiSecretRedactor.redact(err.message ?: "后台任务调度失败", config.credential)
            finishAssistantWithError(assistantMessageId, safeMsg)
        }
    }

    private fun runCompletionTask(
        config: AiEndpointConfig,
        conversationHistory: List<ChatMessage>,
        assistantMessageId: String,
        handle: AiRequestHandle,
    ) {
        val wireMessages = buildWireMessages(config, conversationHistory)
        val accumulated = StringBuilder()

        try {
            val fullText = chatClient.chatCompletion(
                config = config,
                messages = wireMessages,
                preferStreaming = true,
                cancelHandle = handle,
                onDelta = { delta ->
                    if (delta.isNotEmpty() && !handle.isCancelled && !closed) {
                        accumulated.append(delta)
                        val currentText = accumulated.toString()
                        updateAssistantContent(assistantMessageId, currentText, isStreaming = true)
                    }
                },
            )
            if (handle.isCancelled || closed) return

            val finalText = fullText.ifBlank { accumulated.toString() }.ifBlank { "（模型未返回有效文本内容）" }
            finishAssistantSuccess(assistantMessageId, finalText)
        } catch (e: CancellationException) {
            if (!closed) {
                finalizeStreamingMessages(bannerMessage = "已停止生成", bannerIsError = false)
            }
            throw e
        } catch (e: AiClientException) {
            if (e.kind == AiErrorKind.CANCELLED || handle.isCancelled || closed) {
                if (!closed) {
                    finalizeStreamingMessages(bannerMessage = "已停止生成", bannerIsError = false)
                }
                return
            }
            val safeMessage = AiSecretRedactor.redact(e.message, config.credential)
            SafeLog.warn(logger, "AI completion failed (kind=${e.kind}, status=${e.statusCode}): $safeMessage")
            finishAssistantWithError(assistantMessageId, safeMessage)
        } catch (t: Throwable) {
            if (handle.isCancelled || closed) return
            val safeMessage = AiSecretRedactor.redact(t.message ?: t.javaClass.simpleName, config.credential)
            SafeLog.error(logger, "Unexpected AI completion error: $safeMessage")
            finishAssistantWithError(assistantMessageId, "请求异常：$safeMessage")
        } finally {
            activeHandle.compareAndSet(handle, null)
        }
    }

    private fun buildWireMessages(
        config: AiEndpointConfig,
        conversationHistory: List<ChatMessage>,
    ): List<ChatWireMessage> {
        val wire = mutableListOf<ChatWireMessage>()
        if (config.includeCampusContext) {
            val snapshot = contextCollector.collect()
            updateState { it.copy(contextPreview = snapshot) }
            wire += ChatWireMessage(
                role = ChatRole.SYSTEM.wireValue,
                content = contextCollector.buildSystemPrompt(snapshot),
            )
        } else {
            wire += ChatWireMessage(
                role = ChatRole.SYSTEM.wireValue,
                content = DEFAULT_SYSTEM_PROMPT,
            )
        }

        val recentTurns = conversationHistory
            .filter { it.role != ChatRole.SYSTEM && !it.isError && it.content.isNotBlank() }
            .takeLast(MAX_CONTEXT_TURNS)
        for (msg in recentTurns) {
            wire += ChatWireMessage(role = msg.role.wireValue, content = msg.content)
        }
        return wire
    }

    private fun updateAssistantContent(messageId: String, content: String, isStreaming: Boolean) {
        updateState { current ->
            val nextMessages = current.messages.map { msg ->
                if (msg.id == messageId) msg.copy(content = content, isStreaming = isStreaming) else msg
            }
            current.copy(messages = nextMessages)
        }
    }

    private fun finishAssistantSuccess(messageId: String, finalContent: String) {
        val next = updateState { current ->
            val nextMessages = current.messages.map { msg ->
                if (msg.id == messageId) {
                    msg.copy(content = finalContent, isStreaming = false, isError = false)
                } else {
                    msg
                }
            }
            current.copy(messages = nextMessages, isStreaming = false)
        }
        historyStore.save(next.messages)
    }

    private fun finishAssistantWithError(messageId: String, errorText: String) {
        val next = updateState { current ->
            val nextMessages = current.messages.map { msg ->
                if (msg.id == messageId) {
                    val content = if (msg.content.isBlank()) errorText else "${msg.content}\n\n[中断] $errorText"
                    msg.copy(content = content, isStreaming = false, isError = true)
                } else {
                    msg
                }
            }
            current.copy(
                messages = nextMessages,
                isStreaming = false,
                bannerMessage = errorText,
                bannerIsError = true,
            )
        }
        historyStore.save(next.messages)
    }

    private fun finalizeStreamingMessages(bannerMessage: String?, bannerIsError: Boolean) {
        val next = updateState { current ->
            val nextMessages = current.messages.mapNotNull { msg ->
                if (!msg.isStreaming) {
                    msg
                } else if (msg.content.isBlank()) {
                    null
                } else {
                    msg.copy(isStreaming = false)
                }
            }
            current.copy(
                messages = nextMessages,
                isStreaming = false,
                bannerMessage = bannerMessage,
                bannerIsError = bannerIsError,
            )
        }
        historyStore.save(next.messages)
    }

    private fun updateState(transform: (AiUiState) -> AiUiState): AiUiState {
        val updated = synchronized(stateLock) {
            val next = transform(state)
            state = next
            next
        }
        for (listener in listeners) {
            runCatching { listener(updated) }
        }
        return updated
    }

    companion object {
        private const val MAX_CONTEXT_TURNS = 20
        private const val DEFAULT_SYSTEM_PROMPT =
            "你是 OH-MY-HITA 桌面端 AI 助手，回答简洁、准确、条理清晰，默认使用中文。"

        val QUICK_STARTER_PROMPTS: List<String> = listOf(
            "今天接下来有哪些课？",
            "本周最紧急的 DDL 是什么？",
            "帮我规划今晚复习时间",
            "总结一下本周的课程与作业安排",
        )
    }
}
