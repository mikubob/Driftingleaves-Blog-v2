package com.xuan.constant;

/** 内置角色、数据范围、登录方式、菜单类型和后台入口权限。 */
public final class AuthConstant {

    /** 初始化脚本中的管理员角色 ID。 */
    public static final long ROLE_ADMIN_ID = 1L;
    /** 管理员角色编码。 */
    public static final String ROLE_ADMIN = "admin";
    /** 作者角色编码。 */
    public static final String ROLE_AUTHOR = "author";
    /** 会员角色编码。 */
    public static final String ROLE_MEMBER = "member";

    /** 可操作全部数据。 */
    public static final String SCOPE_ALL = "ALL";
    /** 仅可操作本人数据。 */
    public static final String SCOPE_SELF = "SELF";

    /** 前台密码登录。 */
    public static final String LOGIN_PASSWORD = "PASSWORD";
    /** 前台邮箱验证码登录。 */
    public static final String LOGIN_EMAIL = "EMAIL";
    /** 前台第三方登录。 */
    public static final String LOGIN_OAUTH = "OAUTH";
    /** 后台密码登录。 */
    public static final String LOGIN_ADMIN_PASSWORD = "ADMIN_PASSWORD";
    /** 后台邮箱验证码登录。 */
    public static final String LOGIN_ADMIN_EMAIL = "ADMIN_EMAIL";
    /** 后台第三方登录。 */
    public static final String LOGIN_ADMIN_OAUTH = "ADMIN_OAUTH";

    /** 菜单目录。 */
    public static final String MENU_DIRECTORY = "D";
    /** 菜单页面。 */
    public static final String MENU_PAGE = "M";
    /** 操作按钮。 */
    public static final String MENU_BUTTON = "B";

    /** 后台入口权限。 */
    public static final String PERM_ADMIN_ACCESS = "admin:access";

    private AuthConstant() {
    }
}
