package com.xuan.service.impl;

import com.xuan.aspect.ArticleViewAspect;
import com.xuan.constant.CacheConstant;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.service.IArticleService;
import com.xuan.service.ICommentService;
import com.xuan.service.IMessageService;
import com.xuan.utils.DiscussionUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 公开内容读取与缓存切面测试类 - 验证文章、评论、留言公开查询与阅读量切面的核心业务逻辑与边界场景
 * 覆盖缓存命中跳过数据库事务、文章编辑事件在事务提交后精准失效缓存，以及阅读量与评论计数 SQL 幂等同步等场景
 */
class PublicReadTest {

    /**
     * 切面与代理顺序测试配置类
     * 声明缓存优先于事务代理执行，并开启 AspectJ 自动代理
     */
    @EnableCaching(order = 75)
    @EnableTransactionManagement(order = 100)
    @EnableAspectJAutoProxy
    static class Advice {
    }

    /**
     * 验证公开文章详情、列表、评论与留言命中缓存时跳过事务与数据库查询，且切面仍为文章详情记数并为列表合并最新阅读量
     */
    @Test
    void hitsSkipTransactions() {
        // 1. 预填充文章详情、列表、评论与留言缓存并构造事务及 Mapper 替身
        var transactions = mock(PlatformTransactionManager.class);
        var articles = mock(ArticleMapper.class);
        var comments = mock(CommentMapper.class);
        var messages = mock(MessageMapper.class);
        var sessions = mock(SessionUtils.class);
        var views = mock(ArticleViewService.class);
        var caches = new ConcurrentMapCacheManager();
        var detail = new ArticlePublicDetailVO();
        detail.setMarkdownContent("完整正文");
        var records = List.of(new ArticlePublicVO());
        caches.getCache(CacheConstant.ARTICLE_DETAIL).put("post", detail);
        caches.getCache(CacheConstant.ARTICLES).put("page:1:10:::::", new PageResult<>(1, 10, "1", "1", records));
        var empty = new PageResult<>(1, 10, "0", "0", List.of());
        caches.getCache(CacheConstant.COMMENTS).put("7:1:10:8", empty);
        caches.getCache(CacheConstant.MESSAGES).put("home", empty);

        // 2. 启动带缓存、事务与阅读量切面的 Spring 容器并调用公开查询接口
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(Advice.class);
            context.registerBean(ConcurrentMapCacheManager.class, () -> caches);
            context.registerBean(PlatformTransactionManager.class, () -> transactions);
            context.registerBean(SessionUtils.class, () -> sessions);
            context.registerBean(ArticleMapper.class, () -> articles);
            context.registerBean(CommentMapper.class, () -> comments);
            context.registerBean(MessageMapper.class, () -> messages);
            context.registerBean(ArticleViewAspect.class, () -> new ArticleViewAspect(views));
            context.registerBean(ArticleServiceImpl.class, () -> new ArticleServiceImpl(articles, null,
                    context, null, null, null, null, null, sessions, null, null, null));
            context.registerBean(CommentServiceImpl.class, () -> new CommentServiceImpl(comments, null,
                    articles, null, null, sessions, null, null, null, null, null, null, null, context));
            context.registerBean(MessageServiceImpl.class, () -> new MessageServiceImpl(messages, null,
                    null, null, sessions, null, null, null, null, null, null, null, null, null));
            context.refresh();

            IArticleService service = context.getBean(IArticleService.class);
            assertEquals("完整正文", service.publicDetail("post").getMarkdownContent());
            assertEquals(records, service.publicArticles(new ArticleQueryDTO()).records());
            DiscussionPublicQueryDTO query = DiscussionPublicQueryDTO.builder().parentId("8").build();
            assertEquals(empty, context.getBean(ICommentService.class).publicComments(7, query));
            assertEquals(empty, context.getBean(IMessageService.class).publicMessages(new DiscussionPublicQueryDTO()));

            // 3. 验证阅读量切面执行且事务管理器与各 Mapper 均未发生交互
            verify(views).record(detail);
            verify(views).merge(records);
            verifyNoInteractions(transactions, articles, comments, messages);
        }
    }

    /**
     * 验证文章编辑事件在事务提交前保留旧缓存，提交完成后仅驱逐被编辑文章的详情缓存而不影响其他文章
     */
    @Test
    void evictEditedSlugAfterCommit() {
        var caches = new ConcurrentMapCacheManager();
        var details = caches.getCache(CacheConstant.ARTICLE_DETAIL);
        details.put("one", "旧正文");
        details.put("two", "无关正文");
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(Advice.class);
            context.registerBean(ArticleViewService.class, () -> new ArticleViewService(
                    mock(StringRedisTemplate.class), mock(ArticleMapper.class), new AuthProperties()));
            context.registerBean(ConcurrentMapCacheManager.class, () -> caches);
            context.refresh();
            TransactionSynchronizationManager.initSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                context.publishEvent(new ArticleViewService.Edited("one"));
                assertEquals("旧正文", details.get("one", String.class));
                TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_COMMITTED);
                assertNull(details.get("one"));
                assertEquals("无关正文", details.get("two", String.class));
            } finally {
                TransactionSynchronizationManager.clear();
            }
        }
    }

    /**
     * 验证隔离 MySQL 中阅读量同步重放旧值不回退、相关文章互指一致且更新计数不改动文章的 update_time
     */
    @Test
    void syncIsIdempotent() throws Exception {
        var database = RelationsMySqlTestDatabase.connect();
        var mapper = database.sessions().getMapper(ArticleMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 1. 查询公开文章并校验关联推荐与可见评论数计算结果一致
            var row = mapper.publicBySlug("v2-demo-article-01", LocalDateTime.now());
            long id = row.getArticleId();
            for (String slug : mapper.referencingSlugs(row, LocalDateTime.now())) {
                var referring = mapper.publicBySlug(slug, LocalDateTime.now());
                var related = mapper.related(referring, LocalDateTime.now());
                assertTrue(related.stream().anyMatch(item -> item.getArticleId() == id));
            }
            long count = DiscussionUtils.visible(mapper.commentNodes(id)).size();
            assertEquals(count, row.getCommentCount());

            // 2. 重复同步相同和更小阅读量快照并更新评论数，验证取最大值且不刷新文章更新时间
            BigInteger total = row.getViewCount().add(BigInteger.TWO);
            mapper.syncViews(id, total);
            mapper.syncViews(id, total);
            mapper.syncViews(id, total.subtract(BigInteger.ONE));
            mapper.updateCommentCount(id, count + 1);
            var updated = mapper.publicById(id, LocalDateTime.now());
            assertEquals(total, updated.getViewCount());
            assertEquals(count + 1, updated.getCommentCount());
            assertEquals(row.getUpdateTime(), updated.getUpdateTime());
        });
    }
}
