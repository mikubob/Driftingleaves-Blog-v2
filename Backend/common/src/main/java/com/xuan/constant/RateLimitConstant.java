package com.xuan.constant;

/**
 * 限流常量类 - 定义固定窗口时长及跨入口共享的限流规则标识与阈值
 * 供限流切面、过滤器及业务风控校验统一使用。
 */
public final class RateLimitConstant {

    /**
     * 固定限流窗口的默认时长，单位为秒
     */
    public static final int WINDOW_SECONDS = 60;

    /**
     * 限流规则标识：文件上传接口
     */
    public static final String FILE_UPLOAD = "file-upload";

    /**
     * 限流规则标识：图形验证码获取接口
     */
    public static final String CAPTCHA = "captcha";

    /**
     * 限流规则标识：全渠道登录请求总量
     */
    public static final String LOGIN_TOTAL = "login-total";

    /**
     * 限流规则标识：当前用户修改自身密码接口
     */
    public static final String OWN_PASSWORD = "me.password";

    /**
     * 限流规则标识：文章点赞操作
     */
    public static final String ARTICLE_LIKE = "article:like";

    /**
     * 文件上传单窗口最大允许请求次数
     */
    public static final int FILE_UPLOAD_LIMIT = 10;

    /**
     * 图形验证码单窗口最大允许请求次数
     */
    public static final int CAPTCHA_LIMIT = 30;

    /**
     * 全渠道登录单窗口最大允许请求次数
     */
    public static final int LOGIN_TOTAL_LIMIT = 30;

    /**
     * 修改自身密码单窗口最大允许请求次数
     */
    public static final int OWN_PASSWORD_LIMIT = 10;

    /**
     * 文章点赞单窗口最大允许请求次数
     */
    public static final int ARTICLE_LIKE_LIMIT = 60;

    private RateLimitConstant() {
    }
}
