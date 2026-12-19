package com.xuan.constant;

/** 接口响应与业务异常提示。 */
public final class MessageConstant {

    private MessageConstant() {
    }

    // 提供角色、权限、菜单和操作日志提示。
    public static final String ADMIN_ENDPOINT_PERMISSION_UNDECLARED = "当前后台操作无法使用，请联系站点管理员。";
    public static final String ROLE_CODE_CONFLICT = "角色编码已存在，不允许重复，请修改后重试。";
    public static final String PERMISSION_CODE_CONFLICT = "权限编码已存在，不允许重复，请修改后重试。";
    public static final String MENU_CODE_CONFLICT = "菜单编码已存在，不允许重复，请修改后重试。";
    public static final String ROUTE_NAME_CONFLICT = "路由名称已存在，不允许重复，请修改后重试。";
    public static final String ROUTE_PATH_CONFLICT = "路由路径已存在，不允许重复，请修改后重试。";
    public static final String MENU_CHECKPOINT_MISSING = "暂时无法保存菜单设置，请联系站点管理员。";
    public static final String BUTTON_ROUTE_NOT_ALLOWED = "按钮不能配置路由名称、路由路径或页面组件，请清空这些设置。";
    public static final String BUTTON_NAVIGATION_NOT_ALLOWED = "按钮不能显示在导航菜单中，请关闭显示设置。";
    public static final String MENU_ROUTE_REQUIRED = "目录和页面必须填写路由名称及路由路径。";
    public static final String INVALID_PAGE_COMPONENT = "页面组件无效，请从组件列表重新选择。";
    public static final String PAGE_ONLY_CACHING = "只有页面支持缓存，目录和按钮请关闭缓存设置。";
    public static final String INVALID_MENU_ICON = "菜单图标无效，请从图标列表重新选择。";
    public static final String DIRECTORY_PERMISSION_NOT_ALLOWED = "目录不需要绑定权限，请清空权限设置。";
    public static final String MENU_PERMISSION_REQUIRED = "页面和按钮必须绑定有效权限，请重新选择权限。";
    public static final String INVALID_INTERNAL_ROUTE_PATH = "路由路径格式无效，请填写以 / 开头的站内路径，例如 /articles。";
    public static final String INVALID_MENU_ROUTE_PATH = "路由路径须以 / 开头，只能使用英文字符，不能包含空格、查询参数、锚点或上级目录。";
    public static final String MENU_CYCLE = "不能将菜单移到它自己或下级菜单下。";
    public static final String BUTTON_REQUIRES_PAGE = "按钮必须属于页面";
    public static final String INVALID_MENU_PARENT = "所选上级菜单不存在或不适用于此菜单，请重新选择。";
    public static final String MENU_NOT_FOUND = "菜单不存在";
    public static final String MENU_HAS_CHILDREN = "请先移走或删除下级菜单。";
    public static final String AUDIT_LOG_NOT_FOUND = "日志不存在";
    public static final String ADMIN_ROLE_NOT_INITIALIZED = "管理员角色设置有误，请联系站点管理员。";
    public static final String PERMISSION_NOT_FOUND = "权限不存在";
    public static final String BUILT_IN_PERMISSION_CANNOT_DELETE = "系统自带的权限不能删除。";
    public static final String PERMISSION_IN_USE = "该权限仍被菜单使用，请先解除绑定。";
    public static final String LAST_ADMIN_REQUIRED = "请至少保留一个能够登录后台的管理员账号。";
    public static final String INVALID_PERMISSION_IDS = "所选权限不存在或已停用，请重新选择。";
    public static final String INVALID_MENU_PERMISSIONS = "请确认所选菜单及其各级上级菜单都已启用，并选中相关页面和按钮所需的权限。";
    public static final String INVALID_MENU_ANCESTOR = "所选菜单的上级结构不符合要求，请调整菜单后重试。";
    public static final String ROLE_NOT_FOUND = "角色不存在";
    public static final String BUILT_IN_ROLE_CANNOT_DELETE = "内置角色禁止删除";

