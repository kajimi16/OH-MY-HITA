package com.stupidtree.hita.desktop.score

import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/**
 * 成绩插件本地隔离存储（会话凭据 + 离线成绩缓存）。
 *
 * 安全约束：
 * - 全部文件严格落盘于宿主分配的插件目录 [filesDir]；
 * - 通过 [AtomicJsonFileStore] 原子写入并收敛文件权限；
 * - 清除时先零字节覆写再删除，避免敏感信息残留。
 */
class ScoreStorage(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)
    private val cacheFile: File = File(filesDir, CACHE_FILE_NAME)

    private val sessionStore = AtomicJsonFileStore.create<StoredSession>(
        path = sessionFile.toPath(),
        defaultValue = { StoredSession(schema = 0) },
        ownerOnly = true,
    )
    private val cacheStore = AtomicJsonFileStore.create<CachedScoreArchive>(
        path = cacheFile.toPath(),
        defaultValue = { CachedScoreArchive(schema = 0) },
        ownerOnly = true,
    )

    private data class StoredSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
        val profile: ScoreStudentProfile? = null,
        val accessToken: String? = null,
    )

    fun saveSession(session: ScoreSession) {
        val token = session.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCookies = if (token != null) {
            session.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
        } else {
            HitszCookieSanitizer.validateMap(session.cookies, requireSessionKeys = true)
        }
        if (!HitszEasPolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw ScoreException.Protocol("拒绝保存非法的教务域名会话")
        }
        sessionStore.save(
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

    fun loadSession(): ScoreSession? {
        if (!Files.isRegularFile(sessionStore.path)) return null
        val stored = sessionStore.load()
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
            runCatching { HitszCookieSanitizer.validateMap(rawCookies, requireSessionKeys = true) }.getOrNull()
                ?: return null
        }
        return ScoreSession(
            baseUrl = baseUrl,
            cookies = cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            profile = stored.profile,
            accessToken = token,
        )
    }

    fun saveCache(archive: CachedScoreArchive) {
        cacheStore.save(archive)
    }

    fun loadCache(): CachedScoreArchive? {
        if (!Files.isRegularFile(cacheStore.path)) return null
        val loaded = cacheStore.load()
        return if (loaded.schema > 0) loaded else null
    }

    fun saveReportExport(fileName: String, content: String): File {
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val exportsDir = File(filesDir, EXPORTS_DIR_NAME)
        exportsDir.mkdirs()
        val outFile = File(exportsDir, safeName)
        Files.writeString(outFile.toPath(), content, StandardCharsets.UTF_8)
        return outFile
    }

    /** 彻底清除会话凭据与离线成绩缓存。 */
    fun clearAll(): Boolean {
        val clearedSession = sessionStore.delete()
        val clearedCache = cacheStore.delete()
        return clearedSession || clearedCache
    }

    fun clearSessionOnly(): Boolean = sessionStore.delete()

    fun sessionFilePath(): File = sessionFile

    fun cacheFilePath(): File = cacheFile

    companion object {
        const val SESSION_FILE_NAME = "score-session.json"
        const val CACHE_FILE_NAME = "score-cache.json"
        const val EXPORTS_DIR_NAME = "exports"
    }
}
