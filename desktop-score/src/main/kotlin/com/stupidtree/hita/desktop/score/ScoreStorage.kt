package com.stupidtree.hita.desktop.score

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * 成绩插件本地隔离存储（会话凭据 + 离线成绩缓存）。
 *
 * 安全约束：
 * - 全部文件严格落盘于宿主分配的插件目录 [filesDir]；
 * - 写入时收敛为仅当前用户可读写权限（POSIX 0600 / Windows owner-only best-effort）；
 * - 清除时先零字节覆写再删除，避免敏感信息残留。
 */
class ScoreStorage(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson: Gson = GsonBuilder().create()
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)
    private val cacheFile: File = File(filesDir, CACHE_FILE_NAME)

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
            ScoreCookieSanitizer.validateMap(session.cookies)
        }
        if (!ScorePolicy.isAllowedEasUrl(session.baseUrl, extraAllowedHosts)) {
            throw ScoreException.Protocol("拒绝保存非法的教务域名会话")
        }
        val payload = gson.toJson(
            StoredSession(
                schema = 1,
                baseUrl = session.baseUrl,
                cookies = cleanCookies,
                verifiedAtMillis = session.verifiedAtMillis,
                profile = session.profile,
                accessToken = token,
            ),
        )
        writeOwnerOnlyAtomically(sessionFile, payload)
    }

    fun loadSession(): ScoreSession? {
        if (!sessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(sessionFile.readText(Charsets.UTF_8), StoredSession::class.java)
        }.getOrNull() ?: return null
        val baseUrl = stored.baseUrl?.takeIf {
            ScorePolicy.isAllowedEasUrl(it, extraAllowedHosts)
        } ?: return null
        val token = stored.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val rawCookies = stored.cookies.orEmpty()
        val cookies = if (token != null) {
            rawCookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.trim() }
        } else {
            runCatching { ScoreCookieSanitizer.validateMap(rawCookies) }.getOrNull() ?: return null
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
        val payload = gson.toJson(archive)
        writeOwnerOnlyAtomically(cacheFile, payload)
    }

    fun loadCache(): CachedScoreArchive? {
        if (!cacheFile.isFile) return null
        return runCatching {
            gson.fromJson(cacheFile.readText(Charsets.UTF_8), CachedScoreArchive::class.java)
        }.getOrNull()
    }

    fun saveReportExport(fileName: String, content: String): File {
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val exportsDir = File(filesDir, EXPORTS_DIR_NAME)
        exportsDir.mkdirs()
        restrictDirPermissions(exportsDir)
        val outFile = File(exportsDir, safeName)
        writeOwnerOnlyAtomically(outFile, content)
        return outFile
    }

    /** 彻底清除会话凭据与离线成绩缓存。 */
    fun clearAll(): Boolean {
        val clearedSession = wipeAndDelete(sessionFile)
        val clearedCache = wipeAndDelete(cacheFile)
        return clearedSession || clearedCache
    }

    fun clearSessionOnly(): Boolean = wipeAndDelete(sessionFile)

    fun sessionFilePath(): File = sessionFile

    fun cacheFilePath(): File = cacheFile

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
            val length = file.length().coerceIn(0L, 1024L * 1024L).toInt()
            if (length > 0) {
                file.writeBytes(ByteArray(length))
            }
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
        const val SESSION_FILE_NAME = "score-session.json"
        const val CACHE_FILE_NAME = "score-cache.json"
        const val EXPORTS_DIR_NAME = "exports"
    }
}
