package com.xuan.annotation;

import com.xuan.constant.CacheConstant;
import org.springframework.cache.annotation.CacheEvict;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 用户资料缓存清理注解 - 标记在用户资料或状态变更方法上以统一失效相关公开缓存
 * 用户昵称、头像或启用状态变化会影响作者信息、文章列表、搜索、文章详情、评论与留言共 6 个公开缓存域，执行成功后全量清空。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@CacheEvict(cacheNames = {
        CacheConstant.AUTHORS, CacheConstant.ARTICLES, CacheConstant.SEARCH,
        CacheConstant.ARTICLE_DETAIL, CacheConstant.COMMENTS, CacheConstant.MESSAGES
}, allEntries = true)
public @interface UserProfileCacheEvict {
}
