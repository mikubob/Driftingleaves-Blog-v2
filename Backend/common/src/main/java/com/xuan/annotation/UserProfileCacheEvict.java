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
 * 用户资料或状态变更后清理展示用户信息的六个公开缓存域，由 Spring Cache 与 PublicCacheAspect 共同解析。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Caching(evict = {
        @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.COMMENTS, allEntries = true),
        @CacheEvict(cacheNames = CacheNames.MESSAGES, allEntries = true)
})
public @interface UserProfileCacheEvict {
}
