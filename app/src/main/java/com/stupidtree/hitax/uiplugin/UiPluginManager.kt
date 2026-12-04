package com.stupidtree.hitax.uiplugin

import android.content.Context
import android.util.Log
import com.google.gson.JsonParser
import com.stupidtree.hita.api.ComposeUiPlugin
import com.stupidtree.hita.api.HITA_API_VERSION
import com.stupidtree.hita.kernel.CompatibilityResult
import com.stupidtree.hita.kernel.DexClassLoaderRegistry
import com.stupidtree.hita.kernel.PluginArtifactMeta
import com.stupidtree.hita.kernel.PluginCompatibility
import com.stupidtree.hitax.BuildConfig
import com.stupidtree.hitax.market.CompositionKind
import com.stupidtree.hitax.market.CompositionStore
import com.stupidtree.hitax.market.CompositionTarget
import com.stupidtree.hitax.plugin.PluginExemptions
import com.stupidtree.hitax.plugin.PluginLabelResolver
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * 运行时界面插件的安装 / 卸载 / 加载。
 *
 * 插件是一个 APK：只有 classes.dex 与 assets/plugin.json，没有四大组件。
 * 宿主把 APK 复制到 filesDir/ui-plugins/<id>/plugin.apk，用 DexClassLoader 加载，
 * 界面由 [com.stupidtree.hitax.uiplugin.PluginUiActivity] 承载。
 */
class UiPluginManager(private val context: Context) {

    private val root = File(context.filesDir, "ui-plugins")

    fun installed(): List<InstalledUiPlugin> =
        UiPluginStore.list(context)
            .filter { isUsable(it) }
            .map { it.copy(enabled = !UiPluginStore.isDisabled(context, it.id)) }

    fun rawRecords(): List<InstalledUiPlugin> =
        UiPluginStore.list(context)
            .map { it.copy(enabled = !UiPluginStore.isDisabled(context, it.id)) }

    fun captureBefore(id: String, txnDir: File): com.stupidtree.hita.resolver.BeforePluginSnapshot {
        val record = UiPluginStore.find(context, id)
        val apk = runCatching { File(pluginDir(id), "plugin.apk") }.getOrNull()
        val existed = record != null || (apk != null && apk.isFile)
        val wasEnabled = existed && !UiPluginStore.isDisabled(context, id)
        var subdir: String? = null
        if (existed) {
            val snapDir = File(txnDir, "ui-$id")
            snapDir.mkdirs()
            val srcApk = record?.apkPath?.let(::File)?.takeIf { it.isFile } ?: apk?.takeIf { it.isFile }
            if (srcApk != null) {
                srcApk.copyTo(File(snapDir, "plugin.apk"), overwrite = true)
            }
            if (record != null) {
                com.stupidtree.hitax.market.LockfileStore.writeAtomicText(
                    File(snapDir, "ui-record.json"),
                    com.google.gson.Gson().toJson(record),
                )
            }
            subdir = "ui-$id"
        }
        return com.stupidtree.hita.resolver.BeforePluginSnapshot(
            id = com.stupidtree.hita.resolver.PluginId(id),
            type = com.stupidtree.hita.resolver.PluginType.UI,
            existed = existed,
            wasEnabled = wasEnabled,
            version = record?.version,
            sha256 = record?.sha256,
            snapshotSubdir = subdir,
        )
    }

    fun restoreFromBefore(before: com.stupidtree.hita.resolver.BeforePluginSnapshot, txnDir: File) {
        val id = before.id.value
        classLoaderRegistry.release(id)
        val dir = runCatching { pluginDir(id) }.getOrNull()
        if (!before.existed) {
            dir?.deleteRecursively()
            UiPluginStore.removeSync(context, id)
            UiPluginStore.setEnabledSync(context, id, true)
            return
        }
        val snapDir = File(txnDir, before.snapshotSubdir ?: "ui-$id")
        val snapApk = File(snapDir, "plugin.apk")
        val snapRecordFile = File(snapDir, "ui-record.json")
        val oldRecord = if (snapRecordFile.isFile) {
            runCatching {
                com.google.gson.Gson().fromJson(snapRecordFile.readText(), InstalledUiPlugin::class.java)
            }.getOrNull()
        } else {
            null
        }
        if (dir != null && snapApk.isFile) {
            dir.deleteRecursively()
            dir.mkdirs()
            val targetApk = File(dir, "plugin.apk")
            snapApk.copyTo(targetApk, overwrite = true)
            targetApk.setReadOnly()
        }
        if (oldRecord != null) {
            UiPluginStore.putSync(context, oldRecord)
        }
        UiPluginStore.setEnabledSync(context, id, before.wasEnabled)
    }

