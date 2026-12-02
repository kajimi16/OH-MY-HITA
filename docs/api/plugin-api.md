# 插件 API 参考

插件只依赖 `:api`（以及它导出的 `:model`），不依赖宿主。

```text
:api     契约：Plugin / PluginContext / ServiceKey / NavEntry / SearchTab / SyncCodec / ThemeController
:model   共享数据模型：Timetable / EventItem / TermSubject …
:kernel  内核：装载、卸载、注册表回滚（不依赖 Android，可单测）
:app     宿主：UI、Worker、Widget
```

## 当前版本与契约演进

- **Android 宿主契约**：`HITA_API_VERSION = 15`（定义于 `api/src/main/java/com/stupidtree/hita/api/Plugin.kt`），公开 ABI 基线由 `api/api-abi.txt` 与 `:verifyApiAbi` 守卫。
  - API 11：新增 `HostEnvironmentService`，运行时插件安装期可获取 `applicationContext`。
  - API 12：新增 `CampusService`、`TodoService`。
  - API 14：新增 EAS DTO 数据与 UI 契约（纯加法）。
  - API 15：P1 依赖管理器与清单 v2 契约支持（纯加法，`api-abi.txt` 未变；依赖解析规范见 [插件依赖管理器设计](../plans/2026-11-28-plugin-dependency-manager.md)）。
- **桌面端契约（独立演进）**：Compose Desktop 使用纯 JVM 契约 `DESKTOP_API_VERSION = 1`（`desktop-api/src/main/kotlin/com/stupidtree/hita/desktop/api/DesktopPlugin.kt`），插件只依赖 `:desktop-api` 与 `:core-api`，禁止引入 Android SDK。

## Plugin

```kotlin
interface Plugin {
    val id: String                       // 全局唯一，建议反向域名
    val requiresApi: Int get() = 1       // 依赖的契约版本
    val displayName: String get() = id
    fun install(ctx: PluginContext)
    fun uninstall(ctx: PluginContext) {} // 可选；此时注册尚未回滚，仍能读服务
}
```

- `install` 抛异常 → 本次已产生的全部注册按相反顺序撤销，插件标记为失败，其它插件不受影响。
- `uninstall` 先执行钩子，再统一回滚注册；钩子抛异常不会中断回滚。

## PluginContext

| 成员 | 说明 |
|---|---|
| `service(key)` | 取服务；未注册返回 `null` |
| `provide(key, impl)` | 注册服务；宿主全局优先，插件间先提供者胜出，后来者被拒绝并记录冲突 |
| `filesDir()` | 该插件私有目录 |
| `hooks` | 同步决策拦截；注册随插件卸载撤销 |
| `tools` | 面向模型的工具贡献；注册随插件卸载撤销 |
| `nav` | 导航贡献点（`NavEntry`） |
| `searchTabs` | 搜索结果页 tab 贡献点（`SearchTab`） |
| `sync` | 云同步数据表贡献点（`SyncCodec`） |

宿主还可以通过 `PluginHost.provideGlobal(key, impl)` 提供内置能力，插件用 `ctx.service(key)` 读取，
插件卸载不会移除这类服务（例如 `ThemeController`）。

## 贡献点

### NavEntry（导航）

构建期插件可用资源 id：

```kotlin
ctx.nav.register(
    NavEntry(id = "theta.community", titleRes = R.string.xxx, iconRes = R.drawable.xxx, order = 30) { context ->
        Intent(context, ThetaActivity::class.java)   // 返回 null 表示本次不跳转
    }
)
```

运行时 dex 插件没有资源表，用并行的 `TextNavEntry`（不改 `NavEntry`，保证 API 4 插件二进制兼容）：

```kotlin
ctx.nav.registerText(
    TextNavEntry(
        id = "demo.nav",
        title = "示例入口",
        order = 200,
    ) { context -> Intent(context, SomeActivity::class.java) }
)
```

### SearchTab（搜索页 tab）

```kotlin
ctx.searchTabs.register(SearchTab(SearchTabIds.USER, R.string.tab_user, order = 20) { UserListFragment() })
```

运行时 dex 插件不能安全地返回 Fragment（恢复时类不在 classpath），改用 `ViewSearchTab`：

```kotlin
ctx.searchTabs.registerView(
    ViewSearchTab(
        id = "demo.search",
        title = "示例搜索",
        order = 200,
        createView = { context -> TextView(context).apply { text = "插件搜索页" } },
        onQuery = { text -> /* 用户输入变化 */ },
    )
)
```

