package com.xuan.constant;

/** 提供账号、认证和会话提示。 */
public final class AuthMessages {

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

    private AuthMessages() {
    }
}
