package com.stupidtree.hitax.market

import android.content.Context
import com.stupidtree.hita.kernel.PluginHost
import com.stupidtree.hita.resolver.BeforePluginSnapshot
import com.stupidtree.hita.resolver.CandidateIndex
import com.stupidtree.hita.resolver.CapabilityCatalog
import com.stupidtree.hita.resolver.CapabilityServiceVerifier
import com.stupidtree.hita.resolver.DependencyResolver
import com.stupidtree.hita.resolver.InstallExecutionOutcome
import com.stupidtree.hita.resolver.InstallRequest
import com.stupidtree.hita.resolver.LockedHost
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
 * 插件安装的依赖编排与事务落盘（P1 + P2）。
 *
 * 职责：
 * 1. 把市场索引与已安装状态交给 [DependencyResolver] 解析 required 闭包；
 * 2. 未验证 dex 节点必须由调用方传入 `confirmed`；
 * 3. 通过 [InstallTransaction] 写 `transaction.json`、保存旧快照、按拓扑序安装，
 *    校验通过后再原子提交 `lock.json` 与 `.bak`；
 * 4. 单飞：同一时刻一个事务，第二个请求返回 `BUSY`；
 * 5. 失败时按事务日志逆序回滚并还原覆盖前的旧版本与启用状态；
 * 6. 支持通过 [installBatch] 把多个根插件（如整合包）放进同一笔原子事务。
 */
