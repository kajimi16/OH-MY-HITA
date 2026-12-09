# API 清单

## 范围说明

- 本文档整理了 OH-MY-HITA 校内接口调研与桌面端纯 JVM 客户端已验证的接口摘要，覆盖移动/Web 教务（登录、课表、成绩、单节空教室、教室借用明细、考场、培养方案、学分核对、选课、LIMS 实验课表）、作业平台（Grader / GeniusTA）、图书馆智慧墙与静音舱、学工与一站式办事大厅、综合信息门户 `dxcdp`、大学城一卡通与体育中心、深澜校园网、就业讲座、教师/雨课堂/正版软件资源以及 HiAgent 智能体平台。
- 所有端点路径、参数与响应规则均对照当前抓包记录与仓库桌面端客户端源码整理；**仅作协议调研参考，严禁写入真实学号、姓名、手机号、Cookie、Bearer Token 或内网联调地址**。

## 更新记录

- 2026-12-09
  - 纠正早期对空教室接口的猜测：`/incoSpringBoot/app/kbrcbyapp/querycdzyxx` 的 `DJ1..DJ6` 仅为粗粒度两节合并布尔态（`""` 或 `"0"` 表示空闲，非 `"0"` 表示占用），当前仅作非教学周或异常时的回退接口。
  - 补充已验证的**单节逐节空教室主接口**：`/incoSpringBoot/cdkb/querycdzyleftzhou` + `/incoSpringBoot/cdkb/querycdzyrightzhou`（返回 `1..12` 单节 `排课`/`借用`/`考试`/`占用` 类型、座位数 `ZWS` 与可借标记 `SFKJ`），以及 Web EAS 教室课表与借用人明细接口 `/cdkb/querycdkbList`（`desktop-campus` PR #154 / #155）。
  - 新增桌面端各纯 JVM 客户端已验证端点摘要：Grader / GeniusTA（`desktop-homework`）、图书馆与静音舱（`desktop-campus` + `:campus-signer`）、教务进阶与 LIMS（`desktop-eas-hitsz` / `desktop-eas-advanced` / `desktop-score`）、学工与一站式（`desktop-affairs`）、综合门户 `dxcdp`（`desktop-portal`）、大学城水电与体育（`desktop-utsz-life`）、深澜校园网（`desktop-campus-net`）、就业/资源与 HiAgent（`desktop-career` / `desktop-resources` / `desktop-hiagent`）。
- 2026-03-11
  - `queryYxkc` 已确认可返回教师字段 `dgjsmc`，并且 `kcxx` 中可能包含教师 HTML 链接。
  - 空教室回退接口 `DJ6` 时间段已确认：20:45-22:30；`DJ1..DJ6` 中 `""`/`"0"` 表示空闲，非 `"0"` 表示占用。

## 总体结论

- 登录链路是后端直连，不是明显的 CAS 跳转式认证链路。
- 登录前请求使用 Authorization: Basic aW5jb246MTIzNDU=。
- 登录成功后业务请求使用 Authorization: bearer <access_token>。
- route 是初始化阶段下发的路由 cookie。
- JSESSIONID 是登录成功后下发的应用会话 cookie，并且在课表接口中会再次刷新。

## 通用请求特征

### 登录前

- Authorization: Basic aW5jb246MTIzNDU=
- _lang: cn
- rolecode: 01 或 06
- Content-Type: application/x-www-form-urlencoded

### 登录后

- Authorization: bearer <access_token>
- _lang: cn
- 常见 rolecode: 06
- Cookie 一般包含:
- route=<route id>
- JSESSIONID=<session id>
- org.springframework.web.servlet.i18n.CookieLocaleResolver.LOCALE=zh-CN

## 1. 登录

## 1.1 初始化接口

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/component/queryApplicationSetting/rsa
- 鉴权: Basic
- Content-Type: application/x-www-form-urlencoded
- 请求体: 空

### 已确认响应

```json
{"code":0,"msg":null,"msg_en":null,"content":"0"}
```

### 响应头关键点

```text
Set-Cookie: route=<route id>; Path=/
```

### 字段分析

- code
- 当前样本中为 0
- 更像初始化成功标记，不像业务数据
- content
- 当前值为字符串 "0"
- 暂时看不出明确业务含义，像一个开关位或占位值

### 如何使用

- 这是登录前第一步。
- 这个接口最重要的作用不是返回体，而是让服务端先下发 route cookie。
- 后续请求应该复用同一个 Session，保留这个 cookie。

## 1.2 获取 RSA 参数

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/c_raskey
- 鉴权: Basic
- Content-Type: application/x-www-form-urlencoded
- 请求体: 空

### 已确认响应

```json
{"CLIENT_RSA_EXPONENT":"MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDCgPLoJLt5v+gzsl5fsahkKQC87kogMR2999RdtYYfd4wpsLViwQg2lLQUWOOXPYQMypOo74wz0fY6mxRutuBcUVEUE8RifnGtkkEikrgR4q+fgqvNQCnuWCI/SOMG4aJl6W7Qu1OxHGwjHfJ1svQ7JiMhldBxSTFQqEFBeTmkCQIDAQAB","CLIENT_RSA_MODULUS":"10001"}
```

### 字段分析

- CLIENT_RSA_MODULUS
- 当前值为 10001
- 从 RSA 常识看，这更像公钥指数 65537 的十六进制表示
- CLIENT_RSA_EXPONENT
- 当前值是一大串 Base64 数据
- 从形态看更像公钥主体，而不像 exponent

### 当前判断

- 这个接口确实返回了 RSA 参数。
- 但字段名和字段值的语义疑似反了。
- 按现有抓包，登录请求体仍然是明文密码，因此暂时不能断言密码一定要先 RSA 加密。

### 如何使用

- 当前链路里建议保留这一步。
- 如果后续出现某些环境或版本必须加密密码，这个接口就是密钥来源。
- 但按你现在抓到的样本，先按明文 form 登录实现即可。

## 1.3 LDAP 登录

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/authentication/ldap
- 鉴权: Basic
- Content-Type: application/x-www-form-urlencoded

### 请求体格式

```text
username=<学号>&password=<密码>
```

### 成功响应

```json
{
  "access_token":"<token>",
  "refresh_token":"<refresh_token>",
  "data":{
    "pylx":"1",
    "lxdh":"***",
    "yhlx":"1",
    "yhxm":"***",
    "sfjxyz":false,
    "bmmc":"信息学部"
  },
  "scope":"all",
  "token_type":"bearer",
  "expires_in":7327462,
  "info":{
    "yhdm":"<学号>",
    "xm":"***",
    "roles":["01"]
  }
}
```

### 成功响应头关键点

```text
Set-Cookie: JSESSIONID=<session id>; Path=/incoSpringBoot; HttpOnly
```

### 失败响应

```json
{"code":500,"msg":"用户名或密码错误！！","msg_en":"用户名或密码错误！！","content":"用户名或密码错误！！"}
```

### 失败响应头特征

```text
token: inco
```

### 字段分析

- access_token
- 登录后的主鉴权令牌
- 后续业务请求放在 Authorization: bearer <access_token>
- refresh_token
- 说明系统有刷新机制
- 但刷新接口路径暂未确认
- token_type
- 当前样本为 bearer
- expires_in
- token 有效期秒数
- 当前值较大，说明有效期较长或服务端策略较宽松
- data
- 用户附加资料
- pylx: 培养类型
- lxdh: 联系电话
- yhlx: 用户类型
- yhxm: 用户姓名
- sfjxyz: 当前样本为 false
- bmmc: 部门名称
- info
- 登录主体信息
- yhdm: 用户代码，当前可视为学号
- xm: 姓名
- roles: 角色数组

