package com.stupidtree.hita.desktop.eas.hitsz

import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File
import java.nio.file.Files

/**
 * 深圳教务会话本地持久化存储。
 *
 * 安全约束：
 * - 仅保存在宿主分配的插件专属目录 [filesDir] 下的 `eas-session.json`；
 * - 通过 [AtomicJsonFileStore] 原子写入并收敛文件权限（POSIX 0600 / Windows owner-only best-effort）；
 * - 清除凭据时先覆写零字节再删除，防止残留。
 */
class HitszSessionStore(
    filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)
    private val store = AtomicJsonFileStore.create<StoredSession>(
        path = sessionFile.toPath(),
        defaultValue = { StoredSession() },
        ownerOnly = true,
    )

    private data class StoredSession(
        val schema: Int = 0,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
        val profile: HitszStudentProfile? = null,
        val accessToken: String? = null,
    )

    fun save(session: HitszEasSession) {
        val token = session.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCookies = if (token != null) {
            session.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
        } else {
            HitszCookieSanitizer.validateMap(session.cookies)
        }
        if (!HitszEasPolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw HitszEasException.Protocol("拒绝保存非法的教务域名会话")
        }
        store.save(
            StoredSession(
                schema = 1,
                baseUrl = session.baseUrl,
                cookies = cleanCookies,
                verifiedAtMillis = session.verifiedAtMillis,
                profile = session.profile,
                accessToken = token,
            ),
        )
    }

    fun load(): HitszEasSession? {
        if (!Files.isRegularFile(sessionFile.toPath())) return null
        val stored = store.load()
        if (stored.schema <= 0) return null
        val baseUrl = stored.baseUrl?.takeIf {
            HitszEasPolicy.isAllowedEasUrl(it, extraAllowedHosts)
        } ?: return null
        val token = stored.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val rawCookies = stored.cookies.orEmpty()
        val cookies = if (token != null) {
            rawCookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
        } else {
            runCatching { HitszCookieSanitizer.validateMap(rawCookies) }.getOrNull() ?: return null
        }
        return HitszEasSession(
            baseUrl = baseUrl,
            cookies = cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            profile = stored.profile,
            accessToken = token,
        )
    }

    fun clear(): Boolean = store.delete()

    fun sessionFilePath(): File = sessionFile

    companion object {
        const val SESSION_FILE_NAME = "eas-session.json"
    }
}
