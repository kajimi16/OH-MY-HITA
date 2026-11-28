package com.stupidtree.hita.resolver

import java.util.concurrent.atomic.AtomicBoolean

/**
 * 执行器与设备交互的窄接口。实现由 Android 侧提供（PluginInstaller / UiPluginManager），
 * 纯 JVM 测试用内存实现。
 */
interface PluginArtifactInstaller {
    /**
     * 安装一个节点。
     *
     * @return true 表示本次调用改变了设备状态（新增或升级），回滚时需要撤销。
     *   幂等跳过返回 false。
     */
    fun install(node: ResolvedNode): Boolean

    /** 撤销一次 [install] 带来的变更。 */
    fun uninstall(id: PluginId)

    /** 启用一个已安装插件；用于 required provider 原本停用的场景。 */
    fun enable(id: PluginId) {}
}

/**
 * 安装后校验：清单声明的 capability 是否真的注册了运行时服务。
 *
 * 只返回必需服务的缺失项；`hita.ui.*` 路由 token 不映射服务，不参与校验。
 */
fun interface RuntimeServiceVerifier {
    fun missingServices(node: ResolvedNode): List<String>
}

/**
 * 用 [CapabilityCatalog] 把 capability 展开成必需服务，再查宿主服务表。
 *
 * 契约：只为 `manifest.provides` 中非 `hita.ui.*` 的 capability 校验；
 * 返回去重、排序后的缺失服务名，空集表示通过。纯函数，不读时间/环境。
 */
class CapabilityServiceVerifier(
    private val catalog: CapabilityCatalog = CapabilityCatalog.DEFAULT,
    private val hasService: (String) -> Boolean,
) : RuntimeServiceVerifier {

    override fun missingServices(node: ResolvedNode): List<String> =
        node.manifest.provides
            .asSequence()
            .filterNot { it.value.startsWith("hita.ui.") }
            .flatMap { catalog.servicesOf(it).asSequence() }
            .distinct()
            .filterNot { hasService(it) }
            .sorted()
            .toList()
}

sealed interface InstallExecutionOutcome {
    data class Success(val installed: List<PluginId>) : InstallExecutionOutcome

    data class Failure(
        val cause: ResolutionError,
        val rolledBack: List<PluginId> = emptyList(),
        val rollbackFailures: List<ResolutionError> = emptyList(),
    ) : InstallExecutionOutcome
}

/**
 * 按计划顺序安装，失败时逆序卸载本次新增的节点（P1 的简单回滚）。
 *
 * 契约：
 * - 前置：plan 已通过 [DependencyResolver] 产生；nodes 是拓扑序。
 * - 后置（成功）：所有 nodes 安装成功，enableAfterInstall 已启用。
 * - 后置（失败）：本次由 [PluginArtifactInstaller.install] 返回 true 的节点已尝试卸载；
 *   不触碰安装前就存在的插件（P2 才做跨插件快照）。
 * - 不变式：不调用 purgeData；不删除内容缓存（P2）。
 * - 每个节点安装后调用 [RuntimeServiceVerifier] 校验声明的 capability 是否真的有运行时服务；
 *   PluginHost 的 declaredProvideMismatch 日志仍保留为诊断，这里的门禁是设备级事实检查，
 *   不依赖清单自述。
 * - 违约：回滚失败逐项记录在 [InstallExecutionOutcome.Failure.rollbackFailures]，不掩盖原始错误。
 */
class DependencyInstallExecutor(
    private val installer: PluginArtifactInstaller,
    private val verifier: RuntimeServiceVerifier,
) {

    fun execute(plan: ResolutionPlan): InstallExecutionOutcome {
        // 先启用已安装但停用的 required provider：失败时尚未改动任何文件。
        for (id in plan.enableAfterInstall) {
            val error = runCatching { installer.enable(id) }.exceptionOrNull()
            if (error != null) {
                return InstallExecutionOutcome.Failure(
                    ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        id,
                        detail = "启用依赖失败：${error.message ?: error.javaClass.simpleName}",
                    ),
                )
            }
        }

        val installed = mutableListOf<PluginId>()
        for (node in plan.nodes) {
            val changed = try {
                installer.install(node)
            } catch (t: Throwable) {
                return rollback(
                    installed,
                    ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        node.manifest.id,
                        detail = t.message ?: t.javaClass.simpleName,
                    ),
                )
            }
            if (changed) installed += node.manifest.id
            val missing = try {
                verifier.missingServices(node)
            } catch (t: Throwable) {
                return rollback(
                    installed,
                    ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        node.manifest.id,
                        detail = "运行时服务校验失败：${t.message ?: t.javaClass.simpleName}",
                    ),
                )
            }
            if (missing.isNotEmpty()) {
                return rollback(
                    installed,
                    ResolutionError(
                        ResolutionErrorCode.INSTALL_FAILED,
                        node.manifest.id,
                        requirement = node.manifest.provides
                            .filterNot { it.value.startsWith("hita.ui.") }
                            .joinToString(",") { it.value },
                        detail = "manifest 声明提供 capability，但宿主缺少运行时服务：" +
                            missing.joinToString("、"),
                        hint = "检查插件是否真正注册了对应 ServiceKey",
                    ),
                )
            }
        }
        return InstallExecutionOutcome.Success(installed)
    }

    private fun rollback(
        installed: List<PluginId>,
        cause: ResolutionError,
    ): InstallExecutionOutcome.Failure {
        val rolledBack = mutableListOf<PluginId>()
        val failures = mutableListOf<ResolutionError>()
        installed.asReversed().forEach { id ->
            val error = runCatching { installer.uninstall(id) }.exceptionOrNull()
            if (error == null) {
                rolledBack += id
            } else {
                failures += ResolutionError(
                    ResolutionErrorCode.RECOVERY_REQUIRED,
                    id,
                    detail = "回滚失败：${error.message ?: error.javaClass.simpleName}",
                )
            }
        }
        return InstallExecutionOutcome.Failure(
            cause = cause.copy(
                code = ResolutionErrorCode.ROLLED_BACK,
                detail = cause.code.name + ": " + cause.detail.orEmpty(),
            ),
            rolledBack = rolledBack,
            rollbackFailures = failures,
        )
    }
}

/**
 * 进程内单飞门：同一时刻只允许一个安装事务；第二个请求立即得到 `BUSY`，不排队。
 */
class SingleFlight {
    private val held = AtomicBoolean(false)

    val busy: Boolean get() = held.get()

    fun tryEnter(): Boolean = held.compareAndSet(false, true)

    fun exit() {
        held.set(false)
    }
}
