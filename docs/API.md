# DriftingLeavesV2 接口总览与调用指南

[完整接口索引](API_INDEX.md) · [调用须知](#common) · [通用接口](#common-apis) · [限流规则](#request-protection) · [错误码](#errors) · [后端开发约定](API_CONTRACT.md)

所有接口的根路径都是 `/api/v1`，点击端名查看完整路径、参数和响应示例。

| 端 | 路径前缀 | 用途 | HTTP 路由数 |
| --- | --- | --- | ---: |
| [Admin 管理端](API_ADMIN.md#client-admin) | `/api/v1/admin` | 管理内容、用户、权限和站点设置 | 156 |
| [Blog 博客端](API_BLOG.md#client-blog) | `/api/v1/blog` | 阅读文章、评论、留言、订阅和账号设置 | 64 |
| [Home 主页端](API_HOME.md#client-home) | `/api/v1/home` | 展示站长资料和社交链接，记录访问 | 5 |
| [Cv 简历端](API_CV.md#client-cv) | `/api/v1/cv` | 展示资料、经历和技能，记录访问 | 7 |
| [Android 手机后台](API_MOBILE_ADMIN.md) | `/api/v1/mobile-admin` | 查看工作台、审核互动、编辑文章和上传图片 | 27 |

路由按各端文档中的请求方法和路径去重统计（Admin 含 7 类资源的 GET/PUT 手动排序接口，Android 含手机图形验证码接口）。网页端通用图形验证码、未知路由上报和 WebSocket 入口另列。

<a id="common"></a>

## 1. 调用须知（通用协议）

<a id="路径与鉴权"></a>

### 1.1 登录态与权限说明

网页登录成功后，服务端设置 Cookie，浏览器自动保存并随请求发送。Cookie 只对当前域名生效，前端 JavaScript 无法读取。各端登录凭据不能混用，访问或刷新页面不会延长有效期。

| 端 | 登录后如何发送凭据 | 固定有效期 |
| --- | --- | --- |
| Admin | 浏览器发送 `__Host-dl-admin-session` Cookie | 7 天 |
| Blog | 浏览器发送 `__Host-dl-blog-session` Cookie | 3 天 |
| Android | 取登录响应的 `data.token`，设置请求头 `Authorization: Bearer <token>` | 7 天 |

| 接口权限 | 谁可以调用 |
| --- | --- |
| 公开 | 无需登录 |
| 登录本人 | 已登录且账号未被禁用，只操作当前账号 |
| 后台权限 | 账号已启用，具有 `admin:access` 和接口列出的业务权限。`ALL` 可操作全部数据，`SELF` 只能操作本人数据 |

未登录返回 `401`，缺少权限返回 `403`。已有业务权限但目标超出可操作范围时，统一返回 `404`。

**防止切换账号后误提交。** 需要登录的写操作、退出有效会话、发起和完成 OAuth 绑定时，必须在 `X-Expected-User-Id` 请求头传页面当前用户的 ID。漏传或账号不符会返回 `409/SESSION_ACCOUNT_CHANGED`，此时重新读取本端 `/me`，让用户确认账号后再操作，避免自动重发。

读取需要登录的数据时，该请求头可选，传入后会核对账号。Blog 读取讨论、上报访问或申请在线票据时，省略该头就按匿名处理，即使浏览器已有 Cookie。

<a id="oauth-flow"></a>

**安全操作。** 改密码、清除密码、发起第三方账号绑定或解绑，要求最近 5 分钟内成功登录过。收到 `403/REAUTH_REQUIRED` 时先重新登录。OAuth 授权和兑换须在同一浏览器完成，具体步骤见[开发约定](API_CONTRACT.md#oauth-flow)。

**请求来源。** Admin 和 Blog 的网页写请求须来自该端配置的同源站点，Home 和 Cv 的公开接口允许配置范围内的跨域请求。邮件退订和未知路由上报按各自接口要求处理。

<a id="pagination"></a>

### 1.2 统一响应与分页格式

普通 JSON 接口返回 `Result<T>`。查询、更新和删除通常返回 HTTP `200`，创建通常返回 `201`。文件、XML 和 OAuth 跳转见各接口说明。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `code` | string | 成功为 `OK`，失败时按[错误码](#errors)处理 |
| `msg` | string | 可直接展示的提示 |
| `data` | T 或 null | 接口返回的数据。失败或无返回值时为 `null` |
| `errors` | array | 用 `field` 定位输入项，用 `message` 显示原因。没有字段错误时为 `[]` |

**成功示例**（查询结果为空）

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {"page": 1, "pageSize": 10, "total": "0", "totalPages": "0", "records": []},
  "errors": []
}
```

**失败示例**（HTTP 400）

```json
{
  "code": "CAPTCHA_INVALID",
  "msg": "验证码错误或已失效，请重新获取",
  "data": null,
  "errors": []
}
```

分页接口的 `data` 是 `Page<T>`，列表取 `data.records`。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `page` | integer | 当前页码，默认 1，可选 1 至 100000 |
| `pageSize` | integer | 每页条数，默认 10，通常为 1 至 100。评论和留言以各自接口为准 |
| `total` | string | 符合筛选条件的总条数 |
| `totalPages` | string | 总页数，无记录时为 `"0"` |
| `records` | array | 当前页列表，超过末页时返回 `[]`，保留请求页码 |

### 1.3 数据类型与传参规则

| 项目 | 如何传参和读取 |
| --- | --- |
| ID 和大整数 | 业务 ID、大整数计数和文件字节数均用**十进制字符串**，避免 JavaScript 丢失精度。ID 范围为 `"1"` 至 `"9223372036854775807"`，不能补前导零 |
| 时间 | 时间点用 **UTC ISO 8601 / RFC 3339** 格式，如 `2026-10-29T02:00:00.000Z`。前端按本地时区展示，简历日期等按接口说明填写 |
| 请求格式 | GET 参数放在查询串中。JSON 用 `application/json`，上传用 `multipart/form-data`。标明无请求体时不要传 `{}` |
| 字段校验 | 查询参数每项只传一个非空值。未知字段、重复查询参数、重复 JSON 字段、类型或枚举值错误均返回 `400` |
| 更新 | PUT 全量更新，可空字段也要传。PATCH 只修改传入字段，传 `null` 可清空允许为空的字段 |
| 大小限制 | JSON 请求体最多 8 MiB，解码后的 Markdown 正文最多 1 MiB。文件大小见上传接口 |

<a id="group-11"></a>
<a id="file-consistency"></a>

公开端优先使用返回的[固定 CDN 直链](API_CONTRACT.md#public-cdn)，本站附件请使用接口返回的访问路径，文章附件需带上所属文章 ID。公开音乐的 OSS 音频可能返回 302，客户端应跟随跳转。后端文件流响应带 `Accept-Ranges: bytes`，单区间读取返回 206，无法满足的区间返回 416 和空正文。详见[文件引用与访问](API_CONTRACT.md#file-consistency)。

### 1.4 编辑防冲突（`X-Revision` 版本号）

1. **打开编辑页。** 先查详情，保存响应头 `X-Revision` 的完整值，包括两端的双引号。列表里没有每条记录的版本号。
2. **保存修改。** 在请求头 `If-Revision` 中原样传回该值。普通资料更新成功后，用响应中的新版本号继续编辑；手动排序保存成功后不返回新版本号，再次调整前需重新 `GET` 排序列表和版本。
3. **处理失败。** `412` 表示数据已变化，保留草稿，重新读取详情并让用户合并修改。`428` 表示缺少版本号，先查详情补齐再提交。

<a id="transactions"></a>

[后台批量操作](API_ADMIN.md#admin-batch)每次提交 1 至 100 项，单条也用数组。需要版本校验的操作在请求体 `items` 数组中为每项填写 `id` 和 `revision`；评论/留言分支删除、文件删除、浏览明细清理和操作日志清理仅提交 `ids` 数组，不带逐项版本。批量接口均拒绝 `If-Revision` 请求头和额外查询参数。创建请求超时时先查询是否已创建，防止重复提交。哪些改动会一起保存或回滚，见[后端开发约定](API_CONTRACT.md#transactions)。

<a id="common-apis"></a>

## 2. 通用接口与实时在线

<a id="邮箱验证与登录方式"></a>

### 2.1 邮箱登录与验证码

以下网页接口均为公开 POST 请求。先获取[图形验证码](#captcha)，再把图片标识和答案放进请求头。

| 接口 | JSON 请求体示例 | 成功后 |
| --- | --- | --- |
| `/api/v1/blog/auth/email-code` | `{"email":"leaf@example.test","purpose":"LOGIN"}` | 发送登录码，注册时将 `purpose` 改为 `REGISTER` |
| `/api/v1/blog/auth/email-login` | `{"email":"leaf@example.test","emailCode":"012345"}` | 设置 Blog Cookie，返回 `expiresIn` 和 `user` |
| `/api/v1/admin/auth/email-code` | `{"email":"leaf@example.test"}` | 核对账号状态及 `admin:access` 后发送后台登录码 |
| `/api/v1/admin/auth/email-login` | `{"email":"leaf@example.test","emailCode":"012345"}` | 设置 Admin Cookie，返回 `expiresIn` 和 `user` |

- **选登录方式。** 账密登录需要已设置密码。邮箱登录和已绑定的第三方登录无需本站密码，第三方登录也无需图形验证码。登录或发登录码时，邮箱尚未注册时，接口返回 `401/AUTH_FAILED`。
- **发码后换图。** 邮件码是 6 位数字字符串，5 分钟内有效，校验一次就失效。注册、博客登录、后台登录的邮件码不能混用。发送失败返回 `503` 时请稍后重新申请。
- **注册和换邮箱。** 两个网页端注册都要提交 `email` 和 `emailCode`，注册只获得普通会员身份。更换邮箱时先登录，向新邮箱发送验证码，再带上 `emailCode` 保存。

<a id="captcha"></a>

### 2.2 获取图形验证码

| 端 | 方法与路径 | 权限 | 请求参数 |
| --- | --- | --- | --- |
| Admin | `GET /api/v1/admin/auth/captcha` | 公开 | 无 |
| Blog | `GET /api/v1/blog/auth/captcha` | 公开 | 无 |
| [Android](API_MOBILE_ADMIN.md#mobile-captcha) | `GET /api/v1/mobile-admin/auth/captcha` | 公开 | 无 |

| `data` 字段 | 类型 | 必返 | 用途 |
| --- | --- | --- | --- |
| `captchaId` | string | 是 | 43 位验证码标识，提交时传给 `X-Captcha-Id` |
| `imageBase64` | string | 是 | 200 × 80 的 PNG 图片，可直接赋给 `img.src` |
| `expiresIn` | integer | 是 | 有效秒数，固定为 120 |

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "captchaId": "d681988a-cbd0-4ef6-bdec-f84bfa234e16AbCdEfg",
    "imageBase64": "data:image/png;base64,<省略图片内容>",
    "expiresIn": 120
  },
  "errors": []
}
```

注册、账密登录、发送登录或注册邮件码、邮箱登录时，带上 `X-Captcha-Id` 和 `X-Captcha-Code` 两个请求头。后者填图中 6 位数字，保留开头的零。手机验证码和网页验证码不能互用。

<a id="评论和留言的数字题目验证"></a>

### 2.3 获取评论或留言数学题

| 方法与路径 | 权限 | 请求参数 |
| --- | --- | --- |
| `GET /api/v1/blog/auth/math-captcha` | 公开 | 无 |

| `data` 字段 | 类型 | 必返 | 用途 |
| --- | --- | --- | --- |
| `captchaId` | string | 是 | 43 位题目标识，提交时传给 `X-Captcha-Id` |
| `question` | string | 是 | 显示给用户的加、减或乘法题，结果非负 |
| `expiresIn` | integer | 是 | 有效秒数，固定为 120 |

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "captchaId": "b712338a-dbd0-4ef6-cdec-a84bfa234e16HiJkLmo",
    "question": "9 × 9 = ?",
    "expiresIn": 120
  },
  "errors": []
}
```

| 需要答题的接口 | 操作 |
| --- | --- |
| `POST /api/v1/blog/articles/{articleId}/comments` | 发表评论或回复评论 |
| `POST /api/v1/blog/messages` | 发表留言或回复留言 |

把题目标识和答案放入请求头，正文照常提交。上例的 `X-Captcha-Code` 填 `81`，允许 0 至 81 的整数，不补零。后台回复留言无需答题。

**图片和数学题都只能校验一次。** 答错或后续保存失败也要换图、换题。收到 `400/CAPTCHA_INVALID` 时保留已填内容，清空答案并重新获取验证码。

<a id="not-found-protection"></a>

### 2.4 上报未知路由与 IP 自动封禁

| 方法与路径 | 权限 | 请求头 | 请求参数 | 成功响应 |
| --- | --- | --- | --- | --- |
| `POST /api/v1/blog/security/not-found` | 公开 | `Origin` 必须匹配 Blog 来源 | 无查询参数和请求体 | `200`，`data` 为 `null` |
| `POST /api/v1/admin/security/not-found` | 公开 | `Origin` 必须匹配 Admin 来源 | 无查询参数和请求体 | `200`，`data` 为 `null` |

只有前端路由找不到页面时才上报一次，不重试，不传 IP 或网址。未登录跳转无需上报，接口返回的 404 已由服务端计数。来源不符返回 `403/FORBIDDEN`。

同一 IP 在 60 秒内最多累计 20 次，**第 21 次返回 `403/ACCESS_BLOCKED` 并封禁 24 小时**。封禁期间拒绝新的 API 请求和 WebSocket 握手，已建立的连接不受影响。按 `Retry-After` 提示剩余秒数，再次访问不会延长封禁。后台手动封禁只限制公开站点的接口和握手。

<a id="group-23"></a>

### 2.5 实时在线人数（WebSocket）

Blog、Home、Cv 合计在线人数，Admin 不参与。下表的 `{site}` 分别替换为 `blog`、`home` 或 `cv`，申请票据和建连必须使用同一站点。

| 步骤 | 客户端操作 |
| --- | --- |
| 1. 申请票据 | `POST /api/v1/{site}/analytics/online/tickets`，提交 `fingerprint`、`siteCode`、`pagePath`，可带 `browserId`。取 `data.ticket`，30 秒内使用一次 |
| 2. 建连并加入 | 连接 `/api/v1/{site}/ws/online`，建连后立即发送 `{"type":"join","ticket":"<本次票据>"}`，须在 5 秒内完成。票据放在消息里，网址不带参数 |
| 3. 保持连接 | 每 25 秒发送 `{"type":"ping"}`。若 10 秒内未收到 `type` 为 `pong` 的回复，关闭连接并重新申请票据 |
| 4. 显示人数 | 加入成功后立即收到 `online.count`，以后每次人数变化都用新数据替换旧值。`onlineCount` 为总人数，等于登录人数 `userCount` 加访客人数 `guestCount` |
| 5. 断线重连 | 每次重连都重新申请票据。普通故障依次等待 1、2、5、10、30 秒并加少量随机延迟。消息超限至少等 60 秒，HTTP 429 按 `Retry-After` 等待。协议错误先修正消息，停止自动重连 |

**人数变化示例**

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

只发送不超过 1 KiB 的 JSON 文本，每条连接只发一次 `join`。登录或退出后重新建连。断线时显示连接状态，避免把旧人数或零当成实时值。收到 `type` 为 `error` 的消息时查看 `code`，详见[错误码](#errors)。

<a id="request-protection"></a>

## 3. 接口限流规则

下表省略根路径 `/api/v1`，列出**每 60 秒**的默认上限。IP、用户和浏览器分别计数，任一达到上限后就会拒绝下一次请求。例如“IP、用户各 10 次”表示同一 IP 最多 10 次，同一用户换 IP 后也仍受用户限额约束。OPTIONS 不计数。

| 接口/场景 | 限流阈值 | 说明 |
| --- | --- | --- |
| 获取图形验证码或数学题 | 每 IP 30 次 | 网页、手机和数学题共用，刷新也计数 |
| 账密登录、邮箱登录、后台发送登录码 | 每 IP 30 次 | 网页和手机共用，检查图形验证码前就计数 |
| 上述登录接口的失败限制 | 每 IP 10 次，每个 IP 与登录名或邮箱组合 10 次 | 密码或登录邮件码错误计入，图形验证码错误不计。后台发登录码也检查失败次数 |
| 发送注册、登录或更换邮箱验证码 | 每邮箱 1 次，每 IP 5 次 | 各用途共用，公开发码先通过图形验证 |
| Admin、Blog 注册 | IP、浏览器各 5 次 | 无浏览器标识时只按 IP 计 |
| OAuth 发起登录 `LOGIN` | IP、浏览器各 3 次 | 两端及所有第三方平台共用 |
| OAuth 发起绑定 `BIND` 和兑换 `/auth/oauth/exchange` | IP、浏览器各 20 次 | 绑定和兑换共用，无浏览器标识时只按 IP 计 |
| OAuth 回调 `/auth/oauth/{source}/callback` | 每 IP 30 次 | 所有平台共用，跨端转发的两次回调分别计数 |
| `PUT` 或 `DELETE` 本端 `/me/password` | IP、用户各 10 次 | Admin 和 Blog 修改、清除密码共用 |
| `POST /blog/articles/{articleId}/comments` | IP、用户各 10 次 | 评论和回复共用 |
| `PUT` 或 `DELETE /blog/articles/{articleId}/like` | IP、用户各 60 次 | 所有文章的点赞和取消点赞共用 |
| `POST /blog/messages` | IP、用户各 10 次 | 留言和回复共用 |
| `POST /admin/messages/{id}/replies` | IP、用户各 10 次 | 回复不同留言也累计 |
| 上传 `/admin/files`、`/admin/files/display-images`、`/mobile-admin/article-images` | IP、用户各 10 次 | 三个上传入口共用 |
| `PUT /blog/me/rss-subscription` | IP、用户各 5 次 | 申请和重发共用 |
| `POST /blog/me/rss-subscription/confirm` | IP、用户各 10 次 | 超限不消耗确认票据 |
| `POST /blog/rss-subscriptions/unsubscribe` | 每 IP 30 次 | 不同退订链接共用 |
| 三站申请在线票据 `/analytics/online/tickets` | 每 IP 120 次，每浏览器 30 次 | 优先用三站共用的 `browserId` 识别浏览器 |
| WebSocket 握手和消息 | 每 IP 120 次握手，每连接 30 条消息 | 消息超限时以 `1008` 关闭连接 |
| 三站上报访问 `/analytics/page-views` | 每 IP 60 次，每 `fingerprint` 30 次 | 三站共用。Blog 按登录身份上报时另限每用户 60 次 |
| 三站公开内容 GET | 每 IP 120 次 | 文章、归档、热门榜、分类、标签、作者、评论、留言、友链、音乐、统计、RSS、站点地图、资料、社交链接、配置、经历和技能共用 |
| `GET /blog/articles` 带 `keyword` | 每 IP 另限 10 次 | 换关键词、翻页或修改筛选条件也累计 |
| `GET /blog/articles/{slug}` | 每 IP 另限 60 次 | 查看不同文章也累计 |
| `GET /blog/rss.xml`、`GET /blog/sitemap.xml` | 每 IP 另限 30 次 | RSS 和全部站点地图页共用 |
| `GET /blog/articles/{articleId}/files/{fileId}/content` | 每 IP 120 次 | 文章附件单独计数，所有文章和文件共用 |
| `/blog/display-images/{fileId}` | 每 IP 120 次 | 所有展示图片共用，含 HEAD |
| `GET /admin/statistics/` 下的六类报表 | IP、用户各 30 次 | `overview`、`page-views`、`visitors`、`provinces`、`articles`、`referers` 共用，换日期或站点也累计 |

HTTP 超限返回 `429/RATE_LIMITED`，读取响应头 `Retry-After`，等待指定秒数后再请求。

<a id="errors"></a>

## 4. 错误码参考

<a id="user-unique-conflict"></a>

### 4.1 用户名或邮箱已被使用

注册、新建用户或修改资料时，用户名和邮箱不能与其他账号重复，大小写不同也算重复。冲突时返回 HTTP `409`，本次修改不会保存。用 `msg` 显示整体提示，用 `errors` 标记对应输入框。只重复一项时仅返回该项，注册重试前需重新获取验证码。

```json
{
  "code": "UNIQUE_CONFLICT",
  "msg": "用户名和邮箱均已被使用",
  "data": null,
  "errors": [
    {"field": "username", "message": "用户名已被使用"},
    {"field": "email", "message": "邮箱已被使用"}
  ]
}
```

### 4.2 状态码与处理建议

普通接口读取 JSON 的 `code`。OAuth 回调跳转到完成页时，从网址 `#` 后读取 `error`。WebSocket 出错时读取 `type` 为 `error` 的消息。网关直接拒绝的请求可能没有 JSON 响应体。

| HTTP | 业务码 | 发生了什么 | 前端建议处理 |
| --- | --- | --- | --- |
| 200 | `OK` | 操作成功 | 读取 `data` 或更新页面状态 |
| 201 | `OK` | 创建成功 | 显示新记录，避免重复提交 |
| 303 | `OAUTH_BIND_CONFLICT` | 第三方账号已被占用，或本站账号已绑定同平台的其他账号 | 查看已有绑定，确认所选账号 |
| 303 | `OAUTH_DENIED` | 用户取消授权 | 返回登录页或绑定页 |
| 303 | `OAUTH_NOT_BOUND` | 第三方账号尚未绑定 | 先登录本站再绑定，没有账号时先注册 |
| 303 | `OAUTH_UPSTREAM_ERROR` | 第三方平台未能完成授权或返回身份信息 | 稍后重新发起授权 |
| 400 | `CAPTCHA_INVALID` | 图片或数学题答案缺失、错误、过期或已用过 | 保留表单，换图或换题 |
| 400 | `EMAIL_CODE_INVALID` | 邮件码错误、过期、已用过或用途不符 | 按当前用途重新发码 |
| 400 | `OAUTH_STATE_INVALID` | 授权已过期、已用过或浏览器不匹配 | 在同一浏览器重新授权 |
| 400 | `SUBSCRIPTION_TICKET_INVALID` | 订阅确认或退订链接失效，或与账号、邮箱不符 | 检查当前账号并使用最新邮件链接 |
| 400 | `VALIDATION_ERROR` | 参数、分页条件或 JSON 格式有误 | 按 `errors` 标出错误字段，没有字段时展示 `msg` |
| 401 | `AUTH_FAILED` | 账号或密码错误，或登录邮箱未注册 | 展示 `msg`，请用户核对登录信息 |
| 401 | `UNAUTHENTICATED` | 未登录或登录已失效 | 清除页面登录状态，受保护页面引导登录 |
| 403 | `ACCESS_BLOCKED` | 当前 IP 已被封禁 | 停止请求，有 `Retry-After` 时展示剩余时间 |
| 403 | `ACCOUNT_DISABLED` | 账号已被禁用 | 提示联系管理员，停止自动登录 |
| 403 | `FORBIDDEN` | 缺少权限或请求来源不允许 | 核对权限和站点来源，隐藏无权操作的入口 |
| 403 | `REAUTH_REQUIRED` | 安全操作需要最近 5 分钟内登录过 | 重新登录后让用户确认操作 |
| 403 | `VISITOR_BLOCKED` | 当前访客标识不能上报访问记录 | 停止上报，允许继续阅读 |
| 404 | `NOT_FOUND` | 目标不存在、未公开或超出本人权限范围 | 提示内容不可用，提供返回入口 |
| 405 | `METHOD_NOT_ALLOWED` | 请求方法不支持 | 核对接口使用的 HTTP 方法 |
| 409 | `LAST_ADMIN` | 操作会使最后一个有效管理员失去权限 | 先确保另有可用管理员 |
| 409 | `LAST_LOGIN_METHOD` | 清除密码或解绑后将无法登录 | 先添加其他登录方式 |
| 409 | `RESOURCE_IN_USE` | 仍有子菜单、关联权限或文件引用等 | 先解除引用或处理子项 |
| 409 | `SESSION_ACCOUNT_CHANGED` | 缺少预期用户 ID 或页面与当前账号不符 | 重新查询 `/me`，不要自动重发 |
| 409 | `STATE_CONFLICT` | 当前状态不允许操作，例如文章已进回收站 | 保留输入，刷新详情后重新选择操作 |
| 409 | `UNIQUE_CONFLICT` | 用户名、邮箱、网址标识或编码等已被使用 | 按 `msg` 修改，参见[账号冲突示例](#user-unique-conflict) |
| 412 | `REVISION_CONFLICT` | 编辑期间数据已被修改 | 重新读取详情，合并草稿后再保存 |
| 413 | `PAYLOAD_TOO_LARGE` | 请求体、正文或文件过大 | 缩短正文或减小文件 |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | 请求格式或文件类型不支持 | 检查 `Content-Type` 和允许上传的格式 |
| 428 | `PRECONDITION_REQUIRED` | 缺少单条或批量目标的版本号 | 补齐 `If-Revision` 或每项 `revision` |
| 429 | `RATE_LIMITED` | 请求过于频繁 | 按 `Retry-After` 秒数倒计时 |
| 500 | `INTERNAL_ERROR` | 服务端发生意外错误 | 保留输入，确认操作结果后再决定是否重试 |
| 503 | `SERVICE_UNAVAILABLE` | 数据库、邮件或存储等服务暂不可用 | 提示稍后再试，写入前先确认上次结果 |
| WebSocket | `ONLINE_TICKET_INVALID` | 在线票据无效、过期、已使用或站点不符 | 核对站点，重新申请票据并建连 |
