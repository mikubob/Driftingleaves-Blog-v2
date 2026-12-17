<a id="client-cv"></a>

# 简历端接口

公开图片和文件可返回[固定 CDN 直链](API_CONTRACT.md#public-cdn)，绝对地址直接使用，保留跨域来源。

本端接口使用 `/api/v1/cv` 前缀。

[本端接口索引](API_INDEX.md#index-cv) · [通用协议](API.md#common) · [错误码](API.md#errors)

<a id="cv-group-1"></a>

## 4.1 站点配置

<a id="cv-api-76"></a>

### 4.1.1 查询公开站点配置

#### 基本信息

> 请求路径：`/api/v1/cv/configs`
>
> 请求方式：`GET`
>
> 接口描述：查询公开站点配置
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data[]` 中每一项的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `configKey` | string | 是 | 固定为 `site` |
| `configValue` | 对象 | 是 | 公开站点设置 |
| \|- `configValue.title` | string | 是 | 站点标题，1~100 字 |
| \|- `configValue.description` | string | 是 | 站点简介，最多 500 字，可为空串 |
| \|- `configValue.icp` | string | 是 | ICP备案号，最多 100 字，可为空串 |
| \|- `configValue.publicSecurityRecord` | string | 是 | 公安备案号，最多 100 字，可为空串 |
| \|- `configValue.startDate` | 日期 | 是 | 建站日期，格式为 YYYY-MM-DD，可为 null |
| `description` | string | 是 | 配置说明，可为 null |
| `isPublic` | 整数 | 是 | 固定为 1，表示公开 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": [
    {
      "configKey": "site",
      "configValue": {
        "title": "DriftingLeaves",
        "description": "记录与分享",
        "icp": "",
        "publicSecurityRecord": "",
        "startDate": null
      },
      "description": "站点信息",
      "isPublic": 1,
      "updateTime": "2026-10-29T02:00:00.000Z"
    }
  ],
  "errors": []
}
```

#### 补充说明

- 仅返回 `configKey=site` 且 `isPublic=1` 的配置，按 `configKey ASC` 排序。

<a id="cv-group-2"></a>

## 4.2 站长资料与社交链接

<a id="cv-api-88"></a>

### 4.2.1 查询站长公开资料

#### 基本信息

> 请求路径：`/api/v1/cv/profile`
>
> 请求方式：`GET`
>
> 接口描述：查询站长公开资料
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。未配置时 `data` 为 `null`。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `nickname` | string | 是 | 公开昵称，1~64 字 |
| `tagline` | string | 是 | 个人标签或一句话介绍，最多 100 字，可为空串 |
| `description` | string | 是 | 公开简介，1~500 字，可为 null |
| `avatar` | string | 是 | 公开头像，HTTP(S) 图片地址，可为 null |
| `website` | string | 是 | 个人网站，HTTP(S) 链接，可为 null |
| `publicEmail` | string | 是 | 自愿公开的联系邮箱，最多 254 字，不使用登录邮箱补全，可为 null |
| `githubUrl` | string | 是 | GitHub 主页，HTTP(S) 链接，可为 null |
| `location` | string | 是 | 自愿公开的所在地，1~100 字，可为 null |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "nickname": "落叶",
    "tagline": "记录与分享",
    "description": null,
    "avatar": null,
    "website": "https://example.test",
    "publicEmail": null,
    "githubUrl": null,
    "location": null
  },
  "errors": []
}
```

#### 补充说明

- 固定查询 `profileId=1`，未配置或无记录时返回 HTTP 200、`data=null`。
- 展示资料与登录资料独立。只公开 `publicEmail`，不得从 登录邮箱 补全。头像和 URL 须符合公开资源约束。

<a id="cv-api-91"></a>

### 4.2.2 查询公开社交链接

#### 基本信息

> 请求路径：`/api/v1/cv/social-links`
>
> 请求方式：`GET`
>
> 接口描述：查询公开社交链接
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data[]` 中每一项的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `socialId` | string | 是 | 社交链接ID，十进制字符串 |
| `name` | string | 是 | 社交平台或链接名称，1~64 字 |
| `icon` | string | 是 | ≤2048；公开 HTTP(S) 图片地址或前端注册图标键，禁止任意HTML，可为 null |
| `url` | string | 是 | 外部HTTP(S)目标链接，邮箱链接可使用经过校验的mailto:邮箱 |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": [
    {
      "socialId": "21",
      "name": "GitHub",
      "icon": "github",
      "url": "https://github.com/example",
      "sortOrder": 0
    }
  ],
  "errors": []
}
```

#### 补充说明

- 只返回 `status=1` 的链接，按 `sortOrder ASC, socialId ASC` 排序，无数据时返回 `[]`。
- `mailto` 只接受单一合法邮箱，不能带查询参数或控制字符。

<a id="cv-group-3"></a>

## 4.3 简历经历与技能

<a id="api-97"></a>

### 4.3.1 查询公开简历经历

#### 基本信息

> 请求路径：`/api/v1/cv/experiences`
>
> 请求方式：`GET`
>
> 接口描述：查询公开简历经历
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，1~100 |
| `experienceType` | 整数 | 否 | 0 教育，1 工作/实习，2 项目 |

请求参数样例：`/api/v1/cv/experiences?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `experienceId` | string | 是 | 经历ID，十进制字符串 |
| `experienceType` | 整数 | 是 | 0 教育，1 工作/实习，2 项目 |
| `title` | string | 是 | 学校、公司或项目名称，1~200 字 |
| `subtitle` | string | 是 | 专业、职位或项目角色，1~200 字，可为 null |
| `logoUrl` | string | 是 | 公开 HTTP(S) 图片地址，可为 null |
| `startDate` | 日期 | 是 | 开始日期，格式为 YYYY-MM-DD，年份为 1000~9999 |
| `endDate` | 日期 | 是 | 结束日期，格式为 YYYY-MM-DD，不能早于开始日期。null 表示至今 |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `htmlContent` | string | 是 | 经过安全处理的 HTML |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "page": 1,
    "pageSize": 10,
    "total": "1",
    "totalPages": "1",
    "records": [
      {
        "experienceId": "31",
        "experienceType": 0,
        "title": "示例大学",
        "subtitle": "计算机科学",
        "logoUrl": null,
        "startDate": "2022-09-01",
        "endDate": null,
        "sortOrder": 0,
        "htmlContent": "<p>主修计算机科学与技术</p>"
      }
    ]
  },
  "errors": []
}
```

#### 补充说明

- 只返回 `status=1` 的经历，按 `sortOrder ASC, startDate DESC, experienceId DESC` 排序。
- 返回安全 HTML，不返回原始 Markdown。

<a id="api-103"></a>

### 4.3.2 查询公开简历技能

#### 基本信息

> 请求路径：`/api/v1/cv/skills`
>
> 请求方式：`GET`
>
> 接口描述：查询公开简历技能
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，1~100 |

请求参数样例：`/api/v1/cv/skills?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `skillId` | string | 是 | 技能ID，十进制字符串 |
| `name` | string | 是 | 技能名称，1~64 字 |
| `description` | string | 是 | 技能描述，1~500 字，可为 null |
| `icon` | string | 是 | ≤2048；公开 HTTP(S) 图片地址或注册图标键，可为 null |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "page": 1,
    "pageSize": 10,
    "total": "1",
    "totalPages": "1",
    "records": [
      {
        "skillId": "41",
        "name": "Java",
        "description": "后端开发",
        "icon": null,
        "sortOrder": 0
      }
    ]
  },
  "errors": []
}
```

#### 补充说明

- 只返回 `status=1` 的技能，按 `sortOrder ASC, skillId ASC` 排序。
- `description` 可描述熟练度，没有独立评分字段。

<a id="cv-group-4"></a>

## 4.4 浏览统计采集

<a id="cv-api-137"></a>

### 4.4.1 记录站点页面浏览

#### 基本信息

> 请求路径：`/api/v1/cv/analytics/page-views`
>
> 请求方式：`POST`
>
> 接口描述：记录站点页面浏览
>
> 访问权限：公开，仅匿名

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `Origin` | string | 是 | [Header] 本端配置的来源 |
| `fingerprint` | string | 是 | 16~150 位 ASCII 字母、数字或连字符；浏览器随机统计标识，可伪造，不能作为身份 |
| `siteCode` | string | 是 | 固定为 `cv` |
| `pagePath` | string | 是 | 规范站内路径，必须以 `/` 起始，剔除 fragment 及全部 query，1~2048 字 |
| `pageTitle` | string | 是，可为 null | 展示标题，不作为鉴权或资源定位依据；非 null 时去首尾空白后须为 1~200 字，不接受空串 |
| `referer` | string | 是，可为 null | 来源 URL；非 null 时去首尾空白后须为 1~2048 字的 HTTP(S) 链接，不接受空串（无来源请传 `null`），服务端再次脱敏并去掉 query/fragment |
| `articleId` | null | 是 | 本端固定提交 null |

请求参数样例：`Origin: https://cv.example.com`

