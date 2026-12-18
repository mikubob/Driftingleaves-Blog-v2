<a id="client-admin"></a>

# 管理端接口

接口前缀为 `/api/v1/admin`。默认成功状态为 `200 OK`。

[本端接口索引](API_INDEX.md#index-admin) · [通用协议](API.md#common) · [通用响应与分页](API.md#pagination) · [错误码](API.md#errors) · [请求保护与限流](API.md#request-protection)

- 标注“后台”的接口要求有效管理端会话、启用账号、`admin:access` 和所列业务权限。`ALL` 可访问全部记录，`SELF` 按各资源说明限定，部分全局资源不区分范围。
- 受保护写请求、有效会话退出、OAuth BIND 发起和兑换须带 `X-Expected-User-Id`（页面预期的十进制用户 ID）。受保护读取提供时也会核对。缺失必需值或账号不符返回 `409/SESSION_ACCOUNT_CHANGED`，请重新确认身份，不要自动重试。网页写请求还须通过来源校验。
- 有版本要求的单条写入，把详情响应头 `X-Revision` 原样放入 `If-Revision`。缺失返回 428，过期返回 412，需重新读取并确认。批量写入见[统一操作](#admin-batch)。

- ID 均为十进制字符串。响应表的“是”表示返回该字段，允许 `null` 的字段会在备注中说明。子字段仅在父对象有值时返回。示例可省略部分字段。

共用接口见[图形验证码](API.md#captcha)和[未知路由上报](API.md#not-found-protection)。

本端部分业务路由支持手机 Bearer。已登记的方法、路径、预期账号校验及旧 APK 兼容见[接口迁移表](API_MOBILE_ADMIN.md#mobile-reuse)。

<a id="manual-order"></a>

## 手动排序

在下列资源路径追加 `/sort-order`。GET 查询完整顺序并返回 `X-Revision`，PUT 原样携带该版本作为 `If-Revision`，提交调整后的完整顺序。

| 列表 | 资源路径 | 权限前缀 |
| --- | --- | --- |
| 菜单 | `/api/v1/admin/menus` | `sys:menu` |
| 文章分类 | `/api/v1/admin/categories` | `blog:category` |
| 友链 | `/api/v1/admin/links` | `blog:link` |
| 音乐 | `/api/v1/admin/music` | `blog:music` |
| 社交链接 | `/api/v1/admin/home/social-links` | `home:social` |
| 简历经历 | `/api/v1/admin/cv/experiences` | `cv:experience` |
| 简历技能 | `/api/v1/admin/cv/skills` | `cv:skill` |

- 所有接口要求有效管理端会话和 `:update` 权限，GET 另外要求 `:query`。权限的数据范围与各资源原有查询和编辑规则一致。
- 菜单接口可带 `parentId` 查询参数，使用十进制字符串。省略表示根菜单。GET 和 PUT 使用相同父菜单范围。其余资源按完整后台列表排序，包括隐藏记录。
- PUT 请求体示例为 `{"ids":["42","12","17"]}`。`ids` 必须为非空数组（即使当前列表为空也不能提交空数组），每项须为非空白的合法 ID 字符串，且该范围内每条记录恰好出现一次。成功返回 `OK`，`data` 固定为 `null`，不返回新版本（再次调整前需重新 GET 排序列表和版本）。顺序变化时，服务端按提交顺序写入从 0 开始的排序值。
- 参数无效返回 400，权限不足返回 403，缺少版本返回 428。版本摘要覆盖排序范围、父 ID、各记录 ID 及实际 `sortOrder` 数值；成员、顺序或任一记录的排序值已变时均返回 412，页面需重新加载后调整。

GET 的 `data[]` 按当前顺序排列。外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | 目标 ID |
| `label` | string | 是 | 显示名称 |
| `sortOrder` | 整数 | 是 | 当前排序值 |

<a id="admin-group-1"></a>

## 1.1 认证与第三方授权

<a id="admin-api-1"></a>

### 1.1.1 注册账号

#### 基本信息

> 请求路径：`/api/v1/admin/auth/register`
>
> 请求方式：`POST`
>
> 接口描述：注册账号
>
> 访问权限：公开
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Captcha-Id` | string | 是 | [Header] 见[图形验证码](API.md#captcha) |
| `X-Captcha-Code` | string | 是 | [Header] 6 位数字，保留前导零 |
| `username` | string | 是 | 3~64 位 ASCII 字母、数字或下划线；全库不区分大小写唯一 |
| `password` | string | 是 | 8~64 个字符且 UTF-8 ≤72 字节；不去除首尾空白、不截断 |
| `nickname` | string | 是 | 1~64 字符 |
| `email` | string | 是 | 合法邮箱，≤254 字符，去首尾空白并转小写；注册后保存为账号邮箱 |
| `emailCode` | string | 是 | 对应用途邮件中的六位数字；五分钟有效，校验一次即失效 |

请求参数样例：

`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{"username":"leaf","password":"Example-password-2026","nickname":"落叶","email":"leaf@example.test",
  "emailCode":"012345"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | 本站用户 ID |
| `username` | string | 是 | 登录名 |
| `nickname` | string | 是 | 展示昵称 |
| `email` | string | 是 | 账号绑定的邮箱，可为 null |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `intro` | string | 是 | 个人简介，可为 null |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `hasPassword` | boolean | 是 | 是否设置有效本站密码，不返回哈希 |
| `lastLoginTime` | string | 是 | 最近登录 UTC 时间，未登录可为 null |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","username":"leaf","nickname":"落叶","email":"leaf@example.test",
    "avatar":null,"intro":null,"status":1},
  "errors": []
}
```

#### 补充说明

- 先校验注册限流与图形验证码，再验证 REGISTER 用途的邮箱验证码（图形验证码失败不会消耗邮箱验证码）；新账号自动分配 member 角色；仅返回资料，不自动登录，不接受角色、状态或客户端 userId。
- 用户名、邮箱或二者重复时，返回 [409/UNIQUE_CONFLICT 及对应字段提示](API.md#user-unique-conflict)。

<a id="admin-api-2"></a>

### 1.1.2 账密登录

#### 基本信息

> 请求路径：`/api/v1/admin/auth/login`
>
> 请求方式：`POST`
>
> 接口描述：使用用户名密码登录后台
>
> 访问权限：公开

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Captcha-Id` | string | 是 | [Header] 见[图形验证码](API.md#captcha) |
| `X-Captcha-Code` | string | 是 | [Header] 6 位数字，保留前导零 |
| `username` | string | 是 | 3~64 位 ASCII 字母、数字或下划线；全库不区分大小写唯一 |
| `password` | string | 是 | 8~64 个字符且 UTF-8 ≤72 字节；不去除首尾空白、不截断 |

请求参数样例：

`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{"username":"leaf","password":"Example-password-2026"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。登录成功后通过 `Set-Cookie` 下发登录 Cookie。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `expiresIn` | 整数 | 是 | 管理端会话有效秒数，604800（7 天） |
| `user` | object | 是 | 当前账号资料 |
| `\|- userId` | string | 是 | 本站用户 ID |
| `\|- username` | string | 是 | 登录名 |
| `\|- nickname` | string | 是 | 展示昵称 |
| `\|- email` | string | 是 | 账号绑定的邮箱，可为 null |
| `\|- avatar` | string | 是 | 公开头像 URL，可为 null |
| `\|- intro` | string | 是 | 个人简介，可为 null |
| `\|- status` | 整数 | 是 | 0 禁用、1 启用 |
| `\|- hasPassword` | boolean | 是 | 是否设置有效本站密码，不返回哈希 |
| `\|- lastLoginTime` | string | 是 | 最近登录 UTC 时间，未登录可为 null |
| `\|- createTime` | string | 是 | 创建 UTC 时间 |
| `\|- updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"expiresIn":604800,"user":{"userId":"12","username":"leaf","nickname":"落叶","email":null,
    "avatar":null,"intro":null,"status":1}},
  "errors": []
}
```

#### 补充说明

- 邮箱登录另见[邮箱验证与登录方式](API.md#captcha)，不提交用户名或密码。两种后台登录均要求账号启用并拥有 `admin:access`。

- 用户名不存在、密码错误、纯第三方账号无密码统一返回 401/AUTH_FAILED；验证凭据后再区分禁用账号。
- 登录成功后更新 `lastLoginTime`。会话创建失败返回 503，登录信息保存失败时新会话失效。

<a id="admin-api-3"></a>

### 1.1.3 退出当前登录

#### 基本信息

> 请求路径：`/api/v1/admin/auth/logout`
>
> 请求方式：`POST`
>
> 接口描述：退出当前登录
>
> 访问权限：幂等注销；无会话或已失效仍返回 200

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/auth/logout`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。同时下发同名同属性、`Max-Age=0` 的登录 Cookie。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 存在有效会话时，先核对页面预期账号，再撤销对应会话。预期账号缺失或不匹配时返回 `409/SESSION_ACCOUNT_CHANGED`，不撤销会话、不清除 Cookie。
- 无有效会话时仍可幂等退出。

<a id="admin-api-4"></a>

### 1.1.4 查询可用第三方平台

#### 基本信息

> 请求路径：`/api/v1/admin/auth/oauth/providers`
>
> 请求方式：`GET`
>
> 接口描述：查询可用第三方平台
>
> 访问权限：公开

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/auth/oauth/providers`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `source` | string | 是 | 已配置且启用的平台标识 |
| `displayName` | string | 是 | 平台展示名称 |

响应数据样例：

```json
{"code":"OK","msg":"成功","data":[{"source":"GITHUB","displayName":"GitHub"}],"errors":[]}
```

#### 补充说明

- 只列本端配置完整且启用的平台，示例 GITHUB 不代表已经开通；不返回 App ID/Secret。

<a id="admin-api-5"></a>

### 1.1.5 发起第三方登录或绑定

#### 基本信息

> 请求路径：`/api/v1/admin/auth/oauth/{source}/authorize`
>
> 请求方式：`POST`
>
> 接口描述：发起第三方登录或绑定
>
> 访问权限：LOGIN 公开，免图形验证码，超限返回 `429/RATE_LIMITED`；BIND 须后台有效会话及最近 300 秒认证；按通用规则检查来源

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `source` | string | 是 | [Path] 服务端已启用平台的大写标识；未知或未启用 404 |
| `operation` | string | 是 | LOGIN 登录或 BIND 绑定当前用户；不接收 redirectUri/userId/uuid |
| `__Host-dl-oauth-browser` | string | 否（缺失时由后端签发） | [Cookie] Secure、HttpOnly、SameSite=Lax、Path=/，仅绑定浏览器，不是业务登录凭证 |
| `X-Expected-User-Id` | string | 仅 BIND | [Header] 页面预期账号，使用十进制用户 ID。 |
| `Origin` | string | 与 Referer 至少提供一项 | [Header] 匹配所属端 HTTPS Origin，缺失时按通用规则核对 Referer。 |

请求参数样例：

`/api/v1/admin/auth/oauth/GITHUB/authorize`

```json
{"operation":"BIND"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `authorizationUrl` | string | 是 | 服务端生成的第三方授权 URL，前端不可自定回调地址 |
| `expiresIn` | 整数 | 是 | 剩余有效秒数 |

响应数据样例：

`Set-Cookie: __Host-dl-oauth-browser=<browser-id>; Max-Age=600; Path=/; Secure; HttpOnly; SameSite=Lax`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"authorizationUrl":"https://github.com/login/oauth/authorize?client_id=<configured>&state=<random>",
    "expiresIn":300},
  "errors": []
}
```

#### 补充说明

- LOGIN 使用已有第三方绑定，兑换时检查账号状态和 `admin:access`。BIND 使用当前后台会话和最近 300 秒认证，绑定弹窗保留发起页面。

<a id="admin-api-6"></a>

### 1.1.6 第三方平台授权回调

#### 基本信息

> 请求路径：`/api/v1/admin/auth/oauth/{source}/callback`
>
> 请求方式：`GET`
>
> 接口描述：第三方平台授权回调
>
> 访问权限：登记端按 state 记录转回发起端；发起端校验流程 Cookie，BIND 另查原会话；回调不需要登录 Cookie
>
> 成功状态：`303（可信流程重定向）`

#### 请求参数

参数格式：路径参数 + queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `source` | string | 是 | [Path] 服务端已启用平台的大写标识；未知或未启用 404 |
| `__Host-dl-oauth-browser` | string | 发起端处理回调时必填（登记端仅转发时不要求） | [Cookie] Secure、HttpOnly、SameSite=Lax、Path=/，仅绑定浏览器，不是业务登录凭证 |
| `state` | string | 是 | 与当前浏览器、平台和流程匹配，一次性 |
| `code` | string | 成功时 | 所选平台 GET 回调授权码；适配器负责平台实际参数 |
| `error` | string | 拒绝时 | 平台取消/错误标记，不透传平台说明 |
| `error_description` | string | 否 | 平台错误说明，仅允许带回；不交给业务、不写日志、不回显 |
| `iss` | string | 否 | 仅 GitHub 回调可带，值必须为 `https://github.com/login/oauth`，校验后不转发 |

请求参数样例：`/api/v1/admin/auth/oauth/GITHUB/callback?code=<platform-code>&state=<random-state>&iss=https%3A%2F%2Fgithub.com%2Flogin%2Foauth`

#### 响应数据

参数格式：`303` 重定向

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `Location` | string | 是 | 发起端回调或完成页；完成页成功 fragment 携带 ticket 和 operation，可信失败携带白名单错误码 |
| `Cache-Control` | string | 是 | no-store |
| `Referrer-Policy` | string | 是 | no-referrer |
| 响应体 | — | 否 | 成功重定向不返回 Result；不可信/无效流程直接返回对应 HTTP JSON 错误 |

响应数据样例：

`Location: https://admin.example.com/oauth/complete#ticket=<one-time-ticket>&operation=BIND`，`Cache-Control: no-store`，`Referrer-Policy: no-referrer`

#### 补充说明

- 平台顶层 GET 回调使用 OAuth 流程 Cookie。服务端根据 state 和浏览器 Cookie 确认授权请求；BIND 再校验服务端保存的原会话仍有效且属于目标用户。
- 可信流程成功后 303 到固定完成页，不在回调直接向浏览器发本站 Token。
- 授权请求已确认但读取或保存数据失败时，303 到固定完成页的 `#error=SERVICE_UNAVAILABLE`，不签发成功票据，且不能重放本次 state。

<a id="admin-api-7"></a>

### 1.1.7 兑换一次性登录或绑定结果

#### 基本信息

> 请求路径：`/api/v1/admin/auth/oauth/exchange`
>
> 请求方式：`POST`
>
> 接口描述：兑换一次性登录或绑定结果
>
> 访问权限：同一发起端和浏览器；BIND 另须后台原会话 Cookie

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `ticket` | string | 是 | 回调得到的本站一次性票据，须匹配 `[A-Za-z0-9_-]{43}`（格式不符返回 400）；有效期 60 秒，不是平台 code 或本站 Token |
| `__Host-dl-oauth-browser` | string | 是 | [Cookie] Secure、HttpOnly、SameSite=Lax、Path=/，仅绑定浏览器，不是业务登录凭证 |
| `X-Expected-User-Id` | string | 仅 BIND | [Header] 页面预期账号，使用十进制用户 ID。 |
| `Origin` | string | 与 Referer 至少提供一项 | [Header] 匹配所属端 HTTPS Origin，缺失时按通用规则核对 Referer。 |

请求参数样例：

```json
{"ticket":"d681988a-cbd0-4ef6-bdec-f84bfa234e16AbCdEfg"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `operation` | string | 是 | LOGIN 或 BIND |
| `session` | object | 条件必填 | 仅 LOGIN 返回，登录后的会话信息 |
| `\|- expiresIn` | 整数 | 是 | 管理端会话有效秒数，604800（7 天） |
| `\|- user` | object | 是 | 当前账号资料 |
| `\|- \|- userId` | string | 是 | 本站用户 ID |
| `\|- \|- username` | string | 是 | 登录名 |
| `\|- \|- nickname` | string | 是 | 展示昵称 |
| `\|- \|- email` | string | 是 | 账号绑定的邮箱，可为 null |
| `\|- \|- avatar` | string | 是 | 公开头像 URL，可为 null |
| `\|- \|- intro` | string | 是 | 个人简介，可为 null |
| `\|- \|- status` | 整数 | 是 | 0 禁用、1 启用 |
| `\|- \|- hasPassword` | boolean | 是 | 是否设置有效本站密码，不返回哈希 |
| `\|- \|- lastLoginTime` | string | 是 | 最近登录 UTC 时间，未登录可为 null |
| `\|- \|- createTime` | string | 是 | 创建 UTC 时间 |
| `\|- \|- updateTime` | string | 是 | 修改 UTC 时间 |
| `binding` | object | 条件必填 | 仅 BIND 返回，绑定的平台信息。与 `session` 二选一 |
| `\|- source` | string | 是 | 已配置且启用的平台标识 |
| `\|- createTime` | string | 是 | 创建 UTC 时间 |

BIND 成功（200，原会话必须有效，不返回新 Session）：

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"operation":"BIND","binding":{"source":"GITHUB","createTime":"2026-10-29T02:00:00.000Z"}},
  "errors": []
}
```

#### 补充说明

- 兑换时携带同一浏览器的 OAuth 流程 Cookie。BIND 还须带发起时的后台登录 Cookie 和 `X-Expected-User-Id`，只返回绑定结果。
- LOGIN 校验 `admin:access` 后通过 `Set-Cookie` 签发后台会话，返回 `operation=LOGIN` 和 `session`。
- 票据有效期 60 秒且仅消费一次。

<a id="admin-auth-email-code"></a>

### 1.1.8 发送后台登录邮箱验证码

#### 基本信息

> 请求路径：`/api/v1/admin/auth/email-code`
>
> 请求方式：`POST`
>
> 接口描述：发送后台登录邮箱验证码
>
> 访问权限：公开；无需登录，仍执行图形验证码及接口限流

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Captcha-Id` | string | 是 | [Header] 当前端图形验证码的随机标识 |
| `X-Captcha-Code` | string | 是 | [Header] 图形验证码的6位数字，保留前导零 |
| `email` | string | 是 | JSON；非空合法邮箱，最多254字符；服务端去首尾空白并转小写 |

JSON只接收表中标为JSON的字段，不接受查询参数、额外字段或重复JSON属性。图形验证码与邮件验证码是两项独立校验，不可互换。

请求参数样例：

`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{"email":"leaf@example.test"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。只有 SMTP 接受发送后才返回成功，不返回邮件验证码或会话。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 先检查登录失败限额，再消费图形验证码和检查发送频率；确认邮箱所属账号启用且拥有 `admin:access` 后，向当前账号邮箱发送 ADMIN_LOGIN 用途验证码。
- 不要求用户名或本站密码，不创建会话。 邮件验证码五分钟有效，按邮箱和用途隔离；所有用途与端共享每邮箱每60秒1次、每可信IP每60秒5次的发送预算。

| HTTP / code | 说明 |
| --- | --- |
| 400 / VALIDATION_ERROR | 必填字段、邮箱、验证码格式、用途、JSON或查询参数不合法 |
| 400 / CAPTCHA_INVALID | 图形验证码缺失、无效、过期或已消费 |
| 401 / AUTH_FAILED | 该邮箱未注册 |
| 403 / ACCOUNT_DISABLED | 账号已禁用 |
| 403 / FORBIDDEN | 账号没有有效的 admin:access 权限 |
| 429 / RATE_LIMITED | 邮件发送限额超出；后台还受登录入口和失败限额限制，返回 Retry-After |
| 503 / SERVICE_UNAVAILABLE | 邮件未启用、SMTP发送失败或依赖不可用；发送失败清理已生成验证码 |

- 每次发送或登录结束后重新获取图形验证码；业务失败保留输入，不自动重放请求。通用响应与安全边界见[邮箱验证与登录方式](API.md#captcha)。

<a id="admin-auth-email-login"></a>

### 1.1.9 邮箱验证码登录后台

#### 基本信息

> 请求路径：`/api/v1/admin/auth/email-login`
>
> 请求方式：`POST`
>
> 接口描述：邮箱验证码登录后台
>
> 访问权限：公开；无需登录，仍执行图形验证码及接口限流

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `X-Captcha-Id` | string | 是 | [Header] 当前端图形验证码的随机标识 |
| `X-Captcha-Code` | string | 是 | [Header] 图形验证码的6位数字，保留前导零 |
| `email` | string | 是 | JSON；非空合法邮箱，最多254字符；服务端去首尾空白并转小写 |
| `emailCode` | string | 是 | JSON；邮件中的6位纯数字字符串，保留前导零 |

JSON只接收表中标为JSON的字段，不接受查询参数、额外字段或重复JSON属性。图形验证码与邮件验证码是两项独立校验，不可互换。

请求参数样例：

`X-Captcha-Id: <captchaId>`，`X-Captcha-Code: 012345`

```json
{"email":"leaf@example.test","emailCode":"012345"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.1.2 账密登录](#admin-api-2) 的 `data`。登录成功后通过 `Set-Cookie` 下发有效期为 604800 秒（7 天）的登录 Cookie，不返回完整 IP、密码哈希或权限快照。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"expiresIn":604800,"user":{"userId":"12","username":"leaf","nickname":"落叶","email":"leaf@example.test",
    "avatar":null,"intro":null,"status":1,"hasPassword":false,"lastLoginTime":"2026-11-05T13:00:00.000Z",
    "createTime":"2026-11-01T00:00:00.000Z","updateTime":"2026-11-01T00:00:00.000Z"}},
  "errors": []
}
```

#### 补充说明

- 先检查登录失败限额并消费图形验证码，再查询邮箱所属账号；找不到账号时清除该用途的旧验证码并提示邮箱未注册。
- 找到账号后消费 ADMIN_LOGIN 用途邮件验证码，不接受注册或另一端登录的验证码。邮件验证码正确后检查账号启用状态以及有效的 `admin:access` 权限，成功才签发本站会话。
- 邮箱方式不要求已设置本站密码。邮件校验无论正确、错误或后续业务失败，当前验证码都不能再次使用。
- 错误邮件验证码或 AUTH_FAILED 会计入登录失败预算，CAPTCHA_INVALID 不计入密码/邮箱登录失败次数；图形验证码失败时不会进入邮件校验。

| HTTP / code | 说明 |
| --- | --- |
| 400 / VALIDATION_ERROR | 必填字段、邮箱、验证码格式、用途、JSON或查询参数不合法 |
| 400 / CAPTCHA_INVALID | 图形验证码缺失、无效、过期或已消费 |
| 400 / EMAIL_CODE_INVALID | 邮件验证码错误、过期、用途不符或已消费 |
| 401 / AUTH_FAILED | 该邮箱未注册 |
| 403 / ACCOUNT_DISABLED | 账号已禁用 |
| 403 / FORBIDDEN | 账号没有有效的 admin:access 权限 |
| 429 / RATE_LIMITED | 登录入口预算或失败次数超限，返回 Retry-After |
| 503 / SERVICE_UNAVAILABLE | 验证服务暂不可用，请稍后重试 |

- 每次发送或登录结束后重新获取图形验证码；业务失败保留输入，不自动重放请求。通用响应与安全边界见[邮箱验证与登录方式](API.md#captcha)。

<a id="admin-group-2"></a>

## 1.2 本人资料与安全设置

<a id="admin-api-8"></a>

### 1.2.1 查询本人资料

#### 基本信息

> 请求路径：`/api/v1/admin/me`
>
> 请求方式：`GET`
>
> 接口描述：查询本人资料
>
> 访问权限：登录本人
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/me`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | 本站用户 ID |
| `username` | string | 是 | 登录名 |
| `nickname` | string | 是 | 展示昵称 |
| `email` | string | 是 | 账号绑定的邮箱，可为 null |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `intro` | string | 是 | 个人简介，可为 null |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `hasPassword` | boolean | 是 | 是否设置有效本站密码，不返回哈希 |
| `lastLoginTime` | string | 是 | 最近登录 UTC 时间，未登录可为 null |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","username":"leaf","nickname":"落叶","email":null,"avatar":null,"intro":null,
    "status":1},
  "errors": []
}
```

<a id="admin-api-9"></a>

### 1.2.2 修改本人资料

#### 基本信息

> 请求路径：`/api/v1/admin/me/profile`
>
> 请求方式：`PATCH`
>
> 接口描述：修改本人资料
>
> 访问权限：登录本人
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `nickname` | string | 否 | 提供时不可为 null，1~64 字符 |
| `email` | string | 否 | 合法邮箱，≤254 字符，唯一；已绑定时不能清空，可为 null |
| `emailCode` | string | 更换或首次绑定时必填 | 新邮箱收到的六位验证码 |
| `avatar` | string | 否 | 外部 http(s) URL ≤2048 字符；null 清空 |
| `intro` | string | 否 | 纯文本 ≤500 字符；null 清空；四项至少提供一项 |

请求参数样例：

`If-Revision: "<revision-from-detail>"`

```json
{"nickname":"新落叶","email":"new@example.test","emailCode":"012345","avatar":null,"intro":null}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.2.1 查询本人资料](#admin-api-8) 的 `data`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","username":"leaf","nickname":"新落叶","email":"new@example.test",
    "avatar":null,"intro":null,"status":1},
  "errors": []
}
```

#### 补充说明

- 昵称、邮箱、头像、简介至少提交一项，缺失的字段保持原值。头像和简介可传 null 清空。username、status、角色、权限不可改。
- 头像接受公开 HTTP(S) 图片地址，包括[公开展示图片](API_BLOG.md#display-image-content)。
- 附件 API 路径及其等价绝对 URL（含路径编码、归一化后的形式）会被拒绝。

<a id="admin-api-10"></a>

### 1.2.3 设置或修改本站密码

#### 基本信息

> 请求路径：`/api/v1/admin/me/password`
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
| --- | --- | --- | --- |
| `newPassword` | string | 是 | 同注册密码规则 |
| `currentPassword` | string | 条件必填 | 已有密码时必填且必须验证；纯第三方无密码账号必须省略 |

请求参数样例：

```json
{"newPassword":"New-example-password-2026","currentPassword":"Example-password-2026"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 最近认证；有密码验证 currentPassword，无密码必须由最近第三方登录证明身份。成功撤销本人全部会话。

- 已有密码但未填写当前密码时，返回 400 和 `VALIDATION_ERROR`，提示“必须提供正确密码”。

<a id="admin-api-11"></a>

### 1.2.4 清除本站密码

#### 基本信息

> 请求路径：`/api/v1/admin/me/password`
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
| --- | --- | --- | --- |
| `currentPassword` | string | 是 | 验证现有密码；无密码账号返回 STATE_CONFLICT |

请求参数样例：

```json
{"currentPassword":"Example-password-2026"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 最近认证并验证现密码；至少保留一种可用第三方登录方式，成功撤销全部会话。

<a id="admin-api-12"></a>

### 1.2.5 查询本人有效角色与权限

#### 基本信息

> 请求路径：`/api/v1/admin/me/capabilities`
>
> 请求方式：`GET`
>
> 接口描述：查询本人有效角色与权限
>
> 访问权限：登录本人

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/me/capabilities`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `roleCodes` | string[] | 是 | 当前有效角色码，字典序 |
| `permissionCodes` | string[] | 是 | 当前有效权限码，字典序 |
| `dataScopes` | object | 是 | 权限码到 ALL/SELF 的映射，不是单个用户全局范围 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"roleCodes":["member"],"permissionCodes":["blog:article:like","blog:comment:create","blog:comment:deleteOwn","blog:message:create","blog:message:deleteOwn"],"dataScopes":{"blog:article:like":"SELF",
    "blog:comment:create":"SELF","blog:comment:deleteOwn":"SELF","blog:message:create":"SELF",
    "blog:message:deleteOwn":"SELF"}},
  "errors": []
}
```

#### 补充说明

- 普通 member 也可调用；仅返回当前有效授权，角色/权限字典序，数据范围按每个权限计算。

<a id="admin-api-13"></a>

### 1.2.6 查询本人可访问菜单树

#### 基本信息

> 请求路径：`/api/v1/admin/me/menus`
>
> 请求方式：`GET`
>
> 接口描述：查询本人可访问菜单树
>
> 访问权限：登录本人

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/me/menus`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `menuId` | string | 是 | 菜单 ID |
| `parentId` | string | 是 | 父节点 ID，根为 null |
| `menuCode` | string | 是 | 稳定菜单编码 |
| `menuName` | string | 是 | 菜单名 |
| `menuType` | string | 是 | D 目录、M 页面、B 按钮 |
| `routeName` | string | 是 | 前端路由名，按钮为 null |
| `path` | string | 是 | 内部前端路径，非 API 路径，按钮为 null |
| `component` | string | 是 | 前端组件白名单键，按钮为 null |
| `icon` | string | 是 | 图标白名单键，可为 null |
| `permissionId` | string | 是 | 权限 ID；目录节点为 null |
| `sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `isVisible` | 整数 | 是 | 0 隐藏、1 显示；隐藏不撤权 |
| `keepAlive` | 整数 | 是 | 0 不保留页面状态、1 保留页面状态，仅 M 页面可为 1 |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `permissionCode` | string | 是 | 稳定接口权限码，目录节点为 null |
| `children` | object[] | 是 | 子菜单，每项与当前节点字段相同。叶子节点返回 `[]` |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"menuId":"100","parentId":null,"menuCode":"content","menuName":"内容管理","menuType":"D",
    "routeName":"Content","status":1}],
  "errors": []
}
```

#### 补充说明

- 无 admin:access 返回 []。菜单授权与权限求交集并检查祖先；返回隐藏但有权的路由和按钮，按钮不能生成前端路由。

<a id="admin-api-14"></a>

### 1.2.7 查询本人第三方绑定

#### 基本信息

> 请求路径：`/api/v1/admin/me/oauth-bindings`
>
> 请求方式：`GET`
>
> 接口描述：查询本人第三方绑定
>
> 访问权限：登录本人

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/me/oauth-bindings`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `source` | string | 是 | 已配置且启用的平台标识 |
| `createTime` | string | 是 | 创建 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"source":"GITHUB","createTime":"2026-10-29T02:00:00.000Z"}],
  "errors": []
}
```

#### 补充说明

- source 升序，只列当前配置完整且启用的平台绑定，仅返回平台和绑定时间，不暴露 uuid、绑定记录 ID 或第三方 Token。
- 未启用或配置不完整的绑定记录仍保留在库中，不计为可用登录方式。

<a id="admin-api-15"></a>

### 1.2.8 解绑本人第三方账号

#### 基本信息

> 请求路径：`/api/v1/admin/me/oauth-bindings/{source}`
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
| --- | --- | --- | --- |
| `source` | string | 是 | [Path] 服务端已启用平台的大写标识；未知或未启用 404 |

请求参数样例：`/api/v1/admin/me/oauth-bindings/GITHUB`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 最近认证；未绑定 404。检查剩余有效密码或可用平台绑定；禁止解绑最后登录方式，成功撤销全部会话。

<a id="group-6"></a>

<a id="admin-email-change-code"></a>

### 1.2.9 发送本人换绑验证码

#### 基本信息

> 请求路径：`/api/v1/admin/me/email-change-code`
>
> 请求方式：`POST`
>
> 接口描述：发送本人换绑验证码
>
> 访问权限：登录本人

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `email` | string | 是 | 新邮箱地址 |

请求参数样例：

```json
{"email":"new@example.test"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 邮件已提交发送。将新邮箱收到的六位数字作为 `emailCode` 提交资料。验证码五分钟有效，每次校验后即失效。
- 发送限流返回 429，验证码缺失、错误或过期时提交资料返回 `400/EMAIL_CODE_INVALID`。

<a id="admin-group-3"></a>

## 1.3 菜单管理

<a id="api-32"></a>

### 1.3.1 查询后台完整菜单树

#### 基本信息

> 请求路径：`/api/v1/admin/menus`
>
> 请求方式：`GET`
>
> 接口描述：查询后台完整菜单树
>
> 访问权限：后台（`sys:menu:query`）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/menus`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `menuId` | string | 是 | 菜单 ID |
| `parentId` | string | 是 | 父节点 ID，根为 null |
| `menuCode` | string | 是 | 稳定菜单编码 |
| `menuName` | string | 是 | 菜单名 |
| `menuType` | string | 是 | D 目录、M 页面、B 按钮 |
| `routeName` | string | 是 | 前端路由名，按钮为 null |
| `path` | string | 是 | 内部前端路径，非 API 路径，按钮为 null |
| `component` | string | 是 | 前端组件白名单键，按钮为 null |
| `icon` | string | 是 | 图标白名单键，可为 null |
| `permissionId` | string | 是 | 权限 ID；目录节点为 null |
| `sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `isVisible` | 整数 | 是 | 0 隐藏、1 显示；隐藏不撤权 |
| `keepAlive` | 整数 | 是 | 0 不保留页面状态、1 保留页面状态，仅 M 页面可为 1 |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `permissionCode` | string | 是 | 稳定接口权限码，目录节点为 null |
| `children` | object[] | 是 | 子菜单，每项与当前节点字段相同。叶子节点返回 `[]` |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"menuId":"100","parentId":null,"menuCode":"content","menuName":"内容管理","menuType":"D",
    "routeName":"Content","status":1}],
  "errors": []
}
```

#### 补充说明

- 含禁用、隐藏及按钮节点，按 sortOrder ASC,menuId ASC 逐层排序。

<a id="api-33"></a>

### 1.3.2 查询菜单详情

#### 基本信息

> 请求路径：`/api/v1/admin/menus/{menuId}`
>
> 请求方式：`GET`
>
> 接口描述：查询菜单详情
>
> 访问权限：后台（`sys:menu:query`）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `menuId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/menus/110`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `menuId` | string | 是 | 菜单 ID |
| `parentId` | string | 是 | 父节点 ID，根为 null |
| `menuCode` | string | 是 | 稳定菜单编码 |
| `menuName` | string | 是 | 菜单名 |
| `menuType` | string | 是 | D 目录、M 页面、B 按钮 |
| `routeName` | string | 是 | 前端路由名，按钮为 null |
| `path` | string | 是 | 内部前端路径，非 API 路径，按钮为 null |
| `component` | string | 是 | 前端组件白名单键，按钮为 null |
| `icon` | string | 是 | 图标白名单键，可为 null |
| `permissionId` | string | 是 | 权限 ID；目录节点为 null |
| `sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `isVisible` | 整数 | 是 | 0 隐藏、1 显示；隐藏不撤权 |
| `keepAlive` | 整数 | 是 | 0 不保留页面状态、1 保留页面状态，仅 M 页面可为 1 |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"menuId":"110","parentId":"100","menuCode":"article","menuName":"文章管理","menuType":"M",
    "routeName":"Article","status":1},
  "errors": []
}
```

#### 补充说明

- 返回完整持久化菜单字段和 X-Revision，不按启用、可见性或本人菜单授权过滤。
- 摘要覆盖 MenuWrite 全部业务字段（含稳定 menuCode），不包含审计时间、子节点及 role_menu 集合。

<a id="api-34"></a>

### 1.3.3 创建菜单节点

#### 基本信息

> 请求路径：`/api/v1/admin/menus`
>
> 请求方式：`POST`
>
> 接口描述：创建菜单节点
>
> 访问权限：后台（`sys:menu:create`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `parentId` | string | 是，可为 null | 根节点 null；D/M 父为 D 或 null；B 父必须为 M |
| `menuCode` | string | 是 | [A-Za-z0-9:_-]+，≤64，区分大小写唯一、创建后不可变 |
| `menuName` | string | 是 | 1~64 字符 |
| `menuType` | string | 是 | D 目录、M 页面、B 按钮 |
| `routeName` | string | 条件必填 | D/M 非空且唯一，[A-Za-z][A-Za-z0-9_]* ≤64；B 必须 null |
| `path` | string | 条件必填 | D/M 以 / 起始的唯一内部路径 ≤255；无 ..、反斜线、协议、查询串、fragment；B 为 null |
| `component` | string | 条件必填 | D/M 为组件注册白名单键 ≤255，B 为 null |
| `icon` | string | 否 | 图标白名单键 ≤64，默认 null |
| `permissionId` | string | 条件必填 | D 必须 null；M/B 指向已存在权限 |
| `sortOrder` | 整数 | 否 | 32 位整数，默认 0，升序 |
| `isVisible` | 整数 | 否 | 0/1，默认 1；B 默认且必须 0 |
| `keepAlive` | 整数 | 否 | 默认 0；仅 M 可为 1 |
| `status` | 整数 | 否 | 0/1，默认 1 |

请求参数样例：

```json
{"parentId":"100","menuCode":"articleExtra","menuName":"文章扩展页","menuType":"M","routeName":"ArticleExtra",
  "path":"/content/articles-extra","component":"content/article/index","icon":"document",
  "permissionId":"10","sortOrder":20,"isVisible":1,"keepAlive":0,"status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.3.2 查询菜单详情](#api-33) 的 `data`。

响应数据样例：

`Location: /api/v1/admin/menus/300`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"menuId":"300","parentId":"100","menuCode":"articleExtra","menuName":"文章扩展页",
    "menuType":"M","routeName":"ArticleExtra","status":1},
  "errors": []
}
```

#### 补充说明

- 确认会话有效、账号启用且拥有两项权限后，校验父类型、完整祖先链、组件/图标白名单及页面/按钮权限引用。
- M/B 仅要求门禁权限存在，允许引用停用权限，此时本人树不返回该节点；不隐式授予任何角色。允许在禁用父节点下维护结构，本人树仍截断禁用分支。后端菜单 path 不作为 API 鉴权规则。

<a id="api-35"></a>

### 1.3.4 修改菜单节点

#### 基本信息

> 请求路径：`/api/v1/admin/menus/{menuId}`
>
> 请求方式：`PUT`
>
> 接口描述：修改菜单节点
>
> 访问权限：后台（`sys:menu:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `menuId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `parentId` | string | 是，可为 null | 根节点 null；D/M 父为 D 或 null；B 父必须为 M |
| `menuName` | string | 是 | 1~64 字符 |
| `menuType` | string | 是 | D 目录、M 页面、B 按钮 |
| `routeName` | string | 是，可为 null | D/M 非空且唯一，[A-Za-z][A-Za-z0-9_]* ≤64；B 必须 null |
| `path` | string | 是，可为 null | D/M 以 / 起始的唯一内部路径 ≤255；无 ..、反斜线、协议、查询串、fragment；B 为 null |
| `component` | string | 是，可为 null | D/M 为组件注册白名单键 ≤255，B 为 null |
| `icon` | string | 是，可为 null | 图标白名单键 ≤64，须显式提交（可为 null） |
| `permissionId` | string | 是，可为 null | D 必须 null；M/B 指向已存在权限 |
| `sortOrder` | 整数 | 是 | 32 位整数，不可为 null，升序 |
| `isVisible` | 整数 | 是 | 0/1，不可为 null；B 必须为 0 |
| `keepAlive` | 整数 | 是 | 0/1，不可为 null；仅 M 可为 1 |

请求参数样例：

`/api/v1/admin/menus/110`

`If-Revision: "<revision-from-detail>"`

```json
{"parentId":"100","menuName":"文章扩展页","menuType":"M","routeName":"ArticleExtra","path":"/content/articles-extra",
  "component":"content/article/index","icon":"document","permissionId":"10","sortOrder":20,
  "isVisible":1,"keepAlive":0}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.3.2 查询菜单详情](#api-33) 的 `data`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"menuId":"110","parentId":"100","menuCode":"article","menuName":"文章扩展页","menuType":"M",
    "routeName":"ArticleExtra","status":1},
  "errors": []
}
```

#### 补充说明

- 同时校验身份、两项权限和版本。
- 检查自引用、移入后代、完整祖先链和类型变化对全部后代的约束，禁止并发移动产生环；menuCode 不可改。字段与门禁校验同创建，NULL 必须实际清空。
- 停用、隐藏、移动及修改访问权限均保留角色关联及会话；再次查询即可看到变更。移动不自动授予新祖先，修改访问权限不自动授予新权限；需显式重新保存角色授权。

- 本接口只修改资料，保留当前 status。状态统一使用[批量切换菜单状态](#batch-menus-status)，单个目标也提交一项 items。创建时仍可指定初始状态。

<a id="group-3"></a>

<a id="admin-group-4"></a>

## 1.4 用户管理

用户批量操作见[批量启用](#batch-user-enable)、[批量禁用](#batch-user-disable)、[批量删除（含单个用户删除）](#batch-user-delete)，均支持 1~100 个显式目标。

<a id="api-16"></a>

### 1.4.1 分页查询用户

#### 基本信息

> 请求路径：`/api/v1/admin/users`
>
> 请求方式：`GET`
>
> 接口描述：分页查询用户
>
> 访问权限：后台（`sys:user:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 可选 1~100 字，按普通文本做包含匹配，% 和 _ 不作为通配符 |
| `status` | 整数 | 否 | 0 禁用、1 启用 |
| `roleId` | string | 否 | 可选，按关联角色筛选 |

