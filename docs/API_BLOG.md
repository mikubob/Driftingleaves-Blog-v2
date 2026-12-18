<a id="client-blog"></a>

# 博客端接口

公开图片和文件可返回[固定 CDN 直链](API_CONTRACT.md#public-cdn)，绝对地址直接使用，保留跨域来源。

本端接口使用 `/api/v1/blog` 前缀。

[本端接口索引](API_INDEX.md#index-blog) · [通用协议](API.md#common) · [错误码](API.md#errors)

共用接口见[图形验证码](API.md#captcha)和[未知路由上报](API.md#request-protection)。

登录使用 `__Host-dl-blog-session` Cookie。受保护写请求须校验来源并携带 `X-Expected-User-Id`（页面预期的十进制用户 ID），受保护读取传入时也会校验。账号不符或缺少必填头返回 `409/SESSION_ACCOUNT_CHANGED`。请求示例省略通用请求头，部分响应 JSON 样例仅展示主要字段，完整字段以各接口字段表为准，详见[鉴权规则](API.md#common)。

<a id="article-scenarios"></a>

## 文章场景速查

| 业务场景 | 完整调用示例 | 规则 |
|---|---|---|
| 按分类查询公开文章 | `GET /api/v1/blog/articles?categoryId=1&page=1&pageSize=10` | 分类 ID 来自 [公开分类列表](#api-47)，隐藏/不存在分类返回空页 |
| 按标签查询公开文章 | `GET /api/v1/blog/articles?tagId=1&page=1&pageSize=10` | 标签 ID 来自 [公开标签列表](#api-53)，不存在或没有公开文章的标签返回空页 |
| 搜索文章 | `GET /api/v1/blog/articles?keyword=Java&page=1&pageSize=10` | 标题、摘要、Markdown 原文字面包含，`%`、`_` 不作为 SQL 通配符 |
| 查看某月归档文章 | `GET /api/v1/blog/articles?month=2026-10&page=1&pageSize=10` | 月份来自 [归档列表](#api-39)，按 UTC 月份过滤 |
| 分类、标签和搜索组合 | `GET /api/v1/blog/articles?categoryId=1&tagId=1&keyword=Java&page=1&pageSize=10` | 所有条件 AND 组合，total 使用相同过滤 |
| 后台按作者查询文章 | `GET /api/v1/admin/articles?authorId=12&page=1&pageSize=10` | 需要 `blog:article:query`，SELF 查其他作者返回空页，不能扩大范围 |
| 管理本人草稿 | `GET /api/v1/admin/articles?status=0&trash=0&page=1&pageSize=10` | SELF 自动限定本人，ALL 角色可追加 `authorId` 定位作者 |
| 查看下架文章 | `GET /api/v1/admin/articles?status=2&trash=0&page=1&pageSize=10` | 受 query 范围限制，前台不展示 |
| 删除文章 | `POST /api/v1/admin/articles/batch-recycle` | [统一回收](API_ADMIN.md#api-45)，Body 提交 items（含 id=101 和详情 revision），移入回收站 |
| 查询回收站 | `GET /api/v1/admin/articles?trash=1&page=1&pageSize=10` | 仍按 query 范围过滤，不与正常文章混查 |
| 恢复文章 | `POST /api/v1/admin/articles/batch-restore` | [统一恢复](API_ADMIN.md#api-46)，Body 提交 items（含 id=101 和回收站详情 revision），恢复为下架，不自动公开 |
| 后台预览草稿或下架内容 | `GET /api/v1/admin/articles/101` | [后台详情](API_ADMIN.md#api-41) 返回 Markdown 与安全 HTML，公开详情不会因 Token 放宽可见性 |
| 阅读上下篇和同分类推荐 | `GET /api/v1/blog/articles/first-leaf` | [文章详情](#api-38) 返回 prevArticle、nextArticle、relatedArticles，同分类推荐最多 6 条；详情成功会增加阅读量 |
| 前台按作者查询公开文章 | `GET /api/v1/blog/articles?authorId=12&page=1&pageSize=10` | [按作者筛选](#article-author-query)，与其他筛选按 AND 组合 |

回收和恢复都要先取详情的 `X-Revision`，将 ID 和版本放入 `items`。缺版本返回 428，版本过期返回 412。回收期间保留 slug，恢复后仍为下架状态。见[永久删除](API_ADMIN.md#api-159)。

直接打开 `/categories/{slug}` 或 `/tags/{slug}` 时，先查询[分类详情](#api-156)或[标签详情](#api-157)获取 ID。

<a id="discussion-review"></a>

## 评论和留言审核规则

以下规则同时适用于根评论、根留言和回复。身份由服务端查询当前用户的有效角色，文章归属以当前文章的 `authorId` 为准。

| 当前有效身份 | 评论或回复自己的文章 | 评论或回复他人的文章 | 发表或回复留言 |
|---|---|---|---|
| 包含 `admin` 角色 | 直接通过，`status=1` | 直接通过，`status=1` | 直接通过，`status=1` |
| 包含 `author`，不含 `admin` | 直接通过，`status=1` | 按 `comment.reviewRequired` 决定 | 按 `message.reviewRequired` 决定 |
| 其他用户 | 按 `comment.reviewRequired` 决定 | 按 `comment.reviewRequired` 决定 | 按 `message.reviewRequired` 决定 |

按配置审核时，`reviewRequired=true` 保存为 `status=0`（待审核），`false` 保存为 `status=1`（通过）。禁用角色不参与免审判断；仅拥有文章但没有有效 `author` 角色不自动免审。

免审仍须满足账号、发表权限、验证码、限流、业务开关和父链可回复性检查；留言仍保留全部私密限制。客户端不能指定角色、作者或审核状态，前端以创建响应中的 `status` 显示结果。此规则仅影响新发表内容，已有待审记录不自动变更。

<a id="group-1"></a>

<a id="blog-group-1"></a>

## 2.1 认证与第三方授权

<a id="api-1"></a>

### 2.1.1 注册账号

#### 基本信息

> 请求路径：`/api/v1/blog/auth/register`
>
> 请求方式：`POST`
>
> 接口描述：创建账号并返回本人资料，注册后需另行登录
>
> 访问权限：公开
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Captcha-Id` | string | 是 | [Header] 见[图形验证码说明](API.md#captcha) |
| `X-Captcha-Code` | string | 是 | [Header] 6 位数字，保留前导零 |
| `username` | string | 是 | 3~64 位 ASCII 字母、数字或下划线；全库不区分大小写唯一 |
| `password` | string | 是 | 8~64 个字符且 UTF-8 ≤72 字节；不 trim、不截断 |
| `nickname` | string | 是 | 1~64 字符 |
| `email` | string | 是 | 合法邮箱，≤254 字符，去首尾空白并转小写；注册后保存为账号邮箱 |
| `emailCode` | string | 是 | 对应用途邮件中的六位数字；五分钟有效，校验一次即失效 |

请求参数样例：`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{
  "username": "leaf", "password": "Example-password-2026", "nickname": "落叶",
  "email": "leaf@example.test", "emailCode": "012345"
}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| `username` | string | 是 | 登录名 |
| `nickname` | string | 是 | 展示昵称 |
| `email` | string | 是 | 当前账号绑定的邮箱，可为 null |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `intro` | string | 是 | 个人简介，可为 null |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `hasPassword` | 布尔值 | 是 | 是否设置有效本站密码，不返回哈希 |
| `lastLoginTime` | UTC 时间 | 是 | 最近登录 UTC 时间，未登录可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "userId": "12", "username": "leaf", "nickname": "落叶", "email": "leaf@example.test",
    "avatar": null, "intro": null, "status": 1
  },
  "errors": []
}
```

#### 补充说明

- 验证 REGISTER 邮件验证码后创建账号并关联 member。禁止指定角色、状态和 userId。用户名或邮箱重复（含两者同时重复）返回 [409/UNIQUE_CONFLICT](API.md#errors) 及字段提示。

<a id="api-2"></a>

### 2.1.2 账号密码登录

#### 基本信息

> 请求路径：`/api/v1/blog/auth/login`
>
> 请求方式：`POST`
>
> 接口描述：使用用户名和密码建立博客会话
>
> 访问权限：公开

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Captcha-Id` | string | 是 | [Header] 见[图形验证码说明](API.md#captcha) |
| `X-Captcha-Code` | string | 是 | [Header] 6 位数字，保留前导零 |
| `username` | string | 是 | 3~64 位 ASCII 字母、数字或下划线；全库不区分大小写唯一 |
| `password` | string | 是 | 8~64 个字符且 UTF-8 ≤72 字节；不 trim、不截断 |

请求参数样例：`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{"username":"leaf","password":"Example-password-2026"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。登录 Cookie 通过 `Set-Cookie` 下发。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `expiresIn` | 整数 | 是 | 博客登录有效期，259200 秒（3 天） |
| `user` | 对象 | 是 | 当前用户资料 |
| \|- `user.userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| \|- `user.username` | string | 是 | 登录名 |
| \|- `user.nickname` | string | 是 | 展示昵称 |
| \|- `user.email` | string | 是 | 当前账号绑定的邮箱，可为 null |
| \|- `user.avatar` | string | 是 | 公开头像 URL，可为 null |
| \|- `user.intro` | string | 是 | 个人简介，可为 null |
| \|- `user.status` | 整数 | 是 | 0 禁用、1 启用 |
| \|- `user.hasPassword` | 布尔值 | 是 | 是否设置有效本站密码，不返回哈希 |
| \|- `user.lastLoginTime` | UTC 时间 | 是 | 最近登录 UTC 时间，未登录可为 null |
| \|- `user.createTime` | UTC 时间 | 是 | 创建时间 |
| \|- `user.updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "expiresIn": 259200,
    "user": {
      "userId": "12", "username": "leaf", "nickname": "落叶", "email": null, "avatar": null,
      "intro": null, "status": 1
    }
  },
  "errors": []
}
```

#### 补充说明

- 用户名不存在、密码错误或纯第三方账号无密码均返回 `401/AUTH_FAILED`。凭据正确后检查账号状态。
- 成功时更新 `lastLoginTime`。数据库提交失败会撤销新会话，Redis 创建失败返回 503。

<a id="api-3"></a>

### 2.1.3 退出当前登录

#### 基本信息

> 请求路径：`/api/v1/blog/auth/logout`
>
> 请求方式：`POST`
>
> 接口描述：撤销当前会话并清除登录 Cookie
>
> 访问权限：可选登录，幂等注销；无会话或已失效仍返回 200

#### 请求参数

参数格式：请求头

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Expected-User-Id` | string | 有效会话时 | [Header] 页面预期的十进制用户 ID |

请求参数样例：`/api/v1/blog/auth/logout`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。同时下发同名同属性、`Max-Age=0` 的登录 Cookie。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 存在有效会话时，先核对页面预期账号，再撤销对应会话。预期账号缺失或不匹配时返回 `409/SESSION_ACCOUNT_CHANGED`，不撤销会话、不清除 Cookie。会话已失效时，重复退出也会成功。

<a id="api-4"></a>

### 2.1.4 查询可用第三方平台

#### 基本信息

> 请求路径：`/api/v1/blog/auth/oauth/providers`
>
> 请求方式：`GET`
>
> 接口描述：列出可用于登录或绑定的平台
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/auth/oauth/providers`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data[]` 中每一项的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `source` | string | 是 | 已配置且启用的平台标识 |
| `displayName` | string | 是 | 平台展示名称 |

响应数据样例：
```json
{"code":"OK","msg":"成功","data":[{"source":"GITHUB","displayName":"GitHub"}],"errors":[]}
```

#### 补充说明

- 只列本端配置完整且启用的平台，示例 GITHUB 不代表已经开通；不返回 App ID/Secret。

<a id="api-5"></a>

### 2.1.5 发起第三方登录或绑定

#### 基本信息

> 请求路径：`/api/v1/blog/auth/oauth/{source}/authorize`
>
> 请求方式：`POST`
>
> 接口描述：获取第三方授权地址
>
> 访问权限：LOGIN 公开，免图形验证码，超限返回 `429/RATE_LIMITED`；BIND 登录本人 + 最近 300 秒认证；按通用规则检查来源

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `source` | string | 是 | [Path] 服务端已启用平台的大写标识；未知或未启用 404 |
| `operation` | string | 是 | LOGIN 登录；BIND 绑定当前用户；不接收 redirectUri/userId/uuid |
| `__Host-dl-oauth-browser` | string | 否（缺失时由后端签发） | [Cookie] Secure、HttpOnly、SameSite=Lax、Path=/，仅绑定浏览器，不是业务登录凭证 |
| `X-Expected-User-Id` | string | BIND 是，LOGIN 否 | [Header] 页面预期账号，使用十进制用户 ID。 |
| `Origin` | string | 与 Referer 至少提供一项 | [Header] 匹配所属端 HTTPS Origin，缺失时按通用规则核对 Referer。 |

请求参数样例：`/api/v1/blog/auth/oauth/GITHUB/authorize`

```json
{"operation":"LOGIN"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `authorizationUrl` | string | 是 | 服务端生成的第三方授权 URL，前端不可自定回调地址 |
| `expiresIn` | 整数 | 是 | 剩余有效秒数 |

响应数据样例：
```http
Set-Cookie: __Host-dl-oauth-browser=<browser-id>; Max-Age=600; Path=/; Secure; HttpOnly; SameSite=Lax
```
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "authorizationUrl": "https://github.com/login/oauth/authorize?client_id=<configured>&state=<random>",
    "expiresIn": 300
  },
  "errors": []
}
```

#### 补充说明

- LOGIN 公开且仅接受已绑定第三方身份；未绑定返回 OAUTH_NOT_BOUND，必须先通过邮箱注册，再登录绑定。BIND 需当前有效会话及最近 300 秒认证。两者均校验 Origin，并设置/读取 OAuth 浏览器 Cookie；绑定使用弹窗保留发起页面。

<a id="api-6"></a>

### 2.1.6 第三方平台授权回调

#### 基本信息

> 请求路径：`/api/v1/blog/auth/oauth/{source}/callback`
>
> 请求方式：`GET`
>
> 接口描述：接收平台授权结果并跳转到固定完成页
>
> 访问权限：仅平台回调；发起端处理回调时校验 state、OAuth 流程 Cookie、流程及原会话（登记端与发起端不同时仅转发回发起端，不校验浏览器 Cookie 也不消费 state）；回调无需登录 Cookie
>
> 成功状态：`303 See Other`（可信流程或跨端中转）

#### 请求参数

参数格式：路径参数 + queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `source` | string | 是 | [Path] 服务端已启用平台的大写标识；未知或未启用 404 |
| `__Host-dl-oauth-browser` | string | 发起端处理回调时必填（登记端仅转发时不要求） | [Cookie] Secure、HttpOnly、SameSite=Lax、Path=/，仅绑定浏览器，不是业务登录凭证 |
| `state` | string | 是 | 与当前浏览器、平台和流程匹配，一次性 |
| `code` | string | 成功时 | 所选平台 GET 回调授权码；适配器负责平台实际参数 |
| `error` | string | 拒绝时 | 平台取消/错误标记，不透传平台说明 |
| `error_description` | string | 否 | 平台错误说明，仅允许带回；不交给业务、不写日志、不回显 |
| `iss` | string | 否 | 仅 GitHub 回调可带，值必须为 `https://github.com/login/oauth`，校验后不转发 |

请求参数样例：`/api/v1/blog/auth/oauth/GITHUB/callback?code=<platform-code>&state=<random-state>&iss=https%3A%2F%2Fgithub.com%2Flogin%2Foauth`

#### 响应数据

参数格式：`303` 重定向

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `Location` | string | 是 | 跨端登记回调时重定向至发起端 `/api/v1/{site}/auth/oauth/{source}/callback`；发起端最终重定向至固定前端完成页，成功 fragment 携带 `ticket` 与 `operation`（`LOGIN` 或 `BIND`），可信失败携带白名单错误码 |
| `Cache-Control` | string | 是 | no-store |
| `Referrer-Policy` | string | 是 | no-referrer |
| 响应体 | — | — | 成功重定向不返回 Result；不可信/无效流程直接返回对应 HTTP JSON 错误 |

响应数据样例：
```http
303 See Other
Location: https://blog.example.com/oauth/complete#ticket=<one-time-ticket>&operation=LOGIN
Cache-Control: no-store
Referrer-Policy: no-referrer
```

#### 补充说明

- 当平台注册的回调端与流程发起端不同时，登记端仅按 `state` 重定向回发起端回调地址，此时不校验浏览器 Cookie、也不消费 `state`；由发起端完成浏览器 Cookie 校验与 `state` 消费。
- 顶层 GET 使用流程 Cookie。BIND 还需原会话有效且属于目标用户，成功跳转 fragment 为 `#ticket=<one-time-ticket>&operation=BIND`。回调不签发本站 Token。
- 可信流程已消费后若数据库访问或提交失败，303 跳转到完成页 `#error=SERVICE_UNAVAILABLE`，不发票据，state 不可重放。

<a id="api-7"></a>

### 2.1.7 兑换一次性登录或绑定结果

#### 基本信息

> 请求路径：`/api/v1/blog/auth/oauth/exchange`
>
> 请求方式：`POST`
>
> 接口描述：使用回调票据取得登录会话或绑定结果
>
> 访问权限：同浏览器的 OAuth 流程 Cookie；BIND 须原会话 Cookie，LOGIN 可匿名兑换

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `ticket` | string | 是 | 回调得到的本站一次性票据，须匹配 `[A-Za-z0-9_-]{43}`（格式不符返回 400）；有效期 60 秒，不是平台 code 或本站 Token |
| `__Host-dl-oauth-browser` | string | 是 | [Cookie] Secure、HttpOnly、SameSite=Lax、Path=/，仅绑定浏览器，不是业务登录凭证 |
| `X-Expected-User-Id` | string | BIND 是，LOGIN 否 | [Header] 页面预期账号，使用十进制用户 ID。 |
| `Origin` | string | 与 Referer 至少提供一项 | [Header] 匹配所属端 HTTPS Origin，缺失时按通用规则核对 Referer。 |

请求参数样例：
```json
{"ticket":"d681988a-cbd0-4ef6-bdec-f84bfa234e16AbCdEfg"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `operation` | string | 是 | LOGIN 或 BIND |
| `session` | 对象 | 仅 LOGIN | 登录成功后的会话信息 |
| \|- `session.expiresIn` | 整数 | 是 | 博客登录有效期，259200 秒（3 天） |
| \|- `session.user` | 对象 | 是 | 当前用户资料 |
| \|- \|- `session.user.userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| \|- \|- `session.user.username` | string | 是 | 登录名 |
| \|- \|- `session.user.nickname` | string | 是 | 展示昵称 |
| \|- \|- `session.user.email` | string | 是 | 当前账号绑定的邮箱，可为 null |
| \|- \|- `session.user.avatar` | string | 是 | 公开头像 URL，可为 null |
| \|- \|- `session.user.intro` | string | 是 | 个人简介，可为 null |
| \|- \|- `session.user.status` | 整数 | 是 | 0 禁用、1 启用 |
| \|- \|- `session.user.hasPassword` | 布尔值 | 是 | 是否设置有效本站密码，不返回哈希 |
| \|- \|- `session.user.lastLoginTime` | UTC 时间 | 是 | 最近登录 UTC 时间，未登录可为 null |
| \|- \|- `session.user.createTime` | UTC 时间 | 是 | 创建时间 |
| \|- \|- `session.user.updateTime` | UTC 时间 | 是 | 修改时间 |
| `binding` | 对象 | 仅 BIND | 绑定成功的平台信息 |
| \|- `binding.source` | string | 是 | 已配置且启用的平台标识 |
| \|- `binding.createTime` | UTC 时间 | 是 | 创建时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "operation": "LOGIN",
    "session": {
      "expiresIn": 259200,
      "user": {
        "userId": "12", "username": "leaf", "nickname": "落叶", "email": null, "avatar": null,
        "intro": null, "status": 1
      }
    }
  },
  "errors": []
}
```

BIND 成功分支（仍为 200，原会话必须有效，不返回新 Session）：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"operation":"BIND","binding":{"source":"GITHUB","createTime":"2026-10-29T02:00:00.000Z"}},
  "errors": []
}
```

#### 补充说明

- 必须携带同一浏览器的 OAuth 流程 Cookie。Blog LOGIN 签发博客 Cookie 并返回 Session；BIND 必须带发起时的原会话 Cookie 和 `X-Expected-User-Id`，只返回 binding。票据有效期 60 秒且仅消费一次。

<a id="blog-auth-email-code"></a>

### 2.1.8 发送注册或登录邮箱验证码

#### 基本信息

> 请求路径：`/api/v1/blog/auth/email-code`
>
> 请求方式：`POST`
>
> 接口描述：向指定邮箱发送注册或登录验证码
>
> 访问权限：公开；无需登录，仍执行图形验证码及接口限流

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Captcha-Id` | string | 是 | [Header] 当前端图形验证码的随机标识 |
| `X-Captcha-Code` | string | 是 | [Header] 图形验证码的6位数字，保留前导零 |
| `email` | string | 是 | JSON；非空合法邮箱，最多254字符；服务端去首尾空白并转小写 |
| `purpose` | string | 是 | JSON；仅 REGISTER 或 LOGIN，不接受后台登录用途 |

仅接收表内 JSON 字段，不接受查询参数、额外或重复字段。图形验证码与邮件验证码不可互换。

请求参数样例：`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{"email":"leaf@example.test","purpose":"REGISTER"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。只有 SMTP 接受发送后才返回成功，不返回邮件验证码或会话。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 先消费图形验证码，再检查发送频率。REGISTER 用于注册，允许向新邮箱发送；LOGIN 用于博客邮箱登录，只发送到已绑定本站账号的邮箱。再次发送会替换同用途、同邮箱的旧验证码。 邮件验证码五分钟有效，按邮箱和用途隔离；所有用途与端共享每邮箱每60秒1次、每个可信 IP 每 60 秒 5 次的发送限额。

| HTTP / code | 说明 |
| --- | --- |
| 400 / VALIDATION_ERROR | 必填字段、邮箱、验证码格式、用途、JSON或查询参数不合法 |
| 400 / CAPTCHA_INVALID | 图形验证码缺失、无效、过期或已消费 |
| 401 / AUTH_FAILED | LOGIN 用途下该邮箱未注册 |
| 429 / RATE_LIMITED | 邮件发送限额超出，返回 Retry-After |
| 503 / SERVICE_UNAVAILABLE | 邮件未启用、SMTP发送失败或依赖不可用；发送失败清理已生成验证码 |
- 请求结束后[刷新图形验证码](API.md#captcha)。失败保留输入，不自动重试。

<a id="blog-auth-email-login"></a>

### 2.1.9 邮箱验证码登录

#### 基本信息

> 请求路径：`/api/v1/blog/auth/email-login`
>
> 请求方式：`POST`
>
> 接口描述：使用邮箱和 LOGIN 验证码建立博客会话
>
> 访问权限：公开；无需登录，仍执行图形验证码及接口限流

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Captcha-Id` | string | 是 | [Header] 当前端图形验证码的随机标识 |
| `X-Captcha-Code` | string | 是 | [Header] 图形验证码的6位数字，保留前导零 |
| `email` | string | 是 | JSON；非空合法邮箱，最多254字符；服务端去首尾空白并转小写 |
| `emailCode` | string | 是 | JSON；邮件中的6位纯数字字符串，保留前导零 |

仅接收表内 JSON 字段，不接受查询参数、额外或重复字段。图形验证码与邮件验证码不可互换。

请求参数样例：`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{"email":"leaf@example.test","emailCode":"012345"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。登录 Cookie 通过 `Set-Cookie` 下发。响应不含完整 IP、密码哈希或权限信息。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `expiresIn` | 整数 | 是 | 博客登录有效期，259200 秒（3 天） |
| `user` | 对象 | 是 | 当前用户资料 |
| \|- `user.userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| \|- `user.username` | string | 是 | 登录名 |
| \|- `user.nickname` | string | 是 | 展示昵称 |
| \|- `user.email` | string | 是 | 当前账号绑定的邮箱，可为 null |
| \|- `user.avatar` | string | 是 | 公开头像 URL，可为 null |
| \|- `user.intro` | string | 是 | 个人简介，可为 null |
| \|- `user.status` | 整数 | 是 | 0 禁用、1 启用 |
| \|- `user.hasPassword` | 布尔值 | 是 | 是否设置有效本站密码，不返回哈希 |
| \|- `user.lastLoginTime` | UTC 时间 | 是 | 最近登录 UTC 时间，未登录可为 null |
| \|- `user.createTime` | UTC 时间 | 是 | 创建时间 |
| \|- `user.updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "expiresIn": 259200,
    "user": {
      "userId": "12", "username": "leaf", "nickname": "落叶", "email": "leaf@example.test",
      "avatar": null, "intro": null, "status": 1, "hasPassword": false,
      "lastLoginTime": "2026-11-05T13:00:00.000Z", "createTime": "2026-11-01T00:00:00.000Z",
      "updateTime": "2026-11-01T00:00:00.000Z"
    }
  },
  "errors": []
}
```

#### 补充说明

- 先检查失败限额，再消费图形验证码。图形验证失败不校验邮件，也不计入密码或邮箱登录失败次数。
- 未注册邮箱清除该用途旧码。仅接受博客 LOGIN 邮件验证码，校验后即失效，错误或后续失败也不能复用。错误邮件验证码和 AUTH_FAILED 计入失败次数。
- 邮件验证通过后检查账号是否启用，再签发会话，无需本站密码。

| HTTP / code | 说明 |
| --- | --- |
| 400 / VALIDATION_ERROR | 必填字段、邮箱、验证码格式、用途、JSON或查询参数不合法 |
| 400 / CAPTCHA_INVALID | 图形验证码缺失、无效、过期或已消费 |
| 400 / EMAIL_CODE_INVALID | 邮件验证码错误、过期、用途不符或已消费 |
| 401 / AUTH_FAILED | 该邮箱未注册 |
| 403 / ACCOUNT_DISABLED | 账号已禁用 |
| 429 / RATE_LIMITED | 登录请求次数或失败次数超限，返回 Retry-After |
| 503 / SERVICE_UNAVAILABLE | Redis、数据库等依赖不可用，不能跳过校验或返回成功 |
- 请求结束后[刷新图形验证码](API.md#captcha)。失败保留输入，不自动重试。

<a id="blog-auth-math-captcha"></a>

### 2.1.10 获取评论和留言数字题目

#### 基本信息

> 请求路径：`/api/v1/blog/auth/math-captcha`
>
> 请求方式：`GET`
>
> 接口描述：获取发表或回复评论、留言所需的算术题
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/auth/math-captcha`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `captchaId` | string | 是 | 43位URL安全随机标识，独立于图形验证码用途 |
| `question` | string | 是 | 服务端生成的数字题目，如 `9 × 9 = ?`；不返回答案 |
| `expiresIn` | 整数 | 是 | 固定120秒，第一次校验即消费 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {"captchaId":"<43位URL安全随机字符串>","question":"9 × 9 = ?","expiresIn":120}, "errors": []
}
```

#### 补充说明

- 不接受查询参数或请求体。响应带 `Cache-Control: no-store`。
- 题目使用两个1至9整数的加、减或乘法，减法不产生负数；答案只存服务端。提交评论或留言时，将答案作为无前导零的字符串放入 `X-Captcha-Code`，`X-Captcha-Id` 使用本次返回标识。与登录图形验证码按用途隔离，不能互换。
- 与 Admin/Blog 图形验证码生成共用每个可信 IP 每 60 秒 30 次的限额；超限返回429/RATE_LIMITED和Retry-After，非法参数返回400/VALIDATION_ERROR，依赖不可用返回503/SERVICE_UNAVAILABLE。
- 使用入口、一次消费及失败刷新规则见[数字题目验证](API.md#captcha)。

<a id="group-2"></a>

<a id="blog-group-2"></a>

## 2.2 本人资料与安全设置

<a id="api-8"></a>

### 2.2.1 查询本人资料

#### 基本信息

> 请求路径：`/api/v1/blog/me`
>
> 请求方式：`GET`
>
> 接口描述：查询本人资料
>
> 访问权限：登录本人
>
> 版本校验：响应返回 `X-Revision`（string）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/me`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| `username` | string | 是 | 登录名 |
| `nickname` | string | 是 | 展示昵称 |
| `email` | string | 是 | 当前账号绑定的邮箱，可为 null |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `intro` | string | 是 | 个人简介，可为 null |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `hasPassword` | 布尔值 | 是 | 是否设置有效本站密码，不返回哈希 |
| `lastLoginTime` | UTC 时间 | 是 | 最近登录 UTC 时间，未登录可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```http
X-Revision: "<current-revision>"
```
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "userId": "12", "username": "leaf", "nickname": "落叶", "email": null, "avatar": null,
    "intro": null, "status": 1
  },
  "errors": []
}
```

<a id="api-9"></a>

### 2.2.2 修改本人资料

#### 基本信息

> 请求路径：`/api/v1/blog/me/profile`
>
> 请求方式：`PATCH`
>
> 接口描述：修改本人资料
>
> 访问权限：登录本人
>
> 版本校验：请求须用 `If-Revision` 原样提交详情的 `X-Revision`，响应返回 `X-Revision`（string）

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `If-Revision` | string | 是 | [Header] 原样携带详情 X-Revision |
| `nickname` | string | 否 | 提供时不可为 null，1~64 字符 |
| `email` | string | 否 | 去首尾空白（空白串转为 `null`），合法邮箱，≤254 字符，唯一；已绑定时不能传 `null` 或空白值（否则返回 `400/VALIDATION_ERROR`） |
| `emailCode` | string | 更换或首次绑定时必填 | 新邮箱收到的六位验证码 |
| `avatar` | string | 否 | 去首尾空白（空白串转为 `null`），外部 http(s) URL ≤2048 字符；`null` 或空白串清空 |
| `intro` | string | 否 | 去首尾空白（空白串转为 `null`），纯文本 ≤500 字符；`null` 或空白串清空；四项至少提供一项 |

请求参数样例：`If-Revision: "<revision-from-detail>"`

```json
{"nickname":"新落叶","email":"new@example.test","emailCode":"012345","avatar":null,"intro":null}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| `username` | string | 是 | 登录名 |
| `nickname` | string | 是 | 展示昵称 |
| `email` | string | 是 | 当前账号绑定的邮箱，可为 null |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `intro` | string | 是 | 个人简介，可为 null |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `hasPassword` | 布尔值 | 是 | 是否设置有效本站密码，不返回哈希 |
| `lastLoginTime` | UTC 时间 | 是 | 最近登录 UTC 时间，未登录可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```http
X-Revision: "<current-revision>"
```
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "userId": "12", "username": "leaf", "nickname": "新落叶", "email": "new@example.test",
    "avatar": null, "intro": null, "status": 1
  },
  "errors": []
}
```

#### 补充说明

- 昵称、邮箱、头像、简介至少提交一项，缺失的字段保持原值。头像和简介可传 null 清空。username、status、角色、权限不可改。
- 头像接受公开 HTTP(S) 图片地址，包括[公开展示图片](#display-image-content)。附件 API 路径及其等价绝对 URL（含路径编码、归一化后的形式）会被拒绝。

<a id="blog-email-change-code"></a>

### 2.2.3 发送本人换绑验证码

#### 基本信息

> 请求路径：`/api/v1/blog/me/email-change-code`
>
> 请求方式：`POST`
>
> 接口描述：向待绑定的新邮箱发送验证码
>
> 访问权限：登录本人（账号启用）

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `email` | string | 是 | 待绑定的新邮箱，去首尾空白并转小写，非空，合法邮箱格式，≤254 字符 |

请求参数样例：
```json
{"email":"new@example.test"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 成功表示邮件已提交发送。将六位验证码作为 `emailCode` 提交到[修改本人资料](#api-9)，五分钟有效，校验一次即失效。
- 发送超限返回 429。提交资料时验证码缺失、错误或过期返回 `400/EMAIL_CODE_INVALID`。

<a id="api-10"></a>

### 2.2.4 设置或修改本站密码

#### 基本信息

> 请求路径：`/api/v1/blog/me/password`
>
> 请求方式：`PUT`
>
> 接口描述：设置或修改本站密码
>
> 访问权限：登录本人

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `newPassword` | string | 是 | 同注册密码规则 |
| `currentPassword` | string | 条件必填 | 已有密码时必填且必须验证；纯第三方无密码账号必须省略 |

请求参数样例：
```json
{"newPassword":"New-example-password-2026","currentPassword":"Example-password-2026"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 最近 5 分钟认证（超时或无密码账号不满足近期 OAuth 认证返回 `403/REAUTH_REQUIRED`）；有密码验证 `currentPassword`（错误返回 `401/AUTH_FAILED`），无密码必须由最近第三方登录证明身份。成功撤销本人全部会话。
- 已有密码但未填写当前密码时，返回 400 和 `VALIDATION_ERROR`，提示“必须提供正确密码”。

<a id="api-11"></a>

### 2.2.5 清除本站密码

#### 基本信息

> 请求路径：`/api/v1/blog/me/password`
>
> 请求方式：`DELETE`
>
> 接口描述：清除本站密码
>
> 访问权限：登录本人

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `currentPassword` | string | 是 | 验证现有密码；无密码账号返回 STATE_CONFLICT |

请求参数样例：
```json
{"currentPassword":"Example-password-2026"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 最近 5 分钟认证（超时返回 `403/REAUTH_REQUIRED`）并验证现密码（错误返回 `401/AUTH_FAILED`，无密码账号返回 `409/STATE_CONFLICT`）；需确认至少保留一种可用第三方登录方式（否则返回 `409/LAST_LOGIN_METHOD`），成功撤销全部会话。

<a id="api-12"></a>

### 2.2.6 查询本人有效角色与权限

#### 基本信息

> 请求路径：`/api/v1/blog/me/capabilities`
>
> 请求方式：`GET`
>
> 接口描述：查询本人有效角色与权限
>
> 访问权限：登录本人

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/me/capabilities`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `roleCodes` | 数组 | 是 | 当前有效角色码，字典序 |
| `permissionCodes` | 数组 | 是 | 当前有效权限码，字典序 |
| `dataScopes` | 对象 | 是 | 按权限码列出可操作的数据范围 |
| \|- `dataScopes.<权限码>` | string | 是 | 键为具体权限码，`ALL` 表示全部，`SELF` 表示本人 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "roleCodes": ["member"], "permissionCodes": ["blog:article:like"],
    "dataScopes": {
      "blog:article:like": "SELF", "blog:comment:create": "SELF", "blog:comment:deleteOwn": "SELF",
      "blog:message:create": "SELF", "blog:message:deleteOwn": "SELF"
    }
  },
  "errors": []
}
```

#### 补充说明

- 普通 member 也可调用；仅返回当前有效授权，角色/权限字典序，数据范围按每个权限计算。

<a id="api-13"></a>

### 2.2.7 查询本人可访问菜单树

#### 基本信息

> 请求路径：`/api/v1/blog/me/menus`
>
> 请求方式：`GET`
>
> 接口描述：查询本人可访问菜单树
>
> 访问权限：登录本人

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/me/menus`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data[]` 中每一项的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `menuId` | string | 是 | 菜单 ID，十进制字符串 |
| `parentId` | string | 是 | 父节点 ID，十进制字符串，根节点为 null |
| `menuCode` | string | 是 | 稳定菜单编码 |
| `menuName` | string | 是 | 菜单名 |
| `menuType` | string | 是 | D 目录、M 页面、B 按钮 |
| `routeName` | string | 是 | 前端路由名，按钮为 null |
| `path` | string | 是 | 内部前端路径，非 API 路径，按钮为 null |
| `component` | string | 是 | 前端组件白名单键，按钮为 null |
| `icon` | string | 是 | 图标白名单键，可为 null |
| `permissionId` | string | 是 | 权限 ID；目录节点为 null，十进制字符串 |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `isVisible` | 整数 | 是 | 0 隐藏、1 显示；隐藏不撤权 |
| `keepAlive` | 整数 | 是 | 仅 M 页面可为 1 |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |
| `permissionCode` | string | 是 | 稳定接口权限码，目录节点为 null |
| `children` | 数组 | 是 | 子菜单，字段与当前节点相同。没有子菜单时返回 `[]` |
| \|- `children[].menuId` | string | 是 | 菜单 ID，十进制字符串 |
| \|- `children[].parentId` | string | 是 | 父节点 ID，十进制字符串，根节点为 null |
| \|- `children[].menuCode` | string | 是 | 稳定菜单编码 |
| \|- `children[].menuName` | string | 是 | 菜单名 |
| \|- `children[].menuType` | string | 是 | D 目录、M 页面、B 按钮 |
| \|- `children[].routeName` | string | 是 | 前端路由名，按钮为 null |
| \|- `children[].path` | string | 是 | 内部前端路径，非 API 路径，按钮为 null |
| \|- `children[].component` | string | 是 | 前端组件白名单键，按钮为 null |
| \|- `children[].icon` | string | 是 | 图标白名单键，可为 null |
| \|- `children[].permissionId` | string | 是 | 权限 ID；目录节点为 null，十进制字符串 |
| \|- `children[].sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| \|- `children[].isVisible` | 整数 | 是 | 0 隐藏、1 显示；隐藏不撤权 |
| \|- `children[].keepAlive` | 整数 | 是 | 仅 M 页面可为 1 |
| \|- `children[].status` | 整数 | 是 | 0 禁用、1 启用 |
| \|- `children[].createTime` | UTC 时间 | 是 | 创建时间 |
| \|- `children[].updateTime` | UTC 时间 | 是 | 修改时间 |
| \|- `children[].permissionCode` | string | 是 | 稳定接口权限码，目录节点为 null |
| \|- `children[].children` | 数组 | 是 | 子菜单，字段与当前节点相同。没有子菜单时返回 `[]` |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": [{
    "menuId": "100", "parentId": null, "menuCode": "content", "menuName": "内容管理", "menuType": "D",
    "routeName": "Content", "status": 1
  }],
  "errors": []
}
```

#### 补充说明

- 无 admin:access 返回 []。菜单授权与权限求交集并检查祖先；返回隐藏但有权的路由和按钮，按钮不能生成前端路由。

<a id="api-14"></a>

### 2.2.8 查询本人第三方绑定

#### 基本信息

> 请求路径：`/api/v1/blog/me/oauth-bindings`
>
> 请求方式：`GET`
>
> 接口描述：查询本人第三方绑定
>
> 访问权限：登录本人

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/me/oauth-bindings`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data[]` 中每一项的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `source` | string | 是 | 已配置且启用的平台标识 |
| `createTime` | UTC 时间 | 是 | 创建时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": [{"source":"GITHUB","createTime":"2026-10-29T02:00:00.000Z"}], "errors": []
}
```

#### 补充说明

- source 升序，只列当前配置完整且启用的平台绑定，仅返回平台和绑定时间，不暴露 uuid、绑定记录 ID 或第三方 Token。未启用或配置不完整的绑定记录仍保留在库中，不计为可用登录方式。

<a id="api-15"></a>

### 2.2.9 解绑本人第三方账号

#### 基本信息

> 请求路径：`/api/v1/blog/me/oauth-bindings/{source}`
>
> 请求方式：`DELETE`
>
> 接口描述：解绑本人第三方账号
>
> 访问权限：登录本人

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `source` | string | 是 | [Path] 服务端已启用平台的大写标识；未知或未启用 404 |

请求参数样例：`/api/v1/blog/me/oauth-bindings/GITHUB`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 最近认证；未绑定 404。检查剩余有效密码或可用平台绑定；禁止解绑最后登录方式，成功撤销全部会话。

<a id="blog-group-3"></a>

## 2.3 文章与附件

<a id="api-37"></a>

### 2.3.1 分页查询公开文章

#### 基本信息

> 请求路径：`/api/v1/blog/articles`
>
> 请求方式：`GET`
>
> 接口描述：分页查询公开文章
>
> 访问权限：公开；文章须公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 1~100，默认 10 |
| `keyword` | string | 否 | 可选 1~100 字，按本接口指定字段字面包含，不按 SQL 通配符解释 |
| `categoryId` | string | 否 | 可选，分类筛选，十进制字符串 |
| `tagId` | string | 否 | 可选，标签筛选，十进制字符串 |
| `authorId` | string | 否 | 可选，作者筛选；与分类、标签、关键词和月份同时满足，不作为登录身份，十进制字符串 |
| `month` | string | 否 | 可选，合法 YYYY-MM，年份 1000~9999；按 UTC 月份过滤 |

请求参数样例：`/api/v1/blog/articles?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleId` | string | 是 | 文章 ID，十进制字符串 |
| `author` | 对象 | 是 | 作者公开资料 |
| \|- `author.userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| \|- `author.nickname` | string | 是 | 展示昵称 |
| \|- `author.avatar` | string | 是 | 公开头像 URL，可为 null |
| `category` | 对象 | 是 | 当前分类，未设置或前台隐藏时 null |
| \|- `category.categoryId` | string | 是 | 分类 ID，十进制字符串 |
| \|- `category.categoryName` | string | 是 | 分类名称 |
| \|- `category.slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| \|- `category.description` | string | 是 | 分类说明，可为 null |
| \|- `category.sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `title` | string | 是 | 文章标题 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `summary` | string | 是 | 文章摘要，可空串 |
| `coverUrl` | string | 是 | 封面 URL，可为 null |
| `articleType` | 整数 | 是 | 1 原创、2 转载、3 翻译 |
| `originalUrl` | string | 是 | 原文 URL，可为 null |
| `isTop` | 整数 | 是 | 0 普通、1 置顶 |
| `allowComment` | 整数 | 是 | 0 禁止、1 允许。发表评论还需站点开启评论 |
| `viewCount` | string | 是 | 累计浏览量 |
| `likeCount` | string | 是 | 当前点赞数 |
| `commentCount` | string | 是 | 已通过审核且当前可见的评论数 |
| `publishTime` | UTC 时间 | 是 | 首次发布时间，未发布可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |
| `tags` | 数组 | 是 | 按 `tagId` 升序排列，无标签时返回 `[]` |
| \|- `tags[].tagId` | string | 是 | 标签 ID，十进制字符串 |
| \|- `tags[].tagName` | string | 是 | 标签名称 |
| \|- `tags[].slug` | string | 是 | 稳定 URL 标识，区分大小写 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "articleId": "101", "author": {"userId":"12","nickname":"落叶","avatar":null}, "category": null,
      "title": "第一片落叶", "slug": "first-leaf", "summary": "记录与分享"
    }]
  },
  "errors": []
}
```

#### 补充说明

- 文章须同时满足所有筛选条件。先按置顶状态，再按发布时间和文章 ID 降序排列（`isTop DESC,publishTime DESC,articleId DESC`）。`keyword` 匹配标题、摘要和 Markdown 原文中的字面文本。隐藏分类不会返回。
- 示例见[文章场景速查](#article-scenarios)及[按作者筛选](#article-author-query)。

<a id="api-38"></a>

### 2.3.2 按 slug 查询公开文章详情

#### 基本信息

> 请求路径：`/api/v1/blog/articles/{slug}`
>
> 请求方式：`GET`
>
> 接口描述：按 slug 查询公开文章详情
>
> 访问权限：公开；文章须公开

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `slug` | string | 是 | [Path] 文章 slug，匹配 `[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*`，≤200，区分大小写 |

请求参数样例：`/api/v1/blog/articles/first-leaf`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleId` | string | 是 | 文章 ID，十进制字符串 |
| `author` | 对象 | 是 | 作者公开资料 |
| \|- `author.userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| \|- `author.nickname` | string | 是 | 展示昵称 |
| \|- `author.avatar` | string | 是 | 公开头像 URL，可为 null |
| `category` | 对象 | 是 | 当前分类，未设置或前台隐藏时 null |
| \|- `category.categoryId` | string | 是 | 分类 ID，十进制字符串 |
| \|- `category.categoryName` | string | 是 | 分类名称 |
| \|- `category.slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| \|- `category.description` | string | 是 | 分类说明，可为 null |
| \|- `category.sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `title` | string | 是 | 文章标题 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `summary` | string | 是 | 文章摘要，可空串 |
| `coverUrl` | string | 是 | 封面 URL，可为 null |
| `articleType` | 整数 | 是 | 1 原创、2 转载、3 翻译 |
| `originalUrl` | string | 是 | 原文 URL，可为 null |
| `isTop` | 整数 | 是 | 0 普通、1 置顶 |
| `allowComment` | 整数 | 是 | 0 禁止、1 允许。发表评论还需站点开启评论 |
| `viewCount` | string | 是 | 累计浏览量 |
| `likeCount` | string | 是 | 当前点赞数 |
| `commentCount` | string | 是 | 已通过审核且当前可见的评论数 |
| `publishTime` | UTC 时间 | 是 | 首次发布时间，未发布可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |
| `tags` | 数组 | 是 | 按 `tagId` 升序排列，无标签时返回 `[]` |
| \|- `tags[].tagId` | string | 是 | 标签 ID，十进制字符串 |
| \|- `tags[].tagName` | string | 是 | 标签名称 |
| \|- `tags[].slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `markdownContent` | string | 是 | 公开文章的 Markdown 原文。网页渲染后须清理 HTML |
| `fileUrls` | object | 否 | 正文原链接到 HTTPS CDN 直链的映射，仅有可转换资源时提供。清理 HTML 后按 img 的 src 和 a 的 href 精确查表，未命中走原路径 |
| `wordCount` | string | 是 | 正文可见字数，忽略 Markdown 标记、链接目标和代码块 |
| `readingMinutes` | 整数 | 是 | 预计阅读分钟数，按每分钟 300 字向上取整，最少 1 分钟 |
| `prevArticle` | 对象 | 是 | 更早的公开文章，可为 null |
| \|- `prevArticle.articleId` | string | 是 | 文章 ID，十进制字符串 |
| \|- `prevArticle.title` | string | 是 | 文章标题 |
| \|- `prevArticle.slug` | string | 是 | 文章地址标识 |
| `nextArticle` | 对象 | 是 | 更晚的公开文章，可为 null |
| \|- `nextArticle.articleId` | string | 是 | 文章 ID，十进制字符串 |
| \|- `nextArticle.title` | string | 是 | 文章标题 |
| \|- `nextArticle.slug` | string | 是 | 文章地址标识 |
| `relatedArticles` | 对象数组 | 是 | 同分类的公开文章，最多 6 篇 |
| \|- `relatedArticles[].articleId` | string | 是 | 文章 ID，十进制字符串 |
| \|- `relatedArticles[].title` | string | 是 | 文章标题 |
| \|- `relatedArticles[].slug` | string | 是 | 文章地址标识 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "articleId": "101", "author": {"userId":"12","nickname":"落叶","avatar":null}, "category": null,
    "title": "第一片落叶", "slug": "first-leaf", "summary": "记录与分享",
    "markdownContent": "# 第一片落叶\n\n记录与分享。"
  },
  "errors": []
}
```

#### 补充说明

- 每次成功读取增加一次 `view_count`，失败不计数。即使命中缓存，也会检查文章是否公开并执行[公开 GET 限流](API.md#request-protection)，不按访客去重。直链在返回时核对引用。使用兼容路径时，引用与存储可用性由[公开文章附件接口](#api-85)在读取附件时独立校验。
- 私密、草稿、下架、回收站或未到发布时间均返回 404，携带 Token 也一样。上下篇和推荐只含公开文章，见[导航与阅读统计](API_CONTRACT.md#model-12-15)。
- 详情必须含字符串 `markdownContent`，空串有效，缺失或类型错误应拒绝响应。列表不含正文。网页渲染原文后须清理 HTML，排版偏好只保存在浏览器。写入只接受 Markdown，拒绝 `htmlContent`，见[接口开发约定](API_CONTRACT.md)。

<a id="api-39"></a>

### 2.3.3 分页查询文章月归档

#### 基本信息

> 请求路径：`/api/v1/blog/archives`
>
> 请求方式：`GET`
>
> 接口描述：分页查询文章月归档
>
> 访问权限：公开；文章须公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 1~100，默认 10 |

请求参数样例：`/api/v1/blog/archives?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `month` | string | 是 | UTC 年月 YYYY-MM |
| `articleCount` | string | 是 | 该月公开文章数，字符串 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{"month":"2026-10","articleCount":"1"}]
  },
  "errors": []
}
```

#### 补充说明

- 只统计公开文章，按 UTC 月份（`YYYY-MM`）从新到旧排列。将 `month` 传给文章列表即可查看当月文章。

<a id="api-87"></a>

### 2.3.4 查询文章热门榜

#### 基本信息

> 请求路径：`/api/v1/blog/article-rankings`
>
> 请求方式：`GET`
>
> 接口描述：查询文章热门榜
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `period` | string | 否 | site全站/month本月，默认site |
| `metric` | string | 否 | view浏览/like点赞，默认view |
| `limit` | 整数 | 否 | 默认5，1~20 |

请求参数样例：`/api/v1/blog/article-rankings?period=month&metric=view&limit=5`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data[]` 中每一项的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleId` | string | 是 | 公开文章ID，十进制字符串 |
| `title` | string | 是 | 标题 |
| `slug` | string | 是 | URL标识 |
| `summary` | string | 是 | 摘要 |
| `coverUrl` | string | 是 | 外部 HTTP(S) 公开封面或当前文章的规范附件路径（如 `/api/v1/blog/articles/101/files/42/content`），可为 null |
| `viewCount` | string | 是 | 文章累计阅读数 |
| `likeCount` | string | 是 | 当前点赞明细数 |
| `hotValue` | string | 是 | 按metric选择的累计阅读数或点赞数 |
| `publishTime` | UTC 时间 | 是 | 首次发布时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": [{
    "articleId": "101", "title": "第一片落叶", "slug": "first-leaf", "summary": "记录与分享", "coverUrl": null,
    "viewCount": "120", "likeCount": "15", "hotValue": "120", "publishTime": "2026-10-30T02:00:00.000Z"
  }],
  "errors": []
}
```

