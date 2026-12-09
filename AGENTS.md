# AGENTS.md — OH-MY-HITA 编程代理与贡献者操作宪章

本文件面向参与 `kajimi16/OH-MY-HITA` 开发的 AI 编码代理与人类开发者，帮助你在修改前快速掌握架构边界、验证命令与隐私红线。

---

## 1. 仓库地图

* **Android 微内核与宿主**：
  * `:api` — Android 侧插件契约（`Plugin`、`PluginContext`、`ServiceKey`、`NavEntry`、`SearchTab`、`SyncCodec` 等），当前 `HITA_API_VERSION = 15`，ABI 基线固定在 `api/api-abi.txt`。
  * `:kernel` — 微内核（`PluginHost`、`PluginLoader`、依赖波次激活、撤销栈），可跑 JVM 单测。
  * `:app` — Android 宿主（`PluginCatalog`、市场对账器 `CompositionResolver` / `CompositionReconciler`、Agent 工具流）。装配点：`app/src/main/assets/plugins.json`。
  * `:model`、`:component`、`:style`、`:user`、`:sync` — 共享模型与能力层。
* **内置与示例插件**：
  * `:plugin-hita`、`:plugin-eas`、`:plugin-resource`、`:plugin-user`、`:theta`、`:plugin-campus`、`:plugin-todo`、`:plugin-campus-ui`、`:plugin-todo-ui`、`:legacy-hitalite`、`:replica-cakeni`
  * 示例模板与独立 CLI：`:sample-plugin`（dex 插件）、`:plugin-ui-sample` / `:plugin-apk-sample`（UI/APK 插件）、`:sample-desktop-plugin`（桌面 JAR 插件）、`:desktop-focus-timer`（独立 Java 17 CLI + JAR 插件）
* **插件解析与桌面端（纯 JVM，不依赖 Android SDK）**：
  * `:plugin-resolver` — 清单 v2、版本范围解析与依赖图。
  * `:core-domain`、`:core-api` — 跨端纯 JVM 领域类型与契约。
  * `:hitsz-eas-protocol`、`:campus-signer` — 深圳教务协议与校园服务纯 JVM 签名器。
  * `:desktop-api`、`:desktop-ui-kit`、`:desktop-plugin-kit`、`:desktop-host`、`:desktop-data`、`:desktop-app` — Compose Desktop 宿主与 JAR 插件体系（`DESKTOP_API_VERSION = 3`，向下兼容 v1/v2 插件；宿主提供 `:desktop-ui-kit` 与 `:desktop-plugin-kit`）。
  * 13 个官方桌面插件：`:desktop-affairs`、`:desktop-ai`、`:desktop-campus`、`:desktop-campus-net`、`:desktop-career`、`:desktop-eas-advanced`、`:desktop-eas-hitsz`、`:desktop-hiagent`、`:desktop-homework`、`:desktop-portal`、`:desktop-resources`、`:desktop-score`、`:desktop-utsz-life`。
* **文档与脚本**：
  * `docs/architecture/modules.md` — 全仓库 Gradle 模块权威清单与保留说明
  * `docs/api/plugin-api.md` — 插件 API 权威参考
  * `docs/plugin-roadmap.md` — 微内核与插件体系演进设计
  * `docs/plans/2026-12-01-desktop-migration.md` — 桌面端架构与版本边界
  * `scripts/verify_docs_sync.py` — 文档版本与模块清单同步校验脚本
  * `scripts/verify_no_pii.py` — 隐私与敏感文件扫描脚本

---

## 2. 不可违背的架构铁律

1. **单向依赖边界（`:verifyPluginBoundary` / `:verifyDesktopPluginBoundary` 强制守卫）**：
   * 任何 `:plugin-*` 或 `:theta` 模块**绝对禁止**依赖 `:app` 或其它 `:plugin-*` 模块。
   * `:plugin-ui-*` 只允许依赖 `:api` 与 Compose；内置插件只能依赖 `app/build.gradle` 中 allowlist 允许的共享模块。
   * 桌面插件只允许依赖 `:desktop-api`、`:core-api` 及宿主提供的 `:desktop-ui-kit` / `:desktop-plugin-kit`（由 `:verifyDesktopPluginBoundary` 守卫），严禁引入 Android SDK 或将宿主/Compose 运行时打入插件 JAR。
   * 跨插件通信只通过 `:api`（或 `:desktop-api` / `:core-api`）中声明的 `ServiceKey` 与 DTO，不共享 Room `@Entity`。
2. **API / ABI 兼容性（`:verifyApiAbi` 强制守卫）**：
   * 不要随意更改 `:api` 公开签名或破坏 `api/api-abi.txt`；若任务明确要求升级契约，需同步评估 `HITA_API_VERSION` 与文档。
   * 桌面端遵循 `DESKTOP_API_VERSION = 3`（向下兼容 v1/v2 插件；由宿主提供 `:desktop-ui-kit` 与 `:desktop-plugin-kit`），勿把 Android SDK 类型引入 `:core-domain`、`:core-api`、`:campus-signer`、`:hitsz-eas-protocol`、`:desktop-*`、`:plugin-resolver`。
