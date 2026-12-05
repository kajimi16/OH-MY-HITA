# 深圳教务协议（纯 JVM）

- `src/main/kotlin` 是 Android API 23 可用的线协议：识别会话失效、解出学期与课程行、统一周次表达。Android 教务插件把这些源码编入自身 DEX，继续使用既有认证、重登、课表矩阵及旧数据模型，不从桌面宿主加载任何类。
- `src/desktop/kotlin` 是 JDK 17 客户端与映射层：通过用户已认证的会话验证状态、拉学期和学期/周课表，并生成 `TimetableSnapshotDto`、`SubjectDto` 和 `EventDto`。桌面插件只把这个模块本身的类装入 JAR，仍由宿主提供 Gson、Compose 与公开契约。
- 从不需要在仓库保留真实账号或会话。用 `./gradlew :hitsz-eas-protocol:test :desktop-eas-hitsz:test` 跑合成响应和回环测试；Android 兼容测试跑 `./gradlew :plugin-eas:testDebugUnitTest :plugin-eas:buildRuntimeDex :verifyApiAbi :verifyPluginBoundary`。