宿主用固定 Fragment 承载这个 View，并对 `onQuery` 转发搜索词。

`SearchTabIds` 是宿主与插件共用的语义 id，宿主用它把 `SearchType` 映射到具体 tab。

### SyncCodec（云同步表）

```kotlin
interface SyncCodec {
    val key: String                                  // "timetable" / "subject" / "event"
    fun export(ids: List<String>): List<JsonObject>
    fun save(ids: List<String>, data: List<String>)
    fun delete(ids: List<String>)
    fun clear()
}
```

新增一种可同步数据 = 注册一个 codec，宿主一行不用改。

## 宿主能力

### ThemeController

```kotlin
interface ThemeController {
    fun setNightMode(night: Boolean)
    fun setColorPreset(preset: String): Boolean
    fun setThemeStyle(style: String): Boolean
    fun setFontScale(scale: Float): Boolean
    fun tokens(): ThemeTokens
}
```

宿主侧已经把线程编排放进实现里（post 到主线程），插件无需关心 Android 主线程约束。
`ThemeTokens` 目前包含圆角、间距、玻璃透明度，不包含动效或音效。

### MotionController（API 9）

```kotlin
val motion = ctx.service(MotionController.KEY)
val tokens = motion?.tokens()
```

`MotionTokens` 提供 `enabled`、短/中/长时长、缓动和系统动画缩放。插件动画应读取它，
不要写死时长；`reduced` 或系统动画缩放为 0 时，宿主和插件应一起取消动画。

### FeedbackService（API 9）

```kotlin
val feedback = ctx.service(FeedbackService.KEY)
feedback?.play(FeedbackEvent.CLICK)
feedback?.haptic(HapticType.LIGHT)
```

插件只传语义事件；宿主统一处理音量、静音、系统触感和辅助功能。UI 音效与通知渠道声音分离。

## 插件模板

最小可用的逻辑插件模板（含 Gradle 配置、d8 打包、市场索引生成）：

<https://github.com/kajimi16/hita-plugin-template>

## 独立 APK 插件（T2）

需要界面或独立进程边界的插件，做成单独安装的 APK，而不是 dex：

```xml
<application>
    <meta-data android:name="hita.plugin.id" android:value="com.example.sample" />
    <meta-data android:name="hita.plugin.apiVersion" android:value="2" />

    <activity android:name=".SamplePluginActivity" android:exported="true">
        <intent-filter>
            <action android:name="com.stupidtree.hita.action.PLUGIN_APK" />
            <category android:name="android.intent.category.DEFAULT" />
        </intent-filter>
    </activity>
</application>
```

宿主侧：

- 通过 `queryIntentActivities` 发现插件，读取 `<meta-data>` 得到 id 与契约版本
- 版本高于 `HITA_API_VERSION` 的插件显示为「版本不兼容」，按钮禁用
- 「打开」= 直接启动插件自己的 Activity（插件拥有完整界面与资源）
- 声明 `<queries>` 以适配 Android 11+ 的包可见性

### 信任模型

- 所有插件（T1 dex 与 T2 APK）默认标记为「未验证」
- 未验证插件在安装 / 打开前会弹窗提示：运行后拥有应用完整权限
- 与 OH-MY-HITA 一起核验过的半官方插件，由维护者加入
  `app/src/main/assets/verified_plugins.json` 白名单，界面上显示「已验证」
- 不做签名校验：白名单即信任边界，随应用版本发布

示例模块：`:plugin-apk-sample`（`./gradlew :plugin-apk-sample:assembleDebug`）。

## 版本策略

- `HITA_API_VERSION` 是契约的语义版本；任何破坏性改动必须递增。
- `api/api-abi.txt` 由 `./gradlew :api:generateApiAbi` 从公开 ABI 生成；
  插件发布时把哈希写入索引的 `apiAbi`，宿主通过 `BuildConfig.API_ABI` 比对。
  CI/本地用 `./gradlew :verifyApiAbi` 检查提交的指纹是否过期。
- `app/src/main/assets/plugin_exemptions.json` 是精确豁免表，键为 `id@version`，
  值为允许的宿主版本列表；升级插件或宿主都不继承豁免。空表表示没有豁免。
- 内核装载时检查 `requiresApi <= HITA_API_VERSION` 与 ABI；不满足直接拒绝并记录原因。
- 当前版本 **9**（9：新增动效/触感服务；8：`provide` 不再静默覆盖同名服务）。

变更记录：

