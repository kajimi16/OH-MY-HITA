# 插件依赖管理器设计（包管理器式）

日期：2026-11-28  
状态：设计稿，未实现。本文中的类名、文件路径、字段名均为建议，落地时可调整命名，但不得改变契约。  
范围：宿主 `oh-my-hita-standalone`、组织插件仓库、`oh-my-hita/registry`。  
不包含：代码改动、版本发布、签名体系、跨进程插件。

---

## 0. 现状与证据

本节只记录读到的世界状态，作为设计前提。数字与行为均来自 2026-11-27/28 的工作区快照。

### 0.1 运行时装配

`kernel/.../PluginHost.kt` 已经是一个可回滚的微内核：

- 插件以 `PluginDescriptor(id, requires, provides, origin, version)` 注册。
- `requires` 是 `ServiceKey.name` 集合，不是插件 id，也没有版本。
- 缺少 `requires` 时插件进入 `pendingPlugins`，由 `drainPending()` 在服务出现后按波次激活。
- `provides` 只用于诊断，不参与激活或冲突裁决。
- 每次注册都是 effect，卸载或安装失败时按相反顺序回滚。
- 插件安装失败只记录在 `failures`，不影响其它插件。
- `PluginHost` 不依赖 Android，可在 JVM 单测中直接跑。

这意味着：运行时已经有“等待依赖”的机制，但没有“安装前解析依赖”的机制。缺依赖的插件会安静地等待，直到服务出现或进程结束；用户看不到缺失原因，也不会自动补装。

`api/.../Plugin.kt` 的 `HITA_API_VERSION = 14`。`Plugin` 接口只有 `id`、`requiresApi`、`displayName`、`install`、`uninstall`、`purgeData`；没有版本字段，版本只存在于清单与安装记录。

### 0.2 安装器

`app/.../market/PluginInstaller.kt` 对单个 dex 插件做：

1. `prepare`：下载到 `.staging-<id>/plugin.dex`，校验 sha256；不碰已安装版本。
2. `attach`：卸载旧实例，旧目录改名 `.backup-<id>`，换入新文件，`DexClassLoader` 装载；失败时恢复旧目录并重新装载旧版本。
3. 成功后写 `runtime-plugins/installed.json`，删除备份。
4. `restore()` 在启动时按 `installed.json` 逐个装载，单个失败不影响其它插件。
5. 停用写 `disabled.json`，只卸载不删文件。

单个插件的替换是原子的；多个插件之间没有事务。`attach` 成功后会删除 `.backup-<id>`，所以跨插件回滚没有可用的旧文件。

`UiPluginManager` 对 UI APK 做同样的事：

- 下载、sha256、`ZipFile` 读取 `assets/plugin.json`、兼容性检查、Compose 版本检查。
- 替换前保留 `plugin-old.apk`，失败恢复文件与 `UiPluginStore` 记录。
- 安装记录在 SharedPreferences（`ui_plugins/installed`），停用集合独立存 `disabled_ids`。

UI 侧已经有一套“声明式依赖”的雏形：

```kotlin
data class UiPluginRequirement(id, minVersion, optional)
// InstalledUiPlugin.requiresServices: Set<String>
// InstalledUiPlugin.requiresPlugins: List<UiPluginRequirement>
```

`UiPluginManager.compatibility()` 会在路由前检查服务是否存在、依赖插件是否启用且版本满足；`optional` 缺失只标记 degraded。它不负责安装依赖，也不递归解析。

### 0.3 市场、索引与组合

- `MarketPlugin` / `UiMarketPlugin` / `MarketVersion` 已有 `minHostApi`、`maxHostApi`、`apiAbi`、`minSdk`、`requires`、`provides`、`versions`。
- `PluginVersion.compare` 支持 `1.2.3`、`v1.2`、预发布后缀；这是宽松比较，不是严格 SemVer。
- `CompositionResolver` 负责“preset → 目标组合 → 与当前状态 diff”，产出 install/enable/disable 动作；`CompositionReconciler` 有必选失败回滚，但回滚粒度是单个 action，且不递归解析依赖。
- `CompositionStartup` 在启动期只允许 enable/disable，不做下载。
- `PresetPluginRef` 只有 `id`、`kind`、`required`，没有版本约束。
- `IndexCache` 已有离线索引缓存；`PluginFetch` 有 3 次重试与总超时。
- `PluginTrust` 默认全部未验证，只有白名单里的 id 是 VERIFIED；preset 对未验证 dex 不会静默安装。

### 0.4 清单与 registry 读数

2026-11-27 的 `registry/index.json`。工作区没有 `build/reports/PLUGIN-DEPENDENCY-INVENTORY.md`，以下数字由索引与各仓库 `plugin.json` 自行清点：

| 项 | 数量 | 说明 |
|---|---:|---|
| `plugins`（dex） | 7 | 5 个 core + campus + todo |
| `uiPlugins` | 25 | 22 个已纳入迁移的 `oh-my-hita/ui-*` + campus/todo 手工条目 + mudpig 外部条目 |
| `presets` | 6 | hita-android-3.1.2 / 3.3.1 / cute / l / lite / cakeni |

组织仓库有 22 个 `ui-*`、5 个 `*-core`；registry 的 7 个 dex 正好是 5 个 core + campus + todo。迁移对象合计 29 个独立插件（22 UI + 7 dex，其中 5 个是 core），不是 22+5+7 的简单相加。

读数中的关键缺口：

1. 29 个官方插件（22 UI + 7 dex）里，没有任何一个声明 `dependencies`。
2. 只有 `timetable-core` 的清单有 `provides`（`hita.timetable`、`hita.timetable.provider`）；`eas-core`、`resource-core`、`theta-core`、`user-core` 的 `plugin.json` 没有 `provides`。
3. UI 清单用 `capabilities` 表达路由能力，例如 `hita.ui.homework`；`requires` 字段全部缺失。
4. `registry/scripts/update_registry.py` 只从 `plugin.json` 复制 `capabilities`、`mainTabs`、`composeVersion`，会丢掉 `requires`、`provides`、依赖等字段。
5. `app/src/main/assets/plugins.json` 的 `plugins` 与 `enabled` 都是空数组，当前没有激活的 builtin；`:plugin-hita`、`:plugin-resource` 仍以 `runtimeOnly` 打进宿主 APK，但清单未启用。官方数据能力实际由运行时 dex 提供。
6. `plugin-sdk/README.md` 仍写 API 11.1，宿主 API 已是 14，SDK 发布节奏落后于宿主。
7. `PluginCompatibility` 取 `max(requiresApi, minHostApi)` 作为最低 API；registry 里 UI 条目普遍写 `minHostApi: 10`，而清单 `apiVersion` 是 14，实际下限是 14。字段冗余，但不是当前 bug。

### 0.5 真实的服务依赖（源码推断）

按 `service(X.KEY)` 的调用点统计，当前 UI 插件的隐含依赖如下。它们没有写进清单，只靠运行时 `service()` 返回 null 时的降级。

| UI 插件 | 用到的服务 | 当前提供者 |
|---|---|---|
| ui-timetable / ui-compare / ui-credit / ui-group / ui-share | `hita.timetable` | timetable-core |
| ui-live | `hita.timetable`、`hita.liveCourse` | timetable-core、宿主 |
| ui-reminder | `hita.timetable`、`hita.reminder`、`hita.background` | timetable-core、宿主 |
| ui-eas | `hita.eas.auth`、`hita.eas.scores`、`hita.eas.exams`、`hita.eas.classrooms`、`hita.eas.trainingPlan` | eas-core |
| ui-score | `hita.eas.scores` | eas-core |
| ui-training | `hita.eas.trainingPlan` | eas-core |
| ui-ai | `hita.timetable`、`hita.eas.*`、`hita.resource.*`；全部按单工具降级 | timetable-core、eas-core、resource-core |
| ui-resource | `hita.resource.data`、`hita.host.ui` | resource-core、宿主 |
| ui-theta | `hita.theta.feed` | theta-core |
| ui-user | `hita.user.profile` | user-core |
| ui-community | `hita.eas.courseCatalog` | 当前没有任何提供者 |
| ui-appearance | `hita.theme` | 宿主 |
| 其余 6 个（announcement、homework、links、news、notice、update） | 无服务依赖 | — |

`ui-community` 是一个现实样本：它声明式地读一个没有提供者的服务，然后走空结果。包管理器必须把这种“可选缺失”显式化，而不是让它在运行时静默。

---

## 1. 目标、非目标与现有层的关系

### 1.1 目标

G1 安装前可判定。用户在点“安装”之前，宿主能算出完整依赖图、下载体积、权限并集、冲突与不兼容原因。

G2 一次安装是一个事务。required 依赖失败时，已安装插件、启用状态、锁文件都不改变；不允许出现“依赖装上了、主插件没装上”。

G3 可恢复。进程被杀、设备重启、registry 不可达之后，下一次启动能把状态收敛到某个一致版本，不需要用户清数据。

G4 可审计。任意时刻能用一份 lockfile 回答：装了什么版本、来自哪个源、sha256 是多少、被谁依赖、为什么装。

G5 向后兼容。旧宿主能继续读新索引；新宿主能解释旧清单与旧安装记录；旧插件二进制不需要重编译。

G6 可迁移。22 个 UI + 7 个 dex（其中 5 个 core）可以在不一次性改完的前提下分批接入。

### 1.2 非目标

N1 不做代码签名、证书校验、沙箱或权限隔离。当前所有插件与宿主同进程、同 UID、同签名。
N2 不做同一个 id 的多版本共存。一个 id 在设备上只有一个版本。
N3 不做 APK 的静默安装或卸载。`type: apk` 只通过 `PackageManager` 发现。
N4 不做插件热更新宿主代码，不做跨进程插件。
N5 不自动解决冲突。冲突只报告，修复动作由用户或 registry 维护者完成。
N6 不自动降级已安装插件。降级必须由用户显式选择版本。
N7 不引入远端依赖解析服务。解析全部在设备上完成。
N8 不改变 `PluginHost` 的 effect 回滚模型；依赖事务在它之上编排。

### 1.3 与现有层的关系

| 层 | 现有职责 | 新职责 | 不做什么 |
|---|---|---|---|
| Market UI | 浏览、搜索、详情、版本选择、进度 | 展示解析计划、依赖确认、失败原因 | 不直接调用 installer |
| Preset | 一批插件的期望组合 | 作为一次批量解析请求；可 pin 版本 | 不负责单个依赖的递归安装 |
| `CompositionResolver` | preset 与当前状态的 diff | 保留；P3 起 Install 动作交给依赖事务，enable/disable 仍由 reconciler 执行 | 不做下载与依赖解析 |
| `PluginHost` | 运行时激活、服务注册、effect 回滚 | 保留；接收由解析计划展开的 `requires` 服务名 | 不做版本与安装图 |
| `PluginInstaller` / `UiPluginManager` | 单插件下载、校验、替换 | 作为事务的执行器；增加快照/恢复入口 | 不做跨插件顺序 |
| `PluginDependencyManager`（新） | 无 | 解析、事务、lockfile、恢复、策略 | 不实现版本比较算法 |
| `:plugin-resolver`（新） | 无 | 纯函数解析、清单 v2、lockfile 数据结构 | 不碰 Android、不碰文件 |

依赖方向：

```text
app (Android)
 ├─ PluginDependencyManager ──> :plugin-resolver
 │        ├─ PluginInstaller
 │        ├─ UiPluginManager
 │        └─ LockfileStore
 ├─ PluginMarketViewModel ──> PluginDependencyManager
 └─ HApplication ──> recovery + restore

kernel
 └─ PluginHost（只认服务名）

api
 └─ Plugin / ServiceKey / CapabilityCatalog（新增）
```

### 1.4 一次安装的调用链

```text
用户点安装
  → PluginMarketViewModel.install(entry, selectedVersion)
  → PluginDependencyManager.install(InstallRequest)
      1. DependencyResolver.resolve(request)       纯计算
      2. 展示确认（required 已勾选，optional 可取消）
      3. InstallTransaction.stage(plan)            下载 + 校验
      4. InstallTransaction.apply(plan)            拓扑安装 + 启用 + verify
      5. InstallTransaction.commit(plan)           写 lockfile
  → 返回 InstallResult（成功 / 失败码 / 回滚结果）
```

---

## 2. 清单规范 v2

### 2.1 设计原则

1. 同一份 schema 覆盖 dex、ui、apk；类型只影响入口、artifact 与宿主校验，不改变依赖语义。
2. 安装期依赖与运行时服务分离。`dependencies` 描述“装什么”，`requires` 描述“运行时等哪些服务”。两者由宿主能力表连接，插件不能自定义映射。
3. 能力（capability）是安装期的稳定契约，服务名是实现细节。插件依赖能力，不依赖别人恰好注册了哪个 `ServiceKey.name`。
4. 所有会影响解析的字段必须可离线读取；registry 索引是完整候选源，不要求安装时再访问插件仓库。
5. 旧字段保留为只读别名，至少跨一个宿主 minor。

