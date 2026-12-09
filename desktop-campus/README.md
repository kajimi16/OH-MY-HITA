# 校园服务（桌面插件，DESKTOP_API_VERSION = 3）

在桌面宿主的「插件」页安装构建产物 `desktop-campus.jar`（插件契约基于 `DESKTOP_API_VERSION`，兼容 v1/v2/v3 宿主并提供宿主共享 `:desktop-ui-kit` / `:desktop-plugin-kit` 接入能力），打开「校园服务」：

- **空教室（单节逐节占用与借用详情，PR #154 / #155）**：
  - **单节占用查询**：优先通过移动教务 Bearer 会话解析日期所在学年/学期/周次，查询 `/cdkb/querycdzyleftzhou` 与 `/cdkb/querycdzyrightzhou`，精确展示第 `1..12` 节逐节占用状态（区分**排课** / **借用** / **考试** / **占用**，同节冲突按 考试 > 借用 > 排课 > 占用 取高优先级），同时展示教室座位容量（`ZWS`）与可借用标记（`SFKJ`），支持「仅看空闲 / 全部教室 / 被借用 / 全部占用」筛选与 12 节彩色时间条。仅当不在学期周次内或单节查询遇到非会话异常时，才回退到旧接口 `/app/kbrcbyapp/querycdzyxx`（按两节合并返回二进制占空态，缺失状态不视为空闲）。
  - **Web EAS 借用人与课程明细**：点击任意教室卡片可查询 Web 教务 `/cdkb/querycdkbList`（支持直连 `jw.hitsz.edu.cn` 与代理 `jw-hitsz-edu-cn.hitsz.edu.cn`，支持「当天安排」与「本学期全部」视图），解析并展示借用人姓名（`JYR` / `SKSJ` 文本块）、联系电话（`LXDH`）、借用事由（`JYYY` / `SKSJ`）、课程与考试安排；若尚未连接 Web 教务会话，弹窗内支持一键直连/代理弹窗登录或手动导入 Cookie。
- **全局校园账号会话复用**：自动订阅宿主 `DesktopSharedSessionStore`（`DesktopSharedSessionScopes.HITSZ_EAS`）。在宿主「校园账号中心」登录后，移动教务 Bearer Token 与 Web EAS Cookie 会自动注入本插件，无需在插件内重复粘贴。
- **图书馆**：手动刷新大学城图书馆智慧墙（通过共享纯 JVM 模块 `:campus-signer` 完成签名）。直连不可用时，可选已有访问权限的 aTrust 门户。页面只显示服务端返回的全馆在馆/到馆和占用/可用统计，不从汇总数据估算各层人数。
- **静音舱**：使用所选图书馆门户的有效会话（同样复用 `:campus-signer`）。按日期显示空闲时段（剔除明确不可用区间），不读个人预约，也不创建、取消预约。

会话输入经过遮挡且不记入文件、日志或诊断；连接设置不会将个人 Cookie 持久化到磁盘明文日志。失败时可重试；原查询有结果时保留带时间的内存快照。只请求固定 HTTPS 白名单站点，禁止自动重定向转发会话到第三方目标。

```bash
./gradlew :desktop-campus:test :desktop-campus:jar
./gradlew :testAllDesktop :verifyDesktopPluginBoundary
python scripts/verify_no_pii.py --staged
```

测试只使用合成数据。JAR 不包含 Android 模块、宿主实现类、Gson 或 Compose 运行时。
