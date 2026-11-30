package com.stupidtree.hita.resolver

/**
 * 清单 v2 双读解析器。
 *
 * 契约：
 * - 接受 v1（无 `schema`）与 v2 清单；缺省的旧字段使用设计 2.9 的默认值，不因缺字段失败。
 * - `dependencies` 缺省为 `[]`，行为与旧宿主一致；不从旧 `requires` 合成依赖。
 * - 旧 dex 的 `capabilities` 是服务名，只记录为 [PluginManifestV2.legacyRequiresServices]，
 *   **不**当成 capability；capability 只来自 `provides`。UI 的 `capabilities` 是路由 token，
 *   参与 `provides`。
 * - 失败返回结构化错误，不抛异常给调用方。
 *
 * 纯函数：同一份文本 + 同一 channel 得到相同结果；不读时间/环境/文件。
 */
class ManifestCodec(private val catalog: CapabilityCatalog = CapabilityCatalog.DEFAULT) {

    enum class Channel { DEX, UI, APK, BUILTIN, JAR }

    data class Decoded(
        val manifest: PluginManifestV2,
        val artifact: Artifact,
    )

    sealed interface Result {
        data class Success(val decoded: Decoded) : Result
        data class Failure(val errors: List<ResolutionError>) : Result
    }

    fun decode(text: String, channel: Channel): Result {
        val root = try {
            Json.parse(text).objOrNull()
                ?: return failure(
                    ResolutionError(
                        ResolutionErrorCode.INVALID_MANIFEST,
                        detail = "清单根节点必须是 JSON 对象",
                    ),
                )
        } catch (e: JsonParseException) {
            return failure(
                ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    detail = "JSON 解析失败：${e.message}",
                ),
            )
        }

