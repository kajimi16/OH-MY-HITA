package com.stupidtree.hita.desktop.campusnet

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

class CampusNetSessionStore(
    private val filesDir: File,
) {
    private val gson: Gson = GsonBuilder().create()
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)

    private data class StoredSession(
        val schema: Int = 1,
        val baseUrl: String? = null,
        val cookies: Map<String, String>? = null,
        val verifiedAtMillis: Long = 0L,
    )

    fun save(session: Srun8800Session) {
        CampusNetClient.sanitizeAndFormatCookies(session.cookies)
        filesDir.mkdirs()
        restrictDir(filesDir)
        val payload = gson.toJson(
            StoredSession(
                schema = 1,
                baseUrl = session.baseUrl,
                cookies = session.cookies,
                verifiedAtMillis = session.verifiedAtMillis,
            ),
        )
        val tmp = File(filesDir, "$SESSION_FILE_NAME.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        restrictFile(tmp)
        try {
            Files.move(
                tmp.toPath(),
                sessionFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(tmp.toPath(), sessionFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        restrictFile(sessionFile)
    }

    fun load(): Srun8800Session? {
        if (!sessionFile.isFile) return null
        val stored = runCatching {
            gson.fromJson(sessionFile.readText(Charsets.UTF_8), StoredSession::class.java)
        }.getOrNull() ?: return null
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
        if (sessionFile.exists()) {
            runCatching { sessionFile.writeText("{}", Charsets.UTF_8) }
            runCatching { Files.deleteIfExists(sessionFile.toPath()) }
        }
    }

    private fun restrictDir(dir: File) {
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

    private fun restrictFile(file: File) {
        runCatching {
            Files.setPosixFilePermissions(
                file.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        }
    }

    companion object {
        private const val SESSION_FILE_NAME = "srun8800-session.json"
    }
}