    fun quarantine(id: String, quarantineDir: File) {
        classLoaderRegistry.release(id)
        val dir = runCatching { pluginDir(id) }.getOrNull()
        if (dir != null && dir.exists()) {
            quarantineDir.parentFile?.mkdirs()
            if (!dir.renameTo(quarantineDir)) {
                runCatching {
                    dir.copyRecursively(quarantineDir, overwrite = true)
                    dir.deleteRecursively()
                }
            }
        }
        UiPluginStore.removeSync(context, id)
    }

    data class InstalledMainTab(
        val plugin: InstalledUiPlugin,
        val spec: com.stupidtree.hita.api.MainTabSpec,
    )

    /**
     * 所有启用插件贡献的主界面 tab，按 order 排序。
     *
     * 只读取一次安装列表，并把同一快照传给每个插件的依赖检查；这样每个 APK
     * 在一次主界面构建中最多校验一次，而不是每个插件再全量扫描一遍。
     */
    fun mainTabs(): List<InstalledMainTab> = availableMainTabs(allowExplicitPlacement = false)

    /** 仅供宿主底栏编辑器：用户可显式嵌入无 mainTabs 声明的已启用界面插件。 */
    internal fun embeddableMainTabs(): List<InstalledMainTab> = availableMainTabs(allowExplicitPlacement = true)

    private fun availableMainTabs(allowExplicitPlacement: Boolean): List<InstalledMainTab> {
        val installed = installed()
        val installedById = installed.associateBy { it.id }
        val safety = CompositionStore.killSwitches(context)
        return installed
            .filter { it.enabled && CompositionTarget(CompositionKind.UI, it.id) !in safety }
            .filter { compatibility(it, installedById).satisfied }
            .flatMap { plugin ->
                val declared = plugin.mainTabs
                val tabs = if (declared != null && (declared.isNotEmpty() || !allowExplicitPlacement)) {
                    declared
                } else if (
                    allowExplicitPlacement ||
                    com.stupidtree.hita.api.RuntimeUiService.CAP_MAIN_TAB in plugin.capabilities
                ) {
                    listOf(
                        com.stupidtree.hita.api.MainTabSpec(
                            id = plugin.id,
                            title = plugin.name,
                        )
                    )
                } else {
                    emptyList()
                }
                tabs.map { InstalledMainTab(plugin, it) }
            }
            .sortedBy { it.spec.order }
    }

    /** 从插件 APK 的 assets 中读取主界面 tab 图标；失败回退 null。 */
    fun loadMainTabIcon(record: InstalledUiPlugin, assetPath: String?): android.graphics.drawable.Drawable? {
        val path = assetPath?.trim()?.trimStart('/')?.takeIf { it.isNotBlank() } ?: return null
        if (path.contains("..")) return null
        return runCatching {
            java.util.zip.ZipFile(record.apkPath).use { zip ->
                val entry = zip.getEntry("assets/$path") ?: return@use null
                val bitmap = android.graphics.BitmapFactory.decodeStream(zip.getInputStream(entry))
                    ?: return@use null
                android.graphics.drawable.BitmapDrawable(context.resources, bitmap)
            }
        }.getOrNull()
    }

    /** 按 capability 找一个可用的已安装插件；找不到返回 null。 */
    fun enabled(): List<InstalledUiPlugin> {
        val safety = CompositionStore.killSwitches(context)
        return installed().filter {
            it.enabled && CompositionTarget(CompositionKind.UI, it.id) !in safety
        }
    }