### 2.2 顶层字段

| 字段 | 类型 | 必填 | 默认 | 语义 |
|---|---|---|---|---|
| `schema` | int | 否 | 1 | 2 表示本规范；1 走旧解释 |
| `id` | string | 是 | — | 全局唯一。`^[a-z][a-z0-9._-]{2,127}$`，不允许 `..`、`/` |
| `type` | enum | 否 | 由通道推断 | `dex` / `ui` / `apk` |
| `version` | string | 是 | — | 新发布必须是 SemVer `MAJOR.MINOR.PATCH[-pre]`；旧值允许 `0.1` |
| `name` | string | 否 | `id` | 展示名 |
| `requiresApi` | int | 否 | 1 | 最低宿主 API。等价于旧 `apiVersion` |
| `maxHostApi` | int | 否 | null | 最高宿主 API；null 不设上限 |
| `apiAbi` | string | 否 | null | `:api` ABI 指纹；null 跳过比对 |
| `platform.minSdk` | int | 否 | null | 最低 Android API；null 不限制 |
| `platform.abis` | string[] | 否 | null | 仅 `apk` 有意义；dex/ui 必须为空或省略 |
| `entryClass` | string | dex/ui 必填 | — | dex 实现 `Plugin`；ui 实现 `ComposeUiPlugin` |
| `composeVersion` | string | 否 | null | 仅 ui；null 表示旧插件，按现有规则放行 |
| `permissions` | string[] | 否 | `[]` | 声明式权限 token；见 2.6 |
| `provides` | string[] | 否 | `[]` | 本插件声明的 capability |
| `dependencies` | object[] | 否 | `[]` | 见 2.3 |
| `conflicts` | object[] | 否 | `[]` | 见 2.4 |
| `replaces` | string[] | 否 | `[]` | 本插件要接管的旧 id；见 2.5 |
| `artifact.url` | string | registry 必填 | — | 相对索引或绝对 URL；内嵌清单可省略 |
| `artifact.sha256` | string | 可下载必填 | — | 64 位十六进制；大小写不敏感 |
| `artifact.size` | long | 否 | 0 | 字节；大于 0 时校验 |
| `yanked` | bool | registry 专用 | false | 该版本不再作为新解析候选；已安装不受影响 |
| `name/description/author/repo/logo/tags/changelog/updatedAt` | — | 否 | — | 展示元数据，不参与解析 |
| `mainTabs` / `uiContract` | — | 否 | — | UI 路由与布局元数据，不参与解析 |

旧字段别名：

| 旧字段 | v2 处理 |
|---|---|
| `apiVersion` | 读作 `requiresApi`；同时写 `requiresApi` 时取 `max` |
| `minHostApi` | 读作 `requiresApi` 的下限；`max(requiresApi, minHostApi)` |
| `capabilities`（UI） | 读作 `provides` 的路由子集；新清单仍可保留 |
| `requires`（dex） | 运行时服务名，保留到 `legacyRequiresServices`；不直接当依赖 |
| `provides`（v1 dex） | 读作 capability 声明；见 2.7 |
| `versions` | registry 的多版本候选列表，不写进内嵌清单 |

`type` 推断规则：

- 出现在 `uiPlugins` 或 APK 内含 `composeVersion`/`ComposeUiPlugin` → `ui`
- 出现在 `plugins` 且 `entryClass` 实现 `Plugin` → `dex`
- `PackageManager` 发现、带 `PluginApkProtocol.ACTION` → `apk`
- 宿主 `plugins.json` → `builtin`（只在宿主内，不进入 registry）

### 2.3 `dependencies`

```json
{
  "id": "com.stupidtree.hitax.timetable",
  "version": "^0.2.0",
  "optional": false,
  "reason": "读取当前周与课程"
}
```

```json
{
  "capability": "hita.core.eas",
  "version": ">=0.3.0 <0.4.0",
  "optional": true,
  "reason": "成绩与考试入口；缺失时隐藏对应工具"
}
```

规则：

1. `id` 与 `capability` 必须二选一。同时出现或都不出现 → `INVALID_MANIFEST`。
2. `version` 缺省为 `*`。语法见 2.8。
3. `optional` 缺省 false。required 依赖在解析失败时中止整单；optional 只记录降级。
4. `reason` 只用于 UI 与诊断，不参与解析。
5. 同一个清单里 selector 去重；重复且约束不同 → `INVALID_MANIFEST`。
6. 依赖可以指向宿主能力（`hita.host.*`）；这类节点由宿主满足，不产生下载。
7. 依赖不能指向自己；直接自依赖 → `CYCLE`。
8. `apk` 不能作为依赖（required 或 optional）。需要外部 APK 时，插件自己在运行时探测并降级，不进入依赖图；声明 `apk` 依赖 → `UNSUPPORTED_TYPE`。
9. `apk` 完全不进入解析候选：它不能被任何插件依赖，也不能提供 capability。`PackageManager` 只能发现、展示、跳转。

### 2.4 `conflicts`

```json
{"id": "com.example.old.timetable", "reason": "同时启用会争用 hita.core.timetable"}
```

```json
{"capability": "hita.core.timetable", "reason": "本插件自带数据层，不能与课表核心共存"}
```

规则：

1. selector 与 `dependencies` 相同，二选一。
2. 冲突是对称的；只要一方声明，解析器就拒绝同时选中。
3. 已安装的两个插件如果已经冲突，不自动卸载；升级/安装涉及其中任一方时返回 `CONFLICT`，并列出解除方式。
4. `conflicts` 不允许指向宿主能力。

### 2.5 `replaces`

`replaces` 表示“本插件是某个旧 id 的替代品”，用于迁移期改名或拆分。

规则：

1. 隐含与每个被替换 id 的双向冲突。
2. 安装时默认拒绝；只有请求带 `policy.allowReplace = true`（用户在确认页明确勾选“替换”）才继续。
3. 执行顺序：先安装并验证新插件，再停用旧插件，最后卸载旧插件。任一步失败回滚，旧插件保持原状。
4. 不迁移数据。旧插件的数据目录保留；需要数据迁移的插件必须在 `reason` 或发布说明中给出独立迁移步骤。`purgeData` 永不自动调用。
5. `replaces` 只允许指向 `dex`/`ui`，不允许指向 `apk` 或宿主内置。
6. 被替换的 id 如果是当前 preset 的 required ref，替换被阻止；先修改或切换 preset，不能在用户不知情时拆掉整合包。

### 2.6 `permissions`

允许的 token 首版固定为：

| token | 含义 | 首版是否强制 |
|---|---|---|
| `network` | 插件会发起网络请求 | 仅展示 |
| `notifications` | 会通过宿主发提醒 | 仅展示 |
| `background` | 会注册后台任务 | 仅展示 |
| `clipboard` | 读写剪贴板 | 仅展示 |
| `location` / `camera` / `storage` | 预留 | 仅展示 |

必须写清楚：插件与宿主同进程、同 UID，`permissions` 不是 Android 权限，也不是沙箱。首版只做安装前披露与诊断；真正的强制只能在宿主把能力收进服务之后逐项做。任何文档不得把它描述成“隔离”。

### 2.7 capability 命名与所有权

1. 格式：`^[a-z][a-z0-9]*(\.[a-z0-9][a-z0-9_-]*)+$`，全小写，不含版本号。
2. 宿主保留 `hita.host.*`，插件不得声明。
3. 官方数据能力使用 `hita.core.*`，只允许 registry 白名单内的官方插件声明。
4. UI 路由能力保留现有 `hita.ui.*` 字符串，例如 `hita.ui.homework`、`hita.ui.profile`、`hita.ui.resourceSearch`；它们是 `provides` 的一部分，`RuntimeUiService` 继续按这些 token 路由。
5. 第三方必须使用反向域名，例如 `com.example.cap.foo`。不得占用 `hita.*`。
6. capability 本身不带版本；版本约束作用于“提供者插件的版本”。破坏 capability 语义时，新增 token（如 `hita.core.timetable.v2`），不复用旧名。
7. 一个 capability 可以被多个插件提供（候选），但服务型 capability 同时最多一个 enabled 提供者。安装第二个提供者时默认阻止，要求先停用/卸载旧提供者；`hita.ui.*` 路由型不互斥，可以多个并存。首选提供者规则见 3.2。历史数据里若已存在多个 enabled 提供者，记 `provider_drift` 诊断，不自动停用，但禁止新的安装/升级，直到用户解决。
8. `hita.ui.*` 是路由 token，不对应服务；它只参与 UI 路由与安装期选择，`runtimeServices` 为空。其他 capability 必须至少映射一个服务。

宿主能力表（首版）。`CapabilityDefinition` 带 `minHostApi` 与 `exclusive`（服务型默认 true，`hita.ui.*` 为 false），表中省略；首版除依赖管理相关能力外均为 14。`HostProfile` 只暴露当前宿主 API 下可用的能力，低于门槛的能力在解析时视为不存在：

| capability | 必需服务 | 可选服务 | 提供者 |
|---|---|---|---|
| `hita.host.environment` | `hita.host.environment` | — | 宿主 |
| `hita.host.theme` | `hita.theme` | — | 宿主 |
| `hita.host.motion` | `hita.motion` | — | 宿主 |
| `hita.host.feedback` | `hita.feedback` | — | 宿主 |
| `hita.host.reminder` | `hita.reminder` | — | 宿主 |
| `hita.host.background` | `hita.background` | — | 宿主 |
| `hita.host.live` | `hita.liveCourse` | — | 宿主 |
| `hita.host.ui` | `hita.host.ui` | — | 宿主 |
| `hita.host.runtimeUi` | `hita.runtime.ui` | — | 宿主 |
| `hita.core.timetable` | `hita.timetable` | `hita.timetable.provider` | timetable-core |
| `hita.core.eas` | `hita.eas.auth`、`hita.eas.scores`、`hita.eas.exams`、`hita.eas.classrooms`、`hita.eas.trainingPlan` | — | eas-core |
| `hita.core.resource` | `hita.resource.data`、`hita.resource.teachers` | — | resource-core |
| `hita.core.theta` | `hita.theta.feed` | — | theta-core |
| `hita.core.user` | `hita.user.profile` | — | user-core |
| `hita.core.campus` | `hita.campus` | — | campus |
| `hita.core.todo` | `hita.todo` | — | todo |
| `hita.core.courseCatalog` | `hita.eas.courseCatalog` | — | 暂无提供者，预留 |

`hita.core.courseCatalog` 在出现提供者之前只能作为 optional 依赖；`ui-community` 的现状就是如此。不要为了消除 null 而伪造一个提供者。

### 2.8 版本与范围

新版本使用 SemVer 2.0：

```text
MAJOR.MINOR.PATCH[-PRERELEASE][+BUILD]
```

比较规则：

1. 数字段按数值比较；缺段补 0（兼容 `0.1`）。
2. 预发布版本小于同版本正式版；预发布之间按点分段比较，数字段小于字母段。
3. build metadata 不参与比较。
4. 解析器只接受可解析为 SemVer 的候选；不可解析的旧版本标为 `legacy`，只能满足 `*`。

范围语法（首版只实现这些）：

| 写法 | 含义 |
|---|---|
| `*` | 任意版本（legacy 也满足） |
| `1.2.3` / `=1.2.3` | 精确 |
| `>=1.2.3`、`>1.2.3`、`<=1.2.3`、`<1.2.3` | 比较 |
| `^1.2.3` | `>=1.2.3 <2.0.0`；`^0.2.3` → `>=0.2.3 <0.3.0`；`^0.0.3` → `>=0.0.3 <0.0.4` |
| `~1.2.3` | `>=1.2.3 <1.3.0` |
| 空格分隔 | 交集，例如 `>=1.2 <1.4` |
| 双竖线 | 并集，例如 `>=1 <2` 或 `>=3` |

不支持通配符 `1.x`、`*` 以外的简写、npm 的 `latest` 标签。范围解析失败 → `INVALID_MANIFEST`。

预发布选择：默认不选预发布，除非范围里显式包含同一 `MAJOR.MINOR.PATCH` 的预发布（如 `>=1.2.0-beta.1 <1.2.0`）。registry 的 `latest` 不特殊化。

### 2.9 旧清单如何被解释

