package com.xuan.service.impl;

import com.xuan.constant.CacheConstant;
import com.xuan.constant.ContentConstant;
import com.xuan.entity.BlogArticle;
import com.xuan.mapper.ArticleMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.vo.ArticlePublicVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/** 同步文章阅读量，写事务提交后按变更范围清理公开缓存。 */
@Slf4j
@Service
public class ArticleViewService {

    private static final DefaultRedisScript<String> VIEW = RedisScriptUtils.load("lua/article/view.lua", String.class);
    private static final DefaultRedisScript<Long> CONFIRM = RedisScriptUtils.load("lua/article/confirm.lua", Long.class);
    private static final DefaultRedisScript<Long> REMOVE = RedisScriptUtils.load("lua/article/remove.lua", Long.class);

    private final StringRedisTemplate redis;
    private final ArticleMapper articles;
    private final List<String> keys;

    public ArticleViewService(StringRedisTemplate redis, ArticleMapper articles, AuthProperties auth) {
        this.redis = redis;
        this.articles = articles;
        String prefix = auth.getRedisPrefix() + "{article-views}:";
        keys = List.of(prefix + "counts", prefix + "pending");
    }

    /** 成功读取后计一次，Redis 故障时保留文章快照中的阅读量。 */
    public void record(ArticlePublicVO article) {
        try {
            String result = redis.execute(VIEW, keys, article.getArticleId().toString(), article.getViewCount().toString());
            String[] parts = result.split(":");
            article.setViewCount(new BigInteger(parts[0]).add(new BigInteger(parts[1])));
        } catch (DataAccessException error) {
            log.warn("阅读量记录失败，异常类型={}", error.getClass().getSimpleName());
        }
    }

    /** 整页只执行一次 HMGET，未访问过的文章保留原计数。 */
    public void merge(List<ArticlePublicVO> page) {
        if (page.isEmpty()) {
            return;
        }
        try {
            List<String> fields = new ArrayList<>();
            for (ArticlePublicVO item : page) {
                fields.add("base:" + item.getArticleId());
                fields.add(item.getArticleId().toString());
            }
            List<String> values = redis.<String, String>opsForHash().multiGet(keys.getFirst(), fields);
            for (int index = 0; index < page.size(); index++) {
                String base = values.get(index * 2);
                if (base != null) {
                    page.get(index).setViewCount(new BigInteger(base).add(new BigInteger(values.get(index * 2 + 1))));
                }
            }
        } catch (DataAccessException error) {
            log.warn("阅读量读取失败，异常类型={}", error.getClass().getSimpleName());
        }
    }

    /** 先提交 MySQL 再确认快照，失败留待重试，不占用请求事务。 */
    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void flush() {
        for (String id : redis.opsForSet().members(keys.getLast())) {
            try {
                sync(id);
            } catch (DataAccessException error) {
                log.warn("阅读量同步失败，稍后重试，异常类型={}", error.getClass().getSimpleName());
            }
        }
    }

    private void sync(String id) {
        List<String> snapshot = redis.<String, String>opsForHash().multiGet(keys.getFirst(), List.of("base:" + id, id));
        String base = snapshot.getFirst();
        String delta = snapshot.getLast();
        if (base == null || "0".equals(delta)) {
            return;
        }
        BigInteger total = new BigInteger(base).add(new BigInteger(delta));
        // 即使上次提交后进程中断，重复提交同一累计值也不会多算。
        articles.syncViews(Long.parseLong(id), total);
        redis.execute(CONFIRM, keys, id, base, delta, total.toString());
    }

    /** 回滚时保留计数，只有永久删除提交后才清理。 */
    @TransactionalEventListener
    public void remove(Purged event) {
        for (Long id : event.ids()) {
            try {
                redis.execute(REMOVE, keys, id.toString());
            } catch (DataAccessException error) {
                log.warn("已删除文章的阅读量清理失败，异常类型={}", error.getClass().getSimpleName());
            }
        }
    }

    /** 文章进入或离开公开集合，或筛选、排序、导航发生变化。 */
    public record Publication() {
    }

    /** 互动计数变化或导航引用的文章标题变化。 */
    public record Detail(String slug) {
    }

    /** 普通编辑只影响当前文章详情和汇总页。 */
    public record Edited(String slug) {
    }

    /** 永久删除后清理阅读量。 */
    public record Purged(List<Long> ids) {
    }

    /** 判断文章是否对外公开。 */
    public static boolean isPublic(BlogArticle article) {
        return article.getDeletedAt() == null && article.getStatus() == ContentConstant.ARTICLE_PUBLISHED
                && article.getVisibility() == ContentConstant.ARTICLE_PUBLIC;
    }

    /** 公开集合变化后刷新全部关联区域。 */
    @TransactionalEventListener
    @CacheEvict(cacheNames = {
            CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.ARTICLE_DETAIL,
            CacheConstant.ARCHIVES, CacheConstant.RANKINGS, CacheConstant.CATEGORIES,
            CacheConstant.TAGS, CacheConstant.AUTHORS, CacheConstant.STATISTICS,
            CacheConstant.RSS, CacheConstant.SITEMAP, CacheConstant.COMMENTS
    }, allEntries = true)
    public void publication(Publication event) {
    }

    /** 仅清除受影响的详情。 */
    @TransactionalEventListener
    @CacheEvict(cacheNames = CacheConstant.ARTICLE_DETAIL, key = "#p0.slug()")
    public void detail(Detail event) {
    }

    /** 保留其他文章的完整详情。 */
    @TransactionalEventListener
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConstant.ARTICLE_DETAIL, key = "#p0.slug()"),
            @CacheEvict(cacheNames = {CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.RANKINGS,
                    CacheConstant.RSS, CacheConstant.SITEMAP}, allEntries = true)
    })
    public void edited(Edited event) {
    }
}
