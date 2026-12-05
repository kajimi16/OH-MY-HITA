# 10 分钟写出你的第一个桌面 JAR 插件

> 面向中文社区开发者（及 AI 编码代理）的从零到一教程。
> 读完照做 10 分钟，你会得到一个能装进桌面宿主、成功加载、再卸载的 `.jar` 插件。
> 推荐从独立 v2 模板开始；也可在主仓内使用自带示例。

## 方式 A：不用克隆宿主，独立开发 v2 插件

把 [templates/desktop-plugin](../templates/desktop-plugin/) 整个目录复制到自己的空仓库（包含隐藏文件），使用 JDK 17 和 Gradle 8.7。该工程不使用宿主 Gradle 模块；契约通过 Maven 提供：

- `io.github.kajimi16.ohmyhita:desktop-api:2.0.0`，传递依赖 `core-api:1.0.0`。两者都不发布 Android 或 Compose 依赖。
- 模板默认读取 [plugin-sdk 的 Maven 仓库](https://github.com/oh-my-hita/plugin-sdk/tree/master/maven)。**正式同步完成前**，可用下面本地暂存目录验证，避免依赖尚未上线的版本。

```sh
# 在主仓执行，由维护者或本地验收人员导出。
./gradlew :core-api:publishAllPublicationsToStagingRepository :desktop-api:publishAllPublicationsToStagingRepository
python3 -B scripts/verify_desktop_sdk.py

# 在独立模板仓执行。远端上线后也可以省略 -PhitaSdkRepository。
gradle test jar -PhitaSdkRepository=/absolute/path/to/OH-MY-HITA/build/desktop-sdk/maven
```

模板的 `build/libs/*.jar` 可在桌面宿主「插件 → 安装本地 JAR」加载。它示范了 Compose 面板和 `DesktopAgendaProvider`，契约与 Compose 只用于编译，由宿主提供。发布时从模板 CI 下载 JAR，核对其中 `META-INF/plugin.json`，记录正式产物 URL 与 SHA-256，再按 [registry](https://github.com/oh-my-hita/registry) 的维护说明提交 `manifests/desktop/` 上架 PR。

**维护者同步**：将 `build/desktop-sdk/maven/io/github/kajimi16/ohmyhita/` 下两个新版本目录连同 POM、JAR、sources 和校验和通过 SDK 仓 PR 同步，保留已有工件及校验和；不要覆盖已发布的版本。Gradle 本地暂存拒绝覆盖同坐标版本，重新导出时使用 `-PdesktopSdkStagingDir=/path/to/empty/maven`。独立模板仓可直接从脚手架目录迁出，不需要主仓源码。

## 方式 B：在主仓内使用示例

## 0 分钟：先弄清三件事

桌面插件体系只有三个角色：

| 角色 | 模块 | 作用 |
|---|---|---|
| 契约 | `:desktop-api` | 插件唯一允许依赖的接口：`DesktopPlugin`、`DesktopPluginContext`、`DesktopNavRegistry`，以及版本号 `DESKTOP_API_VERSION` |
| 宿主 | `:desktop-host` + `:desktop-app` | 读清单、校验、加载 JAR、管理安装/卸载；`:desktop-app` 是 Compose Desktop 桌面应用 |
| 模板 | `:sample-desktop-plugin` | 能直接打包的最小可用插件，照着改就行 |

关键边界先说清楚：**桌面端是纯 JVM，不依赖 Android SDK**。
插件只能依赖 `:desktop-api`（及它导出的 `:core-api`），不要依赖 `:api`、`:app`、`:kernel` 等 Android 模块，
也不要在插件代码里使用 Android SDK；桌面 Compose 的 `androidx.compose.*` 由宿主提供，只用 `compileOnly`。违反的后果见第 8 节。

## 1 分钟：准备环境

```bash
git clone https://github.com/kajimi16/OH-MY-HITA.git
cd OH-MY-HITA
```

前置要求（见 `CONTRIBUTING.md`）：

- **JDK 17**（Android 与桌面模块共用）。验证：`java -version` 应输出 `17` 开头。
- 构建用 Gradle Wrapper：`./gradlew`（Gradle 8.7）。首次执行会下载依赖，多模块配置加载约 1–2 分钟，
  出现 `prefer settings repositories` 警告是正常的，只要最后输出 `BUILD SUCCESSFUL` 即可。

## 2 分钟：看懂模板的目录结构

```
sample-desktop-plugin/
├── build.gradle                        # 构建配置：JVM 17、compileOnly 依赖、jar 定名
└── src/main/
    ├── kotlin/com/stupidtree/hita/desktop/sample/
    │   └── SampleDesktopPlugin.kt      # 插件入口类，唯一需要写的代码
    └── resources/META-INF/
        └── plugin.json                 # 插件清单：宿主靠它认出你的插件
```

模板只做两件事（见 `SampleDesktopPlugin.kt` 的中文注释）：

1. `install` 里向宿主提供一个字符串服务：`ctx.provide(GREETING_KEY, "hello from sample desktop plugin")`；
2. `install` 里注册一个导航项：`sample.greeting`，标题 `Sample Plugin`，排序 `order = 500`。

`uninstall` 里只记一行日志——注册的服务与导航项由宿主在卸载时自动撤销，不用你手动清理。

## 3 分钟：看懂插件契约

契约全在 `:desktop-api`，入口类必须实现 `DesktopPlugin` 接口
（`desktop-api/src/main/kotlin/com/stupidtree/hita/desktop/api/DesktopPlugin.kt`）：

```kotlin
interface DesktopPlugin {
    val id: String            // 全局唯一 id，建议反向域名，如 com.example.myplugin
    val requiresApi: Int      // 依赖的 DESKTOP_API_VERSION；高于宿主版本时拒绝加载
    val displayName: String   // 人类可读名称，默认等于 id
    fun install(ctx: DesktopPluginContext)
    fun uninstall(ctx: DesktopPluginContext) {}   // 默认无操作
}
```

`install(ctx)` 拿到的 `DesktopPluginContext` 是插件与宿主唯一的交互入口：

| 方法 | 用途 |
|---|---|
| `provide(key, impl)` | 向宿主提供一个服务；卸载时按相反顺序撤销 |
| `service(key)` | 取宿主或其他插件提供的服务 |
| `nav.register(item)` | 注册导航项（`DesktopNavItem(id, title, order)`）；卸载时撤销 |
| `filesDir()` | 插件专属文件目录，位于宿主插件根目录下，调用时保证存在 |
| `logger` | 带插件 id 前缀的日志接口（`info` / `warn` / `error`） |

约定：`install` 里的**一切注册都必须通过 `ctx` 完成**，宿主负责回滚——
`install` 抛异常时，宿主撤销本次全部注册、关闭 classloader、这次安装不写入 `installed.json`。

## 4 分钟：写对 `plugin.json` 清单

模板清单（`sample-desktop-plugin/src/main/resources/META-INF/plugin.json`）：

```json
{
  "schema": 2,
  "id": "com.stupidtree.hita.desktop.sample",
  "type": "jar",
  "name": "Sample Desktop Plugin",
  "version": "2.0.0",
  "requiresApi": 2,
  "entryClass": "com.stupidtree.hita.desktop.sample.SampleDesktopPlugin"
}
```

| 字段 | 含义 | 宿主校验（不满足直接拒绝加载） |
|---|---|---|
| `schema` | 清单格式版本，必须是 `2` | 由 `ManifestCodec` 校验 |
| `type` | 必须是 `jar` | `type != jar` 拒绝 |
| `id` | 插件全局唯一 id | 必须与入口类 `plugin.id` 完全一致 |
| `name` / `version` | 展示名 / 版本号 | 展示用 |
| `requiresApi` | 依赖的桌面 API 版本 | `requiresApi > DESKTOP_API_VERSION` 拒绝 |
| `entryClass` | 入口类全限定名 | 必填；找不到或未实现 `DesktopPlugin` 拒绝 |

## 5 分钟：动手，把模板改成你自己的插件

最省事的做法：复制整个 `sample-desktop-plugin/` 目录改名（例如 `my-first-plugin`），
再改三处——入口类、清单、构建配置：

1. **入口类**：改 `id`（反向域名，全局唯一）、`displayName`，`requiresApi` 保持
   `= DESKTOP_API_VERSION`（当前为 `2`，见第 7 节为什么不要手写数字）。
2. **清单**：`plugin.json` 里的 `id`、`name`、`version`、`entryClass` 与入口类保持一致。
3. **构建配置**：新模块要在 `settings.gradle` 里 `include`，并照抄模板的 `build.gradle`——
   关键两行不要动：
   ```gradle
   dependencies {
       compileOnly project(':desktop-api')   // 契约由宿主提供，插件 JAR 不打包它
   }
   tasks.named('jar') {
       archiveFileName = 'my-first-plugin.jar'
   }
   ```

只想先跑通、不想新开模块？直接改模板也行：改完 `id` 与 `plugin.json` 就能打包出你自己的 jar。
（提交 PR 时请不要把模板本身改得面目全非——模板是大家共用的起点。）

## 6 分钟：打包

```bash
./gradlew :sample-desktop-plugin:jar
```

产物在 `sample-desktop-plugin/build/libs/sample-desktop-plugin.jar`。
注意 jar 里**不含** `desktop-api` / `core-api` 的类——它们是 `compileOnly` 依赖，
由宿主在运行时提供；插件 jar 只装你自己的类与 `META-INF/plugin.json`。

## 7 分钟：理解 `DESKTOP_API_VERSION`（必读）

版本常量定义在 `desktop-api/.../DesktopPlugin.kt`：

```kotlin
const val DESKTOP_API_VERSION = 2
```

规则只有三条：

1. **什么时候递增**：当公开契约破坏兼容性，或新增能力成为插件依赖的最低基线时递增。v2 加入面板和日程，仍兼容 v1 插件。
2. **与 Android 完全独立**：桌面端的 `DESKTOP_API_VERSION = 2` 与 Android 侧的
   `HITA_API_VERSION = 15` 是两套演进线，不要混用、不要拿 Android 的版本号填 `requiresApi`。
3. **插件侧怎么写**：`requiresApi = DESKTOP_API_VERSION`（引用常量，不要手写数字），
   这样契约升级时你的插件跟着源码一起走；宿主加载时校验
   `requiresApi > DESKTOP_API_VERSION` 就拒绝，保证老宿主不会加载它读不懂的新插件。

## 8 分钟：红线——不得引入 Android SDK

桌面模块的铁律（`AGENTS.md` 第 2 条）：**禁止把 Android SDK 类型引入
`:core-domain`、`:core-api`、`:desktop-*`、`:plugin-resolver`**。对插件作者来说，
这条红线落在宿主加载器上，是实打实的运行时行为，不是口头约定：

宿主用 `JarPluginLoader` 的 `ContractParentClassLoader` 加载插件，
父加载器只放行以下包名前缀，其余一律不从父加载器解析：

```
com.stupidtree.hita.desktop.api.*   // 桌面契约
com.stupidtree.hita.api.*           // core-api 导出的共享契约
com.google.gson.*                   // 运行时
kotlin.*  java.*  javax.*
org.jetbrains.annotations.*
```

白名单里**没有** `android.*` / `dalvik.*` / `androidx.*`。
所以插件代码一旦 `import android.*`（或间接依赖了 Android 模块），
加载时就会抛 `ClassNotFoundException` / `LinkageError`，整个安装失败——
而且宿主会把这次失败记下来，插件不会出现在已安装列表里。

自查方法（提交前必做）：

- 插件模块的 `build.gradle` 里只允许 `compileOnly project(':desktop-api')`
  （以及纯 JVM 第三方库）；不要出现 `:api`、`:app`、`:kernel` 等 Android 模块。
- 全仓搜一遍：`grep -r "import android" <你的插件模块>/src` 必须为空。
- 注意：父加载器白名单是**解析约束，不是安全边界**——插件仍可通过 JDK API
  访问文件、网络与反射，不要把“加载成功”等同于“行为受限”。

## 9 分钟：装进桌面宿主调试

### 方式 A：图形界面手动安装（日常开发推荐）

```bash
./gradlew :desktop-app:run
```

启动桌面应用后打开「插件」页，选本地 JAR 安装。宿主内部做的事
（`desktop-app/.../PluginSupport.kt` 的 `installLocalJar`）：

1. 把你选的 jar 复制到插件目录 `plugins/jars/<时间戳>-<文件名>.jar`；
2. 读 `META-INF/plugin.json` 校验（第 4 节的表）→ `installFromJar` 加载并调 `install`；
3. 成功后写 `installed.json` 记录（含 jar 的 SHA-256），下次启动时按记录恢复安装。

插件目录位置：`$XDG_DATA_HOME/oh-my-hita/plugins`，
未设置 `XDG_DATA_HOME` 时退回 `~/.local/share/oh-my-hita/plugins`。

装好后在「插件」页应能看到你的插件与它注册的导航项；点卸载会先调插件的 `uninstall`，
再逆序撤销注册、关闭 classloader、更新 `installed.json`。

### 方式 B：一键冒烟验证（提交前必跑）

```bash
./gradlew :desktop-app:smokePlugins
```

这条命令是仓库自带的端到端验证：打包示例 jar → 用隔离的
`XDG_DATA_HOME`（`desktop-app/build/smoke-xdg`，不污染你本机的插件目录）
启动桌面应用 → `--install-jar` 安装 → 截图
（`desktop-app/build/smoke/plugins-installed.png`）→ `--uninstall-smoke` 卸载 →
再截图（`plugins-uninstalled.png`）。全程走真实的 `DesktopPluginHost` 与 UI 状态，
安装日志里出现 `SMOKE_INSTALL id=...` 即为加载成功。

> 无显示器的机器（如 CI / 服务器）上跑冒烟测试需要一个虚拟显示，
> 仅靠任务自带的 `-Dskiko.renderApi=SOFTWARE` 是不够的——该参数只影响
> Skiko 渲染，截图仍走 AWT，需要 X11 环境。实测做法：
> 先装 AWT 依赖库 `sudo apt-get install -y libxtst6`（缺它会报
> `libXtst.so.6: cannot open shared object file`），再用 Xvfb 跑：
> `xvfb-run -a -s "-screen 0 1280x800x24" ./gradlew :desktop-app:smokePlugins`。
> 没有 X11 时会报 `HeadlessException: No X11 DISPLAY variable was set`。

## 从最小模板到实用插件

[专注番茄钟示例](../desktop-focus-timer/README.md) 展示同一个 JAR 如何既被宿主
加载、注册服务与导航元数据，也能在 API v1 尚不渲染插件面板时独立运行。
构建用 `./gradlew :desktop-focus-timer:jar`，真实装卸冒烟用
`./gradlew :desktop-app:smokeFocusTimer`。插件不需要依赖宿主实现。

## 10 分钟：收尾检查清单

提交 PR 之前，对照 Issue 验收标准逐项确认：

- [ ] 按本教程步骤能打出可安装的 `.jar`，并在桌面宿主成功加载/卸载
      （`./gradlew :sample-desktop-plugin:jar :desktop-host:test :desktop-app:smokePlugins` 通过）
- [ ] `DESKTOP_API_VERSION` 规则与 Android SDK 边界已理解（第 7、8 节）
- [ ] 隐私自检通过：`python scripts/verify_no_pii.py --staged`
      （不要提交 `local.properties`、密钥、真实学号、教务 Cookie、本地调试地址等，见 `AGENTS.md` 第 3 条）
- [ ] PR 标题用 `<前缀>: <简洁中文描述>`（如 `docs:`），正文填 `Closes #<编号>`、
      实测命令与结果/截图，并如实勾选 AI/Vibe 使用情况（见 `AGENTS.md` 第 4 节）

## 常见问题

**Q：安装失败，只看到“插件清单非法 / requiresApi 太高 / 找不到入口类”？**
A：按第 4 节的表逐项对：`schema` 必须是 `2`、`type` 必须是 `jar`、`entryClass`
必填且与入口类全限定名一致、`id` 必须与 `plugin.id` 一致、
`requiresApi` 不得大于宿主的 `DESKTOP_API_VERSION`。

**Q：`install` 里抛异常会怎样？**
A：宿主撤销本次全部注册、关闭 classloader，不写 `installed.json`，
失败原因记在宿主的 `failures()` 里，插件页可查看。

**Q：服务冲突了怎么办？**
A：宿主全局服务优先；插件之间先提供者胜出，后来者被拒绝并记录冲突
（`DesktopPluginHost.conflicts()`）。同一插件重复注册同一 key 会覆盖自身旧实现，
卸载时恢复到注册前。

**Q：桌面插件和 Android 插件是同一套吗？**
A：不是。Android 插件走 `:api`（`HITA_API_VERSION = 15`，dex/apk 形态），
桌面插件走 `:desktop-api`（`DESKTOP_API_VERSION = 2`，纯 JVM jar 形态），
两套契约独立演进。Android 插件的写法见 `docs/api/plugin-api.md`。

## 延伸阅读

- `docs/api/plugin-api.md` — 插件 API 权威参考（含 Android 侧契约）
- `docs/dev-debugging.md` — T1 插件装载流程与本地联调命令
- `docs/plans/2026-12-01-desktop-migration.md` — 桌面端架构设计稿（标注“未实现”的部分以实际代码为准）
- `AGENTS.md` / `CONTRIBUTING.md` — 架构红线、认领规则与 PR 规范

## macOS 桌面运行与打包

在对应架构的 Mac 上使用匹配架构的 JDK 17（Apple Silicon 用 arm64，
Intel 用 x86_64）。无需 Android SDK 或签名密钥即可构建本地测试 DMG：

```sh
./gradlew :desktop-data:test :desktop-host:test :desktop-app:test
./gradlew :desktop-app:smoke :desktop-app:smokeTimetable
./gradlew :desktop-app:packageDmg
```

安装镜像位于 `desktop-app/build/compose/binaries/main/dmg/`。GitHub
Actions 的 Desktop build 将分别上传 `desktop-macos-arm64-dmg` 和
`desktop-macos-x64-dmg`；两者不是通用二进制，也不是已公证发布包。JDK 17 的 macOS 打包器不接受以
0 开头的包版本，因此 0.x 阶段的 macOS 安装包元数据先用 1.0.0；应用内
版本仍是实际的开发版本。

默认数据目录为 `~/Library/Application Support/oh-my-hita`，最近一次会话的
诊断状态在 `~/Library/Logs/oh-my-hita/desktop.log`。如显式设置
`XDG_DATA_HOME`，数据和日志都留在该隔离目录下。界面提示使用
`⌘I` 导入与 `⌘1` / `⌘2` 切页，旧 Ctrl 快捷键仍可用。