| 旧状态 | 解释 | 是否可被自动安装 | 是否可满足依赖 |
|---|---|---|---|
| 无 `schema` | 视为 1 | 是，走旧安装路径 | 仅 `*` |
| 无 `type` | 按通道推断 | 是 | 是 |
| 无 `version`（dex `Plugin` 接口没有版本） | 内部记为 `0.0.0-legacy`，展示为“未知” | 已安装保留；新装拒绝 | 仅 `*` |
| 无 `entryClass` | dex/ui 解析失败 | 否 | 否 |
| 无 `sha256` | 不能作为新候选 | 否 | 否 |
| 无 `dependencies` | `[]` | 是 | 是（无约束） |
| `requires` 是服务名 | 保留为 `legacyRequiresServices`；能映射到 capability 的生成 required 依赖，映射不到的只做运行时等待 | 是 | 是（按映射结果） |
| `provides` 是服务名（v1） | 若匹配宿主能力表，映射为对应 capability；否则以 `legacy:<service>` 形式登记 | 是 | 是（同 id 版本） |
| `capabilities`（UI） | 同时作为 `provides` 的路由 token 与旧路由字段 | 是 | 是 |
| `apiVersion` / `minHostApi` | 取 `max` 作为 `requiresApi` | 是 | 是 |
| `composeVersion` 缺失 | 放行（当前行为） | 是 | 是 |
| 已安装但没有 lock 记录 | 合成 `legacy: true` 的 lock 条目，sha 从磁盘计算；不因缺依赖被卸载 | 不适用 | 仅 `*` |

关键决策：**旧插件不会被强制升级，也不会因为“没声明依赖”被判定为非法**。它们只是不能满足带版本约束的依赖，并且在诊断里标记 `legacy`。这样迁移不会把存量用户弄坏。

### 2.10 清单示例

dex core：

```json
{
  "schema": 2,
  "id": "com.stupidtree.hitax.timetable",
  "type": "dex",
  "name": "课表核心",
  "version": "0.2.0",
  "requiresApi": 14,
  "platform": {"minSdk": 23},
  "entryClass": "com.stupidtree.hitax.plugin.TimetableCorePlugin",
  "permissions": [],
  "provides": ["hita.core.timetable"],
  "conflicts": [],
  "replaces": []
}
```

core 的清单只补 `provides`，不声明 `dependencies`。宿主环境（`hita.host.environment`）由 `HostProfile` 隐式满足；一旦 core 声明依赖，就会触发第 9 节的 `requiresApi >= 15` 门禁，而 5 个 core 是否升 15 仍是未决项。

UI consumer：

```json
{
  "schema": 2,
  "id": "com.stupidtree.hita.ui.score",
  "type": "ui",
  "name": "成绩",
  "version": "0.1.3",
  "requiresApi": 15,
  "platform": {"minSdk": 23},
  "entryClass": "com.stupidtree.hita.ui.score.ScoreUiPlugin",
  "composeVersion": "1.9.4",
  "permissions": [],
  "provides": ["hita.ui.score"],
  "dependencies": [
    {"capability": "hita.core.eas", "version": "^0.3.0", "reason": "读取成绩与学期"}
  ]
}
```

registry 条目（内嵌清单 + artifact）：

```json
{
  "schema": 2,
  "id": "com.stupidtree.hitax.timetable",
  "type": "dex",
  "version": "0.2.0",
  "requiresApi": 14,
  "entryClass": "com.stupidtree.hitax.plugin.TimetableCorePlugin",
  "provides": ["hita.core.timetable"],
  "artifact": {
    "url": "https://github.com/oh-my-hita/registry/releases/download/plugins-.../timetable-core.dex",
    "sha256": "…",
    "size": 161000
  },
  "yanked": false
}
```

旧宿主兼容：过渡期 registry 条目必须同时保留旧顶层字段 `apiVersion`、`url`、`sha256`、`size`、`minHostApi`、`entryClass`。上面的示例为简洁省略了这些重复字段。旧宿主用 Gson 忽略未知字段，但 `MarketPlugin.apiVersion` 是非空 `Int`，`UiMarketPlugin.url/sha256` 是非空 `String`；缺字段会被解析成 0/空值，导致旧宿主误判或拒绝。只有最低支持宿主跨过依赖管理器版本后，才能移除旧字段。

`versions[]` 的每个元素必须与顶层同构，至少包含 `type`、`version`、`requiresApi`、`entryClass`、`provides`、`dependencies` 与 `artifact`；同时保留旧字段 `url`、`sha256`、`size`、`apiVersion`、`minHostApi` 供旧宿主读取。`PluginCatalogRepository` 直接解析 `versions[]`，不能走 `MarketPlugin.forVersion` 的旧字段拷贝；否则用户选旧版本时会丢掉依赖信息。

```json
{
  "id": "hita-data",
  "schema": 2,
  "minHostApi": 15,
  "plugins": [
    {"id": "com.stupidtree.hitax.timetable", "kind": "dex", "required": true, "version": "0.2.0"},
    {"id": "com.stupidtree.hita.ui.timetable", "kind": "ui", "required": true, "version": "0.1.3"}
  ],
  "allowReplace": false
}
```

---

## 3. 解析算法

### 3.1 模块与接口

新模块 `:plugin-resolver`，纯 Kotlin/JVM，不依赖 Android、不读文件、不发网络。

```kotlin
package com.stupidtree.hita.resolver

data class PluginId(val value: String)
data class CapabilityId(val value: String)

data class SemVer(val major: Int, val minor: Int, val patch: Int, val pre: List<String>)
data class VersionRange private constructor(...) {
    fun contains(version: SemVer): Boolean
    companion object { fun parse(text: String): Result<VersionRange> }
}

enum class PluginType { DEX, UI, APK, BUILTIN }

data class DependencySpec(
    val id: PluginId? = null,
    val capability: CapabilityId? = null,
    val range: VersionRange = VersionRange.any(),
    val optional: Boolean = false,
    val reason: String? = null,
)

data class PluginManifestV2(
    val schema: Int,
    val id: PluginId,
    val type: PluginType,
    val version: String,
    val requiresApi: Int,
    val maxHostApi: Int?,
    val apiAbi: String?,
    val minSdk: Int?,
    val abis: Set<String>,
    val entryClass: String?,
    val composeVersion: String?,
    val permissions: Set<String>,
    val provides: Set<CapabilityId>,
    val dependencies: List<DependencySpec>,
    val conflicts: List<DependencySpec>,
    val replaces: Set<PluginId>,
    val legacyRequiresServices: Set<String>,
    val legacy: Boolean,
)

data class Artifact(val url: String?, val sha256: String, val size: Long)

data class Candidate(
    val manifest: PluginManifestV2,
    val artifact: Artifact,
    val source: String,
    val sourcePriority: Int,
    val yanked: Boolean,
)

data class HostProfile(
    val api: Int,
    val apiAbi: String?,
    val sdkInt: Int,
    val abis: Set<String>,
)

data class InstalledRecord(
    val id: PluginId,
    val version: String,
    val type: PluginType,
    val provides: Set<CapabilityId>,
    val enabled: Boolean,
    val legacy: Boolean,
)

data class InstallRequest(
    val roots: List<RootRequest>,     // 单插件或 preset 的全部根
    val installed: List<InstalledRecord>,
    val host: HostProfile,
    val policy: ResolutionPolicy,
)

data class ResolutionPolicy(
    val installOptional: Boolean = false,
    val allowReplace: Boolean = false,
    val excluded: Set<PluginId> = emptySet(),   // kill switch
    val pinned: Map<PluginId, String> = emptyMap(),
    val maxDecisions: Int = 10_000,
)

sealed interface ResolutionResult {
    data class Success(val plan: ResolutionPlan) : ResolutionResult
    data class Failure(val errors: List<ResolutionError>) : ResolutionResult
}

data class ResolutionPlan(
    val nodes: List<ResolvedNode>,       // 拓扑序，provider 在前
    val providerOf: Map<CapabilityId, PluginId>,
    val warnings: List<ResolutionWarning>,
)

data class ResolvedNode(
    val manifest: PluginManifestV2,
    val artifact: Artifact,
    val reason: InstallReason,           // ROOT / REQUIRED / OPTIONAL / ALREADY_INSTALLED / HOST
    val runtimeServices: Set<String>,    // 由 capability 表展开
)
```

`DependencyResolver` 的契约：

- 前置：所有候选清单通过 `ManifestCodec` 校验；`roots` 非空；`HostProfile` 非空。
- 后置：`plan.nodes` 对 required 依赖闭合；每个节点的依赖要么在 plan 内、要么在 `installed` 内、要么是宿主能力、要么是 optional 且记入 warning；顺序是拓扑序。
- 不变式：纯函数；相同输入得到逐字节相同的 plan；不读系统时间、不读环境、不随机。
- 违约：返回 `ResolutionResult.Failure`，不抛异常给 UI。内部 bug 抛 `IllegalStateException`，由 manager 转成 `INTERNAL`。

### 3.2 候选与确定性排序

候选来源按优先级：

1. 已安装记录（`installed`）。
2. 当前索引的缓存（`IndexCache`）。
3. 用户添加的其它索引（按 `MarketSources` 顺序）。
4. 内置宿主能力（不是 artifact）。

同一 id 的候选排序：

```text
1. 已安装且启用                    优先
2. 已安装                          优先
3. 版本高                          优先
4. 非 yanked                       优先（yanked 默认排除）
5. sourcePriority 小               优先
6. id 字典序
7. sha256 字典序
```

capability 的候选是其所有提供者，先按上面的规则排，再按提供者 id 字典序打破平局。

关键规则：**已安装且满足约束的提供者优先于任何新候选**。安装一个新消费者时，不会顺手升级它依赖的 core。升级必须由用户显式发起，或在同一个请求里作为根/被约束的节点出现。

### 3.3 算法

```text
resolve(request):
  1. 校验 roots 与 installed 的 id/版本
  2. 建立 indexById、indexByCapability、hostCapabilities
  3. 初始约束：roots（pinned 版本转成精确范围）
  4. DFS(未满足的约束集合, 当前选择):
       a. 若没有未满足约束 → 校验 conflicts/replaces → 生成拓扑序
       b. 取字典序最小的未满足 selector
       c. 候选 = 满足约束且宿主兼容的候选（已安装优先）
       d. 若候选为空：
            - required → 回溯；按 3.9 记录最具体的错误码
              （NO_SATISFYING_VERSION / MISSING_CAPABILITY / HOST_API_* / EXCLUDED_BY_SAFETY）
            - optional → 跳过，记 warning
       e. 对每个候选（按 3.2 顺序）：
            加入选择；把它的 required 依赖加入约束；
            optional 依赖按 policy.installOptional 决定是否加入；
            递归；失败则撤销选择
       f. 决策数超过 maxDecisions → Failure.TOO_COMPLEX
  5. 校验最终选择：
       - 所有 required 依赖满足
       - 没有 conflicts（含 replaces 隐含冲突）
       - 没有 required 环
       - runtimeServices 由 CapabilityCatalog 展开
  6. 返回拓扑序 plan 与 providerOf
```

宿主兼容过滤顺序：

1. `yanked` 排除（除非 root 精确 pin 了该版本且用户显式选择）。
2. `requiresApi <= host.api`。
3. `maxHostApi >= host.api`（若存在）。
4. `apiAbi == host.apiAbi`（若两边都非空）。
5. `minSdk <= host.sdkInt`（若存在）。
6. `composeVersion == host.composeRuntime`（UI；空值放行）。
7. `excluded`（kill switch）排除。

如果某个 required selector 的唯一候选都被 `excluded` 排除，返回 `EXCLUDED_BY_SAFETY`，不要伪装成 `NO_SATISFYING_VERSION`。如果最高版本不兼容但更低版本兼容，选更低版本，并在 warning 里说明“已选择兼容旧版 X，最新 Y 需要宿主 API Z”。这是包管理器的基本行为，不能只报“最新版不兼容”就结束。

### 3.4 环

- 只统计 required 依赖边（含 capability 展开后的提供者边）。
- 发现环 → `CYCLE`，返回环路径，例如 `A → B → A`。
- optional 边不参与拓扑排序；即使形成环，也只记 warning。运行时 `requires` 仍可能互相等待，但 optional 不应进入 `requires`（见 5.3）。
- 已安装的旧插件如果形成环，不阻止启动；只阻止涉及这些节点的新安装/升级。

### 3.5 冲突

- `conflicts` 与 `replaces` 都在最终选择上检查，不在搜索中间态检查（避免误杀可通过换候选解决的组合）。
- 冲突对整个选择集生效：如果已安装的 A 与新选的 B 冲突，且 A 不在本次事务的变更集里，返回 `CONFLICT`，并给出“先卸载 A”或“选择不冲突的版本”两种修复建议。
- 不自动选“移除 A”的方案。移除是用户的显式动作。
- 两个已安装插件冲突时，`lockfile` 仍保留两者；诊断页列出 `conflict_pairs`，市场禁止升级其中任一方，直到用户解除。

### 3.6 多个候选

场景与决策：

| 场景 | 决策 |
|---|---|
| 同 id 多版本 | 选满足约束的最高兼容版；已安装且满足时优先保留 |
| 同名 capability 多提供者 | 已安装且满足者优先；否则最高版本；再按 id 字典序 |
| 多个提供者都已安装 | 服务型 capability：`AMBIGUOUS_PROVIDER`，阻止新安装/升级，要求先停用其一；`hita.ui.*`：允许多个，按 token 独立路由 |
| 多个提供者都已启用（历史数据） | 记 `provider_drift`，不自动停用；禁止涉及该 capability 的新事务 |
| 新旧提供者 capability 不同 | 不视为同一能力；各自独立 |
| 候选版本相同、sha 不同 | `AMBIGUOUS_ARTIFACT`，阻止安装；要求用户选择源或 registry 维护者修复，不按字典序猜 |

