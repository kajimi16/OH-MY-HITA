package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1 端到端 fixture：ui-score 自动安装 eas-core。
 *
 * 依赖字段来自 `plugin-resolver/src/test/resources/fixtures/p1-registry.json`，该文件抄自
 * 本地 registry 副本（oh-my-hita/registry 的 audit 工作副本），已按 15 个已改造 UI 插件的
 * `assets/plugin.json` 双写 `schema/type/requiresApi/provides/dependencies`。
 * 测试不联网、不读写设备。
 */
class P1FixtureTest {

    private val resolver = DependencyResolver()
    private val host = TestFixtures.host(api = 15)
    private val uiScore = PluginId("com.stupidtree.hita.ui.score")
    private val uiAi = PluginId("com.stupidtree.hita.ui.ai")
    private val uiAppearance = PluginId("com.stupidtree.hita.ui.appearance")
    private val easCore = PluginId("com.stupidtree.hitax.eas")
    private val timetableCore = PluginId("com.stupidtree.hitax.timetable")

    private fun fixtureCandidates(): List<Candidate> =
        TestFixtures.candidatesFromIndex(TestFixtures.loadFixture("p1-registry.json"))

    private fun resolveRoot(
        root: PluginId,
        candidates: List<Candidate> = fixtureCandidates(),
        policy: ResolutionPolicy = ResolutionPolicy(),
    ): ResolutionResult = resolver.resolve(
        CandidateIndex.build(candidates, emptyList(), host),
        InstallRequest(listOf(RootRequest(root)), policy),
    )

    private class RecordingInstaller(private val failOn: Set<String> = emptySet()) :
        PluginArtifactInstaller {
        val events = mutableListOf<String>()
        override fun install(node: ResolvedNode): Boolean {
            events += "install:${node.manifest.id.value}"
            if (node.manifest.id.value in failOn) error("simulated download failure")
            return true
        }

        override fun uninstall(id: PluginId) {
            events += "uninstall:${id.value}"
        }
    }

    @Test
    fun uiScoreInstallsEasCoreEndToEnd() {
        val plan = TestFixtures.success(resolveRoot(uiScore))
        assertEquals(listOf(easCore, uiScore), plan.nodes.map { it.manifest.id })
        val core = plan.nodes.first()
        assertEquals("0.3.5", core.manifest.version)
        assertTrue(core.manifest.provides.contains(CapabilityId("hita.core.eas")))
        assertEquals(coreId(), plan.providerOf[CapabilityId("hita.core.eas")])

        val installer = RecordingInstaller()
        val outcome = DependencyInstallExecutor(installer, CapabilityServiceVerifier { true }).execute(plan)
        assertTrue(outcome is InstallExecutionOutcome.Success)
        assertEquals(
            listOf("install:com.stupidtree.hitax.eas", "install:com.stupidtree.hita.ui.score"),
            installer.events,
        )
    }

    @Test
    fun uiScoreRequiredDependencyMissingFailsBeforeInstall() {
        val candidates = fixtureCandidates().filter { it.manifest.id != easCore }
        val result = resolveRoot(uiScore, candidates)
        assertEquals(
            listOf(ResolutionErrorCode.MISSING_CAPABILITY),
            TestFixtures.failureCodes(result),
        )
    }

    @Test
    fun rootInstallFailureRollsBackInstalledDependency() {
        val plan = TestFixtures.success(resolveRoot(uiScore))
        val installer = RecordingInstaller(failOn = setOf(uiScore.value))
        val outcome = DependencyInstallExecutor(installer, CapabilityServiceVerifier { true }).execute(plan)
        assertTrue(outcome is InstallExecutionOutcome.Failure)
        assertEquals(
            listOf(
                "install:com.stupidtree.hitax.eas",
                "install:com.stupidtree.hita.ui.score",
                "uninstall:com.stupidtree.hitax.eas",
            ),
            installer.events,
        )
    }

    @Test
    fun optionalDependenciesAreNotInstalledByDefault() {
        val plan = TestFixtures.success(resolveRoot(uiAi))
        assertEquals(listOf(uiAi), plan.nodes.map { it.manifest.id })
    }

    @Test
    fun optionalDependenciesInstallAvailableProvidersWhenRequested() {
        val plan = TestFixtures.success(
            resolveRoot(uiAi, policy = ResolutionPolicy(installOptional = true)),
        )
        val ids = plan.nodes.map { it.manifest.id }
        assertEquals(3, ids.size)
        assertTrue(uiAi in ids)
        assertTrue(easCore in ids)
        assertTrue(timetableCore in ids)
        assertTrue(
            plan.warnings.any {
                it.code == ResolutionWarningCode.OPTIONAL_SKIPPED &&
                    it.requirement == "hita.core.resource"
            },
        )
    }

    @Test
    fun hostCapabilityDependencyDoesNotInstallAnything() {
        val plan = TestFixtures.success(resolveRoot(uiAppearance))
        assertEquals(listOf(uiAppearance), plan.nodes.map { it.manifest.id })
    }

    @Test
    fun allOfficialFixtureEntriesDecode() {
        val codec = ManifestCodec()
        val root = Json.parse(TestFixtures.loadFixture("p1-registry-full.json")).objOrNull()!!
        var dex = 0
        var ui = 0
        var uiWithV2 = 0
        fun check(entry: JsonValue.Obj, channel: ManifestCodec.Channel) {
            // 复用 fixture 编码：直接序列化回 JSON 文本。
            val encoded = TestFixtures.encode(entry)
            when (val result = codec.decode(encoded, channel)) {
                is ManifestCodec.Result.Failure ->
                    throw AssertionError(result.errors.joinToString { it.message() })
                is ManifestCodec.Result.Success -> Unit
            }
        }
        root.arr("plugins")!!.items.forEach { check(it.objOrNull()!!, ManifestCodec.Channel.DEX); dex++ }
        root.arr("uiPlugins")!!.items.forEach {
            val obj = it.objOrNull()!!
            check(obj, ManifestCodec.Channel.UI)
            ui++
            if (obj.int("schema") == 2) uiWithV2++
        }
        assertEquals(7, dex)
        assertEquals(25, ui)
        assertTrue("已改造 UI 至少 15 个双写 v2", uiWithV2 >= 15)
    }

    @Test
    fun fixtureResolutionIsDeterministic() {
        val baseline = TestFixtures.success(resolveRoot(uiScore))
        repeat(100) {
            val shuffled = fixtureCandidates().shuffled()
            val plan = TestFixtures.success(resolveRoot(uiScore, shuffled))
            assertEquals(baseline.deterministicKey(), plan.deterministicKey())
        }
    }

    private fun coreId(): PluginId = easCore

}
