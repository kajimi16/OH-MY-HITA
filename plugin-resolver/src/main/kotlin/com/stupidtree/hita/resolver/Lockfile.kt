package com.stupidtree.hita.resolver

/**
 * 已锁定宿主指纹。用于启动期检测宿主 API/ABI 变更（如宿主升级或降级）。
 */
data class LockedHost(
    val api: Int,
    val apiAbi: String? = null,
)

/**
 * lock.json 中记录的单条已安装插件快照。
 */
data class LockedPlugin(
    val id: PluginId,
    val version: String,
    val type: PluginType,
    val sha256: String,
    val entryClass: String? = null,
    val provides: Set<CapabilityId> = emptySet(),
    val dependencies: List<String> = emptyList(),
    val legacy: Boolean = false,
    val sourceUrl: String? = null,
)

/**
 * 磁盘实际扫描得到的插件现状，供 [Lockfile.reconcileWithDisk] 在无网启动时对账。
 */
data class DiskPluginState(
    val id: PluginId,
    val version: String,
    val type: PluginType,
    val sha256: String?,
    val artifactValid: Boolean,
    val entryClass: String? = null,
    val provides: Set<CapabilityId> = emptySet(),
)

sealed interface LockDrift {
    data class ArtifactMissing(val id: PluginId, val reason: String) : LockDrift
    data class LegacyAdopted(val id: PluginId) : LockDrift
    data class VersionDrift(val id: PluginId, val lockVersion: String, val diskVersion: String) : LockDrift
    data class ProviderRebound(
        val capability: CapabilityId,
        val oldProvider: PluginId,
        val newProvider: PluginId?,
    ) : LockDrift
    data class HostChanged(val oldHost: LockedHost, val newHost: LockedHost) : LockDrift
}

data class LockReconciliation(
    val lockfile: Lockfile,
    val drifts: List<LockDrift>,
    val quarantineIds: List<PluginId>,
    val changed: Boolean,
)

/**
 * 确定性插件安装锁（P2）。
 *
 * 契约：
 * - [plugins] 与 [providerOf] 按键字典序归一化存储，保证编码逐字节确定。
 * - 只在事务 commit 阶段替换主文件；[reconcileWithDisk] 不联网、不自动卸载合法旧插件。
 */