#### 补充说明

- `period` 与 `metric` 组合为四个榜单。month 仅筛选 UTC 本月首次发布的文章，按累计阅读量或点赞数排名。
- 只统计公开文章，按 `hotValue DESC,publishTime DESC,articleId DESC` 排序，查询不增加阅读量。

<a id="api-59"></a>

### 2.3.5 分页查询文章公开评论

#### 基本信息

> 请求路径：`/api/v1/blog/articles/{articleId}/comments`
>
> 请求方式：`GET`
>
> 接口描述：分页查询文章公开评论
>
> 访问权限：可选登录，省略预期账号按匿名处理，提供时校验博客会话，文章须公开

#### 请求参数

参数格式：路径参数 + queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Expected-User-Id` | string | 否 | [Header] 页面预期的十进制用户 ID |
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~50 |
| `parentId` | string | 否 | 缺失仅根评论；提供时分页查询该可见评论下的全部层级回复，不包含该评论本身，十进制字符串 |

请求参数样例：`/api/v1/blog/articles/101/comments?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `commentId` | string | 是 | 评论 ID，十进制字符串 |
| `articleId` | string | 是 | 文章 ID，十进制字符串 |
| `parentId` | string | 是 | 父节点 ID，十进制字符串，根节点为 null |
| `content` | string | 是 | 纯文本评论 |
| `location` | string | 是 | 发布时的省市或国家；回环为本地，未知时可为 null |
| `userAgentOs` | string | 是 | 从请求 User-Agent 识别的操作系统类型，未知为 null |
| `userAgentBrowser` | string | 是 | 浏览器类型，未知为 null；不公开原始 User-Agent/IP |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |
| `author` | 对象 | 是 | 作者公开资料 |
| \|- `author.userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| \|- `author.nickname` | string | 是 | 展示昵称 |
| \|- `author.avatar` | string | 是 | 公开头像 URL，可为 null |
| `replyCount` | string | 是 | 当前读者可见的全部后代回复数 |
| `replyTarget` | 对象 | 是 | 直接回复对象；根评论为 null |
| \|- `replyTarget.nickname` | string | 是 | 回复对象的当前昵称，可为 null |
| \|- `replyTarget.content` | string | 是 | 回复对象的原文摘要，最多 120 字，按文本展示 |
| `replyable` | 布尔值 | 是 | 当前评论及全部祖先是否通过审核；发表仍须满足权限与文章开关 |
| `siteAuthor` | 布尔值 | 是 | 评论者当前有启用的作者或管理员角色，显示本站作者 |
| `siteAdmin` | 布尔值 | 是 | 评论者当前有启用的管理员角色 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "commentId": "201", "articleId": "101", "parentId": null, "content": "感谢分享。", "status": 1,
      "replyCount": "2", "replyTarget": null, "replyable": true,
      "createTime": "2026-10-29T02:00:00.000Z"
    }]
  },
  "errors": []
}
```

