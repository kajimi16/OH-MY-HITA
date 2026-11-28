package com.stupidtree.hita.resolver

/** 一个待安装节点在本次请求中的角色。 */
enum class InstallReason { ROOT, REQUIRED, OPTIONAL }

/**
 * 实际需要落盘的节点。provider 在前，root 在最后（依赖它的节点已就绪）。
 *
 * [runtimeServices] = 旧 `requires` 服务 ∪ required capability 展开的服务；
 * optional 依赖的服务不进入该集合，避免宿主无限等待。
 */
data class ResolvedNode(
    val manifest: PluginManifestV2,
    val artifact: Artifact,
    val reason: InstallReason,
    val runtimeServices: Set<String> = emptySet(),
)

/**
 * 解析结果。
 *
 * - [nodes] 只包含需要安装/升级的节点；已满足的 provider 不重复安装。
 * - [providerOf] 覆盖已安装与本次计划中的 provider。
 * - [enableAfterInstall] 是已安装但停用的 required provider；安装成功后自动启用。
 * - [satisfiedByInstalled] 是本次被复用的已安装插件。
 */
data class ResolutionPlan(
    val nodes: List<ResolvedNode>,
    val providerOf: Map<CapabilityId, PluginId>,
    val enableAfterInstall: List<PluginId> = emptyList(),
    val satisfiedByInstalled: Map<PluginId, InstalledRecord> = emptyMap(),
    val warnings: List<ResolutionWarning> = emptyList(),
) {
    /** 未验证且需要用户确认的 dex 节点。 */
    fun unverifiedDexNodes(trusted: Set<PluginId>): List<PluginId> =
        nodes.mapNotNull { node ->
            node.manifest.id.takeIf {
                node.manifest.type == PluginType.DEX && it !in trusted
            }
        }

    /** 确定性签名：用于测试同一输入得到逐字节相同的结果。 */
    fun deterministicKey(): String = buildString {
        nodes.forEach { node ->
            append(node.reason.name).append(':')
            append(node.manifest.id.value).append('@').append(node.manifest.version).append('|')
            append(node.runtimeServices.sorted().joinToString(",")).append(';')
        }
        append("providers=")
        providerOf.entries.sortedBy { it.key.value }.forEach { (cap, id) ->
            append(cap.value).append('=').append(id.value).append(';')
        }
        append("enable=").append(enableAfterInstall.map { it.value }.sorted().joinToString(","))
    }
}

sealed interface ResolutionResult {
    data class Success(val plan: ResolutionPlan) : ResolutionResult
    data class Failure(val errors: List<ResolutionError>) : ResolutionResult
}
