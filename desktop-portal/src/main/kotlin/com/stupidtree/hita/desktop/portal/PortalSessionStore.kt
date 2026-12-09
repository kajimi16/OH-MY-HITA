package com.stupidtree.hita.desktop.portal

import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File

/**
 * 校园门户插件本地隔离会话存储（`portal-session.json`）。
 *
 * 安全约束：
 * - 文件仅落盘于宿主分配的插件目录 [filesDir]；
 * - 通过 [AtomicJsonFileStore] 原子写盘并收敛权限，清除时先零字节覆写再删除。
 */
class PortalSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)

    private data class StoredSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val token: String? = null,
        val verifiedAtMillis: Long = 0L,
        val userName: String? = null,
        val loginName: String? = null,
    )

    private val store = AtomicJsonFileStore.create(
        path = sessionFile.toPath(),
        defaultValue = { StoredSession() },
    )

    fun save(session: PortalSession) {
        val cleanBase = PortalClient.validateAllowedBaseUrl(session.baseUrl, extraAllowedHosts)
        val cleanToken = PortalClient.unwrapTokenValue(session.token)
        store.save(
            StoredSession(
                schema = 1,
                baseUrl = cleanBase,
                token = cleanToken,
                verifiedAtMillis = session.verifiedAtMillis,
                userName = session.userName,
                loginName = session.loginName,
            ),
        )
    }

    fun load(): PortalSession? {
        val stored = store.load()
        val baseUrl = stored.baseUrl?.let { raw ->
            runCatching { PortalClient.validateAllowedBaseUrl(raw, extraAllowedHosts) }.getOrNull()
        } ?: return null
        val token = stored.token?.let { raw ->
            runCatching { PortalClient.unwrapTokenValue(raw) }.getOrNull()
        } ?: return null
        return PortalSession(
            baseUrl = baseUrl,
            token = token,
            verifiedAtMillis = stored.verifiedAtMillis,
            userName = stored.userName,
            loginName = stored.loginName,
        )
    }

    fun clear(): Boolean = store.delete()

    fun sessionFilePath(): File = sessionFile

    companion object {
        const val SESSION_FILE_NAME = "portal-session.json"
    }
}
