# 独立桌面插件 v2 模板

把本目录完整复制到自己的空仓库（包含隐藏文件），修改包名、插件 ID、清单版本和入口类。无需宿主源码或 Android SDK。

需要 JDK 17 和 Gradle 8.7。正式 SDK 发布后，运行 `gradle test jar`；如果你有主仓生成的 Maven 暂存目录，运行：

```sh
gradle test jar -PhitaSdkRepository=/absolute/path/to/maven
```

`build/libs/` 中的 JAR 可以通过 OH-MY-HITA 桌面端「插件 → 安装本地 JAR」加载。示例通过 v2 契约注册 Compose 面板和日程条目；卸载时由宿主自动清理。

`desktop-api`、`core-api` 和 Compose 由宿主提供，务必保持 `compileOnly`，不要用 fat JAR 将其打包进插件。CI 在 PR 上仅构建；推送 `v*` 版本标签时创建 GitHub Release 并附上 JAR，不自动上架。发布产物后按 [桌面插件上手指南](https://github.com/kajimi16/OH-MY-HITA/blob/master/docs/desktop-first-plugin.md) 提交市场清单。