运行时一致性检查：事务提交后，对每个 `providerOf` 检查 `PluginHost.hasService` 与 `UiPluginManager` 的可用性。若实际提供者与解析选择不一致，记 `provider_drift`，不自动改锁；下一次安装时以实际提供者优先，避免抖动。

### 3.7 离线与 registry 不可达

解析需要候选元数据。策略：

1. 启动/安装前优先读缓存索引（`IndexCache.load`），标记 `stale = true` 并记录 `savedAt`。
2. 远端索引请求失败：
   - 有缓存且所有 required 节点都能在缓存/已安装里满足 → 继续，UI 显示“离线，使用缓存索引（保存于 …）”。
   - 缓存缺候选 → `OFFLINE_METADATA`，列出缺失的 id/约束，不进入下载。
3. 下载失败：
   - 事务在 staging 阶段中止，已安装状态不变。
   - 若内容寻址缓存（`filesDir/plugin-cache/<sha256>`）已有该 sha → 不访问网络，直接复用。
   - 否则 `OFFLINE_ARTIFACT`，消息包含插件 id、版本、URL、重试次数。
4. 不允许“先装一半，等联网再补”。required 缺一个就整单失败。
5. 不允许用“已安装的旧版本”冒充满足新约束；约束检查始终针对实际安装版本。

### 3.8 lockfile

路径：`filesDir/plugin-state/lock.json`。  
写：临时文件 + `fsync` + `rename`；保留 `lock.json.bak`（上一代）。  
读：主文件损坏时读 `.bak`，并把状态记为 `RECOVERED_FROM_BACKUP`。

结构：

```json
{
  "lockVersion": 1,
  "host": {
    "version": "0.10.5",
    "api": 14,
    "apiAbi": "sha256:…"
  },
  "generatedAt": 1764288000000,
  "plugins": {
    "com.stupidtree.hitax.timetable": {
      "version": "0.2.0",
      "type": "dex",
      "sha256": "…",
      "size": 161000,
      "source": "https://…/index.json",
      "entryClass": "com.stupidtree.hitax.plugin.TimetableCorePlugin",
      "provides": ["hita.core.timetable"],
      "dependencies": [],
      "installedAt": 1764287000000,
      "legacy": false
    }
  },
  "providerOf": {
    "hita.core.timetable": "com.stupidtree.hitax.timetable"
  },
  "optionalMissing": [
    {"id": "com.stupidtree.hita.ui.community", "missing": "hita.core.courseCatalog"}
  ]
}
```

约束：

1. lock 只记录**已安装 artifact 与解析图**，不记录启用/停用。启用状态仍由 `disabled.json` / `UiPluginStore.disabled_ids` / `CompositionStore` 拥有，避免双写冲突。
2. `plugins` 的 key 排序后写入；数组排序后写入。相同状态重复写产生相同字节。
3. 不写设备绝对路径；路径由 id 推导。
4. `source` 记录索引 URL，不记录临时重定向地址。
5. 启动只信 lock + 磁盘校验；registry 索引不参与启动决策。
6. `providerOf` 是诊断与卸载重绑定依据，不是运行时强制。

### 3.9 失败码与提示

| 码 | 触发 | 用户提示（示例） | 可执行修复 |
|---|---|---|---|
| `INVALID_MANIFEST` | 字段缺失/非法 | “插件 X 的清单无效：dependencies 同时指定 id 与 capability” | 联系发布者 |
| `UNKNOWN_PLUGIN` | 依赖 id 不存在 | “缺少插件 X，当前索引没有该条目” | 添加源/检查 id |
| `NO_SATISFYING_VERSION` | 有 id 无满足版本 | “X 需要 Y ^0.3.0，可用版本 0.2.0、0.4.0” | 放宽约束/升级 |
| `MISSING_CAPABILITY` | 无提供者 | “没有插件提供 hita.core.courseCatalog” | 安装提供者/改为可选 |
| `CONFLICT` | 冲突 | “X 与已安装的 Y 冲突：…” | 卸载其一 |
| `CYCLE` | 环 | “循环依赖：A → B → A” | 发布者拆分 |
| `TOO_COMPLEX` | 搜索超过决策上限 | “依赖组合过于复杂，已停止解析” | 缩小范围/报告问题 |
| `HOST_API_TOO_LOW` | requiresApi 高 | “X 需要宿主 API 15，当前 14” | 升级宿主 |
| `HOST_API_TOO_HIGH` | maxHostApi 低 | “X 最高支持宿主 API 14，当前 15” | 升级插件 |
| `ABI_MISMATCH` | apiAbi 不同 | “X 基于旧 ABI，需更新版本” | 升级插件 |
| `SDK_TOO_LOW` | minSdk 高 | “X 需要 Android 26，当前 23” | 换设备/旧版 |
| `COMPOSE_MISMATCH` | Compose 版本 | “X 基于 Compose 1.8，宿主 1.9” | 升级插件 |
| `UNSUPPORTED_TYPE` | required apk | “APK 插件不能被自动安装” | 手动安装 |
| `EXCLUDED_BY_SAFETY` | required 节点被 kill switch 排除 | “X 已被宿主安全开关停用，不能作为依赖安装” | 解除安全开关 |
| `AMBIGUOUS_ARTIFACT` | 同 id/版本多源 sha 不同 | “X 0.2.0 在不同源上的校验值不一致” | 选择可信源 |
| `AMBIGUOUS_PROVIDER` | 服务型 capability 多个 enabled 提供者 | “hita.core.timetable 同时由 X、Y 提供” | 停用其一 |
| `BLOCKED_BY_DEPENDENTS` | 卸载/停用被依赖 | “X 被 Y 依赖（^0.2.0）” | 级联或先处理 Y |
| `TRUST_REQUIRED` | 未验证 dex | “X 未验证，需手动确认安装” | 确认/加白名单 |
| `OFFLINE_METADATA` | 索引不可达且无缓存 | “离线，无法获取 X 的版本信息” | 联网/添加本地源 |
| `OFFLINE_ARTIFACT` | 下载失败 | “下载 X 失败：…” | 重试 |
| `INTEGRITY` | sha/size 不符 | “X 校验失败：期望 …，实际 …” | 重试/换源 |
| `BUSY` | 已有事务 | “另一个安装正在进行” | 等待 |
| `ROLLED_BACK` | 事务失败已回滚 | “安装失败，已恢复到安装前状态：…” | 按原因处理 |
| `RECOVERY_REQUIRED` | 恢复未完成 | “上次安装未完成，已恢复旧版本” | 重新安装 |

UI 必须显示结构化错误，不只显示 `Throwable.message`。`ResolutionError` 至少包含 `code`、`pluginId`、`requirement`、`available`、`hint`。

### 3.10 确定性验证

测试用 golden 文件：

- 同一份索引 + 同一组 installed + 同一请求，连续跑 100 次，plan 的 JSON 序列化逐字节相同。
- 打乱索引数组顺序、`plugins` map 的插入顺序，结果不变。
- 打乱候选来源顺序，只在 sourcePriority 相同时允许结果变化；测试固定 sourcePriority。
- 版本比较表覆盖：`0.1` vs `0.1.0`、`1.0.0-beta.2` vs `1.0.0`、`^0.x`、`~0.x`、并集、交集、非法范围。

---

## 4. 安装事务

### 4.1 事务边界

一次事务 = 一次用户动作产生的完整变更集：

- 单插件安装（含 required 依赖）。
- 单插件升级（含被牵连的 provider/consumer）。
- 批量更新（多个根）。
- preset 应用（所有 refs + 依赖）。
- 级联卸载（多个节点，逆拓扑）。

不进入事务的动作：启用/停用单个已安装插件、修改 preset 布局、清理缓存。这些仍走现有路径。

### 4.2 状态机

```text
IDLE
 │ begin(request)
 ▼
RESOLVING ──失败──> FAILED（无副作用）
 │ 成功
 ▼
CONFIRMING（UI；可取消）
 │ 用户确认
 ▼
STAGING ──失败──> FAILED（清理 staging）
 │ 全部 artifact 就绪
 ▼
PREPARED（写 journal）
 │
 ▼
APPLYING（拓扑安装/升级，逐步写 journal）
 │
 ▼
VERIFYING（host/UI 可用性）
 │ 失败
 ├──────────────> ROLLING_BACK
 ▼
COMMITTING（写 lock.tmp → rename）
 │ 失败
 ├──────────────> ROLLING_BACK
 ▼
COMMITTED（删 journal/快照）
```

`ROLLING_BACK` 成功 → `ROLLED_BACK`，对外返回 `ROLLED_BACK` + 原始错误。回滚本身失败 → `RECOVERY_REQUIRED`，保留 journal，下次启动继续；同时把插件标记为停用，避免半坏状态参与路由。

状态与 journal 的对应：

| 状态 | journal.phase | 是否已改磁盘 | 恢复动作 |
|---|---|---|---|
| RESOLVING / CONFIRMING | 无 | 否 | 无 |
| STAGING | 无 | 仅 `.staging-*` | 启动清理 |
| PREPARED | `PREPARED` | 否 | 删快照/journal |
| APPLYING | `APPLYING` | 是 | 按 done 步骤逆序回滚 |
| COMMITTING | `COMMITTING` | 是，lock 可能已换 | 校验 lock.tmp/主文件；不确定则回滚 |
| COMMITTED | 无 | 是 | 正常启动 |

### 4.3 磁盘布局

```text
filesDir/
├── runtime-plugins/                 # 现有 dex
│   ├── installed.json               # 兼容镜像
│   ├── disabled.json
│   └── <id>/plugin.dex
├── ui-plugins/                      # 现有 UI
│   └── <id>/plugin.apk
├── plugin-cache/                    # 新增：内容寻址
│   └── <sha256>                     # dex 或 apk，只读
└── plugin-state/                    # 新增
    ├── lock.json
    ├── lock.json.bak
    ├── transaction.json
    └── txn/<txId>/
        ├── before.json              # 安装前状态快照
        ├── <id>/                    # 旧插件目录硬链接/拷贝
        └── ui-prefs.json            # UiPluginStore 快照
```

`plugin-cache` 的淘汰：

- 不淘汰当前 lock 里引用的 sha。
- 不淘汰上一代 lock 引用的 sha（支持回滚）。
- 其余按最后访问时间 LRU，上限 256 MB；达到上限时先删最旧。
- 缓存文件只读；`PluginInstaller` 使用硬链接落入 staging，失败时回退为拷贝。

### 4.4 步骤

#### 4.4.1 解析

见第 3 节。解析期间不持有文件锁；解析完成后重新读一次 lock/installed，若与解析输入不一致（另一个事务完成），重新解析一次，仍不一致则 `BUSY`。

#### 4.4.2 确认

UI 展示：

- 根插件与 required 依赖（不可取消）。
- optional 依赖（默认不勾选；用户可勾选）。
- 总下载体积（size 之和，未知显示“未知”）。
- 权限并集。
- 未验证插件（dex）需要单独确认。
- 冲突/替换项（`replaces`）需要单独确认。

取消 → 无副作用。

#### 4.4.3 staging

1. 为每个待安装节点准备 artifact：
   - 若 `plugin-cache/<sha>` 存在且 size/sha 匹配 → 直接硬链接到 `.staging-<id>/`。
   - 否则下载（最多 3 路并发，沿用现有 `materializeInstalls` 的做法），先写 `.part`，完成后校验 sha/size，再改名为缓存。
2. UI APK 额外校验：
   - `assets/plugin.json` 可解析。
   - 内嵌 `id`、`version`、`type` 与索引一致。
   - `entryClass` 存在。
   - 内嵌清单的 `dependencies` 与索引一致；不一致 → `INVALID_MANIFEST`（索引被篡改或发布错误）。
3. dex 没有内嵌清单。校验只能依赖索引的 sha256。为了降低风险，要求 dex release 同时发布 `plugin.json` 资产；CI 校验它与索引一致。运行时无法从 dex 内部读取，这一点必须写进边界。
4. staging 失败：删除所有 `.staging-*`，不改 lock/installed。

#### 4.4.4 apply

按 plan 的拓扑序（provider 在前）执行：

1. 对每个节点，若磁盘上已有相同 sha 且 host 已安装同版本 → 跳过（幂等）。
2. 记录 `before`：目标 id 的目录快照、`installed.json`/`ui_plugins` 记录、disabled 状态。
3. 调用现有执行器：
   - dex：`PluginInstaller.installPrepared(prepared)`（由 `prepare` + `attach` 拆出；保留单插件原子性）。
   - ui：`UiPluginManager.installFileFromTransaction(...)`（现有 `installFile` + 事务快照）。