### 如何使用

- 这是当前唯一已确认的登录接口。
- 当前样本里，用户名密码是明文 form 直接提交。
- 登录成功后应至少保存两类状态:
- access_token
- Cookie 中的 route 与 JSESSIONID
- 最稳妥的实现方式是复用同一个 HTTP Session，不要手动拼 Cookie。

### 最小登录步骤

1. 请求 /component/queryApplicationSetting/rsa
2. 请求 /c_raskey
3. 请求 /authentication/ldap
4. 保存 access_token、refresh_token 和 Session cookie

## 2. 课表

## 2.1 按天查询课表

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/kbrcbyapp/querykbrcbyday
- 鉴权: bearer
- Content-Type: application/x-www-form-urlencoded

### 请求体格式

```text
nyr=2026-03-09
```

### 响应示例

```json
{
  "code":200,
  "msg":"操作成功",
  "msg_en":"操作成功_en",
  "content":[
    {"JSJC":2,"XJ":"1 2 ","KSJC":1,"JTSJ":" - ","DJ":1},
    {"JSJC":4,"XJ":"3 4 ","KSJC":3,"JTSJ":" - ","DJ":2},
    {"JSJC":6,"XJ":"5 6 ","KSJC":5,"JTSJ":" - ","DJ":3,"kbrc":[{"JSJC":6,"KSJC":5,"JTSJ":" - ","DJ":3,"CDMC":"A309","XB":2,"KCMC":"机器学习","KCMC_EN":"Machine Learning"}]}
  ]
}
```

### 响应头关键点

```text
Set-Cookie: JSESSIONID=<new session id>; Path=/incoSpringBoot; HttpOnly
```

### 字段分析

- 顶层字段
- code: 业务状态码，成功为 200
- msg: 中文提示
- msg_en: 英文提示
- content: 当天课表节次数组
- content[] 节次字段
- KSJC: 开始节次
- JSJC: 结束节次
- DJ: 第几大节
- XJ: 小节展示文本，例如 1 2
- JTSJ: 具体时间文本，当前样本里为空白占位，说明客户端可能另有时间表映射
- kbrc[] 课程字段
- CDMC: 教室或场地名称
- XB: 节内排序或显示序号
- KCMC: 中文课程名
- KCMC_EN: 英文课程名

### 如何使用

- 适合做今日日程或指定日期课表。
- 请求体只需要一个日期参数 nyr。
- 调用成功后建议继续沿用同一个 Session，因为这个接口会刷新 JSESSIONID。

## 2.2 课表总览

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/kbrcbyapp/querykbrczong
- 鉴权: bearer
- Content-Type: application/x-www-form-urlencoded

### 请求体格式

```text
nyr=2026-03-09
```

### 响应结构

- 顶层结构仍然是 code、msg、msg_en、content
- content[] 是一段日期范围内按天展开的课表列表

### 字段分析

- XN: 学年，例如 2025-2026
- XQ: 学期编号，例如 2
- XQJ: 星期几，字符串形式，1 到 7
- RQ: 日期，格式为 YYYY-MM-DD
- kbrc[]
- 只有当天有课时才出现
- 当前已确认字段:
- XB
- KCMC
- KCMC_EN
- RQ

### 如何使用

- 适合做未来几周总览、列表视图或按天聚合课表。
- 如果你只想拿某一天的课表，用 querykbrcbyday 更直接。

## 2.3 学年学期列表

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/commapp/queryxnxqlist
- 鉴权: bearer
- Content-Type: application/x-www-form-urlencoded
- 请求体: 空

### 响应示例

```json
{
  "code":200,
  "msg":"操作成功",
  "content":[
    {
      "SFDQXQ":"1",
      "XN":"2025-2026",
      "XNXQ":"2025-20262",
      "XQ":"2",
      "XNXQMC":"2026春季",
      "XNXQMC_EN":"2026Spring"
    }
  ]
}
```

### 字段分析

- SFDQXQ
- 是否当前学期
- 1 表示当前学期
- XN
- 学年，例如 2025-2026
- XQ
- 学期编号，例如 1、2、3
- XNXQ
- 学年学期组合值
- XNXQMC
- 中文学期名称
- XNXQMC_EN
- 英文学期名称

### 如何使用

- 如果客户端支持切换学期，这个接口应作为课表模块初始化的第一条业务接口。
- 当前学期可通过 SFDQXQ=1 直接找出。

## 2.4 周次列表

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/commapp/queryzclistbyxnxq
- 鉴权: bearer
- Content-Type: application/json

### 请求体格式

```json
{"xn":"2025-2026","xq":"2"}
```

### 已确认响应

```json
{
  "code":200,
  "msg":"操作成功",
  "msg_en":"操作成功_en",
  "content":[
    {"ZCMC":"第1周","ZC":1},
    {"ZCMC":"第2周","ZC":2},
    {"ZCMC":"第3周","ZC":3}
  ]
}
```

### 响应头关键点

```text
Set-Cookie: JSESSIONID=<new session id>; Path=/incoSpringBoot; HttpOnly
```

### 字段分析

- `ZCMC`
  - 周次中文名称，例如 `第1周`
- `ZC`
  - 周次数字值，例如 `1`

### 如何使用

- 这是“按周查看课表”前的标准前置接口。
- 先通过它拿到当前学期有哪些周次，再选择具体 `zc` 去查询周课表。
- 当前样本中返回了 `1` 到 `18` 周。

## 2.5 按周课表矩阵

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/Kbcx/query
- 鉴权: bearer
- Content-Type: application/json

### 请求体格式

```json
{"xn":"2025-2026","xq":"2","zc":"1","type":"json"}
```

### 已确认请求参数

- `xn`
  - 学年，例如 `2025-2026`
- `xq`
  - 学期编号，例如 `2`
- `zc`
  - 周次，例如 `1`
- `type`
  - 当前样本固定为 `json`

### 已确认响应结构

```json
{
  "code":200,
  "msg":"操作成功",
  "msg_en":"操作成功_en",
  "content":[
    {"rqList":[{"XQMC":"星期一","XQMC_EN":"Mon","XQDM":1,"RQ":"2026-03-09"}]},
    {"jcList":[{"JSJC":2,"KSJC":1,"DJ":1,"SJ":"08:30—10:15"}]},
    {"kcxxList":[{"XQJ":1,"KCDM":"COMP2054","KBXX":"机器学习\n[A309]","KBXX_EN":"Machine Le...\n[A309]","DJ":3,"XB":2,"SYLB":null}]}
  ]
}
```

### 字段分析

- `rqList`
  - 一周日期信息列表
  - `XQMC`: 中文星期名
  - `XQMC_EN`: 英文星期名
  - `XQDM`: 星期数字，`1` 到 `7`
  - `RQ`: 日期
- `jcList`
  - 节次时间表
  - `KSJC`: 开始节次
  - `JSJC`: 结束节次
  - `DJ`: 第几大节
  - `SJ`: 该大节对应时间段
