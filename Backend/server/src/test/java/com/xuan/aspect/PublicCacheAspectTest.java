package com.xuan.aspect;

import com.xuan.annotation.ArticleCacheEvict;
import com.xuan.annotation.CategoryCacheEvict;
import com.xuan.annotation.TagCacheEvict;
import com.xuan.annotation.UserProfileCacheEvict;
import com.xuan.cache.PublicCacheContext;
import com.xuan.constant.CacheNames;
import com.xuan.store.PublicCacheStore;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

/** 通过真实切点核对分类、标签和用户资料写入时登记的公开缓存范围。 */
class PublicCacheAspectTest {

    @Test
    void registersOnlyAffectedDomainsAndClosesEachContext() {
        AspectJProxyFactory factory = new AspectJProxyFactory(new CacheWrites());
        factory.addAspect(new PublicCacheAspect(mock(PublicCacheStore.class)));
        CacheWrites proxy = factory.getProxy();

        assertEquals(Set.of(CacheNames.ARTICLES, CacheNames.SEARCH, CacheNames.ARTICLE_DETAIL, CacheNames.ARCHIVES,
                CacheNames.RANKINGS, CacheNames.CATEGORIES, CacheNames.TAGS, CacheNames.AUTHORS,
                CacheNames.STATISTICS, CacheNames.RSS, CacheNames.SITEMAP, CacheNames.COMMENTS), proxy.article());
        assertNull(PublicCacheContext.current());
        assertEquals(domains(CacheNames.CATEGORIES), proxy.category());
        assertNull(PublicCacheContext.current());
        assertEquals(domains(CacheNames.TAGS), proxy.tag());
        assertNull(PublicCacheContext.current());
        assertEquals(Set.of(CacheNames.AUTHORS, CacheNames.ARTICLES, CacheNames.SEARCH, CacheNames.ARTICLE_DETAIL,
                CacheNames.COMMENTS, CacheNames.MESSAGES), proxy.userProfile());
        assertNull(PublicCacheContext.current());
    }

    private Set<String> domains(String dictionary) {
        return Set.of(CacheNames.ARTICLES, CacheNames.SEARCH, CacheNames.ARTICLE_DETAIL, CacheNames.ARCHIVES,
                CacheNames.RANKINGS, dictionary, CacheNames.AUTHORS, CacheNames.STATISTICS, CacheNames.RSS,
                CacheNames.SITEMAP);
    }

    /** 在代理调用期间读取切面已登记的缓存域。 */
    static class CacheWrites {

        @ArticleCacheEvict
        public Set<String> article() {
            return PublicCacheContext.evictions();
        }

        @CategoryCacheEvict
        public Set<String> category() {
            return PublicCacheContext.evictions();
        }

        @UserProfileCacheEvict
        public Set<String> userProfile() {
            return PublicCacheContext.evictions();
        }

        @TagCacheEvict
        public Set<String> tag() {
            return PublicCacheContext.evictions();
        }
    }
}
