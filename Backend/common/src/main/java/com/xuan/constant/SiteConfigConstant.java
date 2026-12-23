package com.xuan.constant;

/**
 * 站点配置常量类 - 定义站点配置分组键、开关字段名、公开标记及单条配置体积上限
 * 供站点配置读写、讨论开关解析和后台设置校验共用。
 */
public final class SiteConfigConstant {

    /**
     * 站点基础信息配置键
     */
    public static final String SITE = "site";

    /**
     * 文章评论开关配置键
     */
    public static final String COMMENT = "comment";

    /**
     * 站点留言开关配置键
     */
    public static final String MESSAGE = "message";

    /**
     * 讨论功能启用开关字段名
     */
    public static final String ENABLED = "enabled";

    /**
     * 讨论内容是否需要审核字段名
     */
    public static final String REVIEW_REQUIRED = "reviewRequired";

    /**
     * 配置可见性标记：仅后台私有可见
     */
    public static final int PRIVATE = 0;

    /**
     * 配置可见性标记：允许前台公开读取
     */
    public static final int PUBLIC = 1;

    /**
     * 单条 JSON 配置值的最大字节数上限（16 KiB）
     */
    public static final int MAX_JSON_BYTES = 16 * 1024;

    private SiteConfigConstant() {
    }
}
