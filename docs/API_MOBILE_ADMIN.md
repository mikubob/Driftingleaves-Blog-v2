# Android 手机后台接口

[接口索引](API_INDEX.md#index-mobile-admin) · [公共约定](API.md) · [管理端接口](API_ADMIN.md) · [共享路由迁移表](#mobile-reuse)

[认证与会话](#mobile-captcha) · [本人信息与权限](#mobile-me) · [工作台摘要](#mobile-summary) · [评论与留言](#mobile-review) · [文章管理与附件](#mobile-articles)

- 原生客户端通过 HTTPS 访问 `/api/v1/mobile-admin`，只向预设管理站发送凭据。响应均使用 `Cache-Control: no-store`。
- 除公开入口外，发送 `Authorization: Bearer <手机会话令牌>`。只接受手机后台签发的令牌，固定有效七天，读取不会续期。服务端每次检查账号启用状态及 `admin:access`。
- 已登录写请求必须带 `X-Expected-User-Id`，读取时可选，提供即核对。Android 请求待审列表及文章列表、详情时均发送该头。账号和资源 ID 一律保留十进制字符串。
- 默认成功为 `200/OK`，创建为 `201/OK`。JSON 响应样例只展示 `data`，部分样例只列出主要字段。详情返回的 `X-Revision` 含双引号，提交时原样保留。

| HTTP | [错误码](API.md#errors) | 原因 |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | 参数或分页不合规 |
| 401 | `UNAUTHENTICATED` | 凭据缺失、过期、已撤销或来自其他端 |
| 403 | `ACCOUNT_DISABLED` | 账号停用 |
| 403 | `FORBIDDEN` | 失去后台访问权或业务权限不足 |
| 409 | `SESSION_ACCOUNT_CHANGED` | 写入缺少预期账号，或所传账号与会话不符 |
| 412 | `REVISION_CONFLICT` | 提交的版本已过期 |
| 428 | `PRECONDITION_REQUIRED` | 需要版本校验的请求缺少版本（格式错误返回 `400/VALIDATION_ERROR`，过期返回 `412/REVISION_CONFLICT`） |

## 1. 认证与会话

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

## 2. 本人信息与权限

<a id="mobile-me"></a>

### 2.1 查询本人资料

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/me`
>
> 请求方式：`GET`
>
> 接口描述：读取当前会话所属账号的资料。
>
> 访问权限：手机 Bearer（`admin:access`）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：无

参数说明：无

请求参数样例： `GET /api/v1/mobile-admin/me`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。字段见[后台本人资料](API_ADMIN.md#admin-api-8)。

响应数据样例：

```json
{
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
```

<a id="mobile-capabilities"></a>

### 2.2 查询本人有效角色与权限

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/me/capabilities`
>
> 请求方式：`GET`
>
> 接口描述：查询有效角色、权限及各权限的数据范围。
>
> 访问权限：手机 Bearer（`admin:access`）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例： `GET /api/v1/mobile-admin/me/capabilities`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。字段见[后台本人有效角色与权限](API_ADMIN.md#admin-api-12)。

响应数据样例：

```json
{
  "roleCodes": [
    "EDITOR"
  ],
  "permissionCodes": [
    "admin:access",
    "blog:article:query"
  ],
  "dataScopes": {
    "admin:access": "ALL",
    "blog:article:query": "SELF"
  }
}
```

#### 补充说明

- 每项权限都有自己的数据范围。ALL 表示全部，SELF 表示仅限本人。请逐项读取，不能用一个范围代表整个账号。

<a id="mobile-menus"></a>

### 2.3 查询本人可访问菜单树

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/me/menus`
>
> 请求方式：`GET`
>
> 接口描述：读取当前账号可见的菜单树。
>
> 访问权限：手机 Bearer（`admin:access`）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例： `GET /api/v1/mobile-admin/me/menus`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。返回菜单节点数组，节点字段见[后台菜单树](API_ADMIN.md#admin-api-13)。

响应数据样例：

```json
[
  {
    "menuId": "5",
    "parentId": null,
    "menuName": "文章管理",
    "children": []
  }
]
```

#### 补充说明

- 沿用 [Web 后台](API_ADMIN.md#admin-api-13)的菜单筛选。Android 只将已注册且有权访问的入口映射为本地页签。

## 3. 工作台摘要

<a id="mobile-summary"></a>

### 3.1 查询工作台摘要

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

## 4. 待审评论与留言审核

<a id="mobile-review"></a>

### 4.1 分页查询待审评论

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

### 4.2 分页查询待审留言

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

<a id="mobile-review-detail"></a>

### 4.3 查询评论详情

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/comments/{id}`
>
> 请求方式：`GET`
>
> 接口描述：读取选中评论的正文及审核所需版本。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:comment:query`（ALL/SELF））
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 选中的评论 ID |

请求参数样例： `GET /api/v1/mobile-admin/review/comments/201`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。字段见[后台评论详情](API_ADMIN.md#api-64)。

响应数据样例：

```json
{
  "commentId": "201",
  "parentId": null,
  "content": "谢谢分享",
  "status": 0
}
```

#### 补充说明

- SELF 仅限本人文章。目标不存在或超出范围返回 `404/NOT_FOUND`。

### 4.4 查询评论对话

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/comments/{id}/conversation`
>
> 请求方式：`GET`
>
> 接口描述：读取根评论及整组对话中当前页的回复。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:comment:query`（ALL/SELF））

#### 请求参数

参数格式：路径参数 + queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 选中的评论 ID |
| `page` | integer | 否 | 1～100000，省略时定位选中节点所在页 |
| `pageSize` | integer | 否 | 1～50，默认 20 |

请求参数样例： `GET /api/v1/mobile-admin/review/comments/201/conversation?pageSize=20`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。复用[后台评论对话](API_ADMIN.md#admin-comments-conversation)。`root` 为根节点，[分页字段](API.md#pagination)中的 `records` 只含回复。

响应数据样例：

```json
{
  "root": {
    "commentId": "201",
    "parentId": null,
    "content": "谢谢分享",
    "status": 0
  },
  "page": 1,
  "pageSize": 20,
  "total": "0",
  "totalPages": "0",
  "records": []
}
```

#### 补充说明

- SELF 仅限本人文章。目标不存在或超出范围返回 `404/NOT_FOUND`。
- 回复按创建时间、数值 ID 依次升序。审核版本从单条详情读取。

### 4.5 查询留言详情

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/messages/{id}`
>
> 请求方式：`GET`
>
> 接口描述：读取选中留言的正文及审核所需版本。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:message:query`（ALL））
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 选中的留言 ID |

请求参数样例： `GET /api/v1/mobile-admin/review/messages/201`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。字段见[后台留言详情](API_ADMIN.md#api-116)。

响应数据样例：

```json
{
  "messageId": "201",
  "parentId": null,
  "content": "谢谢分享",
  "status": 0
}
```

#### 补充说明

- 目标不存在返回 `404/NOT_FOUND`。私密正文仅向获准账号返回。

### 4.6 查询留言对话

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/messages/{id}/conversation`
>
> 请求方式：`GET`
>
> 接口描述：读取根留言及整组对话中当前页的回复。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:message:query`（ALL））

#### 请求参数

参数格式：路径参数 + queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 选中的留言 ID |
| `page` | integer | 否 | 1～100000，省略时定位选中节点所在页 |
| `pageSize` | integer | 否 | 1～50，默认 20 |

请求参数样例： `GET /api/v1/mobile-admin/review/messages/201/conversation?pageSize=20`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。复用[后台留言对话](API_ADMIN.md#admin-messages-conversation)。`root` 为根节点，[分页字段](API.md#pagination)中的 `records` 只含回复。

响应数据样例：

```json
{
  "root": {
    "messageId": "201",
    "parentId": null,
    "content": "谢谢分享",
    "status": 0
  },
  "page": 1,
  "pageSize": 20,
  "total": "0",
  "totalPages": "0",
  "records": []
}
```

#### 补充说明

- 目标不存在返回 `404/NOT_FOUND`。私密正文仅向获准账号返回。
- 回复按创建时间、数值 ID 依次升序。审核版本从单条详情读取。

<a id="mobile-review-write"></a>

### 4.7 审核评论

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/comments/batch-review`
>
> 请求方式：`PUT`
>
> 接口描述：通过或驳回指定评论，单条也提交数组。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:comment:query` + `blog:comment:review`（逐项检查 ALL/SELF 文章范围））
>
> 版本校验：逐项提交单条详情返回的版本 `revision`（带双引号的 64 位小写十六进制 SHA-256 摘要，JSON 中转义双引号；禁止携带 `If-Revision` 请求头或查询参数）

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |
| `items` | object[] | 是 | 1～100 个目标，ID 不重复 |
| \|- `id` | string | 是 | 目标 ID |
| \|- `revision` | string | 是 | 带双引号的 64 位小写十六进制当前版本 |
| `status` | integer | 是 | 1 通过，2 驳回 |

请求参数样例：

`X-Expected-User-Id: 12`

```json
{
  "items": [
    {
      "id": "201",
      "revision": "\"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\""
    }
  ],
  "status": 1
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `items` | object[] | 是 | 按提交顺序返回更新结果 |
| \|- `id` | string | 是 | 目标 ID |
| \|- `revision` | string | 是 | 更新后的版本 |

响应数据样例：

```json
{
  "items": [
    {
      "id": "201",
      "revision": "\"fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210\""
    }
  ]
}
```

#### 补充说明

- 状态写入与成功审计在同一事务完成。驳回父评论后，后代审核状态保持不变，公开查询隐藏整个分支。
- 禁止携带 `If-Revision` 头或查询参数（返回 `400/VALIDATION_ERROR`）；缺少版本返回 `428/PRECONDITION_REQUIRED`，格式错误返回 `400/VALIDATION_ERROR`。遇到 `412/REVISION_CONFLICT`，重新读取详情和对话，等待操作者确认后再提交新版本。

### 4.8 审核留言

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/messages/batch-review`
>
> 请求方式：`PUT`
>
> 接口描述：通过或驳回指定留言，单条也提交数组。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:message:query` + `blog:message:review`（均为 ALL））
>
> 版本校验：逐项提交单条详情返回的版本 `revision`（带双引号的 64 位小写十六进制 SHA-256 摘要，JSON 中转义双引号；禁止携带 `If-Revision` 请求头或查询参数）

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |
| `items` | object[] | 是 | 1～100 个目标，ID 不重复 |
| \|- `id` | string | 是 | 目标 ID |
| \|- `revision` | string | 是 | 带双引号的 64 位小写十六进制当前版本 |
| `status` | integer | 是 | 1 通过，2 驳回 |

请求参数样例：

`X-Expected-User-Id: 12`

```json
{
  "items": [
    {
      "id": "201",
      "revision": "\"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\""
    }
  ],
  "status": 1
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `items` | object[] | 是 | 按提交顺序返回更新结果 |
| \|- `id` | string | 是 | 目标 ID |
| \|- `revision` | string | 是 | 更新后的版本 |

响应数据样例：

```json
{
  "items": [
    {
      "id": "201",
      "revision": "\"fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210\""
    }
  ]
}
```

#### 补充说明

- 状态写入与成功审计在同一事务完成。
- 禁止携带 `If-Revision` 头或查询参数（返回 `400/VALIDATION_ERROR`）；缺少版本返回 `428/PRECONDITION_REQUIRED`，格式错误返回 `400/VALIDATION_ERROR`。遇到 `412/REVISION_CONFLICT`，重新读取详情和对话，等待操作者确认后再提交新版本。

<a id="mobile-review-reply"></a>

### 4.9 回复留言

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/review/messages/{id}/replies`
>
> 请求方式：`POST`
>
> 接口描述：以当前账号回复指定留言并继承私密范围。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:message:query` + `blog:message:review`（均为 ALL））
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |
| `id` | string | 是 | [Path] 被回复的留言 ID |
| `content` | string | 是 | 去除首尾空白后 1～2000 字符 |
| `contentFormat` | integer | 是 | 0 纯文本，1 Markdown |
| `notifyReply` | integer | 是 | 0 不通知，1 通知 |

请求参数样例：

`X-Expected-User-Id: 12`

```json
{
  "content": "已收到，谢谢。",
  "contentFormat": 0,
  "notifyReply": 0
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。返回新留言，字段见[后台留言详情](API_ADMIN.md#api-116)。

响应数据样例：

```json
{
  "messageId": "302",
  "parentId": "301",
  "content": "已收到，谢谢。",
  "contentFormat": 0,
  "status": 1
}
```

#### 补充说明

- Android 发送纯文本，两个设置均为 0。服务端检查目标和祖先是否允许回复，记录回复者。状态冲突返回 `409/STATE_CONFLICT`。
- 超时后保留提交内容，重读对话，核对发送前后新增的同作者、同目标、同正文回复，避免重复提交。

## 5. 文章管理与附件

<a id="mobile-articles"></a>

### 5.1 分页查询文章

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/articles`
>
> 请求方式：`GET`
>
> 接口描述：分页查询正常文章，不含回收站。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:article:query`（ALL/SELF））

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | integer | 否 | 1～100000，默认 1 |
| `pageSize` | integer | 否 | 1～100，默认 10 |
| `keyword` | string | 否 | 搜索关键词，去首尾空白后须为 1～100 个 Unicode 字符，不接受空白值 |
| `status` | integer | 否 | 0 草稿，1 已发布，2 已下架 |

请求参数样例： `GET /api/v1/mobile-admin/articles?page=1&pageSize=10&status=0`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。分页结构与[后台文章列表](API_ADMIN.md#api-40)一致，`records` 为文章摘要数组。

响应数据样例：

```json
{
  "page": 1,
  "pageSize": 10,
  "total": "1",
  "totalPages": "1",
  "records": [
    {
      "articleId": "101",
      "authorId": "12",
      "title": "第一片落叶",
      "slug": "first-leaf",
      "status": 0
    }
  ]
}
```

### 5.2 读取文章详情

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/articles/{articleId}`
>
> 请求方式：`GET`
>
> 接口描述：读取文章全文、设置和当前版本。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:article:query`（ALL/SELF））
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | [Path] 文章 ID |

请求参数样例： `GET /api/v1/mobile-admin/articles/101`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。返回完整的[文章详情](API_ADMIN.md#api-41)。

响应数据样例：

```json
{
  "articleId": "101",
  "authorId": "12",
  "title": "第一片落叶",
  "slug": "first-leaf",
  "status": 0,
  "markdownContent": "你好。"
}
```

#### 补充说明

- 与[后台文章详情](API_ADMIN.md#api-41)一致，不存在或超出查询范围返回 `404/NOT_FOUND`。

<a id="mobile-article-save"></a>

### 5.3 创建草稿

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/articles`
>
> 请求方式：`POST`
>
> 接口描述：以当前账号创建草稿并取得文章 ID。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:article:create`）
>
> 成功状态：`201 Created`
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |
| `title` | string | 是 | 去首尾空白，1～200 字符 |
| `slug` | string | 是 | 去首尾空白，≤200，ASCII 连字符分词、区分大小写唯一；回收站占用 |
| `summary` | string | 否 | 去首尾空白，0～500 字符，默认空串，不可 null |
| `categoryId` | string／null | 否 | 默认 null，非 null 必须存在 |
| `coverUrl` | string／null | 否 | 去首尾空白（空白转 null），URL ≤2048，默认 null；创建时不能引用本站文章附件 |
| `articleType` | integer | 否 | 1 原创、2 转载、3 翻译，默认 1 |
| `originalUrl` | string／null | 否 | 去首尾空白（空白转 null），URL ≤2048，默认 null；非空时（含原创）须通过 URL 校验，转载/翻译必填 |
| `visibility` | integer | 否 | 1 公开、2 私密，默认 1 |
| `isTop` | integer | 否 | 0/1，默认 0 |
| `allowComment` | integer | 否 | 0/1，默认 1 |
| `markdownContent` | string | 是 | UTF-8 ≤1 MiB（超限返回 `413/PAYLOAD_TOO_LARGE`）；草稿可空串，发布须非空白；拒绝 htmlContent |
| `tagIds` | string[] | 否 | ≤20 个，不重复且全部存在，默认 [] |

请求参数样例：

`X-Expected-User-Id: 12`

```json
{
  "title": "第一片落叶",
  "slug": "first-leaf",
  "markdownContent": "你好。"
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。返回完整的[文章详情](API_ADMIN.md#api-41)。响应头含 `Location: /api/v1/mobile-admin/articles/{articleId}`。

响应数据样例：

```json
{
  "articleId": "101",
  "authorId": "12",
  "title": "第一片落叶",
  "slug": "first-leaf",
  "status": 0,
  "markdownContent": "你好。"
}
```

#### 补充说明

- 创建和保存沿用[网页创建草稿](API_ADMIN.md#api-42)及[完整保存](API_ADMIN.md#api-43)的校验、事务、并发与审计规则。取得文章 ID 后再引用本站附件。

### 5.4 保存文章

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/articles/{articleId}`
>
> 请求方式：`PUT`
>
> 接口描述：完整保存标题、正文、标签和文章设置。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:article:update`（ALL/SELF），线上文章还需 `blog:article:publish` 及对应范围）
>
> 版本校验：请求携带 `If-Revision`，响应返回最新 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |
| `articleId` | string | 是 | [Path] 文章 ID |
| `If-Revision` | string | 是 | [Header] 原样传回详情版本（带双引号的 64 位小写十六进制 SHA-256 摘要） |
| `title` | string | 是 | 去首尾空白，1～200 字符 |
| `slug` | string | 是 | 去首尾空白，≤200，ASCII 连字符分词、区分大小写唯一；回收站占用 |
| `summary` | string | 是 | 去首尾空白，0～500 字符，不可 null |
| `categoryId` | string／null | 是 | 非 null 必须存在 |
| `coverUrl` | string／null | 是 | 去首尾空白（空白转 null），URL ≤2048；内部文件只能引用当前文章上下文 |
| `articleType` | integer | 是 | 1 原创、2 转载、3 翻译 |
| `originalUrl` | string／null | 是 | 去首尾空白（空白转 null），URL ≤2048；非空时（含原创）须通过 URL 校验，原创可传 null，转载或翻译必填 |
| `visibility` | integer | 是 | 1 公开、2 私密 |
| `isTop` | integer | 是 | 0/1 |
| `allowComment` | integer | 是 | 0/1 |
| `markdownContent` | string | 是 | UTF-8 ≤1 MiB（超限返回 `413/PAYLOAD_TOO_LARGE`）；草稿可空串，发布须非空白；拒绝 htmlContent |
| `tagIds` | string[] | 是 | ≤20 个，不重复且全部存在，空数组清空关联 |

请求参数样例：

`X-Expected-User-Id: 12`、`If-Revision: "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"`

```json
{
  "title": "第一片落叶",
  "slug": "first-leaf",
  "markdownContent": "你好。",
  "summary": "",
  "categoryId": null,
  "coverUrl": null,
  "articleType": 1,
  "originalUrl": null,
  "visibility": 1,
  "isTop": 0,
  "allowComment": 1,
  "tagIds": []
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。返回完整的[文章详情](API_ADMIN.md#api-41)。

响应数据样例：

```json
{
  "articleId": "101",
  "authorId": "12",
  "title": "第一片落叶",
  "slug": "first-leaf",
  "status": 0,
  "markdownContent": "你好。"
}
```

#### 补充说明

- 线上更新缺少发布权限返回 `403/FORBIDDEN`，超出发布范围返回 `404/NOT_FOUND`。
- 收到 `412/REVISION_CONFLICT` 后保留本机输入，读取最新详情。操作者核对标题、正文和设置并确认合并后，用最新 `X-Revision` 保存。

<a id="mobile-article-publish"></a>

### 5.5 发布或下架文章

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/articles/batch-status`
>
> 请求方式：`PUT`
>
> 接口描述：按提交顺序批量发布或下架文章。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:article:publish`（ALL/SELF））
>
> 版本校验：逐项提交保存或详情返回的版本 `revision`（带双引号的 64 位小写十六进制 SHA-256 摘要，JSON 中转义双引号；禁止携带 `If-Revision` 请求头或查询参数）

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |
| `items` | object[] | 是 | 1～100 个目标，ID 不重复 |
| \|- `id` | string | 是 | 目标 ID |
| \|- `revision` | string | 是 | 带双引号的 64 位小写十六进制当前版本 |
| `status` | integer | 是 | 1 发布，2 下架 |

请求参数样例：

`X-Expected-User-Id: 12`

```json
{
  "items": [
    {
      "id": "101",
      "revision": "\"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\""
    }
  ],
  "status": 1
}
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `items` | object[] | 是 | 按提交顺序返回更新结果 |
| \|- `id` | string | 是 | 目标 ID |
| \|- `revision` | string | 是 | 更新后的版本 |

响应数据样例：

```json
{
  "items": [
    {
      "id": "101",
      "revision": "\"fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210\""
    }
  ]
}
```

#### 补充说明

- 沿用[后台状态条件、首次发布时间及审计规则](API_ADMIN.md#batch-article-status)。任一项失败则整批回滚。禁止携带 `If-Revision` 头或查询参数（返回 `400/VALIDATION_ERROR`）；缺少版本返回 `428/PRECONDITION_REQUIRED`。
- Android 先确认文章和可见范围，保存当前快照，再用保存返回的版本发布。发布失败保留草稿 ID，重试前重读草稿。版本变化时由操作者核对确认。

<a id="mobile-article-images"></a>

### 5.6 上传文章图片

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/article-images`
>
> 请求方式：`POST`
>
> 接口描述：上传一张正文插图或封面。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:file:upload`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`multipart/form-data`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Expected-User-Id` | string | 是 | [Header] 当前账号 ID |
| `file` | file | 是 | 单个非空 PNG、JPEG 或 WebP 文件，最多 10 MiB（超限返回 `413/PAYLOAD_TOO_LARGE`）；清理后文件名非空且 ≤255 个 Unicode 字符，扩展名与真实格式一致，宽高分别 ≤10000、总像素 ≤2500 万且完整可解码 |
| `usage` | string | 是 | `ARTICLE_IMAGE` 正文插图，`ARTICLE_COVER` 封面 |

请求参数样例：

`X-Expected-User-Id: 12`

```text
file=@leaf.png
usage=ARTICLE_IMAGE
```

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。返回上传后的[文件信息](API_ADMIN.md#api-82)，`uploaderId` 为当前账号的 ID。默认开启图片压缩并转为 WebP，`mimeType` 以处理后的实际存储格式为准（保留 `originalName`；关闭压缩时返回原格式如 `image/png`）。

响应数据样例：

```json
{
  "fileId": "501",
  "uploaderId": "12",
  "originalName": "leaf.png",
  "mimeType": "image/webp"
}
```

#### 补充说明

- 沿用后台图片校验和压缩规则，共享每分钟 10 次的上传限流。公开展示图片走[专用上传入口](API_ADMIN.md#display-image-upload)。
- 以 `/api/v1/blog/articles/{articleId}/files/{fileId}/content` 引用图片，完整保存文章时建立关联。保存前用系统选取的本机文件预览。

### 5.7 读取文章附件

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/articles/{articleId}/files/{fileId}/content`
>
> 请求方式：`GET`
>
> 接口描述：内联读取当前文章已引用的附件。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:article:query` + `blog:file:query`（分别检查数据范围））

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | [Path] 文章 ID |
| `fileId` | string | 是 | [Path] 附件 ID |

请求参数样例： `GET /api/v1/mobile-admin/articles/101/files/501/content`

#### 响应数据

参数格式：文件流

参数说明：直接返回附件字节，不包装为 `Result<T>`。响应头包含 `Accept-Ranges: bytes`，单区间返回 206 和 `Content-Range`，无可读字节时返回 416、`Content-Range: bytes */总字节数` 和空正文。移动端分段试听音频附件时，每次请求都要携带 Bearer 凭据和所需范围，如 `Range: bytes=1024-`。

响应数据样例：

```http
HTTP/1.1 200 OK
Content-Type: image/webp
Content-Length: 12345
Content-Disposition: inline; filename="leaf.png"; filename*=UTF-8''leaf.png
X-Content-Type-Options: nosniff
Cache-Control: no-store

<图片字节流>
```

#### 补充说明

- 文件未被该文章引用时返回 `404/NOT_FOUND`。
- Android 只向已配置的 API 源请求当前文章附件，原生层禁用重定向。预览文档只接收临时图片内容，换号或关闭预览后丢弃旧请求结果。

<a id="mobile-article-options"></a>

### 5.8 查询分类选项

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/categories`
>
> 请求方式：`GET`
>
> 接口描述：分页读取编辑页可回填的分类。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:category:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | integer | 否 | 1～100000，默认 1 |
| `pageSize` | integer | 否 | 1～100，默认 10 |

请求参数样例： `GET /api/v1/mobile-admin/categories?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。`records` 为分类数组，每项字段见[后台分类列表](API_ADMIN.md#api-48)。

响应数据样例：

```json
{
  "page": 1,
  "pageSize": 10,
  "total": "1",
  "totalPages": "1",
  "records": [
    {
      "categoryId": "5",
      "categoryName": "随笔",
      "slug": "notes"
    }
  ]
}
```

### 5.9 查询标签选项

#### 基本信息

> 请求路径：`/api/v1/mobile-admin/tags`
>
> 请求方式：`GET`
>
> 接口描述：分页读取编辑页可回填的标签。
>
> 访问权限：手机 Bearer（`admin:access` + `blog:tag:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | integer | 否 | 1～100000，默认 1 |
| `pageSize` | integer | 否 | 1～100，默认 10 |

请求参数样例： `GET /api/v1/mobile-admin/tags?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

参数说明：统一外层 `Result<T>` 见 [API.md](API.md#pagination)，此处只说明 `data`。`records` 为标签数组，每项字段见[后台标签列表](API_ADMIN.md#api-54)。

响应数据样例：

```json
{
  "page": 1,
  "pageSize": 10,
  "total": "1",
  "totalPages": "1",
  "records": [
    {
      "tagId": "7",
      "tagName": "秋天",
      "slug": "autumn"
    }
  ]
}
```

<a id="mobile-reuse"></a>

## 6. 共享 `/api/v1/admin/` 路由迁移表

### 6.1 手机入口与后台入口对照

旧 APK 的 25 条接口中，19 条迁移到已有后台接口，6 条保留手机入口。兼容期内旧 APK 继续使用原路径。下表另含邮箱发码和邮箱登录，共 27 条，其中 8 条保留手机入口。

| 功能 | 当前 Android 接口 | 新版应调用的现有后台接口 | 迁移要求或保留原因 |
| --- | --- | --- | --- |
| 获取图形验证码 | `GET /api/v1/mobile-admin/auth/captcha` | 保留当前手机入口 | 验证码绑定手机用途，与网页验证码隔离。 |
| 用户名密码登录 | `POST /api/v1/mobile-admin/auth/login` | 保留当前手机入口 | 签发手机 Bearer，网页登录签发 Cookie。 |
| 发送邮箱登录验证码 | `POST /api/v1/mobile-admin/auth/email-code` | 手机入口 | 使用手机图形验证码，沿用网页管理端邮箱发码规则。 |
| 邮箱验证码登录 | `POST /api/v1/mobile-admin/auth/email-login` | 手机入口 | 使用新图形验证码和邮件验证码，签发手机 Bearer。 |
| 查询本人资料 | `GET /api/v1/mobile-admin/me` | `GET /api/v1/admin/me` | 保留详情版本。 |
| 查询本人有效角色与权限 | `GET /api/v1/mobile-admin/me/capabilities` | `GET /api/v1/admin/me/capabilities` | 保留逐项 ALL/SELF 范围。 |
| 查询本人可访问菜单树 | `GET /api/v1/mobile-admin/me/menus` | `GET /api/v1/admin/me/menus` | 沿用本人可见菜单树。 |
| 查询工作台摘要 | `GET /api/v1/mobile-admin/summary` | 保留当前手机入口 | 桌面提醒依赖同一时点的计数、范围和待审窗口。 |
| 分页查询待审评论 | `GET /api/v1/mobile-admin/review/comments` | 保留当前手机入口 | 待审队列取查询与审核范围交集；只读账号按查询范围。全状态列表复用 `GET /api/v1/admin/comments`。 |
| 分页查询待审留言 | `GET /api/v1/mobile-admin/review/messages` | 保留当前手机入口 | 待审队列在服务端将私密留言 `preview` 置为 `null` 并返回可审核标记。全状态列表复用 `GET /api/v1/admin/messages`（服务端向有权账号返回完整正文，列表折叠属于客户端展示行为）。 |
| 查询评论详情 | `GET /api/v1/mobile-admin/review/comments/{id}` | `GET /api/v1/admin/comments/{commentId}` | 保留详情版本和文章作者范围。 |
| 查询评论对话 | `GET /api/v1/mobile-admin/review/comments/{id}/conversation` | `GET /api/v1/admin/comments/{commentId}/conversation` | 保留当前节点定位及分页。 |
| 查询留言详情 | `GET /api/v1/mobile-admin/review/messages/{id}` | `GET /api/v1/admin/messages/{id}` | 保留详情版本和私密留言权限。 |
| 查询留言对话 | `GET /api/v1/mobile-admin/review/messages/{id}/conversation` | `GET /api/v1/admin/messages/{id}/conversation` | 保留当前节点定位及分页。 |
| 审核评论 | `PUT /api/v1/mobile-admin/review/comments/batch-review` | `PUT /api/v1/admin/comments/batch-review` | 服务端同时核对查询、审核权限及文章范围。 |
| 审核留言 | `PUT /api/v1/mobile-admin/review/messages/batch-review` | `PUT /api/v1/admin/messages/batch-review` | 查询和审核均须 ALL。 |
| 回复留言 | `POST /api/v1/mobile-admin/review/messages/{id}/replies` | `POST /api/v1/admin/messages/{id}/replies` | 查询和审核均须 ALL，保留私密范围与回复超时核对。 |
| 分页查询文章 | `GET /api/v1/mobile-admin/articles` | `GET /api/v1/admin/articles` | 正常列表传 trash=0，回收站传 trash=1。可组合提交 keyword、status、visibility、categoryId、tagId、authorId。 |
| 读取文章详情 | `GET /api/v1/mobile-admin/articles/{articleId}` | `GET /api/v1/admin/articles/{articleId}` | 保留 X-Revision 和访问范围。 |
| 创建草稿 | `POST /api/v1/mobile-admin/articles` | `POST /api/v1/admin/articles` | 使用后台返回的 Location 和草稿 ID。 |
| 保存文章 | `PUT /api/v1/mobile-admin/articles/{articleId}` | `PUT /api/v1/admin/articles/{articleId}` | 完整提交正文及 If-Revision；线上更新复核发布权。 |
| 发布或下架文章 | `PUT /api/v1/mobile-admin/articles/batch-status` | `PUT /api/v1/admin/articles/batch-status` | 单条也按 items 提交，保留逐项版本。 |
| 上传文章图片 | `POST /api/v1/mobile-admin/article-images` | `POST /api/v1/admin/files` | 正文插图通过编辑器上传，封面通过文章设置上传。提交 file 和 ARTICLE_IMAGE 或 ARTICLE_COVER，保留图片校验和共享限流。 |
| 读取文章附件 | `GET /api/v1/mobile-admin/articles/{articleId}/files/{fileId}/content` | `GET /api/v1/admin/articles/{articleId}/files/{fileId}/content` | 核对文章及文件权限、引用关系，同源读取并禁止重定向。 |
| 查询分类选项 | `GET /api/v1/mobile-admin/categories` | `GET /api/v1/admin/categories` | 按分页读取分类。 |
| 查询标签选项 | `GET /api/v1/mobile-admin/tags` | `GET /api/v1/admin/tags` | 按分页读取标签。 |
| 退出当前设备 | `POST /api/v1/mobile-admin/auth/logout` | 保留当前手机入口 | 仅撤销当前设备 Bearer。 |

共享路由核对手机会话固定期限、撤销、账号启用及 `admin:access`，然后执行业务权限和数据范围检查。手机写入必须带 `X-Expected-User-Id`，读取提供时也核对。缺少写入预期账号或预期账号不符时返回 `409/SESSION_ACCOUNT_CHANGED`，无效或被撤销的 Bearer 返回 `401/UNAUTHENTICATED`。同一共享请求携带 `Authorization` 和本站网页登录 Cookie 时返回 `400/VALIDATION_ERROR`。网页继续使用 Cookie 及写入来源校验。共享响应为 `Cache-Control: no-store`。

后续批次按[管理端接口索引](API_INDEX.md#index-admin)逐项登记方法和路由。网页认证、OAuth 回调、授权码签发和安全上报使用各自原有入口规则。手机原生只向预设管理站发送凭据。

### 6.2 其他已开放手机会话的入口

- 本人资料　`PATCH /api/v1/admin/me/profile`
- 第 6 步分类管理接口（`GET/PUT /api/v1/admin/categories/{categoryId}`、`POST /api/v1/admin/categories`、`PUT /api/v1/admin/categories/batch-status`、`POST /api/v1/admin/categories/batch-delete`、`GET/PUT /api/v1/admin/categories/sort-order`）
- 第 7 步内容管理接口（均以 `/api/v1/admin` 为前缀）：
  - 文章回收站：`POST /articles/batch-recycle`、`POST /articles/batch-restore`、`POST /articles/batch-permanent-delete`
  - 标签管理：`POST /tags`、`GET/PUT /tags/{tagId}`、`POST /tags/batch-delete`
  - 评论与留言：`GET /comments`、`POST /comments/batch-delete`、`GET /messages`、`POST /messages/batch-delete`
  - 友链管理：`GET/POST /links`、`GET/PUT /links/{linkId}`、`PUT /links/batch-status`、`POST /links/batch-delete`、`GET/PUT /links/sort-order`
  - 文件管理：`GET /files`、`GET /files/{fileId}`、`POST /files/display-images`、`GET /files/{fileId}/content`、`POST /files/batch-delete`
    - 试听本站音频使用 `GET /api/v1/admin/files/{fileId}/content`，每次分段请求都携带手机 Bearer 和 `Range`。响应头包含 `Accept-Ranges: bytes`。按 206 的 `Content-Range` 定位音频，200 表示完整文件，416 表示当前范围不可读。不要向外链发送管理站凭据。
  - 背景音乐：`GET/POST /music`、`GET/PUT /music/{id}`、`PUT /music/batch-status`、`POST /music/batch-delete`、`GET/PUT /music/sort-order`
    - 列表和详情增加可空的 `album`、`audioFileId` 和数组 `overrideFields`。音频 ID 只读。传覆盖数组时须同时传专辑，可为 null，详见[覆盖规则](API_ADMIN.md#music-overrides)。
    - 旧表单省略覆盖数组时，标题、歌手、时长、封面和歌词按提交值保存，包括显式清空。未传专辑时创建留空，修改保留原专辑及其覆盖标记。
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

### 6.3 系统管理与本人设置

以下路径均从 `/api/v1/admin` 起算。手机沿用共享 Bearer、预期账号、业务权限和响应版本规则。创建返回 201，资料及完整授权更新提交详情返回的 `If-Revision`，批量状态和删除按统一操作提交显式目标。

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

角色的 ALL/SELF 通过角色资料保存。授权页分别读取角色详情、菜单树和权限字典，按角色版本提交完整的 `permissionIds` 与 `menuIds`。同父节点排序的读写都传相同 `parentId`，根级省略。

清理操作日志只发送 `ids`，清理事务另记本次审计。其他字段、权限及失败语义见[管理端接口](API_ADMIN.md)与[后台统一操作](API_ADMIN.md#admin-batch)。

邮箱验证码按用户与新邮箱核对，过期、错误或重复使用返回 `EMAIL_CODE_INVALID`。密码设置、清除或解除第三方绑定依赖最近五分钟的认证（认证超时或要求 OAuth 认证但当前认证方式不满足时返回 `403/REAUTH_REQUIRED`），手机账密与邮箱会话可用于已有密码或已有绑定的操作。已有密码时修改或清除密码须验证当前密码，尚无密码时清除密码返回 `409/STATE_CONFLICT`；无密码账号首次设置密码需在网页端通过近期 OAuth 认证后完成。服务端拒绝清除最后一种可用登录方式，返回 `409/LAST_LOGIN_METHOD`。密码及解绑成功会撤销账号的全部会话，App 回到登录页；资料变更后 App 重新读取本人、权限与菜单。

退出或换号时清除旧账号的提醒和桌面摘要。桌面数字开关按站点与用户保存，换号读取当前账号的设置。

### 6.4 第三方账号绑定入口

App 账号设置仅查询和解除已有绑定，不再提供跳转浏览器新增绑定的操作。新增绑定在网页管理端账号设置中完成，网页端原有认证、绑定和回调规则保持不变。

### 6.5 统计报表

查询含首尾日期，`end` 必须早于 `begin` 加 10 年。重置时恢复最近 7 天和全部站点。

| 查询区间 | 趋势响应 `granularity` |
| --- | --- |
| 最多 367 天 | `day` |
| 超过 367 天且不足 3 年 | `month` |
| 3 年至 10 年 | `year` |

图表和数据表均按返回周期展示。首尾周期仅统计所选日期，后端按周期去重统计独立访客数（UV）。
