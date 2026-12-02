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
  * `:plugin-hita`、`:plugin-eas`、`:plugin-resource`、`:plugin-user`、`:theta`、`:plugin-campus`、`:plugin-todo`、`:plugin-campus-ui`、`:plugin-todo-ui`、`:replica-cakeni`
  * 示例模板：`:sample-plugin`（dex 插件）、`:plugin-ui-sample` / `:plugin-apk-sample`（UI 插件）、`:sample-desktop-plugin`（桌面 JAR 插件）
* **插件解析与桌面端（纯 JVM，不依赖 Android SDK）**：
  * `:plugin-resolver` — 清单 v2、版本范围解析与依赖图。
  * `:core-domain`、`:core-api` — 跨端纯 JVM 领域类型与契约。
  * `:desktop-api`、`desktop-host`、`desktop-data`、`desktop-app` — Ubuntu Compose Desktop 宿主与 JAR 插件体系（`DESKTOP_API_VERSION = 1`）。
* **文档与脚本**：
  * `docs/api/plugin-api.md` — 插件 API 权威参考
  * `docs/plugin-roadmap.md` — 微内核与插件体系演进设计
  * `docs/plans/2026-12-01-desktop-migration.md` — 桌面端架构与版本边界
  * `scripts/verify_no_pii.py` — 隐私与敏感文件扫描脚本

---

## 2. 不可违背的架构铁律

1. **单向依赖边界（`:verifyPluginBoundary` 强制守卫）**：
   * 任何 `:plugin-*` 或 `:theta` 模块**绝对禁止**依赖 `:app` 或其它 `:plugin-*` 模块。
   * `:plugin-ui-*` 只允许依赖 `:api` 与 Compose；内置插件只能依赖 `app/build.gradle` 中 allowlist 允许的共享模块。
   * 跨插件通信只通过 `:api` 中声明的 `ServiceKey` 与 DTO，不共享 Room `@Entity`。
2. **API / ABI 兼容性（`:verifyApiAbi` 强制守卫）**：
   * 不要随意更改 `:api` 公开签名或破坏 `api/api-abi.txt`；若任务明确要求升级契约，需同步评估 `HITA_API_VERSION` 与文档。
   * 桌面端遵循 `DESKTOP_API_VERSION`，勿把 Android SDK 类型引入 `:core-domain`、`:core-api`、`:desktop-*`、`:plugin-resolver`。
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
   ./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi

   # 若改动纯 JVM / 桌面模块
   ./gradlew :plugin-resolver:test :core-domain:test :core-api:test :desktop-api:test :desktop-host:test :desktop-data:test

   # 若改动 Android 核心 / 插件 / 宿主模块（按需加相关模块测试）
   ./gradlew :api:testDebugUnitTest :kernel:testDebugUnitTest :app:testDebugUnitTest :app:lintDebug

   # 提交前隐私自检
   python scripts/verify_no_pii.py --staged
   ```
4. **提交规范的 PR**：
   * PR 标题建议使用 `<前缀>: <简洁中文描述>`（允许前缀：`feat:`、`fix:`、`plugin:`、`desktop:`、`docs:`、`refactor:`、`test:`、`ci:`、`chore:`）。
   * PR 正文与说明尽量使用中文，填好 `Closes #<Issue编号>`、**实测命令与结果 / 截图**，并如实勾选 AI/Vibe 使用情况与隐私自检。
