package com.stupidtree.hita.resolver

import java.io.File

/** 测试用的清单/候选构造器，避免每个用例重复写 15 个字段。 */
object TestFixtures {

    fun sha(seed: String = "a"): String = seed.repeat(64).take(64)

    fun manifest(
        id: String,
        version: String = "1.0.0",
        type: PluginType = PluginType.DEX,
        provides: Set<String> = emptySet(),
        dependencies: List<DependencySpec> = emptyList(),
        conflicts: List<DependencySpec> = emptyList(),
        replaces: Set<String> = emptySet(),
        requiresApi: Int = 15,
        maxHostApi: Int? = null,
        apiAbi: String? = null,
        minSdk: Int? = null,
        composeVersion: String? = null,
        entryClass: String? = "com.example.Entry",
        legacyRequiresServices: Set<String> = emptySet(),
        legacy: Boolean = false,
        schema: Int = 2,
    ): PluginManifestV2 = PluginManifestV2(
        schema = schema,
        id = PluginId(id),
        type = type,
        version = version,
        name = id,
        requiresApi = requiresApi,
        maxHostApi = maxHostApi,
        apiAbi = apiAbi,
        minSdk = minSdk,
        entryClass = entryClass,
        composeVersion = composeVersion,
        provides = provides.map { CapabilityId(it) }.toSet(),
        dependencies = dependencies,
        conflicts = conflicts,
        replaces = replaces.map { PluginId(it) }.toSet(),
        legacyRequiresServices = legacyRequiresServices,
        legacy = legacy,
    )

    fun candidate(
        manifest: PluginManifestV2,
        sha: String = sha(),
        sourcePriority: Int = 0,
        yanked: Boolean = false,
        url: String = "https://example.invalid/${manifest.id.value}.apk",
    ): Candidate = Candidate(
        manifest = manifest,
        artifact = Artifact(url, sha, 1024L),
        sourcePriority = sourcePriority,
        yanked = yanked,
    )

    fun dep(
        id: String? = null,
        capability: String? = null,
        range: String = "*",
        optional: Boolean = false,
    ): DependencySpec = DependencySpec(
        id = id?.let { PluginId(it) },
        capability = capability?.let { CapabilityId(it) },
        range = VersionRange.parse(range).getOrThrow(),
        optional = optional,
    )

    fun host(
        api: Int = 15,
        apiAbi: String? = null,
        sdkInt: Int = 33,
        composeRuntime: String? = "1.9.4",
    ): HostProfile = HostProfile(
        api = api,
        apiAbi = apiAbi,
        sdkInt = sdkInt,
        composeRuntime = composeRuntime,
    )

    fun success(result: ResolutionResult): ResolutionPlan {
        if (result is ResolutionResult.Failure) {
            throw AssertionError("expected success, got " + result.errors.joinToString { it.message() })
        }
        return (result as ResolutionResult.Success).plan
    }

    fun failureCodes(result: ResolutionResult): List<ResolutionErrorCode> {
        if (result is ResolutionResult.Success) {
            throw AssertionError("expected failure, got plan " + result.plan.deterministicKey())
        }
        return (result as ResolutionResult.Failure).errors.map { it.code }
    }

    fun loadFixture(name: String): String {
        val url = TestFixtures::class.java.classLoader!!.getResource("fixtures/$name")
            ?: error("fixture 缺失：$name")
        return File(url.toURI()).readText()
    }

    /** 模拟 PluginCatalogRepository：把 registry 索引条目转成候选。 */
    fun candidatesFromIndex(text: String): List<Candidate> {
        val codec = ManifestCodec()
        val root = Json.parse(text).objOrNull()!!
        val out = mutableListOf<Candidate>()
        fun add(entry: JsonValue.Obj, channel: ManifestCodec.Channel) {
            when (val result = codec.decode(entryJson(entry), channel)) {
                is ManifestCodec.Result.Failure -> throw AssertionError(
                    "manifest 解析失败：" + result.errors.joinToString { it.message() },
                )
                is ManifestCodec.Result.Success -> out += Candidate(
                    manifest = result.decoded.manifest,
                    artifact = result.decoded.artifact,
                    source = "fixture",
                    sourcePriority = 0,
                    yanked = entry.bool("yanked") ?: false,
                )
            }
        }
        root.arr("plugins")?.items?.forEach {
            add(it.objOrNull() ?: error("plugins 项必须是对象"), ManifestCodec.Channel.DEX)
        }
        root.arr("uiPlugins")?.items?.forEach {
            add(it.objOrNull() ?: error("uiPlugins 项必须是对象"), ManifestCodec.Channel.UI)
        }
        return out
    }

    /** 极简 JSON 编码：测试只需要把条目原样交给 codec，没有 Gson 依赖。 */
    private fun entryJson(obj: JsonValue.Obj): String = encode(obj)

    fun encode(value: JsonValue): String = when (value) {
        is JsonValue.Obj -> value.fields.entries.joinToString(",", "{", "}") { (key, v) ->
            encode(JsonValue.Str(key)) + ":" + encode(v)
        }
        is JsonValue.Arr -> value.items.joinToString(",", "[", "]") { encode(it) }
        is JsonValue.Str -> buildString {
            append('"')
            value.value.forEach { ch ->
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
            append('"')
        }
        is JsonValue.Num -> value.raw
        is JsonValue.Bool -> value.value.toString()
        JsonValue.Null -> "null"
    }
}
