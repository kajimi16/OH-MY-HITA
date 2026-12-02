package com.stupidtree.hitax.market

import android.content.Context
import com.stupidtree.hita.resolver.Lockfile
import com.stupidtree.hita.resolver.LockfileCodec
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * 持久化 `plugin-state/lock.json` 与 `lock.json.bak`（P2）。
 *
 * 契约：
 * - 写入先落 `.tmp` 并 `fd.sync()`，再原子替换主文件；替换前把旧主文件备份为 `.bak`。
 * - 主文件损坏或丢失时自动尝试从 `.bak` 恢复。
 */
class LockfileStore(val stateDir: File) {

    val lockFile: File = File(stateDir, "lock.json")
    val backupFile: File = File(stateDir, "lock.json.bak")

    sealed interface ReadResult {
        data class Ok(
            val lockfile: Lockfile,
            val sha256: String,
            val restoredFromBackup: Boolean,
        ) : ReadResult

        data object Empty : ReadResult

        data class Corrupt(val reason: String) : ReadResult
    }

    fun read(): ReadResult {
        val primaryError = if (lockFile.isFile) {
            val raw = runCatching { lockFile.readText(Charsets.UTF_8) }.getOrNull()
            if (raw != null) {
                val parsed = LockfileCodec.decode(raw)
                if (parsed.isSuccess) {
                    return ReadResult.Ok(
                        lockfile = parsed.getOrThrow(),
                        sha256 = sha256OfText(raw),
                        restoredFromBackup = false,
                    )
                }
                parsed.exceptionOrNull()?.message ?: "主 lock.json 解析失败"
            } else {
                "无法读取 lock.json"
            }
        } else {
            null
        }

        if (backupFile.isFile) {
            val bakRaw = runCatching { backupFile.readText(Charsets.UTF_8) }.getOrNull()
            if (bakRaw != null) {
                val parsedBak = LockfileCodec.decode(bakRaw)
                if (parsedBak.isSuccess) {
                    writeAtomicText(lockFile, bakRaw)
                    return ReadResult.Ok(
                        lockfile = parsedBak.getOrThrow(),
                        sha256 = sha256OfText(bakRaw),
                        restoredFromBackup = true,
                    )
                }
            }
        }

        return if (primaryError == null && !backupFile.isFile) {
            ReadResult.Empty
        } else {
            ReadResult.Corrupt(primaryError ?: "lock.json 与备份均损坏")
        }
    }

    fun write(lockfile: Lockfile): String {
        val encoded = LockfileCodec.encode(lockfile)
        if (lockFile.isFile) {
            val prev = runCatching { lockFile.readText(Charsets.UTF_8) }.getOrNull()
            if (prev != null && LockfileCodec.decode(prev).isSuccess) {
                writeAtomicText(backupFile, prev)
            }
        }
        writeAtomicText(lockFile, encoded)
        return sha256OfText(encoded)
    }

    fun restoreBackup(): Boolean {
        if (!backupFile.isFile) return false
        val bakRaw = runCatching { backupFile.readText(Charsets.UTF_8) }.getOrNull() ?: return false
        if (LockfileCodec.decode(bakRaw).isFailure) return false
        writeAtomicText(lockFile, bakRaw)
        return true
    }

    companion object {
        fun forContext(context: Context): LockfileStore =
            LockfileStore(File(context.filesDir, "plugin-state"))

        fun sha256OfText(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }

        internal fun writeAtomicText(target: File, content: String) {
            val parent = target.parentFile ?: error("目标路径缺少父目录：${target.path}")
            if (!parent.exists()) check(parent.mkdirs() || parent.exists()) {
                "无法创建状态目录：${parent.path}"
            }
            val tmp = File(parent, "${target.name}.tmp")
            FileOutputStream(tmp).use { fos ->
                fos.write(content.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                check(tmp.renameTo(target)) { "原子替换 ${target.name} 失败" }
            }
        }
    }
}
