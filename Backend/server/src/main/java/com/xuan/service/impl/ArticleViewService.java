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

/**
 * 文章阅读量与缓存同步服务实现类
 * 先在 Redis 中累计阅读量，再定期同步到数据库，文章变更提交后清理相关缓存。
 */
@Slf4j
@Service
public class ArticleViewService {

    /**
     * 原子递增文章阅读量并返回基数与增量的 Lua 脚本
     */
    private static final DefaultRedisScript<String> VIEW = RedisScriptUtils.load("lua/article/view.lua", String.class);

    /**
     * 确认已同步至 MySQL 的阅读量快照并清理待同步标记的 Lua 脚本
     */
    private static final DefaultRedisScript<Long> CONFIRM = RedisScriptUtils.load("lua/article/confirm.lua", Long.class);

    /**
     * 永久删除文章后移除对应阅读量缓存数据的 Lua 脚本
     */
    private static final DefaultRedisScript<Long> REMOVE = RedisScriptUtils.load("lua/article/remove.lua", Long.class);

    /**
     * Redis 字符串模板，用于执行阅读量脚本与批量读取计数
     */
    private final StringRedisTemplate redis;

    /**
     * 文章数据访问接口，用于将阅读量总计定期落库
     */
    private final ArticleMapper articles;

    /**
     * 阅读量计数 Hash 键与待同步文章 ID 集合键列表（同哈希槽以兼容 Redis 集群 Lua 脚本）
     */
    private final List<String> keys;

    /**
     * 构造文章阅读量服务并初始化带统一前缀的 Redis 键列表
     *
     * @param redis    Redis 操作模板
     * @param articles 文章数据访问接口
     * @param auth     认证及 Redis 键前缀配置
     */
    public ArticleViewService(StringRedisTemplate redis, ArticleMapper articles, AuthProperties auth) {
        this.redis = redis;
        this.articles = articles;
        String prefix = auth.getRedisPrefix() + "{article-views}:";
        keys = List.of(prefix + "counts", prefix + "pending");
    }

    /**
     * 记录文章的一次阅读并回填最新阅读量
     * 在成功读取公开文章后通过 Lua 脚本原子累计；若 Redis 暂时不可用则降级保留文章快照中的原阅读量
     *
     * @param article 公开文章视图对象
     */
    public void record(ArticlePublicVO article) {
        try {
            // 1. 执行 Lua 脚本递增本次阅读量，返回 "base:delta" 格式的最新计数
            String result = redis.execute(VIEW, keys, article.getArticleId().toString(), article.getViewCount().toString());
            String[] parts = result.split(":");

            // 2. 合并基数与内存增量，回填到响应对象中
            article.setViewCount(new BigInteger(parts[0]).add(new BigInteger(parts[1])));
        } catch (DataAccessException error) {
            log.warn("阅读量记录失败，异常类型={}", error.getClass().getSimpleName());
        }
    }

