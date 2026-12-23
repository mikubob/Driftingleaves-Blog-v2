package com.xuan.constant;

/**
 * 内容常量类 - 定义文章、留言及文件存储相关的业务编码常量
 * 涵盖文章发布状态、可见性、类型与排行维度，留言可见性与格式标记，以及文件存储介质标识。
 */
public final class ContentConstant {

    /**
     * 文章发布状态：草稿
     */
    public static final int ARTICLE_DRAFT = 0;

    /**
     * 文章发布状态：已发布
     */
    public static final int ARTICLE_PUBLISHED = 1;

    /**
     * 文章发布状态：已下架
     */
    public static final int ARTICLE_OFFLINE = 2;

    /**
     * 文章可见性：公开可见（与发布状态分别判断）
     */
    public static final int ARTICLE_PUBLIC = 1;

    /**
     * 文章创作类型：原创文章
     */
    public static final int ARTICLE_ORIGINAL = 1;

    /**
     * 文章评论开关：允许评论
     */
    public static final int ARTICLE_COMMENTS_ALLOWED = 1;

    /**
     * 文章排行维度：按浏览量排序
     */
    public static final String ARTICLE_RANK_VIEWS = "view";

    /**
     * 文章排行维度：按点赞量排序
     */
    public static final String ARTICLE_RANK_LIKES = "like";

    /**
     * 留言可见性：公开留言
     */
    public static final int MESSAGE_PUBLIC = 0;

    /**
     * 留言可见性：私密留言（悄悄话）
     */
    public static final int MESSAGE_SECRET = 1;

    /**
     * 留言正文格式：Markdown 格式
     */
    public static final int MESSAGE_MARKDOWN = 1;

    /**
     * 文件存储类型：本地磁盘存储
     */
    public static final String STORAGE_LOCAL = "local";

    /**
     * 文件存储类型：阿里云对象存储（OSS）
     */
    public static final String STORAGE_OSS = "oss";

    private ContentConstant() {
    }
}