    // 提供文章、分类和标签提示。
    public static final String SLUG_CONFLICT = "URL 标识已存在，不允许重复，请修改后重试。";
    public static final String CATEGORY_NAME_CONFLICT = "分类名称已存在，不允许重复，请修改后重试。";
    public static final String CATEGORY_SLUG_CONFLICT = "分类 URL 标识已存在，不允许重复，请修改后重试。";
    public static final String TAG_NAME_CONFLICT = "标签名称已存在，不允许重复，请修改后重试。";
    public static final String TAG_SLUG_CONFLICT = "标签 URL 标识已存在，不允许重复，请修改后重试。";
    public static final String INVALID_ATTACHMENT_OR_COVER = "文章附件或封面地址无效，请先保存草稿，再通过当前文章上传并插入图片；外部封面请使用有效的 HTTP(S) 地址。";
    public static final String ARTICLE_NOT_FOUND = "文章不存在";
    public static final String AUTHOR_NOT_FOUND = "作者不存在";
    public static final String CATEGORY_NOT_FOUND = "分类不存在";
    public static final String PUBLISH_DRAFT_FIRST = "草稿须先发布";
    public static final String REFERENCES_CHANGED = "文章的附件或标签已有变化，请刷新详情后再操作。";
    public static final String TAG_NOT_FOUND = "标签不存在";
    public static final String MARKDOWN_TOO_LARGE = "文章正文不能超过 1 MiB，请缩短后重试。";
    public static final String ORIGINAL_URL_REQUIRED = "转载或翻译文章需要填写有效的原文链接。";
    public static final String INVALID_PUBLICATION_CONTENT = "请填写文章正文，转载或翻译的文章还需填写有效的原文链接。";
    public static final String TRASH_ARTICLE_READ_ONLY = "回收站文章不可编辑或发布";
    public static final String BODY_TEMPORARILY_UNAVAILABLE = "文章正文暂不可用";
    public static final String ARTICLE_NOT_IN_TRASH = "文章不在回收站";
    public static final String DELETE_REQUIRES_TRASH = "仅允许永久删除回收站文章";
    public static final String BODY_UNAVAILABLE = "文章正文不可用";