    /**
     * 路由前预检：文件必须存在且哈希与安装记录一致。
     *
     * 损坏的插件直接停用并返回 null，让调用方回退内置页面，而不是等
     * [com.stupidtree.hitax.uiplugin.PluginUiActivity] 打开后才失败。
     */
    /**
     * 校验 UI 插件的服务/插件/preset 依赖。缺 required 依赖时不参与路由；
     * optional 缺失或 preset 未验证时仍可运行，但标记 degraded。
     */
    fun compatibility(
        record: InstalledUiPlugin,
        installedById: Map<String, InstalledUiPlugin> = installed().associateBy { it.id },
    ): UiCompatibility {
        val app = context.applicationContext as? com.stupidtree.hitax.HApplication
        return compatibilityFrom(
            record,
            installedById,
            hasService = { app?.pluginHost?.hasService(it) == true },
            activePreset = com.stupidtree.hitax.market.PresetStateStore.activeId(context),
        )
    }

    internal fun compatibilityFrom(
        record: InstalledUiPlugin,
        installedById: Map<String, InstalledUiPlugin>,
        hasService: (String) -> Boolean,
        activePreset: String?,
    ): UiCompatibility {
        val issues = mutableListOf<DependencyIssue>()
        record.requiresServices.orEmpty().sorted().filterNot(hasService).forEach {
            issues += DependencyIssue(DependencyIssueKind.MISSING_SERVICE, it)
        }
        record.requiresPlugins.orEmpty().forEach { requirement ->
            val dep = installedById[requirement.id]
            if (dep == null || !dep.enabled || (requirement.minVersion != null &&
                    com.stupidtree.hitax.market.PluginVersion.compare(dep.version, requirement.minVersion) < 0)
            ) {
                val kind = if (requirement.optional) DependencyIssueKind.OPTIONAL_PLUGIN
                    else DependencyIssueKind.MISSING_PLUGIN
                issues += DependencyIssue(kind, requirement.id)
            }
        }

        val contract = record.uiContract ?: UiPluginContract()
        val presetVerified = contract.targetPreset == null || contract.targetPreset == activePreset ||
            activePreset in contract.supportedPresets
        if (!presetVerified) issues += DependencyIssue(DependencyIssueKind.PRESET_UNVERIFIED, null)
        return UiCompatibility(
            satisfied = issues.none { it.kind == DependencyIssueKind.MISSING_SERVICE || it.kind == DependencyIssueKind.MISSING_PLUGIN },
            degraded = issues.any { it.kind == DependencyIssueKind.OPTIONAL_PLUGIN || it.kind == DependencyIssueKind.PRESET_UNVERIFIED },
            presetVerified = presetVerified,
            reasons = issues.map {
                when (it.kind) {
                    DependencyIssueKind.MISSING_SERVICE -> "缺少服务 ${it.target}"
                    DependencyIssueKind.MISSING_PLUGIN -> "缺少依赖：${it.target}"
                    DependencyIssueKind.OPTIONAL_PLUGIN -> "可选依赖未满足：${it.target}"
                    DependencyIssueKind.PRESET_UNVERIFIED -> "未验证的整合包：$activePreset"
                }
            },
            issues = issues,
        )
    }

    fun resolveForCapability(capability: String): InstalledUiPlugin? {
        val installed = installed()
        val installedById = installed.associateBy { it.id }
        val safety = CompositionStore.killSwitches(context)
        return installed.firstOrNull {
            it.enabled &&
                CompositionTarget(CompositionKind.UI, it.id) !in safety &&
                capability in it.capabilities &&
                compatibility(it, installedById).satisfied
        }
    }

    fun isUsable(record: InstalledUiPlugin): Boolean = runCatching {
        val apk = File(record.apkPath)
        apk.isFile && sha256(apk).equals(record.sha256, ignoreCase = true)
    }.getOrDefault(false)

    /** 启用/停用已安装插件；停用后不再参与能力路由，但文件保留。 */
    fun setEnabled(id: String, enabled: Boolean): Boolean {
        UiPluginStore.find(context, id) ?: return false
        if (enabled && CompositionTarget(CompositionKind.UI, id) in CompositionStore.killSwitches(context)) {
            return false
        }
        UiPluginStore.setEnabled(context, id, enabled)
        return true
    }

