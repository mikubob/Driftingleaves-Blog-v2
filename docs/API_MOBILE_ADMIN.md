# Android 手机后台接口

[接口索引](API_INDEX.md#index-mobile-admin) · [公共约定](API.md) · [管理端接口](API_ADMIN.md) · [共享路由](#mobile-reuse)

[认证与会话](#mobile-captcha) · [工作台摘要](#mobile-summary) · [评论与留言](#mobile-review) · [共享业务接口](#mobile-reuse)

- 原生客户端通过 HTTPS 访问手机专用接口和已登记的管理端共享接口，只向预设管理站发送凭据。响应均使用 `Cache-Control: no-store`。
- 除公开入口外，发送 `Authorization: Bearer <手机会话令牌>`。只接受手机后台签发的令牌，固定有效七天，读取不会续期。服务端每次检查账号启用状态及 `admin:access`。
- 已登录写请求必须带 `X-Expected-User-Id`，读取时可选，提供即核对。Android 请求待审列表及文章列表、详情时均发送该头。账号和资源 ID 一律保留十进制字符串。
- 普通 JSON 接口成功时统一返回 `200/OK`，新增记录直接从 `data` 读取。JSON 响应样例只展示 `data`，部分样例只列出主要字段。

| HTTP | [错误码](API.md#errors) | 原因 |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | 参数或分页不合规 |
| 401 | `UNAUTHENTICATED` | 凭据缺失、过期、已撤销或来自其他端 |
| 403 | `ACCOUNT_DISABLED` | 账号停用 |
| 403 | `FORBIDDEN` | 失去后台访问权或业务权限不足 |
| 409 | `SESSION_ACCOUNT_CHANGED` | 写入缺少预期账号，或所传账号与会话不符 |

## 1. 认证与会话

Android 收到共享业务接口的 `401/UNAUTHENTICATED` 时，用同一手机凭据请求一次 `GET /api/v1/admin/me`，不重放原请求。本人接口确认登录失效、账号停用、账号变化或失去后台访问权时清理原会话。核验通过或暂时无法核验时保留凭据，原操作仍报告失败。本人接口自身不重复核验。

<a id="mobile-captcha"></a>

### 1.1 获取图形验证码

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/auth/captcha`
>
> 请求方式：`GET`
>
> 接口描述：获取登录或邮箱发码所需的一次性验证码。
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例： `GET /api/v1/mobile-admin/auth/captcha`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `captchaId` | string | 是 | 43 位手机验证码标识（匹配 `[A-Za-z0-9_-]{43}`），实际请求须使用刚获取的 ID |
| `imageBase64` | string | 是 | 带 `data:image/png;base64,` 前缀的六位数字图片 |
| `expiresIn` | integer | 是 | 120 秒 |

响应数据样例：

```json
{
  "captchaId": "d681988a-cbd0-4ef6-bdec-f84bfa234e16AbCdEfg",
  "imageBase64": "data:image/png;base64,...",
  "expiresIn": 120
}
```

#### 补充说明

- Redis 用 `captcha:mobile-admin:` 将手机验证码与网页验证码隔离。
- 账密登录和邮箱登录通过参数校验及登录限流后，先原子读取并删除图形验证码，再比较答案、验证账号；邮箱发码先检查登录失败次数，再消费图形验证码，随后才检查邮件发送限流（同一 IP 每分钟 5 次、同一邮箱每分钟 1 次）。提交后均需重新获取图形验证码（邮箱发码在邮件限流阶段触发 429 时图形验证码也已消费），重复使用、格式不符或过期返回 `400/CAPTCHA_INVALID`。
- 验证码生成、登录分别与网页对应入口共享每个可信 IP 每 60 秒 30 次的窗口。限流返回 429 和 `Retry-After`，Redis 不可用返回 503。

<a id="mobile-login"></a>

### 1.2 用户名密码登录

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/auth/login`
>
> 请求方式：`POST`
>
> 接口描述：校验账密，为已启用且有 `admin:access` 的账号签发手机令牌。
>
> 访问权限：公开

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Captcha-Id` | string | 是 | [Header] 43 位手机图形验证码标识（`[A-Za-z0-9_-]{43}`） |
| `X-Captcha-Code` | string | 是 | [Header] 六位数字，保留前导零 |
| `username` | string | 是 | 3～64 位字母、数字或下划线 |
| `password` | string | 是 | 8～64 个 Unicode 字符，UTF-8 最多 72 字节 |

请求参数样例：

`X-Captcha-Id: d681988a-cbd0-4ef6-bdec-f84bfa234e16AbCdEfg`、`X-Captcha-Code: 012345`

```json
{
  "username": "owner",
  "password": "<测试密码占位符>"
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `token` | string | 是 | 不透明的手机会话令牌 |
| `expiresIn` | integer | 是 | 自登录起固定 604800 秒 |
| `user` | object | 是 | [本人资料](API_ADMIN.md#admin-api-8) |

响应数据样例：

```json
{
  "token": "<手机会话令牌>",
  "expiresIn": 604800,
  "user": {
    "userId": "12",
    "username": "owner",
    "nickname": "落叶",
    "email": "owner@example.test",
    "avatar": null,
    "intro": null,
    "status": 1,
    "hasPassword": true,
    "lastLoginTime": "2026-01-02T08:00:00.000Z",
    "createTime": "2026-01-01T08:00:00.000Z",
    "updateTime": "2026-01-02T08:00:00.000Z"
  }
}
```

#### 补充说明

- 收到 HTTP 200、`code=OK` 和完整 `data.token` 后，由 Android 原生凭据层用 Keystore 保护令牌。响应无 `Set-Cookie`。凭据和验证码答案不得写入日志、业务状态快照或 URL。
- 除 IP 限流外，还按可信 IP 和用户名检查失败次数。邮箱发码和邮箱登录共享登录限流。
- 密码错误返回 `401/AUTH_FAILED`，无后台权限返回 `403/FORBIDDEN`，图形验证码无效返回 `400/CAPTCHA_INVALID`。失败时 `data` 为 `null`，其他错误见[后台账密登录](API_ADMIN.md#admin-api-2)。

<a id="mobile-email-login"></a>

### 1.3 发送邮箱登录验证码

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/auth/email-code`
>
> 请求方式：`POST`
>
> 接口描述：向已启用且有 `admin:access` 的账号发送登录验证码。
>
> 访问权限：公开

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Captcha-Id` | string | 是 | [Header] 43 位手机图形验证码标识（`[A-Za-z0-9_-]{43}`） |
| `X-Captcha-Code` | string | 是 | [Header] 六位数字，保留前导零 |
| `email` | string | 是 | 后台账号邮箱，去首尾空白并转小写，非空，合法邮箱格式，最多 254 字符 |

请求参数样例：

`X-Captcha-Id: d681988a-cbd0-4ef6-bdec-f84bfa234e16AbCdEfg`、`X-Captcha-Code: 012345`

```json
{
  "email": "owner@example.test"
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。成功时为 `null`。

响应数据样例：

```json
null
```

#### 补充说明

- 邮件验证码五分钟内有效，沿用网页管理端的后台用途与发送频率（同一 IP 每分钟 5 次、同一邮箱每分钟 1 次），和博客邮箱验证码隔离。发码先校验登录失败次数，再消费图形验证码，随后检查邮件发送限流；若在邮件限流阶段返回 429，需重新获取图形验证码。
- 发码与邮箱登录均可能返回 `400/CAPTCHA_INVALID`（图形验证码无效）、`401/AUTH_FAILED`（邮箱未注册）、403（停用或无权限）或 429（限流，见 `Retry-After`）。

### 1.4 邮箱验证码登录

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/auth/email-login`
>
> 请求方式：`POST`
>
> 接口描述：使用邮件验证码和新图形验证码登录后台。
>
> 访问权限：公开

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Captcha-Id` | string | 是 | [Header] 43 位手机图形验证码标识（`[A-Za-z0-9_-]{43}`） |
| `X-Captcha-Code` | string | 是 | [Header] 六位数字，保留前导零 |
| `email` | string | 是 | 后台账号邮箱，去首尾空白并转小写，非空，合法邮箱格式，最多 254 字符 |
| `emailCode` | string | 是 | 邮件中的六位数字，保留前导零 |

请求参数样例：

`X-Captcha-Id: b712338a-dbd0-4ef6-cdec-a84bfa234e16HiJkLmo`、`X-Captcha-Code: 012345`

```json
{
  "email": "owner@example.test",
  "emailCode": "012345"
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。复用[账密登录](#mobile-login)的 `token`、`expiresIn` 和 `user`。

响应数据样例：

```json
{
  "token": "<手机会话令牌>",
  "expiresIn": 604800,
  "user": {
    "userId": "12",
    "username": "owner",
    "nickname": "落叶",
    "email": "owner@example.test",
    "avatar": null,
    "intro": null,
    "status": 1,
    "hasPassword": true,
    "lastLoginTime": "2026-01-02T08:00:00.000Z",
    "createTime": "2026-01-01T08:00:00.000Z",
    "updateTime": "2026-01-02T08:00:00.000Z"
  }
}
```

#### 补充说明

- 发码后刷新图形验证码。邮件验证码错误、过期或已使用返回 `400/EMAIL_CODE_INVALID`，其他错误见[发送邮箱登录验证码](#mobile-email-login)。
- 原生层加密保存七天有效的手机 Bearer。

<a id="mobile-logout"></a>

### 1.5 退出当前设备

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/auth/logout`
>
> 请求方式：`POST`
>
> 接口描述：仅撤销当前 Bearer 对应的登录。
>
> 访问权限：手机 Bearer（`admin:access`）

#### 请求参数

参数格式：请求头，禁止查询参数；客户端无需提交请求体（服务端不读取请求体）

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |

请求参数样例：

`POST /api/v1/mobile-admin/auth/logout`，请求头为 `X-Expected-User-Id: 12`。

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。成功时为 `null`。

响应数据样例：

```json
null
```

#### 补充说明

- 预期账号缺失或不符返回 `409/SESSION_ACCOUNT_CHANGED`，凭据失效返回 `401/UNAUTHENTICATED`。
- Web 管理员可[按手机会话或整账号撤销](API_ADMIN.md#admin-user-sessions)。

## 2. 工作台摘要

<a id="mobile-summary"></a>

### 2.1 查询工作台摘要

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/summary`
>
> 请求方式：`GET`
>
> 接口描述：读取当日浏览量、待审总数和桌面提醒窗口。
>
> 访问权限：手机 Bearer（`admin:access`）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例： `GET /api/v1/mobile-admin/summary`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | 当前账号的十进制 ID。 |
| `asOf` | string | 是 | 本次读取的 UTC 时间，精确到毫秒。 |
| `statisticsDate` | string | 是 | `asOf` 所在的 UTC 日期，格式为 `YYYY-MM-DD`。 |
| `pageViewCount` | string／null | 是 | `blog:statistics:query` 为 ALL 时统计所有站点当天的浏览量。从当天零点起，到次日零点前。 |
| `commentReviewScope` | string／null | 是 | `"ALL"`、`"SELF"` 或 `null`。评论查询和审核的数据范围交集。两项均为 ALL 时为 ALL，任一为 SELF 时按文章作者限制，缺少任一权限时为 `null`。 |
| `pendingCommentCount` | string／null | 是 | 当前可审核的待审评论总数。 |
| `pendingComments` | object[]／null | 是 | 当前可审核的待审评论提醒窗口。 |
| `messageReviewScope` | string／null | 是 | `"ALL"` 或 `null`。留言查询和审核均须为 ALL。 |
| `pendingMessageCount` | string／null | 是 | 当前可审核的待审留言总数。 |
| `pendingMessages` | object[]／null | 是 | 当前可审核的待审留言提醒窗口。 |
| \|- `id` | string | 是 | 两类窗口中每条记录的十进制 ID |
| \|- `createTime` | string | 是 | 两类窗口中每条记录的 UTC 毫秒时间 |

响应数据样例：

```json
{
  "userId": "12",
  "asOf": "2026-01-02T08:00:00.000Z",
  "statisticsDate": "2026-01-02",
  "pageViewCount": null,
  "commentReviewScope": "SELF",
  "pendingCommentCount": "1",
  "pendingComments": [
    {
      "id": "201",
      "createTime": "2026-01-02T08:00:00.000Z"
    }
  ],
  "messageReviewScope": "ALL",
  "pendingMessageCount": "0",
  "pendingMessages": []
}
```

#### 补充说明

- 无权统计时，相应计数和窗口为 `null`。有权但无记录时返回 `"0"` 和 `[]`。只读浏览由查询权限和菜单控制。
- 待审按当前状态统计，不限创建日期。每类窗口最多 20 条，按创建时间、数值 ID 依次降序，每条仅含 `id` 和 `createTime`。
- 账号或有效审核范围变化后，按 `userId` 和对应的 `*ReviewScope` 重新建立提醒基线。

## 3. 待审评论与留言

<a id="mobile-review"></a>

### 3.1 分页查询待审评论

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/comments`
>
> 请求方式：`GET`
>
> 接口描述：按创建时间和数值 ID 依次降序读取待审评论。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:comment:query`（ALL/SELF））

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | integer | 否 | 1～100000，默认 1 |
| `pageSize` | integer | 否 | 1～50，默认 20 |

请求参数样例： `GET /api/v1/mobile-admin/review/comments?page=1&pageSize=20`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `scope` | string | 是 | ALL 或 SELF，SELF 仅本人文章 |
| `canReview` | boolean | 是 | 是否可审核，范围同[工作台摘要](#mobile-summary) |
| `items` | object | 是 | [分页对象](API.md#pagination) |
| \|- `page` | integer | 是 | 请求页码 |
| \|- `pageSize` | integer | 是 | 每页条数 |
| \|- `total` | string | 是 | 总记录数 |
| \|- `totalPages` | string | 是 | 总页数 |
| \|- `records` | object[] | 是 | 当前页记录 |
| \|- `id` | string | 是 | 评论 ID |
| \|- `createTime` | string | 是 | UTC 创建时间 |
| \|- `nickname` | string／null | 是 | 作者昵称 |
| \|- `avatar` | string／null | 是 | 作者头像 |
| \|- `preview` | string | 是 | 最多 180 字 |
| \|- `secret` | boolean | 是 | 固定为 `false` |

响应数据样例：

```json
{
  "scope": "SELF",
  "canReview": true,
  "items": {
    "page": 1,
    "pageSize": 20,
    "total": "1",
    "totalPages": "1",
    "records": [
      {
        "id": "201",
        "createTime": "2026-01-02T08:00:00.000Z",
        "nickname": "小林",
        "avatar": null,
        "preview": "谢谢分享",
        "secret": false
      }
    ]
  }
}
```

#### 补充说明

- Android 按菜单和查询权限开放入口。只接受分页参数，不支持状态筛选。总数和记录在同一只读事务读取，超末页保留请求页码并返回空记录。
- 可审核时取查询和审核范围交集。只读时 `canReview` 为 `false`，按查询范围返回。

### 3.2 分页查询待审留言

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/messages`
>
> 请求方式：`GET`
>
> 接口描述：按创建时间和数值 ID 依次降序读取待审留言。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:message:query`（ALL））

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | integer | 否 | 1～100000，默认 1 |
| `pageSize` | integer | 否 | 1～50，默认 20 |

请求参数样例： `GET /api/v1/mobile-admin/review/messages?page=1&pageSize=20`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `scope` | string | 是 | 仅 ALL |
| `canReview` | boolean | 是 | 是否可审核，范围同[工作台摘要](#mobile-summary) |
| `items` | object | 是 | [分页对象](API.md#pagination) |
| \|- `page` | integer | 是 | 请求页码 |
| \|- `pageSize` | integer | 是 | 每页条数 |
| \|- `total` | string | 是 | 总记录数 |
| \|- `totalPages` | string | 是 | 总页数 |
| \|- `records` | object[] | 是 | 当前页记录 |
| \|- `id` | string | 是 | 留言 ID |
| \|- `createTime` | string | 是 | UTC 创建时间 |
| \|- `nickname` | string／null | 是 | 作者昵称 |
| \|- `avatar` | string／null | 是 | 作者头像 |
| \|- `preview` | string／null | 是 | 最多 180 字，私密时为 `null` |
| \|- `secret` | boolean | 是 | 是否私密，回复继承私密范围 |

响应数据样例：

```json
{
  "scope": "ALL",
  "canReview": false,
  "items": {
    "page": 1,
    "pageSize": 20,
    "total": "1",
    "totalPages": "1",
    "records": [
      {
        "id": "201",
        "createTime": "2026-01-02T08:00:00.000Z",
        "nickname": "小林",
        "avatar": null,
        "preview": null,
        "secret": true
      }
    ]
  }
}
```

#### 补充说明

- Android 按菜单和查询权限开放入口。只接受分页参数，不支持状态筛选。总数和记录在同一只读事务读取，超末页保留请求页码并返回空记录。
- 查询 ALL、审核 SELF 时仍可只读浏览。私密留言及其私密回复显示 `secret: true` 和 `preview: null`，仅获准的详情或对话返回私密正文。

<a id="mobile-reuse"></a>

## 4. 管理端共享接口

### 4.1 本人信息、审核与文章

手机登录、退出、工作台摘要和待审列表使用上面的 8 条专用接口。其余请求使用下列共享接口，字段和响应示例见[管理端接口索引](API_INDEX.md#index-admin)。

| 功能 | 方法与完整路径 | 调用说明 |
| --- | --- | --- |
| 查询本人资料 | `GET /api/v1/admin/me` | 返回本人资料。 |
| 查询本人有效角色与权限 | `GET /api/v1/admin/me/capabilities` | 保留逐项 ALL/SELF 范围。 |
| 查询本人可访问菜单树 | `GET /api/v1/admin/me/menus` | 沿用本人可见菜单树。 |
| 查询评论详情 | `GET /api/v1/admin/comments/{commentId}` | 保留文章作者范围。 |
| 查询评论对话 | `GET /api/v1/admin/comments/{commentId}/conversation` | 保留当前节点定位及分页。 |
| 查询留言详情 | `GET /api/v1/admin/messages/{id}` | 保留私密留言权限。 |
| 查询留言对话 | `GET /api/v1/admin/messages/{id}/conversation` | 保留当前节点定位及分页。 |
| 审核评论 | `PUT /api/v1/admin/comments/batch-review` | 服务端同时核对查询、审核权限及文章范围。 |
| 审核留言 | `PUT /api/v1/admin/messages/batch-review` | 查询和审核均须 ALL。 |
| 回复留言 | `POST /api/v1/admin/messages/{id}/replies` | 查询和审核均须 ALL，保留私密范围与回复超时核对。 |
| 分页查询文章 | `GET /api/v1/admin/articles` | 正常列表传 trash=0，回收站传 trash=1。可组合提交 keyword、status、visibility、categoryId、tagId、authorId。 |
| 读取文章详情 | `GET /api/v1/admin/articles/{articleId}` | 保留访问范围。 |
| 创建草稿 | `POST /api/v1/admin/articles` | 从 `data.articleId` 读取草稿 ID，用于后续编辑。 |
| 保存文章 | `PUT /api/v1/admin/articles/{articleId}` | 完整提交正文；线上更新复核发布权。 |
| 发布或下架文章 | `PUT /api/v1/admin/articles/batch-status` | 提交 `ids` 和 `status`。 |
| 上传文章图片 | `POST /api/v1/admin/files` | 正文插图通过编辑器上传，封面通过文章设置上传。提交 file 和 ARTICLE_IMAGE 或 ARTICLE_COVER，保留图片校验和共享限流。 |
| 读取文章附件 | `GET /api/v1/admin/articles/{articleId}/files/{fileId}/content` | 核对文章及文件权限、引用关系，同源读取并禁止重定向。 |
| 查询分类选项 | `GET /api/v1/admin/categories` | 通过 page、pageSize 分页，可按 keyword 和 status 筛选，从 data.records 读取选项。 |
| 查询标签选项 | `GET /api/v1/admin/tags` | 通过 page、pageSize 分页，可按 keyword 筛选，从 data.records 读取选项。 |

共享路由核对手机会话固定期限、撤销、账号启用及 `admin:access`，然后执行业务权限和数据范围检查。手机写入必须带 `X-Expected-User-Id`，读取提供时也核对。缺少写入预期账号或预期账号不符时返回 `409/SESSION_ACCOUNT_CHANGED`，无效或被撤销的 Bearer 返回 `401/UNAUTHENTICATED`。同一共享请求携带 `Authorization` 和本站网页登录 Cookie 时返回 `400/VALIDATION_ERROR`。网页继续使用 Cookie 及写入来源校验。共享响应为 `Cache-Control: no-store`。

网页认证、OAuth 回调和安全上报使用各自的入口。手机原生只向预设管理站发送凭据。

### 4.2 其他已开放手机会话的入口

- 本人资料　`PATCH /api/v1/admin/me/profile`
- 第 6 步分类管理接口（`GET /api/v1/admin/categories/detail/{categoryId}`、`PUT /api/v1/admin/categories/update/{categoryId}`、`POST /api/v1/admin/categories/add`、`PUT /api/v1/admin/categories/BatchUpdateStatus`、`POST /api/v1/admin/categories/BatchDelete`、`GET /api/v1/admin/categories/sort-order`、`PUT /api/v1/admin/categories/BatchUpdateSortOrder`）
- 第 7 步内容管理接口（均以 `/api/v1/admin` 为前缀）：
  - 文章回收站：`POST /articles/batch-recycle`、`POST /articles/batch-restore`、`POST /articles/batch-permanent-delete`
  - 标签管理：`POST /tags/add`、`GET /tags/detail/{tagId}`、`PUT /tags/update/{tagId}`、`POST /tags/BatchDelete`
  - 评论与留言：`GET /comments`、`POST /comments/batch-delete`、`GET /messages`、`POST /messages/batch-delete`。两个列表仅在筛选根节点时传 `parentId=0`，其余情况省略该参数。
  - 友链管理：`GET/POST /links`、`GET/PUT /links/{linkId}`、`PUT /links/batch-status`、`POST /links/batch-delete`、`GET/PUT /links/sort-order`
  - 文件管理：`GET /files`、`GET /files/{fileId}`、`POST /files/display-images`、`GET /files/{fileId}/content`、`POST /files/batch-delete`
    - 上传 SONG 后用文件 ID [查询音频缓存](API_ADMIN.md#audio-metadata)（`GET /files/{fileId}/audio-metadata`，需 `blog:file:query`）。[重新解析](API_ADMIN.md#audio-metadata-reparse)（`POST /files/{fileId}/audio-metadata/reparse`）还需 `blog:file:upload`
    - 试听本站音频使用 `GET /api/v1/admin/files/{fileId}/content`，每次分段请求都携带手机 Bearer 和 `Range`。响应头包含 `Accept-Ranges: bytes`。按 206 的 `Content-Range` 定位音频，200 表示完整文件，416 表示当前范围不可读。不要向外链发送管理站凭据。
  - 背景音乐：`GET/POST /music`、`GET/PUT /music/{id}`、`PUT /music/batch-status`、`POST /music/batch-delete`、`GET/PUT /music/sort-order`
    - 列表和详情返回可空的 `album`、只读的 `audioFileId` 和数组 `overrideFields`。创建和修改都须提交 `album`（可为 null）和完整的 `overrideFields` 数组，详见[覆盖规则](API_ADMIN.md#music-overrides)。
  - 邮件订阅：`GET /rss-subscriptions`、`GET /rss-subscriptions/{id}`、`PUT /rss-subscriptions/batch-status`、`POST /rss-subscriptions/batch-delete`

第 8 步开放以下站点、简历与统计接口。

- 站点配置　`GET /api/v1/admin/configs`、`GET/PUT /api/v1/admin/configs/{configKey}`
- 站长资料　`GET/PUT /api/v1/admin/home/profile`
- 社交链接　`GET/POST /api/v1/admin/home/social-links`、`GET/PUT /api/v1/admin/home/social-links/{id}`、`PUT /api/v1/admin/home/social-links/batch-status`、`POST /api/v1/admin/home/social-links/batch-delete`、`GET/PUT /api/v1/admin/home/social-links/sort-order`
- 简历经历　`GET/POST /api/v1/admin/cv/experiences`、`GET/PUT /api/v1/admin/cv/experiences/{id}`、`PUT /api/v1/admin/cv/experiences/batch-status`、`POST /api/v1/admin/cv/experiences/batch-delete`、`GET/PUT /api/v1/admin/cv/experiences/sort-order`
- 简历技能　`GET/POST /api/v1/admin/cv/skills`、`GET/PUT /api/v1/admin/cv/skills/{id}`、`PUT /api/v1/admin/cv/skills/batch-status`、`POST /api/v1/admin/cv/skills/batch-delete`、`GET/PUT /api/v1/admin/cv/skills/sort-order`
- 六项统计报表　`GET /api/v1/admin/statistics/overview|page-views|visitors|provinces|articles|referers`
- 访客管理　`GET /api/v1/admin/visitors`、`GET /api/v1/admin/visitors/{id}`、`PUT /api/v1/admin/visitors/batch-block|batch-unblock`、`POST /api/v1/admin/visitors/batch-delete`
- 浏览记录　`GET /api/v1/admin/page-views`、`POST /api/v1/admin/page-views/batch-delete`

<a id="mobile-system"></a>

### 4.3 系统管理与本人设置

以下路径均从 `/api/v1/admin` 起算。手机沿用共享 Bearer、预期账号、业务权限规则。批量操作遵循[统一约定](API_ADMIN.md#admin-batch)。普通批量请求提交 `ids` 和接口要求的业务字段，无需逐条读取详情。

| 页面 | 本步共享入口 |
| --- | --- |
| 用户管理 | `GET/POST /users`、`GET/PUT /users/{userId}`、`POST /users/{userId}/email-change-code`、`PUT /users/{userId}/roles`、`PUT /users/batch-enable`、`PUT /users/batch-disable`、`POST /users/batch-delete` |
| 手机会话 | `GET /users/{userId}/mobile-sessions`、`DELETE /users/{userId}/mobile-sessions/{sessionId}`、`DELETE /users/{userId}/sessions` |
| 角色管理 | `GET/POST /roles`、`GET/PUT /roles/{roleId}`、`PUT /roles/{roleId}/grants`、`PUT /roles/batch-status`、`POST /roles/batch-delete` |
| 权限字典 | `GET/POST /permissions`、`GET/PUT /permissions/{permissionId}`、`PUT /permissions/batch-status`、`POST /permissions/batch-delete` |
| 菜单管理 | `GET/POST /menus`、`GET/PUT /menus/{menuId}`、`GET/PUT /menus/sort-order`、`PUT /menus/batch-status`、`POST /menus/batch-delete` |
| 操作日志 | `GET /operation-logs`、`GET /operation-logs/{id}`、`GET /operation-logs/types`、`POST /operation-logs/batch-delete` |
| 本人设置 | `PATCH /me/profile`、`POST /me/email-change-code`、`PUT/DELETE /me/password`、`GET /me/oauth-bindings`、`DELETE /me/oauth-bindings/{source}` |

[操作类型字典](API_ADMIN.md#operation-log-types)要求 `sys:log:query` 的 ALL 范围。手机用返回的 `code` 和 `label` 生成筛选项及列表、详情的操作名称，并按类型码显示与 Web 管理端一致的浅色、深色标签。未知类型以中性色显示原始类型码。

[用户会话](API_ADMIN.md#admin-user-sessions)三个接口均要求 `sys:user:update` 权限，使用服务端返回的会话摘要定位单台设备（目标会话不存在返回 `404/NOT_FOUND`），按设备或全账号撤销后重新查询。

角色的 ALL/SELF 通过角色资料保存。授权页分别读取角色详情、菜单树和权限字典，提交完整的 `permissionIds` 与 `menuIds`。同父节点排序的读写都传相同 `parentId`，根级省略。

清理操作日志只发送 `ids`，清理事务另记本次审计。其他字段、权限及失败语义见[管理端接口](API_ADMIN.md)与[后台统一操作](API_ADMIN.md#admin-batch)。

邮箱验证码按用户与新邮箱核对，过期、错误或重复使用返回 `EMAIL_CODE_INVALID`。密码设置、清除或解除第三方绑定依赖最近五分钟的认证（认证超时或要求 OAuth 认证但当前认证方式不满足时返回 `403/REAUTH_REQUIRED`），手机账密与邮箱会话可用于已有密码或已有绑定的操作。已有密码时修改或清除密码须验证当前密码，尚无密码时清除密码返回 `409/STATE_CONFLICT`；无密码账号首次设置密码需在网页端通过近期 OAuth 认证后完成。服务端拒绝清除最后一种可用登录方式，返回 `409/LAST_LOGIN_METHOD`。密码及解绑成功会撤销账号的全部会话，App 回到登录页；资料变更后 App 重新读取本人、权限与菜单。

退出或换号时清除旧账号的提醒和桌面摘要。桌面数字开关按站点与用户保存，换号读取当前账号的设置。

### 4.4 第三方账号绑定入口

App 账号设置可查询和解除已有绑定。新增绑定请在网页管理端的账号设置中完成。

### 4.5 统计报表

查询含首尾日期，`end` 必须早于 `begin` 加 10 年。重置时恢复最近 7 天和全部站点。

| 查询区间 | 趋势响应 `granularity` |
| --- | --- |
| 最多 367 天 | `day` |
| 超过 367 天且不足 3 年 | `month` |
| 3 年至 10 年 | `year` |

图表和数据表均按返回周期展示。首尾周期仅统计所选日期，后端按周期去重统计独立访客数（UV）。