请求参数样例：`/api/v1/admin/users?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | 本站用户 ID |
| `username` | string | 是 | 登录名 |
| `nickname` | string | 是 | 展示昵称 |
| `email` | string | 是 | 账号绑定的邮箱，可为 null |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `intro` | string | 是 | 个人简介，可为 null |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `hasPassword` | boolean | 是 | 是否设置有效本站密码，不返回哈希 |
| `lastLoginTime` | string | 是 | 最近登录 UTC 时间，未登录可为 null |
| `lastLoginIp` | string | 是 | 最近成功登录的完整 IP，仅管理端可见；历史缺失为 null |
| `lastLoginLocation` | string | 是 | 最近登录的省市或国家，回环为本地，可为 null |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `roleIds` | string[] | 是 | 已分配角色 ID 集合，包含禁用角色 |
| `roles` | object[] | 是 | 已分配角色，含禁用角色，按角色 ID 升序。无角色时为 `[]` |
| `\|- roleId` | string | 是 | 角色 ID |
| `\|- roleCode` | string | 是 | 角色编码 |
| `\|- roleName` | string | 是 | 角色名称 |
| `\|- status` | 整数 | 是 | 0 禁用、1 启用 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"userId":"12",
    "username":"leaf","nickname":"落叶","email":null,"avatar":null,"intro":null,"status":1}]},
  "errors": []
}
```

#### 补充说明

- 按 createTime DESC,userId DESC；全局操作。
- keyword 去首尾空白后按 username、nickname、email 字面包含匹配，遵循数据库字符排序规则，`%`、`_`、反斜杠均不作为 SQL 通配符。
- roleId 按完整关联过滤，包含已分配但禁用的角色；多个角色不会重复计算用户。

<a id="api-17"></a>

### 1.4.2 查询用户详情

#### 基本信息

> 请求路径：`/api/v1/admin/users/{userId}`
>
> 请求方式：`GET`
>
> 接口描述：查询用户详情
>
> 访问权限：后台（`sys:user:query`，全局查询，SELF 不缩小范围）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/users/12`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.4.1 分页查询用户](#api-16) 的 `data.records[]`。禁用用户也可查看。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","username":"leaf","nickname":"落叶","email":null,"avatar":null,"intro":null,
    "status":1,"hasPassword":true,"lastLoginTime":"2026-11-01T14:03:00.000Z","lastLoginIp":"198.51.100.8",
    "lastLoginLocation":"江苏省 南京市","createTime":"2026-10-01T00:00:00.000Z","updateTime":"2026-11-01T14:03:00.000Z",
    "roleIds":["2","3"],"roles":[{"roleId":"2","roleCode":"member","roleName":"普通用户",
    "status":1},{"roleId":"3","roleCode":"author","roleName":"作者","status":0}]},
  "errors": []
}
```

#### 补充说明

- `roleIds` 与 `roles` 都按角色 ID 升序返回，包含已分配但禁用的角色；未分配角色时均为 `[]`。
- `roles[]` 仅含 `roleId`、`roleCode`、`roleName`、`status`（0 禁用、1 启用），供用户管理详情展示，不要求额外的 `sys:role:query`，也不能据此判断当前有效权限。
- 列表、创建和更新用户响应同步增加 `roles`，原有字段保留。

- 详情返回与本人资料共用的 X-Revision；版本仍只由原有用户业务字段和完整 roleIds 生成。角色名称和启用状态、密码、登录信息及审计时间不参与该版本。
- 不返回密码哈希、第三方身份凭据或会话 Token。

| HTTP 状态 | code | 说明 |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | userId 格式无效或超出 64 位有符号整数范围，不接受前导零、符号或空白 |
| 401 | `UNAUTHENTICATED` | 未登录或当前会话失效 |
| 403 | `FORBIDDEN` | 缺少后台入口、用户查询权限，或使用非后台登录会话 |
| 403 | `ACCOUNT_DISABLED` | 当前操作者账号已禁用；目标账号禁用不影响查询 |
| 404 | `NOT_FOUND` | 目标用户不存在 |
| 503 | `SERVICE_UNAVAILABLE` | 数据库或会话服务不可用 |

<a id="api-18"></a>

### 1.4.3 创建用户

#### 基本信息

> 请求路径：`/api/v1/admin/users`
>
> 请求方式：`POST`
>
> 接口描述：创建用户
>
> 访问权限：后台（`sys:user:create`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `username` | string | 是 | 3~64 位 ASCII 字母、数字或下划线；全库不区分大小写唯一 |
| `password` | string | 是 | 8~64 个字符且 UTF-8 ≤72 字节；不去除首尾空白、不截断 |
| `nickname` | string | 是 | 1~64 字符 |
| `email` | string | 否 | 同本人资料，默认 null |
| `avatar` | string | 否 | 合法绝对 HTTP(S) 图片地址（允许本站公开展示图片，禁止附件 API 地址），≤2048 字符，默认 null |
| `intro` | string | 否 | ≤500 字符，默认 null |
| `status` | 整数 | 否 | 0 禁用、1 启用，默认 1；不接受 roleIds |

请求参数样例：

```json
{"username":"leaf","password":"Example-password-2026","nickname":"落叶","email":null,
  "avatar":null,"intro":null,"status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.4.1 分页查询用户](#api-16) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/users/12`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","username":"leaf","nickname":"落叶","email":null,"avatar":null,"intro":null,
    "status":1},
  "errors": []
}
```

#### 补充说明

- 新建用户不分配角色；需要 assignRole 权限才能另行分配，不沿用公开注册的 member 默认。
- 用户名、邮箱或二者重复时，返回 [409/UNIQUE_CONFLICT 及对应字段提示](API.md#user-unique-conflict)。

<a id="api-19"></a>

### 1.4.4 修改用户资料

#### 基本信息

> 请求路径：`/api/v1/admin/users/{userId}`
>
> 请求方式：`PUT`
>
> 接口描述：修改用户资料
>
> 访问权限：后台（`sys:user:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `nickname` | string | 是 | 1~64 字符 |
| `email` | string | 是 | 合法邮箱，≤254 字符，唯一；仅当前未绑定时可传 null |
| `emailCode` | string | 更换或首次绑定时必填 | 新邮箱收到的六位验证码 |
| `avatar` | string | 是，可为 null | 合法绝对 HTTP(S) 图片地址（允许本站公开展示图片，禁止附件 API 地址），≤2048 字符 |
| `intro` | string | 是，可为 null | ≤500 字符 |

请求参数样例：

`/api/v1/admin/users/12`

`If-Revision: "<revision-from-detail>"`

```json
{"nickname":"落叶","email":"new@example.test","emailCode":"012345","avatar":null,"intro":null}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.4.1 分页查询用户](#api-16) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","username":"leaf","nickname":"落叶","email":"new@example.test","avatar":null,
    "intro":null,"status":1},
  "errors": []
}
```

#### 补充说明

- 本接口修改昵称、邮箱、头像和简介。创建时可指定初始状态，已有用户可在用户列表的操作列点击「启用」或「禁用」。
- 单条操作复用[启用/禁用用户接口](#batch-user-enable)，在 items 中提交一项。

<a id="api-20"></a>

### 1.4.5 分配用户角色

#### 基本信息

> 请求路径：`/api/v1/admin/users/{userId}/roles`
>
> 请求方式：`PUT`
>
> 接口描述：分配用户角色
>
> 访问权限：后台（`sys:user:assignRole`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `roleIds` | string[] | 是 | 0~100 个，不重复、存在且启用；[] 清空；整体替换 |

请求参数样例：

`/api/v1/admin/users/12/roles`

`If-Revision: "<revision-from-detail>"`

```json
{"roleIds":["3"]}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.4.1 分页查询用户](#api-16) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","username":"leaf","nickname":"落叶","email":null,"avatar":null,"intro":null,
    "status":1},
  "errors": []
}
```

#### 补充说明

- 整体替换，不接受隐藏的增量追加；If-Revision 来自该用户详情，受最后管理员保护。集合中的角色必须全部存在且启用；任一项无效整笔返回 400。
- 角色实际变化后撤销目标全部会话，会话撤销失败则保留原角色并返回 503；同一集合的顺序不同不算变更，保持版本和会话。

<a id="group-4"></a>

<a id="admin-user-sessions"></a>

### 1.4.6 查询用户有效手机会话

#### 基本信息

> 请求路径：`/api/v1/admin/users/{userId}/mobile-sessions`
>
> 请求方式：`GET`
>
> 接口描述：查询用户有效手机会话
>
> 访问权限：后台（`sys:user:update`）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | [Path] 十进制用户 ID 字符串 |

请求参数样例：`/api/v1/admin/users/12/mobile-sessions`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 为有效手机会话数组，无有效会话时返回 `[]`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `sessionId` | string | 是 | 手机会话标识 |
| `authenticatedAt` | string | 是 | 认证时间（UTC 时间） |
| `expiresAt` | string | 是 | 过期时间（UTC 时间） |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"sessionId":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
    "authenticatedAt":"2026-11-01T00:00:00.000Z","expiresAt":"2026-11-08T00:00:00.000Z"}],
  "errors": []
}
```

#### 补充说明

- 以下规则适用于三个会话接口。接受管理端 Cookie 或已登记的手机 Bearer，均不接受查询参数和请求体，响应使用 `Cache-Control: no-store`。

- 两个删除操作都要求操作者的 `X-Expected-User-Id`，网页请求还须校验管理端来源。删除写入 `revoke-sessions` 操作日志。
- 会话变更独立于用户资料版本，无需 `If-Revision`。找不到目标账号，或指定会话已失效、属于其他账号时，返回 `404/NOT_FOUND`。
- 操作者会话无效返回 `401/UNAUTHENTICATED`，权限不足或来源不符返回 `403/FORBIDDEN`，预期操作者缺失或不符返回 `409/SESSION_ACCOUNT_CHANGED`。
- 其他错误见[通用错误码](API.md#errors)。

### 1.4.7 撤销指定手机会话

#### 基本信息

> 请求路径：`/api/v1/admin/users/{userId}/mobile-sessions/{sessionId}`
>
> 请求方式：`DELETE`
>
> 接口描述：撤销指定手机会话
>
> 访问权限：后台（`sys:user:update`）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | [Path] 十进制用户 ID 字符串 |
| `sessionId` | string | 是 | [Path] 64 位小写十六进制会话摘要 |

请求参数样例：`/api/v1/admin/users/12/mobile-sessions/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。只撤销所选手机会话。会话校验与错误见[用户会话管理](#admin-user-sessions)。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

### 1.4.8 撤销用户全部会话

#### 基本信息

> 请求路径：`/api/v1/admin/users/{userId}/sessions`
>
> 请求方式：`DELETE`
>
> 接口描述：撤销用户全部会话
>
> 访问权限：后台（`sys:user:update`）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | [Path] 十进制用户 ID 字符串 |

请求参数样例：`/api/v1/admin/users/12/sessions`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。撤销目标账号的手机、管理端和博客会话，允许无会话的账号执行。会话校验与错误见[用户会话管理](#admin-user-sessions)。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

<a id="admin-user-email-change-code"></a>

### 1.4.9 发送目标用户换绑验证码

#### 基本信息

> 请求路径：`/api/v1/admin/users/{userId}/email-change-code`
>
> 请求方式：`POST`
>
> 接口描述：发送目标用户换绑验证码
>
> 访问权限：后台（`sys:user:update`）

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | [Path] 十进制用户 ID 字符串 |
| `email` | string | 是 | 新邮箱地址 |

请求参数样例：

`/api/v1/admin/users/12/email-change-code`

```json
{"email":"new@example.test"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 固定为 `null`。

响应数据样例：

```json
{"code":"OK","msg":"成功","data":null,"errors":[]}
```

#### 补充说明

- 验证码绑定操作者、目标用户和新邮箱。有效期、限流和错误见[本人换绑验证码](#admin-email-change-code)。

<a id="admin-group-5"></a>

## 1.5 角色与授权管理

<a id="api-21"></a>

### 1.5.1 分页查询角色

#### 基本信息

> 请求路径：`/api/v1/admin/roles`
>
> 请求方式：`GET`
>
> 接口描述：分页查询角色
>
> 访问权限：后台（`sys:role:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 可选 1~100 字，按普通文本做包含匹配，% 和 _ 不作为通配符 |
| `status` | 整数 | 否 | 0 禁用、1 启用 |

请求参数样例：`/api/v1/admin/roles?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `roleId` | string | 是 | 角色 ID |
| `roleCode` | string | 是 | 稳定角色码，不带 ROLE_ 前缀 |
| `roleName` | string | 是 | 角色名称 |
| `description` | string | 是 | 角色说明，可为 null |
| `dataScope` | string | 是 | ALL 或 SELF；按当前操作权限计算 |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `permissionIds` | string[] | 是 | 授权的权限 ID，升序，含禁用项 |
| `menuIds` | string[] | 是 | 授权的菜单 ID，升序，含禁用项 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"roleId":"4",
    "roleCode":"editor","roleName":"内容编辑","description":null,"dataScope":"SELF","status":1}]},
  "errors": []
}
```

#### 补充说明

- 按 roleId ASC。keyword 去首尾空白后按 roleCode、roleName 字面包含匹配，遵循对应数据库列的字符排序规则；`%`、`_`、反斜杠均不作为 SQL 通配符。

<a id="api-22"></a>

### 1.5.2 查询角色详情

#### 基本信息

> 请求路径：`/api/v1/admin/roles/{roleId}`
>
> 请求方式：`GET`
>
> 接口描述：查询角色详情
>
> 访问权限：后台（`sys:role:query`）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `roleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/roles/4`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.5.1 分页查询角色](#api-21) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"roleId":"4","roleCode":"editor","roleName":"内容编辑","description":null,"dataScope":"SELF",
    "status":1},
  "errors": []
}
```

#### 补充说明

- sys:role:query

<a id="api-23"></a>

### 1.5.3 创建角色

#### 基本信息

> 请求路径：`/api/v1/admin/roles`
>
> 请求方式：`POST`
>
> 接口描述：创建角色
>
> 访问权限：后台（`sys:role:create`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `roleCode` | string | 是 | [a-z][a-z0-9_]{0,63}，唯一且创建后不可变 |
| `roleName` | string | 是 | 1~64 字符 |
| `description` | string | 否 | ≤255 字符，默认 null |
| `dataScope` | string | 否 | ALL/SELF，默认 SELF |
| `status` | 整数 | 否 | 0/1，默认 1 |

请求参数样例：

```json
{"roleCode":"editor","roleName":"内容编辑","description":null,"dataScope":"SELF","status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.5.1 分页查询角色](#api-21) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/roles/4`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"roleId":"4","roleCode":"editor","roleName":"内容编辑","description":null,"dataScope":"SELF",
    "status":1},
  "errors": []
}
```

#### 补充说明

- 初始无菜单、无权限；分配角色不隐式授予未配置的接口权限。

<a id="api-24"></a>

### 1.5.4 修改角色

#### 基本信息

> 请求路径：`/api/v1/admin/roles/{roleId}`
>
> 请求方式：`PUT`
>
> 接口描述：修改角色
>
> 访问权限：后台（`sys:role:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `roleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `roleName` | string | 是 | 1~64 字符 |
| `description` | string | 是，可为 null | ≤255 字符，须显式提交（可为 null） |
| `dataScope` | string | 是 | ALL/SELF，须显式提交 |

请求参数样例：

`/api/v1/admin/roles/4`

`If-Revision: "<revision-from-detail>"`

```json
{"roleName":"内容编辑","description":null,"dataScope":"SELF"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.5.1 分页查询角色](#api-21) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"roleId":"4","roleCode":"editor","roleName":"内容编辑","description":null,"dataScope":"SELF",
    "status":1},
  "errors": []
}
```

#### 补充说明

- `roleCode` 不可改；`dataScope` 实际变化时撤销全部关联用户的所有会话（包含禁用用户），撤销失败则回滚数据库修改。
- 仅修改 `roleName`/`description` 不撤销会话。管理员角色仍须满足最后有效管理员保护，不能缩为 SELF。
- 本接口只修改资料，不接收 `status`，保留当前状态。状态统一使用[批量切换角色状态](#batch-roles-status)，单个目标也提交一项 items。创建时仍可指定初始状态。

<a id="api-26"></a>

### 1.5.6 配置角色权限与菜单

#### 基本信息

> 请求路径：`/api/v1/admin/roles/{roleId}/grants`
>
> 请求方式：`PUT`
>
> 接口描述：配置角色权限与菜单
>
> 访问权限：后台（`sys:role:grant`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `roleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `permissionIds` | string[] | 是 | ≤1000 个，不重复；整体替换，权限存在且启用 |
| `menuIds` | string[] | 是 | ≤1000 个，不重复；存在且启用，自动补齐祖先；页面/按钮权限须显式列在 permissionIds |