    // 提供账号、认证和会话提示。
    public static final String OAUTH_PROVIDER_NOT_FOUND = "平台不存在或未启用";
    public static final String INVALID_AVATAR_URL = "头像地址无效，请填写以 http:// 或 https:// 开头的公开图片地址。";
    public static final String ADMIN_LOGIN_REQUIRED = "请重新登录后台";
    public static final String LOGIN_REQUIRED = "请重新登录";
    public static final String MOBILE_SESSION_NOT_FOUND = "找不到该设备的登录记录，请刷新列表。";
    public static final String RECENT_AUTH_REQUIRED = "请重新验证身份，并在五分钟内完成操作。";
    public static final String CAPTCHA_INVALID = "验证码错误或已失效，请重新获取";
    public static final String EMAIL_CODE_INVALID = "邮箱验证码错误或已失效，请重新发送";
    public static final String OAUTH_FLOW_EXPIRED = "授权流程已失效，请重新发起";
    public static final String MIXED_CREDENTIALS = "登录信息有冲突，请重新登录后重试。";
    public static final String OPERATION_FORBIDDEN = "没有操作权限";
    public static final String USERNAME_CONFLICT = "用户名已被使用，请更换用户名。";
    public static final String EMAIL_CONFLICT = "邮箱已被使用，请更换邮箱。";
    public static final String OAUTH_IDENTITY_CONFLICT = "该第三方账号已绑定其他账号，请更换第三方账号。";
    public static final String OAUTH_PROVIDER_CONFLICT = "当前账号已绑定该平台，请先解除已有绑定。";
    public static final String OAUTH_ISSUER_MISMATCH = "未能确认第三方授权来源，请重新发起授权。";
    public static final String ACCOUNT_DISABLED = "账号已禁用";
    public static final String SESSION_ACCOUNT_CHANGED = "登录账号已变化，请刷新页面后重试";
    public static final String MANAGE_ALL_FORBIDDEN = "当前账号没有管理全部记录的权限，请联系管理员授权。";
    public static final String OAUTH_HTTPS_REQUIRED = "请通过安全链接（HTTPS）打开本站后再使用第三方授权。";
    public static final String OAUTH_CANCELLED = "平台授权已取消";
    public static final String OAUTH_FAILED = "第三方授权失败，请重新发起";
    public static final String OAUTH_IDENTITY_INVALID = "未能确认第三方账号，请重新授权。";
    public static final String USER_NOT_FOUND = "用户不存在";
    public static final String INVALID_ROLE_IDS = "所选角色不存在或已停用，请重新选择。";
    public static final String USER_IN_USE = "该用户仍有关联的文章、评论、文件或留言，暂时无法删除。";
    public static final String INVALID_CREDENTIALS = "账号或密码错误";
    public static final String EMAIL_NOT_REGISTERED = "该邮箱未注册";
    public static final String NEW_EMAIL_REQUIRED = "请填写要绑定的新邮箱";
    public static final String NEW_EMAIL_CODE_REQUIRED = "请填写新邮箱中的验证码";
    public static final String CURRENT_PASSWORD_UNEXPECTED = "当前账号尚未设置密码，请清空当前密码后再设置新密码。";
    public static final String PASSWORD_NOT_SET = "尚未设置密码";
    public static final String LOGIN_METHOD_REQUIRED = "至少保留一种可用登录方式";
    public static final String OAUTH_BINDING_NOT_FOUND = "未绑定该平台";
    public static final String OAUTH_REGISTRATION_REQUIRED = "请先使用邮箱注册，再到个人设置绑定第三方账号";
    public static final String OAUTH_BINDING_CHANGED = "绑定已变化，请重新发起";
    public static final String OAUTH_IDENTITY_ALREADY_BOUND = "该第三方账号已被绑定，请更换账号。";
    public static final String OAUTH_IDENTITY_UNBOUND = "该第三方账号已解除绑定，请重新授权。";
    public static final String MEMBER_ROLE_UNAVAILABLE = "暂时无法创建账号，请联系站点管理员。";
    public static final String USERNAME_ALREADY_USED = "用户名已被使用";
    public static final String EMAIL_ALREADY_USED = "邮箱已被使用";
    public static final String USERNAME_AND_EMAIL_ALREADY_USED = "用户名和邮箱均已被使用";
    public static final String CURRENT_PASSWORD_REQUIRED = "必须提供正确密码";

