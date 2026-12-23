package com.xuan.config;

import com.xuan.constant.CacheConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.dto.ExperiencePublicQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.service.impl.ArticleServiceImpl;
import com.xuan.service.impl.CategoryServiceImpl;
import com.xuan.service.impl.CommentServiceImpl;
import com.xuan.service.impl.ExperienceServiceImpl;
import com.xuan.service.impl.FeedServiceImpl;
import com.xuan.service.impl.FriendLinkServiceImpl;
import com.xuan.service.impl.MessageServiceImpl;
import com.xuan.service.impl.MusicServiceImpl;
import com.xuan.service.impl.SiteConfigServiceImpl;
import com.xuan.service.impl.SiteOwnerProfileServiceImpl;
import com.xuan.service.impl.SkillServiceImpl;
import com.xuan.service.impl.SocialServiceImpl;
import com.xuan.service.impl.StatisticsServiceImpl;
import com.xuan.service.impl.TagServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 公开缓存表达式测试类 - 验证各业务服务上 Spring Cache SpEL 注解的核心求值逻辑与边界行为
 * 覆盖固定键生成、详情与分页筛选键拼接、文章列表与搜索缓存域分流条件，以及站点配置缓存失效条件等场景
 */
class PublicCacheExpressionTest {
    private final SpelExpressionParser parser = new SpelExpressionParser();

    /**
     * 验证固定公开查询与站点地图分页方法生成可读且符合预期的缓存键
     */
    @Test
    void usesReadableKeysForFixedQueriesAndSitemapPages() throws Exception {
        assertKey("profile", SiteOwnerProfileServiceImpl.class.getMethod("publicProfile"));
        assertKey("all", SocialServiceImpl.class.getMethod("publicItems"));
        assertKey("all", SiteConfigServiceImpl.class.getMethod("publicConfigs"));
        assertKey("home", MessageServiceImpl.class.getMethod("publicMessages", DiscussionPublicQueryDTO.class), new DiscussionPublicQueryDTO());
        assertKey("stats", StatisticsServiceImpl.class.getMethod("publicStatistics"));
        assertKey("rss", FeedServiceImpl.class.getMethod("rss"));
        Method sitemap = FeedServiceImpl.class.getMethod("sitemap", Integer.class);
        assertKey("page:1", sitemap, (Object) null);
        assertKey("page:1", sitemap, 1);
        assertKey("page:2", sitemap, 2);
    }

    /**
     * 验证详情与榜单查询缓存键保留 Slug 大小写并正确拼接维度参数
     */
    @Test
    void preservesSlugCaseAndIgnoresMarkdownInDetailKey() throws Exception {
        Method detail = ArticleServiceImpl.class.getMethod("publicDetail", String.class);
        assertKey("Hello-World", detail, "Hello-World");
        assertKey("detail:Java", CategoryServiceImpl.class.getMethod("publicDetail", String.class), "Java");
        assertKey("detail:Java", TagServiceImpl.class.getMethod("publicDetail", String.class), "Java");
        assertKey("detail:42", ArticleServiceImpl.class.getMethod("publicAuthor", long.class), 42L);
        Method rankings = ArticleServiceImpl.class.getMethod("rankings", String.class, String.class, int.class);
        assertKey("month:view:5", rankings, "month", "view", 5);
    }

    /**
     * 验证公开分页接口仅按公开筛选字段与页码大小生成缓存键
     */
    @Test
    void keysPagesByPublicFiltersOnly() throws Exception {
        // 1. 校验博客公开分页接口缓存键格式
        var page = PageQueryDTO.builder().page(2).pageSize(20).build();
        assertKey("page:2:20", CategoryServiceImpl.class.getMethod("publicCategories", PageQueryDTO.class), page);
        assertKey("page:2:20", TagServiceImpl.class.getMethod("publicTags", PageQueryDTO.class), page);
        assertKey("page:2:20", ArticleServiceImpl.class.getMethod("publicAuthors", PageQueryDTO.class), page);
        assertKey("page:2:20", FriendLinkServiceImpl.class.getMethod("publicLinks", PageQueryDTO.class), page);
        assertKey("page:2:20", ArticleServiceImpl.class.getMethod("archives", int.class, int.class), 2, 20);

        // 2. 校验简历与主页公开分页及经历类型筛选键格式
        assertKey("page:2:20", SkillServiceImpl.class.getMethod("publicItems", PageQueryDTO.class), page);
        assertKey("page:2:20", MusicServiceImpl.class.getMethod("publicItems", PageQueryDTO.class), page);
        Method experiences = ExperienceServiceImpl.class.getMethod("publicItems", ExperiencePublicQueryDTO.class);
        var query = new ExperiencePublicQueryDTO();
        assertKey("page:1:10:", experiences, query);
        query.setExperienceType(0);
        assertKey("page:1:10:0", experiences, query);
    }

