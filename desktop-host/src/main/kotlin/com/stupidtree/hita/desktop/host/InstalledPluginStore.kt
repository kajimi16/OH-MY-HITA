package com.stupidtree.hita.desktop.host

import com.google.gson.Gson
import java.io.File
import java.io.IOException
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
)

/**
 * `installed.json` 的简单读写。
 *
 * 契约：
 * - 读取缺失/损坏文件返回空列表，不抛出到宿主启动路径。
 * - 写入先写同目录临时文件，再尝试原子替换；不支持原子移动时退化为替换移动。
 * - 不负责下载、校验或恢复 classloader；只持久化记录。
 */
class InstalledPluginStore(private val file: File) {

    private val gson = Gson()

    fun read(): List<InstalledPluginRecord> {
        if (!file.isFile) return emptyList()
        return runCatching {
            gson.fromJson(file.readText(), Array<InstalledPluginRecord>::class.java)?.toList()
                ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun write(records: List<InstalledPluginRecord>) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(gson.toJson(records))
        try {
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
    }
}