3. **市场索引契约（`:verifyMarketIndex` 强制守卫）**：
   * 修改 `market/index.json` 或 `app/src/main/assets/plugins.json` 时，保证 `id` 唯一、`sha256` 为 64 位十六进制、`requires`/`provides` 为 `:api` 中已定义的 `ServiceKey` 名称。
4. **不误伤历史与测试目录**：
   * 不要修改 `docs/evidence/` 和 `docs/baselines/` 下的历史验收截图与证据，除非任务明确要求。
5. **第三方新插件不塞进主仓**：
   * 除非 Issue 明确要求新增内置模块，否则独立社区插件应引导至外部插件仓库与 `oh-my-hita/registry`。

---

## 3. 隐私与安全红线（`verify_no_pii.py` + `gitleaks` 强制守卫）

* **绝对禁止提交**：`local.properties`、`*.jks` / `*.keystore` / `*.p12`、`.env`、`*.har`、`*.ics`（测试合成夹具请使用 `.ics.txt`）、`hita*.db*`、`cookies*`。
* **绝对禁止硬编码**：真实学号、姓名、手机号、身份证号、教务 Cookie（`JSESSIONID` / `CASTGC` 等）、Token/密钥，以及本地联调地址（如 `http://10.0.2.2:...` 或 `192.168.x.x`）。
* 若测试代码中**必须**出现合成占位字符串且被误判，仅可在确认非真实数据后在该行添加 `# pii-ok`（或 `// pii-ok`）注释说明。

---

## 4. 接手 Issue 的标准工作流

1. **先读懂任务规格**：确认 Issue 的“目标模块”、“验收标准（DoD）”与“本地验证方式”。
2. **定位再修改**：只改任务要求范围内的文件，遵守现有代码风格与注释规范（现有中文注释保留）。
3. **本地跑通验证**：至少跑完与你改动相关的单测 + 全量门禁：
   ```bash
   # 架构与契约守卫
   ./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyDesktopPluginBoundary :verifyApiAbi

   # 若改动纯 JVM / 桌面模块
   ./gradlew :testAllDesktop

   # 若改动 Android 核心 / 插件 / 宿主模块（按需加相关模块测试）
   ./gradlew :api:testDebugUnitTest :kernel:testDebugUnitTest :app:testDebugUnitTest :app:lintDebug

   # 提交前文档同步与隐私自检
   python scripts/verify_docs_sync.py
   python scripts/verify_no_pii.py --staged
   ```
4. **提交规范的 PR**：
   * PR 标题建议使用 `<前缀>: <简洁中文描述>`（允许前缀：`feat:`、`fix:`、`plugin:`、`desktop:`、`docs:`、`refactor:`、`test:`、`ci:`、`chore:`）。
   * PR 正文与说明尽量使用中文，填好 `Closes #<Issue编号>`、**实测命令与结果 / 截图**，并如实勾选 AI/Vibe 使用情况与隐私自检。

---

## 5. 副产品 Bug 分级处置规范（推进任务中途触发额外 Bug）

在实现某项任务或编写测试过程中，如果意外暴露出原 Issue 之外的新 Bug，禁止盲目扩散改动或直接吞掉不报，应按以下三级标准处置：

1. **A 级（阻塞当前任务且改动小，≤ 1–2 个聚焦文件）**：
   * 直接在当前 PR 内就地修复并补充回归单测；
   * 在 PR 正文单列「顺带修复（Incidental Fix）」小节，写明发现链路与影响范围。
2. **B 级（非阻塞，或涉及跨模块 / 较大重构）**：
   * 保持当前 PR 单一职责；
   * 使用 `scripts/spawn_side_bug.py` 自动完成脱敏扫描与相似标题查重后，新建带 `bug` 标签及 `Discovered-While: #<当前任务编号>` 溯源的独立 Bug Issue 进入社区任务池：
     ```bash
     python scripts/spawn_side_bug.py --apply \
       --title "简短问题标题" --discovered-while <当前Issue编号> \
       --platform "桌面端 / Android 端" --area "对应模块" \
       --steps "1. 触发步骤..." --expected "预期行为" --actual "实际异常"
     ```
   * 当前任务按原计划继续推进，不夹带无关修改。
3. **C 级（严重阻塞当前任务且超出当前 PR 职责范围）**：
   * 加上 `--blocking` 运行 `scripts/spawn_side_bug.py`，自动建出独立 Bug Issue 并为当前任务打上 `状态: 阻塞` 及 `Blocked-By: #<新Bug号>` 追踪说明后再暂停/交接。

---

## 6. 任务触发异常与门户不同步的兜底处置

当遇到 GitHub Actions / Webhook 抖动导致的“Bug 未转任务、编辑未复筛、PR 0-Run 或取消、Issue 状态标签漂移、线上门户滞后”时：

* 每 30 分钟会自动运行 `.github/workflows/task-reconciler.yml`（`scripts/reconcile_tasks.py`）对账自愈，同一对象 24 小时内最多自动修复 2 次（冷却 15 分钟），超限自动熔断转人工；
* 维护者或提交者在 Issue / PR 评论区可使用指令触发即时处理：`/复筛`（作者或维护者）、`/heal`（`/自愈`）、`/重跑CI`、`/同步门户`、`/转任务`、`/暂停任务`；
* 本地仅只读排查当前全仓触发状态可运行：`python scripts/reconcile_tasks.py --dry-run`。
