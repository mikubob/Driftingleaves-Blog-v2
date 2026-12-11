package com.xuan.constant;

/** 定义文章的发布状态、可见范围与来源类型。 */
public final class ArticleCodes {

    public static final int DRAFT = 0;
    public static final int PUBLISHED = 1;
    public static final int OFFLINE = 2;
    /** 文章可见范围为公开，与发布状态分别判断。 */
    public static final int PUBLIC = 1;
    public static final int ORIGINAL = 1;
    public static final int COMMENTS_ALLOWED = 1;
    public static final String RANK_BY_VIEWS = "view";
    public static final String RANK_BY_LIKES = "like";

    private ArticleCodes() {
    }
}