    // 提供评论、留言、友链和订阅提示。
    public static final String SUBSCRIPTION_TICKET_INVALID = "订阅链接无效或已过期，请重新申请。";
    public static final String USER_SUBSCRIPTION_CONFLICT = "当前账号已有订阅，请刷新页面后修改已有订阅。";
    public static final String SUBSCRIPTION_EMAIL_CONFLICT = "订阅邮箱已被使用，请更换邮箱。";
    public static final String ARTICLE_COMMENT_CONFLICT = "这条文章评论已存在，请刷新评论列表后重试。";
    public static final String COMMENTS_CLOSED = "评论已关闭";
    public static final String PARENT_COMMENT_NOT_REPLYABLE = "这条评论已无法回复，请刷新评论列表。";
    public static final String COMMENT_CONFIG_UNAVAILABLE = "评论配置不可用";
    public static final String COMMENT_RELATIONSHIP_INVALID = "该文章的评论关联异常，暂时无法删除文章，请联系站点管理员。";
    public static final String COMMENT_NOT_FOUND = "评论不存在";
    public static final String DELETE_EXISTING_LINK_APPLICATION = "请先删除已有的友链申请";
    public static final String LINK_APPLICATION_LIMIT = "今天的友链申请次数已用完";
    public static final String LINK_NOT_FOUND = "友链不存在";
    public static final String INVALID_LINK_URL = "友链地址无效，请填写以 http:// 或 https:// 开头的外部地址。";
    public static final String INVALID_LINK_AVATAR_URL = "友链头像地址无效，请填写以 http:// 或 https:// 开头的外部图片地址。";
    public static final String LINK_APPLICANT_UNAVAILABLE = "所选用户不存在或已禁用。";
    public static final String LINK_APPLICATION_EXISTS = "所选用户已有友链申请。";
    public static final String MESSAGE_CONFIG_UNAVAILABLE = "留言配置不可用";
    public static final String MESSAGES_CLOSED = "留言已关闭";
    public static final String VIEW_ALL_MESSAGES_FORBIDDEN = "没有查询全部留言的权限";
    public static final String MESSAGE_NOT_FOUND = "留言不存在";
    public static final String INVALID_MESSAGE_STATE = "留言状态不允许此操作";
    public static final String REVIEW_COMMENT_QUERY_FORBIDDEN = "没有评论查询权限";
    public static final String REVIEW_MESSAGE_QUERY_FORBIDDEN = "没有留言查询权限";
    public static final String ACCOUNT_EMAIL_REQUIRED = "请先在个人资料中设置账号邮箱";
    public static final String SUBSCRIPTION_EMAIL_MISMATCH = "订阅邮箱必须与当前登录账号邮箱一致";
    public static final String SUBSCRIBER_UNAVAILABLE = "当前邮箱尚未验证或用户已停用";
    public static final String SUBSCRIPTION_NOT_FOUND = "订阅不存在";

    // 提供文件校验和存储提示。
    public static final String INVALID_OSS_UPLOAD = "无法上传此文件，请确认文件非空且格式受支持；图片限10 MiB、音频限128 MiB、歌词限1 MiB。";
    public static final String FILE_NOT_FOUND = "文件不存在";
    public static final String INVALID_OBJECT_KEY = "文件地址无效，请从本站文件列表重新选择。";
    public static final String OBJECT_STORAGE_UNAVAILABLE = "文件存储暂不可用，请稍后重试。";
    public static final String INVALID_ATTACHMENT_URL = "附件地址无效，请从本站文件列表重新选择，不要填写存储直链或修改附件地址。";
    public static final String INVALID_FILE_PUBLIC_ORIGINS = "文件来源地址须以 http:// 或 https:// 开头，只填写主机和可选端口。";
    public static final String INVALID_IMAGE_OUTPUT_FORMAT = "图片输出格式仅支持 webp、png 或 jpeg";
    public static final String UPLOAD_TOO_LARGE = "上传内容过大：图片限 10 MiB、音频限 128 MiB、歌词限 1 MiB。请缩小文件后重试。";
    public static final String UNREADABLE_UPLOAD = "未能读取上传文件，请重新选择文件后上传。";
    public static final String FILE_STORAGE_CONFLICT = "文件存储记录已存在，请重新选择文件上传。";
    public static final String UPLOAD_REQUEST_TOO_LARGE = "单次上传不能超过129 MiB，请缩小文件后重试。";
    public static final String INVALID_UPLOAD_REQUEST = "文件请求无效，请刷新页面后重试；上传时请每次选择一个文件。";
    public static final String UNRECOGNIZED_CONTENT = "文件内容无法识别，请确认文件未损坏且与扩展名一致，重新选择后上传。";
    public static final String INVALID_UPLOAD_USAGE = "上传用途无效或与文件类型不符。";
    public static final String INVALID_MUSIC_FILE_URL = "音乐文件地址无效，请从本站文件列表重新选择，或填写有效的外部 HTTP(S) 地址。";
    public static final String REFERENCED_FILE_NOT_ACCESSIBLE = "所选文件不存在或当前账号无权访问，请重新选择。";
    public static final String INVALID_FILENAME_OR_EMPTY_FILE = "文件不能为空，文件名须为 1 至 255 个字符，请重新选择文件。";
    public static final String UNSUPPORTED_FILE_TYPE = "不支持此文件类型，请选择 PNG/JPEG/WebP 图片、MP3/WAV/OGG/FLAC/M4A/AAC/OPUS 音频或 LRC/JSON/TXT 歌词。";
    public static final String PNG_OR_JPEG_REQUIRED = "请选择 PNG 或 JPEG 图片。";
    public static final String FILE_IN_USE = "此文件仍被站内内容使用，请先移除相关引用。";
    public static final String FILE_TOO_LARGE = "图片不能超过 10 MiB，音频不能超过 128 MiB，歌词不能超过 1 MiB。";
    public static final String FILE_OR_REFERENCE_NOT_FOUND = "文件或引用内容不存在";
    public static final String FILE_STORAGE_UNAVAILABLE = "文件存储暂不可用";
    public static final String FILE_SERVICE_UNAVAILABLE = "文件服务暂不可用";
    public static final String FILE_CLEANUP_FAILED = "文件清理失败";
    public static final String MUSIC_TITLE_REQUIRED = "音频没有可用标题，请手动填写并选择覆盖标题。";
    public static final String MUSIC_FILE_TYPE_MISMATCH = "所选文件与音频或歌词格式不符，请重新选择。";
    public static final String REFERENCED_FILE_STORAGE_UNAVAILABLE = "暂时无法读取所选文件，请稍后重试。";

