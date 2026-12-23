package com.xuan.service.impl;

import com.xuan.mapper.ArticleLikeMapper;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.MessageMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 批量写入与并发点赞 MySQL 测试类 - 验证文章、评论、留言批量操作及点赞并发幂等的核心业务逻辑与边界场景
 * 覆盖隔离 MySQL 事务下的多线程并发点赞幂等性、文章批量回收恢复及评论留言批量审核防重复写入等场景
 */
class BatchWriteMySqlTest {

    /**
     * 验证两个不同用户并发点赞同一篇文章时互不阻塞，且单用户重复点赞保持幂等不重复累加计数
     */
    @Test
    void concurrentLikesAreIdempotent() throws Exception {
        // 1. 连接隔离测试库并筛选可公开访问的文章与两个尚未点赞的测试账号
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        long article = database.jdbc().queryForObject("""
                SELECT MIN(article_id) FROM blog_article
                WHERE status = 1 AND visibility = 1 AND deleted_at IS NULL AND publish_time <= UTC_TIMESTAMP()
                """, Long.class);
        ArticleMapper articles = database.sessions().getMapper(ArticleMapper.class);
        ArticleLikeMapper likes = database.sessions().getMapper(ArticleLikeMapper.class);
        CyclicBarrier bothReady = new CyclicBarrier(2);
        // 选用尚未点赞的账号，避免为准备数据在并发事务中先删除不存在的行。
        List<Long> actors = database.jdbc().queryForList("""
                SELECT user_id FROM sys_user u WHERE NOT EXISTS (
                    SELECT 1 FROM blog_article_like l WHERE l.article_id = ? AND l.user_id = u.user_id
                ) ORDER BY user_id LIMIT 2
                """, Long.class, article);
        assertEquals(2, actors.size());

        // 2. 启动双线程在各自回滚事务中通过栅栏同步发起并发点赞与取消点赞
        CompletableFuture<Void> connected = new CompletableFuture<>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var jobs = actors.stream().map(actor -> CompletableFuture.runAsync(() -> {
                if (actor.equals(actors.getLast())) {
                    connected.orTimeout(5, TimeUnit.SECONDS).join();
                }
                database.transaction().executeWithoutResult(status -> {
                    connected.complete(null);
                    status.setRollbackOnly();
                    var row = articles.publicIdentity(article, LocalDateTime.now(ZoneOffset.UTC));
                    assertEquals(article, row.getArticleId());
                    await(bothReady);
                    long before = likes.state(article, actor).getLikeCount();
                    likes.add(article, actor);
                    likes.add(article, actor);
                    var state = likes.state(article, actor);
                    assertTrue(state.isLiked());
                    assertEquals(before + 1, state.getLikeCount());
                    likes.remove(article, actor);
                    assertEquals(before, likes.state(article, actor).getLikeCount());
                });
            }, executor)).toList();
            // 3. 等待并发任务全部完成并传播断言异常
            jobs.forEach(CompletableFuture::join);
        }
    }

    /**
     * 阻塞等待所有并发测试线程到达栅栏后同时发起写入，超时或中断时直接抛出断言失败
     *
     * @param barrier 用于同步并发线程的循环栅栏
     */
    private void await(CyclicBarrier barrier) {
        try {
            barrier.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } catch (BrokenBarrierException | TimeoutException timeout) {
            throw new AssertionError(timeout);
        }
    }

    /**
     * 验证文章批量回收恢复保留首次发布时间，以及评论与留言批量审核重复提交时不产生重复写入
     */
    @Test
    void batchChangesPersistForAllTargets() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        ArticleMapper articles = database.sessions().getMapper(ArticleMapper.class);
        CommentMapper comments = database.sessions().getMapper(CommentMapper.class);
        MessageMapper messages = database.sessions().getMapper(MessageMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 1. 验证文章批量发布、回收与恢复后状态变为下架且首次发布时间不变
            List<Long> ids = database.jdbc().queryForList(
                    "SELECT article_id FROM blog_article WHERE deleted_at IS NULL ORDER BY article_id LIMIT 2", Long.class);
            assertEquals(2, articles.loadBatch(ids).size());
            LocalDateTime first = LocalDateTime.of(2025, 1, 1, 0, 0);
            articles.updateStatus(ids, null, 1, first);
            var published = articles.loadBatch(ids);
            assertEquals(2, articles.recycle(ids, null, first));
            assertEquals(2, articles.restore(ids, null, 2));
            var restored = articles.loadBatch(ids);
            for (int index = 0; index < 2; index++) {
                assertEquals(2, restored.get(index).getStatus());
                assertEquals(published.get(index).getPublishTime(), restored.get(index).getPublishTime());
            }

            // 2. 验证评论批量审核生效且重复审核返回受影响行数为 0
            List<Long> commentIds = database.jdbc().queryForList(
                    "SELECT comment_id FROM blog_comment ORDER BY comment_id LIMIT 2", Long.class);
            assertEquals(2, comments.locate(commentIds, null).size());
            comments.review(commentIds, 0);
            assertEquals(2, comments.loadBatch(commentIds).size());
            assertEquals(2, comments.review(commentIds, 1));
            assertEquals(0, comments.review(commentIds, 1));
            assertEquals(1, comments.loadBatch(commentIds).getFirst().getStatus());

            // 3. 验证留言批量审核生效且重复审核返回受影响行数为 0
            List<Long> messageIds = database.jdbc().queryForList(
                    "SELECT message_id FROM blog_message WHERE parent_id IS NULL ORDER BY message_id LIMIT 2", Long.class);
            assertEquals(2, messages.roots(messageIds).size());
            messages.review(messageIds, 0);
            assertEquals(2, messages.review(messageIds, 1));
            assertEquals(0, messages.review(messageIds, 1));
            assertEquals(1, messages.loadBatch(messageIds).getFirst().getStatus());
        });
    }
}