请求参数样例：

`/api/v1/admin/roles/4/grants`

`If-Revision: "<revision-from-detail>"`

```json
{"permissionIds":["1","10","11"],"menuIds":["110","1011"]}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.5.1 分页查询角色](#api-21) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"roleId":"4","roleCode":"editor","roleName":"内容编辑","description":null,"dataScope":"SELF",
    "status":1},
  "errors": []
}
```

#### 补充说明

- 同时完整替换两类授权；menuIds 补齐祖先，最终集合升序返回。
- 选择的节点及祖先均须存在、启用且符合父类型和无环约束；页面/按钮所需权限必须显式列入 permissionIds 并启用，不静默扩大授权。
- permissionIds 可包含无菜单的独立接口权限，[] 可清空；任一无效整笔返回 400/VALIDATION_ERROR。
- 最终集合实际变化后撤销全部关联用户的所有会话，会话撤销失败则保留原授权并返回 503；输入顺序或祖先显式/自动补齐不同但最终集合相同，保留版本及会话。
- admin 授权受最后有效管理员保护。

<a id="group-5"></a>

<a id="admin-group-6"></a>

## 1.6 权限字典管理

<a id="api-27"></a>

### 1.6.1 分页查询权限字典

#### 基本信息

> 请求路径：`/api/v1/admin/permissions`
>
> 请求方式：`GET`
>
> 接口描述：分页查询权限字典
>
> 访问权限：后台（`sys:permission:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 可选 1~100 字，按普通文本做包含匹配，% 和 _ 不作为通配符 |
| `module` | string | 否 | 可选，[a-z][a-z0-9_]{0,31} |
| `status` | 整数 | 否 | 0 禁用、1 启用 |

请求参数样例：`/api/v1/admin/permissions?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `permissionId` | string | 是 | 权限 ID |
| `permissionCode` | string | 是 | 稳定接口权限码 |
| `permissionName` | string | 是 | 权限显示名 |
| `module` | string | 是 | 权限模块 |
| `description` | string | 是 | 说明，空白时返回 null |
| `status` | 整数 | 是 | 0 禁用、1 启用 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"permissionId":"114",
    "permissionCode":"blog:article:export","permissionName":"导出文章","module":"blog",
    "description":null,"status":1}]},
  "errors": []
}
```

#### 补充说明

- 按 permissionId ASC。
- keyword 去首尾空白后按 permissionCode、permissionName 字面包含匹配，遵循对应列的数据库排序规则；`%`、`_`、反斜杠均不作为 SQL 通配符。
- module 精确匹配，所有过滤 AND 组合；列表与总数使用相同条件，包含禁用项。

<a id="api-28"></a>

### 1.6.2 查询权限详情

#### 基本信息

> 请求路径：`/api/v1/admin/permissions/{permissionId}`
>
> 请求方式：`GET`
>
> 接口描述：查询权限详情
>
> 访问权限：后台（`sys:permission:query`）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `permissionId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/permissions/114`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.6.1 分页查询权限字典](#api-27) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"permissionId":"114","permissionCode":"blog:article:export","permissionName":"导出文章",
    "module":"blog","description":null,"status":1},
  "errors": []
}
```

#### 补充说明

- sys:permission:query

<a id="api-29"></a>

### 1.6.3 创建权限字典项

#### 基本信息

> 请求路径：`/api/v1/admin/permissions`
>
> 请求方式：`POST`
>
> 接口描述：创建权限字典项
>
> 访问权限：后台（`sys:permission:create`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `permissionCode` | string | 是 | ≤100 字符；须匹配 `admin:access\|[a-z][a-z0-9]*:[a-z][A-Za-z0-9]*:[a-z][A-Za-z0-9]*`（首段不允许大写，各段不允许下划线或连字符），创建后不可变 |
| `permissionName` | string | 是 | 1~64 字符 |
| `module` | string | 是 | [a-z][a-z0-9_]{0,31} |
| `description` | string | 否 | ≤255 字符，默认 null |
| `status` | 整数 | 否 | 0/1，默认 1 |

请求参数样例：

```json
{"permissionCode":"blog:article:export","permissionName":"导出文章","module":"blog","description":null,"status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.6.1 分页查询权限字典](#api-27) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/permissions/114`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"permissionId":"114","permissionCode":"blog:article:export","permissionName":"导出文章",
    "module":"blog","description":null,"status":1},
  "errors": []
}
```

#### 补充说明

- 新增字典不会自动建立路由能力，也不自动授予 admin。示例 export 是自定义字典项，不表示已有导出 API。

<a id="api-30"></a>

### 1.6.4 修改权限字典项

#### 基本信息

> 请求路径：`/api/v1/admin/permissions/{permissionId}`
>
> 请求方式：`PUT`
>
> 接口描述：修改权限字典项
>
> 访问权限：后台（`sys:permission:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `permissionId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `permissionName` | string | 是 | 1~64 字符 |
| `module` | string | 是 | [a-z][a-z0-9_]{0,31} |
| `description` | string | 是，可为 null | ≤255 字符，须显式提交（可为 null） |

请求参数样例：

`/api/v1/admin/permissions/114`

`If-Revision: "<revision-from-detail>"`

```json
{"permissionName":"导出文章","module":"blog","description":null}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.6.1 分页查询权限字典](#api-27) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"permissionId":"114","permissionCode":"blog:article:export","permissionName":"导出文章",
    "module":"blog","description":null,"status":1},
  "errors": []
}
```

#### 补充说明

- `permissionCode` 创建后不可改，PUT 不接受 `permissionCode` 或 `status`。
- 确认会话有效、账号启用且拥有权限后校验版本；同值 PUT 仍须校验版本，业务值相同可保留原版本。仅修改名称、模块或说明不撤销会话。
- 本接口只修改资料，保留当前 `status`。状态切换、最后管理员保护和关联会话撤销统一使用[批量切换权限状态](#batch-permissions-status)，单个目标也提交一项 items。创建时仍可指定初始状态。

<a id="admin-group-7"></a>

## 1.7 文章与附件

<a id="api-40"></a>

### 1.7.1 分页查询后台文章

#### 基本信息

> 请求路径：`/api/v1/admin/articles`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台文章
>
> 访问权限：后台（`blog:article:query`，ALL/SELF）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 可选 1~100 字，按普通文本做包含匹配，% 和 _ 不作为通配符 |
| `categoryId` | string | 否 | 可选，分类筛选 |
| `tagId` | string | 否 | 可选，标签筛选 |
| `authorId` | string | 否 | 可选，作者筛选，不扩大 SELF |
| `status` | 整数 | 否 | 0 草稿、1 已发布、2 已下架 |
| `visibility` | 整数 | 否 | 可选，1 公开、2 私密 |
| `trash` | 整数 | 否 | 可选，0 正常、1 回收站，默认 0 |

请求参数样例：`/api/v1/admin/articles?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | 文章 ID |
| `authorId` | string | 是 | 文章作者 ID |
| `author` | object | 是 | 作者公开资料 |
| `\|- userId` | string | 是 | 本站用户 ID |
| `\|- nickname` | string | 是 | 展示昵称 |
| `category` | object | 是 | 文章所属分类，未设置时为 null |
| `\|- categoryId` | string | 是 | 分类 ID |
| `\|- categoryName` | string | 是 | 分类名称 |
| `\|- slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `\|- description` | string | 是 | 分类说明，可为 null |
| `\|- sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `\|- status` | 整数 | 是 | 0 隐藏、1 展示 |
| `\|- createTime` | string | 是 | 创建 UTC 时间 |
| `\|- updateTime` | string | 是 | 修改 UTC 时间 |
| `title` | string | 是 | 文章标题 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `summary` | string | 是 | 文章摘要，可空串 |
| `coverUrl` | string | 是 | 封面 URL，可为 null |
| `articleType` | 整数 | 是 | 1 原创、2 转载、3 翻译 |
| `originalUrl` | string | 是 | 原文 URL，可为 null |
| `status` | 整数 | 是 | 0 草稿、1 已发布、2 已下架 |
| `visibility` | 整数 | 是 | 1 公开、2 私密 |
| `isTop` | 整数 | 是 | 0 普通、1 置顶 |
| `allowComment` | 整数 | 是 | 文章是否允许评论；服务端还检查站点开关 |
| `viewCount` | string | 是 | 浏览计数字符串 |
| `likeCount` | string | 是 | 当前点赞明细计数字符串 |
| `commentCount` | string | 是 | 当前可见且通过的评论计数字符串 |
| `publishTime` | string | 是 | 首次发布时间，未发布可为 null（UTC） |
| `deletedAt` | string | 是 | 回收时间，正常为 null（UTC） |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `tags` | object[] | 是 | 标签对象数组，tagId 升序 |
| `\|- tagId` | string | 是 | 标签 ID |
| `\|- tagName` | string | 是 | 标签名称 |
| `\|- slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `\|- createTime` | string | 是 | 创建 UTC 时间 |
| `\|- updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"articleId":"101",
    "authorId":"12","author":{"userId":"12","nickname":"落叶"},"category":null,"title":"第一片落叶",
    "slug":"first-leaf","status":0,"isTop":0,"viewCount":"0","likeCount":"0","commentCount":"0"}]},
  "errors": []
}
```

#### 补充说明

- 先按置顶状态排序，置顶文章排在普通文章前面。同组按 `updateTime`、`articleId` 降序排列，再分页。`trash` 默认 0。
- SELF 强制本人，`authorId` 不能扩大范围。

<a id="api-41"></a>

### 1.7.2 查询后台文章详情

#### 基本信息

> 请求路径：`/api/v1/admin/articles/{articleId}`
>
> 请求方式：`GET`
>
> 接口描述：查询后台文章完整详情，供文章列表的详情弹窗与编辑回填共用
>
> 访问权限：后台（`blog:article:query`，ALL/SELF）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/articles/101`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | 文章 ID |
| `authorId` | string | 是 | 文章作者 ID |
| `author` | object | 是 | 作者公开资料 |
| `\|- userId` | string | 是 | 本站用户 ID |
| `\|- nickname` | string | 是 | 展示昵称 |
| `category` | object | 是 | 文章所属分类，未设置时为 null |
| `\|- categoryId` | string | 是 | 分类 ID |
| `\|- categoryName` | string | 是 | 分类名称 |
| `\|- slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `\|- description` | string | 是 | 分类说明，可为 null |
| `\|- sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `\|- status` | 整数 | 是 | 0 隐藏、1 展示 |
| `\|- createTime` | string | 是 | 创建 UTC 时间 |
| `\|- updateTime` | string | 是 | 修改 UTC 时间 |
| `title` | string | 是 | 文章标题 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `summary` | string | 是 | 文章摘要，可空串 |
| `coverUrl` | string | 是 | 封面 URL，可为 null |
| `articleType` | 整数 | 是 | 1 原创、2 转载、3 翻译 |
| `originalUrl` | string | 是 | 原文 URL，可为 null |
| `status` | 整数 | 是 | 0 草稿、1 已发布、2 已下架 |
| `visibility` | 整数 | 是 | 1 公开、2 私密 |
| `isTop` | 整数 | 是 | 0 普通、1 置顶 |
| `allowComment` | 整数 | 是 | 文章是否允许评论；服务端还检查站点开关 |
| `viewCount` | string | 是 | 浏览计数字符串 |
| `likeCount` | string | 是 | 当前点赞明细计数字符串 |
| `commentCount` | string | 是 | 当前可见且通过的评论计数字符串 |
| `publishTime` | string | 是 | 首次发布时间，未发布可为 null（UTC） |
| `deletedAt` | string | 是 | 回收时间，正常为 null（UTC） |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `tags` | object[] | 是 | 标签对象数组，tagId 升序 |
| `\|- tagId` | string | 是 | 标签 ID |
| `\|- tagName` | string | 是 | 标签名称 |
| `\|- slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `\|- createTime` | string | 是 | 创建 UTC 时间 |
| `\|- updateTime` | string | 是 | 修改 UTC 时间 |
| `categoryId` | string | 是 | 分类 ID，可为 null |
| `tagIds` | string[] | 是 | 标签 ID 数组，升序 |
| `markdownContent` | string | 是 | 后台可见范围内的 Markdown 原文，供编辑和预览使用 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"articleId":"101","authorId":"12","author":{"userId":"12","nickname":"落叶"},"category":null,
    "categoryId":null,"tags":[],"tagIds":[],"title":"第一片落叶","slug":"first-leaf","summary":"记录与分享",
    "coverUrl":null,"articleType":1,"originalUrl":null,"status":0,"visibility":1,
    "isTop":0,"allowComment":1,"viewCount":"0","likeCount":"0","commentCount":"0",
    "publishTime":null,"deletedAt":null,"createTime":"2026-10-30T02:00:00.000Z","updateTime":"2026-10-30T02:00:00.000Z",
    "markdownContent":"# 第一片落叶"},
  "errors": []
}
```

#### 补充说明

- 详情和编辑预览都使用此接口。返回当前资料、分类、升序标签和 Markdown 原文；`X-Revision` 对应本次返回的资料、关联和正文。
- 草稿、下架、私密及回收站文章均可按查询权限查看；回收站仍禁止编辑和发布。

- 读取不增加文章阅读量，不修改状态、更新时间或版本。
- 不存在及超出 SELF 范围统一返回 `404/NOT_FOUND`；无后台入口或查询权限返回 `403/FORBIDDEN`；未登录返回 `401/UNAUTHENTICATED`；ID 格式错误返回 `400/VALIDATION_ERROR`；正文缺失返回 `503/SERVICE_UNAVAILABLE`，不伪造空正文。

- 管理端在文章标题和操作列提供“详情”入口，打开后独立展示加载、失败重试或完整详情，不将列表数据当作详情。详情只读，不能因查看而要求编辑/发布权限；列表和回收站共用此入口。
  受管图片须通过后台会话读取文章附件，公开详情仍须满足 PUBLIC 条件。

<a id="api-42"></a>

### 1.7.3 创建草稿文章

#### 基本信息

> 请求路径：`/api/v1/admin/articles`
>
> 请求方式：`POST`
>
> 接口描述：创建草稿文章
>
> 访问权限：后台（`blog:article:create`）
>
> 成功状态：`201 Created`
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `title` | string | 是 | 1~200 字符 |
| `slug` | string | 是 | ≤200，ASCII 连字符分词、区分大小写唯一；回收站占用 |
| `summary` | string | 否 | 0~500 字符，默认空串，不可为 null |
| `categoryId` | string | 否 | 默认 null，非 null 必须存在 |
| `coverUrl` | string | 否 | URL ≤2048，默认 null；创建阶段正文和封面均不能引用本站文章附件 |
| `articleType` | 整数 | 否 | 1 原创、2 转载、3 翻译，默认 1 |
| `originalUrl` | string | 否 | URL ≤2048，默认 null；非空时（含原创）须通过 URL 校验，转载/翻译必填 |
| `visibility` | 整数 | 否 | 1 公开、2 私密，默认 1 |
| `isTop` | 整数 | 否 | 0/1，默认 0 |
| `allowComment` | 整数 | 否 | 0/1，默认 1 |
| `markdownContent` | string | 是 | UTF-8 ≤1MiB；草稿可空串，发布须非空白；拒绝 htmlContent |
| `tagIds` | string[] | 否 | ≤20 个，不重复且全部存在，默认 [] |

请求参数样例：

```json
{"title":"第一片落叶","slug":"first-leaf","summary":"记录与分享","categoryId":null,"coverUrl":null,
  "articleType":1,"originalUrl":null,"visibility":1,"isTop":0,"allowComment":1,"markdownContent":"# 第一片落叶\n\n你好。",
  "tagIds":[]}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.7.2 查询后台文章详情](#api-41) 的 `data`。

响应数据样例：

`Location: /api/v1/admin/articles/101`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"articleId":"101","authorId":"12","author":{"userId":"12","nickname":"落叶"},"category":null,
    "title":"第一片落叶","slug":"first-leaf","status":0},
  "errors": []
}
```

#### 补充说明

- 作者固定当前用户，status 固定 0；文章、正文和标签一起保存。创建阶段正文和封面均不能引用任何本站文章附件，取得文章 ID 后再通过[编辑文章](#api-43)添加本站附件引用。
- 创建成功返回详情 `Location` 与当前聚合 `X-Revision`。后台详情返回 Markdown 原文（不含 `htmlContent` 字段），预览本站附件时需使用后台附件读取接口并通过同源请求获取，不能向图片 URL 添加 Token。

<a id="api-43"></a>

### 1.7.4 编辑文章

#### 基本信息

> 请求路径：`/api/v1/admin/articles/{articleId}`
>
> 请求方式：`PUT`
>
> 接口描述：编辑文章
>
> 访问权限：后台（`blog:article:update`，ALL/SELF；已发布文章另需 `blog:article:publish` 及对应范围；引用本站文章附件时另需 `blog:file:query` 及对应范围）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `title` | string | 是 | 1~200 字符 |
| `slug` | string | 是 | ≤200，ASCII 连字符分词、区分大小写唯一；回收站占用 |
| `summary` | string | 是 | 0~500 字符，须显式提交，不可为 null |
| `categoryId` | string | 是，可为 null | 须显式提交，非 null 必须存在 |
| `coverUrl` | string | 是，可为 null | 须显式提交，URL ≤2048；内部文件只能引用当前文章上下文，等价绝对本站附件 URL 规范化保存为公开相对路径 |
| `articleType` | 整数 | 是 | 1 原创、2 转载、3 翻译，须显式提交 |
| `originalUrl` | string | 是，可为 null | 须显式提交，URL ≤2048；非空时（含原创）须通过 URL 校验，转载/翻译必填 |
| `visibility` | 整数 | 是 | 1 公开、2 私密，须显式提交 |
| `isTop` | 整数 | 是 | 0/1，须显式提交 |
| `allowComment` | 整数 | 是 | 0/1，须显式提交 |
| `markdownContent` | string | 是 | UTF-8 ≤1MiB；草稿可空串，发布须非空白；拒绝 htmlContent |
| `tagIds` | string[] | 是 | ≤20 个，不重复且全部存在，空数组清空标签关联 |

请求参数样例：

`/api/v1/admin/articles/101`

`If-Revision: "<revision-from-detail>"`

```json
{"title":"第一片落叶","slug":"first-leaf","summary":"记录与分享","categoryId":null,"coverUrl":null,
  "articleType":1,"originalUrl":null,"visibility":1,"isTop":0,"allowComment":1,"markdownContent":"# 第一片落叶\n\n你好。",
  "tagIds":[]}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.7.2 查询后台文章详情](#api-41) 的 `data`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"articleId":"101","authorId":"12","author":{"userId":"12","nickname":"落叶"},"category":null,
    "title":"第一片落叶","slug":"first-leaf","status":0},
  "errors": []
}
```

#### 补充说明

- 回收站不可编辑；当前已发布时还须 `blog:article:publish` 权限及其数据范围。正文或封面引用本站文章附件时，还须具备 `blog:file:query`（缺少权限返回 `403/FORBIDDEN`），且文件存在、在文件查询范围内并确认存储对象可用（文件不存在或超出文件范围返回 `400/VALIDATION_ERROR`，存储不可用返回 `503/SERVICE_UNAVAILABLE`）。拒绝 `status`/`authorId`/`publishTime`/`htmlContent` 等服务端字段。
- 保存时完整替换文章的标签关联，标签字典保留。引用的标签不存在时返回 `400/VALIDATION_ERROR`，文章资料、正文及原有关联都保留。后台详情返回 Markdown 原文（不含 `htmlContent`），封面中的等价绝对本站附件 URL 保存为规范公开相对路径。

<a id="api-86"></a>

### 1.7.8 读取后台文章附件

#### 基本信息

> 请求路径：`/api/v1/admin/articles/{articleId}/files/{fileId}/content`
>
> 请求方式：`GET`
>
> 接口描述：读取后台文章附件
>
> 访问权限：后台（`blog:article:query` + `blog:file:query`，分别检查 ALL/SELF）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `fileId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `Range` | string | 否 | [Header] 请求单个字节区间，如 `bytes=1024-` |

请求参数样例：`/api/v1/admin/articles/101/files/42/content`

#### 响应数据

参数格式：文件流

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| 响应体 | binary | 是 | 已存储文件字节（图片可能已压缩），不是 Result；响应头包含 `Accept-Ranges: bytes`，单区间返回 206 和 `Content-Range`，无可读字节时返回 416、`Content-Range: bytes */总字节数` 和空正文 |
| `Content-Type` | string | 是 | 服务端确认的文件实际 MIME 类型（以实际存储文件为准，支持 `image/png`、`image/jpeg`、`image/webp`、`audio/mpeg`、`audio/wav`、`audio/ogg`、`audio/flac`、`audio/mp4`、`audio/aac`、`text/plain;charset=UTF-8`、`application/json` 等） |
| `Content-Length` | 整数 | 是 | 实际文件字节数 |
| `Content-Disposition` | string | 是 | inline；filename* 使用安全 UTF-8 编码 |
| `X-Content-Type-Options` | string | 是 | nosniff |
| `Cache-Control` | string | 是 | no-store；下架/撤销引用后重新鉴权 |

响应数据样例：

`Content-Type: image/png`，`Content-Length: 2048`，`Content-Disposition: inline; filename*=UTF-8''leaf.png`，`X-Content-Type-Options: nosniff`，`Cache-Control: no-store`，`<PNG binary>`

#### 补充说明

- 同时检查文章 query 与文件 query 及各自范围；文章须实际引用。文章作者身份不能代替跨用户文件授权。

<a id="admin-group-8"></a>

## 1.8 分类与标签

<a id="api-48"></a>

### 1.8.1 分页查询后台分类

#### 基本信息

> 请求路径：`/api/v1/admin/categories`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台分类
>
> 访问权限：后台（`blog:category:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 可选 1~100 字，按普通文本做包含匹配，% 和 _ 不作为通配符 |
| `status` | 整数 | 否 | 0 隐藏、1 展示 |

请求参数样例：`/api/v1/admin/categories?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `categoryId` | string | 是 | 分类 ID |
| `categoryName` | string | 是 | 分类名称 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `description` | string | 是 | 分类说明，可为 null |
| `sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"categoryId":"1",
    "categoryName":"技术","slug":"tech","description":null,"sortOrder":0,"status":1}]},
  "errors": []
}
```

#### 补充说明

- sortOrder ASC,categoryId ASC；全局字典，不使用 SELF 本人过滤。
- keyword 去首尾空白后按 categoryName 字面包含匹配，status 精确匹配；所有条件 AND 组合，总数与列表使用相同条件。

<a id="api-49"></a>

### 1.8.2 查询分类详情

#### 基本信息

> 请求路径：`/api/v1/admin/categories/{categoryId}`
>
> 请求方式：`GET`
>
> 接口描述：查询分类详情
>
> 访问权限：后台（`blog:category:query`，全局查询，SELF 不缩小范围）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `categoryId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/categories/1`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.8.1 分页查询后台分类](#api-48) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"categoryId":"1","categoryName":"技术","slug":"tech","description":null,"sortOrder":0,
    "status":1,"createTime":"2026-10-29T02:00:00.000Z","updateTime":"2026-10-29T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 隐藏分类也能查看，status 为 0 隐藏、1 展示。`X-Revision` 对应本次返回的详情；ID 保留十进制字符串，时间使用 UTC 毫秒格式。
- 详情查询不修改资源或文章关联，编辑、批量操作继续使用原有版本规则。

- 查看详情只需查询权限，无需编辑或删除权限。
- 描述按文本展示，可空描述显示未填写。

| HTTP 状态 | code | 说明 |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | ID 格式无效或超出 64 位有符号整数范围，不接受前导零、符号或空白 |
| 401 | `UNAUTHENTICATED` | 未登录或会话失效 |
| 403 | `ACCOUNT_DISABLED` | 当前操作者账号已禁用 |
| 403 | `FORBIDDEN` | 缺少后台入口或本接口查询权限，或使用非后台登录会话 |
| 404 | `NOT_FOUND` | 目标分类不存在 |
| 503 | `SERVICE_UNAVAILABLE` | 数据库或会话服务不可用 |

<a id="api-50"></a>

### 1.8.3 创建分类

#### 基本信息

> 请求路径：`/api/v1/admin/categories`
>
> 请求方式：`POST`
>
> 接口描述：创建分类
>
> 访问权限：后台（`blog:category:create`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `categoryName` | string | 是 | 1~64，按库排序规则唯一 |
| `slug` | string | 是 | ASCII slug ≤100，区分大小写唯一 |
| `description` | string | 否 | ≤255，默认 null |
| `sortOrder` | 整数 | 否 | 32 位整数，默认 0 |
| `status` | 整数 | 否 | 0/1，默认 1 |

请求参数样例：

```json
{"categoryName":"技术","slug":"tech","description":null,"sortOrder":0,"status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.8.1 分页查询后台分类](#api-48) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/categories/1`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"categoryId":"1","categoryName":"技术","slug":"tech","description":null,"sortOrder":0,
    "status":1},
  "errors": []
}
```

#### 补充说明

- 后台(blog:category:create)

<a id="api-51"></a>

### 1.8.4 修改分类

#### 基本信息

> 请求路径：`/api/v1/admin/categories/{categoryId}`
>
> 请求方式：`PUT`
>
> 接口描述：修改分类
>
> 访问权限：后台（`blog:category:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `categoryId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `categoryName` | string | 是 | 1~64，按库排序规则唯一 |
| `slug` | string | 是 | ASCII slug ≤100，区分大小写唯一 |
| `description` | string | 是，可为 null | ≤255，须显式提交（可为 null） |
| `sortOrder` | 整数 | 是 | 32 位整数，须显式提交且不可为 null |

请求参数样例：

`/api/v1/admin/categories/1`

`If-Revision: "<revision-from-detail>"`

```json
{"categoryName":"技术","slug":"tech","description":null,"sortOrder":0}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.8.1 分页查询后台分类](#api-48) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"categoryId":"1","categoryName":"技术","slug":"tech","description":null,"sortOrder":0,
    "status":1},
  "errors": []
}
```

#### 补充说明

- 后台(blog:category:update)。本接口只完整替换名称、slug、说明和排序，保留当前展示状态。
- 展示/隐藏统一使用[批量切换分类状态](#batch-category-status)，单个分类也提交一项 items。

<a id="api-54"></a>

### 1.8.6 分页查询后台标签

#### 基本信息

> 请求路径：`/api/v1/admin/tags`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台标签
>
> 访问权限：后台（`blog:tag:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 可选 1~100 字，按普通文本做包含匹配，% 和 _ 不作为通配符 |

