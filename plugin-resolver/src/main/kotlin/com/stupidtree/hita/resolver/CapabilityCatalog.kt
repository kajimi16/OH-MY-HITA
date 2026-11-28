package com.stupidtree.hita.resolver

/** capability 的提供方类别。 */
enum class CapabilityOwner {
    /** 宿主自身提供，不产生下载。 */
    HOST,

    /** 由插件提供；服务型 capability 同时最多一个 enabled 提供者。 */
    PLUGIN,

    /** 预留能力，当前没有任何提供者；只能作为 optional 依赖。 */
    NONE,
}

data class CapabilityDefinition(
    val id: CapabilityId,
    /** 运行时必需服务名；`hita.ui.*` 路由能力为空。 */
    val requiredServices: Set<String>,
    val optionalServices: Set<String> = emptySet(),
    val owner: CapabilityOwner = CapabilityOwner.PLUGIN,
    val minHostApi: Int = 14,
    /** 服务型能力互斥；路由 token 允许多个提供者并存。 */
    val exclusive: Boolean = true,
) {
    val allServices: Set<String> get() = requiredServices + optionalServices
}

/**
 * 宿主能力表：capability → 运行时服务名的唯一映射。
 *
 * 契约：
 * - 只有本表列出的 `hita.host.*` / `hita.core.*` 是已知能力；`hita.ui.*` 是路由 token，
 *   不对应服务，也不由本表定义。
 * - [available] 只暴露当前宿主 API 下可用的能力；低于门槛的能力在解析时视为不存在。
 * - 插件不得自定义 capability→服务映射，映射只能来自本表。
 *
 * 纯函数，无状态；相同输入得到相同结果。
 */
class CapabilityCatalog(
    private val definitions: Map<CapabilityId, CapabilityDefinition> = DEFAULT_DEFINITIONS,
) {

    fun definition(id: CapabilityId): CapabilityDefinition? = definitions[id]

    fun all(): List<CapabilityDefinition> =
        definitions.values.sortedBy { it.id.value }

    /** 当前宿主 API 下可用的能力（含宿主能力与尚无提供者的预留能力）。 */
    fun available(hostApi: Int): List<CapabilityDefinition> =
        all().filter { it.minHostApi <= hostApi }

    fun available(id: CapabilityId, hostApi: Int): CapabilityDefinition? =
        definitions[id]?.takeIf { it.minHostApi <= hostApi }

    /** 宿主能力且当前 API 满足门槛；这类依赖由宿主满足，不产生节点。 */
    fun isHostCapability(id: CapabilityId, hostApi: Int): Boolean {
        val def = available(id, hostApi) ?: return false
        return def.owner == CapabilityOwner.HOST
    }

    /** UI 路由 token：`hita.ui.*`，不对应服务，允许多个提供者并存。 */
    fun isRouteCapability(id: CapabilityId): Boolean =
        id.value.startsWith("hita.ui.") && !definitions.containsKey(id)

    fun isKnown(id: CapabilityId): Boolean =
        definitions.containsKey(id) || isRouteCapability(id)

    fun isExclusive(id: CapabilityId): Boolean = definitions[id]?.exclusive ?: false

    /** 只要有一个已知能力拥有该服务名，就返回它的服务集合；用于诊断与 P2 期迁移。 */
    fun servicesOf(id: CapabilityId): Set<String> =
        definitions[id]?.requiredServices.orEmpty()

    companion object {
        // 旧 UI 路由 token 存在 camelCase（如 `hita.ui.mainTab`），不能按全小写拒绝历史清单。
        val CAPABILITY_PATTERN = Regex("^[a-z][a-z0-9]*(\\.[A-Za-z0-9][A-Za-z0-9_-]*)+$")

        private fun host(name: String, service: String) = CapabilityId("hita.host.$name") to
            CapabilityDefinition(
                id = CapabilityId("hita.host.$name"),
                requiredServices = setOf(service),
                owner = CapabilityOwner.HOST,
                minHostApi = 14,
                exclusive = false,
            )

        private fun core(
            name: String,
            required: Set<String>,
            optional: Set<String> = emptySet(),
            owner: CapabilityOwner = CapabilityOwner.PLUGIN,
            minHostApi: Int = 14,
        ) = CapabilityId("hita.core.$name") to CapabilityDefinition(
            id = CapabilityId("hita.core.$name"),
            requiredServices = required,
            optionalServices = optional,
            owner = owner,
            minHostApi = minHostApi,
            exclusive = true,
        )

        private val DEFAULT_DEFINITIONS: Map<CapabilityId, CapabilityDefinition> = listOf(
            host("environment", "hita.host.environment"),
            host("theme", "hita.theme"),
            host("motion", "hita.motion"),
            host("feedback", "hita.feedback"),
            host("reminder", "hita.reminder"),
            host("background", "hita.background"),
            host("live", "hita.liveCourse"),
            host("ui", "hita.host.ui"),
            host("runtimeUi", "hita.runtime.ui"),
            core(
                "timetable",
                required = setOf("hita.timetable"),
                optional = setOf("hita.timetable.provider"),
            ),
            core(
                "eas",
                required = setOf(
                    "hita.eas.auth",
                    "hita.eas.scores",
                    "hita.eas.exams",
                    "hita.eas.classrooms",
                    "hita.eas.trainingPlan",
                ),
            ),
            core("resource", required = setOf("hita.resource.data", "hita.resource.teachers")),
            core("theta", required = setOf("hita.theta.feed")),
            core("user", required = setOf("hita.user.profile")),
            core("campus", required = setOf("hita.campus")),
            core("todo", required = setOf("hita.todo")),
            core(
                "courseCatalog",
                required = setOf("hita.eas.courseCatalog"),
                owner = CapabilityOwner.NONE,
            ),
        ).toMap()

        val DEFAULT: CapabilityCatalog = CapabilityCatalog()

        fun capability(value: String): CapabilityId = CapabilityId(value)
    }
}
