# Ubuntu 桌面版与插件宿主技术架构

日期：2026-12-01  
状态：设计稿，未实现。本文只定义架构、契约与迁移边界；落地前不得把文中的建议类名当成已存在代码。  
基线：`oh-my-hita-standalone` master `1601790`，release 0.11.0。  
范围：Ubuntu 22.04/24.04、JDK 17/21、Compose Desktop；Android 现有 API/插件 ABI 保持不变。  
不包含：WebUI、iOS、Android UI 改造、插件沙箱、EAS 登录首版。

---

## 1. 目标、非目标与版本边界

### 1.1 目标

- G1：Ubuntu 上有一个可安装、可启动的 Compose Desktop 宿主，能读写课表数据并导入 ICS。
- G2：桌面宿主能加载 JVM JAR 插件，插件的安装、启用、停用、卸载有明确事务与回滚。
- G3：Android 与桌面共享契约与领域代码的单一来源；共享代码不依赖 Android SDK。
- G4：桌面复用 `:plugin-resolver` 的清单 v2、版本约束、依赖解析与安装执行，不另造一套。
- G5：`HITA_API_VERSION` 与 Android 插件 ABI 在 0.11.1/0.12.0 不变；旧 dex/APK 插件继续工作。
- G6：每个阶段有独立验收，不靠“最后一起来验证”。

### 1.2 非目标

- N1：不做 WebUI 首版。WebUI 不解决 JVM 插件 ABI、桌面文件/通知/包管理，且会引入浏览器运行时与第二套 UI 栈。
- N2：不承诺插件沙箱。JAR 与 Android dex 一样以宿主用户权限运行；classloader 不是安全边界。
- N3：不在首版做 EAS 登录。现有登录依赖 Android WebView 抓 Cookie，桌面没有等价物。
- N4：不把 Android 的 Compose UI、Fragment、Room DAO 直接搬到桌面。
- N5：不为了桌面改 Android 插件二进制格式，不把 dex 当 JVM 字节码加载。

### 1.3 版本边界

| 版本 | 允许内容 | 禁止内容 | 验收 |
|---|---|---|---|
| 0.11.1 | 纯重构/预热：提取 `core-domain`、`core-api`；移动纯类；补测试；ABI 指纹不变 | 新桌面 UI、新插件格式、行为变化 | 现有 Android 测试通过；`api-abi.txt` 不变；旧 dex/APK 插件加载冒烟通过 |
| 0.12.0 | 桌面平台功能：`platform-desktop`、JAR 插件宿主、SQLite/ICS/文件适配、deb/AppImage | WebUI、EAS 登录、Android API 破坏、`HITA_API_VERSION` 递增 | 桌面 MVP 验收 + Android 回归 |
| 0.12.x | 桌面缺陷修复 | 新契约、新插件 ABI | 补丁回归 |
| 0.13+ | 桌面 UI 插件、EAS 浏览器登录、内核统一、可选 SQLDelight | 不回溯破坏 0.12 桌面插件 ABI | 各阶段单独验收 |

版本常量策略：

- `HITA_API_VERSION` 保持 15。0.11.1/0.12.0 不因桌面功能递增。
- 桌面契约单独使用 `DESKTOP_API_VERSION = 1`，放在 `core-api` 或 `desktop-api`。桌面清单的 `requiresApi` 按桌面版本解释，不与 Android 的 15 混用。
- 共享类型（`ServiceKey`、`SyncCodec`、DTO）若发生破坏性变化，必须同时评估 Android 的 `HITA_API_VERSION` 与桌面 `DESKTOP_API_VERSION`；不能只升一个。
- `api/api-abi.txt` 在 0.11.1 必须逐字节不变。做法见 3.4。

---

## 2. 现状审计

### 2.1 当前模块与依赖方向

```
:app (Android host)
 ├─ :kernel (com.android.library)
 │   ├─ api project(':api')
 │   └─ implementation project(':plugin-resolver')
 ├─ :api (com.android.library)
 │   ├─ api project(':model')
 │   ├─ api project(':component')
 │   ├─ androidx.lifecycle:lifecycle-livedata-core
 │   ├─ androidx.fragment:fragment
 │   └─ gson
 ├─ :model (com.android.library)
 │   ├─ api androidx.room:room-common
 │   ├─ api gson
 │   └─ implementation project(':component')
 └─ :component (com.android.library)
     ├─ androidx.appcompat / core-ktx / lifecycle-extensions
     └─ retrofit / gson converter
:plugin-resolver (org.jetbrains.kotlin.jvm) — 纯 JVM
```

关键事实：

- `:kernel` 的 build 文件是 `com.android.library`，不是 `org.jetbrains.kotlin.jvm`；`PluginLoader` 直接 import `dalvik.system.DexClassLoader`。它不能作为纯 JVM 模块原样使用。
- `:api` 是 Android library，公开依赖 `:model`、`:component`、Lifecycle LiveData、Fragment。它不是“JVM 契约模块”。
- `:model` 是 Android library，公开依赖 Room 注解；5 个实体类带 Room 注解。
- `:plugin-resolver` 是纯 Kotlin/JVM，只依赖 Kotlin stdlib 与 JUnit；它的 71 个测试在无 Android SDK 环境通过（见 2.5）。

### 2.2 `:api` 逐文件审计

统计口径：读取 `api/src/main/java` 下全部 49 个 `.kt` 的 `import`。`PURE` 表示没有 `android.*` / `androidx.*` / Gson import；这不等于“可直接移动”，因为类型签名可能间接引用 Android 类型。`GSON` 只代表 Gson 是 JVM 库，可随契约移动。

| 文件 | Android/AndroidX 引用 | 判定与处理 |
|---|---|---|
| `BackgroundTaskService.kt` | `android.content.Context` | 留 Android；`BackgroundTask.run(Context)` 是平台边界 |
| `CampusService.kt` | 无 | 可移 `core-api`；纯 DTO + suspend |
| `CommunityService.kt` | `android.app.Activity`、`Context` | 留 Android |
| `ComposeUiPlugin.kt` | `Context`、`android.view.View` | 留 Android；注意它不 import `androidx.compose.*`，Compose 只是实现语义 |
| `CourseCatalogService.kt` | `LiveData` | 留 Android；LiveData 契约 |
| `EasAccountService.kt` | 无（仅 DTO） | 语义属 Android EAS，首版留 `:api` |
| `EasAuthService.kt` | `LiveData` | 留 Android |
| `EasService.kt` | `androidx.fragment.app.FragmentActivity` | 留 Android |
| `EasSessionService.kt` | 无（仅 DTO） | 语义属 Android EAS，首版留 `:api` |
| `EasUiService.kt` | `FragmentActivity` | 留 Android |
| `EmptyClassroomService.kt` | `LiveData` | 留 Android |
| `ExamService.kt` | `LiveData` + Room 实体 `ExamItem` | 留 Android |
| `FeedbackService.kt` | `LiveData` | 留 Android |
| `Hook.kt` | 无 | 可移 `core-api` |
| `HostEnvironmentService.kt` | `Context` | 留 Android；这是 Android 环境暴露面 |
| `HostUiService.kt` | `Context` + Room 实体 | 留 Android |
| `LiveCourseService.kt` | 无 | 可移 `core-api`；桌面用调度器+通知实现 |
| `LocalizedComposeUiPlugin.kt` | `Context` | 留 Android |
| `MotionController.kt` | `LiveData` | 留 Android |
| `NavRegistry.kt` | `Context`、`Intent`、`Drawable` | 留 Android；桌面另建 `DesktopNavRegistry` |
| `Plugin.kt` | 源码无 import，但 `install(PluginContext)` 间接依赖 Android UI 注册表 | 留 Android；桌面新增 `CorePlugin`，不改此接口 |
| `PluginApkProtocol.kt` | 无 | 纯 Kotlin 但描述 Android Intent/APK 协议；留 Android |
| `PluginContext.kt` | 源码无 import，但属性含 `NavRegistry`/`SearchTab`/`TabRegistry` | 留 Android；桌面新增 `CorePluginContext`，不改此接口 |
| `PluginTool.kt` | 无 | 可移 `core-api` |
| `ReminderService.kt` | 无 | 可移 `core-api`；桌面实现通知调度 |
| `ResourceDataService.kt` | `LiveData` + Room 实体 | 留 Android |
| `ResourceUiService.kt` | `Context`、`LifecycleOwner`、`LiveData` | 留 Android |
| `RuntimeUiService.kt` | `Context`、`Bundle` | 留 Android；桌面另建 `DesktopUiHost` |
| `ScoreService.kt` | `LiveData` + Room 实体 | 留 Android |
| `SearchTab.kt` | `Context`、`View`、`Fragment` | 留 Android；这是 Android UI 契约 |
| `ServiceKey.kt` | 无 | 可移 `core-api` |
| `SyncCodec.kt` | Gson `JsonObject` | 可移 `core-api`；Gson 是 JVM 库 |
| `TabContribution.kt` | `Context`、`Fragment` | 留 Android |
| `TeacherService.kt` | `LiveData` | 留 Android |
| `ThemeController.kt` | 无 | 可移 `core-api`；桌面实现主题令牌 |
| `ThetaService.kt` | `LiveData` | 留 Android |
| `TimetableAppearanceService.kt` | `LiveData`、`InputStream` | 留 Android；文件流可后续 DTO 化 |
| `TimetableDataService.kt` | `androidx.annotation.WorkerThread` + DTO | 契约本身是 DTO-only；0.11.1 留 Android；0.12 移到 `core-api`，把 `@WorkerThread` 换成 `core-api` 自己的 `@Blocking`，方法签名不变 |
| `TimetableProviderService.kt` | `WorkerThread` + Room `Timetable` | 留 Android |
| `TimetableService.kt` | `LiveData` + Room 实体 + `InputStream` | 留 Android |
| `TimetableUiService.kt` | `Context` + Room 实体 | 留 Android |
| `TodoService.kt` | `LiveData` | 留 Android |
| `TrainingPlanService.kt` | `LiveData` + Room 实体 | 留 Android |
| `UserProfileService.kt` | `LiveData` | 留 Android |
| `UserUiService.kt` | `Context`、`View` | 留 Android |
| `WidgetContentProvider.kt` | `Context` | 留 Android |
| `dto/DtoJson.kt` | Gson | 可移 `core-api` |
| `dto/Dtos.kt` | Gson 注解 | 可移 `core-api` |
| `dto/TimetableDefaults.kt` | 无 | 可移 `core-api` |