data class Lockfile(
    val schema: Int = SCHEMA_VERSION,
    val host: LockedHost,
    val plugins: Map<PluginId, LockedPlugin> = emptyMap(),
    val providerOf: Map<CapabilityId, PluginId> = emptyMap(),
) {

    /**
     * 把一次已验证通过的 [ResolutionPlan] 合并进锁文件。
     */
    fun applyPlan(
        plan: ResolutionPlan,
        currentHost: LockedHost,
        sourceUrl: String? = null,
    ): Lockfile {
        val nextPlugins = linkedMapOf<PluginId, LockedPlugin>()
        plugins.entries.sortedBy { it.key.value }.forEach { (k, v) -> nextPlugins[k] = v }

        for (node in plan.nodes) {
            val m = node.manifest
            nextPlugins[m.id] = LockedPlugin(
                id = m.id,
                version = m.version,
                type = m.type,
                sha256 = node.artifact.sha256.lowercase(),
                entryClass = m.entryClass,
                provides = m.provides.toSortedSet(compareBy { it.value }),
                dependencies = m.dependencies.map { it.selectorKey }.sorted(),
                legacy = m.legacy,
                sourceUrl = sourceUrl ?: nextPlugins[m.id]?.sourceUrl,
            )
        }

        val nextProviders = linkedMapOf<CapabilityId, PluginId>()
        providerOf.entries.sortedBy { it.key.value }.forEach { (k, v) ->
            if (v in nextPlugins) nextProviders[k] = v
        }
        plan.providerOf.entries.sortedBy { it.key.value }.forEach { (cap, pid) ->
            if (pid in nextPlugins) nextProviders[cap] = pid
        }

        return canonical(
            Lockfile(
                schema = SCHEMA_VERSION,
                host = currentHost,
                plugins = nextPlugins,
                providerOf = nextProviders,
            ),
        )
    }

    /**
     * 无网对账：以磁盘实际存在的合法 artifact 为准收敛 lock 状态。
     */
    fun reconcileWithDisk(
        diskPlugins: List<DiskPluginState>,
        currentHost: LockedHost,
    ): LockReconciliation {
        val drifts = mutableListOf<LockDrift>()
        val quarantineIds = mutableListOf<PluginId>()
        val diskById = diskPlugins.associateBy { it.id }
        val nextPlugins = linkedMapOf<PluginId, LockedPlugin>()
        var changed = false

        if (host != currentHost) {
            drifts += LockDrift.HostChanged(host, currentHost)
            changed = true
        }

        // 1. 检查 lock 中已记录的条目
        for ((id, locked) in plugins.entries.sortedBy { it.key.value }) {
            val disk = diskById[id]
            if (disk == null || !disk.artifactValid || disk.sha256.isNullOrBlank()) {
                val reason = if (disk == null) "磁盘缺少文件或安装记录" else "磁盘文件缺失或 sha256 损坏"
                drifts += LockDrift.ArtifactMissing(id, reason)
                quarantineIds += id
                changed = true
                continue
            }
            if (disk.version != locked.version || !disk.sha256.equals(locked.sha256, ignoreCase = true)) {
                drifts += LockDrift.VersionDrift(id, locked.version, disk.version)
                nextPlugins[id] = locked.copy(
                    version = disk.version,
                    sha256 = disk.sha256.lowercase(),
                    entryClass = disk.entryClass ?: locked.entryClass,
                    provides = if (disk.provides.isNotEmpty()) disk.provides else locked.provides,
                )
                changed = true
            } else {
                nextPlugins[id] = locked
            }
        }

        // 2. 接管磁盘上存在但 lock 尚未收录的 legacy 插件（不卸载）
        for (disk in diskPlugins.sortedBy { it.id.value }) {
            if (disk.id in plugins || !disk.artifactValid || disk.sha256.isNullOrBlank()) continue
            drifts += LockDrift.LegacyAdopted(disk.id)
            nextPlugins[disk.id] = LockedPlugin(
                id = disk.id,
                version = disk.version,
                type = disk.type,
                sha256 = disk.sha256.lowercase(),
                entryClass = disk.entryClass,
                provides = disk.provides,
                legacy = true,
            )
            changed = true
        }

        // 3. 收敛 providerOf 映射，避免指向已缺失插件
        val nextProviders = linkedMapOf<CapabilityId, PluginId>()
        for ((cap, oldPid) in providerOf.entries.sortedBy { it.key.value }) {
            if (oldPid in nextPlugins) {
                nextProviders[cap] = oldPid
            } else {
                val replacement = nextPlugins.values
                    .firstOrNull { cap in it.provides }
                    ?.id
                drifts += LockDrift.ProviderRebound(cap, oldPid, replacement)
                if (replacement != null) {
                    nextProviders[cap] = replacement
                }
                changed = true
            }
        }

        val reconciled = canonical(
            Lockfile(
                schema = SCHEMA_VERSION,
                host = currentHost,
                plugins = nextPlugins,
                providerOf = nextProviders,
            ),
        )
        return LockReconciliation(
            lockfile = reconciled,
            drifts = drifts,
            quarantineIds = quarantineIds,
            changed = changed,
        )
    }

    companion object {
        const val SCHEMA_VERSION = 2

        fun empty(host: LockedHost): Lockfile = Lockfile(schema = SCHEMA_VERSION, host = host)

        fun canonical(raw: Lockfile): Lockfile {
            val sortedPlugins = linkedMapOf<PluginId, LockedPlugin>()
            raw.plugins.entries.sortedBy { it.key.value }.forEach { (id, p) ->
                sortedPlugins[id] = p.copy(
                    sha256 = p.sha256.lowercase(),
                    provides = p.provides.toSortedSet(compareBy { it.value }),
                    dependencies = p.dependencies.sorted(),
                )
            }
            val sortedProviders = linkedMapOf<CapabilityId, PluginId>()
            raw.providerOf.entries.sortedBy { it.key.value }.forEach { (cap, pid) ->
                sortedProviders[cap] = pid
            }
            return raw.copy(
                schema = SCHEMA_VERSION,
                plugins = sortedPlugins,
                providerOf = sortedProviders,
            )
        }
    }
}

object LockfileCodec {