- `kcxxList`
  - 这一周的课程布点信息
  - `XQJ`: 星期几
  - `KCDM`: 课程代码
  - `KBXX`: 课程展示文本，当前样本里已包含课程名和教室
  - `KBXX_EN`: 英文展示文本
  - `DJ`: 第几大节
  - `XB`: 显示顺序值
  - `SYLB`: 当前样本为 `null`

### 如何使用

- 这是目前最完整的“周课表矩阵”接口。
- 一般先调用 `/app/commapp/queryxnxqlist` 拿学期，再调用 `/app/commapp/queryzclistbyxnxq` 拿周次，然后用这里的 `xn`、`xq`、`zc` 拉取整周课表。
- 这个接口特别适合直接渲染课表表格视图，因为日期、时间段、课程格子都一次性返回了。

## 3. 成绩查询

## 3.1 成绩列表查询

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/cjgl/xscjList?_lang=zh_CN
- 鉴权: bearer
- Content-Type: application/json

### 请求体格式

```json
{"xn":"2025-2026","xq":"1","qzqmFlag":"qm","type":"json"}
```

### 已确认请求参数

- `xn`
  - 学年，例如 `2025-2026`
- `xq`
  - 学期编号
  - 当前已见 `1`、`2`、`3`
- `qzqmFlag`
  - 成绩类型标记
  - `qm` 表示期末
  - `qz` 表示期中
- `type`
  - 当前样本固定为 `json`
  - 暂时不要省略

### 已确认请求示例

#### 2025 秋季期末

```json
{"xn":"2025-2026","xq":"1","qzqmFlag":"qm","type":"json"}
```

#### 2025 秋季期中

```json
{"xn":"2025-2026","xq":"1","qzqmFlag":"qz","type":"json"}
```

#### 2025 夏季期末

```json
{"xn":"2024-2025","xq":"3","qzqmFlag":"qm","type":"json"}
```

#### 2025 春季期末

```json
{"xn":"2024-2025","xq":"2","qzqmFlag":"qm","type":"json"}
```

### 当前规则判断

- 学校当前没有冬季学期成绩。
- 成绩查询至少按两个维度切换:
  - 学年学期
  - 期中或期末

### 响应头关键点

```text
Set-Cookie: JSESSIONID=<new session id>; Path=/incoSpringBoot; HttpOnly
Set-Cookie: org.springframework.web.servlet.i18n.CookieLocaleResolver.LOCALE=zh-CN; Path=/
```

### 响应结构

```json
{
  "code":200,
  "msg":null,
  "msg_en":null,
  "content":[
    {
      "id":"469E74611A172209E0630C18F80A34BE",
      "xnxq":"2025秋季",
      "xnxqdm":"2025-20261",
      "kcdm":"22MX44001",
      "kcmc":"劳动教育概论",
      "kcmc_en":"Introduction to Labor Education",
      "xf":0,
      "zf":"99",
      "kcxz":"必修",
      "rwh":"2025-2026-1-22MX44001-001",
      "fxcj":[],
      "globalXmList":["-2147483648"],
      "globalXmAll":"0",
      "sfpjcxcj":"0"
    }
  ]
}
```

### 字段分析

- 顶层字段
  - `code`
    - 业务状态码，当前成功为 `200`
  - `msg`
    - 当前成功样本为 `null`
  - `msg_en`
    - 当前成功样本为 `null`
  - `content`
    - 成绩记录数组
- 成绩记录核心字段
  - `id`
    - 该条成绩记录的唯一标识
  - `xnxq`
    - 学期中文名，例如 `2025秋季`
  - `xnxqdm`
    - 学期代码，例如 `2025-20261`
  - `kcdm`
    - 课程代码
  - `kcmc`
    - 中文课程名
  - `kcmc_en`
    - 英文课程名
  - `xf`
    - 学分
  - `zf`
    - 总分
    - 既可能是数值分数，例如 `85`、`92`
    - 也可能是等级制，例如 `A`、`A-`
  - `khfs`
    - 考核方式
    - 当前已见 `考试`、`考查`、`null`
  - `kcxz`
    - 课程性质，例如 `必修`
  - `kclb`
    - 课程类别
    - 当前已见 `其他`、`体育`、`美育类`、`跨专业发展课程`、`四史类课`
  - `rwh`
    - 任务号或教学任务标识
  - `fxcj`
    - 分项成绩数组，当前样本为空数组
- `fxcj[]` 分项成绩字段
  - `id`
    - 分项成绩记录 id
  - `rwh`
    - 对应教学任务号
  - `xscjb_ls_id`
    - 关联到外层成绩记录 id
  - `fxlx`
    - 分项类型代码，当前样本固定为 `0`
  - `fxdm`
    - 分项代码，例如 `01`、`02`、`03`
  - `fxmc`
    - 分项中文名，例如 `平时`、`期中`、`期末`、`作业成绩`、`实验`
  - `fxmc_en`
    - 分项英文名或拼音化英文名
  - `df`
    - 该分项得分
  - `bz`
    - 该分项比重
  - `mf`
    - 该分项满分
  - `sfqmks`
    - 当前样本为 `null`
  - `pylx`
    - 当前样本为 `null`
- 当前样本里已出现但含义未完全坐实的字段
  - `globalXmList`
  - `globalXmAll`
  - `gljb`
  - `pageNum`
  - `pageSize`
  - `ordertext`
  - `qzqmFlag`
  - `pylx`
  - `xn`
  - `xq`
  - `yhdm`
  - `yhid`
  - `khfs`
  - `kclb`
  - `ksxnxq`
  - `jsxnxq`
  - `sfpjcxcj`
  - `cxrbmdm`
  - `sfqrhccj`
  - `djcjxssql`
  - `schoolType`

### 当前已观察到的分项成绩模式

- 通识/任选课可能按 `平时 + 期中 + 期末` 组成
- 理工课程常见 `作业 + 期末考试`
- 部分课程会出现 `考试 + 作业 + 实验`
- 体育课会出现 `课堂实操 + 技术成绩 + 身体素质 + 随堂测试`
- 有些课程 `fxcj` 为空，说明接口并不保证每门课都有分项成绩

### 对 `bz` 和 `mf` 的当前判断

### 对 `bz`、`mf`、`df` 的已确认解释

- `bz`
  - 分项比重
  - 例如 `平时 20`、`期中 40`、`期末 40`
  - 又如 `作业 30`、`期末考试 70`
- `mf`
  - 该分项满分
  - 例如 `mf=100`
  - 也可能是 `mf=20`、`mf=40` 这种按分项单独记分的情况
- `df`
  - 该分项实际得分

### 如何使用

- 这是当前已确认的成绩查询主接口。
- 请求时必须带 bearer token，并建议继续复用同一个 Session。
- 当前样本显示它也会刷新 `JSESSIONID`，所以不要手工固定旧 cookie。
- 如果只做“最近一个学期成绩”，直接传对应 `xn`、`xq` 和 `qzqmFlag` 即可。
- 如果要做完整成绩页，建议遍历:
  - 学年
  - 学期
  - `qzqmFlag` in `qm`, `qz`

### 最小使用指南

1. 先完成登录，拿到 `access_token`
2. 维持登录 Session 中的 `route` 和 `JSESSIONID`
3. 调用 `/app/cjgl/xscjList?_lang=zh_CN`
4. 根据 `xn`、`xq`、`qzqmFlag` 切换不同学期和期中期末

## 3.2 学分绩与专业排名

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/cjgl/xfj
- 鉴权: bearer
- Content-Type: application/json

### 请求体格式

