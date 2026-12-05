# 深圳教务独立登录窗（可选）

默认插件 JAR 不包含内嵌登录组件，也不安装或下载浏览器引擎。
系统浏览器 + 手动导入路径始终可用。内嵌登录只在用户主动点击后启动，
不复用系统浏览器或其它应用的会话。

| 平台 | 构建选项（在对应系统运行） | 运行依赖 |
| --- | --- | --- |
| Linux | `./gradlew :desktop-eas-hitsz:jar -PwithLinuxEmbeddedEasLogin=true` | GTK 3、WebKitGTK 4.1、系统 Python 3 与 GObject introspection（Debian/Ubuntu：`python3-gi gir1.2-gtk-3.0 gir1.2-webkit2-4.1`），可用桌面会话 |
| Windows（x64 / ARM64） | `gradlew.bat :desktop-eas-hitsz:jar -PwithWinEmbeddedEasLogin=true`，需 .NET 8 SDK | Microsoft Edge WebView2 Evergreen Runtime、同架构的 .NET 8 Desktop Runtime |
| macOS | `./gradlew :desktop-eas-hitsz:jar -PwithMacEmbeddedEasLogin=true`，需 Xcode 工具 | macOS 12+ 系统 WebKit |

安装 `desktop-eas-hitsz/build/libs/desktop-eas-hitsz.jar` 后，在深圳教务面板点击「在应用内登录深圳教务」。
仅允许模式对应的教务站、统一认证与 aTrust 的 HTTPS 导航。认证结束后，
只在成功打开教务页面时向插件的匿名管道交回本次同步所需的字段。
Windows 使用 WebView2 InPrivate 和本次进程专用的临时目录，Linux 使用 WebKitGTK 内存配置；
退出、取消或超时后清理临时文件。若依赖缺失、页面无法完成认证或取消，
可直接使用同一页面的系统浏览器按钮，不会自动打开其它窗口。

## 提交前验证

- `./gradlew :hitsz-eas-protocol:test :desktop-eas-hitsz:test :desktop-app:test`
- `python -B desktop-eas-hitsz/native/linux/test_url_policy.py`
- 分别构建默认和平台可选 JAR，默认 JAR 无 `native/` 资源，平台版仅包含对应 helper。
- Linux/Windows：在实际桌面会话分别验证启动、取消、缺少运行依赖时回退；具备校内访问条件时，
  使用自己的会话验证成功回传并出现学期列表。不要记录或分享登录数据、账号或真实课表。
