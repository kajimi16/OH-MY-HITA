package com.stupidtree.hita.desktop

import androidx.compose.runtime.Immutable
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode

/** 已编码 PNG 头像快照，按递增版本号触发 Compose 安全解码与刷新。 */
@Immutable
internal class AvatarImageData(
    val version: Long,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AvatarImageData) return false
        return version == other.version && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = version.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/** 宿主内置校园账号中心与头像 UI 状态（绝不包含原始 Cookie、Token 或密码）。 */
internal data class DesktopAccountUiState(
    val loggedIn: Boolean = false,
    val sessionExpired: Boolean = false,
    val usingMobileToken: Boolean = false,
    val endpointMode: HitszEasEndpointMode = HitszEasEndpointMode.DIRECT,
    val connectedBaseUrl: String? = null,
    val easDisplayName: String? = null,
    val maskedStudentId: String? = null,
    val department: String? = null,
    val studentType: String? = null,
    val verifiedAtText: String? = null,
    val nickname: String = "",
    val bio: String = "",
    val avatarData: AvatarImageData? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
    val webLoginAvailable: Boolean = false,
    val webLoginBrowserName: String? = null,
    val hasSharedBrowserProfile: Boolean = false,
) {
    fun effectiveDisplayName(): String =
        nickname.ifBlank { easDisplayName?.takeIf { it.isNotBlank() } ?: "未登录校园账号" }

    fun effectiveSubtitle(): String = if (loggedIn) {
        bio.ifBlank {
            listOfNotNull(maskedStudentId, department)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "教务会话已连接" }
        }
    } else {
        bio.ifBlank { "登录深圳教务 · 全局插件自动复用" }
    }
}
