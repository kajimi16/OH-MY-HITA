# 参与 OH-MY-HITA 贡献指南

感谢你关注 **OH-MY-HITA**！本项目采用 **Issue 驱动 + Fork & PR + 累积发版（Release）** 的社区协作模式。无论你是习惯手写代码、用 AI 辅助，还是**全 Vibe Coding**，只要代码聚焦需求、通过自动门禁并经过真实测试验证，都欢迎提交 Pull Request！

---

## 一、双轨贡献分流：我该往哪里提代码？

在动手前，请先确认你的需求属于哪条轨道：

| 贡献类型 | 目标仓库 | 说明与参考入口 |
| :--- | :--- | :--- |
| **宿主 / 内核 / 插件契约 / 桌面端 / 内置插件 / 文档 / Bug 修复** | **本仓库 (`kajimi16/OH-MY-HITA`)** | 认领主仓开放任务 Issue，通过 Fork → PR 合入 `master` |
| **全新第三方运行时插件（dex / UI APK）与整合包上架** | **外部插件仓库 + [`oh-my-hita/registry`](https://github.com/oh-my-hita/registry)** | 开发独立插件（参考 `:sample-plugin`、`:plugin-ui-sample`、`:sample-desktop-plugin` 与 [插件 API 文档](docs/api/plugin-api.md)），打包后向 `oh-my-hita/registry` 提 PR 上架 |

---

## 二、欢迎 AI 辅助与全 Vibe Coding（但必须实测）

`OH-MY-HITA` 本身就是一个由人类把关架构与验收、AI 编码代理参与大量实现的项目。我们明确欢迎你使用 Claude Code、Codex、Cursor、Antigravity 等工具完成任务，但必须守住三条底线：

1. **必须真测过**：在 PR 模板中写明你跑了哪些单测/构建命令，或附上真机/模拟器/桌面端的实测截图或日志；**不要提交连自己都没跑过、未确认效果的“甩手 PR”**。
2. **必须过门禁**：通过全部自动化守卫（`verifyMarketIndex`、`verifyPluginBoundary`、`verifyApiAbi`、单元测试、`lintDebug`、PR 标题校验与隐私/密钥扫描）。
3. **如实声明**：在 PR 模板中勾选本次是否使用 AI 辅助或全 Vibe Coding，并对照 [AGENTS.md](AGENTS.md) 确认没有破坏模块边界。

---

## 三、任务流转与认领规则（防撞车 & 防占坑）

维护者会在 GitHub Issues 中持续拆解并发布带验收标准的任务（默认带有 `状态: 可认领` 标签）。

1. **挑选任务**：前往 [社区任务大厅](https://kajimi16.github.io/OH-MY-HITA/) 或 [可认领任务列表](https://github.com/kajimi16/OH-MY-HITA/issues?q=is%3Aissue+is%3Aopen+label%3A%22%E7%8A%B6%E6%80%81%3A+%E5%8F%AF%E8%AE%A4%E9%A2%86%22) 挑选感兴趣的项目任务（新手推荐优先看 `good first issue`）；也可用终端助手 `python scripts/hita_tasks.py list` 查看。
2. **评论认领**：在对应 Issue 下评论：
   ```text
   /认领
   ```
   （兼容 `/claim`）GitHub Actions 机器人会自动将你设为 Assignee，并将标签切换为 `状态: 开发中`，避免他人重复开发。
3. **主动释放**：如果中途没时间继续，请评论 `/取消认领`（兼容 `/unclaim`），方便其他同学接手。
4. **超时自动释放**：
   * 认领后 **7 天** 未关联 Open PR 且无进度更新，机器人会发一条提醒评论；
   * 认领后 **10 天** 仍无 PR 或进展，机器人会自动取消 Assign 并把标签恢复为 `状态: 可认领`。

> 💡 **如何发布新任务 / Bug 自动转任务**：
> * **发布新开发任务**：维护者可在 GitHub Issues 选择「📋 社区开发任务（可认领）」模板发布，或通过 `gh issue create` 附上 `状态: 可认领` 与 `模块: *` 标签，约 40 秒后会自动同步至任务大厅与 `hita_tasks.py`。
> * **用户 Bug 自动转化**：使用「🐛 Bug 反馈」模板新建的 Issue 会由 [bug-to-task.yml](.github/workflows/bug-to-task.yml) 自动执行隐私/密钥扫描与有效描述初筛；通过检查后自动贴上 `状态: 可认领`、`类型: 修复` 及对应模块标签并上架任务大厅（用户无需自己写代码）；若命中疑似隐私则自动拦截为 `状态: 阻塞` 并提醒打码，描述过短则标为 `状态: 待讨论`。维护者可用 `/暂停任务` 将任务暂移出任务池，或用 `/转任务` 强制放行。

---

## 四、本地开发环境与离线/Mock 调试

### 1. 基础环境
* **JDK 17**（Android 与桌面模块共用）
* **Android 模块**：Android SDK（`compileSdk 36` / `targetSdk 33` / `minSdk 23`，CI 默认安装 `platforms;android-35` 与 `build-tools;35.0.0`）
* **纯 JVM 模块**（无需 Android SDK 即可直接跑测试）：`:plugin-resolver`、`:core-domain`、`:core-api`、`:desktop-api`、`:desktop-host`、`:desktop-data`
* **隐私扫描脚本**：Python 3.8+

### 2. 常用本地校验命令

```bash
# 1. 架构边界、市场索引与 API ABI 守卫（必跑）
./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi

# 2. 核心与桌面纯 JVM 单元测试（最快，无需 Android SDK）
./gradlew :plugin-resolver:test :core-domain:test :core-api:test :desktop-api:test :desktop-host:test :desktop-data:test

# 3. Android 单元测试与 Lint
./gradlew :api:testDebugUnitTest :kernel:testDebugUnitTest :app:testDebugUnitTest :app:lintDebug

# 4. 隐私与敏感文件防泄露检查（提交前建议运行）
python scripts/verify_no_pii.py --staged
```

> 💡 **无 Android SDK 机器提示**：只跑纯 JVM 模块测试（如 `./gradlew :plugin-resolver:test`）时，首次执行需要约 1–2 分钟加载多模块 Gradle 配置，并可能打印 `prefer settings repositories` 警告；只要最终输出 `BUILD SUCCESSFUL` 即属正常，不影响纯 JVM 单测。

### 3. 离线联调与运行时插件调试
没有校内网或真实教务数据也能开发调试：
* 使用 `./scripts/dev.sh` 快速调试插件（`status|reset|open|install-ui|install-dex|uninstall-dex|enable-dex|logs`）。
* 需要本地联调市场或资源服务时，通过 Gradle 参数临时覆盖，**严禁将本机调试地址写入源码或提交入库**：
  ```bash
  ./gradlew :app:assembleDebug -PhoaBaseUrl=http://10.0.2.2:18001 -PpluginIndexUrl=http://10.0.2.2:8000/index.json
  ```

---

## 五、Fork & Pull Request 规范

1. **Fork 并同步主仓**：
   ```bash
   git clone https://github.com/<你的用户名>/OH-MY-HITA.git
   cd OH-MY-HITA
   git remote add upstream https://github.com/kajimi16/OH-MY-HITA.git
   git fetch upstream
   git checkout -b fix/issue-123-short-desc upstream/master
   ```
2. **小步改动，保持聚焦**：一个 PR 只解决一个 Issue 或一个明确问题；不改无关代码和历史证据目录（`docs/evidence/`）。
3. **关联 Issue**：在 PR 正文写上 `Closes #<Issue编号>`，合入后会自动关闭对应任务。
4. **PR 标题格式**：
   CI 会校验 PR 标题，需符合 `<前缀>(<可选范围>): <简洁中文描述>`（例如 `feat: 桌面端支持周次切换`、`fix(eas): 修复教务登录异常`），允许的前缀包括：
   * `feat`：新功能
   * `fix`：Bug 修复
   * `plugin`：内置插件或插件机制改动
   * `desktop`：桌面端（`desktop-*` / `core-*`）改动
   * `docs`：文档更新
   * `refactor`：重构
   * `test`：测试补充
   * `ci` / `build` / `chore` / `perf` / `revert`
   > 仓库采用 **Squash and Merge** 合入 `master`，因此你本地开发过程中的临时 commit 不用强求完美，确保 **PR 标题** 规范、尽量使用清晰中文即可。
5. **严禁隐私与密钥泄露（红线）**：
   * 禁止提交：`local.properties`、`*.jks`/`*.keystore`、`.env`、`.har` 抓包文件、`.ics` 真实课表、`hita*.db` 数据库文件。
   * 禁止出现：真实学号、姓名、手机号、身份证号、教务 Cookie（`JSESSIONID`/`CASTGC` 等）、API Token、硬编码的 `10.0.2.2` / `192.168.x.x` 地址。
   * 上传 UI 截图前，请务必对个人信息（学号、姓名、头像、真实课表日程等）打码，或使用合成测试数据截图。

---

## 六、发版（Release）与触发自愈机制

* 所有 PR 通过审核并合并进 `master` 后，`.github/workflows/release-drafter.yml` 会自动将更新内容分类并 `@贡献者` 累加到 GitHub Releases 的 **Draft Release 草稿板**。
* 当积累足够多的更新与修复后，维护者会手动触发 [release.yml](.github/workflows/release.yml)（或推送 `v*` Tag），跑通全量门禁、结合 `release-header.md` 与草稿板更新日志生成签名 Release APK，并自动同步到下载镜像。
* **Bug 编辑自动复筛**：若你提交的 Bug 被机器人标记为 `状态: 待讨论` 或 `状态: 阻塞`（需脱敏），直接编辑 Issue 正文补齐或打码后系统会自动复筛，也可以直接评论 `/复筛` 立即重新检测。
* **自动化自愈与逃生舱指令**：`.github/workflows/task-reconciler.yml` 每 30 分钟巡检一次漏初筛 Bug、Issue 状态标签漂移、异常中断的 CI Run 及门户同步滞后（24 小时内最多自动自愈 2 次以防循环刷屏）；维护者在 Issue / PR 下评论 `/heal`（或 `/自愈`）、`/重跑CI`、`/同步门户`、`/转任务`、`/暂停任务` 即可立即介入。
* 若仓库 Secrets 配置了可选 `HEALER_TOKEN`，自愈器连“Webhook 丢失导致 0-Run”的 PR 也能全自动重触发；未配置时会在 PR 下原地贴出精准诊断与补救命令。

---

## 七、社区沟通与进阶激励

* **GitHub Discussions**：有新插件点子、架构讨论或使用疑问，欢迎前往 [Discussions](https://github.com/kajimi16/OH-MY-HITA/discussions)。
* **实时交流群（预留位）**：用户与贡献者交流群入口待补充（后续将在本处及 README 同步公布）。
* **荣誉与成长路径**：
  * **贡献者（Contributor）**：只要有 PR 合入 `master`，你的头像会自动出现在 [README.md](README.md) 贡献者墙，并在对应版本的 Release Notes 中被 `@` 致谢。
  * **协管员（Triager）**：持续参与 Issue 复现、帮新人答疑和整理标签的活跃同学，可获邀成为 Triager。
  * **核心维护者（Maintainer）**：在某模块（如桌面端、内核、特定内置插件）长期稳定产出高质量 PR 的贡献者，可获邀加入 Maintainer 团队共同维护项目。
