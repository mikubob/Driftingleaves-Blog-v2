package com.xuan.annotation;

import com.xuan.constant.CacheNames;
import org.springframework.cache.annotation.CacheEvict;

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
@CacheEvict(cacheNames = {
        CacheNames.AUTHORS, CacheNames.ARTICLES, CacheNames.SEARCH,
        CacheNames.ARTICLE_DETAIL, CacheNames.COMMENTS, CacheNames.MESSAGES
}, allEntries = true)
public @interface UserProfileCacheEvict {
}
