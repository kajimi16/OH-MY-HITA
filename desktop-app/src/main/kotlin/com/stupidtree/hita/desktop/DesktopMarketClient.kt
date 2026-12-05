package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginRecord
import com.stupidtree.hita.desktop.host.JarPluginLoader
import com.stupidtree.hita.resolver.Artifact
import com.stupidtree.hita.resolver.Candidate
import com.stupidtree.hita.resolver.Json
import com.stupidtree.hita.resolver.JsonParseException
import com.stupidtree.hita.resolver.JsonValue
import com.stupidtree.hita.resolver.ManifestCodec
import com.stupidtree.hita.resolver.PluginManifestV2
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionPlan
import com.stupidtree.hita.resolver.SemVer
import com.stupidtree.hita.resolver.arr
import com.stupidtree.hita.resolver.bool
import com.stupidtree.hita.resolver.obj
import com.stupidtree.hita.resolver.objOrNull
import com.stupidtree.hita.resolver.str
import com.stupidtree.hita.resolver.stringList
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** 在线市场插件信任层级。 */
internal enum class MarketTrustTier(
    val wireName: String,
    val label: String,
    val sortOrder: Int,
) {
    OFFICIAL("official", "官方", 0),
    VERIFIED("verified", "认证社区", 1),
    COMMUNITY("community", "社区", 2),
    ;

    val requiresConfirmation: Boolean
        get() = this == COMMUNITY

    companion object {
        fun fromWire(raw: String?, tags: List<String> = emptyList()): MarketTrustTier =
            when (raw?.trim()?.lowercase()) {
                "official" -> OFFICIAL
                "verified" -> VERIFIED
                "community" -> COMMUNITY
                else -> when {
                    tags.any { it.equals("official", ignoreCase = true) } -> OFFICIAL
                    tags.any { it.equals("verified", ignoreCase = true) } -> VERIFIED
                    else -> COMMUNITY
                }
            }
    }
}

/** 索引 v2 中解析出的单个桌面插件条目。 */
internal data class DesktopMarketPlugin(
    val candidate: Candidate,
    val description: String = "",
    val author: String? = null,
    val repo: String? = null,
    val trustTier: MarketTrustTier = MarketTrustTier.COMMUNITY,
    val tags: List<String> = emptyList(),
    val fromDesktopChannel: Boolean = true,
) {
    val manifest: PluginManifestV2 get() = candidate.manifest
    val artifact: Artifact get() = candidate.artifact
    val id: String get() = manifest.id.value
    val name: String get() = manifest.name
    val version: String get() = manifest.version
    val requiresApi: Int get() = manifest.requiresApi
    val maxHostApi: Int? get() = manifest.maxHostApi
}

/** 拉取并解析后的桌面在线市场索引快照。 */
internal data class DesktopMarketIndex(
    val sourceUrl: String,
    val plugins: List<DesktopMarketPlugin>,
    val skippedNonDesktopCount: Int = 0,
    val parseWarnings: List<String> = emptyList(),
)

/** 单次市场安装/更新执行的摘要。 */
internal data class MarketInstalledPluginSummary(
    val id: String,
    val displayName: String,
    val version: String,
    val updated: Boolean,
)

internal data class DesktopMarketInstallOutcome(
    val plugins: List<MarketInstalledPluginSummary>,
)

internal class DesktopMarketException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * 纯 JVM 桌面插件市场客户端：拉取索引 v2、下载 JAR、校验 SHA-256 并安全安装/更新到宿主。
 *
 * 契约：
 * - 索引支持 `https://`、`http://` 与本地 `file://` 夹具地址；不支持其他 URI scheme。
 * - 同时识别 `desktopPlugins[]` 与 `plugins[]` 中声明 `type == "jar"` 或 `desktop`/`jvm` 平台的条目。
 * - 单个条目字段残缺或格式非法时降级记录到 [DesktopMarketIndex.parseWarnings]，不中断其余条目展示。
 * - JAR 先下载至隔离暂存目录并验证精确 SHA-256 与清单完整性；任何失败立即清理暂存文件，不破坏已安装插件。
 */
