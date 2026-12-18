package com.xuan.cache;

import com.xuan.constant.CacheNames;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.model.ArticleRow;
import com.xuan.service.impl.ArticleServiceImpl;
import com.xuan.service.impl.SiteConfigServiceImpl;
import com.xuan.utils.TokenUtils;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.lang.reflect.Method;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 对实际注解求值，检查查询分流、详情键兼容性和站点配置失效条件。 */
class PublicCacheExpressionTest {
    private final SpelExpressionParser parser = new SpelExpressionParser();

    @Test
    void preservesDetailKeyIncludingNullCoverAndColons() throws Exception {
        Method method = ArticleServiceImpl.class.getMethod("cachedPublicDetail", ArticleRow.class, String.class);
        ArticleRow row = new ArticleRow();
        row.setSlug("Hello");
        row.setArticleId(42L);
        var context = arguments(method, row, "a:b");
        var generator = new PublicCacheKeyGenerator(Clock.systemUTC());
        context.setBeanResolver((evaluation, name) -> {
            assertEquals("publicCacheKeyGenerator", name);
            return generator;
        });
        var key = parser.parseExpression(method.getAnnotation(Cacheable.class).key());
        assertEquals(TokenUtils.digest("Hello:42:a:b:null"), key.getValue(context));
        row.setCoverUrl("/cover");
        assertEquals(TokenUtils.digest("Hello:42:a:b:/cover"), key.getValue(context));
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
