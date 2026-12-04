# 校园服务（桌面插件 API v2）

在桌面宿主的「插件」页安装构建产物 `desktop-campus.jar`，打开「校园服务」：

- **空教室**：在连接设置填入已获授权的深圳教务应用会话，读取教学楼，选星期和连续节次查询。教务接口按两节合并上报，同一结果覆盖区间内所有节次才显示，缺失状态不视为空闲。
- **图书馆**：手动刷新大学城图书馆智慧墙。直连不可用时，可选已有访问权限的 aTrust 门户。页面只显示服务端返回的全馆在馆/到馆和占用/可用统计，不从汇总数据估算各层人数。
- **静音舱**：使用所选图书馆门户的有效会话。按日期显示空闲时段（剔除明确不可用区间），不读个人预约，也不创建、取消预约。

会话输入经过遮挡且不记入文件、日志或诊断；离开面板后失效。连接设置不会帮用户获取或刷新凭据。失败时可重试；原查询有结果时保留带时间的内存快照。只请求固定 HTTPS 站点，不转发会话到重定向目标。

```bash
./gradlew :desktop-campus:test :desktop-campus:jar
./gradlew :desktop-api:test :desktop-host:test :desktop-app:test :desktop-app:smokePlugins
python3 -B scripts/verify_no_pii.py --staged
```

测试只使用合成数据。JAR 不包含 Android 模块、宿主 API、Gson 或 Compose 运行时。