#### 补充说明

- 每页最多50；不传parentId为根节点，按createTime DESC,commentId DESC排序；传入后将该节点下的全部层级回复合并分页，按createTime ASC,commentId ASC排序。
- 响应parentId仍是真实的直接回复目标，不改写为根节点。带有效会话时保留本人待审、驳回内容，全部祖先也须审核通过或属于本人；其他用户不能读取未通过内容。
- total按当前查询范围计数，replyCount统计当前读者可见的全部后代。
- replyTarget返回直接回复对象的昵称及最多120字符的原文摘要，跨页也可读取；replyable仅在当前节点及全部祖先通过审核时为true，发表仍检查会话权限及文章开关。匿名结果使用公开缓存，有效会话查询直接回源。

<a id="api-60"></a>

### 2.3.6 发表评论或回复

#### 基本信息

> 请求路径：`/api/v1/blog/articles/{articleId}/comments`
>
> 请求方式：`POST`
>
> 接口描述：发表评论或回复
>
> 访问权限：登录 + `blog:comment:create`；目标文章须 PUBLIC
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Captcha-Id` | string | 是 | [Header] 见[数字题目](#blog-auth-math-captcha) |
| `X-Captcha-Code` | string | 是 | [Header] 数字题答案，不带前导零 |
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `content` | string | 是 | trim 后 1~2000 字符纯文本 |
| `parentId` | string | 否 | 默认 null；非 null 须同篇文章、已通过且祖先可见，十进制字符串 |

请求参数样例：`/api/v1/blog/articles/101/comments`，`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 81`

```json
{"content":"感谢分享。","parentId":null}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `commentId` | string | 是 | 评论 ID，十进制字符串 |
| `articleId` | string | 是 | 文章 ID，十进制字符串 |
| `userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| `parentId` | string | 是 | 父节点 ID，十进制字符串，根节点为 null |
| `articleTitle` | string | 是 | 本接口固定为 `null` |
| `articleSlug` | string | 是 | 本接口固定为 `null` |
| `rootParentId` | string | 是 | 本接口固定为 `null` |
| `page` | 整数 | 是 | 本接口固定为 `null` |
| `content` | string | 是 | 纯文本评论 |
| `location` | string | 是 | 发布时的省市或国家；回环为本地，未知时可为 null |
| `userAgentOs` | string | 是 | 从请求 User-Agent 识别的操作系统类型，未知为 null |
| `userAgentBrowser` | string | 是 | 浏览器类型，未知为 null；不公开原始 User-Agent/IP |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {"commentId":"201","articleId":"101","userId":"12","parentId":null,"content":"感谢分享。","status":0},
  "errors": []
}
```