    data class Metadata(
        val id: String,
        val name: String,
        val version: String,
        val entryClass: String,
        val apiVersion: Int,
        val composeVersion: String,
        val capabilities: List<String>,
        val mainTabs: List<com.stupidtree.hita.api.MainTabSpec> = emptyList(),
        val minSdk: Int = 0,
        val minHostApi: Int? = null,
        val maxHostApi: Int? = null,
        val apiAbi: String? = null,
        val requiresServices: Set<String> = emptySet(),
        val requiresPlugins: List<UiPluginRequirement> = emptyList(),
        val uiContract: UiPluginContract = UiPluginContract(),
        val container: UiContainerOptions? = null,
        val containerPages: Map<String, UiContainerOptions> = emptyMap(),
    )

    enum class DependencyIssueKind { MISSING_SERVICE, MISSING_PLUGIN, OPTIONAL_PLUGIN, PRESET_UNVERIFIED }
    data class DependencyIssue(val kind: DependencyIssueKind, val target: String?)

    data class UiCompatibility(
        val satisfied: Boolean,
        val degraded: Boolean,
        val presetVerified: Boolean,
        val reasons: List<String> = emptyList(),
        val issues: List<DependencyIssue> = emptyList(),
    )

    private fun requireValidId(id: String) {
        require(ID_PATTERN.matches(id)) { "非法的插件 id：$id" }
    }

    /** 插件目录必须严格位于 root 之下，防止 id 里带 ../ 越界。 */
    private fun pluginDir(id: String): File {
        requireValidId(id)
        val rootCanonical = root.canonicalFile
        val dir = File(rootCanonical, id).canonicalFile
        require(dir.parentFile == rootCanonical) { "插件目录越界：$id" }
        return dir
    }


