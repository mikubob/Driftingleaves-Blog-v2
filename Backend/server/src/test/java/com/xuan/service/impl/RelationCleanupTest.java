package com.xuan.service.impl;

import com.xuan.cache.UserAuthCache;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.dto.UserRolesDTO;
import com.xuan.entity.BlogTag;
import com.xuan.exception.BusinessException;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.OAuthBindingMapper;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.TagMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IUserService;
import com.xuan.support.ArticleAttachmentResolver.References;
import com.xuan.support.ArticleAttachmentResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 使用隔离 MySQL 验证关联清理、行锁和并发修改。 */
class RelationCleanupTest {

    private static final List<String> USER_RELATIONS = List.of("sys_user_role", "sys_user_oauth", "blog_article_like",
            "blog_rss_subscription", "blog_friend_link_quota");
    private static final int TIMEOUT_SECONDS = 10;
    private final ConcurrentMapCacheManager caches = new ConcurrentMapCacheManager();

    /** 批量删除时，先确认全部用户可删除，再清理关联并保留历史。 */
    @Test
    void userDeletionKeepsWholeBatchOnReferenceAndClearsRelationsOnSuccess() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        UserServiceImpl service = userService(database, actor(1L));

        // 1. 为两个用户建立关联，并让其中一个用户被评论引用。
        long articleId = jdbc.queryForObject("SELECT article_id FROM blog_article WHERE slug = 'v2-demo-article-01'",
                Long.class);
        long free = createUser(jdbc, "relations-free");
        long referenced = createUser(jdbc, "relations-referenced");
        for (long userId : List.of(free, referenced)) {
            jdbc.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?, 3)", userId);
            jdbc.update("INSERT INTO sys_user_oauth (user_id, source, uuid) VALUES (?, 'QQ', ?)",
                    userId, "relations-oauth-" + userId);
            jdbc.update("INSERT INTO blog_article_like (article_id, user_id) VALUES (?, ?)", articleId, userId);
            jdbc.update("INSERT INTO blog_rss_subscription (user_id, email) VALUES (?, ?)",
                    userId, "relations-" + userId + "@example.test");
            jdbc.update("""
                    INSERT INTO blog_friend_link_quota (user_id, submission_date, submission_count)
                    VALUES (?, CURRENT_DATE(), 1)
                    """, userId);
            jdbc.update("INSERT INTO blog_friend_link (source, applicant_id, link_name, url) VALUES ('APPLICATION', ?, ?, 'https://example.test')",
                    userId, "relations-link-" + userId);
            jdbc.update("INSERT INTO blog_page_view (user_id, article_id, site_code, page_path) VALUES (?, ?, 'blog', ?)",
                    userId, articleId, "/relations/user-" + userId);
            jdbc.update("""
                    INSERT INTO sys_operation_log (user_id, target_id, operation_type, operation_target, result)
                    VALUES (?, ?, 'create', 'relations-user-fixture', 1)
                    """, userId, userId);
        }
        jdbc.update("INSERT INTO blog_comment (article_id, user_id, content) VALUES (?, ?, '用户删除引用测试')",
                articleId, referenced);
        List<String> items = List.of(Long.toString(free),
                Long.toString(referenced));

        // 2. 尝试批量删除，确认只要还有一个内容引用，两人的数据都保留。
        BusinessException blocked = assertThrows(BusinessException.class,
                () -> database.transaction().executeWithoutResult(status -> service.adminDeleteBatch(items)));

        assertEquals("RESOURCE_IN_USE", blocked.getCode());
        assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM sys_user WHERE user_id IN (?, ?)", free, referenced));
        for (String table : USER_RELATIONS) {
            assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM " + table + " WHERE user_id IN (?, ?)", free, referenced),
                    table);
        }
        assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM blog_friend_link WHERE applicant_id IN (?, ?)", free, referenced));
        assertEquals(2, count(jdbc, """
                SELECT COUNT(*) FROM blog_page_view WHERE article_id = ? AND user_id IN (?, ?)
                """, articleId, free, referenced));
        assertEquals(2, count(jdbc, """
                SELECT COUNT(*) FROM sys_operation_log
                WHERE operation_target = 'relations-user-fixture' AND user_id IN (?, ?)
                """, free, referenced));

        // 3. 移除阻止删除的评论后重试，检查应删除的关联和应保留的历史记录。
        jdbc.update("DELETE FROM blog_comment WHERE article_id = ? AND user_id = ?", articleId, referenced);
        database.transaction().executeWithoutResult(status -> service.adminDeleteBatch(items));

        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM sys_user WHERE user_id IN (?, ?)", free, referenced));
        for (String table : USER_RELATIONS) {
            assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM " + table + " WHERE user_id IN (?, ?)", free, referenced),
                    table);
        }
        assertEquals(2, count(jdbc, """
                SELECT COUNT(*) FROM blog_friend_link WHERE applicant_id IS NULL AND link_name IN (?, ?)
                """, "relations-link-" + free, "relations-link-" + referenced));
        assertEquals(2, count(jdbc, """
                SELECT COUNT(*) FROM blog_page_view
                WHERE user_id IS NULL AND article_id = ? AND page_path IN (?, ?)
                """, articleId, "/relations/user-" + free, "/relations/user-" + referenced));
        assertEquals(2, count(jdbc, """
                SELECT COUNT(*) FROM sys_operation_log
                WHERE user_id IS NULL AND operation_target = 'relations-user-fixture' AND target_id IN (?, ?)
                """, free, referenced));
    }

    /** 整批禁用会移除最后一名管理员时，所有账号保持启用且不撤销会话。 */
    @Test
    void disablingLastAdminRollsBackWholeBatchBeforeRevokingSessions() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        SessionManager sessions = actor(1L);
        UserServiceImpl service = userService(database, sessions);
        long other = createUser(jdbc, "relations-admin-protection");
        List<String> items = List.of(
                Long.toString(other),
                "1");

        BusinessException blocked = assertThrows(BusinessException.class,
                () -> database.transaction().executeWithoutResult(
                        status -> service.adminSetStatusBatch(items, StatusConstant.DISABLED)));

        assertEquals(ErrorCodeConstant.LAST_ADMIN, blocked.getCode());
        assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM sys_user WHERE user_id IN (1, ?) AND status = 1", other));
        verify(sessions, never()).revokeAll(1L);
        verify(sessions, never()).revokeAll(other);
    }

    /** 清空最后一名管理员的角色时，数据库恢复原关联，当前会话仍有效。 */
    @Test
    void removingLastAdminRoleRollsBackAssignments() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        SessionManager sessions = actor(1L);
        UserServiceImpl service = userService(database, sessions);
        UserRolesDTO clearRoles = new UserRolesDTO(List.of());

        BusinessException blocked = assertThrows(BusinessException.class,
                () -> database.transaction().executeWithoutResult(
                        status -> service.adminAssignRoles(1L, clearRoles)));

        assertEquals(ErrorCodeConstant.LAST_ADMIN, blocked.getCode());
        verify(sessions, never()).revokeAll(1L);
    }

    /** 角色变更回滚时保留授权，提交后只清理发生变更的用户。 */
    @Test
    void evictsOnlyCommittedRoleChanges() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        UserServiceImpl service = userService(database, actor(1L));
        long id = createUser(database.jdbc(), "relations-grant");
        UserRolesDTO roles = new UserRolesDTO(List.of(3L));
        var cache = caches.getCache(CacheConstant.USER_AUTHZ);
        cache.put(id, List.of());
        cache.put(1L, List.of("admin"));

        database.transaction().executeWithoutResult(status -> {
            service.adminAssignRoles(id, roles);
            status.setRollbackOnly();
        });
        assertNotNull(cache.get(id));

        database.transaction().executeWithoutResult(status -> {
            service.adminAssignRoles(id, roles);
            assertNotNull(cache.get(id));
        });
        assertNull(cache.get(id));
        assertNotNull(cache.get(1L));
    }

    /** 使用真实账号和授权查询，以内存缓存和模拟会话隔离外部依赖。 */
    private UserServiceImpl userService(RelationsMySqlTestDatabase database, SessionManager sessions) {
        UserMapper users = database.sessions().getMapper(UserMapper.class);
        AuthorizationMapper grants = database.sessions().getMapper(AuthorizationMapper.class);
        UserAuthCache cache = new UserAuthCache(grants, caches, database.transaction().getTransactionManager());
        AuthorizationProvider authorization = new AuthorizationProvider(grants, cache);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        OAuthBindingMapper bindings = database.sessions().getMapper(OAuthBindingMapper.class);
        UserServiceImpl service = new UserServiceImpl(users, null, bindings, grants, authorization,
                cache, null, sessions, null, null, null, null, null, null,
                database.fileReferences(), beans.getBeanProvider(AdminGuard.class));
        beans.addBean("adminGuard", new AdminGuard(users, service, sessions, authorization));
        return service;
    }

    /** 第三方登录只按平台和原样保留的身份标识查找绑定。 */
    @Test
    void resolvesOnlyExactBoundIdentity() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        UserServiceImpl service = userService(database, actor(1L));
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            long id = createUser(database.jdbc(), "relations-oauth");
            database.jdbc().update("INSERT INTO sys_user_oauth (user_id, source, uuid) VALUES (?, 'QQ', 'CaseId')", id);
            assertEquals(id, service.resolveOAuth("QQ", "CaseId"));
            BusinessException unbound = assertThrows(BusinessException.class,
                    () -> service.resolveOAuth("QQ", "caseid"));
            assertEquals("OAUTH_NOT_BOUND", unbound.getCode());
            assertEquals(403, unbound.getStatus());
        });
    }

    /** 修改标签时由数据库维护时间。 */
    @Test
    void tagUpdateLeavesTimestampsToDatabase() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        SessionManager session = actor(1L);
        AuthorizationProvider authorization = new AuthorizationProvider(
                database.sessions().getMapper(AuthorizationMapper.class), mock(UserAuthCache.class));
        AdminGuard guard = new AdminGuard(database.sessions().getMapper(UserMapper.class),
                userService(database, session), session, authorization);
        TagServiceImpl tags = new TagServiceImpl(database.sessions().getMapper(TagMapper.class),
                guard);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO blog_tag (tag_name, slug, create_time, update_time)
                    VALUES ('待修改标签', 'tag-before', '2000-01-01', '2000-01-02')
                    """);
            long id = jdbc.queryForObject("SELECT tag_id FROM blog_tag WHERE slug = 'tag-before'", Long.class);
            BlogTag before = tags.detail(id);
            TagWriteDTO request = new TagWriteDTO();
            request.setTagName("修改后的标签");
            request.setSlug("tag-after");
            BlogTag saved = tags.update(id, request);
            assertEquals(request.getTagName(), saved.getTagName());
            assertEquals(request.getSlug(), saved.getSlug());
            assertEquals(before.getCreateTime(), saved.getCreateTime());
            assertTrue(saved.getUpdateTime().isAfter(before.getUpdateTime()));

        });
    }

    /** 文章保存持有标签锁时，删除标签等待提交并清理刚写入的关联。 */
    @Test
    void tagDeletionWaitsForArticleSaveAndRemovesTheNewRelation() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        UserMapper users = database.sessions().getMapper(UserMapper.class);
        TagMapper tagMapper = database.sessions().getMapper(TagMapper.class);
        JsonMapper json = JsonMapper.builder().build();
        long deleter = createUser(jdbc, "relations-tag-deleter");
        IUserService writerIdentity = mock(IUserService.class);
        when(writerIdentity.requireCurrent()).thenReturn(1L);
        IUserService deleterIdentity = mock(IUserService.class);
        when(deleterIdentity.requireCurrent()).thenReturn(deleter);
        AuthorizationProvider authorization = mock(AuthorizationProvider.class);
        when(authorization.requireScope(1L, "blog:article:create")).thenReturn("ALL");
        AdminGuard deleterGuard = new AdminGuard(users, deleterIdentity, actor(deleter), authorization);
        TagServiceImpl tags = new TagServiceImpl(tagMapper, deleterGuard);
        SessionManager writerSession = actor(1L);
        AdminGuard writerGuard = new AdminGuard(users, writerIdentity, writerSession, authorization);
        ArticleAttachmentResolver attachments = mock(ArticleAttachmentResolver.class);
        when(attachments.inspect(null, "标签并发测试", null)).thenReturn(new References(null, "<p>测试</p>", Set.of()));
        ArticleServiceImpl articles = new ArticleServiceImpl(database.sessions().getMapper(ArticleMapper.class), null,
                tags, null, null, writerGuard, null, null, writerIdentity, writerSession, authorization,
                attachments, null, database.fileReferences());

        jdbc.update("INSERT INTO blog_tag (tag_name, slug) VALUES ('关系并发测试', 'relations-concurrent-tag')");
        long tagId = jdbc.queryForObject("SELECT tag_id FROM blog_tag WHERE slug = 'relations-concurrent-tag'", Long.class);
        String item = Long.toString(tagId);
        ArticleWriteDTO request = new ArticleWriteDTO();
        request.setTitle("标签并发测试");
        request.setSlug("relations-concurrent-article");
        request.setMarkdownContent("标签并发测试");
        request.setTagIds(List.of(tagId));

        CompletableFuture<Long> savedArticle = new CompletableFuture<>();
        CompletableFuture<Long> deletingConnection = new CompletableFuture<>();
        CountDownLatch commitArticle = new CountDownLatch(1);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            // 1. 保存文章后暂停提交，让写入事务继续持有标签的共享锁。
            Future<?> saving = workers.submit(() -> database.transaction().executeWithoutResult(status -> {
                savedArticle.complete(articles.create(request).getArticleId());
                awaitCommit(commitArticle);
            }));
            Future<?> deleting;
            long articleId;
            try {
                articleId = savedArticle.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                // 2. 用另一个事务删除标签，确认 MySQL 已经报告标签行锁等待。
                deleting = workers.submit(() -> database.transaction().executeWithoutResult(status -> {
                    deletingConnection.complete(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
                    tags.deleteBatch(List.of(item));
                }));
                long connectionId = deletingConnection.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                awaitTagLock(jdbc, connectionId, deleting);
            } finally {
                commitArticle.countDown();
            }
            // 3. 放行文章提交后等两个事务结束，确认保留文章并清掉刚写入的关联。
            saving.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            deleting.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM blog_article WHERE article_id = ?", articleId));
            assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM blog_article_content WHERE article_id = ?", articleId));
            assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM blog_tag WHERE tag_id = ?", tagId));
            assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM blog_article_tag WHERE tag_id = ?", tagId));
        }
    }

    /** 等到 MySQL 报告删除事务正在等待标签行锁。 */
    private void awaitTagLock(JdbcTemplate jdbc, long connectionId, Future<?> deleting) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (System.nanoTime() < deadline) {
            if (count(jdbc, """
                    SELECT COUNT(*) FROM performance_schema.data_lock_waits w
                    JOIN performance_schema.threads t ON t.THREAD_ID = w.REQUESTING_THREAD_ID
                    JOIN performance_schema.data_locks l ON l.ENGINE_LOCK_ID = w.REQUESTING_ENGINE_LOCK_ID
                    WHERE t.PROCESSLIST_ID = ? AND l.OBJECT_SCHEMA = DATABASE() AND l.OBJECT_NAME = 'blog_tag'
                    """, connectionId) > 0) {
                return;
            }
            if (deleting.isDone()) {
                deleting.get();
                fail("删除标签未等待文章提交");
            }
            Thread.sleep(25);
        }
        fail("未观察到删除事务等待标签行锁");
    }

    /** 保存完成后等待测试放行提交，超时则结束事务。 */
    private void awaitCommit(CountDownLatch commitArticle) {
        try {
            assertTrue(commitArticle.await(2L * TIMEOUT_SECONDS, TimeUnit.SECONDS), "等待文章提交超时");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待文章提交被中断", interrupted);
        }
    }

    /** 插入独立的测试账号并返回id。 */
    private long createUser(JdbcTemplate jdbc, String username) {
        jdbc.update("INSERT INTO sys_user (username, nickname) VALUES (?, ?)", username, username);
        return jdbc.queryForObject("SELECT user_id FROM sys_user WHERE username = ?", Long.class, username);
    }

    /** 模拟已认证会话，数据库写入使用真正的 Mapper。 */
    private SessionManager actor(long userId) {
        SessionManager session = mock(SessionManager.class);
        when(session.currentUserId()).thenReturn(userId);
        return session;
    }

    /** 读取断言所需的记录数。 */
    private int count(JdbcTemplate jdbc, String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Integer.class, parameters);
    }

    /** 在隔离库核对批量锁顺序和实际删除数量，回滚后保留演示数据。 */
    @Test
    void locksAndDeletesLogAndViewBatches() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        OperationLogMapper logs = database.sessions().getMapper(OperationLogMapper.class);
        PageViewMapper views = database.sessions().getMapper(PageViewMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            List<Long> logIds = database.jdbc().queryForList(
                    "SELECT log_id FROM sys_operation_log ORDER BY log_id LIMIT 2", Long.class);
            List<Long> viewIds = database.jdbc().queryForList(
                    "SELECT view_id FROM blog_page_view ORDER BY view_id LIMIT 2", Long.class);
            assertEquals(logIds, logs.lockIds(logIds.reversed()));
            assertEquals(viewIds, views.lockIds(viewIds.reversed()));
            assertEquals(2, logs.deleteLocked(logIds));
            assertEquals(2, views.deleteLocked(viewIds));
            assertTrue(logs.lockIds(logIds).isEmpty());
            assertTrue(views.lockIds(viewIds).isEmpty());
        });
    }
}