汇总：

- 49 个文件中，33 个直接 import Android/AndroidX；3 个只 import Gson；13 个源码无上述 import。
- LiveData 出现在 16 个文件：`CourseCatalogService`、`EasAuthService`、`EmptyClassroomService`、`ExamService`、`FeedbackService`、`MotionController`、`ResourceDataService`、`ResourceUiService`、`ScoreService`、`TeacherService`、`ThetaService`、`TimetableAppearanceService`、`TimetableService`、`TodoService`、`TrainingPlanService`、`UserProfileService`。
- Fragment 出现在 4 个文件：`EasService`、`EasUiService`、`SearchTab`、`TabContribution`。
- `android.view.View` 出现在 3 个文件：`ComposeUiPlugin`、`SearchTab`、`UserUiService`。
- `androidx.compose.*` 在 `:api` 主源码中为 0 个 import。`ComposeUiPlugin` 返回 `android.view.View`，Compose 是插件内部实现细节，不是契约类型。
- `Plugin.kt`、`PluginContext.kt` 是“源码纯、类型闭包不纯”的代表：单独看 import 会误判，必须按成员类型判断。

### 2.3 `:model` 审计

`model/build.gradle` 第 30-33 行：

```groovy
dependencies {
    api "androidx.room:room-common:2.6.1"
    api 'com.google.code.gson:gson:2.8.9'
    implementation project(':component')
}
```

20 个模型文件的分类：

| 类别 | 文件 | 结论 |
|---|---|---|
| Room 实体 | `EventItem`、`Timetable`、`TermSubject`、`SubjectColor`、`TeacherInfo` | 必须留 Android；Room 注解与 `java.sql.Timestamp` 绑定 |
| Android/org.json | `ClassroomItem` | 留 Android；`org.json.JSONObject` |
| Gson 模型 | `CourseItem`、`CourseScoreItem`、`ExamItem` | JVM 可用，但首版不必移；移动会扩大共享面 |
| 依赖 `:component` | `TermSubject`（`ColorTools`） | 留 Android；`ColorTools` 在 Android 模块 |
| 纯值类型 | `EASToken`、`ScoreSummary`、`ShenzhenCreditProgress`、`ShenzhenTrainingPlan`、`TermItem`、`TimeInDay`、`TimeMath`、`TimePeriodInDay`、`CourseResourceItem`、`BuildingItem` | 可移 `core-domain`；签名不变 |
| 依赖 Room 实体的中间模型 | `IcsImportModels` | 不能原样移；字段是 `Timetable`/`TermSubject`/`EventItem`。桌面改用 DTO 或重写为 DTO 版本 |

`grep -c` 统计：`@Entity`/`@PrimaryKey`/`@ColumnInfo` 共 11 处，分布在 5 个文件。`plugin-hita` 还以 `room-runtime:2.8.4` + `kapt` 生成自己的 DAO，说明 Room 不只是 `:model` 的注解依赖，而是 Android 插件的数据层。

### 2.4 `:kernel` 审计

直接证据：

- `kernel/build.gradle:1-4` 应用 `com.android.library` 与 `kotlin-android`。
- `kernel/build.gradle:30` `api project(':api')`；`:api` 是 Android library，并公开依赖 Fragment/LiveData。
- `kernel/src/main/java/com/stupidtree/hita/kernel/PluginLoader.kt:4` `import dalvik.system.DexClassLoader`。这个类只存在于 Android Runtime，JVM 上没有。
- `PluginHost.kt:6-24` import 了 `NavEntry`、`SearchTab`、`TabContribution`、`TextNavEntry`、`ViewSearchTab`；这些类型来自 `:api`，成员引用 `Context`/`Fragment`/`Intent`/`Drawable`。
- `kernel/src/test` 的测试 import 了 `SearchTab`、`NavEntry`、`TextNavEntry`、`ViewSearchTab`，因此测试编译也依赖 Android 类型。

结论：`PluginHost` 的激活、等待、撤销、冲突裁决逻辑本身可以 JVM 运行，但当前模块不能作为纯 JVM 模块构建。不要把它原样搬到桌面。0.11.1 不动 `:kernel`；桌面使用新 `kernel-core`（见 3.3）。

### 2.5 `:plugin-resolver` 纯 JVM 证据

`plugin-resolver/build.gradle`：

```groovy
plugins { id 'org.jetbrains.kotlin.jvm' }
dependencies {
    implementation "org.jetbrains.kotlin:kotlin-stdlib:$kotlin_version"
    testImplementation 'junit:junit:4.13.2'
}
```

源码 import 只有 `java.util.TreeSet` 与 `java.util.concurrent.atomic.AtomicBoolean`；没有 Android、Gson、文件、网络依赖。

隔离编译/测试（2026-11-30，JDK 21.0.13，Kotlin 2.2.21，`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`ANDROID_NDK_HOME` 全部 unset）：

- 把 `plugin-resolver/src` 复制到 `build/spike-resolver`，用最小 `settings.gradle`/`build.gradle`，直接调用 Kotlin 编译器（`kotlin-compiler-embeddable-2.2.21.jar`）。
- 主源码编译出 86 个 class。
- 7 个测试类（`SemVerTest`、`P1FixtureTest`、`CapabilityCatalogTest`、`InstallExecutionTest`、`DependencyResolverTest`、`VersionRangeTest`、`ManifestCodecTest`）全部通过：`OK (71 tests)`。
- 该 spike 只用于证据，位于被 ignore 的 `build/`，不进提交。

结论：`plugin-resolver` 已经是可直接被桌面宿主复用的纯 JVM 模块；桌面不需要它的 Android 包装。

### 2.6 Android 宿主的平台耦合（支持判断，不是本次迁移对象）

- 7 个文件使用 Room；`app` 自己有 `ChatDatabase`、`UsageDatabase`。
- 17 个文件使用 `android.util.Log`。
- 29 个文件使用 `SharedPreferences`。
- 6 个文件使用 `NotificationManager`/`NotificationManagerCompat`。
- `AiSettingsRepository` 使用 `EncryptedSharedPreferences` + `MasterKeys`；EAS 登录由 `ShellEasWebLoginActivity` 用 `WebView` 抓 Cookie。

这些数字说明桌面适配不能只替换 `Context`，还要分别设计文件、数据库、通知、日志、凭据与登录。

---

## 3. 推荐模块图

### 3.1 目标结构

```
core-domain        Kotlin/JVM，无 Android
core-api           Kotlin/JVM，无 Android；桌面契约与共享 DTO
plugin-resolver    Kotlin/JVM（已有）
kernel-core        Kotlin/JVM，新；纯生命周期/服务注册
desktop-api        Kotlin/JVM + Compose runtime（compileOnly）；桌面 UI 契约
desktop-host       Kotlin/JVM；JAR 加载、SQLite、文件、通知、日志
desktop-app        Compose Desktop 应用与打包

platform-android（逻辑分组，保留现有 Gradle 模块名）
  api              Android library；Android 专用契约，依赖 core-api/core-domain
  model            Android library；Room 实体，依赖 core-domain
  component        Android library；Android UI/工具，依赖 core-domain
  kernel           Android library；现有 PluginHost，0.11.1 不改
  app              Android 宿主
  plugin-*         Android 插件模块（dex/APK）