    /**
     * 从已准备好的文件安装；调用方负责下载/落 staging，[expectedSha256] 来自市场索引。
     *
     * 这里仍会重新计算哈希并和 [expectedSha256] 比对，防止准备与落盘之间文件被替换。
     */
    fun installFile(file: File, expectedSha256: String?): InstalledUiPlugin {
        val actual = sha256(file)
        if (expectedSha256 != null) {
            require(actual.equals(expectedSha256, ignoreCase = true)) {
                "sha256 校验失败：期望 $expectedSha256，实际 $actual"
            }
        }
        val meta = readMetadata(file)
        require(!CompositionStore.isKillSwitched(context, CompositionKind.UI, meta.id)) {
            "插件已被宿主安全开关停用"
        }
        val compatibility = PluginCompatibility.check(
            meta = PluginArtifactMeta(
                id = meta.id,
                requiresApi = meta.apiVersion,
                minHostApi = meta.minHostApi,
                maxHostApi = meta.maxHostApi,
                apiAbi = meta.apiAbi,
                minSdk = meta.minSdk,
            ),
            hostApi = HITA_API_VERSION,
            hostAbi = BuildConfig.API_ABI.takeIf { it.isNotBlank() },
            sdkInt = android.os.Build.VERSION.SDK_INT,
            exempt = PluginExemptions.isExempt(
                context,
                meta.id,
                meta.version,
                HITA_API_VERSION,
            ),
        )
        if (compatibility is CompatibilityResult.Rejected) {
            error("插件不兼容：${compatibility.reasons.joinToString("; ")}")
        }
        require(meta.composeVersion.isBlank() || meta.composeVersion == COMPOSE_RUNTIME_VERSION) {
            "插件基于 Compose ${meta.composeVersion}，宿主运行时为 $COMPOSE_RUNTIME_VERSION"
        }
        val dir = pluginDir(meta.id).apply { mkdirs() }
        // 先落到 staging 并通过校验，再替换旧版本，避免坏包把已装插件弄坏
        val staging = File(dir, "plugin-new.apk")
        file.copyTo(staging, overwrite = true)
        require(sha256(staging) == actual) { "复制后校验失败" }
        // Android 14+ 要求动态加载的 dex/apk 不可写；在类加载前就收紧权限。
        staging.setReadOnly()

        // 替换前保留旧 APK；后续任一步失败都恢复旧文件与旧记录，避免“新版本没装成、旧版本也没了”。
        val apk = File(dir, "plugin.apk")
        val backup = File(dir, "plugin-old.apk")
        val oldRecord = UiPluginStore.find(context, meta.id)
        classLoaderRegistry.release(meta.id)
        backup.delete()
        if (apk.isFile) check(apk.renameTo(backup)) { "无法备份旧插件" }
        try {
            File(dir, "oat").deleteRecursively()
            check(staging.renameTo(apk)) { "替换插件文件失败" }
            // Android 14 起，动态加载的代码文件必须是只读的
            apk.setReadOnly()
            require(sha256(apk) == actual) { "落盘校验失败" }
            // 必须从最终路径加载：staging 会被 rename，旧 DexClassLoader 的路径随后失效。
            val plugin = loadClass(meta.id, apk, actual, meta.entryClass)
            require(plugin is ComposeUiPlugin) { "入口类未实现 ComposeUiPlugin" }
            require(plugin.id == meta.id) { "id 不一致：${plugin.id} vs ${meta.id}" }
            require(plugin.requiresApi <= HITA_API_VERSION) {
                "插件需要 api ${plugin.requiresApi}，当前宿主 $HITA_API_VERSION"
            }

            val installed = InstalledUiPlugin(
                id = meta.id,
                name = PluginLabelResolver.composePluginLabel(context, plugin),
                version = meta.version,
                entryClass = meta.entryClass,
                apkPath = apk.absolutePath,
                sha256 = actual,
                capabilities = meta.capabilities,
                requiresServices = meta.requiresServices,
                requiresPlugins = meta.requiresPlugins,
                uiContract = meta.uiContract,
                container = meta.container,
                containerPages = meta.containerPages,
                mainTabs = meta.mainTabs.ifEmpty {
                    if (com.stupidtree.hita.api.RuntimeUiService.CAP_MAIN_TAB in meta.capabilities) {
                        listOf(
                            com.stupidtree.hita.api.MainTabSpec(
                                id = meta.id,
                                title = PluginLabelResolver.composePluginLabel(context, plugin),
                            )
                        )
                    } else {
                        emptyList()
                    }
                },
            )
            UiPluginStore.put(context, installed)
            // 重装同一个 id 时旧记录可能仍在 disabled 集合里；安装完成应视为启用。
            UiPluginStore.setEnabled(context, meta.id, true)
            backup.delete()
            com.stupidtree.hitax.analytics.UsageAnalytics.record(
                context,
                com.stupidtree.hitax.analytics.UsageEventAllowlist.PLUGIN_INSTALL,
                pluginId = meta.id,
            )
            return installed
        } catch (t: Throwable) {
            classLoaderRegistry.release(meta.id)
            staging.delete()
            apk.delete()
            if (backup.isFile) backup.renameTo(apk)
            if (oldRecord != null) UiPluginStore.put(context, oldRecord) else UiPluginStore.remove(context, meta.id)
            throw t
        }
    }

    /** 供 materializer 在准备阶段校验已下载的文件；安装阶段还会再校验一次。 */
    fun sha256Of(file: File): String = sha256(file)

    fun uninstall(id: String) {
        classLoaderRegistry.release(id)
        runCatching { com.stupidtree.hitax.background.BackgroundTaskServiceImpl(context).cancelAll(id) }
        val dir = runCatching { pluginDir(id) }.getOrNull()
        if (dir != null) {
            runCatching { dir.deleteRecursively() }
                .onFailure { Log.w(TAG, "delete plugin dir failed", it) }
        }
        UiPluginStore.remove(context, id)
    }

    /** 重新加载并校验哈希，然后实例化插件。 */
    fun instantiate(record: InstalledUiPlugin): ComposeUiPlugin {
        val apk = File(record.apkPath)
        check(apk.isFile) { "插件文件丢失" }
        val actualSha = sha256(apk)
        check(actualSha.equals(record.sha256, ignoreCase = true)) { "插件文件校验失败（sha256 不一致）" }
        val plugin = loadClass(record.id, apk, actualSha, record.entryClass)
        return plugin as? ComposeUiPlugin ?: error("不是 ComposeUiPlugin")
    }