4. 依赖节点安装后立即启用（required provider 必须启用；optional provider 保持原状态）。
5. 每一步完成后更新 journal 的 `done` 与 `steps`。

运行时 `requires` 的展开：

- 对每个节点，`runtimeServices` = `legacyRequiresServices` ∪ required capability 的必需服务集合。
- optional capability 的服务不进入 `requires`，避免宿主无限等待。
- dex 节点把 `runtimeServices` 写进 `PluginDescriptor.requires`。
- ui 节点把 `runtimeServices` 写进 `InstalledUiPlugin.requiresServices`，把显式 id 依赖写进 `requiresPlugins`。

这样安装顺序（provider 先）与运行时等待（服务出现后激活）一致；不会出现安装成功但一直 waiting。

服务实例刷新：provider 升级/替换会注册新的服务实例，已启用的 dependent 可能缓存了旧实例。事务必须在 provider 变更后按逆拓扑重载这些 dependent：dex 执行 `uninstall` + `install`，ui 发 `reloadUi` 并让当前页面重新取服务。无法安全重载的 dependent（没有无状态入口）阻止 provider 升级，提示用户重启宿主；不允许带着旧实例继续运行。

#### 4.4.5 verify

逐节点检查：

1. dex：`host.isInstalled(id)` 为 true；若 `host.isWaiting(id)` 为 true，说明 required 服务没齐 → 失败。
2. dex：`provides` 中除 `hita.ui.*` 外的能力，其必需服务在 `host.hasService` 中为 true。`hita.ui.*` 不要求服务。
3. ui：`UiPluginManager.compatibility(record).satisfied` 为 true；`isUsable(record)` 为 true；`provides` 的 `hita.ui.*` token 可被路由。
4. 文件：sha256 与 lock 草稿一致；APK/dex 只读位正确。
5. 冲突：实际启用集合里没有 `conflicts` 对。

任一失败 → 回滚。不要把“等待中”当成成功。

#### 4.4.6 commit

1. 生成新的 lock 草稿（内存）。
2. 写 `lock.json.tmp`，`fsync`，`rename` 到 `lock.json`；旧文件先复制为 `.bak`。
3. 写 `installed.json` 镜像（P2 过渡期）；写入改为 tmp + rename，避免崩溃留下半截 JSON。UI 记录已由 `UiPluginStore` 写入，恢复时用 `commit()` 而不是异步 `apply()`。
4. 删除 journal 与 `txn/<txId>`。
5. 返回成功。

commit 的失败点只有文件写入。写入失败 → 回滚（包括恢复旧 lock）。不要在 commit 之后再做可能失败的事。

### 4.5 回滚

逆序执行 journal 里 `done = true` 的步骤：

1. 恢复 `installed.json` / `ui_plugins` / disabled 状态快照。
2. 对每个被替换的 id：删除新目录，把 `txn/<txId>/<id>` 快照移回原位（硬链接已保留旧 inode）。
3. 对新增的 id：删除目录与记录。
4. 重新装载旧 dex（`PluginInstaller.restoreOne`）与旧 UI 记录；UI 不需要立即实例化。
5. 恢复旧 lock（若 commit 已部分完成）。
6. 删除 journal/快照。
7. 记录 `rollbackFailures`；任何一步失败 → 保留 journal，状态 `RECOVERY_REQUIRED`。

回滚不删除 `plugin-cache`；缓存是安全资产。回滚不调用 `purgeData`。

### 4.6 崩溃恢复

启动顺序（`HApplication`）：

```text
1. DependencyRecovery.recover()        # 读 journal + lock
2. PluginInstaller.restore()           # 现有 dex 恢复
3. replayActivePreset()                # 现有启动对账（只 enable/disable）
```

`recover()` 的分支：

| journal | 条件 | 动作 |
|---|---|---|
| 不存在 | — | 校验 lock 与磁盘；修复不一致 |
| `PREPARED` | 无 mutation | 删除 staging/快照/journal |
| `APPLYING` | 有 done 步骤 | 逆序回滚；恢复 before 快照；删除 journal |
| `APPLYING` | 无 done 步骤 | 等同 PREPARED |
| `COMMITTING` | `lock.json` 与草稿一致 | 视为已提交；删 journal/快照 |
| `COMMITTING` | 无法判断 | 回滚；旧 lock 恢复 |
| 损坏 | JSON 解析失败 | 不猜测；把 `.staging-*`/`txn` 移到 `quarantine/`，按 lock + 磁盘继续；记 `journal_corrupt` |

lock 与磁盘不一致的处理：

- lock 有条目、磁盘缺文件/sha 不符 → 从 lock 移除该条目，记录 `artifact_missing`，插件目录移到 `quarantine/<id>`，不自动删除用户数据。
- 磁盘有插件、lock 无条目 → 视为 legacy 安装，合成条目（sha 从磁盘算），不卸载。
- 两者版本不同 → 以磁盘为准，重写 lock，记录 `drift`。
- `providerOf` 指向缺失节点 → 重新选择已安装提供者；没有则删映射并记 warning。
- `lock.host.api` 或 `lock.host.apiAbi` 与当前宿主不同 → 对每个条目重跑 `PluginCompatibility`；不兼容的停用并记 `host_changed`，不删除文件，不自动降级。宿主降级时尤其要执行这一步。

恢复过程不联网、不安装。

### 4.7 并发

- `PluginDependencyManager` 是进程单例，内部 `ReentrantLock`/`Mutex` + 单线程 executor。
- 一次只允许一个事务。第二个请求立即返回 `BUSY`，不排队（P1）；P2 可选 FIFO 队列，队列长度 1。
- UI 在事务期间禁用安装/更新/卸载/切换 preset 按钮，并显示当前阶段。
- 单插件内部下载并发 3 路，属于同一个事务。
- 不跨进程加锁。当前 App 单进程；如果未来引入 `:plugin` 进程，再补文件锁与进程间状态同步。
- `replayActivePreset()` 与事务互斥：启动期先恢复，再对账；运行期事务进行时不允许切 preset。

### 4.8 与现有安装器的改造点

`PluginInstaller`：

```kotlin
// 新增，不改变现有 install/prepare/attach 的语义
fun snapshot(id: String, dest: File): PluginSnapshot?
fun restoreSnapshot(snapshot: PluginSnapshot)
fun installPrepared(prepared: PreparedArtifact.Dex)
```

- 事务在调用 `installPrepared` 之前自行快照旧目录，提交后统一清理快照。`installPrepared` 内部仍走 `attach`，不改变 `.backup-<id>` 的现有生命周期；这样单插件失败路径与现在完全一致，跨插件回滚由事务层负责。
- `restore()` 增加从 lock 读取的入口（P2），但保留 `installed.json` 兼容。

`UiPluginManager`：

```kotlin
fun installFileFromTransaction(file: File, expectedSha256: String, snapshot: UiSnapshot): InstalledUiPlugin
fun snapshot(id: String): UiSnapshot?
fun restoreSnapshot(snapshot: UiSnapshot)
```

- `installFile` 现有的 `plugin-old.apk` 备份可以保留；事务快照是第二层保护，覆盖“安装成功后、commit 前进程死亡”的窗口。

`PluginMarketViewModel`：

- `install(entry)` / `installUiPluginFromUrl` / `updateAll` / `applyPreset` 改为调用 `dependencyManager`，不再直接调 installer。
- 保留现有 `message`、`applyProgress`，新增 `installPlan`、`installPhase`、`installErrors` 三个 LiveData。
- `setMarketEnabled` / `setUiPluginEnabled` 保留；依赖检查放在 manager 的 `checkEnable`。

`PluginCatalogRepository`（新增）：

- 作为索引读取的唯一入口：原始 JSON 先交给 `ManifestCodec` 解析成 `PluginManifestV2 + Artifact`，缺失/旧版回退到 `MarketPlugin` / `UiMarketPlugin`。
- 市场 UI 继续使用现有模型；resolver 不依赖 Gson 的 `MarketPlugin`，避免两套 schema 漂移。
- 负责缓存索引、标记 stale、按 source 合并候选，不负责下载。

`HApplication`：

- 在 `PluginInstaller.restore()` 之前调用 `DependencyRecovery.recover(this)`。
- 初始化 `PluginDependencyManager`，注入 `PluginHost`、`PluginInstaller`、`UiPluginManager`、`IndexCache`、`PluginTrustStore`。
- 保持 `installAllWithDescriptors` 在恢复之前不变。
- `restore()` 之后统计 `host.waitingPlugins()`：写入诊断与 `composition.json`，UI 不路由这些插件；不自动停用，不阻塞启动。

`PluginHost`：

- 不改激活算法。
- 只增加只读诊断：`waitingPlugins()`、`serviceProviders()`（已有 `serviceProviders` 私有，可暴露只读快照）。
- `PluginDescriptor` 不增加依赖图字段；依赖图属于 resolver/lock，运行时仍是服务名。

`Composition`：

- P1 不接 preset；P3 新增 `CompositionTransaction` 适配器：把 `CompositionAction.Install` 集合交给 manager 一次解析/安装，再交给 `CompositionReconciler` 做 enable/disable。现有 `CompositionReconciler.executePrepared` 保留，避免一次性重写。
- `CompositionReport` 增加 `dependencyReport` 字段（可选），不改变现有字段语义。

### 4.9 事务契约

```kotlin
class PluginDependencyManager(...) {
    /**
     * 前置：
     * - mode != OFF
     * - 没有进行中的事务
     * - request.roots 非空，所有 root 有明确 id
     * 后置（成功）：
     * - lock 包含 roots 与 required 闭包，sha 与磁盘一致
     * - 每个节点已按策略启用；required 依赖已启用
     * - journal 与 txn 目录已删除
     * 后置（失败）：
     * - 已安装集合、启用状态、lock 与调用前一致
     * - staging 与 txn 已清理，或保留给下次恢复
     * 不变式：
     * - 同一时刻最多一个事务
     * - 只有 commit 会替换 lock
     * - 回滚不删除 plugin-cache，不调用 purgeData
     * 违约：
     * - 无法回滚 → RECOVERY_REQUIRED，插件停用，保留 journal
     */
    fun install(request: InstallRequest): InstallResult
    fun uninstall(request: UninstallRequest): UninstallResult
    fun recover(): RecoveryReport
}
```

---

## 5. 自动安装、升级、卸载策略

### 5.1 单插件安装

用户点“安装”：

1. 根 = 选中的 id + 精确版本（`MarketVersionAction` 已支持选旧版本）。
2. 解析 required 闭包；optional 默认不装（`policy.installOptional = false`）。
3. 确认页展示 required（锁定）、optional（可勾选）、体积、权限、信任状态。
4. required 失败 → 整单失败，不安装任何东西。
5. optional 勾选后失败 → 警告，继续安装；lock 的 `optionalMissing` 记录。
6. 根插件未验证（dex）→ 需要用户明确确认；required 依赖里含未验证 dex → 同样需要确认，不能静默。
7. 安装成功后，根插件启用；required provider 如果原本停用，自动启用并提示“已启用依赖 X”；optional provider 不自动启用。

### 5.2 升级

单插件升级：

1. 解析新版本 + 新依赖。
2. 检查反向依赖：所有已安装且依赖该 id/capability 的插件，其约束是否仍被新版本满足。
   - 全部满足 → 继续。
   - 有不满足 → 尝试在同一次事务里升级这些消费者（如果请求允许）。
   - 不能修复 → `CONFLICT`/`NO_SATISFYING_VERSION`，列出“需要同时升级 X”。
3. 拓扑顺序：provider 先升级，consumer 后升级。不要先升 consumer 再升 provider，否则中间态 verify 会失败。
4. 版本约束变化：
   - 新版本收紧约束 → 按第 2 步检查。
   - 新版本放宽约束 → 不自动卸载不再需要的依赖；留到用户手动清理。
   - 新版本新增 optional 依赖 → 默认不装；UI 提示可用增强。
5. 不允许自动降级。用户选择旧版本时，`MarketVersionAction` 返回 INSTALL，事务按“显式降级”执行，但必须：
   - 反向依赖检查通过；
   - 用户确认“降级”；
   - lock 记录 `downgradedFrom`。
6. `yanked` 版本不能作为升级目标；已安装的 yanked 版本不强制升级，但在市场标记“已撤回”，并提供升级建议。
7. 批量更新 = 多个根的一次事务；任一 required 失败整单回滚，不允许“成功 3 个失败 2 个”的部分更新（可选更新可以单独重试）。现有“更新完成：成功 N，失败 M”的行为在 P3 改为事务语义。

### 5.3 卸载

卸载前计算反向闭包：

```text
dependents(target) = { p | p 已安装且 p 的 required 依赖由 target 满足 }
```

规则：