    /**
     * 为分页文章列表批量合并 Redis 中的实时阅读量
     * 整页只执行一次 HMGET 请求，未在 Redis 中缓存过的文章保留数据库快照计数
     *
     * @param page 当前页公开文章列表
     */
    public void merge(List<ArticlePublicVO> page) {
        if (page.isEmpty()) {
            return;
        }
        try {
            // 1. 组装整页文章的基数字段与增量字段，一次 HMGET 批量拉取
            List<String> fields = new ArrayList<>();
            for (ArticlePublicVO item : page) {
                fields.add("base:" + item.getArticleId());
                fields.add(item.getArticleId().toString());
            }
            List<String> values = redis.<String, String>opsForHash().multiGet(keys.getFirst(), fields);

            // 2. 仅对 Redis 中存在基数记录的文章回填实时阅读量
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

    /**
     * 定时将 Redis 中待同步的文章阅读量刷回 MySQL
     * 先落库再确认 Redis 快照，单篇失败留待下轮定时任务重试，不阻塞在线请求事务
     */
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

    /**
     * 同步单篇文章的阅读量快照至数据库
     *
     * @param id 待同步的文章 ID 字符串
     */
    private void sync(String id) {
        // 1. 从 Redis 读取当前文章的基数与待落库增量，无增量则跳过
        List<String> snapshot = redis.<String, String>opsForHash().multiGet(keys.getFirst(), List.of("base:" + id, id));
        String base = snapshot.getFirst();
        String delta = snapshot.getLast();
        if (base == null || "0".equals(delta)) {
            return;
        }

        // 2. 将累计总值幂等写入 MySQL，即便上次落库后进程中断重放也不会重复累加
        BigInteger total = new BigInteger(base).add(new BigInteger(delta));
        articles.syncViews(Long.parseLong(id), total);

        // 3. 通过 Lua 脚本确认本次快照已落库，扣减已同步增量并按需移出待同步集合
        redis.execute(CONFIRM, keys, id, base, delta, total.toString());
    }

    /**
     * 在永久删除文章事务提交后清理对应的 Redis 阅读量数据
     * 监听事务提交事件确保事务回滚时保留原计数
     *
     * @param event 文章永久删除事件
     */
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

    /**
     * 文章公开集合变更事件
     * 表示文章进入或离开公开集合，或分类、标签、置顶、路径标识等影响列表筛选与导航的字段发生变化
     */
    public record Publication() {
    }

    /**
     * 单篇文章详情变更事件
     * 表示点赞数、评论数变化，或邻篇/同分类推荐引用的文章标题发生变化
     *
     * @param slug 受影响文章的路径标识
     */
    public record Detail(String slug) {
    }

    /**
     * 已发布文章普通编辑事件
     * 表示仅修改正文、摘要等字段，只影响当前文章详情及汇总类缓存页
     *
     * @param slug 被编辑文章的路径标识
     */
    public record Edited(String slug) {
    }

    /**
     * 文章永久删除事件
     * 用于在事务提交后清理已删除文章在 Redis 中的阅读量记录
     *
     * @param ids 已永久删除的文章 ID 列表
     */
    public record Purged(List<Long> ids) {
    }

    /**
     * 判断文章当前是否处于对外公开状态
     * 需同时满足未移入回收站、已发布且可见性为公开
     *
     * @param article 文章实体
     * @return 对外公开返回 true，否则返回 false
     */
    public static boolean isPublic(BlogArticle article) {
        return article.getDeletedAt() == null && article.getStatus() == ContentConstant.ARTICLE_PUBLISHED
                && article.getVisibility() == ContentConstant.ARTICLE_PUBLIC;
    }

    /**
     * 监听文章公开集合变更事件，事务提交后全量清理关联的公开缓存区域
     *
     * @param event 文章公开集合变更事件
     */
    @TransactionalEventListener
    @CacheEvict(cacheNames = {
            CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.ARTICLE_DETAIL,
            CacheConstant.ARCHIVES, CacheConstant.RANKINGS, CacheConstant.CATEGORIES,
            CacheConstant.TAGS, CacheConstant.AUTHORS, CacheConstant.STATISTICS,
            CacheConstant.RSS, CacheConstant.SITEMAP, CacheConstant.COMMENTS
    }, allEntries = true)
    public void publication(Publication event) {
    }

    /**
     * 监听单篇文章详情变更事件，事务提交后仅清除指定文章的详情缓存
     *
     * @param event 单篇文章详情变更事件
     */
    @TransactionalEventListener
    @CacheEvict(cacheNames = CacheConstant.ARTICLE_DETAIL, key = "#p0.slug()")
    public void detail(Detail event) {
    }

    /**
     * 监听文章普通编辑事件，事务提交后清除本篇详情及列表、搜索、排行、订阅源缓存，保留其他文章详情缓存
     *
     * @param event 文章普通编辑事件
     */
    @TransactionalEventListener
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConstant.ARTICLE_DETAIL, key = "#p0.slug()"),
            @CacheEvict(cacheNames = {CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.RANKINGS,
                    CacheConstant.RSS, CacheConstant.SITEMAP}, allEntries = true)
    })
    public void edited(Edited event) {
    }
}