#### 补充说明

- 示例为普通用户开启审核时的待审结果。符合[免审规则](#discussion-review)或关闭审核时 `status=1`。
- 需要 `blog:comment:create`；文章须公开，站点和文章都须开启评论。

<a id="api-67"></a>

### 2.3.7 查询本人点赞状态

#### 基本信息

> 请求路径：`/api/v1/blog/articles/{articleId}/like`
>
> 请求方式：`GET`
>
> 接口描述：查询本人点赞状态
>
> 访问权限：登录且启用，仅操作本人；目标文章须 PUBLIC

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/blog/articles/101/like`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `liked` | 布尔值 | 是 | 当前用户是否点赞 |
| `likeCount` | string | 是 | 当前点赞数 |

响应数据样例：
```json
{"code":"OK","msg":"成功","data":{"liked":false,"likeCount":"0"},"errors":[]}
```

#### 补充说明

- 须登录本人但不要求 like 权限；文章须公开。

<a id="api-68"></a>

### 2.3.8 点赞文章

#### 基本信息

> 请求路径：`/api/v1/blog/articles/{articleId}/like`
>
> 请求方式：`PUT`
>
> 接口描述：点赞文章
>
> 访问权限：登录 + `blog:article:like`；目标文章须 PUBLIC

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/blog/articles/101/like`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `liked` | 布尔值 | 是 | 当前用户是否点赞 |
| `likeCount` | string | 是 | 当前点赞数 |

响应数据样例：
```json
{"code":"OK","msg":"成功","data":{"liked":true,"likeCount":"1"},"errors":[]}
```

#### 补充说明

- 复合主键去重，重复 PUT 保持 liked=true，不是 toggle，不收 userId。

<a id="api-69"></a>

### 2.3.9 取消文章点赞

#### 基本信息

> 请求路径：`/api/v1/blog/articles/{articleId}/like`
>
> 请求方式：`DELETE`
>
> 接口描述：取消文章点赞
>
> 访问权限：登录 + `blog:article:like`；目标文章须 PUBLIC

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/blog/articles/101/like`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `liked` | 布尔值 | 是 | 当前用户是否点赞 |
| `likeCount` | string | 是 | 当前点赞数 |

响应数据样例：
```json
{"code":"OK","msg":"成功","data":{"liked":false,"likeCount":"0"},"errors":[]}
```

#### 补充说明

- 不存在也成功且 liked=false；下架后不开放此路径，既有明细保留。

<a id="api-85"></a>

### 2.3.10 读取公开文章附件

#### 基本信息

> 请求路径：`/api/v1/blog/articles/{articleId}/files/{fileId}/content`
>
> 请求方式：`GET`
>
> 接口描述：读取公开文章附件
>
> 访问权限：公开；文章须公开
>
> 成功状态：`200 OK`（完整）或 `206 Partial Content`（分段）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `fileId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `Range` | string | 否 | [Header] 请求指定字节范围 |

请求参数样例：`/api/v1/blog/articles/101/files/42/content`

#### 响应数据

参数格式：文件流

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| 响应体 | 二进制 | 是 | 已存储文件字节（图片可能已压缩），不是 Result；响应头包含 `Accept-Ranges: bytes`，单区间返回 206 和 `Content-Range`，无可读字节时返回 416、`Content-Range: bytes */总字节数` 和空正文 |
| `Content-Type` | string | 是 | 服务端确认的文件实际 MIME 类型（如 `image/png`、`image/jpeg`、`image/webp`、`audio/mpeg`、`audio/wav`、`audio/ogg`、`audio/flac`、`audio/mp4`、`audio/aac`、`text/plain;charset=UTF-8`、`application/json` 等） |
| `Content-Length` | 整数 | 是 | 实际文件字节数 |
| `Content-Disposition` | string | 是 | inline；filename* 使用安全 UTF-8 编码 |
| `X-Content-Type-Options` | string | 是 | nosniff |
| `Cache-Control` | string | 是 | no-store；下架/撤销引用后重新鉴权 |

本站上传的音频单文件最多 128 MiB。MP3、WAV、FLAC、M4A、AAC 分别返回 `audio/mpeg`、`audio/wav`、`audio/flac`、`audio/mp4`、`audio/aac`，OGG 和 OPUS 均返回 `audio/ogg`。

响应数据样例：
```http
200 OK
Content-Type: image/png
Content-Length: 2048
Content-Disposition: inline; filename*=UTF-8''leaf.png
X-Content-Type-Options: nosniff
Cache-Control: no-store

<PNG binary>
```

#### 补充说明

- 文章须公开，且正文或封面实际引用该文件。文章未公开时，即使携带 Token 也返回 404。

<a id="article-author-query"></a>

#### 按作者筛选文章

调用[公开文章列表](#api-37)，返回分页文章列表，`authorId`（ID，可选）可与分类、标签、`keyword`（1~100 字）和月份组合，省略时不限作者。`total` 与 `records` 使用相同条件，排序为 `isTop DESC,publishTime DESC,articleId DESC`。

`GET /api/v1/blog/articles?authorId=12&categoryId=1&tagId=1&page=1&pageSize=10`

ID 取自 `author.userId` 或[公开作者列表](#api-154)。格式无效返回 400，作者不存在或无 公开文章时返回空页，不暴露账号、草稿或私密文章信息。简介使用[公开作者详情](#api-155)。

<a id="blog-group-4"></a>

## 2.4 作者主页

<a id="api-154"></a>

### 2.4.1 分页查询公开作者

#### 基本信息

> 请求路径：`/api/v1/blog/authors`
>
> 请求方式：`GET`
>
> 接口描述：作者发现页及作者筛选器，只列出至少有一篇 PUBLIC 文章的作者
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 1~100，默认 10 |

请求参数样例：`/api/v1/blog/authors?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `userId` | string | 是 | 作者 ID，可用于前台 authorId 筛选，十进制字符串 |
| `nickname` | string | 是 | 当前公开昵称，1~64 字 |
| `avatar` | string | 是 | 公开头像，HTTP(S) 图片链接，可为 null |
| `intro` | string | 是 | 个人简介，1~500 字，可为 null |
| `articleCount` | string | 是 | 当前 公开文章数的十进制字符串，不含草稿/下架/回收/私密文章 |
| `lastPublishTime` | UTC 时间 | 是 | 该作者最新一篇公开文章的首次发布时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "userId": "12", "nickname": "落叶", "avatar": null, "intro": "记录与分享", "articleCount": "3",
      "lastPublishTime": "2026-10-30T02:00:00.000Z"
    }]
  },
  "errors": []
}
```

#### 补充说明

- 按 `articleCount DESC,userId ASC` 排序，列表、数量和总作者数在同一时间点统计；不是按 author 角色或后台权限枚举用户。最后一篇 PUBLIC 文章下架/转私密/回收后，该作者从公开作者列表消失。
- 不得返回 username、email、密码、OAuth 绑定、lastLoginTime、角色、权限或管理员标志。

<a id="api-155"></a>

### 2.4.2 查询作者公开资料

#### 基本信息

> 请求路径：`/api/v1/blog/authors/{userId}`
>
> 请求方式：`GET`
>
> 接口描述：公开作者主页的资料区与公开文章数
>
> 访问权限：公开；目标须至少有一篇 PUBLIC 文章

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `userId` | string | 是 | [Path] 作者用户 ID，不是当前登录用户身份，十进制字符串 |

请求参数样例：`/api/v1/blog/authors/12`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。文章另按[作者分页查询](#article-author-query)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `userId` | string | 是 | 作者 ID，可用于前台 authorId 筛选，十进制字符串 |
| `nickname` | string | 是 | 当前公开昵称，1~64 字 |
| `avatar` | string | 是 | 公开头像，HTTP(S) 图片链接，可为 null |
| `intro` | string | 是 | 个人简介，1~500 字，可为 null |
| `articleCount` | string | 是 | 当前 公开文章数的十进制字符串，不含草稿/下架/回收/私密文章 |
| `lastPublishTime` | UTC 时间 | 是 | 该作者最新一篇公开文章的首次发布时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "userId": "12", "nickname": "落叶", "avatar": null, "intro": "记录与分享", "articleCount": "3",
    "lastPublishTime": "2026-10-30T02:00:00.000Z"
  },
  "errors": []
}
```

#### 补充说明

- 不存在和没有 公开文章统一返回 `404/NOT_FOUND`，管理员 Token 不放宽。读取不改变用户最近登录时间或文章阅读量。不同请求间可能发生下架，因此主页成功后文章列表仍可能为空；两次请求的结果可能不同。

<a id="blog-group-5"></a>

## 2.5 分类与标签

<a id="api-47"></a>

### 2.5.1 分页查询公开分类

#### 基本信息

> 请求路径：`/api/v1/blog/categories`
>
> 请求方式：`GET`
>
> 接口描述：分页查询公开分类
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 1~100，默认 10 |

请求参数样例：`/api/v1/blog/categories?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `categoryId` | string | 是 | 分类 ID，十进制字符串 |
| `categoryName` | string | 是 | 分类名称 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `description` | string | 是 | 分类说明，可为 null |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `articleCount` | string | 是 | 关联的公开文章数，没有时返回 `"0"` |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "categoryId": "1", "categoryName": "技术", "slug": "tech", "description": null, "sortOrder": 0,
      "articleCount": "3"
    }]
  },
  "errors": []
}
```

#### 补充说明

- 仅返回 status=1 的分类，按 sortOrder、categoryId 升序。没有公开文章时 `articleCount` 为 `"0"`。

<a id="api-53"></a>

### 2.5.2 分页查询公开标签

#### 基本信息

> 请求路径：`/api/v1/blog/tags`
>
> 请求方式：`GET`
>
> 接口描述：分页查询公开标签
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 1~100，默认 10 |

请求参数样例：`/api/v1/blog/tags?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `tagId` | string | 是 | 标签 ID，十进制字符串 |
| `tagName` | string | 是 | 标签名称 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `articleCount` | string | 是 | 关联的公开文章数，没有时返回 `"0"` |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{"tagId":"1","tagName":"Java","slug":"java","articleCount":"3"}]
  },
  "errors": []
}
```

#### 补充说明

- 按 tagId 升序。没有关联公开文章时 `articleCount` 为 `"0"`。

<a id="api-156"></a>

### 2.5.3 按 slug 查询公开分类详情

#### 基本信息

> 请求路径：`/api/v1/blog/categories/{slug}`
>
> 请求方式：`GET`
>
> 接口描述：直接打开分类页时解析 slug，取得分类资料、ID 和公开文章数
>
> 访问权限：公开；分类 status=1

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `slug` | string | 是 | [Path] ASCII `[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*`，最长 100，区分大小写 |

请求参数样例：`/api/v1/blog/categories/tech`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `categoryId` | string | 是 | 非 null，供文章列表 categoryId 筛选，十进制字符串 |
| `categoryName` | string | 是 | 分类名称，1~64 字 |
| `slug` | string | 是 | 当前 slug |
| `description` | string | 是 | 分类说明，1~255 字，可为 null |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `articleCount` | string | 是 | 该分类当前 公开文章数，允许 "0" |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "categoryId": "1", "categoryName": "技术", "slug": "tech", "description": null, "sortOrder": 0,
    "articleCount": "3"
  },
  "errors": []
}
```

#### 补充说明

- 不存在或隐藏分类统一 `404/NOT_FOUND`，包括携带后台 Token 的情况；展示中但没有公开文章的分类返回详情及 articleCount="0"。
- 取得 ID 后调用 `GET /api/v1/blog/articles?categoryId=1`，文章数口径与该列表一致。slug 改名后旧值 404，不新增重定向历史。

<a id="api-157"></a>

### 2.5.4 按 slug 查询公开标签详情

#### 基本信息

> 请求路径：`/api/v1/blog/tags/{slug}`
>
> 请求方式：`GET`
>
> 接口描述：直接打开标签页时解析 slug，取得标签 ID 和公开文章数
>
> 访问权限：公开；标签无 status 字段

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `slug` | string | 是 | [Path] ASCII `[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*`，最长 100，区分大小写 |

请求参数样例：`/api/v1/blog/tags/java`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `tagId` | string | 是 | 标签 ID，供文章列表 tagId 筛选，十进制字符串 |
| `tagName` | string | 是 | 标签名称，1~64 字 |
| `slug` | string | 是 | 当前 slug |
| `articleCount` | string | 是 | 当前关联的不同 公开文章数，允许 "0" |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {"tagId":"1","tagName":"Java","slug":"java","articleCount":"2"}, "errors": []
}
```

#### 补充说明

- 不存在返回 `404/NOT_FOUND`；已存在但没有公开文章返回详情及 articleCount="0"。
- 取得 ID 后调用 `GET /api/v1/blog/articles?tagId=1`；文章数与该列表一致，只统计公开文章。slug 改名后旧值 404。分类/标签详情都不返回后台 X-Revision 或非公开文章计数。

<a id="blog-group-6"></a>

## 2.6 留言板与审核

<a id="api-109"></a>

### 2.6.1 分页读取可见留言或回复

#### 基本信息

> 请求路径：`/api/v1/blog/messages`
>
> 请求方式：`GET`
>
> 接口描述：分页读取可见留言或回复
>
> 访问权限：可选登录，省略预期账号按匿名处理，提供时校验博客会话

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Expected-User-Id` | string | 否 | [Header] 页面预期的十进制用户 ID |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~50 |
| `parentId` | string | 否 | 缺失仅根留言；提供时分页查询该可见留言下的全部层级回复，不包含该留言本身，十进制字符串 |

