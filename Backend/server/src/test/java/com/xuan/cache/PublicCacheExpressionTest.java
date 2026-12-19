package com.xuan.cache;

import com.xuan.constant.CacheNames;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.CommentPublicQueryDTO;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.dto.ExperienceQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.model.ArticleRow;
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

/** 对实际注解求值，检查查询分流、查询键和站点配置失效条件。 */
class PublicCacheExpressionTest {
    private final SpelExpressionParser parser = new SpelExpressionParser();

    @Test
    void usesReadableKeysForFixedQueriesAndSitemapPages() throws Exception {
        assertKey("profile", SiteOwnerProfileServiceImpl.class.getMethod("publicProfile"));
        assertKey("all", SocialServiceImpl.class.getMethod("publicItems"));
        assertKey("all", SiteConfigServiceImpl.class.getMethod("publicConfigs"));
        assertKey("home", MessageServiceImpl.class.getMethod("cachedAnonymousHome"));
        assertKey("stats", StatisticsServiceImpl.class.getMethod("publicStatistics"));
        assertKey("rss", FeedServiceImpl.class.getMethod("rss"));
        Method sitemap = FeedServiceImpl.class.getMethod("sitemap", Integer.class);
        assertKey("page:1", sitemap, (Object) null);
        assertKey("page:1", sitemap, 1);
        assertKey("page:2", sitemap, 2);
    }

    @Test
    void preservesSlugCaseAndIgnoresMarkdownInDetailKey() throws Exception {
        Method detail = ArticleServiceImpl.class.getMethod("cachedPublicDetail", ArticleRow.class, String.class);
        ArticleRow row = new ArticleRow();
        row.setSlug("Hello-World");
        assertKey("Hello-World", detail, row, "a:b");
        assertKey("Hello-World", detail, row, "updated");
        assertKey("detail:Java", CategoryServiceImpl.class.getMethod("publicDetail", String.class), "Java");
        assertKey("detail:Java", TagServiceImpl.class.getMethod("publicDetail", String.class), "Java");
        assertKey("detail:42", ArticleServiceImpl.class.getMethod("publicAuthor", long.class), 42L);
        Method rankings = ArticleServiceImpl.class.getMethod("rankings", String.class, String.class, int.class);
        assertKey("month:view:5", rankings, "month", "view", 5);
    }

    @Test
    void keysPagesByPublicFiltersOnly() throws Exception {
        var page = PageQueryDTO.builder().page(2).pageSize(20).build();
        assertKey("page:2:20", CategoryServiceImpl.class.getMethod("publicCategories", PageQueryDTO.class), page);
        assertKey("page:2:20", TagServiceImpl.class.getMethod("publicTags", PageQueryDTO.class), page);
        assertKey("page:2:20", ArticleServiceImpl.class.getMethod("publicAuthors", PageQueryDTO.class), page);
        assertKey("page:2:20", FriendLinkServiceImpl.class.getMethod("publicLinks", PageQueryDTO.class), page);
        assertKey("page:2:20", ArticleServiceImpl.class.getMethod("archives", int.class, int.class), 2, 20);

        var display = DisplayQueryDTO.builder().page(2).pageSize(20).keyword("admin").status(0).build();
        assertKey("page:2:20", SkillServiceImpl.class.getMethod("publicItems", DisplayQueryDTO.class), display);
        assertKey("page:2:20", MusicServiceImpl.class.getMethod("publicItems", DisplayQueryDTO.class), display);
        Method experiences = ExperienceServiceImpl.class.getMethod("publicItems", ExperienceQueryDTO.class);
        var query = new ExperienceQueryDTO();
        assertKey("page:1:10:", experiences, query);
        query.setExperienceType(0);
        assertKey("page:1:10:0", experiences, query);
    }

    @Test
    void distinguishesRootCommentsAndReplies() throws Exception {
        Method method = CommentServiceImpl.class.getMethod("cachedPublicComments", long.class, CommentPublicQueryDTO.class);
        var query = CommentPublicQueryDTO.builder().page(2).pageSize(20).build();
        assertKey("42:2:20:", method, 42L, query);
        query.setParentId("17");
        assertKey("42:2:20:17", method, 42L, query);
    }

    private void assertKey(String expected, Method method, Object... args) {
        var key = parser.parseExpression(method.getAnnotation(Cacheable.class).key());
        assertEquals(expected, key.getValue(arguments(method, args)), method.getName());
    }

    @Test
    void includesAllArticleFiltersInBothKeys() throws Exception {
        Method method = ArticleServiceImpl.class.getMethod("cachedPublicArticles", ArticleQueryDTO.class);
        var query = ArticleQueryDTO.builder().page(2).pageSize(20)
                .categoryId("3").tagId("4").authorId("5").month("2026-01").keyword("A:B").build();
        for (Cacheable rule : method.getAnnotation(Caching.class).cacheable()) {
            var key = parser.parseExpression(rule.key());
            assertEquals("page:1:10:::::", key.getValue(arguments(method, new ArticleQueryDTO())));
            assertEquals("page:2:20:3:4:5:2026-01:A:B", key.getValue(arguments(method, query)));
        }
    }

    @Test
    void distinguishesListAndSearchPageLimits() throws Exception {
        assertEquals(Set.of(CacheNames.ARTICLES), domains(null, 10, 20));
        assertEquals(Set.of(), domains(null, 11, 20));
        assertEquals(Set.of(CacheNames.SEARCH), domains("java", 3, 20));
        assertEquals(Set.of(), domains("java", 4, 20));
        assertEquals(Set.of(), domains("java", 1, 21));
        assertEquals(Set.of(), domains(null, 1, 21));
    }

    private Set<String> domains(String keyword, int page, int size) throws Exception {
        Method method = ArticleServiceImpl.class.getMethod("cachedPublicArticles", ArticleQueryDTO.class);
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

    @Test
    void evictsOnlyForSiteSettings() throws Exception {
        Method method = SiteConfigServiceImpl.class.getMethod("update", String.class, ConfigWriteDTO.class, String.class);
        CacheEvict rule = method.getAnnotation(CacheEvict.class);
        assertEquals(Set.of(CacheNames.CONFIGS, CacheNames.RSS, CacheNames.SITEMAP), Set.of(rule.cacheNames()));
        var condition = parser.parseExpression(rule.condition());
        assertEquals(true, condition.getValue(arguments(method, SiteConfigKeys.SITE, null, null)));
        assertEquals(false, condition.getValue(arguments(method, SiteConfigKeys.COMMENT, null, null)));
    }

    private MethodBasedEvaluationContext arguments(Method method, Object... args) {
        return new MethodBasedEvaluationContext(null, method, args, new DefaultParameterNameDiscoverer());
    }
}