请求参数样例：`/api/v1/admin/tags?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `tagId` | string | 是 | 标签 ID |
| `tagName` | string | 是 | 标签名称 |
| `slug` | string | 是 | 稳定 URL 标识，区分大小写 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"tagId":"1",
    "tagName":"Java","slug":"java","createTime":"2026-10-29T02:00:00.000Z","updateTime":"2026-10-29T02:00:00.000Z"}]},
  "errors": []
}
```

#### 补充说明

- tagId ASC；全局字典，不使用 SELF 本人过滤。keyword 去首尾空白后按 tagName 字面包含匹配，总数与列表使用相同条件。
- 公开标签列表不要求已关联文章，公开分类列表也不要求已存在文章。

<a id="api-55"></a>

### 1.8.7 查询标签详情

#### 基本信息

> 请求路径：`/api/v1/admin/tags/{tagId}`
>
> 请求方式：`GET`
>
> 接口描述：查询标签详情
>
> 访问权限：后台（`blog:tag:query`，全局查询，SELF 不缩小范围）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `tagId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/tags/1`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.8.6 分页查询后台标签](#api-54) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"tagId":"1","tagName":"Java","slug":"java","createTime":"2026-10-29T02:00:00.000Z",
    "updateTime":"2026-10-29T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 标签没有展示状态、描述或排序字段。`X-Revision` 对应本次返回的详情；ID 保留十进制字符串，时间使用 UTC 毫秒格式。
- 详情查询不修改资源或文章关联，编辑、批量操作继续使用原有版本规则。

- 查看详情只需查询权限，无需编辑或删除权限。

| HTTP 状态 | code | 说明 |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | ID 格式无效或超出 64 位有符号整数范围，不接受前导零、符号或空白 |
| 401 | `UNAUTHENTICATED` | 未登录或会话失效 |
| 403 | `ACCOUNT_DISABLED` | 当前操作者账号已禁用 |
| 403 | `FORBIDDEN` | 缺少后台入口或本接口查询权限，或使用非后台登录会话 |
| 404 | `NOT_FOUND` | 目标标签不存在 |
| 503 | `SERVICE_UNAVAILABLE` | 数据库或会话服务不可用 |

<a id="api-56"></a>

### 1.8.8 创建标签

#### 基本信息

> 请求路径：`/api/v1/admin/tags`
>
> 请求方式：`POST`
>
> 接口描述：创建标签
>
> 访问权限：后台（`blog:tag:create`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `tagName` | string | 是 | 1~64，按库排序规则唯一 |
| `slug` | string | 是 | ASCII slug ≤100，区分大小写唯一 |

请求参数样例：

```json
{"tagName":"Java","slug":"java"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.8.6 分页查询后台标签](#api-54) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/tags/1`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"tagId":"1","tagName":"Java","slug":"java","createTime":"2026-10-29T02:00:00.000Z",
    "updateTime":"2026-10-29T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 后台(blog:tag:create)

<a id="api-57"></a>

### 1.8.9 修改标签

#### 基本信息

> 请求路径：`/api/v1/admin/tags/{tagId}`
>
> 请求方式：`PUT`
>
> 接口描述：修改标签
>
> 访问权限：后台（`blog:tag:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `tagId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `tagName` | string | 是 | 1~64，按库排序规则唯一 |
| `slug` | string | 是 | ASCII slug ≤100，区分大小写唯一 |

请求参数样例：

`/api/v1/admin/tags/1`

`If-Revision: "<revision-from-detail>"`

```json
{"tagName":"Java","slug":"java"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.8.6 分页查询后台标签](#api-54) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"tagId":"1","tagName":"Java","slug":"java","createTime":"2026-10-29T02:00:00.000Z",
    "updateTime":"2026-10-29T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 后台(blog:tag:update)

<a id="admin-group-9"></a>

## 1.9 评论管理

<a id="api-63"></a>

### 1.9.1 分页查询后台评论

#### 基本信息

> 请求路径：`/api/v1/admin/comments`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台评论
>
> 访问权限：后台（`blog:comment:query`，ALL/SELF）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~50 |
| `articleId` | string | 否 | 可选，文章筛选 |
| `userId` | string | 否 | 可选，评论者筛选，不扩大评论管理范围 |
| `status` | 整数 | 否 | 0 待审核、1 通过、2 驳回 |
| `parentId` | string | 否 | 未传：保留所有层级的平铺分页；`"0"`：仅根评论；正十进制 ID：仅该评论的直接回复，父评论不存在或超出查询范围返回404 |

请求参数样例：`/api/v1/admin/comments?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `commentId` | string | 是 | 评论 ID |
| `articleId` | string | 是 | 文章 ID |
| `userId` | string | 是 | 本站用户 ID |
| `parentId` | string | 是 | 父节点 ID，根为 null |
| `content` | string | 是 | 纯文本评论 |
| `location` | string | 是 | 发布时的省市或国家；回环为本地，未知时可为 null |
| `userAgentOs` | string | 是 | 从请求 User-Agent 识别的操作系统类型，未知为 null |
| `userAgentBrowser` | string | 是 | 浏览器类型，未知为 null；不公开原始 User-Agent/IP |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `author` | object | 是 | 作者公开资料 |
| `\|- userId` | string | 是 | 本站用户 ID |
| `\|- nickname` | string | 是 | 展示昵称 |
| `\|- avatar` | string | 是 | 公开头像 URL，可为 null |
| `articleTitle` | string | 是 | 所属文章标题 |
| `articleSlug` | string | 是 | 仅本人评论列表使用，管理端返回 null |
| `rootParentId` | string | 是 | 仅本人评论列表使用，管理端返回 null |
| `page` | 整数 | 是 | 仅本人评论列表使用，管理端返回 null |
| `hasChildren` | boolean | 是 | 后台列表是否存在直接回复，不限审核状态；详情未查询此标记时为 null |
| `replyTarget` | object | 是 | 主记录为 null；回复返回直接目标的 `nickname` 和最多120字符的 `content` 原文摘要 |
| `\|- nickname` | string | 是 | 直接回复对象的当前昵称，可为 null |
| `\|- content` | string | 是 | 回复目标的原文摘要，最多 120 字，按纯文本展示 |
| `articleAuthor` | boolean | 是 | 当前记录作者是否为所属文章的当前作者 |
| `siteAuthor` | boolean | 是 | 启用用户具有启用的 author 或 admin 角色 |
| `siteAdmin` | boolean | 是 | 启用用户具有启用的 admin 角色；同时显示本站作者 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"commentId":"201",
    "articleId":"101","userId":"12","parentId":null,"content":"感谢分享。","status":0}]},
  "errors": []
}
```

#### 补充说明

- 每页最多 50；SELF 为本人文章下的评论，非“评论本人”；createTime DESC,commentId DESC。

- 接口省略 `parentId` 时，对全部层级记录按 `createTime DESC,commentId DESC` 平铺分页。
- 正 ID 的直接回复查询继续兼容，后台不套用公开审核状态或文章可见性过滤。

- **管理端交互。** 评论表格在默认和筛选时都省略 `parentId`，主评论和各层回复在同一套分页中平铺。通过顶部审核状态下拉框和“查询”提交筛选，表头复选框只选择本页记录。
- “查看”打开详情弹窗。审核前读取详情 `X-Revision`，删除前确认将一并删除全部层级回复。操作后清空选择，保留已提交筛选和当前页。

<a id="api-64"></a>

### 1.9.2 查询后台评论详情

#### 基本信息

> 请求路径：`/api/v1/admin/comments/{commentId}`
>
> 请求方式：`GET`
>
> 接口描述：查询后台评论详情
>
> 访问权限：后台（`blog:comment:query`，ALL/SELF）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `commentId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/comments/201`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.9.1 分页查询后台评论](#api-63) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"commentId":"201","articleId":"101","userId":"12","parentId":null,"content":"感谢分享。",
    "status":0},
  "errors": []
}
```

#### 补充说明

- 可按权限查询待审/驳回内容；禁止通过前台列表混出私人内容。

<a id="admin-comments-conversation"></a>

### 1.9.3 查询整组评论对话

#### 基本信息

> 请求路径：`/api/v1/admin/comments/{commentId}/conversation`
>
> 请求方式：`GET`
>
> 接口描述：查询整组评论对话
>
> 访问权限：后台（`blog:comment:query`，ALL 查询全部，SELF 限本人文章）

#### 请求参数

参数格式：路径参数 + queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `commentId` | string | 是 | [Path] 当前选中记录的原始字符串 ID，可以是任意深度 |
| `page` | 整数 | 否 | 1~100000；不传时自动定位该记录所在的回复页，选中主记录时为第1页 |
| `pageSize` | 整数 | 否 | 默认20，1~50 |

请求参数样例：`/api/v1/admin/comments/42/conversation?pageSize=20`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`root` 和 `records[]` 各项字段同 [1.9.1 分页查询后台评论](#api-63) 的 `data.records[]`。`parentId` 指向直接回复目标，`hasChildren` 为 `null`。本接口不返回 `X-Revision`，审核前请读取详情。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `root` | object | 是 | 选中记录所属对话的主记录，固定返回，不计入回复总数 |
| `page` | 整数 | 是 | 实际回复页码；省略 `page` 时定位选中回复，选中主记录或无回复时为 1 |
| `pageSize` | 整数 | 是 | 默认 20，范围 1~50 |
| `total` | string | 是 | 主记录下全部后代回复数，不包含 `root` |
| `totalPages` | string | 是 | 回复总页数；没有回复时为字符串 `"0"` |
| `records` | object[] | 是 | 当前页全部层级的回复，按 `createTime` 和记录 ID 升序；超末页为空数组 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"root":{"commentId":"41","articleId":"7","userId":"12","parentId":null,"content":"示例主评论",
    "location":null,"userAgentOs":null,"userAgentBrowser":null,"status":1,"createTime":"2026-11-05T12:00:00.000Z",
    "updateTime":"2026-11-05T12:00:00.000Z","author":{"userId":"12","nickname":"示例作者",
    "avatar":null},"articleTitle":"示例文章","hasChildren":null,"replyTarget":null,"articleAuthor":true,
    "siteAuthor":true,"siteAdmin":false},"page":1,"pageSize":20,"total":"1","totalPages":"1",
    "records":[{"commentId":"42","articleId":"7","userId":"19","parentId":"41","content":"示例回复",
    "location":null,"userAgentOs":null,"userAgentBrowser":null,"status":1,"createTime":"2026-11-05T12:01:00.000Z",
    "updateTime":"2026-11-05T12:01:00.000Z","author":{"userId":"19","nickname":"示例读者",
    "avatar":null},"articleTitle":"示例文章","hasChildren":null,"replyTarget":{"nickname":"示例作者",
    "content":"示例主评论"},"articleAuthor":false,"siteAuthor":false,"siteAdmin":false}]},
  "errors": []
}
```

#### 补充说明

- `records` 只包含当前页回复，合并主记录下全部层级，按 `createTime ASC,commentId ASC` 排序；`total/totalPages` 为字符串且不包含主记录。
- 无回复时仍返回主记录，超末页保留请求页码和空 `records`。响应 `parentId` 保留真实直接回复目标；`replyTarget` 含直接目标昵称和最多120字符原文摘要。
- 根及回复的 `hasChildren` 在此查询中为 null，不用于递归展开。

- 只在上述后台查询范围内展示待审、驳回及私密内容；评论正文按纯文本显示，留言的 Markdown 使用后端清理后的 `htmlContent`。
- 该入口不返回编辑版本，审核仍先通过原详情接口读取 `X-Revision`，按现有批量审核规则提交。

| HTTP / code | 说明 |
| --- | --- |
| 400 / VALIDATION_ERROR | 路径ID、页码、页大小不合法，或提交未知/重复/空白查询参数、请求体 |
| 401 / UNAUTHENTICATED | 无有效后台会话。仅携带博客会话 Cookie 时也按未登录处理 |
| 403 / ACCOUNT_DISABLED | 当前账号已禁用 |
| 403 / FORBIDDEN | 后台认证方式无效，或缺少后台入口权限、本次查询权限 |
| 404 / NOT_FOUND | 记录不存在、父链无法完整定位，或评论不在当前文章作者范围 |
| 503 / SERVICE_UNAVAILABLE | 身份、权限或数据依赖不可用 |

<a id="admin-group-10"></a>

## 1.10 留言板与审核

<a id="api-115"></a>

### 1.10.1 分页查询后台留言

#### 基本信息

> 请求路径：`/api/v1/admin/messages`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台留言
>
> 访问权限：后台（`blog:message:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `status` | 整数 | 否 | 0/1/2 |
| `userId` | string | 否 | 作者筛选 |
| `isSecret` | 整数 | 否 | 0/1 |
| `begin` | string | 否 | createTime含下界（UTC 时间） |
| `end` | string | 否 | createTime不含上界（UTC 时间） |
| `parentId` | string | 否 | 未传时平铺全部层级。`"0"` 只查根留言。正十进制 ID 只查该留言的直接回复，父留言不存在返回 404 |

请求参数样例：`/api/v1/admin/messages?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `messageId` | string | 是 | 留言ID |
| `parentId` | string | 是 | 直接回复目标；根留言为 null |
| `rootParentId` | string | 是 | 仅本人留言列表使用，管理端返回 null |
| `page` | 整数 | 是 | 仅本人留言列表使用，管理端返回 null |
| `author` | object | 是 | 留言作者的公开资料（始终返回对象，内部属性按实际可空） |
| `\|- userId` | string | 是 | 本站用户ID |
| `\|- nickname` | string | 是 | 当前昵称 |
| `\|- avatar` | string | 是 | 当前公开头像，HTTP(S) 链接，可为 null |
| `content` | string | 是 | 原文 |
| `location` | string | 是 | 发布时从可信 IP 解析的省市或国家；未知为 null，不公开完整 IP |
| `userAgentOs` | string | 是 | 发布时识别的操作系统类型；未知为 null |
| `userAgentBrowser` | string | 是 | 发布时识别的浏览器类型；未知为 null，不公开原始 User-Agent |
| `htmlContent` | string | 是 | 安全渲染后的 HTML；纯文本转义并保留换行 |
| `contentFormat` | 整数 | 是 | 0 纯文本、1 Markdown |
| `isSecret` | 整数 | 是 | 0 公开、1 悄悄话 |
| `status` | 整数 | 是 | 0 待审核、1 通过、2 驳回 |
| `editedAt` | string | 是 | 最近作者编辑时间，未编辑为 null（UTC 时间） |
| `isOwn` | boolean | 是 | 是否由当前登录用户发表 |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |
| `notifyReply` | 整数 | 是 | 0 不通知、1 请求回复通知，不能据此判断邮箱是否已验证 |
| `hasChildren` | boolean | 是 | 后台列表是否存在直接回复，包含私密及未通过审核的回复；本人接口、详情及写入响应为 null，不据此透露私密回复关系 |
| `replyTarget` | object | 是 | 直接回复对象的摘要，主留言和写入响应为 null |
| `\|- nickname` | string | 是 | 直接回复对象的当前昵称，可为 null |
| `\|- content` | string | 是 | 回复目标的原文摘要，最多 120 字，按纯文本展示 |
| `siteAuthor` | boolean | 是 | 后台读取时展示启用用户的有效 author 或 admin 身份；本人/写入响应为 false |
| `siteAdmin` | boolean | 是 | 后台读取时展示启用用户的有效 admin 身份；本人/写入响应为 false |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"messageId":"301",
    "parentId":null,"author":{"userId":"12","nickname":"落叶","avatar":null},"location":"江苏省 南京市",
    "userAgentOs":"Windows","userAgentBrowser":"Edge","content":"你好，欢迎交流。","htmlContent":"<p>你好，欢迎交流。</p>",
    "contentFormat":0,"status":1}]},
  "errors": []
}
```

#### 补充说明

- 筛选AND组合；begin<end；createTime DESC,messageId DESC。后台可读私密内容，不向前台公开后台投影。

- 正 ID 的直接回复查询继续兼容。后台 query 仍须 ALL，不使用公开留言的审核和私密父链过滤。后台回复仍检查 review 的 ALL、完整父链审核及最早私密范围。

- **管理端交互。** 留言表格在默认和筛选时都省略 `parentId`，主留言和各层回复在同一套分页中平铺。顶部通过“查询”提交筛选，表头复选框只选择本页记录。
- 表格保留悄悄话标记、回复对象及行内回复入口，“查看”打开详情弹窗。写入后按已提交筛选和当前页刷新。

<a id="api-116"></a>

### 1.10.2 查询后台留言详情

#### 基本信息

> 请求路径：`/api/v1/admin/messages/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询后台留言详情
>
> 访问权限：后台（`blog:message:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 留言 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/messages/301`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.10.1 分页查询后台留言](#api-115) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"messageId":"301","parentId":null,"author":{"userId":"12","nickname":"落叶","avatar":null},
    "location":"江苏省 南京市","userAgentOs":"Windows","userAgentBrowser":"Edge","content":"你好，欢迎交流。",
    "htmlContent":"<p>你好，欢迎交流。</p>","contentFormat":0,"status":1},
  "errors": []
}
```

<a id="admin-messages-conversation"></a>

### 1.10.4 查询整组留言对话

#### 基本信息

> 请求路径：`/api/v1/admin/messages/{id}/conversation`
>
> 请求方式：`GET`
>
> 接口描述：查询整组留言对话
>
> 访问权限：后台（`blog:message:query`，ALL）

#### 请求参数

参数格式：路径参数 + queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 当前选中记录的原始字符串 ID，可以是任意深度 |
| `page` | 整数 | 否 | 1~100000；不传时自动定位该记录所在的回复页，选中主记录时为第1页 |
| `pageSize` | 整数 | 否 | 默认20，1~50 |

请求参数样例：`/api/v1/admin/messages/52/conversation?pageSize=20`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`root` 和 `records[]` 各项字段同 [1.10.1 分页查询后台留言](#api-115) 的 `data.records[]`。`parentId` 指向直接回复目标，`hasChildren` 为 `null`。本接口不返回 `X-Revision`，审核前请读取详情。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `root` | object | 是 | 选中记录所属对话的主记录，固定返回，不计入回复总数 |
| `page` | 整数 | 是 | 实际回复页码；省略 `page` 时定位选中回复，选中主记录或无回复时为 1 |
| `pageSize` | 整数 | 是 | 默认 20，范围 1~50 |
| `total` | string | 是 | 主记录下全部后代回复数，不包含 `root` |
| `totalPages` | string | 是 | 回复总页数；没有回复时为字符串 `"0"` |
| `records` | object[] | 是 | 当前页全部层级的回复，按 `createTime` 和记录 ID 升序；超末页为空数组 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"root":{"messageId":"51","parentId":null,"author":{"userId":"12","nickname":"示例读者",
    "avatar":null},"content":"示例私密留言","htmlContent":"<p>示例私密留言</p>","contentFormat":0,
    "isSecret":1,"status":1,"editedAt":null,"isOwn":false,"createTime":"2026-11-05T12:00:00.000Z",
    "updateTime":"2026-11-05T12:00:00.000Z","notifyReply":0,"location":null,"userAgentOs":null,
    "userAgentBrowser":null,"hasChildren":null,"replyTarget":null,"siteAuthor":false,
    "siteAdmin":false},"page":1,"pageSize":20,"total":"1","totalPages":"1","records":[{"messageId":"52",
    "parentId":"51","author":{"userId":"1","nickname":"示例管理员","avatar":null},"content":"示例后台回复",
    "htmlContent":"<p>示例后台回复</p>","contentFormat":0,"isSecret":1,"status":1,"editedAt":null,
    "isOwn":true,"createTime":"2026-11-05T12:01:00.000Z","updateTime":"2026-11-05T12:01:00.000Z",
    "notifyReply":0,"location":null,"userAgentOs":null,"userAgentBrowser":null,"hasChildren":null,
    "replyTarget":{"nickname":"示例读者","content":"示例私密留言"},"siteAuthor":true,"siteAdmin":true}]},
  "errors": []
}
```

#### 补充说明

- `records` 只包含当前页回复，合并主记录下全部层级，按 `createTime ASC,messageId ASC` 排序；`total/totalPages` 为字符串且不包含主记录。
- 无回复时仍返回主记录，超末页保留请求页码和空 `records`。响应 `parentId` 保留真实直接回复目标；`replyTarget` 含直接目标昵称和最多120字符原文摘要。
- 根及回复的 `hasChildren` 在此查询中为 null，不用于递归展开。

- 只在上述后台查询范围内展示待审、驳回及私密内容；评论正文按纯文本显示，留言的 Markdown 使用后端清理后的 `htmlContent`。
- 该入口不返回编辑版本，审核仍先通过原详情接口读取 `X-Revision`，按现有批量审核规则提交。

| HTTP / code | 说明 |
| --- | --- |
| 400 / VALIDATION_ERROR | 路径ID、页码、页大小不合法，或提交未知/重复/空白查询参数、请求体 |
| 401 / UNAUTHENTICATED | 无有效后台会话。仅携带博客会话 Cookie 时也按未登录处理 |
| 403 / ACCOUNT_DISABLED | 当前账号已禁用 |
| 403 / FORBIDDEN | 后台认证方式无效、缺少后台入口或查询权限，或留言查询权限没有 ALL 范围 |
| 404 / NOT_FOUND | 记录不存在、父链无法完整定位 |
| 503 / SERVICE_UNAVAILABLE | 身份、权限或数据依赖不可用 |

<a id="api-119"></a>

### 1.10.5 后台回复留言

#### 基本信息

> 请求路径：`/api/v1/admin/messages/{id}/replies`
>
> 请求方式：`POST`
>
> 接口描述：后台回复留言
>
> 访问权限：后台（`blog:message:review`，ALL；手机 Bearer 另需 `blog:message:query` 的 ALL 范围）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 留言 ID，十进制正整数字符串 |
| `content` | string | 是 | 去首尾空白后非空；Markdown保留原文内部空白，1~2000 字 |
| `contentFormat` | 整数 | 是 | 0 纯文本、1 Markdown |
| `notifyReply` | 整数 | 是 | 0/1；见留言通知边界 |

请求参数样例：

`/api/v1/admin/messages/301/replies`

```json
{"content":"你好，欢迎交流。","contentFormat":0,"notifyReply":0}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.10.1 分页查询后台留言](#api-115) 的 `data.records[]`。写入时 `hasChildren`、`replyTarget` 为 `null`，`siteAuthor` 和 `siteAdmin` 为 `false`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"messageId":"302","parentId":"301","author":{"userId":"12","nickname":"落叶","avatar":null},
    "location":"江苏省 南京市","userAgentOs":"Windows","userAgentBrowser":"Edge","content":"你好，欢迎交流。",
    "htmlContent":"<p>你好，欢迎交流。</p>","contentFormat":0,"status":1},
  "errors": []
}
```

#### 补充说明

- 不要求图形验证码，也无需发送 X-Captcha-Id/X-Captcha-Code；仍须后台登录、`blog:message:review` 的 ALL 范围（手机 Bearer 须同时具备 `blog:message:query` 与 `blog:message:review` 的 ALL 范围）及用户/IP 限流。
- 作者为当前后台用户，回复目标由路径指定，整组留言的私密设置不变，初始 `status=1`。父链记录不存在返回 `404/NOT_FOUND`，目标或其祖先未通过审核返回 `409/STATE_CONFLICT`；`message.enabled=false` 时返回 `409/STATE_CONFLICT`。
- 不接受isAdminReply标志，展示管理员身份时实时核验有效角色。 创建成功不设置Location，通过响应ID及本人/后台详情入口定位。

<a id="admin-group-11"></a>

## 1.11 友链

后台列表、详情、编辑、状态切换和删除统一使用同一个 `linkId`。博客申请和后台直接创建的友链都进入此列表。管理接口使用有效后台会话，要求账号启用、`admin:access` 和各操作的业务权限。友链是全局资源，`SELF` 授权同样可操作所有友链，包括其他账号提交的申请。写请求按[通用协议](API.md#common)校验请求来源和 `X-Expected-User-Id`。

会话失效返回 `401/UNAUTHENTICATED`，账号禁用返回 `403/ACCOUNT_DISABLED`，权限不足返回 `403/FORBIDDEN`。写请求缺少预期账号或与实际账号不符时返回 `409/SESSION_ACCOUNT_CHANGED`。其他通用错误见[错误码](API.md#errors)。

<a id="api-71"></a>

### 1.11.1 分页查询后台友链

#### 基本信息

> 请求路径：`/api/v1/admin/links`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台友链
>
> 访问权限：后台（`blog:link:query`）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 首尾去空白后 1~100 字符，按友站名称或网址字面包含匹配 |
| `status` | 整数 | 否 | 0 待审核、1 展示、2 驳回/下架 |
| `source` | string | 否 | 精确匹配 `APPLICATION`、`ADMIN` 或 `UNKNOWN`，取值区分大小写 |
| `applicantId` | string | 否 | 精确匹配当前绑定的账号 ID，使用 64 位有符号整数范围内的十进制正整数字符串 |

请求参数样例：`/api/v1/admin/links?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。绑定、改绑、解绑及账号删除均保留友链来源。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `linkId` | string | 是 | 友链 ID |
| `linkName` | string | 是 | 友链名称 |
| `url` | string | 是 | 绝对 HTTP(S) 地址 |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `description` | string | 是 | 友站简介，纯文本，可为 null |
| `sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `status` | 整数 | 是 | 0 待审核、1 展示、2 驳回/下架 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |
| `source` | string | 是 | `APPLICATION` 博客账号提交、`ADMIN` 后台直接创建、`UNKNOWN` 历史来源无法确认 |
| `applicant` | object | 是 | 当前绑定的申请账号。未绑定或账号已删除时为 null，账号禁用时仍返回摘要 |
| `\|- userId` | string | 是 | 当前绑定的账号 ID，十进制正整数字符串 |
| `\|- nickname` | string | 是 | 当前绑定账号的昵称 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"linkId":"1",
    "linkName":"示例友站","url":"https://example.com","avatar":null,"description":null,
    "sortOrder":0,"status":1,"createTime":"2026-10-29T02:00:00.000Z","updateTime":"2026-10-29T02:00:00.000Z",
    "source":"ADMIN","applicant":{"userId":"12","nickname":"落叶"}}]},
  "errors": []
}
```

#### 补充说明

- 按 `sortOrder`、`linkId` 依次升序。

<a id="admin-link-source"></a>

#### 友链来源和绑定账号

