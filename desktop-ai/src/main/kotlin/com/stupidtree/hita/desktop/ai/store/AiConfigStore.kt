package com.stupidtree.hita.desktop.ai.store

import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File

/**
 * AI 助手配置与凭据持久化存储（仅写入 `ctx.filesDir()`）。
 *
 * 安全契约：
 * - 非敏感端点偏好写入 `ai-preferences.json`；
 * - API 凭据单独保存在 `ai-credential.json`，通过 [AtomicJsonFileStore] 落盘并收紧权限至仅当前用户可读写；
 * - 清空凭据时直接覆写零字节并物理删除 `ai-credential.json`，不留空壳或残余明文；
 * - 绝不向任何日志或标准输出打印凭据内容。
 */
class AiConfigStore(private val filesDir: File) {
    private val lock = Any()

    private data class StoredPreferences(
        val baseUrl: String = AiEndpointConfig.DEFAULT_BASE_URL,
        val model: String = AiEndpointConfig.DEFAULT_MODEL,
        val includeCampusContext: Boolean = false,
    )

    private data class StoredCredential(
        val credential: String = "",
    )

    private val prefsStore = AtomicJsonFileStore(
        path = File(filesDir, PREFS_FILE_NAME).toPath(),
        clazz = StoredPreferences::class.java,
        defaultValue = { StoredPreferences() },
        ownerOnly = true,
    )

    private val credStore = AtomicJsonFileStore(
        path = File(filesDir, CREDENTIAL_FILE_NAME).toPath(),
        clazz = StoredCredential::class.java,
        defaultValue = { StoredCredential() },
        ownerOnly = true,
    )

    fun load(): AiEndpointConfig = synchronized(lock) {
        val prefs = prefsStore.load()
        val cred = credStore.load()
        AiEndpointConfig(
            baseUrl = prefs.baseUrl.trim().ifEmpty { AiEndpointConfig.DEFAULT_BASE_URL },
            model = prefs.model.trim().ifEmpty { AiEndpointConfig.DEFAULT_MODEL },
            credential = cred.credential.trim(),
            includeCampusContext = prefs.includeCampusContext,
        ).normalized()
    }

    fun save(config: AiEndpointConfig) = synchronized(lock) {
        val normalized = config.normalized()
        prefsStore.save(
            StoredPreferences(
                baseUrl = normalized.baseUrl,
                model = normalized.model,
                includeCampusContext = normalized.includeCampusContext,
            ),
        )
        if (normalized.credential.isBlank()) {
            credStore.delete()
        } else {
            credStore.save(StoredCredential(credential = normalized.credential))
        }
    }

    fun clearCredential() = synchronized(lock) {
        credStore.delete()
    }

    fun clearAll() = synchronized(lock) {
        credStore.delete()
        prefsStore.delete()
    }

    fun credentialStorageFile(): File = credStore.path.toFile()

    fun preferencesStorageFile(): File = prefsStore.path.toFile()

    companion object {
        internal const val PREFS_FILE_NAME = "ai-preferences.json"
        internal const val CREDENTIAL_FILE_NAME = "ai-credential.json"
    }
}
