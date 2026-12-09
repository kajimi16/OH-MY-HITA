# 仓库 Gradle 模块清单（Module Inventory）

本文档为 `OH-MY-HITA` 的权威模块清单，覆盖 `settings.gradle` 中的全部 Gradle 模块以及 Wave 1 新增的 3 个纯 JVM 共享模块（`:desktop-ui-kit`、`:desktop-plugin-kit`、`:campus-signer`），并说明各插件化、兼容壳、模板与独立 CLI 模块为何保留。

> 一致性守卫：`python scripts/verify_docs_sync.py` 会校验 `settings.gradle` 中声明的每一个模块均已在本文档登记。

---

## 1. Android 微内核与宿主

| 模块 | 类型 | 职责说明 |
| :--- | :--- | :--- |
| `:api` | Android Library | Android 插件契约（`HITA_API_VERSION = 15`，`Plugin`、`PluginContext`、`ServiceKey`、`NavEntry`、`SearchTab`、`SyncCodec`、`ThemeController` 等），公开 ABI 基线由 `api/api-abi.txt` 与 `:verifyApiAbi` 守卫。 |
| `:kernel` | Android Library | Android 微内核（`PluginHost`、`PluginLoader`、`DexClassLoader` 装载、依赖波次激活、逆序回滚栈），支持 JVM 单测。 |
| `:app` | Android Application | Android 宿主应用（`PluginCatalog`、市场对账器 `CompositionResolver` / `CompositionReconciler`、ReAct Agent、UI 宿主页与多整合包预设调度）；支持 `-PhitaSlimHost=true` 构建空壳包。 |

---

## 2. Android 共享模型与能力层

| 模块 | 类型 | 职责说明 |
| :--- | :--- | :--- |
| `:model` | Android Library | 跨插件 DTO 与 Room 实体模型，向上汇总并暴露 `:core-domain` 纯 JVM 模型。 |
| `:component` | Android Library | Android 基础网络封装、LiveData/Trigger 工具、ICS 导入工具、课程代码与学期名格式化等通用组件。 |
| `:style` | Android Library | 共享 Android 旧版 UI 控件、主题资源、Markwon 更新日志渲染与滑轮选择器等基础样式库；供 `:app` 及 `:plugin-user`、`:theta`、`:legacy-hitalite` 等模块复用，**有意保留**以维持多套内置主题与兼容壳一致渲染。 |
| `:user` | Android Library | Android 侧用户资料与登录会话基础能力。 |
| `:sync` | Android Library | Android 云同步数据表编码与同步基础设施。 |

---

## 3. Android 内置业务插件与兼容外壳

| 模块 | 类型 | 职责与保留原因 |
| :--- | :--- | :--- |
| `:plugin-hita` | Android Library | 课表、今日时间轴与小组件插件。默认兼容包仅 `runtimeOnly` 引入以支持 `hita-l-1.5.3` / `hita-cute-1.6.0` 回退与旧小组件；`-PhitaSlimHost=true` 空壳模式排除。 |
| `:plugin-eas` | Android Library | 深圳教务核心插件模块（通过 `:api` 服务向宿主提供课表导入、成绩、考试、空教室与选课能力，不直接耦合 `:app`）。 |
| `:plugin-resource` | Android Library | 课程资料（HOA / 公开目录）插件。默认兼容包仅 `runtimeOnly`；`-PhitaSlimHost=true` 空壳模式排除，运行时可从市场动态安装。 |
| `:plugin-user` | Android Library | Android 个人主页与账号资料编辑插件。接入 `gradle/runtime-plugin-dex.gradle`，既可作为独立插件模块校验编译，也可打包为运行时 dex 供市场分发；**有意保留**用于模块化边界与独立插件发布。 |
| `:plugin-todo` | Android Library | 待办聚合逻辑插件（支持打包为独立 runtime dex，由 `:packageProviderDex` 汇总输出）。 |
| `:plugin-campus` | Android Library | 校园服务逻辑插件（空教室/图书馆智慧墙/静音舱数据契约实现，支持打包为 runtime dex）。 |
| `:plugin-todo-ui` | Android Application | 待办 Compose 运行时 UI 插件模块（仅 `compileOnly project(':api')` 与 Compose，产出独立 UI APK）。 |
| `:plugin-campus-ui` | Android Application | 校园服务 Compose 运行时 UI 插件模块（仅 `compileOnly project(':api')` 与 Compose，产出独立 UI APK）。 |
| `:theta` | Android Library | 社区（θ）功能插件模块，实现 `:api` 社区契约与独立 UI；**有意保留**在独立模块中并受 `:verifyPluginBoundary` 守卫，不回流并入 `:app`。 |
| `:legacy-hitalite` | Android Library | `hita-lite-2.0` 整合包对应的 HITA_Lite 经典 XML/ViewBinding 界面实现；被 Android 宿主直接映射使用（非可剥离 `runtimeOnly` 依赖），**有意保留**以保障 Lite 整合包完整体验。 |
| `:replica-cakeni` | Android Library | `hita-replica-cakeni` 整合包对应的晴课表（Cakeni）Compose UI 复刻模块；被 Android 宿主直接映射使用，**有意保留**以保障晴课表整合包体验。 |