列表和[详情](#api-72)均返回来源、当前绑定账号的摘要、站点资料、排序、状态、创建时间和更新时间。来源记录友链最初由博客提交还是后台创建。

例如 `GET /api/v1/admin/links?applicantId=12&status=1` 查询账号 `12` 当前展示中的本人申请。多个筛选条件同时匹配，列表与总数使用相同条件。未声明、重复、空白或非法参数返回 `400/VALIDATION_ERROR`，合法的账号 ID 无匹配时返回 `200` 空页。

账号摘要随友链查询返回，沿用 `blog:link:query` 权限。通过[用户列表](#api-16)选择账号或通过[用户详情](#api-17)查看完整账号资料需要 `sys:user:query`。具有友链创建或编辑权限时，可直接用已知账号 ID 绑定。

---

<a id="api-72"></a>

### 1.11.2 查询友链详情

#### 基本信息

> 请求路径：`/api/v1/admin/links/{linkId}`
>
> 请求方式：`GET`
>
> 接口描述：查询友链详情
>
> 访问权限：后台（`blog:link:query`，全局查询，SELF 不缩小范围）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `linkId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/links/1`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.11.1 分页查询后台友链](#api-71) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"linkId":"1","linkName":"示例友站","url":"https://example.com","avatar":null,"description":null,
    "sortOrder":0,"status":1,"createTime":"2026-10-29T02:00:00.000Z","updateTime":"2026-10-29T02:00:00.000Z",
    "source":"ADMIN","applicant":{"userId":"12","nickname":"落叶"}},
  "errors": []
}
```

博客账号申请友链时，`data` 示例为

```json
{"linkId":"35","linkName":"示例友站","url":"https://example.com","avatar":null,"description":"友站简介",
  "sortOrder":0,"status":0,"createTime":"2026-10-29T02:00:00.000Z","updateTime":"2026-10-29T02:00:00.000Z",
  "source":"APPLICATION","applicant":{"userId":"12","nickname":"落叶"}}
```

#### 补充说明

- 任一状态、任一来源的友链均可查看。`X-Revision` 对应本次返回的详情，ID 为十进制字符串，时间为 UTC 毫秒格式。
- 版本由 `linkId`、`linkName`、`url`、`avatar`、`description`、`sortOrder`、`status` 和 `applicantId` 计算。

- 查看详情只需查询权限，无需编辑或删除权限。
- 描述按文本展示，可空字段显示未填写；友链头像复用图片预览组件，地址只展示，不由服务端抓取。

| HTTP 状态 | code | 说明 |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | ID 非合法十进制正整数或超出 64 位有符号整数范围，或请求包含查询参数、请求体 |
| 401 | `UNAUTHENTICATED` | 未登录或会话失效 |
| 403 | `ACCOUNT_DISABLED` | 当前操作者账号已禁用 |
| 403 | `FORBIDDEN` | 缺少后台入口或本接口查询权限，或使用非后台登录会话 |
| 404 | `NOT_FOUND` | 目标友链不存在 |
| 503 | `SERVICE_UNAVAILABLE` | 数据库或会话服务不可用 |

<a id="api-73"></a>

### 1.11.3 创建友链

#### 基本信息

> 请求路径：`/api/v1/admin/links`
>
> 请求方式：`POST`
>
> 接口描述：创建友链
>
> 访问权限：后台（`blog:link:create`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `linkName` | string | 是 | 1~100，不要求唯一 |
| `url` | string | 是 | 绝对 HTTP(S) URL，最长 2048 字符，不要求唯一 |
| `avatar` | string | 否 | 公开 HTTP(S) 图片地址，最长 2048 字符，默认 null |
| `description` | string | 否 | 纯文本，最长 255 字符，默认 null |
| `sortOrder` | 整数 | 否 | 32 位整数，默认 0 |
| `status` | 整数 | 否 | 0 待审、1 展示、2 驳回/下架，默认 0 |
| `applicantId` | string | 否 | 绑定为该用户的本人申请，须为启用账号。省略或传 null 表示未绑定 |

请求参数样例：

```json
{"linkName":"示例友站","url":"https://example.com","avatar":null,"description":null,"sortOrder":0,
  "status":0,"applicantId":"12"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `linkId` | string | 是 | 友链 ID |
| `linkName` | string | 是 | 友链名称 |
| `url` | string | 是 | 绝对 HTTP(S) 地址 |
| `avatar` | string | 是 | 公开头像 URL，可为 null |
| `description` | string | 是 | 友站简介，纯文本，可为 null |
| `sortOrder` | 整数 | 是 | 32 位整数，越小越靠前 |
| `status` | 整数 | 是 | 0 待审核、1 展示、2 驳回/下架 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

`Location: /api/v1/admin/links/1`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"linkId":"1","linkName":"示例友站","url":"https://example.com","avatar":null,"description":null,
    "sortOrder":0,"status":0,"createTime":"2026-10-29T02:00:00.000Z","updateTime":"2026-10-29T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 后台创建的友链来源为 `ADMIN`。绑定后，目标用户可在博客查询和撤回这条本人申请，并占用一条申请名额。后台绑定不扣减每日提交次数。
- 目标用户已有申请时返回 `409/STATE_CONFLICT`。
- 账号 ID 格式无效、账号不存在或已禁用，或传入 `source`、`applicant` 等未声明字段时返回 `400/VALIDATION_ERROR`。名称和 URL 可以重复。
- 创建后可通过 `Location` 查询完整详情并取得版本。

<a id="api-74"></a>

### 1.11.4 修改友链资料

#### 基本信息

> 请求路径：`/api/v1/admin/links/{linkId}`
>
> 请求方式：`PUT`
>
> 接口描述：修改友链资料
>
> 访问权限：后台（`blog:link:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `linkId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `linkName` | string | 是 | 1~100，不要求唯一 |
| `url` | string | 是 | 绝对 HTTP(S) URL，最长 2048 字符，不要求唯一 |
| `avatar` | string | 是，可为 null | 公开 HTTP(S) 图片地址，最长 2048 字符 |
| `description` | string | 是，可为 null | 纯文本，最长 255 字符 |
| `sortOrder` | 整数 | 是 | 32 位整数 |
| `applicantId` | string | 否 | 省略保留绑定，传 null 解除绑定，传账号 ID 绑定为该用户的本人申请 |

请求参数样例：

`/api/v1/admin/links/1`

`If-Revision: "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"`

```json
{"linkName":"示例友站","url":"https://example.com","avatar":null,"description":"友站简介","sortOrder":0,"applicantId":"12"}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.11.3 创建友链](#api-73) 的 `data`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"linkId":"1","linkName":"示例友站","url":"https://example.com","avatar":null,"description":"友站简介",
    "sortOrder":0,"status":1,"createTime":"2026-10-29T02:00:00.000Z","updateTime":"2026-10-29T02:05:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 五个资料字段须全部提交，可空字段传 `null` 清空。改绑后，新账号接收本人申请，旧账号失去查询和撤回这条记录的权限。解绑后释放原账号的一条申请名额。
- 编辑保留友链状态和来源，审核使用[批量切换友链状态](#batch-links-status)。

- 目标账号已有另一条申请时返回 `409/STATE_CONFLICT`，资料和绑定均保持原样。
- 新选账号不存在或已禁用、账号 ID 格式非法，或传入 `status`、`source`、`applicant` 等未声明字段时返回 `400/VALIDATION_ERROR`。
- 保留已绑定的禁用账号时仍可编辑站点资料。

  缺少 `If-Revision` 返回 `428/PRECONDITION_REQUIRED`，格式错误返回 `400/VALIDATION_ERROR`，版本已变化返回 `412/REVISION_CONFLICT`，目标已被申请人或其他管理员删除时返回 `404/NOT_FOUND`。
  成功响应携带当前 `X-Revision`。

<a id="admin-group-12"></a>

## 1.12 站点配置

<a id="api-77"></a>

### 1.12.1 查询后台配置列表

#### 基本信息

> 请求路径：`/api/v1/admin/configs`
>
> 请求方式：`GET`
>
> 接口描述：查询后台配置列表
>
> 访问权限：后台（`blog:config:query`）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/configs`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `configKey` | string | 是 | site、comment 或 message |
| `configValue` | object | 是 | 按 `configKey` 返回下面对应的一组字段 |
| `\|- title` | string | 条件必填 | 仅 site，站点标题 |
| `\|- description` | string | 条件必填 | 仅 site，站点简介，可为空串 |
| `\|- icp` | string | 条件必填 | 仅 site，备案文本，可为空串 |
| `\|- publicSecurityRecord` | string | 条件必填 | 仅 site，公安备案文本，可为空串 |
| `\|- startDate` | string | 条件必填 | 仅 site，建站日期，未设置时为 null（YYYY-MM-DD） |
| `\|- enabled` | boolean | 条件必填 | 仅 comment 和 message，控制功能是否启用 |
| `\|- reviewRequired` | boolean | 条件必填 | 仅 comment 和 message。true 默认待审，false 直接通过。有效 admin 角色两类均免审，有效 author 角色仅评论本人文章免审。公开接口不返回此项，详见[审核规则](API_BLOG.md#discussion-review) |
| `description` | string | 是 | 配置说明。`configValue.description` 是可为空串的站点简介，可为 null |
| `isPublic` | 整数 | 是 | 0 私有、1 可公开，公开接口还校验键白名单 |
| `updateTime` | string | 是 | 修改 UTC 时间 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"configKey":"site","configValue":{"title":"DriftingLeaves","description":"记录与分享",
    "icp":"","publicSecurityRecord":"","startDate":null},"description":"站点信息","isPublic":1,
    "updateTime":"2026-10-29T02:00:00.000Z"}],
  "errors": []
}
```

#### 补充说明

- 只支持 site/comment/message，configKey ASC；不提供任意建键接口。

<a id="api-78"></a>

### 1.12.2 查询配置详情

#### 基本信息

> 请求路径：`/api/v1/admin/configs/{configKey}`
>
> 请求方式：`GET`
>
> 接口描述：查询配置详情
>
> 访问权限：后台（`blog:config:query`）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `configKey` | string | 是 | [Path] 仅 site/comment/message，未知键 404 |

请求参数样例：`/api/v1/admin/configs/site`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.12.1 查询后台配置列表](#api-77) 的 `data[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"configKey":"site","configValue":{"title":"DriftingLeaves","description":"记录与分享",
    "icp":"","publicSecurityRecord":"","startDate":null},"description":"站点信息","isPublic":1,
    "updateTime":"2026-10-29T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- site/comment/message；未知键 404。

<a id="api-79"></a>

### 1.12.3 修改配置

#### 基本信息

> 请求路径：`/api/v1/admin/configs/{configKey}`
>
> 请求方式：`PUT`
>
> 接口描述：修改配置
>
> 访问权限：后台（`blog:config:update`）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `configKey` | string | 是 | [Path] 仅 site/comment/message，未知键 404 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `configValue` | object | 是 | 完整白名单对象，UTF-8 ≤16 KiB。`site` 须精确包含 `title`（1~100 字）、`description`（0~500 字）、`icp`（0~100 字）、`publicSecurityRecord`（0~100 字，以上字符串去首尾空白按 Unicode 字符计长）和 `startDate`（`null` 或合法 `YYYY-MM-DD`，年份 0001~9999）；`comment`/`message` 须精确包含布尔值 `enabled` 与 `reviewRequired` |
| `description` | string | 是，可为 null | ≤255 字符 |
| `isPublic` | 整数 | 是 | site 为 0/1；comment/message 必须 0 |

请求参数样例：

`/api/v1/admin/configs/site`

`If-Revision: "<revision-from-detail>"`

```json
{"configValue":{"title":"DriftingLeaves","description":"记录与分享","icp":"","publicSecurityRecord":"",
  "startDate":null},"description":"站点信息","isPublic":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.12.1 查询后台配置列表](#api-77) 的 `data[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"configKey":"site","configValue":{"title":"DriftingLeaves","description":"记录与分享",
    "icp":"","publicSecurityRecord":"","startDate":null},"description":"站点信息","isPublic":1,
    "updateTime":"2026-10-29T02:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 完整替换值；`site={title,description,icp,publicSecurityRecord,startDate}`，`comment`/`message={enabled,reviewRequired}` 且 `isPublic` 必须为 0；未知内外字段、类型或长度/日期非法返回 `400/VALIDATION_ERROR`。

<a id="admin-group-13"></a>

## 1.13 文件管理

<a id="api-80"></a>

### 1.13.1 分页查询文件元数据

#### 基本信息

> 请求路径：`/api/v1/admin/files`
>
> 请求方式：`GET`
>
> 接口描述：分页查询文件元数据
>
> 访问权限：后台（`blog:file:query`，ALL/SELF）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认 1，范围 1~100000 |
| `pageSize` | 整数 | 否 | 默认 10，范围 1~100 |
| `keyword` | string | 否 | 可选 1~255 字，匹配原始文件名或存储文件名中的字面内容，不按 SQL 通配符解释 |
| `uploaderId` | string | 否 | 可选，上传者筛选，不扩大 SELF |
| `mimeType` | string | 否 | 可选，去首尾空白后 1~100 字符，按已确认 MIME 类型筛选 |

请求参数样例：`/api/v1/admin/files?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `fileId` | string | 是 | 文件 ID |
| `uploaderId` | string | 是 | 本站上传者 ID |
| `originalName` | string | 是 | 上传时的原始文件名，无路径 |
| `storedName` | string | 是 | OSS 或本地存储生成的文件名，无目录或 Bucket |
| `mimeType` | string | 是 | 服务端确认的 MIME 类型 |
| `sizeBytes` | string | 是 | 文件实际字节数字符串 |
| `storageType` | string | 是 | 当前默认 oss，历史 local 按原元数据读取 |
| `createTime` | string | 是 | 创建 UTC 时间 |
| `previewUrl` | string | 是 | 需后台会话的后台文件内容路径 |
| `publicImage` | boolean | 是 | 是否通过公开展示图片入口上传 |
| `usage` | string | 是 | 上传时保存的用途代码，随列表、详情和普通上传返回 |
| `usages` | string[] | 是 | 兼容字段，只包含 `usage` |

| 用途代码 | 含义 |
| --- | --- |
| `ARTICLE_COVER` | 文章封面 |
| `ARTICLE_IMAGE` | 文章正文配图 |
| `MUSIC_COVER` | 音乐封面 |
| `AVATAR` | 用户或站长头像 |
| `LINK_AVATAR` | 友链头像 |
| `EXPERIENCE_LOGO` | 经历标志 |
| `ICON` | 社交链接或技能图标 |
| `IMAGE` | 通用图片 |
| `SONG` | 音频文件 |
| `LYRIC` | LRC、TXT 或 JSON 歌词文件 |
| `ATTACHMENT` | 其他附件 |

图片用途适用于 PNG/JPEG/WebP，`SONG` 适用于支持的音频，`LYRIC` 适用于支持的歌词。`ATTACHMENT` 保留给其他附件，当前接口只接收图片、音频和歌词。省略用途时按文件类型使用 `IMAGE`、`SONG`、`LYRIC` 或 `ATTACHMENT`。空值、未知代码或类型不匹配返回 `400/VALIDATION_ERROR`。

用途在上传时保存，此后变更引用也保留原用途。`publicImage`、原有读取权限和删除时的实际引用检查按各自规则执行。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"fileId":"42",
    "uploaderId":"12","originalName":"leaf.png","storedName":"P7m4fb3Wj3svuNzY.png",
    "mimeType":"image/png","sizeBytes":"2048","storageType":"local","createTime":"2026-11-14T03:14:00.000Z",
    "previewUrl":"/api/v1/admin/files/42/content","publicImage":false,"usage":"ARTICLE_COVER",
    "usages":["ARTICLE_COVER"]}]},
  "errors": []
}
```

#### 补充说明

- SELF 仅本人；createTime DESC,fileId DESC。
- keyword 按 originalName 或 storedName 字面包含，mimeType 按服务端确认的 MIME 精确匹配；uploaderId 筛选不能扩大 SELF。

<a id="api-81"></a>

### 1.13.2 查询文件元数据

#### 基本信息

> 请求路径：`/api/v1/admin/files/{fileId}`
>
> 请求方式：`GET`
>
> 接口描述：查询文件元数据
>
> 访问权限：后台（`blog:file:query`，ALL/SELF）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `fileId` | string | 是 | [Path] 十进制正整数 ID 字符串 |

请求参数样例：`/api/v1/admin/files/42`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.13.1 分页查询文件元数据](#api-80) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"fileId":"42","uploaderId":"12","originalName":"leaf.png","storedName":"P7m4fb3Wj3svuNzY.png",
    "mimeType":"image/png","sizeBytes":"2048","storageType":"local","createTime":"2026-11-14T03:14:00.000Z",
    "previewUrl":"/api/v1/admin/files/42/content","publicImage":false,"usage":"ARTICLE_COVER",
    "usages":["ARTICLE_COVER"]},
  "errors": []
}
```

#### 补充说明

- 元数据不可修改，不返回 X-Revision；previewUrl 为需鉴权的后台路径。

<a id="api-82"></a>

### 1.13.3 上传普通附件

#### 基本信息

> 请求路径：`/api/v1/admin/files`
>
> 请求方式：`POST`
>
> 接口描述：上传图片、音频或歌词附件
>
> 访问权限：后台（`blog:file:upload`）
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`multipart/form-data`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `file` | binary | 是 | 唯一文件字段，非空；PNG/JPEG/WebP≤10MiB、MP3/WAV/OGG/FLAC/M4A/AAC/OPUS≤128MiB、UTF-8 LRC/TXT/JSON≤1MiB，不收路径/上传者 |
| `usage` | string | 否 | 单个 multipart 文本字段，使用 [文件列表中的用途代码](#api-80)。省略时按文件类型填写 |

请求参数样例：

`file=leaf.png`（PNG 文件），`usage=IMAGE`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.13.1 分页查询文件元数据](#api-80) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/files/42`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"fileId":"42","uploaderId":"12","originalName":"leaf.png","storedName":"P7m4fb3Wj3svuNzY.png",
    "mimeType":"image/png","sizeBytes":"2048","storageType":"oss","createTime":"2026-11-14T03:14:00.000Z",
    "previewUrl":"/api/v1/admin/files/42/content","publicImage":false,"usage":"IMAGE",
    "usages":["IMAGE"]},
  "errors": []
}
```

#### 补充说明

- 单文件非空。
- PNG/JPEG/WebP 图片≤10MiB，MP3/WAV/OGG/FLAC/M4A/AAC/OPUS 音频≤128MiB，UTF-8 LRC/TXT/JSON 歌词≤1MiB，单次 multipart≤129MiB。
- 上传 SONG 音频时同步解析内嵌标签，上传响应仍为文件信息。用返回的文件 ID [查询音频缓存](#audio-metadata)。
- OGG 支持 Vorbis 和 Opus，OPUS 仅支持 Opus。FLAC 可带前置 ID3v2，AAC 需包含至少两个连续 ADTS 帧，M4A 须含音频轨且不含视频轨。
- 扩展名须与服务端识别的真实内容一致。图片先校验尺寸和像素数（宽高各≤10000、总像素≤2500万），再解码校验。
- 默认开启 app.image.compress，输出 WebP，目标 500KiB，最长边 2560px，起始质量 0.9，WebP/JPEG 最低质量 0.3。
- 输出也可配置为 PNG 或 JPEG。换格式或缩放后可使用比原文件更大的结果。输入已是目标格式且未缩放时，只采用更小的结果。
  关闭压缩则保留原字节，sizeBytes、MIME 和响应长度按实际存储内容计算，历史文件不重写。
   存储和失败恢复见[文件开发约定](API_CONTRACT.md#file-consistency)。
  每个请求按用户和可信 IP 共用每 60 秒 10 次窗口，仅计一次；超限 429/RATE_LIMITED 并返回 Retry-After。
  当前默认启用OSS，新上传为oss；需由环境提供OSS凭据，缺失时启动失败，旧对象不迁移，响应不返回直链。

<a id="api-83"></a>

### 1.13.4 预览后台原文件

#### 基本信息

> 请求路径：`/api/v1/admin/files/{fileId}/content`
>
> 请求方式：`GET`
>
> 接口描述：预览后台原文件
>
> 访问权限：后台（`blog:file:query`，ALL/SELF）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `fileId` | string | 是 | [Path] 十进制正整数 ID 字符串 |
| `Range` | string | 否 | [Header] 请求单个字节区间，如 `bytes=1024-` |

请求参数样例：`/api/v1/admin/files/42/content`

#### 响应数据

参数格式：文件流

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| 响应体 | binary | 是 | 已存储文件字节（图片可能已压缩），不是 Result；响应头包含 `Accept-Ranges: bytes`，单区间返回 206 和 `Content-Range`，无可读字节时返回 416、`Content-Range: bytes */总字节数` 和空正文 |
| `Content-Type` | string | 是 | 服务端确认的文件实际 MIME 类型（以实际存储文件为准，支持 `image/png`、`image/jpeg`、`image/webp`、`audio/mpeg`、`audio/wav`、`audio/ogg`、`audio/flac`、`audio/mp4`、`audio/aac`、`text/plain;charset=UTF-8`、`application/json` 等） |
| `Content-Length` | 整数 | 是 | 实际文件字节数 |
| `Content-Disposition` | string | 是 | inline；filename* 使用安全 UTF-8 编码 |
| `X-Content-Type-Options` | string | 是 | nosniff |
| `Cache-Control` | string | 是 | no-store；下架/撤销引用后重新鉴权 |

响应数据样例：

`Content-Type: image/png`，`Content-Length: 2048`，`Content-Disposition: inline; filename*=UTF-8''leaf.png`，`X-Content-Type-Options: nosniff`，`Cache-Control: no-store`，`<PNG binary>`

#### 补充说明

- 需要文件查询权限及其范围；前端通过同源请求读取后使用临时 object URL，不把 Token 拼到 img URL。

<a id="display-image-upload"></a>

### 1.13.5 上传公开展示图片

#### 基本信息

> 请求路径：`/api/v1/admin/files/display-images`
>
> 请求方式：`POST`
>
> 接口描述：上传公开展示图片
>
> 访问权限：后台（`blog:file:upload`），与普通上传共用限流
>
> 成功状态：`201 Created`

#### 请求参数

参数格式：`multipart/form-data`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `file` | binary | 是 | 一个非空 PNG/JPEG/WebP 文件，最多 10 MiB |
| `usage` | string | 否 | 单个图片用途字段，默认 `IMAGE` |

请求参数样例：

`file=leaf.png`（PNG 文件），`usage=IMAGE`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `data` | string | 是 | 公开图片的绝对 HTTP(S) 地址，与响应头 `Location` 一致 |

响应数据样例：

```json
{"code":"OK","msg":"成功","data":"https://api.example.com/api/v1/blog/display-images/42","errors":[]}
```

#### 补充说明

- 上传成功即可匿名读取。后台用返回地址填入头像、Logo 或图标字段，保存表单后应用到对应页面。文件管理显示上传时保存的用途。
- 部署时 `app.sites.api-base-url` 对应的反代须转发 `/api/v1/blog/display-images/`，使公开站点能加载图片。OSS 对象仍为私有。

<a id="audio-metadata"></a>

### 1.13.6 查询站内音频内嵌元数据缓存

#### 基本信息

> 请求路径：`/api/v1/admin/files/{fileId}/audio-metadata`
>
> 请求方式：`GET`
>
> 接口描述：读取最近一次解析结果，不触发解析
>
> 访问权限：后台（`blog:file:query`，ALL 可查全部，SELF 只查本人上传的原音频）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

路径参数 `fileId` 为原音频 ID，十进制正整数字符串。无查询参数和请求体。文件不存在或超出范围返回 `404/NOT_FOUND`，非 `SONG` 用途或非音频返回 `400/VALIDATION_ERROR`。

#### 响应数据

参数格式：`application/json`

返回 200。所有字段均保留，缺失值为 null。没有缓存时只有 `audioFileId` 有值，仍返回版本。

| 参数名 | 类型 | 备注 |
| --- | --- | --- |
| `audioFileId` | string | 原音频 ID |
| `parseStatus` | string | READY 解析成功，PARTIAL 部分提取失败但有可用值，EMPTY 无可用标签，UNSUPPORTED 格式不支持，FAILED 解析失败。后三种不提供自动值 |
| `parserVersion` | string | 解析器版本，最多 32 个 ASCII 字符 |
| `errorCode` | string | 预定义错误码，如 INVALID_TAG、UNSUPPORTED_FORMAT、PARSE_FAILED，最多 50 个 ASCII 字符，无错误为 null |
| `parsedAt` | string | 解析时间，UTC，精确到毫秒 |
| `title`、`artist`、`album` | string | 标题、歌手、专辑，去掉首尾空白后为空或超过 200 字的值不采用 |
| `durationMs`、`durationSeconds` | 整数 | 非负毫秒数和向下取整的秒数，超过 4294967295 秒时两项均为 null |
| `coverFileId`、`coverUrl` | string | 封面文件 ID 和规范音乐路径，同时有值或同时为 null |
| `lyricFileId`、`lyricUrl`、`lyricType` | string | 歌词文件 ID、规范音乐路径和格式（lrc/json/txt），三项同时有值或同时为 null |

响应数据样例：

```json
{
  "code": "OK",
  "msg": "成功",
  "data": {
    "audioFileId": "601",
    "parseStatus": "READY",
    "parserVersion": "1.0",
    "errorCode": null,
    "parsedAt": "2026-12-18T08:30:00.123Z",
    "title": "秋日",
    "artist": "林间",
    "album": "四季",
    "durationSeconds": 180,
    "durationMs": 180456,
    "coverFileId": "603",
    "coverUrl": "/api/v1/blog/music/files/603/content",
    "lyricFileId": "602",
    "lyricUrl": "/api/v1/blog/music/files/602/content",
    "lyricType": "lrc"
  },
  "errors": []
}
```

#### 补充说明

- 版本依次按原音频 ID、缓存有无、解析状态、解析器版本、错误码、标题、歌手、专辑、毫秒时长、封面 ID、歌词 ID 和歌词格式计算，不含解析时间和 URL。
- 封面和歌词归原音频上传者。后台按各自文件 ID [预览原文件](#api-83)，分别检查文件查询范围。响应不含 OSS Key、本地路径或原始异常。

<a id="audio-metadata-reparse"></a>

### 1.13.7 重新解析站内音频标签

#### 基本信息

> 请求路径：`/api/v1/admin/files/{fileId}/audio-metadata/reparse`
>
> 请求方式：`POST`
>
> 接口描述：同步读取站内原音频并更新解析缓存，不抓取外链
>
> 访问权限：后台（`blog:file:query` 和 `blog:file:upload`，分别检查原文件范围，任一为 SELF 时只允许本人上传的音频）
>
> 版本校验：请求携带 `If-Revision`，响应返回最新 `X-Revision`

#### 请求参数

路径参数和文件限制同[查询音频缓存](#audio-metadata)。无查询参数和请求体。请求头 `If-Revision` 原样携带查询缓存返回的版本，缺失返回 428，格式错误、多个值或通配符返回 400，版本过期返回 412，须重新查询并确认。

#### 响应数据

返回 200，响应结构同[查询音频缓存](#audio-metadata)。解析器判定的失败也会写入缓存，客户端按 `parseStatus` 提示结果。

#### 补充说明

- 封面和歌词分别按 `MUSIC_COVER`、`LYRIC` 校验并保存。锁定原音频和相关文件后复核权限、范围和版本，在同一事务中替换缓存及其 `AUDIO_METADATA` 引用。存储不可用返回 503。存储或事务失败时保留原缓存和引用，清理本次新增对象。
- 无需音乐修改权限。重新解析不改曲目、曲目版本或公开歌单。要应用新结果，须另行[修改音乐](#api-124)，保存时使用加锁后读到的最新缓存。

<a id="admin-group-14"></a>

## 1.14 站长资料与社交链接

<a id="api-89"></a>

### 1.14.1 查询后台站长资料

#### 基本信息

> 请求路径：`/api/v1/admin/home/profile`
>
> 请求方式：`GET`
>
> 接口描述：查询后台站长资料
>
> 访问权限：后台（`site:ownerProfile:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/home/profile`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。未配置时 `data` 固定为 `null`。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `profileId` | string | 是 | 固定为1 |
| `nickname` | string | 是 | 公开昵称，1~64 字 |
| `tagline` | string | 是 | 个人标签或一句话介绍，最多 100 字，可为空串 |
| `description` | string | 是 | 公开简介，null 表示清空，1~500 字 |
| `avatar` | string | 是 | 公开头像，HTTP(S) 图片地址，可为 null |
| `website` | string | 是 | 个人网站，HTTP(S) 链接，可为 null |
| `publicEmail` | string | 是 | ≤254，合法联系邮箱；明确自愿公开，不自动读取登录邮箱，可为 null |
| `githubUrl` | string | 是 | GitHub主页，HTTP(S) 链接，可为 null |
| `location` | string | 是 | 自愿公开的所在地，1~100 字，可为 null |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"profileId":"1","nickname":"落叶","tagline":"记录与分享","description":null,"avatar":null},
  "errors": []
}
```