1. 有 required dependents → 默认阻止，返回 `BLOCKED_BY_DEPENDENTS`，列出依赖者与约束。
2. 用户选择“级联卸载” → 逆拓扑卸载：先卸载依赖者，再卸载 target；一次事务；任一失败整单回滚。
3. 只有 optional dependents → 不阻止，警告“卸载后 X 将降级”；卸载后更新 lock 的 `optionalMissing`。
4. 目标被当前 preset 的 required ref 引用 → 阻止，提示“先切换/修改整合包”。不自动改 preset。
5. 目标被 `CompositionStore` 的 safety kill switch 停用 → 允许卸载，但保留 kill switch 记录（避免重装后自动启用）。
6. 目标有替代提供者（另一个已安装插件提供同一 capability）→ 允许卸载；lock 重新绑定 `providerOf`；依赖者的 `requiresServices` 不变（服务名相同），运行时由新提供者接管。必须在事务内 verify 新提供者可用，并按 4.4.4 的规则重载 dependent，避免旧服务实例残留。
7. 卸载默认不 purge 数据。用户勾选“同时清除数据”才调用 `purgeData`；级联卸载时对每个节点分别询问，不默认勾选。
8. 卸载不自动卸载“不再被需要的依赖”。依赖清理是独立动作（`prune`），默认关闭；未来可在设置里提供“清理未使用依赖”，但必须列出清单并确认。
9. 旧插件若有无法映射到 capability 的 `legacyRequiresServices`，lock 无法完成反向依赖判定；卸载时给出“存在无法追踪的旧依赖”警告，并在诊断里列出服务名。不能假装已经检查干净。

### 5.4 启用/停用

停用一个 provider：

- 有 required dependents 处于启用状态 → 阻止，列出依赖者。
- 只有 optional dependents → 允许，警告降级。
- 没有 dependents → 允许。

启用一个插件：

- 先检查其 required 依赖是否都已启用；缺一个 → 阻止，提示“先启用 X”，不自动启用（启用是轻量动作，但静默启用会改变用户意图）。
- 例外：安装事务内的 required provider 自动启用，因为用户已经确认了整单。

UI 插件与 dex 插件同样处理。`PluginHost.isWaiting` 的插件在诊断页标为“等待依赖”，不参与 UI 路由；`UiPluginManager.compatibility` 已经做到 required 不满足不路由。

### 5.5 preset 与单插件安装的差异

| 维度 | 单插件 | preset |
|---|---|---|
| 根集合 | 1 个 | preset 的所有 refs |
| 原子性 | 整单 | 整单（P3 起） |
| required 语义 | 依赖图 required | preset ref `required` + 依赖图 required |
| optional | 默认不装，可勾选 | preset ref `required:false` 失败不阻塞；依赖图 optional 默认不装 |
| 版本 | 用户选中的精确版本 | ref 的 `version` pin；没有则最新兼容 |
| 未验证 dex | 用户确认 | 现有规则：未验证不静默安装；P3 保持 |
| 切换旧 preset | 不适用 | 只停用旧 preset 独有项，不卸载 dex；保留用户数据 |
| 卸载 | 反向依赖检查 | 切换不卸载；显式“移除 preset 插件”才走卸载 |
| lock | 更新涉及节点 | 更新所有根 + 依赖闭包；记录 preset id 与 pin |

preset 的应用流程（P3）：

1. 解析 preset 的所有 refs（required 与 optional 一起），带上 pin。
2. 任一 required 根失败 → 不改变当前组合（现有 `CompositionResolver` 的 `blockingRequiredMissing` 语义保留）。
3. optional 根失败 → 记 warning，继续。
4. 安装/升级计划交给事务；事务成功后，再执行 `CompositionReconciler` 的 enable/disable（只对已安装项）。
5. 旧 preset 独有项：UI/builtin 停用，dex 保留（现有行为）。依赖闭包里不再被需要的插件不自动卸载。
6. 写 `PresetStateStore` 与 lock 的 preset 段。

`CompositionStore.record(plan, state)` 与 `PresetStateStore.activeId` 必须在事务 commit 之后写。现有 `applyPreset` 在安装前就写 plan；P3 适配器要把它移到成功路径，并在失败时恢复旧值。否则事务回滚后，`composition.json` 会指向一个从未装成的组合。

---

## 6. 现有插件迁移

### 6.1 迁移对象

| 批次 | 对象 | 数量 | 说明 |
|---|---|---:|---|
| Provider | timetable/eas/resource/theta/user core | 5 | 现有 dex，补 `provides` 与 `plugin.json` 资产 |
| Provider 扩展 | campus/todo | 2 | 现有 dex，补 `provides` |
| Consumer 硬依赖 | ui-timetable、ui-compare、ui-credit、ui-group、ui-share、ui-live、ui-reminder | 7 | 依赖 `hita.core.timetable`（live/reminder 另有宿主能力） |
| Consumer 硬依赖 | ui-eas、ui-score、ui-training | 3 | 依赖 `hita.core.eas` |
| Consumer 硬依赖 | ui-resource | 1 | 依赖 `hita.core.resource` |
| Consumer 硬依赖 | ui-theta | 1 | 依赖 `hita.core.theta` |
| Consumer 硬依赖 | ui-user | 1 | 依赖 `hita.core.user` |
| Consumer 软依赖 | ui-ai | 1 | timetable/eas/resource 全部 optional；缺任何一个只隐藏对应工具 |
| Consumer 软依赖 | ui-community | 1 | `hita.core.courseCatalog` optional（当前无提供者） |
| Consumer 宿主能力 | ui-appearance | 1 | `hita.host.theme` |
| 独立 | ui-announcement、ui-homework、ui-links、ui-news、ui-notice、ui-update | 6 | 无依赖 |

合计 22 UI + 7 dex（5 core + 2 扩展）。

`ui-campus`、`ui-todo`、`ui-mudpig` 是 registry 的手工/外部条目，不进入官方 22 的批次；它们的清单可以按同一 schema 校验，但不强制本次迁移。

### 6.2 批次与门禁

#### M0：只读基础设施

- 新增 `:plugin-resolver`、`ManifestCodec`、`CapabilityCatalog`。
- registry 增加 v2 字段的**双写**（保留全部旧字段），但 `dependencies` 为空。
- `update_registry.py` 改为复制完整清单字段，并调用校验。
- 宿主增加 `DependencyMode.SHADOW`：解析、记录、对比，不影响安装。

验收：29 个官方清单通过 schema；6 个 preset 的解析在 SHADOW 模式下与现有安装集合一致；无 lock 写入；无行为变化。

风险：schema 校验过严会卡住发布。缓解：先 `warn` 模式，M0 结束前切 `error`。

#### M1：provider 先行

- 5 个 core 补 `provides`：

| 插件 | capability |
|---|---|
| timetable-core | `hita.core.timetable` |
| eas-core | `hita.core.eas` |
| resource-core | `hita.core.resource` |
| theta-core | `hita.core.theta` |
| user-core | `hita.core.user` |
| campus | `hita.core.campus` |
| todo | `hita.core.todo` |

- dex release 同时上传 `plugin.json` 资产。
- registry 条目从 release 的 `plugin.json` 读取并校验，而不是手写。
- 当前 `update_registry.py` 只刷新 UI，dex 条目是手工维护的；M1 必须补一个 dex 刷新/校验脚本，把所有 7 个 dex 的 release 资产（`.dex` + `plugin.json` + sha256）纳入自动校验。不要继续手写 dex 字段。
- 版本按 patch 递增发布；不复用已发布 tag。当前已发布版本作为基线：timetable 0.2.0、eas 0.3.5、resource 0.1.0、theta 0.1.3、user 0.1.1、campus 0.1.0、todo 0.1.0。

验收：新宿主能解析出 7 个 provider 的 capability；旧宿主仍能安装（未知字段被忽略）；`provides` 与实际 `host.hasService` 一致。

风险：manifest 与二进制不一致。缓解：安装后 verify 检查 `provides` 的必需服务是否真的注册；不一致则拒绝该版本并标记 registry 错误。

#### M2：consumer 硬依赖

按组发布，组内可并行，组间串行：

1. timetable 组：ui-timetable、ui-compare、ui-credit、ui-group、ui-share、ui-live、ui-reminder。
2. eas 组：ui-eas、ui-score、ui-training。
3. resource → theta → user。
4. 每组的清单加 `dependencies`，并把 `requiresApi` 提升到首个包含 P1 的宿主 API（记为 `H_DEP`，固定为 15）。
5. `provides` 从 `capabilities` 迁移；保留 `capabilities` 一个 minor。

验收：旧宿主（API 14）拒绝新版本并提示升级宿主；新宿主自动安装 required core；卸载 core 被阻止；离线安装 provider 已缓存时成功。

风险：旧宿主用户看到“插件需要新宿主”。缓解：市场在旧宿主上隐藏高于本机 API 的版本（现有版本选择器已支持），或显示“需更新宿主”而不是失败弹窗。

#### M3：consumer 软依赖与独立项

- ui-ai：timetable/eas/resource 全部 optional；任一缺失只隐藏对应工具，聊天入口保持可用。
- ui-community：`hita.core.courseCatalog` optional；在提供者出现前保持空态。
- ui-appearance：`hita.host.theme`；宿主能力不产生安装。
- 6 个独立 UI：只加 `schema/type/provides`，无依赖。
- 上述 optional 与宿主能力声明同样是非空 `dependencies`，触发第 9 节门禁：ui-ai / ui-community / ui-appearance 必须先 target 到 15，再发布带依赖版本；当前 API14 版本保持无依赖。

验收：optional 缺失时 UI 正常降级；lock 的 `optionalMissing` 正确；不出现“等待依赖”导致的空白页。

#### M4：preset pin 与清理

- 6 个 preset 增加 `schema:2`、`allowReplace:false`；复刻型 preset（hita-android-3.1.2/3.3.1、cakeni）对关键 core 与 UI 加精确 `version`。
- registry 的 `versions[]` 保留旧版本，`yanked` 标记问题版本。
- 宿主在连续两个 minor 后停止写 `installed.json`，只读迁移；再下一个 minor 删除旧写路径。

验收：同一 preset 在干净设备与升级设备上得到同一 lock（除 `installedAt`）；回滚 preset 不卸载用户数据；旧版本仍可下载。

### 6.3 双读与旧版本保留

宿主读取顺序：

```text
lock.json 存在
 ├─ 条目完整 → 以 lock 为准，磁盘校验
 └─ 缺失/损坏 → 读 installed.json + UiPluginStore，合成 legacy lock
lock.json 不存在
 └─ 读旧存储，首次成功事务后写 lock
```

写入顺序（过渡期）：

```text
1. 先写旧存储（installed.json / UiPluginStore），保持旧路径可用
2. 再写 lock
3. 旧存储写失败但 lock 成功 → 记录 drift，下次启动修复
```

不要求旧宿主读 lock；旧宿主继续读旧存储。新宿主的 lock 是新增文件，不影响旧宿主。

registry 版本保留：

- `versions[]` 至少保留当前大版本的所有已发布版本。
- 删除版本只允许用 `yanked:true`，不删除 URL；否则旧 lock 回滚会 404。
- `plugin-cache` 已缓存的 artifact 不受 registry 影响。

### 6.4 SDK / ABI 发布顺序

决策：`CapabilityCatalog` 放在 `:plugin-resolver`（宿主侧），不加入 `:api`。capability 名称通过 `plugin-sdk` 的 `capabilities.json` 与文档发布，插件清单直接写字符串。这样不需要为了依赖管理改变任何 `:api` 公共签名，避免 ABI 指纹变化把存量插件拒掉。

`HITA_API_VERSION` 仍从 14 提到 15，只作为“宿主支持依赖管理”的闸门；它不新增 API 符号。发布顺序：

1. 宿主发布 `HITA_API_VERSION = 15` 的版本，包含 P1（ENFORCE_REQUIRED）。确认 ABI 工具对常量值的处理；如果 ABI 指纹因此变化，重新生成指纹并在发布说明中标注，现有清单没有 `apiAbi` 字段，不受影响。
2. `plugin-sdk` 发布 `capabilities.json` 与能力表文档；不需要新的 ABI 坐标，除非某个插件真的使用了新符号。
3. registry 发布 v2 双写索引，先只补 provider 的 `provides`。
4. 5 个 core 与 campus/todo 发布补 `provides` 的 patch 版本。
5. 依赖型 consumer 发布新版本，`requiresApi >= H_DEP`（15），作为“旧宿主不要装”的闸门。
6. preset 最后发布 pin。

如果某插件确实要在代码里引用 capability 常量，再把它放进 `:api` 并走一次正常的 API/ABI 发布；依赖管理本身不要求这一步。

### 6.5 回滚

| 层级 | 手段 |
|---|---|
| 单插件 | 市场选择旧版本 → 显式降级事务；lock 记录 `downgradedFrom` |
| 单插件紧急 | `CompositionStore` kill switch 停用；不删文件 |
| registry | revert `index.json` 提交；把问题版本标 `yanked`；保留 URL |
| preset | revert preset 提交；用户切回旧 preset；不自动卸载 |
| 宿主 | 回滚 APK；旧 lock 仍可读（lockVersion 向后兼容） |
| 数据 | 不自动迁移/删除；回滚不调用 `purgeData` |

