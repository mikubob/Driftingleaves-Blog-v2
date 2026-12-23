package com.xuan.constant;

/**
 * 缓存常量类 - 定义系统各缓存域的名称常量
 * 供缓存配置与业务层缓存注解共用，防止缓存域名称拼写不一致导致缓存失效遗漏。
 */
public final class CacheConstant {

    /**
     * 站点首页聚合数据缓存域
     */
    public static final String HOME = "home";

    /**
     * 站主社交链接缓存域
     */
    public static final String SOCIAL = "social";

    /**
     * 个人经历列表缓存域
     */
    public static final String EXPERIENCES = "experiences";

    /**
     * 技能清单缓存域
     */
    public static final String SKILLS = "skills";

    /**
     * 友情链接列表缓存域
     */
    public static final String LINKS = "links";

    /**
     * 背景音乐列表缓存域
     */
    public static final String MUSIC = "music";

    /**
     * 站点公开配置缓存域
     */
    public static final String CONFIGS = "configs";

    /**
     * 文章分类列表缓存域
     */
    public static final String CATEGORIES = "categories";

    /**
     * 文章标签列表缓存域
     */
    public static final String TAGS = "tags";

    /**
     * 作者信息列表缓存域
     */
    public static final String AUTHORS = "authors";

    /**
     * 文章归档数据缓存域
     */
    public static final String ARCHIVES = "archives";

    /**
     * RSS 订阅源内容缓存域
     */
    public static final String RSS = "rss";

    /**
     * 站点地图（Sitemap）缓存域
     */
    public static final String SITEMAP = "sitemap";

    /**
     * 文章分页列表缓存域
     */
    public static final String ARTICLES = "articlePages";

    /**
     * 文章搜索结果缓存域
     */
    public static final String SEARCH = "articleSearch";

    /**
     * 文章详情内容缓存域
     */
    public static final String ARTICLE_DETAIL = "articleDetails";

    /**
     * 文章排行榜数据缓存域
     */
    public static final String RANKINGS = "rankings";

    /**
     * 文章评论列表缓存域
     */
    public static final String COMMENTS = "comments";

    /**
     * 站点留言列表缓存域
     */
    public static final String MESSAGES = "messages";

    /**
     * 前台公开统计数据缓存域
     */
    public static final String STATISTICS = "statistics";

    /**
     * 后台仪表盘统计数据缓存域
     */
    public static final String ADMIN_STATS = "adminStats";

    /**
     * 访客 IP 手动封禁状态缓存域（写路径提交后精准失效）
     */
    public static final String IP_BLOCK = "ipBlock";

    /**
     * 后台用户角色与权限授权缓存域（权限变更提交后精准失效）
     */
    public static final String USER_AUTHZ = "userAuthz";

    private CacheConstant() {
    }
}
