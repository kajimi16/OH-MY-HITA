package com.stupidtree.hita.kernel

import dalvik.system.DexClassLoader
import dalvik.system.PathClassLoader
import java.io.File

/**
 * 动态 DEX/APK 插件 ClassLoader 生命周期管理器。
 *
 * 设计目标（面向 Android 14–16 / API 34–36）：
 * 1. **只读门禁**：在构造任何 ClassLoader 前强制 `setReadOnly()`，满足 Android 14+ Safer DCL 要求。
 * 2. **按 `(pluginId, canonicalPath, sha256)` 复用**：避免 UI 插件每次打开页面或安装校验后重复创建
 *    临时 `DexClassLoader` 并被 GC 回收，从而消除 Android 16 上频繁触发的 `DexFile.finalize` 告警。
 * 3. **受控释放 / 隔离退场**：
 *    - 实现了 [AutoCloseable] 的加载器（如测试替身或 `URLClassLoader`）在卸载、升级或加载失败时立即 `close()`。
 *    - Android 平台的 `BaseDexClassLoader` 未公开 `close()` 且受非 SDK 接口限制；退场时将其移入有界保留队列，
 *      避免在插件旧类仍可能被引用时触发 `DexFile.finalize` 告警或 `Failed to close dex file in finalizer`。
 * 4. **API 26+ 使用 [PathClassLoader]**：避开已在 Android 8+ 废弃的 `DexClassLoader(optimizedDirectory)`。
 */
