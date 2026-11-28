package com.stupidtree.hita.resolver

import java.util.TreeSet

/**
 * 依赖解析器：在候选图上求一个满足 required 闭包、冲突与宿主约束的安装计划。
 *
 * 契约：
 * - 前置：[InstallRequest.roots] 非空；[CandidateIndex] 的候选已通过 [ManifestCodec] 校验。
 * - 后置：[ResolutionPlan.nodes] 对 required 依赖闭合，顺序为拓扑序（provider 在前）。
 * - 不变式：纯函数；相同输入得到相同的 [ResolutionPlan.deterministicKey]；不读系统时间、
 *   环境变量或随机数；不修改传入对象。
 * - 违约：返回 [ResolutionResult.Failure]，不向 UI 抛异常。
 *
 * 算法：按 selector 字典序处理未满足约束，对候选做确定性 DFS；required 失败回溯，
 * optional 失败降级为 warning（P1 默认不安装 optional）。
 */
class DependencyResolver(
    private val catalog: CapabilityCatalog = CapabilityCatalog.DEFAULT,
) {

    fun resolve(index: CandidateIndex, request: InstallRequest): ResolutionResult {
        if (request.roots.isEmpty()) {
            return ResolutionResult.Failure(
                listOf(ResolutionError(ResolutionErrorCode.INTERNAL, detail = "安装请求没有根插件")),
            )
        }
        val initial = request.roots.map { root ->
            Constraint(
                spec = DependencySpec(id = root.id, range = root.range),
                reason = InstallReason.ROOT,
                origin = null,
                pinnedVersion = request.policy.pinned[root.id],
            )
        }
        return when (val search = expand(index, request, State(), initial)) {
            is Search.Failure -> ResolutionResult.Failure(distinct(search.errors))
            is Search.Success -> finalize(index, request, search.state)
        }
    }

    // ---- 搜索 ----

    private fun expand(
        index: CandidateIndex,
        request: InstallRequest,
        state: State,
        pending: List<Constraint>,
    ): Search {
        if (state.decisions > request.policy.maxDecisions) {
            return Search.Failure(
                listOf(
                    ResolutionError(
                        ResolutionErrorCode.TOO_COMPLEX,
                        detail = "解析决策超过 ${request.policy.maxDecisions} 次",
                    ),
                ),
            )
        }
        if (pending.isEmpty()) return Search.Success(state)
        val sorted = pending.sortedWith(
            compareBy<Constraint> { if (it.reason == InstallReason.OPTIONAL) 1 else 0 }
                .thenBy { it.spec.selectorKey }
                .thenBy { it.origin?.value ?: "" },
        )
        val constraint = sorted.first()
        val rest = sorted.drop(1)
        val spec = constraint.spec
        return if (spec.id != null) {
            satisfyPlugin(index, request, state, constraint, rest)
        } else {
            satisfyCapability(index, request, state, constraint, rest)
        }
    }

    private fun satisfyPlugin(
        index: CandidateIndex,
        request: InstallRequest,
        state: State,
        constraint: Constraint,
        rest: List<Constraint>,
    ): Search {
        val id = constraint.spec.id!!
        val selected = state.selected[id]
        if (selected != null) {
            return if (matches(selected.manifest.semVer, constraint.spec.range)) {
                expand(index, request, state, rest)
            } else {
                hardOrSoft(
                    state, constraint, rest, index, request,
                    ResolutionError(
                        ResolutionErrorCode.NO_SATISFYING_VERSION,
                        id,
                        requirement = constraint.spec.range.toString(),
                        available = listOf(selected.manifest.version),
                        detail = "已选择的版本不满足约束",
                    ),
                )
            }
        }

        val installed = index.installedRecord(id)
        if (!constraint.isRoot && installed != null &&
            !index.isExcluded(id, request.policy) &&
            index.installedSatisfies(installed, constraint.spec.range)
        ) {
            val newState = state.copy(
                installedUsed = state.installedUsed + (id to installed),
                enable = if (!installed.enabled && constraint.reason != InstallReason.OPTIONAL) {
                    state.enable + id
                } else {
                    state.enable
                },
            )
            return expand(index, request, newState, rest)
        }

        val pinned = constraint.pinnedVersion ?: request.policy.pinned[id]
        val candidates = index.candidatesFor(id, constraint.spec.range, pinned)
            .filter { !index.isExcluded(it.manifest.id, request.policy) }
            .filter { !it.yanked }
        if (candidates.isEmpty()) {
            return hardOrSoft(
                state, constraint, rest, index, request,
                diagnoseMissingPlugin(index, request, id, constraint, pinned),
            )
        }

        val errors = mutableListOf<ResolutionError>()
        for (candidate in candidates) {
            val failure = index.hostFailure(candidate)
            if (failure != null) {
                errors += ResolutionError(
                    failure,
                    id,
                    requirement = constraint.spec.range.toString(),
                    detail = "候选 ${candidate.manifest.version} 不兼容当前宿主",
                )
                continue
            }
            if (index.hasAmbiguousArtifact(id, candidate.manifest.version)) {
                errors += ResolutionError(
                    ResolutionErrorCode.AMBIGUOUS_ARTIFACT,
                    id,
                    requirement = constraint.spec.range.toString(),
                    detail = "同版本存在不同 sha256：${candidate.manifest.version}",
                )
                continue
            }
            if (constraint.isRoot && candidate.manifest.type == PluginType.APK) {
                errors += ResolutionError(
                    ResolutionErrorCode.UNSUPPORTED_TYPE,
                    id,
                    detail = "APK 插件不能被自动安装",
                )
                continue
            }
            val selectedState = selectCandidate(state, candidate, constraint.reason)
            if (selectedState is SelectResult.Rejected) {
                errors += selectedState.error
                continue
            }
            var next = (selectedState as SelectResult.Selected).state
            next = withVersionFallbackWarning(next, candidate, candidates)
            val childConstraints = childConstraints(candidate, request)
            when (val result = expand(index, request, next, rest + childConstraints)) {
                is Search.Success -> return result
                is Search.Failure -> errors += result.errors
            }
        }
        return if (constraint.reason == InstallReason.OPTIONAL) {
            expand(index, request, state.withWarning(constraint, errors.firstOrNull()), rest)
        } else {
            Search.Failure(distinct(if (errors.isEmpty()) listOf(
                ResolutionError(
                    ResolutionErrorCode.NO_SATISFYING_VERSION,
                    id,
                    requirement = constraint.spec.range.toString(),
                ),
            ) else errors))
        }
    }

    private fun satisfyCapability(
        index: CandidateIndex,
        request: InstallRequest,
        state: State,
        constraint: Constraint,
        rest: List<Constraint>,
    ): Search {
        val capability = constraint.spec.capability!!
        if (catalog.isHostCapability(capability, index.host.api)) {
            return expand(index, request, state, rest)
        }

        val mappedProvider = state.providerOf[capability]
        if (mappedProvider != null) {
            val version = versionOf(mappedProvider, state)
            val legacy = isLegacyProvider(mappedProvider, state)
            val satisfied = if (version == null || legacy) {
                constraint.spec.range.isAny()
            } else {
                constraint.spec.range.contains(version)
            }
            return if (satisfied) {
                expand(index, request, state, rest)
            } else {
                hardOrSoft(
                    state, constraint, rest, index, request,
                    ResolutionError(
                        ResolutionErrorCode.NO_SATISFYING_VERSION,
                        mappedProvider,
                        requirement = constraint.spec.range.toString(),
                        detail = "已选择的提供者版本不满足约束",
                    ),
                )
            }
        }

        val installedProviders = index.installedProviders(capability)
            .filter { !index.isExcluded(it.id, request.policy) }
        val enabledInstalled = installedProviders.filter { it.enabled }
        if (catalog.isExclusive(capability) && enabledInstalled.size > 1) {
            return Search.Failure(
                listOf(
                    ResolutionError(
                        ResolutionErrorCode.AMBIGUOUS_PROVIDER,
                        requirement = capability.value,
                        available = enabledInstalled.map { it.id.value },
                        detail = "多个已启用提供者同时存在",
                    ),
                ),
            )
        }
        val installedProvider = installedProviders.firstOrNull {
            (it.enabled || constraint.reason != InstallReason.OPTIONAL) &&
                index.installedSatisfies(it, constraint.spec.range)
        }
        if (installedProvider != null) {
            val newState = state.copy(
                installedUsed = state.installedUsed + (installedProvider.id to installedProvider),
                providerOf = state.providerOf + (capability to installedProvider.id),
                enable = if (!installedProvider.enabled &&
                    constraint.reason != InstallReason.OPTIONAL
                ) {
                    state.enable + installedProvider.id
                } else {
                    state.enable
                },
            )
            return expand(index, request, newState, rest)
        }

        val allProviders = index.providers(capability)
        val candidates = allProviders
            .filter { !index.isExcluded(it.manifest.id, request.policy) }
            .filter { candidate ->
                val semVer = candidate.manifest.semVer
                if (semVer == null) constraint.spec.range.isAny()
                else constraint.spec.range.contains(semVer)
            }
            .filter { candidate ->
                val pin = request.policy.pinned[candidate.manifest.id]
                pin == null || candidate.manifest.version == pin
            }
            .filter { !it.yanked }
        if (candidates.isEmpty()) {
            val error = when {
                allProviders.isEmpty() && installedProviders.isEmpty() &&
                    catalog.definition(capability) == null &&
                    !catalog.isRouteCapability(capability) -> ResolutionError(
                    ResolutionErrorCode.UNKNOWN_PLUGIN,
                    requirement = capability.value,
                    detail = "未知 capability",
                )
                allProviders.isEmpty() && installedProviders.isEmpty() ->
                    ResolutionError(
                        ResolutionErrorCode.MISSING_CAPABILITY,
                        requirement = capability.value,
                        hint = "安装提供者，或把该依赖改为 optional",
                    )
                allProviders.isNotEmpty() && allProviders.all {
                    index.isExcluded(it.manifest.id, request.policy)
                } -> ResolutionError(
                    ResolutionErrorCode.EXCLUDED_BY_SAFETY,
                    requirement = capability.value,
                    detail = "提供者被宿主安全开关排除",
                )
                else -> ResolutionError(
                    ResolutionErrorCode.NO_SATISFYING_VERSION,
                    requirement = constraint.spec.range.toString(),
                    available = allProviders.map { it.manifest.version },
                    detail = "没有提供者满足版本约束：${capability.value}",
                )
            }
            return hardOrSoft(state, constraint, rest, index, request, error)
        }

        val errors = mutableListOf<ResolutionError>()
        for (candidate in candidates) {
            val hostFailure = index.hostFailure(candidate)
            if (hostFailure != null) {
                errors += ResolutionError(
                    hostFailure,
                    candidate.manifest.id,
                    requirement = capability.value,
                    detail = "候选 ${candidate.manifest.version} 不兼容当前宿主",
                )
                continue
            }
            if (catalog.isExclusive(capability)) {
                val otherInstalled = installedProviders.firstOrNull { it.id != candidate.manifest.id }
                if (otherInstalled != null) {
                    errors += ResolutionError(
                        ResolutionErrorCode.AMBIGUOUS_PROVIDER,
                        candidate.manifest.id,
                        requirement = capability.value,
                        available = listOf(otherInstalled.id.value),
                        detail = "同一服务型 capability 已有提供者 ${otherInstalled.id.value}",
                        hint = "先停用旧提供者",
                    )
                    continue
                }
            }
            val selectedState = selectCandidate(state, candidate, constraint.reason)
            if (selectedState is SelectResult.Rejected) {
                errors += selectedState.error
                continue
            }
            var next = (selectedState as SelectResult.Selected).state
            next = withVersionFallbackWarning(next, candidate, candidates)
            val withProvider = next.copy(providerOf = next.providerOf + (capability to candidate.manifest.id))
            val childConstraints = childConstraints(candidate, request)
            when (val result = expand(index, request, withProvider, rest + childConstraints)) {
                is Search.Success -> return result
                is Search.Failure -> errors += result.errors
            }
        }
        return if (constraint.reason == InstallReason.OPTIONAL) {
            expand(index, request, state.withWarning(constraint, errors.firstOrNull()), rest)
        } else {
            Search.Failure(
                distinct(
                    if (errors.isEmpty()) {
                        listOf(
                            ResolutionError(
                                ResolutionErrorCode.NO_SATISFYING_VERSION,
                                requirement = capability.value,
                            ),
                        )
                    } else {
                        errors
                    },
                ),
            )
        }
    }

    private fun childConstraints(
        candidate: Candidate,
        request: InstallRequest,
    ): List<Constraint> {
        val out = mutableListOf<Constraint>()
        candidate.manifest.dependencies.forEach { dep ->
            if (dep.optional && !request.policy.installOptional) return@forEach
            out += Constraint(
                spec = dep,
                reason = if (dep.optional) InstallReason.OPTIONAL else InstallReason.REQUIRED,
                origin = candidate.manifest.id,
            )
        }
        return out
    }

    private fun selectCandidate(
        state: State,
        candidate: Candidate,
        reason: InstallReason,
    ): SelectResult {
        val id = candidate.manifest.id
        if (id in state.selected) {
            return SelectResult.Rejected(
                ResolutionError(
                    ResolutionErrorCode.CONFLICT,
                    id,
                    detail = "同一插件在一次解析中被选择了两个版本",
                ),
            )
        }
        var providerOf = state.providerOf
        candidate.manifest.provides.forEach { capability ->
            val existing = providerOf[capability]
            if (existing != null && existing != id && catalog.isExclusive(capability)) {
                return SelectResult.Rejected(
                    ResolutionError(
                        ResolutionErrorCode.AMBIGUOUS_PROVIDER,
                        id,
                        requirement = capability.value,
                        available = listOf(existing.value),
                        detail = "capability 已被其他插件提供",
                    ),
                )
            }
            if (existing == null) providerOf = providerOf + (capability to id)
        }
        return SelectResult.Selected(
            state.copy(
                selected = state.selected + (id to candidate),
                providerOf = providerOf,
                reasons = state.reasons + (id to reason),
                decisions = state.decisions + 1,
            ),
        )
    }

    private fun versionOf(id: PluginId, state: State): SemVer? =
        state.selected[id]?.manifest?.semVer ?: state.installedUsed[id]?.let { SemVer.parse(it.version) }

    private fun isLegacyProvider(id: PluginId, state: State): Boolean =
        state.installedUsed[id]?.legacy == true && state.selected[id] == null

    private fun withVersionFallbackWarning(
        state: State,
        chosen: Candidate,
        candidates: List<Candidate>,
    ): State {
        val highest = candidates.firstOrNull() ?: return state
        if (highest.manifest.version == chosen.manifest.version) return state
        return state.copy(
            warnings = state.warnings + ResolutionWarning(
                ResolutionWarningCode.VERSION_FALLBACK,
                chosen.manifest.id,
                detail = "已选择兼容旧版 ${chosen.manifest.version}，${highest.manifest.version} 不兼容当前宿主",
            ),
        )
    }

    private fun matches(version: SemVer?, range: VersionRange): Boolean =
        if (version == null) range.isAny() else range.contains(version)

    private fun hardOrSoft(
        state: State,
        constraint: Constraint,
        rest: List<Constraint>,
        index: CandidateIndex,
        request: InstallRequest,
        error: ResolutionError,
    ): Search = if (constraint.reason == InstallReason.OPTIONAL) {
        expand(index, request, state.withWarning(constraint, error), rest)
    } else {
        Search.Failure(listOf(error))
    }

    private fun diagnoseMissingPlugin(
        index: CandidateIndex,
        request: InstallRequest,
        id: PluginId,
        constraint: Constraint,
        pinned: String?,
    ): ResolutionError {
        val all = index.candidates(id)
        if (all.isEmpty()) {
            return ResolutionError(
                ResolutionErrorCode.UNKNOWN_PLUGIN,
                id,
                requirement = constraint.spec.range.toString(),
                hint = "检查 id 或添加插件源",
            )
        }
        if (index.isExcluded(id, request.policy)) {
            return ResolutionError(
                ResolutionErrorCode.EXCLUDED_BY_SAFETY,
                id,
                detail = "插件被宿主安全开关排除",
            )
        }
        val hostCodes = all.mapNotNull { index.hostFailure(it) }.distinct()
        if (hostCodes.isNotEmpty()) {
            return ResolutionError(
                hostCodes.first(),
                id,
                requirement = constraint.spec.range.toString(),
                available = all.map { it.manifest.version },
                detail = "所有候选都不兼容当前宿主",
            )
        }
        if (pinned != null) {
            return ResolutionError(
                ResolutionErrorCode.NO_SATISFYING_VERSION,
                id,
                requirement = "=$pinned",
                available = all.map { it.manifest.version },
                detail = "索引中没有选定版本",
            )
        }
        return ResolutionError(
            ResolutionErrorCode.NO_SATISFYING_VERSION,
            id,
            requirement = constraint.spec.range.toString(),
            available = all.map { it.manifest.version },
            hint = "放宽版本约束或升级提供者",
        )
    }

    // ---- 最终校验 ----

    private fun finalize(
        index: CandidateIndex,
        request: InstallRequest,
        state: State,
    ): ResolutionResult {
        val errors = mutableListOf<ResolutionError>()
        val selectedIds = state.selected.keys
        val allIds = selectedIds + index.installed.keys

        // replaces：P1 不做替换事务；目标已安装时显式拒绝。
        state.selected.values.forEach { candidate ->
            val targets = candidate.manifest.replaces.filter { it != candidate.manifest.id }
            val conflicts = targets.filter { it in allIds }
            if (conflicts.isNotEmpty()) {
                errors += ResolutionError(
                    ResolutionErrorCode.CONFLICT,
                    candidate.manifest.id,
                    requirement = conflicts.joinToString { it.value },
                    detail = "replaces 需要 P2/P3 事务支持，P1 拒绝替换已安装插件",
                )
            }
        }

        // conflicts：selected 声明的冲突对（selected + installed）都生效。
        state.selected.values.forEach { candidate ->
            candidate.manifest.conflicts.forEach { conflict ->
                conflictTargets(conflict, state, index).forEach { target ->
                    if (target != candidate.manifest.id) {
                        errors += ResolutionError(
                            ResolutionErrorCode.CONFLICT,
                            candidate.manifest.id,
                            requirement = conflict.selectorKey,
                            available = listOf(target.value),
                            detail = conflict.reason ?: "与 $target 冲突",
                        )
                    }
                }
            }
        }
        index.installed.values.forEach { record ->
            record.conflicts.forEach { conflict ->
                conflictTargets(conflict, state, index).forEach { target ->
                    if (target != record.id && target in selectedIds) {
                        errors += ResolutionError(
                            ResolutionErrorCode.CONFLICT,
                            record.id,
                            requirement = conflict.selectorKey,
                            available = listOf(target.value),
                            detail = conflict.reason ?: "已安装插件与 ${target.value} 冲突",
                        )
                    }
                }
            }
        }
        if (errors.isNotEmpty()) return ResolutionResult.Failure(distinct(errors))

        // 同一服务型 capability 的多个提供者（包含历史 drift）。
        val warnings = mutableListOf<ResolutionWarning>()
        state.selected.values.filter { it.manifest.legacy }.forEach { candidate ->
            warnings += ResolutionWarning(
                ResolutionWarningCode.LEGACY_MANIFEST,
                candidate.manifest.id,
                detail = "v1 清单，仅按已声明字段解析",
            )
        }
        val exclusiveCaps = (state.selected.values.flatMap { it.manifest.provides } +
            index.installed.values.flatMap { it.provides }).distinct()
            .filter { catalog.isExclusive(it) }
        exclusiveCaps.forEach { capability ->
            val installedEnabled = index.installed.values
                .filter { it.enabled && capability in it.provides }
                .map { it.id }
            val providers = (state.selected.values
                .filter { capability in it.manifest.provides }
                .map { it.manifest.id } + installedEnabled).toSet()
            if (providers.size > 1) {
                if (providers.any { it in selectedIds }) {
                    errors += ResolutionError(
                        ResolutionErrorCode.AMBIGUOUS_PROVIDER,
                        requirement = capability.value,
                        available = providers.map { it.value }.sorted(),
                        detail = "服务型 capability 同时有多个提供者",
                    )
                } else {
                    warnings += ResolutionWarning(
                        ResolutionWarningCode.PROVIDER_DRIFT,
                        requirement = capability.value,
                        detail = "已安装集合存在多个提供者（provider_drift），禁止新的相关事务",
                    )
                }
            }
        }
        if (errors.isNotEmpty()) return ResolutionResult.Failure(distinct(errors))

        val order = topologicalOrder(state)
            ?: return ResolutionResult.Failure(
                listOf(
                    ResolutionError(
                        ResolutionErrorCode.CYCLE,
                        requirement = cyclePath(state).joinToString(" → ") { it.value },
                        detail = "required 依赖存在环",
                    ),
                ),
            )

        val nodes = order.map { id ->
            val candidate = state.selected.getValue(id)
            ResolvedNode(
                manifest = candidate.manifest,
                artifact = candidate.artifact,
                reason = state.reasons[id] ?: InstallReason.REQUIRED,
                runtimeServices = runtimeServices(candidate.manifest, state, index),
            )
        }
        val providerOf = buildMap {
            putAll(state.providerOf)
            state.selected.values.forEach { candidate ->
                candidate.manifest.provides.forEach { capability ->
                    putIfAbsent(capability, candidate.manifest.id)
                }
            }
            state.installedUsed.values.forEach { record ->
                record.provides.forEach { capability -> putIfAbsent(capability, record.id) }
            }
        }
        val allWarnings = (warnings + state.warnings)
            .distinctBy { listOf(it.code.name, it.pluginId?.value, it.requirement, it.detail) }
        return ResolutionResult.Success(
            ResolutionPlan(
                nodes = nodes,
                providerOf = providerOf,
                enableAfterInstall = state.enable.sortedBy { it.value },
                satisfiedByInstalled = state.installedUsed,
                warnings = allWarnings,
            ),
        )
    }

    private fun conflictTargets(
        conflict: DependencySpec,
        state: State,
        index: CandidateIndex,
    ): List<PluginId> {
        val byId = conflict.id?.let { listOf(it) }.orEmpty()
        val byCapability = conflict.capability?.let { capability ->
            providerIdsOf(capability, state, index).toList()
        }.orEmpty()
        return (byId + byCapability).distinct()
    }

    private fun providerIdsOf(
        capability: CapabilityId,
        state: State,
        index: CandidateIndex,
    ): Set<PluginId> {
        val ids = linkedSetOf<PluginId>()
        state.selected.values.forEach { candidate ->
            if (capability in candidate.manifest.provides) ids += candidate.manifest.id
        }
        index.installed.values.forEach { record ->
            if (capability in record.provides) ids += record.id
        }
        return ids
    }

    private fun topologicalOrder(state: State): List<PluginId>? {
        val selected = state.selected
        val edges = mutableMapOf<PluginId, MutableSet<PluginId>>()
        val indegree = selected.keys.associateWith { 0 }.toMutableMap()
        selected.values.forEach { consumer ->
            val consumerId = consumer.manifest.id
            consumer.manifest.dependencies.filter { !it.optional }.forEach { dep ->
                val providerId = dep.id ?: dep.capability?.let { state.providerOf[it] }
                if (providerId != null && providerId in selected && providerId != consumerId) {
                    val added = edges.getOrPut(providerId) { mutableSetOf() }.add(consumerId)
                    if (added) indegree[consumerId] = (indegree[consumerId] ?: 0) + 1
                }
            }
        }
        val ready = TreeSet(compareBy<PluginId> { it.value })
        indegree.filterValues { it == 0 }.keys.forEach { ready += it }
        val order = mutableListOf<PluginId>()
        while (ready.isNotEmpty()) {
            val next = ready.pollFirst()!!
            order += next
            edges[next].orEmpty().forEach { consumer ->
                val remaining = (indegree[consumer] ?: 0) - 1
                indegree[consumer] = remaining
                if (remaining == 0) ready += consumer
            }
        }
        return if (order.size == selected.size) order else null
    }

    private fun cyclePath(state: State): List<PluginId> {
        val graph = mutableMapOf<PluginId, MutableSet<PluginId>>()
        state.selected.values.forEach { consumer ->
            consumer.manifest.dependencies.filter { !it.optional }.forEach { dep ->
                val provider = dep.id ?: dep.capability?.let { state.providerOf[it] } ?: return@forEach
                if (provider in state.selected) {
                    graph.getOrPut(provider) { mutableSetOf() } += consumer.manifest.id
                }
            }
        }
        val visiting = linkedSetOf<PluginId>()
        val visited = mutableSetOf<PluginId>()
        fun dfs(node: PluginId): List<PluginId>? {
            if (node in visiting) {
                val cycle = visiting.toList()
                val start = cycle.indexOf(node)
                return cycle.subList(start, cycle.size) + node
            }
            if (!visited.add(node)) return null
            visiting += node
            graph[node].orEmpty().forEach { next ->
                dfs(next)?.let { return it }
            }
            visiting -= node
            return null
        }
        state.selected.keys.sortedBy { it.value }.forEach { id ->
            dfs(id)?.let { return it }
        }
        return emptyList()
    }

    private fun runtimeServices(
        manifest: PluginManifestV2,
        state: State,
        index: CandidateIndex,
    ): Set<String> {
        val services = manifest.legacyRequiresServices.toMutableSet()
        manifest.dependencies.filter { !it.optional }.forEach { dep ->
            val capabilities = linkedSetOf<CapabilityId>()
            dep.capability?.let { capabilities += it }
            dep.id?.let { providerId ->
                val provides = state.selected[providerId]?.manifest?.provides
                    ?: index.installed[providerId]?.provides
                provides?.let { capabilities += it }
            }
            capabilities.forEach { capability ->
                services += catalog.servicesOf(capability)
            }
        }
        return services
    }

    private fun State.withWarning(
        constraint: Constraint,
        error: ResolutionError?,
    ): State = copy(
        warnings = warnings + ResolutionWarning(
            code = ResolutionWarningCode.OPTIONAL_SKIPPED,
            pluginId = constraint.spec.id,
            requirement = constraint.spec.capability?.value ?: constraint.spec.id?.value,
            detail = error?.message() ?: "optional 依赖未安装",
        ),
    )

    private fun distinct(errors: List<ResolutionError>): List<ResolutionError> =
        errors.distinctBy {
            listOf(it.code.name, it.pluginId?.value, it.requirement, it.detail)
        }

    private data class Constraint(
        val spec: DependencySpec,
        val reason: InstallReason,
        val origin: PluginId?,
        val pinnedVersion: String? = null,
    ) {
        val isRoot: Boolean get() = reason == InstallReason.ROOT
    }

    private data class State(
        val selected: Map<PluginId, Candidate> = emptyMap(),
        val installedUsed: Map<PluginId, InstalledRecord> = emptyMap(),
        val providerOf: Map<CapabilityId, PluginId> = emptyMap(),
        val enable: Set<PluginId> = emptySet(),
        val reasons: Map<PluginId, InstallReason> = emptyMap(),
        val warnings: List<ResolutionWarning> = emptyList(),
        val decisions: Int = 0,
    )

    private sealed interface Search {
        data class Success(val state: State) : Search
        data class Failure(val errors: List<ResolutionError>) : Search
    }

    private sealed interface SelectResult {
        data class Selected(val state: State) : SelectResult
        data class Rejected(val error: ResolutionError) : SelectResult
    }
}