请求参数样例：`/api/v1/blog/messages?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `messageId` | string | 是 | 留言ID，十进制字符串 |
| `parentId` | string | 是 | 直接回复目标；根留言为 null，十进制字符串 |
| `replyCount` | string | 是 | 当前读者可见的全部后代回复数量；无回复为"0" |
| `replyTarget` | 对象 | 是 | 直接回复对象；根留言为 null |
| \|- `replyTarget.nickname` | string | 是 | 回复对象的当前昵称，可为 null |
| \|- `replyTarget.content` | string | 是 | 回复对象的原文摘要，最多 120 字，按文本展示 |
| `replyable` | 布尔值 | 是 | 当前留言及全部祖先是否通过审核；发表仍须满足私密范围、权限与开关 |
| `siteAuthor` | 布尔值 | 是 | 留言者当前有启用的作者或管理员角色，显示本站作者 |
| `siteAdmin` | 布尔值 | 是 | 留言者当前有启用的管理员角色 |
| `author` | 对象 | 是 | 留言者的公开资料（始终返回对象，内部属性按实际可空） |
| \|- `author.userId` | string | 是 | 本站用户ID，十进制字符串 |
| \|- `author.nickname` | string | 是 | 当前昵称 |
| \|- `author.avatar` | string | 是 | 当前公开头像，HTTP(S) 链接，可为 null |
| `content` | string | 是 | 原文 |
| `location` | string | 是 | 发布时从可信 IP 解析的省市或国家；未知为 null，不公开完整 IP |
| `userAgentOs` | string | 是 | 发布时识别的操作系统类型；未知为 null |
| `userAgentBrowser` | string | 是 | 发布时识别的浏览器类型；未知为 null，不公开原始 User-Agent |
| `htmlContent` | string | 是 | 经过安全处理的 HTML；纯文本转义并保留换行 |
| `contentFormat` | 整数 | 是 | 0 纯文本、1 Markdown |
| `isSecret` | 整数 | 是 | 0 公开、1 悄悄话 |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `editedAt` | UTC 时间 | 是 | 最近作者编辑时间，未编辑时为 null |
| `isOwn` | 布尔值 | 是 | 公开列表、本人列表及创建响应均使用此字段名。按当前会话计算，匿名恒为 false |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 最后更新时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "messageId": "301", "parentId": null, "author": {"userId":"12","nickname":"落叶","avatar":null},
      "location": "江苏省 南京市", "userAgentOs": "Windows", "userAgentBrowser": "Edge",
      "content": "你好，欢迎交流。", "htmlContent": "<p>你好，欢迎交流。</p>", "contentFormat": 0, "status": 1,
      "replyCount": "2", "replyTarget": null, "replyable": true
    }]
  },
  "errors": []
}
```

#### 补充说明

- 匿名只读取审核通过的公开节点；合法会话可额外读取本人待审/驳回节点及当前私密线程允许的内容。从根节点向下检查时，首个私密节点的作者作为该私密链的接收者；进入私密链后，每个节点均要求当前查看者为该接收者或该节点作者，并继续检查审核状态。
- 完整祖先链必须可见，total统计当前查询范围内的可见节点。replyCount为当前读者可见的全部后代数量，以字符串返回，与以该节点为parentId查询整组回复的total一致。
- 根留言及整组回复均按createTime ASC,messageId ASC排序。不可见父节点404。
- 响应parentId保留真实的直接回复目标；replyTarget返回直接回复对象的昵称及最多120字符原文摘要，跨页仍可查看。replyable要求当前节点及全部祖先通过审核；私密范围、会话权限及开关仍由发表接口复核。

<a id="api-110"></a>

### 2.6.2 发表或回复留言

#### 基本信息

> 请求路径：`/api/v1/blog/messages`
>
> 请求方式：`POST`
>
> 接口描述：发表或回复留言
>
> 访问权限：登录 + `blog:message:create`；始终限制本人归属
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Captcha-Id` | string | 是 | [Header] 见[数字题目](#blog-auth-math-captcha) |
| `X-Captcha-Code` | string | 是 | [Header] 数字题答案，不带前导零 |
| `parentId` | string | 是，可为 null | 直接回复目标；根留言为 null，回复创建后不可改，十进制字符串 |
| `content` | string | 是 | 去首尾空白后非空；Markdown保留原文内部空白，1~2000 字 |
| `contentFormat` | 整数 | 是 | 0 纯文本、1 Markdown |
| `isSecret` | 整数 | 是 | 0 公开、1 悄悄话；若父链任一节点为私密，即使请求传 `0`，服务端也会强制按 `1` 保存 |
| `notifyReply` | 整数 | 是 | 0/1；见留言通知边界 |

请求参数样例：`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 81`

```json
{"parentId":null,"content":"你好，欢迎交流。","contentFormat":0,"isSecret":0,"notifyReply":0}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `messageId` | string | 是 | 留言ID，十进制字符串 |
| `parentId` | string | 是 | 直接回复目标；根留言为 null，十进制字符串 |
| `rootParentId` | string | 是 | 本接口固定为 `null` |
| `page` | 整数 | 是 | 本接口固定为 `null` |
| `author` | 对象 | 是 | 留言者的公开资料（始终返回对象，内部属性按实际可空） |
| \|- `author.userId` | string | 是 | 本站用户ID，十进制字符串 |
| \|- `author.nickname` | string | 是 | 当前昵称 |
| \|- `author.avatar` | string | 是 | 当前公开头像，HTTP(S) 链接，可为 null |
| `content` | string | 是 | 原文 |
| `location` | string | 是 | 发布时从可信 IP 解析的省市或国家；未知为 null，不公开完整 IP |
| `userAgentOs` | string | 是 | 发布时识别的操作系统类型；未知为 null |
| `userAgentBrowser` | string | 是 | 发布时识别的浏览器类型；未知为 null，不公开原始 User-Agent |
| `htmlContent` | string | 是 | 经过安全处理的 HTML；纯文本转义并保留换行 |
| `contentFormat` | 整数 | 是 | 0 纯文本、1 Markdown |
| `isSecret` | 整数 | 是 | 0 公开、1 悄悄话 |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `editedAt` | UTC 时间 | 是 | 最近作者编辑时间，未编辑时为 null |
| `isOwn` | 布尔值 | 是 | 是否为本人发表 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 最后更新时间 |
| `notifyReply` | 整数 | 是 | 0 不通知、1 请求回复通知；不是邮箱验证凭据 |
| `hasChildren` | 布尔值 | 是 | 本接口固定为 `null`，不公开私密回复关系 |
| `replyTarget` | 对象 | 是 | 本接口固定为 `null` |
| `siteAuthor` | 布尔值 | 是 | 本接口固定为 `false` |
| `siteAdmin` | 布尔值 | 是 | 本接口固定为 `false` |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "messageId": "301", "parentId": null, "author": {"userId":"12","nickname":"落叶","avatar":null},
    "location": "江苏省 南京市", "userAgentOs": "Windows", "userAgentBrowser": "Edge",
    "content": "你好，欢迎交流。", "htmlContent": "<p>你好，欢迎交流。</p>", "contentFormat": 0, "status": 0
  },
  "errors": []
}
```

#### 补充说明

- 示例为普通用户开启审核时的待审结果。符合[免审规则](#discussion-review)或关闭审核时 `status=1`。
- 属地、系统和浏览器由服务端从本次请求采集，不接受客户端指定；历史空值显示未知，不公开完整 IP 或原始 User-Agent。
- 作者取当前用户。客户端不能指定作者、昵称、rootId、status、isAdminReply 或 HTML。
- 留言开关须开启，父链须可见、可回复。免审也受私密范围限制。成功不设 Location，凭响应 ID 查询本人或后台详情。

<a id="blog-group-7"></a>

## 2.7 本人评论

<a id="api-61"></a>

### 2.7.1 分页查询本人评论

#### 基本信息

> 请求路径：`/api/v1/blog/me/comments`
>
> 请求方式：`GET`
>
> 接口描述：分页查询本人评论
>
> 访问权限：登录本人

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~50 |
| `articleId` | string | 否 | 可选，文章筛选，十进制字符串 |
| `status` | 整数 | 否 | 0 待审核、1 通过、2 驳回 |

请求参数样例：`/api/v1/blog/me/comments?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `commentId` | string | 是 | 评论 ID，十进制字符串 |
| `articleId` | string | 是 | 文章 ID，十进制字符串 |
| `userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| `parentId` | string | 是 | 父节点 ID，十进制字符串，根节点为 null |
| `articleTitle` | string | 是 | 本人列表中当前公开文章的标题；文章不公开时为 null |
| `articleSlug` | string | 是 | 本人列表中当前公开文章的 slug；文章不公开时为 null |
| `rootParentId` | string | 是 | 本人列表中回复所属的根评论 ID，按十进制字符串返回；根评论为 null |
| `page` | 整数 | 是 | 本人列表中目标根评论在当前读者文章评论列表的页码，从 1 起，每页 10 条；文章不公开、目标未通过审核、父链不可见时为 null |
| `content` | string | 是 | 纯文本评论 |
| `location` | string | 是 | 发布时的省市或国家；回环为本地，未知时可为 null |
| `userAgentOs` | string | 是 | 从请求 User-Agent 识别的操作系统类型，未知为 null |
| `userAgentBrowser` | string | 是 | 浏览器类型，未知为 null；不公开原始 User-Agent/IP |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "commentId": "201", "articleId": "101", "userId": "12", "parentId": null, "content": "感谢分享。",
      "articleTitle": "秋日笔记", "articleSlug": "autumn-notes", "rootParentId": null, "page": 2,
      "status": 1
    }]
  },
  "errors": []
}
```

#### 补充说明

- 每页最多 50；createTime DESC,commentId DESC。下架文章的本人记录仍可管理。
- 记录内的 `page` 按当前登录用户看到的文章评论根列表计算，每页固定 10 条，与本人列表的筛选和分页参数无关。回复使用所属根评论的页码。目标未通过审核、父链不可见或文章不公开时，`page` 为 null。

<a id="本人评论详情"></a>

### 2.7.2 查询本人评论详情

#### 基本信息

> 请求路径：`/api/v1/blog/me/comments/{commentId}`
>
> 请求方式：`GET`
>
> 接口描述：读取本人发表的单条评论，文章下架后仍可查看
>
> 访问权限：登录本人，无额外查询权限要求
>
> 版本校验：响应返回 `X-Revision`（string）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `commentId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/blog/me/comments/201`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `commentId` | string | 是 | 评论 ID，十进制字符串 |
| `articleId` | string | 是 | 文章 ID，十进制字符串 |
| `userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| `parentId` | string | 是 | 父节点 ID，十进制字符串，根节点为 null |
| `articleTitle` | string | 是 | 本接口固定为 `null` |
| `articleSlug` | string | 是 | 本接口固定为 `null` |
| `rootParentId` | string | 是 | 本接口固定为 `null` |
| `page` | 整数 | 是 | 本接口固定为 `null` |
| `content` | string | 是 | 纯文本评论 |
| `location` | string | 是 | 发布时的省市或国家；回环为本地，未知时可为 null |
| `userAgentOs` | string | 是 | 从请求 User-Agent 识别的操作系统类型，未知为 null |
| `userAgentBrowser` | string | 是 | 浏览器类型，未知为 null；不公开原始 User-Agent/IP |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "commentId": "201", "articleId": "101", "userId": "12", "parentId": null, "articleTitle": null,
    "articleSlug": null, "rootParentId": null, "page": null, "content": "感谢分享。", "location": null,
    "userAgentOs": null, "userAgentBrowser": null, "status": 1,
    "createTime": "2026-10-29T02:00:00.000Z", "updateTime": "2026-10-29T02:00:00.000Z"
  },
  "errors": []
}
```

#### 补充说明

- 读取他人的评论返回 404。待审、通过和驳回的评论均不可修改，PUT 返回 405。
- 本人仍可查询和删除，后台可审核和删除。

<a id="api-62"></a>

### 2.7.3 删除本人评论

#### 基本信息

> 请求路径：`/api/v1/blog/me/comments/{commentId}`
>
> 请求方式：`DELETE`
>
> 接口描述：删除本人评论
>
> 访问权限：登录 + `blog:comment:deleteOwn`；仅本人

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `commentId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/blog/me/comments/201`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- `deleteOwn` 只能删除本人的评论，即使有 `ALL` 范围也一样。删除时会一并永久删除所有层级的回复，包括其他用户和未通过审核的回复。上级评论和其他分支保留。重复删除或目标不存在时返回 404。

<a id="blog-group-8"></a>

## 2.8 本人留言

留言和回复发表后不可修改，包括待审、通过、驳回及悄悄话。详情路径 PUT 返回 405。正文、格式、通知、私密设置和父关系均固定。仍可查询、删除、回复及后台审核。`editedAt` 仅保留历史值，新留言为 `null`。

