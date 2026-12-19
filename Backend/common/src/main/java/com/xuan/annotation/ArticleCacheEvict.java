package com.xuan.annotation;

import com.xuan.constant.CacheConstant;
import org.springframework.cache.annotation.CacheEvict;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 文章变更后统一清理受影响的 12 个公开缓存域。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@CacheEvict(cacheNames = {
        CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.ARTICLE_DETAIL,
        CacheConstant.ARCHIVES, CacheConstant.RANKINGS, CacheConstant.CATEGORIES,
        CacheConstant.TAGS, CacheConstant.AUTHORS, CacheConstant.STATISTICS,
        CacheConstant.RSS, CacheConstant.SITEMAP, CacheConstant.COMMENTS
}, allEntries = true)
public @interface ArticleCacheEvict {
}
