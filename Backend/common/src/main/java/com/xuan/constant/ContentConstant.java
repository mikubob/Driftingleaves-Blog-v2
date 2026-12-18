package com.xuan.constant;

/** 文章、留言和文件存储使用的业务编码。 */
public final class ContentConstant {

    /** 草稿。 */
    public static final int ARTICLE_DRAFT = 0;
    /** 已发布。 */
    public static final int ARTICLE_PUBLISHED = 1;
    /** 已下架。 */
    public static final int ARTICLE_OFFLINE = 2;
    /** 公开可见，与发布状态分别判断。 */
    public static final int ARTICLE_PUBLIC = 1;
    /** 原创文章。 */
    public static final int ARTICLE_ORIGINAL = 1;
    /** 允许评论。 */
    public static final int ARTICLE_COMMENTS_ALLOWED = 1;
    /** 按浏览量排行。 */
    public static final String ARTICLE_RANK_VIEWS = "view";
    /** 按点赞量排行。 */
    public static final String ARTICLE_RANK_LIKES = "like";

    /** 公开留言。 */
    public static final int MESSAGE_PUBLIC = 0;
    /** 私密留言。 */
    public static final int MESSAGE_SECRET = 1;
    /** Markdown 正文。 */
    public static final int MESSAGE_MARKDOWN = 1;

    /** 本地文件存储。 */
    public static final String STORAGE_LOCAL = "local";
    /** 阿里云对象存储。 */
    public static final String STORAGE_OSS = "oss";

    private ContentConstant() {
    }
}
