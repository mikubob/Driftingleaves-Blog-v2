package com.xuan.constant;

/** 定义站点配置键、公开标记及单条配置大小上限。 */
public final class SiteConfigConstant {

    public static final String SITE = "site";
    public static final String COMMENT = "comment";
    public static final String MESSAGE = "message";
    public static final String ENABLED = "enabled";
    public static final String REVIEW_REQUIRED = "reviewRequired";
    public static final int PRIVATE = 0;
    public static final int PUBLIC = 1;
    public static final int MAX_JSON_BYTES = 16 * 1024;

    private SiteConfigConstant() {
    }
}