    // 提供请求校验和响应提示。
    public static final String SUCCESS = "成功";
    public static final String RECORD_ID_OUT_OF_RANGE = "所选记录的编号超出范围，请从列表重新进入或选择。";
    public static final String RECORD_ID_INVALID = "所选记录的编号无效，请从列表重新进入或选择。";
    public static final String INVALID_TIME = "时间格式无效，请重新选择日期和时间。";
    public static final String INVALID_TIME_RANGE = "开始时间必须早于结束时间，请调整时间范围。";
    public static final String METHOD_NOT_ALLOWED = "当前页面不支持此操作，请刷新后重试。";
    public static final String ORIGIN_NOT_ALLOWED = "请从本站页面发起操作。";
    public static final String JSON_ID_INVALID = "所选记录的编号无效，请刷新页面后重新选择。";
    public static final String JSON_ID_OUT_OF_RANGE = "所选记录的编号超出范围，请刷新页面后重新选择。";
    public static final String BODY_NOT_ALLOWED = "当前操作不需要提交内容，请刷新页面后重试。";
    public static final String PROCESSING_FAILED = "请求处理失败";
    public static final String JSON_TOO_LARGE = "单次提交不能超过 8 MiB，请减少内容后重试。";
    public static final String UNKNOWN_FIELDS = "提交内容包含当前不支持的项目，请刷新页面后重新填写。";
    public static final String INVALID_BODY = "填写内容的格式有误或缺少必填项，请检查后重新提交；仍失败时请刷新页面重试。";
    public static final String DUPLICATE_RECORD = "该记录已存在，请刷新页面；如需修改，请编辑已有记录。";
    public static final String INVALID_FIELDS = "请检查必填项和填写格式后重新提交。";
    public static final String SERVICE_UNAVAILABLE = "服务暂时不可用，请保留当前输入并稍后重试；提交结果可在列表中确认。";
    public static final String ENDPOINT_NOT_FOUND = "找不到所请求的页面或内容。";
    public static final String UNSUPPORTED_MEDIA_TYPE = "提交的内容格式不受支持，请刷新页面后重试。";
    public static final String INTERNAL_ERROR = "暂时无法完成操作，请保留当前输入并稍后重试；仍失败时请联系站点管理员。";
    public static final String INVALID_BATCH_REQUEST = "批量操作信息无效，请刷新列表、重新选择记录后再操作。";
    public static final String INVALID_QUERY_FILTERS = "筛选条件包含不支持、重复或空白的项目，请清空筛选后重新选择。";
    public static final String INCOMPLETE_ORDER = "请将当前列表中的每条记录都排入顺序，每条只能选择一次。";
    public static final String INVALID_PARAMETER_FORMAT = "%s格式不正确，请按页面要求填写。";
    public static final String REQUIRED_PARAMETER = "请填写%s。";
    public static final String REQUIRED_HEADER = "缺少%s，请刷新页面后重试。";
    public static final String INVALID_BODY_FIELD_FORMAT = "%s格式不正确，请按页面要求重新填写。";