回滚后必须验证：`lock` 与磁盘一致、`providerOf` 指向存在的插件、没有 required 依赖悬空。启动恢复会做这三件事。

---

## 7. 插件开发规范

### 7.1 版本规则

1. 新发布使用 SemVer：`MAJOR.MINOR.PATCH`。
2. 破坏 `:api` 契约或 capability 语义 → MAJOR。
3. 新增能力、向后兼容的服务方法 → MINOR。
4. 修 bug、仅元数据 → PATCH。
5. 清单变更（依赖、provides、权限）也必须发新版本；已发布 artifact 不可变。
6. 不复用 tag；不覆盖 release 资产；旧版本 URL 永久保留。
7. `requiresApi` 写“实际使用的最高 API”，不是宿主当前版本。只用了 API 12 的符号就写 12。
8. 依赖型 UI 的 `requiresApi` 不得低于 `H_DEP`，否则旧宿主会装出半套依赖。

### 7.2 依赖声明

1. 优先依赖 capability，不依赖插件 id。只有“必须绑定这个实现”时才用 id。
2. required 只用于“缺了就无法渲染/工作”。可降级的入口用 optional。
3. 约束尽量宽：`^0.2.0` 而不是 `=0.2.0`；只有复刻型 preset 才精确 pin。
4. 不声明宿主已经保证的能力。`hita.host.environment`、`hita.host.theme` 等服务由 `HostProfile` 直接视为可用；API14 版本不要显式声明，否则会触发第 9 节的门禁。只有已经 target 到 15、并且确实需要把宿主能力画进依赖图时，才声明 `hita.host.*`。
5. 不声明自己提供的 capability 作为依赖。
6. optional 依赖不得在代码里假定一定存在；必须走空态。
7. 依赖的 capability 必须出现在宿主能力表或某个 registry 插件的 `provides` 中；否则 CI 失败。
8. 不通过反射、全局单例、静态变量获取其它插件；只通过 `PluginContext.service` / `PluginUiHost.service`。

### 7.3 capability 命名

| 前缀 | 所有者 | 示例 |
|---|---|---|
| `hita.host.*` | 宿主 | `hita.host.theme` |
| `hita.core.*` | 官方 core（registry 白名单） | `hita.core.timetable` |
| `hita.ui.*` | 官方 UI 路由 | `hita.ui.homework` |
| 反向域名 | 第三方 | `com.example.cap.foo` |

禁止：大写、空格、版本号、下划线开头、`hita.` 下的非白名单名称。

### 7.4 禁止隐式服务

现状是插件直接 `service(X.KEY)`，缺了返回 null。新规范要求：

1. 每个 `service(KEY)` 调用必须在清单里有对应的 required/optional 依赖（通过 capability 映射）。
2. CI 用 AST/正则扫描插件源码里的 `service(...KEY)`，与 capability 表的服务集合比对；未声明的 key → 失败。
3. 运行时 `PluginContext.service` 保持返回 null（不抛），但 `PluginDiagnostics` 记录“访问了未声明服务”的 warning；P2 起在 debug 构建中把 warning 升级为安装失败。
4. 不允许插件在 `install()` 里用 `Class.forName` 加载其它插件类；跨插件只传 DTO 与 id。
5. 不允许用 `provides` 声明一个自己没有注册的服务；安装后 verify 会检查。

### 7.5 UI / core 拆分

- core（dex）：数据、网络、数据库、同步、后台任务；不依赖 Compose，不声明 Activity/Service/Receiver/资源。
- UI（ui APK）：Compose 页面，只通过服务读数据；不直接访问数据库、不持有网络客户端、不声明 Android 组件与资源。
- UI 的 required 依赖只放“没有它页面无法成立”的 core；可选功能用 optional 并渲染空态。
- UI 不因为 core 缺失而崩溃；所有 `service()` 结果都要判空或走兼容层。
- 跨 core 的数据组合放在宿主或新 core，不放在 UI。

### 7.6 测试矩阵

| 维度 | 用例 | 期望 |
|---|---|---|
| 清单 | 缺 id/version/entryClass、非法范围、id+capability 同时出现 | 校验失败，错误码明确 |
| 版本 | `^0.x`、`~0.x`、预发布、legacy `0.1` | 选择结果符合 2.8 |
| 宿主 API | requiresApi 高于/低于、maxHostApi、ABI 不同、minSdk | 拒绝或回退旧版 |
| 依赖 | required 缺失、optional 缺失、capability 多提供者 | 失败/降级/确定性选择 |
| 环 | A→B→A、optional 环 | required 失败；optional warning |
| 冲突 | 已安装冲突、replaces | 阻止并给修复建议 |
| 安装 | 正常、下载失败、sha 错、size 错、磁盘满 | 无半安装 |
| 崩溃 | staging 中杀进程、apply 中杀进程、commit 中杀进程 | 启动后一致 |
| 并发 | 两个安装同时触发 | 一个 BUSY，无交叉写 |
| 卸载 | 有 required dependents、级联、preset required | 阻止/级联/先切 preset |
| 升级 | provider 先升、consumer 约束变紧、降级 | 顺序正确/阻止/显式 |
| 离线 | 无缓存、有缓存、缓存缺 artifact | 明确失败/成功/明确失败 |
| 旧数据 | installed.json only、无 version、无 entryClass | 合成 legacy，不卸载 |

端到端用例（必须存在）：

1. 干净安装 `ui-score` → 自动装 `eas-core` → 打开成绩页 → 卸载 `eas-core` 被阻止。
2. 离线安装 `ui-timetable`，`timetable-core` 已在缓存 → 成功。
3. apply 阶段注入失败 → 旧版本仍在、lock 未变、启用状态未变。
4. apply 后杀进程 → 重启 → 回到安装前或完整安装后，无中间态。
5. preset 切换 required 缺一个 → 当前组合不变。

### 7.7 CI 校验

宿主仓库：

```bash
# 清单与 registry 校验
python3 tools/plugin-manifest/validate.py \
  --registry /path/registry/index.json \
  --host-api 15 \
  --strict

# 解析 dry-run（不联网）
python3 tools/plugin-manifest/resolve.py \
  --registry /path/registry/index.json \
  --preset hita-android-3.3.1 \
  --installed none \
  --json
```

插件仓库（模板里）：

```bash
./gradlew :plugin:validateManifest
./gradlew :ui-plugin:validateManifest
```

校验内容：

1. JSON Schema（`tools/plugin-manifest/plugin-manifest.schema.json`）。
2. id 唯一、版本 SemVer、sha256 格式。
3. `entryClass` 与模块源码中的类名一致（UI 用 APK 内清单，dex 用发布资产）。
4. `provides` 不与宿主保留前缀冲突；第三方不使用 `hita.*`。
5. `dependencies` 的 capability 在 registry 里有提供者，或属于宿主能力表。
6. `requiresApi` 不低于源码使用的 API 符号（ABI 工具已有）。
7. `service(X.KEY)` 扫描结果被依赖声明覆盖。
8. 每个 release 资产附带 `plugin.json`，且与 registry 条目一致。

registry CI：

1. 所有条目通过 schema。
2. `id` 全局唯一；`versions[]` 内版本唯一。
3. `yanked` 不作为默认最新版。
4. `sha256` 与 release 资产一致（下载校验）。
5. `dependencies` 闭包可解析（对每个 preset 跑 dry-run）。
6. 不删除旧版本 URL。

### 7.8 发布检查清单

- [ ] 版本号按 SemVer 递增，tag 与 `version` 一致。
- [ ] `plugin.json` 的 `schema/type/id/version/entryClass` 完整。
- [ ] `requiresApi` 与实际使用的 API 一致；ABI 已重新生成。
- [ ] `provides` 与代码实际注册的服务一致。
- [ ] `dependencies` 的 capability 都有提供者；optional 有降级路径。
- [ ] `permissions` 与实际行为一致。
- [ ] 清单通过 CI；registry dry-run 通过。
- [ ] dex release 上传 `plugin.json` 与 sha256。
- [ ] 旧版本 URL 保留；新版本不覆盖旧 tag。
- [ ] 在 API N-1 与 N 的宿主上各跑一次安装/卸载。
- [ ] 离线安装路径已验证（缓存命中）。
- [ ] 升级路径已验证（旧版本 → 新版本）。
- [ ] 回滚路径已验证（kill switch 或旧版本）。

---

## 8. 与 npm / Cargo / apt 的对比

| 维度 | npm | Cargo | apt | 本项目借鉴 | 不适用 |
|---|---|---|---|---|---|
| 版本范围 | SemVer + 复杂范围 | SemVer + caret | 发行版版本 + 算子 | 子集：`^ ~ >= < = * \|\|` | npm 的 tag/dist-tag、Cargo 的 feature 统一 |
| 依赖类型 | dependencies/dev/peer/optional | normal/build/dev + features | Depends/Recommends/Suggests | required/optional + capability | dev/build 依赖、features |
| 多版本共存 | 允许嵌套 | 允许同 crate 多版本 | 通常单版本 | 禁止，一个 id 一个版本 | 嵌套 node_modules |
| 提供者 | 无虚拟包 | 无（features 近似） | `Provides` 虚拟包 | `provides` capability | apt 的 alternatives 自动切换 |
| 冲突 | peer 冲突 | 版本不兼容 | `Conflicts`/`Breaks`/`Replaces` | `conflicts`/`replaces` | apt 的自动 removals |
| 锁文件 | package-lock | Cargo.lock | 无（dpkg 状态） | lock.json + sha | Cargo 的 checksum 只覆盖 crate |
| 脚本 | pre/postinstall | build.rs | maintainer scripts | 禁止 | 任意代码执行 |
| 离线 | cache/offline | vendor/--offline | 本地 deb 缓存 | 索引缓存 + 内容寻址 | 完整的 vendor 目录 |
| 隔离 | 无 | 无 | 系统级 | 同进程，无隔离 | 沙箱/容器 |

具体借鉴：

- npm：lockfile 的“解析一次、后续按锁安装”与 `optionalDependencies` 的失败不阻塞。
- Cargo：确定性解析、`--locked` 语义（lock 与清单不一致时拒绝）、精确的 SemVer 比较。
- apt：`Provides`/`Conflicts`/`Replaces` 的表达力；卸载时的反向依赖检查；`yanked` 类似“版本被撤回但已安装保留”。

明确不照搬：

- npm 的 `node_modules` 嵌套与多版本共存：Android 同进程，类加载器隔离代价高，且服务注册是全局的。
- Cargo 的 feature 统一：会让同一插件在不同消费者下行为不同，难以诊断。
- apt 的 maintainer scripts：安装时执行任意脚本，与“清单只读、安装可审计”冲突。
- 任何“自动修复冲突”的策略：本项目只报告，不自动卸载用户插件。

---

## 9. 发布门禁

本节是发布阻断条件，不是建议。任何一条不满足，对应插件版本不得发布。

### 9.1 硬门禁

1. **依赖型 consumer 必须声明 `requiresApi >= H_DEP`**。  
   `H_DEP = 15`，即首个包含 P1（`ENFORCE_REQUIRED`）的宿主 API。  
   判定条件：清单的 `dependencies` 非空（包括只依赖宿主能力，如 `hita.host.environment`）。`dependencies` 缺省或为 `[]` 的版本不受此限，可以继续 `requiresApi: 14`。
2. **宿主必须先发布 0.11 / API 15，至少包含 P1**。  
   否则新 consumer 会在旧宿主上被 `PluginCompatibility` 拒绝，无法安装。registry 不能靠热修绕过：`requiresApi` 是 artifact 清单的一部分，旧宿主在下载前就会读它。
3. **22 个官方 UI 插件当前是 API14**。  
   在给它们加 `dependencies` 之前，必须重新 target 到 `requiresApi: 15`。当前 API14 版本只能作为“无依赖”版本发布；不能只改 registry 字段而不重发 artifact。
4. **5 个 core 是否升到 15：未决**。  
   本节不把任何 core 升 15 写成已计划或默认升级。core 如果只补 `provides`、不声明 `dependencies`，可以维持现有 API；一旦声明依赖（哪怕只依赖宿主能力），同样触发第 1 条门禁。是否统一升 15 需要单独评审。
5. **旧宿主 API14 继续使用无依赖的旧版本**。  
   同一 `id@version` 只能有一个 `requiresApi`。无 `dependencies` 的版本可以维持 14，带 `dependencies` 的版本必须 >= 15。禁止同一版本同时声称“API14 可用”和“带依赖”。

### 9.2 当前 core 基线（未决项）

| core | registry 版本 | 当前 `apiVersion` | 是否升 15 |
|---|---|---:|---|
| timetable | 0.2.0 | 14 | 未决 |
| eas | 0.3.5 | 14 | 未决 |
| resource | 0.1.0 | 11 | 未决 |
| theta | 0.1.3 | 11 | 未决 |
| user | 0.1.1 | 11 | 未决 |

