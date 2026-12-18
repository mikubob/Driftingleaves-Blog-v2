package com.xuan.service.impl;

import com.xuan.dto.BatchItemDTO;
import com.xuan.entity.BlogArticleContent;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleLikeMapper;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.TagMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ArticleRow;
import com.xuan.policy.ArticleAttachmentPolicy;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IArticleLikeService;
import com.xuan.service.ICommentService;
import com.xuan.service.IPageViewService;
import com.xuan.service.ITagService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.LocalCacheScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证回收、恢复和永久删除的权限范围与事务回滚。 */
class ArticleDeletionTest {

    private static final long ACTOR = 12L;
    private static final long FIRST = 41L;
    private static final long SECOND = 72L;
    private static final LocalDateTime RECYCLED_AT = LocalDateTime.of(2026, 1, 2, 0, 0);

    private final ArticleMapper articleMapper = mock(ArticleMapper.class);
    private final ICommentService commentService = mock(ICommentService.class);
    private final ITagService tagService = mock(ITagService.class);
    private final UserMapper userMapper = mock(UserMapper.class);
    private final IUserService userService = mock(IUserService.class);
    private final SessionManager sessionManager = mock(SessionManager.class);
    private final AuthorizationProvider authorizationProvider = mock(AuthorizationProvider.class);
    private final IArticleLikeService likes = mock(IArticleLikeService.class);
    private final IPageViewService views = mock(IPageViewService.class);
    private final ArticleServiceImpl service = new ArticleServiceImpl(articleMapper, commentService, tagService,
            null, null, new AdminGuard(userMapper, userService, sessionManager, authorizationProvider),
            likes, views, userService, sessionManager, authorizationProvider,
            mock(ArticleAttachmentPolicy.class), null, JsonMapper.builder().build(), mock(FileReferences.class), mock(FileMapper.class));

    /** 准备有文章删除权限的操作者。 */
    @BeforeEach
    void prepareActor() {
        allowActor(ACTOR);
    }

    /** 给测试账号配置文章查询和删除权限。 */
    private void allowActor(long actor) {
        when(sessionManager.currentUserId()).thenReturn(actor);
        when(userService.requireCurrent()).thenReturn(actor);
        when(authorizationProvider.requireScope(actor, "admin:access")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:query")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:delete")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:purge")).thenReturn("ALL");
        when(authorizationProvider.requireScope(actor, "blog:article:restore")).thenReturn("ALL");
    }

    /** 文章移入回收站时保留正文、评论和附件关联。 */
    @Test
    void recycleKeepsArticleRelations() {
        ArticleRow row = article(FIRST, null);
        service.recycleBatch(List.of(item(FIRST)));

        assertNotNull(row.getDeletedAt());
        verify(articleMapper).recycle(row, null);
        verify(articleMapper, never()).deleteContent(FIRST);
        verify(articleMapper, never()).clearFiles(FIRST);
        verify(articleMapper, never()).deleteScoped(FIRST, null);
        verifyNoInteractions(commentService);
    }

    /** 恢复文章时转为下架，保留首次发布时间。 */
    @Test
    void restoreReturnsArticleToUnpublishedState() {
        LocalDateTime firstPublished = RECYCLED_AT.minusDays(1);
        ArticleRow row = article(FIRST, RECYCLED_AT);
        row.setStatus(1);
        row.setPublishTime(firstPublished);

        service.restoreBatch(List.of(item(FIRST)));

        assertEquals(2, row.getStatus());
        assertEquals(firstPublished, row.getPublishTime());
        assertNull(row.getDeletedAt());
        verify(articleMapper).restore(row, null);
        verify(articleMapper, never()).deleteScoped(FIRST, null);
    }

    /** 删除和永久删除任一权限仅限本人时，锁定和最终删除都必须限定作者。 */
    @ParameterizedTest
    @ValueSource(strings = {"blog:article:delete", "blog:article:purge"})
    void purgeRestrictsAuthorWhenEitherPermissionIsSelf(String permission) {
        ArticleRow row = article(FIRST, RECYCLED_AT);
        when(authorizationProvider.requireScope(ACTOR, permission)).thenReturn("SELF");
        when(articleMapper.scoped(FIRST, ACTOR, true)).thenReturn(row);
        when(articleMapper.scoped(FIRST, ACTOR, false)).thenReturn(row);
        when(articleMapper.deleteScoped(FIRST, ACTOR)).thenReturn(1);

        service.purgeBatch(List.of(item(FIRST)));

        verify(articleMapper).scoped(FIRST, ACTOR, true);
        verify(articleMapper).deleteScoped(FIRST, ACTOR);
        verify(articleMapper, never()).deleteScoped(FIRST, null);
    }

    /** 等待文章锁期间权限缩小，锁后必须按新范围重查，不能继续清理其他作者的数据。 */
    @Test
    void purgeRechecksAuthorAfterWaitingForArticleLock() {
        ArticleRow row = article(FIRST, RECYCLED_AT);
        row.setAuthorId(ACTOR + 1);
        BatchItemDTO target = item(FIRST);
        when(articleMapper.scoped(FIRST, null, true)).thenAnswer(invocation -> {
            when(authorizationProvider.requireScope(ACTOR, "blog:article:delete")).thenReturn("SELF");
            return row;
        });

        BusinessException error = assertThrows(BusinessException.class, () -> service.purgeBatch(List.of(target)));

        assertEquals("NOT_FOUND", error.getCode());
        verify(articleMapper).scoped(FIRST, ACTOR, false);
        verify(articleMapper, never()).lockComments(FIRST);
        verify(articleMapper, never()).deleteContent(FIRST);
    }