---

## 4. 插件开发模板（Templates & Samples）

以下模块均为**有意保留**的插件模板与回归夹具，严禁当作无用代码清理：

| 模块 | 类型 | 职责与保留原因 |
| :--- | :--- | :--- |
| `:sample-plugin` | Android Library | Android T1 运行时 dex 逻辑插件模板（仅 `compileOnly project(':api')`），提供 `:sample-plugin:publishToMarket` 生成 `market/hello.dex`。 |
| `:plugin-ui-sample` | Android Application | Android 运行时 Compose UI 插件模板（`compileOnly project(':api')` + `compileOnly` Compose 运行时），演示无宿主耦合的界面插件构建。 |
| `:plugin-apk-sample` | Android Application | Android T2 独立 APK 插件模板，演示通过 `com.stupidtree.hita.action.PLUGIN_APK` Intent 协议与 `<meta-data>` 被宿主发现和启动。 |
| `:sample-desktop-plugin` | Kotlin/JVM | 桌面端 Compose JAR 插件模板（`compileOnly project(':desktop-api')`）；直接服务于 `:desktop-app:smokePlugins`、`:desktop-app:smokePluginPanel` 与 `:desktop-app:smokeTodayAgenda` 回归测试。 |

---

## 5. 纯 JVM 核心、协议、签名与桌面宿主层

本组模块完全不依赖 Android SDK，支撑跨端领域共享与 Compose Desktop 桌面端（`DESKTOP_API_VERSION = 3`，向下兼容 v1/v2 插件）：

| 模块 | 类型 | 职责说明 |
| :--- | :--- | :--- |
| `:plugin-resolver` | Kotlin/JVM | 清单 v2 解析器、SemVer 版本范围约束（`^ ~ >= <= = * \|\|`）、`provides`/`requires` 拓扑依赖图与冲突检测，Android 宿主与桌面宿主共用。 |
| `:core-domain` | Kotlin/JVM | 跨端纯 JVM 领域模型（课表、课程、日程、学期等），被 `:model` 与桌面端共用。 |
| `:core-api` | Kotlin/JVM | 跨端纯 JVM 基础契约（`ServiceKey`、`SyncCodec`、`Hook`、`PluginTool`、`ThemeController` 等）及 Maven SDK 发布产物之一。 |
| `:hitsz-eas-protocol` | Kotlin/JVM | 深圳教务（HITSZ EAS）纯 JVM HTTP 协议与共享 WireFormat（移动教务 Bearer 登录 + Web 教务 Cookie 解析），被桌面账号中心与教务插件共用。 |
| `:campus-signer` | Kotlin/JVM *(Wave 1 新增)* | 从校园服务中抽离的纯 JVM 请求签名器（如图书馆智慧墙、静音舱接口签名），供 Android 与桌面端共享单一签名实现，消除双端重复代码。 |
| `:desktop-api` | Kotlin/JVM | 桌面端 JAR 插件契约（`DESKTOP_API_VERSION = 3`，向下兼容 v1/v2 插件；`DesktopPlugin`、`DesktopPanelRegistry`、`DesktopAgendaRegistry`、`DesktopSharedSessionStore`、`DesktopWebLoginService` 等）。 |
| `:desktop-ui-kit` | Kotlin/JVM *(Wave 1 新增)* | 宿主提供的桌面端共享 UI 组件与设计令牌包（`DESKTOP_API_VERSION = 3`），供 13 个官方桌面插件复用，替代各插件内重复拷贝的 `*UiKit.kt` 样板代码。 |
| `:desktop-plugin-kit` | Kotlin/JVM *(Wave 1 新增)* | 宿主提供的桌面端共享插件基础设施包（`DESKTOP_API_VERSION = 3`），收敛 HTTP 客户端策略、会话/Cookie 净化、安全存储与公共错误映射，避免各插件重复造轮子。 |
| `:desktop-host` | Kotlin/JVM | 桌面 JAR 插件微内核宿主（`DesktopPluginHost`、`JarPluginLoader`、版本兼容性检查、服务/面板/日程注册与卸载回滚）。 |
| `:desktop-data` | Kotlin/JVM | 桌面端 SQLite 持久化、ICS 导入导出与 `DesktopConfigStore` 配置存储。 |
| `:desktop-app` | Compose Desktop | Compose Desktop 桌面端宿主应用（JDK 17），提供课表工作台、今日日程、内置校园账号中心、插件市场与原生打包（`.deb` / `.AppImage` / `.msi` / `.zip` / `.dmg`）。 |

