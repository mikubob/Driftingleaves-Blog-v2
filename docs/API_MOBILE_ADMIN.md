# Android 手机后台接口

根路径为 `/api/v1/mobile-admin`。接口接受原生 HTTPS 请求，沿用 [Result 响应](API.md#pagination)及[错误码](API.md#errors)。响应使用 `Cache-Control: no-store`。

<a id="mobile-captcha"></a>

## 获取图形验证码

`GET /api/v1/mobile-admin/auth/captcha` 公开，无查询参数及请求体。HTTP 200 的 `data` 包含 `captchaId`、带 `data:image/png;base64,` 前缀的 `imageBase64` 和数值 `expiresIn`（120 秒）。图片为六位数字，输入保留前导零。响应为 `Cache-Control: no-store`。

手机验证码使用 Redis 中的 `captcha:mobile-admin:` 用途标记，与网页图形验证码分开。账密登录通过请求校验与限流后，先在 Redis 原子读取并删除手机验证码，再比较答案和验证账号。重复使用同一验证码会返回 HTTP 400、`CAPTCHA_INVALID`。登录提交后重新获取验证码。

<a id="mobile-login"></a>

## 用户名密码登录

`POST /api/v1/mobile-admin/auth/login` 公开，无 URL 参数。提交 `username`（3～64 位字母、数字或下划线）和 `password`（8～64 个 Unicode 字符，UTF-8 最多 72 字节），并通过两个请求头提交本端图形验证码。服务器检查有效账密、账号启用状态和 `admin:access`。

```http
POST /api/v1/mobile-admin/auth/login HTTP/1.1
Host: api.example.test
Content-Type: application/json
X-Captcha-Id: <本次手机验证码标识>
X-Captcha-Code: <图片中的六位数字>

{"username":"<测试用户名>","password":"<测试密码>"}
```

```http
HTTP/1.1 200 OK
Content-Type: application/json
Cache-Control: no-store

{
  "code": "OK",
  "msg": "成功",
  "data": {
    "token": "<手机会话令牌>",
    "expiresIn": 604800,
    "user": {
      "userId": "<十进制用户 ID>",
      "username": "<测试用户名>",
      "nickname": "<测试昵称>",
      "email": null,
      "avatar": null,
      "intro": null,
      "status": 1,
      "hasPassword": true,
      "lastLoginTime": "<UTC 登录时间>",
      "createTime": "<UTC 创建时间>",
      "updateTime": "<UTC 更新时间>"
    }
  },
  "errors": []
}
```

收到 HTTP 200、`code=OK` 且读取到完整 `data.token` 后，Android 原生凭据层接管该值，并按设计用 Keystore 保护。令牌是不透明字符串，自登录起固定有效 604800 秒。响应省略 `Set-Cookie`。凭据和验证码答案应从客户端日志、业务状态快照和 URL 中排除。

验证码生成、登录分别与网页对应入口共享每个可信 IP 每 60 秒 30 次的窗口，登录还检查按可信 IP 和用户名统计的失败次数。限流返回 429 和 `Retry-After`，Redis 不可用返回 503。错误密码返回 `401/AUTH_FAILED`，没有后台访问权返回 `403/FORBIDDEN`，验证码过期返回 `400/CAPTCHA_INVALID`。其他登录错误见[后台账密登录](API_ADMIN.md#admin-api-2)。这些失败响应的 `data` 为 `null`。

<a id="mobile-me"></a>

## 查询本人资料

`GET /api/v1/mobile-admin/me` 使用 `Authorization: Bearer <手机会话令牌>`。成功返回 `200/OK`，`data` 为 [Me](API.md#response-me)，响应头携带带引号的 `X-Revision`。如发送 `X-Expected-User-Id`，服务端同时核对该十进制账号 ID。

手机入口只接受经手机后台签发的 Bearer。过期、撤销、缺失或错误端凭据返回 `401/UNAUTHENTICATED`。会话有效时仍核对账号启用状态和 `admin:access`。读取本人资料不延长会话有效期。

<a id="mobile-capabilities"></a>

## 查询本人有效角色与权限

`GET /api/v1/mobile-admin/me/capabilities` 使用手机 Bearer，无请求体或查询参数。成功返回 `200/OK`，`data` 为 [Capabilities](API.md#response-capabilities)，使用与 [Web 后台](API_ADMIN.md#admin-api-12)相同的有效角色、权限及逐项 ALL/SELF 数据范围。

<a id="mobile-menus"></a>

## 查询本人可访问菜单树

`GET /api/v1/mobile-admin/me/menus` 使用手机 Bearer，无请求体或查询参数。成功返回 `200/OK`，`data` 为 [MenuNode](API.md#response-menunode) 数组，使用与 [Web 后台](API_ADMIN.md#admin-api-13)相同的有效菜单树筛选。Android 只将已注册且有权访问的入口映射为本地页签。

能力和菜单入口与本人资料使用相同的鉴权规则。有效会话失去后台访问权时返回 `403/FORBIDDEN`，账号停用时返回 `403/ACCOUNT_DISABLED`。如发送 `X-Expected-User-Id`，账号不符返回 `409/SESSION_ACCOUNT_CHANGED`。三个读接口都使用 `Cache-Control: no-store`，且均不延长会话有效期。

<a id="mobile-summary"></a>

## 查询工作台摘要

`GET /api/v1/mobile-admin/summary` 使用手机 Bearer，需要 `admin:access`，无查询参数或请求体。可发送 `X-Expected-User-Id` 核对账号。成功返回 `200/OK` 和 `Cache-Control: no-store`，读取不延长会话。鉴权错误与[查询本人资料](#mobile-me)一致。

| `data` 字段 | 类型 | 说明 |
| --- | --- | --- |
| `userId` | 字符串 | 当前账号的十进制 ID。 |
| `asOf` | 字符串 | 本次读取的 UTC 时间，精确到毫秒。 |
| `statisticsDate` | 字符串 | `asOf` 所在的 UTC 日期，格式为 `YYYY-MM-DD`。 |
| `pageViewCount` | 字符串或 `null` | `blog:statistics:query` 为 ALL 时统计所有站点当天的浏览量。从当天零点起，到次日零点前。 |
| `commentReviewScope` | `"ALL"`、`"SELF"` 或 `null` | 评论查询和审核的数据范围交集。两项均为 ALL 时为 ALL，任一为 SELF 时按文章作者限制，缺少任一权限时为 `null`。 |
| `pendingCommentCount` | 字符串或 `null` | 当前可审核的待审评论总数。 |
| `pendingComments` | 数组或 `null` | 当前可审核的待审评论提醒窗口。 |
| `messageReviewScope` | `"ALL"` 或 `null` | 留言查询和审核均须为 ALL。 |
| `pendingMessageCount` | 字符串或 `null` | 当前可审核的待审留言总数。 |
| `pendingMessages` | 数组或 `null` | 当前可审核的待审留言提醒窗口。 |

无权统计时，相应计数和窗口均为 `null`。有权且无记录时，计数为字符串 `"0"`，窗口为 `[]`。只读浏览仍按各自查询权限和菜单控制。待审按当前状态统计，适用于任意创建日期。

每类窗口最多 20 条，按创建时间降序、数值 ID 降序排列。每条只包含字符串 `id` 和 UTC 毫秒时间 `createTime`。客户端保存 ID 时应保持十进制字符串。当前账号或对应队列的有效审核范围变化后，按 `userId` 和相应的 `*ReviewScope` 重新建立提醒基线。

<a id="mobile-review"></a>

## 待审评论和留言

`GET /api/v1/mobile-admin/review/comments` 与 `GET /api/v1/mobile-admin/review/messages` 接受有效的手机 Bearer。Android 从已校验的菜单和查询权限开放入口，并在请求中发送 `X-Expected-User-Id`。两条路由无请求体，响应使用 `Cache-Control: no-store`。

只接受 `page`（默认 1，范围 1～100000）和 `pageSize`（默认 20，范围 1～50）。不支持状态参数，列表固定读取待审记录。超出末页保留请求页码并返回空记录。每页按创建时间、数值 ID 依次降序，总数与记录在同一只读事务内读取。

| 字段 | 含义 |
| --- | --- |
| `scope` | 本次实际范围 `"ALL"` 或 `"SELF"`。评论 SELF 限定本人文章，留言查询必须有 ALL。 |
| `canReview` | 有审核权限时为 `true`，范围与工作台摘要一致。只读时为 `false`，范围按查询权确定。留言查询 ALL、审核 SELF 时仍可只读浏览。 |
| `items` | 通用分页对象，含数字 `page`、`pageSize`、十进制字符串 `total`、`totalPages` 及 `records` 数组。 |
| `items.records[]` | 含字符串 `id`、UTC 的 `createTime`、可空的 `nickname` 和 `avatar`、最多 180 字的 `preview` 及布尔值 `secret`。私密留言及继承私密范围的回复只返回 `secret: true`、`preview: null`，评论的 `secret` 为 `false`。 |

无有效凭据返回 `401/UNAUTHENTICATED`，查询权限不足返回 `403/FORBIDDEN`，账号停用返回 `403/ACCOUNT_DISABLED`，预期账号不符返回 `409/SESSION_ACCOUNT_CHANGED`，参数不合规返回 `400/VALIDATION_ERROR`。

<a id="mobile-review-detail"></a>

## 读取审核详情和对话

分别请求 `GET /api/v1/mobile-admin/review/comments/{id}` 和 `GET /api/v1/mobile-admin/review/messages/{id}`，读取选中节点及其带引号的 `X-Revision`。成功为 `200/OK`，使用与[后台评论详情](API_ADMIN.md#api-64)和[后台留言详情](API_ADMIN.md#api-116)相同的响应模型。评论查询为 SELF 时只可读本人文章，留言查询须为 ALL。私密正文仅随获准的详情或对话返回。

在对应详情路径后追加 `/conversation` 读取整组对话。支持 `page`（1～100000，缺省定位选中节点所在页）和 `pageSize`（1～50，默认 20）。响应包含根节点 `root`、当前页回复 `records` 和分页字段，按创建时间与数值 ID 升序排列。响应模型沿用[后台评论对话](API_ADMIN.md#admin-comments-conversation)和[后台留言对话](API_ADMIN.md#admin-messages-conversation)。详情与对话都保持十进制字符串 ID，审核使用单条详情响应里的版本。目标不存在或超出评论查询范围时返回 `404/NOT_FOUND`。

<a id="mobile-review-write"></a>

## 审核评论和留言

`PUT /api/v1/mobile-admin/review/comments/batch-review` 和 `PUT /api/v1/mobile-admin/review/messages/batch-review` 要求手机 Bearer 和 `X-Expected-User-Id`。分别要求对应的查询和审核权限，评论按每项权限的实际文章范围核验，留言两项均须为 ALL。正文示例中 `status` 为 `1` 时通过，为 `2` 时驳回。单条操作同样提交数组。

```json
{"items":[{"id":"9007199254740993","revision":"\"<详情返回的版本>\""}],"status":1}
```

成功返回 `200/OK` 和更新后的版本列表。后台审核在同一事务完成状态写入与成功审计。父评论被驳回后，其后代原有审核状态保持，公开查询隐藏该分支。版本过期返回 `412/REVISION_CONFLICT`，Android 重新读取详情和对话，等待操作者确认后才可提交新版本。

<a id="mobile-review-reply"></a>

## 回复留言

`POST /api/v1/mobile-admin/review/messages/{id}/replies` 要求手机 Bearer、`X-Expected-User-Id`，以及 ALL 留言查询和审核权限。提交 `content`（去除首尾空白后 1～2000 字符）、`contentFormat` 和 `notifyReply`。Android 发送纯文本，两个设置均为 `0`。服务端核对目标及祖先是否允许回复，继承私密范围，记录回复者并返回 `201/OK` 和新留言。状态冲突返回 `409/STATE_CONFLICT`。

回复超时后，Android 保留提交内容，读取该对话并核对发送前后新增的同作者、同目标和同正文回复，避免重复提交。写请求的会话与账号不匹配错误沿用[本人资料](#mobile-me)的约定。

<a id="mobile-articles"></a>

## 文章列表和详情

使用手机 Bearer，按 `blog:article:query` 的 ALL/SELF 范围读取。Android 每次发送 `X-Expected-User-Id`。

- `GET /api/v1/mobile-admin/articles` 接受 `page`、`pageSize`、`keyword` 和 `status`（0 草稿、1 已发布、2 已下架）。按[后台列表](API_ADMIN.md#api-40)返回分页和文章摘要，列表限定正常文章。
- `GET /api/v1/mobile-admin/articles/{articleId}` 返回[后台文章详情](API_ADMIN.md#api-41)及带引号的 `X-Revision`。不存在或超出查询范围时返回 `404/NOT_FOUND`。ID 使用十进制字符串。

<a id="mobile-article-save"></a>

## 创建草稿和保存文章

写入要求手机 Bearer 和 `X-Expected-User-Id`。字段、校验、事务、并发和审计沿用网页后台文章服务。

- `POST /api/v1/mobile-admin/articles` 需要 `blog:article:create`，请求体同[网页创建草稿](API_ADMIN.md#api-42)。成功返回 `201/OK`、文章完整详情、`Location: /api/v1/mobile-admin/articles/{articleId}` 及 `X-Revision`。
- `PUT /api/v1/mobile-admin/articles/{articleId}` 需要 `blog:article:update` 及对应数据范围，更新线上文章仍须 `blog:article:publish` 及其范围。提交[完整请求体](API_ADMIN.md#api-43)，原样传回 `If-Revision`。成功返回 `200/OK`、最新详情及 `X-Revision`，旧版本返回 `412`。

Android 收到 `412/REVISION_CONFLICT` 后保留本机输入，读取最新详情，再由操作者核对标题、正文与设置并确认合并。合并保存使用最新详情的 `X-Revision`。更新线上文章缺少发布权限时返回 `403/FORBIDDEN`，超出该权限的资源范围返回 `404/NOT_FOUND`。

<a id="mobile-article-publish"></a>

## 发布或下架文章

`PUT /api/v1/mobile-admin/articles/batch-status` 需要手机 Bearer、`X-Expected-User-Id` 和 `blog:article:publish` 的对应数据范围。提交 `items`（1～100 个不同的 `{id, revision}`）和 `status`（1 发布，2 下架）。成功返回 `200/OK` 和 `data.items`，按提交顺序返回每项 ID 与新版本。沿用网页后台的状态条件、首次发布时间和审计规则，任一项失败则整批回滚。

Android 发布时先确认文章及可见范围，再保存当前快照并使用保存返回的版本发布。发布失败后保留草稿 ID。重试前读取该草稿，若版本变化则先核对并由操作者确认。

<a id="mobile-article-images"></a>

## 上传和预览文章图片

- `POST /api/v1/mobile-admin/article-images` 需要手机 Bearer、`X-Expected-User-Id` 和 `blog:file:upload`。以 `multipart/form-data` 提交单个 `file` 和 `usage`，正文插图使用 `ARTICLE_IMAGE`，封面使用 `ARTICLE_COVER`。支持 PNG、JPEG、WebP，单图最多 10 MiB，沿用后台文件的图片校验、压缩以及每分钟 10 次的共享上传限流。成功返回 `201/OK` 和后台 File 模型，`uploaderId` 取当前账号。保存文章时以 `/api/v1/blog/articles/{articleId}/files/{fileId}/content` 引用，服务端随完整保存建立关联。公开展示图片仍走[专用上传入口](API_ADMIN.md#display-image-upload)。
- `GET /api/v1/mobile-admin/articles/{articleId}/files/{fileId}/content` 需要手机 Bearer 和 `blog:article:query`、`blog:file:query` 各自的数据范围。文件必须已被该文章引用，否则返回 `404/NOT_FOUND`。成功沿用后台文章附件的内联流式响应及 `Cache-Control: no-store`。Android 预览仅向已配置的 API 源请求当前文章附件，原生层禁用重定向。刚上传的图片在保存正文前从系统选择的本机文件预览。

<a id="mobile-article-options"></a>

## 文章编辑选项

- `GET /api/v1/mobile-admin/categories` 需要 `blog:category:query`。
- `GET /api/v1/mobile-admin/tags` 需要 `blog:tag:query`。

两条路由均接受 `page` 和 `pageSize`，沿用网页后台分类及标签列表的分页响应和权限，供编辑页回填选项。

<a id="mobile-logout"></a>

## 退出当前设备

`POST /api/v1/mobile-admin/auth/logout` 需要有效的手机 Bearer 和 `X-Expected-User-Id: <当前账号ID>`。无请求体或查询参数。成功返回 `200/OK` 和 `data: null`，仅撤销该 Bearer 对应的登录。预期账号缺失或不符返回 `409/SESSION_ACCOUNT_CHANGED`。凭据已失效时返回 `401/UNAUTHENTICATED`。

Web 管理员可[按手机会话或整账号撤销](API_ADMIN.md#admin-user-sessions)。