internal class DesktopMarketClient(
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val maxIndexBytes: Long = MAX_INDEX_BYTES,
    private val maxJarBytes: Long = MAX_JAR_BYTES,
    private val codec: ManifestCodec = ManifestCodec(),
) {

    fun fetchIndex(indexUrl: String): DesktopMarketIndex {
        val uri = parseSupportedUri(indexUrl, "索引地址")
        val text = try {
            readUtf8FromUri(uri, maxIndexBytes)
        } catch (e: DesktopMarketException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw DesktopMarketException("拉取索引超时：请检查网络连接或索引源地址", e)
        } catch (e: IOException) {
            throw DesktopMarketException("拉取索引失败：${e.message ?: e.javaClass.simpleName}", e)
        }
        return parseIndex(text, uri.toString())
    }

    fun parseIndex(jsonText: String, sourceUrl: String): DesktopMarketIndex {
        val cleaned = jsonText.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) {
            throw DesktopMarketException("索引格式异常：内容为空")
        }
        val root = try {
            Json.parse(cleaned).objOrNull()
                ?: throw DesktopMarketException("索引格式异常：根节点必须是 JSON 对象")
        } catch (e: JsonParseException) {
            throw DesktopMarketException("索引 JSON 解析失败：${e.message}", e)
        }

        val warnings = mutableListOf<String>()
        val collected = mutableListOf<DesktopMarketPlugin>()
        var skippedNonDesktop = 0

        root.arr("desktopPlugins")?.items?.forEachIndexed { idx, element ->
            parseDesktopEntry(
                element = element,
                sourceUrl = sourceUrl,
                fromDesktopChannel = true,
                label = "desktopPlugins[$idx]",
                warnings = warnings,
            )?.let { collected += it }
        }

        root.arr("plugins")?.items?.forEachIndexed { idx, element ->
            val obj = element.objOrNull()
            if (obj == null) {
                warnings += "跳过异常条目 plugins[$idx]：必须为 JSON 对象"
                return@forEachIndexed
            }
            if (!isDesktopPluginEntry(obj)) {
                skippedNonDesktop++
                return@forEachIndexed
            }
            parseDesktopEntry(
                element = obj,
                sourceUrl = sourceUrl,
                fromDesktopChannel = false,
                label = "plugins[$idx]",
                warnings = warnings,
            )?.let { collected += it }
        }

        skippedNonDesktop += root.arr("uiPlugins")?.items?.size ?: 0

        val deduplicated = collected
            .distinctBy { Triple(it.id, it.version, it.artifact.sha256.lowercase()) }
            .sortedWith(
                compareBy<DesktopMarketPlugin> { it.trustTier.sortOrder }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
                    .thenByDescending { it.manifest.semVer ?: SemVer.LEGACY },
            )

        return DesktopMarketIndex(
            sourceUrl = sourceUrl,
            plugins = deduplicated,
            skippedNonDesktopCount = skippedNonDesktop,
            parseWarnings = warnings,
        )
    }

    /**
     * 下载单个 artifact 至 [stagingDir] 中的唯一临时 `.jar` 文件并校验精确 SHA-256。
     *
     * 任一阶段失败（网络错误、超时、HTTP 非 2xx、超限、SHA-256 不匹配）都会立刻删除临时文件。
     */
    fun downloadAndVerifyJar(
        artifact: Artifact,
        stagingDir: File,
        label: String,
    ): File {
        if (!artifact.hasIntegrity) {
            throw DesktopMarketException("插件缺少合法的下载地址或 64 位 SHA-256 摘要，拒绝下载")
        }
        val uri = parseSupportedUri(artifact.url!!, "插件下载地址")
        stagingDir.mkdirs()
        val safePrefix = label.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }
            .joinToString("")
            .take(40)
            .ifBlank { "plugin" }
        val stagedFile = Files.createTempFile(stagingDir.toPath(), "$safePrefix-", ".jar").toFile()
        try {
            val actualSha = downloadToFileWithSha256(uri, stagedFile, maxJarBytes)
            if (!actualSha.equals(artifact.sha256, ignoreCase = true)) {
                throw DesktopMarketException(
                    "SHA-256 校验失败（已中止安装并清理临时文件）：期望 ${artifact.sha256.lowercase()}，实际 $actualSha",
                )
            }
            return stagedFile
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(stagedFile.toPath()) }
            if (t is DesktopMarketException) throw t
            if (t is SocketTimeoutException) {
                throw DesktopMarketException("下载插件超时：请稍后重试", t)
            }
            throw DesktopMarketException("下载插件失败：${t.message ?: t.javaClass.simpleName}", t)
        }
    }

    /**
     * 按 `:plugin-resolver` 给出的拓扑序 [plan] 下载、校验并安装/更新所有节点。
     *
     * 两阶段提交：
     * 1. 先下载全部节点并完成 SHA-256 与 JAR 清单预检；任一失败直接清理所有临时文件，不碰宿主已有插件。
     * 2. 按依赖拓扑序安装或替换更新；若中途失败则回滚本次已安装的节点并恢复被替换的旧版本。
     */
    fun installPlan(
        host: DesktopPluginHost,
        pluginsDir: File,
        plan: ResolutionPlan,
        onProgress: (String) -> Unit = {},
    ): DesktopMarketInstallOutcome {
        if (plan.nodes.isEmpty()) {
            throw DesktopMarketException("安装计划为空")
        }
        val stagingDir = File(pluginsDir, STAGING_DIR_NAME).apply { mkdirs() }
        val stagedNodes = mutableListOf<Pair<com.stupidtree.hita.resolver.ResolvedNode, File>>()
        try {
            // 阶段 1：全部下载 + SHA-256 校验 + JAR 契约预检
            plan.nodes.forEachIndexed { idx, node ->
                val step = "${idx + 1}/${plan.nodes.size}"
                onProgress("正在下载并校验 ${node.manifest.name}（$step）…")
                val stagedFile = downloadAndVerifyJar(
                    artifact = node.artifact,
                    stagingDir = stagingDir,
                    label = "${node.manifest.id.value}-${node.manifest.version}",
                )
                stagedNodes += node to stagedFile
                val preloaded = try {
                    JarPluginLoader().load(stagedFile, node.artifact.sha256)
                } catch (t: Throwable) {
                    throw DesktopMarketException(
                        "插件包预检失败（${node.manifest.id.value}）：${t.message ?: t.javaClass.simpleName}",
                        t,
                    )
                }
                val loadedId = preloaded.manifest.id.value
                runCatching { preloaded.classLoader.close() }
                if (loadedId != node.manifest.id.value) {
                    throw DesktopMarketException(
                        "插件包清单 id 不匹配：索引声明 ${node.manifest.id.value}，JAR 内为 $loadedId",
                    )
                }
            }

            // 阶段 2：按依赖拓扑序安装 / 更新，失败时回滚本批次变更
            val summaries = mutableListOf<MarketInstalledPluginSummary>()
            val appliedRollback = mutableListOf<AppliedStep>()
            try {
                stagedNodes.forEachIndexed { idx, (node, stagedFile) ->
                    val id = node.manifest.id.value
                    val step = "${idx + 1}/${stagedNodes.size}"
                    onProgress("正在加载 ${node.manifest.name}（$step）…")
                    val existingRecord = if (host.isInstalled(id)) {
                        host.records().firstOrNull { it.id == id }
                    } else {
                        null
                    }
                    if (existingRecord != null) {
                        host.uninstall(id)
                    }
                    try {
                        val installedPlugin = installLocalJar(
                            host = host,
                            pluginsDir = pluginsDir,
                            source = stagedFile,
                            expectedSha256 = node.artifact.sha256,
                            rememberSource = false,
                        )
                        appliedRollback += AppliedStep(id = id, previousRecord = existingRecord)
                        summaries += MarketInstalledPluginSummary(
                            id = installedPlugin.id,
                            displayName = installedPlugin.displayName,
                            version = node.manifest.version,
                            updated = existingRecord != null,
                        )
                    } catch (t: Throwable) {
                        if (existingRecord != null) {
                            restorePreviousPlugin(host, existingRecord)
                        }
                        throw DesktopMarketException(
                            "加载插件失败（$id）：${t.message ?: t.javaClass.simpleName}",
                            t,
                        )
                    }
                }
            } catch (t: Throwable) {
                appliedRollback.asReversed().forEach { step ->
                    runCatching { host.uninstall(step.id) }
                    step.previousRecord?.let { restorePreviousPlugin(host, it) }
                }
                throw t
            }
            return DesktopMarketInstallOutcome(summaries)
        } finally {
            stagedNodes.forEach { (_, file) ->
                runCatching { Files.deleteIfExists(file.toPath()) }
            }
        }
    }

    private data class AppliedStep(
        val id: String,
        val previousRecord: InstalledPluginRecord?,
    )

    private fun restorePreviousPlugin(host: DesktopPluginHost, previous: InstalledPluginRecord) {
        val oldJar = previous.jar?.let(::File) ?: return
        if (oldJar.isFile) {
            runCatching { host.installFromJar(oldJar, previous.sha256, previous.localSource?.let(::File)) }
        }
    }

    private fun parseDesktopEntry(
        element: JsonValue,
        sourceUrl: String,
        fromDesktopChannel: Boolean,
        label: String,
        warnings: MutableList<String>,
    ): DesktopMarketPlugin? {
        val obj = element.objOrNull()
        if (obj == null) {
            warnings += "跳过异常条目 $label：必须为 JSON 对象"
            return null
        }
        val rawId = obj.str("id") ?: label
        val normalizedObj = normalizeEntryForCodec(obj, sourceUrl, fromDesktopChannel)
        val decoded = when (val result = codec.decode(Json.stringify(normalizedObj, indent = 0), ManifestCodec.Channel.JAR)) {
            is ManifestCodec.Result.Failure -> {
                warnings += "跳过异常条目 $rawId：${result.errors.joinToString("；") { it.message() }}"
                return null
            }
            is ManifestCodec.Result.Success -> result.decoded
        }
        if (decoded.manifest.type != PluginType.JAR) {
            return null
        }
        val tags = obj.stringList("tags")
        val trustTier = MarketTrustTier.fromWire(obj.str("trustTier"), tags)
        val candidate = Candidate(
            manifest = decoded.manifest,
            artifact = decoded.artifact,
            source = sourceUrl,
            yanked = obj.bool("yanked") ?: false,
        )
        return DesktopMarketPlugin(
            candidate = candidate,
            description = obj.str("description")?.trim().orEmpty(),
            author = obj.str("author")?.trim()?.takeIf { it.isNotEmpty() },
            repo = obj.str("repo")?.trim()?.takeIf { it.isNotEmpty() },
            trustTier = trustTier,
            tags = tags,
            fromDesktopChannel = fromDesktopChannel,
        )
    }

    private fun normalizeEntryForCodec(
        obj: JsonValue.Obj,
        sourceUrl: String,
        fromDesktopChannel: Boolean,
    ): JsonValue.Obj {
        val fields = LinkedHashMap(obj.fields)
        if ("schema" !in fields && fromDesktopChannel) {
            fields["schema"] = JsonValue.Num("2")
        }
        if ("type" !in fields && (fromDesktopChannel || isDesktopPluginEntry(obj))) {
            fields["type"] = JsonValue.Str("jar")
        }
        // 解析相对下载地址（便于本地 file:// 夹具与镜像源索引）。
        obj.str("url")?.let { rawUrl ->
            fields["url"] = JsonValue.Str(resolveRelativeUrl(sourceUrl, rawUrl))
        }
        obj.obj("artifact")?.let { artifactObj ->
            val artifactFields = LinkedHashMap(artifactObj.fields)
            artifactObj.str("url")?.let { rawUrl ->
                artifactFields["url"] = JsonValue.Str(resolveRelativeUrl(sourceUrl, rawUrl))
            }
            fields["artifact"] = JsonValue.Obj(artifactFields)
        }
        return JsonValue.Obj(fields)
    }

    private fun isDesktopPluginEntry(obj: JsonValue.Obj): Boolean {
        if (obj.str("type")?.trim()?.equals("jar", ignoreCase = true) == true) return true
        val singlePlatform = obj.str("platform")?.trim()?.lowercase()
        if (singlePlatform in DESKTOP_PLATFORMS) return true
        if (obj.stringList("platforms").any { it.trim().lowercase() in DESKTOP_PLATFORMS }) return true
        val platformObj = obj.obj("platform")
        if (platformObj != null) {
            val target = platformObj.str("target")?.trim()?.lowercase()
            val runtime = platformObj.str("runtime")?.trim()?.lowercase()
            if (target in DESKTOP_PLATFORMS || runtime in DESKTOP_PLATFORMS) return true
            if (platformObj.stringList("targets").any { it.trim().lowercase() in DESKTOP_PLATFORMS }) {
                return true
            }
        }
        return false
    }

    private fun resolveRelativeUrl(baseUrl: String, rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.contains("://")) return trimmed
        return runCatching {
            URI(baseUrl).resolve(trimmed).toString()
        }.getOrDefault(trimmed)
    }

    private fun parseSupportedUri(raw: String, fieldLabel: String): URI {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            throw DesktopMarketException("$fieldLabel 不能为空")
        }
        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            throw DesktopMarketException("$fieldLabel 格式无效：$trimmed", e)
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme !in SUPPORTED_SCHEMES) {
            throw DesktopMarketException("不支持的${fieldLabel}协议：${scheme ?: "无"}（仅支持 https / http / file）")
        }
        return uri
    }

    private fun readUtf8FromUri(uri: URI, maxBytes: Long): String {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = try {
                Path.of(uri).toFile()
            } catch (e: Exception) {
                throw DesktopMarketException("本地文件路径无效：$uri", e)
            }
            if (!file.isFile) {
                throw DesktopMarketException("本地索引文件不存在：${file.absolutePath}")
            }
            if (file.length() > maxBytes) {
                throw DesktopMarketException("索引文件体积超过上限（${maxBytes / (1024 * 1024)} MiB）")
            }
            return file.readText(Charsets.UTF_8)
        }
        return openHttpStream(uri) { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw DesktopMarketException("索引体积超过上限（${maxBytes / (1024 * 1024)} MiB）")
                }
                out.write(buffer, 0, read)
            }
            out.toString(Charsets.UTF_8)
        }
    }

    private fun downloadToFileWithSha256(uri: URI, target: File, maxBytes: Long): String {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val source = try {
                Path.of(uri).toFile()
            } catch (e: Exception) {
                throw DesktopMarketException("本地插件文件路径无效：$uri", e)
            }
            if (!source.isFile) {
                throw DesktopMarketException("本地插件文件不存在：${source.absolutePath}")
            }
            return source.inputStream().use { input ->
                copyWithSha256(input, target, maxBytes)
            }
        }
        return openHttpStream(uri) { input ->
            copyWithSha256(input, target, maxBytes)
        }
    }

    private fun copyWithSha256(input: InputStream, target: File, maxBytes: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        target.outputStream().use { output ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw DesktopMarketException("插件包体积超过上限（${maxBytes / (1024 * 1024)} MiB）")
                }
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun <T> openHttpStream(initialUri: URI, block: (InputStream) -> T): T {
        var current = initialUri
        repeat(MAX_REDIRECTS + 1) { hop ->
            val conn = (current.toURL().openConnection() as? HttpURLConnection)
                ?: throw DesktopMarketException("无法建立 HTTP 连接：$current")
            conn.instanceFollowRedirects = false
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json, application/octet-stream, */*")
            conn.setRequestProperty("User-Agent", "OH-MY-HITA-Desktop/${BuildInfo.version}")
            try {
                val code = conn.responseCode
                if (code in REDIRECT_CODES) {
                    val location = conn.getHeaderField("Location")
                        ?: throw DesktopMarketException("HTTP $code 重定向缺少 Location 头")
                    if (hop >= MAX_REDIRECTS) {
                        throw DesktopMarketException("HTTP 重定向次数过多（超过 $MAX_REDIRECTS 次）")
                    }
                    val next = current.resolve(location)
                    val nextScheme = next.scheme?.lowercase()
                    if (nextScheme != "http" && nextScheme != "https") {
                        throw DesktopMarketException("拒绝重定向至非 HTTP(S) 地址：$next")
                    }
                    current = next
                    conn.disconnect()
                    return@repeat
                }
                if (code !in 200..299) {
                    throw DesktopMarketException("请求失败（HTTP $code）：$current")
                }
                return conn.inputStream.use(block)
            } finally {
                conn.disconnect()
            }
        }
        throw DesktopMarketException("HTTP 请求未完成：$initialUri")
    }

    companion object {
        const val STAGING_DIR_NAME = "market-staging"
        internal const val DEFAULT_CONNECT_TIMEOUT_MS = 15_000
        internal const val DEFAULT_READ_TIMEOUT_MS = 60_000
        private const val MAX_INDEX_BYTES = 10L * 1024 * 1024
        private const val MAX_JAR_BYTES = 128L * 1024 * 1024
        private const val MAX_REDIRECTS = 5
        private val SUPPORTED_SCHEMES = setOf("http", "https", "file")
        private val DESKTOP_PLATFORMS = setOf("desktop", "jvm")
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
