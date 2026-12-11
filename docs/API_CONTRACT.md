# 接口开发约定

本文保留接口实现需要的完整输入约束、状态、鉴权、事务与存储规则。日常调用请先阅读 [接口文档](API.md) 或 [接口索引](API_INDEX.md)。各端合计 213 个 HTTP 路由及 3 个 WebSocket 入口；本文技术章节保留原编号。2026-10-31新增的业务查询缓存与补充限流已接入，见[0.8](#cache-contract)；既有路由数本身不代表缓存验收。当前构建与部署配置见[项目说明](../README.md)与[Docker 部署](../DockerForDriftingLeaves/README.md)。

- [通用协议与鉴权](#common)
- [实时在线人数：票据、WebSocket 与已实现约定](#23-在线连接与统计身份)
- [缓存、限流与后续验收](#cache-contract)
- [后台统一操作：实现与验收](#batch-contract)
- [共享模型与状态](#models)
- [OAuth、授权、文件与事务](#business)
- [补充设计验收](#planned-acceptance)

---

<a id="common"></a>

## 0. 通用协议与鉴权

### 0.1 路径、类型与输入

- 根路径 `/api/v1`，其后先放所属端名。网页认证与本人设置位于 `/admin/auth`、`/admin/me` 和 `/blog/auth`、`/blog/me`，手机认证与本人资料位于 `/mobile-admin/auth` 和 `/mobile-admin/me`。公开统计与在线入口在 `/home/analytics`、`/blog/analytics`、`/cv/analytics` 及各端 `/ws/online`。精确路径见[接口索引](API_INDEX.md)。
- HTTPS；JSON 请求/响应 `application/json; charset=UTF-8`，属性 camelCase。设计决定JSON请求体上限8MiB（正文另有解码后1MiB限制）。文件上传为 multipart，文件内容和 OAuth 回调例外见各节。无请求体标为 `—`，不得用 GET 改变业务状态（OAuth 回调和阅读计数按各节约定）。
- `ID` 是十进制字符串，范围 `1..9223372036854775807`，拒绝 JSON 数字、负数、小数和前导零；所有主键、关联 ID 和 ID 数组均如此。非 ID 的 BIGINT 计数、字节数也用十进制字符串输出，避免精度丢失；分页统计同样见下表。
- `Time` 是 UTC、毫秒精度的 RFC 3339 字符串，如 `2026-10-29T02:00:00.000Z`。应用、连接统一使用 UTC，DATETIME(3) 按 UTC 存取；前端再转本地时区。请求中的审计时间和发布时间均不可由客户端写入；仅查询条件及明确声明的简历日期、建站日期、访客封禁到期时间可输入。
- 字符串长度按 Unicode 字符计数，密码另按 UTF-8 字节约束。除密码/Markdown 外，文本先去首尾空白；可空字符串的空串归一为 null，非空字段拒绝空白。简介/描述为纯文本。未知 JSON 字段、无效枚举、错误类型、重复 JSON 属性均返回 `400/VALIDATION_ERROR`，禁止把 DTO 直接批量映射到实体。
- `S(n)` 表示长度 1..n 的非空字符串，`S0(n)` 表示长度 0..n；`?` 表示可为 null；`[]` 表示数组。模型表内未标 `?` 的响应字段必有且非 null；列表无数据为 `[]`，不为 null。
- `URL?` 最大 2048 字符；外部 URL 默认只接受绝对 http/https（社交mailto链接的明确例外见12.9），不接受 userinfo、控制字符、javascript/data/file 协议。本站文件 URL 仅接受[文件与附件](API.md#group-11)生成的路径。写 URL 不触发服务端抓取。头像/封面只能使用已公开的资源，不能借展示字段公开私密附件。
- `slug` 为 ASCII `[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*`，文章最长 200，分类/标签最长 100；区分大小写，不自动转小写。分类名/标签名/username/email 按库 `utf8mb4_0900_ai_ci` 唯一性判断，可能连重音差异也视为相等；不能仅靠前端查重。文章标题允许重复。
- 本文所有“必填”字段均不允许缺失或 null，除非显式写 `?`。PUT 是完整替换该请求模型，可空字段也必须出现；POST 的可选默认值逐项列出。PATCH 仅用于本人资料，缺失保持、null 清空可空字段。
- 查询参数仅接受各接口声明的字段，每个字段只传一个非空白值；未知、重复或空白参数返回400，不静默忽略或套用默认值。未声明请求体的入口拒绝实际内容；OAuth回调允许平台错误说明，但不回显、不参与身份判断。JSON字段白名单、查询参数白名单与业务权限/SQL范围各自生效。

### 0.2 响应格式与分页

正常 JSON 响应统一为 `Result<T>`：

| 字段 | 类型 | 约束 |
| --- | --- | --- |
| code | string | 成功固定 `OK`；失败为第 14 节错误码，与旧项目整数 1/0 不同 |
| msg | string | 成功固定 `成功`；失败供人阅读，前端以 code 分支 |
| data | T 或 null | 错误和无返回值操作均为 null |
| errors | `{field:string,message:string}[]` | 固定存在；字段校验或已识别的唯一字段冲突时非空，field 保留请求字段名，不回显密码等输入 |

错误 `msg` 和 `errors[].message` 使用可直接展示的中文说明。字段校验包含中文字段名、限制或修正方式；唯一冲突指出具体字段。各端直接展示 `msg`，表单需要定位输入项时使用 `errors[].field`，该字段仍采用接口字段名。状态码、错误码、鉴权失败的隐私限制、事务回滚和版本检查保持不变。数据库错误只匹配已声明的唯一键，不将 SQL、约束名或冲突值作为用户提示。

`Page<T>` 使用旧分页命名：`{page:number,pageSize:number,total:string,totalPages:string,records:T[]}`。`page` 默认 1、范围 1..100000；`pageSize` 默认 10、范围 1..100，评论上限 50；越界报 400，不静默纠正。`totalPages=ceil(total/pageSize)`；零记录为 `"0"`，超末页 records 为空但保留请求页码。查询与 total 使用同一过滤/数据范围。分页不承诺跨请求快照；相同排序值追加主键确定顺序。

### 0.3 并发校验与幂等

[手动排序](API_ADMIN.md#manual-order)的 `X-Revision` 由排序范围及其有序的 id、排序值生成。保存时先锁定现有记录并复核权限与版本，再校验完整 id 集合。排序值与操作审计在同一事务中提交，相关公开缓存按原业务规则失效。菜单只调整同一父菜单下的节点。

设计决定：文章及后台可变资源的**单条详情 GET** 返回业务并发版本 `X-Revision: "<opaque>"`；本人资料 GET 同样返回。需要 `If-Revision` 的写接口在基本信息和参数表中明确标注，请求原样携带该 X-Revision（含引号），只接受单个具体值，拒绝 `*`。这些写操作成功返回新 X-Revision；删除成功无需 X-Revision。列表不提供逐条 X-Revision，编辑前先取详情。统一的[批量接口](#batch-contract)改用 Body 的逐条 revision 及响应中的逐条新版本，不使用单一请求/响应版本头；版本算法和锁内校验不变。

X-Revision 是本站自定义业务版本，不承担HTTP缓存校验；If-Revision也是自定义请求头。在服务端由当前业务可写字段及所属关联集合按固定顺序生成SHA-256摘要，不是新增 SQL 版本列。文章包括元数据（含status、publishTime、deletedAt）、Markdown 和排序后的 tagIds；用户包括资料/状态/roleIds；角色包括资料/permissionIds/menuIds；其他为对应详情的持久化业务字段。排除阅读/点赞/评论计数、lastLoginTime、createTime/updateTime、临时下载地址和会话信息；密码哈希不参与公开 X-Revision 或响应。先验证权限/范围，再在同一行锁事务内进行If-Revision、状态校验和写入；仅正文/关联集合变化也必须改变相应聚合 X-Revision。幂等无变化可保留 X-Revision。时间戳单独作版本可能同毫秒碰撞，不能替代此规则。

不支持通用幂等键。POST 创建重复可能 409；前端请求超时先查询确认，勿盲目重发。点赞 PUT/DELETE 和注销幂等；评论、留言物理删除后重复操作返回404；OAuth state/ticket 一次性。状态转换即使同目标也须先检查权限和当前 X-Revision；旧 X-Revision 返回 412。

<a id="auth-rules"></a>

### 0.4 Sa-Token 会话与最近认证

Sa-Token 和 Redis 管理本站会话。Admin 与 Blog 通过各自 Origin 下的同源 `/api/v1` 反代访问 API。生产使用不同 HTTPS 主机名，`dev` 可使用回环 HTTP。后台使用 `__Host-dl-admin-session`，博客使用 `__Host-dl-blog-session`。两个 Cookie 固定为 host-only、HttpOnly、Secure、SameSite=Strict、Path=/，不设置 Domain。入口只选取所属端 Cookie，同一枚会话不能跨端使用。两端均支持账密、邮箱和 OAuth LOGIN。账密和邮箱登录要求图形验证码，OAuth LOGIN 免图形验证码；后台签发会话前还要求 `admin:access`。

`controller/auth/AuthController` 和 `MeController` 分别承载两端的认证和本人设置。`WebSession` 根据请求路径选择所属端，来源与 Cookie 由原有鉴权入口核对。后台绑定还须检查后台认证标记。发送邮箱验证码使用各端自己的请求模型与限流规则。

| Session 字段 | 类型 | 含义 |
| --- | --- | --- |
| expiresIn | number | 固定有效秒数，Blog 为 259200（3 天），Admin 为 604800（7 天） |
| user | Me | 当前用户模型 |

网页登录事务提交后通过 `Set-Cookie` 签发会话。Cookie 与 Redis 使用相同固定有效期，访问和刷新均不续期。网页会话值不进入 JSON、URL、日志、前端存储或 WebSocket 协议。刷新后重新读取本端 `/me` 与 `/me/capabilities`，Admin 还读取 `/me/menus` 并确认 `admin:access`。前端启动清理本端旧 localStorage 键，拒绝恢复旧 Bearer，用户需重新登录一次。

手机账密登录、邮箱发码和邮箱登录分别消费一张手机专用 Redis 图形验证码。手机邮箱沿用网页管理端的邮件验证码用途与限流。用户行锁内核对凭据、账号状态及后台权限，Sa-Token 分别记录手机账密与邮箱认证方式，事务回滚时按原有回调撤销新会话。事务提交后在 `Cache-Control: no-store` 的 JSON 中交付令牌。手机鉴权入口只从 `Authorization: Bearer` 选取手机格式的令牌，并检查手机认证标记、固定七天到期时间、账号状态与 `admin:access`。网页 Cookie 入口各自校验网页令牌格式。手机启动先读取本人，再并行读取同一账号的能力和菜单，复用有效角色、权限数据范围及菜单树筛选。手机读请求如提供 `X-Expected-User-Id` 则同步核对。手机退出用 `X-Expected-User-Id` 核对预期账号，使用目标账号行锁复核并撤销本次登录。路径和字段见[手机后台接口](API_MOBILE_ADMIN.md)。

登记为[共享业务入口](API_MOBILE_ADMIN.md#mobile-reuse)的管理路由可使用同一手机 Bearer。MVC 按 HTTP 方法和已匹配的路由模板选择手机会话。出现 `Authorization` 时按手机规则核对会话，同一请求带网页登录 Cookie 返回 `400/VALIDATION_ERROR`。Cookie 分支继续执行网页写入来源检查。手机审核评论随事务取查询与审核范围的交集，手机审核或回复留言在事务内复核两项权限均为 ALL。

手机文章路由复用后台文章服务的权限范围和事务。创建草稿返回 ID、Location 和 X-Revision，后续对同一 ID 使用完整 PUT 和原样 If-Revision。手机端收到保存响应后保留提交期间的新输入。[手机文章保存](API_MOBILE_ADMIN.md#mobile-article-save)

手机发布传逐项 `id/revision`，沿用网页的批量状态事务和审计。直接修改线上文章仍在文章锁内检查更新、发布各自的授权。`412` 后手机保留输入，只有在核对最新详情并确认合并后才提交该版本。[手机文章发布](API_MOBILE_ADMIN.md#mobile-article-publish)

手机文章图片复用普通文件上传，按会话记上传者，引用由文章完整保存建立。读取附件沿用文章和文件的查询范围及引用检查。手机原生桥只向已配置 API 源发送 Bearer，附件响应禁止缓存，重定向不跟随。[手机文章图片](API_MOBILE_ADMIN.md#mobile-article-images)

手机摘要按 UTC 日期统计浏览量，待审总数和提醒窗口在同一只读事务中查询。待审范围按查询与审核权限的交集确定，未授权字段显式返回 `null`。范围、计数与 ID 格式见[工作台摘要](API_MOBILE_ADMIN.md#mobile-summary)。

手机待审列表沿用摘要的审核范围、记录条件和排序。只有查询权时返回查询范围并标记为只读。分页参数加入统一查询白名单，私密留言的正文在 SQL 中排除，响应仍带私密标记。[待审列表](API_MOBILE_ADMIN.md#mobile-review)

手机审核详情、对话、审核和回复使用后台对应服务及数据范围校验。详情返回选中记录的 `X-Revision`，对话的分页参数也加入统一查询白名单。审核以逐项 `id/revision` 提交，拒绝单条 `If-Revision`，手机写入要求 `X-Expected-User-Id`。成功审计与状态写入在同一事务内，冲突后由操作者重新确认。[手机审核接口](API_MOBILE_ADMIN.md#mobile-review-detail)

网页和手机管理员通过 `sys:user:update` 查询和撤销手机会话，设备目标由用户 ID 和会话摘要确定。撤销按既有管理员保护锁、升序用户锁、身份和权限复核顺序执行，沿用各端写入的来源、预期操作者和审计规则。账号级撤销覆盖手机和所有网页会话。会话状态独立于资料版本，撤销不使用 `If-Revision`，审计记录目标账号及指定设备时的会话摘要。路径和状态码见[用户会话管理](API_ADMIN.md#admin-user-sessions)。

同源标签页共享 Cookie。登录、退出或安全操作撤销会话后，前端用不带身份信息的广播通知同端标签页重新核验。需要登录的写请求、有效会话的退出和 OAuth BIND 发起及兑换必须携带页面预期账号 `X-Expected-User-Id`。服务端在副作用前与 Cookie 认证的用户 ID 比较。受保护读取提供该头时也核对。缺失或不匹配返回 409/SESSION_ACCOUNT_CHANGED，不修改会话 Cookie，前端不重发原请求。博客讨论和统计等可选身份入口无该头时保持匿名，有该头时核验有效会话。显式登录及独立邮件退订票据使用各自的校验规则。

退出先撤销当前会话，再清除同名同属性 Cookie。没有有效会话时仍可幂等退出；Redis 撤销失败返回错误。普通 401 只表示本次请求未登录，不修改 Cookie。带身份的响应以及认证响应采用 `Cache-Control: no-store`。

改密码、清除密码、解绑成功后撤销该用户**所有**本站会话；前端重新登录。账号禁用也撤销所有会话。角色/权限/授权变更撤销受影响会话并清除菜单权限缓存，重新登录后重新加载。停用菜单只影响菜单，不撤销接口权限。每个受保护请求均检查账号和有效授权，不能只信登录时快照。

设计决定：需撤销会话的变更持有目标用户行锁，先确认Redis撤销/清缓存成功，再提交数据库变更；Redis失败则回滚数据库、返回503。所有登录发Token也持有同一用户行锁，避免旧凭据校验后跨过撤销点又签发会话。数据库提交失败时可能已退出登录，允许重新登录；不声称MySQL与Redis具备共同事务。已经进入执行的请求以其锁内最终权限检查为准。

安全操作（设置/清除密码、发起绑定、解绑）要求当前 Token 来自最近 300 秒内的成功认证；超出返回 REAUTH_REQUIRED，前端重新执行登录。拥有密码时设置新密码和清除密码还必须校验 currentPassword；纯第三方账号设置首个密码通过最近一次第三方登录证明身份。不存在通用“填写 userId 证明身份”入口。

### 0.5 RBAC、菜单与数据范围

本文中 `登录本人` = 登录且账号启用，无额外业务权限，目标只取会话。`公开` = 无需登录。`后台(P)` = 登录 + 有效 `admin:access` + 有效权限 P。后台业务接口即使在前端菜单隐藏也执行上述检查；`/admin/auth` 按各认证接口规则访问；`/admin/me` 也要求完整后台认证会话；`admin` 角色不绕过检查，无通配权限。

有效权限来自启用用户、启用角色、启用权限的连接；`ALL/SELF` 只从**授予本次 P 的有效角色**求并集，有 ALL 则全部，否则 SELF。文章归属为 authorId，文件为 uploaderId，评论管理为评论所属文章 authorId。每次查询、更新和删除在 SQL 中落实归属。操作需要多个权限时分别计算并同时满足其范围，例如已发布文章正文修改同时检查 update 与 publish，不能以 update 的 ALL 扩大 publish 的 SELF。

分类、标签、友链、配置、用户、角色、权限和菜单为全局资源，SELF 不生成虚构的“本人版本”；相应权限一经授予即有全局影响。`deleteOwn` 始终校验评论 userId，不被 ALL 扩大。所有请求都拒绝未声明的 authorId/uploaderId/userId/roleIds/status 等身份或授权字段，授权专用接口除外。

设计决定：保护“最后有效管理员”指至少一个启用用户关联启用的 `admin` 角色（ALL），该角色仍拥有启用的 `admin:access` 及 `AuthorizationProvider.ADMIN_PERMISSIONS` 固定列出的用户、角色、菜单、权限管理能力；新增日志权限不自动扩大保护白名单。影响此条件的用户/角色/权限/授权写入，统一先锁定初始化 `sys_role(role_id=1)` 作为串行检查点，再检查事务后的结果；并发不能各自通过检查而合计清空管理入口。初始化 admin/author/member 角色码及所有已由后端使用的权限码不可改名或删除；状态/授权仍受此保护。普通显示名称可编辑。新增字典权限不会自动产生后端能力，也不会自动授予管理员。

### 0.6 请求保护与跨域

Redis 限流采用服务端识别 IP（仅信任明确配置的反向代理）与账号/Token 双维度；登录失败按 IP+归一 username 限制，注册/OAuth 发起/交换也按浏览器+IP，评论/点赞/上传按用户+IP。第三方登录发起按 IP 和浏览器分别限制为 60 秒内最多三次，两端和各平台共享额度，绑定、回调和兑换不占用此额度。其他认证入口阈值可按部署配置；PUT/DELETE `/{admin,blog}/me/password` 共用 60 秒 10 次窗口，两端和两种方法按可信 IP 和当前用户分别计数，不与登录失败计数混用。429 使用 Retry-After，图形验证码遵守下文独立契约。日志不得记录密码、Cookie、OAuth code/state/ticket 或第三方 Token。Admin、Blog 写请求在副作用前核对该端配置的 Origin。缺失 Origin 时才从 Referer 提取来源，缺失、无法解析、Origin:null、跨端或不匹配均返回 403。独立校验的 OAuth 顶层 GET 回调、邮件退订票据和匿名 404 上报分别按各自契约处理。Admin 和 Blog 通过同源反代访问。HTTP 跨域只向 Home、Cv 自身的来源开放各自公开的 GET 和 POST，允许 Content-Type 并暴露 Retry-After。在线 WebSocket 分别核对所属站点 Origin。

全部入口、窗口、独立/共享维度及当前实施状态统一见[接口限流表](API.md#request-protection)，避免在不同章节维护不一致阈值。缓存命中请求也限流，匿名与登录用户访问公开接口都不能绕过IP窗口；不按查询条件创建新的限流预算。Redis限流沿用固定窗口，拒绝时不延长窗口，Lua原子累计多个维度并设置过期；复用现有RedisRateLimiter、AuthRateLimiter及RateLimitAspect，不引入Bucket4j本地限流或第二套认证计数。新增窗口键与现有失败登录、密码、订阅等业务窗口分开，留言创建窗口按表中要求执行。已经执行到限流阶段的请求即使业务随后失败也不返还配额；登录失败窗口累计 AUTH_FAILED，邮箱登录的 EMAIL_CODE_INVALID 也计入。图形验证码错误不计入失败窗口。

初始角色按当前 SQL 显式授权；匿名访客不对应数据库角色：

| 角色码 | 初始能力 |
| --- | --- |
| admin | 全部初始接口权限及后台菜单，ALL；新增权限仍需显式授予 |
| author | 后台入口、本人文章创建/查询/编辑/发布/回收/恢复、分类/标签只读、本人文件管理、前台评论/点赞、本人留言与邮件订阅，SELF；无评论审核或系统授权管理权限 |
| member | 前台评论、删除本人评论、点赞/取消点赞、发表/删除本人留言、本人订阅/退订，SELF；无后台入口和菜单 |

图形验证码按 [验证码契约](API.md#captcha) 实现：common/utils 的 CaptchaUtils 只负责 Hutool 六位纯数字圆圈验证码生成，common/store 负责 Redis 120 秒 TTL 与原子消费，HTTP 入口读取 X-Captcha-Id/X-Captcha-Code 后校验。账密登录、邮箱登录、注册和发送邮件验证码使用图形验证码；前台评论/留言创建和回复使用 `/blog/auth/math-captcha` 的加减乘数字题目，答案只存服务端，和图形验证码隔离缓存键，均为 120 秒一次性消费；后台留言回复不要求图形验证码，仍检查后台登录、review 权限的 ALL 范围和用户/IP 限流。后台评论管理无独立回复接口，现有查询、审核和删除不要求图形验证码；OAuth BIND、回调、兑换继续沿用现有鉴权。不能将验证码当作 Sa-Token、OAuth state 或浏览器身份。验证码错误不累计 AUTH_FAILED。两个验证码请求头由同源请求发送。

### 0.7 鉴权组件落地要求

后端 404 与两个前端未知路由上报入口共享可信 IP 预算，Redis 原子计数和封禁。管理员也可手动封禁可信 IP，详见[访客封禁接口](API_ADMIN.md#batch-visitor-block)。手动和自动封禁都先于业务处理检查，OPTIONS 预检不受影响。[反复 404 保护](API.md#not-found-protection)

Sa-Token 只管理本站登录与权限校验，JustAuth 只获取经平台验证的身份；应用负责查用户、查绑定和加载授权。注册、绑定、菜单、ALL/SELF 不由 starter 自动完成。下表为本项目要求，需在实现时配置并验证：

| 配置/扩展 | 本项目契约 |
| --- | --- |
| Sa-Token 读取 | 关闭 Sa-Token 默认的 Header、Body/Query、Cookie 读取；MVC 按路由选取对应网页 Cookie 或手机 Bearer 并存入当前请求 |
| 会话 | Blog timeout=259200 秒（3 天）、Admin timeout=604800 秒（7 天），密码与 OAuth LOGIN 一致；不启用滑动续期；多端并存、各次 Token 独立；最近认证时间存 Token 级会话，不能只存用户级时间 |
| `StpInterface` | 返回启用用户经启用角色得到的有效 role_code/permission_code；角色码无 ROLE_ 前缀 |
| 拦截器与注解 | 实际注册登录/路由/权限检查；后台要求 admin:access 与具体权限同时成立；不依赖菜单隐藏或单个角色名放行 |
| ALL/SELF | 业务查询和更新的 SQL 按本次权限计算归属，普通权限集合不足以表达此范围 |
| Redis | 保存会话与 OAuth 流程，使用隔离键前缀；安全校验不可用返回 503，禁止降级匿名放行 |
| JustAuth state | Redis AuthStateCache timeout 使用毫秒；默认存在性检查不能代替本站流程一次性消费 |
| OAuth 回调 | 回调白名单仅允许具体平台地址；绑定回调验证服务端存储的原会话，只通过 OAuth 流程 Cookie 和一次性 state 识别回调 |

框架核对依据：[Sa-Token 固定版本会话配置](https://raw.githubusercontent.com/dromara/Sa-Token/v1.46.0/sa-token-core/src/main/java/cn/dev33/satoken/config/SaTokenConfig.java)、[JustAuth 1.16.7 AuthStateCache](https://raw.githubusercontent.com/justauth/JustAuth/v1.16.7/src/main/java/blog/me/zhyd/oauth/cache/AuthStateCache.java)、[JustAuth 与本站用户整合](https://www.justauth.cn/features/integrate-existing-systems/)。有效期、票据、白名单与业务授权组合是本站设计，不是框架默认值。

<a id="cache-contract"></a>

### 0.8 Redis业务缓存、事务失效与限流验收

本节为当前实现契约。已增加 RedisCacheManager、Spring Cache 注解及缺失限流入口，只新增 server 的 Boot cache starter，不新增路由或表。[业务缓存表](API.md#public-cache)是缓存范围及TTL的统一来源；[限流表](API.md#request-protection)是入口与阈值的统一来源。缓存只减少公开读取的重复工作，不能接管本站身份、安全票据或业务写入的正确性。

#### 0.8.1 参考依据与适配取舍

只读参考项目为 `D:/CodingFiles/Blog/fet/FeiTwnd-Website`，下表文件路径相对其 `Backend/FeiTwnd-server/src/main/java/cc/feitwnd/`。参考的是实际源码中的业务覆盖与缓存生命周期，不迁移其鉴权、部署值或凭据。

| 参考源码与行为 | V2采用方式 |
| --- | --- |
| `config/RedisConfiguration.java`：RedisCacheManager按业务设置TTL；静态展示1小时、分类标签/归档30分钟、列表10分钟、详情15分钟、统计5分钟、RSS/地图30分钟 | 沿用业务分区与主要TTL；V2搜索缩短为60秒，新增热门榜60秒、公开评论30秒及公开作者缓存，见业务缓存表 |
| `service/article/impl/ArticleServiceImpl.java`：按slug/分页/分类/标签/关键词缓存，文章增删改清理关联缓存 | 缓存键必须覆盖V2全部组合条件，含authorId、month、parentId及分页；失效还覆盖PUBLIC、回收/恢复/永久删除、祖先审核及用户公开资料变化 |
| `service/profile/impl/*ServiceImpl.java`、`service/system/impl/SystemConfigServiceImpl.java`：读缓存，后台写入清理对应业务缓存 | 仅迁移公开展示缓存；不照搬后台all结果缓存，comment/message写策略仍锁内实时读库 |
| `controller/blog/RssFeedController.java`、`SitemapController.java`：缓存XML | 缓存经过PUBLIC过滤与编码的XML；地图索引、各子图及站点基址分别识别，关联变更统一失效 |
| `controller/blog/ArticleController.java`：搜索及详情限流，详情缓存与阅读计数分开 | 沿用分开处理的职责；用本站Redis固定窗口代替参考项目进程内Bucket4j；不移植访客Token、30分钟阅读去重或Redis增量定时回写 |

<a id="reference-cache-eviction"></a>

##### 写入清理源码对照

参考项目不只是给读取加缓存，也在写方法声明 `CacheEvict(allEntries=true)`，多个缓存域通过 `Caching(evict=...)` 一起处理；内部直接写库的路径还会调用CacheManager清理。下表记录本次只读核对到的实际方法与缓存名，不能把本站补充要求说成参考项目已经具备的能力。

| 参考文件与写方法 | 源码明确清理的缓存域 | 本站吸取的经验及补齐范围 |
| --- | --- | --- |
| `service/article/impl/ArticleServiceImpl.java`：createArticle、updateArticle、batchDelete、publishOrCancel | articleList、articleDetail、articleArchive、blogReport，均为allEntries=true | 新增、修改、删除、发布/下架都联合清理，不能只删除当前文章详情；V2另补筛选计数、作者、热门榜、RSS/地图及可见性关联 |
| 同文件：toggleTop | articleList、articleDetail | 排序字段变化也会影响列表与详情；V2置顶通过既有文章PUT更新，沿用文章清理清单，不新增置顶接口 |
| `service/article/impl/ArticleCategoryServiceImpl.java`：addCategory、updateCategory、batchDelete | articleCategories、articleList、blogReport | 字典写入清自己及依赖业务；V2还要清嵌入分类资料的详情、旧/新slug与隐藏分类筛选 |
| `service/article/impl/ArticleTagServiceImpl.java`：addTag、updateTag、batchDelete | articleTags、blogReport | 标签写入不能仅清标签域；V2额外覆盖文章列表/详情中的当前标签及关联变化 |
| `service/profile/impl/PersonalInfoServiceImpl.java`：updatePersonalInfo | personalInfo | 清整个站长资料域，不能只清某一种返回模型 |
| `service/profile/impl/SocialMediaServiceImpl.java`：addSocialMedia、updateSocialMedia、batchDelete | socialMedia | 新增/修改/删除均清理整个链接域，覆盖visible及所有读取变体；V2只缓存公开变体 |
| `service/profile/impl/ExperienceServiceImpl.java`：addExperience、updateExperience、batchDelete | experiences | 按类型读缓存时，类型变化必须同时影响旧、新类型；采用整个经历域失效防漏删 |
| `service/profile/impl/SkillServiceImpl.java`：addSkill、updateSkill、batchDelete | skills | 技能增删改清整个技能域，涵盖公开展示结果 |
| `service/profile/impl/FriendLinkServiceImpl.java`：addFriendLink、updateFriendLink、batchDelete | friendLinks | 友链增删改清整个域；V2审核、隐藏与排序通过同一写入口清理 |
| `service/profile/impl/MusicServiceImpl.java`：addMusic、updateMusic、batchDelete | musicList | 音乐增删改清整个播放列表域，包含排序与显示状态变化 |
| `service/system/impl/SystemConfigServiceImpl.java`：addConfig、updateConfig、batchDelete | systemConfig | 更新/删除会使按configKey读取的旧值失效；V2只允许已有白名单键PUT，不照搬任意配置增删接口 |
| `service/async/impl/SummaryBackfillAsyncServiceImpl.java`：backfillSummaryAsync成功写库后调用evictArticleCaches | 通过CacheManager逐个clear articleList、articleDetail、articleArchive、blogReport | 内部写库同样清缓存，不能只覆盖HTTP写请求；V2本次不引入AI或异步摘要功能 |

源码检索中RSS/地图存在Cacheable和TTL配置，但上述写方法的清理列表未覆盖rssFeed/sitemap；分类/标签写入也未统一覆盖嵌入字典资料的文章详情。本站必须按实际响应依赖补齐这些失效，不原样复制遗漏。参考CacheManager未显式开启transactionAware，写方法注解也不能单凭形式证明事务提交后才清理；本站以0.8.4的提交、回滚、并发回填规则为准，不把注解调用结束视为事务一致性验收。

本站每个写接口的新增、更新和删除清理范围集中列于[接口缓存生命周期与清理清单](API.md#cache-lifecycle)，下文0.8.3提供依赖依据，0.8.4规定执行顺序；三者必须一起落实。

本站阅读量继续表示成功详情请求次数，不变成独立访客数。MySQL仍保存已提交的阅读/点赞/评论明细及计数事实；公开列表和详情不因缓存返回过期互动计数。仅排行榜的热度快照及公开统计PV/UV允许业务缓存表明确的短暂延迟，后台报表仍实时读库。

#### 0.8.2 缓存位置、键与公开范围

- 在现有公开查询Service接入Spring Cache注解，Controller仍负责入口和响应，Mapper继续负责数据库读取；复用现有Redis连接与JSON能力，不能为缓存新建平行业务Service或修改对外响应结构。简单缓存必须采用下述注解方式，统一落实事务与并发要求，不逐接口编写RedisTemplate的get/set/delete流程。
- 键统一在已配置的 `app.auth.redis-prefix` 下隔离为 `cache:public:<结构及渲染规则版本>:<业务名>:<业务代次>:<规范查询摘要>`；不得使用会话/OAuth/订阅/rate命名空间，不把Token、票据、邮箱或Markdown原文拼入键。代次是服务端内部失效标识，与客户端X-Revision无关；不能重用已失效代次。
- 先按现有DTO规则校验并补齐默认值，再按固定字段顺序生成键。文章查询包含page/pageSize、keyword、categoryId、tagId、authorId、month；评论包含articleId、parentId及分页；其他列表包含各自全部已声明筛选，XML包含索引/子页区别；排行榜包含period/metric/limit及适用UTC月份，公开统计包含UTC自然日。不得擅自小写化slug或改变关键词的既有匹配语义。
- 缓存值仅为明确的公开VO或公开查询片段，不保存后台实体、密码哈希、未公开邮箱、IP/UA、权限快照、私密或待审原文；主页明确公开的publicEmail仍按原白名单返回。只返回共同公开字段的接口可供匿名和登录请求复用同一数据缓存；登录校验、响应头与私人字段不能混入缓存。`/blog/messages`只缓存匿名根留言首页，缓存方法固定使用匿名身份查询，带会话的请求按当前读者实时检查可见性和本人标记。
- PUBLIC以及字典显示、完整评论祖先链、文件引用等现有条件继续生效。文章详情命中仍在原有事务中校验当前PUBLIC、当前内容及引用；只有内容与渲染规则匹配才复用正文片段。列表/导航/推荐不能依靠旧候选ID向客户端返回已下架内容，也不能事后简单滤掉记录却保留错误total或漏补分页；无法确认缓存集合有效时整次查询回源。
- 详情正文缓存与阅读递增分开，不能给含incrementViews的publicDetail整体加Cacheable。列表/详情的viewCount、likeCount、commentCount在本次数据库读取中补充；详情只有公开读取整体成功才在原文章锁内加一次阅读，失败回滚。旧数据库html_content不作为可信缓存；服务端渲染规则升级必须换缓存版本或失效旧HTML。
- 合法空页/空集合可以按同样的失效规则缓存；失败、404、异常结果和未验证的外部输入不缓存。每个数据条目必须有有限TTL，命中不续期；列表和搜索只缓存业务表规定的前几页，深页和其他合法pageSize回源，不新增400或截断结果。本站不引入缓存预热、布隆过滤器、多级本地缓存或异步计数系统。

<a id="spring-cache-annotations"></a>

##### Spring Cache注解方式

简单缓存统一选择Spring Cache声明式缓存，由RedisCacheManager提供Redis存储；不新增自定义缓存注解或独立缓存Service。下表列出各 Service 使用的缓存。

| 场景 | 指定方式 |
| --- | --- |
| 启用和统一装配 | 在server配置层使用 `@EnableCaching`，装配 `RedisCacheManager`；复用本站连接，按0.7各业务配置TTL、本站前缀与明确的公开VO序列化，不使用默认永久缓存或本地Map替代Redis |
| 简单公开查询 | Service实现类上经Spring代理从外部调用的public查询方法使用 `@Cacheable(cacheNames="业务名", key="明确的SpEL键")`；无参数公开查询使用固定公开键，有参数查询包含实际全部筛选条件；真实键仍遵循上文版本及代次规则 |
| 条件与空值 | 用 `condition` 限定0.7规定的可缓存页码及pageSize；需要排除null时使用 `unless="#result == null"`，缓存管理器也禁用null缓存；正常空集合可以缓存，不把异常或Result错误包装作为可缓存业务值 |
| 新增、修改、删除及状态变更 | 在实际写Service方法上使用 `@CacheEvict`；简单列表业务采用 `@CacheEvict(cacheNames="业务名", allEntries=true)`，一次清掉该域所有分页/类型/公开变体；只有可准确定位且不影响集合的单条缓存才用key定点删除 |
| 多域关联清理 | 同一个写方法使用 `@Caching(evict={...})` 组合各域的 `@CacheEvict`；文章、分类、标签按接口0.8.2逐项声明关联域，主页/社交/简历/友链/音乐等只声明实际受影响的业务域 |
| 写入后缓存内容 | 采用删除后由下一次查询重建，不使用 `@CachePut` 更新公开DTO；不把写请求缺少的关联资料、PUBLIC条件和服务端派生字段当成完整缓存值 |

注解的命中会跳过查询方法体，因此鉴权、限流、当前PUBLIC检查及阅读计数必须放在仍会执行的外层流程；只给可以复用的纯查询部分加Cacheable，不能给publicDetail等带副作用的整体业务方法加缓存。同类内部直接调用不会经过默认Spring缓存代理，不能把注解只放在private方法或仅被self-invocation调用的方法上并宣称缓存生效。

写清理保留 `beforeInvocation=false`，不在执行数据库写入前无条件删除缓存；RedisCacheManager启用 `transactionAware()` 配合现有事务，落实成功提交后清理。注解声明、事务感知以及0.8.4的并发回填/故障要求必须同时成立，不能把默认CacheEvict的方法返回时机等同数据库提交。`allEntries=true`由统一缓存装配落实业务域失效；需要实际批量删除时使用SCAN批次策略，避免默认KEYS扫描。业务方法不手工重复执行同一份注解清理。

注解语义与代理规则依据[Spring声明式缓存官方文档](https://docs.spring.io/spring-framework/reference/integration/cache/annotations.html)；RedisCacheManager、按域TTL、事务感知及批量清理配置依据[Spring Data Redis官方文档](https://docs.spring.io/spring-data/redis/reference/redis/redis-cache.html)。适配仓库 Spring Data Redis 4.1.2，使用 TtlFunction API，按业务配置有限 TTL。

#### 0.8.3 写入影响与主动失效

以下失效由实际业务变化触发，覆盖该业务缓存的全部分页和组合查询。可以清理单条或更换业务代次来使旧条目不可达；不要在请求中使用Redis KEYS扫描全库，也不要为每次阅读清空整站缓存。

单条缓存删除与业务域失效均由真正执行写事务的Service发起，不在Controller里按客户端DTO猜测关联。修改/删除前在原锁内保存旧slug、旧分类/标签等清理所需信息，提交后同时覆盖旧、新关联；不在删除后为了找旧键再查询已不存在的对象。按类别/标签/作者/关键词/月/分页保存的列表无法只凭一个主键枚举全部键，应按对应公开业务域整体失效；文章详情域整体失效也覆盖其他文章中缓存的上下篇与推荐。参考项目的allEntries清理经验在本站按此执行，不新增面向前端的清缓存接口。

| 实际变更来源 | 必须失效的公开缓存 |
| --- | --- |
| 文章创建/编辑、发布/下架、回收/恢复/永久删除；正文、标题、slug、摘要、封面、作者关联、分类/标签关联、置顶、可见性变化 | 公开文章列表/搜索、相关详情及上下篇/推荐、归档、热门榜、分类/标签列表与详情计数、公开作者列表/详情、公开统计、RSS及全部地图索引/子页，以及该文章全部公开评论页；旧slug和新slug均覆盖 |
| 分类或标签增删改、重命名、slug、排序及分类显示状态变化 | 对应字典列表/详情，以及嵌入当前字典或依赖关联筛选的文章列表/搜索/详情、归档、热门榜、公开作者/统计、RSS/地图；包括清除文章分类或标签关联导致的变化 |
| 用户本人资料PATCH或后台修改用户昵称、头像、简介等公开字段 | 公开作者列表/详情、含该作者资料的文章列表/搜索/详情及公开评论；不能只失效后台用户缓存；账号状态是否影响文章PUBLIC仍按原业务定义判断，不擅自隐藏其作品 |
| 评论创建、审核、本人删除、管理删除及任一祖先状态变化 | 对应文章的全部公开评论页与回复页；列表/详情的评论数继续实时补充，不因一条评论清空所有正文缓存 |
| 点赞/取消点赞或一次成功详情读取 | 不失效正文；本次列表/详情互动数由数据库读取；热门榜快照最多60秒后重建，不引入Redis计数副本 |
| 主页、社交链接、经历、技能、友链、音乐的增删改、审核、排序或显示变化 | 对应公开业务全部查询；公开资料被隐藏或删除后，成功写入后的请求不能继续读到旧展示 |
| site配置内容/公开标记变化，或服务端站点基址、渲染规则改变 | 公开配置及依赖它的RSS/地图/HTML；部署配置或渲染规则变更应同时切换相关缓存版本，不能继续使用旧基址或旧清理规则的结果 |
| 新访问采集 | 不逐条清空公开统计，PV/UV最多5分钟延迟；UTC跨日使用新日期键，不能把昨日todayPageViewCount带到今日 |
| 后台删除浏览记录或访客统计记录 | 公开统计；保留“删除访客使UV减少但PV不变、删除明细不反扣文章阅读量”的原口径 |
| 角色/权限/菜单/授权、密码或第三方绑定变更；comment/message策略变化 | 继续现有会话撤销、实时授权和配置行锁；本节不新增权限、菜单、写策略或私人响应缓存，公共内容缓存不能替代锁后复核 |

不缓存未提交的事务结果。成功写入返回后开始的查询必须看见新公开状态、资料及集合；仅延迟清理旧键或给普通CacheEvict增加TTL不能满足此要求。特别要覆盖“读请求持有旧数据库快照，写请求清缓存后，旧读再把旧值填回”的路径。

#### 0.8.4 事务、并发回填与故障处理

为满足现有下架/私密/删除立即生效要求，采用业务代次和写入保护标记控制缓存使用，复用现有事务完成回调；这里的标记仅控制是否使用缓存，不承担业务行锁或授权。

1. 公开数据写事务在原有锁内校验通过、实际修改前，先切换受影响业务的缓存代次并登记写入保护标记；每笔事务使用自己的标识，多笔并发写不能互相清掉保护。登记失败返回503并回滚，不在无法保证缓存失效时继续提交公开数据修改。
2. 保护标记存在时，相应公开读取直接查数据库且不回填缓存；数据回源仍执行全部可见性、计数和事务规则。缓存未命中时须在建立用于回填的数据库读取快照前记住当前业务代次，查询完成后原子确认“代次未变且无写入保护”才能回填，避免旧快照在失效之后复活；不能先持有旧快照再读取新代次并回填。
3. 数据库提交后，使受影响业务旧代次失效，再移除本次保护标记；在这两个步骤确认完成后返回写入成功。数据库回滚则清除本次标记，不把未提交结果放入缓存；缓存操作失败不能吞掉原业务异常。旧代次条目按原TTL自然回收。
4. 写入前切换代次，使保护标记到期时也无法命中写入前的缓存条目。提交后仍切换一次代次，清除写入期间可能生成的结果。Redis 从备份恢复后，在启用缓存前统一轮换业务代次。
5. 提交后的缓存失效失败返回503时，数据库及同事务成功审计可能已经提交，不能声称已回滚，也不能自动重放业务写入；客户端先查询最新状态/版本再决定重试。MySQL与Redis没有共同事务，本节不引入跨存储事务或后台可靠消息系统。
6. 纯缓存读取/回填失败且本次限流、会话和其他必要校验已经通过时，可直接返回数据库查询结果且不使用旧缓存。Redis限流、会话或一次性票据校验失败依旧返回503；不得降级为匿名、成功空页或已记录采集。读取到格式无效的缓存内容时视为未命中并按当前规则回源，不返回未验证对象。

#### 0.8.5 实现验收清单

以下为实现验收要求，构建与部署入口见[项目说明](../README.md)；自检只使用替身或明确隔离的设施，不连接业务数据库。

| 范围 | 必须验证的真实行为 |
| --- | --- |
| 命中、TTL与查询键 | 首次回源、再次命中、到期重新读取；数据键均有限TTL且命中不续期；默认参数等价，作者/分类/标签/关键词/月/parentId/分页/大小写slug互不串值；空结果新增后失效；深页及超出缓存pageSize正常查询 |
| Spring Cache注解接入 | 经容器代理调用真实Service，验证Cacheable第二次不重复查询、CacheEvict在增删改提交后清理、Caching覆盖全部关联域；回滚不发布未提交值，同类内部调用不能冒充注解命中；验证Redis中实际条目和TTL，不只检查源码存在注解 |
| 当前鉴权 | 过期/撤销Token和禁用账号仍按原入口规则拒绝；ALL/SELF及锁后权限不从缓存读取；管理员Token不扩大PUBLIC；本人点赞、私密留言、订阅、后台详情及文件响应不进入公共缓存 |
| 关联失效 | 各类写事务后验证上表所有受影响业务，包含旧/新slug、字典清理导致的关联变化、修改作者昵称、评论祖先审核、RSS/地图所有子页与total；统计清理及UTC日/月边界不复用旧结果 |
| 写接口逐项覆盖 | 对照接口0.8.2逐行验证POST新增、PUT/PATCH更新、DELETE及状态写入后的清理；先预热所有受影响查询再执行写入，确认无旧值、错误total或旧slug，下一次读取回源重建，随后才命中；未发生变化的幂等写不跳过遗留保护恢复 |
| 副作用与计数 | 详情冷/热缓存都只在成功时加一次阅读，失败不计；采集POST不重复加文章阅读；列表/详情实时互动数不被缓存覆盖；热门榜和公开PV/UV仅在规定时间内延迟，排名与分数快照一致 |
| 并发及故障 | 旧快照回填遇到代次变化被拒；写保护期间旁路；并发写不误清标记；回滚、提交后Redis故障、进程中断遗留标记、Redis恢复不暴露旧PUBLIC数据；缓存降级不能绕过安全Redis失败 |
| 限流 | 每个新增入口的阈值前后边界、共享窗口、独立IP/用户维度、并发原子计数、TTL不被拒绝请求续期；换slug/关键词/日期/fingerprint不重置IP预算；登录成功也消耗总请求预算，AUTH_FAILED单独计失败；冷/热缓存、不同实例共享限制；429含Retry-After且无写入/消费/邮件/计数副作用 |

实现与运行说明同步维护；路由数量及历史测试记录只用于说明覆盖范围，缓存与限流行为按本节验收。

---

<a id="batch-contract"></a>

### 0.9 后台统一操作实现与验收要求

2026-11-01 已将 [API 1.22](API_ADMIN.md#admin-batch) 的 26 个管理动作落实为支持 1..100 项的统一入口，并移除对应的 26 个旧单条管理写路由。现有前端单条按钮以一项数组提交；创建、完整编辑、详情、本人设置和本人互动不变。新增用户批量启用、禁用、删除后统一入口共 38 个（含分类及其余 8 类资源状态切换），当前 HTTP 路由总数及多端独立路径见[接口索引](API_INDEX.md)，WebSocket 仍为 3 个。实际验证范围见运行说明。

#### 0.9.1 来源与范围

本轮只读核对 `D:/CodingFiles/Blog/DriftingLeaves-Website` 的 `Backend/docs/api.md`、`Backend/docs/implementation-api-contract-2026-10-27.md`、后台 Controller/Service 及 `Frontend-Admin/src/api`、`src/view` 的实际调用。后续实施契约未覆盖的批量细节，以实际代码和页面调用为证据；迁入时仍采用 V2 既有模型和规则。

| 可达业务依据 | 本次设计与取舍 |
| --- | --- |
| 旧 Article/ArticleCategory/ArticleTag、Message/ArticleComment、FriendLink、SocialMedia、Experience、Skill、Music、RssSubscription、Visitor、View、OperationLog 的批量删除及对应管理页面 | 保留这些列表的批量清理能力；文章普通删除改为 V2 回收，评论/留言采用 V2 完整分支物理删除；不移植旧 Query 中逗号连接的数字 ID |
| 旧 ArticleComment/Message 的 batchApprove、Visitor 的 batchBlock/batchUnblock 及页面按钮 | 审核沿用 V2 的 1通过/2驳回和逐条版本，访客限制沿用 V2 明确 blockedUntil，不沿用旧固定一天默认值 |
| V2 ArticleController 与 Articles.vue 已有发布、回收、恢复和永久删除动作 | 补齐对应批量入口，永久删除独立于回收，恢复保持下架，保留 delete/purge 各自范围 |
| V2 FileController、FileServiceImpl 与文件管理页 | 补批量文件清理，复用每项引用检查和存储失败恢复，不承诺跨文件对象回滚 |
| V2 SubscriptionController/changeStatus 和订阅管理页 | 补批量激活/退订，不跳过邮箱验证或账号状态检查 |
| V2 Role/Permission/Menu 的删除入口、管理页面、关联规则和授权规则 | 补批量删除；保留内置对象、引用约束、最后管理员、会话撤销和菜单叶子限制 |
| 旧 SystemConfig 批量删除，但 V2 仅维护 site/comment/message 三种白名单键 | 不迁入配置批量删除；主人资料是单例，也不增加批量设置 |

只补充已列出的同类目标管理动作，不增加批量创建、导入导出、跨资源通用 action、按筛选条件全量处理、后台作业或进度查询。本站用户仍无物理删除；用户角色和角色 grants 继续用原整体替换接口，不用批量接口同时改账号资料或授权。

#### 0.9.2 请求、权限与版本

- 精确路由、请求模型、成功响应和错误格式以 [API 1.22](API_ADMIN.md#admin-batch)为准。删除使用 POST `/batch-delete`，文章回收/恢复/永久删除使用独立动作路径，状态/审核/封禁/解封使用 PUT。入口只在 Admin 下增加，不开放 Blog/Home/Cv 或匿名批量写入口。
- 每次最多 100 个显式 ID；空、null、非法或重复 ID 直接 400，不静默忽略不存在目标、去重或截断。分支后代不占显式 ID 配额，也不能被 100 项上限截断。数组上限不保证分支删除只影响 100 行，界面确认必须说明会删除全部回复。
- 入口检查当前账号、原 Token、admin:access 和本次业务权限，锁等待后再次复核；多项权限分别计算范围。文章按 authorId、文件按 uploaderId、后台评论按所属文章 authorId 检查 ALL/SELF，范围外与不存在统一 404。全局资源沿用各单条规则，不把所有权限强制升级为 ALL，也不把必须 ALL 的留言/订阅/统计/展示资源放宽为 SELF。
- 不新增 `*:batch` 权限码，不新增角色、表或业务版本列；每个批量动作复用对应单条业务权限。获取版本的详情查询仍独立要求 query 权限，批量写响应只返回 ID 和新版本，不能顺带泄露 query 范围外详情。
- 原单条动作要求 If-Revision 才使用 `{items:[{id,revision}]}`。revision 使用同一详情版本、同一算法和同一锁内校验；不因请求同一目标状态而省略。通过权限/范围检查后，缺失/null 为 428，格式错 400，过期 412；一条不符则整批回滚。拒绝同时提交 If-Revision，避免错误地把一条版本用于全部资源。
- 评论/留言分支删除、文件、浏览记录及日志清理继续无版本，使用 `{ids:[...]}`；不能为了批量操作额外要求这些单条业务不存在的版本或详情接口。ID-only 模型不接收 revision。

#### 0.9.3 数据库整批事务与业务状态

除文件外，事务必须包住整批选中资源及关联写入、成功审计。不能在 Controller 循环调用已独立提交的单条 Service 后返回一个成功，也不能捕获单项业务异常后继续提交其余项。数据库死锁、锁超时或后半批失败时，前半批数据库变更与成功审计同样回滚。

锁类型和先后仍遵循 [13.5](#transactions)，不能仅按请求数组排序就改变已有锁层次。先在相应保护点锁定全部受影响集合，再完成全部授权、范围、存在性、版本和状态校验，最后写入；同层资源按主键数值升序，不按字符串字典序。锁前查询只定位，锁后使用当前已提交数据复核；响应的新版本按原请求顺序组装，不暴露锁顺序。

| 场景 | 必须保留的整批规则 |
| --- | --- |
| 文章状态/回收/恢复/永久删除 | 逐篇校验，不以第一篇的作者、权限、版本、回收状态或发布条件代替其余目标；恢复不公开，正常文章不能混入永久删除；清理的评论树和标签/点赞关联同事务，文件和历史浏览按原规则保留 |
| 分类/标签删除 | 清空文章分类或删除文章标签关联与字典删除同事务；关联变化影响文章聚合版本与依赖缓存，不能只删除字典域缓存 |
| 评论批量审核 | 不递归改写未选节点；与单条一致，子节点通过不自动通过隐藏祖先；公开读取继续按完整父链过滤，不能靠批量审核绕过隐藏分支 |
| 留言批量审核 | 持有 message 配置与完整父链，先计算所选节点的目标状态，按整批最终状态检查所有待通过节点的祖先；所选祖先也通过可共同提交，未选隐藏祖先仍阻止通过，不依赖数组或主键顺序；私密性不变 |
| 评论/留言批量分支删除 | 先验证全部显式 ID 在写入前均存在且有权限，再收集目标子树并求并集；父子混选不会因内部先后删除而出现伪 404；锁定并按子到父清理全部后代，保留祖先和兄弟，不改挂回复 |
| 订阅批量状态 | 先按用户 ID 升序锁操作者和全部所属用户，再锁订阅；激活逐项检查当前邮箱 verifiedAt 及账号启用；不批量确认邮箱、不写验证时间、不发送确认邮件，实际再激活才更换投递轮次 |
| 访客封禁与浏览明细清理 | 手动封禁固定记录上的可信 IP，拦截公开站点 API。旧标记只限制采集。仍有有效 IP 封禁的记录须先解封才能删除；访客删除保留明细并将 visitorId 置 null；浏览明细删除影响其 PV/UV，不反向扣文章累计阅读 |
| 用户批量启停/删除 | 先锁固定管理员保护行，再升序锁操作者及全部目标，整批校验存在性和用户整体版本；启停仅改 status，实际禁用和删除撤销目标会话；按最终结果保护最后管理员。删除遇文章/评论/文件/留言引用整批 409/RESOURCE_IN_USE，同事务清理相关绑定和额度，并保留友链、浏览及审计历史；单个删除也使用一项 items |
| 角色/权限批量删除 | 先固定管理员保护锁，再按数值升序锁操作者及所有受影响用户、角色/权限；按整批最终授权结果保护最后管理员。内置角色/固定权限拒绝删除，被菜单引用的权限拒绝；删除关联、会话撤销和授权缓存处理不能遗漏后半批目标 |
| 菜单批量删除 | 保护锁下按写入前整树校验每个目标都是叶子，有子节点整批 409，即使子节点也被选中；只删除目标及角色菜单关联，不隐式删除子树或接口权限 |
| 操作日志清理 | 仅清理显式目标；整批新增一条清理审计，不能被本次集合删除或递归审计；失败回滚清理并沿用失败审计规则 |

Redis 和数据库没有共同事务：角色/权限撤销或订阅轮次操作失败，数据库整批回滚，但已撤销的会话和已完成的 Redis 变化不承诺恢复。用户/角色/权限批次须在主动撤销会话前完成整批校验及权限复核；撤销后执行原定提交流程，不能再次把本次主动失效的操作者会话当成外部越权而导致必然回滚。外部并发撤权和锁等待期间的会话失效仍必须拒绝。

缓存复用 [0.8](#cache-contract) 与各单条写入影响域，在整批成功提交后统一失效；不能因绕过单条代理而漏掉 CacheEvict、事务感知清理或失败后的保护恢复，也不为每个目标重复清全域缓存。角色/权限/菜单关联变化同时影响相应用户或角色聚合版本。通知仅对本次真实状态转换登记，文章首次公开和留言实际审核通过都在整批提交后发送；失败不回滚业务、进程内投递不保证跨宕机送达的限制保持。文章通知按收件人有限并发，和留言回复通知共用并发名额；等待后重新检查PUBLIC与当前订阅轮次，不保证不同收件人的投递先后。验证码和订阅确认邮件仍同步返回SMTP发送结果。

批量审计沿用现有字段与脱敏边界，明确记录动作、业务权限、所选 ID 和涉及数量，不能只截取集合第一项充当全部目标；不保存登录 Cookie、原始请求体、正文、悄悄话、邮箱或存储路径。无单一目标时 targetId 为 null；实际 ID 集合放现有 operationData，字段白名单与 operationData 当前大小约束不变。普通整批事务成功记录一条批次审计；失败日志在整笔回滚后沿用现有独立审计规则。

#### 0.9.4 文件逐项事务与失败报告

文件批次在开始处理前完成请求结构及入口权限校验，失败使用普通 HTTP 错误且不执行删除。开始处理后按请求顺序，每项分别经真实 Service 事务完成本项权限、范围、引用检查、对象删除、元数据和审计提交；不使用包围全批的事务，不以同类内部调用冒充事务代理生效。

每项结果仅含 `id/httpStatus/code/msg`，成功和失败都保留输入顺序；已完成项不因后续失败回滚。仍有引用为 409，范围外/不存在 404，存储失败 503；按[文件删除规则](#file-consistency)提交后清理存储对象，503 时可按原 id 重试。业务或存储错误后继续处理其他项，身份/权限失效后停止后续写入并逐项返回相应 401/403；未执行的剩余项不能标记 OK。未预期单项异常用脱敏 500，不返回堆栈或虚构成功。连接中断、进程退出或结果未送达时，客户端仍须重新查详情确认各项实际状态。

HTTP 200 和外层 code=OK 只表示返回本批结果，不能代表每个文件成功；每项失败码沿用当前错误码，不增加通用 PARTIAL_SUCCESS 或新的异步任务协议。文件请求入口限流与单项事务审计分别保留，不重复产生整批成功审计来覆盖失败项。

#### 0.9.5 实施与验收

本次修改文档、后端实现、前端调用和受影响测试，不修改表结构或连接业务数据库。以下为实施验收要求，实际测试结果单独记入运行说明。

| 改动位置 | 实施和验证要求 |
| --- | --- |
| Controller、DTO、请求白名单及权限准入 | 逐项落实 29 个精确方法/路径；只收声明的模型，数组 1/100/101 边界、重复/null/数字 ID、未知字段/Query、错误 status/blockedUntil、单一 If-Revision 误用都需验证；无匿名或其他端旁路 |
| Service 接口/实现、Mapper/XML、事务 | 复用现有分层及业务校验；验证后半批不存在/越权/旧版本/状态冲突时前半批回滚、关联和成功审计共同回滚；多资源锁顺序、锁等待后会话/权限变化使用隔离设施验证，不连接业务库 |
| 身份、范围与授权 | 401/403/404 区分；ALL/SELF 混合、delete/purge 各自范围、query 与写权限独立；内置对象、菜单叶子、固定权限、整批最终管理员保护和会话撤销失败均覆盖 |
| 审核和分支清理 | 父子混选与输入逆序、跨文章、多层/重叠分支、隐藏祖先、私密留言；留言共同通过按最终状态检查，评论与留言保持各自单条差异；验证全部子回复及按子到父的删除顺序 |
| 文件逐项结果 | 已引用/越权/不存在/存储故障混合输入，响应顺序和逐项状态、成功项保留、失败项元数据恢复、处理中撤权、对象已删而数据库失败；用真实本地存储和隔离数据库验证本地边界，OSS 真实联调另行标明 |
| 通知、缓存、审计及 Redis | 预热单条写影响域后验证整批提交失效、失败不发布未提交值；真实状态转换才提交后通知；批次 ID 记录完整且脱敏，日志清理审计保留；Redis 已产生的副作用不伪装成随数据库回滚 |
| 管理端调用和文档 | 调用时收集选中 ID、逐条读取版本、展示操作及后代影响、永久删除不可恢复提示；冲突重新查询并让用户确认，文件展示逐项结果；不能在批次失败后自动降级逐条写入造成部分成功。同步维护路由实施标记和统计 |

限流沿用[现有限流表](API.md#request-protection)：对应单条业务已有窗口时，批量入口共享其预算，不按选中 ID 拆分或创建旁路窗口；整批在业务副作用前完成适用的限流检查，拒绝时返回 429/Retry-After 且不执行任何项。当前未列出的普通后台 CRUD 没有统一写限流，本次不虚构已有阈值，也不新增统一写限流、额外依赖或可配置批次模式。

---

<a id="models"></a>

## 12. 共享模型与状态

<a id="model-12-1"></a>

### 12.1 本人、身份与用户模型

| 模型/字段 | 类型、必填与约束 |
| --- | --- |
| Register.username | 必填 S(64)，设计决定仅 `[A-Za-z0-9_]{3,64}`；全库不区分大小写唯一 |
| Register.password | 必填 string，8..64 字符且 UTF-8 最多 72 字节，不 trim/截断；BCrypt 随机盐，成本上线前校准 |
| Register.nickname | 必填 S(64) |
| Register.email / emailCode | 邮箱必填、≤254字符、去首尾空白并转小写；REGISTER 邮件验证码必填六位数字，五分钟有效，校验一次即消费 |
| Login | 前后台账密登录：username:S(64)、password:string 均必填；密码同长度/字节边界 |
| EmailLogin | 前后台邮箱登录：email、六位 emailCode 均必填，分别消费 LOGIN / ADMIN_LOGIN 用途验证码；后台还检查 admin:access |
| AdminEmailCode | 仅必填 email，检查账号当前邮箱、启用状态和 admin:access 后发送后台验证码 |
| EmailChangeCode | email 必填，合法邮箱且 ≤254 字符；去首尾空白并转小写 |
| ProfilePatch | nickname?:S(64)（若给不能 null）；email?:S(254)?（合法邮箱、唯一，已绑定时不能清空）；emailCode?:六位数字字符串（更换或首次绑定时必填）；avatar?:URL?；intro?:S(500)?；至少提供昵称、邮箱、头像或简介中的一项。这里 `?` 在字段名表示可省略 |
| Me | userId:ID、username:string、nickname:string、email:string?、avatar:URL?、intro:string?、status:0或1、hasPassword:boolean、lastLoginTime:Time?、createTime:Time、updateTime:Time |
| OAuthBinding | source:S(32)、createTime:Time；只返回平台和绑定时间，不返回 uuid、oauthId、平台 Token |
| PasswordSet | newPassword:string 必填（同注册约束）；currentPassword:string 仅已有密码时必填，否则必须省略 |
| PasswordClear | currentPassword:string 必填，同密码约束 |
| Capabilities | roleCodes:string[]、permissionCodes:string[]、dataScopes:对象（权限码 → ALL或SELF）。只含当前有效授权，数组字典序；全局权限仍返回角色计算值，但无本人资源语义 |
| Session | expiresIn/user，完整约束见0.4；只在本站登录成功返回 |
| Provider | source:string、displayName:string；只列配置完整且启用的平台，不含应用凭据 |
| OAuthAuthorize | 请求仅operation:LOGIN或BIND；响应authorizationUrl:string、expiresIn:number（state有效秒数），平台/回跳地址由服务端配置 |
| OAuthExchange | 仅ticket:string必填，43位ASCII `[A-Za-z0-9_-]{43}`；结果使用下述OAuthResult联合响应 |

注册必须提供 email 和 REGISTER 用途的 emailCode，不收 avatar/roleIds/status；服务端固定启用并分配 member，仅返回 Me，不自动登录。系统不得返回 passwordHash/password_hash/salt，包括管理员接口。

本人和后台更新资料时，首次绑定或更换邮箱必须提交发送到新邮箱的六位验证码。换绑验证码按操作者、目标账号和新邮箱隔离，五分钟有效，每次校验即消费。缺失、错误、过期或已消费的验证码返回 400/EMAIL_CODE_INVALID。缺失验证码不消费已发送的验证码。邮箱大小写不影响是否为同一地址，仅修改其他资料无须验证码。账号邮箱验证仅用于本次绑定，订阅仍需单独确认。

用户名（账号）和邮箱分别保持全库唯一，按数据库排序规则判断；数据库唯一键拒绝写入后，一次检查两个字段，修改时排除目标本人。注册和后台新建账号的 409/UNIQUE_CONFLICT 必须区分“用户名已被使用”“邮箱已被使用”“用户名和邮箱均已被使用”，即使两个字段分别被不同账号占用也返回两项。errors 只包含对应的 username/email 及中文说明，不包含占用账号或原始输入；本人和后台修改邮箱沿用相同格式。写入失败整笔回滚，已消费的邮件验证码不恢复；前端直接展示 msg，不重复追加 errors，完整示例见[账号唯一冲突](API.md#user-unique-conflict)。

`OAuthResult` 为联合响应：LOGIN 只有 operation/session，BIND 只有 operation/binding。OAuth 票据和第三方 access_token 不得当成本站登录凭据。

<a id="model-12-2"></a>

### 12.2 用户、角色与权限模型

| 模型 | 完整字段与约束 |
| --- | --- |
| UserCreate | username、password、nickname 必填，同 Register；其余可选 email:string?、avatar:URL?、intro:string?（约束同 ProfilePatch）、status:0或1（默认1）；不接收 roleIds |
| UserUpdate | nickname:S(64)、email:string?、avatar:URL?、intro:S(500)? 均必填；emailCode 在更换或首次绑定时必填，规则同 ProfilePatch；username/密码/status不可改，状态仅走批量启用/禁用 |
| UserAdmin | Me 全部字段 + roleIds:ID[]（包含已分配但禁用的角色）+ lastLoginIp:string?、lastLoginLocation:string?（最近成功登录的完整 IP 和省市，仅后台用户管理返回，历史可空）；不含 OAuth uuid 或 Token |
| UserBatch | 启用、禁用、删除均复用 BatchRevisionRequest；各项使用用户详情版本。启停为 sys:user:update，删除为新增固定权限 sys:user:delete，不扩大 ADMIN_PERMISSIONS；内置 admin 显式授予，其他角色须另行授权 |
| UserRoles | roleIds:ID[] 必填，0..100 个、不重复、角色必须存在且启用；[] 清空；只能经此专用接口分配 |
| RoleWrite | roleCode:S(64)，`[a-z][a-z0-9_]{0,63}`；roleName:S(64)；description:S(255)?；dataScope:ALL或SELF；status:0或1。POST roleCode/roleName 必填，其余默认 null/SELF/1；PUT 除 roleCode/status 外均必填，roleCode 创建后不可修改，status仅走批量状态入口 |
| Role | roleId:ID、roleCode/roleName/description/dataScope/status（同上）、createTime:Time、updateTime:Time、permissionIds:ID[]、menuIds:ID[]；关联 ID 升序，含已授权但禁用项 |
| RoleGrant | permissionIds:ID[]、menuIds:ID[] 均必填，不重复，各最多1000；完整替换，不是增量 |
| PermissionWrite | permissionCode:S(100)，除 `admin:access` 外匹配 `[a-z][a-z0-9]*:[a-z][A-Za-z0-9]*:[a-z][A-Za-z0-9]*`（允许 deleteOwn）；permissionName:S(64)；module:S(32)，`[a-z][a-z0-9_]{0,31}`；description:S(255)?；status:0或1。POST 前三项必填，其余默认 null/1；PUT 除 permissionCode/status 外均必填，编码不可改，status仅走批量状态入口 |
| Permission | permissionId:ID + PermissionWrite 全字段 + createTime:Time、updateTime:Time |

UserCreate 分配空角色；需要角色时再调用 UserRoles，必须另有 assignRole 权限。公开注册分配 member 不受此后台流程影响。禁用用户即时撤销会话，重新启用不恢复旧 Token。roleCode、permissionCode、菜单编码、slug 等 ASCII 字段按区分大小写唯一键处理；同名 roleName 不唯一，不能作为授权依据。

<a id="model-12-3"></a>

### 12.3 菜单模型

`MenuWrite` 字段如下；POST 必填 parentId/menuCode/menuName/menuType，类型决定的字段也必填；其余默认见表。PUT 除 menuCode/status 外所有字段均必须出现；menuCode 创建后不可修改，status仅走批量状态入口。

| 字段 | 类型/默认 | 约束 |
| --- | --- | --- |
| parentId | ID? | null 根节点；D 的父为 D 或 null，M 的父为 D 或 null，B 的父必须为 M |
| menuCode | S(64) | ASCII `[A-Za-z0-9:_-]+`，区分大小写唯一 |
| menuName | S(64) | 展示文本 |
| menuType | D/M/B | D目录、M页面、B按钮 |
| routeName | S(64)?，默认null | ASCII `[A-Za-z][A-Za-z0-9_]*`；D/M 非空且唯一，B 必须 null |
| path | S(255)?，默认null | D/M 必须为以 `/` 起始的内部前端路径，ASCII、无 `..`/反斜线/协议/查询串/fragment，唯一；B null |
| component | S(255)?，默认null | D/M 必填，ASCII 组件注册白名单键；B null，不接远程 URL 或代码 |
| icon | S(64)?，默认null | 前端图标白名单键 |
| permissionId | ID?，默认null | D 设计决定为 null；M/B 为已存在的权限；不存权限码副本 |
| sortOrder | int32，默认0 | 有符号排序值，越小越前 |
| isVisible | 0/1，默认1；B默认0 | B 必须0，隐藏不撤权 |
| keepAlive | 0/1，默认0 | 仅 M 可为1，其余0 |
| status | 0/1，默认1 | 0禁用，1启用 |

`Menu` = menuId:ID + MenuWrite 全部字段 + createTime/updateTime:Time。`MenuNode` = Menu + permissionCode:string? + children:MenuNode[]。permissionCode 从字典取，目录为 null。树接口按 sortOrder ASC,menuId ASC 逐层排序。初始 SQL 的 Layout 等组件键属于将来前端注册约定，当前未实现；后端/前端必须维护一致白名单。

当前后端组件白名单与 SQL 种子一致：`Layout`；`content/{article,category,tag,comment,link,file,message,music,rss}/index`；`system/{user,role,menu,permission,config,log}/index`；`home/{profile,social}/index`；`cv/{experience,skill}/index`；`statistics/{overview,visitor,view}/index`（花括号表示枚举展开，提交时使用单个完整键）。图标白名单为 `document/setting/home/chart/folder/tag/chat/link/picture/music/mail/user/lock/menu/key` 中的单个键，或 null。组件键注册约定不代表对应后续业务已实现；前端新增注册键时需同步后端白名单。路径校验同时检查原始 ASCII URI 与解码后的内部路径，不接受控制字符或编码后的父目录、反斜线、协议、查询串及 fragment。

<a id="model-12-4"></a>

### 12.4 文章模型与状态

**所有前台读取统一使用 PUBLIC 条件**：`status=1 AND visibility=1 AND deleted_at IS NULL AND publish_time IS NOT NULL AND publish_time<=服务端当前UTC时间`。详情、列表、搜索、分类/标签筛选、归档、评论列表、点赞和文件文章上下文均如此，持有管理员 Token 不放宽前台过滤。隐藏分类不改变文章发布状态；前台分类列表和按分类筛选不暴露隐藏分类，文章仍可通过公开列表/详情读到，category 返回 null。非公开文章通过后台详情预览。

| 模型/字段 | 类型/必填/约束 |
| --- | --- |
| ArticleWrite.title | S(200)，必填，允许重复 |
| ArticleWrite.slug | S(200)，必填，同通用 slug；回收站仍占唯一键 |
| ArticleWrite.summary | S0(500)，POST可选默认空串；PUT必填，不能null |
| ArticleWrite.categoryId | ID?，POST默认null；PUT必填；非null必须存在（后台可选择隐藏分类） |
| ArticleWrite.coverUrl | URL?，POST默认null；PUT必填；本站文件按[文件与附件](API.md#group-11)公开资源约束 |
| ArticleWrite.articleType | 1原创/2转载/3翻译，POST默认1；PUT必填 |
| ArticleWrite.originalUrl | URL?，POST默认null；PUT必填；type=2/3必须非空，type=1可null |
| ArticleWrite.visibility | 1公开/2私密，POST默认1；PUT必填 |
| ArticleWrite.isTop | 0/1，POST默认0；PUT必填 |
| ArticleWrite.allowComment | 0/1，POST默认1；PUT必填 |
| ArticleWrite.markdownContent | string 必填，可空串用于草稿；设计决定 UTF-8 最多1MiB，发布必须非空白 |
| ArticleWrite.tagIds | ID[]，POST默认[]；PUT必填；最多20个、不重复、全部存在 |
| ArticleAdminSummary | articleId/authorId:ID、author:{userId:ID,nickname:string}、category:Category?、title/slug/summary、coverUrl:URL?、articleType、originalUrl:URL?、status:0/1/2、visibility:1/2、isTop/allowComment:0/1、viewCount/likeCount/commentCount:string、publishTime/deletedAt:Time?、createTime/updateTime:Time、tags:Tag[] |
| ArticleAdminDetail | ArticleAdminSummary + categoryId:ID?、tagIds:ID[]、markdownContent:string |
| ArticlePublic | articleId:ID、author:{userId:ID,nickname:string,avatar:URL?}、category:CategoryPublic?、tags:TagPublic[]、title/slug/summary、coverUrl:URL?、articleType、originalUrl:URL?、isTop/allowComment:0/1、viewCount/likeCount/commentCount:string、publishTime/createTime/updateTime:Time |
| ArticlePublicDetail | ArticlePublic + markdownContent:string、wordCount:string、readingMinutes:integer、prevArticle/nextArticle:ArticleNavigation?、relatedArticles:ArticleNavigation[]；派生规则见12.15，仅在PUBLIC复核及附件检查后返回Markdown源；不返回作者邮箱、后台状态或deletedAt |
| ArticleState | `{status:1或2}`，必填；不接收publishTime |
| Archive | month:string（UTC的YYYY-MM）、articleCount:string（该月PUBLIC文章数）；分页total为月份数，不是文章数 |

tags/tagIds 均按 tagId ASC；commentCount 只统计 status=1 且祖先均为1的节点，排除待审/驳回及被隐藏的后代；likeCount 按明细 COUNT，不维护表中不存在的副本。所有资源关联名称为当前资料，非历史快照。ArticlePublic 的 status 隐含已发布，不额外重复字段。

保存文章时按标签 ID 升序加共享锁并检查标签存在性，防止字典项在保存期间被删除。文章资料、正文、标签关联和附件引用在同一事务保存。PUT 的空 `tagIds` 清除全部文章标签关联，标签字典保留。任一标签不存在返回 `400/VALIDATION_ERROR`，整笔写入回滚。

正文仅接收 Markdown，拒绝客户端 htmlContent。CommonMark 渲染后由 jsoup 白名单清理，存可选 html_content 缓存；输出时保证符合当前清理规则，缓存不可信时重新清理。保留基本段落/标题/表格/代码/任务列表，禁止脚本、事件属性、iframe、任意 style 和危险 URL；外链加 noopener/noreferrer。评论为纯文本。本站资源引用规则见[文件与附件](API.md#group-11)；网页文章明确使用MdPreview解析原文并清理结果，原始Markdown/raw HTML不得绕过清理及附件权限；服务端独立生成安全HTML供RSS使用，不信任客户端生成的HTML。

设计决定：POST 固定创建 `status=0` 草稿，作者由登录用户设置；PUT 不收 status/publishTime/deletedAt/计数/authorId。状态只经专用接口变更：草稿0→发布1、发布1→下架2、下架2→发布1；重复目标幂等，无“重新变草稿”。首次发布写当前UTC publishTime，后续发布/编辑不覆盖，禁止未来发布时间/客户端定时发布。发布校验正文、转载来源、关联和可公开资源。修改当前已发布文章的正文/标题/可见性等内容，还须 `blog:article:publish` 并满足其范围，防止利用编辑绕过发布控制。

回收只改变 `deletedAt`，保留原状态、正文、标签关联、slug、评论、点赞和附件引用。已回收的目标仍须校验版本，成功时保留原回收时间。回收站禁止编辑和发布，可通过后台详情查询。恢复固定为 `status=2` 下架、`deletedAt=null`，保留首次 `publishTime`（从未发布过仍为 null）。重新公开须主动发布。回收或恢复时任一目标失败，整批写入回滚。

后台文章列表的详情弹窗与编辑回填共用 `GET /api/v1/admin/articles/{articleId}`，需要后台入口和 `blog:article:query`，按此权限的 ALL/SELF 范围查询。详情不依赖编辑或发布权限；不存在与超出 SELF 范围统一 404。在同一个只读事务中返回完整资料、正文、关联和 X-Revision，不增加阅读量、不修改文章。详情弹窗提供显式入口、加载及失败重试，关闭后取消未完成请求；正文与私密附件复用现有预览和鉴权读取规则。

### 状态操作的统一入口

分类之外，友链、音乐、社交链接、经历、技能、角色、权限和菜单统一使用各自 `/batch-status`；用户仅使用已有 `/batch-enable`、`/batch-disable`。单条操作提交一项，与批量操作共用版本、权限和失败规则。九类资料编辑 DTO 均不接受 status（含null），创建 DTO 保留原初始状态及校验。二值状态共用 BatchBinaryStatusDTO，友链独立使用0/1/2状态模型，不放宽文章、审核和订阅的1/2状态限制。

批量入口先检查全部目标，按数值升序加锁，状态 SQL 只写 status；同状态仍校验版本，没有实际变化不写入、不主动撤销会话。结果按请求顺序返回。角色/权限按整批最终状态保护最后管理员，先算完版本再去重撤销受影响会话；菜单保留结构保护锁和分支用户锁，不级联修改后代或改变独立接口权限；音乐展示前按全部文件→曲目加锁并复核文件权限、类型和可用性。详细路径、权限范围、事务与缓存见[新增状态入口](API_ADMIN.md#batch-links-status)。

菜单多选允许父节点参与状态修改，只有批量删除要求全部选择都是叶子。isVisible、keepAlive、文章置顶/评论开关及授权集合属于原资料或独立业务设置，本轮不新增批量变更。

<a id="model-12-5"></a>

### 12.5 分类与标签模型

| 模型 | 字段与默认值 |
| --- | --- |
| CategoryCreate | categoryName:S(64)、slug:S(100) 必填；description:S(255)? 默认null，sortOrder:int32 默认0，status:0/1 默认1 |
| CategoryUpdate | categoryName:S(64)、slug:S(100)、description:S(255)?、sortOrder:int32 均必传；description可null，不接收status |
| Category | categoryId:ID + CategoryCreate全字段 + createTime/updateTime:Time |
| CategoryPublic | categoryId:ID、categoryName:string、slug:string、description:string?、sortOrder:int32 |
| TagWrite | tagName:S(64)、slug:S(100) 均必填；POST/PUT相同 |
| Tag | tagId:ID + TagWrite全字段 + createTime/updateTime:Time |
| TagPublic | tagId:ID、tagName:string、slug:string |

分类展示状态只通过 `PUT /admin/categories/batch-status` 修改，使用 1..100 项逐条版本和统一目标 status（0隐藏/1展示）；单条也是一项 items。沿用更新权限、用户锁→升序分类锁、锁后权限复核、整批事务审计和分类依赖缓存失效；同状态也须检查版本，无变化不写入。编辑资料不修改 status，

`GET /blog/categories` 和 `GET /blog/tags` 的列表项在各自公开模型上增加 `articleCount`（十进制字符串），与按 slug 查询的公开文章数一致，零篇返回 `"0"`。

categoryName/tagName 各自按库排序规则唯一；slug 各自区分大小写唯一。分类展示不等于文章授权。标签无status，不凭空增加启停接口。

<a id="comment-rules"></a>

<a id="model-12-6"></a>

### 12.6 评论与点赞模型

| 模型 | 字段与约束 |
| --- | --- |
| CommentCreate | content:string 必填，trim 后1..2000字符纯文本；parentId:ID? 可选默认null；articleId仅取路径，userId取会话 |
| CommentPublic | location:string?、userAgentOs:string?、userAgentBrowser:string?（发布时地域、系统、浏览器，不含原始 IP/UA；未知时可空）；commentId/articleId:ID、parentId:ID?、author:{userId:ID,nickname:string,avatar:URL?}?、content:string、status:0/1/2（待审和驳回仅本人可见）、replyCount:string、createTime/updateTime:Time |
| CommentOwn | location:string?、userAgentOs:string?、userAgentBrowser:string?（同公开评论）；commentId/articleId/userId:ID、parentId:ID?、content:string、status:0/1/2、createTime/updateTime:Time；不含其他用户私人信息 |
| CommentAdmin | CommentOwn + author:{userId:ID,nickname:string,avatar:URL?}?、articleTitle:string、hasChildren:boolean/null（后台列表的直接回复标记，详情及对话为null）、replyTarget:{nickname,content}/null（直接目标昵称及最多120字符原文）、articleAuthor/siteAuthor/siteAdmin:boolean；作者关联保留 |
| CommentReview | `{status:1或2}` 必填；1通过，2驳回，无审核备注字段 |
| LikeState | `{liked:boolean,likeCount:string}` |


前台评论只读取 PUBLIC 文章。节点自身及所有祖先均须审核通过，或由当前有效会话用户本人发表；待审、驳回内容仅该节点作者本人可见，不因管理员身份放宽。列表、total、replyCount 按当前读者的可见范围计算，replyCount 统计当前读者可见的全部后代。祖先属于他人且未通过审核时，整支仍隐藏；本人可在“我的评论”查看自己的所有记录。匿名结果可使用共享公开缓存，带有效会话的列表直接查询，不将本人待审、驳回内容写入共享缓存。删除为物理删除，不生成占位。

公开评论采用整组分页：GET comments 不传parentId时仅根节点，按时间及ID倒序；传parentId时查询其全部可见后代，按时间及ID正序，返回相同Page。parentId必须是该文章的可见节点，其他情况404。响应保留真实直接parentId，replyTarget给出直接目标昵称及最多120字符原文，replyable要求当前记录及所有祖先通过审核。siteAuthor/siteAdmin按启用用户的有效角色展示，管理员同时显示本站作者。

本人评论列表补充 `articleTitle`、`articleSlug`、`rootParentId` 和 `page`。文章未达到 PUBLIC 条件时标题、slug 和页码均为 null。根评论的 `rootParentId` 为 null，回复返回根评论的字符串 ID。页码按当前登录用户可见的根评论倒序列表每页 10 条计算，目标未通过审核或父链不可见时为 null。

创建须同时满足：账号/权限有效、文章 PUBLIC、站点comment.enabled=true、文章allowComment=1；关闭评论返回409/STATE_CONFLICT，非PUBLIC文章返回404。parentId非null时要求同篇文章、节点status=1且祖先可见；跨文章/不存在父节点404，已变成不可回复状态409。已关闭评论禁止新增，不隐藏已有可见评论。待审或驳回评论无公开回复入口。parentId/articleId/userId创建后不可修改，故不能移动评论或构造环。

评论发表后不可修改，待审、通过和驳回均相同。原本人评论PUT接口已移除，详情路径PUT返回405。本人详情保留X-Revision响应头且不要求额外查询权限，非本人404；文章下架后仍可查询和删除。后台审核只改变状态，不修改原文。

状态：创建由服务端确定0待审或1通过：有效admin角色直接通过，有效author角色仅在评论自己的文章时直接通过，其余按reviewRequired决定；回复同样走评论创建并使用相同规则。免审不绕过发表权限、开关和父链可见性检查。后台可将0/1/2审核为1或2，同目标幂等。本人删除仅能选择自己的目标，后台管理删除按moderate独立范围检查；两者均在同一事务内物理删除目标及全部层级子回复，包括其他作者和任意审核状态的后代。按子到父顺序删除，不改挂回复；祖先和兄弟分支保留。成功200，目标不存在或重复删除404。审核驳回已通过父评论时隐藏整分支；恢复通过后重新计算可见回复。

<a id="model-12-7"></a>

### 12.7 友链和配置模型

| 模型 | 字段与校验 |
| --- | --- |
| LinkApplication | linkName:S(100)、url:URL 必填；avatar:URL?、description:S(255)? 默认 null，去首尾空白后为空按 null 处理 |
| LinkWrite | LinkApplication 字段及 sortOrder:int32，后台另接受可选的 applicantId:ID 或 null。POST 可省略 sortOrder 并另接受初始状态 status，二者默认 0。PUT 须提交全部五个站点资料及排序字段，状态使用独立入口 |
| Link | linkId:ID + LinkApplication 字段 + sortOrder:int32 + status:0 待审核、1 展示、2 驳回/下架 + createTime/updateTime:Time |
| LinkPublic | linkId:ID、linkName:string、url:URL、avatar:URL?、description:string?、sortOrder:int32 |
| AdminLink | Link + 只读 source + 可空的 applicant:{userId:ID,nickname:string}；见[响应字段](API_ADMIN.md#response-admin-link) |
| Config | configKey:string、configValue:object、description:string?、isPublic:0或1、updateTime:Time |
| ConfigWrite | configValue:object、description:S(255)?、isPublic:0或1，均必填；仅支持下表三种键及字段，不接受任意JSON结构 |

友链名称和 URL 均允许重复。URL 仅保存和展示。站点地址和头像使用最长 2048 字符的绝对 HTTP(S) 地址，拒绝凭据、控制字符及普通附件 API 路径。头像可用[公开展示图片](API_BLOG.md#display-image-content)地址。

博客提交和后台绑定共用 `applicant_id` 及其唯一约束。博客提交的账号取自会话，后台创建和编辑可设置绑定账号。本人查询和撤回以当前绑定为准，每个账号最多一条。解绑、改绑或删除友链释放原账号的申请名额，保留当日已用次数。账号删除后清空绑定，友链记录保留。详见[本人申请](API_BLOG.md#link-application-get)和[后台批量删除](API_ADMIN.md#batch-link-delete)。

创建友链时由服务端固定来源，博客提交为 `APPLICATION`，后台创建为 `ADMIN`。来源独立于申请归属和状态，删除账号后仍保留。来源无法确认的历史记录使用 `UNKNOWN`。

后台绑定与博客提交在同一个目标账号锁下检查名额。绑定不会扣减每日提交次数。版本包含当前绑定的账号 ID，来源和昵称不参与计算。查询和写入规则见[后台友链接口](API_ADMIN.md#admin-link-source)。

配置 JSON 为对象且最多 16KiB（UTF-8），属性外层和内部均拒绝未知字段。

| configKey | configValue完整形状 | 公开规则 |
| --- | --- | --- |
| site | `{title:S(100),description:S0(500),icp:S0(100),publicSecurityRecord:S0(100),startDate:date?}`，五项必填；startDate为合法YYYY-MM-DD或null | isPublic可为0/1；初始为1 |
| comment | `{enabled:boolean,reviewRequired:boolean}`，两项必填 | isPublic必须0；初始true/true，不向前端公开审核策略 |
| message | `{enabled:boolean,reviewRequired:boolean}`，两项必填 | isPublic必须0；初始true/true，关闭后保留历史查询、本人删除和后台审核 |

`reviewRequired=true` 表示默认待审（status=0），`false` 表示直接通过（status=1）。有效admin发表或回复评论、留言均免审；有效author仅在自己的文章下评论或回复时免审。角色已禁用时不参与免审判断，文章归属不能替代有效author角色。免审不放宽enabled、文章allowComment、发表权限、验证码、限流、父链可回复性和留言私密范围。客户端按创建响应的status展示结果；历史待审记录不自动变更，接口路径和请求/响应结构不变。规则对照见[接口文档](API_BLOG.md#discussion-review)。

不存数据库、Redis、SMTP、第三方App Secret或对象存储凭据；未知键404。不提供任意新增/删除配置键接口。comment/message.enabled关闭后保留历史内容；message开关规则见12.10。前台通过文章allowComment及新增失败反馈交互；服务端仍检查站点开关，不依赖前端按钮是否显示。

<a id="model-12-8"></a>

### 12.8 文件模型与读取响应

blog_file 没有独立的公开标志，不能仅凭fileId认为可匿名访问。第 11 章文件 HTTP 已接入文章真实引用与现有存储；当前默认启用OSS，新上传使用storageType=oss；本地目录仅用于临时校验及历史local对象。启用时必须完整提供OSS配置，缺失不回退本地；旧文件按各自元数据读取，不迁移历史对象，不提供多存储切换 API，也不把私有附件改成公开直链。

| 模型 | 字段与约束 |
| --- | --- |
| File | fileId/uploaderId:ID、originalName:string（1..255）、storedName:string（存储生成的文件名）、mimeType:string（≤100）、sizeBytes:string、storageType:"oss"（默认新上传）或"local"（显式关闭OSS或历史记录）、createTime:Time、previewUrl:string（后台内容接口）、publicImage:boolean（是否为公开展示图片）、usage:string（[用途代码](API_ADMIN.md#response-file)）、usages:string[]（兼容字段，只包含 usage） |
| Upload | multipart 含一个非空 file 和可选的单个 usage 文本部件；不接 uploaderId、文件路径、bucket、objectKey、isPublic |

单文件非空。PNG/JPEG/WebP 图片≤10MiB，MP3/WAV/OGG/FLAC 音频≤60MiB，UTF-8 LRC/TXT/JSON 歌词≤1MiB，单次 multipart≤61MiB。扩展名须与服务端识别的真实内容一致。图片先校验尺寸和像素数（宽高各≤10000、总像素≤2500万），再解码校验。默认开启 app.image.compress，输出 WebP，目标 500KiB，最长边 2560px，起始质量 0.9，WebP/JPEG 最低质量 0.3。输出也可配置为 PNG 或 JPEG。换格式或缩放后可使用比原文件更大的结果。输入已是目标格式且未缩放时，只采用更小的结果。关闭压缩则保留原字节，sizeBytes、MIME 和响应长度按实际存储内容计算，历史文件不重写。 音频检查容器及首个音频头，MP3 检查 ID3 后的 MPEG Layer III 帧，WAV 使用 JDK 音频解析，OGG 限 Vorbis/Opus。歌词拒绝空文本、非法 UTF-8 和除换行、回车、Tab 外的控制字符。LRC 须含有效时间标签，JSON 行结构见 12.11。暂不接收 PDF、SVG、HTML、脚本或压缩包。

原始文件名用于展示和搜索，移除路径分隔符/控制字符，结果空或>255报400；服务端生成ASCII object_key（≤512），按分类目录/随机文件名组织。PNG/JPEG/WebP存入image、音频存入audio、LRC存入lyric、TXT/JSON存入text目录；OSS对象键为专属前缀/分类/随机文件名，本地对象键为分类/随机文件名。normalize后的绝对路径必须仍位于上传根目录内，防目录穿越和符号链接越界。不接收旧版无分类目录的对象键。存储根目录不能被Nginx/静态资源映射公开。File模型的storedName只取对象键最后一段，不返回Bucket、完整对象键或磁盘路径。后台分页keyword最长255字符，按原始文件名或存储文件名的字面内容匹配，仍受上传者和MIME筛选限制。

成功内容响应为实际存储的文件字节（图片可能已压缩），非Result：`Content-Type`取服务端确认的MIME，文本附UTF-8 charset、`Content-Length`取实际字节数、`X-Content-Type-Options:nosniff`、`Content-Disposition:inline; filename*=UTF-8''...`安全编码文件名。读取以Spring MVC Resource响应支持Range：完整200、有效范围206（含Content-Range）、不可满足范围416；不支持分片或断点上传。文件响应`Cache-Control:no-store`，避免下架/私密后缓存绕过。业务失败仍返回对应HTTP的JSON Result；Range错误由Spring MVC处理。前端通过同源后台 API 获取内容，以临时object URL预览图片/音频，歌词以纯文本预览，不能把Token拼接进img URL。

<a id="model-12-9"></a>

### 12.9 站长资料、社交链接与简历模型

实施状态：第15章21个入口已使用真实SiteOwnerProfile/Social/Experience/Skill服务及Mapper/XML；公开资料与账号资料分离，后台逐操作检查ALL。站长资料首次设置使用既有管理保护锁串行空资源版本，再依次锁定操作者和固定资料行。图标键沿用已有菜单键并增加文档示例github，其他图标使用公开 HTTP(S) 图片地址。

新增Write/Create/Edit模型均为明确的字段白名单；本章写接口要求表中字段完整出现，可空字段用null清空。响应中的createTime/updateTime由数据库维护，不接收客户端值。Date使用合法YYYY-MM-DD，1000..9999年，与Time区分。

| 模型 | 完整字段与约束 |
| --- | --- |
| `SiteOwnerProfileWrite` | `nickname`:S(64)（公开昵称）；`tagline`:S0(100)（个人标签或一句话介绍）；`description`:S(500)?（公开简介，null清空）；`avatar`:URL?（公开头像，HTTP(S) 图片地址）；`website`:URL?（个人网站）；`publicEmail`:string&#124;null（≤254，合法联系邮箱；明确自愿公开，不自动读取登录邮箱）；`githubUrl`:URL?（GitHub主页）；`location`:S(100)?（自愿公开的所在地） |
| `SiteOwnerProfile` | `profileId`:ID（固定为1）；`nickname`:S(64)（公开昵称）；`tagline`:S0(100)（个人标签或一句话介绍）；`description`:S(500)?（公开简介，null清空）；`avatar`:URL?（公开头像，HTTP(S) 图片地址）；`website`:URL?（个人网站）；`publicEmail`:string&#124;null（≤254，合法联系邮箱；明确自愿公开，不自动读取登录邮箱）；`githubUrl`:URL?（GitHub主页）；`location`:S(100)?（自愿公开的所在地）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |
| `SiteOwnerProfilePublic` | `nickname`:S(64)（公开昵称）；`tagline`:S0(100)（个人标签或一句话介绍）；`description`:S(500)?（公开简介，null清空）；`avatar`:URL?（公开头像，HTTP(S) 图片地址）；`website`:URL?（个人网站）；`publicEmail`:string&#124;null（≤254，合法联系邮箱；明确自愿公开，不自动读取登录邮箱）；`githubUrl`:URL?（GitHub主页）；`location`:S(100)?（自愿公开的所在地） |
| `SocialWrite` | `name`:S(64)（社交平台或链接名称）；`icon`:string&#124;null（≤2048；公开 HTTP(S) 图片地址或前端注册图标键，禁止任意HTML）；`url`:URL（外部HTTP(S)目标链接，邮箱链接可使用经过校验的mailto:邮箱）；`sortOrder`:int32（越小越靠前）；POST还须提供初始status（0隐藏/1展示），PUT不接收status |
| `Social` | `socialId`:ID（社交链接ID）；`name`:S(64)（社交平台或链接名称）；`icon`:string&#124;null（≤2048；公开 HTTP(S) 图片地址或前端注册图标键，禁止任意HTML）；`url`:URL（外部HTTP(S)目标链接，邮箱链接可使用经过校验的mailto:邮箱）；`sortOrder`:int32（越小越靠前）；`status`:integer（0隐藏 1展示）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |
| `SocialPublic` | `socialId`:ID（社交链接ID）；`name`:S(64)（社交平台或链接名称）；`icon`:string&#124;null（≤2048；公开 HTTP(S) 图片地址或前端注册图标键，禁止任意HTML）；`url`:URL（外部HTTP(S)目标链接，邮箱链接可使用经过校验的mailto:邮箱）；`sortOrder`:int32（越小越靠前） |
| `ExperienceWrite` | `experienceType`:integer（0教育 1工作/实习 2项目）；`title`:S(200)（学校、公司或项目名称）；`subtitle`:S(200)?（专业、职位或项目角色）；`logoUrl`:URL?（公开 HTTP(S) 图片地址）；`content`:string（非空Markdown，UTF-8最多65535字节，与MySQL TEXT容量一致）；`startDate`:date（合法YYYY-MM-DD，1000..9999年）；`endDate`:date&#124;null（结束日期不得早于开始；null表示至今）；`sortOrder`:int32（越小越靠前）；POST还须提供初始status（0隐藏/1展示），PUT不接收status |
| `Experience` | `experienceId`:ID（经历ID）；`experienceType`:integer（0教育 1工作/实习 2项目）；`title`:S(200)（学校、公司或项目名称）；`subtitle`:S(200)?（专业、职位或项目角色）；`logoUrl`:URL?（公开 HTTP(S) 图片地址）；`content`:string（非空Markdown，UTF-8最多65535字节，与MySQL TEXT容量一致）；`startDate`:date（合法YYYY-MM-DD，1000..9999年）；`endDate`:date&#124;null（结束日期不得早于开始；null表示至今）；`sortOrder`:int32（越小越靠前）；`status`:integer（0隐藏 1展示）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |
| `ExperiencePublic` | `experienceId`:ID（经历ID）；`experienceType`:integer（0教育 1工作/实习 2项目）；`title`:S(200)（学校、公司或项目名称）；`subtitle`:S(200)?（专业、职位或项目角色）；`logoUrl`:URL?（公开 HTTP(S) 图片地址）；`startDate`:date（合法YYYY-MM-DD，1000..9999年）；`endDate`:date&#124;null（结束日期不得早于开始；null表示至今）；`sortOrder`:int32（越小越靠前）；`htmlContent`:string（安全渲染HTML） |
| `SkillWrite` | `name`:S(64)（技能名称）；`description`:S(500)?（技能描述）；`icon`:string&#124;null（≤2048；公开 HTTP(S) 图片地址或注册图标键）；`sortOrder`:int32（越小越靠前）；POST还须提供初始status（0隐藏/1展示），PUT不接收status |
| `Skill` | `skillId`:ID（技能ID）；`name`:S(64)（技能名称）；`description`:S(500)?（技能描述）；`icon`:string&#124;null（≤2048；公开 HTTP(S) 图片地址或注册图标键）；`sortOrder`:int32（越小越靠前）；`status`:integer（0隐藏 1展示）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |
| `SkillPublic` | `skillId`:ID（技能ID）；`name`:S(64)（技能名称）；`description`:S(500)?（技能描述）；`icon`:string&#124;null（≤2048；公开 HTTP(S) 图片地址或注册图标键）；`sortOrder`:int32（越小越靠前） |

站长资料固定profileId=1，公开联系邮箱单独维护。未设置资料时公开/后台GET返回data=null，后台GET仍提供空资源X-Revision，PUT以该版本首次创建。站长资料、社交、经历和技能均为全站资源，需要对应的ALL管理权限。社交url是通用URL规则的明确例外：允许mailto:后接单一合法邮箱，拒绝额外参数、控制字符；其他展示 URL 使用绝对 HTTP(S) 地址。

<a id="message-rules"></a>

<a id="model-12-10"></a>

### 12.10 留言模型、父链与悄悄话

实施状态：第16章10个入口与message配置行锁、完整祖先链、最早私密祖先接收者、本人归属SQL及分支物理删除已接通，发表后不支持编辑。通过提交后的提醒只取启用用户当前已确认激活的订阅邮箱，不含任何私密原文。公开整组分页沿用轻量父链读取方式，数据量使扫描不可接受时再演进查询。

| 模型 | 完整字段与约束 |
| --- | --- |
| `MessageCreate` | `parentId`:ID&#124;null（直接回复目标；根留言为null，回复创建后不可改）；`content`:S(2000)（去首尾空白后非空；Markdown保留原文内部空白）；`contentFormat`:integer（0纯文本 1Markdown）；`isSecret`:integer（0公开 1悄悄话；私密回复必须继承完整父链限制）；`notifyReply`:integer（0/1；见留言通知边界） |
| `MessageEdit`（仅后台创建回复使用） | `content`:S(2000)（去首尾空白后非空；Markdown保留原文内部空白）；`contentFormat`:integer（0纯文本 1Markdown）；`notifyReply`:integer（0/1；见留言通知边界） |
| `MessagePublic` | `messageId`:ID（留言ID）；`parentId`:ID&#124;null（直接回复目标；根留言为null）；`replyCount`:string（当前读者可见的全部后代数）；`author`:object&#124;null（当前用户公开资料）；`content`:string（原文）；`htmlContent`:string（安全渲染HTML；纯文本转义并保留换行）；`contentFormat`:integer（0纯文本 1Markdown）；`isSecret`:integer（0公开 1悄悄话）；`status`:integer（0待审核 1通过 2驳回）；`editedAt`:Time&#124;null（历史作者编辑时间，新留言为null）；`isOwn`:boolean（按当前会话计算，匿名恒为false）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC）；`location`:string&#124;null（发布时从可信IP解析的省市或国家；未知为null）；`userAgentOs`:string&#124;null（发布时的操作系统类型；未知、未知为null）；`userAgentBrowser`:string&#124;null（发布时的浏览器类型；未知、未知为null；不公开原始UA/IP） |
| `MessagePrivate` | `messageId`:ID（留言ID）；`parentId`:ID&#124;null（直接回复目标；根留言为null）；`author`:object&#124;null（当前用户公开资料）；`content`:string（原文）；`htmlContent`:string（安全渲染HTML；纯文本转义并保留换行）；`contentFormat`:integer（0纯文本 1Markdown）；`isSecret`:integer（0公开 1悄悄话）；`status`:integer（0待审核 1通过 2驳回）；`editedAt`:Time&#124;null（历史作者编辑时间，新留言为null）；`isOwn`:boolean（按当前会话计算，匿名恒为false）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC）；`notifyReply`:integer（0不通知 1请求回复通知；不是邮箱验证凭据）；`location`:string&#124;null（发布时从可信IP解析的省市或国家；未知为null）；`userAgentOs`:string&#124;null（发布时的操作系统类型；未知、未知为null）；`userAgentBrowser`:string&#124;null（发布时的浏览器类型；未知、未知为null；不公开原始UA/IP） |

MessagePublic另含replyCount:string，表示当前读者可见的全部后代数量，无回复为"0"，与展开该留言后的分页total一致；replyTarget给出直接目标昵称及最多120字符原文，replyable要求自身和全部祖先通过审核，siteAuthor/siteAdmin按有效角色展示。MessagePrivate不新增公开计数；后台列表、详情及对话补充replyTarget和siteAuthor/siteAdmin，本人及写入响应分别为null和false，不扩大本人读取范围。

本人留言列表补充 `rootParentId` 和 `page`。根留言的 `rootParentId` 为 null，回复返回根留言的字符串 ID。页码按当前登录用户可见的根留言正序列表每页 10 条计算，目标未通过审核或父链不可见时为 null。其他使用 MessagePrivate 的接口中两项均为 null。

留言状态0待审核、1通过、2驳回，与评论一致。前台创建根留言和回复时，有效admin角色直接通过，其余按message.reviewRequired决定；免审不绕过发表权限、开关、私密范围和父链检查。公开查询使用parentId整组分页，每页1..50；默认根节点，提供parentId时合并其全部可见后代，根及回复按时间和ID正序，不一次返回整棵树正文。父关系创建后不可改，父链不可有环；rootId、parentNickname和管理员标志不作为可写字段或数据库副本。author仅公开昵称/头像，不返回登录邮箱、IP、UA。isOwn只由有效会话与原user_id计算，不能作为服务端唯一授权依据。

后台列表接口省略parentId时仍对全部层级记录按createTime DESC、ID DESC平铺分页。正ID的直接回复查询继续兼容，hasChildren表示有可查询的子记录。评论仍按当前query权限的ALL/SELF文章作者范围，留言仍要求query的ALL；不存在或范围外404。

**管理端交互。** 评论和留言表格均省略parentId，各层级记录按接口顺序平铺。通过顶部审核状态下拉框和“查询”提交筛选，表头复选框只选本页记录，详情以弹窗查看。写入后保留已提交筛选和页码，未提交的表单输入不用于刷新。留言保留行内回复。

后台只读对话入口为GET /admin/comments/{id}/conversation及GET /admin/messages/{id}/conversation：id可为任意深度选中记录，先找主记录，再合并整组回复；仅接受page（可选1..100000）和pageSize（默认20，1..50）。未传page时定位选中回复所在页，显式page时正常翻页。响应为root及标准page/pageSize/total/totalPages/records；回复按createTime ASC、ID ASC，total不含root，只有当前页读取正文。根及回复保留真实parentId、回复目标摘要和有效身份；后台可查询未通过及私密分支，私密内容不进入公开响应。原详情X-Revision、批量审核版本、独立操作权限、留言回复父链及整分支删除规则不变，无数据库迁移。



悄悄话归属从父链推导：根私密留言的线程接收者是该根user_id；在公开线程新建私密分支时，接收者是最早私密节点的user_id。前台读取私密节点及其后代仅允许该接收者与节点作者本人，父链仍需逐层可见；管理者必须通过后台入口，满足admin:access及当前query/review/moderate权限的ALL范围后读取或操作，不因携带管理员Token放宽前台过滤。后台回复的user_id始终是实际操作人，不冒用原作者；原私密发起者可以沿同一私密祖先读取审核通过的后台回复。回复不能借isSecret=0放宽祖先私密限制；前台发起的回复统一继承私密祖先标记。本人待审/驳回记录可从本人列表读取，不代表匿名可见，不能借可见后代泄露隐藏祖先原文。

留言发表后不可修改，正文、格式、通知意愿、私密性和父关系均保留创建时的值；待审、通过和驳回状态一视同仁。原本人留言PUT接口已移除，详情路径PUT返回405；editedAt只保留历史值，新留言为null。本人删除先核对目标归属，后台删除要求moderate的ALL；均在同一事务内按子到父顺序物理删除目标及全部层级子回复，包括其他作者、私密和任意审核状态的后代。祖先和兄弟分支保留，不改挂父节点；成功200，目标不存在或重复删除404。通过私密节点不将其改成公开。

notifyReply仅表示通知意愿，不能证明sys_user.email已验证。当前账号体系没有登录邮箱验证状态；只有该用户存在status=1且verifiedAt非空的邮件订阅时，才能使用其已确认邮箱发送不含私密原文的回复提醒，否则跳过，不把登录邮箱当收件地址。审核实际转为通过并提交后再发送；发送失败不回滚已发布留言，不声称邮件与MySQL同事务。新文章邮件仅向启用用户的已激活订阅发送，首次发布提交后触发；下架后重发、普通编辑不重复推送。

留言版本只包含userId、parentId、content、contentFormat、isSecret、notifyReply、status、editedAt；排除展示用户资料与审计时间。创建/后台回复先锁message配置，再按祖先至目标顺序锁留言，锁后重查完整可见性与版本；同一线程的审核/删除采用相同父链锁顺序；删除还锁住全部待删后代并复核原会话和权限。message.enabled=false拒绝新增/回复，保留历史阅读、本人删除及后台审核。

<a id="model-12-11"></a>

### 12.11 音乐模型

实施状态：播放列表与后台元数据维护已接入共用文件上传；音频、封面、歌词支持受管读取路径或外部HTTP(S)地址。歌词组合、无符号32位整数秒及文件类型实际校验，不抓取或删除外部媒体。

| 模型 | 完整字段与约束 |
| --- | --- |
| `MusicWrite` | `title`:S(200)（曲目标题）；`artist`:S(200)?（作者或歌手）；`durationSeconds`:integer&#124;null（0..4294967295秒，未知为null）；`coverUrl`:URL?（外部HTTP(S)封面）；`audioUrl`:URL（外部HTTP(S)音频URL；保存不触发服务端下载）；`lyricUrl`:URL?（歌词URL；无歌词时为null）；`lyricType`:string&#124;null（lrc/json/txt；必须与lyricUrl同时为空或同时非空）；`sortOrder`:int32（越小越靠前）；POST还须提供初始status（0隐藏/1展示），PUT不接收status |
| `Music` | `musicId`:ID（音乐ID）；`title`:S(200)（曲目标题）；`artist`:S(200)?（作者或歌手）；`durationSeconds`:integer&#124;null（0..4294967295秒，未知为null）；`coverUrl`:URL?（外部HTTP(S)封面）；`audioUrl`:URL（外部HTTP(S)音频URL；保存不触发服务端下载）；`lyricUrl`:URL?（歌词URL；无歌词时为null）；`lyricType`:string&#124;null（lrc/json/txt；必须与lyricUrl同时为空或同时非空）；`sortOrder`:int32（越小越靠前）；`status`:integer（0隐藏 1展示）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |
| `MusicPublic` | `musicId`:ID（音乐ID）；`title`:S(200)（曲目标题）；`artist`:S(200)?（作者或歌手）；`durationSeconds`:integer&#124;null（0..4294967295秒，未知为null）；`coverUrl`:URL?（外部HTTP(S)封面）；`audioUrl`:URL（外部HTTP(S)音频URL；保存不触发服务端下载）；`lyricUrl`:URL?（歌词URL；无歌词时为null）；`lyricType`:string&#124;null（lrc/json/txt；必须与lyricUrl同时为空或同时非空）；`sortOrder`:int32（越小越靠前） |

lyricUrl与lyricType必须同时为null或同时非null，类型只允许lrc/json/txt；是否有歌词由URL判断。播放列表只返回status=1，sortOrder ASC,musicId ASC。三个媒体字段允许外部HTTP(S)资源，或规范路径 `/api/v1/blog/music/files/{fileId}/content`；配置为本站origin的相同绝对地址保存为该相对路径。其余本站附件路径、磁盘路径和脚本均拒绝，服务器不下载或代理探测外部URL。表中音乐媒体字段是上述规则的URL特例。删除曲目只删除元数据，文件仍由文件管理清理。

上传使用 `POST /admin/files` 和 `blog:file:upload` 权限。管理端上传音乐封面、音频、歌词时分别传 `MUSIC_COVER`、`SONG`、`LYRIC`。支持格式、MIME 和大小见 12.8。上传响应的 `previewUrl` 是需后台会话的后台原文件接口。管理端上传成功后把 fileId 组成上述音乐路径填入表单，保存曲目时才建立引用。未保存或已替换的上传文件可从文件管理手动清理。

保存受管引用先锁操作者，再升序锁所引用文件，最后锁音乐（创建时直接插入）。锁后复核原Token、音乐操作的ALL权限、文件query的独立ALL/SELF范围，以及封面为图片、音频为audio、歌词扩展名与lyricType一致、存储对象可用。原有If-Revision、事务、审计和播放列表缓存失效保持。文件删除在持文件锁时检查全部状态的音乐三个字段和原有全部文章引用，仍引用返回409/RESOURCE_IN_USE，包括隐藏音乐。

新增 `GET /blog/music/files/{fileId}/content`，不接受查询参数或请求体。只在至少一首status=1曲目实际引用该路径时匿名读取；文件锁早于音乐行锁。没有公开引用（含仅隐藏引用）、越界或缺失统一404/NOT_FOUND，存储故障503。管理员Token不会放宽公开条件；隐藏文件预览使用既有 `GET /admin/files/{fileId}/content`，独立检查文件query及上传者范围。共享文件仍被其他展示曲目引用时保持公开。

前台原生audio播放受管或外部音频；打开播放面板后匿名加载歌词，切歌或关闭面板取消请求。LRC支持多时间标签、毫秒和offset（正值提前）；JSON形状为 `[{"time":0,"text":"歌词"}]`，time为非负有限秒数；TXT保留全文。JSON/LRC按时间展示当前行，TXT按纯文本展示。外部歌词同样要求UTF-8且≤1MiB，并需外站允许浏览器CORS；失败显示错误与重试，不影响音频播放。

<a id="model-12-12"></a>

### 12.12 邮件订阅与票据模型

实施状态：第18章11个入口已实现；订阅状态写事务、独立Redis申请/投递轮次、一次性确认与幂等退订、真实SMTP边界及PUBLIC XML均已接通。SMTP默认关闭，未配置或传输失败明确503，待验证数据可重发恢复。XML不依赖邮箱订阅。

| 模型 | 完整字段与约束 |
| --- | --- |
| `Subscription` | `subscriptionId`:ID（订阅ID）；`email`:string（订阅邮箱，≤254；服务端trim并转小写）；`status`:integer（0待验证 1已订阅 2已退订）；`verifiedAt`:Time&#124;null（当前邮箱验证成功时间）；`subscribeTime`:Time&#124;null（最近激活时间）；`unsubscribeTime`:Time&#124;null（最近退订时间）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |
| `SubscriptionAdmin` | `userId`:ID（所属本站用户）；`subscriptionId`:ID（订阅ID）；`email`:string（订阅邮箱，≤254；服务端trim并转小写）；`status`:integer（0待验证 1已订阅 2已退订）；`verifiedAt`:Time&#124;null（当前邮箱验证成功时间）；`subscribeTime`:Time&#124;null（最近激活时间）；`unsubscribeTime`:Time&#124;null（最近退订时间）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |

status为0待验证、1已订阅、2已退订。每用户一条，待验证和已订阅记录独占规范化邮箱。退订释放邮箱占用并保留原地址，普通退订可保留验证记录。重新申请进入待验证时清空verifiedAt/subscribeTime/unsubscribeTime；激活必须有当前邮箱验证时间和订阅时间，unsubscribeTime=null。昵称读取用户公开资料，不复制旧nickname列。任何请求都不能写userId/verifiedAt/审计时间，后台状态接口也不能更换邮箱或跳过验证。

本人申请接口的email必填，仅允许当前登录用户的账号邮箱。前端固定只读展示 `sys_user.email`；服务端锁定用户后读取账号邮箱并trim转小写，请求邮箱同样规范化后不一致返回400/VALIDATION_ERROR，账号邮箱为空返回409/STATE_CONFLICT，均不写订阅或发信。保存及发信使用服务端账号邮箱，不能用请求改成其他地址。本人或管理员更换账号邮箱时，在保存账号的事务内将旧订阅置为已退订并清除验证时间，原邮箱停止投递。新邮箱须重新申请并确认。确认票据时还须核对当前账号邮箱，已变化的旧邮箱票据返回400/SUBSCRIPTION_TICKET_INVALID。账号邮箱不等于订阅已确认，仍保留独立的邮件确认、重发与退订机制。

确认链接使用固定前端完成页 `#confirmTicket=<opaque>`，前端读fragment后立即清除，通过同源博客 API 提交 JSON 票据。票据24小时有效，Redis中只绑定本次申请的用户、订阅ID、邮箱与申请版本。申请版本是Redis生成的随机标识，按用户保存当前有效值，重发时原子替换，不能仅靠毫秒updateTime区分申请；过期、复用、版本或身份不符统一400/SUBSCRIPTION_TICKET_INVALID，不泄露具体原因。锁用户及订阅后原子消费票据，再提交数据库；数据库失败时需要重新申请，不用额外表伪造跨Redis/MySQL事务。申请/重发按账号与可信IP限流，SMTP或Redis失败503，待验证数据可保留，不能回复已激活。申请/重发共用每用户+可信IP每60秒5次限流，创建留言为每用户+可信IP每60秒10次。相同已激活邮箱的PUT不再发确认邮件。

邮件退订票据30天有效，Redis绑定订阅ID、邮箱、verifiedAt、本轮subscribeTime，只允许退订该记录；有效票据可重复调用保持幂等。邮件链接由固定前端页面读取fragment并让用户确认，再POST退订；GET不修改订阅。重新申请/换邮箱/再激活或删除记录后，旧轮次票据失效。服务端不向本人状态接口或后台列表返回票据，不在访问日志中记录票据。实名登录只用于本站身份，邮箱确认不创建会话、不改变登录邮箱或角色。XML Feed独立于邮箱订阅，公开阅读不需要票据。

订阅列表和详情暴露邮箱，仅ALL后台管理或本人可读；不保留旧无分页全量订阅邮箱接口。订阅写操作锁当前用户与对应订阅，唯一冲突整笔409，不把相同邮箱自动转移到另一账号。X-Revision覆盖userId/email/status/verifiedAt/subscribeTime/unsubscribeTime；重复相同状态不覆盖时间。

<a id="analytics-rules"></a>

<a id="model-12-13"></a>

### 12.13 访问统计、报表与时间口径

实施状态：第19章14个入口已接通可信Origin/最长站点路径前缀核验、PUBLIC规范slug核验、访客与明细同事务、限制/到期/清理及UTC报表。可信客户端 IP 用于离线地域查询，访客和浏览明细保存完整 IP，仅具备相应 ALL 查询权限的后台可见；来源URL和页面路径剔除全部query/fragment。

| 模型 | 完整字段与约束 |
| --- | --- |
| `TrackingResult` | `recorded`:boolean（数据库成功记录本次浏览后为true，不返回访客会话） |
| `Visitor` | `visitorId`:ID（统计访客ID，不是登录身份）；`fingerprint`:string（ASCII统计标识，不可作为鉴权凭据）；`ipAddress`:string&#124;null（最近完整 IP，仅后台可见；旧脱敏值不能还原）；`userAgent`:string&#124;null（≤1024，最近User-Agent）；`country`:string&#124;null（国家）；`province`:string&#124;null（省份）；`city`:string&#124;null（城市）；`totalViews`:string（当前保留的关联浏览明细条数，所有站点合计，无明细为"0"；清理明细后减少，不参与X-Revision）；`isBlocked`:integer（数据库封禁标记0/1；实际生效还需检查blockedUntil）；`blockedUntil`:Time&#124;null（封禁结束，已封禁且null表示永久）；`firstVisitTime`:Time（首次访问时间）；`lastVisitTime`:Time（最近访问时间）；`createTime`:Time（创建时间，UTC）；`updateTime`:Time（最后更新时间，UTC） |
| `PageView` | `viewId`:ID（浏览记录ID）；`visitorId`:ID&#124;null（统计访客，清理后可空）；`userId`:ID&#124;null（采集时服务端确认的本站用户，匿名或清理后为空）；`articleId`:ID&#124;null（通过公开文章与规范路径核验的文章ID）；`siteCode`:string（home/blog/cv）；`pagePath`:S(2048)（不含敏感查询参数的规范路径）；`pageTitle`:S(200)?（页面标题）；`referer`:URL?（已脱敏的来源URL）；`ipAddress`:string&#124;null（完整 IP，仅后台可见；旧脱敏值不能还原）；`userAgent`:string&#124;null（≤1024）；`viewTime`:Time（采集时间） |
| `PublicStatistics` | `articleCount`:string（PUBLIC文章数量）；`categoryCount`:string（可展示且至少含一篇PUBLIC文章的分类数）；`tagCount`:string（至少关联一篇PUBLIC文章的标签数）；`pageViewCount`:string（blog站点保留浏览明细条数；不等于累计文章阅读数）；`todayPageViewCount`:string（UTC当日blog浏览明细数）；`visitorCount`:string（blog浏览明细中不同非NULL visitorId数量） |
| `AdminStatistics` | `pageViewCount`:string（筛选日期内保留浏览明细条数）；`visitorCount`:string（筛选日期内不同非NULL visitorId；不按IP或账号去重）；`newVisitorCount`:string（firstVisitTime在日期区间且符合站点访问条件的访客数）；`articleCount`:string（当前未回收文章数，不受访问日期筛选）；`publishedArticleCount`:string（当前PUBLIC文章数）；`commentCount`:string（当前评论数，含待审/驳回）；`messageCount`:string（当前留言数，含私密/待审/驳回）；`pendingCommentCount`:string（当前status=0的评论数）；`pendingMessageCount`:string（当前status=0的留言数） |
| `ViewTrend` | `date`:date（UTC周期起始日，区间内补零）；`granularity`:string（day/month/year）；`pageViewCount`:string（该周期浏览明细条数）；`visitorCount`:string（该周期不同非NULL visitorId数） |
| `VisitorTrend` | `date`:date（UTC周期起始日）；`granularity`:string（day/month/year）；`newVisitorCount`:string（该周期首次访问的访客数）；`cumulativeNewVisitorCount`:string（仅所选区间内从begin累计的新访客数；不是全历史总量） |
| `ProvinceMetric` | `province`:string&#124;null（最新访客省份；null表示未知）；`visitorCount`:string（区间内访问的不同非NULL visitorId数） |
| `ArticleViewMetric` | `articleId`:ID（未回收文章ID）；`title`:string（当前标题）；`slug`:string（当前slug）；`pageViewCount`:string（日期范围内文章浏览明细数，不是view_count累计值） |

analytics/page-views是公开采集入口，不颁发Token或可信身份。fingerprint是浏览器随机统计标识，可伪造；不用于账号封禁、内容归属或恢复旧内容。siteCode 必须与调用端一致，并通过 Origin 和站点规范路径检查。只有博客的公开文章详情路径可以携带与 slug 对应的 articleId，传 null 时仍检查路径对应的文章是否公开。其他路径的 articleId 必须为 null。博客仅在提供 X-Expected-User-Id 时读取并核验有效登录 Cookie。Home 和 Cv 始终匿名。IP、UA 和访问时间由服务端读取。pagePath与referer存储前剔除query及fragment，不能写入凭据。事务写入访客及一次浏览后返回 recorded=true。旧统计标识封禁只影响采集，手动 IP 封禁同时限制公开内容读取。

PV是保留的page_view条数；UV是所选区间内不同非null visitorId数量，不能把IP、session或sys_user计数当成同一指标。删除访客将关联置null，会使UV减少，PV不变；删除浏览明细改变基于明细的报表；不反向扣减blog_article.view_count。文章详情成功读取每次原子增加view_count，独立采集POST只写明细，避免一页计两次累计阅读。封禁统计标识仅约束采集入口，不承诺阻止伪造者阅读网站。

报表begin/end为UTC自然日，必须同时出现或同时缺失；缺失默认UTC今天，显式区间含两端且最多10年（end须早于begin加10年），end=9999-12-31使用仅上限不外溢的条件。明细查询begin/end为UTC Time，半开区间[begin,end)，两者都传时begin<end。province为访客最新所在地，不是历史地理快照。趋势返回数组对象，不沿用旧逗号拼接数列；趋势区间含首尾最多367天时按日，超过367天且不足3年时按月，3年至10年时按年；按月、年在SQL中直接聚合，UV在每个周期内去重，不能累加每日UV。ViewTrend与VisitorTrend新增granularity（day/month/year）；date为周期起始日，首尾周期仅统计所选日期范围，缺失周期补字符串0。newVisitorCount按first_visit_time；cumulativeNewVisitorCount仅在当前选区间累加。所有BIGINT/计数为十进制字符串。

统计时间段只影响访问数据；后台总览的文章、评论、留言及待审计数为当前快照。公开统计只汇总PUBLIC内容和blog访问数据，不公开草稿、私密文章、未审核互动或访客原始字段。后台文章区间排行来自page_view，不同于热门榜按候选文章累计阅读/点赞排序。

<a id="model-12-14"></a>

### 12.14 操作日志模型

| 模型 | 完整字段与约束 |
| --- | --- |
| `OperationLog` | `logId`:ID（操作日志ID）；`userId`:ID&#124;null（操作人；物理清理后为空）；`operationType`:string（≤32，ASCII操作类型）；`operationTarget`:string（≤100，ASCII模块或资源）；`targetId`:ID&#124;null（目标数字ID，其他情况为空）；`permissionCode`:string&#124;null（本次检查的权限码快照）；`result`:integer（0失败 1成功）；`errorMessage`:string&#124;null（≤500，脱敏错误摘要）；`ipAddress`:string&#124;null（操作IP）；`operationTime`:Time（操作时间）；`selectedCount`:string&#124;null（共用批量接口时选中的目标数） |
| `OperationLogDetail` | `logId`:ID（操作日志ID）；`userId`:ID&#124;null（操作人；物理清理后为空）；`operationType`:string（≤32，ASCII操作类型）；`operationTarget`:string（≤100，ASCII模块或资源）；`targetId`:ID&#124;null（目标数字ID，其他情况为空）；`permissionCode`:string&#124;null（本次检查的权限码快照）；`result`:integer（0失败 1成功）；`errorMessage`:string&#124;null（≤500，脱敏错误摘要）；`ipAddress`:string&#124;null（操作IP）；`operationTime`:Time（操作时间）；`operationData`:object&#124;null（按业务方法参数名组织的操作数据，登记的业务字段保留完整原值，不掩码或截断；历史未记录时为null） |
| `OperationLogType` | `code`:string（唯一 ASCII 类型码）；`label`:string（中文名称）；`tone`:string（`success`、`primary`、`warning`、`danger` 或 `info`） |

Web 管理端与安卓端从[操作类型字典](API_ADMIN.md#operation-log-types)读取筛选项和中文名称。列表和详情用保存的 `operationType` 匹配字典，未知类型原样展示，Web 标签使用 `info`。列表按类型码精确筛选。操作类型枚举按接口返回顺序声明，`@OperationLog` 使用枚举值。新增或修改类型时同步更新字典测试，批量类型需明确关联只选一条时写入的单条类型。

仅服务端写日志，记录实际会话操作人、模块、动作、目标、权限码快照和结果；不接受客户端创建、修改日志。列表不返回操作数据，详情向具有sys:log:query及ALL范围的管理员返回operationData JSON对象或null。服务端按明确登记的业务字段记录参数快照，正文、邮箱等业务值完整保留；配置对象仅记录site/comment/message声明的业务键，上传只记录文件名、类型和字节数。密码、授权头、OAuth code/state/ticket、RSS票据、密钥、文件二进制、原始SQL或异常堆栈不进入日志。删除账号时清除日志中的 user_id，保留日志；日志不承担授权凭据作用。

日志为不可编辑记录，查询和删除不需要X-Revision；清理需sys:log:delete+ALL，删除行为追加一条新的审计，不递归记录写日志本身。业务成功日志随数据库变更同事务写入；业务失败回滚后另行写失败日志，不能用已回滚事务保存失败记录。带OperationLog注解的后台写方法统一记录业务参数快照，成功日志写入失败使业务回滚，回滚后由独立虚拟线程事务记录失败；成功与失败使用同一份参数快照。尚未进入业务写方法的参数绑定/校验/HTTP权限拒绝不产生该业务审计。

失败审计在进程内异步投递，数据库或进程故障可能导致记录未保存。写入异常时，进程日志的诊断字段仅含操作、资源、目标 ID、异常类型及可用的 SQLState。数据库审计记录的 `errorMessage` 单独保存业务白名单错误码。

查询、详情和清理使用独立响应模型。列表从 operationData 提取 selectedCount，详情原样返回已保存数据，历史 null 不补造。共用批量接口的操作按选中数量记录类型，一条记录单条类型，多条记录 `batch-*`。清理写入新的审计记录，与删除一起提交；不开放客户端写日志。

<a id="model-12-15"></a>

### 12.15 文章导航、推荐与热门榜

| 模型 | 完整字段与约束 |
| --- | --- |
| `ArticleNavigation` | `articleId`:ID、`title`:string、`slug`:string；仅PUBLIC文章，供上下篇与相关文章共用 |
| `HotArticle` | `articleId`:ID（PUBLIC文章ID）；`title`:string（标题）；`slug`:string（URL标识）；`summary`:string（摘要）；`coverUrl`:URL?（外部公开封面）；`viewCount`:string（文章累计阅读数）；`likeCount`:string（当前点赞明细数）；`hotValue`:string（按metric选择的累计阅读数或点赞数）；`publishTime`:Time（首次发布时间） |

ArticlePublicDetail在原有字段上增加wordCount:string、readingMinutes:integer（最少1）、prevArticle/nextArticle:ArticleNavigation|null、relatedArticles:ArticleNavigation[]。ArticleNavigation仅含articleId:ID、title:string、slug:string；不返回私密或后台信息。字数按Markdown解析后的可见正文统计：每个汉字计1、每个连续英文字母/数字词计1，忽略标记、URL目标和代码块；readingMinutes=max(1,ceil(wordCount/300))，都是读取时派生，不新增SQL列或可写计数。

上一篇按(publishTime,articleId)早于当前文章的最近PUBLIC文章，下一篇取晚于当前文章的最近PUBLIC文章；时间相同用articleId稳定排序，无结果null。相关文章取相同且可展示category的PUBLIC文章，排除自身，publishTime DESC,articleId DESC，最多6篇；未分类或分类隐藏时[]。这些派生字段不加入文章X-Revision，不增加候选文章浏览计数。

第7.11节用period=site/month、metric=view/like表达旧站4榜。month是本月首次发布的候选文章按累计数排序，保留旧SQL的真实含义；不是时间段内新增热度。时间段访问排行另见第19章。搜索扩展为标题、摘要和Markdown原文的字面包含，不强制引入中文全文索引或旧异步计数缓存。

---

<a id="business"></a>

## 13. OAuth、业务事务与一致性

<a id="oauth-flow"></a>

### 13.1 OAuth 浏览器闭环

仅支持服务端启用白名单中、可通过 GET 回调的普通 OAuth 平台；source 路径使用 QQ/GITHUB/GITEE 等大写值（不是承诺三者已接入），未知/未启用平台统一404。任意第三方授权 URL、redirectUri、returnUrl、userId、uuid 不能由客户端指定。每平台仅一个应用；身份始终为服务端验证所得 `source + AuthUser.uuid`，区分大小写；不能以昵称或邮箱合并。

1. 前端通过本端 HTTPS Origin 调用 authorize。后端设置随机 `__Host-dl-oauth-browser` 流程 Cookie，Secure、HttpOnly、SameSite=Lax、Path=/、无 Domain，最多 600 秒。BIND 使用本端原登录 Cookie 和 `X-Expected-User-Id`。Redis 流程记录发起端，完成页使用该端 HTTPS Origin。
2. 服务端生成不可预测、至少 128 bit 随机 state。Redis 存有效期 300 秒的流程：state 摘要、浏览器标识摘要、source、operation、发起时间，BIND 还包括从 Token 取得的 userId 和原会话标识摘要。一个浏览器允许多个流程，逐 state 区分。返回 authorizationUrl，LOGIN 可整页跳转；BIND 必须由原页面打开授权弹窗（不使用 iframe），原页面保留弹窗引用；授权 URL 带 state。
3. 平台回调代理地址为 `/api/v1/<登记端>/auth/oauth/{source}/callback`。请求包含 state 和 code，或 error/error_description。GitHub 回调可携带一个 `iss`，入口校验其值为 `https://github.com/login/oauth`。登记端和发起端不同时，先按有效 state 和 source 记录将请求转到发起端的固定回调路径，只转发 state 和授权码或通用取消标记。发起端核对流程 Cookie 和原会话，再用 Redis 原子 compare-and-consume 消费流程。浏览器不匹配不消耗有效流程，重放或过期返回 OAUTH_STATE_INVALID。
4. **不得把 JustAuth 的存在性检查当成一次性消费。** `AuthStateCache.cache` timeout 单位毫秒，适配 Redis TTL 不得误当秒。本站流程与 JustAuth 所需 state 缓存分键：先原子消费本站流程，保留该次处理需要的 JustAuth 校验值，调用 JustAuth 保持 state 校验开启，并在本次成功/失败结束时删除该缓存值。失败也不恢复已消费流程，用户重新发起。并发请求在调用平台前即被本站消费门禁拒绝。
5. JustAuth 验证平台授权并获取身份后再处理业务。AuthUser.uuid 必须非空白且不超过 255 个字符，合法值原样保留。非法身份通过完成页 fragment 返回 `OAUTH_UPSTREAM_ERROR`。两端 LOGIN 共用已有绑定，先锁本站用户，再重查绑定归属及启用状态。未绑定返回 OAUTH_NOT_BOUND，不创建或合并账号。
6. BIND：回调再次检查原会话仍有效、用户相同且发起认证仍在 5 分钟窗口内；不在回调中新建其他用户或切换账号。锁用户后写绑定。同一用户相同 source+uuid 已绑定可作为成功；属于他人或同用户同平台另一个 uuid 为 OAUTH_BIND_CONFLICT，绝不转移绑定。
7. 成功后生成 60 秒、一次性的随机 ticket，在 Redis 绑定发起端、同浏览器、operation、结果 userId（BIND 还绑定原会话）。303 跳到发起端 `/oauth/complete#ticket=<opaque>&operation=<LOGIN或BIND>`。完成页 URL 不包含本站 Token、平台 code 或第三方 Token，回调设置 no-store 和 Referrer-Policy:no-referrer。
8. LOGIN 完成页读 fragment 后立即 history.replaceState 移除 ticket，同源调用 exchange。BIND 完成页通过 postMessage 将 ticket 发给发起弹窗的原页面（精确 targetOrigin）；原页面校验 event.origin、event.source 为刚开的弹窗和对应流程后，使用本端原会话 Cookie 和 `X-Expected-User-Id` 调用 exchange。后端核对发起端和浏览器，再原子消费 ticket。LOGIN 在用户行锁内重查账号启用及绑定归属，Admin 另查 `admin:access`，提交后签发本端 Cookie 并返回 Session JSON。认证时间沿用平台验证成功的时间。BIND 只返回绑定结果。重放、过期、跨端或浏览器不符统一返回 OAUTH_STATE_INVALID，网络响应丢失需重新发起。

失败回调：存在已验证且刚消费的本站流程时，303 到发起端 `/oauth/complete#error=<本文错误码>`。不得透传平台 error_description 或任意跳转地址。发起端遇到无效 state 或浏览器不符时直接返回 HTTP JSON 错误。平台取消同样消费流程，结果为 OAUTH_DENIED。绑定已经提交而结果 ticket 丢失时，通过本端绑定列表确认。

解绑/清除密码必须锁定同一 sys_user 行，串行检查跨表登录方式：有效 BCrypt 密码或至少一个仍被后端白名单启用、应用凭据配置完整的平台绑定。此处检查配置可用性，不要求实时探测平台在线，不能只数 oauth 行。服务配置停用平台前检查受影响的纯第三方用户并安排其他登录方式；平台短时故障不作为自动解绑理由。首期不提供管理员绕过最后登录方式保护的接口。

BIND 必须保留发起页面及其弹窗流程。原页面关闭或刷新导致流程丢失时，可恢复登录后通过绑定列表确认结果，再按需要发起。完成页的 postMessage 只传一次性票据。OAuth 流程 Cookie 与两端登录 Cookie 分开。

### 13.2 授权、菜单与状态变化

新建角色默认无菜单、无权限；分配给用户不隐式授予权限。角色删除时清理三类授权关联，已使用的自定义角色仍允许删除但撤销受影响用户授权；内置角色禁止删除（STATE_CONFLICT）。删除菜单正引用的权限返回 RESOURCE_IN_USE，不静默移除门禁；未被菜单引用的自定义权限删除时清理 role_permission 并失效缓存。已用于后端鉴权的固定权限禁止删除，未知字典记录不能让后端按任意 URL 动态放行。

授权写入按同一事务完整替换 role_permission 和 role_menu；menuIds 自动补齐祖先并以最终集合返回。选择的菜单及祖先需存在、启用；M/B 的 permissionId 必须在本次显式 permissionIds 中且权限启用，不能因为用户自己有权限就给该角色漏配。permissionIds 允许没有菜单的独立接口权限。保存不自动扩大权限集合；未满足返回 VALIDATION_ERROR。角色禁用后保留关联，恢复启用重新计算。

菜单写操作统一在一个数据库事务中锁定菜单结构检查点（同[鉴权规则](#auth-rules)固定角色行，先于节点锁），检查自引用、移到后代、父类型和全部后代受类型变更影响的约束，防止并发移动产生环。有子节点时删除返回 RESOURCE_IN_USE；删除叶子节点时清理 role_menu。移动后的角色授权不自动获得新祖先，没有完整祖先授权的分支不可见，需显式重新保存角色 grants。修改页面/按钮门禁后重新计算菜单，不能把新权限默默授予旧角色。

`GET /blog/me/menus`：先判断启用账号和有效 admin:access；取所有有效角色所授权节点并集，M/B 再与用户有效权限并集交集；逐祖先检查授权/启用状态，剔除无可访问 M 的空 D。允许不同有效角色贡献菜单和权限。isVisible=0 的已授权路由仍返回；B 返回节点供操作能力使用，但前端不得生成路由。禁用父节点截断整支；禁用菜单不影响独立接口授权。前端只解析注册组件，不动态执行数据库内容。

### 13.3 文章过滤、查询与状态规则

keyword按标题、摘要和Markdown原文字面包含；仅传keyword时关联正文，不要求MySQL全文索引。查询参数化并转义LIKE的百分号、下划线和反斜线，不把输入当SQL或通配符。后台排序固定；热门榜、导航、推荐及派生阅读统计见第7.11和12.15节。month 必须为合法年/月，年份1000..9999并转换UTC半开区间；9999-12只设下界，避免生成超出DATETIME范围的上界；不接受任意日期SQL。前台按隐藏/不存在分类筛选返回空页，按不存在标签筛选返回空页。

<a id="file-consistency"></a>

### 13.4 文件引用、访问控制与存储一致性

私密/草稿/下架/回收站附件不得通过前台路径读取，即使持有Token也404。通过后台文章上下文读取时同时满足文章和文件权限范围；只允许文章作者身份不等于已获跨用户文件权限。上传者本人的后台原文件预览与文章公开状态无关。文件表没有独立可变资源，删除不要求If-Revision，但必须执行[文件存储一致性](#file-consistency)引用检查及锁。

文章附件引用支持Markdown链接/图片和文章coverUrl，规范路径为 `/api/v1/blog/articles/{articleId}/files/{fileId}/content`；必须是当前文章articleId，不能指向另一篇文章的上下文。创建草稿后取得articleId，再上传/编辑引用；POST新文章不能附带未知articleId的本站文件URL。后端解析Markdown语法树（含清理后保留的HTML链接/图片）和coverUrl确认引用集合，不以文本随意包含数字作为引用证据。相同路径的绝对本站URL归一成规范相对路径；其余本站文件路径/编码绕过/存储直链拒绝，外部URL不映射为内部文件。

文章写入时，每个引用必须存在，写作者须有`blog:file:query`及对应文件范围；不能通过引用他人私密文件让其公开。发布时再检查所有引用可用。前台HTML保留上述公开上下文；后台详情HTML将这些路径改为相应`/admin/articles/.../content`，前端通过同源后台 API 获取后替换临时object URL，原始Markdown不改写。一个文件被多篇文章引用时，只要某篇PUBLIC且确实引用，就可从该篇上下文公开读取；**需要私密隔离时必须另传一份文件，不能在公开文章复用同一fileId**。修改/撤销引用或下架后立即按当前状态鉴权。

音乐的三个媒体字段按12.11使用规范音乐文件路径或外部HTTP(S)地址。头像、友链头像、经历 Logo、社交和技能图标使用公开 HTTP(S) 地址，可填外部地址或[公开展示图片](API_BLOG.md#display-image-content)地址。普通附件 API 路径及等价绝对 URL 不能当作公开图片地址。

公开展示图片由[专用上传入口](API_ADMIN.md#display-image-upload)校验并写入 `publicimage` 存储目录，沿用原有文件元数据、存储 ACL、限流和失败清理。上传成功即公开，普通附件继续按原权限访问。站内已保存的展示图片地址也会阻止删除。

普通上传和公开展示图片上传在验证文件内容后校验 `usage` 与文件类型，省略时使用类型默认值。列表、详情和普通上传从 `blog_file.upload_usage` 返回 `usage`，并用单元素 `usages` 兼容旧客户端。公开展示图片上传仍返回图片地址。读取沿用 `publicImage` 和原有权限，删除检查站内已保存的文件引用。已有库按[数据库说明](../sql/README.md)添加列并回填历史记录。

管理端上传文章正文配图时传 `ARTICLE_IMAGE`，上传文章封面时传 `ARTICLE_COVER`。

先写临时文件并完成校验，再原子移动为随机最终存储键，最后插入元数据并提交；任一步失败不得返回File成功结果，数据库写失败时删除刚写文件，补偿失败记录运维错误以清理孤立对象。没有成功元数据的存储对象永不通过API读取。

删除持有文件行锁时检查所有文章和音乐附件引用，包含草稿、私密、回收站及隐藏资源。公开展示图片还检查站内已保存的图片地址及正文引用。仍有引用返回 409/RESOURCE_IN_USE。保存引用时与文件删除共用文件行锁。业务记录与 `blog_file_reference` 在同一事务写入或清理；删除按文件 id 查索引。展示图片覆盖头像、友链、社交与技能图标、经历 Logo 和正文、音乐封面、文章封面和正文、评论、留言及站点配置。文章附件和音乐附件使用独立的来源类型校验访问权限。

无引用时，在同一事务中物理删除文件元数据、写入成功审计，并登记待清理对象。事务提交后立即删除对象，存储对象已不存在也记为成功。清理失败返回 503，可按原文件 id 重试。重试会重新检查权限、上传者范围和当前引用。出现新引用时返回 409，保留待清理记录。清理成功后删除该记录。

<a id="transactions"></a>

### 13.5 必须共同提交的业务

| 操作 | 原子边界、锁与失败行为 |
| --- | --- |
| 邮箱验证注册 | 邮箱验证码通过后创建用户+member；唯一键冲突回滚整笔；第三方不自动注册，只接受已有绑定 |
| 密码/绑定/解绑 | 所有方式变更先锁sys_user再读密码和绑定；清除/解绑保证至少一种方式；不写占位哈希/默认密码；需要撤销的操作先完成Redis失效再提交，失败处理同[会话生命周期](#auth-rules) |
| 用户/角色/权限/授权 | 先固定管理员保护锁，再按ID升序锁所有受影响用户、目标角色/权限，检查最后管理员；关联集合替换同事务，先撤销会话/清缓存再提交；部分成功不允许 |
| 菜单结构 | 同固定保护锁后检查整棵影响树，保存结构/父节点与约束；角色菜单+权限经grants共同保存 |
| 文章保存 | 锁操作者与待写入的分类，按id升序锁文件和标签，再锁文章并复核范围、X-Revision 和关联。元数据、正文、标签和附件引用同事务写入；发布检查publish权限和首次时间；任一关联不存在整笔400，不部分保存 |
| 分类/标签删除 | 同一事务内清空文章分类或删除文章标签关联；并发文章写入遇到失效关联返回400，不产生正文孤儿；引用变化令聚合X-Revision失效 |
| 回收/恢复/发布/评论/点赞 | 同一文章锁定后才检查状态和写入，避免“检查公开后同时被下架”仍写入；评论先锁配置再锁文章及评论/父节点，文章批量写入先按id升序锁文件和标签，再锁文章；多目标按ID升序 |
| 评论写入与开关 | 先锁comment配置行，再锁文章和目标/父评论；以锁内最新enabled/reviewRequired/allowComment决策；review/moderate按相同锁顺序。因此配置关闭与并发新增有确定提交顺序 |
| 点赞 | 文章锁+复合主键插入/删除；COUNT读已提交明细，无Redis点赞副本；并发其他用户变化时响应计数仅代表本次读取时刻 |
| 上传/删除 | 按[文件与附件](API.md#group-11)顺序与补偿；存储非数据库事务资源，不使用虚构的分布式事务 |
| 主页/社交/简历/音乐 | ALL范围与指定权限；可变资源按详情X-Revision锁定后完整替换，时间由数据库维护 |
| 留言 | message配置锁→祖先链→目标；锁后校验父链可见性/私密性/版本；新增、回复、审核与分支删除规则见12.10 |
| 邮件订阅 | 用户锁→订阅锁；每用户一条，邮箱只在待验证或已订阅时唯一；发送通知持有用户锁并核对当前订阅；Redis消费和MySQL无共同事务，失败边界见12.12 |
| 访问采集 | 同事务写访客及一次浏览明细。先共享锁已登录账号和匹配的公开文章，再锁访客。采集不修改文章累计 view_count |
| 操作日志 | 成功日志随业务数据库事务提交；失败日志在回滚后单独记录，不将敏感请求体落库 |

设计决定：业务写事务使用READ COMMITTED，锁定后按当前已提交数据读取关联集合/引用，不沿用MySQL默认可重复读事务中锁定前建立的旧快照。所有锁定前的读取仅用于定位，不作为最终授权/状态依据；进入事务后重新检查范围和状态。文件删除持有文件锁后按文件 id 查已提交的引用，引用写入均需同一文件锁，因此不能漏掉等待前已提交的新引用。数据库死锁/锁超时回滚整笔，返回503（客户端有条件重新获取详情后重试），不部分提交。系统禁止吞掉完整性异常后继续事务。唯一约束冲突用明确字段错误映射409，不把数据库原始约束信息回显。

X-Revision生成和检查需覆盖正文、tag关系、user角色、role权限及菜单集合。授权/菜单读取必须在有效权限快照内完成；内容作者和上传者从会话写入。HTML、文件路径、回调地址和配置白名单是输入信任边界，不能只靠前端表单限制。

### 13.6 数据表与接口覆盖

| 表 | 契约入口 |
| --- | --- |
| sys_user | 注册、登录、本人资料/密码、后台用户；无物理删除 |
| sys_user_oauth | OAuth 登录、绑定、列表和解绑；无客户端 uuid 写入口 |
| sys_role / sys_user_role | 角色 CRUD、用户 roles 整体替换 |
| sys_permission / sys_role_permission | 权限字典、角色 grants 整体替换 |
| sys_menu / sys_role_menu | 菜单结构、角色 grants、本人可访问菜单树 |
| blog_article / blog_article_content / blog_article_tag | 文章聚合创建/编辑、发布/下架、回收/恢复；正文与标签不独立 CRUD |
| blog_category / blog_tag | 分类标签前后台查询与后台维护 |
| blog_comment | 创建/回复、逐层公开分页、本人管理、后台审核与分支删除 |
| blog_article_like | 本人点赞状态与 PUT/DELETE 幂等操作 |
| blog_friend_link | 后台维护与公开展示 |
| blog_file | 上传、元数据、原文件与文章上下文读取、删除补偿 |
| blog_site_config | site/comment/message 白名单对象；公开接口只返回允许公开项 |
| site_owner_profile / home_social_link | 第15章公开展示与后台维护，展示邮箱不来自登录资料 |
| cv_experience / cv_skill | 第15章简历经历和技能，隐藏/展示与物理删除 |
| blog_message | 第16章逐层公开/本人/后台查询、回复、审核和分支删除 |
| blog_music | 第17章公开播放列表与后台元数据维护 |
| blog_rss_subscription | 第18章本人申请、邮箱确认、退订及后台状态管理；XML不依赖本表 |
| blog_visitor / blog_page_view | 第19章匿名采集、访客与浏览维护、公开/后台报表 |
| sys_operation_log | 第20章服务端审计、后台查询和显式清理 |

---

<a id="permanent-delete-rules"></a>

## 22.7 永久删除开发约定

必须先按现有接口移入回收站；仅 `deletedAt != null` 可永久删除，正常文章返回 `409/STATE_CONFLICT`，评论关系异常导致无法完整清理时同样返回 409。需要有效 admin:access，delete 与 purge 的 ALL/SELF 分别检查；任何一个权限仅 SELF 都要求当前用户为文章作者，不把一个权限的 ALL 扩大到另一个。新 purge 权限须实施时显式初始化并授权，不自动赋予 author/member，也不因角色名为 admin 而绕过授权。查看详情另外遵循既有 query 权限范围。

按现有事务及锁后复核规则检查原 Token、权限、范围、版本与回收状态；先权限/范围，再校验版本和状态。缺版本 428、过期 412、无权限 403、不存在或超出任一数据范围 404。重复删除已不存在目标返回 404；前端超时后先重新查询确认，不承诺永久删除响应幂等。通过[批量永久删除](API_ADMIN.md#batch-article-permanent)提交 JSON `items`，逐项提供 ID 和版本。请求拒绝查询参数及 `If-Revision` 请求头。任一目标失败时整批回滚。

| 数据 | 永久删除的处理规则 |
| --- | --- |
| 文章元数据、正文、安全 HTML、标签关联、点赞明细、附件引用 | 应用在同一事务内先清理正文、标签关联、点赞和附件引用，再删除文章。分类和标签字典保留 |
| 该文章全部评论及回复 | 包括待审、通过和驳回，均不可恢复；持有文章和相关评论锁，按子节点到父节点的顺序删除评论，再删文章 |
| 文件元数据与 OSS/本地对象 | 保留，不把引用文件当作文章私有对象自动删除；仍由既有文件删除入口检查全部引用与自身权限 |
| 浏览明细 | 保留已有历史采集，清空 articleId；pagePath/pageTitle 历史快照保留，按文章 ID 的排行不再关联该文章，站点 PV 趋势仍含原浏览 |
| 操作日志 | 保留历史审计，`batch-purge` 成功日志与数据库清理同事务提交。失败沿用后台批量操作的审计规则 |
| slug、公开入口与恢复 | 删除后释放文章 slug；文章详情、关联文件的该文章访问上下文返回 404；不再进入 Feed/站点地图/公开推荐，恢复接口返回 404 |

管理端回收站提供永久删除和批量永久删除，确认弹窗提示删除后的数据无法恢复。验证删除仅使用隔离数据库。

---

<a id="planned-acceptance"></a>

### 22.8 实施范围与验收条件

本章后端已复用当前 Controller→Service 接口/实现→Mapper/XML、DTO/VO、ArticleFilter、公开响应转换、权限范围、分页与审计机制；没有新增数据库表或改变既有公开列表字段。权限及菜单统一由[初始化脚本](../sql/drifting_leaves_v2.sql)创建，显式授予内置管理员角色，不授予 author/member。权限变更统一维护在初始化脚本。

| 改动位置 | 必须完成的业务及验证 |
| --- | --- |
| 前台文章查询 DTO、查询白名单、Service、Mapper 条件 | 新增 authorId 校验与传递，公开 SQL 分支真正应用作者条件；验证合法/非法/不存在作者，及作者+分类+标签+关键词+月份 AND 组合、total 一致性和公开隔离；不能只复用目前仅后台生效的 authorId 分支 |
| 公开作者、分类/标签详情入口及公开准入白名单 | 按方法/路径逐项增加 4 个公开路由；验证分页排序、公开计数、空集合、隐藏分类、slug 大小写及作者资料白名单，管理员 Token 不扩大公开结果 |
| 本人点赞列表入口与本人路由校验 | 身份来自会话，验证账号 A 不能查 B、拒绝 userId、过期会话 401；取消/重复/再次点赞的时间顺序，以及文章下架后 records/total 同时排除 |
| 永久删除业务、权限初始化/固定码保护、事务审计 | 复用 delete 与新增 purge 的独立范围；验证正常文章拒删、SELF 越权、缺失/过期版本、锁等待后的会话/权限/状态复核，从末层回复开始清理多层评论、成功审计及失败整笔回滚；确认字典/文件保留、浏览关联置 null、删除后不能恢复或公开读取 |
| 文档与客户端 | 博客端已接入作者主页、分类与标签详情及本人点赞列表，管理端回收站已接入永久删除。接口路径见[四端接口索引](API_INDEX.md)，构建与部署见[项目说明](../README.md) |

错误沿用 [第 14 章](API.md#errors)：严格输入 400/VALIDATION_ERROR，未认证 401/UNAUTHENTICATED，权限不足 403/FORBIDDEN，隐藏/不存在/范围外 404/NOT_FOUND，状态冲突 409/STATE_CONFLICT，旧版本 412/REVISION_CONFLICT，缺版本 428/PRECONDITION_REQUIRED，业务存储不可用按既有规则返回 503。本章没有新增错误码，不能将存储故障转换为成功空页或删除成功。


## 23. 在线连接与统计身份

完整 HTTP/消息定义见 [实时在线人数共用规则](API.md#group-23)。三个公开端都可匿名领取在线票据。Blog 提供预期账号时核对当前有效会话，缺失预期账号时按匿名处理。精确 `GET /<端>/ws/online` 进入专用握手校验，普通GET、查询参数、非约定来源和Header/子协议身份均拒绝，不开放整个路径段。

在线服务只签发用途隔离的30秒随机票据，键保存摘要，载荷只保存服务端确认的userId、原Token摘要与到期时间；浏览器不能自报userId。join按Origin、原会话、账号状态重查后Lua比较完整载荷并删除。长连接通过 `SessionManager.requireOriginalActive` 只查绑定用户的原会话，不扫描Redis全键；现有敏感操作的 `originalToken/requireRecent` 仍要求最近300秒认证。心跳不续期Token、不写PV。

三站前端从 `dl-online-browser` Cookie 读取随机浏览器标识，申请在线票据时通过可选的 JSON 字段 `browserId` 传入。该标识是 32 位小写十六进制，仅用于在线去重和限流。Cookie 由页面写入，使用 `Path=/`、`SameSite=Lax` 和 365 天有效期，HTTPS 启用 `Secure`。同一浏览器首次同时打开多个站点时，若 Cookie 被另一页写入，旧连接在心跳时检测到变化并重新签票。Home、Cv 跨域票据请求继续使用无凭据 CORS，Blog 登录身份仍由本端会话校验。

单实例内连接登记、快照生成和广播保持同一顺序，发送有 Spring 会话保护。关闭、错误、超时或发送失败统一幂等移除。登录用户按账号去重，匿名连接按 `browserId` 去重。未传共享标识时沿用站点、Origin 和 `fingerprint` 组成的浏览器键。有效登录连接覆盖同键的匿名连接，其移除后在线匿名连接恢复计入访客。身份查询失败时关闭相应连接。

只有Blog的站点统计卡片展示三项全站合计，Home/Cv保留匿名登记，Admin不参与；布局而非卡片维护连接。会话变更重连和旧异步结果隔离涵盖密码/OAuth共用登录入口、退出、401和账号安全变更。

### 邮件认证补充

当前接口字段、发送/消费顺序和错误见 [邮箱验证与登录方式](API.md#邮箱验证与登录方式)。邮件验证码五分钟有效，注册、前台登录、后台登录分开，校验一次即消费。SMTP 失败返回503且清理验证码；接口不返回答案。两端的第三方登录都要求已有绑定，未绑定返回 OAUTH_NOT_BOUND。
