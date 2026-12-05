package com.stupidtree.hita.desktop.hiagent

/**
 * 哈工大智能体平台（`agent.hit.edu.cn` / HiAgent）会话凭据。
 *
 * 安全约束：[toString] 严格脱敏，绝不输出 [cookies] 值或 [csrfToken] 明文。
 */
data class HiAgentSession(
    val baseUrl: String,
    val cookies: Map<String, String>,
    val csrfToken: String,
    val verifiedAtMillis: Long = 0L,
    val userName: String? = null,
    val displayName: String? = null,
    val roleName: String? = null,
    val tenantId: String? = null,
    val tenantName: String? = null,
) {
    fun cookieHeaderValue(): String =
        cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .joinToString("; ") { (k, v) -> "$k=$v" }

    override fun toString(): String =
        "HiAgentSession(baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, hasCsrf=${csrfToken.isNotBlank()}, " +
            "userName=${userName.orEmpty()}, roleName=${roleName.orEmpty()}, tenantId=${tenantId.orEmpty()}, " +
            "verifiedAtMillis=$verifiedAtMillis)"
}

data class HiAgentCsrfBundle(
    val cookies: Map<String, String>,
    val csrfToken: String,
) {
    override fun toString(): String =
        "HiAgentCsrfBundle(cookieKeys=${cookies.keys.sorted()}, hasCsrf=${csrfToken.isNotBlank()})"
}

data class HiAgentUserInfo(
    val id: String? = null,
    val tenantId: String? = null,
    val tenantName: String? = null,
    val userName: String? = null,
    val displayName: String? = null,
    val roleName: String? = null,
    val source: String? = null,
    val status: Int? = null,
)

data class HiAgentCategory(
    val code: String,
    val name: String,
)

data class HiAgentAppSummary(
    val appId: String,
    val name: String,
    val description: String = "",
    val appType: String = "Chat",
    val authType: String = "",
    val modelId: String = "",
    val modelName: String = "",
    val categories: List<HiAgentCategory> = emptyList(),
    val isFavorite: Boolean = false,
    val workspaceId: String = "",
    val agentMode: String = "",
    val useCount: Int = 0,
    val chatCount: Int = 0,
    val submitUserName: String = "",
    val submitTime: String = "",
)

data class HiAgentAppPage(
    val total: Int,
    val items: List<HiAgentAppSummary>,
)

data class HiAgentAppDetail(
    val appId: String,
    val name: String,
    val agentMode: String = "",
    val appWorkspaceId: String = "",
    val appType: String = "Chat",
    val openMessage: String = "",
    val openQueries: List<String> = emptyList(),
    val modelName: String = "",
    val appKey: String = "",
    val suggestEnabled: Boolean = false,
    val httpRunnable: Boolean = false,
    val apiRunnable: Boolean = false,
    val websdkRunnable: Boolean = false,
    val mcpRunnable: Boolean = false,
)

enum class HiAgentChatRole {
    USER,
    ASSISTANT,
    SYSTEM,
}

data class HiAgentChatMessage(
    val id: String,
    val role: HiAgentChatRole,
    val content: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

data class HiAgentConversation(
    val conversationId: String?,
    val appId: String,
    val messages: List<HiAgentChatMessage>,
)

data class HiAgentChatReply(
    val conversationId: String,
    val answer: String,
    val suggestedQuestions: List<String> = emptyList(),
)

/**
 * 火山引擎 AI Gateway 短期 JWT 令牌（`/api/bypass/app/aigw/v1/token?provider=volc`）。
 *
 * 安全约束：[toString] 严格脱敏，绝不输出 [token] 明文。
 */
data class HiAgentGatewayToken(
    val provider: String = "volc",
    val token: String,
    val appKey: String = "",
    val issuedAtMillis: Long = System.currentTimeMillis(),
    val expiresInSeconds: Long = 3600L,
) {
    fun maskedPreview(): String = maskJwt(token)

    fun isLikelyExpired(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val ttlMillis = expiresInSeconds.coerceAtLeast(60L) * 1000L
        return nowMillis - issuedAtMillis >= (ttlMillis - 60_000L)
    }

    override fun toString(): String =
        "HiAgentGatewayToken(provider=$provider, hasToken=${token.isNotBlank()}, preview=${maskedPreview()}, " +
            "issuedAtMillis=$issuedAtMillis, expiresInSeconds=$expiresInSeconds)"

    companion object {
        fun maskJwt(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "未获取"
            if (trimmed.length <= 10) return "••••••"
            return "${trimmed.take(4)}••••••${trimmed.takeLast(4)}"
        }
    }
}

/**
 * 供其它桌面插件或宿主读取校内 AI 网关令牌能力的服务接口。
 */
interface HiAgentGatewayService {
    fun isAuthenticated(): Boolean

    fun cachedGatewayToken(): HiAgentGatewayToken?

    fun requestGatewayToken(appKey: String = "", forceRefresh: Boolean = false): Result<HiAgentGatewayToken>

    fun maskedTokenPreview(): String

    fun gatewayEndpointUrl(): String
}

data class HiAgentUiState(
    val loggedIn: Boolean = false,
    val sessionExpired: Boolean = false,
    val csrfReady: Boolean = false,
    val verifiedAtText: String? = null,
    val userInfo: HiAgentUserInfo? = null,
    val categories: List<HiAgentCategory> = emptyList(),
    val selectedCategoryCode: String? = null,
    val searchQuery: String = "",
    val agentsTotal: Int = 0,
    val agents: List<HiAgentAppSummary> = emptyList(),
    val selectedAgent: HiAgentAppSummary? = null,
    val selectedAgentDetail: HiAgentAppDetail? = null,
    val activeConversationId: String? = null,
    val messages: List<HiAgentChatMessage> = emptyList(),
    val suggestedFollowUps: List<String> = emptyList(),
    val gatewayToken: HiAgentGatewayToken? = null,
    val gatewayTokenRevealed: Boolean = false,
    val busy: Boolean = false,
    val chatBusy: Boolean = false,
    val gatewayBusy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)
