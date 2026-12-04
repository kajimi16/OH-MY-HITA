# tools/plugin-manifest —— 清单 v2 校验与依赖解析 dry-run CLI

纯 Python 标准库实现，零第三方依赖。对应设计稿
[`docs/plans/2026-11-28-plugin-dependency-manager.md`](../../docs/plans/2026-11-28-plugin-dependency-manager.md)
第 2 节（清单规范 v2）、第 3 节（解析算法）与附录 A 中规划的
`tools/plugin-manifest/` 工具集，用于在提交 registry PR 或发布插件前
离线校验清单格式并演练依赖解析。

## 文件

| 文件 | 说明 |
|---|---|
| `schema.json` | 清单 v2 的 JSON Schema（draft 2020-12），覆盖 v2 顶层字段与旧字段别名 |
| `validate.py` | 校验器；同时提供 `SemVer` / `VersionRange` 实现（规范 2.8），供 `resolve.py` 复用 |
| `resolve.py` | 依赖解析 dry-run：给定索引与目标插件，输出拓扑安装顺序与缺口诊断 |
| `tests/` | `unittest` 测试（SemVer/范围表、校验分支、解析分支） |

## validate.py

校验单个插件清单，或 registry 索引文件（顶层含 `plugins` / `uiPlugins`
数组时逐条校验并汇总，同时检查 id 全局唯一）：

```bash
python3 tools/plugin-manifest/validate.py plugin.json
python3 tools/plugin-manifest/validate.py market/index.json
python3 tools/plugin-manifest/validate.py --json market/index.json
```

检查项（错误码与设计稿 3.9 对齐）：

- `id` 格式 `^[a-z][a-z0-9._-]{2,127}$`，禁止 `..` 与 `/`
- `version` 可解析为 SemVer（缺段补 0）；schema=2 不可解析为 ERROR，
  旧清单（无 `schema`）只发 legacy 警告
- `requiresApi` / `apiVersion` / `minHostApi` / `maxHostApi` 为非负整数，
  且有效下限 `max(requiresApi, apiVersion, minHostApi)` 不大于 `maxHostApi`
- `sha256`（顶层或 `artifact.sha256`）为 64 位十六进制；可下载清单必填
- `provides` / `capabilities` 符合 capability 命名格式；插件不得声明
  宿主保留的 `hita.host.*`
- `dependencies`：`id` 与 `capability` 必须二选一（否则 `INVALID_MANIFEST`）；
  版本范围须符合 2.8 语法；自依赖报 `CYCLE`；同一 selector 约束冲突报错；
  依赖索引中 type=apk 的目标报 `UNSUPPORTED_TYPE`（单文件校验无索引时跳过）
- `conflicts`：selector 同样二选一，且不允许指向 `hita.host.*`

输出格式：`ERROR/WARN [错误码] 路径: 说明`。**有 ERROR 时退出码 1，否则 0。**

## resolve.py

```bash
python3 tools/plugin-manifest/resolve.py market/index.json com.stupidtree.hita.ui.ai
python3 tools/plugin-manifest/resolve.py market/index.json <id> \
  --host-api 15 --version '^1.0.0' --install-optional [--json]
```

- 候选集 = 索引 `plugins` + `uiPlugins` 合并，条目的 `versions[]` 展开为多候选；
  旧格式条目把 `capabilities` 读作 `provides`、`dependencies` 缺省为 `[]`
- 从目标出发递归展开依赖：id 依赖按范围选最高兼容版；capability 依赖在
  `provides` 中找提供者（版本最高优先，同版本按 id 字典序）；
  `hita.host.*` 由宿主满足，不产生节点
- 宿主过滤：`requiresApi > --host-api` 报 `HOST_API_TOO_LOW`，
  `maxHostApi < --host-api` 报 `HOST_API_TOO_HIGH`
- 环检测（只看 required 边）报 `CYCLE` 并打印环路径；最终选择集上的
  `conflicts` / `replaces` 冲突报 `CONFLICT`
- optional 依赖默认不纳入（记 `OPTIONAL_SKIPPED` 警告）；加
  `--install-optional` 后尝试纳入，失败仍只警告
- 输出：拓扑安装顺序（提供者在前），逐行 `序号. id@version (root/required/optional)`，
  附 warnings / errors；**失败退出码 1**。`--json` 输出机器可读结果

与设计稿完整解析器的差异（dry-run 简化）：不做回溯搜索（已选版本与后续
约束冲突时直接报 `NO_SATISFYING_VERSION`）；不处理已安装记录；
`yanked` 条目不进入候选集。

## 测试

在仓库根目录执行：

```bash
python3 -m unittest discover -s tools/plugin-manifest/tests
```

桌面 JAR 的内嵌清单使用 `python3 tools/plugin-manifest/validate.py --desktop-jar plugin.json`，不会改变默认的 Android 索引或清单校验。
