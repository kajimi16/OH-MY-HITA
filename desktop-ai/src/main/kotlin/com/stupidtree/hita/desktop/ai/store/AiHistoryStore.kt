package com.stupidtree.hita.desktop.ai.store

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.stupidtree.hita.desktop.ai.model.ChatMessage
import com.stupidtree.hita.desktop.ai.model.ChatRole
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * 多轮会话历史本地存储（持久化至 `ctx.filesDir()/ai-history.json`）。
 *
 * 仅持久化非流式、非系统角色的完整消息，并限制最大保留条数避免文件无限增长。
 */
class AiHistoryStore(private val filesDir: File) {
    private val lock = Any()
    private val gson = Gson()

    private val historyFile: File
        get() = File(filesDir, HISTORY_FILE_NAME)

    fun load(): List<ChatMessage> = synchronized(lock) {
        val target = historyFile
        if (!target.isFile) return emptyList()
        return runCatching {
            val root = JsonParser.parseString(target.readText(StandardCharsets.UTF_8)).asJsonObject
            val array = root.getAsJsonArray("messages") ?: return emptyList()
            buildList {
                for (element in array) {
                    if (!element.isJsonObject) continue
                    val obj = element.asJsonObject
                    val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                        ?: UUID.randomUUID().toString()
                    val role = ChatRole.fromWire(obj.get("role")?.takeIf { !it.isJsonNull }?.asString)
                    val content = obj.get("content")?.takeIf { !it.isJsonNull }?.asString ?: continue
                    val createdAt = obj.get("createdAtMillis")?.takeIf { !it.isJsonNull }?.asLong
                        ?: System.currentTimeMillis()
                    val isError = obj.get("isError")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                    val contextAttached = obj.get("contextAttached")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                    if (role != ChatRole.SYSTEM) {
                        add(
                            ChatMessage(
                                id = id,
                                role = role,
                                content = content,
                                createdAtMillis = createdAt,
                                isStreaming = false,
                                isError = isError,
                                contextAttached = contextAttached,
                            ),
                        )
                    }
                }
            }.takeLast(MAX_STORED_MESSAGES)
        }.getOrElse { emptyList() }
    }

    fun save(messages: List<ChatMessage>) = synchronized(lock) {
        val persistable = messages
            .filter { it.role != ChatRole.SYSTEM && !it.isStreaming && it.content.isNotBlank() }
            .takeLast(MAX_STORED_MESSAGES)
        if (persistable.isEmpty()) {
            runCatching { historyFile.delete() }
            return
        }
        if (!filesDir.exists()) {
            filesDir.mkdirs()
        }
        AiConfigStore.restrictDirectoryPermissions(filesDir)

        val array = JsonArray()
        for (msg in persistable) {
            array.add(
                JsonObject().apply {
                    addProperty("id", msg.id)
                    addProperty("role", msg.role.wireValue)
                    addProperty("content", msg.content)
                    addProperty("createdAtMillis", msg.createdAtMillis)
                    addProperty("isError", msg.isError)
                    addProperty("contextAttached", msg.contextAttached)
                },
            )
        }
        val root = JsonObject().apply {
            addProperty("version", 1)
            add("messages", array)
        }

        val tmp = File(filesDir, ".$HISTORY_FILE_NAME.${UUID.randomUUID()}.tmp")
        try {
            tmp.writeText(gson.toJson(root), StandardCharsets.UTF_8)
            AiConfigStore.restrictFilePermissions(tmp)
            Files.move(
                tmp.toPath(),
                historyFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            AiConfigStore.restrictFilePermissions(historyFile)
        } finally {
            if (tmp.exists()) {
                runCatching { tmp.delete() }
            }
        }
    }

    fun clear() = synchronized(lock) {
        runCatching { historyFile.delete() }
    }

    fun storageFile(): File = historyFile

    companion object {
        internal const val HISTORY_FILE_NAME = "ai-history.json"
        const val MAX_STORED_MESSAGES = 80
    }
}
