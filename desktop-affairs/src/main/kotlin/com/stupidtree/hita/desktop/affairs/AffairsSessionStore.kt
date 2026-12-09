package com.stupidtree.hita.desktop.affairs

import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File

/**
 * 学工与一站式待办本地隔离会话存储（`affairs-session.json`）。
 *
 * 安全约束：
 * - 文件仅落盘于宿主分配的插件目录 [filesDir]；
 * - 通过 [AtomicJsonFileStore] 原子写盘并收敛权限，清除时先零字节覆写再删除。
 */
class AffairsSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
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

    private val store = AtomicJsonFileStore.create(
        path = sessionFile.toPath(),
        defaultValue = { StoredBundle() },
    )

    fun save(bundle: AffairsSessionBundle) {
        if (bundle.isEmpty()) {
            clear()
            return
        }
        store.save(
            StoredBundle(
                schema = 1,
                xuegong = bundle.xuegong?.toStored(),
                ihitsz = bundle.ihitsz?.toStored(),
                fuwuHit = bundle.fuwuHit?.toStored(),
            ),
        )
    }

    fun load(): AffairsSessionBundle {
        val stored = store.load()
        return AffairsSessionBundle(
            xuegong = stored.xuegong?.toDomain(AffairsServiceKind.XUEGONG),
            ihitsz = stored.ihitsz?.toDomain(AffairsServiceKind.IHITSZ),
            fuwuHit = stored.fuwuHit?.toDomain(AffairsServiceKind.FUWU_HIT),
        )
    }

    fun clear(): Boolean = store.delete()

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

    companion object {
        const val SESSION_FILE_NAME = "affairs-session.json"
    }
}