```

依赖规则：

- `core-domain` 不依赖任何项目模块，只依赖 Kotlin stdlib；需要 JSON 时用 Gson（JVM）。
- `core-api` 依赖 `core-domain` 与 Gson；不依赖 Android、`:api`、`:kernel`、`:app`。
- `plugin-resolver` 不依赖 `core-api`（保持现有独立性），只处理字符串/清单/版本。
- `kernel-core` 依赖 `core-api`、`plugin-resolver`；不依赖 Compose、文件系统之外只依赖 `java.io.File`。
- `desktop-api` 依赖 `core-api`；Compose 只 `compileOnly`，由宿主运行时提供。
- `desktop-host` 依赖 `core-api`、`core-domain`、`plugin-resolver`、`kernel-core`、`desktop-api`、sqlite-jdbc、SLF4J、Gson。
- `desktop-app` 依赖 `desktop-host` 与 Compose Desktop；不直接读数据库/不直接加载 JAR。
- Android `:api` 通过 `api project(':core-api')` 与 `api project(':core-domain')` 继续向插件暴露同名类；`:model`/`:component` 同理。
- 插件模块只能依赖其平台的契约模块；桌面插件只依赖 `core-api`/`desktop-api`，不依赖 `platform-desktop` 的实现。

### 3.2 为什么选独立 JVM 模块，而不是 KMP source set

选独立 JVM 模块：

1. 现有 `:api` 的 ABI 指纹由 `bundleLibCompileToJarDebug` + `javap` 生成，且 `plugin-sdk` 以固定坐标发布 `api/model/component`。改成 KMP 会改变源码目录、变体与发布坐标，风险高于收益。
2. `core-api`/`core-domain`/`plugin-resolver` 只面向 JVM/Android，不需要 iOS/Web 目标；KMP 的主要收益不存在。
3. 独立 JVM 模块可以在无 Android SDK 的 CI 上编译测试；本章 2.5 已证明这条链路可行。
4. 共享代码保持 Java 8 字节码，Android 可直接消费；桌面宿主与桌面插件用 JDK 17 字节码。KMP 的 commonMain 会把这层字节码/工具链约束复杂化。
5. 需要共享 Compose UI 时，再单独为 `desktop-api`/UI 模块评估 KMP；不要为了未来的假设先改契约模块。

被否决：KMP 单模块（`:api` 同时有 android/jvm target）。否决理由：AGP 8.6.1 + Kotlin 2.2.21 + Compose 版本矩阵未在本仓库验证；`api-abi.txt` 任务与 `plugin-sdk` 发布链需要重做；0.12 不需要非 JVM 目标。

### 3.3 `kernel-core` 的边界

`kernel-core` 只放平台无关部分：

- 服务表：`provideGlobal`、`provide`、`service`、冲突记录、可用服务重建。
- 生命周期：激活、等待依赖、`drainPending`、卸载、`purgeData`、失败阶段。
- 撤销栈：每次注册一个 effect，失败/卸载逆序撤销。
- 诊断：`PluginSnapshot`、`PluginFailure`、`PluginWaiting`、`PluginConflict`、`PluginDeclaredProvides`。
- 兼容性：`PluginCompatibility`（API/ABI/minSdk 可空）。
- 工具/hook/sync 注册表；这些是纯 JVM 契约。

`kernel-core` 不放：

- `NavEntry`、`SearchTab`、`TabContribution`、`ViewSearchTab`、`TextNavEntry`。
- Android `Context`、`Fragment`、`Intent`、`Drawable`、`Bundle`。
- `DexClassLoader`。

Android `:kernel` 在 0.11.1 保持现状。0.12.0 桌面使用 `kernel-core`；Android 继续用 `PluginHost`。0.13 再评估让 `PluginHost` 内部委托 `kernel-core`，前提是现有 `PluginHost` 测试全部通过。这个顺序避免为了桌面重构 Android 内核。

桌面宿主用自己的 `DesktopPluginHost`：

- 组合 `kernel-core` 的服务/生命周期。
- 持有 `DesktopNavRegistry`、`DesktopTabRegistry`、`DesktopSearchRegistry`。
- 通过 `CorePluginContext` 把注册暴露给插件。
- 卸载时先调用插件 `uninstall`，再逆序撤销 effect，再移除该插件的 UI 贡献。

### 3.4 共享类的移动方式与 ABI 不变式

0.11.1 的移动规则：

- 只移动“源码纯、签名不引用 Android 类型”的类；每个类保持原包名与原签名。
- `:api`、`:model`、`:component` 通过 `api project(':core-api')` / `api project(':core-domain')` 重新导出，插件编译路径不变。
- 原文件删除，不保留副本；避免两份实现。
- `Plugin`、`PluginContext`、`NavRegistry`、`SearchTab`、`TabContribution`、`ComposeUiPlugin`、`RuntimeUiService` 不移动。
- `HITA_API_VERSION` 不移动：它仍在 `Plugin.kt` 的顶层。桌面用独立 `DESKTOP_API_VERSION`，不复制 Android 版本常量。

ABI 指纹任务改造：

- 现在 `:api:generateApiAbi` 只读 `:api` 的 `classes.jar`，因此移动类会让指纹变化。
- 0.11.1 把它改为“联合视图”：把 `:api` 的 `classes.jar` 与 `:core-api` 的 jar 合并成同一个类集合，排序后对每个类执行 `javap -public`，再用同一 SHA-256 计算。
- 要求：联合类集合与移动前完全相同，签名完全相同，`api/api-abi.txt` 的字节内容不变（当前为 137 classes，摘要 `5865102503b5ec95545483c8925cb29a312a52696c7fd4e8d1e5d964899107af`）。
- 验收：`./gradlew :api:verifyApiAbi` 后 `git diff --exit-code api/api-abi.txt` 为空；如果不为空，停止合并，先修联合视图，不要直接提交新指纹。
- 兜底：如果联合视图仍无法保持指纹（例如 `javap` 解析依赖类导致签名文本变化），则把该类移动推迟到 0.12.0，并接受“需要升级 `HITA_API_VERSION` + 全量重建插件索引”的代价；这违反本次“不破坏 Android 插件 ABI”的硬约束，必须先得到用户明确批准，不能由实现者自行决定。
- 发布：`plugin-sdk` 的 POM 必须增加 `core-api`（以及需要时的 `core-domain`）依赖。否则只拿到 `:api` AAR 的插件作者会在编译期缺类。这个改动属于 0.11.1 的发布配套，不是 0.12 功能。

---

### 3.5 模块契约摘要

| 模块 | 输入 | 输出 | 错误 | 契约 |
|---|---|---|---|---|
| `core-domain` | 数值/字符串/时间戳 | 纯值对象、计算结果 | 非法参数抛 `IllegalArgumentException` | 纯函数；相同输入同一输出；不读时钟/文件/环境 |
| `core-api` | 无运行时输入 | 接口、DTO、`ServiceKey` | 无（接口声明不执行 I/O） | 只含契约；不引用 Android/LiveData/Fragment；DTO 可序列化 |
| `plugin-resolver` | 清单文本、候选索引、已安装记录、`HostProfile`、`InstallRequest` | `ResolutionPlan`/`ResolutionResult` | `ResolutionError`（不向 UI 抛异常） | 纯解析；拓扑序；确定性 key；不读系统时间/环境；安装执行通过 `PluginArtifactInstaller` 注入副作用 |
| `kernel-core` | 插件实例、描述符、服务实现 | 服务表、诊断、失败阶段 | 安装异常记录，不穿透到其它插件 | 一次安装一个撤销栈；卸载逆序撤销；服务冲突先到先得；宿主全局优先 |
| `desktop-api` | 插件 UI/导航注册 | `DesktopPanel`、`DesktopTab` | 版本不匹配由宿主拒绝，不进入 `createPanel` | Compose `compileOnly`；插件不持有宿主内部对象；卸载后注册表无残留 |
| `desktop-host` | 本地目录/索引、JAR、SQLite、ICS 文件 | DTO、已安装记录、服务表 | `InstallExecutionOutcome.Failure`、`BROKEN` 状态、结构化日志 | 原子替换；失败恢复 backup；路径不逃逸；不把 `.staging-*` 当已安装 |
| `desktop-app` | 用户操作 | Compose 界面、打包产物 | 展示宿主错误，不吞异常 | 不直接加载 JAR/不直接写 DB；只调用 `desktop-host` |

## 4. 契约拆分

### 4.1 共享契约（`core-api`）

移动/新增到 `core-api` 的内容：

- 已有且可移动：`ServiceKey`、`Hook`、`PluginTool*`、`SyncCodec`、`ThemeController`、`ReminderService`、`LiveCourseService`、`CampusService`、`dto/*`。
- 新增：`CorePlugin`、`CorePluginContext`、`PluginLogger`、`DESKTOP_API_VERSION`、`@Blocking`（替代 `TimetableDataService` 的 `@WorkerThread`）。
- 不移动：`Plugin`、`PluginContext`、`PluginApkProtocol`、`EasAccountService`/`EasSessionService`（语义属 Android EAS）。

新增接口（建议签名）：

```kotlin
interface CorePlugin {
    val id: String
    val requiresApi: Int get() = 1
    val displayName: String get() = id

    fun install(ctx: CorePluginContext)

    fun uninstall(ctx: CorePluginContext) {}

    fun purgeData() {}
}

interface CorePluginContext {
    fun <T : Any> service(key: ServiceKey<T>): T?
    fun <T : Any> provide(key: ServiceKey<T>, impl: T)
    fun filesDir(): File

    val hooks: PluginHooks
    val tools: PluginToolRegistry
    val sync: SyncRegistry
    val logger: PluginLogger
}
```

契约：

- 前置：`install` 被调用时，`filesDir()` 已创建且位于宿主插件根目录下；`service` 可读宿主全局服务。
- 后置：`install` 正常返回后，插件注册的服务/工具/hook/sync 都进入撤销栈；`uninstall` 返回后，该插件的 effect 全部撤销，服务表重建。
- 不变式：`provide` 不静默覆盖其它插件的同名服务；宿主全局服务优先；同一插件重复注册同一 key 覆盖自身旧实现，卸载时恢复到注册前。
- 违约：`install` 抛异常时，宿主撤销该插件的全部 effect，记录失败，不影响其它插件；`uninstall` 的异常记录后继续撤销，不允许中断回滚。
- 线程：`install`/`uninstall` 在宿主安装线程串行执行；`service` 读取可在任意线程，但服务实现自己的线程安全由提供者负责。

Android 旧契约保持不变：

- `Plugin`、`PluginContext` 不修改。旧插件继续按 `PluginContext.nav/searchTabs/tabs` 链接。
- `PluginContext` 与 `CorePluginContext` 的成员有重复，这是有意的：用重复换 ABI 稳定。共享实现可以抽一个内部 helper，但不要改 `PluginContext` 的公开签名。
- `SearchTab`、`ViewSearchTab`、`TabContribution`、`NavEntry`、`ComposeUiPlugin`、`RuntimeUiService` 全部留 `:api`。

### 4.2 桌面契约（`desktop-api`）

```kotlin
interface DesktopPluginContext : CorePluginContext {
    val ui: DesktopUiRegistry
    val desktopTabs: DesktopTabRegistry
}

interface DesktopUiHost {
    fun <T : Any> service(key: ServiceKey<T>): T?
    val arguments: Map<String, String>
    fun close()
    fun openExternal(uri: String): Boolean
}

interface DesktopUiPlugin : CorePlugin {
    fun createPanel(host: DesktopUiHost): DesktopPanel
}

interface DesktopPanel {
    @Composable
    fun Content()
}

data class DesktopTab(
    val id: String,
    val title: String,
    val order: Int = 100,
    val panel: (DesktopUiHost) -> DesktopPanel,
)
```

设计说明：

- `arguments` 用 `Map<String, String>`，不用 Android `Bundle`；需要结构化参数时在 `core-api` 定义 DTO，不引入平台类型。
- `DesktopUiHost` 只暴露服务、参数、关闭、打开外部 URI；不暴露宿主窗口/进程/文件系统句柄。插件要文件用自己的 `filesDir()`。
- `DesktopUiPlugin` 继承 `CorePlugin`，所以 UI 插件也必须能独立安装/卸载；UI 只是附加贡献。
- Compose ABI：`DesktopPanel.Content` 是 `@Composable`，与 Compose 编译器版本绑定。`desktop-api` 对 Compose 用 `compileOnly`；插件清单必须写 `composeVersion`，宿主在加载前做精确匹配（major.minor 相同，patch 可不同），不匹配直接拒绝并给出原因。
- 0.12 MVP 只加载内置桌面面板；第三方 `DesktopUiPlugin` 放在 feature flag 后，默认关闭。先验证逻辑插件，再开放 UI 插件。
- 被否决：让插件返回 `javax.swing.JComponent`。理由：与 Compose Desktop 的组合/主题/输入模型不一致，且需要 SwingPanel 桥接；作为 Compose 版本不匹配时的降级方案可以后续评估，不作为首版契约。

### 4.3 桌面导航与搜索

- `DesktopNavEntry(id, title, order, iconPath?, open: (DesktopUiHost) -> Unit)`：纯字符串/路径/函数，不含 `Intent`/`Drawable`。
- `DesktopSearchPage(id, title, order, createPanel)`：搜索框由宿主提供，插件只接收 query 或提供结果面板。
- 注册表实现与 `kernel-core` 的 owner 绑定；卸载按 owner 清理，不留下空 tab。
- Android 的 `SearchTabIds` 语义 id 可以复用为桌面搜索页 id；宿主映射自己的业务枚举，不依赖插件类名。

### 4.4 插件状态机

状态超过三个，用显式状态机：

| 状态 | 进入事件 | 允许动作 | 退出 |
|---|---|---|---|
| `DISCOVERED` | 扫描本地目录/索引 | 解析清单 | 解析成功 → `RESOLVED`；失败 → `REJECTED` |
| `RESOLVED` | 依赖解析成功 | 下载/复制到 staging | 文件就绪 → `STAGED` |
| `STAGED` | 文件在 `.staging-<id>` | 校验 sha256、扫描禁止包 | 通过 → `VERIFIED`；失败 → `ROLLED_BACK` |
| `VERIFIED` | 校验通过 | 备份旧目录 | 备份完成 → `BACKED_UP` |
| `BACKED_UP` | 旧版本已改名 | 换入新目录 | 换入完成 → `SWAPPED` |
| `SWAPPED` | 新文件就位 | 创建 classloader、实例化 | 成功 → `LOADED`；失败 → `RESTORING` |
| `LOADED` | 入口类实例化 | 调用 `install` | 成功 → `ACTIVE`；失败 → `RESTORING` |
| `ACTIVE` | 注册完成 | 提供服务/UI | 停用 → `DISABLED`；升级 → `BACKED_UP` |
| `DISABLED` | 用户停用 | 保留文件、卸载 effect | 启用 → `SWAPPED`/`LOADED` |
| `RESTORING` | 失败/崩溃恢复 | 删除新目录、恢复 backup、重载旧版 | 成功 → `ACTIVE`/`DISABLED`；失败 → `BROKEN` |
| `BROKEN` | 回滚失败 | 保留文件与日志，等待人工 | 重装/删除 |

不变式：

- 同一 `id` 同时最多一个 `ACTIVE` 实例。
- `installed.json` 只能在新版本进入 `ACTIVE` 后写入；写入用临时文件 + `ATOMIC_MOVE`。
- 备份目录保留到 `ACTIVE`；`ACTIVE` 后删除 backup。崩溃恢复时若发现 backup 且 `installed.json` 未更新，优先恢复 backup。
- 任何状态都不允许把 `.staging-*` 当已安装插件加载。
- 卸载先调用 `uninstall`，再撤销 effect，再删文件（`purgeData` 时先让插件清数据）。

```
DISCOVERED --resolve--> RESOLVED --stage--> STAGED --verify--> VERIFIED
   |                        |                  |                 |
   +--fail--> REJECTED      +--fail--> ROLLED_BACK              v
                                                        BACKED_UP
                                                            |
                                                         swap
                                                            v
                                                        SWAPPED --load--> LOADED --install--> ACTIVE
                                                            |                    |                 |
                                                            +--fail--> RESTORING <--fail----------+
                                                                            |
                                                              success --> ACTIVE / DISABLED
                                                              fail    --> BROKEN
```

---

## 5. 桌面插件运行时

### 5.1 产物与目录

插件产物（本地开发或下载）：

```
<plugin-id>/
  plugin.json        # 清单 v2，type = "jar"
  plugin.jar         # 只含插件类与自带库；不得含 core-api/AndroidX/Compose 宿主类
  icons/...          # 可选，清单里的 icon 路径相对此目录
```

安装根目录（XDG）：

```
$XDG_DATA_HOME/oh-my-hita/plugins/<plugin-id>/   # 默认 ~/.local/share/oh-my-hita/plugins
$XDG_DATA_HOME/oh-my-hita/plugins/installed.json
$XDG_DATA_HOME/oh-my-hita/plugins/disabled.json
$XDG_CONFIG_HOME/oh-my-hita/                      # 用户设置
$XDG_CACHE_HOME/oh-my-hita/                       # 缓存/日志轮转
```

`plugin.json` 示例：

```json
{
  "schema": 2,
  "id": "com.example.desktop.hello",
  "type": "jar",
  "name": "Hello Desktop",
  "version": "0.1.0",
  "apiVersion": 1,
  "requiresApi": 1,
  "entryClass": "com.example.desktop.HelloPlugin",
  "jvmTarget": 17,
  "provides": ["hita.core.timetable"],
  "dependencies": [
    { "id": "com.example.desktop.base", "range": "^0.1.0", "optional": false }
  ],
  "conflicts": [],
  "replaces": [],
  "composeVersion": null
}
```

字段契约：

- `schema`：只接受 1/2；`type = "jar"` 必须 `schema = 2` 且有 `entryClass`。
- `id`：合法反向域名；全局唯一；不能与内置插件冲突。
- `version`：SemVer；`VersionRange` 用它做依赖约束。
- `apiVersion`/`requiresApi`：桌面 `DESKTOP_API_VERSION`；`maxHostApi` 可选。
- `apiAbi`：桌面契约 ABI 指纹；非空时必须与宿主一致。
- `jvmTarget`：17 或 21；高于宿主运行 JDK 的插件拒绝。
- `composeVersion`：只有 `DesktopUiPlugin` 必填；与宿主 Compose 运行时精确匹配。
- `provides`：capability id；必须由 `CapabilityCatalog` 认识，或为 `hita.ui.*` 路由 token。
- `dependencies`/`conflicts`/`replaces`：直接复用 `plugin-resolver` 的 `DependencySpec` 语义。
- `entryClass`：实现 `CorePlugin` 的类；加载前只做 `Class.forName(name, false, loader)` + `isAssignableFrom`，不初始化静态块。

### 5.2 JAR 加载

- 使用 `URLClassLoader(urls, hostParent)`，父加载器只暴露白名单包：
  - `com.stupidtree.hita.api.*`（core-api 契约）
  - `com.stupidtree.hita.domain.*`（core-domain）
  - `com.stupidtree.hita.resolver.*`（resolver 类型，若插件需要）
  - `kotlin.*`、`com.google.gson.*`、Compose runtime（仅 UI 插件）
- 父加载器不暴露 `platform-desktop` 的实现类、SQLite 驱动、宿主内部工具；插件只能通过 `CorePluginContext` 取服务。
- 插件 jar 扫描：如果包含白名单包的类（重复打包），拒绝安装并提示“不要打包宿主契约”；如果包含 `android.*`/`dalvik.*`/`androidx.*`，拒绝（桌面 JAR 不允许 Android dex/类）。
- 加载顺序：父优先（parent-first）。插件自己的包由子加载器加载；不实现 child-first，避免同一契约出现两份。
- 设置/恢复线程上下文类加载器：在 `install`、`uninstall`、UI 回调、服务调用边界包裹；否则 Gson/Compose/资源加载会拿到错误 loader。
- 卸载：调用 `URLClassLoader.close()`；清理该插件的服务、hook、工具、tab、缓存。JVM 不保证类卸载；MVP 对 UI 插件要求“卸载后重启生效”，逻辑插件 best-effort。不要向用户承诺热替换一定无泄漏。
- 失败：`LinkageError`/`ClassNotFoundException`/`ClassCastException` 都归类为 `LOAD` 阶段失败；保留原始异常到诊断，rollback 后重新加载旧版。

### 5.3 版本、依赖与兼容

复用 `plugin-resolver`：

- `ManifestCodec` 解析 v1/v2；桌面清单用 v2。新增 `Channel.JAR`，`PluginType.fromWire("jar") -> JAR`，并把 `entryClass` 必填校验从 `DEX` 扩展到 `JAR`。
- `PluginType` 增加 `JAR`（0.12.0）。这是 resolver 的公开枚举，所有 `when(type)` 必须显式处理 `JAR` 或给出 `UNSUPPORTED_TYPE`；Android 市场侧对 `JAR` 返回“不支持”，桌面侧对 `DEX`/`UI`/`APK` 返回“不支持”。
- `CandidateIndex.build` 当前只排除 `APK`；桌面索引构造时必须先按 `type == JAR` 过滤，Android 索引必须排除 `JAR`，避免两个平台的安装器把对方的产物当候选。这个过滤属于调用方，不改变 resolver 的解析算法。
- `DependencyResolver` 对 `InstallRequest` 求 required 闭包、版本约束、冲突、`replaces`、optional 降级；桌面不修改算法。
- `HostProfile`：桌面填 `api = DESKTOP_API_VERSION`、`apiAbi = desktopAbi`、`sdkInt = Int.MAX_VALUE`、`abis = emptySet()`、`composeRuntime = 宿主版本`。`minSdk` 对桌面无意义，清单里的 `minSdk` 只在 Android 解释。
- `CapabilityCatalog`：桌面注入自己的定义。`hita.core.timetable` 等由桌面宿主提供时映射到 `TimetableDataService.KEY`；Android 专属 capability 在桌面解析为 unknown，安装前拒绝，而不是运行时静默返回 null。
- `DependencyInstallExecutor`：桌面实现 `PluginArtifactInstaller`，`install(node)` 执行 5.4 的 stage/verify/swap/load；`enable(id)` 重新加载已安装但停用的插件；`uninstall(id)` 走状态机回滚。
- `RuntimeServiceVerifier`：`CapabilityServiceVerifier` + `DesktopPluginHost.hasService(name)`，在安装后校验 `provides` 真的注册了服务；失败按 `InstallExecutionOutcome.Failure` 回滚本次新增节点。
- `SingleFlight`：桌面安装/卸载/启用共用一把单飞锁，第二个操作返回 `BUSY`，不排队。

### 5.4 安装、卸载与回滚序列

安装（单插件）：

1. `prepare`：从索引/本地目录复制到 `.staging-<id>/`；计算 sha256；与清单/索引比对；扫描 jar 禁止包。
2. `resolve`：`DependencyResolver.resolve` 得到拓扑序；required 失败直接返回，不碰已安装文件。
3. `backup`：若 `<id>` 已存在，改名为 `.backup-<id>`；写 `transaction.json`（id、oldVersion、newVersion、phase）。
4. `swap`：staging 改名为 `<id>`；写入 `installed.json` 的临时文件，不 rename。
5. `load`：创建 classloader，解析 `entryClass`，实例化 `CorePlugin`；调用 `host.install`。
6. `activate`：`install` 成功，服务/UI 注册完成；`installed.json` 原子替换；删除 backup；删除 `transaction.json`。
7. 失败：卸载新实例、撤销 effect、删除新目录、恢复 backup、重载旧版；`installed.json` 保持旧记录；记录 `rollbackFailures`。

卸载：

1. 用户确认“卸载”或“卸载并清除数据”。
2. `purgeData`（如果选择）在 effect 撤销前调用；插件自己清理 `filesDir()` 内数据。
3. 调用 `uninstall`；异常记录后继续。
4. 逆序撤销 effect；从 UI 注册表移除该 owner 的所有贡献；重建可用服务；`drainPending`。
5. 删除插件目录；更新 `installed.json`/`disabled.json`；关闭 classloader。

崩溃恢复：

- 启动时扫描 `transaction.json` 与 `.backup-*`/`.staging-*`：
  - 有 backup 且 installed.json 仍是旧版本 → 删除新目录，backup 改名回 `<id>`。
  - 有 staging 且无对应 installed 记录 → 删除 staging。
  - 有 backup 且 installed.json 已是新版本 → 删除 backup（安装已提交）。
- 单插件恢复失败标记 `BROKEN`，不影响其它插件；UI 显示原因并提供“重装/删除”。

与 registry v2 的关系：

- `plugin-resolver` 是唯一清单/版本/依赖实现；桌面是第三个消费者（Android dex、Android UI APK、桌面 JAR），不复制解析逻辑。
- 桌面读取与 Android 相同 schema 的索引；建议单独发布 `desktop-index.json`，避免 Android 市场展示 `type=jar` 条目。索引生成器只增加 `type=jar` 与 `jvmTarget`/`composeVersion` 字段，不改 v2 语义。
- `installed.json` 使用 `InstalledRecord` 的字段（id/version/type/provides/enabled/legacy/conflicts/replaces），桌面额外存 `jvmTarget`/`entryClass`/`sha256`，作为扩展字段；读取时忽略未知字段。
- 0.12 不做跨插件事务快照；沿用 P1 的“本次新增节点逆序回滚”。跨插件快照/锁文件属于后续阶段，文档中明确不承诺。

### 5.5 信任模型

- 无沙箱：JAR 以当前用户权限运行，可读写用户文件、访问网络。classloader 只隔离命名空间，不是安全边界。
- 必做：sha256 校验、来源 allowlist、安装前展示 `provides`/依赖/权限说明、可选签名验证；本地开发模式允许未签名但显示警告。
- 不做：`SecurityManager`（JDK 21 已移除/弃用）、自造字节码沙箱、承诺“插件不能访问网络”。这些会制造虚假安全感。

---

## 6. 数据与平台适配

### 6.1 数据流

```
桌面 UI (Compose)
  └─ DesktopTimetableRepository (desktop-host)
       ├─ SQLite JDBC (host DB)
       ├─ TimetableDataService 实现（供插件/内置页面）
       └─ DTO (core-api)
ICS 文件
  └─ DesktopIcsCodec (desktop-host, ical4j 或自写)
       └─ IcsImportRequestDto/IcsImportResultDto (core-api)
            └─ DesktopTimetableRepository
插件安装
  registry/本地目录
    └─ ManifestCodec → CandidateIndex → DependencyResolver → ResolutionPlan
         └─ DesktopArtifactInstaller（stage/verify/swap）
              └─ JarPluginLoader → DesktopPluginHost → 服务/UI 注册表
```

变形点：

- DB 行 ↔ DTO：只在 `desktop-host` 的 mapper 中发生；UI 与插件只看到 DTO。
- ICS 文本 ↔ DTO：只在 `DesktopIcsCodec` 中发生；不把 `java.sql.Timestamp`/Room 实体带进桌面契约。
- 清单 JSON ↔ `PluginManifestV2`：只在 `ManifestCodec` 中发生；桌面不手写第二套 parser。

`core-domain` 的 JDK 模块依赖（2026-11-30 实测）：`jdeps --multi-release 11 --list-deps core-domain/build/libs/core-domain.jar` 输出 `java.base`、`java.sql`；引用点是 `TimeInDay -> java.sql.Timestamp`。桌面运行时如果缺少 `java.sql`，加载 `TimeInDay` 会失败。处理结论见 8.3：桌面打包显式加入 `java.sql`，本轮不改 `TimeInDay` 签名。

桌面首版由宿主全局提供的服务（`provideGlobal`，插件只读）：

| 服务 | 实现 | 说明 |
|---|---|---|
| `TimetableDataService.KEY` | `DesktopTimetableRepository` | DTO-only；SQLite/JDBC |
| `ThemeController.KEY` | `DesktopThemeController` | 夜间模式/字体缩放/主题令牌 |
| `ReminderService.KEY` | `DesktopReminderService` | 调度器 + libnotify |
| `LiveCourseService.KEY` | `DesktopLiveCourseService` | 定时打开 URL/通知 |
| `ReminderService`/`LiveCourseService` 的 Android 语义在桌面不等价 | — | 精确闹钟、开机恢复不承诺；接口文档已说明 |

不提供的服务：`HostEnvironmentService`、`BackgroundTaskService`、`WidgetContentProvider`、`RuntimeUiService`、`EasService`/`EasUiService`、所有 `LiveData` 服务。依赖这些能力的 JAR 在解析阶段因 capability 缺失被拒绝，而不是运行时拿到 null。

### 6.2 SQLite / SQLDelight

决策：0.12 用 **SQLite JDBC**（`org.xerial:sqlite-jdbc`）+ 手写 SQL/DAO，不引入 SQLDelight。

理由：

- Android 现有数据层是 Room，实体带 Room 注解且被插件直接引用；SQLDelight 需要重写 DAO/实体，属于跨平台数据层重构，不是桌面 MVP 的必要条件。
- 桌面是全新数据库，没有历史数据迁移负担；先用与 `TimetableDataService` 对齐的逻辑 schema，后续可替换实现。
- SQLDelight 会引入 Gradle 插件、生成代码与 schema 迁移工具，和 0.11.1 的“纯重构”边界冲突。

契约：

- 数据库文件：`$XDG_DATA_HOME/oh-my-hita/hita.db`；`PRAGMA journal_mode=WAL`、`foreign_keys=ON`。
- schema 版本表 `schema_version`；每次迁移一个事务；失败回滚并保留备份。
- 逻辑表（首版）：`timetables(id, name, eas_code, provider_id, current_week, total_weeks)`、`subjects(id, timetable_id, name, color, teacher)`、`events(id, timetable_id, subject_id, day_of_week, start_period, end_period, weeks, location, note)`、`meta(key, value)`。字段名可调整，但 DTO 映射必须稳定；`TimetableDataService` 的 DTO 是唯一跨模块形状。
- 桌面 `TimetableDataService` 实现必须满足接口的阻塞/线程约定；UI 通过 `Dispatchers.IO` 调用。
- 插件数据库：插件用 `filesDir()/data.db`；宿主不读插件库。首版不提供 `DatabaseProvider` 服务；如果插件需要 SQLite，自己在 JAR 里带驱动或用宿主可选服务（0.13 再定）。
- 被否决：在桌面复用 Room。Room 的运行时/编译器面向 Android，桌面没有 `android.database`；强行用 Room JVM 变体需要大量 shim，不可取。

### 6.3 ICS

- `TimetableDataService` 已经是 DTO-only（除 `@WorkerThread` 注解），桌面实现直接复用它的 DTO。
- `component/IcsImportUtils` 依赖 `android.content.Context`、`android.net.Uri`、`ContentResolver`，不能复用。
- `model/IcsImportModels` 的字段是 Room 实体，不能原样移到 `core-domain`；桌面不要 import 它。
- 桌面新建 `DesktopIcsCodec`：输入 `Path`/`String`，输出 `IcsImportRequestDto` 或 `TimetableSnapshotDto`；解析用 ical4j（纯 JVM）或自写最小 VCALENDAR parser；导出用 DTO。
- 验收：同一 ICS 在 Android 与桌面导入后，事件数、时间、科目名一致；用固定 fixture 做 golden test。

### 6.4 文件

- 插件目录：`pluginsDir/<id>`；`filesDir()` 返回此目录，宿主保证存在且在根目录下。
- 路径安全：所有插件传入的相对路径用 `root.resolve(path).normalize()`，并检查 `startsWith(root)`；拒绝绝对路径、`..` 逃逸、符号链接逃逸。
- 写入：临时文件 + `Files.move(..., ATOMIC_MOVE)`；跨文件系统失败时回退为“写临时 + 删除旧 + 改名”，并记录。
- 权限：插件目录 `0700`；宿主配置目录 `0700`；日志不写凭据。

### 6.5 通知与提醒

- `ReminderService`/`LiveCourseService` 已移入 `core-api`，桌面实现：
  - `DesktopReminderService`：`ScheduledExecutorService` + `notify-send`（libnotify）或托盘气泡；`canScheduleExactAlarms()` 返回 false（桌面无精确闹钟语义），`canPostNotifications()` 检测 `notify-send`/DBus 可用性。
  - `DesktopLiveCourseService`：定时任务 + 打开 URL；不启动后台服务进程。
- 关机/重启恢复：桌面不做系统级持久调度；启动时读取 `reminders.json`，把未来提醒重新排入 executor；已过期提醒丢弃并记日志。
- 被否决：为通知引入 systemd 服务/常驻守护进程。首版不需要，增加安装/权限复杂度。

### 6.6 日志

- `core-api` 新增 `PluginLogger`（`debug/info/warn/error(message, throwable?)`）；`CorePluginContext.logger` 提供。
- Android 适配器包 `android.util.Log`；桌面用 SLF4J + logback，输出到 `$XDG_STATE_HOME/oh-my-hita/logs/`（默认 `~/.local/state/...`），按大小轮转。
- 插件不得直接使用 `android.util.Log`；桌面 JAR 扫描拒绝 `android.*` 引用。
- 宿主日志包含插件 id、阶段、异常栈；不记录凭据、Cookie、完整文件路径中的用户名。

### 6.7 凭据

- Android 现状：`EncryptedSharedPreferences` + Android Keystore；EAS WebView Cookie。
- 桌面 0.12：不实现 EAS 登录，因此不需要 EAS 凭据存储。
- 未来桌面凭据存储：优先 OS keyring（libsecret/`secret-tool`，或 JNA 绑定）；不可用时退化为 `0600` 文件并明确警告；不把密钥写入日志/崩溃报告。
- 被否决：用 `java.util.prefs` 存明文 token、把 Android Keystore 逻辑搬到桌面。

### 6.8 EAS 登录首版结论

**不做。** 理由：

- 现有登录是 `ShellEasWebLoginActivity` 的 WebView + Cookie 抓取（`android.webkit.CookieManager`），Compose Desktop 没有内置 WebView。
- 教务 SSO/验证码/会话 Cookie 不能用简单 HTTP 表单替代；伪登录会带来账号风险与维护负担。
- 首版桌面用 ICS 导入、手工课表、只读缓存满足核心场景；EAS 登录放到 0.13，评估 JCEF/WebKitGTK 嵌入或外部浏览器 + 回环回调。

---

## 7. 迁移阶段

### Phase 0 — 0.11.1 纯重构/预热

范围：

1. 新建 `core-domain`：移动 `DataState`、`TimeInDay`、`TimePeriodInDay`、`TimeMath`、`TermItem`、`EASToken`、`ScoreSummary`、`ShenzhenCreditProgress`、`ShenzhenTrainingPlan`、`CourseResourceItem`、`BuildingItem`；`:component`/`:model`/`:api` 重新导出。
2. 新建 `core-api`：移动 `ServiceKey`、`Hook`、`PluginTool`、`SyncCodec`、`ThemeController`、`ReminderService`、`LiveCourseService`、`CampusService`、`dto/*`；新增 `CorePlugin`/`CorePluginContext`/`PluginLogger`。
3. 把 `:api:verifyDtoPurity` 的检查对象迁到 `core-api`（或在新模块复制同一任务），保证 DTO 仍不引入 Room/LiveData/Android。
4. 改造 `:api:generateApiAbi` 为 `:api` + `:core-api` 联合视图；验证 `api-abi.txt` 不变。
5. 更新 `plugin-sdk` 发布 POM（如果本仓库负责）；补 `core-api`/`core-domain` 的 JVM 测试。
6. 修正文档中“kernel 不依赖 Android”的错误表述；不改 `:kernel` 代码。

验收：

- `./gradlew :core-domain:test :core-api:test :plugin-resolver:test` 在无 Android SDK 环境通过。
- `./gradlew :api:testDebugUnitTest :kernel:testDebugUnitTest :api:verifyApiAbi` 通过。
- `git diff --exit-code api/api-abi.txt` 为空。
- 用一个旧 dex 插件与一个旧 UI APK 做加载冒烟；行为与 0.11.0 一致。
- Android 版本仍为 0.11.1，`HITA_API_VERSION = 15`。

先做哪个：**先 `core-domain`，再 `core-api`**。`core-domain` 不参与 `api-abi.txt`，风险最低；`core-api` 单独一个 PR，专门验证 ABI 联合视图。

删除：移动后的原文件（不保留副本）；`:component`/`:model` 中对已移动类的重复声明；过时的“kernel 可 JVM 直跑”注释。不删除任何 Android 功能模块。

### Phase 1 — 0.12.0 桌面 MVP

范围：

1. `plugin-resolver` 增加 `PluginType.JAR`、`Channel.JAR` 与 `jvmTarget`/`composeVersion` 清单字段；更新所有 `when` 分支与 fixture。
2. 把 `TimetableDataService` 移到 `core-api`，用 `core-api` 的 `@Blocking` 替换 `androidx.annotation.WorkerThread`；方法签名不变，旧 Android 插件不受注解影响。
3. 新建 `kernel-core`：服务表、生命周期、撤销栈、诊断、兼容性；桌面 `DesktopPluginHost` 使用它。
4. 新建 `desktop-host`：JAR 加载、`installed.json`、状态机、回滚、SQLite、ICS、文件、通知、日志。
5. 新建 `desktop-api`：`DesktopPluginContext`、`DesktopUiHost`、`DesktopUiPlugin`、`DesktopTab`；Compose `compileOnly`；生成 `desktop-api-abi.txt`。
6. 新建 `desktop-app`：Compose Desktop 主窗口、课表/ICS/插件管理三块内置界面；第三方 UI 插件默认关闭。
7. 打包：`packageDeb`、`packageAppImage`；桌面文件/图标；版本 0.12.0。

验收：

- 本地目录安装一个示例 JAR 插件：服务注册成功、UI 入口出现、卸载后入口消失、重装可恢复。
- 安装失败（sha 错、entryClass 错、install 抛异常）逐项回滚；`installed.json` 不变；旧版本恢复。
- 启动时崩溃恢复：手工制造 `.backup-*`/`transaction.json`，启动后恢复旧版并清理 staging。
- 桌面 UI smoke：`xvfb-run` 启动，窗口出现，打开课表/插件页；截图存档。
- deb/AppImage 在 Ubuntu 22.04 + JDK 17、Ubuntu 24.04 + JDK 21 安装并启动。
- Android 回归：现有测试 + 旧插件加载；`HITA_API_VERSION` 仍为 15。

不做：WebUI、EAS 登录、第三方 Compose UI 插件默认启用、跨插件事务快照、插件沙箱。

### Phase 2 — 0.13+

- 桌面 UI 插件正式开放（Compose ABI 校验、示例 SDK、崩溃隔离）。
- EAS 登录：嵌入式浏览器或外部浏览器 + 回环回调；凭据进 OS keyring。
- `PluginHost` 与 `kernel-core` 统一；删除重复生命周期实现。
- 数据层评估 SQLDelight/共享 schema；只在有跨平台迁移需求时做。
- 桌面市场 UI、更新检查、签名验证、可选沙箱/权限模型。

### 7.1 阶段串联链

```
core-domain 提取
  → core-api 提取 + ABI 联合校验
    → resolver 增加 JAR
      → kernel-core 生命周期
        → desktop-host 安装/数据适配
          → desktop-app UI + 打包
```

每一箭头的前置产物是下一阶段的输入；任何一步失败只回退该阶段，不把桌面代码塞进 Android 模块。

---

## 8. 测试与打包

### 8.1 测试分层

| 层 | 范围 | 命令 | 验收 |
|---|---|---|---|
| 纯 JVM 单测 | `core-domain`、`core-api`、`plugin-resolver`、`kernel-core` | `./gradlew :core-domain:test :core-api:test :plugin-resolver:test :kernel-core:test` | 无 Android SDK 环境通过 |
| 桌面宿主单测 | 清单、状态机、回滚、路径安全、SQLite、ICS | `./gradlew :desktop-host:test` | 失败路径覆盖：sha 错、load 错、install 抛异常、回滚失败 |
| 桌面 UI smoke | Compose 窗口、课表页、插件页 | `xvfb-run -a ./gradlew :desktop-app:desktopTest` | 窗口创建、页面切换、截图生成 |
| Android 回归 | `:api`、`:kernel`、`:app` | `./gradlew :api:testDebugUnitTest :kernel:testDebugUnitTest` | 与 0.11.0 行为一致 |
| ABI | `api-abi.txt`、桌面 ABI | `./gradlew :api:verifyApiAbi` | 0.11.1 指纹不变 |
| 打包 | deb/AppImage | `./gradlew :desktop-app:packageDeb :desktop-app:packageAppImage` | 安装/启动/卸载冒烟 |

桌面 UI smoke 细节：

- 用 Compose UI test 的 `runComposeUiTest` 创建主界面，注入 fake repository/fake plugin host；断言 tab 与插件入口可见。
- 另加真实启动 smoke：`xvfb-run -a ./gradlew :desktop-app:run`，等待窗口标题出现，截图到 `build/reports/desktop-smoke.png`；看到重叠/空白必须修。
- 视觉产物必须渲染后交付，不能只跑无头逻辑测试。

### 8.2 JDK 与字节码

| 模块 | 字节码 | 说明 |
|---|---|---|
| `core-domain`、`core-api`、`plugin-resolver`、`kernel-core` | Java 8（`jvmTarget=1.8`） | Android 可直接消费；桌面也可加载 |
| `desktop-api`、`desktop-host`、`desktop-app` | Java 17 | 桌面宿主基线；JDK 21 运行 |
| 桌面插件 JAR | 17（推荐）或 21 | 清单写 `jvmTarget`；宿主拒绝高于运行 JDK 的插件 |
| Android 插件 dex | 1.8 + d8 | 不变 |

CI 矩阵：Ubuntu 22.04 + JDK 17、Ubuntu 24.04 + JDK 21。纯 JVM job 不设置 `ANDROID_HOME`；Android job 保留现有 SDK。`packageDeb` 需要 `dpkg-deb`/`fakeroot`；`packageAppImage` 需要 AppImage 工具链，CI 镜像要预装。

### 8.3 打包

- Compose Desktop `nativeDistributions`：`targetFormats(Deb, AppImage)`，`packageName = "oh-my-hita"`，`packageVersion = "0.12.0"`，`linux { debMaintainer; menuGroup; appCategory }`。
- **JDK 模块**：`core-domain` 的 `TimeInDay` 引用 `java.sql.Timestamp`，`jdeps` 结果为 `java.base`、`java.sql`。桌面打包必须显式包含该模块：Compose Desktop 在 `nativeDistributions { modules("java.sql") }` 中加入，等价 jpackage 参数为 `--add-modules java.sql`。打包验收要检查生成的 runtime image：`java --list-modules | grep '^java.sql'` 必须命中；缺少时桌面启动/课表加载失败。
- 本轮不改 `TimeInDay` 签名。若后续打包无法稳定加入 `java.sql`，最小回退是把 `Timestamp` 构造器移到 Android 适配层，`core-domain` 只保留 `TimeInDay(hour, minute)` 与 `Calendar` 构造器；这是 0.13 的可选清理，不是 0.12 的前置条件。
- deb 校验：`dpkg-deb -I`、`dpkg-deb -c`；在干净 Ubuntu 容器安装、启动、卸载。
- AppImage 校验：`--appimage-extract` 检查 `AppRun`、`.desktop`、图标；`xvfb-run` 启动。
- 不做：Flatpak/Snap 首版（增加运行时与权限模型，和 deb/AppImage 重复）。
- 签名：deb 用仓库密钥签名属于发布流程；本文不定义密钥管理，但要求产物带 SHA-256 校验和。

---

## 9. 被否决方案

| 方案 | 否决理由 |
|---|---|
| WebUI 首版 | 不解决 JVM 插件宿主；引入浏览器运行时、前后端协议与第二套 UI；与现有 Android 插件 ABI 无法复用；WebUI 明确不在本次范围 |
| Flutter 桌面 | Dart 运行时与 JVM 插件 ABI 不兼容；要重写契约/数据层；打包与系统集成另起一套；无法复用 `plugin-resolver` 与 Kotlin 领域代码 |
| 直接复用 Android dex | Ubuntu JVM 没有 ART/`DexClassLoader`；dex 不是 JVM 字节码；Android 类（Fragment/Room/Context）不存在；用模拟器/ART 不是桌面方案 |
| 把 `:kernel` 原样搬 Desktop | 模块是 AGP Android library；`PluginLoader` 依赖 `dalvik.system.DexClassLoader`；`PluginHost` 公开签名含 `SearchTab`/`NavEntry` 等 Android 类型；JVM 上直接 `NoClassDefFoundError` |
| 0.12 上 KMP 单模块 | 改动 `:api` 源码集/变体/发布坐标；AGP+Kotlin+Compose 矩阵未验证；无 iOS/Web 目标；ABI 任务需重写。独立 JVM 模块成本更低 |
| 桌面复用 Room | Room 运行时/编译器面向 Android；桌面无 `android.database`；需要大量 shim。用 SQLite JDBC + DTO |
| 0.12 上 SQLDelight | 需要重写 Room DAO/实体与插件 schema；没有历史桌面数据；延后到有明确跨平台 schema 需求时 |
| 用 Swing 作为桌面插件 UI 契约 | 与 Compose Desktop 的组合/主题/输入模型不一致；需要 SwingPanel 桥接；作为 Compose 不匹配的降级可以后续评估，不作为首版契约 |
| 给桌面 JAR 做“沙箱” | JVM 内 classloader 不是安全边界；`SecurityManager` 在 JDK 21 不可用；自造沙箱成本高且容易给用户虚假安全感。首版明确不承诺 |

---

## 10. 风险与不可逆点

| 风险 | 影响 | 缓解 | 不可逆点 |
|---|---|---|---|
| `api-abi.txt` 因移动类而变化 | 旧插件被 ABI 校验拒绝 | 联合视图；0.11.1 强制 `git diff` 为空；旧插件冒烟 | 一旦发布新指纹且旧插件带旧 `apiAbi`，无法自动兼容 |
| `plugin-sdk` POM 未加 `core-api`/`core-domain` | 插件作者编译缺类 | 0.11.1 同步发布 POM；模板工程验证 | 已发布坐标不可静默改依赖，需新版本 |
| 桌面插件 ABI 首次发布 | 后续改 `CorePlugin`/`DesktopUiHost` 会破坏第三方 | 独立 `DESKTOP_API_VERSION` + `desktop-api-abi.txt`；1.0 前明确实验性 | 第三方插件编译后，契约变更不可免费回退 |
| Compose 编译器/运行时 ABI | UI 插件运行时崩溃/链接错误 | 清单 `composeVersion` 精确匹配；首版默认关闭第三方 UI | 已发布的 UI 插件 jar 与编译器版本绑定 |
| 无沙箱 | 恶意/有 bug 插件以用户权限读写文件、联网 | 来源 allowlist、sha256、签名、安装前说明；不承诺隔离 | 用户信任一旦建立，收紧密码模型会破坏现有插件 |
| EAS 登录缺失 | 桌面用户无法直接同步教务 | 首版 ICS/手工；0.13 嵌入式浏览器 | 若先用非官方 HTTP 登录，后续迁移成本高且账号风险 |
| JVM 类卸载不可靠 | 卸载后内存/线程泄漏 | 逻辑插件 best-effort；UI 插件要求重启；监控线程 | 已加载类的静态状态无法强制清除 |
| JDK 17/21 字节码混用 | 插件在低版本 JDK 无法加载 | 清单 `jvmTarget`；宿主启动检查；CI 双 JDK | 发布 21 字节码插件后，17 用户无法使用 |
| SQLite schema 分叉 | 桌面/Android 数据不一致 | DTO 契约 + 固定 fixture + 迁移测试；桌面独立 schema 版本 | 用户数据写入后，schema 变更需要迁移脚本 |
| 跨插件安装无快照 | 多插件安装中途失败留下部分新版本 | 0.12 沿用 P1 单节点回滚；文档明确不承诺事务；后续 P2 快照 | 已提交的依赖节点不会因根失败自动回退（当前设计限制） |
| Android `:kernel` 重构延后 | 两套生命周期实现漂移 | `kernel-core` 与 `PluginHost` 共享测试场景；0.13 统一 | 漂移越久，统一成本越高 |

---

## 11. 落地检查清单

0.11.1 合并前：

- [ ] `core-domain` 无 Android import；`./gradlew :core-domain:test` 在无 SDK 环境通过。
- [ ] `core-api` 无 Android import；`./gradlew :core-api:test` 在无 SDK 环境通过。
- [ ] `api-abi.txt` 未变化；`./gradlew :api:verifyApiAbi` 通过。
- [ ] 旧 dex 插件、旧 UI APK 加载冒烟通过。
- [ ] `plugin-sdk` POM 已包含新模块（若发布）。
- [ ] `HITA_API_VERSION` 仍为 15。

0.12.0 发布前：

- [ ] `PluginType.JAR` 的 all-when 分支已覆盖；Android 对 JAR 返回 unsupported。
- [ ] 安装/卸载/停用/启用/崩溃恢复 5 条路径各有自动化测试。
- [ ] 路径逃逸、重复打包契约类、Android 类进 JAR 三类拒绝测试通过。
- [ ] 桌面 UI smoke 截图已渲染并检查。
- [ ] Ubuntu 22.04/JDK 17、24.04/JDK 21 的 deb/AppImage 安装启动通过。
- [ ] Android 回归通过，`HITA_API_VERSION` 仍为 15。
- [ ] 文档明确“无沙箱”“EAS 登录未实现”“UI 插件实验性”。

---

## 附录 A：证据来源

- `settings.gradle`：模块清单（`api`、`model`、`kernel`、`plugin-resolver`、`app`、`plugin-*`）。
- `api/build.gradle:1-43`：Android library、Fragment/LiveData/Gson 依赖、`verifyDtoPurity`、`generateApiAbi`。
- `api/api-abi.txt`：137 classes，摘要 `5865102503b5ec95545483c8925cb29a312a52696c7fd4e8d1e5d964899107af`。
- `model/build.gradle:30-33`：Room/Gson/`:component` 依赖。
- `model/src/main/java/...`：5 个 Room 实体、11 处 Room 注解、`ClassroomItem` 的 `org.json`、`IcsImportModels` 引用 Room 实体。
- `kernel/build.gradle:1-33`：Android library、`:api`、`:plugin-resolver`。
- `kernel/src/main/java/.../PluginLoader.kt:4`：`dalvik.system.DexClassLoader`。
- `kernel/src/main/java/.../PluginHost.kt:6-24`：`NavEntry`/`SearchTab`/`TabContribution`/`ViewSearchTab`/`TextNavEntry` import。
- `plugin-resolver/build.gradle`：`org.jetbrains.kotlin.jvm`，仅 stdlib + JUnit。
- `plugin-resolver/src`：import 仅 `java.util.TreeSet`、`java.util.concurrent.atomic.AtomicBoolean`。
- 2026-11-30 隔离 spike：Kotlin 2.2.21 + JDK 21.0.13，Android 环境变量 unset；86 个主类，71 个测试 `OK`。
- `app/src/main/java/com/stupidtree/hitax/HApplication.kt:56`：`PluginHost(pluginsDir = File(filesDir, "plugins"))`。
- `app/src/main/java/com/stupidtree/hitax/market/PluginInstaller.kt`：prepare/attach/backup/restore 现有 Android 安装语义。
- `app/src/main/java/com/stupidtree/hitax/shell/ShellEasWebLoginActivity.kt`：WebView + Cookie 登录。
- `app/src/main/java/com/stupidtree/hitax/agent/settings/AiSettingsRepository.kt`：`EncryptedSharedPreferences` + `MasterKeys`。
- `component/src/main/java/com/stupidtree/hitax/utils/IcsImportUtils.kt`：`Context`/`Uri`/`ContentResolver`，不可直接桌面复用。
- `gradle/runtime-plugin-dex.gradle`：d8 生成 runtime dex，宿主提供 API/AndroidX。

## 附录 B：`plugin-resolver` 隔离 spike 命令（摘要）

```bash
# 仅用于证据；在 build/spike-resolver 中复制 plugin-resolver/src
env -u ANDROID_HOME -u ANDROID_SDK_ROOT -u ANDROID_NDK_HOME \
  java -cp "$KOTLIN_COMPILER:$KOTLIN_STDLIB:$TROVE4J:$KOTLIN_REFLECT:$COROUTINES:$ANNOTATIONS" \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -classpath "$KOTLIN_STDLIB" -jvm-target 1.8 \
  -d build/spike-resolver/out $(find build/spike-resolver/src/main/kotlin -name '*.kt')

# 测试编译后：
env -u ANDROID_HOME -u ANDROID_SDK_ROOT \
  java -cp "$KOTLIN_STDLIB:build/spike-resolver/out:build/spike-resolver/out-test:$JUNIT:$HAMCREST" \
  org.junit.runner.JUnitCore <TestClasses...>
# 实际结果：OK (71 tests)
```