class DexClassLoaderRegistry(
    private val loaderFactory: ClassLoaderFactory = DefaultPlatformClassLoaderFactory,
    private val loaderCloser: ClassLoaderCloser = DefaultClassLoaderCloser,
    private val maxRetiredRetained: Int = DEFAULT_MAX_RETIRED_RETAINED,
    private val logger: (message: String, error: Throwable?) -> Unit = { _, _ -> },
) {

    data class LoaderKey(
        val pluginId: String,
        val canonicalPath: String,
        val sha256: String,
    )

    data class AcquiredLoader(
        val classLoader: ClassLoader,
        val key: LoaderKey,
        val reused: Boolean,
    )

    fun interface ClassLoaderFactory {
        fun create(
            codeFile: File,
            optimizedDir: File?,
            parent: ClassLoader,
            sdkInt: Int?,
        ): ClassLoader
    }

    fun interface ClassLoaderCloser {
        /**
         * 尝试显式关闭加载器资源。
         *
         * @return `true` 表示底层资源已显式关闭，无需继续保留引用；`false` 表示无法通过公开 API 关闭。
         */
        fun close(loader: ClassLoader): Boolean
    }

    private data class ActiveEntry(
        val key: LoaderKey,
        val loader: ClassLoader,
    )

    private val lock = Any()
    private val active = LinkedHashMap<String, ActiveEntry>()
    private val retired = ArrayDeque<ClassLoader>()

    /**
     * 获取或创建一个受生命周期托管的插件 ClassLoader。
     *
     * 同一 [pluginId] 在路径与 [sha256] 未变化时会直接复用现有实例；
     * 若发生热更新/路径变化，会先创建新实例并把旧实例安全退场。
     */
    fun acquire(
        pluginId: String,
        codeFile: File,
        sha256: String,
        optimizedDir: File?,
        parent: ClassLoader,
        sdkInt: Int? = null,
    ): AcquiredLoader {
        requireReadOnlyCodeFile(codeFile, sdkInt, logger)
        val canonicalPath = runCatching { codeFile.canonicalPath }.getOrElse { codeFile.absolutePath }
        val key = LoaderKey(
            pluginId = pluginId,
            canonicalPath = canonicalPath,
            sha256 = sha256.lowercase(),
        )
        synchronized(lock) {
            val existing = active[pluginId]
            if (existing != null && existing.key == key) {
                return AcquiredLoader(existing.loader, key, reused = true)
            }
        }

        val created = loaderFactory.create(codeFile, optimizedDir, parent, sdkInt)
        var replaced: ClassLoader? = null
        var duplicateCreated: ClassLoader? = null
        var winner: ClassLoader = created
        var reused = false
        synchronized(lock) {
            val existing = active[pluginId]
            if (existing != null && existing.key == key) {
                // 并发场景下已有相同版本被另一线程抢先登记：复用已登记实例，并在锁外安全退场本次多余实例。
                winner = existing.loader
                reused = true
                duplicateCreated = created
            } else {
                if (existing != null) {
                    replaced = existing.loader
                }
                active[pluginId] = ActiveEntry(key, created)
            }
        }
        duplicateCreated?.let { retire(it) }
        replaced?.let { retire(it) }
        return AcquiredLoader(winner, key, reused = reused)
    }

    /**
     * 当加载前使用临时 key（如入口类名）登记、实例化后拿到真实 `plugin.id` 时，迁移登记键。
     */
    fun rekey(fromPluginId: String, toPluginId: String) {
        if (fromPluginId == toPluginId) return
        var evicted: ClassLoader? = null
        synchronized(lock) {
            val entry = active.remove(fromPluginId) ?: return
            val existingTarget = active.remove(toPluginId)
            if (existingTarget != null && existingTarget.loader !== entry.loader) {
                evicted = existingTarget.loader
            }
            active[toPluginId] = entry.copy(key = entry.key.copy(pluginId = toPluginId))
        }
        evicted?.let { retire(it) }
    }

    /** 释放指定插件当前持有的 ClassLoader（用于卸载、停用、隔离、回滚或替换前清理）。 */
    fun release(pluginId: String): Boolean {
        val removed = synchronized(lock) { active.remove(pluginId) } ?: return false
        retire(removed.loader)
        return true
    }

    /** 仅当当前登记项与 [key] 匹配时释放（用于新版本加载失败回滚，避免误伤并发安装的其它版本）。 */
    fun releaseIfMatches(key: LoaderKey): Boolean {
        val removed = synchronized(lock) {
            val current = active[key.pluginId]
            if (current != null && current.key == key) {
                active.remove(key.pluginId)
            } else {
                null
            }
        } ?: return false
        retire(removed.loader)
        return true
    }

    /** 清空全部活跃与退场记录（供测试或进程收尾使用）。 */
    fun clearAll() {
        val toClose = ArrayList<ClassLoader>()
        synchronized(lock) {
            active.values.forEach { toClose += it.loader }
            active.clear()
            toClose.addAll(retired)
            retired.clear()
        }
        toClose.forEach { loader ->
            runCatching { loaderCloser.close(loader) }
                .onFailure { logger("close plugin classloader failed", it) }
        }
    }

    fun isActive(pluginId: String): Boolean = synchronized(lock) { active.containsKey(pluginId) }

    fun activeCount(): Int = synchronized(lock) { active.size }

    fun retiredCount(): Int = synchronized(lock) { retired.size }

    private fun retire(loader: ClassLoader) {
        val closed = runCatching { loaderCloser.close(loader) }
            .onFailure { logger("close plugin classloader failed", it) }
            .getOrDefault(false)
        if (closed) return
        synchronized(lock) {
            retireUnclosedLocked(loader)
        }
    }

    private fun retireUnclosedLocked(loader: ClassLoader) {
        if (maxRetiredRetained <= 0) return
        if (retired.any { it === loader }) return
        while (retired.size >= maxRetiredRetained) {
            retired.removeFirst()
        }
        retired.addLast(loader)
    }

    companion object {
        const val ANDROID_8_API = 26
        const val ANDROID_14_API = 34
        const val DEFAULT_MAX_RETIRED_RETAINED = 32

        /**
         * 确保动态代码文件（.dex / .apk）处于只读状态。
         *
         * @return 完成后文件是否满足只读（`!file.canWrite()`）。
         */
        fun prepareReadOnlyCodeFile(file: File): Boolean {
            require(file.isFile) { "plugin code file missing: ${file.absolutePath}" }
            if (file.canWrite()) {
                file.setReadOnly()
            }
            return !file.canWrite()
        }

        /**
         * 在动态加载前校验只读权限。Android 14+（API 34–36）严格要求不可写，否则立即拒绝。
         */
        fun requireReadOnlyCodeFile(
            file: File,
            sdkInt: Int?,
            logger: (message: String, error: Throwable?) -> Unit = { _, _ -> },
        ) {
            val readOnly = prepareReadOnlyCodeFile(file)
            if (!readOnly) {
                if ((sdkInt ?: 0) >= ANDROID_14_API) {
                    throw IllegalStateException(
                        "动态代码文件必须为只读（Android 14+ 安全限制）：${file.absolutePath}"
                    )
                }
                logger("plugin code file remained writable before loading: ${file.absolutePath}", null)
            }
        }

        val DefaultPlatformClassLoaderFactory = ClassLoaderFactory { codeFile, optimizedDir, parent, sdkInt ->
            if ((sdkInt ?: 0) >= ANDROID_8_API || optimizedDir == null) {
                PathClassLoader(codeFile.absolutePath, parent)
            } else {
                optimizedDir.mkdirs()
                DexClassLoader(
                    codeFile.absolutePath,
                    optimizedDir.absolutePath,
                    null,
                    parent,
                )
            }
        }

        val DefaultClassLoaderCloser = ClassLoaderCloser { loader ->
            if (loader is AutoCloseable) {
                loader.close()
                true
            } else {
                false
            }
        }
    }
}