```json
{"type":"json","ksxnxq":"-1-1","jsxnxq":"-1-1","pylx":"1"}
```

### 已确认请求参数

- `type`
  - 当前样本固定为 `json`
- `ksxnxq`
  - 起始学年学期
  - 当前样本为 `-1-1`
  - 从命名看像“开始学年学期”过滤条件
- `jsxnxq`
  - 结束学年学期
  - 当前样本为 `-1-1`
  - 从命名看像“结束学年学期”过滤条件
- `pylx`
  - 培养类型
  - 当前样本为 `1`

### 已确认响应

```json
{
  "code":200,
  "msg":null,
  "msg_en":null,
  "content":{
    "xfj":{
      "ZYZRS":616,
      "RANK":"61",
      "XFJ":90.165
    }
  }
}
```

### 字段分析

- 顶层字段
  - `code`
    - 成功为 `200`
  - `content`
    - 结果对象
- `content.xfj`
  - 学分绩相关结果对象
- `XFJ`
  - 学分绩
  - 当前样本值为 `90.165`
- `RANK`
  - 当前排名
  - 当前样本值为字符串 `61`
- `ZYZRS`
  - 专业总人数或排名参与总人数
  - 当前样本值为 `616`

### 如何使用

- 这个接口用于查询学分绩和专业排名，不是课程明细。
- 当前样本中使用 `ksxnxq=-1-1`、`jsxnxq=-1-1`，看起来表示“不过滤学期范围，直接统计全部”。
- 如果后续你补到不同参数组合的返回，我可以继续判断它是否支持按学期区间统计。

## 4. 空教室查询

## 4.1 教学楼列表

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/commapp/queryjxllist
- 鉴权: bearer
- Content-Type: application/x-www-form-urlencoded
- 请求体: 空

### 已确认响应

```json
{
  "code":200,
  "msg":"操作成功",
  "msg_en":"操作成功_en",
  "content":[
    {"MC":"教学楼II","DM":"14","MC_EN":"Teaching Building II"},
    {"MC":"教学楼III","DM":"15","MC_EN":"Teaching Building III"}
  ]
}
```

### 字段分析

- `MC`
  - 教学楼中文名
- `DM`
  - 教学楼代码
- `MC_EN`
  - 教学楼英文名，部分楼栋为空

### 如何使用

- 这是空教室查询的第一步，用来获取可选楼栋列表。
- 后续查询具体楼栋时，需要把这里返回的 `DM` 作为 `jxl` 参数传下去。

## 4.2 单节逐节空教室占用与容量（主接口，已验证）

> 说明：相比旧版按两节合并的 `querycdzyxx`，`desktop-campus`（PR #154）优先使用本组接口获取 `1..12` 单节维度的排课/借用/考试状态、教室座位数与可借用标记。

### 前置学期与周次解析

1. 调用 `/incoSpringBoot/app/commapp/queryxnxqlist` 获取当前学年 `xn` 与学期 `xq`（`SFDQXQ == "1"`）。
2. 调用 `/incoSpringBoot/app/Kbcx/query`（`zc = "1"`）读取第 1 周周一日期（`rqList` 中 `XQDM == "1"` 的 `RQ`），将查询日期 `date` 换算为 `(xn, xq, week, dayOfWeek)`（`week in 1..47`）。

### 接口定义

- 方法: POST
- 路径（主信息/容量）: `/incoSpringBoot/cdkb/querycdzyleftzhou`
- 路径（单节占用明细）: `/incoSpringBoot/cdkb/querycdzyrightzhou`
- 鉴权: bearer（`Authorization: Bearer <access_token>`、`rolecode: 06`、`_lang: cn`）
- Content-Type: `application/x-www-form-urlencoded; charset=UTF-8`

### 请求体参数

- `qsjsz`: 周次数字（如 `"12"`）
- `pxn`: 学年（如 `"2025-2026"`）
- `pxq`: 学期编号（如 `"2"`）
- `jxl`: 教学楼代码（来自 `queryjxllist` 的 `DM`）
- `zc`: 长度为 48 的 `'0'`/`'1'` 位图字符串，下标 `week` 位为 `'1'`
- `pageSize`: `"200"`，`pageNum`: `"1"`

### 已确认响应字段

- `querycdzyleftzhou`（对象，含 `list[]`）：
  - `DM`: 教室代码（`roomId`）
  - `MC`: 教室名称
  - `ZWS`: 座位容量（正整数，可选）
  - `SFKJ`: 是否可借用（`"1"` 可借，`"0"` 不可借）
- `querycdzyrightzhou`（JSON 数组）：
  - `XQJ`: 星期几（`1..7`）
  - `XJ`: 单节节次（`1..12`）
  - `CDDM`: 教室代码（与 `left.DM` 关联）
  - `JYBJ` / `PKBJ` / `JYSB`: 占用标记。客户端按优先级 **考试（`含"考"`） > 借用（`含"借"` 或 `JYSB == "1"`） > 排课（`含"排"`） > 其他占用** 映射为每节占用类型；某节不在占用数组中即表示该节空闲。

## 4.3 教室课表与借用人明细（Web EAS，已验证）

> 说明：`desktop-campus`（PR #155）在点击教室卡片后通过 Web 教务拉取排课、考试与借用人详情。

### 接口定义

- 域名：`https://jw.hitsz.edu.cn`（校外/代理：`https://jw-hitsz-edu-cn.hitsz.edu.cn`）
- 鉴权：Web EAS Cookie（如 `SESSION`、`JSESSIONID`、`route`，代理环境附带网关 Cookie），需携带 `RoleCode: 01`、`X-Requested-With: XMLHttpRequest` 及对应 `Origin` / `Referer`（`<origin>/cdkb/querycdkb`）
- 学期回退查询（未登录移动教务时）：`POST /component/queryxnxqdata`（失败回退 `POST /component/queryXnxq`）
- 明细接口：`POST /cdkb/querycdkbList`（`application/x-www-form-urlencoded`）

### 请求参数

- `cddm`: 教室代码（来自 `left.DM` 或教室名称）
- `xn`: 学年
- `xq`: 学期编号

### 已确认响应字段

- 顶层可能是数组或对象（`content` / `list` / `rows`；若返回 `code == 500` 或提示 `UserManagerEntity` / `未登录` 则判定会话失效）
- 节次定位：`KEY`（匹配 `xq(\d+)_jc(\d+)`）或 `XQJ` + `XJ`（回退 `DJ * 2 - 1`）
- 结构化与文本明细：
  - `SKSJ` / `SKSJ_EN`: 排课/借用/考试多段富文本块（以 `【...】` 分段，含周次 `[1-16单周]` 等）
  - 借用人信息（结构化字段与文本块正则双路径解析）：借用人/使用人（`JYR` / `SQR` 等）、联系电话（`LXDH` / `SJ` 等）、借用事由（`JYYY` / `JYSY` / `HDMC` 等）、课程与教师（`KCMC` / `KCDM` / `JSXM`）

## 4.4 按日期和楼栋查询空教室占用（粗粒度回退接口）

> **纠正说明**：早期调研文档曾猜测本接口是唯一空教室接口并推测 `DJ1..DJ6` 语义。现已从实测与源码确认：本接口按**两节一大节**合并上报二进制占空状态，**无容量/可借标志，也无法区分排课、借用与考试**；仅当查询日期不在当前学期教学周内或 `querycdzyleftzhou` / `querycdzyrightzhou` 非会话报错时作为回退。