    /**
     * 验证公开评论缓存键能够区分根评论分页与指定父评论回复分页
     */
    @Test
    void distinguishesRootCommentsAndReplies() throws Exception {
        Method method = CommentServiceImpl.class.getMethod("publicComments", long.class, DiscussionPublicQueryDTO.class);
        var query = DiscussionPublicQueryDTO.builder().page(2).pageSize(20).build();
        assertKey("42:2:20:", method, 42L, query);
        query.setParentId("17");
        assertKey("42:2:20:17", method, 42L, query);
    }

    /**
     * 对目标方法上的 @Cacheable 键表达式求值并断言与预期一致
     *
     * @param expected 预期的缓存键字符串
     * @param method   带缓存注解的目标方法
     * @param args     调用参数列表
     */
    private void assertKey(String expected, Method method, Object... args) {
        var key = parser.parseExpression(method.getAnnotation(Cacheable.class).key());
        assertEquals(expected, key.getValue(arguments(method, args)), method.getName());
    }

    /**
     * 验证公开文章列表与搜索两条缓存规则的键均包含全部查询筛选维度
     */
    @Test
    void includesAllArticleFiltersInBothKeys() throws Exception {
        Method method = ArticleServiceImpl.class.getMethod("publicArticles", ArticleQueryDTO.class);
        var query = ArticleQueryDTO.builder().page(2).pageSize(20)
                .categoryId("3").tagId("4").authorId("5").month("2026-01").keyword("A:B").build();
        for (Cacheable rule : method.getAnnotation(Caching.class).cacheable()) {
            var key = parser.parseExpression(rule.key());
            assertEquals("page:1:10:::::", key.getValue(arguments(method, new ArticleQueryDTO())));
            assertEquals("page:2:20:3:4:5:2026-01:A:B", key.getValue(arguments(method, query)));
        }
    }

    /**
     * 验证文章列表查询与关键字搜索分别遵循各自的页码和单页条数缓存阈值
     */
    @Test
    void distinguishesListAndSearchPageLimits() throws Exception {
        assertEquals(Set.of(CacheConstant.ARTICLES), domains(null, 10, 20));
        assertEquals(Set.of(), domains(null, 11, 20));
        assertEquals(Set.of(CacheConstant.SEARCH), domains("java", 3, 20));
        assertEquals(Set.of(), domains("java", 4, 20));
        assertEquals(Set.of(), domains("java", 1, 21));
        assertEquals(Set.of(), domains(null, 1, 21));
    }

    /**
     * 计算给定公开文章查询条件下实际命中的缓存域名称集合
     *
     * @param keyword 搜索关键字
     * @param page    页码
     * @param size    每页条数
     * @return 命中的缓存域集合
     */
    private Set<String> domains(String keyword, int page, int size) throws Exception {
        Method method = ArticleServiceImpl.class.getMethod("publicArticles", ArticleQueryDTO.class);
        var query = ArticleQueryDTO.builder().keyword(keyword).page(page).pageSize(size).build();
        var context = arguments(method, query);
        Set<String> result = new HashSet<>();
        for (Cacheable rule : method.getAnnotation(Caching.class).cacheable()) {
            if (Boolean.TRUE.equals(parser.parseExpression(rule.condition()).getValue(context))) {
                result.addAll(Set.of(rule.cacheNames()));
            }
        }
        return result;
    }

    /**
     * 验证更新配置时仅在修改站点基础配置分组时触发配置、RSS 与站点地图缓存清理
     */
    @Test
    void evictsOnlyForSiteSettings() throws Exception {
        Method method = SiteConfigServiceImpl.class.getMethod("update", String.class, ConfigWriteDTO.class);
        CacheEvict rule = method.getAnnotation(CacheEvict.class);
        assertEquals(Set.of(CacheConstant.CONFIGS, CacheConstant.RSS, CacheConstant.SITEMAP), Set.of(rule.cacheNames()));
        var condition = parser.parseExpression(rule.condition());
        assertEquals(true, condition.getValue(arguments(method, SiteConfigConstant.SITE, null)));
        assertEquals(false, condition.getValue(arguments(method, SiteConfigConstant.COMMENT, null)));
    }

    /**
     * 构造基于方法参数名与实参值的 SpEL 求值上下文
     *
     * @param method 目标方法反射对象
     * @param args   方法实参列表
     * @return 方法参数求值上下文
     */
    private MethodBasedEvaluationContext arguments(Method method, Object... args) {
        return new MethodBasedEvaluationContext(null, method, args, new DefaultParameterNameDiscoverer());
    }
}
