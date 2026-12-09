package com.stupidtree.hita.desktop.ai.store

import com.stupidtree.hita.desktop.ai.model.ChatMessage
import com.stupidtree.hita.desktop.ai.model.ChatRole
import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File
import java.util.UUID

/**
 * 多轮会话历史本地存储（持久化至 `ctx.filesDir()/ai-history.json`）。
 *
 * 仅持久化非流式、非系统角色的完整消息，并限制最大保留条数避免文件无限增长。
 */
class AiHistoryStore(private val filesDir: File) {
    private val lock = Any()

    private data class StoredMessage(
        val id: String? = null,
        val role: String? = null,
        val content: String? = null,
        val createdAtMillis: Long? = null,
        val isError: Boolean = false,
        val contextAttached: Boolean = false,
    )

    private data class StoredHistory(
        val version: Int = 1,
        val messages: List<StoredMessage> = emptyList(),
    )

    private val store = AtomicJsonFileStore(
        path = File(filesDir, HISTORY_FILE_NAME).toPath(),
        clazz = StoredHistory::class.java,
        defaultValue = { StoredHistory() },
        ownerOnly = true,
    )

    fun load(): List<ChatMessage> = synchronized(lock) {
        val loaded = store.load()
        loaded.messages.mapNotNull { item ->
            val role = ChatRole.fromWire(item.role)
            val content = item.content ?: return@mapNotNull null
            if (role == ChatRole.SYSTEM) return@mapNotNull null
            ChatMessage(
                id = item.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                role = role,
                content = content,
                createdAtMillis = item.createdAtMillis ?: System.currentTimeMillis(),
                isStreaming = false,
                isError = item.isError,
                contextAttached = item.contextAttached,
            )
        }.takeLast(MAX_STORED_MESSAGES)
    }

    fun save(messages: List<ChatMessage>) = synchronized(lock) {
        val persistable = messages
            .filter { it.role != ChatRole.SYSTEM && !it.isStreaming && it.content.isNotBlank() }
            .takeLast(MAX_STORED_MESSAGES)
        if (persistable.isEmpty()) {
            store.delete()
            return
        }
        store.save(
            StoredHistory(
                version = 1,
                messages = persistable.map { msg ->
                    StoredMessage(
                        id = msg.id,
                        role = msg.role.wireValue,
                        content = msg.content,
                        createdAtMillis = msg.createdAtMillis,
                        isError = msg.isError,
                        contextAttached = msg.contextAttached,
                    )
                },
            ),
        )
    }

    fun clear() = synchronized(lock) {
        store.delete()
    }

    fun storageFile(): File = store.path.toFile()

    companion object {
        internal const val HISTORY_FILE_NAME = "ai-history.json"
        const val MAX_STORED_MESSAGES = 80
    }
}