### 接口定义

- 方法: POST
- 路径: `/incoSpringBoot/app/kbrcbyapp/querycdzyxx`
- 鉴权: bearer
- Content-Type: application/x-www-form-urlencoded

### 请求体格式

```text
nyr=2026-03-09&jxl=14
```

### 已确认响应结构

```json
{
  "code":200,
  "msg":"操作成功",
  "msg_en":"操作成功_en",
  "content":[
    {"CDMC":"T2102","CDMC_EN":"T2102","DJ1":"0","DJ2":"0","DJ3":"0","DJ4":"0","DJ5":"0","DJ6":"0"}
  ]
}
```

### 已确认字段规则（纠正旧猜测）

- `CDMC` / `CDMC_EN`: 教室名称；若同一教室返回多行，空教室节次集合取交集
- `DJ1` 到 `DJ6`: 分别对应 `1-2`、`3-4`、`5-6`、`7-8`、`9-10`、`11-12` 节共 6 个大节：
  - 字段值为 `""` 或 `"0"`：已确认表示该大节两小节均**空闲**
  - 字段值为非 `"0"` 非空字符串：已确认表示**占用**（但不区分排课/借用/考试）
  - 字段缺失或为 `null`：**未知状态，客户端不视为空闲**

### 大节时间映射

- `DJ1`: 第 1-2 节，08:30-10:15
- `DJ2`: 第 3-4 节，10:30-12:15
- `DJ3`: 第 5-6 节，14:00-15:45
- `DJ4`: 第 7-8 节，16:00-17:45
- `DJ5`: 第 9-10 节，18:45-20:30
- `DJ6`: 第 11-12 节，20:45-22:30

## 5. 选课

## 5.1 查看已选课程

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/Xsxk/queryYxkc?_lang=zh_CN
- 鉴权: bearer
- Content-Type: application/json

### 请求体格式

```json
{"RoleCode":"01","p_pylx":"1","p_xn":"2025-2026","p_xq":"2","p_xnxq":"2025-20262","p_gjz":"","p_kc_gjz":"","p_xkfsdm":"yixuan"}
```

### 已确认请求参数

- `RoleCode`
  - 当前样本固定为 `01`
- `p_pylx`
  - 培养类型，当前样本为 `1`
- `p_xn`
  - 学年
- `p_xq`
  - 学期编号
- `p_xnxq`
  - 学年学期组合值，例如 `2025-20262`
- `p_gjz`
  - 通用关键词，当前样本为空
- `p_kc_gjz`
  - 课程关键词，当前样本为空
- `p_xkfsdm`
  - 选课方式代码
  - 当前这里固定为 `yixuan`，表示查看已选

### 已确认响应结构

- 这是一个超长响应。
- 当前已确认它不只是“已选课程列表”，还会同时返回选课模块的初始化配置。

### 已确认返回内容组成

- `yxkcList`
  - 已选课程列表
- `xkgwcList`
  - 当前样本中存在该字段
  - 从命名看像选课购物车列表
- `kbjclist`
  - 课表节次时间列表
- `skyyList`
  - 授课语言列表，当前样本已见 `中文`、`英文`、`双语`
- 多个 `xkgl_*` 配置项
  - 例如是否允许忽略冲突课程
  - 是否允许根据空闲时间查询
  - 缴费方式配置等

### 已确认的课程字段

- `rwh`
  - 任务号
- `kxh`
  - 课序号
- `kcdm`
  - 课程代码
- `kcmc`
  - 中文课程名
- `kcmc_en`
  - 英文课程名
- `dgjsmc`
  - 授课教师名单字符串
  - 常见为多个教师，分隔符可能是全角或半角逗号
- `xf`
  - 学分
- `xs`
  - 学时
- `xksj`
  - 选课时间
- `xkbj`
  - 选课标记，当前样本值为 `0`
- `xm`
  - 学生姓名
- `id`
  - 记录 id

### 如何使用

- 这个接口现在可以视为“已选课程页 + 选课模块初始化配置”的组合接口。
- 如果只是想拉已选课程，它能用。
- 如果你要逆向选课模块配置项，它也是当前最重要的入口之一。
- 如果 `yxkcList` 为空，也可能仍然返回 `content.kbjclist` 等配置数据。
- `kcxx` 字段可能包含 HTML，且包含 `queryJsxx(...)` 形式的教师信息入口。

## 5.2 查看可选课程任务

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/Xsxk/queryKxrw?_lang=zh_CN
- 鉴权: bearer
- Content-Type: application/json

### 请求体格式

```json
{"RoleCode":"01","p_pylx":"1","p_xn":"2025-2026","p_xq":"2","p_xnxq":"2025-20262","p_gjz":"","p_kc_gjz":"","p_xkfsdm":"bx-b-b","pageNum":1,"pageSize":10}
```

### 已确认请求参数

- 选课学期参数与 `queryYxkc` 基本一致
- 额外参数
  - `pageNum`
  - `pageSize`
  - `p_xkfsdm`

### 当前已见的 `p_xkfsdm`

- `bx-b-b`
- `xx-b-b`
- `ty-b-b`
- 此外你已补充但尚未逐个抓到完整返回的分类代码:
  - `xzygt`
  - `cxcytx`
  - `shsj`
  - `jsrw`
  - `cxyx`
  - `cxsy`
  - `xmz`
  - `sx`
  - `tsk`
  - `mooc`

### 已确认返回特征

- 返回也是超长结构。
- 当前样本表明它返回课程任务列表，并伴随大量查询条件回显字段。
- 目前已确认两条超长返回都来自这个接口:
  - `p_xkfsdm="bx-b-b"` 对应一条课程任务长返回
  - `p_xkfsdm="xx-b-b"` 对应另一条课程任务长返回
- 当前已在长响应中见到的课程字段包括:
  - `rwh`
  - `kxh`
  - `kcdm`
  - `kcmc`
  - `kcmc_en`
  - `xf`
  - `xs`
  - `xkxs`
  - `xiaoqu`
  - `skfs`
  - `sfxyjf`
  - `sfxysh`
  - `id`

### 已确认课程详情字段

- 基础标识
  - `rwh`: 任务号
  - `rwid`: 任务内部 id
  - `id`: 记录 id
  - `kcid`: 课程 id
  - `kxh`: 课序号
  - `kcdm`: 课程代码
  - `kcmc`: 中文课程名
  - `kcmc_en`: 英文课程名
  - `rwmc`: 任务名称，通常是 `课程名 + 课序号`
  - `rwmc_en`: 英文任务名
- 课程属性
  - `kcxz`: 课程性质代码
  - `kcxzmc`: 课程性质中文名，例如 `任选`、`选修`
  - `kcxzmc_en`: 课程性质英文名
  - `kclb`: 课程类别代码
  - `kclbmc`: 课程类别中文名，例如 `美育类`、`跨专业发展课程`
  - `kclbmc_en`: 课程类别英文名
  - `rwlxmc`: 任务类型中文名，例如 `MOOC`、`跨专业发展课程`
  - `xkfsmc`: 选课方式中文名
  - `xkfsmc_en`: 选课方式英文名
- 开课与校区信息
  - `kkyx`: 开课院系代码
  - `kkyxmc`: 开课院系中文名
  - `kkyxmc_en`: 开课院系英文名
  - `xiaoqu`: 校区代码
  - `xiaoqumc`: 校区中文名
  - `xiaoqumc_en`: 校区英文名
  - `skyydm`: 授课语言代码
  - `skyymc`: 授课语言中文名
  - `skyymc_en`: 授课语言英文名
