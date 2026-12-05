package com.stupidtree.hita.desktop.affairs

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * 学工与一站式待办本地隔离会话存储（`affairs-session.json`）。
 *
 * 安全约束：
 * - 文件仅落盘于宿主分配的插件目录 [filesDir]；
 * - 写入时收敛为仅当前用户可读写权限（POSIX 0600 / Windows owner-only best-effort）；
 * - 清除时先零字节覆写再删除，避免 Cookie 凭据残留。
 */
class AffairsSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val gson: Gson = GsonBuilder().create()
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)

    private data class StoredDomainSession(
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val signKey: String? = null,
        val verifiedAtMillis: Long = 0L,
        val userDisplayName: String? = null,
    )

    private data class StoredBundle(
        val schema: Int = 1,
        val xuegong: StoredDomainSession? = null,
        val ihitsz: StoredDomainSession? = null,
        val fuwuHit: StoredDomainSession? = null,
    )

    fun save(bundle: AffairsSessionBundle) {
        if (bundle.isEmpty()) {
            clear()
            return
        }
        val payload = gson.toJson(
            StoredBundle(
                schema = 1,
                xuegong = bundle.xuegong?.toStored(),
                ihitsz = bundle.ihitsz?.toStored(),
                fuwuHit = bundle.fuwuHit?.toStored(),
            ),
        )
        writeOwnerOnlyAtomically(sessionFile, payload)
    }

    fun load(): AffairsSessionBundle {
        if (!sessionFile.isFile) return AffairsSessionBundle()
        val stored = runCatching {
            gson.fromJson(sessionFile.readText(Charsets.UTF_8), StoredBundle::class.java)
        }.getOrNull() ?: return AffairsSessionBundle()
        return AffairsSessionBundle(
            xuegong = stored.xuegong?.toDomain(AffairsServiceKind.XUEGONG),
            ihitsz = stored.ihitsz?.toDomain(AffairsServiceKind.IHITSZ),
            fuwuHit = stored.fuwuHit?.toDomain(AffairsServiceKind.FUWU_HIT),
        )
    }

    fun clear(): Boolean {
        if (!sessionFile.exists()) return false
        runCatching {
            val len = sessionFile.length().coerceIn(0L, 1024L * 1024L).toInt()
            if (len > 0) {
                sessionFile.writeBytes(ByteArray(len))
            }
        }
        return runCatching { Files.deleteIfExists(sessionFile.toPath()) }.getOrDefault(false)
    }

    fun sessionFilePath(): File = sessionFile

    private fun AffairsDomainSession.toStored(): StoredDomainSession {
        val cleanBase = AffairsClient.validateAllowedBaseUrl(baseUrl, service, extraAllowedHosts)
        AffairsClient.sanitizeAndFormatCookies(cookies)
        val cleanSignKey = signKey?.trim()?.takeIf { it.isNotEmpty() }?.also { key ->
            require(key.none { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) {
                "sign-key 包含非法控制字符"
            }
        }
        return StoredDomainSession(
            baseUrl = cleanBase,
            cookies = LinkedHashMap(cookies),
            signKey = cleanSignKey,
            verifiedAtMillis = verifiedAtMillis,
            userDisplayName = userDisplayName,
        )
    }

    private fun StoredDomainSession.toDomain(service: AffairsServiceKind): AffairsDomainSession? {
        val rawBase = baseUrl?.takeIf { it.isNotBlank() } ?: return null
        val cleanBase = runCatching {
            AffairsClient.validateAllowedBaseUrl(rawBase, service, extraAllowedHosts)
        }.getOrNull() ?: return null
        val rawCookies = cookies?.takeIf { it.isNotEmpty() } ?: return null
        val cleanCookies = runCatching {
            val filtered = linkedMapOf<String, String>()
            for ((k, v) in rawCookies) {
                if (k.isNotBlank() && v.isNotBlank()) {
                    filtered[k.trim()] = v.trim()
                }
            }
            AffairsClient.sanitizeAndFormatCookies(filtered)
            filtered
        }.getOrNull() ?: return null
        val cleanSignKey = signKey?.trim()?.takeIf {
            it.isNotEmpty() && it.none { c -> c == '\r' || c == '\n' || c.code < 0x20 || c.code == 0x7F }
        }
        return AffairsDomainSession(
            service = service,
            baseUrl = cleanBase,
            cookies = cleanCookies,
            signKey = cleanSignKey,
            verifiedAtMillis = verifiedAtMillis,
            userDisplayName = userDisplayName,
        )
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
        const val SESSION_FILE_NAME = "affairs-session.json"
    }
}