```json
{
  "fingerprint": "d681988a-cbd0-4ef6-bdec-f84bfa234e16",
  "siteCode": "cv",
  "pagePath": "/",
  "pageTitle": "DriftingLeaves",
  "referer": null,
  "articleId": null
}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `recorded` | 布尔值 | 是 | 本次浏览记录保存成功时为 `true`，不返回访客会话 |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "recorded": true
  },
  "errors": []
}
```

#### 补充说明

- `siteCode` 不匹配或 `pagePath` 格式非法返回 `400/VALIDATION_ERROR`（采集入口会剥离合法 `pagePath` 的 query 与 fragment）；`Origin` 不合法或合法路径与站点归属不匹配返回 `403/FORBIDDEN`。
- 服务端读取 IP、UA、`viewTime` 和 `userId`，不接受 `visitorId`、用户 ID、会话 ID 或 Token。匿名浏览不会创建账号。
- 访客访问时间和浏览记录都保存成功后才返回 `recorded=true`，失败返回 503。重复提交可能多记，服务端不会自动去重，不更新文章阅读数。
- `403/VISITOR_BLOCKED` 仅限制该统计标识采集，不影响公开阅读。
- [采集限流](API.md#request-protection)分别检查 IP 和 `fingerprint`。429 时不创建访客、不解析地域、不写明细，也不返回 `recorded=true`。响应不缓存。

<a id="cv-group-5"></a>

## 4.5 实时在线人数

<a id="cv-api-160"></a>

### 4.5.1 申请一次性在线票据

#### 基本信息

> 请求路径：`/api/v1/cv/analytics/online/tickets`
>
> 请求方式：`POST`
>
> 接口描述：申请加入在线统计的短期票据
>
> 访问权限：公开，仅匿名
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `Origin` | string | 是 | [Header] 本端配置的来源 |
| `fingerprint` | string | 是 | ASCII `[A-Za-z0-9-]{16,150}` |
| `siteCode` | string | 是 | 固定为 `cv` |
| `pagePath` | string | 是 | 站内路径，不能含查询或片段，1~2048 字 |
| `browserId` | string | 否 | 32 位小写十六进制，三站在线去重 |

请求参数样例：`Origin: https://cv.example.test`

```json
{
  "fingerprint": "d681988a-cbd0-4ef6-bdec-f84bfa234e16",
  "siteCode": "cv",
  "pagePath": "/",
  "browserId": "542c96f9a18c40e9b06e33c422d7b044"
}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `ticket` | string | 是 | 43 位随机票据 |
| `expiresIn` | 整数 | 是 | 有效期固定 30 秒 |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "ticket": "<43-character-single-use-ticket>",
    "expiresIn": 30
  },
  "errors": []
}
```

#### 补充说明

- `Origin` 须在 `app.sites` 中明确允许，按最长路径前缀匹配站点。`pagePath` 格式非法（含 query 或 fragment）或 `siteCode` 不符返回 `400/VALIDATION_ERROR`；`Origin` 不合法或合法路径与站点归属不符返回 `403/FORBIDDEN`。
- 拒绝查询参数、未知字段、重复字段及类型错误。
- 每 60 秒每可信 IP 120 次、每在线浏览器键 30 次。429 按 `Retry-After` 等待，Redis 不可用返回 503。
- 响应为 `Cache-Control: no-store`，无版本头。申请不增加人数，票据仅限同端、同源的一次 `join`。

<a id="cv-online-websocket"></a>

### 4.5.2 加入原生 WebSocket 并接收快照

#### 基本信息

> 请求路径：`ws(s)://<API主机>/api/v1/cv/ws/online`
>
> 请求方式：`GET Upgrade`
>
> 接口描述：匿名加入全站在线统计，接收人数变化
>
> 访问权限：公开，仅匿名
>
> 成功状态：`101 Switching Protocols`

#### 请求参数

参数格式：WebSocket JSON 文本

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `Origin` | string | 是 | [Header] 本端配置的来源 |
| `type` | string | 是 | 首次发 `join`，心跳发 `ping` |
| `ticket` | string | 加入时是 | 本端签发的一次性票据，仅 `join` 携带 |

请求参数样例：

```json
{
  "type": "join",
  "ticket": "<43-character-single-use-ticket>"
}
```

#### 响应数据

参数格式：WebSocket JSON 文本

参数说明：快照在 [通用响应与分页](API.md#pagination) 外层增加 `type=online.count`，`data` 如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `onlineCount` | string | 是 | 总人数，等于用户数加访客数 |
| `userCount` | string | 是 | 登录用户数 |
| `guestCount` | string | 是 | 访客数 |
| `serverTime` | UTC 时间 | 是 | 服务端时间 |

响应数据样例：

```json
{
  "type": "online.count",
  "code": "OK",
  "msg": "成功",
  "data": {
    "onlineCount": "8",
    "userCount": "3",
    "guestCount": "5",
    "serverTime": "2026-11-01T02:00:00.000Z"
  },
  "errors": []
}
```

#### 补充说明

- 从 API 地址切换至 `ws` 或 `wss`，追加 `/cv/ws/online`。只接受精确 GET Upgrade，普通 GET 返回 400。握手阶段 `Origin` 不符直接返回 HTTP `403/FORBIDDEN` 并拒绝建连；禁止查询参数、Authorization 和子协议传身份，代理须移除 Cookie。
- 建连后 5 秒内完成 `join`，每连接仅一次。已建连后的 `join` 票据与连接站点或 `Origin` 不符返回 `ONLINE_TICKET_INVALID`。成功立即收到快照，随后人数变化时广播。
- 每 25 秒发 `{"type":"ping"}`，10 秒未收到 `pong` 则关闭并重新签票。消息上限 1 KiB。
- 错误帧 `type=error`、`data=null`。身份失效为 `UNAUTHENTICATED` 或 `ACCOUNT_DISABLED`，协议错误为 `VALIDATION_ERROR`，限流为 `RATE_LIMITED`，依赖异常为 `SERVICE_UNAVAILABLE`。
- 三站合计在线人数。登录用户按 `userId` 去重，访客优先按 `browserId` 去重，缺失时按站点、来源和 `fingerprint` 去重。同一浏览器有登录连接时只计登录用户。本端只登记，不展示人数。断线后须重新申请票据，限流时至少等待 60 秒。