    private fun loadClass(pluginId: String, apk: File, sha256: String, className: String): Any {
        val dexDir = File(apk.parentFile, "oat")
        val acquired = classLoaderRegistry.acquire(
            pluginId = pluginId,
            codeFile = apk,
            sha256 = sha256,
            optimizedDir = dexDir,
            parent = context.classLoader,
            sdkInt = android.os.Build.VERSION.SDK_INT,
        )
        return try {
            val clazz = Class.forName(className, true, acquired.classLoader)
            clazz.getDeclaredConstructor().newInstance()
        } catch (t: Throwable) {
            if (!acquired.reused) {
                classLoaderRegistry.releaseIfMatches(acquired.key)
            }
            throw t
        }
    }

    private fun readMetadata(apk: File): Metadata {
        ZipFile(apk).use { zip ->
            val entry = zip.getEntry("assets/plugin.json") ?: error("APK 缺少 assets/plugin.json")
            val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            val obj = JsonParser.parseString(text).asJsonObject
            return Metadata(
                id = obj.get("id")?.asString ?: error("metadata.id 缺失"),
                name = obj.get("name")?.asString ?: "",
                version = obj.get("version")?.asString ?: "0",
                entryClass = obj.get("entryClass")?.asString ?: error("metadata.entryClass 缺失"),
                apiVersion = obj.get("apiVersion")?.asInt ?: 1,
                composeVersion = obj.get("composeVersion")?.asString ?: "",
                capabilities = obj.getAsJsonArray("capabilities")
                    ?.mapNotNull { it.asString } ?: emptyList(),
                minSdk = obj.get("minSdk")?.asInt ?: 0,
                minHostApi = obj.get("minHostApi")?.asInt,
                maxHostApi = obj.get("maxHostApi")?.asInt,
                apiAbi = obj.get("apiAbi")?.asString,
                requiresServices = obj.getAsJsonObject("requires")
                    ?.getAsJsonArray("services")
                    ?.mapNotNull { it.asString }?.toSet() ?: emptySet(),
                requiresPlugins = obj.getAsJsonObject("requires")
                    ?.getAsJsonArray("plugins")
                    ?.mapNotNull { element ->
                        runCatching {
                            val item = element.asJsonObject
                            UiPluginRequirement(
                                id = item.get("id")?.asString ?: return@runCatching null,
                                minVersion = item.get("minVersion")?.asString,
                                optional = item.get("optional")?.asBoolean ?: false,
                            )
                        }.getOrNull()
                    }.orEmpty(),
                uiContract = obj.getAsJsonObject("uiContract")?.let { contract ->
                    UiPluginContract(
                        targetPreset = contract.get("targetPreset")?.asString,
                        supportedPresets = contract.getAsJsonArray("supportedPresets")
                            ?.mapNotNull { it.asString } ?: emptyList(),
                        layoutVersion = contract.get("layoutVersion")?.asInt,
                    )
                } ?: UiPluginContract(),
                container = uiContainerFromJson(obj.get("container")),
                containerPages = uiContainerPagesFromJson(obj.get("containerPages")),
                mainTabs = obj.getAsJsonArray("mainTabs")
                    ?.mapNotNull { element ->
                        runCatching {
                            val tab = element.asJsonObject
                            com.stupidtree.hita.api.MainTabSpec(
                                id = tab.get("id")?.asString ?: return@runCatching null,
                                title = tab.get("title")?.asString ?: "",
                                order = tab.get("order")?.asInt ?: 100,
                                capability = tab.get("capability")?.asString
                                    ?: com.stupidtree.hita.api.RuntimeUiService.CAP_MAIN_TAB,
                                iconAsset = tab.get("iconAsset")?.asString,
                            )
                        }.getOrNull()
                    }.orEmpty(),
            )
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "UiPluginManager"
        private const val COMPOSE_RUNTIME_VERSION = com.stupidtree.hitax.BuildConfig.COMPOSE_RUNTIME_VERSION
        private val ID_PATTERN = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$")

        /**
         * 进程级 UI 插件 ClassLoader 注册表：
         * 同一 `(pluginId, apkPath, sha256)` 复用加载器，避免安装校验与页面反复打开时
         * 产生大量短命 `DexClassLoader` 并触发 Android 16 `DexFile.finalize` 告警。
         */
        internal val classLoaderRegistry: DexClassLoaderRegistry = DexClassLoaderRegistry(
            logger = { message, error ->
                if (error == null) Log.i(TAG, message) else Log.w(TAG, message, error)
            },
        )
    }
}
