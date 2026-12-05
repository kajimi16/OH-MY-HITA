# 可选内嵌教务登录（macOS）

**默认关闭。** 不加参数时，桌面宿主和插件不打包浏览器、WebKit 辅助程序或新增运行时依赖，Windows、Linux、macOS 都保留原系统浏览器登录和手动会话导入。没有组件、组件启动失败、用户关闭窗口或教务认证出现不支持的跳转，都不会修改已保存的会话。

如果使用 macOS 12+，维护者可在有 Xcode 命令行工具的 Mac 上构建可选版本：

```sh
./gradlew :desktop-eas-hitsz:jar -PwithMacEmbeddedEasLogin=true
```

将该 JAR 安装进宿主。面板会多出「在应用内登录深圳教务」，主动打开后可在独立窗口完成认证。回到教务页面且本次会话就绪时，窗口自动关掉，宿主使用原有客户端校验会话并加载学期及当前课表预览，不自动写入宿主课表。校验成功后才走原有会话保存路径。需要重新认证时可关闭窗口并走系统浏览器。登录窗不读取系统浏览器、不会保留 WebKit 浏览数据或缓存。身份认证域的凭据不会转交给插件；仅限目标教务域且用于该教务通道的会话。非官方域的登录跳转会被拦截。

## 取舍

JCefMaven/Compose WebView 可扩展到多系统，但要按平台提供 Chromium 本机运行时。这个方案用 macOS 自带 WKWebView，实现可选的原生辅助程序（Apple Silicon 与 Intel），不改变默认安装包，也不在运行时下载二进制。Windows/Linux 当前仍使用系统浏览器；后续可实现各平台原生适配，不要求宿主 ABI 变化。

- [Apple: 内存型 WKWebsiteDataStore](https://developer.apple.com/documentation/webkit/wkwebsitedatastore/nonpersistent())
- [JCefMaven 的平台运行时说明](https://github.com/jcefmaven/jcefmaven)

## 验证

`./gradlew :desktop-eas-hitsz:test` 不需要显示、Chromium、真实教务账号或原生辅助程序。可选的 `python3 -B desktop-eas-hitsz/native/macos/verify_fixture.py` 会使用独立测试编译和本机回环服务，验证原生窗口的两条会话路径；允许回环的测试模式不会打包。不要使用真实账号、浏览器会话或校园数据生成测试截图。
