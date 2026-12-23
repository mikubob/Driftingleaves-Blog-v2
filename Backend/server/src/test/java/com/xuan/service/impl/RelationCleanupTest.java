package com.xuan.service.impl;

import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.dto.UserRolesDTO;
import com.xuan.entity.BlogTag;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.OAuthBindingMapper;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.TagMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.service.IUserService;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.FileUrlUtils.References;
import com.xuan.utils.SessionUtils;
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

/**
 * 关联数据清理与并发锁服务测试类 - 验证用户、标签、文章及日志服务实现类的关联清理与并发控制业务逻辑与边界场景
 * 覆盖用户批量删除引用拦截与历史保留、最后管理员保护回滚、角色缓存事务提交后失效、OAuth 精确匹配及标签行锁等待等场景
 */
class RelationCleanupTest {

    private static final List<String> USER_RELATIONS = List.of("sys_user_role", "sys_user_oauth", "blog_article_like",
            "blog_rss_subscription", "blog_friend_link_quota");
    private static final int TIMEOUT_SECONDS = 10;
    private final ConcurrentMapCacheManager caches = new ConcurrentMapCacheManager();

    /**
     * 验证批量删除用户前先检查全部目标是否存在内容引用，存在引用时整批保留；解除引用后清理从属关联并置空历史外键
     */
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

    /**
     * 验证批量禁用用户若会导致失去最后一名管理员，整批事务回滚保持原启用状态且不撤销任何会话
     */
    @Test
    void disablingLastAdminRollsBackWholeBatchBeforeRevokingSessions() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        SessionUtils sessions = actor(1L);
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

    /**
     * 验证清空最后一名管理员的角色分配时返回 LAST_ADMIN 冲突、回滚角色关联且保留当前会话
     */
    @Test
    void removingLastAdminRoleRollsBackAssignments() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        SessionUtils sessions = actor(1L);
        UserServiceImpl service = userService(database, sessions);
        UserRolesDTO clearRoles = new UserRolesDTO();
        clearRoles.setRoleIds(List.of());

        BusinessException blocked = assertThrows(BusinessException.class,
                () -> database.transaction().executeWithoutResult(
                        status -> service.adminAssignRoles(1L, clearRoles)));

