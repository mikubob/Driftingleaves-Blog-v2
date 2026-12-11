package com.xuan.constant;

/** 提供请求校验和响应提示。 */
public final class RequestMessages {

    public static final String SUCCESS = "成功";
    public static final String RECORD_ID_OUT_OF_RANGE = "所选记录的编号超出范围，请从列表重新进入或选择。";
    public static final String RECORD_ID_INVALID = "所选记录的编号无效，请从列表重新进入或选择。";
    public static final String INVALID_TIME = "时间格式无效，请重新选择日期和时间。";
    public static final String INVALID_TIME_RANGE = "开始时间必须早于结束时间，请调整时间范围。";
    public static final String RECORD_REVISION_CONFLICT = "资料已有更新，请刷新详情后再操作。";
    public static final String REVISION_REQUIRED = "尚未取得编辑版本，请重新打开详情后再操作。";
    public static final String REVISION_INVALID = "编辑版本无效，请保留当前输入，重新打开详情后再操作。";
    public static final String METHOD_NOT_ALLOWED = "当前页面不支持此操作，请刷新后重试。";
    public static final String ORIGIN_NOT_ALLOWED = "请从本站页面发起操作。";
    public static final String CORS_NOT_ALLOWED = "请从本站页面发起操作。";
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
    public static final String METHOD_NOT_SUPPORTED = "当前页面不支持此操作，请刷新后重试。";
    public static final String UNSUPPORTED_MEDIA_TYPE = "提交的内容格式不受支持，请刷新页面后重试。";
    public static final String INTERNAL_ERROR = "暂时无法完成操作，请保留当前输入并稍后重试；仍失败时请联系站点管理员。";
    public static final String INVALID_BATCH_REQUEST = "批量操作信息无效，请刷新列表、重新选择记录后再操作。";
    public static final String UNEXPECTED_BODY = "当前操作不需要提交内容，请刷新页面后重试。";
    public static final String INVALID_QUERY_FILTERS = "筛选条件包含不支持、重复或空白的项目，请清空筛选后重新选择。";
    public static final String ORDER_CHANGED = "列表顺序已变化，请重新加载后排序。";
    public static final String INCOMPLETE_ORDER = "请将当前列表中的每条记录都排入顺序，每条只能选择一次。";
    public static final String INVALID_PARAMETER_FORMAT = "%s格式不正确，请按页面要求填写。";
    public static final String REQUIRED_PARAMETER = "请填写%s。";
    public static final String REQUIRED_HEADER = "缺少%s，请刷新页面后重试。";
    public static final String INVALID_BODY_FIELD_FORMAT = "%s格式不正确，请按页面要求重新填写。";

    private static final String UNKNOWN_FIELD = "填写内容";

    private RequestMessages() {
    }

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
            case "revision", HttpConstants.HEADER_IF_REVISION -> "编辑版本";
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
}