    private static final String UNKNOWN_FIELD = "填写内容";



    /** 将字段名称和校验说明拼成页面提示。 */
    public static String fieldError(String field, String message) {
        return fieldName(field) + "：" + message;
    }

    /**
     * 解析列表和嵌套字段的名称，未知字段使用普通填写提示。
     */
    public static String fieldName(String field) {
        if (field == null) {
            return UNKNOWN_FIELD;
        }
        String name = field.substring(field.lastIndexOf('.') + 1).replaceAll("\\[[^]]*]", "");
        return switch (name) {
            case "title" -> "标题";
            case "slug" -> "URL 标识";
            case "summary" -> "摘要";
            case "categoryId", "categoryName" -> "分类";
            case "tagId", "tagIds", "tagName" -> "标签";
            case "coverUrl" -> "封面地址";
            case "articleType" -> "文章类型";
            case "originalUrl" -> "原文地址";
            case "visibility" -> "可见性";
            case "isTop" -> "置顶设置";
            case "allowComment" -> "评论设置";
            case "markdownContent", "content" -> "正文";
            case "username" -> "用户名";
            case "nickname" -> "昵称";
            case "email" -> "邮箱";
            case "emailCode" -> "邮箱验证码";
            case "password" -> "密码";
            case "newPassword" -> "新密码";
            case "currentPassword" -> "当前密码";
            case "avatar" -> "头像地址";
            case "intro" -> "个人简介";
            case "roleCode" -> "角色编码";
            case "roleName" -> "角色名称";
            case "roleIds", "roleId" -> "角色";
            case "permissionCode" -> "权限编码";
            case "permissionName" -> "权限名称";
            case "permissionIds", "permissionId" -> "权限";
            case "module" -> "所属模块";
            case "menuCode" -> "菜单编码";
            case "menuName" -> "菜单名称";
            case "menuIds" -> "菜单";
            case "menuType" -> "菜单类型";
            case "routeName" -> "路由名称";
            case "path" -> "路由路径";
            case "component" -> "页面组件";
            case "icon" -> "图标";
            case "parentId" -> "上级记录";
            case "keepAlive" -> "页面缓存设置";
            case "isVisible" -> "菜单显示设置";
            case "dataScope" -> "数据范围";
            case "description" -> "描述";
            case "status" -> "状态";
            case "sortOrder" -> "排序";
            case "page" -> "页码";
            case "pageSize" -> "每页条数";
            case "keyword" -> "搜索关键词";
            case "limit" -> "查询数量";
            case "begin" -> "开始时间";
            case "end" -> "结束时间";
            case "month" -> "月份";
            case "id", "ids", "items" -> "所选记录";
            case "file" -> "上传文件";
            case "linkName" -> "友链名称";
            case "url" -> "链接地址";
            case "name" -> "名称";
            case "userId" -> "用户";
            case "authorId" -> "作者";
            case "uploaderId" -> "上传者";
            case "articleId" -> "文章";
            case "isSecret" -> "悄悄话设置";
            case "notifyReply" -> "回复通知设置";
            case "contentType", "contentFormat" -> "正文格式";
            case "configValue" -> "配置内容";
            case "isPublic" -> "公开设置";
            case "experienceType" -> "经历类型";
            case "subtitle" -> "副标题";
            case "logoUrl" -> "标志图片地址";
            case "startDate" -> "开始日期";
            case "endDate" -> "结束日期";
            case "artist" -> "歌手";
            case "audioUrl" -> "音频地址";
            case "lyricUrl" -> "歌词地址";
            case "lyricType" -> "歌词格式";
            case "durationSeconds" -> "时长（秒）";
            case "blockedUntil" -> "封禁结束时间";
            case "isBlocked" -> "封禁状态";
            case "country" -> "国家";
            case "province" -> "省份";
            case "city" -> "城市";
            case "siteCode" -> "所属站点";
            case "pagePath" -> "访问路径";
            case "pageTitle" -> "页面标题";
            case "referer" -> "来源地址";
            case "fingerprint" -> "访客标识";
            case "browserId" -> "当前浏览器";
            case "visitorId" -> "访客";
            case "mimeType" -> "文件类型";
            case "operationType" -> "操作类型";
            case "operationTarget" -> "操作对象";
            case "result" -> "操作结果";
            case "targetId" -> "目标记录";
            case "applicantId" -> "申请人";
            case "trash" -> "回收站筛选";
            case "source" -> "第三方登录平台";
            case "operation" -> "操作类型";
            case "purpose" -> "验证码用途";
            case "ticket" -> "验证凭证";
            case "tagline" -> "个人标语";
            case "website" -> "个人网站";
            case "publicEmail" -> "公开邮箱";
            case "githubUrl" -> "GitHub 主页地址";
            case "location" -> "所在地";
            default -> UNKNOWN_FIELD;
        };
    }

