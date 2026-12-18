# DriftingLeavesV2 数据库设计

适用 MySQL **8.0.16+**、InnoDB、utf8mb4，四个前端工程均已建立。表结构、权限、菜单和种子数据统一维护在[空库初始化基线](drifting_leaves_v2.sql)。部署与运行配置见[Docker 部署](../DockerForDriftingLeaves/README.md)。

## 地域与设备字段

初始化脚本已包含用户最近登录 IP/地域，以及评论和留言发布时的地域、系统和浏览器字段，不需要额外执行升级脚本。新评论和留言由服务端从可信请求 IP 查询省市，从 User-Agent 识别系统与浏览器；公开响应不返回完整 IP 和原始 UA，未知字段允许为空。

初始化基线与现网库均已有 `blog_visitor.blocked_ip_address`。在访客管理选择「封禁 IP」可以拦截对应地址的公开站点 API。

用户 IP/地域在成功登录时更新，访客 IP/省市在采集时更新；访客和浏览明细保存完整 IP，仅后台相应权限可见。地域取离线库结果，无法识别时显示未知，回环地址显示本地。

## 文件与执行

- [demo_data.sql](demo_data.sql) 只补充缺失的演示记录，导入前请阅读[演示数据](#演示数据)。
- [drifting_leaves_v2.sql](drifting_leaves_v2.sql)：空库初始化基线，包含业务表、待清理文件表、基础角色、初始管理员、权限字典、后台菜单和站点配置。
- [统一文件引用迁移](migrations/20261202_file_references.sql) 适用于已移除历史外键、已有文章关联表和待删除文件表的现网 V2 结构。执行步骤见下文。直接导入含站内文件链接的业务数据时，也须在同一事务维护引用。
- [音频元数据迁移](migrations/20261218_audio_metadata.sql) 用于已完成统一文件引用迁移的旧库。停写、备份后在目标库执行一次，遇错即停。DDL 会隐式提交，中断后核对已建表和列，从未完成的语句继续。核查末尾列出的异常站内路径再启动新版服务。空库无需执行。
- [cv_demo_data.sql](cv_demo_data.sql)：已有 V2 表结构上的虚构简历演示数据，目标库为 `driftingleaves`，补充个人资料、社交链接、教育、工作、项目经历和技能；可重复执行，跳过已有个人资料、相同 URL 的社交链接、同类型同标题的经历及同名技能，不覆盖这些记录。

在 MySQL 客户端执行（路径可按实际位置修改）：

```sql
SOURCE D:/CodingFiles/Blog/DriftingLeavesV2/sql/drifting_leaves_v2.sql;
```

初始化脚本选择 `driftingleaves` 库，已包含全部权限与菜单种子。初始化要求该库不存在或没有表；已有表但没有记录，也不属于空库，不能直接重复执行初始化脚本。脚本不会删除旧库、旧表，也不是可重复执行的迁移脚本。DDL 不具备整份事务回滚能力，导入失败应在干净的开发库重新执行，不要用 `--force` 忽略错误。

需要查看简历页面效果时，在已有完整 V2 表结构的开发库执行：

```sql
SOURCE D:/CodingFiles/Blog/DriftingLeavesV2/sql/cv_demo_data.sql;
```

演示脚本直接写入公开资料。资料和经历明确标记为虚构示例，邮箱使用示例域名，图标使用前端已注册键。执行成功后重启后端再刷新简历页；直接写 SQL 不会触发应用的公开缓存失效。

初始化脚本创建用户指定的管理员 `yyzytx5201314`，在同一事务内关联 `role_id=1`。初始密码使用本项目 `BCryptPasswordEncoder` 按默认成本 12 生成，脚本只保存哈希，不保存明文；登录沿用现有密码验证规则。上线前请修改初始密码。

初始化脚本在公开 `site` 配置中写入建站日期 `2026-03-31`、ICP备案 `湘ICP备2026010056号` 和公安备案占位值 `xxx`。主页通过公开配置接口读取这些字段，独立部署时按站点实际信息修改。

`password_hash` 预留 255 字节，允许为 NULL（未设置本站密码）；非 NULL 时保留长度检查，具体编码格式仍由密码编码器验证。密码注册必须写入有效哈希，密码登录必须拒绝哈希为 NULL 的账号，不能写空字符串或占位哈希。公开注册须验证邮箱并固定分配 `member`，不能接受请求体中的角色、权限、账号状态。第三方仅允许已绑定身份登录，不自动注册。

### 存量库迁移与中断恢复

1. 停止后端实例、定时任务及其他写入方，备份目标库并确认可恢复。用下列查询确认目标库中有 `blog_article_file` 和 `blog_file_deletion`，外键查询返回空。首次执行时，统一引用表及保留表应尚未创建。

   ```sql
   SELECT DATABASE();
   SELECT TABLE_NAME FROM information_schema.TABLES
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME IN ('blog_article_file', 'blog_file_deletion', 'blog_file_reference',
                        'blog_article_file_before_unification');
   SELECT TABLE_NAME, CONSTRAINT_NAME FROM information_schema.REFERENTIAL_CONSTRAINTS
   WHERE CONSTRAINT_SCHEMA = DATABASE();
   ```

2. 选择目标库并执行[统一文件引用迁移](migrations/20261202_file_references.sql)，客户端遇错即停。脚本回填后通过一条 `RENAME TABLE` 切换两张表，并输出各来源条数和新旧文章附件条数。核对结果后启动新版后端。

3. 如果在表切换前中断，保持停写并排除错误，再重跑脚本，回填会重新生成。如果已切换，检查 `blog_file_reference` 与 `blog_article_file_before_unification` 并核对条数。需要回退时，用对应备份恢复数据库与旧版后端。已接受的新写入先保全，再确认如何补录。

### 验证关联清理和迁移

在单独的数据目录启动 MySQL 并禁用网络监听，Windows 命名管道取 `dl_relations_` 加 32 位小写十六进制随机值。将当前基线与演示数据导入该实例的 `relations_legacy` 库。运行 `mvn -B -ntp -f Backend/pom.xml "-Drelations.test.mysql.pipe=管道名" verify`，验证文件引用、关联清理及并发顺序。测试会修改测试数据，每次使用新的隔离库。

## 表与关系

| 分组 | 表 | 用途 |
| --- | --- | --- |
| 身份 | `sys_user` | 登录账号、密码哈希、资料、启停状态 |
| 第三方身份 | `sys_user_oauth` | JustAuth平台身份与本站用户绑定；每用户每平台一个账号 |
| 角色 | `sys_role`、`sys_user_role` | 多角色、状态、内容数据范围 |
| 接口权限 | `sys_permission`、`sys_role_permission` | 独立权限码及角色授权，接口可复用同一权限码 |
| 后台菜单 | `sys_menu`、`sys_role_menu` | 目录、页面、按钮树及角色可访问节点 |
| 文章 | `blog_article`、`blog_article_content`、`blog_file_reference` | 元数据、正文一对一、站内文件按业务来源关联；草稿/发布/下架、公开/私密、回收站 |
| 分类标签 | `blog_category`、`blog_tag`、`blog_article_tag` | 一篇文章一个可选分类、多个标签 |
| 互动 | `blog_comment`、`blog_article_like` | 登录评论、同文章回复、审核、每用户每文章一次点赞 |
| 站点 | `blog_friend_link`、`blog_friend_link_quota`、`blog_file`、`blog_site_config` | 友链和申请额度、文件元数据、显式可公开的配置 |
| 站长信息 | `site_owner_profile`、`home_social_link` | 首页、博客侧栏和简历共用的站长公开资料及社交链接 |
| 简历 | `cv_experience`、`cv_skill` | 教育/工作/项目经历、技能 |
| 留言与音乐 | `blog_message`、`blog_music`、`blog_audio_metadata` | 独立留言回复树、背景音乐、音频解析缓存 |
| 邮件订阅 | `blog_rss_subscription` | 本站用户、独立确认的订阅邮箱及订阅状态 |
| 访问统计 | `blog_visitor`、`blog_page_view` | 访客、跨站点浏览明细、时间段文章排行 |
| 审计 | `sys_operation_log` | 管理操作、结果和脱敏摘要 |

```mermaid
erDiagram
    sys_user ||--o{ sys_user_oauth : binds
    sys_user ||--o{ sys_user_role : has
    sys_role ||--o{ sys_user_role : assigned
    sys_role ||--o{ sys_role_permission : grants
    sys_permission ||--o{ sys_role_permission : contains
    sys_role ||--o{ sys_role_menu : grants
    sys_menu ||--o{ sys_role_menu : contains
    sys_permission o|--o{ sys_menu : gates
    sys_menu o|--o{ sys_menu : parent
    sys_user ||--o{ blog_article : authors
    blog_category o|--o{ blog_article : categorizes
    blog_article ||--o| blog_article_content : content
    blog_article ||--o{ blog_article_tag : tags
    blog_tag ||--o{ blog_article_tag : linked
    blog_article ||--o{ blog_comment : comments
    sys_user ||--o{ blog_comment : writes
    blog_comment o|--o{ blog_comment : replies
    blog_article ||--o{ blog_article_like : likes
    sys_user ||--o{ blog_article_like : likes
    sys_user ||--o{ blog_file : uploads
    blog_article ||--o{ blog_file_reference : attaches
    blog_file ||--o{ blog_file_reference : linked
```

`blog_article_content.article_id` 与文章同 id。应用在同一事务中保存文章、正文和标签。

评论和留言删除由服务层在同一事务中按子到父物理删除目标及全部后代，创建回复时由应用校验父链和根节点。状态只允许0待审、1通过、2驳回。

## Sa-Token + JustAuth 接入约定

JustAuth 负责第三方授权及用户身份获取，Sa-Token 负责本站会话和权限检查。绑定表按 [JustAuth 的账号整合建议](https://www.justauth.cn/features/integrate-existing-systems/) 使用 `source + uuid` 唯一确定第三方身份；本项目将身份与用户关联收敛为一张表，不保存第三方 Token 或完整用户资料副本。

- `sys_user_oauth.user_id` 指向本站账号；`source` 由服务端的平台白名单确定，统一使用 `QQ`、`GITHUB`、`GITEE` 等大写标识；`uuid` 取服务端验证成功的 JustAuth `AuthUser.uuid`，区分大小写，不接受前端提交的身份作为登录依据。
- 唯一键 `(source, uuid)` 防止同一第三方身份绑定多个本站用户；`(user_id, source)` 限制每个用户在同平台仅绑定一个账号，也支持同一用户绑定多个不同平台。绑定时锁住用户并确认账号可用，删除用户时显式清理绑定；正常停用账号仍使用 `sys_user.status`。
- 当前每个平台仅配置一个第三方应用。QQ 等平台的 openid 可能受应用范围限制；以后同一平台接入多个应用时，需增加应用标识并重新设计唯一键。上线后不要直接切换 JustAuth 的身份生成策略（如 QQ 的 openid/unionid 选择），应先迁移既有绑定，避免同一用户被识别为新账号。
- 新账号先通过邮箱验证码注册，保存账号邮箱并分配 `member`，随后登录并绑定第三方。第三方 LOGIN 只接受已有绑定，不按昵称或邮箱自动合并账号；未绑定返回 OAUTH_NOT_BOUND。历史已有第三方绑定继续有效。
- 登录回调验证授权结果及 `state`，查询绑定并检查本站账号，生成一次性 ticket 后回跳固定完成页；exchange 在用户行锁中重查绑定和启用状态，再通过 Sa-Token 创建会话。密码登录和第三方登录均使用本站 `user_id`，第三方 access_token 不作为本站凭据。
- `state` 必须关联发起请求的浏览器会话、操作类型（登录/绑定）及绑定目标用户，短期有效且使用后失效；多实例部署使用共享缓存。不能关闭 state 校验，也不能仅凭相同昵称或邮箱自动合并账号。
- 绑定已有账号须先验证本站身份，目标 `user_id` 从会话读取；设置首个密码也需验证当前身份。解绑或清除密码时锁定用户记录，在同一事务内保证至少保留一种可用登录方式，禁止无密码用户解绑最后一个第三方账号。此跨表规则由应用保证，SQL CHECK 无法代替。
- Sa-Token 会话、权限缓存以及 JustAuth state 缓存由框架及 Redis 等缓存管理，无需新增业务 Token 表；第三方 App ID/Secret 放在后端配置或密钥管理中，不写入站点配置表。当前只做登录，不长期保存第三方 access_token/refresh_token。

## 权限与菜单规则

### 默认角色

| 角色码 | 后台菜单 | 接口权限 | 数据范围 |
| --- | --- | --- | --- |
| `admin` | 全部后台目录、页面和按钮 | 初始化时全部权限，后续新增权限显式授予 | ALL |
| `author` | 内容目录、文章、分类只读、标签只读、文件及获授操作按钮 | 后台入口、文章管理、分类/标签查询、文件管理、前台互动、本人留言与邮件订阅 | SELF |
| `member` | 无 | 发表评论、删除本人评论、点赞/取消点赞、发表/删除本人留言、本人订阅/退订 | SELF |

匿名访客不是一个数据库角色。前台阅读公开文章、展示分类/标签及友链由公开接口处理；公开作者详情只投影拥有 PUBLIC 文章的作者资料，不等于任意用户详情。个人资料修改、修改密码、本人点赞列表及当前登录用户菜单/权限查询走“已登录且操作本人”的接口。

### 后端接口鉴权

权限码采用 `模块:资源:动作`，大小写敏感，例如 `blog:article:update`。实现 Sa-Token `StpInterface`，分别返回有效角色的 `role_code` 和有效权限的 `permission_code`；角色码不加 `ROLE_` 前缀。后端注册 Sa-Token 拦截器并明确公开接口白名单，再启用注解/路由鉴权；仅添加数据库记录不会自动保护接口。

接口与权限码由后端控制器或方法注解绑定。本设计不存 `HTTP method + URL` 映射表，路由改变不应改变角色授权。一个逻辑操作的列表/详情、上传单个/批量等接口可以复用权限码。身份、系统管理、文章、分类标签、评论点赞、友链配置和文件已实现，见 API 第 1..11 章；下表其他后续模块仍为实现约定：

| 操作 | 所需检查 |
| --- | --- |
| 后台文章列表、详情 | 登录 + `admin:access` + `blog:article:query` + 当前操作的数据范围 |
| 后台新建文章 | 登录 + `admin:access` + `blog:article:create`；作者固定为当前用户 |
| 后台编辑/回收/恢复文章 | 登录 + `admin:access` + 对应 `update/delete/restore` 权限 + 文章归属 |
| 发布、下架，或编辑时改变发布状态 | 另外检查 `blog:article:publish`，不能借编辑接口绕过 |
| 上传/列出/删除文件 | 登录 + `admin:access` + 对应 `blog:file:*` 权限；SELF 限本人上传文件 |
| 审核/管理删除任意评论 | 登录 + `admin:access` + `blog:comment:review/moderate`；SELF 只管理本人文章下的评论 |
| 前台删除本人评论 | 登录 + `blog:comment:deleteOwn` + `comment.user_id = 当前用户`，不受 ALL 扩大 |
| 评论、点赞 | 对应权限 + 目标文章公开、已发布、未删除；评论还需站点及文章允许评论 |
| 分配用户角色 | 登录 + `admin:access` + `sys:user:assignRole`；普通资料更新不能写入角色 |
| 配置角色菜单/权限 | 登录 + `admin:access` + `sys:role:grant`；事务写入两类授权 |
| 前台阅读文章 | `status=1 AND visibility=1 AND deleted_at IS NULL AND publish_time <= 当前时间`；详情、搜索、归档、标签页、评论列表都使用这一条件 |

未声明为公开的业务接口默认拒绝匿名访问；后台接口均需要 `admin:access` 和业务权限，登录本身不授予后台权限。前端隐藏菜单、传入权限码或修改请求参数均不能替代服务端检查。非公开文章若需要作者预览，使用经过文章查询权限和归属检查的后台接口。

当前用户的有效权限查询（参数 `?` 为服务端会话中的 user_id）：

```sql
SELECT DISTINCT p.permission_code
FROM sys_user u
JOIN sys_user_role ur ON ur.user_id = u.user_id
JOIN sys_role r ON r.role_id = ur.role_id AND r.status = 1
JOIN sys_role_permission rp ON rp.role_id = r.role_id
JOIN sys_permission p ON p.permission_id = rp.permission_id AND p.status = 1
WHERE u.user_id = ? AND u.status = 1;
```

数据范围只从**授予当前操作权限**的有效角色求并集：其中任一角色为 ALL 则可操作全部，否则仅 SELF。不能把用户另外一个没有此权限的 ALL 角色用于扩大当前操作范围。对文章编辑/删除/恢复等，在实际 SQL 的 `WHERE` 中加入 `author_id=当前用户`，批量操作逐项遵守；文件使用 `uploader_id`，评论管理使用其文章的 `author_id`。分类、标签、友链、配置和系统权限属于全局操作，SELF 不产生“仅本人”版本；授予时应明确它们的全局影响。

新增模块继续采用独立权限和菜单授权。`site:ownerProfile:*`、`home:social:*`、`cv:experience:*`、`cv:skill:*`、`blog:music:*`，以及留言审核、订阅管理、访客/浏览/报表和日志均为全站资源，后台接口需 `admin:access`、对应权限及 ALL 范围；SELF 不生成虚构的归属条件。新增权限仅管理员默认获得这些管理能力；作者和会员只新增 `blog:message:create/deleteOwn`、`blog:rss:subscribe/unsubscribe`，共 4 项前台权限。本人接口始终按会话 `user_id` 限定，不能被 ALL 扩大。

请求和响应见[各端接口索引](../docs/API_INDEX.md)。后台通过前端组件注册表解析菜单组件键，并按实际操作检查权限和数据范围。

### 菜单计算

1. 检查账号启用并拥有有效 `admin:access`；只取有效角色在 `sys_role_menu` 授予的节点。
2. 页面/按钮还必须具有 `permission_id` 对应的有效权限；目录为空权限，仅作为结构。这里权限取用户所有有效角色的并集。
3. 按祖先链检查授权和状态，任一祖先未授权/禁用就不返回该分支；剔除没有可访问页面的空目录，按 `sort_order, menu_id` 排序。
4. `is_visible=0` 仅隐藏导航，仍可作为已授权路由；按钮不生成路由，操作能力取有效按钮与权限的交集。
5. 返回的数据由前端组件白名单解析 `component`，不可把数据库字符串当作任意代码/远程模块执行。

`path` 是 Vue 路由，绝不是后端鉴权匹配规则。菜单父节点存在性、父节点类型和环检查均由应用处理。菜单写入在同一 READ COMMITTED 事务先锁 `sys_role(role_id=1)` 结构检查点，再升序锁操作者及受影响分支关联用户、锁目标节点，复核原 Token、启用身份、双权限和业务版本，检查自引用、移入后代、完整祖先链及类型变更对全部后代的约束。字段严格按 D/M/B 形状及当前 SQL 种子的组件/图标白名单校验；允许在禁用父节点下维护结构，M/B 可引用已存在但停用的权限，本人树实时过滤。完整 PUT 显式清空 NULL，不改 menu_code；有任意状态子节点删除返回 RESOURCE_IN_USE，删除叶子时清理 role_menu，关联角色聚合版本随之变化，不删除 role_permission 或撤销会话。后台完整树保留禁用、隐藏、按钮和空目录。移动不自动补角色祖先，修改门禁不授予新权限。角色权限与菜单保存已通过同一 grants 事务完整替换，补全祖先并返回最终集合；所选节点及祖先须存在、启用且无环、父类型正确，页面/按钮门禁须显式配置，不能静默放行。等价最终集合保留版本及会话。

停用账号、角色、权限及调整授权后，后端必须使相关登录态/权限缓存失效或重新加载；菜单缓存也要刷新。禁用菜单只影响导航和路由，不撤销独立的接口权限；彻底撤权应删除 `sys_role_permission` 或停用该权限。用户及角色写事务共用固定保护锁、升序用户锁和最后有效管理员检查，防止并发把管理入口全部关闭。角色范围、状态或授权变化及自定义角色删除撤销全部关联用户会话，Redis 失败回滚数据库。删除角色时清理用户角色、角色权限和角色菜单；admin/author/member 禁止删除，角色码创建后不可改。管理员保护仍使用 `AuthorizationProvider.ADMIN_PERMISSIONS` 的固定用户、角色、菜单、权限管理白名单，新增日志权限不自动纳入保护条件。权限字典写入复用同一保护锁与升序关联用户锁，再锁目标权限。权限码创建后不可改；固定后端权限禁止删除（409/STATE_CONFLICT），白名单不随 SQL 新增字典项自动扩大。任意状态菜单引用权限时禁止删除（409/RESOURCE_IN_USE）。删除未被菜单引用的权限时清理角色授权，先撤销全部关联用户的所有会话再提交。权限状态变化也撤销全部关联用户会话（含禁用角色、禁用用户），但保留角色授权及菜单门禁引用；Redis 失败使数据库整笔回滚。

## 数据约束与生命周期

- 主键统一有符号 BIGINT 自增，对应 Java Long；前端 ID 以字符串传输，避免超出 JavaScript 安全整数范围。
- 普通启停状态统一为 `0禁用/隐藏、1启用/展示`，文章、评论、友链的流程状态在字段注释中分别定义。
- 仅文章使用 `deleted_at` 回收站；账号停用、角色/权限启停，关联表直接物理增删，不叠加逻辑删除标志。回收站文章的 slug 不复用，恢复时不会与新文章冲突。
- 文章作者、评论与留言父链、菜单与文件等引用由应用校验。删除分类清空文章的分类，永久删除文章先清理评论、正文、标签、点赞与附件引用，再清空浏览明细的文章引用并删除文章。
- 评论父节点和根节点必须属于同一篇文章。应用创建回复时校验通过审核且可见的父链，再推导顶层根评论 ID。根评论的 `root_id` 为空，`idx_comment_root` 支持按会话树查询，回复关系创建后固定。删除评论时物理移除目标及全部子回复；前台只展示审核通过且祖先可见的内容。
- 点赞/用户角色/角色菜单/角色权限/文章标签都用复合主键去重；不维护易失真的点赞数和评论数副本，按明细统计。浏览数可原子递增。
- 评论与点赞使用真实明细：评论写入先锁操作者、comment配置、文章及评论；点赞先锁操作者再锁文章，全部写事务为 READ COMMITTED。锁后复核原Token、独立操作范围和状态。comment配置只接受不公开、最多16KiB的两项布尔值enabled/reviewRequired，缺失或格式异常返回503；后台提供配置维护HTTP，与评论写入锁同一配置行。公开评论、回复入口和文章计数共用完整祖先链；0/2隐藏分支，计数只含审核通过且全部祖先可见的记录。本人删除固定user_id，后台query/review/moderate分别在SQL限制文章author_id。审核版本包含持久化业务字段，两种分支删除无版本要求。blog_article_like按完整复合键幂等插入/删除，文章列表、详情和热门榜实时取数，互动不改变文章X-Revision。
- 时间统一由应用/连接使用约定时区（建议 UTC）；DATETIME 不自动转换时区，部署时连接、应用和展示要保持一致。发布状态必须有发布时间；禁止未来发布时间的规则由发布接口验证。
- 文章索引覆盖前台状态过滤、分类筛选、作者管理；评论覆盖文章展示、用户查询及审核队列；菜单覆盖父节点排序。新增浏览明细覆盖站点/路径、访客、用户、文章与时间查询；中文全文检索仍按实际查询选择。
- `blog_file` 记录存储键，不保存对象存储密钥。文件类型、大小、路径安全、私密文章附件访问和“文件仍被文章引用时能否删除”由应用/存储层校验；数据库中的元数据不代表文件已经上传成功，存储删除失败需保留元数据供重试。
- `blog_file.upload_usage` 保存上传时的单一用途。空库初始化已包含该列，已有库按[接口开发约定](../docs/API_CONTRACT.md#business)与本目录增量迁移脚本添加列并回填。
- 公开配置接口只返回 `is_public=1`，后台允许修改的配置键/字段采用白名单；不把邮件、数据库、云存储凭据放入站点配置。密码哈希不出现在用户查询响应中，文章 HTML 渲染需要过滤不安全内容。
- 站长资料固定 `profile_id=1`，由有权限的管理者首次保存时创建。公开联系邮箱单独维护。社交链接、简历和音乐为站点全局资源，状态为展示/隐藏，与账号状态独立。
- 留言使用相同的审核状态及分支物理删除规则；父节点创建后不允许修改，根节点通过回复链推导。悄悄话接收者由最早私密祖先的user_id推导，前台仅该接收者与节点作者可读；后台管理另需admin:access及对应ALL权限。回复继承私密父链限制，私密发起者可读取其线程中的后台回复，不能向公众泄露私密节点；完整规则见API第12.10节。`notify_reply` 仅表示意愿，实际通知仍需校验收件邮箱；不从该标志推定邮箱已验证。
- 邮件订阅每用户一条，待验证和已订阅记录独占邮箱。换邮箱时停用旧订阅、清除旧邮箱验证并释放邮箱占用。退订写入退订时间，重新激活清空该时间。确认/退订票据使用 Redis，确认绑定发起的本站用户与当前邮箱；邮件退订链接可持有作用域仅限该订阅的不可猜票据，不能凭邮箱或用户 ID 退订他人。
- 浏览记录的站点、文章与已登录用户由服务端核验；匿名访客指纹可伪造，只用于统计和有限限制，不能用它授予互动权限或封禁某个本站账号。删除访客、用户或文章后将对应浏览明细的关联 ID 置 NULL；总览和排行按保留的明细统计。`blog_article.view_count` 仍是现有累计阅读数，明细清理不反向扣减；明细总数与累计阅读数不要求恒等，不引入旧异步计数同步表。
- 操作日志仅服务端写入，清理需显式 `sys:log:delete`；账号物理清理后保留日志并将用户关联置 NULL。操作摘要、错误、浏览路径与来源 URL 必须在写入前脱敏，不记录密码、Token、票据或密钥。后台用户/角色/权限/菜单及文章写事务已实际产生审计，operation_data 按允许的字段记录，error_message 仅存脱敏错误摘要；成功日志与业务一起提交，失败在回滚后以独立事务写入。访问采集、统计及日志查询/显式清理API已实现。

暂未引入组织部门、租户、聊天、相册、文章版本、独立归档表和额外鉴权会话表；这些不属于当前项目的必需部分。第三方登录仅增加身份绑定，Session/Token 由 Sa-Token 及其存储管理。

### 音频元数据与曲目

迁移仅对能精确匹配现有文件的站内音频路径回填 ID，把已有非空曲目字段标为人工覆盖，不解析媒体、不改播放值。缓存按原音频 ID 保存一份，应用以 UTC 写入解析时间。曲目保存最终生效值，重新解析只更新缓存。

应用锁定并检查文件后，在同一事务维护缓存及 `blog_file_reference`。来源为 `AUDIO_METADATA`，`source_key` 为原音频 ID 的十进制字符串，`file_id` 为非空封面或歌词 ID。覆盖曲目字段仍保留这些引用，它们仅阻止误删，不授权公开读取。替换缓存或删除未被引用的原音频时同步清理旧缓存关联，保留其他来源引用，派生文件按普通文件删除流程处理。

## 实体映射与事务

实体在 `Backend/entity/src/main/java/com/xuan/entity/` 显式映射，友链申请额度由 FriendLinkMapper 直接读写。主键与关联 ID 使用 Long，`view_count`、`size_bytes` 使用 BigInteger，配置 JSON 在模型中保留原始字符串。复合主键关联表不虚构单 ID，关联写入使用明确 SQL。

后端依赖保持 `server → common/entity`。事务、锁后权限复核、资源归属和审计保留在业务服务中；成功审计与业务共同提交，失败审计在回滚后独立写入。MyBatis 一级缓存限定 STATEMENT，避免锁后复用锁前结果。

## 初始化权限

初始化脚本包含文章永久删除、用户删除以及当前评论/留言权限，显式授予内置角色和菜单。后续开发直接维护基线，不向已有开发库自动补权或执行删除。

删除用户时，应用检查文章、评论、文件和留言引用。删除允许后清理角色关联、OAuth、点赞、订阅和友链申请额度，保留浏览记录、审计日志及友链并清除用户引用。保留最后一个有效管理员。

### 邮箱登录与后台认证

注册保存验证过的 `sys_user.email`。后台支持账号密码、当前邮箱验证码和已绑定的第三方账号登录。密码和邮箱登录须通过图形验证码，三种登录方式都要求 `admin:access`。账号邮箱与订阅邮箱各自验证。

### 评论和留言权限

评论和留言发表后不可修改。初始化基线不包含 `blog:comment:updateOwn`、`blog:message:updateOwn`，直接创建发表、回复、查询、删除及后台审核所需的最终权限，不再提供权限增补或停用脚本。

## 演示数据

[demo_data.sql](demo_data.sql) 生成虚构数据，不重建表，也不修改已有管理员、站点配置、角色权限或菜单。

### 导入前提

- 目标为 MySQL 8.0.16+ 的 V2 开发/测试库，已有完整表结构与基础 author/member 角色。
- 先使用当前 [初始化脚本](drifting_leaves_v2.sql) 在空库创建完整表结构、地域/设备字段及基础权限，不需要额外升级脚本。已有开发数据需要保留时，不要直接重复导入初始化脚本。
- 导入前备份目标库。脚本不包含 `USE`，在数据库工具中选择正确的 V2 库后执行整份文件。
- 连接账号需要相关表的 SELECT、INSERT 以及 CREATE TEMPORARY TABLES 权限；脚本中的 UPDATE 只更新本连接的临时映射表。

### 数据范围

以下为完整新 V2 库首次导入时新增的数量；已有相同演示标识的记录会跳过。

| 数据 | 数量 | 覆盖场景 |
| --- | ---: | --- |
| 展示账号 | 8 | 2 位作者、6 位读者，包含停用账号及虚构最近登录信息 |
| 分类 / 标签 | 4 / 6 | 分类展示/隐藏、未分类文章、多标签 |
| 文章 / 正文 | 24 / 24 | 公开、草稿、下架、私密、回收站、未来发布时间、置顶、关闭评论、原创/转载/翻译 |
| 文章标签关联 / 点赞 | 48 / 48 | 多标签筛选、点赞数与本人点赞关联 |
| 评论 | 36 | 根评论、两层回复、待审、通过、驳回三种审核状态、长文本、换行、Emoji、属地和设备未知 |
| 留言 | 32 | 公开/私密、私密回复继承、两层回复、Markdown/纯文本、通知意愿；编辑时间为空 |
| 友链 | 6 | 展示、待审核、下架 |
| 音乐 | 3 | 隐藏的后台占位记录，音频 URL 需自行替换 |
| 邮件订阅 | 6 | 4 条待验证、2 条已退订；不生成激活订阅或邮件票据 |
| 访客 | 18 | 不同省市、IPv4/IPv6、未知地域、正常/临时限制/永久限制/限制到期 |
| 浏览明细 | 240 | 首次导入前 30 天的 Home、Blog、Cv 数据，包含匿名和关联用户记录 |
| 操作日志 | 12 | 虚构的成功/失败操作及可展开的 JSON 快照 |

所有演示账号以 `v2_demo_` 开头，文章等 slug/统计指纹以 `v2-demo-` 开头，评论/留言正文含 `[V2 演示 Cxx/Mxx]` 标识。日志用 `operation_data.demoKey` 标记。

账号没有密码或 OAuth 绑定，不能用来登录，也没有管理员角色；请使用已有账号进行后台检查。邮箱和外部链接使用示例域名，IP 使用文档专用地址，省市为虚构展示值，不代表这些地址的真实地域。音乐默认隐藏，不会加入前台播放器；替换为可播放的真实音频 URL 后再启用。

文章没有封面或附件引用，文件和 OAuth 绑定不伪造。主页与简历可另行使用已有 [cv_demo_data.sql](cv_demo_data.sql)，该脚本保留已有资料；它内置 `USE driftingleaves`，使用其他库名时须先调整。

### 导入方法

在 Navicat、DBeaver 等工具中选择目标 V2 开发库，打开 `demo_data.sql`，使用 UTF-8 执行完整脚本，并开启“遇错停止”。也可从仓库根目录启动 MySQL 客户端，选择隔离的开发库后执行以下命令。

```sql
SOURCE sql/demo_data.sql;
```

脚本按 UTC 写入时间，导入成功后恢复原会话时区。末尾会输出账号、文章、评论、留言、访客、浏览明细的数量，首次完整导入应分别为 **8、24、36、32、18、240**。

若出现错误，立即停止后续语句，在同一连接执行 `ROLLBACK;`，不要忽略错误继续执行末尾的 `COMMIT`，也不要使用客户端的 `--force`。事务只在最终 COMMIT 时持久化；MySQL 不会因普通语句错误自动回滚整笔事务。

**导入成功后重启后端，再刷新页面。** 直接写 SQL 不会触发应用缓存失效。导入不会发送邮件，也不创建 Redis 确认/退订票据；邮件验证、实际音频播放和真实用户行为仍需通过应用测试。

### 重复导入

同一份脚本连续导入不会增加重复记录，也不会重置已修改的文章标题、审核状态、访客限制等。它按演示用户名、slug、正文标识、指纹和日志 demoKey 判断记录；手动改掉这些匹配字段或删掉记录后，再导入可能重新补入原始样例。时间锚点沿用本批首个演示访客，因此再次导入不会自动刷新图表日期。

评论和留言不再生成 `status=3` 的删除占位；删除由应用物理移除记录。演示留言按当前不可二次编辑的规则创建，`edited_at` 保持 NULL。
