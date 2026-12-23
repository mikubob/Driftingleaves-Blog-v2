package com.xuan.annotation;

import com.xuan.constant.CacheConstant;
import org.springframework.cache.annotation.CacheEvict;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标签缓存清理注解 - 标记在标签写操作方法上以统一失效相关公开缓存
 * 标签变更会影响文章列表、搜索、详情、归档、榜单、标签列表、作者信息、统计数据、RSS 与站点地图共 10 个公开缓存域，执行成功后全量清空。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@CacheEvict(cacheNames = {
        CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.ARTICLE_DETAIL,
        CacheConstant.ARCHIVES, CacheConstant.RANKINGS, CacheConstant.TAGS,
        CacheConstant.AUTHORS, CacheConstant.STATISTICS, CacheConstant.RSS,
        CacheConstant.SITEMAP
}, allEntries = true)
public @interface TagCacheEvict {
}
