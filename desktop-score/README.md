# `:desktop-score` — 桌面端成绩查询与 GPA 分析插件

纯 JVM + Compose Desktop 独立插件（`DESKTOP_API_VERSION = 2`），不依赖 Android SDK，不将宿主契约、Kotlin stdlib、Gson 或 Compose 运行时打入插件 JAR。

## 功能特性

- **教务会话与安全存储**：支持系统浏览器统一身份认证入口与浏览器 Cookie 验证，严格阻断 CRLF / 非法控制字符注入；凭据与成绩缓存仅保存在宿主分配的 `ctx.filesDir()`（owner-only 权限），支持一键「退出并清除凭据」。
- **多学期与全学期分析**：支持单学期与「全部学期」汇总视图、正考 / 全部考试切换、官方学分绩与排名展示。
- **精确 GPA 分析引擎**：
  - 支持百分制、五级制（优 / 良 / 中 / 及格 / 不及格）、字母制（A+ ~ F）、P/NP（通过 / 不通过）免计、重修 / 补考 / 缓考以及 0 学分与空学期保护；
  - 同步展示 4.0 GPA、4.3 GPA、学分加权平均分、已修 / 总学分、通过门数与成绩段分布；
  - 支持按课程性质（必修 / 限选 / 任选）筛选以及单课排除试算模拟 GPA。
- **课程明细与脱敏导出**：支持关键词搜索、多维排序、点击课程查看完整明细对话框（含分项成绩），并支持导出脱敏 CSV / Markdown 成绩汇总报告与导入离线脱敏 JSON 夹具。

## 构建与测试

```bash
./gradlew :desktop-score:test :desktop-score:jar :desktop-host:test
```