#### 补充说明

- 固定profileId=1。展示资料与登录资料独立，只有publicEmail可公开；禁止从sys_user.email自动补全。头像和URL遵守公开资源约束。
- 未配置时data=null，仍返回代表空资源的X-Revision。

<a id="api-90"></a>

### 1.14.2 设置站长资料

#### 基本信息

> 请求路径：`/api/v1/admin/home/profile`
>
> 请求方式：`PUT`
>
> 接口描述：设置站长资料
>
> 访问权限：后台（`site:ownerProfile:update`，ALL）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `nickname` | string | 是 | 公开昵称，1~64 字 |
| `tagline` | string | 是 | 个人标签或一句话介绍，最多 100 字，可为空串 |
| `description` | string | 是，可为 null | 公开简介，null 表示清空，1~500 字 |
| `avatar` | string | 是，可为 null | 公开头像，非 null 时 1~2048 字符的 HTTP(S) 图片地址 |
| `website` | string | 是，可为 null | 个人网站，非 null 时 1~2048 字符的 HTTP(S) 链接 |
| `publicEmail` | string | 是，可为 null | ≤254，合法联系邮箱；明确自愿公开，不自动读取登录邮箱 |
| `githubUrl` | string | 是，可为 null | GitHub主页，非 null 时 1~2048 字符的 HTTP(S) 链接 |
| `location` | string | 是，可为 null | 自愿公开的所在地，1~100 字 |

请求参数样例：

`If-Revision: "<revision-from-detail>"`

```json
{"nickname":"落叶","tagline":"记录与分享","description":null,"avatar":null,"website":"https://example.test",
  "publicEmail":null,"githubUrl":null,"location":null}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.14.1 查询后台站长资料](#api-89) 的 `data`。成功后返回保存的资料。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"profileId":"1","nickname":"落叶","tagline":"记录与分享","description":null,"avatar":null},
  "errors": []
}
```

#### 补充说明

- 固定profileId=1。展示资料与登录资料独立，只有publicEmail可公开；禁止从sys_user.email自动补全。头像和URL遵守公开资源约束。
- 首次设置前也要先用 GET 获取空资料的版本，再用 PUT 创建或完整替换资料。成功均返回 200；管理保护检查点未初始化时返回 `503/SERVICE_UNAVAILABLE`。

<a id="api-92"></a>

### 1.14.3 查询后台社交链接

#### 基本信息

> 请求路径：`/api/v1/admin/home/social-links`
>
> 请求方式：`GET`
>
> 接口描述：查询后台社交链接
>
> 访问权限：后台（`home:social:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `keyword` | string | 否 | 名称/标题字面包含，按普通文本匹配，1~100 字 |
| `status` | 整数 | 否 | 0 隐藏、1 展示，省略时返回全部状态 |

请求参数样例：`/api/v1/admin/home/social-links?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `socialId` | string | 是 | 社交链接ID |
| `name` | string | 是 | 社交平台或链接名称，1~64 字 |
| `icon` | string | 是 | ≤2048；公开 HTTP(S) 图片地址或前端注册图标键，禁止任意HTML，可为 null |
| `url` | string | 是 | 外部HTTP(S)目标链接，邮箱链接可使用经过校验的mailto:邮箱 |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"socialId":"21",
    "name":"GitHub","icon":"github","url":"https://github.com/example","sortOrder":0,
    "status":1}]},
  "errors": []
}
```

#### 补充说明

- 排序sortOrder ASC,socialId ASC；筛选AND组合。

<a id="api-93"></a>

### 1.14.4 查询社交链接详情

#### 基本信息

> 请求路径：`/api/v1/admin/home/social-links/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询社交链接详情
>
> 访问权限：后台（`home:social:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 社交链接 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/home/social-links/21`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.14.3 查询后台社交链接](#api-92) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"socialId":"21","name":"GitHub","icon":"github","url":"https://github.com/example",
    "sortOrder":0,"status":1},
  "errors": []
}
```

<a id="api-94"></a>

### 1.14.5 创建社交链接

#### 基本信息

> 请求路径：`/api/v1/admin/home/social-links`
>
> 请求方式：`POST`
>
> 接口描述：创建社交链接
>
> 访问权限：后台（`home:social:create`，ALL）
>
> 成功状态：`201 Created`
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `name` | string | 是 | 社交平台或链接名称，1~64 字 |
| `icon` | string | 是，可为 null | ≤2048；公开 HTTP(S) 图片地址或服务端白名单图标键（`document`/`setting`/`home`/`chart`/`folder`/`tag`/`chat`/`link`/`picture`/`music`/`mail`/`user`/`lock`/`menu`/`key`/`github`），禁止任意HTML |
| `url` | string | 是 | 1~2048 字符；外部 HTTP(S) 目标链接，或经过校验的 `mailto:` 单一邮箱（邮箱 ≤254 字符，不接受查询参数或 `#` 片段） |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |

请求参数样例：

```json
{"name":"GitHub","icon":"github","url":"https://github.com/example","sortOrder":0,"status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.14.3 查询后台社交链接](#api-92) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/home/social-links/21`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"socialId":"21","name":"GitHub","icon":"github","url":"https://github.com/example",
    "sortOrder":0,"status":1},
  "errors": []
}
```

#### 补充说明

- 名称与URL没有唯一键，不承诺重复时409。

<a id="api-95"></a>

### 1.14.6 修改社交链接

#### 基本信息

> 请求路径：`/api/v1/admin/home/social-links/{id}`
>
> 请求方式：`PUT`
>
> 接口描述：修改社交链接
>
> 访问权限：后台（`home:social:update`，ALL）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 社交链接 ID，十进制正整数字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `name` | string | 是 | 社交平台或链接名称，1~64 字 |
| `icon` | string | 是，可为 null | ≤2048；公开 HTTP(S) 图片地址或服务端白名单图标键（`document`/`setting`/`home`/`chart`/`folder`/`tag`/`chat`/`link`/`picture`/`music`/`mail`/`user`/`lock`/`menu`/`key`/`github`），禁止任意HTML |
| `url` | string | 是 | 1~2048 字符；外部 HTTP(S) 目标链接，或经过校验的 `mailto:` 单一邮箱（邮箱 ≤254 字符，不接受查询参数或 `#` 片段） |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |

请求参数样例：

`/api/v1/admin/home/social-links/21`

`If-Revision: "<revision-from-detail>"`

```json
{"name":"GitHub","icon":"github","url":"https://github.com/example","sortOrder":0}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.14.3 查询后台社交链接](#api-92) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"socialId":"21","name":"GitHub","icon":"github","url":"https://github.com/example",
    "sortOrder":0,"status":1},
  "errors": []
}
```

#### 补充说明

- 完整替换；隐藏后公开入口立即不返回。

- 本接口只修改资料，保留当前 status。状态统一使用[批量切换社交链接状态](#batch-home-social-links-status)，单个目标也提交一项 items。
- 创建时仍可指定初始状态。

<a id="admin-group-15"></a>

## 1.15 简历经历与技能

<a id="api-98"></a>

### 1.15.1 查询后台简历经历

#### 基本信息

> 请求路径：`/api/v1/admin/cv/experiences`
>
> 请求方式：`GET`
>
> 接口描述：查询后台简历经历
>
> 访问权限：后台（`cv:experience:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `experienceType` | 整数 | 否 | 0/1/2 |
| `keyword` | string | 否 | 名称/标题字面包含，按普通文本匹配，1~100 字 |
| `status` | 整数 | 否 | 0 隐藏、1 展示，省略时返回全部状态 |

请求参数样例：`/api/v1/admin/cv/experiences?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `experienceId` | string | 是 | 经历ID |
| `experienceType` | 整数 | 是 | 0 教育、1 工作或实习、2 项目 |
| `title` | string | 是 | 学校、公司或项目名称，1~200 字 |
| `subtitle` | string | 是 | 专业、职位或项目角色，1~200 字，可为 null |
| `logoUrl` | string | 是 | 公开 HTTP(S) 图片地址，可为 null |
| `content` | string | 是 | 非空Markdown，UTF-8最多65535字节 |
| `startDate` | string | 是 | 合法YYYY-MM-DD，1000~9999年 |
| `endDate` | string | 是 | 结束日期不得早于开始；null表示至今（YYYY-MM-DD） |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"experienceId":"31",
    "experienceType":0,"title":"示例大学","subtitle":"计算机科学","logoUrl":null,"content":"学习与项目实践",
    "status":1}]},
  "errors": []
}
```

#### 补充说明

- 按公开入口同样规则排序，但包含隐藏记录。

<a id="api-99"></a>

### 1.15.2 查询简历经历详情

#### 基本信息

> 请求路径：`/api/v1/admin/cv/experiences/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询简历经历详情
>
> 访问权限：后台（`cv:experience:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 经历 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/cv/experiences/31`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.15.1 查询后台简历经历](#api-98) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"experienceId":"31","experienceType":0,"title":"示例大学","subtitle":"计算机科学","logoUrl":null,
    "content":"学习与项目实践","status":1},
  "errors": []
}
```

<a id="api-100"></a>

### 1.15.3 创建简历经历

#### 基本信息

> 请求路径：`/api/v1/admin/cv/experiences`
>
> 请求方式：`POST`
>
> 接口描述：创建简历经历
>
> 访问权限：后台（`cv:experience:create`，ALL）
>
> 成功状态：`201 Created`
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `experienceType` | 整数 | 是 | 0 教育、1 工作或实习、2 项目 |
| `title` | string | 是 | 学校、公司或项目名称，1~200 字 |
| `subtitle` | string | 是，可为 null | 专业、职位或项目角色，1~200 字 |
| `logoUrl` | string | 是，可为 null | 非 null 时 1~2048 字符的公开 HTTP(S) 图片地址 |
| `content` | string | 是 | 非空Markdown，UTF-8最多65535字节 |
| `startDate` | string | 是 | 合法YYYY-MM-DD，1000~9999年 |
| `endDate` | string | 是，可为 null | 结束日期不得早于开始；null表示至今（YYYY-MM-DD） |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |

请求参数样例：

```json
{"experienceType":0,"title":"示例大学","subtitle":"计算机科学","logoUrl":null,"content":"学习与项目实践",
  "startDate":"2022-09-01","endDate":null,"sortOrder":0,"status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.15.1 查询后台简历经历](#api-98) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/cv/experiences/31`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"experienceId":"31","experienceType":0,"title":"示例大学","subtitle":"计算机科学","logoUrl":null,
    "content":"学习与项目实践","status":1},
  "errors": []
}
```

#### 补充说明

- endDate=null表示至今；非空不得早于startDate。内容使用CommonMark及现有HTML清理规则。

<a id="api-101"></a>

### 1.15.4 修改简历经历

#### 基本信息

> 请求路径：`/api/v1/admin/cv/experiences/{id}`
>
> 请求方式：`PUT`
>
> 接口描述：修改简历经历
>
> 访问权限：后台（`cv:experience:update`，ALL）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 经历 ID，十进制正整数字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `experienceType` | 整数 | 是 | 0 教育、1 工作或实习、2 项目 |
| `title` | string | 是 | 学校、公司或项目名称，1~200 字 |
| `subtitle` | string | 是，可为 null | 专业、职位或项目角色，1~200 字 |
| `logoUrl` | string | 是，可为 null | 非 null 时 1~2048 字符的公开 HTTP(S) 图片地址 |
| `content` | string | 是 | 非空Markdown，UTF-8最多65535字节 |
| `startDate` | string | 是 | 合法YYYY-MM-DD，1000~9999年 |
| `endDate` | string | 是，可为 null | 结束日期不得早于开始；null表示至今（YYYY-MM-DD） |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |

请求参数样例：

`/api/v1/admin/cv/experiences/31`

`If-Revision: "<revision-from-detail>"`

```json
{"experienceType":0,"title":"示例大学","subtitle":"计算机科学","logoUrl":null,"content":"学习与项目实践",
  "startDate":"2022-09-01","endDate":null,"sortOrder":0}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.15.1 查询后台简历经历](#api-98) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"experienceId":"31","experienceType":0,"title":"示例大学","subtitle":"计算机科学","logoUrl":null,
    "content":"学习与项目实践","status":1},
  "errors": []
}
```

#### 补充说明

- 完整替换，允许切换经历类型；仅有SELF范围拒绝。

- 本接口只修改资料，保留当前 status。状态统一使用[批量切换简历经历状态](#batch-cv-experiences-status)，单个目标也提交一项 items。
- 创建时仍可指定初始状态。

<a id="api-104"></a>

### 1.15.6 查询后台简历技能

#### 基本信息

> 请求路径：`/api/v1/admin/cv/skills`
>
> 请求方式：`GET`
>
> 接口描述：查询后台简历技能
>
> 访问权限：后台（`cv:skill:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `keyword` | string | 否 | 名称/标题字面包含，按普通文本匹配，1~100 字 |
| `status` | 整数 | 否 | 0 隐藏、1 展示，省略时返回全部状态 |

请求参数样例：`/api/v1/admin/cv/skills?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `skillId` | string | 是 | 技能ID |
| `name` | string | 是 | 技能名称，1~64 字 |
| `description` | string | 是 | 技能描述，1~500 字，可为 null |
| `icon` | string | 是 | ≤2048；公开 HTTP(S) 图片地址或注册图标键，可为 null |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"skillId":"41",
    "name":"Java","description":"后端开发","icon":null,"sortOrder":0,"status":1}]},
  "errors": []
}
```

#### 补充说明

- sortOrder ASC,skillId ASC。

<a id="api-105"></a>

### 1.15.7 查询技能详情

#### 基本信息

> 请求路径：`/api/v1/admin/cv/skills/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询技能详情
>
> 访问权限：后台（`cv:skill:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 技能 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/cv/skills/41`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.15.6 查询后台简历技能](#api-104) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"skillId":"41","name":"Java","description":"后端开发","icon":null,"sortOrder":0,
    "status":1},
  "errors": []
}
```

<a id="api-106"></a>

### 1.15.8 创建简历技能

#### 基本信息

> 请求路径：`/api/v1/admin/cv/skills`
>
> 请求方式：`POST`
>
> 接口描述：创建简历技能
>
> 访问权限：后台（`cv:skill:create`，ALL）
>
> 成功状态：`201 Created`
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `name` | string | 是 | 技能名称，1~64 字 |
| `description` | string | 是，可为 null | 技能描述，1~500 字 |
| `icon` | string | 是，可为 null | ≤2048；公开 HTTP(S) 图片地址或服务端白名单图标键（`document`/`setting`/`home`/`chart`/`folder`/`tag`/`chat`/`link`/`picture`/`music`/`mail`/`user`/`lock`/`menu`/`key`/`github`） |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |

请求参数样例：

```json
{"name":"Java","description":"后端开发","icon":null,"sortOrder":0,"status":1}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.15.6 查询后台简历技能](#api-104) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/cv/skills/41`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"skillId":"41","name":"Java","description":"后端开发","icon":null,"sortOrder":0,
    "status":1},
  "errors": []
}
```

#### 补充说明

- 后台全局资源，必须检查本次权限的ALL范围；目标不存在404。

<a id="api-107"></a>

### 1.15.9 修改简历技能

#### 基本信息

> 请求路径：`/api/v1/admin/cv/skills/{id}`
>
> 请求方式：`PUT`
>
> 接口描述：修改简历技能
>
> 访问权限：后台（`cv:skill:update`，ALL）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 技能 ID，十进制正整数字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `name` | string | 是 | 技能名称，1~64 字 |
| `description` | string | 是，可为 null | 技能描述，1~500 字 |
| `icon` | string | 是，可为 null | ≤2048；公开 HTTP(S) 图片地址或服务端白名单图标键（`document`/`setting`/`home`/`chart`/`folder`/`tag`/`chat`/`link`/`picture`/`music`/`mail`/`user`/`lock`/`menu`/`key`/`github`） |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |

请求参数样例：

`/api/v1/admin/cv/skills/41`

`If-Revision: "<revision-from-detail>"`

```json
{"name":"Java","description":"后端开发","icon":null,"sortOrder":0}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.15.6 查询后台简历技能](#api-104) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"skillId":"41","name":"Java","description":"后端开发","icon":null,"sortOrder":0,
    "status":1},
  "errors": []
}
```

#### 补充说明

- 完整替换。图标使用白名单键或公开 HTTP(S) 图片地址，不接受任意SVG/HTML。

- 本接口只修改资料，保留当前 status。状态统一使用[批量切换技能状态](#batch-cv-skills-status)，单个目标也提交一项 items。创建时仍可指定初始状态。

<a id="admin-group-16"></a>

## 1.16 背景音乐

<a id="api-121"></a>

### 1.16.1 分页查询后台音乐

#### 基本信息

> 请求路径：`/api/v1/admin/music`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台音乐
>
> 访问权限：后台（`blog:music:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `keyword` | string | 否 | 标题或作者字面包含，1~100 字 |
| `status` | 整数 | 否 | 0 隐藏、1 展示，省略时返回全部状态 |

请求参数样例：`/api/v1/admin/music?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `musicId` | string | 是 | 音乐ID |
| `title` | string | 是 | 曲目标题，1~200 字 |
| `artist` | string | 是 | 作者或歌手，1~200 字，可为 null |
| `album` | string | 是 | 专辑，1~200 字，可为 null |
| `durationSeconds` | 整数 | 是 | 0~4294967295秒，未知为 null |
| `coverUrl` | string | 是 | 外部HTTP(S)封面或规范音乐文件路径，可为 null |
| `audioUrl` | string | 是 | 外部HTTP(S)音频或规范音乐文件路径；外链保存不触发下载 |
| `audioFileId` | string | 是 | 站内音频 ID，外链为 null |
| `overrideFields` | string[] | 是 | 按[覆盖规则](#music-overrides)中的顺序返回人工覆盖项 |
| `lyricUrl` | string | 是 | 外部HTTP(S)歌词或规范音乐文件路径；无歌词时为 null |
| `lyricType` | string | 是 | lrc/json/txt；必须与lyricUrl同时为空或同时非空，可为 null |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"musicId":"51","title":"秋日","artist":"林间","album":"现场版","durationSeconds":180,
    "coverUrl":null,"audioUrl":"/api/v1/blog/music/files/601/content","audioFileId":"601",
    "lyricUrl":"/api/v1/blog/music/files/602/content","lyricType":"lrc","overrideFields":["ALBUM","COVER"],
    "sortOrder":0,"status":1,"createTime":"2026-12-18T09:00:00.000Z","updateTime":"2026-12-18T09:00:00.000Z"}]},
  "errors": []
}
```

#### 补充说明

