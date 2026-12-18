package com.xuan.annotation;

import com.xuan.constant.CacheNames;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 分类变更后统一清理受影响的 10 个公开缓存域，由 Spring Cache 与 PublicCacheAspect 共同解析。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Caching(evict = {
        @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
})
public @interface CategoryCacheEvict {
}
