# Android 插件容器与分类通知

## 可选的宿主容器元数据

插件 `plugin.json` 可增加 `container`（默认页）和 `containerPages`（以宿主传入的 `pageId`、`section` 或 `target` 检索页面）。
整合包也可以在对应插件的 `tabs[]` 项加 `container`。每个字段分别回退：页面 → 匹配的整合包 tab → 插件默认 → 原宿主行为。宿主现有调用方显式传入的 `title` 仍最高优先。

```json
{
  "container": { "title": "校园服务", "back": "default", "transition": "fade" },
  "containerPages": {
    "reservation": { "title": "预约", "back": "confirm", "transition": "slide" }
  }
}
```

- `back`：`default`（旧逻辑），`confirm`（工具栏或系统返回时确认），`home`（返回应用主界面）。插件主动调用 `host.close()` 不拦截。
- `transition`：`default`（旧逻辑），`none`（不增加容器动画），`fade` 或 `slide`。这些是宿主内容动画，不自定义 Android 系统的窗口或返回手势。
- 陌生值与字段类型错误按未设置处理；没有新字段的插件仍沿用原行为，不需更新二进制。

## 分类通知

课程和成绩沿用既有的 `course_reminder`、`score_reminder`，保留 Android 已保存的渠道设置。待办截止使用 `todo_deadline`；宿主已把受支持的待办插件 owner（包括 `com.stupidtree.hita.plugin.todo`）提交给既有 ReminderService 的任务按此路由。其他插件的通用通知仍在原渠道。本变更不把「计划日期」自动当作待办截止，也不会新增或开启提醒任务。

系统设置中针对各渠道分别修改声音与震动。在 Android 8.0 前则由宿主保存同等偏好。