<a id="api-111"></a>

### 2.8.1 分页查询本人留言

#### 基本信息

> 请求路径：`/api/v1/blog/me/messages`
>
> 请求方式：`GET`
>
> 接口描述：分页查询本人留言
>
> 访问权限：登录本人

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `status` | 整数 | 否 | 0 待审核、1 通过、2 驳回 |

请求参数样例：`/api/v1/blog/me/messages?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `messageId` | string | 是 | 留言ID，十进制字符串 |
| `parentId` | string | 是 | 直接回复目标；根留言为 null，十进制字符串 |
| `rootParentId` | string | 是 | 本人列表中回复所属的根留言 ID，按十进制字符串返回；根留言为 null |
| `page` | 整数 | 是 | 本人列表中目标根留言在当前读者留言板的页码，从 1 起，每页 10 条；目标未通过审核、父链对当前读者不可见时为 null |
| `author` | 对象 | 是 | 留言者的公开资料（始终返回对象，内部属性按实际可空） |
| \|- `author.userId` | string | 是 | 本站用户ID，十进制字符串 |
| \|- `author.nickname` | string | 是 | 当前昵称 |
| \|- `author.avatar` | string | 是 | 当前公开头像，HTTP(S) 链接，可为 null |
| `content` | string | 是 | 原文 |
| `location` | string | 是 | 发布时从可信 IP 解析的省市或国家；未知为 null，不公开完整 IP |
| `userAgentOs` | string | 是 | 发布时识别的操作系统类型；未知为 null |
| `userAgentBrowser` | string | 是 | 发布时识别的浏览器类型；未知为 null，不公开原始 User-Agent |
| `htmlContent` | string | 是 | 经过安全处理的 HTML；纯文本转义并保留换行 |
| `contentFormat` | 整数 | 是 | 0 纯文本、1 Markdown |
| `isSecret` | 整数 | 是 | 0 公开、1 悄悄话 |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `editedAt` | UTC 时间 | 是 | 最近作者编辑时间，未编辑时为 null |
| `isOwn` | 布尔值 | 是 | 是否为本人发表 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 最后更新时间 |
| `notifyReply` | 整数 | 是 | 0 不通知、1 请求回复通知；不是邮箱验证凭据 |
| `hasChildren` | 布尔值 | 是 | 本接口固定为 `null`，不公开私密回复关系 |
| `replyTarget` | 对象 | 是 | 本接口固定为 `null` |
| `siteAuthor` | 布尔值 | 是 | 本接口固定为 `false` |
| `siteAdmin` | 布尔值 | 是 | 本接口固定为 `false` |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "messageId": "301", "parentId": "302", "rootParentId": "290", "page": 2,
      "author": {"userId":"12","nickname":"落叶","avatar":null}, "location": "江苏省 南京市",
      "userAgentOs": "Windows", "userAgentBrowser": "Edge", "content": "你好，欢迎交流。",
      "htmlContent": "<p>你好，欢迎交流。</p>", "contentFormat": 0, "status": 1
    }]
  },
  "errors": []
}
```

#### 补充说明

- 只返回本人留言，包括待审、驳回和私密记录；createTime DESC,messageId DESC。无额外后台查询权限要求。
- 记录内的 `page` 按当前登录用户看到的留言板根列表计算，每页固定 10 条，与本人列表的筛选和分页参数无关。回复使用所属根留言的页码。目标未通过审核或父链对当前登录用户不可见时，`page` 为 null。

<a id="api-112"></a>

### 2.8.2 查询本人留言详情

#### 基本信息

> 请求路径：`/api/v1/blog/me/messages/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询本人留言详情
>
> 访问权限：登录本人
>
> 版本校验：响应返回 `X-Revision`（string）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `id` | string | 是 | [Path] 留言 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/blog/me/messages/301`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `messageId` | string | 是 | 留言ID，十进制字符串 |
| `parentId` | string | 是 | 直接回复目标；根留言为 null，十进制字符串 |
| `rootParentId` | string | 是 | 本接口固定为 `null` |
| `page` | 整数 | 是 | 本接口固定为 `null` |
| `author` | 对象 | 是 | 留言者的公开资料（始终返回对象，内部属性按实际可空） |
| \|- `author.userId` | string | 是 | 本站用户ID，十进制字符串 |
| \|- `author.nickname` | string | 是 | 当前昵称 |
| \|- `author.avatar` | string | 是 | 当前公开头像，HTTP(S) 链接，可为 null |
| `content` | string | 是 | 原文 |
| `location` | string | 是 | 发布时从可信 IP 解析的省市或国家；未知为 null，不公开完整 IP |
| `userAgentOs` | string | 是 | 发布时识别的操作系统类型；未知为 null |
| `userAgentBrowser` | string | 是 | 发布时识别的浏览器类型；未知为 null，不公开原始 User-Agent |
| `htmlContent` | string | 是 | 经过安全处理的 HTML；纯文本转义并保留换行 |
| `contentFormat` | 整数 | 是 | 0 纯文本、1 Markdown |
| `isSecret` | 整数 | 是 | 0 公开、1 悄悄话 |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `editedAt` | UTC 时间 | 是 | 最近作者编辑时间，未编辑时为 null |
| `isOwn` | 布尔值 | 是 | 是否为本人发表 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 最后更新时间 |
| `notifyReply` | 整数 | 是 | 0 不通知、1 请求回复通知；不是邮箱验证凭据 |
| `hasChildren` | 布尔值 | 是 | 本接口固定为 `null`，不公开私密回复关系 |
| `replyTarget` | 对象 | 是 | 本接口固定为 `null` |
| `siteAuthor` | 布尔值 | 是 | 本接口固定为 `false` |
| `siteAdmin` | 布尔值 | 是 | 本接口固定为 `false` |

响应数据样例：
```http
X-Revision: "<current-revision>"
```
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "messageId": "301", "parentId": null, "author": {"userId":"12","nickname":"落叶","avatar":null},
    "location": "江苏省 南京市", "userAgentOs": "Windows", "userAgentBrowser": "Edge",
    "content": "你好，欢迎交流。", "htmlContent": "<p>你好，欢迎交流。</p>", "contentFormat": 0, "status": 1
  },
  "errors": []
}
```

#### 补充说明

- 他人留言一律404；只读查询保留X-Revision响应头，不提供修改接口。

<a id="api-114"></a>

### 2.8.3 删除本人留言

#### 基本信息

> 请求路径：`/api/v1/blog/me/messages/{id}`
>
> 请求方式：`DELETE`
>
> 接口描述：删除本人留言
>
> 访问权限：登录 + `blog:message:deleteOwn`；始终限制本人归属

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `id` | string | 是 | [Path] 留言 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/blog/me/messages/301`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 无需 `If-Revision`。删除本人留言时，会一并永久删除所有层级的回复，包括他人的回复、私密回复和各审核状态的回复，不保留占位。上级留言和其他分支保留。删除他人留言、目标不存在或重复删除时返回 404。

<a id="blog-group-9"></a>

## 2.9 本人点赞记录

<a id="api-158"></a>

### 2.9.1 分页查询本人点赞的文章

#### 基本信息

> 请求路径：`/api/v1/blog/me/liked-articles`
>
> 请求方式：`GET`
>
> 接口描述：个人中心回看自己点赞过、当前仍公开的文章
>
> 访问权限：登录本人（账号启用），无额外后台权限

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 1~100，默认 10 |

请求参数样例：`/api/v1/blog/me/liked-articles?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `likedAt` | UTC 时间 | 是 | 本人本次点赞的时间 |
| `article` | 对象 | 是 | 本人点赞的公开文章，不含正文 |
| \|- `article.articleId` | string | 是 | 文章 ID，十进制字符串 |
| \|- `article.author` | 对象 | 是 | 作者公开资料 |
| \|- \|- `article.author.userId` | string | 是 | 本站用户 ID；响应为十进制字符串 |
| \|- \|- `article.author.nickname` | string | 是 | 展示昵称 |
| \|- \|- `article.author.avatar` | string | 是 | 公开头像 URL，可为 null |
| \|- `article.category` | 对象 | 是 | 当前分类，未设置或前台隐藏时 null |
| \|- \|- `article.category.categoryId` | string | 是 | 分类 ID，十进制字符串 |
| \|- \|- `article.category.categoryName` | string | 是 | 分类名称 |
| \|- \|- `article.category.slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| \|- \|- `article.category.description` | string | 是 | 分类说明，可为 null |
| \|- \|- `article.category.sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| \|- `article.title` | string | 是 | 文章标题 |
| \|- `article.slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| \|- `article.summary` | string | 是 | 文章摘要，可空串 |
| \|- `article.coverUrl` | string | 是 | 封面 URL，可为 null |
| \|- `article.articleType` | 整数 | 是 | 1 原创、2 转载、3 翻译 |
| \|- `article.originalUrl` | string | 是 | 原文 URL，可为 null |
| \|- `article.isTop` | 整数 | 是 | 0 普通、1 置顶 |
| \|- `article.allowComment` | 整数 | 是 | 0 禁止、1 允许。发表评论还需站点开启评论 |
| \|- `article.viewCount` | string | 是 | 累计浏览量 |
| \|- `article.likeCount` | string | 是 | 当前点赞数 |
| \|- `article.commentCount` | string | 是 | 已通过审核且当前可见的评论数 |
| \|- `article.publishTime` | UTC 时间 | 是 | 首次发布时间，未发布可为 null |
| \|- `article.createTime` | UTC 时间 | 是 | 创建时间 |
| \|- `article.updateTime` | UTC 时间 | 是 | 修改时间 |
| \|- `article.tags` | 数组 | 是 | 按 `tagId` 升序排列，无标签时返回 `[]` |
| \|- \|- `article.tags[].tagId` | string | 是 | 标签 ID，十进制字符串 |
| \|- \|- `article.tags[].tagName` | string | 是 | 标签名称 |
| \|- \|- `article.tags[].slug` | string | 是 | 稳定 URL 标识，区分大小写 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "likedAt": "2026-10-31T02:00:00.000Z",
      "article": {
        "articleId": "101", "author": {"userId":"12","nickname":"落叶","avatar":null}, "category": null,
        "title": "第一片落叶", "slug": "first-leaf", "summary": "记录与分享"
      }
    }]
  },
  "errors": []
}
```

#### 补充说明

- userId 只从当前会话取得，拒绝客户端 userId、authorId 等未声明参数，不允许查询他人的点赞记录。按 `likedAt DESC,articleId DESC` 排序，total 与 records 使用相同条件；不受文章置顶影响。
- 文章下架/转私密/回收后不出现在列表，也不返回隐藏占位或标题；若恢复公开且点赞明细仍在，可重新出现。
- 取消点赞复用 [取消点赞](#api-69)；取消后列表移除，再点赞以新明细时间排序。重复点赞不刷新 likedAt。读取不改变点赞、阅读或浏览采集；未登录/会话失效返回 401，不降级为匿名空页。

<a id="blog-group-10"></a>

## 2.10 本人邮件订阅

<a id="api-126"></a>

### 2.10.1 查询本人邮件订阅

#### 基本信息

> 请求路径：`/api/v1/blog/me/rss-subscription`
>
> 请求方式：`GET`
>
> 接口描述：查询本人邮件订阅
>
> 访问权限：登录本人

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/me/rss-subscription`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。没有订阅记录时 `data` 为 `null`。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `subscriptionId` | string | 是 | 订阅ID，十进制字符串 |
| `email` | string | 是 | 订阅邮箱，≤254；服务端trim并转小写 |
| `status` | 整数 | 是 | 0 待验证、1 已订阅、2 已退订 |
| `verifiedAt` | UTC 时间 | 是 | 当前邮箱验证成功时间，可为 null |
| `subscribeTime` | UTC 时间 | 是 | 最近激活时间，可为 null |
| `unsubscribeTime` | UTC 时间 | 是 | 最近退订时间，可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 最后更新时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "subscriptionId": "401", "email": "leaf@example.test", "status": 0, "verifiedAt": null,
    "subscribeTime": null, "unsubscribeTime": null
  },
  "errors": []
}
```

#### 补充说明

- 仅当前会话用户；未创建时data=null。返回真实状态，不把待验证视为已订阅；不返回确认或退订票据。

<a id="api-127"></a>

### 2.10.2 申请或重发本人邮件订阅

#### 基本信息

> 请求路径：`/api/v1/blog/me/rss-subscription`
>
> 请求方式：`PUT`
>
> 接口描述：使用账号邮箱申请订阅或重发确认邮件
>
> 访问权限：登录 + `blog:rss:subscribe`；始终限制本人归属

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `email` | string | 是 | 合法邮箱≤254；trim并转小写后必须等于当前登录用户的 登录邮箱；不得指定其他邮箱 |

请求参数样例：
```json
{"email":"leaf@example.test"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `subscriptionId` | string | 是 | 订阅ID，十进制字符串 |
| `email` | string | 是 | 订阅邮箱，≤254；服务端trim并转小写 |
| `status` | 整数 | 是 | 0 待验证、1 已订阅、2 已退订 |
| `verifiedAt` | UTC 时间 | 是 | 当前邮箱验证成功时间，可为 null |
| `subscribeTime` | UTC 时间 | 是 | 最近激活时间，可为 null |
| `unsubscribeTime` | UTC 时间 | 是 | 最近退订时间，可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 最后更新时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "subscriptionId": "401", "email": "leaf@example.test", "status": 0, "verifiedAt": null,
    "subscribeTime": null, "unsubscribeTime": null
  },
  "errors": []
}
```

#### 补充说明

- 订阅邮箱只读，保存和发信使用规范化后的账号邮箱。请求邮箱不符返回 `400/VALIDATION_ERROR`，账号未设邮箱返回 `409/STATE_CONFLICT`。两者均不改订阅、不发信，请先完善个人资料。
- 账号邮箱更换时，同时停用旧订阅、清除旧邮箱验证并释放订阅邮箱占用。用户须用当前账号邮箱重新申请并收信确认。
- 首次申请或重新申请后，`status=0`，`verifiedAt`、`subscribeTime`、`unsubscribeTime` 均为 `null`。已激活的同一邮箱不会重复收信。待验证的邮箱再次申请会收到新的确认邮件，超出频率限制返回 429。
- 确认票据24小时有效，绑定用户、subscriptionId、当前email及本次申请版本。SMTP/Redis失败503，已提交待验证记录可保留，通过重发恢复；不返回已激活成功。待验证或已订阅记录的邮箱唯一冲突返回409，不挪用其他用户订阅。

<a id="api-128"></a>

### 2.10.3 确认本人订阅邮箱

#### 基本信息

> 请求路径：`/api/v1/blog/me/rss-subscription/confirm`
>
> 请求方式：`POST`
>
> 接口描述：确认本人订阅邮箱
>
> 访问权限：登录 + `blog:rss:subscribe`；始终限制本人归属

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `ticket` | string | 是 | 从确认邮件完成页读取的不透明票据；DTO 长度 1~512 字，实际签发与校验须匹配 `[A-Za-z0-9_-]{43}`（格式不符返回 `400/SUBSCRIPTION_TICKET_INVALID`），不得放日志 |

请求参数样例：
```json
{"ticket":"d681988a-cbd0-4ef6-bdec-f84bfa234e16AbCdEfg"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `subscriptionId` | string | 是 | 订阅ID，十进制字符串 |
| `email` | string | 是 | 订阅邮箱，≤254；服务端trim并转小写 |
| `status` | 整数 | 是 | 0 待验证、1 已订阅、2 已退订 |
| `verifiedAt` | UTC 时间 | 是 | 当前邮箱验证成功时间，可为 null |
| `subscribeTime` | UTC 时间 | 是 | 最近激活时间，可为 null |
| `unsubscribeTime` | UTC 时间 | 是 | 最近退订时间，可为 null |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 最后更新时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "subscriptionId": "401", "email": "leaf@example.test", "status": 1,
    "verifiedAt": "2026-10-30T02:00:00.000Z", "subscribeTime": "2026-10-30T02:00:00.000Z",
    "unsubscribeTime": null
  },
  "errors": []
}
```

#### 补充说明

- 允许同一账号跨浏览器确认。订阅须待验证，申请版本、邮箱及规范化的账号邮箱须匹配。消费票据后写入 verifiedAt、subscribeTime 和 status=1。
- 票据过期、复用、账号不符、邮箱已变或申请被替换均返回 `400/SUBSCRIPTION_TICKET_INVALID`。数据库失败回滚，票据已消费须重新申请。

<a id="api-129"></a>

### 2.10.4 取消本人邮件订阅

#### 基本信息

> 请求路径：`/api/v1/blog/me/rss-subscription`
>
> 请求方式：`DELETE`
>
> 接口描述：取消本人邮件订阅
>
> 访问权限：登录 + `blog:rss:unsubscribe`；始终限制本人归属

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/me/rss-subscription`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 只能退订当前登录账号，即使有后台 `ALL` 权限也一样。无需 `If-Revision`。成功后 `status=2`，`unsubscribeTime` 记录退订时间。没有记录或已退订也返回 200。保留已验证的邮箱信息，重新订阅仍需申请并确认。

