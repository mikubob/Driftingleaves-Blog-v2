package com.xuan.constant;

/**
 * 缓存域名称常量，供缓存配置和业务层注解共用，防止拼写不一致导致失效遗漏。
 */
public final class CacheConstant {

    public static final String HOME = "home";
    public static final String SOCIAL = "social";
    public static final String EXPERIENCES = "experiences";
    public static final String SKILLS = "skills";
    public static final String LINKS = "links";
    public static final String MUSIC = "music";
    public static final String CONFIGS = "configs";
    public static final String CATEGORIES = "categories";
    public static final String TAGS = "tags";
    public static final String AUTHORS = "authors";
    public static final String ARCHIVES = "archives";
    public static final String RSS = "rss";
    public static final String SITEMAP = "sitemap";
    public static final String ARTICLES = "articlePages";
    public static final String SEARCH = "articleSearch";
    public static final String ARTICLE_DETAIL = "articleDetails";
    public static final String RANKINGS = "rankings";
    public static final String COMMENTS = "comments";
    public static final String MESSAGES = "messages";
    public static final String STATISTICS = "statistics";

    public static final String ADMIN_STATS = "adminStats";

    /**
     * 访客 IP 手动封禁状态缓存域（写路径提交后精准失效）。
     */
    public static final String IP_BLOCK = "ipBlock";

    /**
     * 后台用户角色与权限授权缓存域（权限变更提交后精准失效）。
     */
    public static final String USER_AUTHZ = "userAuthz";

    private CacheConstant() {
    }
}
