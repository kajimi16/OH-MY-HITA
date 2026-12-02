# 本地联调、运行时插件调试与内置插件边界说明

本文收纳从根 `README.md` 归位过来的底层联调脚本、运行时插件机制细节与 Android 平台硬边界，供插件作者与核心贡献者查阅。

---

## 一、运行时插件（T1）装载流程

`kernel` 的 `PluginLoader` 支持从 dex 装载**纯逻辑插件**；宿主同时提供 Compose 容器，可将独立 APK 作为**界面插件**装载（不声明四大组件、不携带资源表）。

### 1. 逻辑插件（dex）
1. `PluginInstaller` 读取索引（构建期 `-PpluginIndexUrl`，为空时读 `filesDir/market/index.json`）；
2. 下载 → 校验 `sha256` → 复制到 `filesDir/runtime-plugins/<id>/plugin.dex`；
3. `DexClassLoader` 装载 `entryClass` → `PluginHost.install(ctx)`；
4. 应用启动时 `restore()` 自动恢复上次安装的插件。

示例逻辑插件位于 `:sample-plugin`：
```bash
./gradlew :sample-plugin:buildPluginDex   # -> sample-plugin/build/plugin-dex/classes.dex
```

### 2. 界面插件（UI APK）
1. 索引的 `uiPlugins` 提供 APK 地址与 `sha256`；
2. 校验后写入 `filesDir/ui-plugins/<id>/plugin.apk`，保留 `plugin.json` 元数据；
3. 打开功能时 `RuntimeUiService` 按 `capabilities` 路由到 `PluginUiActivity`，在宿主 Compose 容器里渲染；插件停用或文件损坏时自动回退内置页面。

> 界面插件正式环境只能通过市场索引 `uiPlugins` 安装/更新，客户端不提供本地选 APK 入口；本地开发请使用下方 debug 广播通道。

### 3. 索引格式与版本聚合
线上索引由 `oh-my-hita/registry` 维护（`market` 分支保留为可替换源）：
```json
{
  "plugins": [
    {
      "id": "com.example.hello",
      "name": "示例逻辑插件",
      "version": "0.1.0",
      "apiVersion": 2,
      "url": "plugin.dex",
      "sha256": "...",
      "entryClass": "com.example.hello.HelloPlugin"
    }
  ],
  "uiPlugins": [
    {
      "id": "com.stupidtree.hita.ui.resource",
      "name": "课程资源",
      "version": "0.4.8",
      "url": "https://ani2-ext.kajimi.cc/hita/market/course-resource-0.4.8.apk",
      "sha256": "...",
      "description": "...",
      "minHostApi": 3
    }
  ]
}
```
整合包与插件均可声明 `family` 和 `versions`：同 `family` 的整合包在市场/首启聚合为一张卡片并通过版本选择器切换；`versions` 里的 `apiVersion`、`entryClass` 缺省时沿用顶层字段。

---

## 二、快速本地联调与截图对比

* **一键调试入口**：
  ```bash
  ./scripts/dev.sh status|reset|open|install-ui|install-dex|uninstall-dex|enable-dex|logs
  ```
* **安装本地 UI 插件（debug 包）**：
  ```bash
  ./scripts/dev-install-ui-plugin.sh /path/to/plugin-debug.apk
  ```
  通过 `adb push` → `run-as` 落盘 → 广播安装 → 冷启动，单次约 3–5 秒，跳过市场下载。
* **直接打开指定 UI 插件页**：
  ```bash
  ./scripts/dev-open-ui-plugin.sh com.stupidtree.hita.ui.resource CS
  ```
* **离线/Mock 覆盖参数（严禁提交本机地址入库）**：
  ```bash
  ./gradlew :app:assembleDebug \
    -PhoaBaseUrl=http://10.0.2.2:18001 \
    -PpluginIndexUrl=http://10.0.2.2:8000/index.json
  ```
* **UI 像素差异对比脚本**：
  ```bash
  ./scripts/visual_diff.py builtin.png plugin.png --out diff.png \
    --crop-top 130 --crop-bottom 130 --tolerance 10
  ```
  输出差异像素数、比例、差异包围盒与热力图。

---

## 三、Provider dex 发布资产

* `./gradlew :packageProviderDex` 产出 `build/provider-dex/plugin-{campus,todo}.dex` 与 `plugin-{campus,todo}.json`；两者共用 registry release，清单资产按插件名区分。
* 5 个 core 仓库的 release 同时上传 `<name>.dex` 与 `plugin.json`（清单 schema v2）。
* registry 的 dex 条目由 `scripts/verify_registry.py`（位于 registry 仓）校验；支持 `--online --refresh` 从 release 清单回写 v2 字段。

---

## 四、空壳装配与内置插件卸载边界

* 当前发行版默认空壳，`app/src/main/assets/plugins.json` 中 `enabled` 与 `plugins` 均为空数组，所有官方业务能力由市场运行时插件提供。
* 若在本地开发构建中通过 `plugins.json` 启用构建期内置插件，卸载与清数据遵循以下 Android 硬边界：
  1. **卸载**：`PluginHost.uninstall(id)` 热撤销服务 / tab / 导航项 / 同步表，并用 `PackageManager` 禁用其组件，持久化禁用标记；但代码仍在同一个 APK 内，**不会减小安装体积**。
  2. **清数据**：延迟到界面重建后执行（进程中途退出则由下次 `Application.onCreate` 的 `PluginPurge` 兜底），清理范围由插件实现 `Plugin.purgeData()`。
  3. **桌面小组件与底栏**：已放置的小组件实例需手动删除；清除应用数据会丢失禁用标记。
  4. 运行时逻辑插件（T1）不能声明 Android 四大组件、不能携带资源且与宿主同进程共享权限；需要独立进程/资源的插件须走独立 APK（T2）。
