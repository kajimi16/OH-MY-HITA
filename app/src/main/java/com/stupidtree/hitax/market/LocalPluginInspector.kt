package com.stupidtree.hitax.market

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.stupidtree.hita.api.HITA_API_VERSION
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipFile

enum class LocalPluginKind {
    UI_APK,
    DEX,
}

class LocalPluginValidationException(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

data class LocalPluginInspection(
    val kind: LocalPluginKind,
    val file: File,
    val displayName: String,
    val id: String,
    val name: String,
    val version: String,
    val entryClass: String,
    val requiresApi: Int,
    val minHostApi: Int? = null,
    val maxHostApi: Int? = null,
    val apiAbi: String? = null,
    val minSdk: Int? = null,
    val composeVersion: String? = null,
    val dependencies: List<String> = emptyList(),
    val provides: Set<String> = emptySet(),
    val requires: Set<String> = emptySet(),
    val sha256: String,
    val fileSize: Long,
    val hasEmbeddedManifest: Boolean,
    val candidateEntryClasses: List<String> = emptyList(),
) {
    fun effectiveRequiredApi(): Int = maxOf(requiresApi, minHostApi ?: 0)
}

/**
 * 纯 JVM 本地插件文件检查器：解析 `.apk` / `.dex` 元数据、校验宿主 API 版本并计算 SHA-256。
 *
 * - `.apk`（ZIP 归档）：读取 `assets/plugin.json`（与 [com.stupidtree.hitax.uiplugin.UiPluginManager] 保持一致）；
 * - `.dex`：若为带清单的 ZIP/JAR 则读取 `assets/plugin.json` 或 `plugin.json`，
 *   若为标准原始 Dalvik DEX 则只读解析 DEX 头与类定义表提取候选入口类（不执行任何插件代码）。
 */
object LocalPluginInspector {

    private val ID_PATTERN = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$")
    private val SHA256_PATTERN = Regex("^[a-fA-F0-9]{64}$")
    private const val DEX_MIN_HEADER_SIZE = 112

    fun detectKind(displayName: String): LocalPluginKind? {
        val lower = displayName.trim().lowercase()
        return when {
            lower.endsWith(".apk") -> LocalPluginKind.UI_APK
            lower.endsWith(".dex") -> LocalPluginKind.DEX
            else -> null
        }
    }

    fun sha256(file: File): String {
        if (!file.isFile) {
            throw LocalPluginValidationException("插件文件不存在：${file.name}")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifySha256(file: File, expectedSha256: String): Boolean {
        val expected = expectedSha256.trim()
        if (!SHA256_PATTERN.matches(expected)) return false
        return runCatching { sha256(file).equals(expected, ignoreCase = true) }.getOrDefault(false)
    }

    fun inspect(
        file: File,
        displayName: String = file.name,
        hostApiVersion: Int = HITA_API_VERSION,
    ): LocalPluginInspection {
        val kind = detectKind(displayName)
            ?: throw LocalPluginValidationException("仅支持导入 .apk 或 .dex 插件文件")
        return when (kind) {
            LocalPluginKind.UI_APK -> inspectApk(file, displayName, hostApiVersion)
            LocalPluginKind.DEX -> inspectDex(file, displayName, hostApiVersion)
        }
    }

    fun inspectApk(
        file: File,
        displayName: String = file.name,
        hostApiVersion: Int = HITA_API_VERSION,
    ): LocalPluginInspection {
        if (!file.isFile || file.length() <= 0L) {
            throw LocalPluginValidationException("APK 文件为空或不存在")
        }
        val digest = sha256(file)
        val manifestText = try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("assets/plugin.json")
                    ?: throw LocalPluginValidationException(
                        "APK 缺少 assets/plugin.json，不是有效的 OH-MY-HITA 界面插件",
                    )
                zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        } catch (e: LocalPluginValidationException) {
            throw e
        } catch (t: Throwable) {
            throw LocalPluginValidationException("无法解析 APK 压缩包：${t.message ?: t.javaClass.simpleName}", t)
        }
        return parseManifest(
            jsonText = manifestText,
            kind = LocalPluginKind.UI_APK,
            file = file,
            displayName = displayName,
            sha256 = digest,
            hostApiVersion = hostApiVersion,
        )
    }

    fun inspectDex(
        file: File,
        displayName: String = file.name,
        hostApiVersion: Int = HITA_API_VERSION,
    ): LocalPluginInspection {
        if (!file.isFile || file.length() <= 0L) {
            throw LocalPluginValidationException("DEX 文件为空或不存在")
        }
        val digest = sha256(file)
        val header = ByteArray(4)
        val read = file.inputStream().use { it.read(header) }
        if (read < 4) {
            throw LocalPluginValidationException("DEX 文件不完整")
        }

        // 支持带内嵌清单的 ZIP/JAR 封装 .dex
        if (isZipMagic(header)) {
            val manifestText = runCatching {
                ZipFile(file).use { zip ->
                    val entry = zip.getEntry("assets/plugin.json") ?: zip.getEntry("plugin.json")
                        ?: return@use null
                    zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
            }.getOrNull()
            if (manifestText != null) {
                return parseManifest(
                    jsonText = manifestText,
                    kind = LocalPluginKind.DEX,
                    file = file,
                    displayName = displayName,
                    sha256 = digest,
                    hostApiVersion = hostApiVersion,
                )
            }
            throw LocalPluginValidationException("归档 .dex 缺少 plugin.json 清单")
        }

        if (!isDexMagic(header) || file.length() < DEX_MIN_HEADER_SIZE) {
            throw LocalPluginValidationException("文件不是有效的 Dalvik DEX 插件（文件头校验失败）")
        }

        val candidates = runCatching { parseDexClassNames(file.readBytes()) }.getOrDefault(emptyList())
        val ranked = rankDexEntryClasses(candidates)
        val baseName = displayName.substringAfterLast('/').substringAfterLast('\\')
            .removeSuffix(".dex").removeSuffix(".DEX")
            .ifBlank { "local_plugin" }
        val suggestedEntry = ranked.firstOrNull().orEmpty()
        val fallbackId = deriveFallbackId(suggestedEntry, baseName)
        return LocalPluginInspection(
            kind = LocalPluginKind.DEX,
            file = file,
            displayName = displayName,
            id = fallbackId,
            name = baseName,
            version = "0.0.0-local",
            entryClass = suggestedEntry,
            requiresApi = 1,
            sha256 = digest,
            fileSize = file.length(),
            hasEmbeddedManifest = false,
            candidateEntryClasses = ranked,
        )
    }

    private fun parseManifest(
        jsonText: String,
        kind: LocalPluginKind,
        file: File,
        displayName: String,
        sha256: String,
        hostApiVersion: Int,
    ): LocalPluginInspection {
        val obj = try {
            JsonParser.parseString(jsonText).asJsonObject
        } catch (t: Throwable) {
            throw LocalPluginValidationException("plugin.json 格式非法：${t.message ?: t.javaClass.simpleName}", t)
        }
        val id = obj.stringOrNull("id")
            ?: throw LocalPluginValidationException("plugin.json 缺少 id 字段")
        if (!ID_PATTERN.matches(id)) {
            throw LocalPluginValidationException("非法的插件 id：$id")
        }
        val entryClass = obj.stringOrNull("entryClass")
            ?: throw LocalPluginValidationException("plugin.json 缺少 entryClass 字段")
        val name = obj.stringOrNull("name") ?: id
        val version = obj.stringOrNull("version") ?: "0.0.0-local"
        val requiresApi = obj.intOrNull("requiresApi") ?: obj.intOrNull("apiVersion") ?: 1
        val minHostApi = obj.intOrNull("minHostApi")
        val maxHostApi = obj.intOrNull("maxHostApi")
        val apiAbi = obj.stringOrNull("apiAbi")
        val minSdk = obj.intOrNull("minSdk")
        val composeVersion = obj.stringOrNull("composeVersion")

        val effectiveMinApi = maxOf(requiresApi, minHostApi ?: 0)
        if (effectiveMinApi > hostApiVersion) {
            throw LocalPluginValidationException(
                "插件需要宿主 API $effectiveMinApi，当前宿主仅支持 API $hostApiVersion",
            )
        }
        if (maxHostApi != null && hostApiVersion > maxHostApi) {
            throw LocalPluginValidationException(
                "插件最高支持宿主 API $maxHostApi，当前宿主为 API $hostApiVersion",
            )
        }

        val provides = LinkedHashSet<String>()
        obj.stringList("provides").forEach { provides += it }
        obj.stringList("capabilities").forEach { provides += it }

        val requires = LinkedHashSet<String>()
        val dependencies = mutableListOf<String>()
        obj.getAsJsonArray("dependencies")?.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val dep = elem.asJsonObject
            val target = dep.stringOrNull("id") ?: dep.stringOrNull("capability") ?: return@forEach
            val range = dep.stringOrNull("version")
            val optional = dep.get("optional")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            val label = buildString {
                append(target)
                if (!range.isNullOrBlank()) append(" ").append(range)
                if (optional) append("（可选）")
            }
            dependencies += label
        }
        obj.get("requires")?.let { req ->
            when {
                req.isJsonArray -> req.asJsonArray.mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString }
                    .forEach {
                        requires += it
                        dependencies += it
                    }
                req.isJsonObject -> {
                    val reqObj = req.asJsonObject
                    reqObj.stringList("services").forEach {
                        requires += it
                        dependencies += it
                    }
                    reqObj.getAsJsonArray("plugins")?.forEach { elem ->
                        if (!elem.isJsonObject) return@forEach
                        val dep = elem.asJsonObject
                        val target = dep.stringOrNull("id") ?: return@forEach
                        val minVer = dep.stringOrNull("minVersion")
                        val optional = dep.get("optional")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                        dependencies += buildString {
                            append(target)
                            if (!minVer.isNullOrBlank()) append(" >= ").append(minVer)
                            if (optional) append("（可选）")
                        }
                    }
                }
            }
        }

        return LocalPluginInspection(
            kind = kind,
            file = file,
            displayName = displayName,
            id = id,
            name = name,
            version = version,
            entryClass = entryClass,
            requiresApi = requiresApi,
            minHostApi = minHostApi,
            maxHostApi = maxHostApi,
            apiAbi = apiAbi,
            minSdk = minSdk,
            composeVersion = composeVersion,
            dependencies = dependencies.distinct(),
            provides = provides,
            requires = requires,
            sha256 = sha256,
            fileSize = file.length(),
            hasEmbeddedManifest = true,
            candidateEntryClasses = listOf(entryClass),
        )
    }

    private fun isZipMagic(header: ByteArray): Boolean =
        header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() && header[3] == 0x04.toByte()

    private fun isDexMagic(header: ByteArray): Boolean =
        header[0] == 'd'.code.toByte() && header[1] == 'e'.code.toByte() &&
            header[2] == 'x'.code.toByte() && header[3] == '\n'.code.toByte()

    private fun rankDexEntryClasses(classes: List<String>): List<String> = classes
        .filter { !it.contains('$') && it.contains('.') }
        .sortedWith(
            compareByDescending<String> { it.endsWith("Plugin") }
                .thenBy { it.length }
                .thenBy { it },
        )

    private fun deriveFallbackId(entryClass: String, baseName: String): String {
        val raw = if (entryClass.isNotBlank()) {
            entryClass.substringBeforeLast('.', baseName)
        } else {
            "local.${baseName.lowercase()}"
        }
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), ".").trim('.')
        return cleaned.take(64).takeIf { ID_PATTERN.matches(it) } ?: "local.plugin"
    }

    /**
     * 只读解析 Dalvik DEX 文件的 `class_defs`、`type_ids` 与 `string_ids` 表，
     * 返回文件中定义的类全名列表（例如 `com.example.MyPlugin`）。
     */
    internal fun parseDexClassNames(bytes: ByteArray): List<String> {
        if (bytes.size < DEX_MIN_HEADER_SIZE || !isDexMagic(bytes)) return emptyList()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val stringIdsSize = buf.getInt(56)
        val stringIdsOff = buf.getInt(60)
        val typeIdsSize = buf.getInt(64)
        val typeIdsOff = buf.getInt(68)
        val classDefsSize = buf.getInt(96)
        val classDefsOff = buf.getInt(100)

        if (stringIdsSize <= 0 || typeIdsSize <= 0 || classDefsSize <= 0) return emptyList()
        if (stringIdsOff < 0 || typeIdsOff < 0 || classDefsOff < 0) return emptyList()
        if (classDefsOff.toLong() + classDefsSize.toLong() * 32L > bytes.size) return emptyList()
        if (typeIdsOff.toLong() + typeIdsSize.toLong() * 4L > bytes.size) return emptyList()
        if (stringIdsOff.toLong() + stringIdsSize.toLong() * 4L > bytes.size) return emptyList()

        val result = ArrayList<String>(classDefsSize.coerceAtMost(256))
        for (i in 0 until classDefsSize) {
            val classIdx = buf.getInt(classDefsOff + i * 32)
            if (classIdx !in 0 until typeIdsSize) continue
            val descriptorIdx = buf.getInt(typeIdsOff + classIdx * 4)
            if (descriptorIdx !in 0 until stringIdsSize) continue
            val stringDataOff = buf.getInt(stringIdsOff + descriptorIdx * 4)
            val descriptor = readDexString(bytes, stringDataOff) ?: continue
            if (descriptor.startsWith("L") && descriptor.endsWith(";") && descriptor.length > 2) {
                result += descriptor.substring(1, descriptor.length - 1).replace('/', '.')
            }
        }
        return result
    }

    private fun readDexString(bytes: ByteArray, offset: Int): String? {
        if (offset < 0 || offset >= bytes.size) return null
        var pos = offset
        // 跳过 ULEB128 编码的 UTF-16 长度
        var shift = 0
        while (pos < bytes.size && shift < 35) {
            val b = bytes[pos++].toInt() and 0xFF
            if ((b and 0x80) == 0) break
            shift += 7
        }
        val start = pos
        while (pos < bytes.size && bytes[pos].toInt() != 0) {
            pos++
        }
        if (pos >= bytes.size) return null
        return String(bytes, start, pos - start, Charsets.UTF_8)
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.intOrNull(key: String): Int? =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asInt }.getOrNull()

    private fun JsonObject.stringList(key: String): List<String> =
        getAsJsonArray(key)
            ?.mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?: emptyList()
}