- 学生维度信息
  - `xh`: 学号
  - `xm`: 学生姓名
  - `njmc`: 年级，例如 `2024`
  - `yxmc`: 院系中文名
  - `yxmc_en`: 院系英文名
  - `zymc`: 专业中文名
  - `zymc_en`: 专业英文名
  - `bjmc`: 班级中文名
  - `bjmc_en`: 班级英文名或班级代码
- 学分学时
  - `xf`: 学分
  - `xs`: 学时
- 容量与人数
  - `zrl`: 总容量
  - `bksrl`: 本科生容量
  - `yjsrl`: 研究生容量
  - `dnrl`: 电脑容量相关字段
  - `dwrl`: 学位容量相关字段
  - `yxzrs`: 已选总人数
  - `bksyxrs`: 本科已选人数
  - `yjsyxrs`: 研究生已选人数
  - `nansyxrs`: 男生已选人数
  - `nvsyxrs`: 女生已选人数
  - `yxzrlrs`: 已选容量人数统计字段
  - `sfxzrl`: 是否限制容量，当前样本已见 `1`
  - `rlxszd`: 容量限制使用字段，当前样本已见 `zrl`
- 开放时间与状态
  - `sfkt`: 是否可投，当前样本已见 `1`
  - `zksfkt`: 总控是否开放，当前样本已见 `0`
  - `cqxzsfkt`: 重修限制是否开放，当前样本已见 `0` 或 `1`
  - `ktxkkssj`: 开始选课时间
  - `ktxkjssj`: 结束选课时间
  - `sfzktsjn`: 是否在可退时间内相关标记
  - `sfzjfsjn`: 是否在缴费时间内相关标记
  - `tksfjw`: 退课是否教务相关标记，当前样本已见 `0`
- 费用与审核相关
  - `sfxyjf`: 是否需要缴费，当前样本已见 `0`
  - `sfxyjfsh`: 是否需要缴费审核，当前样本已见 `0`
  - `sfxysh`: 是否需要审核，当前样本已见 `0`
  - `djfje`: 待缴费金额
  - `yjfje`: 已缴费金额
- 展示与排课相关
  - `kcxx`: 富文本课程展示信息，当前样本中可直接看到教师和上课信息 HTML
  - `pkjgmx`: 富文本排课结果展示块
  - `pkjgmc`: 排课结果中文名
  - `pkjgmc_en`: 排课结果英文名
  - `sksj`: 上课时间，当前有些样本为空
  - `skdd`: 上课地点，当前有些样本为空

### 已确认的返回规律

- `yxkcList` 这个字段名虽然看起来像“已选课程列表”，但在 `queryKxrw` 的长返回里也出现了。
- 当前更稳妥的判断是：这个接口返回的是“当前课程任务数据列表”，字段名沿用了旧命名。
- `kcxx` 很关键，里面往往包含教师、周次、星期、节次、地点等展示信息，且是 HTML 片段。
- `zrl`、`yxzrs` 等字段已经足以做容量和余量判断。

### 如何使用

- 这是当前已确认的“查询可选课程”主接口。
- 通过切换 `p_xkfsdm` 可以查询不同课程池。
- 当前已经确认:
  - `bx-b-b` 会返回一类可选必修课程任务
  - `xx-b-b` 会返回另一类可选课程任务
- 如果你后续补充某个 `p_xkfsdm` 的完整返回，我可以继续把每个类别的精确含义写死。

## 5.3 加入选课购物车

### 接口定义

- 方法: POST
- 路径: /incoSpringBoot/app/Xsxk/addGouwuche?_lang=zh_CN
- 鉴权: bearer
- Content-Type: application/json

### 请求体格式

```json
{"RoleCode":"01","p_pylx":"1","p_xn":"2025-2026","p_xq":"2","p_xkfsdm":"bx-b-b","p_xktjz":"rwtjzyx","p_id":"434EF1311F5CA3D3E0630C18F80ADE30"}
```

### 已确认请求参数

- `p_xkfsdm`
  - 当前课程池代码
- `p_xktjz`
  - 当前样本为 `rwtjzyx`
  - 从命名看像选课提交动作类型
- `p_id`
  - 待加入购物车的课程任务 id

### 已确认失败返回

#### 非选课时间

```json
{"code":200,"msg":null,"msg_en":null,"content":{"gjhczztm":"XKGL.OPERATE.RESULT_BZXKSJN","message":"不在设置的时间范围内，课程：应用光学","jg":"-1"}}
```

#### 请求频率过高

```json
{"code":200,"msg":"选课请求频率过高 请稍后重试！","msg_en":null,"content":{"message":"选课请求频率过高 请稍后重试！","jg":"-1"}}
```

### 字段分析

- `content.message`
  - 服务端返回的中文结果描述
- `content.jg`
  - 结果标记
  - 当前失败样本为 `-1`
- `content.gjhczztm`
  - 操作结果码
  - 当前失败样本是 `XKGL.OPERATE.RESULT_BZXKSJN`

### 如何使用

- 这个接口在你们系统里虽然命名还是“加入购物车”，但实际就是“选课动作”本身。
- 当前由于不在选课时间，暂时没有成功样本，所以还不能确定成功时 `jg`、`message`、`content` 的完整结构。
- 已确认服务端有限流，频繁请求会直接返回“请求频率过高”。

## 登录与课表最小使用指南

### 目标

- 完成登录
- 获取当前学期列表
- 获取某一天课表

### 建议流程

1. 建立一个持久 HTTP Session
2. 调用 /component/queryApplicationSetting/rsa
3. 调用 /c_raskey
4. 调用 /authentication/ldap
5. 取出 access_token
6. 用同一个 Session 调用 /app/commapp/queryxnxqlist
7. 用同一个 Session 调用 /app/kbrcbyapp/querykbrcbyday

### 登录前建议请求头

```text
_lang: cn
authorization: Basic aW5jb246MTIzNDU=
rolecode: 01 或 06
Accept: */*
Content-Type: application/x-www-form-urlencoded
```

### 登录后建议请求头

```text
_lang: cn
authorization: bearer <access_token>
rolecode: 06
Accept: */*
```

### 实现建议

- 不要手动拼接 Cookie，直接复用同一个 requests.Session() 或同类会话对象。
- 登录后的业务调用至少要维持三类状态:
- access_token
- route
- JSESSIONID
- 当前还没有证据表明可以稳定去掉 JSESSIONID，所以先不要省略它。

## Cookie 结论

- route
- 来源: /component/queryApplicationSetting/rsa 响应头
- 作用判断: 网关路由或粘性会话标识
- JSESSIONID
- 来源: /authentication/ldap 成功响应头
- 后续变化: /app/kbrcbyapp/querykbrcbyday 会再次刷新
- 作用判断: Java 应用会话 cookie

## 当前仍未确认的点

- RSA 参数是否在某些版本里必须用于密码加密
- 只带 bearer、不带 JSESSIONID 是否仍能稳定访问课表接口
- refresh_token 的刷新接口路径

## Python 验证脚本

- 验证脚本未随仓库分发（避免携带真实登录态）；以下为当时手工验证记录。
- 当前已验证内容
- route 的来源
- JSESSIONID 的来源与刷新
- 登录响应字段
- 按天查询课表接口可正常返回

---

