package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockfileTest {

    private val host = LockedHost(api = 15, apiAbi = "abi-15")
    private val shaA = "a".repeat(64)
    private val shaB = "b".repeat(64)
    private val shaC = "c".repeat(64)

    private fun manifest(
        id: String,
        version: String,
        type: PluginType = PluginType.DEX,
        provides: Set<String> = emptySet(),
    ) = PluginManifestV2(
        schema = 2,
        id = PluginId(id),
        type = type,
        version = version,
        name = id,
        requiresApi = 15,
        entryClass = "$id.Main",
        provides = provides.map { CapabilityId(it) }.toSet(),
    )

    @Test
    fun `encode and decode is byte deterministic across 100 runs`() {
        val lock = Lockfile(
            host = host,
            plugins = mapOf(
                PluginId("z.plugin") to LockedPlugin(
                    id = PluginId("z.plugin"),
                    version = "1.2.0",
                    type = PluginType.UI,
                    sha256 = shaB.uppercase(),
                    entryClass = "z.UiPlugin",
                    provides = setOf(CapabilityId("hita.ui.z"), CapabilityId("hita.ui.a")),
                    dependencies = listOf("cap:hita.core.eas", "com.base"),
                    sourceUrl = "https://example.com/index.json",
                ),
                PluginId("a.plugin") to LockedPlugin(
                    id = PluginId("a.plugin"),
                    version = "0.2.0",
                    type = PluginType.DEX,
                    sha256 = shaA,
                    entryClass = "a.CorePlugin",
                    provides = setOf(CapabilityId("hita.core.eas")),
                ),
            ),
            providerOf = mapOf(
                CapabilityId("hita.ui.z") to PluginId("z.plugin"),
                CapabilityId("hita.core.eas") to PluginId("a.plugin"),
            ),
        )

        val baseline = LockfileCodec.encode(lock)
        repeat(100) {
            assertEquals(baseline, LockfileCodec.encode(lock))
        }
        val decoded = LockfileCodec.decode(baseline).getOrThrow()
        assertEquals(Lockfile.canonical(lock), decoded)
        assertEquals(baseline, LockfileCodec.encode(decoded))
    }

    @Test
    fun `decode rejects invalid json and unsupported schema`() {
        assertTrue(LockfileCodec.decode("{not json").isFailure)
        assertTrue(
            LockfileCodec.decode("""{"schema":99,"host":{"api":15},"plugins":{}}""").isFailure,
        )
        assertTrue(
            LockfileCodec.decode("""{"schema":2,"host":{},"plugins":{}}""").isFailure,
        )
    }

    @Test
    fun `applyPlan merges resolved nodes and providers`() {
        val plan = ResolutionPlan(
            nodes = listOf(
                ResolvedNode(
                    manifest = manifest("com.core.eas", "0.3.5", PluginType.DEX, setOf("hita.core.eas")),
                    artifact = Artifact("https://example.com/eas.dex", shaA, 100L),
                    reason = InstallReason.REQUIRED,
                ),
                ResolvedNode(
                    manifest = manifest("com.ui.score", "1.0.0", PluginType.UI, setOf("hita.ui.score")),
                    artifact = Artifact("https://example.com/score.apk", shaB, 200L),
                    reason = InstallReason.ROOT,
                ),
            ),
            providerOf = mapOf(
                CapabilityId("hita.core.eas") to PluginId("com.core.eas"),
                CapabilityId("hita.ui.score") to PluginId("com.ui.score"),
            ),
        )

        val next = Lockfile.empty(host).applyPlan(plan, host, "https://example.com/index.json")
        assertEquals(2, next.plugins.size)
        assertEquals(PluginId("com.core.eas"), next.providerOf[CapabilityId("hita.core.eas")])
        assertEquals("0.3.5", next.plugins[PluginId("com.core.eas")]?.version)
    }

    @Test
    fun `reconcileWithDisk handles missing artifacts, drift, legacy adoption, provider rebound and host change`() {
        val initial = Lockfile(
            host = LockedHost(api = 14, apiAbi = "abi-14"),
            plugins = mapOf(
                PluginId("core.gone") to LockedPlugin(
                    id = PluginId("core.gone"),
                    version = "0.1.0",
                    type = PluginType.DEX,
                    sha256 = shaA,
                    provides = setOf(CapabilityId("hita.core.gone")),
                ),
                PluginId("core.drifted") to LockedPlugin(
                    id = PluginId("core.drifted"),
                    version = "0.1.0",
                    type = PluginType.DEX,
                    sha256 = shaA,
                    provides = setOf(CapabilityId("hita.core.shared")),
                ),
            ),
            providerOf = mapOf(
                CapabilityId("hita.core.gone") to PluginId("core.gone"),
                CapabilityId("hita.core.shared") to PluginId("core.gone"),
            ),
        )

        val disk = listOf(
            DiskPluginState(
                id = PluginId("core.drifted"),
                version = "0.2.0",
                type = PluginType.DEX,
                sha256 = shaB,
                artifactValid = true,
                provides = setOf(CapabilityId("hita.core.shared")),
            ),
            DiskPluginState(
                id = PluginId("legacy.local"),
                version = "0.0.1",
                type = PluginType.UI,
                sha256 = shaC,
                artifactValid = true,
            ),
        )

        val result = initial.reconcileWithDisk(disk, host)
        assertTrue(result.changed)
        assertEquals(listOf(PluginId("core.gone")), result.quarantineIds)
        assertFalse(PluginId("core.gone") in result.lockfile.plugins)
        assertEquals("0.2.0", result.lockfile.plugins[PluginId("core.drifted")]?.version)
        assertTrue(result.lockfile.plugins[PluginId("legacy.local")]?.legacy == true)
        assertEquals(PluginId("core.drifted"), result.lockfile.providerOf[CapabilityId("hita.core.shared")])
        assertFalse(CapabilityId("hita.core.gone") in result.lockfile.providerOf)
        assertTrue(result.drifts.any { it is LockDrift.HostChanged })
        assertTrue(result.drifts.any { it is LockDrift.ArtifactMissing })
        assertTrue(result.drifts.any { it is LockDrift.VersionDrift })
        assertTrue(result.drifts.any { it is LockDrift.LegacyAdopted })
        assertTrue(result.drifts.any { it is LockDrift.ProviderRebound })
    }
}
