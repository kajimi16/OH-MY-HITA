# 官方插件 Monorepo 迁移与增量发版方案（`oh-my-hita/official-plugins`）

> 对应社区任务 **#14**，结合 [`2026-11-28-plugin-dependency-manager.md`](plans/2026-11-28-plugin-dependency-manager.md)（0.4 / 9.4 / P4 节）与 [`2026-11-20-strong-pluginization-migration.md`](plans/2026-11-20-strong-pluginization-migration.md) 设计。  
> 所有可直接复制使用的脚手架、脚本与 GitHub Actions 模板均沉淀在 [`tools/official-plugins-scaffold/`](../tools/official-plugins-scaffold/)。

---

## 一、设计目标与边界

将原本分散在 `oh-my-hita` 组织下的 **28 个官方独立插件仓**（5 个 `*-core` dex + 23 个 `ui-*` Compose APK）收敛至单一仓库 **`oh-my-hita/official-plugins`**，同时保留三项关键约束：

1. **改哪个插件发哪个**：依靠 `detect_changed_plugins.py` 与 GitHub Actions `paths` 过滤，实现按目录增量测试、增量打包与独立 Tag（`<slug>-v<version>`）发布。
2. **统一升级清单 v2 + API 15**：所有声明 `dependencies` 的插件必须满足 `requiresApi >= 15`，旧宿主（API 14）自动拦截新版含依赖消费者、不会装出半套缺失能力。
3. **双写兼容 `oh-my-hita/registry`**：发布产物时同时写入旧版顶层字段（`url`、`sha256`、`size`、`apiVersion`、`minHostApi`）与 v2 字段（`schema: 2`、`type`、`requiresApi`、`provides`、`dependencies`、`artifact`、`versions[]`），避免老宿主误判。

---

## 二、Monorepo 标准目录规范

```text
oh-my-hita/official-plugins/
├── catalog/
│   └── plugins-manifest.json            # 28 个官方插件权属、入口类、能力与依赖总表
├── core/                                # 5 个 *-core 运行时 dex 插件
│   ├── timetable-core/
│   ├── eas-core/
│   ├── resource-core/
│   ├── theta-core/
│   └── user-core/
├── ui/                                  # 23 个 ui-* Compose APK 插件
│   ├── ui-timetable/
│   ├── ui-eas/
│   └── ...（含 ui-mudpig 等）
├── gradle/
│   ├── official-dex-plugin.gradle       # *-core d8 -> build/dist/<slug>.dex 共享约定
│   └── official-ui-plugin.gradle        # ui-* assembleRelease -> build/dist/<slug>.apk 共享约定
├── scripts/
│   ├── migrate_repos.py                 # git subtree 历史无损迁入与 v2 清单生成
│   ├── detect_changed_plugins.py        # 增量变更检测与 Actions Matrix 输出
│   └── prepare_release_entry.py         # v2 清单门禁、sha256 计算与 registry 合并
├── .github/workflows/
│   ├── ci.yml                           # PR 按插件目录增量单测 + 清单校验
│   └── release-plugins.yml              # 合入 main 按目录增量发版 + 自动向 registry 提 PR
├── settings.gradle
└── build.gradle
```

---

## 三、插件盘点与依赖映射总览

基于线上 [`oh-my-hita/registry`](https://github.com/oh-my-hita/registry) 与源码服务调用点实测盘点，完整清单见 [`plugins-manifest.json`](../tools/official-plugins-scaffold/catalog/plugins-manifest.json)：

| 分组 | 数量 | 目录前缀 | 产物与共享约定 | 说明 |
|---|---:|---|---|---|
| **Core 服务插件（dex）** | 5 | `core/*-core` | `build/dist/<slug>.dex`（`official-dex-plugin.gradle`） | `timetable` / `eas` / `resource` / `theta` / `user`，只声明 `provides: ["hita.core.<name>"]`，`dependencies: []` |
| **有服务依赖 UI 插件** | 15 | `ui/ui-*` | `build/dist/<slug>.apk`（`official-ui-plugin.gradle`） | `ui-timetable`/`ui-eas`/`ui-score`/`ui-ai` 等，分别声明对 `hita.core.*` 的 required 或 optional `dependencies`（`requiresApi: 15`） |
| **独立功能 UI 插件** | 8 | `ui/ui-*` | `build/dist/<slug>.apk`（`official-ui-plugin.gradle`） | `ui-announcement` / `ui-appearance` / `ui-homework` / `ui-links` / `ui-mudpig` / `ui-news` / `ui-notice` / `ui-update` |

> 注：`com.stupidtree.hita.plugin.campus` / `ui-campus` / `todo` 目前仍归主仓实验模块（见 Issue #15、#16、#17），未并入首批 `official-plugins` 迁移列表。

---

## 四、落地迁移四步操作指南

### 1. 初始化空仓与基础脚手架
在 `oh-my-hita/official-plugins` 仓库建立初始结构：
- 将 `tools/official-plugins-scaffold/` 中的 `catalog/`、`gradle/`、`scripts/`、`.github/workflows/`（来自 `templates/workflows/`）与 `settings.gradle.template`（重命名为 `settings.gradle`）复制到新仓根目录并提交初始 commit。

### 2. 无损保留提交历史迁入 28 个旧仓
```bash
# 先预览全部 28 条 git subtree 命令，确认分支（main / master）与目录映射
python scripts/migrate_repos.py --dry-run

# 分批或全量执行历史迁入，并生成升级后的 v2 + API 15 plugin.json
python scripts/migrate_repos.py --only timetable-core,eas-core --execute --write-v2-manifests
```
每个子模块的 `build.gradle` 按类型保留 `compileOnly` 宿主契约并在末尾追加：
- `*-core`：`apply from: rootProject.file('gradle/official-dex-plugin.gradle')`
- `ui-*`：`apply from: rootProject.file('gradle/official-ui-plugin.gradle')`

### 3. 配置跨仓同步 Token 与自动化检验
- 在 `oh-my-hita/official-plugins` 仓库 Secrets 中添加具备 `oh-my-hita/registry` 读写及 Pull Request 权限的 Fine-grained PAT，命名为 `REGISTRY_PUSH_TOKEN`。
- 合入 `main` 后，`release-plugins.yml` 会自动执行：
  1. `detect_changed_plugins.py` 计算受影响插件 Matrix（仅修改某个 `ui-score/` 时只打包 `ui-score`；修改共享 `.gradle` 时仅联动同类型模块）；
  2. `prepare_release_entry.py --verify-only` 检查第 9.4 节门禁（有依赖必须 `requiresApi >= 15`，`ui` 必须含 `composeVersion`）；
  3. 计算真实 `sha256` / `size`，发布 `<slug>-v<version>` GitHub Release；
  4. 调用 `merge_into_registry_index` 更新 `oh-my-hita/registry/registry/index.json`（保留历史 `versions[]`）并自动开启 PR。

### 4. 灰度验收与旧仓只读归档
确认新版客户端（API 15）正常拉取并解析新 Release 后，输出归档命令将分散旧仓标为只读 Archive：
```bash
python scripts/migrate_repos.py --print-archive-commands
```
