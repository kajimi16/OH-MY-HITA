# 历史设计计划归档

本目录存放已完成或已被后续架构演进替代的历史设计与验收文档（按日期保留，不代表当前版本发布状态）。

当前仍在持续演进中的设计计划保留在 [`docs/plans/`](../../plans/)：
- [`2026-11-28-plugin-dependency-manager.md`](../../plans/2026-11-28-plugin-dependency-manager.md) — 插件依赖管理器（清单 v2、Lockfile 与生态迁移设计）
- [`2026-12-01-desktop-migration.md`](../../plans/2026-12-01-desktop-migration.md) — Compose Desktop 桌面端与 JVM JAR 插件宿主架构设计
- [`2026-11-20-customization-gaps.md`](../../plans/2026-11-20-customization-gaps.md) — 当前不可自定义能力盘点与优先级
- [`2026-11-20-customization-api-expansion.md`](../../plans/2026-11-20-customization-api-expansion.md) — 自定义能力 API 扩展方案

## 已归档文档索引（28 份）

### 2026-03（早期基础修复与功能整理）
- [`2026-03-13-ics-export-share-design.md`](2026-03-13-ics-export-share-design.md) — ICS 导出分享修复设计
- [`2026-03-13-ics-export-share.md`](2026-03-13-ics-export-share.md) — ICS 导出分享实现计划
- [`2026-03-13-merge-version-warning-cleanup-design.md`](2026-03-13-merge-version-warning-cleanup-design.md) — 版本升级与告警清理设计
- [`2026-03-13-merge-version-warning-cleanup.md`](2026-03-13-merge-version-warning-cleanup.md) — 版本升级与告警清理实现计划
- [`2026-03-13-term-name-shortening-design.md`](2026-03-13-term-name-shortening-design.md) — 学期名称精简展示设计
- [`2026-03-13-term-name-shortening.md`](2026-03-13-term-name-shortening.md) — 学期名称精简展示实现计划

### 2026-11-04 ～ 2026-11-19（微内核拆解与 0.7.x 对齐验收）
- [`2026-11-04-timetable-plugin-extraction.md`](2026-11-04-timetable-plugin-extraction.md) — 课表插件化迁移设计
- [`2026-11-18-7.1-ui-alignment-and-bugs.md`](2026-11-18-7.1-ui-alignment-and-bugs.md) — 7.1 开发需求：整合包切换、HITA_Android UI 对齐与手动 Bug
- [`2026-11-18-plugin-remaining-work.md`](2026-11-18-plugin-remaining-work.md) — 插件架构剩余工作可执行拆分
- [`2026-11-19-0.7.2-market-interaction-hita-l.md`](2026-11-19-0.7.2-market-interaction-hita-l.md) — 0.7.2 市场分区、交互恢复与 HITA_L 复刻
- [`2026-11-19-0.7.3-preset-switch-and-market-cards.md`](2026-11-19-0.7.3-preset-switch-and-market-cards.md) — 0.7.3 插件市场体验优化
- [`2026-11-19-new-page-ui-review.md`](2026-11-19-new-page-ui-review.md) — 新页面 UI 一致性审查基线
- [`2026-11-19-pixel-audit.md`](2026-11-19-pixel-audit.md) — 像素级验收复审记录
- [`2026-11-19-plugin-chrome-analytics-catalog.md`](2026-11-19-plugin-chrome-analytics-catalog.md) — 插件 Chrome / 使用统计 / 课程池扩展设计
- [`2026-11-19-timetable-more-parity-design.md`](2026-11-19-timetable-more-parity-design.md) — 时间表 / 更多页 UI 同步与缺失插件设计

### 2026-11-20 ～ 2026-11-24（动效、强插件化、整合包与外壳复刻）
- [`2026-11-20-0.8.0-motion-sound-dependencies.md`](2026-11-20-0.8.0-motion-sound-dependencies.md) — 0.8.0 动效、音效与插件依赖调研
- [`2026-11-20-builtin-t1-t2-t3-split.md`](2026-11-20-builtin-t1-t2-t3-split.md) — 内置插件 T1/T2/T3 拆分方案
- [`2026-11-20-hita-cute-integration.md`](2026-11-20-hita-cute-integration.md) — HITA_CUTE 0.9.0 集成记录
- [`2026-11-20-migration-report.md`](2026-11-20-migration-report.md) — 强插件化迁移报告
- [`2026-11-20-plugin-market-redesign.md`](2026-11-20-plugin-market-redesign.md) — 插件市场 UI/UX 改版设计
- [`2026-11-20-strong-pluginization-migration.md`](2026-11-20-strong-pluginization-migration.md) — 强插件化迁移设计
- [`2026-11-21-plugin-ui-source-consolidation.md`](2026-11-21-plugin-ui-source-consolidation.md) — 主仓库 UI 插件源码收口方案
- [`2026-11-21-shell-motion-replication.md`](2026-11-21-shell-motion-replication.md) — HITA-Android Shell 动效复刻设计
- [`2026-11-21-shell-style-replication.md`](2026-11-21-shell-style-replication.md) — 五套界面风格上游复刻记录
- [`2026-11-22-hita-lite-legacy-ui-module.md`](2026-11-22-hita-lite-legacy-ui-module.md) — HITA_Lite legacy UI 模块设计
- [`2026-11-22-plugin-tab-hash-quadratic.md`](2026-11-22-plugin-tab-hash-quadratic.md) — 插件主界面 tab 哈希的二次扫描优化
- [`2026-11-23-hita-android-3.3.1-versioned-presets.md`](2026-11-23-hita-android-3.3.1-versioned-presets.md) — HITA Android 3.3.1 与版本化整合包设计
- [`2026-11-24-cakeni-full-replica.md`](2026-11-24-cakeni-full-replica.md) — cakeni/CourseSchedule 全量复刻设计
