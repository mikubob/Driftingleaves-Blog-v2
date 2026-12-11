package com.xuan.constant;

/** 定义默认限流窗口及跨入口共享的限流规则。 */
public final class RateLimitDefaults {

    /** 固定限流窗口的时长，单位为秒。 */
    public static final int WINDOW_SECONDS = 60;
    public static final String FILE_UPLOAD = "file-upload";
    public static final String CAPTCHA = "captcha";
    public static final String LOGIN_TOTAL = "login-total";
    public static final String OWN_PASSWORD = "me.password";
    public static final String ARTICLE_LIKE = "article:like";
    public static final int FILE_UPLOAD_LIMIT = 10;
    public static final int CAPTCHA_LIMIT = 30;
    public static final int LOGIN_TOTAL_LIMIT = 30;
    public static final int OWN_PASSWORD_LIMIT = 10;
    public static final int ARTICLE_LIKE_LIMIT = 60;

    private RateLimitDefaults() {
    }
}
