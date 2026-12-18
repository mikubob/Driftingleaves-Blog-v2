package com.xuan.annotation;

import com.xuan.constant.CacheNames;
import org.springframework.cache.annotation.CacheEvict;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 文章变更后统一清理受影响的 12 个公开缓存域，由 Spring Cache 与 PublicCacheAspect 共同解析。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@CacheEvict(cacheNames = {
        CacheNames.ARTICLES, CacheNames.SEARCH, CacheNames.ARTICLE_DETAIL,
        CacheNames.ARCHIVES, CacheNames.RANKINGS, CacheNames.CATEGORIES,
        CacheNames.TAGS, CacheNames.AUTHORS, CacheNames.STATISTICS,
        CacheNames.RSS, CacheNames.SITEMAP, CacheNames.COMMENTS
}, allEntries = true)
public @interface ArticleCacheEvict {
}