---

## 6. 官方桌面插件与独立 CLI 模块

### 6.1 13 个官方桌面插件

所有官方桌面插件均只依赖 `:desktop-api`、`:core-api` 及宿主提供的 `:desktop-ui-kit` / `:desktop-plugin-kit`（由 `:verifyDesktopPluginBoundary` 强制守卫），绝不引入 Android SDK 或将宿主/Compose 运行时打入插件 JAR：

| 模块 | 功能定位 |
| :--- | :--- |
| `:desktop-affairs` | 学工系统（`xuegong.hitsz.edu.cn`）、深圳一站式服务大厅（`i.hitsz.edu.cn`）与校本部网上办事大厅（`fuwu.hit.edu.cn`）待办/申请/消息聚合。 |
| `:desktop-ai` | 桌面端 AI 助手工作台（OpenAI 兼容对话、课程/校园上下文采集与密钥脱敏）。 |
| `:desktop-campus` | 校园服务插件：深圳教务单节空教室占用与借用详情（Web EAS）、大学城图书馆智慧墙与静音舱空闲时段查询。 |
| `:desktop-campus-net` | 深澜校园网在线状态（JSONP）与 `8800` 自助服务台设备管理/下线插件。 |
| `:desktop-career` | 哈工大（深圳）就业网宣讲会/招聘/通知与校区官网学术讲座浏览插件。 |
| `:desktop-eas-advanced` | 深圳教务进阶与实验中心（LIMS）插件：考场、培养方案与学分核对、校历、课程库/全校任务/抽签、个人日程与实验课表。 |
| `:desktop-eas-hitsz` | 深圳教务基础插件：移动/Web 教务课表同步、学期切换与内嵌浏览器弹窗登录辅助。 |
| `:desktop-hiagent` | 哈工大智能体开发平台（`agent.hit.edu.cn` / HiAgent）广场与校内大模型网关对话插件。 |
| `:desktop-homework` | 作业与学习资料聚合插件：对接 `grader.hitsz.edu.cn`（含 CAS 直连）与 `geniusta.hitsz.edu.cn`（作业、文档阅读器、附件下载与报告提交）。 |
| `:desktop-portal` | 深圳综合信息门户（`dxcdp.hitsz.edu.cn`）：校园卡余额/流水、官方资讯、图书借阅、我的申请、校内应用与羽毛球场地预约。 |
| `:desktop-resources` | 教师主页检索（`homepage.hit.edu.cn`）、深圳雨课堂 Pro 课程检索与哈工大正版软件（`zb.hit.edu.cn`）目录浏览。 |
| `:desktop-score` | 深圳教务成绩查询、分项成绩明细与 GPA / 学分绩分析导出插件。 |
| `:desktop-utsz-life` | 大学城生活服务插件：一卡通余额/消费流水/月度统计/宿舍水电查询（`yktdt.utsz.edu.cn`）与大学城体育中心场馆预约查询（`yktwtt.utsz.edu.cn`）。 |

### 6.2 独立 CLI 与实用示范插件

| 模块 | 类型 | 职责与保留原因 |
| :--- | :--- | :--- |
| `:desktop-focus-timer` | Java 17 + Kotlin/JVM | **双模式模块（有意保留）**：既是零额外运行时依赖的独立 Java 17 命令行番茄钟（`java -jar desktop-focus-timer.jar --focus 25 --break 5 --cycles 4`），同时内置 `DesktopFocusTimerPlugin` 适配 `:desktop-api` 供桌面宿主安装与 `:desktop-app:smokeFocusTimer` 回归验证。 |

---

## 7. 常用验证命令

```bash
# 全量桌面端单测与 boundary 校验
./gradlew :testAllDesktop :verifyDesktopPluginBoundary

# 全量 Android 与市场/ABI 门禁
./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi

# 文档与模块清单同步校验
python scripts/verify_docs_sync.py
```