<a id="blog-group-11"></a>

## 2.11 友链

<a id="api-70"></a>

### 2.11.1 分页查询公开友链

#### 基本信息

> 请求路径：`/api/v1/blog/links`
>
> 请求方式：`GET`
>
> 接口描述：分页查询公开友链
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 1~100000，默认 1 |
| `pageSize` | 整数 | 否 | 1~100，默认 10 |

请求参数样例：`/api/v1/blog/links?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `linkId` | string | 是 | 友链 ID，十进制字符串 |
| `linkName` | string | 是 | 友链名称 |
| `url` | string | 是 | 外部 http(s) 地址 |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `description` | string | 是 | 友站简介，可为 null |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "linkId": "1", "linkName": "示例友站", "url": "https://example.com", "avatar": null,
      "description": null, "sortOrder": 0
    }]
  },
  "errors": []
}
```

#### 补充说明

- 仅返回 status=1，按 sortOrder、linkId 升序。

**本人友链申请通用规则**

以下三个接口均要求有效的博客登录会话和启用的账号。本人提交时绑定会话账号，后台也可[按账号 ID 绑定友链](API_ADMIN.md#admin-link-source)。本人查询和删除始终匹配当前绑定账号。写请求按[通用协议](API.md#common)校验请求来源和 `X-Expected-User-Id`，查询传入该请求头时也校验。本人申请响应不进入公开缓存。

通用错误见[错误码](API.md#errors)。未登录或会话失效返回 `401/UNAUTHENTICATED`，账号禁用返回 `403/ACCOUNT_DISABLED`，写请求缺少预期账号或预期账号与会话不符时返回 `409/SESSION_ACCOUNT_CHANGED`，非法参数返回 `400/VALIDATION_ERROR`。

<a id="link-application-get"></a>

### 2.11.2 查询本人友链申请

#### 基本信息

> 请求路径：`/api/v1/blog/me/link-application`
>
> 请求方式：`GET`
>
> 接口描述：读取当前绑定的友链及审核状态
>
> 访问权限：登录本人（账号启用）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/me/link-application`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。没有绑定的友链或删除后尚未重新申请时，`data` 为 `null`。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `linkId` | string | 是 | 友链 ID，十进制字符串 |
| `linkName` | string | 是 | 友链名称 |
| `url` | string | 是 | 绝对 HTTP(S) 地址 |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `description` | string | 是 | 友站简介，纯文本，可为 null |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `status` | 整数 | 是 | 0 待审核、1 展示、2 驳回/下架 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 无查询参数和请求体。提交超时后先查询结果。后台编辑或审核后可在此查看最新资料和状态。

<a id="link-application-create"></a>

### 2.11.3 提交友链申请

#### 基本信息

> 请求路径：`/api/v1/blog/me/link-application`
>
> 请求方式：`POST`
>
> 接口描述：提交友站资料并等待审核
>
> 访问权限：登录本人（账号启用）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `linkName` | string | 是 | 友站名称，1~100 字符 |
| `url` | string | 是 | 友站地址，绝对 HTTP(S) URL，最长 2048 字符 |
| `avatar` | string | 否 | 公开 HTTP(S) 图片地址，最长 2048 字符，默认 null，见[地址规则](API_CONTRACT.md#model-12-7) |
| `description` | string | 否 | 友站简介，纯文本，最长 255 字符，默认 null |

请求参数样例：
```json
{"linkName":"示例友站","url":"https://example.com"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。响应头 `Location` 为 `/api/v1/blog/me/link-application`。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `linkId` | string | 是 | 友链 ID，十进制字符串 |
| `linkName` | string | 是 | 友链名称 |
| `url` | string | 是 | 绝对 HTTP(S) 地址 |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `description` | string | 是 | 友站简介，纯文本，可为 null |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |
| `status` | 整数 | 是 | 0 待审核、1 展示、2 驳回/下架 |
| `createTime` | UTC 时间 | 是 | 创建时间 |
| `updateTime` | UTC 时间 | 是 | 修改时间 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "linkId": "1", "linkName": "示例友站", "url": "https://example.com", "avatar": null,
    "description": null, "sortOrder": 0, "status": 0, "createTime": "2026-10-29T02:00:00.000Z",
    "updateTime": "2026-10-29T02:00:00.000Z"
  },
  "errors": []
}
```

#### 补充说明

- 不接受查询参数和表外字段。服务端设置 `status=0`（待审核）和 `sortOrder=0`。后台通过[友链状态接口](API_ADMIN.md#batch-links-status)审核，状态变为 `1` 后才进入公开列表。
- 每个账号最多绑定一条本人申请，后台绑定的友链也占该名额。只要仍有已绑定的记录，提交返回 `409/STATE_CONFLICT`。本人或后台删除、后台解绑或改绑给其他账号后，可在剩余额度内重新申请。后台绑定不扣减每日提交次数。
- 每个账号按 `Asia/Shanghai` 自然日最多成功提交 3 次，每天 00:00 重置。删除申请不返还次数。没有现存申请且当天额度用完时，返回 `429/RATE_LIMITED`，`Retry-After` 为距离下次重置的秒数。
- 同一账号的并发提交和删除按顺序生效。检查现存申请、检查额度、新建申请和记录次数须保证一致性，失败不创建申请或扣减额度。

<a id="link-application-delete"></a>

### 2.11.4 删除本人友链申请

#### 基本信息

> 请求路径：`/api/v1/blog/me/link-application/{linkId}`
>
> 请求方式：`DELETE`
>
> 接口描述：删除当前账号绑定的指定友链
>
> 访问权限：登录本人（账号启用）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `linkId` | string | 是 | [Path] 查询或提交时返回的十进制 ID |

请求参数样例：`/api/v1/blog/me/link-application/1`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 无查询参数、请求体和 `If-Revision`。各审核状态均可删除，展示中的友链会从公开列表移除。
- 记录不存在或未绑定本人返回 `404/NOT_FOUND`。重复删除旧 ID 不影响后来创建的申请。

<a id="blog-group-12"></a>

## 2.12 站点配置

<a id="api-76"></a>

### 2.12.1 查询公开站点配置

#### 基本信息

> 请求路径：`/api/v1/blog/configs`
>
> 请求方式：`GET`
>
> 接口描述：查询公开站点配置
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/configs`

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
  "code": "OK", "msg": "成功",
  "data": [{
    "configKey": "site",
    "configValue": {
      "title": "DriftingLeaves", "description": "记录与分享", "icp": "", "publicSecurityRecord": "",
      "startDate": null
    },
    "description": "站点信息", "isPublic": 1, "updateTime": "2026-10-29T02:00:00.000Z"
  }],
  "errors": []
}
```

#### 补充说明

- 仅允许公开的 site 且 isPublic=1；服务端过滤，configKey ASC。

<a id="blog-group-13"></a>

## 2.13 站长资料与社交链接

<a id="blog-api-88"></a>

### 2.13.1 查询站长公开资料

#### 基本信息

> 请求路径：`/api/v1/blog/profile`
>
> 请求方式：`GET`
>
> 接口描述：查询站长公开资料
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/profile`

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
  "code": "OK", "msg": "成功",
  "data": {
    "nickname": "落叶", "tagline": "记录与分享", "description": null, "avatar": null,
    "website": "https://example.test", "publicEmail": null, "githubUrl": null, "location": null
  },
  "errors": []
}
```

#### 补充说明

- 固定profileId=1。展示资料与登录资料独立，只有publicEmail可公开；禁止从sys_user.email自动补全。头像和URL遵守公开资源约束。未配置时200、data=null；博客和CV复用本入口。

<a id="blog-api-91"></a>

### 2.13.2 查询公开社交链接

#### 基本信息

> 请求路径：`/api/v1/blog/social-links`
>
> 请求方式：`GET`
>
> 接口描述：查询公开社交链接
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/social-links`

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
  "code": "OK", "msg": "成功",
  "data": [{"socialId":"21","name":"GitHub","icon":"github","url":"https://github.com/example","sortOrder":0}],
  "errors": []
}
```

#### 补充说明

- 仅status=1，sortOrder ASC,socialId ASC；无数据[]。mailto仅接受单一合法邮箱，不接受额外查询参数或控制字符。

<a id="blog-group-14"></a>

## 2.14 背景音乐

<a id="api-120"></a>

### 2.14.1 分页查询公开播放列表

#### 基本信息

> 请求路径：`/api/v1/blog/music`
>
> 请求方式：`GET`
>
> 接口描述：分页查询公开播放列表
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |

请求参数样例：`/api/v1/blog/music?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data.records[]` 中每条记录的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `musicId` | string | 是 | 音乐ID，十进制字符串 |
| `title` | string | 是 | 曲目标题，1~200 字 |
| `artist` | string | 是 | 作者或歌手，1~200 字，可为 null |
| `album` | string | 是 | 专辑，1~200 字，可为 null |
| `durationSeconds` | 整数 | 是 | 时长，0~4294967295 秒，未知时为 null |
| `coverUrl` | string | 是 | 外部HTTP(S)封面或规范音乐文件路径，可为 null |
| `audioUrl` | string | 是 | 外部HTTP(S)音频或规范音乐文件路径；外链保存不触发下载 |
| `lyricUrl` | string | 是 | 外部HTTP(S)歌词或规范音乐文件路径；无歌词时为 null |
| `lyricType` | string | 是 | lrc/json/txt；必须与lyricUrl同时为空或同时非空，可为 null |
| `sortOrder` | 整数 | 是 | 排序值，越小越靠前 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "page": 1, "pageSize": 10, "total": "1", "totalPages": "1",
    "records": [{
      "musicId": "51", "title": "秋日", "artist": "林间", "album": "现场版", "durationSeconds": 180, "coverUrl": null,
      "audioUrl": "/api/v1/blog/music/files/601/content",
      "lyricUrl": "/api/v1/blog/music/files/602/content", "lyricType": "lrc", "sortOrder": 0
    }]
  },
  "errors": []
}
```

#### 补充说明

- 只返回 status=1 的曲目，按 sortOrder、musicId 升序。各字段取曲目已保存的生效值，不返回 audioFileId、overrideFields、解析状态或未生效的封面和歌词。是否有歌词由 lyricUrl 判断。服务端不抓取外链音频。

歌单的 `coverUrl`、`audioUrl`、`lyricUrl` 可直接返回固定 CDN 地址。歌词以匿名 GET 读取，无需自定义请求头。

<a id="music-file-content"></a>

### 2.14.2 读取公开音乐文件

#### 基本信息

> 请求路径：`/api/v1/blog/music/files/{fileId}/content`
>
> 请求方式：`GET`
>
> 接口描述：读取展示曲目引用的文件，公开音频可跳转至 OSS 或 CDN
>
> 访问权限：公开，仅限展示曲目实际引用的规范路径
>
> 成功状态：`302 Found`（跳转）、`200 OK`（完整）或 `206 Partial Content`（分段）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `fileId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `Range` | string | 否 | [Header] 如 `bytes=0-1023`、`bytes=1024-` 或 `bytes=-1024` |

请求参数样例：`/api/v1/blog/music/files/42/content`，`Range: bytes=0-1023`

#### 响应数据

公开 OSS 音频默认可返回 `302 Found`，`Location` 指向 HTTPS 签名地址（15 分钟）或已配置的 CDN 地址。响应带 `Cache-Control: no-store` 和 `X-Content-Type-Options: nosniff`。签名地址使用 `Referrer-Policy: no-referrer`，固定 CDN 使用 `strict-origin-when-cross-origin`。请跟随跳转，保留本站路径供重新播放，勿保存或记录签名。目标站处理后续 Range 和错误。

歌词、图片、本地文件、关闭跳转及未取得直链时返回以下文件流。未配置 CDN 时内网 OSS 也走中转。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| 响应体 | 二进制 | GET | 原文件或指定范围的字节 |
| `Content-Type` | string | 是 | 文件的实际媒体类型，文本使用 UTF-8 |
| `Content-Length` | 整数 | 是 | 返回的字节数 |
| `Accept-Ranges` | string | 是 | bytes |
| `Content-Range` | string | 206 或 416 时 | 206 为 `bytes start-end/total`，416 为 `bytes */total` |
| `Cache-Control` | string | 是 | no-store |
| `X-Content-Type-Options` | string | 是 | nosniff |
| `Content-Disposition` | string | 是 | inline，附带安全编码的文件名 |

响应数据样例：

`206 Partial Content`，`Content-Range: bytes 0-1023/2048`，响应体为前 1024 字节。

#### 补充说明

- 不接受请求体或查询参数。无法满足的单区间返回 416 和空正文。格式错误或多区间返回 200 和完整文件。
- 仅展示曲目的 `MUSIC` 引用允许匿名读取。只有 `AUDIO_METADATA` 缓存引用或隐藏曲目引用时返回 404，管理员 Token 不放宽公开规则。其他展示曲目仍使用同一文件时可继续读取。后端中转时存储不可用503；业务错误为 JSON Result。
- 后台预览沿用需后台会话的 `/api/v1/admin/files/{fileId}/content`，校验文件查询权限和数据范围。保存音乐及文件删除规则见[音乐文件规则](API_CONTRACT.md#model-12-11)。

<a id="blog-group-15"></a>

## 2.15 邮件订阅管理

<a id="api-130"></a>

### 2.15.1 通过邮件链接退订

#### 基本信息

> 请求路径：`/api/v1/blog/rss-subscriptions/unsubscribe`
>
> 请求方式：`POST`
>
> 接口描述：通过邮件链接退订
>
> 访问权限：公开

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `ticket` | string | 是 | 仅限本订阅退订的不可猜票据；DTO 长度 1~512 字，实际签发与校验须匹配 `[A-Za-z0-9_-]{43}`（格式不符返回 `400/SUBSCRIPTION_TICKET_INVALID`） |

请求参数样例：
```json
{"ticket":"b712338a-dbd0-4ef6-cdec-a84bfa234e16HiJkLmo"}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：
```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 无需登录，不发会话。票据有效 30 天，绑定 subscriptionId、email、verifiedAt 和本轮 subscribeTime，仅可退订，不能用 email 或 userId 代替。
- 有效票据重复退订返回 200，邮箱或轮次变化返回 `400/SUBSCRIPTION_TICKET_INVALID`。
- 邮件链接指向固定完成页 `#unsubscribeTicket=...`。清除 fragment 后由用户确认再 POST，扫描器 GET 不改变状态。

<a id="blog-group-16"></a>

## 2.16 RSS 与站点地图

<a id="api-135"></a>

### 2.16.1 读取公开RSS Feed

#### 基本信息

