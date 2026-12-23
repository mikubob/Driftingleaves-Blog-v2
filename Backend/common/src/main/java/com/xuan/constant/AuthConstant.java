package com.xuan.constant;

/**
 * 认证授权常量类 - 定义系统内置角色、数据权限范围、登录方式、菜单类型和后台入口权限常量
 * 供安全认证、鉴权拦截、角色菜单管理等模块统一引用，避免硬编码。
 */
public final class AuthConstant {

    /**
     * 初始化脚本中预置的管理员角色 ID
     */
    public static final long ROLE_ADMIN_ID = 1L;

    /**
     * 管理员角色编码
     */
    public static final String ROLE_ADMIN = "admin";

    /**
     * 作者角色编码
     */
    public static final String ROLE_AUTHOR = "author";

    /**
     * 普通会员角色编码
     */
    public static final String ROLE_MEMBER = "member";

    /**
     * 数据权限范围：可操作全部数据
     */
    public static final String SCOPE_ALL = "ALL";

    /**
     * 数据权限范围：仅可操作本人名下数据
     */
    public static final String SCOPE_SELF = "SELF";

    /**
     * 登录方式：前台账号密码登录
     */
    public static final String LOGIN_PASSWORD = "PASSWORD";

    /**
     * 登录方式：前台邮箱验证码登录
     */
    public static final String LOGIN_EMAIL = "EMAIL";

    /**
     * 登录方式：前台第三方 OAuth 登录
     */
    public static final String LOGIN_OAUTH = "OAUTH";

    /**
     * 登录方式：后台账号密码登录
     */
    public static final String LOGIN_ADMIN_PASSWORD = "ADMIN_PASSWORD";

    /**
     * 登录方式：后台邮箱验证码登录
     */
    public static final String LOGIN_ADMIN_EMAIL = "ADMIN_EMAIL";

    /**
     * 登录方式：后台第三方 OAuth 登录
     */
    public static final String LOGIN_ADMIN_OAUTH = "ADMIN_OAUTH";

    /**
     * 菜单类型：目录节点
     */
    public static final String MENU_DIRECTORY = "D";

    /**
     * 菜单类型：页面节点
     */
    public static final String MENU_PAGE = "M";

    /**
     * 菜单类型：操作按钮节点
     */
    public static final String MENU_BUTTON = "B";

    /**
     * 后台管理系统入口访问权限编码
     */
    public static final String PERM_ADMIN_ACCESS = "admin:access";

    private AuthConstant() {
    }
}
