package com.stupidtree.hitax.market

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.stupidtree.hita.kernel.PluginArtifactMeta
import com.stupidtree.hita.kernel.PluginDescriptor
import com.stupidtree.hita.kernel.PluginHost
import com.stupidtree.hita.kernel.PluginLoader
import com.stupidtree.hita.kernel.PluginOrigin
import com.stupidtree.hitax.BuildConfig
import com.stupidtree.hitax.plugin.PluginExemptions
import java.io.File

/**
 * T1 运行时插件的安装器：下载 → 校验 sha256 → 装进私有目录 → DexClassLoader 装载。
 *
 * 不处理 UI，也不决定什么时候安装，只保证「装/卸/恢复」三件事是幂等的。
 */
class PluginInstaller(
    private val context: Context,
    private val host: PluginHost,
) {

    private val root = File(context.filesDir, "runtime-plugins")
    private val installedFile = File(root, "installed.json")
    private val disabledFile = File(root, "disabled.json")
    private val gson = Gson()

    /** 停用集合：保留 plugin.dex，只是不装载。 */
    internal fun disabledIds(): Set<String> =
        parseDisabled(if (disabledFile.isFile) disabledFile.readText() else null)

    private fun saveDisabled(ids: Set<String>) {
        LockfileStore.writeAtomicText(disabledFile, gson.toJson(ids.toList()))
    }

    fun isEnabled(id: String): Boolean = id !in disabledIds()

    /** 开关语义：停用只卸载出内核并保留文件；启用从已落盘 dex 重新装载。 */
    fun setEnabled(id: String, enabled: Boolean) {
        val entry = installed().firstOrNull { it.id == id }
            ?: throw IllegalStateException("插件未安装")
        if (enabled && CompositionStore.isKillSwitched(context, CompositionKind.DEX, id)) {
            throw IllegalStateException("插件已被宿主安全开关停用")
        }
        if (enabled) {
            val dir = File(root, id)
            val dex = File(dir, "plugin.dex")
            if (!dex.isFile) throw IllegalStateException("插件文件不存在，请重新安装")
            PluginLoader(host, logger = { m, e -> log(m, e) })
                .loadAndInstall(
                    dex,
                    entry.entryClass,
                    File(dir, "opt"),
                    entry.artifactMeta(),
                    entry.descriptor(),
                    BuildConfig.API_ABI.takeIf { it.isNotBlank() },
                    entry.isExempt(),
                    android.os.Build.VERSION.SDK_INT,
                )
            saveDisabled(disabledIds() - id)
        } else {
            runCatching { host.uninstall(id) }
            saveDisabled(disabledIds() + id)
        }
        Log.i(TAG, "setEnabled ${entry.id}=$enabled")
    }

    fun installed(): List<MarketPlugin> = runCatching {
        if (!installedFile.isFile) return emptyList()
        filterInstalled(
            gson.fromJson(installedFile.readText(), Array<MarketPlugin>::class.java).toList(),
            root,
        )
    }.getOrDefault(emptyList())

    /**
     * 准备阶段：下载到 `.staging-<id>/plugin.dex` 并校验 sha256。
     *
     * 不卸载旧插件、不改 `installed.json`；失败只清理自己的 staging。
     */
    fun prepare(entry: MarketPlugin, indexBase: String?): PreparedArtifact.Dex {
        require(!CompositionStore.isKillSwitched(context, CompositionKind.DEX, entry.id)) {
            "插件已被宿主安全开关停用"
        }
        val staging = File(root, "$STAGING_PREFIX${entry.id}")
        staging.deleteRecursively()
        staging.mkdirs()
        val newDex = File(staging, "plugin.dex")
        try {
            fetch(entry, indexBase, newDex)

            val actual = PluginLoader.sha256(newDex)
            if (!actual.equals(entry.sha256, ignoreCase = true)) {
                throw IllegalStateException("sha256 校验失败：期望 ${entry.sha256}，实际 $actual")
            }
            return PreparedArtifact.Dex(entry, newDex)
        } catch (t: Throwable) {
            // 下载/校验失败发生在替换之前：旧插件与旧文件都还在，不要动它们。
            staging.deleteRecursively()
            throw t
        }
    }

    /**
     * 把已准备好的 dex 换入运行时目录并装载。不访问网络。
     *
     * 失败时恢复旧文件与旧装载状态；staging 目录在成功和失败路径都会清理。
     */
    fun attach(prepared: PreparedArtifact.Dex) {
        val entry = prepared.entry
        val dir = File(root, entry.id)
        val staging = prepared.stagedDex.parentFile ?: File(root, "$STAGING_PREFIX${entry.id}")
        val backup = File(root, "$BACKUP_PREFIX${entry.id}")
        backup.deleteRecursively()
        val wasEnabled = isEnabled(entry.id)
        val wasInstalledInHost = host.isInstalled(entry.id)
        val oldEntry = installed().firstOrNull { it.id == entry.id }
        var swapped = false
        var hostDetached = false

        try {
            check(prepared.stagedDex.isFile) { "插件文件已丢失，请重新安装" }

            // 旧版本仍在内存里时先卸载，否则 PluginHost.install 会直接忽略新实例。
            if (wasInstalledInHost) {
                host.uninstall(entry.id)
                hostDetached = true
            }
            if (dir.exists()) {
                check(dir.renameTo(backup)) { "无法备份旧版本，取消安装" }
                swapped = true
            }
            dir.mkdirs()
            check(prepared.stagedDex.renameTo(File(dir, "plugin.dex"))) { "插件落盘失败" }

            PluginLoader(host, logger = { m, e -> log(m, e) })
                .loadAndInstall(
                    File(dir, "plugin.dex"),
                    entry.entryClass,
                    File(dir, "opt"),
                    entry.artifactMeta(),
                    entry.descriptor(),
                    BuildConfig.API_ABI.takeIf { it.isNotBlank() },
                    entry.isExempt(),
                    android.os.Build.VERSION.SDK_INT,
                )
            if (!wasEnabled) host.uninstall(entry.id)

            saveInstalled(installed().filterNot { it.id == entry.id } + entry)
            saveDisabled(if (wasEnabled) disabledIds() - entry.id else disabledIds() + entry.id)
            backup.deleteRecursively()
            Log.i(TAG, "installed ${entry.id}@${entry.version}")
        } catch (t: Throwable) {
            if (swapped) {
                host.uninstall(entry.id)
                hostDetached = true
                dir.deleteRecursively()
                if (backup.exists()) backup.renameTo(dir)
            }
            if (hostDetached) {
                host.uninstall(entry.id)
                if (wasEnabled && oldEntry != null && File(dir, "plugin.dex").isFile) {
                    runCatching {
                        PluginLoader(host, logger = { m, e -> log(m, e) }).loadAndInstall(
                            File(dir, "plugin.dex"),
                            oldEntry.entryClass,
                            File(dir, "opt"),
                            oldEntry.artifactMeta(),
                            oldEntry.descriptor(),
                            BuildConfig.API_ABI.takeIf { it.isNotBlank() },
                            oldEntry.isExempt(),
                            android.os.Build.VERSION.SDK_INT,
                        )
                    }.onFailure { log("rollback failed: ${entry.id}", it) }
                }
            }
            throw t
        } finally {
            staging.deleteRecursively()
        }
    }

    /**
     * 安装一个市场插件：prepare + attach 的兼容包装。
     * 失败时抛异常，调用方负责提示；staging 会被清理。
     */
    fun install(entry: MarketPlugin, indexBase: String?) {
        attach(prepare(entry, indexBase))
    }

    /**
     * 本地侧载 `.dex` 插件：校验 sha256 与 API 版本后复用 [attach] 的原子落盘与回滚逻辑。
     *
     * 当 `discoverFromPlugin == true`（原始 `.dex` 无内嵌 `plugin.json`）时，在安装前
     * 先加载入口类读取真实 `plugin.id`、`displayName`、`requiresApi` 并做兼容性门禁校验。
     */
    fun installLocal(
        sourceDex: File,
        entry: MarketPlugin,
        discoverFromPlugin: Boolean = false,
    ): MarketPlugin {
        require(sourceDex.isFile) { "本地 DEX 文件不存在" }
        val actual = PluginLoader.sha256(sourceDex)
        require(actual.equals(entry.sha256, ignoreCase = true)) {
            "sha256 校验失败：期望 ${entry.sha256}，实际 $actual"
        }
        require(entry.entryClass.isNotBlank()) { "缺少插件入口类名" }

        val finalEntry = if (discoverFromPlugin) {
            val probeDir = File(root, ".probe-local")
            probeDir.deleteRecursively()
            probeDir.mkdirs()
            val probeDex = File(probeDir, "plugin.dex")
            try {
                sourceDex.copyTo(probeDex, overwrite = true)
                probeDex.setReadOnly()
                val loader = dalvik.system.DexClassLoader(
                    probeDex.absolutePath,
                    File(probeDir, "opt").apply { mkdirs() }.absolutePath,
                    null,
                    PluginLoader::class.java.classLoader!!,
                )
                val clazz = Class.forName(entry.entryClass, true, loader)
                val plugin = clazz.getDeclaredConstructor().newInstance() as? com.stupidtree.hita.api.Plugin
                    ?: throw IllegalStateException("入口类未实现 Plugin 接口：${entry.entryClass}")
                require(LOCAL_ID_PATTERN.matches(plugin.id)) { "非法的插件 id：${plugin.id}" }
                require(plugin.requiresApi <= com.stupidtree.hita.api.HITA_API_VERSION) {
                    "插件需要宿主 API ${plugin.requiresApi}，当前 ${com.stupidtree.hita.api.HITA_API_VERSION}"
                }
                entry.copy(
                    id = plugin.id,
                    name = plugin.displayName.takeIf { it.isNotBlank() } ?: entry.name,
                    apiVersion = plugin.requiresApi,
                    minHostApi = plugin.requiresApi,
                    requiresApi = plugin.requiresApi,
                )
            } finally {
                probeDir.deleteRecursively()
            }
        } else {
            require(LOCAL_ID_PATTERN.matches(entry.id)) { "非法的插件 id：${entry.id}" }
            val minApi = maxOf(entry.apiVersion, entry.minHostApi ?: 0, entry.requiresApi ?: 0)
            require(minApi <= com.stupidtree.hita.api.HITA_API_VERSION) {
                "插件需要宿主 API $minApi，当前 ${com.stupidtree.hita.api.HITA_API_VERSION}"
            }
            entry
        }

        require(!CompositionStore.isKillSwitched(context, CompositionKind.DEX, finalEntry.id)) {
            "插件已被宿主安全开关停用"
        }
        val staging = File(root, "$STAGING_PREFIX${finalEntry.id}")
        staging.deleteRecursively()
        staging.mkdirs()
        val stagedDex = File(staging, "plugin.dex")
        sourceDex.copyTo(stagedDex, overwrite = true)
        attach(PreparedArtifact.Dex(finalEntry, stagedDex))
        return finalEntry
    }

    /**
     * 在不触发类初始化（`initialize = false`）的前提下，从本地 `.dex` 中筛出实现 [com.stupidtree.hita.api.Plugin] 的具体类。
     */
    fun discoverPluginEntryClasses(sourceDex: File, candidates: List<String>): List<String> {
        if (!sourceDex.isFile || candidates.isEmpty()) return emptyList()
        val probeDir = File(root, ".probe-inspect")
        probeDir.deleteRecursively()
        probeDir.mkdirs()
        val probeDex = File(probeDir, "inspect.dex")
        return try {
            sourceDex.copyTo(probeDex, overwrite = true)
            probeDex.setReadOnly()
            val loader = dalvik.system.DexClassLoader(
                probeDex.absolutePath,
                File(probeDir, "opt").apply { mkdirs() }.absolutePath,
                null,
                PluginLoader::class.java.classLoader!!,
            )
            val pluginIface = com.stupidtree.hita.api.Plugin::class.java
            candidates.filter { name ->
                runCatching {
                    val clazz = Class.forName(name, false, loader)
                    pluginIface.isAssignableFrom(clazz) &&
                        !clazz.isInterface &&
                        !java.lang.reflect.Modifier.isAbstract(clazz.modifiers)
                }.getOrDefault(false)
            }
        } catch (t: Throwable) {
            log("discoverPluginEntryClasses failed", t)
            emptyList()
        } finally {
            probeDir.deleteRecursively()
        }
    }

    /** 清理所有未完成的 staging 目录（成功、失败、取消路径都适用）。 */
    fun cleanupStaging() {
        root.listFiles { file -> file.isDirectory && file.name.startsWith(STAGING_PREFIX) }
            ?.forEach { it.deleteRecursively() }
    }

    fun uninstall(id: String) {
        runCatching { host.uninstall(id) }
        File(root, id).deleteRecursively()
        saveInstalled(installed().filterNot { it.id == id })
        saveDisabled(disabledIds() - id)
    }

    /** 应用启动时恢复上次安装过的运行时插件。单个失败不影响其它插件。 */
    fun restore() {
        val safety = CompositionStore.killSwitches(context)
        installed().forEach { entry ->
            if (CompositionTarget(CompositionKind.DEX, entry.id) in safety) {
                Log.i(TAG, "skip ${entry.id}: host kill switch")
                return@forEach
            }
            if (!isEnabled(entry.id)) {
                Log.i(TAG, "skip ${entry.id}: disabled")
                return@forEach
            }
            val dex = File(File(root, entry.id), "plugin.dex")
            if (!dex.isFile) {
                Log.w(TAG, "skip ${entry.id}: plugin.dex missing")
                return@forEach
            }
            runCatching {
                PluginLoader(host, logger = { m, e -> log(m, e) })
                    .loadAndInstall(
                        dex,
                        entry.entryClass,
                        File(File(root, entry.id), "opt"),
                        entry.artifactMeta(),
                        entry.descriptor(),
                        BuildConfig.API_ABI.takeIf { it.isNotBlank() },
                        entry.isExempt(),
                        android.os.Build.VERSION.SDK_INT,
                    )
            }.onFailure { log("restore failed: ${entry.id}", it) }
        }
    }

    private fun MarketPlugin.artifactMeta(): PluginArtifactMeta = PluginArtifactMeta(
        id = id,
        requiresApi = apiVersion,
        minHostApi = minHostApi,
        maxHostApi = maxHostApi,
        apiAbi = apiAbi,
        minSdk = minSdk,
        version = version,
    )

    private fun MarketPlugin.descriptor(): PluginDescriptor = PluginDescriptor(
        id = id,
        requires = requires.orEmpty(),
        provides = provides.orEmpty(),
        origin = PluginOrigin.DEX,
        version = version,
    )

    private fun MarketPlugin.isExempt(): Boolean = PluginExemptions.isExempt(
        context,
        id,
        version,
        com.stupidtree.hita.api.HITA_API_VERSION,
    )

    private fun fetch(entry: MarketPlugin, indexBase: String?, target: File) {
        PluginFetch.download(entry.url, indexBase, target)
    }

    fun rawInstalledRecords(): List<MarketPlugin> = runCatching {
        if (!installedFile.isFile) return emptyList()
        gson.fromJson(installedFile.readText(), Array<MarketPlugin>::class.java).toList()
    }.getOrDefault(emptyList())

    fun isArtifactValid(record: MarketPlugin): Boolean {
        val dex = File(File(root, record.id), "plugin.dex")
        return dex.isFile && runCatching {
            PluginLoader.sha256(dex).equals(record.sha256, ignoreCase = true)
        }.getOrDefault(false)
    }

    /**
     * 为事务保存安装前快照（旧文件拷贝 + installed/disabled 元数据）。
     */
    fun captureBefore(id: String, txnDir: File): com.stupidtree.hita.resolver.BeforePluginSnapshot {
        val entry = rawInstalledRecords().firstOrNull { it.id == id }
        val dex = File(File(root, id), "plugin.dex")
        val existed = entry != null || dex.isFile
        val wasEnabled = existed && isEnabled(id)
        var subdir: String? = null
        if (existed) {
            val snapDir = File(txnDir, id)
            snapDir.mkdirs()
            if (dex.isFile) {
                dex.copyTo(File(snapDir, "plugin.dex"), overwrite = true)
            }
            if (entry != null) {
                LockfileStore.writeAtomicText(File(snapDir, "entry.json"), gson.toJson(entry))
            }
            subdir = id
        }
        return com.stupidtree.hita.resolver.BeforePluginSnapshot(
            id = com.stupidtree.hita.resolver.PluginId(id),
            type = com.stupidtree.hita.resolver.PluginType.DEX,
            existed = existed,
            wasEnabled = wasEnabled,
            version = entry?.version,
            sha256 = entry?.sha256,
            snapshotSubdir = subdir,
        )
    }

    /**
     * 按事务前快照恢复磁盘文件、记录与宿主装载状态；不删除缓存，不调用 purgeData。
     */
    fun restoreFromBefore(before: com.stupidtree.hita.resolver.BeforePluginSnapshot, txnDir: File) {
        val id = before.id.value
        runCatching { host.uninstall(id) }
        val dir = File(root, id)
        if (!before.existed) {
            dir.deleteRecursively()
            saveInstalled(rawInstalledRecords().filterNot { it.id == id })
            saveDisabled(disabledIds() - id)
            return
        }

        val snapDir = File(txnDir, before.snapshotSubdir ?: id)
        val snapDex = File(snapDir, "plugin.dex")
        val snapEntryFile = File(snapDir, "entry.json")
        val restoredEntry = if (snapEntryFile.isFile) {
            runCatching { gson.fromJson(snapEntryFile.readText(), MarketPlugin::class.java) }.getOrNull()
        } else {
            null
        }
        if (snapDex.isFile) {
            dir.deleteRecursively()
            dir.mkdirs()
            snapDex.copyTo(File(dir, "plugin.dex"), overwrite = true)
        }
        if (restoredEntry != null) {
            saveInstalled(rawInstalledRecords().filterNot { it.id == id } + restoredEntry)
        }
        saveDisabled(if (before.wasEnabled) disabledIds() - id else disabledIds() + id)
        if (before.wasEnabled && restoredEntry != null && File(dir, "plugin.dex").isFile) {
            runCatching {
                PluginLoader(host, logger = { m, e -> log(m, e) }).loadAndInstall(
                    File(dir, "plugin.dex"),
                    restoredEntry.entryClass,
                    File(dir, "opt"),
                    restoredEntry.artifactMeta(),
                    restoredEntry.descriptor(),
                    BuildConfig.API_ABI.takeIf { it.isNotBlank() },
                    restoredEntry.isExempt(),
                    android.os.Build.VERSION.SDK_INT,
                )
            }.onFailure { log("restoreFromBefore reload failed: $id", it) }
        }
    }

    /** 将损坏或缺失校验失败的条目移入隔离目录，并从 installed.json 移除。 */
    fun quarantine(id: String, quarantineDir: File) {
        val dir = File(root, id)
        if (dir.exists()) {
            quarantineDir.parentFile?.mkdirs()
            if (!dir.renameTo(quarantineDir)) {
                runCatching {
                    dir.copyRecursively(quarantineDir, overwrite = true)
                    dir.deleteRecursively()
                }
            }
        }
        saveInstalled(rawInstalledRecords().filterNot { it.id == id })
        saveDisabled(disabledIds() - id)
    }

    private fun saveInstalled(list: List<MarketPlugin>) {
        LockfileStore.writeAtomicText(installedFile, gson.toJson(list))
    }

    private fun log(message: String, error: Throwable?) {
        if (error == null) Log.i(TAG, message) else Log.e(TAG, message, error)
    }

    companion object {
        private const val TAG = "PluginInstaller"
        private const val STAGING_PREFIX = ".staging-"
        private const val BACKUP_PREFIX = ".backup-"
        private val LOCAL_ID_PATTERN = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$")

        /** 容忍损坏/缺失的 disabled.json：宁可全部启用，也不要启动崩溃。 */
        internal fun parseDisabled(text: String?): Set<String> = runCatching {
            if (text.isNullOrBlank()) emptySet()
            else Gson().fromJson(text, Array<String>::class.java).toSet()
        }.getOrDefault(emptySet())

        /** 文件被外部删除或内容损坏时不要继续显示「已安装」。 */
        internal fun filterInstalled(
            records: List<MarketPlugin>,
            root: File,
        ): List<MarketPlugin> = records.filter { record ->
            val dex = File(File(root, record.id), "plugin.dex")
            dex.isFile && runCatching {
                PluginLoader.sha256(dex).equals(record.sha256, ignoreCase = true)
            }.getOrDefault(false)
        }
    }

}