    /** 永久删除前先检查整批，普通文章混入时不清理任何一篇。 */
    @Test
    void purgeRejectsBatchContainingAnArticleOutsideTrash() {
        article(FIRST, RECYCLED_AT);
        article(SECOND, null);
        List<BatchItemDTO> items = List.of(item(SECOND), item(FIRST));

        BusinessException error = assertThrows(BusinessException.class, () -> service.purgeBatch(items));

        assertEquals("STATE_CONFLICT", error.getCode());
        verify(articleMapper, never()).deleteContent(FIRST);
        verify(articleMapper, never()).deleteScoped(FIRST, null);
        verifyNoInteractions(commentService);
    }

    /** 永久删除文章时，先清理关联并保留浏览历史，再删除文章。 */
    @Test
    void purgeClearsRelationsBeforeDeletingArticle() {
        article(FIRST, RECYCLED_AT);
        when(articleMapper.deleteScoped(FIRST, null)).thenReturn(1);
        service.purgeBatch(List.of(item(FIRST)));

        InOrder writes = inOrder(articleMapper, commentService, likes, views);
        writes.verify(articleMapper).lockComments(FIRST);
        writes.verify(commentService).deleteLockedArticleComments(FIRST, List.of());
        writes.verify(articleMapper).deleteContent(FIRST);
        writes.verify(articleMapper).clearTags(FIRST);
        writes.verify(likes).deleteByArticle(FIRST);
        writes.verify(articleMapper).clearFiles(FIRST);
        writes.verify(views).clearArticle(FIRST);
        writes.verify(articleMapper).deleteScoped(FIRST, null);
    }

    /** 加载业务 Mapper，检查共享 SQL 片段（含跨 Mapper 引用）和写语句可以解析。 */
    @Test
    void mapperXmlLoads() throws IOException {
        Configuration configuration = mapperConfiguration();
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.ArticleMapper.deleteContent"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.UserMapper.clearAuditUser"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.StatisticsMapper.overview"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.MobileStatisticsMapper.pageViewCount"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.MobileReviewMapper.pendingCommentPage"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.MobileReviewMapper.pendingMessagePage"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.CommentMapper.adminPage"));
        assertNotNull(configuration.getMappedStatement("com.xuan.mapper.MessageMapper.adminPage"));
    }

    /** 使用隔离 MySQL 验证后半批清理失败时，前半批也会回滚。 */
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
        AdminGuard guard = new AdminGuard(actualUserMapper, userService, sessionManager, authorizationProvider);
        TagServiceImpl tags = new TagServiceImpl(sessions.getMapper(TagMapper.class), guard, json);
        CommentServiceImpl comments = new CommentServiceImpl(sessions.getMapper(CommentMapper.class),
                null, actualArticleMapper, null, actualUserMapper, userService, sessionManager,
                authorizationProvider, guard, json, null, null, null, database.fileReferences());
        ArticleLikeServiceImpl articleLikes = new ArticleLikeServiceImpl(sessions.getMapper(ArticleLikeMapper.class),
                actualArticleMapper, actualUserMapper, userService, sessionManager, authorizationProvider);
        PageViewServiceImpl pageViews = new PageViewServiceImpl(sessions.getMapper(PageViewMapper.class), guard);
        ArticleServiceImpl tested = new ArticleServiceImpl(failingArticleMapper, comments, tags,
                null, null, guard, articleLikes, pageViews, userService, sessionManager, authorizationProvider,
                mock(ArticleAttachmentPolicy.class), null, json, database.fileReferences(), sessions.getMapper(FileMapper.class));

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
            assertEquals(1L, actualUserMapper.lockSharedById(1L));
            ArticleRow publicArticle = actualArticleMapper.lockPublicArticleForTracking(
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
        List<BatchItemDTO> items = transaction.execute(status -> List.of(
                new BatchItemDTO(Long.toString(first), tested.detail(first).getRevision()),
                new BatchItemDTO(Long.toString(second), tested.detail(second).getRevision())));
        // 2. 在第二篇清理文件引用时故意报错，检查第一篇及其关联也已回滚。
        doThrow(new IllegalStateException("停止第二篇文章清理")).when(failingArticleMapper).clearFiles(second);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> transaction.executeWithoutResult(status -> tested.purgeBatch(items)));

        assertEquals("停止第二篇文章清理", failure.getMessage());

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
        resumeArticleFileCleanup(failingArticleMapper, actualArticleMapper, second);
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

    /** 重新启用先前故意中断的文件关联写入。 */
    private void resumeArticleFileCleanup(ArticleMapper failing, ArticleMapper actual, long id) {
        doAnswer(invocation -> {
            actual.clearFiles(id);
            return null;
        }).when(failing).clearFiles(id);
    }

    /** 将运行时使用的 XML 加载到 MyBatis 配置。 */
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

    /** 准备文章主记录和版本所需的正文。 */
    private ArticleRow article(long id, LocalDateTime deletedAt) {
        ArticleRow row = new ArticleRow();
        row.setArticleId(id);
        row.setAuthorId(ACTOR);
        row.setStatus(0);
        row.setDeletedAt(deletedAt);
        when(articleMapper.scoped(id, null, true)).thenReturn(row);
        when(articleMapper.scoped(id, null, false)).thenReturn(row);
        when(articleMapper.content(id)).thenReturn(BlogArticleContent.builder().markdownContent("测试正文").build());
        return row;
    }

    /** 从详情读取版本，和管理端使用相同的版本来源。 */
    private BatchItemDTO item(long id) {
        return new BatchItemDTO(Long.toString(id), service.detail(id).getRevision());
    }
}
