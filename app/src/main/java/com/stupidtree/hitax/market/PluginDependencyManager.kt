package com.stupidtree.hitax.market

import android.content.Context
import com.stupidtree.hita.kernel.PluginHost
import com.stupidtree.hita.resolver.CandidateIndex
import com.stupidtree.hita.resolver.CapabilityCatalog
import com.stupidtree.hita.resolver.CapabilityServiceVerifier
import com.stupidtree.hita.resolver.DependencyInstallExecutor
import com.stupidtree.hita.resolver.DependencyResolver
import com.stupidtree.hita.resolver.InstallExecutionOutcome
import com.stupidtree.hita.resolver.InstallRequest
import com.stupidtree.hita.resolver.PluginArtifactInstaller
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import com.stupidtree.hita.resolver.ResolutionError
import com.stupidtree.hita.resolver.ResolutionErrorCode
import com.stupidtree.hita.resolver.ResolutionPlan
import com.stupidtree.hita.resolver.ResolutionPolicy
import com.stupidtree.hita.resolver.ResolutionResult
import com.stupidtree.hita.resolver.ResolvedNode
import com.stupidtree.hita.resolver.RootRequest
import com.stupidtree.hita.resolver.SingleFlight
import com.stupidtree.hitax.uiplugin.InstalledUiPlugin
import com.stupidtree.hitax.uiplugin.UiPluginManager
import java.io.File

/**
 * 单插件安装的依赖编排（P1）。
 *
 * 职责：
 * 1. 把市场索引与已安装状态交给 [DependencyResolver] 解析 required 闭包；
 * 2. 未验证 dex 节点必须由调用方传入 `confirmed`（单插件根由 UI 的信任确认覆盖，
 *    required 依赖需要单独确认）；
 * 3. 按拓扑序调用现有 [PluginInstaller] / [UiPluginManager]；optional 默认不装；
 * 4. 单飞：同一时刻一个事务，第二个请求返回 `BUSY`；
 * 5. 失败时由 [DependencyInstallExecutor] 逆序卸载本次新增的依赖（P1 简单回滚）。
 *
 * 不实现：lockfile、崩溃恢复、preset 批量事务、卸载级联（P2/P3）。
 */