    fun encode(lockfile: Lockfile): String {
        val c = Lockfile.canonical(lockfile)
        val root = JsonValue.Obj(
            linkedMapOf(
                "schema" to JsonValue.Num(c.schema.toString()),
                "host" to JsonValue.Obj(
                    linkedMapOf<String, JsonValue>(
                        "api" to JsonValue.Num(c.host.api.toString()),
                        "apiAbi" to (c.host.apiAbi?.let { JsonValue.Str(it) } ?: JsonValue.Null),
                    ),
                ),
                "plugins" to JsonValue.Obj(
                    c.plugins.entries.associateTo(linkedMapOf()) { (id, p) ->
                        val fields = linkedMapOf<String, JsonValue>(
                            "version" to JsonValue.Str(p.version),
                            "type" to JsonValue.Str(p.type.name.lowercase()),
                            "sha256" to JsonValue.Str(p.sha256),
                            "entryClass" to (p.entryClass?.let { JsonValue.Str(it) } ?: JsonValue.Null),
                            "provides" to JsonValue.Arr(p.provides.map { JsonValue.Str(it.value) }),
                            "dependencies" to JsonValue.Arr(p.dependencies.map { JsonValue.Str(it) }),
                            "legacy" to JsonValue.Bool(p.legacy),
                            "sourceUrl" to (p.sourceUrl?.let { JsonValue.Str(it) } ?: JsonValue.Null),
                        )
                        id.value to JsonValue.Obj(fields)
                    },
                ),
                "providerOf" to JsonValue.Obj(
                    c.providerOf.entries.associateTo(linkedMapOf()) { (cap, pid) ->
                        cap.value to JsonValue.Str(pid.value)
                    },
                ),
            ),
        )
        return Json.stringify(root)
    }

    fun decode(text: String): Result<Lockfile> = runCatching {
        val root = Json.parse(text).objOrNull()
            ?: throw JsonParseException("lockfile 根节点必须是 JSON 对象")
        val schema = root.int("schema")
            ?: throw JsonParseException("lockfile 缺少 schema")
        if (schema != Lockfile.SCHEMA_VERSION) {
            throw JsonParseException("不支持的 lockfile schema: $schema")
        }
        val hostObj = root.obj("host")
            ?: throw JsonParseException("lockfile 缺少 host")
        val hostApi = hostObj.int("api")
            ?: throw JsonParseException("lockfile.host 缺少 api")
        val host = LockedHost(api = hostApi, apiAbi = hostObj.str("apiAbi"))

        val pluginsObj = root.obj("plugins")
            ?: throw JsonParseException("lockfile 缺少 plugins")
        val plugins = linkedMapOf<PluginId, LockedPlugin>()
        for ((rawId, rawVal) in pluginsObj.fields) {
            val item = rawVal.objOrNull()
                ?: throw JsonParseException("plugins.$rawId 必须是对象")
            val id = PluginId(rawId)
            val version = item.str("version")
                ?: throw JsonParseException("plugins.$rawId 缺少 version")
            val typeStr = item.str("type")
            val type = PluginType.fromWire(typeStr)
                ?: throw JsonParseException("plugins.$rawId 类型非法: $typeStr")
            val sha = item.str("sha256")
                ?: throw JsonParseException("plugins.$rawId 缺少 sha256")
            plugins[id] = LockedPlugin(
                id = id,
                version = version,
                type = type,
                sha256 = sha,
                entryClass = item.str("entryClass"),
                provides = item.stringList("provides").map { CapabilityId(it) }.toSet(),
                dependencies = item.stringList("dependencies"),
                legacy = item.bool("legacy") ?: false,
                sourceUrl = item.str("sourceUrl"),
            )
        }

        val providersObj = root.obj("providerOf") ?: JsonValue.Obj(emptyMap())
        val providerOf = linkedMapOf<CapabilityId, PluginId>()
        for ((cap, pidVal) in providersObj.fields) {
            val pid = (pidVal as? JsonValue.Str)?.value
                ?: throw JsonParseException("providerOf.$cap 必须是字符串")
            providerOf[CapabilityId(cap)] = PluginId(pid)
        }

        Lockfile.canonical(
            Lockfile(
                schema = schema,
                host = host,
                plugins = plugins,
                providerOf = providerOf,
            ),
        )
    }
}