class PluginDependencyManager(
    private val context: Context,
    private val installer: PluginInstaller,
    private val host: PluginHost,
    private val uiManager: UiPluginManager,
    private val trustStore: PluginTrustStore,
    private val catalog: PluginCatalogRepository = PluginCatalogRepository(),
    private val gate: SingleFlight = SingleFlight(),
    private val stateDir: File = File(context.filesDir, "plugin-state"),
    private val lockfileStore: LockfileStore = LockfileStore(stateDir),
) {

    data class Job(
        val rootId: String,
        val rootVersion: String,
        val type: PluginType,
        val index: MarketIndex,
        val indexBase: String?,
        val sourceUrl: String,
        /** 多源聚合时传入全部已启用源；为空时退回单源 `index`。 */
        val sources: List<PluginCatalogRepository.IndexedSource>? = null,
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
    ): Outcome = installBatch(listOf(job), confirmed, onProgress)

    /**
     * 在单笔原子事务内解析并安装多个根插件（例如整合包或批量更新）。
     */
    fun installBatch(
        jobs: List<Job>,
        confirmed: Set<String> = emptySet(),
        onProgress: (String) -> Unit = {},
    ): Outcome {
        if (jobs.isEmpty()) {
            return Outcome.Failure(
                listOf(
                    ResolutionError(
                        ResolutionErrorCode.INVALID_MANIFEST,
                        detail = "安装请求为空",
                    ),
                ),
            )
        }
        if (!gate.tryEnter()) return Outcome.Failure(listOf(busy()))
        return try {
            when (val prepared = resolveBatch(jobs)) {
                is Prepared.Rejected -> Outcome.Failure(prepared.errors)
                is Prepared.Ready -> execute(prepared.snapshot, jobs.first(), confirmed, onProgress)
            }
        } catch (t: Throwable) {
            Outcome.Failure(
                listOf(
                    ResolutionError(
                        ResolutionErrorCode.INTERNAL,
                        PluginId(jobs.first().rootId),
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
        primaryJob: Job,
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
        val ops = object : TransactionTargetOps {
            override fun captureBefore(node: ResolvedNode, txnDir: File): BeforePluginSnapshot =
                when (node.manifest.type) {
                    PluginType.DEX -> installer.captureBefore(node.manifest.id.value, txnDir)
                    PluginType.UI -> uiManager.captureBefore(node.manifest.id.value, txnDir)
                    else -> BeforePluginSnapshot(
                        id = node.manifest.id,
                        type = node.manifest.type,
                        existed = false,
                        wasEnabled = false,
                    )
                }

            override fun installNode(node: ResolvedNode): Boolean {
                onProgress("正在安装依赖 ${plan.nodes.indexOf(node) + 1}/$total：${node.manifest.name}…")
                val entry = catalogSnapshot.entryFor(node.manifest.id, node.manifest.version)
                    ?: error("索引中缺少 ${node.manifest.id.value}@${node.manifest.version}")
                return when (node.manifest.type) {
                    PluginType.DEX -> {
                        val dex = entry.dex ?: error("索引条目类型不符：${node.manifest.id.value}")
                        val nodeBase = entry.indexBase ?: primaryJob.indexBase
                        val nodeSource = entry.sourceUrl ?: primaryJob.sourceUrl
                        installer.install(dex, nodeBase)
                        MarketSources.recordInstall(context, dex.id, nodeSource)
                        true
                    }
                    PluginType.UI -> {
                        val ui = entry.ui ?: error("索引条目类型不符：${node.manifest.id.value}")
                        val nodeBase = entry.indexBase ?: primaryJob.indexBase
                        val nodeSource = entry.sourceUrl ?: primaryJob.sourceUrl
                        installUi(ui, nodeBase, nodeSource)
                        true
                    }
                    else -> error("不支持自动安装的类型：${node.manifest.type}")
                }
            }

            override fun enableNode(id: PluginId) {
                if (installer.installed().any { it.id == id.value }) {
                    installer.setEnabled(id.value, true)
                }
                if (uiManager.installed().any { it.id == id.value }) {
                    uiManager.setEnabled(id.value, true)
                }
            }

            override fun disableNode(id: PluginId) {
                if (installer.installed().any { it.id == id.value }) {
                    installer.setEnabled(id.value, false)
                }
                if (uiManager.installed().any { it.id == id.value }) {
                    uiManager.setEnabled(id.value, false)
                }
            }

            override fun restoreBefore(before: BeforePluginSnapshot, txnDir: File) {
                when (before.type) {
                    PluginType.DEX -> installer.restoreFromBefore(before, txnDir)
                    PluginType.UI -> uiManager.restoreFromBefore(before, txnDir)
                    else -> Unit
                }
            }
        }

        val verifier = CapabilityServiceVerifier(
            catalog = CapabilityCatalog.DEFAULT,
            hasService = host::hasService,
        )
        val hostProfile = PluginCatalogRepository.hostProfile()
        val lockedHost = LockedHost(api = hostProfile.api, apiAbi = hostProfile.apiAbi)
        val transaction = InstallTransaction(
            stateDir = stateDir,
            lockfileStore = lockfileStore,
            ops = ops,
            verifier = verifier,
        )
        return when (val result = transaction.execute(plan, lockedHost, primaryJob.sourceUrl)) {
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

    private fun resolveBatch(jobs: List<Job>): Prepared {
        val primary = jobs.first()
        val dexInstalled = installer.installed()
        val uiInstalled: List<InstalledUiPlugin> = uiManager.installed()
        val snapshot = if (!primary.sources.isNullOrEmpty()) {
            catalog.snapshot(
                sources = primary.sources,
                dexInstalled = dexInstalled,
                uiInstalled = uiInstalled,
                dexEnabled = dexInstalled.filter { installer.isEnabled(it.id) }.map { it.id }.toSet(),
                uiEnabled = uiInstalled.filter { it.enabled }.map { it.id }.toSet(),
            )
        } else {
            catalog.snapshot(
                index = primary.index,
                sourceUrl = primary.sourceUrl,
                dexInstalled = dexInstalled,
                uiInstalled = uiInstalled,
                dexEnabled = dexInstalled.filter { installer.isEnabled(it.id) }.map { it.id }.toSet(),
                uiEnabled = uiInstalled.filter { it.enabled }.map { it.id }.toSet(),
            )
        }
        val hostProfile = PluginCatalogRepository.hostProfile()
        val candidateIndex = CandidateIndex.build(snapshot.candidates(), snapshot.installed, hostProfile)
        val pinned = jobs.associate { PluginId(it.rootId) to it.rootVersion }
        val policy = ResolutionPolicy(
            installOptional = false,
            allowReplace = false,
            excluded = killSwitchedIds(),
            pinned = pinned,
        )
        val roots = jobs.map { RootRequest(PluginId(it.rootId)) }
        val request = InstallRequest(roots, policy)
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
                for (job in jobs) {
                    val rootId = PluginId(job.rootId)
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