class PluginDependencyManager(
    private val context: Context,
    private val installer: PluginInstaller,
    private val host: PluginHost,
    private val uiManager: UiPluginManager,
    private val trustStore: PluginTrustStore,
    private val catalog: PluginCatalogRepository = PluginCatalogRepository(),
    private val gate: SingleFlight = SingleFlight(),
) {

    data class Job(
        val rootId: String,
        val rootVersion: String,
        val type: PluginType,
        val index: MarketIndex,
        val indexBase: String?,
        val sourceUrl: String,
    )

    sealed interface Outcome {
        data class Success(
            val plan: ResolutionPlan,
            val installed: List<PluginId>,
        ) : Outcome

        data class Failure(
            val errors: List<ResolutionError>,
            val rolledBack: List<PluginId> = emptyList(),
        ) : Outcome

        /** 发现未验证的 required dex；调用方确认后带 `confirmed` 重试。 */
        data class ConfirmationRequired(
            val plan: ResolutionPlan,
            val unverified: List<PluginId>,
        ) : Outcome
    }

    fun install(
        job: Job,
        confirmed: Set<String> = emptySet(),
        onProgress: (String) -> Unit = {},
    ): Outcome {
        if (!gate.tryEnter()) return Outcome.Failure(listOf(busy()))
        return try {
            when (val prepared = resolve(job)) {
                is Prepared.Rejected -> Outcome.Failure(prepared.errors)
                is Prepared.Ready -> execute(prepared.snapshot, job, confirmed, onProgress)
            }
        } catch (t: Throwable) {
            Outcome.Failure(
                listOf(
                    ResolutionError(
                        ResolutionErrorCode.INTERNAL,
                        PluginId(job.rootId),
                        detail = t.message ?: t.javaClass.simpleName,
                    ),
                ),
            )
        } finally {
            gate.exit()
        }
    }

    private fun execute(
        prepared: ResolvedSnapshot,
        job: Job,
        confirmed: Set<String>,
        onProgress: (String) -> Unit,
    ): Outcome {
        val plan = prepared.plan
        val catalogSnapshot = prepared.snapshot
        val unverified = plan.unverifiedDexNodes(trustedIds(plan))
        val pending = unverified.filter { it.value !in confirmed }
        if (pending.isNotEmpty()) {
            return Outcome.ConfirmationRequired(plan, pending)
        }

        val total = plan.nodes.size
        val adapter = object : PluginArtifactInstaller {
            override fun install(node: ResolvedNode): Boolean {
                onProgress("正在安装依赖 ${plan.nodes.indexOf(node) + 1}/$total：${node.manifest.name}…")
                val entry = catalogSnapshot.entryFor(node.manifest.id, node.manifest.version)
                    ?: error("索引中缺少 ${node.manifest.id.value}@${node.manifest.version}")
                return when (node.manifest.type) {
                    PluginType.DEX -> {
                        val dex = entry.dex ?: error("索引条目类型不符：${node.manifest.id.value}")
                        installer.install(dex, job.indexBase)
                        MarketSources.recordInstall(context, dex.id, job.sourceUrl)
                        true
                    }
                    PluginType.UI -> {
                        val ui = entry.ui ?: error("索引条目类型不符：${node.manifest.id.value}")
                        installUi(ui, job.indexBase, job.sourceUrl)
                        true
                    }
                    else -> error("不支持自动安装的类型：${node.manifest.type}")
                }
            }

            override fun uninstall(id: PluginId) {
                if (installer.installed().any { it.id == id.value }) {
                    installer.uninstall(id.value)
                }
                if (uiManager.installed().any { it.id == id.value }) {
                    uiManager.uninstall(id.value)
                }
            }

            override fun enable(id: PluginId) {
                if (installer.installed().any { it.id == id.value }) {
                    installer.setEnabled(id.value, true)
                }
                if (uiManager.installed().any { it.id == id.value }) {
                    uiManager.setEnabled(id.value, true)
                }
            }
        }

        val verifier = CapabilityServiceVerifier(
            catalog = CapabilityCatalog.DEFAULT,
            hasService = host::hasService,
        )
        return when (val result = DependencyInstallExecutor(adapter, verifier).execute(plan)) {
            is InstallExecutionOutcome.Success -> Outcome.Success(plan, result.installed)
            is InstallExecutionOutcome.Failure -> Outcome.Failure(
                errors = listOf(result.cause) + result.rollbackFailures,
                rolledBack = result.rolledBack,
            )
        }
    }

    private fun installUi(entry: UiMarketPlugin, indexBase: String?, sourceUrl: String) {
        require(PLUGIN_ID.matches(entry.id)) { "非法的插件 id：${entry.id}" }
        require(entry.sha256.matches(SHA256)) { "索引缺少有效的 sha256，拒绝安装" }
        val staging = File(File(context.filesDir, "ui-dependency-staging"), entry.id)
        staging.deleteRecursively()
        check(staging.mkdirs()) { "无法创建依赖下载目录" }
        val file = File(staging, "plugin.apk")
        try {
            PluginFetch.download(entry.url, indexBase, file)
            val actual = uiManager.sha256Of(file)
            require(actual.equals(entry.sha256, ignoreCase = true)) {
                "sha256 校验失败：期望 ${entry.sha256}，实际 $actual"
            }
            uiManager.installFile(file, entry.sha256)
            MarketSources.recordInstall(context, entry.id, sourceUrl)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun resolve(job: Job): Prepared {
        val dexInstalled = installer.installed()
        val uiInstalled: List<InstalledUiPlugin> = uiManager.installed()
        val snapshot = catalog.snapshot(
            index = job.index,
            sourceUrl = job.sourceUrl,
            dexInstalled = dexInstalled,
            uiInstalled = uiInstalled,
            dexEnabled = dexInstalled.filter { installer.isEnabled(it.id) }.map { it.id }.toSet(),
            uiEnabled = uiInstalled.filter { it.enabled }.map { it.id }.toSet(),
        )
        val host = PluginCatalogRepository.hostProfile()
        val candidateIndex = CandidateIndex.build(snapshot.candidates(), snapshot.installed, host)
        val rootId = PluginId(job.rootId)
        val policy = ResolutionPolicy(
            installOptional = false,
            allowReplace = false,
            excluded = killSwitchedIds(),
            pinned = mapOf(rootId to job.rootVersion),
        )
        val request = InstallRequest(listOf(RootRequest(rootId)), policy)
        return when (val result = DependencyResolver().resolve(candidateIndex, request)) {
            is ResolutionResult.Failure -> {
                val needsDiagnostics = result.errors.any {
                    it.code == ResolutionErrorCode.UNKNOWN_PLUGIN ||
                        it.code == ResolutionErrorCode.NO_SATISFYING_VERSION ||
                        it.code == ResolutionErrorCode.MISSING_CAPABILITY
                }
                Prepared.Rejected(
                    if (needsDiagnostics) {
                        (result.errors + snapshot.errors).distinctBy { it.message() }
                    } else {
                        result.errors
                    },
                )
            }
            is ResolutionResult.Success -> {
                val root = result.plan.nodes.firstOrNull { it.manifest.id == rootId }
                    ?: return Prepared.Rejected(
                        listOf(
                            ResolutionError(
                                ResolutionErrorCode.INVALID_MANIFEST,
                                rootId,
                                detail = "解析计划不包含根插件",
                            ),
                        ),
                    )
                if (root.manifest.type != job.type) {
                    return Prepared.Rejected(
                        listOf(
                            ResolutionError(
                                ResolutionErrorCode.INVALID_MANIFEST,
                                rootId,
                                detail = "索引类型 ${job.type} 与解析类型 ${root.manifest.type} 不一致",
                            ),
                        ),
                    )
                }
                Prepared.Ready(ResolvedSnapshot(snapshot, result.plan))
            }
        }
    }

    private fun trustedIds(plan: ResolutionPlan): Set<PluginId> = plan.nodes
        .filter { trustStore.isVerified(it.manifest.id.value) }
        .map { it.manifest.id }
        .toSet()

    private fun killSwitchedIds(): Set<PluginId> = CompositionStore.killSwitches(context)
        .mapNotNull { target ->
            when (target.kind) {
                CompositionKind.DEX, CompositionKind.UI -> PluginId(target.id)
                else -> null
            }
        }
        .toSet()

    private fun busy(): ResolutionError = ResolutionError(
        ResolutionErrorCode.BUSY,
        detail = "另一个安装正在进行",
        hint = "等待当前安装结束后重试",
    )

    private sealed interface Prepared {
        data class Ready(val snapshot: ResolvedSnapshot) : Prepared
        data class Rejected(val errors: List<ResolutionError>) : Prepared
    }

    private data class ResolvedSnapshot(
        val snapshot: PluginCatalogRepository.Snapshot,
        val plan: ResolutionPlan,
    )

    companion object {
        private val SHA256 = Regex("^[a-fA-F0-9]{64}$")
        private val PLUGIN_ID = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$")
    }
}
