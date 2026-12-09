package com.stupidtree.hita.desktop.kit

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

/**
 * 线程安全、原子写盘的 JSON 文件存储，用于插件在 `ctx.filesDir()` / `dataDir` 内持久化状态。
 *
 * - 写入先落临时文件并尝试收敛为仅当前用户可读写权限，再原子替换目标文件；
 * - 读取遇到损坏 JSON 或空文件时调用可选回调并回退到 [defaultValue]。
 */
class AtomicJsonFileStore<T : Any>(
    val path: Path,
    private val type: Type,
    private val defaultValue: () -> T,
    private val gson: Gson = GsonBuilder().create(),
    private val ownerOnly: Boolean = true,
    private val onCorrupt: ((Throwable) -> Unit)? = null,
) {
    private val lock = Any()

    constructor(
        path: Path,
        clazz: Class<T>,
        defaultValue: () -> T,
        gson: Gson = GsonBuilder().create(),
        ownerOnly: Boolean = true,
        onCorrupt: ((Throwable) -> Unit)? = null,
    ) : this(
        path = path,
        type = clazz as Type,
        defaultValue = defaultValue,
        gson = gson,
        ownerOnly = ownerOnly,
        onCorrupt = onCorrupt,
    )

    fun load(): T = synchronized(lock) {
        if (!Files.isRegularFile(path)) return@synchronized defaultValue()
        val raw = try {
            Files.readString(path, StandardCharsets.UTF_8)
        } catch (t: Throwable) {
            onCorrupt?.invoke(t)
            return@synchronized defaultValue()
        }
        if (raw.isBlank()) {
            onCorrupt?.invoke(IllegalStateException("Empty JSON store: ${path.fileName}"))
            return@synchronized defaultValue()
        }
        return@synchronized try {
            gson.fromJson<T>(raw, type) ?: run {
                onCorrupt?.invoke(IllegalStateException("Null JSON decode result: ${path.fileName}"))
                defaultValue()
            }
        } catch (t: Throwable) {
            onCorrupt?.invoke(t)
            defaultValue()
        }
    }

    fun save(value: T) = synchronized(lock) {
        val parent = path.parent
        if (parent != null) {
            Files.createDirectories(parent)
            if (ownerOnly) restrictDirPermissions(parent)
        }
        val tmp = Files.createTempFile(
            parent ?: path.toAbsolutePath().parent,
            ".${path.fileName}-",
            ".tmp",
        )
        try {
            Files.writeString(tmp, gson.toJson(value), StandardCharsets.UTF_8)
            if (ownerOnly) restrictFilePermissions(tmp)
            try {
                Files.move(
                    tmp,
                    path,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
            }
            if (ownerOnly) restrictFilePermissions(path)
        } finally {
            runCatching { Files.deleteIfExists(tmp) }
        }
    }

    fun update(transform: (T) -> T): T = synchronized(lock) {
        val next = transform(load())
        save(next)
        next
    }

    /** 先覆写零字节再删除，避免敏感凭据在磁盘上残留。 */
    fun delete(): Boolean = synchronized(lock) {
        if (!Files.exists(path)) return@synchronized false
        runCatching {
            val size = Files.size(path).coerceIn(0L, 1024L * 1024L).toInt()
            if (size > 0) {
                Files.write(path, ByteArray(size))
            }
        }
        runCatching { Files.deleteIfExists(path) }.getOrDefault(false)
    }

    private fun restrictFilePermissions(target: Path) {
        val posixApplied = runCatching {
            Files.setPosixFilePermissions(
                target,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
            true
        }.getOrDefault(false)
        if (!posixApplied) {
            runCatching {
                val file = target.toFile()
                file.setReadable(false, false)
                file.setWritable(false, false)
                file.setExecutable(false, false)
                file.setReadable(true, true)
                file.setWritable(true, true)
            }
        }
    }

    private fun restrictDirPermissions(dir: Path) {
        runCatching {
            Files.setPosixFilePermissions(
                dir,
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE,
                ),
            )
        }
    }

    companion object {
        inline fun <reified T : Any> create(
            path: Path,
            noinline defaultValue: () -> T,
            gson: Gson = GsonBuilder().create(),
            ownerOnly: Boolean = true,
            noinline onCorrupt: ((Throwable) -> Unit)? = null,
        ): AtomicJsonFileStore<T> = AtomicJsonFileStore(
            path = path,
            type = object : TypeToken<T>() {}.type,
            defaultValue = defaultValue,
            gson = gson,
            ownerOnly = ownerOnly,
            onCorrupt = onCorrupt,
        )
    }
}
