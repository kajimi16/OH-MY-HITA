package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File
import java.nio.file.Files

/**
 * 教务进阶与实验课表本地隔离存储（Web EAS / Mobile EAS / LIMS 三套会话独立落盘，及脱敏离线缓存）。
 *
 * - 全部落盘在宿主分配的 `ctx.filesDir()`；
 * - 通过 [AtomicJsonFileStore] 原子替换并收敛文件权限；
 * - 清除时先零字节覆写再删除。
 */
class EasAdvancedStorage(
    filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val webSessionStore = AtomicJsonFileStore.create<StoredWebSession>(
        path = File(filesDir, WEB_SESSION_FILE).toPath(),
        defaultValue = { StoredWebSession(schema = 0) },
        ownerOnly = true,
    )
    private val mobileSessionStore = AtomicJsonFileStore.create<StoredMobileSession>(
        path = File(filesDir, MOBILE_SESSION_FILE).toPath(),
        defaultValue = { StoredMobileSession(schema = 0) },
        ownerOnly = true,
    )
    private val limsSessionStore = AtomicJsonFileStore.create<StoredLimsSession>(
        path = File(filesDir, LIMS_SESSION_FILE).toPath(),
        defaultValue = { StoredLimsSession(schema = 0) },
        ownerOnly = true,
    )
    private val cacheStore = AtomicJsonFileStore.create<CachedAdvancedArchive>(
        path = File(filesDir, CACHE_FILE).toPath(),
        defaultValue = { CachedAdvancedArchive(schema = 0) },
        ownerOnly = true,
    )

    private data class StoredWebSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
        val profile: EasStudentProfile? = null,
    )

    private data class StoredMobileSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val accessToken: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
        val profile: EasStudentProfile? = null,
    )

    private data class StoredLimsSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
        val termId: String? = null,
        val termName: String? = null,
        val currentWeek: Int? = null,
    )

    fun saveWebSession(session: EasWebSession) {
        if (!HitszEasPolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("拒绝保存非法的教务域名会话")
        }
        val clean = HitszCookieSanitizer.validateMap(session.cookies, requireSessionKeys = true)
        webSessionStore.save(
            StoredWebSession(
                schema = 1,
                baseUrl = session.baseUrl,
                cookies = clean,
                verifiedAtMillis = session.verifiedAtMillis,
                profile = session.profile,
            ),
        )
    }

    fun loadWebSession(): EasWebSession? {
        if (!Files.isRegularFile(webSessionStore.path)) return null
        val stored = webSessionStore.load()
        if (stored.schema <= 0) return null
        val baseUrl = stored.baseUrl?.takeIf { HitszEasPolicy.isAllowedEasUrl(it, extraAllowedHosts) } ?: return null
        val cookies = runCatching {
            HitszCookieSanitizer.validateMap(stored.cookies.orEmpty(), requireSessionKeys = true)
        }.getOrNull() ?: return null
        return EasWebSession(
            baseUrl = baseUrl,
            cookies = cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            profile = stored.profile,
        )
    }

    fun saveMobileSession(session: EasMobileSession) {
        if (!HitszEasPolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("拒绝保存非法的移动教务域名会话")
        }
        val token = session.accessToken.trim()
        if (token.isEmpty()) throw EasAdvancedException.InvalidCookie("移动教务令牌不能为空")
        val cleanCookies = session.cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .associate { (k, v) -> k.trim() to v.trim() }
        mobileSessionStore.save(
            StoredMobileSession(
                schema = 1,
                baseUrl = session.baseUrl,
                accessToken = token,
                cookies = cleanCookies,
                verifiedAtMillis = session.verifiedAtMillis,
                profile = session.profile,
            ),
        )
    }

    fun loadMobileSession(): EasMobileSession? {
        if (!Files.isRegularFile(mobileSessionStore.path)) return null
        val stored = mobileSessionStore.load()
        if (stored.schema <= 0) return null
        val baseUrl = stored.baseUrl?.takeIf { HitszEasPolicy.isAllowedEasUrl(it, extraAllowedHosts) } ?: return null
        val token = stored.accessToken?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cookies = stored.cookies.orEmpty().entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .associate { (k, v) -> k.trim() to v.trim() }
        return EasMobileSession(
            baseUrl = baseUrl,
            accessToken = token,
            cookies = cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            profile = stored.profile,
        )
    }

    fun saveLimsSession(session: LimsSession) {
        if (!HitszEasPolicy.isAllowedLabUrl(session.baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("拒绝保存非法的实验中心域名会话")
        }
        val clean = HitszCookieSanitizer.validateMap(session.cookies, requireSessionKeys = false)
        limsSessionStore.save(
            StoredLimsSession(
                schema = 1,
                baseUrl = session.baseUrl,
                cookies = clean,
                verifiedAtMillis = session.verifiedAtMillis,
                termId = session.termId,
                termName = session.termName,
                currentWeek = session.currentWeek,
            ),
        )
    }

    fun loadLimsSession(): LimsSession? {
        if (!Files.isRegularFile(limsSessionStore.path)) return null
        val stored = limsSessionStore.load()
        if (stored.schema <= 0) return null
        val baseUrl = stored.baseUrl?.takeIf { HitszEasPolicy.isAllowedLabUrl(it, extraAllowedHosts) } ?: return null
        val cookies = runCatching {
            HitszCookieSanitizer.validateMap(stored.cookies.orEmpty(), requireSessionKeys = false)
        }.getOrNull() ?: return null
        return LimsSession(
            baseUrl = baseUrl,
            cookies = cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            termId = stored.termId,
            termName = stored.termName,
            currentWeek = stored.currentWeek,
        )
    }

    fun saveCache(archive: CachedAdvancedArchive) {
        cacheStore.save(archive)
    }

    fun loadCache(): CachedAdvancedArchive? {
        if (!Files.isRegularFile(cacheStore.path)) return null
        val loaded = cacheStore.load()
        return if (loaded.schema > 0) loaded else null
    }

    fun clearEasSessions() {
        webSessionStore.delete()
        mobileSessionStore.delete()
    }

    fun clearLimsSession() {
        limsSessionStore.delete()
    }

    fun clearAll() {
        webSessionStore.delete()
        mobileSessionStore.delete()
        limsSessionStore.delete()
        cacheStore.delete()
    }

    companion object {
        const val WEB_SESSION_FILE = "eas-advanced-web-session.json"
        const val MOBILE_SESSION_FILE = "eas-advanced-mobile-session.json"
        const val LIMS_SESSION_FILE = "eas-advanced-lims-session.json"
        const val CACHE_FILE = "eas-advanced-cache.json"
    }
}