- 筛选条件取交集，按 sortOrder、musicId 升序。列表返回已保存的生效值，不返回逐项版本。
- 用 audioFileId 单独[查询音频缓存](#audio-metadata)。音乐查询权限不包含文件查询权限。

<a id="api-122"></a>

### 1.16.2 查询音乐详情

#### 基本信息

> 请求路径：`/api/v1/admin/music/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询音乐详情
>
> 访问权限：后台（`blog:music:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 音乐 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/music/51`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.16.1 分页查询后台音乐](#api-121) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"musicId":"51","title":"秋日","artist":"林间","album":"现场版","durationSeconds":180,
    "coverUrl":null,"audioUrl":"/api/v1/blog/music/files/601/content","audioFileId":"601",
    "lyricUrl":"/api/v1/blog/music/files/602/content","lyricType":"lrc","overrideFields":["ALBUM","COVER"],
    "sortOrder":0,"status":1,"createTime":"2026-12-18T09:00:00.000Z","updateTime":"2026-12-18T09:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 详情、写入和批量操作使用同一曲目版本。原摘要增加 `album`、`audioFileId` 和按固定顺序排列的 `overrideFields`，不含缓存、临时地址、创建和更新时间。即使显示内容相同，改变覆盖项也会改变版本。

<a id="api-123"></a>

### 1.16.3 创建音乐

#### 基本信息

> 请求路径：`/api/v1/admin/music`
>
> 请求方式：`POST`
>
> 接口描述：创建音乐
>
> 访问权限：后台（`blog:music:create`，ALL；引用本站音乐文件时另需 `blog:file:query` 及对应范围）
>
> 成功状态：`201 Created`
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：`application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `title` | string | 是 | 曲目标题，1~200 字 |
| `artist` | string | 是，可为 null | 作者或歌手，1~200 字 |
| `album` | string | 条件必填 | 传 overrideFields 时必须提供，1~200 字或 null |
| `overrideFields` | string[] | 否 | 完整的人工覆盖项，见[覆盖规则](#music-overrides) |
| `durationSeconds` | 整数 | 是，可为 null | 0~4294967295秒，未知为 null |
| `coverUrl` | string | 是，可为 null | 非 null 时 1~2048 字符；外部 HTTP(S) 封面或本站规范音乐文件路径（`/api/v1/blog/music/files/{fileId}/content`） |
| `audioUrl` | string | 是 | 1~2048 字符；外部 HTTP(S) 音频或本站规范音乐文件路径（`/api/v1/blog/music/files/{fileId}/content`）；外链保存不触发下载 |
| `lyricUrl` | string | 是，可为 null | 非 null 时 1~2048 字符；外部 HTTP(S) 歌词或本站规范音乐文件路径（`/api/v1/blog/music/files/{fileId}/content`）；无歌词时为 null |
| `lyricType` | string | 是，可为 null | lrc/json/txt；必须与lyricUrl同时为空或同时非空 |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |
| `status` | 整数 | 是 | 0 隐藏、1 展示 |

请求参数样例：

```json
{
  "title": "秋日",
  "artist": null,
  "album": "现场版",
  "durationSeconds": null,
  "coverUrl": null,
  "audioUrl": "/api/v1/blog/music/files/601/content",
  "lyricUrl": null,
  "lyricType": null,
  "sortOrder": 0,
  "status": 1,
  "overrideFields": ["ALBUM", "COVER"]
}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.16.1 分页查询后台音乐](#api-121) 的 `data.records[]`。

响应数据样例：

`Location: /api/v1/admin/music/51`

```json
{
  "code": "OK", "msg": "成功",
  "data": {"musicId":"51","title":"秋日","artist":"林间","album":"现场版","durationSeconds":180,
    "coverUrl":null,"audioUrl":"/api/v1/blog/music/files/601/content","audioFileId":"601",
    "lyricUrl":"/api/v1/blog/music/files/602/content","lyricType":"lrc","overrideFields":["ALBUM","COVER"],
    "sortOrder":0,"status":1,"createTime":"2026-12-18T09:00:00.000Z","updateTime":"2026-12-18T09:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- `lyricUrl` 与 `lyricType` 同时为空或同时非空；`durationSeconds` 可为 null。使用独立上传服务的外部资源时，运营者自行确保 URL 可公开播放，不接受本站私密附件路径。
- 引用本站音乐文件（`/api/v1/blog/music/files/{fileId}/content`）时（无论 `status` 为隐藏还是展示），须具备 `blog:file:query` 权限并检查 ALL/SELF 文件范围；封面须为图片、音频须为音频、歌词文件扩展名须与 `lyricType` 一致，同时校验存储对象可用。文件不存在、超出文件范围或类型不匹配返回 `400/VALIDATION_ERROR`，缺少文件查询权限返回 `403/FORBIDDEN`，存储不可用返回 `503/SERVICE_UNAVAILABLE`。

<a id="music-overrides"></a>

#### 覆盖规则

创建和修改均须提交原有八个资料字段，空值也要显式传 null。先校验字段格式和歌词配对，再按下表选择人工值或自动值。服务端归一本站等价地址后从 `audioUrl` 确定音频 ID，不接受客户端提交 `audioFileId`、解析结果或其他只读字段。

| 覆盖项 | 请求字段 | 人工值规则 |
| --- | --- | --- |
| TITLE | title | 始终必填，去首尾空白后 1~200 字，禁止清空 |
| ARTIST | artist | null 或 1~200 字 |
| ALBUM | album | null 或 1~200 字 |
| DURATION | durationSeconds | null 或整数 0~4294967295 |
| COVER | coverUrl | null 或图片 URL |
| LYRIC | lyricUrl、lyricType | 同为 null 或同时有值，类型限 lrc、json、txt |

- 传 `overrideFields` 时必须传 `album`。数组完整替换覆盖项，不接受 null、重复项、非字符串或表外值。选中项使用提交值，可空项传 null 表示主动清空。歌词地址和格式一起覆盖或清空。
- 未选中项忽略表单中的展示值，取锁定音频后读取的最新缓存，缺失时为 null。移除某项即可恢复该项默认值，传 `[]` 恢复全部默认值。更换音频按新来源重算。外链或无缓存时没有自动值。自动标题不可用时返回 `400/VALIDATION_ERROR`，须选中 TITLE 并填写标题。
- 省略 `overrideFields` 时按旧表单保存标题、歌手、时长、封面和歌词，含 null 在内均标为人工值。传入专辑也标为人工值。未传专辑时，创建置 null 且不标记，修改保留原专辑及其覆盖标记。
- 示例使用[音频缓存](#audio-metadata)中的默认值，将专辑改为“现场版”，清空封面，歌词仍使用文件 602。曲目和最终生效的 `MUSIC` 引用在同一事务保存，展示图片仍按原规则登记。缓存的 `AUDIO_METADATA` 引用单独维护。

<a id="api-124"></a>

### 1.16.4 修改音乐

#### 基本信息

> 请求路径：`/api/v1/admin/music/{id}`
>
> 请求方式：`PUT`
>
> 接口描述：修改音乐
>
> 访问权限：后台（`blog:music:update`，ALL；引用本站音乐文件时另需 `blog:file:query` 及对应范围）
>
> 版本校验：请求携带 `If-Revision`，响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数 + `application/json`

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 音乐 ID，十进制正整数字符串 |
| `If-Revision` | string | 是 | [Header] 原样携带详情 `X-Revision` |
| `title` | string | 是 | 曲目标题，1~200 字 |
| `artist` | string | 是，可为 null | 作者或歌手，1~200 字 |
| `album` | string | 条件必填 | 传 overrideFields 时必须提供，1~200 字或 null |
| `overrideFields` | string[] | 否 | 完整的人工覆盖项，见[覆盖规则](#music-overrides) |
| `durationSeconds` | 整数 | 是，可为 null | 0~4294967295秒，未知为 null |
| `coverUrl` | string | 是，可为 null | 非 null 时 1~2048 字符；外部 HTTP(S) 封面或本站规范音乐文件路径（`/api/v1/blog/music/files/{fileId}/content`） |
| `audioUrl` | string | 是 | 1~2048 字符；外部 HTTP(S) 音频或本站规范音乐文件路径（`/api/v1/blog/music/files/{fileId}/content`）；外链保存不触发下载 |
| `lyricUrl` | string | 是，可为 null | 非 null 时 1~2048 字符；外部 HTTP(S) 歌词或本站规范音乐文件路径（`/api/v1/blog/music/files/{fileId}/content`）；无歌词时为 null |
| `lyricType` | string | 是，可为 null | lrc/json/txt；必须与lyricUrl同时为空或同时非空 |
| `sortOrder` | 整数 | 是 | 越小越靠前（32 位整数） |

请求参数样例：

`/api/v1/admin/music/51`

`If-Revision: "<revision-from-detail>"`

```json
{
  "title": "秋日",
  "artist": null,
  "album": "现场版",
  "durationSeconds": null,
  "coverUrl": null,
  "audioUrl": "/api/v1/blog/music/files/601/content",
  "lyricUrl": null,
  "lyricType": null,
  "sortOrder": 0,
  "overrideFields": ["ALBUM", "COVER"]
}
```

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.16.1 分页查询后台音乐](#api-121) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"musicId":"51","title":"秋日","artist":"林间","album":"现场版","durationSeconds":180,
    "coverUrl":null,"audioUrl":"/api/v1/blog/music/files/601/content","audioFileId":"601",
    "lyricUrl":"/api/v1/blog/music/files/602/content","lyricType":"lrc","overrideFields":["ALBUM","COVER"],
    "sortOrder":0,"status":1,"createTime":"2026-12-18T09:00:00.000Z","updateTime":"2026-12-18T09:00:00.000Z"},
  "errors": []
}
```

#### 补充说明

- 完整替换资料，[覆盖、清空及恢复默认值](#music-overrides)与创建相同。曲目版本不锁定预览时的缓存。引用本站音乐文件时（即使曲目处于隐藏状态）同样执行 `blog:file:query` 权限/范围、文件类型与存储可用性校验，规则同[创建音乐](#api-123)。

- 本接口只修改资料，保留当前 status。状态统一使用[批量切换音乐状态](#batch-music-status)，单个目标也提交一项 items。创建时仍可指定初始状态。

<a id="admin-group-17"></a>

## 1.17 邮件订阅管理

<a id="api-131"></a>

### 1.17.1 分页查询后台邮件订阅

#### 基本信息

> 请求路径：`/api/v1/admin/rss-subscriptions`
>
> 请求方式：`GET`
>
> 接口描述：分页查询后台邮件订阅
>
> 访问权限：后台（`blog:rss:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `email` | string | 否 | 邮箱字面包含，1~254 字 |
| `userId` | string | 否 | 所属用户 |
| `status` | 整数 | 否 | 0 待验证、1 已订阅、2 已退订 |

请求参数样例：`/api/v1/admin/rss-subscriptions?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `userId` | string | 是 | 所属本站用户 |
| `subscriptionId` | string | 是 | 订阅ID |
| `email` | string | 是 | 订阅邮箱，≤254；服务端去除首尾空白并转小写 |
| `status` | 整数 | 是 | 0 待验证、1 已订阅、2 已退订 |
| `verifiedAt` | string | 是 | 当前邮箱验证成功时间（UTC 时间），可为 null |
| `subscribeTime` | string | 是 | 最近激活时间（UTC 时间），可为 null |
| `unsubscribeTime` | string | 是 | 最近退订时间（UTC 时间），可为 null |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"userId":"12",
    "subscriptionId":"401","email":"leaf@example.test","status":0,"verifiedAt":null,
    "subscribeTime":null}]},
  "errors": []
}
```

#### 补充说明

- 需要ALL；createTime DESC,subscriptionId DESC。无未分页的全量邮箱导出接口。

<a id="api-132"></a>

### 1.17.2 查询邮件订阅详情

#### 基本信息

> 请求路径：`/api/v1/admin/rss-subscriptions/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询邮件订阅详情
>
> 访问权限：后台（`blog:rss:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 订阅 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/rss-subscriptions/401`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.17.1 分页查询后台邮件订阅](#api-131) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"userId":"12","subscriptionId":"401","email":"leaf@example.test","status":0,
    "verifiedAt":null,"subscribeTime":null},
  "errors": []
}
```

<a id="admin-group-18"></a>

## 1.18 访客管理

<a id="api-138"></a>

### 1.18.1 分页查询访客

#### 基本信息

> 请求路径：`/api/v1/admin/visitors`
>
> 请求方式：`GET`
>
> 接口描述：分页查询访客
>
> 访问权限：后台（`blog:visitor:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `country` | string | 否 | 精确匹配，1~64 字 |
| `province` | string | 否 | 精确匹配，1~64 字 |
| `city` | string | 否 | 精确匹配，1~64 字 |
| `isBlocked` | 整数 | 否 | 可选0/1，按当前时刻是否处于生效中的封禁筛选 |

请求参数样例：`/api/v1/admin/visitors?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `visitorId` | string | 是 | 统计访客ID，不是登录身份 |
| `fingerprint` | string | 是 | ASCII统计标识，不可作为鉴权凭据 |
| `totalViews` | string | 是 | 当前保留的关联浏览明细条数，所有站点合计，无明细为"0"；清理明细后减少，不参与 X-Revision |
| `ipAddress` | string | 是 | 最近IP，仅后台可见，可为 null |
| `userAgent` | string | 是 | ≤1024，最近User-Agent，可为 null |
| `country` | string | 是 | 国家，可为 null |
| `province` | string | 是 | 省份，可为 null |
| `city` | string | 是 | 城市，可为 null |
| `isBlocked` | 整数 | 是 | 0 正常、1 已封禁。限时封禁还要检查 `blockedUntil` |
| `blockedUntil` | string | 是 | 封禁结束，已封禁且为 null 时表示永久（UTC 时间） |
| `blockedIpAddress` | string | 是 | 此记录固定的封禁 IP；null 时没有 IP 封禁 |
| `firstVisitTime` | string | 是 | 首次访问时间（UTC 时间） |
| `lastVisitTime` | string | 是 | 最近访问时间（UTC 时间） |
| `createTime` | string | 是 | 创建时间，UTC |
| `updateTime` | string | 是 | 最后更新时间，UTC |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"visitorId":"501",
    "fingerprint":"d681988a-cbd0-4ef6-bdec-f84bfa234e16","ipAddress":"192.0.2.1",
    "userAgent":null,"country":"中国","province":"湖南省","city":"长沙市","totalViews":"24",
    "isBlocked":0,"blockedUntil":null,"blockedIpAddress":null,"firstVisitTime":"2026-10-28T00:22:00.000Z",
    "lastVisitTime":"2026-11-01T12:53:00.000Z"}]},
  "errors": []
}
```

#### 补充说明

- lastVisitTime DESC,visitorId DESC。仅后台返回统计标识、IP与UA，不公开原始访客清单。
- `totalViews` 为该访客在所有站点当前保留的浏览明细条数，以十进制字符串返回，无明细为 `"0"`；删除明细后减少，不是独立维护的历史累计值。
- 列表按 IP、国家、省份、城市、浏览次数、状态、首次访问、最近访问和封禁到期展示，保留详情与管理操作；限时封禁到期后按正常状态返回（`isBlocked=0`、`blockedUntil=null`、`blockedIpAddress=null`），访客再次访问时同步清理数据库中的过期封禁字段。

<a id="api-139"></a>

### 1.18.2 查询访客详情

#### 基本信息

> 请求路径：`/api/v1/admin/visitors/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询访客详情
>
> 访问权限：后台（`blog:visitor:query`，ALL）
>
> 版本校验：响应返回 `X-Revision`

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 访客 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/visitors/501`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段同 [1.18.1 分页查询访客](#api-138) 的 `data.records[]`。

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"visitorId":"501","fingerprint":"d681988a-cbd0-4ef6-bdec-f84bfa234e16","ipAddress":"192.0.2.1",
    "userAgent":null,"country":"中国","province":"湖南省","city":"长沙市","totalViews":"24",
    "isBlocked":0,"blockedUntil":null,"blockedIpAddress":null,"firstVisitTime":"2026-10-28T00:22:00.000Z",
    "lastVisitTime":"2026-11-01T12:53:00.000Z"},
  "errors": []
}
```

#### 补充说明

- X-Revision 覆盖封禁标记、到期时间和封禁目标。未保存封禁 IP 时，最近访问 IP 变化会使版本过期；浏览次数、访问时间及 UA 不参与版本。

<a id="admin-group-19"></a>

## 1.19 浏览记录管理

<a id="api-143"></a>

### 1.19.1 分页查询浏览记录

#### 基本信息

> 请求路径：`/api/v1/admin/page-views`
>
> 请求方式：`GET`
>
> 接口描述：分页查询浏览记录
>
> 访问权限：后台（`blog:view:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `visitorId` | string | 否 | 统计访客筛选 |
| `userId` | string | 否 | 采集时登录用户筛选 |
| `articleId` | string | 否 | 文章筛选 |
| `siteCode` | string | 否 | home/blog/cv |
| `pagePath` | string | 否 | 规范路径精确匹配，1~2048 字 |
| `referer` | string | 否 | 脱敏来源字面包含，1~2048 字 |
| `begin` | string | 否 | viewTime含下界（UTC 时间） |
| `end` | string | 否 | viewTime不含上界（UTC 时间） |

请求参数样例：`/api/v1/admin/page-views?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `viewId` | string | 是 | 浏览记录ID |
| `visitorId` | string | 是 | 统计访客，清理后可空，可为 null |
| `userId` | string | 是 | 采集时服务端确认的本站用户，匿名或清理后为空，可为 null |
| `articleId` | string | 是 | 通过公开文章与规范路径核验的文章ID，可为 null |
| `siteCode` | string | 是 | home/blog/cv |
| `pagePath` | string | 是 | 不含敏感查询参数的规范路径，1~2048 字 |
| `pageTitle` | string | 是 | 页面标题，1~200 字，可为 null |
| `referer` | string | 是 | 已脱敏的来源URL，HTTP(S) 链接，可为 null |
| `ipAddress` | string | 是 | 仅后台可见，可为 null |
| `userAgent` | string | 是 | ≤1024，可为 null |
| `viewTime` | string | 是 | 采集时间（UTC 时间） |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"viewId":"601",
    "visitorId":"501","userId":null,"articleId":null,"siteCode":"home","pagePath":"/"}]},
  "errors": []
}
```

#### 补充说明

- 筛选AND组合，begin<end；viewTime DESC,viewId DESC，不输出任何认证凭据。
- 管理列表按页面标题、页面路径、访客 IP、来源和浏览时间展示；详情继续使用当前行的完整 PageView 数据，保留站点、记录/访客/用户/文章 ID 与 User-Agent，无需新增详情接口。

<a id="admin-group-20"></a>

## 1.20 统计报表

<a id="api-146"></a>

### 1.20.1 查询后台统计总览

#### 基本信息

> 请求路径：`/api/v1/admin/statistics/overview`
>
> 请求方式：`GET`
>
> 接口描述：查询后台统计总览
>
> 访问权限：后台（`blog:statistics:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `begin` | string | 否 | 可选；与end同时出现；UTC日期含下界（YYYY-MM-DD） |
| `end` | string | 否 | 可选；UTC日期含当日，最多10年（end须早于begin加10年），end不得早于begin（YYYY-MM-DD） |
| `siteCode` | string | 否 | 可选home/blog/cv，缺失统计全部站点 |

请求参数样例：`/api/v1/admin/statistics/overview`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `pageViewCount` | string | 是 | 筛选日期内保留浏览明细条数 |
| `visitorCount` | string | 是 | 筛选日期内不同非NULL visitorId；不按IP或账号去重 |
| `newVisitorCount` | string | 是 | firstVisitTime在日期区间且符合站点访问条件的访客数 |
| `articleCount` | string | 是 | 当前未回收文章数，不受访问日期筛选 |
| `publishedArticleCount` | string | 是 | 当前公开发布的文章数 |
| `commentCount` | string | 是 | 当前评论数，含待审/驳回 |
| `messageCount` | string | 是 | 当前留言数，含私密/待审/驳回 |
| `pendingCommentCount` | string | 是 | 当前status=0的评论数 |
| `pendingMessageCount` | string | 是 | 当前status=0的留言数 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"pageViewCount":"120","visitorCount":"35","newVisitorCount":"4","articleCount":"15",
    "publishedArticleCount":"12","commentCount":"18"},
  "errors": []
}
```

#### 补充说明

- begin/end均不传时为UTC今天；日期条件只影响访问类指标，内容与待审核计数始终是当前快照，不将二者混称同一时段新增。

<a id="api-147"></a>

### 1.20.2 查询浏览趋势

#### 基本信息

> 请求路径：`/api/v1/admin/statistics/page-views`
>
> 请求方式：`GET`
>
> 接口描述：查询浏览趋势
>
> 访问权限：后台（`blog:statistics:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `begin` | string | 否 | 可选；与end同时出现；UTC日期含下界（YYYY-MM-DD） |
| `end` | string | 否 | 可选；UTC日期含当日，最多10年（end须早于begin加10年），end不得早于begin（YYYY-MM-DD） |
| `siteCode` | string | 否 | 可选home/blog/cv，缺失统计全部站点 |

请求参数样例：`/api/v1/admin/statistics/page-views`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `date` | string | 是 | UTC统计周期起始日，缺失周期补零（YYYY-MM-DD） |
| `granularity` | string | 是 | day/month/year；区间最多367天按日，超过367天且不足3年按月，3年至10年按年；首尾周期仅含所选日期 |
| `pageViewCount` | string | 是 | 该周期浏览明细条数 |
| `visitorCount` | string | 是 | 该周期不同非NULL visitorId数 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"date":"2026-10-30","pageViewCount":"8","visitorCount":"5"}],
  "errors": []
}
```

#### 补充说明

- 按 UTC 统计周期起始日升序返回（日/月/年按对应周期递增），缺失周期补零，无数据为字符串 `"0"`。`begin`/`end` 默认 UTC 今天；站点筛选不改变周期边界。

<a id="api-148"></a>

### 1.20.3 查询新访客趋势

#### 基本信息

> 请求路径：`/api/v1/admin/statistics/visitors`
>
> 请求方式：`GET`
>
> 接口描述：查询新访客趋势
>
> 访问权限：后台（`blog:statistics:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `begin` | string | 否 | 可选；与end同时出现；UTC日期含下界（YYYY-MM-DD） |
| `end` | string | 否 | 可选；UTC日期含当日，最多10年（end须早于begin加10年），end不得早于begin（YYYY-MM-DD） |
| `siteCode` | string | 否 | 可选home/blog/cv，缺失统计全部站点 |

请求参数样例：`/api/v1/admin/statistics/visitors`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `date` | string | 是 | UTC统计周期起始日（YYYY-MM-DD） |
| `granularity` | string | 是 | day/month/year；最多 367 天按日，超过 367 天且不足 3 年按月，3~10 年按年 |
| `newVisitorCount` | string | 是 | 该周期首次访问的访客数 |
| `cumulativeNewVisitorCount` | string | 是 | 仅所选区间内从begin累计的新访客数；不是全历史总量 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"date":"2026-10-30","newVisitorCount":"2","cumulativeNewVisitorCount":"2"}],
  "errors": []
}
```

#### 补充说明

- 访客首次访问按blog_visitor.first_visit_time统计，siteCode筛选要求该访客区间内确实访问该站。
- cumulativeNewVisitorCount从本区间begin开始累加，不伪装为历史累计UV。

<a id="api-149"></a>

### 1.20.4 查询访客省份分布

#### 基本信息

> 请求路径：`/api/v1/admin/statistics/provinces`
>
> 请求方式：`GET`
>
> 接口描述：查询访客省份分布
>
> 访问权限：后台（`blog:statistics:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `begin` | string | 否 | 可选；与end同时出现；UTC日期含下界（YYYY-MM-DD） |
| `end` | string | 否 | 可选；UTC日期含当日，最多10年（end须早于begin加10年），end不得早于begin（YYYY-MM-DD） |
| `siteCode` | string | 否 | 可选home/blog/cv，缺失统计全部站点 |

请求参数样例：`/api/v1/admin/statistics/provinces`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `province` | string | 是 | 最新访客省份；null表示未知 |
| `visitorCount` | string | 是 | 区间内访问的不同非NULL visitorId数 |

响应数据样例：

```json
{"code":"OK","msg":"成功","data":[{"province":null,"visitorCount":"3"}],"errors":[]}
```

#### 补充说明

- 以区间内出现过的visitorId去重，按访客当前province分组，未知为 null，不按每条PV重复计访客。
- visitorCount DESC,province ASC；不是地理位置历史快照。

<a id="api-150"></a>

### 1.20.5 查询文章访问排行

#### 基本信息

> 请求路径：`/api/v1/admin/statistics/articles`
>
> 请求方式：`GET`
>
> 接口描述：查询文章访问排行
>
> 访问权限：后台（`blog:statistics:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `begin` | string | 否 | 可选；与end同时出现；UTC日期含下界（YYYY-MM-DD） |
| `end` | string | 否 | 可选；UTC日期含当日，最多10年（end须早于begin加10年），end不得早于begin（YYYY-MM-DD） |
| `limit` | 整数 | 否 | 默认10，1~100 |

请求参数样例：`/api/v1/admin/statistics/articles`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `articleId` | string | 是 | 未回收文章ID |
| `title` | string | 是 | 当前标题 |
| `slug` | string | 是 | 当前slug |
| `pageViewCount` | string | 是 | 日期范围内文章浏览明细数，不是view_count累计值 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"articleId":"101","title":"第一片落叶","slug":"first-leaf","pageViewCount":"10"}],
  "errors": []
}
```

#### 补充说明

- 只统计blog站点且articleId非NULL的明细，排除已回收文章；允许含当前草稿/私密文章的历史访问记录，仅后台可见。
- pageViewCount DESC,articleId DESC。该排行表示区间浏览明细，区别于[博客端累计热度榜](API_BLOG.md#api-87)。

<a id="admin-statistics-referers"></a>

### 1.20.6 查询访问来源排行

#### 基本信息

> 请求路径：`/api/v1/admin/statistics/referers`
>
> 请求方式：`GET`
>
> 接口描述：按来源域名查询访问排行
>
> 访问权限：后台（`blog:statistics:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `begin` | string | 否 | 可选；与end同时出现；UTC日期含下界（YYYY-MM-DD） |
| `end` | string | 否 | 可选；UTC日期含当日，最多10年（end须早于begin加10年），end不得早于begin（YYYY-MM-DD） |
| `siteCode` | string | 否 | 可选：`home` / `blog` / `cv` |
| `limit` | 整数 | 否 | 默认10，1~100 |

请求参数样例：`/api/v1/admin/statistics/referers?limit=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `source` | string | 是 | 来源域名 |
| `pageViewCount` | string | 是 | 浏览次数 |
| `visitorCount` | string | 是 | 不同访客数 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": [{"source":"driftingleaves.xyz","pageViewCount":"12","visitorCount":"8"}],
  "errors": []
}
```

#### 补充说明

- 按来源域名聚合统计指定时间段与站点范围内的浏览量与独立访客数，无来源记录归入 `source=""`（前端展示为「直接访问」）；按 `pageViewCount DESC, source ASC` 排序。

<a id="admin-group-21"></a>

## 1.21 操作日志

<a id="api-151"></a>

### 1.21.1 分页查询操作日志

#### 基本信息

> 请求路径：`/api/v1/admin/operation-logs`
>
> 请求方式：`GET`
>
> 接口描述：分页查询操作日志
>
> 访问权限：后台（`sys:log:query`，ALL）

#### 请求参数

参数格式：queryString

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `page` | 整数 | 否 | 默认1，1~100000 |
| `pageSize` | 整数 | 否 | 默认10，1~100 |
| `userId` | string | 否 | 操作人筛选 |
| `operationType` | string | 否 | 精确匹配，须满足 `[A-Za-z0-9:_-]{1,32}` |
| `operationTarget` | string | 否 | 精确匹配，须满足 `[A-Za-z0-9:_-]{1,100}` |
| `targetId` | string | 否 | 目标资源 |
| `result` | 整数 | 否 | 0 失败、1 成功 |
| `begin` | string | 否 | operationTime含下界（UTC 时间） |
| `end` | string | 否 | operationTime不含上界（UTC 时间） |

请求参数样例：`/api/v1/admin/operation-logs?page=1&pageSize=10`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 和分页 `Page<T>` 见[通用响应与分页](API.md#pagination)。`data.records[]` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `logId` | string | 是 | 操作日志ID |
| `userId` | string | 是 | 操作人；物理清理后为空，可为 null |
| `operationType` | string | 是 | ≤32，ASCII操作类型 |
| `operationTarget` | string | 是 | ≤100，ASCII模块或资源 |
| `targetId` | string | 是 | 目标数字ID，其他情况为空，可为 null |
| `permissionCode` | string | 是 | 本次检查的权限码快照，可为 null |
| `result` | 整数 | 是 | 0 失败、1 成功 |
| `errorMessage` | string | 是 | ≤500，脱敏错误摘要，可为 null |
| `ipAddress` | string | 是 | 操作IP，可为 null |
| `operationTime` | string | 是 | 操作时间（UTC 时间） |
| `selectedCount` | string | 是 | 共用批量接口时选中的目标数，其他情况为空，可为 null |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"page":1,"pageSize":10,"total":"1","totalPages":"1","records":[{"logId":"701",
    "userId":"12","operationType":"update","operationTarget":"home:profile","targetId":"1",
    "permissionCode":"site:ownerProfile:update"}]},
  "errors": []
}
```

#### 补充说明

