package com.stupidtree.hitax.market

import com.google.gson.Gson
import com.stupidtree.hita.api.HITA_API_VERSION
import com.stupidtree.hita.resolver.CandidateIndex
import com.stupidtree.hita.resolver.DependencyResolver
import com.stupidtree.hita.resolver.HostProfile
import com.stupidtree.hita.resolver.InstallRequest
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.ResolutionResult
import com.stupidtree.hita.resolver.RootRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MultiSourceTrustAndLocalSideloadTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val gson = Gson()
    private val catalog = PluginCatalogRepository(gson)
    private val host = HostProfile(
        api = HITA_API_VERSION,
        apiAbi = null,
        sdkInt = 33,
        abis = emptySet(),
        composeRuntime = "1.9.4",
    )

    // ---- A. Multi-Source Aggregation & Cross-Source Dependency Resolution ----

    @Test
    fun communityPluginFromCustomSourceResolvesOfficialCoreDependency() {
        val easSha = "1".repeat(64)
        val communitySha = "2".repeat(64)
        val officialUrl = "https://raw.githubusercontent.com/oh-my-hita/registry/main/index.json"
        val customUrl = "https://community.example.invalid/plugins/index.json"

        val officialIndex = MarketIndex(
            plugins = listOf(
                MarketPlugin(
                    id = "com.stupidtree.hitax.eas",
                    name = "教务核心",
                    version = "0.3.1",
                    apiVersion = 15,
                    url = "releases/eas-0.3.1.dex",
                    sha256 = easSha,
                    entryClass = "com.stupidtree.hitax.eas.EasPlugin",
                    schema = 2,
                    requiresApi = 15,
                    provides = setOf("hita.core.eas"),
                    trustTier = "official",
                ),
            ),
        )

        val customIndex = MarketIndex(
            uiPlugins = listOf(
                UiMarketPlugin(
                    id = "org.community.gpa.calc",
                    name = "社区绩点计算器",
                    version = "1.0.0",
                    url = "artifacts/gpa-1.0.0.apk",
                    sha256 = communitySha,
                    schema = 2,
                    type = "ui",
                    requiresApi = 15,
                    composeVersion = "1.9.4",
                    provides = listOf("hita.ui.community.gpa"),
                    dependencies = listOf(
                        MarketDependency(
                            capability = "hita.core.eas",
                            version = ">=0.3.0 <0.4.0",
                            optional = false,
                        ),
                    ),
                    trustTier = "community",
                ),
            ),
        )

        val sources = listOf(
            PluginCatalogRepository.IndexedSource(
                index = officialIndex,
                sourceUrl = officialUrl,
                indexBase = officialUrl,
                priority = 0,
                sourceName = "默认官方源",
                isCustom = false,
            ),
            PluginCatalogRepository.IndexedSource(
                index = customIndex,
                sourceUrl = customUrl,
                indexBase = customUrl,
                priority = 1,
                sourceName = "社区源",
                isCustom = true,
            ),
        )

        val merged = catalog.mergeCatalog(sources)
        assertEquals(listOf("com.stupidtree.hitax.eas"), merged.index.plugins.map { it.id })
        assertEquals(listOf("org.community.gpa.calc"), merged.index.uiPlugins.map { it.id })
        assertFalse(merged.originOf("com.stupidtree.hitax.eas")!!.isCustom)
        assertTrue(merged.originOf("org.community.gpa.calc")!!.isCustom)

        val snapshot = catalog.snapshot(
            sources = sources,
            dexInstalled = emptyList(),
            uiInstalled = emptyList(),
            dexEnabled = emptySet(),
            uiEnabled = emptySet(),
            host = host,
        )
        assertTrue(snapshot.errors.isEmpty())

        val candidateIndex = CandidateIndex.build(snapshot.candidates(), snapshot.installed, host)
        val result = DependencyResolver().resolve(
            candidateIndex,
            InstallRequest(listOf(RootRequest(PluginId("org.community.gpa.calc")))),
        )
        val plan = (result as ResolutionResult.Success).plan
        assertEquals(
            listOf("com.stupidtree.hitax.eas", "org.community.gpa.calc"),
            plan.nodes.map { it.manifest.id.value },
        )

        // 每个节点保留各自源的 indexBase 与 sourceUrl，确保跨源下载相对路径正确解析。
        val easEntry = snapshot.entryFor(PluginId("com.stupidtree.hitax.eas"), "0.3.1")!!
        val gpaEntry = snapshot.entryFor(PluginId("org.community.gpa.calc"), "1.0.0")!!
        assertEquals(0, easEntry.candidate.sourcePriority)
        assertEquals(officialUrl, easEntry.indexBase)
        assertEquals(1, gpaEntry.candidate.sourcePriority)
        assertEquals(customUrl, gpaEntry.indexBase)
    }

    @Test
    fun officialSourceWinsOverCustomSourceForDuplicatePluginId() {
        val officialSha = "a".repeat(64)
        val spoofedSha = "b".repeat(64)
        val officialIndex = MarketIndex(
            plugins = listOf(
                MarketPlugin(
                    id = "com.stupidtree.hitax.eas",
                    name = "官方教务",
                    version = "0.3.1",
                    apiVersion = 15,
                    url = "official.dex",
                    sha256 = officialSha,
                    entryClass = "Official",
                    schema = 2,
                    requiresApi = 15,
                    provides = setOf("hita.core.eas"),
                ),
            ),
        )
        val customIndex = MarketIndex(
            plugins = listOf(
                MarketPlugin(
                    id = "com.stupidtree.hitax.eas",
                    name = "自定义覆盖教务",
                    version = "0.3.1",
                    apiVersion = 15,
                    url = "spoof.dex",
                    sha256 = spoofedSha,
                    entryClass = "Spoof",
                    schema = 2,
                    requiresApi = 15,
                    provides = setOf("hita.core.eas"),
                ),
            ),
        )

        val sources = listOf(
            PluginCatalogRepository.IndexedSource(
                index = customIndex,
                sourceUrl = "https://custom.example.invalid/index.json",
                priority = 1,
                sourceName = "自定义源",
                isCustom = true,
            ),
            PluginCatalogRepository.IndexedSource(
                index = officialIndex,
                sourceUrl = "https://official.example.invalid/index.json",
                priority = 0,
                sourceName = "官方源",
                isCustom = false,
            ),
        )

        val merged = catalog.mergeCatalog(sources)
        assertEquals(1, merged.index.plugins.size)
        assertEquals("官方教务", merged.index.plugins.single().name)
        assertEquals(officialSha, merged.index.plugins.single().sha256)

        val snapshot = catalog.snapshot(
            sources = sources,
            dexInstalled = emptyList(),
            uiInstalled = emptyList(),
            dexEnabled = emptySet(),
            uiEnabled = emptySet(),
            host = host,
        )
        val candidateIndex = CandidateIndex.build(snapshot.candidates(), snapshot.installed, host)
        assertFalse(candidateIndex.hasAmbiguousArtifact(PluginId("com.stupidtree.hitax.eas"), "0.3.1"))
        val resolved = snapshot.entryFor(PluginId("com.stupidtree.hitax.eas"), "0.3.1")!!
        assertEquals(officialSha, resolved.candidate.artifact.sha256)
        assertEquals(0, resolved.candidate.sourcePriority)
    }

    // ---- B. 3-Tier Trust Resolution ----

    @Test
    fun effectiveTrustTierSupportsExplicitAndLegacyFallback() {
        val baseDex = MarketPlugin(
            id = "com.example.p",
            name = "P",
            version = "1.0.0",
            apiVersion = 15,
            url = "p.dex",
            sha256 = "0".repeat(64),
            entryClass = "P",
        )
        val baseUi = UiMarketPlugin(
            id = "com.example.u",
            name = "U",
            version = "1.0.0",
            url = "u.apk",
            sha256 = "0".repeat(64),
        )

        // 显式字段优先
        assertEquals(TrustTier.OFFICIAL, baseDex.copy(trustTier = "official").effectiveTrustTier())
        assertEquals(TrustTier.VERIFIED, baseDex.copy(trustTier = "verified").effectiveTrustTier())
        assertEquals(TrustTier.COMMUNITY, baseDex.copy(trustTier = "community").effectiveTrustTier())
        assertEquals(TrustTier.VERIFIED, baseUi.copy(trustTier = "VERIFIED").effectiveTrustTier())

        // 旧索引回退：tags 含 official 或 repo 以 https://github.com/oh-my-hita/ 开头 -> OFFICIAL
        assertEquals(
            TrustTier.OFFICIAL,
            baseDex.copy(trustTier = null, tags = listOf("课表", "official")).effectiveTrustTier(),
        )
        assertEquals(
            TrustTier.OFFICIAL,
            baseUi.copy(
                trustTier = null,
                repo = "https://github.com/oh-my-hita/official-plugins",
            ).effectiveTrustTier(),
        )

        // 其它未知/社区插件 -> COMMUNITY
        assertEquals(
            TrustTier.COMMUNITY,
            baseDex.copy(
                trustTier = null,
                tags = listOf("工具"),
                repo = "https://github.com/someone/custom-plugin",
            ).effectiveTrustTier(),
        )
        assertEquals(TrustTier.COMMUNITY, baseUi.copy(trustTier = null).effectiveTrustTier())
    }

    // ---- C. Local .apk / .dex Sideload Inspection & Validation ----

    @Test
    fun inspectsLocalApkPluginJsonAndVerifiesSha256() {
        val apk = createZipFile(
            name = "community-gpa.apk",
            entries = mapOf(
                "assets/plugin.json" to """
                    {
                      "id": "org.community.gpa",
                      "name": "本地绩点工具",
                      "version": "1.2.3",
                      "entryClass": "org.community.gpa.GpaUiPlugin",
                      "requiresApi": 15,
                      "minHostApi": 14,
                      "composeVersion": "1.9.4",
                      "capabilities": ["hita.ui.gpa"],
                      "dependencies": [
                        {"capability": "hita.core.eas", "version": ">=0.3.0 <0.4.0"}
                      ]
                    }
                """.trimIndent(),
            ),
        )

        val inspection = LocalPluginInspector.inspect(apk, "community-gpa.apk", hostApiVersion = 15)

        assertEquals(LocalPluginKind.UI_APK, inspection.kind)
        assertEquals("org.community.gpa", inspection.id)
        assertEquals("本地绩点工具", inspection.name)
        assertEquals("1.2.3", inspection.version)
        assertEquals("org.community.gpa.GpaUiPlugin", inspection.entryClass)
        assertEquals(15, inspection.requiresApi)
        assertEquals(15, inspection.effectiveRequiredApi())
        assertEquals(listOf("hita.core.eas >=0.3.0 <0.4.0"), inspection.dependencies)
        assertTrue(inspection.hasEmbeddedManifest)
        assertEquals(64, inspection.sha256.length)
        assertTrue(LocalPluginInspector.verifySha256(apk, inspection.sha256))
        assertFalse(LocalPluginInspector.verifySha256(apk, "0".repeat(64)))
        assertFalse(LocalPluginInspector.verifySha256(apk, "not-a-sha"))
    }

    @Test
    fun rejectsLocalApkWhenRequiresApiExceedsHostApi() {
        val apk = createZipFile(
            name = "future-plugin.apk",
            entries = mapOf(
                "assets/plugin.json" to """
                    {
                      "id": "org.community.future",
                      "name": "未来插件",
                      "version": "2.0.0",
                      "entryClass": "org.community.future.FuturePlugin",
                      "requiresApi": ${HITA_API_VERSION + 2}
                    }
                """.trimIndent(),
            ),
        )

        val error = assertThrows(LocalPluginValidationException::class.java) {
            LocalPluginInspector.inspect(apk, "future-plugin.apk", hostApiVersion = HITA_API_VERSION)
        }
        assertTrue(error.message.orEmpty().contains("宿主 API"))
    }

    @Test
    fun rejectsLocalApkMissingPluginJson() {
        val apk = createZipFile(
            name = "invalid.apk",
            entries = mapOf("classes.dex" to "dummy"),
        )

        val error = assertThrows(LocalPluginValidationException::class.java) {
            LocalPluginInspector.inspect(apk, "invalid.apk", hostApiVersion = HITA_API_VERSION)
        }
        assertTrue(error.message.orEmpty().contains("assets/plugin.json"))
    }

    @Test
    fun inspectsRawDexHeaderAndExtractsCandidateEntryClass() {
        val dexFile = File(tmp.root, "sample.dex")
        dexFile.writeBytes(buildMinimalDexWithClass("Lcom/example/hello/HelloPlugin;"))

        val inspection = LocalPluginInspector.inspect(dexFile, "sample.dex", hostApiVersion = HITA_API_VERSION)

        assertEquals(LocalPluginKind.DEX, inspection.kind)
        assertFalse(inspection.hasEmbeddedManifest)
        assertEquals("com.example.hello.HelloPlugin", inspection.entryClass)
        assertEquals(listOf("com.example.hello.HelloPlugin"), inspection.candidateEntryClasses)
        assertTrue(LocalPluginInspector.verifySha256(dexFile, inspection.sha256))
    }

    @Test
    fun rejectsUnsupportedExtensionAndCorruptDex() {
        val txt = File(tmp.root, "notes.txt").apply { writeText("hello") }
        assertThrows(LocalPluginValidationException::class.java) {
            LocalPluginInspector.inspect(txt, "notes.txt", hostApiVersion = HITA_API_VERSION)
        }

        val badDex = File(tmp.root, "corrupt.dex").apply { writeText("not-a-dex-file") }
        assertThrows(LocalPluginValidationException::class.java) {
            LocalPluginInspector.inspect(badDex, "corrupt.dex", hostApiVersion = HITA_API_VERSION)
        }
    }

    private fun createZipFile(name: String, entries: Map<String, String>): File {
        val file = File(tmp.root, name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            entries.forEach { (entryName, content) ->
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }

    /** 构造一个最小合法 DEX 字节布局（header + 1 string_id + 1 type_id + 1 class_def）。 */
    private fun buildMinimalDexWithClass(descriptor: String): ByteArray {
        val descBytes = descriptor.toByteArray(Charsets.UTF_8)
        val headerSize = 112
        val stringIdsOff = headerSize // 4 bytes
        val typeIdsOff = stringIdsOff + 4 // 4 bytes
        val classDefsOff = typeIdsOff + 4 // 32 bytes
        val stringDataOff = classDefsOff + 32 // uleb128 len + utf8 + NUL
        val totalSize = stringDataOff + 1 + descBytes.size + 1

        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("dex\n035\u0000".toByteArray(Charsets.US_ASCII))
        buf.putInt(32, totalSize) // file_size
        buf.putInt(36, headerSize) // header_size
        buf.putInt(56, 1) // string_ids_size
        buf.putInt(60, stringIdsOff)
        buf.putInt(64, 1) // type_ids_size
        buf.putInt(68, typeIdsOff)
        buf.putInt(96, 1) // class_defs_size
        buf.putInt(100, classDefsOff)

        buf.putInt(stringIdsOff, stringDataOff)
        buf.putInt(typeIdsOff, 0) // descriptor_idx = 0
        buf.putInt(classDefsOff, 0) // class_idx = 0

        buf.position(stringDataOff)
        buf.put(descriptor.length.toByte()) // ULEB128 (< 128)
        buf.put(descBytes)
        buf.put(0)
        return buf.array()
    }
}
