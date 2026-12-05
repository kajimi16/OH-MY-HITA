package com.stupidtree.hita.desktop.host

import com.google.gson.Gson
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 已安装 JAR 插件的最小记录；[jar] 与 [sha256] 可为空（内置/直接安装）。 */
data class InstalledPluginRecord(
    val id: String,
    val version: String,
    val entryClass: String,
    val jar: String? = null,
    val sha256: String? = null,
    val localSource: String? = null,
)

/** `installed.json` 损坏；[backup] 是损坏文件被移到的位置（移动失败时为 null）。 */
class CorruptInstalledStoreException(
    message: String,
    val backup: File?,
) : Exception(message)

/**
 * `installed.json` 的简单读写。
 *
 * 契约：
 * - 读取缺失文件返回空列表；JSON 损坏时先备份为 `installed.json.corrupt-*`，
 *   再抛 [CorruptInstalledStoreException]，不静默当空。
 * - 写入使用同目录唯一临时文件，再尝试原子替换；失败清理临时文件并抛出。
 * - 不负责下载、校验或恢复 classloader；只持久化记录。
 */
class InstalledPluginStore(private val file: File) {

    private val gson = Gson()

    @Synchronized
    fun read(): List<InstalledPluginRecord> {
        if (!file.isFile) return emptyList()
        val text = try {
            file.readText()
        } catch (e: Exception) {
            throw CorruptInstalledStoreException(
                "无法读取 ${file.absolutePath}: ${e.message}",
                backupCorruptFile(),
            )
        }
        val parsed = runCatching {
            gson.fromJson(text, Array<InstalledPluginRecord>::class.java)?.toList()
        }.getOrNull()
        if (parsed == null) {
            val backup = backupCorruptFile()
            throw CorruptInstalledStoreException(
                "installed.json 损坏" + (backup?.let { "，已备份到 ${it.absolutePath}" } ?: "，备份失败"),
                backup,
            )
        }
        return parsed
    }

    @Synchronized
    fun write(records: List<InstalledPluginRecord>) {
        val parent = (file.parentFile ?: File(".")).absoluteFile
        parent.mkdirs()
        val temp = Files.createTempFile(parent.toPath(), "${file.name}.", ".tmp")
        try {
            Files.writeString(temp, gson.toJson(records), Charsets.UTF_8)
            try {
                Files.move(
                    temp,
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(temp) }
            throw t
        }
    }

    private fun backupCorruptFile(): File? {
        val parent = (file.parentFile ?: File(".")).absoluteFile
        val backup = File(
            parent,
            "${file.name}.corrupt-${System.currentTimeMillis()}-${System.nanoTime()}",
        )
        return runCatching {
            Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            backup
        }.getOrNull()
    }
}
