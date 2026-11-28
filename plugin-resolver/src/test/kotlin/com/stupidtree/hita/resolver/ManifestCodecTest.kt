package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestCodecTest {

    private val codec = ManifestCodec()

    private fun decode(text: String, channel: ManifestCodec.Channel = ManifestCodec.Channel.DEX) =
        codec.decode(text, channel)

    @Test
    fun parsesV2Manifest() {
        val result = decode(
            """
            {
              "schema": 2,
              "id": "com.stupidtree.hita.ui.score",
              "type": "ui",
              "name": "成绩分析",
              "version": "0.1.2",
              "requiresApi": 15,
              "entryClass": "com.stupidtree.hita.ui.score.ScoreUiPlugin",
              "composeVersion": "1.9.4",
              "provides": ["hita.ui.score"],
              "dependencies": [
                {"capability": "hita.core.eas", "version": "^0.3.0", "reason": "读取成绩"}
              ],
              "artifact": {"url": "ui-score.apk", "sha256": "${TestFixtures.sha()}", "size": 12}
            }
            """.trimIndent(),
            ManifestCodec.Channel.UI,
        )
        val decoded = (result as ManifestCodec.Result.Success).decoded
        assertEquals(PluginType.UI, decoded.manifest.type)
        assertEquals(15, decoded.manifest.requiresApi)
        assertTrue(decoded.manifest.provides.contains(CapabilityId("hita.ui.score")))
        assertEquals(1, decoded.manifest.dependencies.size)
        assertEquals(CapabilityId("hita.core.eas"), decoded.manifest.dependencies[0].capability)
        assertFalse(decoded.manifest.dependencies[0].optional)
        assertEquals("ui-score.apk", decoded.artifact.url)
        assertTrue(decoded.artifact.hasIntegrity)
    }

    @Test
    fun oldDexManifestDefaultsDoNotFail() {
        val result = decode(
            """
            {
              "id": "com.stupidtree.hitax.resource",
              "name": "课程资源核心",
              "version": "0.1.0",
              "apiVersion": 11,
              "entryClass": "com.stupidtree.hitax.plugin.ResourceCorePlugin",
              "capabilities": ["hita.resource.data", "hita.resource.teachers"],
              "requires": {"services": ["hita.timetable"]},
              "url": "resource-core.dex",
              "sha256": "${TestFixtures.sha("b")}"
            }
            """.trimIndent(),
        )
        val manifest = (result as ManifestCodec.Result.Success).decoded.manifest
        assertEquals(1, manifest.schema)
        assertTrue(manifest.legacy)
        assertEquals(11, manifest.requiresApi)
        // 旧 dex capabilities 是服务名，不得当成 capability。
        assertTrue(manifest.provides.isEmpty())
        assertEquals(setOf("hita.timetable"), manifest.legacyRequiresServices)
        assertTrue(manifest.dependencies.isEmpty())
        assertEquals(SemVer(0, 1, 0), manifest.semVer)
    }

    @Test
    fun oldUiManifestCapabilitiesBecomeProvides() {
        val result = decode(
            """
            {
              "id": "com.stupidtree.hita.ui.resource",
              "name": "课程资源",
              "version": "0.1.1",
              "entryClass": "com.stupidtree.hita.ui.resource.ResourceUiPlugin",
              "apiVersion": 7,
              "composeVersion": "1.6.8",
              "capabilities": ["hita.ui.resource"],
              "url": "ui-resource.apk",
              "sha256": "${TestFixtures.sha("c")}"
            }
            """.trimIndent(),
            ManifestCodec.Channel.UI,
        )
        val manifest = (result as ManifestCodec.Result.Success).decoded.manifest
        assertEquals(PluginType.UI, manifest.type)
        assertTrue(manifest.provides.contains(CapabilityId("hita.ui.resource")))
        assertEquals(7, manifest.requiresApi)
        assertEquals("1.6.8", manifest.composeVersion)
        assertTrue(manifest.dependencies.isEmpty())
    }

    @Test
    fun invalidDependencySelectorFails() {
        val result = decode(
            """
            {
              "schema": 2,
              "id": "com.example.consumer",
              "type": "ui",
              "version": "1.0.0",
              "entryClass": "com.example.Entry",
              "dependencies": [{"id": "com.example.a", "capability": "hita.core.eas"}]
            }
            """.trimIndent(),
            ManifestCodec.Channel.UI,
        )
        assertTrue(result is ManifestCodec.Result.Failure)
        assertEquals(
            ResolutionErrorCode.INVALID_MANIFEST,
            (result as ManifestCodec.Result.Failure).errors.first().code,
        )
    }

    @Test
    fun duplicateSelectorWithDifferentConstraintFails() {
        val result = decode(
            """
            {
              "schema": 2,
              "id": "com.example.consumer",
              "type": "ui",
              "version": "1.0.0",
              "entryClass": "com.example.Entry",
              "dependencies": [
                {"capability": "hita.core.eas", "version": "^0.3.0"},
                {"capability": "hita.core.eas", "version": "^0.4.0"}
              ]
            }
            """.trimIndent(),
            ManifestCodec.Channel.UI,
        )
        assertTrue(result is ManifestCodec.Result.Failure)
    }

    @Test
    fun selfDependencyIsCycle() {
        val result = decode(
            """
            {
              "schema": 2,
              "id": "com.example.consumer",
              "type": "ui",
              "version": "1.0.0",
              "entryClass": "com.example.Entry",
              "dependencies": [{"id": "com.example.consumer"}]
            }
            """.trimIndent(),
            ManifestCodec.Channel.UI,
        )
        assertEquals(
            ResolutionErrorCode.CYCLE,
            (result as ManifestCodec.Result.Failure).errors.first().code,
        )
    }

    @Test
    fun dexWithoutEntryClassFails() {
        val result = decode(
            """
            {"schema": 2, "id": "com.example.core", "type": "dex", "version": "1.0.0"}
            """.trimIndent(),
        )
        assertEquals(
            ResolutionErrorCode.INVALID_MANIFEST,
            (result as ManifestCodec.Result.Failure).errors.first().code,
        )
    }

    @Test
    fun invalidShaFails() {
        val result = decode(
            """
            {"id": "com.example.core", "version": "1.0.0", "entryClass": "X",
             "url": "a.dex", "sha256": "not-a-sha"}
            """.trimIndent(),
        )
        assertEquals(
            ResolutionErrorCode.INVALID_MANIFEST,
            (result as ManifestCodec.Result.Failure).errors.first().code,
        )
    }

    @Test
    fun conflictsCannotTargetHostCapability() {
        val result = decode(
            """
            {"schema": 2, "id": "com.example.ui", "type": "ui", "version": "1.0.0",
             "entryClass": "X", "conflicts": [{"capability": "hita.host.theme"}]}
            """.trimIndent(),
            ManifestCodec.Channel.UI,
        )
        assertTrue(result is ManifestCodec.Result.Failure)
    }

    @Test
    fun jsonBomAndWhitespaceTolerated() {
        val result = decode(
            "\n  " + """{"id":"com.example.ui","version":"1.0.0","type":"ui","entryClass":"X"}""",
            ManifestCodec.Channel.UI,
        )
        assertTrue(result is ManifestCodec.Result.Success)
    }
}
