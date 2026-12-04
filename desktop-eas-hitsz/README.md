# 深圳教务桌面端插件（`:desktop-eas-hitsz`）

基于 `:desktop-api` `DESKTOP_API_VERSION = 2` 构建的纯 JVM 桌面 `.jar` 插件，提供哈尔滨工业大学（深圳）教务登录会话管理、学期选择、课表预览与一键导入宿主桌面课表能力。

## 特性

- **纯 JVM 零额外运行时依赖**：仅使用 JDK 17 标准库 `java.net.http.HttpClient` 与宿主暴露的 `:desktop-api`、`:core-api`、Gson 及 Compose Desktop 运行时（全部为 `compileOnly`，插件 JAR 绝不打包宿主类或 Compose 运行时）。
- **系统浏览器 + Cookie 会话同步**：支持一键在系统默认浏览器打开深圳教务 / 统一身份认证（直连 `jw.hitsz.edu.cn` 与校外代理 `jw-hitsz-edu-cn.hitsz.edu.cn`），严格校验并清洗 Cookie（拦截 CRLF 注入与控制字符）。
- **可选内嵌登录（macOS）**：默认包不变。见 [构建方式、会话隔离与平台回退](native/macos/README.md)。
- **本地隔离凭据存储**：仅持久化至宿主分配的插件专属目录 `ctx.filesDir()/eas-session.json`，并收敛为仅当前用户可读写权限；支持一键「退出并清除凭据」。
- **课表预览与幂等导入**：支持拉取学期列表、查看课程摘要与时间跨度，通过宿主 `DesktopTimetableImporter` 以「增量合并（UPSERT）」或「替换本学期」写入宿主 `TimetableStore` 并即时刷新「课表」与「今日日程」。

## 构建与计算 SHA-256

在仓库根目录使用 JDK 17 执行：

```bash
./gradlew :desktop-eas-hitsz:test :desktop-eas-hitsz:jar
```

产物位于 `desktop-eas-hitsz/build/libs/desktop-eas-hitsz.jar`。计算校验和与体积：

```bash
# Linux / macOS
sha256sum desktop-eas-hitsz/build/libs/desktop-eas-hitsz.jar
stat -c%s desktop-eas-hitsz/build/libs/desktop-eas-hitsz.jar

# Windows PowerShell
Get-FileHash desktop-eas-hitsz\build\libs\desktop-eas-hitsz.jar -Algorithm SHA256
(Get-Item desktop-eas-hitsz\build\libs\desktop-eas-hitsz.jar).Length
```

发布到 `oh-my-hita/registry` 时，可参考 [`registry-manifest.sample.json`](registry-manifest.sample.json) 填入实际发布 URL、64 位小写 SHA-256 与字节大小，提交为 `manifests/desktop/com.stupidtree.hita.desktop.eas.hitsz.json`。
