package com.stupidtree.hita.desktop.ai.security

import com.stupidtree.hita.desktop.kit.SafeLog

/**
 * 凭据脱敏与日志防护工具。
 *
 * 任何写入 `ctx.logger`、界面错误提示或异常消息的文本都应经过 [redact] 处理，
 * 确保用户配置的 API 凭据或 HTTP Bearer 头永远不会泄露。
 */
object AiSecretRedactor {
    private val BEARER_PATTERN = Regex("""(?i)Bearer\s+[A-Za-z0-9._~+/=-]{4,}""")
    private val AUTH_HEADER_PATTERN = Regex("""(?i)(Authorization\s*[:=]\s*)([^\r\n,;"']+)""")

    fun redact(text: String, credential: String? = null): String {
        if (text.isEmpty()) return text
        var result = text
        val trimmedCred = credential?.trim().orEmpty()
        if (trimmedCred.length >= 4) {
            result = result.replace(trimmedCred, "[REDACTED]")
        }
        result = BEARER_PATTERN.replace(result, "Bearer [REDACTED]")
        result = AUTH_HEADER_PATTERN.replace(result) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
        return SafeLog.redactForLog(result)
    }

    /** 用于 UI 状态摘要展示的掩码（不暴露中间字符）。 */
    fun maskForDisplay(credential: String): String {
        val trimmed = credential.trim()
        if (trimmed.isEmpty()) return "未配置"
        if (trimmed.length <= 8) return "••••••"
        return "${trimmed.take(3)}••••••${trimmed.takeLast(3)}"
    }
}
