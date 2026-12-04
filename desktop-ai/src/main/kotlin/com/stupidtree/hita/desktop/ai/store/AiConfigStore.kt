package com.stupidtree.hita.desktop.ai.store

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

/**
 * AI 助手配置与凭据持久化存储（仅写入 `ctx.filesDir()`）。
 *
 * 安全契约：
 * - 非敏感端点偏好写入 `ai-preferences.json`；
 * - API 凭据单独保存在 `ai-credential.json`，落盘前先创建临时文件并收紧权限至仅当前用户可读写
 *   （POSIX `600` / Windows owner-only），再原子替换；
 * - 清空凭据时直接物理删除 `ai-credential.json`，不留空壳或残余明文；
 * - 绝不向任何日志或标准输出打印凭据内容。
 */
class AiConfigStore(private val filesDir: File) {
    private val lock = Any()
    private val gson = Gson()

    private val preferencesFile: File
        get() = File(filesDir, PREFS_FILE_NAME)

    private val credentialFile: File
        get() = File(filesDir, CREDENTIAL_FILE_NAME)

    fun load(): AiEndpointConfig = synchronized(lock) {
        var baseUrl = AiEndpointConfig.DEFAULT_BASE_URL
        var model = AiEndpointConfig.DEFAULT_MODEL
        var includeCampusContext = false

        if (preferencesFile.isFile) {
            runCatching {
                val root = JsonParser.parseString(
                    preferencesFile.readText(StandardCharsets.UTF_8),
                ).asJsonObject
                root.get("baseUrl")?.takeIf { !it.isJsonNull }?.asString?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let { baseUrl = it }
                root.get("model")?.takeIf { !it.isJsonNull }?.asString?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let { model = it }
                root.get("includeCampusContext")?.takeIf { !it.isJsonNull }?.asBoolean
                    ?.let { includeCampusContext = it }
            }
        }

        var credential = ""
        if (credentialFile.isFile) {
            runCatching {
                val root = JsonParser.parseString(
                    credentialFile.readText(StandardCharsets.UTF_8),
                ).asJsonObject
                root.get("credential")?.takeIf { !it.isJsonNull }?.asString?.trim()
                    ?.let { credential = it }
            }
        }

        AiEndpointConfig(
            baseUrl = baseUrl,
            model = model,
            credential = credential,
            includeCampusContext = includeCampusContext,
        ).normalized()
    }

    fun save(config: AiEndpointConfig) = synchronized(lock) {
        val normalized = config.normalized()
        ensureDirectory()

        val prefsObj = JsonObject().apply {
            addProperty("baseUrl", normalized.baseUrl)
            addProperty("model", normalized.model)
            addProperty("includeCampusContext", normalized.includeCampusContext)
        }
        writeAtomically(preferencesFile, gson.toJson(prefsObj))

        if (normalized.credential.isBlank()) {
            runCatching { credentialFile.delete() }
        } else {
            val credObj = JsonObject().apply {
                addProperty("credential", normalized.credential)
            }
            writeAtomically(credentialFile, gson.toJson(credObj))
        }
    }

    fun clearCredential() = synchronized(lock) {
        runCatching { credentialFile.delete() }
    }

    fun clearAll() = synchronized(lock) {
        runCatching { credentialFile.delete() }
        runCatching { preferencesFile.delete() }
    }

    fun credentialStorageFile(): File = credentialFile

    fun preferencesStorageFile(): File = preferencesFile

    private fun ensureDirectory() {
        if (!filesDir.exists()) {
            filesDir.mkdirs()
        }
        restrictDirectoryPermissions(filesDir)
    }

    private fun writeAtomically(target: File, payload: String) {
        val tmp = File(filesDir, ".${target.name}.${UUID.randomUUID()}.tmp")
        try {
            tmp.writeText(payload, StandardCharsets.UTF_8)
            restrictFilePermissions(tmp)
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            restrictFilePermissions(target)
        } finally {
            if (tmp.exists()) {
                runCatching { tmp.delete() }
            }
        }
    }

    companion object {
        internal const val PREFS_FILE_NAME = "ai-preferences.json"
        internal const val CREDENTIAL_FILE_NAME = "ai-credential.json"

        internal fun restrictFilePermissions(target: File) {
            val posixApplied = runCatching {
                Files.setPosixFilePermissions(
                    target.toPath(),
                    PosixFilePermissions.fromString("rw-------"),
                )
                true
            }.getOrDefault(false)
            if (!posixApplied) {
                runCatching {
                    target.setReadable(false, false)
                    target.setWritable(false, false)
                    target.setExecutable(false, false)
                    target.setReadable(true, true)
                    target.setWritable(true, true)
                }
            }
        }

        internal fun restrictDirectoryPermissions(dir: File) {
            runCatching {
                Files.setPosixFilePermissions(
                    dir.toPath(),
                    PosixFilePermissions.fromString("rwx------"),
                )
            }
        }
    }
}
