package com.stupidtree.hita.desktop.campusnet

import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File

class CampusNetSessionStore(
    filesDir: File,
) {
    private data class StoredSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
    )

    private val store = AtomicJsonFileStore.create(
        path = filesDir.toPath().resolve(SESSION_FILE_NAME),
        defaultValue = { StoredSession() },
    )

    fun save(session: Srun8800Session) {
        CampusNetClient.sanitizeAndFormatCookies(session.cookies)
        store.save(
            StoredSession(
                schema = 1,
                baseUrl = session.baseUrl,
                cookies = session.cookies,
                verifiedAtMillis = session.verifiedAtMillis,
            ),
        )
    }

    fun load(): Srun8800Session? {
        val stored = store.load()
        val baseUrl = stored.baseUrl?.takeIf { it.isNotBlank() } ?: return null
        val cookies = stored.cookies?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            CampusNetClient.sanitizeAndFormatCookies(cookies)
            Srun8800Session(
                baseUrl = baseUrl,
                cookies = LinkedHashMap(cookies),
                verifiedAtMillis = stored.verifiedAtMillis,
            )
        }.getOrNull()
    }

    fun clear() {
        store.delete()
    }

    companion object {
        private const val SESSION_FILE_NAME = "srun8800-session.json"
    }
}