## 6. 教务进阶、个人日程与实验中心 LIMS（`desktop-eas-hitsz` / `desktop-eas-advanced` / `desktop-score`）

> 以下端点均已在桌面端纯 JVM 客户端源码中实现并验证协议解析；Web 会话（`jw.hitsz.edu.cn` / 代理 `jw-hitsz-edu-cn.hitsz.edu.cn`）与 Mobile Bearer 会话（`mjw.hitsz.edu.cn/incoSpringBoot`）严格隔离，禁用自动重定向（`Redirect.NEVER`）以捕获 302 跳转 CAS 过期。

### 6.1 身份、学期、课表与成绩补充端点

| 用途 | 通道 | 方法与路径 | 说明 |
| :--- | :--- | :--- | :--- |
| Web 学生信息 | Web | `POST /UserManager/queryxsxx`（404 回退 `/user/me`） | 校验 Web 会话并解析非敏感学生摘要 |
| Web 学期列表 | Web | `POST /component/queryxnxqdata`（404 回退 `/component/queryXnxq` / `/component/queryxnxqlist`） | 获取学年学期列表 |
| Web 总课表 | Web | `POST /xszykb/queryxszykbzong` | 参数 `xn`、`xq`、`xnxq` |
| Web 成绩查询 | Web | `POST /cjgl/grcjcx/grcjcx` | 当 `/app/cjgl/xscjList` 不可用时使用 |
| Web 考场查询 | Web | `POST /kscxtj/queryXsksByxhList` | 参数 `pxn`、`pxq`、`pageNum`、`pageSize`（研究生附带 `ppylx=2`） |
| Mobile 考场查询 | Mobile | `POST /incoSpringBoot/app/kscx/queryKsxxByXs` | JSON 请求体含 `xn`、`xq`、`type="json"` |

### 6.2 培养方案、学分核对、校历、课程库与个人日程（`desktop-eas-advanced`）

- **学分修读核对（Web）**：
  - `POST /cjgl/cjzhtjcx/cjcx/getXs`（获取学籍 `xjid`）
  - `POST /cjgl/cjzhtjcx/cjcx/queryfahHljdx`（404 回退 `/cjgl/cjzhtjcx/cjcx/queryfah`）
  - `POST /cjgl/cjzhtjcx/cjcx/queryBxkqk?sf_request_type=ajax`（必修课修读情况）
  - `POST /cjgl/cjzhtjcx/cjcx/queryXflbyq1?sf_request_type=ajax`（学分类别要求）
  - `POST /cjgl/cjzhtjcx/cjcx/queryMkyq?sf_request_type=ajax`（模块要求）
  - `POST /cjgl/cjzhtjcx/cjcx/queryFaKzkc?sf_request_type=ajax`（方案课组课程）
- **培养方案（Web）**：`POST /faxq/query?sf_request_type=ajax`、`POST /Njpyfakc/queryList?sf_request_type=ajax`（本科）、`POST /Zdxpyfakz/queryKzTree?sf_request_type=ajax` & `POST /Zdxpyfakz/queryFaKzkc?sf_request_type=ajax`（研究生）
- **校历、全校课程与抽签（Web）**：`POST /Xiaoli/queryMonthList`、`POST /kck/kcxxwh/queryKcxxwhList`、`POST /Xsxktz/queryRwxxcxList`、`POST /Xsxkcq/queryCqjgcxList`
- **收藏与菜单（Web）**：`POST /component/queryShouCang`、`POST /user/mk`、`POST /component/shouCang`、`POST /component/qxshouCang`
- **教务个人日程（Web）**：`POST /component/queryrclbdata`、`POST /component/queryrcxxlist`、`POST /component/rcxxAdd`、`POST /component/rcxxdel`
- **实验中心 LIMS（Web）**：`POST /hitszlims/schedule/myScheduleInfo`、`POST /hitszlims/schedule/myScheduleInfoAjax`（客户端解析二维数组时**严禁访问第 `[14]` 列同班学生学号**）

---

## 7. 作业与课程文档平台（`desktop-homework`：Grader & GeniusTA）

### 7.1 Grader（`https://grader.hitsz.edu.cn`）

- **CAS 统一身份认证直连**：从 `GET /api/login/sso?next=/` 发起，手动跟踪同源/CAS（`https://ids.hit.edu.cn`）3xx 重定向与分域 Cookie，解析 `pwdEncryptSalt`、`execution`、`lt` 后按 AES/CBC 加密提交登录表单，回调 `/api/auth/callback` 提取 `sessionid` Cookie。
- **鉴权头**：仅发送 `Cookie: sessionid=<value>`，强制 `Redirect.NEVER` 与同源校验。
- **核心接口**：
  - `GET /api/auth/current_user/`：校验会话并获取当前账号信息
  - `GET /api/courses/?all=true`：获取全部课程
  - `GET /api/assignments/?course=<courseId>`：获取指定课程作业列表
  - `GET /api/submissions/`：获取提交与批改记录（兼容 `status` 整数 `0=未批改` / `1=已批改`）
  - `POST /api/assignments/<assignmentId>/submissions/`：multipart 上传实验报告（含 `file`、`assignment`、可选 `comment`）
  - 附件下载使用附件 `downloadUrl` 同源直下并做路径穿越校验

### 7.2 GeniusTA（`https://geniusta.hitsz.edu.cn:10086`）

- **登录与鉴权**：
  - `POST /api/v1/auth/login`（JSON `username` + `password`）：返回会话 ID 与 `Set-Cookie`（`gta_prod_session_<id>=<value>`）
  - 后续请求同时携带 `X-GeniusTA-Session: <id>` 与 `Cookie: gta_prod_session_<id>=<value>`
  - `GET /api/v1/auth/me`：验证会话与当前账号
- **课程、作业与提交**：
  - `GET /api/v1/courses`：课程列表
  - `GET /api/v1/courses/<courseId>/assignments`：课程作业（含 `section_schedules` / `submission_state`）
  - `POST /api/v1/courses/<courseId>/assignments/<assignmentId>/submissions`：multipart 提交实验报告
- **课程学习资料阅读器（PR #146）**：
  - `GET /api/v1/courses/<courseId>/docs/reader-navigation`：文档树导航（无文档返回 404 视为导航为空）
  - `GET /api/v1/courses/<courseId>/docs/published/<docId>`：获取已发布文档详情
  - `GET /api/v1/courses/<courseId>/docs/search?q=<kw>&scope=published&offset=0`：课程文档关键词检索

---

## 8. 大学城图书馆智慧墙与静音舱（`desktop-campus` + `:campus-signer`）

- **域名**：直连 `https://www.utszlib.edu.cn`；校外 aTrust 网关 `https://www-utszlib-edu-cn-s.hitsz.edu.cn`（需携带有效网关/门户 Cookie，且禁用自动重定向）。
- **图书馆智慧墙**（请求 URL 由 `:campus-signer` `LibrarySmartWallSigner` 签名）：
  - `GET /smart-wall_api/smart-walls/peoples`：全馆当前在馆人数（`model.curInNum`）与今日到馆人数（`model.todayInNum`）
  - `GET /smart-wall_api/smart-walls/room-nums`：全馆座位已占用（`model.haveUse`）与可用统计（`model.useAble`）
