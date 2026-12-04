package com.stupidtree.hita.desktop.ai.model

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus

/**
 * 常用 OpenAI 兼容服务端预设。
 */
data class AiProviderPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
    val requiresCredential: Boolean = true,
)

/**
 * AI 助手端点与隐私偏好配置。
 *
 * 注意：[toString] 明确屏蔽 [credential] 原文，防止意外落入异常堆栈或日志。
 */
data class AiEndpointConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
    val model: String = DEFAULT_MODEL,
    val credential: String = "",
    val includeCampusContext: Boolean = false,
) {
    val hasCredential: Boolean
        get() = credential.isNotBlank()

    fun normalized(): AiEndpointConfig = copy(
        baseUrl = baseUrl.trim().ifEmpty { DEFAULT_BASE_URL }.trimEnd('/'),
        model = model.trim().ifEmpty { DEFAULT_MODEL },
        credential = credential.trim(),
    )

    override fun toString(): String {
        val redacted = if (credential.isBlank()) "<empty>" else "<redacted:${credential.length}>"
        return "AiEndpointConfig(baseUrl='$baseUrl', model='$model', credential=$redacted, includeCampusContext=$includeCampusContext)"
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_MODEL = "gpt-4o-mini"

        val PRESETS: List<AiProviderPreset> = listOf(
            AiProviderPreset(
                id = "openai",
                label = "OpenAI",
                baseUrl = "https://api.openai.com/v1",
                defaultModel = "gpt-4o-mini",
                requiresCredential = true,
            ),
            AiProviderPreset(
                id = "deepseek",
                label = "DeepSeek",
                baseUrl = "https://api.deepseek.com/v1",
                defaultModel = "deepseek-chat",
                requiresCredential = true,
            ),
            AiProviderPreset(
                id = "moonshot",
                label = "Moonshot",
                baseUrl = "https://api.moonshot.cn/v1",
                defaultModel = "moonshot-v1-8k",
                requiresCredential = true,
            ),
            AiProviderPreset(
                id = "ollama",
                label = "Ollama 本地",
                baseUrl = "http://localhost:11434/v1",
                defaultModel = "qwen2.5:7b",
                requiresCredential = false,
            ),
        )
    }
}

enum class ChatRole(val wireValue: String) {
    SYSTEM("system"),
    USER("user"),
    ASSISTANT("assistant"),
    ;

    companion object {
        fun fromWire(raw: String?): ChatRole =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: USER
    }
}

/** 单条对话消息。 */
data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val content: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
    val contextAttached: Boolean = false,
)

/** 发送给 OpenAI 兼容 `/chat/completions` 接口的最小消息结构。 */
data class ChatWireMessage(
    val role: String,
    val content: String,
)

enum class AiErrorKind {
    CONFIG_INVALID,
    UNAUTHORIZED,
    RATE_LIMITED,
    SERVER_ERROR,
    HTTP_ERROR,
    TIMEOUT,
    NETWORK_ERROR,
    CANCELLED,
    PARSE_ERROR,
}

class AiClientException(
    val kind: AiErrorKind,
    val statusCode: Int? = null,
    override val message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** 从宿主本地 SQLite（只读）提取的单节课程摘要。 */
data class CampusCourseSnapshot(
    val name: String,
    val place: String?,
    val teacher: String?,
    val fromMillis: Long,
    val toMillis: Long,
    val fromNumber: Int,
    val lastNumber: Int,
    val type: String = "CLASS",
)

/** 经过排序与过期状态归一的日程 / DDL 条目。 */
data class CampusAgendaEntry(
    val item: DesktopAgendaItem,
    val effectiveStatus: DesktopAgendaStatus,
)

/**
 * 聚合后的本地校园日程上下文快照（用于预览与系统提示词注入）。
 */
data class CampusContextSnapshot(
    val generatedAtMillis: Long,
    val dateLabel: String,
    val weekdayLabel: String,
    val currentTimeLabel: String,
    val timetableName: String?,
    val todayCourses: List<CampusCourseSnapshot>,
    val upcomingWeekCourses: List<CampusCourseSnapshot>,
    val agendaEntries: List<CampusAgendaEntry>,
    val timetableAvailable: Boolean,
    val sourceNote: String,
    val renderedPromptBlock: String,
) {
    val activeAgendaCount: Int
        get() = agendaEntries.count { it.effectiveStatus != DesktopAgendaStatus.DONE }
}
