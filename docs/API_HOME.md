<a id="client-home"></a>

# 主页端接口

公开图片和文件可返回[固定 CDN 直链](API_CONTRACT.md#public-cdn)，绝对地址直接使用，保留跨域来源。

本端接口使用 `/api/v1/home` 前缀。

[本端接口索引](API_INDEX.md#index-home) · [通用协议](API.md#common) · [错误码](API.md#errors)

<a id="home-group-1"></a>

## 3.1 站点配置

<a id="home-api-76"></a>

### 3.1.1 查询公开站点配置

#### 基本信息

> 请求路径：`/api/v1/home/configs`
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

<a id="home-group-2"></a>

## 3.2 站长资料与社交链接

<a id="api-88"></a>

### 3.2.1 查询站长公开资料

#### 基本信息

> 请求路径：`/api/v1/home/profile`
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

<a id="api-91"></a>

### 3.2.2 查询公开社交链接

#### 基本信息

> 请求路径：`/api/v1/home/social-links`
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

<a id="home-group-3"></a>

## 3.3 浏览统计采集

<a id="home-api-137"></a>

### 3.3.1 记录站点页面浏览

#### 基本信息

> 请求路径：`/api/v1/home/analytics/page-views`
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
| `siteCode` | string | 是 | 固定为 `home` |
| `pagePath` | string | 是 | 规范站内路径，必须以 `/` 起始，剔除 fragment 及全部 query，1~2048 字 |
| `pageTitle` | string | 是，可为 null | 展示标题，不作为鉴权或资源定位依据；非 null 时去首尾空白后须为 1~200 字，不接受空串 |
| `referer` | string | 是，可为 null | 来源 URL；非 null 时去首尾空白后须为 1~2048 字的 HTTP(S) 链接，不接受空串（无来源请传 `null`），服务端再次脱敏并去掉 query/fragment |
| `articleId` | null | 是 | 本端固定提交 null |

请求参数样例：`Origin: https://home.example.com`

```json
{
  "fingerprint": "d681988a-cbd0-4ef6-bdec-f84bfa234e16",
  "siteCode": "home",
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

<a id="home-group-4"></a>

## 3.4 实时在线人数

<a id="home-api-160"></a>

### 3.4.1 申请一次性在线票据

#### 基本信息

> 请求路径：`/api/v1/home/analytics/online/tickets`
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
| `siteCode` | string | 是 | 固定为 `home` |
| `pagePath` | string | 是 | 站内路径，不能含查询或片段，1~2048 字 |
| `browserId` | string | 否 | 32 位小写十六进制，三站在线去重 |

请求参数样例：`Origin: https://home.example.test`

```json
{
  "fingerprint": "d681988a-cbd0-4ef6-bdec-f84bfa234e16",
  "siteCode": "home",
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

<a id="home-online-websocket"></a>

### 3.4.2 加入原生 WebSocket 并接收快照

#### 基本信息

> 请求路径：`ws(s)://<API主机>/api/v1/home/ws/online`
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

- 从 API 地址切换至 `ws` 或 `wss`，追加 `/home/ws/online`。只接受精确 GET Upgrade，普通 GET 返回 400。握手阶段 `Origin` 不符直接返回 HTTP `403/FORBIDDEN` 并拒绝建连；禁止查询参数、Authorization 和子协议传身份，代理须移除 Cookie。
- 建连后 5 秒内完成 `join`，每连接仅一次。已建连后的 `join` 票据与连接站点或 `Origin` 不符返回 `ONLINE_TICKET_INVALID`。成功立即收到快照，随后人数变化时广播。
- 每 25 秒发 `{"type":"ping"}`，10 秒未收到 `pong` 则关闭并重新签票。消息上限 1 KiB。
- 错误帧 `type=error`、`data=null`。身份失效为 `UNAUTHENTICATED` 或 `ACCOUNT_DISABLED`，协议错误为 `VALIDATION_ERROR`，限流为 `RATE_LIMITED`，依赖异常为 `SERVICE_UNAVAILABLE`。
- 三站合计在线人数。登录用户按 `userId` 去重，访客优先按 `browserId` 去重，缺失时按站点、来源和 `fingerprint` 去重。同一浏览器有登录连接时只计登录用户。本端只登记，不展示人数。断线后须重新申请票据，限流时至少等待 60 秒。