- **静音舱空闲时段**（请求 URL 由 `:campus-signer` `SilentPodSigner` 签名）：
  - `GET /space-reservation-fg/x-space-reservation-api/web/spaces?selectedDate=YYYY-MM-DD&ruleIsNull=false&page=1&limit=1000`
  - 只过滤 `spaceTypeId in {40, 41, 42}` 的静音舱，根据 `allowUseDurationList` 剔除 `disabledDurationList` 计算空闲时段；仅只读查询，不读取、创建或取消个人预约。

---

## 9. 学工与一站式办事大厅（`desktop-affairs`）

| 系统 | 基础域名 | 鉴权特征 | 已验证接口路径 |
| :--- | :--- | :--- | :--- |
| **学工系统** | `https://xuegong.hitsz.edu.cn` | Cookie + `Referer: .../xs/mh`，`POST` JSON | `/center/getjbxx`、`/center/getXsdb`、`/center/gettsxx`、`/center/getwdsq`、`/xs/jxjsqls/getjxjls`、`/xs/rychsqls/getrychls`、`/zhxy-xgzs/xg_qjgl/qjglxs/getQjgljl` |
| **深圳一站式服务大厅** | `https://i.hitsz.edu.cn` | Cookie + `Referer: .../service/a/index` | `GET /service/a/person/task/need?pageNo=1`、`GET /service/a/person/task/done?pageNo=1`、`GET /service/a/person/mytask?pageNo=1`、`POST /service/a/person/recommend`、`POST /service/a/service/center/list` |
| **校本部网上办事大厅** | `https://fuwu.hit.edu.cn` | Cookie + 可选 `sign-key` 头，`GET` JSON | `/site/user/baseinfo`、`/site/session/list?status=&p=1`、`/site/task/list?task_type=1&query_type=1&p=1`、`/site/message/list?page=1&pageSize=10` |

---

## 10. 深圳综合信息门户（`desktop-portal`：`https://dxcdp.hitsz.edu.cn`）

- **两段式鉴权**：先通过 CAS 取得票据 `t`，调用 `GET /portal-api/ssologin?t=<ticket>`（带 `Referer: https://dxcdp.hitsz.edu.cn/portal/`）换取 `token`；后续接口在请求头携带 `token: <token>`。
- **门户与校园卡只读接口**：
  - `GET /portal-api/system/getUserInfo`：当前用户信息
  - `GET /portal-api/index/getBillSummaryBySno`：校园卡余额（`cardbalance` 为**分**）、状态与更新时间
  - `GET /portal-api/index/getCountYkt`：昨日/本周/本月消费汇总
  - `GET /portal-api/index/getBillDetailList?status=1&pageNum=1&pageSize=20`：分页消费流水（`tranamt` 为**分**）
  - `GET /portal-api/info/<category>?pageNum=...&pageSize=...`：6 类官方资讯
  - `GET /portal-api/index/getBookDetailList?pageNum=...&pageSize=...`：图书借阅
  - `GET /portal-api/personal/myApply?status=0|1&pageNum=...&pageSize=...`：我的办事申请
  - `GET /portal-api/index/getAppEntrances`、`GET /portal-api/index/getHotAppEntrances`：校内应用入口
- **羽毛球场地预约（人工滑块校验后写操作）**：
  - 查询：`GET /api/dspBdmResource/list`、`GET /api/system/getUserInfo`、`GET /api/dspApproveApplyBdm/getOptionalTime?bdmId=<id>`
  - 滑块与提交：`GET /api/dspApproveApplyBdm/captcha`、`POST /api/dspApproveApplyBdm/captchaVerify`、`POST /api/dspApproveApplyBdm/saveBdmInfo`、`POST /api/dspApproveApplyBdm/confirmBdmInfo`

---

## 11. 大学城生活服务（`desktop-utsz-life`）

- **大学城一卡通（`https://yktdt.utsz.edu.cn`）**：
  - 请求头固定携带 `synjones-auth: bearer <access_token>` 与 `synAccessSource: wechat-mina`。
  - `GET /berserker-base/user?synAccessSource=wechat-mina`：用户摘要
  - `GET /berserker-app/ykt/tsm/queryCard?synAccessSource=wechat-mina`：校园卡余额（`db_balance` / `unsettle_amount` / `elec_accamt` 均为整数**分**）
  - `GET /berserker-search/search/personal/turnover?...`：消费流水（`tranamt` / `cardBalance` 均为整数**分**）
  - `GET /berserker-search/statistics/turnover/sum/user?...` & `/berserker-search/statistics/turnover/count?...`：月度每日消费与收支统计（浮点数**元**）
  - `POST /charge/feeitem/getThirdData`：宿舍水电级联选项（`type=select`）与房间余额/用量/分摊查询（`type=IEC`）
- **大学城体育中心（`https://yktwtt.utsz.edu.cn`）**：
  - `GET /m/api/sport/project/list`：场馆运动项目列表
  - `GET /m/api/sport/calendar/list?projectid=<id>`：可预约日期日历
  - `GET /m/api/sport/slice/list?projectid=<id>&slicedate=YYYY-MM-DD&paytype=1&scene=1`：场地时段矩阵（`status == 200` 且库存 > 0 为可约，`status == 300` 为已占）
  - `POST /m/api/sport/order/list`：我的场馆订单列表

---

## 12. 校园网、就业/资源与校内智能体

- **深澜校园网（`desktop-campus-net`）**：
  - 在线状态：`GET https://net.hitsz.edu.cn/cgi-bin/rad_user_info?callback=<cb>`（JSONP）
  - `8800` 自助服务台（`https://net.hitsz.edu.cn:8800`，Cookie `PHPSESSID_8800` + `_csrf-8800`）：`GET /home` 解析在线设备与计费产品，`POST /home/delete?id=<onlineId>&user_mac=<mac>`（表单 `_csrf-8800`）下线设备；**客户端严禁抓取 `/users` 页面里的证件/住址信息**。
- **就业网与学术讲座（`desktop-career`）**：
  - 就业网（`https://job.hitsz.edu.cn`，白名单字段映射，忽略个人联系方式字段）：`POST /zhxy-szxszyfzpt/listZczphxx`（宣讲会）、`POST /zhxy-szxszyfzpt/listZpxx`（招聘）、`POST /zhxy-szxszyfzpt/listTzgg`（通知）
  - 校区官网学术讲座：`GET https://www.hitsz.edu.cn/news/jzlt/list.htm`
- **教师与课程资源（`desktop-resources`）**：
  - 教师主页（`https://homepage.hit.edu.cn`）：`GET /hompage/findTeachersByName.do?userName=<kw>`、`POST /TeacherHome/teacherBody.do`
  - 深圳雨课堂 Pro（`https://course.hitsz.edu.cn`）：`GET /mooc-api/v1/lms/get_classify_list/`、`POST /mooc-api/v1/lms/get_product_list/`、`GET /mooc-api/v1/lms/product/get_course_detail/`
  - 正版软件（`https://zb.hit.edu.cn`）：`GET /soft`
- **校内智能体平台（`desktop-hiagent`：`https://agent.hit.edu.cn`）**：
  - 双重提交 CSRF 握手：`GET /` 获取 `_csrf` 与 `x-csrf-token` Cookie
  - 登录与用户：`GET /api/auth/checkLogin`、`POST /api/auth/login`、`POST /api/iam?Action=GetSelfInfo&Version=2024-12-25`
  - 广场与对话：`/api/app?Action=...&Version=2023-08-01`
  - 火山 AI Gateway 短期 JWT：`POST /api/bypass/app/aigw/v1/token?provider=volc`
