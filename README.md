# OH-MY-HITA

> **纯 vibe coding 项目**：功能、重构与测试主要由 AI 编码代理完成；发布前请自行审查代码与产物。

HITA 课表的插件化重构：微内核 + 插件，万物皆插件。目标是将每位同学的魔改从「Fork 一个仓库」变成「挑选一组插件」。

[App 下载（Releases）](https://github.com/kajimi16/OH-MY-HITA/releases/latest) ·
[国内高速镜像](https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-latest.apk) ·
[🌐 社区任务大厅](https://kajimi16.github.io/OH-MY-HITA/) ·
[参与贡献](CONTRIBUTING.md) ·
[文档索引](docs/README.md) ·
[旧版本归档（≤ 0.7.2）](https://github.com/kajimi16/OH-MY-HITA-legacy/releases)

---

## 当前版本与双端进展

* **Android 正式版**：`0.11.0`（`HITA_API_VERSION = 15`，包名 `io.github.kajimi16.ohmyhita`，可与原版 HITA 共存安装）。
  * 首次启动为空壳，可在插件市场一键切换官方整合包。
  * **线上现状说明**：`0.11.0` 已在宿主落地清单 v2 与 P1 依赖管理，但线上 [`oh-my-hita/registry`](https://github.com/oh-my-hita/registry) 目前仍为 **v1**（未填写 `dependencies`/`provides`），因此线上数据暂走单插件下载；待 registry 升至 v2 后自动激活依赖解析。
* **桌面端（Compose Desktop）**：`DESKTOP_API_VERSION = 3`（纯 JVM，不依赖 Android SDK，向下兼容 v1/v2 插件；由宿主提供 `:desktop-ui-kit` 与 `:desktop-plugin-kit`）。
  * 已跑通 Ubuntu `.deb` / `.AppImage`、Windows `.msi` / 便携 `.zip`、SQLite + ICS 课表导入、本地 JAR 插件宿主、13 个官方桌面插件与 `smoke` / `smokePlugins` / `smokeTimetable` 回归验证（架构设计见 [桌面端迁移架构](docs/plans/2026-12-01-desktop-migration.md)，模块清单见 [仓库模块清单](docs/architecture/modules.md)）。

---

## 市场官方整合包（6 套）

首次启动与市场页面支持在以下官方整合包之间无缝切换（缺失插件自动补装，旧组合独有插件自动停用）：

| 整合包 | 说明 |
| :--- | :--- |
| `hita-l-1.5.3` | 经典轻量原生组合 |
| `hita-cute-1.6.0` | HITA_L 外观分支：内置 20 套主题色、6 组课表配色与自定义壁纸 |
| `hita-android-3.1.2` / `3.3.1` | 共用 `hita-android` family（卡片内版本选择器切换）；接入 AI 助手、教务课表版本对比/恢复、下课前提醒、系统日历同步、待办聚合与校园服务 |
| `hita-lite-2.0` | 轻量化精简组合 |
| `hita-replica-cakeni` | 晴课表复刻整合包 |

---

## 核心能力与 API 演进（API 8 → 15）

完整契约与示例见 [插件 API 参考](docs/api/plugin-api.md) 与 [课表外观协议](docs/api/timetable-appearance.md)：

| API 版本 | 新增能力摘要 |
| :--- | :--- |
| **API 8** | `ReminderService`、`WidgetContentProvider`、`BackgroundTaskService`、`LiveCourseService`、`ScoreService`、`ExamService`、`TeacherService`、`TrainingPlanService`、`EmptyClassroomService`、`ThemeController`、`TimetableAppearanceService`；`provide` 改为宿主全局优先 / 先提供者胜出 |
| **API 9** | `MotionController`（动效时长/缓动/系统动画缩放）、`FeedbackService`（语义音效与触感反馈） |
| **API 11** | `HostEnvironmentService`（运行时插件安装期获取 `applicationContext`） |
| **API 12** | `CampusService`、`TodoService`（校园服务与待办数据契约） |
| **API 14** | 教务 EAS DTO 数据与 UI 契约（纯加法） |
| **API 15** | 清单 v2 与 P1 依赖管理器（拓扑解析、`provides` 能力校验、单飞事务回滚，纯加法） |

---

## 架构总览（三仓生态 + 模块目录）

### 三仓生态分工
1. **`kajimi16/OH-MY-HITA`（本仓）**：Android 微内核宿主 + 跨端共享核心 + Compose Desktop 桌面端 + 社区任务 Issue 总入口。
2. **`oh-my-hita/official-plugins`（筹建中）**：收敛官方 `ui-*` 与 `*-core` 插件的 Monorepo，统一升至清单 v2 + API 15。
3. **[`oh-my-hita/registry`](https://github.com/oh-my-hita/registry)**：市场总索引与第三方独立插件（如新校区教务适配器、个人插件）上架入口，不随宿主发版。

### 仓库模块分布

| 分组 | 模块 | 职责说明 |
| :--- | :--- | :--- |
| **Android 微内核与宿主** | `:api` `:kernel` `:app` | 插件契约（API 15）、微内核装载/波次激活/撤销栈、Android 宿主、市场对账器与 ReAct Agent |
| **共享模型与能力层** | `:model` `:component` `:style` `:user` `:sync` | 跨插件 DTO 模型、通用组件、主题样式、用户与云同步能力 |
| **内置 / 复刻插件** | `:plugin-hita` `:plugin-eas` `:plugin-resource` `:plugin-user` `:plugin-campus` `:plugin-todo` `:plugin-campus-ui` `:plugin-todo-ui` `:theta` `:replica-cakeni` `:legacy-hitalite` | 课表、教务、课程资料、个人主页、校园服务、待办、社区 θ 等功能模块（当前发行版 `app/src/main/assets/plugins.json` 默认空壳，能力由市场动态安装） |
| **纯 JVM 核心与桌面端** | `:plugin-resolver` `:core-domain` `:core-api` `:hitsz-eas-protocol` `:campus-signer` `:desktop-api` `:desktop-ui-kit` `:desktop-plugin-kit` `:desktop-host` `:desktop-data` `:desktop-app` | 清单 v2 解析器、跨端领域模型/契约、教务协议与校园签名器、宿主提供的共享 UI/插件工具包（`:desktop-ui-kit` / `:desktop-plugin-kit`），以及 Compose Desktop 桌面壳与 JAR 插件宿主（`DESKTOP_API_VERSION = 3`，向下兼容 v1/v2，无需 Android SDK） |
| **官方桌面插件（13 个）** | `:desktop-affairs` `:desktop-ai` `:desktop-campus` `:desktop-campus-net` `:desktop-career` `:desktop-eas-advanced` `:desktop-eas-hitsz` `:desktop-hiagent` `:desktop-homework` `:desktop-portal` `:desktop-resources` `:desktop-score` `:desktop-utsz-life` | 学工一站式、AI 助手、校园服务、深澜校园网、就业讲座、教务进阶/LIMS、深圳教务、HiAgent、Grader/GeniusTA 作业、综合门户 dxcdp、教师与课程资源、成绩 GPA、大学城水电与体育（仅依赖 `:desktop-api`、`:core-api` 与宿主共享 kit） |
| **插件模板与社区门户** | `:sample-plugin` `:plugin-ui-sample` `:plugin-apk-sample` `:sample-desktop-plugin` `:desktop-focus-timer` `portal/` | 逻辑 dex / UI APK / 桌面 JAR 插件开发模板、独立 Java 17 CLI 番茄钟，以及 GitHub Pages 社区任务大厅前端 |

### 关键架构约定
1. Android 插件只依赖 `:api`，严禁依赖 `:app` 或其他插件模块（由 `:verifyPluginBoundary` 守卫）；桌面插件只依赖 `:desktop-api`、`:core-api` 及宿主提供的 `:desktop-ui-kit` / `:desktop-plugin-kit`（由 `:verifyDesktopPluginBoundary` 守卫），严禁引入 Android SDK 或打包宿主/Compose 运行时。
2. 插件内所有注册都通过 `PluginContext`（桌面端 `DesktopPluginContext`）完成，内核按相反顺序回滚；单插件故障不影响其余插件。
3. 跨插件只传 id 与 DTO，不共享 `@Entity`；`:api` 破坏性改动必须递增 `HITA_API_VERSION` 并维护 `api/api-abi.txt`（由 `:verifyApiAbi` 守卫）；桌面端 `DESKTOP_API_VERSION = 3` 向下兼容 v1/v2 插件。
4. 底层联调命令、T1 装载流程、`:packageProviderDex` 与截图对比脚本见 [本地联调与插件边界说明](docs/dev-debugging.md)，完整模块清参见 [仓库模块清单](docs/architecture/modules.md)。
5. 常用验证命令：`./gradlew :testAllDesktop :verifyDesktopPluginBoundary`、`./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi`、`python scripts/verify_docs_sync.py`。

---

## 开发、发布与下载镜像

```text
Fork / 分支 ──PR / push──▶ Dev build & 隐私/架构门禁 ──▶ 可安装的 Debug / Dev APK
   │
   └──合并到 master──▶ release-drafter 累加更新草稿 ──▶ 攒够后手动触发 Release ──▶ 签名 APK + Tag
```

* **PR 与分支校验**：每次提交 PR 或推送非 `master` 分支触发 `dev-build.yml` 与 `pr-hygiene.yml`，运行 `:verifyMarketIndex`、`:verifyPluginBoundary`、`:verifyDesktopPluginBoundary`、`:verifyApiAbi`、全量 Android/桌面单测（`:testAllDesktop`）、`:app:lintDebug`、PR 标题校验、`gitleaks`、`scripts/verify_docs_sync.py` 与 `scripts/verify_no_pii.py` 校园隐私扫描；仅改 `portal/`、`docs/`、`*.md` 时自动跳过 Android 编译。外部 Fork PR 无需密钥即可产出 Debug APK（Artifact）；仓库内分支保留签名 Dev 包。
* **累积更新与手动发版**：PR 按 Squash Merge 合入 `master` 后，`release-drafter` 自动归类并 `@贡献者` 累加进 Draft Release 草稿；攒够后由维护者手动触发 [`release.yml`](.github/workflows/release.yml)（或推送 `v*` tag）构建签名 Release。`versionCode` 取构建时间戳（秒），需要升级 minor/major 版本时修改 `release-version.txt`。
* **签名密钥**：CI 从仓库 Secrets 读取（`RELEASE_KEYSTORE_*`），仓库内不含任何密钥。
* **下载镜像**：`ani2-ext.kajimi.cc` 每小时通过 GitHub API 自动同步（见 `deploy/mirror/`）：
  * 最新版：`https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-latest.apk`
  * 指定版本：`https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-<version>.apk`
  * 元数据：`https://ani2-ext.kajimi.cc/hita/releases/index.json`

---

## 空壳 APK（可选构建）

默认 Debug / Release **保留兼容打包**，不改变现有用户升级和 HITA-L / HITA_CUTE 的旧课表回退。市场里的「卸载」只停用内置插件；不能从已安装的 APK 中删除它的代码或系统组件。要构建不携带旧插件实现的宿主，请使用：

```bash
./gradlew -PhitaSlimHost=true :app:verifyHostPackaging :app:assembleDebug :app:assembleRelease
```

此模式不打包 `:plugin-hita`、`:plugin-resource`。首次使用可从插件市场选择并安装整合包。未安装依赖时相应功能会显示占位；旧预设没有内置今日/时间表 UI 回退，也不包含旧桌面课表小组件与旧课程资源 Activity。与兼容包使用同一应用 ID；不要把空壳包当作想保留这些旧能力的无差别升级。签名按原有规则；未配置发布密钥时 Release APK 不签名。

| 模块 | 与 Android 宿主的关系 |
| --- | --- |
| `:plugin-hita` | 兼容包仅 `runtimeOnly`；HITA-L / HITA_CUTE 的今日与时间表有反射回退，合并清单提供旧课表窗口与小组件。空壳排除。 |
| `:plugin-resource` | 兼容包仅 `runtimeOnly`；合并清单提供旧课程资料管理界面，宿主调用走 `ResourceDataService` / `ResourceUiService`。空壳排除，运行时市场能力仍可安装。 |
| `:plugin-eas`、`:plugin-user`、`:plugin-campus`、`:plugin-todo`、`:theta` | 独立插件模块。不在宿主的直接打包依赖中；通过已注册的 API 服务供宿主使用。 |
| `:plugin-campus-ui`、`:plugin-todo-ui`、`:plugin-apk-sample`、`:plugin-ui-sample` | 独立 UI APK 或样例。保留 Gradle 模块供构建和市场安装，不并入宿主。 |
| `:plugin-resolver`、`:replica-cakeni`、`:legacy-hitalite` | 宿主直接使用依赖解析、Cakeni 和 Lite 壳实现；不是可移除的旧 `runtimeOnly` 依赖。 |

市场索引、内置装配清单、插件 API 与桌面端配置不随构建开关改变。

## 桌面课表工作台

在「课表」页可导入 ICS / JSON 或新建课表，使用课表下拉切换学期。点课程卡片查看时间、地点、教师、周次与备注；课节之外的事项也能从「本周日程」打开。只可编辑或删除手动日程；删除整份课表会先确认，只影响所选课表。

「导出课表」只导出当前课表。ICS 便于导入系统日历；JSON 可在桌面端保留手动日程与备注。导出不会覆盖已有文件。

## 已知限制

* **教务与校园数据**：深圳校区已真实验证成绩、空教室、培养方案、教师检索与门户通知；深圳教务考试使用非公开查询接口，失败时保留本地考试备忘录，不伪造时间。
* **线上依赖解析**：线上 `oh-my-hita/registry` 仍为 v1，P1 依赖解析与 required 自动补装待 registry 升至 v2 后在线上生效；当前 P1 回滚仅覆盖进程内单插件新增节点（不含 lockfile 与崩溃恢复）。
* **预览与存储**：`user`、`theta`、`resource` 的 T2 页面仍为 preview；作业、好友课表等本地数据保存在插件私有存储，不进入宿主库。

---

## 项目背景与版权说明

* 项目最初来自哈尔滨工业大学（深圳）2018 级本科生大一年度立项（原名 **HITSZ 助手**，重构版改名 **HITA 课表**）。原项目长期无人维护后，本分支接手延续并补充了逆向整理的接口调研记录（见 [API清单.md](API清单.md)）。
* 课程与课表数据来自教务系统，本应用不额外采集或上传；课程资料来源校内民间开源组织 **HOA**（官网：[hoa.moe](https://hoa.moe)），欢迎同学参与贡献。
* 如有问题请联系：`2720649216@qq.com`。

### 用到的第三方开源库
* [LoadingButtonAndroid](https://github.com/leandroBorgesFerreira/LoadingButtonAndroid)
* [multiline-collapsingtoolbar](https://github.com/opacapp/multiline-collapsingtoolbar)
* [Luban](https://github.com/Curzibn/Luban)
* [PullLoadXiaochengxu](https://github.com/LucianZhang/PullLoadXiaochengxu)

---

## 参与贡献

欢迎通过 **任务认领 → Fork & PR** 参与 OH-MY-HITA 共建！无论手写代码、AI 辅助还是全 Vibe Coding，只要符合架构边界并通过测试验证均欢迎提交 PR：

* 🌐 **社区任务大厅（路线图 & 一键认领）**：[https://kajimi16.github.io/OH-MY-HITA/](https://kajimi16.github.io/OH-MY-HITA/)
* 📘 协作流程、本地调试与认领规则：[CONTRIBUTING.md](CONTRIBUTING.md)
* 🤖 AI 编程代理与架构红线指南：[AGENTS.md](AGENTS.md)
* 📋 查看可认领任务：[状态: 可认领 Issues](https://github.com/kajimi16/OH-MY-HITA/issues?q=is%3Aissue+is%3Aopen+label%3A%22%E7%8A%B6%E6%80%81%3A+%E5%8F%AF%E8%AE%A4%E9%A2%86%22)
* 🛠️ 终端认领助手：`python scripts/hita_tasks.py list`（支持 `show` / `prompt` / `claim`）
* 🧩 开发/上架第三方独立插件：[`oh-my-hita/registry`](https://github.com/oh-my-hita/registry)
* 💬 想法与问答讨论：[GitHub Discussions](https://github.com/kajimi16/OH-MY-HITA/discussions)

### 贡献者

<a href="https://github.com/kajimi16/OH-MY-HITA/graphs/contributors">
  <img src="https://kajimi16.github.io/OH-MY-HITA/contributors.svg" alt="Contributors" />
</a>

## License

[MIT](LICENSE) © Stupid Tree, Kajimi
