## 关联 Issue

<!-- 填写 Closes #<Issue编号>，合入 master 后将自动关闭对应任务 -->
Closes #

## 变更说明

<!-- 用中文简述本次做了什么改动、为什么这么改，以及影响了哪些模块 -->

## AI / Vibe Coding 使用声明

<!-- 欢迎 AI 辅助或全 Vibe Coding，请如实勾选即可 -->
- [ ] 纯人工编写
- [ ] 人类主导 + AI 辅助编码
- [ ] 全 Vibe Coding（由 AI 编码代理主要实现，人工完成审查与验证）

## 本地实测与验收证据

<!-- 必须填写：请给出实际运行过的命令输出摘要、单元测试结果，或真机/模拟器/桌面端实测截图（注意打码隐私） -->

- 运行命令与结果：
  ```text
  # 例如：./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi ...
  ```
- 界面/功能实测说明或截图：

## 提交前自检清单

- [ ] PR 标题符合 `<前缀>: <中文描述>` 规范（如 `feat: 桌面端支持周次切换`、`fix(eas): 修复教务登录异常`、`plugin: ...`、`desktop: ...`、`docs: ...`）
- [ ] 本地已跑通相关模块单测与架构守卫，无新增 Lint 报错
- [ ] **隐私与安全确认**：已检查本次 diff，确认不包含学号、姓名、手机号、身份证号、教务 Cookie（`JSESSIONID`/`CASTGC` 等）、真实课表 `.ics`、数据库 `.db`、`local.properties`、签名密钥及硬编码本地调试地址（`10.0.2.2` / `192.168.x.x`），截图已完成脱敏
- [ ] 已对照 [AGENTS.md](AGENTS.md) 确认未破坏插件依赖边界与 API ABI