    // 提供站点配置和展示资料提示。
    public static final String INVALID_PUBLIC_BASE_URL = "站点访问地址有误，请联系站点管理员。";
    public static final String OVERLAPPING_SITE_ROUTES = "站点访问地址有冲突，请联系站点管理员。";
    public static final String MAIL_UNAVAILABLE = "邮件服务暂不可用";
    public static final String INVALID_EXPERIENCE_MEDIA_URL = "请填写以 http:// 或 https:// 开头的外部媒体地址。";
    public static final String PROFILE_NOT_FOUND = "资料不存在";
    public static final String PUBLIC_SITE_CONFIG_UNAVAILABLE = "公开站点配置不可用";
    public static final String SITEMAP_PAGE_NOT_FOUND = "站点地图页不存在";
    public static final String CONFIG_NOT_FOUND = "配置不存在";
    public static final String CONFIG_TOO_LARGE = "配置内容不能超过 16 KiB，请缩短后重试。";
    public static final String SITE_TITLE = "站点标题";
    public static final String SITE_DESCRIPTION = "站点描述";
    public static final String ICP_RECORD = "ICP备案号";
    public static final String PUBLIC_SECURITY_RECORD = "公安备案号";
    public static final String SITE_START_DATE = "建站日期";
    public static final String INVALID_START_DATE_FORMAT = "建站日期无效，请选择有效日期，格式为年-月-日。";
    public static final String INVALID_START_DATE = "建站日期无效，请选择真实存在的日期。";
    public static final String PRIVATE_DISCUSSION_CONFIG = "评论和留言配置不能公开，请关闭公开设置。";
    public static final String INVALID_DISCUSSION_SWITCH = "启用和审核设置必须为开启或关闭，请重新选择。";
    public static final String SITE_CONFIG_UNAVAILABLE = "站点配置不可用";
    public static final String INVALID_CONFIG_ITEMS = "配置项目不完整或包含不支持的设置，请刷新设置页面后重新填写。";
    public static final String INVALID_OWNER_DISPLAY_URL = "请填写以 http:// 或 https:// 开头的外部链接。";
    public static final String PROTECTION_ROLE_NOT_INITIALIZED = "管理员角色设置有误，请联系站点管理员。";
    public static final String INVALID_PROFILE_ICON = "请从可用图标中选择，或填写有效的外部图标链接。";
    public static final String INVALID_SOCIAL_URL = "社交地址无效，请填写有效的网站链接、邮件地址或电话号码。";
    public static final String REQUIRED_TEXT = "请填写%s。";
    public static final String TEXT_LENGTH_RANGE = "%s应为 %s 至 %s 个字符。";

