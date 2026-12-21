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

/** 在独立 MySQL 事务中检查批量写入和并发点赞，测试结束回滚。 */
class BatchWriteMySqlTest {

    /** 两个用户必须能同时点赞同一文章，重复点赞不增加总数。 */
    @Test
    void concurrentLikesAreIdempotent() throws Exception {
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
            jobs.forEach(CompletableFuture::join);
        }
    }

    /** 同时开始两次写入，等待超时则报告失败。 */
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

    /** 批量恢复保留首次发布时间，重复审核不重复写入。 */
    @Test
    void batchChangesPersistForAllTargets() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        ArticleMapper articles = database.sessions().getMapper(ArticleMapper.class);
        CommentMapper comments = database.sessions().getMapper(CommentMapper.class);
        MessageMapper messages = database.sessions().getMapper(MessageMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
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

            List<Long> commentIds = database.jdbc().queryForList(
                    "SELECT comment_id FROM blog_comment ORDER BY comment_id LIMIT 2", Long.class);
            assertEquals(2, comments.locate(commentIds, null).size());
            comments.review(commentIds, 0);
            assertEquals(2, comments.loadBatch(commentIds).size());
            assertEquals(2, comments.review(commentIds, 1));
            assertEquals(0, comments.review(commentIds, 1));
            assertEquals(1, comments.loadBatch(commentIds).getFirst().getStatus());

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