> 请求路径：`/api/v1/blog/rss.xml`
>
> 请求方式：`GET`
>
> 接口描述：读取公开RSS Feed
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/rss.xml`

#### 响应数据

参数格式：`application/rss+xml; charset=UTF-8`

成功返回 XML，错误返回 JSON，外层结构见 [通用响应与分页](API.md#pagination)。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `rss` | 元素 | 是 | 根元素，version 为 2.0 |
| \|- `channel` | 元素 | 是 | 博客订阅频道 |
| \|- \|- `title` | string | 是 | 站点标题 |
| \|- \|- `link` | string | 是 | 博客首页地址 |
| \|- \|- `description` | string | 是 | 站点简介 |
| \|- \|- `item` | 元素 | 有公开文章时 | 每篇文章一项，最多 20 篇 |
| \|- \|- \|- `title` | string | 是 | 文章标题 |
| \|- \|- \|- `link` | string | 是 | 文章地址 |
| \|- \|- \|- `guid` | string | 是 | 文章永久链接，isPermaLink 为 true |
| \|- \|- \|- `pubDate` | string | 是 | RFC 822 格式的发布时间 |
| \|- \|- \|- `description` | string | 是 | 文章摘要 |
| \|- \|- \|- `content:encoded` | string | 是 | 经 XML 转义的 HTML 全文 |

响应数据样例：
```xml
<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel><title>DriftingLeaves</title><link>https://blog.example.test</link><description>记录与分享</description><item><title>第一片落叶</title><link>https://blog.example.test/articles/first-leaf</link><guid isPermaLink="true">https://blog.example.test/articles/first-leaf</guid><pubDate>Fri, 30 Oct 2026 02:00:00 GMT</pubDate><description>记录与分享</description><content:encoded>&lt;h1 id="第一片落叶"&gt;第一片落叶&lt;/h1&gt;</content:encoded></item></channel></rss>
```

#### 补充说明

- RSS 2.0 取最近20篇公开文章，publishTime DESC,articleId DESC；guid使用稳定本站文章URL，link使用规范slug，pubDate为RFC822日期。
- description输出转义后的摘要；content:encoded输出经XML转义的正式HTML全文，优先使用数据库已保存的非空 `htmlContent`，仅当其为空时回退重新解析 Markdown 并规范化附件路径，不输出原始Markdown、私密正文或邮箱。
- 标题 id 按服务端规则生成并保留代码原文；网页使用另一套解析器，支持范围与清理约定见[接口开发约定](API_CONTRACT.md)；页内锚点和相对链接补全为文章地址，受管附件使用app.sites.api-base-url（含/api/v1）补全为公开接口地址。生成 RSS 时不逐个复核附件引用，实际访问附件时由[公开文章附件接口](#api-85)校验文章公开状态与引用关系。
- 读取 RSS 不增加文章阅读量。配置的公开博客基址由app.sites.blog-base-url提供（自动去除尾部斜杠），文章前端规范路径为/articles/{slug}，不能信任任意Host头。若 `site` 配置缺失/不公开，或公开文章正文记录缺失，返回 `503/SERVICE_UNAVAILABLE`。

<a id="api-136"></a>

### 2.16.2 读取公开站点地图

#### 基本信息

> 请求路径：`/api/v1/blog/sitemap.xml`
>
> 请求方式：`GET`
>
> 接口描述：读取公开站点地图
>
> 访问权限：公开

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `page` | 整数 | 否 | 正整数，仅在站点地图索引提供的子图链接中使用 |

请求参数样例：`/api/v1/blog/sitemap.xml`

#### 响应数据

参数格式：`application/xml; charset=UTF-8`

成功返回 XML，错误返回 JSON，外层结构见 [通用响应与分页](API.md#pagination)。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `urlset` | 元素 | 单份地图或子图 | 公开地址列表 |
| \|- `url` | 元素 | 有记录时 | 每个公开地址一项 |
| \|- \|- `loc` | string | 是 | 公开页面完整地址 |
| \|- \|- `lastmod` | UTC 时间 | 否 | 资源最后更新时间 |
| `sitemapindex` | 元素 | 分图时 | 站点地图索引 |
| \|- `sitemap` | 元素 | 是 | 每个子图一项 |
| \|- \|- `loc` | string | 是 | 带 page 参数的子图地址 |

响应数据样例：
```xml
<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"><url><loc>https://blog.example.test</loc></url><url><loc>https://blog.example.test/articles/first-leaf</loc><lastmod>2026-10-30T02:00Z</lastmod></url></urlset>
```

#### 补充说明

- 首先收录博客首页及已配置的 Home、Cv 首页，再输出公开文章及符合条件的分类/标签 URL（分类须 `status=1` 且至少关联一篇公开文章，标签须至少关联一篇公开文章，空分类/空标签不收录）。使用安全 XML 编码，`lastmod` 按 UTC ISO-8601 格式输出（秒与小数部分按实际时间值输出，不强制补齐毫秒）。
- 超过单文件50000条或未压缩50MiB时返回sitemapindex；同一路径支持page正整数查询读取有界子图，未知页404。不得悄悄截断已发布URL。
- 子图链接使用app.sites.api-base-url（含/api/v1）加/blog/sitemap.xml?page=...；公开入口使用已配置home/blog/cv基址，分类/标签前端路径为/categories/{slug}与/tags/{slug}。
- 文章发布、下架、移入回收站、可见性或 slug 改变后，缓存随即失效，站点地图只保留公开地址。

<a id="blog-group-17"></a>

## 2.17 统计报表

<a id="api-145"></a>

### 2.17.1 查询公开博客统计

#### 基本信息

> 请求路径：`/api/v1/blog/statistics`
>
> 请求方式：`GET`
>
> 接口描述：查询公开博客统计
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/blog/statistics`

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。

`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `articleCount` | string | 是 | 公开文章数量 |
| `categoryCount` | string | 是 | 可展示且至少含一篇公开文章的分类数 |
| `tagCount` | string | 是 | 至少关联一篇公开文章的标签数 |
| `pageViewCount` | string | 是 | 博客目前保留的浏览记录数，与文章累计阅读量分开统计 |
| `todayPageViewCount` | string | 是 | UTC当日blog浏览明细数 |
| `visitorCount` | string | 是 | 博客浏览记录中按 `visitorId` 去重的访客数，忽略空值 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {
    "articleCount": "12", "categoryCount": "3", "tagCount": "5", "pageViewCount": "120",
    "todayPageViewCount": "8", "visitorCount": "35"
  },
  "errors": []
}
```

#### 补充说明

- 仅公开汇总，不接受任意userId或日期探索后台数据；当前未公开文章/分类及待审、私密互动不进入内容汇总。不输出IP、邮箱或UA。当前[公开统计缓存](API_CONTRACT.md)允许访问PV/UV最多延迟5分钟，内容发布/下架及统计清理主动失效，UTC跨日不复用昨日键。

<a id="blog-group-18"></a>

## 2.18 浏览统计采集

<a id="api-137"></a>

### 2.18.1 记录站点页面浏览

#### 基本信息

> 请求路径：`/api/v1/blog/analytics/page-views`
>
> 请求方式：`POST`
>
> 接口描述：记录站点页面浏览
>
> 访问权限：可选登录，省略预期账号按匿名处理，提供时校验博客会话

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Expected-User-Id` | string | 否 | [Header] 页面预期的十进制用户 ID |
| `fingerprint` | string | 是 | ASCII字母数字或连字符16~150；浏览器随机统计标识，可伪造，不能作为身份 |
| `siteCode` | string | 是 | 固定为 `blog` |
| `pagePath` | string | 是 | 规范站内路径，必须以/起始，剔除fragment及全部query，1~2048 字 |
| `pageTitle` | string | 是，可为 null | 展示标题，不作为鉴权或资源定位依据；非 null 时去首尾空白后须为 1~200 字，不接受空串 |
| `referer` | string | 是，可为 null | 来源 URL；非 null 时去首尾空白后须为 1~2048 字的 HTTP(S) 链接，不接受空串（无来源请传 `null`），服务端再次脱敏并去掉 query/fragment |
| `articleId` | string | 是，可为 null | 仅博客文章详情页可传十进制 ID 字符串。文章须公开，且 slug 与 `pagePath` 匹配 |

请求参数样例：
```json
{
  "fingerprint": "d681988a-cbd0-4ef6-bdec-f84bfa234e16", "siteCode": "blog", "pagePath": "/",
  "pageTitle": "DriftingLeaves", "referer": null, "articleId": null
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
{"code":"OK","msg":"成功","data":{"recorded":true},"errors":[]}
```

#### 补充说明

- IP、UA、viewTime 和 userId 由服务端获取，拒绝 visitorId、用户 ID、会话 ID 和 Token。记录首次和最近访问时间及一条浏览明细后返回 `recorded=true`，失败返回 503。
- 博客文章详情路径即使提交 `articleId: null`，也会校验该文章是否公开。非公开或不存在返回 404。关联 ID 与路径不匹配返回 400。采集只记录站点浏览，文章累计阅读数由[文章详情接口](#api-38)更新。
- 受限统计标识返回403/VISITOR_BLOCKED，只影响此采集入口；可伪造标识不能用于阻止公开阅读。重复POST可能产生多条浏览，服务端不会自动去重。
- [采集限流](API.md#request-protection)在访客创建、地域解析与明细写入前执行；429不得写入数据或返回recorded=true。fingerprint只增加统计维度限制，不能代替独立IP限流；本POST响应不缓存。
- `siteCode` 与端不一致返回 400/VALIDATION_ERROR。按[同源来源规则](API.md#common)核对 `Origin`，缺失时从 `Referer` 提取来源。来源或路径与站点配置不匹配返回 403/FORBIDDEN。

<a id="blog-group-19"></a>

## 2.19 实时在线人数

<a id="api-160"></a>

### 2.19.1 申请一次性在线票据

#### 基本信息

> 请求路径：`/api/v1/blog/analytics/online/tickets`
>
> 请求方式：`POST`
>
> 接口描述：领取加入在线统计连接的短期票据
>
> 访问权限：可选登录，省略预期账号按匿名处理，提供时校验博客会话
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `X-Expected-User-Id` | string | 否 | [Header] 页面预期的十进制用户 ID |
| `fingerprint` | string | 是 | ASCII `[A-Za-z0-9-]{16,150}` |
| `siteCode` | string | 是 | 固定 `blog` |
| `pagePath` | string | 是 | 站内路径，不含查询或片段，1~2048 字 |
| `browserId` | string | 否 | 32 位小写十六进制，三站共用以去重 |

请求参数样例：
```json
{
  "fingerprint": "d681988a-cbd0-4ef6-bdec-f84bfa234e16", "siteCode": "blog", "pagePath": "/",
  "browserId": "542c96f9a18c40e9b06e33c422d7b044"
}
```

#### 响应数据

参数格式：`application/json`

外层结构见 [通用响应与分页](API.md#pagination)。`Cache-Control: no-store`，无版本头。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `ticket` | string | 是 | 43 位一次性随机票据（匹配 `[A-Za-z0-9_-]{43}`） |
| `expiresIn` | 整数 | 是 | 有效秒数，30 秒 |

响应数据样例：
```json
{
  "code": "OK", "msg": "成功",
  "data": {"ticket":"<43-character-single-use-ticket>","expiresIn":30}, "errors": []
}
```

#### 补充说明

- 拒绝查询参数、未知或重复字段及类型错误。按[同源来源规则](API.md#common)核对 Origin，缺失时从 Referer 提取来源，再匹配 `app.sites` 的站点与最长路径前缀。
- 60秒每可信IP120次、每在线浏览器键30次；429带Retry-After。
- 票据 TTL 为 30 秒，只能 join 一次，签票不增加人数。提供预期账号时，会话无效返回 401，账号禁用返回 `403/ACCOUNT_DISABLED`，账号不符返回 `409/SESSION_ACCOUNT_CHANGED`。
- siteCode 与端不符返回 `400/VALIDATION_ERROR`，来源或路径不匹配返回 `403/FORBIDDEN`，Redis 或身份查询不可用返回 503。

<a id="online-websocket"></a>

### 2.19.2 加入原生 WebSocket 并接收快照

#### 基本信息

> 请求路径：`/api/v1/blog/ws/online`
>
> 请求方式：`WebSocket`
>
> 接口描述：使用一次性票据加入统计并接收在线人数变化
>
> 访问权限：匿名或登录用户，须持有[本站票据](#api-160)，Origin 必须匹配

#### 请求参数

参数格式：WebSocket JSON 文本帧

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `Origin` | string | 是 | [Header] 与票据绑定的来源一致 |
| `type` | string | 是 | 首帧 `join`，心跳 `ping` |
| `ticket` | string | join 时 | 当前端签发的 43 位一次性票据（匹配 `[A-Za-z0-9_-]{43}`） |

请求参数样例：`ws(s)://<API主机>/api/v1/blog/ws/online`

```json
{"type":"join","ticket":"<43-character-single-use-ticket>"}
```

#### 响应数据

参数格式：WebSocket JSON 文本帧

参数说明：`type=online.count`，成功 `join` 后若人数发生变化则向全部已加入连接广播，若人数未变化则仅向当前新加入连接单发快照；普通 `ping` 仅返回 `pong`，不额外推送快照。`data` 中的字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `onlineCount` | string | 是 | 总人数，等于 userCount + guestCount |
| `userCount` | string | 是 | 登录人数 |
| `guestCount` | string | 是 | 访客人数 |
| `serverTime` | UTC 时间 | 是 | 服务端 UTC 时间 |

响应数据样例：
```json
{
  "type": "online.count", "code": "OK", "msg": "成功",
  "data": {"onlineCount":"8","userCount":"3","guestCount":"5","serverTime":"2026-11-01T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 从 API 地址映射 ws/wss 并追加 `/blog/ws/online`。仅接受 GET Upgrade 和明确 Origin，代理移除 Cookie。禁止查询参数、Authorization 和子协议传身份，普通 GET 返回 400。
- 建连后 5 秒内完成 join（含原会话及账号复核），票据仅消费一次，每连接只加入一次。跨端或无效票据返回 `ONLINE_TICKET_INVALID`。
- 三项人数均为非负、无前导零的十进制字符串。登录账号按 userId 去重，访客优先按三站共用的 `browserId` 去重，缺失时按站点、Origin 和 `fingerprint` 去重。浏览器键有有效登录连接时只计登录用户，该浏览器的匿名连接在其最后一个登录连接移除后恢复计为访客。`onlineCount=userCount+guestCount`。不返回用户、IP、连接清单或凭据。
- 客户端每25秒发送 `{"type":"ping"}`，服务端单发 `{"type":"pong","code":"OK","msg":"成功","data":null,"errors":[]}`。10秒等不到pong则关闭旧连接并重签票据；服务端75秒未收到合法心跳即过期，每5秒回收。每25秒重查原登录会话与账号，正常依赖条件下撤销最晚约30秒移除；不会因认证超过300秒误踢，也不续期Token。
- 每条连接每 60 秒最多发送 30 条消息（在解析 JSON 及区分 `join`/`ping` 前计数）；第 31 条返回 `RATE_LIMITED` 错误帧并以关闭码 `1008` 关闭连接。仅接受不超过 1 KiB 的 JSON 文本，拒绝二进制、未知或重复字段、重复 join 和加入前 ping。错误帧含 `type=error`、`data=null` 及 `code/msg/errors`。

| 情况 | 错误码或关闭码 | 处理 |
|---|---|---|
| 身份失效 | `UNAUTHENTICATED` / `ACCOUNT_DISABLED` | 重新核验身份 |
| 协议错误 | `VALIDATION_ERROR` | 停止自动重试 |
| 超限 | `RATE_LIMITED` | 至少等 60 秒，HTTP 429 遵守 Retry-After |
| 依赖失败 | `SERVICE_UNAVAILABLE` | 按断线策略重试 |
| 连接关闭 | 1008 策略、1009 超大帧、4000 心跳、1011 服务失败、1000 主动离开 | 待发超过 16 KiB 以 1011 关闭。其他断线按 1/2/5/10/30 秒退避并加少量随机延迟，重连须重新签票 |

## 2.20 展示图片

<a id="display-image-content"></a>

### 2.20.1 读取公开展示图片

#### 基本信息

> 请求路径：`/api/v1/blog/display-images/{fileId}`
>
> 请求方式：`GET`（支持 `HEAD`）
>
> 接口描述：按文件 ID 获取公开展示的 PNG、JPEG 或 WebP 图片
>
> 访问权限：公开，仅限通过[展示图片上传入口](API_ADMIN.md#display-image-upload)上传的图片

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| `fileId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/blog/display-images/42`

#### 响应数据

参数格式：文件流

| 参数名 | 类型 | 是否必须 | 备注 |
|---|---|---|---|
| 响应体 | 二进制 | GET | PNG、JPEG 或 WebP 图片（默认压缩配置输出 WebP），HEAD 仅返回响应头 |
| `Accept-Ranges` | string | 是 | bytes，GET 单区间返回 206 和 `Content-Range`，无可读字节时返回 416、`Content-Range: bytes */总字节数` 和空正文 |
| `Content-Type` | string | 是 | `image/webp`、`image/png` 或 `image/jpeg` |
| `Cache-Control` | string | 是 | no-store |
| `X-Content-Type-Options` | string | 是 | nosniff |
| `Content-Disposition` | string | 是 | inline，使用固定文件名（`image.webp`、`image.png` 或 `image.jpg`） |

响应数据样例：

`Content-Type: image/webp`，GET 返回图片字节，HEAD 仅返回响应头。

#### 补充说明

- 普通附件、不存在或已删除的图片返回 404，存储不可用返回 503。