说明：core 的 API 版本此前按 14 汇总，但 registry 实测 resource/theta/user 仍是 11。门禁不依赖这个假设；上表以 registry 读数为准，统一升 15 仍是未决。发布前必须重新核对，不能沿用文档里的旧数字。

### 9.3 发布顺序

```text
1. 宿主 0.11 / API 15（含 P1 ENFORCE_REQUIRED）
2. plugin-sdk capabilities.json（只有使用新符号时才发新 ABI）
3. 5 个 core 补 provides；不声明 dependencies，保持当前 API
   （若决定声明依赖，先升 15，回到第 1 步重新排期）
4. 22 个 UI 插件：先发无依赖的 API14 版本，再发 target 15、带 dependencies 的新版本
5. registry 双写：旧字段 + v2 字段；旧版本继续留在 versions[]
6. preset pin 最后发布
```

第 3 步的“保持当前 API”与第 4 步的“target 15”是两条不同轨道，不能合并成一次批量发布。core 先提供 capability，consumer 才能解析到它；consumer 的 `requiresApi` 又必须先有 API15 宿主。顺序错了就会出现“新 consumer 能解析、旧宿主装不上”或“新宿主等不到 provider”。

### 9.4 一致性核对

发布前用 grep/CI 核对以下不变量，文档数字不能代替实测：

| 核对项 | 期望 |
|---|---|
| 所有 `H_DEP` 引用 | 恰好为 15 |
| 迁移 UI 条目 | 22 个 |
| 迁移 core 条目 | 5 个（timetable/eas/resource/theta/user） |
| 带 `dependencies` 的版本 | `requiresApi >= 15` |
| 无 `dependencies` 的版本 | 可以 `requiresApi = 14` |
| 同一 `id@version` | 只能出现一种发行形态 |

CI 规则必须写成可执行检查，而不是人工目测：

```text
if manifest.dependencies is not empty:
    require manifest.requiresApi >= 15
if manifest.requiresApi < 15:
    require manifest.dependencies is empty
```

违反门禁的版本在 registry 校验阶段直接失败；已经发布的版本用 `yanked: true` 撤回，不删除 URL。

### 9.5 违反门禁的后果

- 旧宿主（API14）看到带依赖的 consumer 会拒绝安装，用户得到“需要宿主 API 15”的错误；这不是兼容性 bug，是门禁生效。
- 如果强行把 `requiresApi` 写成 14 而带依赖，旧宿主会装出一个没有 provider 的 consumer，运行时降级或空白页；这属于发布事故，必须 `yanked`。
- 新宿主可以继续安装无依赖的 API14 旧版本；不会强制升级。

---

## 10. 分阶段落地

所有阶段通过 `DependencyMode` 控制：

```kotlin
enum class DependencyMode { OFF, SHADOW, ENFORCE_REQUIRED, ENFORCE }
```

| 模式 | 解析 | 自动装 required | lock/事务 | UI |
|---|---|---|---|---|
| OFF | 否 | 否 | 否 | 现状 |
| SHADOW | 是 | 否 | 否 | 详情页显示“将安装” |
| ENFORCE_REQUIRED | 是 | 是 | 单插件回滚 | 确认页 |
| ENFORCE | 是 | 是 | 完整事务 + 恢复 | 完整 |

### P0：清单 + 解析只读

范围：

- `:plugin-resolver`、`ManifestCodec`、`VersionRange`、`DependencyResolver`、`CapabilityCatalog`。
- registry v2 双写 + 校验脚本。
- `DependencyMode.SHADOW`：市场详情页显示解析计划；安装仍走旧路径。
- 诊断页显示：解析结果、缺失依赖、冲突、与现有安装集合的差异。

验收：

- 29 个官方清单 + 6 个 preset 通过校验。
- 同一输入 100 次解析字节一致。
- SHADOW 模式不写 lock、不改变安装行为。
- 与现有安装集合对比，差异有明确解释（主要是未声明的依赖）。

风险：清单补字段会暴露大量历史不一致。缓解：SHADOW 只记录，不阻断；先修 provider 的 `provides`。

### P1：自动安装 required

范围：

- `PluginDependencyManager.install` 单插件路径。
- 确认页、staging、拓扑安装、单插件回滚。
- optional 默认不装；可选勾选。
- 信任检查、kill switch、preset required 不变。
- 事务级快照（先不做 lock 与崩溃恢复）。

验收：

- 安装 `ui-score` 自动装 `eas-core`。
- required 下载失败 → 无任何变更。
- optional 失败 → 主插件安装成功，消息含降级说明。
- 未验证 dex 依赖需要确认。
- 并发第二个安装返回 BUSY。

风险：跨插件回滚不完整（只有单插件原子）。缓解：P1 的 required 依赖安装失败即中止；已成功的依赖不卸载（它们本身是完整安装），但主插件不装。用户可见的“半套”只是多了依赖，不是坏插件。P2 再补完整回滚。

### P2：lockfile + 事务 + 恢复

范围：

- lock.json、lock.json.bak、transaction.json、txn 快照、plugin-cache。
- 完整回滚、启动恢复、lock/磁盘收敛。
- 写 lock 后才算成功；`installed.json` 继续镜像。
- 离线缓存命中。

验收：

- apply 中杀进程 → 重启回到安装前。
- commit 前杀进程 → 重启不产生半安装。
- lock 损坏 → 从 `.bak` 恢复。
- 磁盘文件被删 → lock 收敛，插件停用，不崩溃。
- 缓存命中时离线安装成功。

风险：磁盘占用与恢复逻辑复杂度。缓解：缓存上限 256 MB；恢复只做本地操作；所有恢复路径有单测。

### P3：升级 / 卸载级联 / preset

范围：

- 升级的反向依赖检查、provider 先行、批量更新事务。
- 卸载阻止与级联；preset required 阻止。
- preset 解析 + pin + 与 `CompositionReconciler` 的适配。
- 降级显式路径。
- 依赖清理 `prune`（可选，默认关闭）。

验收：

- 升级 core 导致 consumer 约束不满足 → 阻止并列出需同时升级的插件。
- 卸载被依赖 core → 阻止；级联卸载逆拓扑成功。
- preset 切换 required 缺失 → 当前组合不变。
- 6 个 preset 的 lock 可复现。

风险：preset 与事务的边界容易写出双写。缓解：preset 只负责“根集合 + enable/disable”，安装/卸载全部交给 manager；`CompositionStore` 仍是启用状态唯一所有者。

### P4：生态迁移

范围：

- 第 6 节的 M0–M4。
- registry v2 正式、旧字段一个 minor 后清理。
- SDK/API 发布顺序、回滚演练。

验收：

- 22 UI + 7 dex（其中 5 个 core）的清单全部 v2。
- 旧宿主（API 14）拒绝依赖型新版本，不产生坏安装。
- 新宿主干净安装、升级安装、离线安装、回滚四条路径通过。
- registry 的每个版本都可下载；`yanked` 生效。

风险：发布顺序错误导致旧宿主装出半套。缓解：`requiresApi` 闸门 + registry 双写 + 分批次灰度。

### 阶段依赖

```text
P0 ──> P1 ──> P2 ──> P3 ──> P4
        │       │
        └───────┴──> 迁移准备（清单补字段）可与 P1/P2 并行，但发布必须等宿主
```

P1 不依赖 P2 的 lock，但依赖 P0 的解析。P2 的恢复依赖 P1 的拓扑安装顺序。P3 依赖 P2 的事务。P4 依赖 P1–P3 的宿主版本已经可用。

---

## 11. 边界：不能做什么

1. **Android 同进程**：所有 dex/ui 插件与宿主同进程、同 UID。插件崩溃、OOM、ANR 会拖垮宿主；`permissions` 不是沙箱；不能隔离文件、网络、内存。
2. **无签名**：当前只校验索引给的 sha256，没有 APK 证书校验、没有 registry 签名。索引被篡改 = 插件被篡改。lock 只能证明“装的是索引说的那个文件”，不能证明“发布者是谁”。
3. **UI APK 无资源、无组件**：T2 插件不能声明 Activity/Service/Receiver/Widget，不能带 `res/`；所有资源必须走 Compose 或宿主服务。依赖系统不能把 T3 能力“装”进 T2。
4. **旧插件二进制兼容**：不能要求旧插件重编译才能继续用。API 升级必须保持 ABI 或提供精确豁免；resolver 不能因为旧插件没声明依赖就拒绝启动。
5. **dex 无内嵌清单**：dex 里没有 `plugin.json`，安装期只能信 registry 的 sha + 元数据。必须通过“release 同时发布 plugin.json + CI 校验 + 安装后 verify”降低风险，不能声称已经做到二进制自描述。
6. **APK 不能静默安装**：`type: apk` 只能发现、跳转、提示；不能作为 required 依赖，不能自动升级，不能自动卸载。
7. **多版本共存**：一个 id 只有一个版本。需要并存的能力必须拆成不同 id/capability，不能靠 classloader 嵌套。
8. **自动冲突修复**：不自动卸载、不自动降级、不自动替换。`replaces` 也必须用户确认。
9. **数据迁移**：依赖事务不迁移插件私有数据；卸载不默认 purge；替换不自动继承旧数据库。
10. **跨进程/跨用户**：不支持多进程、多用户、工作资料（Work Profile）之间的依赖共享。
11. **registry 高可用**：没有 CDN/签名/多活；离线只保证“已缓存 + 已安装”可用，不保证新安装。
12. **后台自动更新**：本期不做静默自动更新；更新由用户触发。依赖解析不能成为后台下载任意插件的通道。

---

## 附录 A：建议的文件与类

新增模块：

```text
plugin-resolver/
├── build.gradle
└── src/main/kotlin/com/stupidtree/hita/resolver/
    ├── SemVer.kt
    ├── VersionRange.kt
    ├── PluginManifestV2.kt
    ├── ManifestCodec.kt
    ├── CandidateIndex.kt
    ├── DependencyResolver.kt
    ├── ResolutionPlan.kt
    ├── ResolutionError.kt
    ├── CapabilityCatalog.kt
    └── Lockfile.kt
```

宿主：

```text
kernel/src/main/java/com/stupidtree/hita/kernel/PluginHost.kt   # 只加只读诊断
app/src/main/java/com/stupidtree/hitax/market/
├── PluginDependencyManager.kt
├── InstallTransaction.kt
├── LockfileStore.kt
├── DependencyRecovery.kt
├── DependencyDiagnostics.kt
├── PluginCatalogRepository.kt
└── CapabilityBindings.kt
```

`CapabilityCatalog` 属于 `:plugin-resolver`，不放进 `:api`。`HITA_API_VERSION` 的值改为 15，但不新增公共符号；SDK 只新增 `capabilities.json`。

registry / 工具：

```text
registry/scripts/update_registry.py          # 复制完整清单字段
registry/scripts/validate_registry.py        # 新增
tools/plugin-manifest/schema.json            # 新增
tools/plugin-manifest/validate.py            # 新增
tools/plugin-manifest/resolve.py             # 新增，dry-run
```

`settings.gradle` 增加 `include ':plugin-resolver'`。该模块只依赖 Kotlin 标准库与 JUnit，不依赖 Android。

## 附录 B：解析与事务的最小实现顺序

1. `SemVer` / `VersionRange` + 表驱动测试。
2. `PluginManifestV2` + `ManifestCodec`（先支持 v1/v2 双读）。
3. `CandidateIndex` + `DependencyResolver`（无 IO）。
4. `CapabilityCatalog`（先写死官方 capability）。
5. `LockfileStore`（读写 + 原子替换 + bak）。
6. `InstallTransaction`（快照 + journal + 调用现有 installer）。
7. `DependencyRecovery`（启动分支）。
8. `PluginDependencyManager`（策略 + UI 适配）。
9. registry/CI 脚本。
10. 迁移批次。

每一步都能单独合并；P0 完成前不要改市场安装行为。

## 附录 C：核心决策清单

1. 解析器独立为纯 JVM 模块 `:plugin-resolver`；`PluginHost` 继续只管运行时装配。
2. 安装期以 capability 为依赖单位；插件 id 只是“单提供者”的显式写法；capability→service 的映射由宿主唯一拥有。
3. registry 与内嵌清单统一 v2 schema；v1 字段双读；缺版本的旧插件记为 legacy，不满足带版本约束。
4. 已安装且满足约束的提供者优先；不因安装新消费者而顺手升级 core。
5. 解析结果由 lockfile 固化；lock 只拥有“已安装 artifact + 解析图”，启用状态仍由现有存储拥有。
6. 安装是单飞事务：解析 → staging → 校验 → 拓扑 apply → verify → 写 lock；journal + 快照 + 逆序回滚。
7. 卸载默认阻止 required dependents；`cascade` 显式级联；preset required 先切 preset；kill switch 不被依赖解析覆盖。
8. 依赖型 consumer 的新版本用 `requiresApi` 抬到 `H_DEP`，让旧宿主拒绝安装，避免“装出半套依赖”。
