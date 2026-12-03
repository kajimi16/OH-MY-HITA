# 专注番茄钟（桌面插件示例）

默认 25 分钟专注、5 分钟短休息、共 4 轮；最后一轮不加休息。
倒计时使用 JVM 单调时钟，两阶段自动切换；结束时默认响终端铃，
不写个人数据，也不启动后台服务。

## 打包和运行

在仓库根目录使用 JDK 17：

```sh
./gradlew :desktop-focus-timer:test :desktop-focus-timer:jar
java -jar desktop-focus-timer/build/libs/desktop-focus-timer.jar --help
java -jar desktop-focus-timer/build/libs/desktop-focus-timer.jar --focus 25 --break 5 --cycles 4
```

`--focus` 支持 1–180 分钟，`--break` 支持 0–120 分钟，`--cycles` 支持 1–12。
`--break 0` 可跳过休息，`--no-bell` 关闭终端铃；用 Ctrl+C 结束。
独立 CLI 只需要 Java 17，直接运行同一个 JAR，不用安装 Kotlin 或 Android SDK。

## 装进 OH-MY-HITA 桌面宿主

在「插件」页安装 `desktop-focus-timer.jar`，可见「专注番茄钟」和它的导航贡献项。
桌面 API v1 的导航项只提供元数据，不是可点击的计时面板；需要直接计时时请使用上述命令。
宿主或其他插件可以通过 `ServiceKey<Function<String, String>>("hita.desktop.focus.control")`
调用 `start`、`pause`、`resume`、`reset`、`status`，专注会话仅存在于内存中。
安装不会自动启动计时；卸载由宿主撤销服务和导航项。

使用隔离数据目录重走安装、UI 截图和卸载：

```sh
./gradlew :desktop-app:smokeFocusTimer
```

截图在 `desktop-app/build/smoke/focus-timer-installed.png` 和
`focus-timer-uninstalled.png`；日志中的 `SMOKE_INSTALL`、`services=1`、
`nav=1` 和 `SMOKE_OK` 可用于确认加载及卸载。无显示的 Linux 上按
[桌面插件教程](../docs/desktop-first-plugin.md)用 Xvfb 执行。
