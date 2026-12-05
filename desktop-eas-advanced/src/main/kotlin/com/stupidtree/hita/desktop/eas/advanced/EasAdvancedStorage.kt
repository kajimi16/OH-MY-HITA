package com.stupidtree.hita.desktop.eas.advanced

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * 教务进阶与实验课表本地隔离存储（Web EAS / Mobile EAS / LIMS 三套会话独立落盘，及脱敏离线缓存）。
 *
 * - 全部落盘在宿主分配的 `ctx.filesDir()`；
 * - 写入使用临时文件原子替换 + 仅属主可读写权限；
 * - 清除时先零字节覆写再删除。
 */
class EasAdvancedStorage(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson: Gson = GsonBuilder().create()
    private val webSessionFile = File(filesDir, WEB_SESSION_FILE)
    private val mobileSessionFile = File(filesDir, MOBILE_SESSION_FILE)
    private val limsSessionFile = File(filesDir, LIMS_SESSION_FILE)
    private val cacheFile = File(filesDir, CACHE_FILE)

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
        if (!EasAdvancedPolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("拒绝保存非法的教务域名会话")
        }
        val clean = EasAdvancedCookieSanitizer.validateEasMap(session.cookies)
        val payload = gson.toJson(
            StoredWebSession(
                baseUrl = session.baseUrl,
                cookies = clean,
                verifiedAtMillis = session.verifiedAtMillis,
                profile = session.profile,
            ),
        )
        writeOwnerOnlyAtomically(webSessionFile, payload)
    }

    fun loadWebSession(): EasWebSession? {
        if (!webSessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(webSessionFile.readText(Charsets.UTF_8), StoredWebSession::class.java)
        }.getOrNull() ?: return null
        val baseUrl = stored.baseUrl?.takeIf { EasAdvancedPolicy.isAllowedEasUrl(it, extraAllowedHosts) } ?: return null
        val cookies = runCatching { EasAdvancedCookieSanitizer.validateEasMap(stored.cookies.orEmpty()) }.getOrNull()
            ?: return null
        return EasWebSession(
            baseUrl = baseUrl,
            cookies = cookies,
            verifiedAtMillis = stored.verifiedAtMillis,
            profile = stored.profile,
        )
    }

    fun saveMobileSession(session: EasMobileSession) {
        if (!EasAdvancedPolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("拒绝保存非法的移动教务域名会话")
        }
        val token = session.accessToken.trim()
        if (token.isEmpty()) throw EasAdvancedException.InvalidCookie("移动教务令牌不能为空")
        val cleanCookies = session.cookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .associate { (k, v) -> k.trim() to v.trim() }
        val payload = gson.toJson(
            StoredMobileSession(
                baseUrl = session.baseUrl,
                accessToken = token,
                cookies = cleanCookies,
                verifiedAtMillis = session.verifiedAtMillis,
                profile = session.profile,
            ),
        )
        writeOwnerOnlyAtomically(mobileSessionFile, payload)
    }

    fun loadMobileSession(): EasMobileSession? {
        if (!mobileSessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(mobileSessionFile.readText(Charsets.UTF_8), StoredMobileSession::class.java)
        }.getOrNull() ?: return null
        val baseUrl = stored.baseUrl?.takeIf { EasAdvancedPolicy.isAllowedEasUrl(it, extraAllowedHosts) } ?: return null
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
        if (!EasAdvancedPolicy.isAllowedLabUrl(session.baseUrl, extraAllowedHosts)) {
            throw EasAdvancedException.Protocol("拒绝保存非法的实验中心域名会话")
        }
        val clean = EasAdvancedCookieSanitizer.validateLimsMap(session.cookies)
        val payload = gson.toJson(
            StoredLimsSession(
                baseUrl = session.baseUrl,
                cookies = clean,
                verifiedAtMillis = session.verifiedAtMillis,
                termId = session.termId,
                termName = session.termName,
                currentWeek = session.currentWeek,
            ),
        )
        writeOwnerOnlyAtomically(limsSessionFile, payload)
    }

    fun loadLimsSession(): LimsSession? {
        if (!limsSessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(limsSessionFile.readText(Charsets.UTF_8), StoredLimsSession::class.java)
        }.getOrNull() ?: return null
        val baseUrl = stored.baseUrl?.takeIf { EasAdvancedPolicy.isAllowedLabUrl(it, extraAllowedHosts) } ?: return null
        val cookies = runCatching { EasAdvancedCookieSanitizer.validateLimsMap(stored.cookies.orEmpty()) }.getOrNull()
            ?: return null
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
        writeOwnerOnlyAtomically(cacheFile, gson.toJson(archive))
    }

    fun loadCache(): CachedAdvancedArchive? {
        if (!cacheFile.isFile) return null
        return runCatching {
            gson.fromJson(cacheFile.readText(Charsets.UTF_8), CachedAdvancedArchive::class.java)
        }.getOrNull()
    }

    fun clearEasSessions() {
        wipeAndDelete(webSessionFile)
        wipeAndDelete(mobileSessionFile)
    }

    fun clearLimsSession() {
        wipeAndDelete(limsSessionFile)
    }

    fun clearAll() {
        wipeAndDelete(webSessionFile)
        wipeAndDelete(mobileSessionFile)
        wipeAndDelete(limsSessionFile)
        wipeAndDelete(cacheFile)
    }

    private fun writeOwnerOnlyAtomically(target: File, content: String) {
        val parent = target.parentFile ?: filesDir
        parent.mkdirs()
        restrictDirPermissions(parent)
        val tmp = File(parent, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        restrictFilePermissions(tmp)
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        restrictFilePermissions(target)
    }

    private fun wipeAndDelete(file: File): Boolean {
        if (!file.exists()) return false
        runCatching {
            val len = file.length().coerceIn(0L, 1024L * 1024L).toInt()
            if (len > 0) file.writeBytes(ByteArray(len))
        }
        return file.delete()
    }

    private fun restrictFilePermissions(file: File) {
        val posixApplied = runCatching {
            Files.setPosixFilePermissions(
                file.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
            true
        }.getOrDefault(false)
        if (!posixApplied) {
            runCatching {
                file.setReadable(false, false)
                file.setWritable(false, false)
                file.setExecutable(false, false)
                file.setReadable(true, true)
                file.setWritable(true, true)
            }
        }
    }

    private fun restrictDirPermissions(dir: File) {
        runCatching {
            Files.setPosixFilePermissions(
                dir.toPath(),
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE,
                ),
            )
        }
    }

    companion object {
        const val WEB_SESSION_FILE = "eas-adv-web-session.json"
        const val MOBILE_SESSION_FILE = "eas-adv-mobile-session.json"
        const val LIMS_SESSION_FILE = "eas-adv-lims-session.json"
        const val CACHE_FILE = "eas-adv-cache.json"
    }
}
