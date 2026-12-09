## 版本说明

`0.11.0` 将宿主插件 API 提升到 15，并加入 P1 依赖管理：安装前解析 required 依赖并在需要时自动补齐，安装后校验运行时服务，失败时回滚本次新增的节点。

### 宿主 API 15

- API 15 为纯加法版本，`api/api-abi.txt` 未变。
- 公开 registry 现有插件均声明 `minHostApi <= 14`，且没有 `maxHostApi`，API 15 宿主仍可加载。
- 声明 `requiresApi = 15` 的新插件只能运行在 0.11.0 及以后版本。

### P1 依赖管理器

- 支持插件清单 v2 的 `dependencies` 与版本范围（`^ ~ >= <= = * ||`），按拓扑序安装 required 闭包；optional 依赖默认不安装。
- 单插件安装使用单飞事务；未验证的 required dex 需要用户确认后才下载。
- 安装完成后按能力表校验运行时服务，缺失服务视为失败。
- 失败时逆序卸载本次新增的依赖，恢复安装前状态。P1 只覆盖进程内简单回滚，不含 lockfile、崩溃恢复和 preset 批量事务。
- `provides` 按能力表校验；因冲突被拒绝的插件不会进入可用服务集。

### 旧插件兼容

- 旧 dex 缺少 `uninstall` / `purgeData` 默认方法的 D8 bridge 时，卸载与回滚不再抛出 `AbstractMethodError` / `NoSuchMethodError`，改为记录诊断后继续撤销注册。
- 旧版 v1 索引条目缺少 v2 字段时按 v1 归一化，不因缺字段导致整个索引失败。

### 公开 registry 现状

- 公开 registry 仍为 v1，条目没有 `dependencies`、`provides` 等字段。
- 因此 P1 依赖解析在线上数据上不会自动触发，实际安装路径仍是单插件下载。
- 等 registry 升到 v2 并提供依赖字段后，required 自动安装才会生效。

### 构建与发布

- `:packageProviderDex` 汇总 campus/todo 的 runtime dex 与 `plugin.json` 清单资产，供 provider release 上传。
- Release workflow 不再覆盖已存在的同名发布资产。

## 安装说明

- 包名 `io.github.kajimi16.ohmyhita`
- 与旧版同签名，可直接覆盖安装
- 首次启动为空壳，请从插件市场选择官方整合包

## 已知限制

- 公开 registry 仍为 v1，P1 的依赖解析与 required 自动安装尚未在线上数据启用。
- P1 回滚只覆盖本次安装新增的节点，不包含 lockfile、崩溃恢复与 preset 批量事务。
- `user`、`theta`、`resource` 的 T2 页面仍为 preview。