| 版本 | 变更 |
|---|---|
| 1 | 首个版本 |
| 2 | 移除 `appContext`；新增 `SyncRegistry` |
| 3 | 新增 `ComposeUiPlugin`、`PluginUiHost`、`RuntimeUiService`，支持运行时界面插件 |
| 4 | 新增 `CAP_MAIN_TAB`，运行时界面插件可占用主界面 tab |
| 5 | 支持多个运行时主 tab；新增 `TextNavEntry` / `ViewSearchTab` |
| 6 | 新增原生课表外观服务 `TimetableAppearanceService` |
| 7 | 新增提醒、后台任务、桌面小组件服务（加法） |
| 8 | `provide` 改为显式冲突：宿主全局优先，插件间先提供者胜出 |
| 9 | 新增 `MotionController`、`FeedbackService`（加法） |

## 组合安全开关与诊断

`CompositionStore` 以 `(kind, id)` 保存宿主安全开关；启动装配、UI 路由和整合包对账都会读取它，
同一个 id 的 UI 与内置条目互不影响。调试包可以导出组合快照：

```bash
adb shell am broadcast \
  -n io.github.kajimi16.ohmyhita/com.stupidtree.hitax.debug.PluginDiagnosticsReceiver \
  -a com.stupidtree.hitax.DEBUG_DUMP_COMPOSITION
```

`applyPreset` 会把最近一次的 desired/actual 快照写到 `filesDir/diagnostics/composition.json`；
`DEBUG_DUMP_PLUGINS` 同时把内核诊断与组合快照写入 `diagnostics.json`：

```bash
adb shell am broadcast \
  -n io.github.kajimi16.ohmyhita/com.stupidtree.hitax.debug.PluginDiagnosticsReceiver \
  -a com.stupidtree.hitax.DEBUG_DUMP_PLUGINS
```
调试包可以设置/解除安全开关：

```bash
adb shell am broadcast \
  -n io.github.kajimi16.ohmyhita/com.stupidtree.hitax.debug.PluginDiagnosticsReceiver \
  -a com.stupidtree.hitax.DEBUG_SET_KILL_SWITCH \
  --es kind ui --es id com.example.ui --ez enabled true
```

## 运行时逻辑插件（T1）

除构建期插件外，还支持从 dex 动态装载**逻辑插件**：

- 只能贡献服务 / 同步表 / 主题等纯逻辑；不能声明四大组件、不能携带资源
- 安装流程：索引 → 下载 dex → 校验 sha256 → `DexClassLoader` → `install(ctx)`
- 索引与发布流程见 [`market/README.md`](../../market/README.md)
- 与宿主同进程，拥有宿主全部权限，只应上架可信代码

## 运行时界面插件（T1 UI）

界面插件是**独立 APK**（`assets/plugin.json` + dex），由宿主的 Compose 容器承载：

```kotlin
interface ComposeUiPlugin {
    val id: String
    val displayName: String
    val requiresApi: Int get() = 1
    fun createView(context: Context, host: PluginUiHost): View
    fun onDestroy() {}
}
```

`assets/plugin.json` 示例：

```json
{
  "id": "com.example.ui",
  "name": "示例界面",
  "version": "0.1.0",
  "entryClass": "com.example.ui.MyUiPlugin",
  "apiVersion": 3,
  "composeVersion": "1.6.8",
  "capabilities": ["hita.ui.resourceSearch"]
}
```

- 可选依赖与界面契约：

  ```json
  {
    "requires": {
      "services": ["hita.eas"],
      "plugins": [
        {"id": "com.example.base", "minVersion": "0.2.0", "optional": false}
      ]
    },
    "uiContract": {
      "targetPreset": "hita-android-3.1.2",
      "supportedPresets": ["hita-android-3.1.2"],
      "layoutVersion": 1
    }
  }
  ```

  `requires.services` 缺失会让插件不参与路由；required 插件依赖缺失同样阻止路由；
  optional 依赖或未验证 preset 只标记 degraded，不自动卸载。宿主通过
  `UiPluginManager.compatibility()` 返回原因，并在直接打开时拒绝不满足的插件。
- 宿主按 `capabilities` 路由：声明了对应能力的插件启用时优先接管，返回 `false` 或插件损坏时回退内置页面。
- `mainTabs` 可选，支持多个主界面 tab：
  ```json
  "mainTabs": [
    {"id": "anime", "title": "番剧", "order": 100,
     "capability": "hita.ui.mainTab", "iconAsset": "tab_anime.png"},
    {"id": "anime2", "title": "追番", "order": 110,
     "capability": "hita.ui.mainTab"}
  ]
  ```
  `iconAsset` 指向插件 APK 的 `assets/` 内图片（PNG/WebP/JPG）；不填用宿主默认图标。
  每个 tab 打开时宿主会把 `tabId` / `capability` / `tabTitle` 放进 `PluginUiHost.arguments`。
  未声明 `mainTabs` 但带 `hita.ui.mainTab` 能力的旧插件，宿主按插件名自动生成一个 tab。
