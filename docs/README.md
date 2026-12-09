# 文档索引

本目录区分“当前有效文档”和“历史记录”。历史文档保留当时的版本、commit 和截图，
不应直接当作当前发布状态。

## 当前有效

| 文档 | 内容 |
|---|---|
| `../README.md` | 项目简介、当前双端状态、整合包与社区入口 |
| `../CONTRIBUTING.md` | 社区协作流程、`/认领` 规则、本地调试与 PR 规范 |
| `../AGENTS.md` | 编程代理与贡献者架构红线、隐私红线与测试命令 |
| `../portal/` | 社区任务大厅（[线上门户](https://kajimi16.github.io/OH-MY-HITA/)） |
| `docs/README.md` | 本索引 |
| `architecture/modules.md` | 全仓库 Gradle 模块清单（含 13 个官方桌面插件、Wave 1 共享模块及保留说明） |
| `desktop-first-plugin.md` | 《10 分钟写出你的第一个桌面 JAR 插件》中文教程：目录结构、`desktop-api` 契约、`plugin.json` 清单、打包与宿主调试、`DESKTOP_API_VERSION` 规则与 Android SDK 边界 |
| `official-plugins-monorepo.md` | 官方插件 Monorepo（`oh-my-hita/official-plugins`）迁移指南与增量发布 CI 规范 |
| `dev-debugging.md` | T1 插件装载流程、本地联调命令、`:packageProviderDex` 与内置边界 |
| `../API清单.md` | 教务与校园服务接口调研记录（含新版桌面端已验证客户端端点摘要，部分条目为手工调研，不是稳定契约） |
| `porting-status.md` | 当前仓库状态（顶部）与历史页面验收快照 |
| `api/plugin-api.md` | 插件 API 契约（`HITA_API_VERSION = 15` / 桌面端 `DESKTOP_API_VERSION = 3`，向下兼容 v1/v2，宿主提供 `:desktop-ui-kit` / `:desktop-plugin-kit`） |
| `api/timetable-appearance.md` | 课表外观 API |
| `api/usage.md` | 使用统计与市场人数接口 |
| `releases/0.11.0.md` | `0.11.0` 发布说明（API 15 与 P1 依赖管理器） |
| `preset-integration.md` | 整合包接入实践、状态机与踩坑清单 |
| `plugin-roadmap.md` | 微内核/插件体系设计路线图（M0–M4 已完成） |
| `plans/2026-11-28-plugin-dependency-manager.md` | 插件依赖管理器（清单 v2、Lockfile 与生态迁移设计） |
| `plans/2026-12-01-desktop-migration.md` | Compose Desktop 桌面端与 JVM JAR 插件宿主架构设计 |
| `plans/2026-11-20-customization-gaps.md` | 当前不可自定义能力盘点与优先级 |
| `plans/2026-11-20-customization-api-expansion.md` | 自定义能力 API 扩展方案 |

## 历史计划

已完成或被替代的历史设计计划已统一归档至 `archive/plans/`（完整索引见 [`archive/plans/README.md`](archive/plans/README.md)）：

- `archive/plans/2026-03-13-*`：ICS 分享、版本清理、学期名缩短
- `archive/plans/2026-11-04-timetable-plugin-extraction.md`：课表插件拆分
- `archive/plans/2026-11-18-7.1-ui-alignment-and-bugs.md`：7.1 UI 对齐与已接受残差
- `archive/plans/2026-11-18-plugin-remaining-work.md`：插件剩余工作
- `archive/plans/2026-11-19-0.7.2-*`：市场分区、交互恢复、HITA-L 复刻
- `archive/plans/2026-11-19-0.7.3-*`：整合包切换、市场卡片、今日/更多页
- `archive/plans/2026-11-19-new-page-ui-review.md`、`archive/plans/2026-11-19-pixel-audit.md`：UI/像素复审
- `archive/plans/2026-11-19-plugin-chrome-analytics-catalog.md`：插件 Chrome、统计、课程池
- `archive/plans/2026-11-19-timetable-more-parity-design.md`：时间表/更多页对齐
- `archive/plans/2026-11-20-*`：0.8.0 动效/音效/依赖、市场改版、HITA_CUTE 接入、强插件化迁移（`2026-11-20-customization-*` 仍保留在 `plans/`）
- `archive/plans/2026-11-21-*`、`archive/plans/2026-11-22-*`、`archive/plans/2026-11-23-*`、`archive/plans/2026-11-24-*`：UI 源收敛、Shell 动效/样式复刻、HITA_Android 3.3.1 与晴课表复刻

## 历史证据

`evidence/` 是旧仓库时期的像素与状态证据，包含旧版本截图和 manifest。
它用于追溯当时的验收，不代表新独立仓库的当前发布结果。说明见
`evidence/README.md`。

## 时效性规则

1. 当前版本、下载链接以根 `README.md` 和 GitHub Releases 为准。
2. 计划文档中的 commit、tag、分支名是历史记录，不保证仍可解析。
3. 证据文档中的版本号、截图和差异比例是当时快照，除非复审记录明确更新。
4. 当前独立仓库最新基线以 `porting-status.md` 顶部“当前仓库”段落为准。
