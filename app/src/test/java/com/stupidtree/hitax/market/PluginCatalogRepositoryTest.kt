package com.stupidtree.hitax.market

import com.google.gson.Gson
import com.stupidtree.hita.resolver.CandidateIndex
import com.stupidtree.hita.resolver.DependencyResolver
import com.stupidtree.hita.resolver.HostProfile
import com.stupidtree.hita.resolver.InstallRequest
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionResult
import com.stupidtree.hita.resolver.RootRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1 宿主侧索引映射的端到端 fixture：
 * registry v2 条目 → [PluginCatalogRepository] → [DependencyResolver] → ui-score 依赖 eas-core。
 *
 * fixture 抄自本地 registry 副本（见 p1-registry.json 来源说明）；不联网、不安装。
 */
class PluginCatalogRepositoryTest {

    private val gson = Gson()
    private val catalog = PluginCatalogRepository(gson)
    private val host = HostProfile(
        api = 15,
        apiAbi = null,
        sdkInt = 33,
        abis = emptySet(),
        composeRuntime = "1.9.4",
    )

    private fun fixtureIndex(): MarketIndex {
        val text = javaClass.classLoader!!
            .getResourceAsStream("fixtures/p1-registry.json")!!
            .bufferedReader()
            .use { it.readText() }
        return gson.fromJson(text, MarketIndex::class.java)
    }

    private fun snapshot(index: MarketIndex = fixtureIndex()) = catalog.snapshot(
        index = index,
        sourceUrl = "https://example.invalid/index.json",
        dexInstalled = emptyList(),
        uiInstalled = emptyList(),
        dexEnabled = emptySet(),
        uiEnabled = emptySet(),
        host = host,
    )

    @Test
    fun registryV2UiEntryCarriesDependencies() {
        val entry = snapshot().entries.first {
            it.candidate.manifest.id.value == "com.stupidtree.hita.ui.score"
        }
        val manifest = entry.candidate.manifest
        assertEquals(PluginType.UI, manifest.type)
        assertEquals(15, manifest.requiresApi)
        assertTrue(manifest.provides.map { it.value }.contains("hita.ui.score"))
        val dependency = manifest.dependencies.single()
        assertEquals("hita.core.eas", dependency.capability!!.value)
        assertEquals(">=0.3.0 <0.4.0", dependency.range.toString())
        assertEquals(false, dependency.optional)
        assertTrue(entry.candidate.artifact.hasIntegrity)
    }

    @Test
    fun uiScoreResolvesEasCoreThroughRepository() {
        val snapshot = snapshot()
        assertEquals(emptyList<Any>(), snapshot.errors)
        val candidates = CandidateIndex.build(
            snapshot.candidates(),
            snapshot.installed,
            host,
        )
        val result = DependencyResolver().resolve(
            candidates,
            InstallRequest(listOf(RootRequest(PluginId("com.stupidtree.hita.ui.score")))),
        )
        val plan = (result as ResolutionResult.Success).plan
        assertEquals(
            listOf("com.stupidtree.hitax.eas", "com.stupidtree.hita.ui.score"),
            plan.nodes.map { it.manifest.id.value },
        )
    }

    @Test
    fun legacyUiEntryStillMapsCapabilitiesToProvides() {
        val jarSha = "a".repeat(64)
        val index = gson.fromJson(
            """
            {
              "plugins": [],
              "uiPlugins": [
                {
                  "id": "com.stupidtree.hita.ui.resource",
                  "name": "课程资源",
                  "version": "0.1.1",
                  "url": "https://example.invalid/ui-resource.apk",
                  "sha256": "$jarSha",
                  "minHostApi": 10,
                  "composeVersion": "1.9.4",
                  "capabilities": ["hita.ui.resource"]
                }
              ]
            }
            """.trimIndent(),
            MarketIndex::class.java,
        )
        val entry = snapshot(index).entries.single()
        val manifest = entry.candidate.manifest
        assertEquals(1, manifest.schema)
        assertTrue(manifest.legacy)
        assertTrue(manifest.provides.map { it.value }.contains("hita.ui.resource"))
        assertTrue(manifest.dependencies.isEmpty())
        assertEquals(10, manifest.requiresApi)
    }
}