        val errors = mutableListOf<ResolutionError>()
        val schemaField = root.int("schema")
        val schema = schemaField ?: 1
        if (schema > 2) {
            return failure(
                ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    detail = "不支持的清单 schema：$schema",
                ),
            )
        }

        val idText = root.str("id")
        val id = idText?.takeIf { ID_PATTERN.matches(it) && !it.contains("..") && !it.contains("/") }
        if (id == null) {
            return failure(
                ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    detail = "id 缺失或非法：${idText ?: "<null>"}",
                ),
            )
        }

        val declaredType = PluginType.fromWire(root.str("type"))
        val type = declaredType ?: when (channel) {
            Channel.DEX -> PluginType.DEX
            Channel.UI -> PluginType.UI
            Channel.APK -> PluginType.APK
            Channel.BUILTIN -> PluginType.BUILTIN
            Channel.JAR -> PluginType.JAR
        }

        if (type == PluginType.JAR && schema != 2) {
            errors += ResolutionError(
                ResolutionErrorCode.INVALID_MANIFEST,
                PluginId(id),
                detail = "jar 清单必须使用 schema 2",
            )
        }

        val versionText = root.str("version")
        val version = versionText?.takeIf { it.isNotBlank() } ?: "0.0.0-legacy"
        if (versionText != null && SemVer.parse(versionText) == null) {
            // 旧值允许 0.1；完全不可解析的值保留为 legacy，但记录一次错误供诊断。
            if (!LEGACY_VERSION.matches(versionText)) {
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(id),
                    detail = "版本号不可解析：$versionText",
                )
            }
        }

        val requiresApi = maxOf(
            root.int("requiresApi") ?: 0,
            root.int("apiVersion") ?: 0,
            root.int("minHostApi") ?: 0,
            1,
        )
        val platform = root.obj("platform")
        val minSdk = platform?.int("minSdk") ?: root.int("minSdk")
        val abis = platform?.stringList("abis")?.toSet().orEmpty()

        val entryClass = root.str("entryClass")?.takeIf { it.isNotBlank() }
        if ((type == PluginType.DEX || type == PluginType.JAR) && entryClass == null) {
            errors += ResolutionError(
                ResolutionErrorCode.INVALID_MANIFEST,
                PluginId(id),
                detail = "${type.name.lowercase()} 清单缺少 entryClass",
            )
        }

        val provides = linkedSetOf<CapabilityId>()
        root.arr("provides")?.items?.forEach { item ->
            val raw = (item as? JsonValue.Str)?.value
            if (raw == null || !CapabilityCatalog.CAPABILITY_PATTERN.matches(raw)) {
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(id),
                    detail = "非法的 capability：${raw ?: item.toString()}",
                )
            } else {
                provides += CapabilityId(raw)
            }
        }
        if (type == PluginType.UI) {
            // UI 的 capabilities 是路由 token，与 provides 合并；dex 的 capabilities 是旧服务名，
            // 不参与 capability 声明。
            root.stringList("capabilities").forEach { raw ->
                if (CapabilityCatalog.CAPABILITY_PATTERN.matches(raw)) {
                    provides += CapabilityId(raw)
                } else {
                    errors += ResolutionError(
                        ResolutionErrorCode.INVALID_MANIFEST,
                        PluginId(id),
                        detail = "非法的 UI capability：$raw",
                    )
                }
            }
        }

        val dependencies = parseSpecs(
            root.arr("dependencies"),
            ownerId = id,
            allowOptional = true,
            denyHostConflicts = false,
            errors = errors,
        )
        val conflicts = parseSpecs(
            root.arr("conflicts"),
            ownerId = id,
            allowOptional = false,
            denyHostConflicts = true,
            errors = errors,
        )
        val replaces = mutableSetOf<PluginId>()
        root.stringList("replaces").forEach { raw ->
            if (ID_PATTERN.matches(raw)) replaces += PluginId(raw)
            else errors += ResolutionError(
                ResolutionErrorCode.INVALID_MANIFEST,
                PluginId(id),
                detail = "非法的 replaces id：$raw",
            )
        }

        val legacyRequiresServices = readLegacyRequires(root)
        val permissions = root.stringList("permissions").toSet()

        val artifact = readArtifact(root, errors) ?: Artifact.NONE

        if (errors.isNotEmpty()) {
            return Result.Failure(errors)
        }

        val manifest = PluginManifestV2(
            schema = schema,
            id = PluginId(id),
            type = type,
            version = version,
            name = root.str("name")?.takeIf { it.isNotBlank() } ?: id,
            requiresApi = requiresApi,
            maxHostApi = root.int("maxHostApi"),
            apiAbi = root.str("apiAbi")?.takeIf { it.isNotBlank() },
            minSdk = minSdk,
            abis = abis,
            entryClass = entryClass,
            composeVersion = root.str("composeVersion")?.takeIf { it.isNotBlank() },
            permissions = permissions,
            provides = provides,
            dependencies = dependencies,
            conflicts = conflicts,
            replaces = replaces,
            legacyRequiresServices = legacyRequiresServices,
            legacy = schemaField == null,
        )
        return Result.Success(Decoded(manifest, artifact))
    }

    private fun parseSpecs(
        array: JsonValue.Arr?,
        ownerId: String,
        allowOptional: Boolean,
        denyHostConflicts: Boolean,
        errors: MutableList<ResolutionError>,
    ): List<DependencySpec> {
        if (array == null) return emptyList()
        val out = mutableListOf<DependencySpec>()
        val seen = mutableMapOf<String, String>()
        array.items.forEach { element ->
            val item = element.objOrNull()
            if (item == null) {
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(ownerId),
                    detail = "依赖项必须是 JSON 对象",
                )
                return@forEach
            }
            val rawId = item.str("id")?.takeIf { it.isNotBlank() }
            val rawCapability = item.str("capability")?.takeIf { it.isNotBlank() }
            if ((rawId == null) == (rawCapability == null)) {
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(ownerId),
                    detail = "依赖项必须且只能指定 id 或 capability",
                )
                return@forEach
            }
            if (rawId != null && !ID_PATTERN.matches(rawId)) {
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(ownerId),
                    detail = "非法的依赖 id：$rawId",
                )
                return@forEach
            }
            if (rawCapability != null && !CapabilityCatalog.CAPABILITY_PATTERN.matches(rawCapability)) {
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(ownerId),
                    detail = "非法的 capability：$rawCapability",
                )
                return@forEach
            }
            if (denyHostConflicts && rawCapability != null &&
                rawCapability.startsWith("hita.host.")
            ) {
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(ownerId),
                    detail = "conflicts 不能指向宿主能力：$rawCapability",
                )
                return@forEach
            }
            if (rawId != null && rawId == ownerId) {
                errors += ResolutionError(
                    ResolutionErrorCode.CYCLE,
                    PluginId(ownerId),
                    detail = "插件不能依赖或冲突自身",
                )
                return@forEach
            }
            val rangeText = item.str("version")?.trim().takeUnless { it.isNullOrEmpty() } ?: "*"
            val range = VersionRange.parse(rangeText).getOrElse { error ->
                errors += ResolutionError(
                    ResolutionErrorCode.INVALID_MANIFEST,
                    PluginId(ownerId),
                    detail = "非法的版本范围 $rangeText：${error.message}",
                )
                return@forEach
            }
            val optional = allowOptional && (item.bool("optional") ?: false)
            val spec = DependencySpec(
                id = rawId?.let { PluginId(it) },
                capability = rawCapability?.let { CapabilityId(it) },
                range = range,
                optional = optional,
                reason = item.str("reason"),
            )
            val fingerprint = "${spec.selectorKey}|$range|$optional"
            val previous = seen.put(spec.selectorKey, fingerprint)
            if (previous != null) {
                if (previous != fingerprint) {
                    errors += ResolutionError(
                        ResolutionErrorCode.INVALID_MANIFEST,
                        PluginId(ownerId),
                        detail = "重复的 selector 带有不同约束：${spec.selectorKey}",
                    )
                }
                return@forEach
            }
            out += spec
        }
        return out
    }

    private fun readLegacyRequires(root: JsonValue.Obj): Set<String> {
        val direct = root.arr("requires")
        if (direct != null) {
            return direct.items.mapNotNull { (it as? JsonValue.Str)?.value }.toSet()
        }
        return root.obj("requires")?.stringList("services")?.toSet().orEmpty()
    }

    private fun readArtifact(
        root: JsonValue.Obj,
        errors: MutableList<ResolutionError>,
    ): Artifact? {
        val artifact = root.obj("artifact")
        val url = artifact?.str("url") ?: root.str("url")
        val sha = artifact?.str("sha256") ?: root.str("sha256") ?: ""
        val size = artifact?.long("size") ?: root.long("size") ?: 0L
        if (sha.isNotBlank() && !Artifact.SHA256.matches(sha)) {
            errors += ResolutionError(
                ResolutionErrorCode.INVALID_MANIFEST,
                root.str("id")?.let { PluginId(it) },
                detail = "sha256 不是 64 位十六进制",
            )
            return null
        }
        if (url == null && sha.isBlank()) return null
        return Artifact(url, sha, size)
    }

    private fun failure(error: ResolutionError): Result =
        Result.Failure(listOf(error))

    companion object {
        private val ID_PATTERN = Regex("^[a-z][a-z0-9._-]{2,127}$")
        private val LEGACY_VERSION = Regex("^\\d+(\\.\\d+)*([-+][0-9A-Za-z.-]+)?$")
    }
}