        assertEquals(ErrorCodeConstant.LAST_ADMIN, blocked.getCode());
        verify(sessions, never()).revokeAll(1L);
    }

    /**
     * 验证角色分配在事务回滚时保留权限缓存，仅在事务真正提交后驱逐被修改用户的缓存而不影响其他用户
     */
    @Test
    void evictsOnlyCommittedRoleChanges() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        UserServiceImpl service = userService(database, actor(1L));
        long id = createUser(database.jdbc(), "relations-grant");
        UserRolesDTO roles = new UserRolesDTO();
        roles.setRoleIds(List.of(3L));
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

    /**
     * 基于隔离测试库与本地内存缓存构造真实用户服务实现，仅使用替身隔离会话管理
     *
     * @param database 隔离 MySQL 测试数据库实例
     * @param sessions 会话工具替身
     * @return 用户服务实现对象
     */
    private UserServiceImpl userService(RelationsMySqlTestDatabase database, SessionUtils sessions) {
        UserMapper users = database.sessions().getMapper(UserMapper.class);
        AuthorizationMapper grants = database.sessions().getMapper(AuthorizationMapper.class);
        AuthorizationService cache = new AuthorizationService(grants, caches);
        AuthorizationProvider authorization = new AuthorizationProvider(grants, cache);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        OAuthBindingMapper bindings = database.sessions().getMapper(OAuthBindingMapper.class);
        UserServiceImpl service = new UserServiceImpl(users, null, bindings, grants, authorization,
                cache, null, sessions, null, null, null, null, null, null,
                database.fileUrls(), beans.getBeanProvider(AdminGuard.class));
        beans.addBean("adminGuard", new AdminGuard(service, sessions, authorization));
        return service;
    }

    /**
     * 验证三方账号绑定查询按平台与区分大小写的原始标识精确匹配，大小写不符时返回 403 未绑定异常
     */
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

    /**
     * 验证更新标签时保留原创建时间，并由数据库自动推进更新时间
     */
    @Test
    void tagUpdateLeavesTimestampsToDatabase() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        SessionUtils session = actor(1L);
        AuthorizationProvider authorization = new AuthorizationProvider(
                database.sessions().getMapper(AuthorizationMapper.class), mock(AuthorizationService.class));
        AdminGuard guard = new AdminGuard(userService(database, session), session, authorization);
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

    /**
     * 验证文章创建事务持有标签行锁期间，并发删除该标签会阻塞等待提交，提交后保留文章并彻底清除新建的文章标签关联
     */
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
        AdminGuard deleterGuard = new AdminGuard(deleterIdentity, actor(deleter), authorization);
        TagServiceImpl tags = new TagServiceImpl(tagMapper, deleterGuard);
        SessionUtils writerSession = actor(1L);
        AdminGuard writerGuard = new AdminGuard(writerIdentity, writerSession, authorization);
        FileUrlUtils attachments = mock(FileUrlUtils.class);
        when(attachments.inspect(null, "标签并发测试", null)).thenReturn(new References(null, "<p>测试</p>", Set.of()));
        ArticleServiceImpl articles = new ArticleServiceImpl(database.sessions().getMapper(ArticleMapper.class), null,
                null, null, writerGuard, null, null, writerIdentity, writerSession, authorization,
                null, attachments);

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

    /**
     * 轮询性能视图直至观察到删除连接正在等待 blog_tag 表行锁，提前完成或超时则判定断言失败
     *
     * @param jdbc 数据库查询模板
     * @param connectionId 删除标签事务对应的 MySQL 连接 ID
     * @param deleting 删除标签异步任务句柄
     */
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

    /**
     * 在文章保存完成后阻塞等待主测试线程放行提交信号，超时或中断则中止事务
     *
     * @param commitArticle 控制文章事务提交时机的门闩
     */
    private void awaitCommit(CountDownLatch commitArticle) {
        try {
            assertTrue(commitArticle.await(2L * TIMEOUT_SECONDS, TimeUnit.SECONDS), "等待文章提交超时");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待文章提交被中断", interrupted);
        }
    }

    /**
     * 向测试库插入独立测试账号并返回其用户 ID
     *
     * @param jdbc 数据库操作模板
     * @param username 用户名（同时用作昵称）
     * @return 新插入账号的用户 ID
     */
    private long createUser(JdbcTemplate jdbc, String username) {
        jdbc.update("INSERT INTO sys_user (username, nickname) VALUES (?, ?)", username, username);
        return jdbc.queryForObject("SELECT user_id FROM sys_user WHERE username = ?", Long.class, username);
    }

    /**
     * 构造返回指定当前用户 ID 的已认证会话工具替身
     *
     * @param userId 模拟登录的用户 ID
     * @return 会话工具替身对象
     */
    private SessionUtils actor(long userId) {
        SessionUtils session = mock(SessionUtils.class);
        when(session.currentUserId()).thenReturn(userId);
        return session;
    }

    /**
     * 执行计数 SQL 查询并返回整数结果
     *
     * @param jdbc 数据库操作模板
     * @param sql 计数查询 SQL
     * @param parameters SQL 绑定参数
     * @return 查询得到的记录条数
     */
    private int count(JdbcTemplate jdbc, String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Integer.class, parameters);
    }

    /**
     * 验证在隔离 MySQL 事务中批量删除操作日志与浏览记录返回准确影响行数，回滚后保持演示数据完整
     */
    @Test
    void deletesLogAndViewBatches() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        OperationLogMapper logs = database.sessions().getMapper(OperationLogMapper.class);
        PageViewMapper views = database.sessions().getMapper(PageViewMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            List<Long> logIds = database.jdbc().queryForList(
                    "SELECT log_id FROM sys_operation_log ORDER BY log_id LIMIT 2", Long.class);
            List<Long> viewIds = database.jdbc().queryForList(
                    "SELECT view_id FROM blog_page_view ORDER BY view_id LIMIT 2", Long.class);
            assertEquals(2, logs.deleteByIds(logIds));
            assertEquals(2, views.deleteByIds(viewIds));
            assertTrue(logs.selectByIds(logIds).isEmpty());
            assertTrue(views.selectByIds(viewIds).isEmpty());
        });
    }
}
