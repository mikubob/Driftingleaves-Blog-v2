package com.xuan.service.impl;

import com.xuan.aspect.ArticleViewAspect;
import com.xuan.cache.ArticleCache;
import com.xuan.constant.CacheConstant;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.CommentPublicQueryDTO;
import com.xuan.dto.MessagePublicQueryDTO;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.service.IArticleService;
import com.xuan.service.ICommentService;
import com.xuan.service.IMessageService;
import com.xuan.support.DiscussionVisibility;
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

/** 验证公开缓存、阅读量切面与事务代理的实际执行顺序。 */
class PublicReadTest {

    @EnableCaching(order = 75)
    @EnableTransactionManagement(order = 100)
    @EnableAspectJAutoProxy
    static class Advice {
    }

    /** 命中时无需开启事务或读取数据库，详情仍执行一次计数。 */
    @Test
    void hitsSkipTransactions() {
        var transactions = mock(PlatformTransactionManager.class);
        var articles = mock(ArticleMapper.class);
        var comments = mock(CommentMapper.class);
        var messages = mock(MessageMapper.class);
        var sessions = mock(SessionManager.class);
        var views = mock(ArticleCache.class);
        var caches = new ConcurrentMapCacheManager();
        var detail = new ArticlePublicDetailVO();
        detail.setMarkdownContent("完整正文");
        var records = List.of(new ArticlePublicVO());
        caches.getCache(CacheConstant.ARTICLE_DETAIL).put("post", detail);
        caches.getCache(CacheConstant.ARTICLES).put("page:1:10:::::", new PageResult<>(1, 10, "1", "1", records));
        var empty = new PageResult<>(1, 10, "0", "0", List.of());
        caches.getCache(CacheConstant.COMMENTS).put("7:1:10:8", empty);
        caches.getCache(CacheConstant.MESSAGES).put("home", empty);

        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(Advice.class);
            context.registerBean(ConcurrentMapCacheManager.class, () -> caches);
            context.registerBean(PlatformTransactionManager.class, () -> transactions);
            context.registerBean(SessionManager.class, () -> sessions);
            context.registerBean(ArticleMapper.class, () -> articles);
            context.registerBean(CommentMapper.class, () -> comments);
            context.registerBean(MessageMapper.class, () -> messages);
            context.registerBean(ArticleViewAspect.class, () -> new ArticleViewAspect(views));
            context.registerBean(ArticleServiceImpl.class, () -> new ArticleServiceImpl(articles, null, null,
                    context, null, null, null, null, null, sessions, null, null, null, null));
            context.registerBean(CommentServiceImpl.class, () -> new CommentServiceImpl(comments, null,
                    articles, null, null, null, sessions, null, null, null, null, null, null, null, context));
            context.registerBean(MessageServiceImpl.class, () -> new MessageServiceImpl(messages, null,
                    null, null, null, sessions, null, null, null, null, null, null, null, null, null));
            context.refresh();

            IArticleService service = context.getBean(IArticleService.class);
            assertEquals("完整正文", service.publicDetail("post").getMarkdownContent());
            assertEquals(records, service.publicArticles(new ArticleQueryDTO()).records());
            CommentPublicQueryDTO query = CommentPublicQueryDTO.builder().parentId("8").build();
            assertEquals(empty, context.getBean(ICommentService.class).publicComments(7, query));
            assertEquals(empty, context.getBean(IMessageService.class).publicMessages(new MessagePublicQueryDTO()));
            verify(views).record(detail);
            verify(views).merge(records);
            verifyNoInteractions(transactions, articles, comments, messages);
        }
    }

    /** 编辑提交后清当前详情和列表，保留无关文章。 */
    @Test
    void evictEditedSlugAfterCommit() {
        var caches = new ConcurrentMapCacheManager();
        var details = caches.getCache(CacheConstant.ARTICLE_DETAIL);
        details.put("one", "旧正文");
        details.put("two", "无关正文");
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(Advice.class);
            context.registerBean(ArticleCache.class, () -> new ArticleCache(
                    mock(StringRedisTemplate.class), mock(ArticleMapper.class), new AuthProperties()));
            context.registerBean(ConcurrentMapCacheManager.class, () -> caches);
            context.refresh();
            TransactionSynchronizationManager.initSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                context.publishEvent(new ArticleCache.Edited("one"));
                assertEquals("旧正文", details.get("one", String.class));
                TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_COMMITTED);
                assertNull(details.get("one"));
                assertEquals("无关正文", details.get("two", String.class));
            } finally {
                TransactionSynchronizationManager.clear();
            }
        }
    }

    /** 实际 SQL 重放旧快照不会重复累加，评论计数与父链可见性一致。 */
    @Test
    void syncIsIdempotent() throws Exception {
        var database = RelationsMySqlTestDatabase.connect();
        var mapper = database.sessions().getMapper(ArticleMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            var row = mapper.publicBySlug("v2-demo-article-01", LocalDateTime.now());
            long id = row.getArticleId();
            for (String slug : mapper.referencingSlugs(row, LocalDateTime.now())) {
                var referring = mapper.publicBySlug(slug, LocalDateTime.now());
                var related = mapper.related(referring, LocalDateTime.now());
                assertTrue(related.stream().anyMatch(item -> item.getArticleId() == id));
            }
            long count = DiscussionVisibility.visible(mapper.commentNodes(id)).size();
            assertEquals(count, row.getCommentCount());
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