    // 提供访问保护、在线连接和访问统计提示。
    public static final String IP_LOOKUP_INTERRUPTED = "IP地域查询被中断";
    public static final String IP_LOOKUP_UNAVAILABLE = "IP地域查询暂不可用";
    public static final String ANALYTICS_ORIGIN_FORBIDDEN = "请从本站页面提交访问记录。";
    public static final String ANALYTICS_SITE_ORIGIN_MISMATCH = "访问记录的站点与当前页面不符，请刷新页面。";
    public static final String IP_UNAVAILABLE = "无法确认访问地址";
    public static final String REQUEST_PROTECTION_UNAVAILABLE = "暂时无法处理请求，请稍后重试。";
    public static final String ACCESS_TEMPORARILY_BLOCKED = "访问暂时受限";
    public static final String RATE_LIMITED = "请求过于频繁";
    public static final String ONLINE_TICKET_INVALID = "连接凭证已失效或无效，请重新连接。";
    public static final String INVALID_TRACKING_PATH = "访问路径或来源地址不符合要求";
    public static final String IP_BLOCKED = "当前 IP 已被封禁";
    public static final String VISITOR_CONFLICT = "访客记录已存在，请刷新页面后重试。";
    public static final String INVALID_WEBSOCKET_HANDSHAKE = "未能建立在线连接，请刷新页面后重试。";
    public static final String ONLINE_ORIGIN_FORBIDDEN = "请从本站页面建立在线连接。";
    public static final String ONLINE_UNAVAILABLE = "在线连接暂不可用";
    public static final String SITE_MISMATCH = "所选站点与当前页面不符，请重新选择。";
    public static final String ARTICLE_PATH_MISMATCH = "所选文章与访问页面不符，请重新选择。";
    public static final String NOT_FOUND_REPORT_ORIGIN_FORBIDDEN = "请从本站页面提交缺失页面报告。";
    public static final String NOT_FOUND_REPORT_INPUT_NOT_ALLOWED = "报告缺失页面时无需填写额外信息，请刷新页面后重试。";
    public static final String ONLINE_PATH_WITH_QUERY_OR_FRAGMENT = "在线连接只需要页面路径，请移除问号或井号及其后的内容。";
    public static final String INVALID_PAGE_VIEW_PATH = "请输入不带查询参数的页面路径。";
    public static final String PAGE_VIEW_NOT_FOUND = "浏览记录不存在";
    public static final String INVALID_STATISTICS_DATE_RANGE = "请同时选择开始和结束日期，范围不得超过 10 年。";
    public static final String VISITOR_NOT_FOUND = "访客统计不存在";
    public static final String UNBLOCK_IP_BEFORE_DELETE = "请先解除该记录的 IP 封禁再删除";
    public static final String VISITOR_IP_MISSING = "该访客没有可封禁的 IP 地址";
    public static final String INVALID_BLOCK_END = "封禁结束时间必须晚于现在，请重新选择。";
    public static final String ONLINE_RATE_LIMITED = "消息过于频繁";
    public static final String HEARTBEAT_CLOSE_REASON = "心跳超时";
    public static final String HEARTBEAT_EXPIRED = "心跳已超时";
    public static final String ONLINE_PROTOCOL_INVALID = "在线连接收到无法识别的消息，请刷新页面后重试。";
}
