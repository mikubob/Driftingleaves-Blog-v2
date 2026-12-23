package com.xuan.service.impl;

import com.xuan.constant.ContentConstant;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.entity.BlogArticleContent;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.ArticleLikeMapper;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.service.EmailService;
import com.xuan.service.IArticleLikeService;
import com.xuan.service.ICommentService;
import com.xuan.service.IPageViewService;
import com.xuan.service.IUserService;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.SessionUtils;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.LocalCacheScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 文章删除服务测试类 - 验证文章服务实现类在状态流转与删除链路中的核心业务逻辑与边界场景
 * 覆盖草稿保存、上下架缓存发布、回收站移入与恢复、权限范围校验、关联清理顺序、Mapper 解析及数据库事务回滚等场景
 */
class ArticleDeletionTest {

    private static final long ACTOR = 12L;
    private static final long FIRST = 41L;
    private static final long SECOND = 72L;
    private static final LocalDateTime RECYCLED_AT = LocalDateTime.of(2026, 1, 2, 0, 0);

    private final ArticleMapper articleMapper = mock(ArticleMapper.class);
    private final ICommentService commentService = mock(ICommentService.class);
    private final UserMapper userMapper = mock(UserMapper.class);
    private final IUserService userService = mock(IUserService.class);
    private final SessionUtils sessionUtils = mock(SessionUtils.class);
    private final AuthorizationProvider authorizationProvider = mock(AuthorizationProvider.class);
    private final IArticleLikeService likes = mock(IArticleLikeService.class);
    private final IPageViewService views = mock(IPageViewService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final FileUrlUtils attachments = mock(FileUrlUtils.class);
    private final ArticleServiceImpl service = new ArticleServiceImpl(articleMapper, commentService,
            events, mock(EmailService.class), new AdminGuard(userService, sessionUtils, authorizationProvider),
            likes, views, userService, sessionUtils, authorizationProvider,
            null, attachments);

    /**
     * 每个测试用例执行前初始化具备文章操作权限的默认操作者
     */
    @BeforeEach
    void prepareActor() {
        allowActor(ACTOR);
    }

    /**
     * 为指定测试账号配置后台访问及文章查询、删除、永久删除、恢复权限
     *
     * @param actor 操作者用户 ID
     */
    private void allowActor(long actor) {
        when(sessionUtils.currentUserId()).thenReturn(actor);
        when(userService.requireCurrent()).thenReturn(actor);
        when(authorizationProvider.requireScope(actor, "admin:access")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:query")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:delete")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:purge")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:restore")).thenReturn("ALL");
    }

    /**
     * 验证编辑并保存草稿文章时仅更新正文内容，不触发公开缓存刷新事件
     */
    @Test
    void editingDraftKeepsPublicCaches() {
        // 1. 准备草稿文章与更新权限、附件检查替身
        article(FIRST, null);
        when(authorizationProvider.requireScope(ACTOR, "blog:article:update")).thenReturn("ALL");
        ArticleWriteDTO request = new ArticleWriteDTO();
        request.setMarkdownContent("新正文");
        when(attachments.inspect(FIRST, "新正文", null))
                .thenReturn(new FileUrlUtils.References(null, "<p>新正文</p>", Set.of()));

        // 2. 执行更新草稿操作
        service.update(FIRST, request);

        // 3. 验证仅保存正文且未发布公开缓存刷新事件
        verify(articleMapper).saveContent(FIRST, "新正文", "<p>新正文</p>");
        verifyNoInteractions(events);
    }

    /**
     * 验证批量下架文章时仅公开文章会触发公开缓存刷新，私密文章不发布事件
     *
     * @param visibility 文章可见性（1-公开，2-私密）
     */
    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void offlineEvictsOnlyPublicArticles(int visibility) {
        // 1. 准备已发布文章并设置不同可见性
        ArticleRow row = article(FIRST, null);
        row.setStatus(ContentConstant.ARTICLE_PUBLISHED);
        row.setVisibility(visibility);
        when(authorizationProvider.requireScope(ACTOR, "blog:article:publish")).thenReturn("ALL");

        // 2. 执行批量下架操作
        service.changeStatusBatch(List.of(item(FIRST)), ContentConstant.ARTICLE_OFFLINE);

        // 3. 验证仅公开文章下架时发布公开刷新事件
        if (visibility == ContentConstant.ARTICLE_PUBLIC) {
            verify(events).publishEvent(new ArticleViewService.Publication());
        } else {
            verifyNoInteractions(events);
        }
    }

    /**
     * 验证文章移入回收站时仅软删除主记录，保留正文、评论与附件关联关系
     */
    @Test
    void recycleKeepsArticleRelations() {
        ArticleRow row = article(FIRST, null);
        service.recycleBatch(List.of(item(FIRST)));

        verify(articleMapper).recycle(eq(List.of(FIRST)), eq(null), any(LocalDateTime.class));
        verify(articleMapper, never()).deleteContent(List.of(FIRST));
        verify(articleMapper, never()).clearFiles(FIRST);
        verify(articleMapper, never()).deleteScoped(List.of(FIRST), null);
        verifyNoInteractions(commentService);
    }

    /**
     * 验证从回收站恢复文章时状态重置为下架，并保留原首次发布时间
     */
    @Test
    void restoreReturnsArticleToUnpublishedState() {
        // 1. 准备回收站中曾发布的文章记录
        LocalDateTime firstPublished = RECYCLED_AT.minusDays(1);
        ArticleRow row = article(FIRST, RECYCLED_AT);
        row.setStatus(1);
        row.setPublishTime(firstPublished);

        // 2. 执行批量恢复操作
        service.restoreBatch(List.of(item(FIRST)));

        // 3. 验证恢复为下架状态、保留原发布时间且不触发物理删除
        verify(articleMapper, never()).tags(FIRST);

        assertEquals(firstPublished, row.getPublishTime());
        verify(articleMapper).restore(List.of(FIRST), null, 2);
        verify(articleMapper, never()).deleteScoped(List.of(FIRST), null);
    }

    /**
     * 验证删除或永久删除任一权限范围为 SELF 时，最终物理删除必须附加作者限定条件
     *
     * @param permission 限定为 SELF 的权限编码
     */
    @ParameterizedTest
    @ValueSource(strings = {"blog:article:delete", "blog:article:purge"})
    void purgeRestrictsAuthorWhenEitherPermissionIsSelf(String permission) {
        // 1. 准备回收站文章并将指定权限收窄为 SELF
        ArticleRow row = article(FIRST, RECYCLED_AT);
        when(authorizationProvider.requireScope(ACTOR, permission)).thenReturn("SELF");
        when(articleMapper.deleteScoped(List.of(FIRST), ACTOR)).thenReturn(1);

        // 2. 执行批量永久删除
        service.purgeBatch(List.of(item(FIRST)));

        // 3. 验证删除调用限定为当前作者而非全局删除
        verify(articleMapper).deleteScoped(List.of(FIRST), ACTOR);
        verify(articleMapper, never()).deleteScoped(List.of(FIRST), null);
    }

    /**
     * 验证删除权限为 SELF 时，尝试永久删除其他作者的文章直接拒绝且不清理任何关联数据
     */
    @Test
    void purgeRejectsOtherAuthorsForSelfScope() {
        // 1. 准备归属其他作者的回收站文章并配置 SELF 权限
        ArticleRow row = article(FIRST, RECYCLED_AT);
        row.setAuthorId(ACTOR + 1);
        String target = item(FIRST);
        when(authorizationProvider.requireScope(ACTOR, "blog:article:delete")).thenReturn("SELF");

        // 2. 执行永久删除并验证抛出 NOT_FOUND 异常
        BusinessException error = assertThrows(BusinessException.class, () -> service.purgeBatch(List.of(target)));

        // 3. 验证评论与正文均未被触碰
        assertEquals("NOT_FOUND", error.getCode());
        verifyNoInteractions(commentService);
        verify(articleMapper, never()).deleteContent(List.of(FIRST));
    }

    /**
     * 验证批量永久删除前会校验全部目标，混入未移入回收站的普通文章时拒绝整批且不做任何清理
     */
    @Test
    void purgeRejectsBatchContainingAnArticleOutsideTrash() {
        // 1. 构造包含回收站文章与正常文章的混合批次
        ArticleRow first = article(FIRST, RECYCLED_AT);
        ArticleRow second = article(SECOND, null);
        when(articleMapper.loadBatch(List.of(FIRST, SECOND))).thenReturn(List.of(first, second));
        List<String> items = List.of(item(SECOND), item(FIRST));

        // 2. 执行批量永久删除并验证状态冲突异常
        BusinessException error = assertThrows(BusinessException.class, () -> service.purgeBatch(items));

        // 3. 验证整批均未执行正文删除、主表删除或评论清理
        assertEquals("STATE_CONFLICT", error.getCode());
        verify(articleMapper, never()).deleteContent(List.of(FIRST));
        verify(articleMapper, never()).deleteScoped(List.of(FIRST), null);
        verifyNoInteractions(commentService);
    }

    /**
     * 验证永久删除文章时严格按顺序先清理评论、正文、标签、点赞并置空浏览记录关联，最后删除文章主记录
     */
    @Test
    void purgeClearsRelationsBeforeDeletingArticle() {
        // 1. 准备回收站文章并执行永久删除
        article(FIRST, RECYCLED_AT);
        when(articleMapper.deleteScoped(List.of(FIRST), null)).thenReturn(1);
        service.purgeBatch(List.of(item(FIRST)));

        // 2. 按顺序校验各关联表的清理与主记录删除调用次序
        InOrder writes = inOrder(articleMapper, commentService, likes, views);
        writes.verify(articleMapper).loadComments(List.of(FIRST));
        writes.verify(commentService).deleteArticleComments(List.of());
        writes.verify(articleMapper).deleteContent(List.of(FIRST));
        writes.verify(articleMapper).clearTags(List.of(FIRST));
        writes.verify(likes).deleteByArticle(List.of(FIRST));
        writes.verify(views).clearArticle(List.of(FIRST));
        writes.verify(articleMapper).deleteScoped(List.of(FIRST), null);
    }

    /**
     * 验证全部业务 Mapper XML 能正常解析，确保共享 SQL 片段（含跨 Mapper 引用）与关键写语句有效
     */
    @Test
    void mapperXmlLoads() throws IOException {
        Configuration configuration = mapperConfiguration();
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.ArticleMapper.deleteContent"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.UserMapper.clearAuditUser"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.StatisticsMapper.overview"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.StatisticsMapper.pageViewCount"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.MobileReviewMapper.pendingCommentPage"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.MobileReviewMapper.pendingMessagePage"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.CommentMapper.adminPage"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.MessageMapper.adminPage"));
    }

    /**
     * 验证在隔离 MySQL 环境下批量永久删除中途失败时整批事务完整回滚，恢复后重试可彻底清理关联并保留文件与浏览历史
     */
    @Test
    void purgeRollsBackBothArticlesWhenSecondCleanupFails() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        SqlSessionTemplate sessions = database.sessions();
        ArticleMapper actualArticleMapper = sessions.getMapper(ArticleMapper.class);
        ArticleMapper failingArticleMapper = mock(ArticleMapper.class, delegatesTo(actualArticleMapper));
        UserMapper actualUserMapper = sessions.getMapper(UserMapper.class);
        JsonMapper json = JsonMapper.builder().build();
        allowActor(1L);
        AdminGuard guard = new AdminGuard(userService, sessionUtils, authorizationProvider);
        CommentServiceImpl comments = new CommentServiceImpl(sessions.getMapper(CommentMapper.class),
                null, actualArticleMapper, null, userService, sessionUtils,
                authorizationProvider, guard, json, null, null, null, database.fileUrls(), events);
        ArticleLikeServiceImpl articleLikes = new ArticleLikeServiceImpl(sessions.getMapper(ArticleLikeMapper.class),
                actualArticleMapper, userService, sessionUtils, authorizationProvider, events);
        PageViewServiceImpl pageViews = new PageViewServiceImpl(sessions.getMapper(PageViewMapper.class), guard);
        ArticleServiceImpl tested = new ArticleServiceImpl(failingArticleMapper, comments,
                mock(ApplicationEventPublisher.class), null, guard, articleLikes, pageViews, userService, sessionUtils, authorizationProvider,
                null, database.fileUrls());

        List<Long> articleIds = jdbc.queryForList("""
                SELECT article_id FROM blog_article
                WHERE slug IN ('v2-demo-article-23', 'v2-demo-article-24')
                ORDER BY article_id
                """, Long.class);
        assertEquals(2, articleIds.size());
        long first = articleIds.getFirst();
        long second = articleIds.getLast();
        TransactionTemplate transaction = database.transaction();
        transaction.executeWithoutResult(status -> {
            ArticleRow publicArticle = actualArticleMapper.publicArticleForTracking(
                    "v2-demo-article-01", LocalDateTime.of(2099, 1, 1, 0, 0));
            assertNotNull(publicArticle);
            assertEquals("v2-demo-article-01", publicArticle.getSlug());
        });

        // 1. 准备回收站文章和评论、点赞、文件及浏览明细，覆盖不同的清理方式。
        transaction.executeWithoutResult(status -> {
            jdbc.update("UPDATE blog_article SET deleted_at = NOW(3) WHERE article_id IN (?, ?)", first, second);
            jdbc.update("INSERT INTO blog_comment (article_id, user_id, content, status) VALUES (?, 1, 'root', 1)", first);
            jdbc.update("""
                    INSERT INTO blog_comment (article_id, user_id, parent_id, root_id, content, status)
                    SELECT article_id, 1, comment_id, comment_id, 'reply', 1
                    FROM blog_comment WHERE article_id = ? AND content = 'root'
                    """, first);
            jdbc.update("INSERT INTO blog_article_like (article_id, user_id) VALUES (?, 1)", first);
            jdbc.update("""
                    INSERT INTO blog_file (uploader_id, original_name, object_key, mime_type, size_bytes)
                    VALUES (1, 'fixture.png', 'relations-test/fixture.png', 'image/png', 1)
                    """);
            jdbc.update("""
                    INSERT INTO blog_file_reference (source_type, source_key, file_id)
                    SELECT 'ARTICLE', ?, file_id FROM blog_file WHERE object_key = 'relations-test/fixture.png'
                    """, first);
            jdbc.update("""
                    INSERT INTO blog_page_view (article_id, site_code, page_path)
                    VALUES (?, 'blog', '/articles/test-purge')
                    """, first);
        });
        List<String> items = transaction.execute(status -> List.of(
                Long.toString(first),
                Long.toString(second)));
        // 2. 在最终删除文章时故意报错，检查第一篇及其关联也已回滚。
        doThrow(new IllegalStateException("停止整批文章删除")).when(failingArticleMapper).deleteScoped(List.of(first, second), null);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> transaction.executeWithoutResult(status -> tested.purgeBatch(items)));

        assertEquals("停止整批文章删除", failure.getMessage());

        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_article WHERE article_id IN (?, ?) AND deleted_at IS NOT NULL",
                Integer.class, first, second));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_article_content WHERE article_id IN (?, ?)", Integer.class, first, second));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_comment WHERE article_id = ?", Integer.class, first));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_article_like WHERE article_id = ? AND user_id = 1", Integer.class, first));
        assertEquals(first, jdbc.queryForObject(
                "SELECT article_id FROM blog_page_view WHERE page_path = '/articles/test-purge'", Long.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_file_reference WHERE source_type = 'ARTICLE' AND source_key = CAST(? AS CHAR)", Integer.class, first));

        // 3. 恢复真实写入后重试，确认文章关联已清理，文件和浏览明细仍保留。
        doAnswer(invocation -> actualArticleMapper.deleteScoped(List.of(first, second), null))
                .when(failingArticleMapper).deleteScoped(List.of(first, second), null);
        transaction.executeWithoutResult(status -> tested.purgeBatch(items));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_article WHERE article_id IN (?, ?)", Integer.class, first, second));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_article_content WHERE article_id IN (?, ?)", Integer.class, first, second));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_comment WHERE article_id = ?", Integer.class, first));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_article_tag WHERE article_id IN (?, ?)", Integer.class, first, second));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_article_like WHERE article_id = ?", Integer.class, first));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_file_reference WHERE source_type = 'ARTICLE' AND source_key = CAST(? AS CHAR)", Integer.class, first));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_file WHERE object_key = 'relations-test/fixture.png'", Integer.class));
        assertNull(jdbc.queryForObject(
                "SELECT article_id FROM blog_page_view WHERE page_path = '/articles/test-purge'", Long.class));
    }

    /**
     * 加载类路径下全部运行时 Mapper XML 到 MyBatis 配置对象
     *
     * @return 解析完成的 MyBatis Configuration 实例
     */
    private Configuration mapperConfiguration() throws IOException {
        Configuration configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setLocalCacheScope(LocalCacheScope.STATEMENT);
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*Mapper.xml");
        for (Resource resource : resources) {
            try (InputStream input = resource.getInputStream()) {
                new XMLMapperBuilder(input, configuration, resource.getDescription(),
                        configuration.getSqlFragments()).parse();
            }
        }
        return configuration;
    }

    /**
     * 构造文章主记录测试数据并配置对应的查询与正文替身
     *
     * @param id 文章 ID
     * @param deletedAt 软删除时间（为空表示未进入回收站）
     * @return 构造好的文章行对象
     */
    private ArticleRow article(long id, LocalDateTime deletedAt) {
        ArticleRow row = new ArticleRow();
        row.setArticleId(id);
        row.setAuthorId(ACTOR);
        row.setStatus(0);
        row.setDeletedAt(deletedAt);
        when(articleMapper.loadBatch(List.of(id))).thenReturn(List.of(row));
        when(articleMapper.scoped(id, null)).thenReturn(row);
        when(articleMapper.content(id)).thenReturn(BlogArticleContent.builder().markdownContent("测试正文").build());
        return row;
    }

    /**
     * 将文章主键转换为批量接口使用的字符串 ID
     *
     * @param id 文章 ID
     * @return 字符串形式的文章 ID
     */
    private String item(long id) {
        return Long.toString(id);
    }
}
