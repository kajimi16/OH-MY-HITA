package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DependencyResolverTest {

    private val resolver = DependencyResolver()
    private val uiId = PluginId("com.example.ui.score")
    private val coreId = PluginId("com.example.core.eas")

    private fun resolve(
        candidates: List<Candidate>,
        installed: List<InstalledRecord> = emptyList(),
        roots: List<RootRequest> = listOf(RootRequest(uiId)),
        policy: ResolutionPolicy = ResolutionPolicy(),
        host: HostProfile = TestFixtures.host(),
        supportedTypes: Set<PluginType> = CandidateIndex.DEFAULT_SUPPORTED_TYPES,
    ): ResolutionResult {
        val index = CandidateIndex.build(candidates, installed, host, supportedTypes = supportedTypes)
        return resolver.resolve(index, InstallRequest(roots, policy))
    }

    private fun ui(
        version: String = "1.0.0",
        deps: List<DependencySpec> = listOf(
            TestFixtures.dep(capability = "hita.core.eas", range = "^0.3.0"),
        ),
        provides: Set<String> = setOf("hita.ui.score"),
    ) = TestFixtures.manifest(
        id = uiId.value,
        version = version,
        type = PluginType.UI,
        provides = provides,
        dependencies = deps,
    )

    private fun core(
        version: String = "0.3.5",
        provides: Set<String> = setOf("hita.core.eas"),
        requiresApi: Int = 15,
        apiAbi: String? = null,
    ) = TestFixtures.manifest(
        id = coreId.value,
        version = version,
        type = PluginType.DEX,
        provides = provides,
        requiresApi = requiresApi,
        apiAbi = apiAbi,
    )

    @Test
    fun installsRequiredCapabilityBeforeRoot() {
        val plan = TestFixtures.success(
            resolve(listOf(TestFixtures.candidate(core()), TestFixtures.candidate(ui()))),
        )
        assertEquals(listOf(coreId, uiId), plan.nodes.map { it.manifest.id })
        assertEquals(InstallReason.REQUIRED, plan.nodes[0].reason)
        assertEquals(InstallReason.ROOT, plan.nodes[1].reason)
        assertEquals(coreId, plan.providerOf[CapabilityId("hita.core.eas")])
        assertEquals(
            setOf("hita.eas.auth", "hita.eas.scores", "hita.eas.exams", "hita.eas.classrooms", "hita.eas.trainingPlan"),
            plan.nodes[1].runtimeServices,
        )
    }

    @Test
    fun jarRootUsesSameDependencyAndVersionSemanticsAsDex() {
        val provider = TestFixtures.manifest(
            id = "com.example.core.theta",
            version = "0.2.3",
            provides = setOf("hita.core.theta"),
        )
        val deps = listOf(TestFixtures.dep(capability = "hita.core.theta", range = "^0.2.0"))
        val dexRoot = TestFixtures.manifest(
            id = "com.example.jar.root",
            version = "1.0.0",
            type = PluginType.DEX,
            dependencies = deps,
        )
        val jarRoot = dexRoot.copy(type = PluginType.JAR)

        val dexPlan = TestFixtures.success(
            resolve(
                listOf(TestFixtures.candidate(provider), TestFixtures.candidate(dexRoot)),
                roots = listOf(RootRequest(dexRoot.id)),
            ),
        )
        val jarPlan = TestFixtures.success(
            resolve(
                listOf(TestFixtures.candidate(provider), TestFixtures.candidate(jarRoot)),
                roots = listOf(RootRequest(jarRoot.id)),
                supportedTypes = setOf(PluginType.DEX, PluginType.JAR),
            ),
        )

        assertEquals(dexPlan.deterministicKey(), jarPlan.deterministicKey())
        assertEquals(PluginType.JAR, jarPlan.nodes.last().manifest.type)
        assertEquals(
            listOf(PluginId("com.example.core.theta"), jarRoot.id),
            jarPlan.nodes.map { it.manifest.id },
        )
    }

    @Test
    fun customCapabilityWithProviderResolves() {
        val customCore = TestFixtures.manifest(
            id = "com.example.custom.core",
            version = "1.0.0",
            provides = setOf("com.example.cap.foo"),
        )
        val customUi = TestFixtures.manifest(
            id = "com.example.custom.ui",
            version = "1.0.0",
            type = PluginType.UI,
            provides = setOf("com.example.cap.ui"),
            dependencies = listOf(TestFixtures.dep(capability = "com.example.cap.foo")),
        )
        val plan = TestFixtures.success(
            resolve(
                listOf(TestFixtures.candidate(customCore), TestFixtures.candidate(customUi)),
                roots = listOf(RootRequest(PluginId("com.example.custom.ui"))),
            ),
        )
        assertEquals(
            listOf(PluginId("com.example.custom.core"), PluginId("com.example.custom.ui")),
            plan.nodes.map { it.manifest.id },
        )
    }

    @Test
    fun optionalDependencyIsNotInstalledByDefault() {
        val manifest = ui(deps = listOf(TestFixtures.dep(capability = "hita.core.theta", optional = true)))
        val plan = TestFixtures.success(
            resolve(listOf(TestFixtures.candidate(manifest))),
        )
        assertEquals(listOf(uiId), plan.nodes.map { it.manifest.id })
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun optionalDependencyCanBeInstalledWhenRequested() {
        val theta = TestFixtures.manifest(
            id = "com.example.core.theta",
            version = "0.1.0",
            provides = setOf("hita.core.theta"),
        )
        val manifest = ui(deps = listOf(TestFixtures.dep(capability = "hita.core.theta", optional = true)))
        val result = resolve(
            listOf(TestFixtures.candidate(theta), TestFixtures.candidate(manifest)),
            policy = ResolutionPolicy(installOptional = true),
        )
        val plan = TestFixtures.success(result)
        assertEquals(listOf(PluginId("com.example.core.theta"), uiId), plan.nodes.map { it.manifest.id })
        assertEquals(InstallReason.OPTIONAL, plan.nodes[0].reason)
    }

    @Test
    fun optionalMissingDegradesToWarning() {
        val manifest = ui(deps = listOf(TestFixtures.dep(capability = "hita.core.theta", optional = true)))
        val result = resolve(
            listOf(TestFixtures.candidate(manifest)),
            policy = ResolutionPolicy(installOptional = true),
        )
        val plan = TestFixtures.success(result)
        assertEquals(listOf(uiId), plan.nodes.map { it.manifest.id })
        assertEquals(
            ResolutionWarningCode.OPTIONAL_SKIPPED,
            plan.warnings.first().code,
        )
    }

    @Test
    fun missingRequiredCapabilityFails() {
        val result = resolve(listOf(TestFixtures.candidate(ui())))
        assertEquals(
            listOf(ResolutionErrorCode.MISSING_CAPABILITY),
            TestFixtures.failureCodes(result),
        )
    }

    @Test
    fun unknownPluginFails() {
        val result = resolve(
            emptyList(),
            roots = listOf(RootRequest(PluginId("com.example.absent"))),
        )
        assertEquals(listOf(ResolutionErrorCode.UNKNOWN_PLUGIN), TestFixtures.failureCodes(result))
    }

    @Test
    fun requiredCycleFails() {
        val a = TestFixtures.manifest(id = "com.example.a", version = "1.0.0")
            .copy(dependencies = listOf(TestFixtures.dep(id = "com.example.b")))
        val b = TestFixtures.manifest(id = "com.example.b", version = "1.0.0")
            .copy(dependencies = listOf(TestFixtures.dep(id = "com.example.a")))
        val result = resolve(
            listOf(TestFixtures.candidate(a), TestFixtures.candidate(b)),
            roots = listOf(RootRequest(PluginId("com.example.a"))),
        )
        assertEquals(listOf(ResolutionErrorCode.CYCLE), TestFixtures.failureCodes(result))
    }

    @Test
    fun conflictWithInstalledPluginFails() {
        val conflicting = ui(deps = emptyList()).copy(
            conflicts = listOf(TestFixtures.dep(id = "com.example.legacy")),
        )
        val installed = InstalledRecord(
            id = PluginId("com.example.legacy"),
            version = "1.0.0",
            type = PluginType.DEX,
        )
        val result = resolve(
            listOf(TestFixtures.candidate(conflicting)),
            installed = listOf(installed),
        )
        assertEquals(listOf(ResolutionErrorCode.CONFLICT), TestFixtures.failureCodes(result))
    }

    @Test
    fun replacesIsRejectedInP1() {
        val replacement = ui(deps = emptyList()).copy(
            replaces = setOf(PluginId("com.example.ui.score.old")),
        )
        val installed = InstalledRecord(
            id = PluginId("com.example.ui.score.old"),
            version = "0.9.0",
            type = PluginType.UI,
        )
        val result = resolve(
            listOf(TestFixtures.candidate(replacement)),
            installed = listOf(installed),
        )
        assertEquals(listOf(ResolutionErrorCode.CONFLICT), TestFixtures.failureCodes(result))
    }

    @Test
    fun installedSatisfyingProviderIsPreferredOverNewerCandidate() {
        val newer = core(version = "0.4.0")
        val installed = InstalledRecord(
            id = coreId,
            version = "0.3.5",
            type = PluginType.DEX,
            provides = setOf(CapabilityId("hita.core.eas")),
            enabled = true,
        )
        val plan = TestFixtures.success(
            resolve(
                listOf(TestFixtures.candidate(core()), TestFixtures.candidate(newer), TestFixtures.candidate(ui())),
                installed = listOf(installed),
            ),
        )
        assertEquals(listOf(uiId), plan.nodes.map { it.manifest.id })
        assertEquals(coreId, plan.providerOf[CapabilityId("hita.core.eas")])
        assertTrue(plan.satisfiedByInstalled.containsKey(coreId))
    }

    @Test
    fun disabledRequiredProviderIsScheduledForEnable() {
        val installed = InstalledRecord(
            id = coreId,
            version = "0.3.5",
            type = PluginType.DEX,
            provides = setOf(CapabilityId("hita.core.eas")),
            enabled = false,
        )
        val plan = TestFixtures.success(
            resolve(
                listOf(TestFixtures.candidate(core()), TestFixtures.candidate(ui())),
                installed = listOf(installed),
            ),
        )
        assertEquals(listOf(coreId), plan.enableAfterInstall)
        assertEquals(listOf(uiId), plan.nodes.map { it.manifest.id })
    }

    @Test
    fun hostApiTooLowFails() {
        val result = resolve(
            listOf(TestFixtures.candidate(core(requiresApi = 16)), TestFixtures.candidate(ui())),
            host = TestFixtures.host(api = 15),
        )
        assertTrue(TestFixtures.failureCodes(result).contains(ResolutionErrorCode.HOST_API_TOO_LOW))
    }

    @Test
    fun abiMismatchFails() {
        val result = resolve(
            listOf(
                TestFixtures.candidate(core(apiAbi = "old-abi")),
                TestFixtures.candidate(ui()),
            ),
            host = TestFixtures.host(apiAbi = "new-abi"),
        )
        assertTrue(TestFixtures.failureCodes(result).contains(ResolutionErrorCode.ABI_MISMATCH))
    }

    @Test
    fun maxHostApiTooHighFails() {
        val capped = core().copy(maxHostApi = 14)
        val result = resolve(
            listOf(TestFixtures.candidate(capped), TestFixtures.candidate(ui())),
            host = TestFixtures.host(api = 15),
        )
        assertTrue(TestFixtures.failureCodes(result).contains(ResolutionErrorCode.HOST_API_TOO_HIGH))
    }

    @Test
    fun composerMismatchFails() {
        val uiManifest = ui().copy(composeVersion = "1.6.8")
        val result = resolve(
            listOf(TestFixtures.candidate(core()), TestFixtures.candidate(uiManifest)),
            host = TestFixtures.host(composeRuntime = "1.9.4"),
        )
        assertTrue(TestFixtures.failureCodes(result).contains(ResolutionErrorCode.COMPOSE_MISMATCH))
    }

    @Test
    fun lowerCompatibleVersionIsChosen() {
        val tooNew = core(version = "0.4.0", requiresApi = 16)
        val plan = TestFixtures.success(
            resolve(
                listOf(
                    TestFixtures.candidate(core(version = "0.3.5")),
                    TestFixtures.candidate(tooNew),
                    TestFixtures.candidate(ui()),
                ),
                host = TestFixtures.host(api = 15),
            ),
        )
        val coreNode = plan.nodes.first { it.manifest.id == coreId }
        assertEquals("0.3.5", coreNode.manifest.version)
    }

    @Test
    fun twoEnabledInstalledProvidersAreAmbiguous() {
        val a = InstalledRecord(
            id = PluginId("com.example.eas.a"),
            version = "0.3.0",
            type = PluginType.DEX,
            provides = setOf(CapabilityId("hita.core.eas")),
        )
        val b = InstalledRecord(
            id = PluginId("com.example.eas.b"),
            version = "0.3.1",
            type = PluginType.DEX,
            provides = setOf(CapabilityId("hita.core.eas")),
        )
        val result = resolve(
            listOf(TestFixtures.candidate(ui())),
            installed = listOf(a, b),
        )
        assertEquals(
            listOf(ResolutionErrorCode.AMBIGUOUS_PROVIDER),
            TestFixtures.failureCodes(result),
        )
    }

    @Test
    fun pinnedVersionWins() {
        val plan = TestFixtures.success(
            resolve(
                listOf(
                    TestFixtures.candidate(core(version = "0.3.5")),
                    TestFixtures.candidate(core(version = "0.3.9")),
                    TestFixtures.candidate(ui()),
                ),
                policy = ResolutionPolicy(pinned = mapOf(coreId to "0.3.5")),
            ),
        )
        assertEquals("0.3.5", plan.nodes[0].manifest.version)
    }

    @Test
    fun excludedByKillSwitchFails() {
        val result = resolve(
            listOf(TestFixtures.candidate(core()), TestFixtures.candidate(ui())),
            policy = ResolutionPolicy(excluded = setOf(coreId)),
        )
        assertTrue(TestFixtures.failureCodes(result).contains(ResolutionErrorCode.EXCLUDED_BY_SAFETY))
    }

    @Test
    fun diamondDependencyOrdersProviderFirst() {
        val c = TestFixtures.manifest(id = "com.example.c", version = "1.0.0")
        val a = TestFixtures.manifest(id = "com.example.a", version = "1.0.0")
            .copy(dependencies = listOf(TestFixtures.dep(id = "com.example.c")))
        val b = TestFixtures.manifest(id = "com.example.b", version = "1.0.0")
            .copy(dependencies = listOf(TestFixtures.dep(id = "com.example.c")))
        val root = TestFixtures.manifest(id = "com.example.root", version = "1.0.0")
            .copy(
                dependencies = listOf(
                    TestFixtures.dep(id = "com.example.a"),
                    TestFixtures.dep(id = "com.example.b"),
                ),
            )
        val plan = TestFixtures.success(
            resolve(
                listOf(a, b, c, root).map { TestFixtures.candidate(it) },
                roots = listOf(RootRequest(PluginId("com.example.root"))),
            ),
        )
        val ids = plan.nodes.map { it.manifest.id.value }
        assertTrue(ids.indexOf("com.example.c") < ids.indexOf("com.example.a"))
        assertTrue(ids.indexOf("com.example.c") < ids.indexOf("com.example.b"))
        assertEquals("com.example.root", ids.last())
    }

    @Test
    fun resolutionIsDeterministicAcrossInputOrder() {
        val candidates = listOf(
            TestFixtures.candidate(core(version = "0.3.5")),
            TestFixtures.candidate(core(version = "0.3.6")),
            TestFixtures.candidate(ui()),
            TestFixtures.candidate(
                TestFixtures.manifest(
                    id = "com.example.core.timetable",
                    version = "0.2.0",
                    provides = setOf("hita.core.timetable"),
                ),
            ),
        )
        val uiWithTimetable = ui().copy(
            dependencies = ui().dependencies + TestFixtures.dep(
                capability = "hita.core.timetable",
                range = "^0.2.0",
                optional = true,
            ),
        )
        val baseline = TestFixtures.success(
            resolve(candidates + TestFixtures.candidate(uiWithTimetable)),
        )
        repeat(100) {
            val shuffled = (candidates + TestFixtures.candidate(uiWithTimetable)).shuffled()
            val plan = TestFixtures.success(resolve(shuffled))
            assertEquals(baseline.deterministicKey(), plan.deterministicKey())
        }
    }

    @Test
    fun ambiguousArtifactIsRejected() {
        val first = TestFixtures.candidate(ui(), sha = TestFixtures.sha("a"))
        val second = TestFixtures.candidate(ui(), sha = TestFixtures.sha("b"))
        val result = resolve(listOf(first, second))
        assertEquals(
            listOf(ResolutionErrorCode.AMBIGUOUS_ARTIFACT),
            TestFixtures.failureCodes(result),
        )
    }

    @Test
    fun sameVersionSameShaIsDeduplicated() {
        val plan = TestFixtures.success(
            resolve(
                listOf(
                    TestFixtures.candidate(ui(), sha = TestFixtures.sha("a")),
                    TestFixtures.candidate(ui(), sha = TestFixtures.sha("a")),
                    TestFixtures.candidate(core()),
                ),
            ),
        )
        assertEquals(2, plan.nodes.size)
    }

    @Test
    fun legacyVersionOnlySatisfiesAnyRange() {
        val legacyCore = InstalledRecord(
            id = coreId,
            version = "unknown",
            type = PluginType.DEX,
            provides = setOf(CapabilityId("hita.core.eas")),
            legacy = true,
        )
        val result = resolve(
            listOf(TestFixtures.candidate(ui())),
            installed = listOf(legacyCore),
        )
        assertFalse(TestFixtures.failureCodes(result).isEmpty())
    }
}