- 界面插件不注册 Activity，也不能携带资源表；所有 UI 用 Compose 代码构建。
- 安装前校验 `sha256`，并要求 `apiVersion`、`composeVersion` 与宿主一致。
- 信任模型与逻辑插件相同：索引是信任源，`verified_plugins.json` 目前为空。

## 最小示例

```kotlin
interface GreetingService {
    fun greet(): String
}

class HelloPlugin : Plugin {
    override val id = "com.example.hello"
    override val requiresApi = 2

    override fun install(ctx: PluginContext) {
        // 无副作用：只注册一个服务，演示契约与回滚。
        ctx.provide(
            ServiceKey<GreetingService>("demo.greeting"),
            object : GreetingService {
                override fun greet() = "hello from plugin"
            },
        )
    }
}
```


## Hook（决策拦截）

Hook 是同步 waterfall：监听器按注册顺序执行，拿到当前值和一个 `next`。
调用 `next(value)` 继续下游；直接返回则短路。注册返回的句柄随插件卸载自动撤销。

```kotlin
ctx.hooks.register(HookKeys.REMINDER_NOTIFY) { value, next ->
    next(value.copy(text = value.text + "\n来自插件的补充说明"))
}

ctx.hooks.register(HookKeys.SYNC_PULL_RECORD) { record, next ->
    // 示例：只改写某个同步表的 data，不改 key/ids。
    if (record.key == "timetable") next(record.copy(data = record.data))
    else next(record)
}
```

- 监听器抛异常、返回 null 或重复调用 `next()` 时，宿主回退到本 hook 的原始输入，
  并把失败写入 `PluginDiagnostics.hookFailures`（hook 名、插件 id、监听器序号）。
- 提醒 hook 的输出会再次经过 `ReminderRules`：标题/正文裁剪到长度上限，
  空白字段回退原值，优先级收敛到 Android `PRIORITY_MIN..MAX`。
- 同步 hook 只允许改写 `data`；改写 `key`/`ids` 会被宿主忽略。

当前只开放两个真实流程：

- `HookKeys.SYNC_PULL_RECORD`：`SyncRecord(key, ids, data)`，在调用 `SyncCodec.save` 之前。
- `HookKeys.REMINDER_NOTIFY`：`ReminderNotification(title, text, priority)`，在构建通知之前。

新增 hook 必须同时有第二个真实消费者；不要把它当通用事件总线。

## 插件工具

插件通过纯 DTO 贡献面向模型的工具；`:api` 不引用 `:app` 的 `ToolSpec`，
宿主在 `ShellChatService` 里适配到内部注册表：

```kotlin
ctx.tools.register(
    PluginToolSpec(
        name = "my_lookup",
        description = "查询插件自己的数据",
        parameters = listOf(
            PluginToolParam("query", required = true, description = "查询词"),
        ),
        outputSchemaJson = """{"type":"object","properties":{"result":{"type":"string"}}}""",
        retrySafe = true,
        allowRawString = true,
    ),
) { inputJson -> "结果：$inputJson" }
```

- `parameters` 支持 string / integer / number / boolean，以及旧别名 `int` / `long` / `float` / `double` / `bool`。
- `allowRawString` 只适用于“单个必填 string 参数”的工具：模型可以直接写原文，宿主把它包装成该参数再校验。
- `outputSchemaJson` 只用于目录展示，不替代执行时校验；`retrySafe` 表示失败重试不会产生重复副作用。
- `maxObservationChars` / `timeoutMs` 由宿主做上限裁剪；非法 spec（空名、未知类型、非正数上限）会让插件安装失败并进入诊断。
- 同名工具不能覆盖宿主内置工具；插件工具随插件卸载撤销。
- 宿主只信任 `PluginOrigin.BUILTIN` 或 `verified_plugins.json` 中插件的工具，
  内置 id 的第三方 dex 插件不能借 id 冒充。
- 工具产生的 `AgentResourceCard` 会随结果进入聊天记录并在回答下方渲染。
- 工具与宿主同进程，安装前仍需按市场信任模型审查。

原生课表外观服务见 [课表壁纸协议](timetable-appearance.md)。
