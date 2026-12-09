# HITA 整合包一比一移植状态

> 当前状态优先读本文件顶部；下面的逐页数据是旧仓库时期的验收快照，
> 保留用于追溯，不代表 0.7.3 独立仓库全部复测。

## 当前仓库

- 新独立仓库：`kajimi16/OH-MY-HITA`，默认分支 `master`
- 当前正式发布：`0.11.0`，tag `v0.11.0`（`HITA_API_VERSION = 15`，Android P1 + P2 依赖事务持久化 `#6` 已合入；`tools/plugin-manifest` v2 校验器 `#13` 与 `tools/official-plugins-scaffold/` `#14` 已合入；线上 `oh-my-hita/registry` 仍为 v1，待 `#47` 激活切换）
- 市场预设：6 套官方整合包（`hita-l-1.5.3`、`hita-cute-1.6.0`、`hita-android-3.1.2`、`hita-android-3.3.1`、`hita-lite-2.0`、`hita-replica-cakeni`）
- 桌面端（已演进至 `DESKTOP_API_VERSION = 3`）：Compose Desktop（纯 JVM，不依赖 Android SDK）向下兼容 v1/v2 插件，并由宿主提供共享 `:desktop-ui-kit` 与 `:desktop-plugin-kit`（配合 `:campus-signer` 抽离跨端签名）；已跑通 Ubuntu `.deb`/`.AppImage`、Windows `.msi`/便携 `.zip` 与 macOS `.dmg` CI、内置校园账号中心（`DesktopSharedSessionScopes.HITSZ_EAS` 全局会话复用）、13 个官方桌面插件（`:desktop-affairs`、`:desktop-ai`、`:desktop-campus`、`:desktop-campus-net`、`:desktop-career`、`:desktop-eas-advanced`、`:desktop-eas-hitsz`、`:desktop-hiagent`、`:desktop-homework`、`:desktop-portal`、`:desktop-resources`、`:desktop-score`、`:desktop-utsz-life`）、`smoke`/`smokePlugins`/`smokeTimetable` 验收与全量桌面验证（`./gradlew :testAllDesktop :verifyDesktopPluginBoundary`、`python scripts/verify_docs_sync.py`）。
- 协作与 CI 工程化：已上线任务状态自愈巡检（`task-reconciler.yml` + `/heal` 兜底指令）、CI 构建提速首轮优化与 [社区任务大厅](https://kajimi16.github.io/OH-MY-HITA/)（含 PR 零延迟贡献者墙）
- 旧仓库：`kajimi16/OH-MY-HITA-legacy`，已归档；保留 0.7.2 及更早 Release
- 当前构建入口：`README.md` + `.github/workflows/release.yml` + `.github/workflows/dev-build.yml` + `.github/workflows/desktop-build.yml` + `.github/workflows/portal-deploy.yml`
- 迁移后不再携带旧 fork 历史；历史计划/证据见 `docs/README.md`

## 0.13.0+ 升级路线图（2026-12 对齐）

- **总路线图追踪**：见 [Issue #18](https://github.com/kajimi16/OH-MY-HITA/issues/18)（Batch 1 已完成 9/16 项，`#2` 开发中，`#3`–`#5`、`#15`–`#17` 持续开放；Batch 2 新增 18 项任务 `#37`–`#54`，合计 24 项可认领任务）
- **版本与架构原则**：暂不急切切死下一个版本号，优先放量社区 PR；Android 保持 `HITA_API_VERSION = 15` 与 `:verifyApiAbi` 冻结，桌面端已演进至 `DESKTOP_API_VERSION = 3`（向下兼容 v1/v2，宿主提供 `:desktop-ui-kit` / `:desktop-plugin-kit`），全量桌面测试与边界通过 `:testAllDesktop`、`:verifyDesktopPluginBoundary` 与 `scripts/verify_docs_sync.py` 守卫。

| 升级赛道 | 规划任务 | 核心目标 |
| :--- | :--- | :--- |
| **1. 桌面端 Phase 2 完整化** | `#37`–`#42` | 课表导出/详情/增删改/多课表、系统托盘与课前提醒、macOS `.dmg` CI、纯 JVM 深圳教务协议 + 双通道独立登录 |
| **2. 插件生态 v2 与示范矩阵** | `#43`–`#47` | `DESKTOP_API_VERSION = 2` UI 插件面板、桌面在线插件市场（复用 `:plugin-resolver`）、CI 接入 `plugin-manifest` 校验、示范小插件与外仓 v2 协调切换 |
| **3. Android 深度定制与 AI 增强** | `#48`–`#50`（+ `#2`–`#5`） | 种子色/圆角/底栏定制、`PluginUiActivity` 与通知渠道细化、AI 校历/校巴结构化工具与 PDF/Office 解析加固 |
| **4. 工程构建提速与现代化** | `#51`–`#52`（+ `#15`） | `Dev build` 并行拆 Job + Jetifier 清理、Room `kapt → ksp` 迁移（彻底消除 JDK17 KAPT 兼容成本） |
| **5. 社区门户二期与一校三区** | `#53`–`#54`（+ `#16`–`#17`） | 门户升级 5 赛道与动态 Stage、Desktop 下载卡片、交互式插件目录预览、贡献者多维徽章墙 |

> 以下各节为 `0.7.x` 迁入独立仓时期的逐页对齐与像素审计快照，保留用于历史追溯。

## 历史分支基线

- 旧分支：`feat/hita-android-shell`
- 旧基线：已合并 `origin/master` / `v0.6.9`；曾发布 `0.7.0`、`0.7.1`、`0.7.2`
- HITA_Android Shell 已由预设映射激活，固定 6 tab；视觉仍是预览版

## HITA-L 1.5.3

状态：**完成（同源原生模式，不是独立 Shell）**

实现：

- 宿主与 HITA-L 同源，复用原生 `FragmentTimeLine` / `TimetableFragment` / `NavigationFragment`
- `active_preset == hita-l-1.5.3` 时隐藏插件市场 tab
- HITA-L 系统导航栏为黑色

截图证据（同数据、同 hint、同系统栏）：

| 页面 | 差异像素 |
|---|---|
| 今日 | 0.55% |
| 时间表 | 0.53% |
| 功能中心 | 0.47% |

## HITA_Android 3.1.2 Shell

状态：**M4 已按用户确认关闭（2026-11-18）；3 页内容区通过，header/dock 残差已记录并接受**

| 页面 | 实现 | 当前差异 |
|---|---|---:|
| 待办 | 上游 `HomeworkScreen` 结构 | 内容 **0.792%**；header 2.12%、dock 8.48%（未过） |
| 今日 | 真实数据；主线程 Room 查询已改 IO；“全部结束”状态已补 | 内容 **1.733%**；关键区未测 |
| 时间表 | 8:00–20:00 时间轴网格；第 12 周合成 ICS | 11.46%（等价周次/课程） |
| 助手 | 上游布局、Markdown、文本附件 | 内容 **0.934%**；关键区未测 |
| 资讯 | TabRow、LXGW 字体、系列分组 | 11.02%–11.36%（用户接受残差，关闭） |
| 更多 | 上游结构、真实入口 | 6.25%（第二模拟器等价未登录/0 课表） |

Shell 入口：

- `app/.../shell/PresetShellActivity.kt`
- `MainActivity` 在 onCreate/onResume 检测 `activeShell` 后跳转，市场切换后立即生效
- 6 tab：待办 / 今日 / 时间表 / 助手 / 资讯 / 更多
- `hita-android-3.1.2` 的 shell 由宿主稳定映射，不依赖线上索引先改字段

未完成：时间表周切换/顶部操作/等价 fixture；资讯空态与失败态；更多登录态；完整 PDF/Office/媒体附件。

## 深色模式

- Shell 根主题与主要页面已 token 化；深色六页冒烟通过，宿主实际截图验证。
- 修复颜色 helper 自递归导致的启动崩溃（`60b6aa7`）。
- 字体 0.85/1.3 冒烟；1.3 下 More 行高已改为 `heightIn`。
- 状态矩阵补：待办 3 条且 1/4 完成；资讯断网失败态；今日空/多课；时间表空课表；助手多消息。
- 用户接受当前矩阵；资讯空态、更多登录态、大量文本长会话为已知缺口。
- 浅色资讯页回归 0.000%。
- 未做上游深色逐页像素验收。

## Agent 已移植

- `agent/core`：10 个文件
- `agent/llm`：ChatCompletionModels、ReactPromptBuilder、LlmClient
- `agent/settings`：AI 加密设置
- `agent/model`：ChatSession、ChatMessageEntity、ChatMessageRecord、AgentResourceCard
- `agent/tools`：ReActTool、ReActToolRegistry、ToolHelper
- `agent/tools` 已实现 4 个：
  - `get_timetable`
  - `add_activity`
  - `search_empty_classroom`
  - `search_teacher`
- `ShellChatService`：宿主 ReAct 循环（最大 6 步）
- `AgentChatViewModel`：会话持久化、切换、删除
- `shell/agent/AgentChatScreen.kt`：上游布局、Markdown、AI 设置对话框
- `agent/data`：ChatDatabase、DAO、Store、Repository（Room）

## Agent 未完成

- 文本/PDF/DOCX/XLSX/PPTX 已接：系统文件选择器 → 解析文本 → 输入框；设备已验证四种格式。
- 图片/视频已接智谱多模态路由；图片已实际验证；视频 429。用户接受仅图片，视频记为 provider-429 已知缺口。
- 资源卡片已有渲染和点击代码；端到端互动仍待登录态/API Key 验证。
- `search_external_resource` 并行查询 HOA（`ResourceDataService`）与 [HITCS 公开课程目录](https://github.com/radiant-abyss/HITCS)；HITCS 只下载索引，在本地匹配关键词。资料卡片显示来源，单一来源故障时保留另一来源的结果。薪火暂未接入。

## API / 产物

- `TimetableService.getEventsDuringSync` 已加
- API AAR 已同步：
  - 模板 `9d9a196`
  - 社区 `2778baa`
- `hita-android-3.1.2` 通过宿主 shell 映射进入 Shell；HITA-L 仍走原生组合

## 下一步（0.7.3 之后）

1. 成绩分析插件页的标题、刷新动作与未登录空态对齐上游。
2. 更多页抽屉/成绩页在等价登录态下重做整面板像素验收。
3. 深圳课程池教师资料、完整选课任务等 Phase 2 能力。
4. 维护独立仓库的 Release、镜像同步与文档时效性。

## 运行时证据

- 设备：`emulator-5554`
- 注入 `preset_state.xml` 后启动，前台为 `PresetShellActivity`
- Room 库 `databases/hita_agent_chat` 已创建
- `chat_session` 实际存在一行：`新对话`
- 助手页坐标：标题 `[37,117][166,208]`，会话栏 `[64,320][575,383]`，欢迎卡 `[105,520][975,810]`
- 与上游同页截图差异：全屏 `8.05%`，去掉状态栏/导航区 `7.29%`
- 差异主因：附件按钮缺失、字体栅格化、底部 dock 背景
- 远程工具设备测试：`searchCoursesSync("高等数学")`、`braveSearchSync` 通过
- 后端健康检查：`https://api.hita.limpu.cn/health` 返回 `ok`
- 既有仪器测试仍有 2 个失败（`ExampleInstrumentedTest`、未登录成绩测试），与本次无关

## HITA Android 页面验收（2026-11-18 最新）

设备：`emulator-5554`，1080×2400，API 36。上游 `cn.limpu.hita` 与本项目同设备同分辨率。
上游已通过 API 登录建立会话；API 登录不走 MFA。

内容区裁剪 top 130 / bottom 310，tolerance 10：

| 页面 | 差异 | 结论 |
|---|---:|---|
| 待办 | 0.792% | 通过 |
| 今日 | 1.733% | 通过（单个已结束课程状态） |
| 助手 | 0.934% | 通过（空会话） |
| 资讯 | 11.49% | 未通过；卡片边缘/抗锯齿 |
| 更多 | 10.61% | 未通过；宿主登录态不同 |
| 时间表 | 13.53% | 未通过；fixture 第 1 周/测试课程 |

未覆盖：待办多条目/混合完成、今日无课/多课/跨节、时间表周切换、助手长会话/资源卡片、资讯空态/失败态、更多登录态、深色模式/字体缩放、header/dock 独立 ≤1% 阈值。

结论：Shell 结构已对齐 3 页并达到 2% 阈值；时间表已从节次网格改为时间轴网格；仍未整体一比一。

新页面（Shell 6 页、市场、插件容器、成绩/外观/培养方案）的逐项 UI 一致性审查见
`docs/archive/plans/2026-11-19-new-page-ui-review.md`；
时间表/更多同步与缺失插件设计见 `docs/archive/plans/2026-11-19-timetable-more-parity-design.md`。

## 0.7.2 时间表/更多与缺失插件（2026-11-19）

- 时间表右上角恢复「课表设置」，调用 `TimetableUiService.openStylePanel`；
- 更多新增：提交课程资料 PR、实用网址、公告、课程提醒、实时课程、使用统计；
- 课程提醒/实时课程/使用统计三个开关接入本地设置并在冷启动后保持；
- 新 UI 插件：`plugin-ui-announcement`（公告 API）、
  `plugin-ui-community`（深圳课程浏览原生课程池）；
- `plugin-ui-links` 移除了误混入的外观/字体控制；
- 深圳课程浏览已实现：课程池列表、学期/分页、课程名/教师关键词、详情、
  简介/中英文教学大纲附件、单课程选课；教师资料、完整选课任务、历史挂科率未完成。
- 使用统计：Room + WorkManager，默认关闭/首次询问，自托管 `/api/usage` 与
  `/api/market/stats` 已部署到 `hita.kajimi.cc`。
- 官方 `hita-community-plugins` registry 已同步（commit `6e9b386`），
  HITA-Android preset refs 含 announcement/community。
- 设备验证：课表设置面板、PR、实用网址、公告空态、深圳入口、三个开关持久化均通过。

## 像素复审（2026-11-19）

- 已关闭项复核确认不再优化：HITA-L 三页、Shell 待办/今日/助手内容、资讯 11% 残差、
  header/dock、视频 429、深色冒烟。
- 基准纠正：`com.stupidtree.hitax` 是 1.5.2；3.1.2 基准为 `cn.limpu.hita`。
- 更多页抽屉已按 3.1.2 重做：四条入口、账号两行、底部致谢；260dp 宽、72dp 头像、
  56dp 行高；头像 bounds 与上游完全一致。逐行差异 3.5%–9.0%，图标/字栅格残差；
  整面板因登录态不同不作通过结论。
- 成绩分析插件页：统一 Toolbar 已存在，但与上游“个人成绩明细”相比整体差异 9.941%；
  标题、刷新动作、未登录卡片结构仍不同，**未通过**。
- 无上游等价页面或缺少登录态/同数据的对象不记通过；详见
  `docs/archive/plans/2026-11-19-pixel-audit.md`。

## 0.7.3 独立仓库（2026-11-20）

- 新仓库 `kajimi16/OH-MY-HITA` 从当前树建立，不再携带旧 fork 历史；
  旧仓库 `kajimi16/OH-MY-HITA-legacy` 已归档。
- 0.7.3 已发布：`tag=v0.7.3`，APK 签名 key 与 0.7.2 一致；源码 zip/tar.gz 已复核。
- 整合包切换：成功后直接进入目标 Shell/MainActivity，带进度窗口；市场卡片固定高度。
- 今日顶部课程卡支持展开/收起，课程行整行可点击。
- 更多抽屉按 HITA_Android 3.1.2 重做；成绩分析插件页仍保留 9.941% 像素差，未通过。
- LICENSE/NOTICE/README 已保留上游 MIT 归属并加入 Kajimi 贡献署名。
- 文档时效性规则见 `docs/README.md`；0.7.2 及更早内容作为历史记录保留。