- 筛选条件以 AND 组合，且 `begin < end`。按 `operationTime DESC, logId DESC` 排序。
- `operationType` 返回保存的 ASCII 类型码，并用于精确筛选。共用批量接口的操作在选中一条时记录单条类型，选中多条时记录 `batch-*`。
- 列表和详情从[操作类型字典](#operation-log-types)获取中文名称，未知类型原样展示。
- 列表不展开 `operationData`，详情向具有 `sys:log:query` 及 ALL 范围的管理员展示已记录的完整业务字段。

<a id="api-152"></a>

### 1.21.2 查询操作日志详情

#### 基本信息

> 请求路径：`/api/v1/admin/operation-logs/{id}`
>
> 请求方式：`GET`
>
> 接口描述：查询操作日志详情
>
> 访问权限：后台（`sys:log:query`，ALL）

#### 请求参数

参数格式：路径参数

参数说明：

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | [Path] 操作日志 ID，十进制正整数字符串 |

请求参数样例：`/api/v1/admin/operation-logs/701`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 字段如下。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `logId` | string | 是 | 操作日志ID |
| `userId` | string | 是 | 操作人；物理清理后为空，可为 null |
| `operationType` | string | 是 | ≤32，ASCII操作类型 |
| `operationTarget` | string | 是 | ≤100，ASCII模块或资源 |
| `targetId` | string | 是 | 目标数字ID，其他情况为空，可为 null |
| `permissionCode` | string | 是 | 本次检查的权限码快照，可为 null |
| `result` | 整数 | 是 | 0 失败、1 成功 |
| `errorMessage` | string | 是 | ≤500，脱敏错误摘要，可为 null |
| `ipAddress` | string | 是 | 操作IP，可为 null |
| `operationTime` | string | 是 | 操作时间（UTC 时间） |
| `operationData` | object | 是 | 按业务方法参数名组织的操作数据，业务字段保留完整原值，不掩码或截断；历史未记录时为 null。密码和登录票据不记录，文件上传仅记录文件名、类型和字节数，不含文件二进制 |

响应数据样例：

```json
{
  "code": "OK", "msg": "成功",
  "data": {"logId":"701","userId":"12","operationType":"update","operationTarget":"home:profile",
    "targetId":"1","permissionCode":"site:ownerProfile:update"},
  "errors": []
}
```

#### 补充说明

- 日志不可编辑，无X-Revision；不返回原始HTTP请求体、异常堆栈、SQL或任何凭据。

<a id="operation-log-types"></a>

### 1.21.3 查询操作类型字典

#### 基本信息

> 请求路径：`/api/v1/admin/operation-logs/types`
>
> 请求方式：`GET`
>
> 接口描述：查询操作类型字典
>
> 访问权限：后台（`sys:log:query`，ALL）

#### 请求参数

参数格式：无

参数说明：无

请求参数样例：`/api/v1/admin/operation-logs/types`

#### 响应数据

参数格式：`application/json`

外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。`data` 为操作类型数组。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `code` | string | 是 | 唯一 ASCII 类型码，用作 `operationType` 筛选值 |
| `label` | string | 是 | 中文显示名称 |
| `tone` | string | 是 | 兼容原有客户端的标签样式，取值为 `success`、`primary`、`warning`、`danger`、`info` |

响应数据样例：

```json
{"code":"OK","msg":"成功","data":[{"code":"sort-order","label":"调整排序","tone":"primary"}],"errors":[]}
```

#### 补充说明

- 字典包含当前后端可能记录的全部单条及批量类型，供列表、详情和筛选使用。Web 管理端和安卓端按 `code` 设置浅色、深色标签，批量类型采用同色系实底。未知类型以中性色显示原始类型码。
- 携带查询参数或请求体返回 `400/VALIDATION_ERROR`，会话无效返回 `401/UNAUTHENTICATED`，权限或范围不足返回 `403/FORBIDDEN`。

<a id="admin-batch"></a>

## 1.22 后台统一操作（单条与批量）

本节 38 个入口均支持单条和批量操作。一次只提交同类目标，选一项即为单条操作。

### 公共请求与结果

请求使用 `application/json`，响应使用 `Cache-Control: no-store`。

仅接受请求体中明确选择的目标，不接受 Query、通用 action、筛选条件或全选所有查询结果。

删除使用 POST。

请求体只接受各接口列出的字段，列出的字段都必须提交。嵌套对象也不允许多传字段。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `ids` | string[] | 无版本操作必填 | 选中的 ID，用于评论或留言分支删除、文件、浏览记录和日志清理 |
| `items` | object[] | 有版本操作必填 | 每个目标各带一个版本，不与 `ids` 同传 |
| `\|- id` | string | 是 | 目标 ID |
| `\|- revision` | string | 是 | 目标详情返回的 `X-Revision`，保留双引号 |
| `status` | 整数 | 状态操作必填 | 所有选中目标使用同一状态，取值见各接口 |
| `blockedUntil` | string | 封禁时必填 | 传 null 表示永久封禁，否则传晚于服务端校验时刻的 UTC 时间 |

数组长度为 1~100，ID 必须为合法十进制字符串，不能为 null 或重复；非法 ID、空数组、超过 100 项或重复 ID 返回 `400/VALIDATION_ERROR`，不自动去重或截断。

该上限只限制显式选中的目标数，不截断分支删除的后代。

`items[].revision` 原样使用各自单条详情 GET 的 X-Revision，包含引号；格式为双引号包裹的 64 位小写十六进制摘要，不接受 `*`。列表没有逐条版本，提交前须读取详情并保留用户确认时的版本。请求不发送 If-Revision；发送该头返回 400，不能以单一版本替代逐条版本。无版本操作不接受 revision 字段。权限和范围通过后，缺失或 null 的逐条版本返回 428，格式错误返回 400，过期返回 412。

除文件批量删除外，任何一项失败，整批都不生效。

服务端先检查所有目标的权限、数据范围、存在性、版本和业务状态。任一项失败时，数据和成功审计都不保存，只返回一个错误结果。

一个目标越出 SELF 范围或不存在均为 404，不披露具体越权目标。

字段错误路径可使用 `items[0].id`、`ids[1]`；权限、版本和状态错误不返回目标详情。

审计、会话撤销和邮件发送规则见[开发约定](API_CONTRACT.md#batch-contract)。

成功时返回 HTTP 200，外层 `Result<T>` 见[通用响应与分页](API.md#pagination)。除文件删除逐项返回结果外，删除或移入回收站后 `data` 固定为 `null`。其余操作返回 `data.items`，顺序与请求一致，每个目标对应一项。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `items` | object[] | 是 | 只返回 ID 和版本，正文、邮箱、私密留言及用户资料另查详情 |
| `\|- id` | string | 是 | 目标 ID |
| `\|- revision` | string | 是 | 写入后的版本，内容不变时可保持原版本 |

**批量审核示例**（评论和留言通用）。`status=1` 表示通过，`status=2` 表示驳回。摘要仅演示 JSON 转义。

```json
{"items":[{"id":"301","revision":"\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\""},
  {"id":"302","revision":"\"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\""}],
  "status":1}
```

```json
{
  "code": "OK", "msg": "成功",
  "data": {"items":[{"id":"301","revision":"\"cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc\""},
    {"id":"302","revision":"\"dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd\""}]},
  "errors": []
}
```

**无版本删除**使用 `{"ids":["401","402"]}`。同时选择父子节点时，按分支并集清理。

**永久封禁**须显式传 `blockedUntil: null`。

```json
{"items":[{"id":"501","revision":"\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\""}],
  "blockedUntil":null}
```

普通整批错误示例：HTTP 412，全部数据库写入回滚，不自动获取新版本重试：

```json
{"code":"REVISION_CONFLICT","msg":"资料已有更新，请刷新详情后再操作。","data":null,"errors":[]}
```

所有入口均沿用[错误码](API.md#errors)：未认证 401，无权限或缺少规定的 ALL 为 403，不存在/范围外 404，状态或引用冲突 409，旧版本 412，缺版本 428，请求超限 413，限流 429，依赖服务不可用 503；未预期异常 500。

权限检查不因目标已处于同状态而省略。

超时或响应丢失先重新查询确认；除存在待清理对象的文件删除可按原 ID 重试（见[批量删除文件](#batch-file-delete)）外，删除后重放返回 404，旧版本重放返回 412，不承诺通用幂等键。

<a id="api-44"></a>

<a id="batch-article-status"></a>

### 1.22.1 批量发布或下架文章

`PUT /api/v1/admin/articles/batch-status`

- 权限：`blog:article:publish`，逐篇检查 ALL/SELF；目标状态为发布且引用本站文章附件时，另需 `blog:file:query` 及对应文件范围
- 请求体：`items[]`（`id`、`revision`）和 `status`（status=1 发布、2 下架）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

回收站文章不得操作；草稿不能直接下架（返回 `409/STATE_CONFLICT`）。
仅在目标状态为发布（`status=1`）时按[业务规则](API_CONTRACT.md#model-12-4)逐篇检查正文可发布性、来源链接及附件可用性（引用本站附件还需 `blog:file:query` 权限与文件范围）；下架（`status=2`）不执行可发布性与附件检查。
首次发布各自写服务端发布时间，重发保留原首次时间；仅文章首次发布且当时可见性为公开（`visibility=1`）时在整批提交后触发订阅通知（首次私密发布已写入发布时间，后续再改公开或重发不触发通知）。

<a id="api-45"></a>

<a id="batch-article-recycle"></a>

### 1.22.2 批量将文章移入回收站

`POST /api/v1/admin/articles/batch-recycle`

- 权限：`blog:article:delete`，逐篇检查 ALL/SELF
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

移入回收站只改变回收时间，保留原状态、正文、标签关联、slug、评论、点赞和附件引用。
目标已在回收站时仍校验版本，通过后保留原回收时间。
任一目标失败，整批文章保留原状。
详见[文章开发约定](API_CONTRACT.md#model-12-4)。

<a id="api-46"></a>

<a id="batch-article-restore"></a>

### 1.22.3 批量恢复回收站文章

`POST /api/v1/admin/articles/batch-restore`

- 权限：`blog:article:restore`，逐篇检查 ALL/SELF
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

- 按[批量公共约定](#admin-batch)提交回收站详情中的版本。
- 全部目标必须在回收站，否则返回 `409/STATE_CONFLICT`，整批保留原状。
- 恢复统一设置 `status=2`、`deletedAt=null`，保留正文、标签关联、评论、点赞、附件引用和首次发布时间。
- 重新公开须主动发布。

<a id="api-159"></a>

<a id="batch-article-permanent"></a>

### 1.22.4 批量永久删除回收站文章

`POST /api/v1/admin/articles/batch-permanent-delete`

- 权限：同时具备 `blog:article:delete`、`blog:article:purge`；两项范围分别逐篇检查
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

- 按[批量公共约定](#admin-batch)提交回收站详情中的版本。
- 全部目标须先回收，任一目标处于正常状态或评论关系异常时返回 `409/STATE_CONFLICT`。
- 先从末层回复开始删除全部评论，清理正文、标签关联、点赞和附件引用，再删除文章。
- 分类、标签、文件元数据、文件对象、历史审计和浏览明细仍保留，浏览明细的 `articleId` 置空。
- 任一目标失败，整批数据库删除回滚。
- 成功后无法恢复，详见[永久删除开发约定](API_CONTRACT.md#permanent-delete-rules)。

<a id="api-52"></a>

<a id="batch-category-delete"></a>

### 1.22.5 批量删除分类

`POST /api/v1/admin/categories/batch-delete`

- 权限：`blog:category:delete`；全局字典
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

按[业务规则](API_CONTRACT.md#model-12-5)将所选分类下文章的 categoryId 置 null，不删除文章；关联变化使文章业务版本失效，编辑前需重新读取文章。

<a id="api-58"></a>

<a id="batch-tag-delete"></a>

### 1.22.6 批量删除标签

`POST /api/v1/admin/tags/batch-delete`

- 权限：`blog:tag:delete`；全局字典
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

按[业务规则](API_CONTRACT.md#model-12-5)清理相应文章标签关联，不删除文章或其他标签；关联集合变化使文章业务版本失效，编辑前需重新读取文章。

<a id="api-65"></a>

<a id="batch-comment-review"></a>

### 1.22.7 批量审核评论

`PUT /api/v1/admin/comments/batch-review`

- 权限：`blog:comment:review`；SELF 按每条评论所属文章的 authorId 检查（手机 Bearer 另需 `blog:comment:query`，查询与审核范围取交集，任一为 SELF 均限本人文章）
- 请求体：`items[]`（`id`、`revision`）和 `status`（status=1 通过、2 驳回）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

按[业务规则](API_CONTRACT.md#model-12-6)，只改显式选中的节点，不递归审核后代。
审核通过子节点不自动通过祖先，也不绕过公开父链条件；驳回父节点会隐藏整条分支，后代自身状态保持。

<a id="api-66"></a>

<a id="batch-comment-delete"></a>

### 1.22.8 批量删除评论分支

`POST /api/v1/admin/comments/batch-delete`

- 权限：`blog:comment:moderate`；SELF 按每个目标所属文章的 authorId 检查
- 请求体：`ids`。
- 响应：`data` 固定为 `null`。

- 不要求版本，按[业务规则](API_CONTRACT.md#model-12-6)物理清理目标及任意作者、任意审核状态的全部层级回复，不生成占位。
- 先核验所有显式 ID 存在且可访问，再求分支并集；父子同时选中不因先删父节点导致后续误报 404，重叠节点只清理一次。
- 未选中的祖先和兄弟保留。

<a id="api-117"></a>

<a id="batch-message-review"></a>

### 1.22.9 批量审核留言

`PUT /api/v1/admin/messages/batch-review`

- 权限：`blog:message:review`（ALL；手机 Bearer 须同时具备 `blog:message:query` 与 `blog:message:review` 的 ALL 范围）
- 请求体：`items[]`（`id`、`revision`）和 `status`（status=1 通过、2 驳回）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

- 按[业务规则](API_CONTRACT.md#model-12-10)的完整父链与私密性规则执行，只变更所选节点；记录不存在返回 `404/NOT_FOUND`。
- 通过校验基于整批拟提交的最终状态：被选中且本次通过的祖先可满足子节点条件，未选中的隐藏祖先仍导致整批 409，不由请求数组顺序决定结果。
- 实际从非通过变为通过的节点在整批提交后通知，不泄露悄悄话原文。

<a id="api-118"></a>

<a id="batch-message-delete"></a>

### 1.22.10 批量删除留言分支

`POST /api/v1/admin/messages/batch-delete`

- 权限：`blog:message:moderate`（ALL）
- 请求体：`ids`。
- 响应：`data` 固定为 `null`。

不要求版本，按[业务规则](API_CONTRACT.md#model-12-10)，物理清理目标与全部后代，含悄悄话、其他作者回复，并同步解除对应的本站文件引用关系（不直接删除文件对象）。
全部显式 ID 先校验，再对重叠分支求并集并按子到父清理；任一原始目标不存在整批 404。
关闭留言开关不阻止历史清理。

<a id="api-75"></a>

<a id="batch-link-delete"></a>

### 1.22.11 批量删除友链

`POST /api/v1/admin/links/batch-delete`

- 权限：`blog:link:delete`；全局资源，SELF 授权也可操作全部目标
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

- 可物理删除任一状态的友链。
- 若友链已绑定账号，[本人申请查询](API_BLOG.md#link-application-get)随即不再返回该申请。
- 申请名额释放，当日已用次数保留，申请人可在剩余额度内重新提交。
- 展示中的记录从公开列表移除，同步解除对应的本站文件引用关系（不直接删除文件对象），外部站点和图标资源不受影响。
- 任一目标已删除或版本不符时整批失败。当前后台单条删除按钮检查 `blog:link:delete`，多选删除按钮额外要求 `ALL`。

<a id="api-84"></a>

<a id="batch-file-delete"></a>

### 1.22.12 批量删除文件（逐项提交）

`POST /api/v1/admin/files/batch-delete`

- 权限：`blog:file:delete`，逐项检查上传者 ALL/SELF
- 请求体：`ids`。
- 响应：HTTP 200 仅表示批次处理完成，必须逐项检查 `data.results[]` 中的 `code`。

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| `id` | string | 是 | 文件 ID，结果与请求顺序一致，每个文件一项 |
| `httpStatus` | 整数 | 是 | 单个文件的 HTTP 状态码，成功为 200 |
| `code` | string | 是 | 成功为 OK，失败时返回对应错误码 |
| `msg` | string | 是 | 成功为“成功”，失败时返回脱敏提示 |

- 文件按请求顺序逐个删除，已删除的文件不会因后续失败而恢复。
- 请求结构和入口鉴权失败时使用普通错误 Result，尚未执行任何文件删除；开始处理后，按请求顺序逐项返回结果，不以首项错误掩盖后续状态。
- 已完成的成功项不回滚，单项业务/存储失败后继续检查其余项；身份或权限失效后不再写入，剩余项分别记相应 401/403，仍保留每个请求 ID 的结果。
- 逐项检查文件权限范围和站内引用。
- 任何状态的文章、音乐、音频缓存或站内展示内容仍引用时返回 409/RESOURCE_IN_USE，不存在或范围外返回 404。
- 元数据和审计提交后删除存储对象，清理失败返回 503，可按同一文件 id 重试。
- 重试时发现新引用也返回 409，解除引用后可再次重试。
- 不要求版本。
- 见[文件一致性约定](API_CONTRACT.md#file-consistency)。

```json
{"ids":["601","602"]}
```

```json
{
  "code": "OK", "msg": "成功",
  "data": {"results":[{"id":"601","httpStatus":200,"code":"OK","msg":"成功"},{"id":"602",
    "httpStatus":409,"code":"RESOURCE_IN_USE","msg":"此文件仍被站内内容使用，请先移除相关引用。"}]},
  "errors": []
}
```

请求超时或连接中断可能拿不到已完成项结果，先按原文件详情确认，不盲目重发全部 ID，也不能把重试时的 404 当成证明上次全部成功。

<a id="api-96"></a>

<a id="batch-social-delete"></a>

### 1.22.13 批量删除社交链接

`POST /api/v1/admin/home/social-links/batch-delete`

- 权限：`home:social:delete`（ALL）
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

按[业务规则](API_CONTRACT.md#model-12-9)，删除后各公开端不再显示这些链接，并同步解除对应的本站文件引用关系（不直接删除文件对象）；不修改站长资料，不删除外部图标。

<a id="api-102"></a>

<a id="batch-experience-delete"></a>

### 1.22.14 批量删除简历经历

`POST /api/v1/admin/cv/experiences/batch-delete`

- 权限：`cv:experience:delete`（ALL）
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

按[业务规则](API_CONTRACT.md#model-12-9)，允许混选教育、工作和项目类型，并同步解除对应的本站文件引用关系（不直接删除文件对象），不修改其他经历或站长资料。

<a id="api-108"></a>

<a id="batch-skill-delete"></a>

### 1.22.15 批量删除简历技能

`POST /api/v1/admin/cv/skills/batch-delete`

- 权限：`cv:skill:delete`（ALL）
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

按[业务规则](API_CONTRACT.md#model-12-9)，删除后不再展示这些技能，并同步解除对应的本站文件引用关系（不直接删除文件对象），不删除外部图标或改写其他技能排序。

<a id="api-125"></a>

<a id="batch-music-delete"></a>

### 1.22.16 批量删除音乐

`POST /api/v1/admin/music/batch-delete`

- 权限：`blog:music:delete`（ALL）
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

按[业务规则](API_CONTRACT.md#model-12-11)，只删除曲目和对应的 MUSIC 引用，保留音频缓存及其 AUDIO_METADATA 引用。删除后曲目从播放列表移除，不直接删除文件对象，也不下载或删除外部音频、歌词与封面。

<a id="api-133"></a>

<a id="batch-subscription-status"></a>

### 1.22.17 批量管理邮件订阅状态

`PUT /api/v1/admin/rss-subscriptions/batch-status`

- 权限：`blog:rss:update`（ALL）
- 请求体：`items[]`（`id`、`revision`）和 `status`（status=1 激活、2 退订）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

- 订阅邮箱验证与退订限制见[业务规则](API_CONTRACT.md#model-12-12)。
- 激活须逐条确认订阅邮箱与当前账号邮箱一致、订阅邮箱已验证、所属账号启用，不补写 verifiedAt、不替换邮箱或触发确认邮件；任一不满足则整批 409。
- 仅重新激活时开始新一轮投递，状态不变时不更新时间。
- 退订释放邮箱占用，换邮箱时同时清除旧验证。
- 操作失败后请重新查询订阅状态，已变更的投递轮次可能仍然生效。

<a id="api-134"></a>

<a id="batch-subscription-delete"></a>

### 1.22.18 批量删除邮件订阅

`POST /api/v1/admin/rss-subscriptions/batch-delete`

- 权限：`blog:rss:delete`（ALL）
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

按[业务规则](API_CONTRACT.md#model-12-12)，清理记录后旧确认/退订链接不能恢复该记录，不删除本站用户，也不把账号联系邮箱作为已验证订阅邮箱。

<a id="api-140"></a>

<a id="batch-visitor-block"></a>

### 1.22.19 批量封禁访客 IP

`PUT /api/v1/admin/visitors/batch-block`

- 权限：`blog:visitor:block`（ALL）
- 请求体：`items[]`（`id`、`revision`）和 `blockedUntil`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

- 仅当前封禁仍然生效时复用已保存的封禁 IP；首次封禁或原封禁已过期后重新封禁时，均重新选取该记录最近的可信客户端 IP。
- 无可用地址返回 `400/VALIDATION_ERROR`，整批回滚。
- 所选记录使用同一个 `blockedUntil`，明确传 `null` 表示永久。
- 该地址的公开站点 API 返回 `403/ACCESS_BLOCKED`，包括内容读取、评论及留言。
- 旧统计标识封禁维持原有采集限制，直到管理员解封或重新封禁。

<a id="api-141"></a>

<a id="batch-visitor-unblock"></a>

### 1.22.20 批量解除访客封禁

`PUT /api/v1/admin/visitors/batch-unblock`

- 权限：`blog:visitor:unblock`（ALL）
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

将所选记录的 `isBlocked` 设为 0，清空 `blockedUntil` 和 `blockedIpAddress`。同一 IP 若还有其他记录上的有效封禁，仍然受限。已解封同样校验版本。

<a id="api-142"></a>

<a id="batch-visitor-delete"></a>

### 1.22.21 批量删除访客统计记录

`POST /api/v1/admin/visitors/batch-delete`

- 权限：`blog:visitor:delete`（ALL）
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

- 按[业务规则](API_CONTRACT.md#model-12-13)，浏览明细保留且 visitorId 置 null，因此 PV 不变、基于非 null 访客的 UV 可能减少；不删除浏览记录、不减少文章累计阅读、不删除本站用户。
- 同一 fingerprint 后续采集可重新生成访客记录。
- 记录有生效的 IP 封禁时返回 `409/RESOURCE_IN_USE`，需先解封或等到期。

<a id="api-144"></a>

<a id="batch-page-view-delete"></a>

### 1.22.22 批量清理浏览记录

`POST /api/v1/admin/page-views/batch-delete`

- 权限：`blog:view:delete`（ALL）
- 请求体：`ids`。
- 响应：`data` 固定为 `null`。

不要求版本，按[业务规则](API_CONTRACT.md#model-12-13)删除所选明细；基于保留明细的 PV/UV 及报表随之重算，不反向扣减文章累计 viewCount，不删除访客。

<a id="api-153"></a>

<a id="batch-log-delete"></a>

### 1.22.23 批量清理操作日志

`POST /api/v1/admin/operation-logs/batch-delete`

- 权限：`sys:log:delete`（ALL）
- 请求体：`ids`。
- 响应：`data` 固定为 `null`。

不要求版本，按[业务规则](API_CONTRACT.md#model-12-14)的显式 ID 清理与审计要求；整批清理本身新增一条审计，与清理操作一起保存，不被本次目标集合删除，也不递归产生清理日志。
不存在按条件清空所有日志或公开创建/编辑日志入口。

<a id="api-25"></a>

<a id="batch-role-delete"></a>

### 1.22.24 批量删除角色

`POST /api/v1/admin/roles/batch-delete`

- 权限：`sys:role:delete`；全局资源
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

- 按[业务规则](API_CONTRACT.md#model-12-2)，任何内置 admin/author/member 角色均令整批 409。
- 清理用户角色、角色权限和角色菜单关联，撤销受影响用户会话，授权变更立即生效，不删除用户、权限字典或菜单；整批最终结果必须保留有效管理员。
- 撤销失败则数据库整批回滚，但已撤销的会话不恢复。

<a id="api-31"></a>

<a id="batch-permission-delete"></a>

### 1.22.25 批量删除权限字典项

`POST /api/v1/admin/permissions/batch-delete`

- 权限：`sys:permission:delete`；全局资源
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

- 按[业务规则](API_CONTRACT.md#model-12-2)，固定后端权限禁止删除（409/STATE_CONFLICT），被任意菜单引用时整批 409/RESOURCE_IN_USE；只清理角色权限关联，不自动删菜单或角色。
- 统一检查整批最终管理员能力，撤销所有受影响用户会话，授权变更立即生效；失败不留下部分字典删除。

<a id="api-36"></a>

<a id="batch-menu-delete"></a>

### 1.22.26 批量删除菜单叶子节点

`POST /api/v1/admin/menus/batch-delete`

- 权限：`sys:menu:delete`；全局资源
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

- 按[业务规则](API_CONTRACT.md#model-12-3)的叶子限制：按删除前的菜单树判断，任一目标有子节点即整批 409/RESOURCE_IN_USE；即使子节点也在本次集合中，仍须先另批删除子节点，不隐式递归删除目录。
- 只清理角色菜单关联，后续查询按最新授权和菜单结构计算，不删除权限或撤销接口权限。

<a id="batch-user-enable"></a>

### 1.22.27 批量启用用户

`PUT /api/v1/admin/users/batch-enable`

- 权限：`sys:user:update`；全局资源
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

只将所选用户 status 改为 1，不修改资料或角色，不恢复已撤销的会话。已启用用户仍须校验版本，状态无变化时保留版本。不接受 status 或其他附加字段。

<a id="batch-user-disable"></a>

### 1.22.28 批量禁用用户

`PUT /api/v1/admin/users/batch-disable`

- 权限：`sys:user:update`；全局资源
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。

- 只将所选用户 status 改为 0，不修改资料或角色；实际从启用转为禁用时撤销该账号全部本站会话。
- 同状态也须校验版本。
- 按整批最终状态保护最后有效管理员，违反返回 `409/LAST_ADMIN`，整批回滚。
- 允许选择操作者本人，须在主动撤销会话前完成全部校验及结果版本计算。

<a id="batch-user-delete"></a>

### 1.22.29 批量删除用户（支持单个用户）

`POST /api/v1/admin/users/batch-delete`

- 权限：`sys:user:delete`；全局资源
- 请求体：`items[]`（`id`、`revision`）。
- 响应：`data` 固定为 `null`。

- 物理删除用户；一个用户也提交只有一项的 items，不另设单条删除入口。
- 重新校验权限、存在性及每项版本后才能写入。
- 任一目标仍被文章（含回收站）、评论、上传文件或留言引用，返回 `409/RESOURCE_IN_USE`，整批保留；须先按各模块规则处理引用，不能以删除用户为由自动删除内容。
- 删除后的整批结果必须保留最后有效管理员，否则 `409/LAST_ADMIN`。
- 应用清理角色关联、OAuth 绑定、点赞、友链申请额度、邮件订阅及用户头像对应的本站文件引用关系（不直接删除文件对象）。
- 友链保留并清除申请人，浏览记录和操作日志保留并将 userId 置 null。
- 事务内完成关联清理、用户删除及最后有效管理员校验后，在事务提交前撤销所有目标用户的会话；撤销或成功审计失败则数据库整批回滚，已撤销会话不恢复。
- 审计记录所选 ID 和数量，不记录密码、Token、OAuth 身份。
- 删除后重新统计，文章点赞数按剩余点赞明细计算。

<a id="batch-category-status"></a>

### 1.22.30 批量切换分类状态（支持单个分类）

`PUT /api/v1/admin/categories/batch-status`

- 权限：`blog:category:update`；全局字典，SELF 也可操作全部分类
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数，0 隐藏、1 展示；全部目标采用同一目标状态

- 显式指定状态，同状态请求通过版本校验后返回成功且保持原版本。
- `status` 缺失、为 null 或超出 0/1 时返回 400。
- 校验当前会话、后台访问权限和更新权限；全部存在性和版本检查通过后，仅更新发生变化的 status。
- 隐藏分类不下架文章，不清空文章关联；前台分类列表和按 slug 查询详情不再返回该分类，公开文章仍可阅读且 category 为 null。
- 创建时仍可指定初始 status（默认 1），编辑资料不再修改 status。

### 状态入口补充约定

- 以下 8 个接口和分类状态接口都要求逐项提交版本，整批使用同一状态。
- 重新校验权限、目标和版本。同状态也要校验版本，保留原版本，不更新记录或撤销会话。公开端按新状态展示。行内操作与多选操作共用入口，编辑资料不修改 `status`。

<a id="batch-links-status"></a>

### 1.22.31 批量切换友链状态（支持单个目标）

`PUT /api/v1/admin/links/batch-status`

- 权限：`blog:link:update`；全局资源，SELF 也可操作全部目标
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0 待审核、1 通过并展示、2 驳回/下架

- 任一来源的友链都可切换到任一状态。
- 设置为 2 后，待审核申请被驳回，展示中的友链下架，两种结果共用同一个状态值。
- 只有 `status=1` 的记录进入公开列表。
- 状态切换只改状态，[本人申请查询](API_BLOG.md#link-application-get)返回同一 `linkId` 的新状态，申请仍占用该账号的申请名额。
- 同状态提交仍校验版本，成功时沿用原版本。
- 状态切换和删除均使用[批量公共约定](#admin-batch)，各项提交对应详情的 `X-Revision`。
- 申请人先删除时，对该目标返回 `404/NOT_FOUND`。
- 任一目标缺版本返回 `428/PRECONDITION_REQUIRED`，格式错误返回 `400/VALIDATION_ERROR`，版本过期返回 `412/REVISION_CONFLICT`。
- 失败时整批回滚，客户端可重新查询列表或详情确认最新状态。

<a id="batch-music-status"></a>

### 1.22.32 批量切换音乐状态（支持单个目标）

`PUT /api/v1/admin/music/batch-status`

- 权限：`blog:music:update`；须 ALL 范围
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0隐藏、1展示

展示前校验文件查询范围、类型、歌词后缀和存储可用性。文件权限不能由音乐 ALL 权限替代。隐藏不建立新的公开引用，不改文件或曲目资料。

<a id="batch-home-social-links-status"></a>

### 1.22.33 批量切换社交链接状态（支持单个目标）

`PUT /api/v1/admin/home/social-links/batch-status`

- 权限：`home:social:update`；须 ALL 范围
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0隐藏、1展示

保留其他资料及关联，只修改展示状态。

<a id="batch-cv-experiences-status"></a>

### 1.22.34 批量切换简历经历状态（支持单个目标）

`PUT /api/v1/admin/cv/experiences/batch-status`

- 权限：`cv:experience:update`；须 ALL 范围
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0隐藏、1展示

保留其他资料及关联，只修改展示状态。

<a id="batch-cv-skills-status"></a>

### 1.22.35 批量切换技能状态（支持单个目标）

`PUT /api/v1/admin/cv/skills/batch-status`

- 权限：`cv:skill:update`；须 ALL 范围
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0隐藏、1展示

保留其他资料及关联，只修改展示状态。

<a id="batch-roles-status"></a>

### 1.22.36 批量切换角色状态（支持单个目标）

`PUT /api/v1/admin/roles/batch-status`

- 权限：`sys:role:update`；全局资源，SELF 也可操作全部目标
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0禁用、1启用

按整批最终结果保护最后管理员，违反返回409/LAST_ADMIN。
只撤销状态确有变化的角色关联用户的全部会话，去重后执行；版本和校验须在撤销操作者会话前完成。
角色权限、菜单关联及 dataScope 保留，撤销失败使数据库整批回滚，已撤销会话不恢复。

<a id="batch-permissions-status"></a>

### 1.22.37 批量切换权限状态（支持单个目标）

`PUT /api/v1/admin/permissions/batch-status`

- 权限：`sys:permission:update`；全局资源，SELF 也可操作全部目标
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0禁用、1启用

管理员必需权限状态变化后按整批最终结果保护最后管理员，违反返回409/LAST_ADMIN；状态实际变化才去重撤销全部关联用户会话。
角色授权及菜单门禁关联保留；不因停用权限放宽菜单限制，恢复启用不恢复旧 Token。
撤销失败使数据库整批回滚，已撤销会话不恢复。

<a id="batch-menus-status"></a>

### 1.22.38 批量切换菜单状态（支持单个目标）

`PUT /api/v1/admin/menus/batch-status`

- 权限：`sys:menu:update`；全局资源，SELF 也可操作全部目标
- 请求体：`items[]`（`id`、`revision`）和 `status`。
- 响应：`data.items[]` 按请求顺序返回 `id` 和写入后的 `revision`。
- `status`：必填整数；0禁用、1启用

每个菜单都要校验版本。
只修改显式选中节点的 status，不级联改写后代状态；禁用父节点仍截断整支可见菜单。
保留路由、isVisible、keepAlive、权限及角色关联，不撤销独立接口授权或会话。
父节点可以参与状态批量操作，批量删除仍仅限叶子。
