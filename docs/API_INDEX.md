# 各端接口索引

[Home、Blog、Cv 公开资源直链及文章 fileUrls](API_CONTRACT.md#public-cdn)

[接口文档总入口](API.md) · [路径与鉴权](API.md#路径与鉴权) · [错误码](API.md#errors) · [开发约定](API_CONTRACT.md)

[管理端](#index-admin) · [博客端](#index-blog) · [主页端](#index-home) · [简历端](#index-cv) · [手机后台](#index-mobile-admin)

按端和业务查找 HTTP 接口与 WebSocket 入口（不包含服务端内部 Servlet 错误分派入口 `/error`）。点击接口名称查看参数、响应和示例。

<a id="index-mobile-admin"></a>

## [Android 手机后台](API_MOBILE_ADMIN.md)

管理站 HTTPS 转发前缀为 `/api/v1/mobile-admin/`。[安卓内部包验证](../App-Android/README.md#内部签名包)

共享的 `/api/v1/admin/` 方法与路径及 Bearer 规则见[Android 接口迁移表](API_MOBILE_ADMIN.md#mobile-reuse)。

| 接口 | 方法与完整路径 |
| --- | --- |
| [获取图形验证码](API_MOBILE_ADMIN.md#mobile-captcha) | `GET /api/v1/mobile-admin/auth/captcha` |
| [用户名密码登录](API_MOBILE_ADMIN.md#mobile-login) | `POST /api/v1/mobile-admin/auth/login` |
| [发送邮箱登录验证码](API_MOBILE_ADMIN.md#mobile-email-login) | `POST /api/v1/mobile-admin/auth/email-code` |
| [邮箱验证码登录](API_MOBILE_ADMIN.md#mobile-email-login) | `POST /api/v1/mobile-admin/auth/email-login` |
| [查询本人资料](API_MOBILE_ADMIN.md#mobile-me) | `GET /api/v1/mobile-admin/me` |
| [查询本人有效角色与权限](API_MOBILE_ADMIN.md#mobile-capabilities) | `GET /api/v1/mobile-admin/me/capabilities` |
| [查询本人可访问菜单树](API_MOBILE_ADMIN.md#mobile-menus) | `GET /api/v1/mobile-admin/me/menus` |
| [查询工作台摘要](API_MOBILE_ADMIN.md#mobile-summary) | `GET /api/v1/mobile-admin/summary` |
| [分页查询待审评论](API_MOBILE_ADMIN.md#mobile-review) | `GET /api/v1/mobile-admin/review/comments` |
| [分页查询待审留言](API_MOBILE_ADMIN.md#mobile-review) | `GET /api/v1/mobile-admin/review/messages` |
| [查询评论详情](API_MOBILE_ADMIN.md#mobile-review-detail) | `GET /api/v1/mobile-admin/review/comments/{id}` |
| [查询评论对话](API_MOBILE_ADMIN.md#mobile-review-detail) | `GET /api/v1/mobile-admin/review/comments/{id}/conversation` |
| [查询留言详情](API_MOBILE_ADMIN.md#mobile-review-detail) | `GET /api/v1/mobile-admin/review/messages/{id}` |
| [查询留言对话](API_MOBILE_ADMIN.md#mobile-review-detail) | `GET /api/v1/mobile-admin/review/messages/{id}/conversation` |
| [审核评论](API_MOBILE_ADMIN.md#mobile-review-write) | `PUT /api/v1/mobile-admin/review/comments/batch-review` |
| [审核留言](API_MOBILE_ADMIN.md#mobile-review-write) | `PUT /api/v1/mobile-admin/review/messages/batch-review` |
| [回复留言](API_MOBILE_ADMIN.md#mobile-review-reply) | `POST /api/v1/mobile-admin/review/messages/{id}/replies` |
| [分页查询文章](API_MOBILE_ADMIN.md#mobile-articles) | `GET /api/v1/mobile-admin/articles` |
| [读取文章详情](API_MOBILE_ADMIN.md#mobile-articles) | `GET /api/v1/mobile-admin/articles/{articleId}` |
| [创建草稿](API_MOBILE_ADMIN.md#mobile-article-save) | `POST /api/v1/mobile-admin/articles` |
| [保存文章](API_MOBILE_ADMIN.md#mobile-article-save) | `PUT /api/v1/mobile-admin/articles/{articleId}` |
| [发布或下架文章](API_MOBILE_ADMIN.md#mobile-article-publish) | `PUT /api/v1/mobile-admin/articles/batch-status` |
| [上传文章图片](API_MOBILE_ADMIN.md#mobile-article-images) | `POST /api/v1/mobile-admin/article-images` |
| [读取文章附件](API_MOBILE_ADMIN.md#mobile-article-images) | `GET /api/v1/mobile-admin/articles/{articleId}/files/{fileId}/content` |
| [查询分类选项](API_MOBILE_ADMIN.md#mobile-article-options) | `GET /api/v1/mobile-admin/categories` |
| [查询标签选项](API_MOBILE_ADMIN.md#mobile-article-options) | `GET /api/v1/mobile-admin/tags` |
| [退出当前设备](API_MOBILE_ADMIN.md#mobile-logout) | `POST /api/v1/mobile-admin/auth/logout` |

工作台摘要与待审评论、留言两类队列保持同一统计口径。

<a id="index-admin"></a>

## 1. [Admin 管理端](API_ADMIN.md#client-admin)

| 跨模块接口（手动排序） | 方法与完整路径 |
| --- | --- |
| [查询及保存菜单手动排序](API_ADMIN.md#manual-order) | `GET / PUT /api/v1/admin/menus/sort-order` |
| [查询及保存分类手动排序](API_ADMIN.md#manual-order) | `GET / PUT /api/v1/admin/categories/sort-order` |
| [查询及保存友链手动排序](API_ADMIN.md#manual-order) | `GET / PUT /api/v1/admin/links/sort-order` |
| [查询及保存音乐手动排序](API_ADMIN.md#manual-order) | `GET / PUT /api/v1/admin/music/sort-order` |
| [查询及保存社交链接手动排序](API_ADMIN.md#manual-order) | `GET / PUT /api/v1/admin/home/social-links/sort-order` |
| [查询及保存简历经历手动排序](API_ADMIN.md#manual-order) | `GET / PUT /api/v1/admin/cv/experiences/sort-order` |
| [查询及保存简历技能手动排序](API_ADMIN.md#manual-order) | `GET / PUT /api/v1/admin/cv/skills/sort-order` |

### 1.1 认证与第三方授权

| 接口 | 方法与完整路径 |
| --- | --- |
| [注册账号](API_ADMIN.md#admin-api-1) | `POST /api/v1/admin/auth/register` |
| [获取图形验证码](API.md#captcha) | `GET /api/v1/admin/auth/captcha` |
| [发送后台邮箱验证码](API_ADMIN.md#admin-auth-email-code) | `POST /api/v1/admin/auth/email-code` |
| [后台邮箱验证码登录](API_ADMIN.md#admin-auth-email-login) | `POST /api/v1/admin/auth/email-login` |
| [账号密码登录](API_ADMIN.md#admin-api-2) | `POST /api/v1/admin/auth/login` |
| [退出当前登录](API_ADMIN.md#admin-api-3) | `POST /api/v1/admin/auth/logout` |
| [查询可用第三方平台](API_ADMIN.md#admin-api-4) | `GET /api/v1/admin/auth/oauth/providers` |
| [发起第三方登录或绑定](API_ADMIN.md#admin-api-5) | `POST /api/v1/admin/auth/oauth/{source}/authorize` |
| [第三方平台授权回调](API_ADMIN.md#admin-api-6) | `GET /api/v1/admin/auth/oauth/{source}/callback` |
| [兑换一次性登录或绑定结果](API_ADMIN.md#admin-api-7) | `POST /api/v1/admin/auth/oauth/exchange` |

### 1.2 本人资料与安全设置

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询本人资料](API_ADMIN.md#admin-api-8) | `GET /api/v1/admin/me` |
| [修改本人资料](API_ADMIN.md#admin-api-9) | `PATCH /api/v1/admin/me/profile` |
| [发送本人换绑验证码](API_ADMIN.md#admin-email-change-code) | `POST /api/v1/admin/me/email-change-code` |
| [设置或修改本站密码](API_ADMIN.md#admin-api-10) | `PUT /api/v1/admin/me/password` |
| [清除本站密码](API_ADMIN.md#admin-api-11) | `DELETE /api/v1/admin/me/password` |
| [查询本人有效角色与权限](API_ADMIN.md#admin-api-12) | `GET /api/v1/admin/me/capabilities` |
| [查询本人可访问菜单树](API_ADMIN.md#admin-api-13) | `GET /api/v1/admin/me/menus` |
| [查询本人第三方绑定](API_ADMIN.md#admin-api-14) | `GET /api/v1/admin/me/oauth-bindings` |
| [解绑本人第三方账号](API_ADMIN.md#admin-api-15) | `DELETE /api/v1/admin/me/oauth-bindings/{source}` |

### 1.3 菜单管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询后台完整菜单树](API_ADMIN.md#api-32) | `GET /api/v1/admin/menus` |
| [查询菜单详情](API_ADMIN.md#api-33) | `GET /api/v1/admin/menus/{menuId}` |
| [创建菜单节点](API_ADMIN.md#api-34) | `POST /api/v1/admin/menus` |
| [修改菜单节点](API_ADMIN.md#api-35) | `PUT /api/v1/admin/menus/{menuId}` |
| [批量切换菜单状态](API_ADMIN.md#batch-menus-status) | `PUT /api/v1/admin/menus/batch-status` |
| [批量删除菜单叶子节点](API_ADMIN.md#batch-menu-delete) | `POST /api/v1/admin/menus/batch-delete` |

### 1.4 用户管理

用户、角色、权限、菜单、操作日志和本人设置的手机共享入口见[系统管理与本人设置](API_MOBILE_ADMIN.md#mobile-system)。

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询用户](API_ADMIN.md#api-16) | `GET /api/v1/admin/users` |
| [查询用户详情](API_ADMIN.md#api-17) | `GET /api/v1/admin/users/{userId}` |
| [查询用户的手机会话](API_ADMIN.md#admin-user-sessions) | `GET /api/v1/admin/users/{userId}/mobile-sessions` |
| [撤销指定手机会话](API_ADMIN.md#admin-user-sessions) | `DELETE /api/v1/admin/users/{userId}/mobile-sessions/{sessionId}` |
| [撤销账号全部会话](API_ADMIN.md#admin-user-sessions) | `DELETE /api/v1/admin/users/{userId}/sessions` |
| [创建用户](API_ADMIN.md#api-18) | `POST /api/v1/admin/users` |
| [修改用户资料](API_ADMIN.md#api-19) | `PUT /api/v1/admin/users/{userId}` |
| [发送目标用户换绑验证码](API_ADMIN.md#admin-user-email-change-code) | `POST /api/v1/admin/users/{userId}/email-change-code` |
| [分配用户角色](API_ADMIN.md#api-20) | `PUT /api/v1/admin/users/{userId}/roles` |
| [批量启用用户](API_ADMIN.md#batch-user-enable) | `PUT /api/v1/admin/users/batch-enable` |
| [批量禁用用户](API_ADMIN.md#batch-user-disable) | `PUT /api/v1/admin/users/batch-disable` |
| [批量删除用户（支持单个）](API_ADMIN.md#batch-user-delete) | `POST /api/v1/admin/users/batch-delete` |

### 1.5 角色与授权管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询角色](API_ADMIN.md#api-21) | `GET /api/v1/admin/roles` |
| [查询角色详情](API_ADMIN.md#api-22) | `GET /api/v1/admin/roles/{roleId}` |
| [创建角色](API_ADMIN.md#api-23) | `POST /api/v1/admin/roles` |
| [修改角色](API_ADMIN.md#api-24) | `PUT /api/v1/admin/roles/{roleId}` |
| [批量切换角色状态](API_ADMIN.md#batch-roles-status) | `PUT /api/v1/admin/roles/batch-status` |
| [配置角色权限与菜单](API_ADMIN.md#api-26) | `PUT /api/v1/admin/roles/{roleId}/grants` |
| [批量删除角色](API_ADMIN.md#batch-role-delete) | `POST /api/v1/admin/roles/batch-delete` |

### 1.6 权限字典管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询权限字典](API_ADMIN.md#api-27) | `GET /api/v1/admin/permissions` |
| [查询权限详情](API_ADMIN.md#api-28) | `GET /api/v1/admin/permissions/{permissionId}` |
| [创建权限字典项](API_ADMIN.md#api-29) | `POST /api/v1/admin/permissions` |
| [修改权限字典项](API_ADMIN.md#api-30) | `PUT /api/v1/admin/permissions/{permissionId}` |
| [批量切换权限状态](API_ADMIN.md#batch-permissions-status) | `PUT /api/v1/admin/permissions/batch-status` |
| [批量删除权限字典项](API_ADMIN.md#batch-permission-delete) | `POST /api/v1/admin/permissions/batch-delete` |

### 1.7 文章与附件

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询后台文章](API_ADMIN.md#api-40) | `GET /api/v1/admin/articles` |
| [查询后台文章详情](API_ADMIN.md#api-41) | `GET /api/v1/admin/articles/{articleId}` |
| [创建草稿文章](API_ADMIN.md#api-42) | `POST /api/v1/admin/articles` |
| [编辑文章](API_ADMIN.md#api-43) | `PUT /api/v1/admin/articles/{articleId}` |
| [读取后台文章附件](API_ADMIN.md#api-86) | `GET /api/v1/admin/articles/{articleId}/files/{fileId}/content` |
| [批量发布或下架文章](API_ADMIN.md#batch-article-status) | `PUT /api/v1/admin/articles/batch-status` |
| [批量将文章移入回收站](API_ADMIN.md#batch-article-recycle) | `POST /api/v1/admin/articles/batch-recycle` |
| [批量恢复回收站文章](API_ADMIN.md#batch-article-restore) | `POST /api/v1/admin/articles/batch-restore` |
| [批量永久删除回收站文章](API_ADMIN.md#batch-article-permanent) | `POST /api/v1/admin/articles/batch-permanent-delete` |

### 1.8 分类与标签

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询后台分类](API_ADMIN.md#api-48) | `GET /api/v1/admin/categories` |
| [查询分类详情](API_ADMIN.md#api-49) | `GET /api/v1/admin/categories/{categoryId}` |
| [创建分类](API_ADMIN.md#api-50) | `POST /api/v1/admin/categories` |
| [修改分类](API_ADMIN.md#api-51) | `PUT /api/v1/admin/categories/{categoryId}` |
| [批量切换分类状态（支持单个分类）](API_ADMIN.md#batch-category-status) | `PUT /api/v1/admin/categories/batch-status` |
| [批量删除分类](API_ADMIN.md#batch-category-delete) | `POST /api/v1/admin/categories/batch-delete` |
| [分页查询后台标签](API_ADMIN.md#api-54) | `GET /api/v1/admin/tags` |
| [查询标签详情](API_ADMIN.md#api-55) | `GET /api/v1/admin/tags/{tagId}` |
| [创建标签](API_ADMIN.md#api-56) | `POST /api/v1/admin/tags` |
| [修改标签](API_ADMIN.md#api-57) | `PUT /api/v1/admin/tags/{tagId}` |
| [批量删除标签](API_ADMIN.md#batch-tag-delete) | `POST /api/v1/admin/tags/batch-delete` |

### 1.9 评论管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询后台评论](API_ADMIN.md#api-63) | `GET /api/v1/admin/comments` |
| [查询后台评论详情](API_ADMIN.md#api-64) | `GET /api/v1/admin/comments/{commentId}` |
| [查询后台评论对话](API_ADMIN.md#admin-comments-conversation) | `GET /api/v1/admin/comments/{commentId}/conversation` |
| [批量审核评论](API_ADMIN.md#batch-comment-review) | `PUT /api/v1/admin/comments/batch-review` |
| [批量删除评论分支](API_ADMIN.md#batch-comment-delete) | `POST /api/v1/admin/comments/batch-delete` |

### 1.10 留言板与审核

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询后台留言](API_ADMIN.md#api-115) | `GET /api/v1/admin/messages` |
| [查询后台留言详情](API_ADMIN.md#api-116) | `GET /api/v1/admin/messages/{id}` |
| [查询后台留言对话](API_ADMIN.md#admin-messages-conversation) | `GET /api/v1/admin/messages/{id}/conversation` |
| [后台回复留言](API_ADMIN.md#api-119) | `POST /api/v1/admin/messages/{id}/replies` |
| [批量审核留言](API_ADMIN.md#batch-message-review) | `PUT /api/v1/admin/messages/batch-review` |
| [批量删除留言分支](API_ADMIN.md#batch-message-delete) | `POST /api/v1/admin/messages/batch-delete` |

### 1.11 友链

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询后台友链](API_ADMIN.md#api-71) | `GET /api/v1/admin/links` |
| [查询友链详情](API_ADMIN.md#api-72) | `GET /api/v1/admin/links/{linkId}` |
| [创建友链](API_ADMIN.md#api-73) | `POST /api/v1/admin/links` |
| [修改友链资料](API_ADMIN.md#api-74) | `PUT /api/v1/admin/links/{linkId}` |
| [审核或批量切换友链状态](API_ADMIN.md#batch-links-status) | `PUT /api/v1/admin/links/batch-status` |
| [批量删除友链](API_ADMIN.md#batch-link-delete) | `POST /api/v1/admin/links/batch-delete` |

后台可[将友链绑定为指定账号的本人申请](API_ADMIN.md#admin-link-source)，列表和详情返回友链来源和当前绑定账号。

### 1.12 站点配置

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询后台配置列表](API_ADMIN.md#api-77) | `GET /api/v1/admin/configs` |
| [查询配置详情](API_ADMIN.md#api-78) | `GET /api/v1/admin/configs/{configKey}` |
| [修改配置](API_ADMIN.md#api-79) | `PUT /api/v1/admin/configs/{configKey}` |

### 1.13 文件管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询文件元数据](API_ADMIN.md#api-80) | `GET /api/v1/admin/files` |
| [查询文件元数据](API_ADMIN.md#api-81) | `GET /api/v1/admin/files/{fileId}` |
| [上传普通附件（音频 ≤128 MiB，支持 MP3/WAV/OGG/FLAC/M4A/AAC/OPUS）](API_ADMIN.md#api-82) | `POST /api/v1/admin/files` |
| [上传公开展示图片](API_ADMIN.md#display-image-upload) | `POST /api/v1/admin/files/display-images` |
| [预览后台原文件](API_ADMIN.md#api-83) | `GET /api/v1/admin/files/{fileId}/content` |
| [查询站内音频内嵌元数据缓存](API_ADMIN.md#audio-metadata) | `GET /api/v1/admin/files/{fileId}/audio-metadata` |
| [重新解析站内音频标签](API_ADMIN.md#audio-metadata-reparse) | `POST /api/v1/admin/files/{fileId}/audio-metadata/reparse` |
| [批量删除未被引用的文件](API_ADMIN.md#batch-file-delete) | `POST /api/v1/admin/files/batch-delete` |

### 1.14 站长资料与社交链接

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询后台站长资料](API_ADMIN.md#api-89) | `GET /api/v1/admin/home/profile` |
| [设置站长资料](API_ADMIN.md#api-90) | `PUT /api/v1/admin/home/profile` |
| [查询后台社交链接](API_ADMIN.md#api-92) | `GET /api/v1/admin/home/social-links` |
| [查询社交链接详情](API_ADMIN.md#api-93) | `GET /api/v1/admin/home/social-links/{id}` |
| [创建社交链接](API_ADMIN.md#api-94) | `POST /api/v1/admin/home/social-links` |
| [修改社交链接](API_ADMIN.md#api-95) | `PUT /api/v1/admin/home/social-links/{id}` |
| [批量切换社交链接状态](API_ADMIN.md#batch-home-social-links-status) | `PUT /api/v1/admin/home/social-links/batch-status` |
| [批量删除社交链接](API_ADMIN.md#batch-social-delete) | `POST /api/v1/admin/home/social-links/batch-delete` |

### 1.15 简历经历与技能

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询后台简历经历](API_ADMIN.md#api-98) | `GET /api/v1/admin/cv/experiences` |
| [查询简历经历详情](API_ADMIN.md#api-99) | `GET /api/v1/admin/cv/experiences/{id}` |
| [创建简历经历](API_ADMIN.md#api-100) | `POST /api/v1/admin/cv/experiences` |
| [修改简历经历](API_ADMIN.md#api-101) | `PUT /api/v1/admin/cv/experiences/{id}` |
| [批量切换简历经历状态](API_ADMIN.md#batch-cv-experiences-status) | `PUT /api/v1/admin/cv/experiences/batch-status` |
| [批量删除简历经历](API_ADMIN.md#batch-experience-delete) | `POST /api/v1/admin/cv/experiences/batch-delete` |
| [查询后台简历技能](API_ADMIN.md#api-104) | `GET /api/v1/admin/cv/skills` |
| [查询技能详情](API_ADMIN.md#api-105) | `GET /api/v1/admin/cv/skills/{id}` |
| [创建简历技能](API_ADMIN.md#api-106) | `POST /api/v1/admin/cv/skills` |
| [修改简历技能](API_ADMIN.md#api-107) | `PUT /api/v1/admin/cv/skills/{id}` |
| [批量切换技能状态](API_ADMIN.md#batch-cv-skills-status) | `PUT /api/v1/admin/cv/skills/batch-status` |
| [批量删除简历技能](API_ADMIN.md#batch-skill-delete) | `POST /api/v1/admin/cv/skills/batch-delete` |

### 1.16 背景音乐

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询后台音乐](API_ADMIN.md#api-121) | `GET /api/v1/admin/music` |
| [查询音乐详情](API_ADMIN.md#api-122) | `GET /api/v1/admin/music/{id}` |
| [创建音乐](API_ADMIN.md#api-123) | `POST /api/v1/admin/music` |
| [修改音乐](API_ADMIN.md#api-124) | `PUT /api/v1/admin/music/{id}` |
| [批量切换音乐状态](API_ADMIN.md#batch-music-status) | `PUT /api/v1/admin/music/batch-status` |
| [批量删除音乐](API_ADMIN.md#batch-music-delete) | `POST /api/v1/admin/music/batch-delete` |

### 1.17 邮件订阅管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询后台邮件订阅](API_ADMIN.md#api-131) | `GET /api/v1/admin/rss-subscriptions` |
| [查询邮件订阅详情](API_ADMIN.md#api-132) | `GET /api/v1/admin/rss-subscriptions/{id}` |
| [批量管理邮件订阅状态](API_ADMIN.md#batch-subscription-status) | `PUT /api/v1/admin/rss-subscriptions/batch-status` |
| [批量删除邮件订阅](API_ADMIN.md#batch-subscription-delete) | `POST /api/v1/admin/rss-subscriptions/batch-delete` |

### 1.18 访客管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询访客](API_ADMIN.md#api-138) | `GET /api/v1/admin/visitors` |
| [查询访客详情](API_ADMIN.md#api-139) | `GET /api/v1/admin/visitors/{id}` |
| [批量封禁访客 IP](API_ADMIN.md#batch-visitor-block) | `PUT /api/v1/admin/visitors/batch-block` |
| [批量解除访客封禁](API_ADMIN.md#batch-visitor-unblock) | `PUT /api/v1/admin/visitors/batch-unblock` |
| [批量删除访客统计记录](API_ADMIN.md#batch-visitor-delete) | `POST /api/v1/admin/visitors/batch-delete` |

### 1.19 浏览记录管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询浏览记录](API_ADMIN.md#api-143) | `GET /api/v1/admin/page-views` |
| [批量清理浏览记录](API_ADMIN.md#batch-page-view-delete) | `POST /api/v1/admin/page-views/batch-delete` |

### 1.20 统计报表

统计报表支持单次最多10年，趋势按日/月/年自动选择周期，详见[统计约定](API_CONTRACT.md#1213-访问统计报表与时间口径)。网页与安卓错误操作可重置至最近7天和全部站点。

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询后台统计总览](API_ADMIN.md#api-146) | `GET /api/v1/admin/statistics/overview` |
| [查询浏览趋势](API_ADMIN.md#api-147) | `GET /api/v1/admin/statistics/page-views` |
| [查询新访客趋势](API_ADMIN.md#api-148) | `GET /api/v1/admin/statistics/visitors` |
| [查询访客省份分布](API_ADMIN.md#api-149) | `GET /api/v1/admin/statistics/provinces` |
| [查询文章访问排行](API_ADMIN.md#api-150) | `GET /api/v1/admin/statistics/articles` |
| [查询访问来源排行](API_ADMIN.md#admin-statistics-referers) | `GET /api/v1/admin/statistics/referers` |

### 1.21 操作日志

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询操作日志](API_ADMIN.md#api-151) | `GET /api/v1/admin/operation-logs` |
| [查询操作日志详情](API_ADMIN.md#api-152) | `GET /api/v1/admin/operation-logs/{id}` |
| [查询操作类型字典](API_ADMIN.md#operation-log-types) | `GET /api/v1/admin/operation-logs/types` |
| [批量清理操作日志](API_ADMIN.md#batch-log-delete) | `POST /api/v1/admin/operation-logs/batch-delete` |

### 1.22 [后台统一操作公共约定](API_ADMIN.md#admin-batch)

单条和批量操作共用同一接口，每次提交 1 至 100 项。逐项版本校验、事务和文件处理结果见[统一操作](API_ADMIN.md#admin-batch)，实现与验收见[开发约定](API_CONTRACT.md#batch-contract)。

### 1.23 安全上报

| 接口 | 方法与完整路径 |
| --- | --- |
| [未知路由上报](API.md#not-found-protection) | `POST /api/v1/admin/security/not-found` |

<a id="index-blog"></a>

## 2. [Blog 博客端](API_BLOG.md#client-blog)

### 2.1 认证与第三方授权

| 接口 | 方法与完整路径 |
| --- | --- |
| [注册账号](API_BLOG.md#api-1) | `POST /api/v1/blog/auth/register` |
| [获取图形验证码](API.md#captcha) | `GET /api/v1/blog/auth/captcha` |
| [获取评论和留言数字题目](API_BLOG.md#blog-auth-math-captcha) | `GET /api/v1/blog/auth/math-captcha` |
| [发送博客邮箱验证码](API_BLOG.md#blog-auth-email-code) | `POST /api/v1/blog/auth/email-code` |
| [博客邮箱验证码登录](API_BLOG.md#blog-auth-email-login) | `POST /api/v1/blog/auth/email-login` |
| [账号密码登录](API_BLOG.md#api-2) | `POST /api/v1/blog/auth/login` |
| [退出当前登录](API_BLOG.md#api-3) | `POST /api/v1/blog/auth/logout` |
| [查询可用第三方平台](API_BLOG.md#api-4) | `GET /api/v1/blog/auth/oauth/providers` |
| [发起第三方登录或绑定](API_BLOG.md#api-5) | `POST /api/v1/blog/auth/oauth/{source}/authorize` |
| [第三方平台授权回调](API_BLOG.md#api-6) | `GET /api/v1/blog/auth/oauth/{source}/callback` |
| [兑换一次性登录或绑定结果](API_BLOG.md#api-7) | `POST /api/v1/blog/auth/oauth/exchange` |

### 2.2 本人资料与安全设置

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询本人资料](API_BLOG.md#api-8) | `GET /api/v1/blog/me` |
| [修改本人资料](API_BLOG.md#api-9) | `PATCH /api/v1/blog/me/profile` |
| [发送本人换绑验证码](API_BLOG.md#blog-email-change-code) | `POST /api/v1/blog/me/email-change-code` |
| [设置或修改本站密码](API_BLOG.md#api-10) | `PUT /api/v1/blog/me/password` |
| [清除本站密码](API_BLOG.md#api-11) | `DELETE /api/v1/blog/me/password` |
| [查询本人有效角色与权限](API_BLOG.md#api-12) | `GET /api/v1/blog/me/capabilities` |
| [查询本人可访问菜单树](API_BLOG.md#api-13) | `GET /api/v1/blog/me/menus` |
| [查询本人第三方绑定](API_BLOG.md#api-14) | `GET /api/v1/blog/me/oauth-bindings` |
| [解绑本人第三方账号](API_BLOG.md#api-15) | `DELETE /api/v1/blog/me/oauth-bindings/{source}` |

### 2.3 文章与附件

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询公开文章](API_BLOG.md#api-37) | `GET /api/v1/blog/articles` |
| [按 slug 查询公开文章详情](API_BLOG.md#api-38) | `GET /api/v1/blog/articles/{slug}` |
| [分页查询文章月归档](API_BLOG.md#api-39) | `GET /api/v1/blog/archives` |
| [查询文章热门榜](API_BLOG.md#api-87) | `GET /api/v1/blog/article-rankings` |
| [分页查询文章公开评论](API_BLOG.md#api-59) | `GET /api/v1/blog/articles/{articleId}/comments` |
| [发表评论或回复](API_BLOG.md#api-60) | `POST /api/v1/blog/articles/{articleId}/comments` |
| [查询本人点赞状态](API_BLOG.md#api-67) | `GET /api/v1/blog/articles/{articleId}/like` |
| [点赞文章](API_BLOG.md#api-68) | `PUT /api/v1/blog/articles/{articleId}/like` |
| [取消文章点赞](API_BLOG.md#api-69) | `DELETE /api/v1/blog/articles/{articleId}/like` |
| [读取公开文章附件](API_BLOG.md#api-85) | `GET /api/v1/blog/articles/{articleId}/files/{fileId}/content` |
| [前台按作者查询公开文章（扩展既有接口）](API_BLOG.md#article-author-query) | `GET /api/v1/blog/articles` |

### 2.4 作者主页

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询公开作者](API_BLOG.md#api-154) | `GET /api/v1/blog/authors` |
| [查询作者公开资料](API_BLOG.md#api-155) | `GET /api/v1/blog/authors/{userId}` |

### 2.5 分类与标签

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询公开分类](API_BLOG.md#api-47) | `GET /api/v1/blog/categories` |
| [分页查询公开标签](API_BLOG.md#api-53) | `GET /api/v1/blog/tags` |
| [按 slug 查询公开分类详情](API_BLOG.md#api-156) | `GET /api/v1/blog/categories/{slug}` |
| [按 slug 查询公开标签详情](API_BLOG.md#api-157) | `GET /api/v1/blog/tags/{slug}` |

### 2.6 留言板与审核

评论和留言的免审条件及状态见[审核规则](API_BLOG.md#discussion-review)。

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页读取可见留言或回复](API_BLOG.md#api-109) | `GET /api/v1/blog/messages` |
| [发表或回复留言](API_BLOG.md#api-110) | `POST /api/v1/blog/messages` |

### 2.7 本人评论

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询本人评论](API_BLOG.md#api-61) | `GET /api/v1/blog/me/comments` |
| [查询本人评论详情](API_BLOG.md#本人评论详情) | `GET /api/v1/blog/me/comments/{commentId}` |
| [删除本人评论](API_BLOG.md#api-62) | `DELETE /api/v1/blog/me/comments/{commentId}` |

### 2.8 本人留言

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询本人留言](API_BLOG.md#api-111) | `GET /api/v1/blog/me/messages` |
| [查询本人留言详情](API_BLOG.md#api-112) | `GET /api/v1/blog/me/messages/{id}` |
| [删除本人留言](API_BLOG.md#api-114) | `DELETE /api/v1/blog/me/messages/{id}` |

### 2.9 本人点赞记录

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询本人点赞的文章](API_BLOG.md#api-158) | `GET /api/v1/blog/me/liked-articles` |

### 2.10 本人邮件订阅

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询本人邮件订阅](API_BLOG.md#api-126) | `GET /api/v1/blog/me/rss-subscription` |
| [申请或修改本人邮件订阅](API_BLOG.md#api-127) | `PUT /api/v1/blog/me/rss-subscription` |
| [确认本人订阅邮箱](API_BLOG.md#api-128) | `POST /api/v1/blog/me/rss-subscription/confirm` |
| [取消本人邮件订阅](API_BLOG.md#api-129) | `DELETE /api/v1/blog/me/rss-subscription` |

### 2.11 友链

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询公开友链](API_BLOG.md#api-70) | `GET /api/v1/blog/links` |
| [查询本人友链申请](API_BLOG.md#link-application-get) | `GET /api/v1/blog/me/link-application` |
| [提交友链申请](API_BLOG.md#link-application-create) | `POST /api/v1/blog/me/link-application` |
| [删除本人友链申请](API_BLOG.md#link-application-delete) | `DELETE /api/v1/blog/me/link-application/{linkId}` |

### 2.12 站点配置

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询公开站点配置](API_BLOG.md#api-76) | `GET /api/v1/blog/configs` |

### 2.13 站长资料与社交链接

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询站长公开资料](API_BLOG.md#blog-api-88) | `GET /api/v1/blog/profile` |
| [查询公开社交链接](API_BLOG.md#blog-api-91) | `GET /api/v1/blog/social-links` |

### 2.14 背景音乐

| 接口 | 方法与完整路径 |
| --- | --- |
| [分页查询公开播放列表](API_BLOG.md#api-120) | `GET /api/v1/blog/music` |
| [读取公开音乐文件](API_BLOG.md#music-file-content) | `GET /api/v1/blog/music/files/{fileId}/content` |

### 2.15 邮件订阅管理

| 接口 | 方法与完整路径 |
| --- | --- |
| [通过邮件链接退订](API_BLOG.md#api-130) | `POST /api/v1/blog/rss-subscriptions/unsubscribe` |

### 2.16 RSS 与站点地图

| 接口 | 方法与完整路径 |
| --- | --- |
| [读取公开RSS Feed](API_BLOG.md#api-135) | `GET /api/v1/blog/rss.xml` |
| [读取公开站点地图](API_BLOG.md#api-136) | `GET /api/v1/blog/sitemap.xml` |

### 2.17 统计报表

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询公开博客统计](API_BLOG.md#api-145) | `GET /api/v1/blog/statistics` |

### 2.18 浏览统计采集

| 接口 | 方法与完整路径 |
| --- | --- |
| [记录站点页面浏览](API_BLOG.md#api-137) | `POST /api/v1/blog/analytics/page-views` |

### 2.19 实时在线人数

| 接口 | 方法与完整路径 |
| --- | --- |
| [申请一次性在线票据（支持跨站浏览器去重）](API_BLOG.md#api-160) | `POST /api/v1/blog/analytics/online/tickets` |
| [加入原生 WebSocket 并接收快照](API_BLOG.md#online-websocket) | `WebSocket /api/v1/blog/ws/online` |

### 2.20 公开展示图片

| 接口 | 方法与完整路径 |
| --- | --- |
| [读取公开展示图片](API_BLOG.md#display-image-content) | `GET /api/v1/blog/display-images/{fileId}` |

### 2.21 安全上报

| 接口 | 方法与完整路径 |
| --- | --- |
| [未知路由上报](API.md#not-found-protection) | `POST /api/v1/blog/security/not-found` |

<a id="index-home"></a>

## 3. [Home 主页端](API_HOME.md#client-home)

### 3.1 站点配置

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询公开站点配置](API_HOME.md#home-api-76) | `GET /api/v1/home/configs` |

### 3.2 站长资料与社交链接

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询站长公开资料](API_HOME.md#api-88) | `GET /api/v1/home/profile` |
| [查询公开社交链接](API_HOME.md#api-91) | `GET /api/v1/home/social-links` |

### 3.3 浏览统计采集

| 接口 | 方法与完整路径 |
| --- | --- |
| [记录站点页面浏览](API_HOME.md#home-api-137) | `POST /api/v1/home/analytics/page-views` |

### 3.4 实时在线人数

| 接口 | 方法与完整路径 |
| --- | --- |
| [申请一次性在线票据（支持跨站浏览器去重）](API_HOME.md#home-api-160) | `POST /api/v1/home/analytics/online/tickets` |
| [加入原生 WebSocket 并接收快照](API_HOME.md#home-online-websocket) | `WebSocket /api/v1/home/ws/online` |

<a id="index-cv"></a>

## 4. [Cv 简历端](API_CV.md#client-cv)

### 4.1 站点配置

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询公开站点配置](API_CV.md#cv-api-76) | `GET /api/v1/cv/configs` |

### 4.2 站长资料与社交链接

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询站长公开资料](API_CV.md#cv-api-88) | `GET /api/v1/cv/profile` |
| [查询公开社交链接](API_CV.md#cv-api-91) | `GET /api/v1/cv/social-links` |

### 4.3 简历经历与技能

| 接口 | 方法与完整路径 |
| --- | --- |
| [查询公开简历经历](API_CV.md#api-97) | `GET /api/v1/cv/experiences` |
| [查询公开简历技能](API_CV.md#api-103) | `GET /api/v1/cv/skills` |

### 4.4 浏览统计采集

| 接口 | 方法与完整路径 |
| --- | --- |
| [记录站点页面浏览](API_CV.md#cv-api-137) | `POST /api/v1/cv/analytics/page-views` |

### 4.5 实时在线人数

| 接口 | 方法与完整路径 |
| --- | --- |
| [申请一次性在线票据（支持跨站浏览器去重）](API_CV.md#cv-api-160) | `POST /api/v1/cv/analytics/online/tickets` |
| [加入原生 WebSocket 并接收快照](API_CV.md#cv-online-websocket) | `WebSocket /api/v1/cv/ws/online` |
