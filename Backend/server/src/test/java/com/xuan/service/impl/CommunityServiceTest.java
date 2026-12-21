package com.xuan.service.impl;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.CommentRow;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.MessageRow;
import com.xuan.dto.PageViewCreateDTO;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogMessage;
import com.xuan.entity.BlogPageView;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.entity.BlogVisitor;
import com.xuan.entity.SysUser;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.mapper.VisitorMapper;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.EmailService;
import com.xuan.service.IFileService;
import com.xuan.service.IUserService;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.IpLocationResolver;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.BatchFileResultsVO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 使用真实后台鉴权和服务逻辑，验证权限范围及外部调用失败。 */
class CommunityServiceTest {
    private final UserMapper users = mock(UserMapper.class);
    private final IUserService accounts = mock(IUserService.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(accounts, sessions, permissions);
    private final JsonMapper json = JsonMapper.builder().build();

    CommunityServiceTest() {
        when(accounts.requireCurrent()).thenReturn(7L);
        when(sessions.currentUserId()).thenReturn(7L);
        when(permissions.requireScope(7L, "admin:access")).thenReturn("ALL");
    }

    /** 手机审核权限为 ALL、查询权限为 SELF 时，查询和写入都必须限定文章作者。 */
    @Test
    void mobileReviewUsesAuthorScopeAndPreservesNullParent() {
        when(sessions.currentToken()).thenReturn("mobile-admin." + "a".repeat(43));
        when(permissions.requireScope(7L, "blog:comment:review")).thenReturn("ALL");
        when(permissions.requireScope(7L, "blog:comment:query")).thenReturn("SELF");
        CommentMapper comments = mock(CommentMapper.class);
        ArticleMapper articles = mock(ArticleMapper.class);
        CommentServiceImpl service = new CommentServiceImpl(comments, null, articles, null, accounts,
                sessions, permissions, guard, json, null, null, null, null, mock(ApplicationEventPublisher.class));
        when(articles.loadBatch(List.of(9L))).thenReturn(List.of(
                ArticleRow.builder().articleId(9L).authorId(7L).slug("post").build()));
        CommentRow row = CommentRow.builder().commentId(8L).articleId(9L).userId(6L)
                .content("正文").status(StatusConstant.REVIEW_PENDING).build();
        when(comments.loadConfig()).thenReturn(new BlogSiteConfig());
        when(comments.locate(List.of(8L), 7L)).thenReturn(List.of(row));
        when(comments.loadBatch(List.of(8L))).thenReturn(List.of(row));
        BlogComment parent = new BlogComment();
        parent.setCommentId(8L);
        parent.setStatus(StatusConstant.REVIEW_APPROVED);
        BlogComment reply = new BlogComment();
        reply.setCommentId(10L);
        reply.setParentId(8L);
        reply.setStatus(StatusConstant.REVIEW_APPROVED);
        BlogComment hidden = new BlogComment();
        hidden.setCommentId(11L);
        hidden.setParentId(12L);
        hidden.setStatus(StatusConstant.REVIEW_APPROVED);
        when(articles.commentNodes(9L)).thenReturn(List.of(parent, reply, hidden));

        service.reviewBatch(List.of("8"), StatusConstant.REVIEW_APPROVED);

        verify(comments).loadBatch(List.of(8L));
        verify(comments).review(List.of(8L), StatusConstant.REVIEW_APPROVED);
        verify(articles).updateCommentCount(9L, 2L);
    }

    /** 手机端留言审核的查询权限必须是 ALL，失败时不能读取目标。 */
    @Test
    void mobileMessageReviewRejectsSelfQuery() {
        when(sessions.currentToken()).thenReturn("mobile-admin." + "b".repeat(43));
        when(permissions.requireScope(7L, "blog:message:review")).thenReturn("ALL");
        when(permissions.requireScope(7L, "blog:message:query")).thenReturn("SELF");
        MessageMapper messages = mock(MessageMapper.class);
        BusinessException error = assertThrows(BusinessException.class,
                () -> messageService(messages).reviewBatch(List.of("8"), 1));
        assertEquals(403, error.getStatus());
        assertEquals(MessageConstant.VIEW_ALL_MESSAGES_FORBIDDEN, error.getMessage());
        verifyNoInteractions(messages);
    }

    /** 匿名读者只能看到公开分支，私密上级的下级也不计入分页。 */
    @Test
    void repliesExcludePrivateBranchBeforePaging() {
        MessageMapper messages = mock(MessageMapper.class);
        when(messages.selectById(1L)).thenReturn(BlogMessage.builder().messageId(1L).build());
        when(messages.treeNodes(1L)).thenReturn(List.of(
                node(1L, null, 0), node(2L, 1L, 1), node(3L, 2L, 0), node(4L, 1L, 0)));
        when(messages.visibleRows(List.of(4L))).thenReturn(List.of(MessageRow.builder()
                .messageId(4L).userId(9L).parentId(1L).content("公开回复").contentFormat(0).status(1).build()));

        var page = messageService(messages).publicMessages(DiscussionPublicQueryDTO.builder().parentId("1").build());

        assertEquals("1", page.total());
        assertEquals(4L, page.records().getFirst().getMessageId());
    }

    /** SELF 范围不能操作全站浏览记录。 */
    @Test
    void rejectsDeleteBeforeQueryingTargets() {
        PageViewMapper views = mock(PageViewMapper.class);
        when(permissions.requireScope(7L, "blog:view:delete")).thenReturn("SELF");
        PageViewServiceImpl service = new PageViewServiceImpl(views, guard);
        BusinessException error = assertThrows(BusinessException.class, () -> service.deleteBatch(List.of("4")));
        assertEquals(403, error.getStatus());
        verify(views, never()).deleteByIds(List.of(4L));
    }

    /** 整批删除时发现缺失项必须报错。 */
    @Test
    void subscriptionDeleteRequiresEveryTarget() {
        when(permissions.requireScope(7L, "blog:rss:delete")).thenReturn("ALL");
        SubscriptionMapper subscriptions = mock(SubscriptionMapper.class);
        SubscriptionServiceImpl service = new SubscriptionServiceImpl(subscriptions, users, accounts, permissions,
                guard, sessions, null, null, null, json, null);
        when(subscriptions.deleteByIds(List.of(8L))).thenReturn(1);
        service.deleteBatch(List.of("8"));
        verify(subscriptions).deleteByIds(List.of(8L));
        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.deleteBatch(List.of("9"))).getStatus());
    }

    /** 解封针对原封禁地址，即使访客换网也只能清理原 IP 的缓存。 */
    @Test
    void unblockUsesOriginalAddress() {
        when(permissions.requireScope(7L, "blog:visitor:unblock")).thenReturn("ALL");
        VisitorMapper visitors = mock(VisitorMapper.class);
        IpBlockService blocks = mock(IpBlockService.class);
        BlogVisitor row = BlogVisitor.builder().visitorId(8L).isBlocked(StatusConstant.VISITOR_BLOCKED)
                .blockedIpAddress("192.0.2.1").ipAddress("192.0.2.2").build();
        when(visitors.selectByIds(List.of(8L))).thenReturn(List.of(row));
        VisitorServiceImpl service = new VisitorServiceImpl(visitors, guard, null, blocks, Clock.systemUTC());

        service.unblockBatch(List.of("8"));

        verify(visitors).restriction(row);
        verify(blocks).evictAfterCommit(List.of("192.0.2.1"));
    }

    /** 单项冲突不阻止其他文件提交，失权后只返回错误，不再调用删除。 */
    @Test
    void batchFileDeleteStopsOnlyOnLostAccess() {
        when(permissions.requireScope(7L, "blog:file:delete")).thenReturn("SELF");
        IFileService files = mock(IFileService.class);
        doThrow(new BusinessException(409, ErrorCodeConstant.RESOURCE_IN_USE, "仍被引用")).when(files).delete(4L);
        doThrow(new BusinessException(403, ErrorCodeConstant.FORBIDDEN, "权限已收回")).when(files).delete(3L);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("files", files);
        FileServiceImpl service = new FileServiceImpl(beans.getBeanProvider(IFileService.class), null, null,
                null, guard, sessions, null, null, null, null, null, null, null, null);

        var results = service.deleteBatch(List.of("4", "1", "3", "2")).getResults();

        assertEquals(List.of(4L, 1L, 3L, 2L), results.stream().map(BatchFileResultsVO.Item::getId).toList());
        assertEquals(List.of(409, 200, 403, 403), results.stream().map(BatchFileResultsVO.Item::getHttpStatus).toList());
        verify(files, never()).delete(2L);
    }

    private MessageServiceImpl messageService(MessageMapper messages) {
        return new MessageServiceImpl(messages, mock(AuthorizationMapper.class), null, accounts,
                sessions, permissions, guard, null, json, null, null, null, null, null);
    }

    private BlogMessage node(long id, Long parent, int secret) {
        return BlogMessage.builder().messageId(id).parentId(parent).userId(9L)
                .status(StatusConstant.REVIEW_APPROVED).isSecret(secret).build();
    }

    /** 浏览记录缺失时保留同批其他记录。 */
    @Test
    void missingViewStopsBatchDeletion() {
        PageViewMapper views = mock(PageViewMapper.class);
        when(permissions.requireScope(7L, "blog:view:delete")).thenReturn("ALL");
        List<Long> ids = List.of(4L, 9L);
        when(views.deleteByIds(ids)).thenReturn(1);
        PageViewServiceImpl service = new PageViewServiceImpl(views, guard);

        BusinessException error = assertThrows(BusinessException.class, () -> service.deleteBatch(List.of("9", "4")));

        assertEquals(404, error.getStatus());
        verify(views).deleteByIds(ids);
    }

    /** 密码错误时不能创建会话。 */
    @Test
    void rejectsInvalidPassword() {
        BCryptPasswordEncoder encoder = mock(BCryptPasswordEncoder.class);
        UserServiceImpl service = new UserServiceImpl(users, null, null, null, permissions,
                null, encoder, sessions, null, null, null, null, null, null, null, null);
        LoginDTO login = new LoginDTO();
        login.setUsername("example");
        login.setPassword("example1");
        SysUser candidate = SysUser.builder().userId(7L).passwordHash("before").build();
        when(users.loginCredentials("example")).thenReturn(candidate);
        when(encoder.matches("example1", "before")).thenReturn(false);

        BusinessException error = assertThrows(BusinessException.class, () -> service.login(login, 60, false));

        assertEquals(401, error.getStatus());
        InOrder order = inOrder(encoder, users);
        order.verify(encoder).matches("example1", "before");
        verify(users).loginCredentials("example");
    }

    /** 校验期间发生改密时，旧凭据不能签发会话。 */
    @Test
    void rejectsPasswordChangedDuringAuthentication() {
        BCryptPasswordEncoder encoder = mock(BCryptPasswordEncoder.class);
        UserServiceImpl service = new UserServiceImpl(users, null, null, null, permissions,
                null, encoder, sessions, null, Clock.systemUTC(), null, null, null, null, null, null);
        LoginDTO login = new LoginDTO();
        login.setUsername("example");
        login.setPassword("example1");
        when(users.loginCredentials("example")).thenReturn(SysUser.builder().userId(7L).status(1)
                .passwordHash("before").build());
        when(encoder.matches("example1", "before")).thenReturn(true);
        when(users.selectById(7L)).thenReturn(SysUser.builder().userId(7L).status(1).passwordHash("after").build());

        assertEquals(401, assertThrows(BusinessException.class, () -> service.login(login, 60, false)).getStatus());
        verify(users).loginCredentials("example");
        verify(users).selectById(7L);
    }

    /** 本人资料使用有效会话和普通查询，禁用账号不能读取。 */
    @Test
    void readsCurrentUserWithoutLock() {
        UserServiceImpl service = new UserServiceImpl(users, null, null, mock(AuthorizationMapper.class), permissions,
                null, null, sessions, null, null, null, null, null, null, null, null);
        SysUser user = SysUser.builder().userId(7L).status(1).build();
        when(users.selectById(7L)).thenReturn(user);
        when(sessions.currentToken()).thenReturn("current");

        assertEquals(7L, service.me().getUserId());
        verify(sessions).requireActive("current", 7L);
        verify(users).selectById(7L);
        user.setStatus(0);
        assertEquals(403, assertThrows(BusinessException.class, service::me).getStatus());
    }

    /** 地区解析在写入前完成，访客和浏览明细共用清理后的设备信息。 */
    @Test
    void preparesVisitBeforeWrite() {
        VisitorMapper visitors = mock(VisitorMapper.class);
        PageViewMapper views = mock(PageViewMapper.class);
        IpLocationResolver locations = mock(IpLocationResolver.class);
        AnalyticsServiceImpl service = new AnalyticsServiceImpl(mock(PublicSiteProperties.class), null,
                visitors, views, null, accounts, sessions, locations, Clock.systemUTC(),
                mock(RateLimitConfiguration.class));
        PageViewCreateDTO request = new PageViewCreateDTO();
        request.setSiteCode("home");
        request.setPagePath("/");
        request.setFingerprint("visitor");
        BlogVisitor visitor = BlogVisitor.builder().visitorId(2L).build();
        when(visitors.loadFingerprint("visitor")).thenReturn(visitor);
        when(locations.getGeoInfo("127.0.0.1")).thenReturn(new IpLocationResolver.GeoInfo("本地", null, null));

        service.track(request, null, "127.0.0.1", "test\nagent");

        InOrder order = inOrder(locations, visitors, views);
        order.verify(locations).getGeoInfo("127.0.0.1");
        order.verify(visitors).loadFingerprint("visitor");
        order.verify(visitors).visit(visitor);
        ArgumentCaptor<BlogPageView> row = ArgumentCaptor.forClass(BlogPageView.class);
        order.verify(views).insert(row.capture());
        assertEquals("testagent", visitor.getUserAgent());
        assertEquals(visitor.getUserAgent(), row.getValue().getUserAgent());
    }

    /** 父子同时通过时只写一次，未选中的待审上级和私密上级均不能绕过。 */
    @Test
    void reviewChecksParentsBeforeUpdatingMessages() {
        MessageMapper messages = mock(MessageMapper.class);
        SiteConfigMapper configs = mock(SiteConfigMapper.class);
        EmailService notifier = mock(EmailService.class);
        MessageServiceImpl service = new MessageServiceImpl(messages, null, configs, accounts,
                sessions, permissions, guard, notifier, json, null, null, null, null, null);
        when(permissions.requireScope(7L, "blog:message:review")).thenReturn("ALL");
        when(configs.selectById(SiteConfigConstant.MESSAGE)).thenReturn(new BlogSiteConfig());
        List<Long> ids = List.of(1L, 2L);
        when(messages.roots(List.of(2L))).thenReturn(List.of(1L));
        when(messages.roots(ids)).thenReturn(List.of(1L));
        when(messages.treeNodesByRoots(List.of(1L))).thenReturn(List.of(node(1, null, 1), node(2, 1L, 0)));
        BlogMessage parent = BlogMessage.builder().messageId(1L).status(0).isSecret(1).build();
        BlogMessage child = BlogMessage.builder().messageId(2L).parentId(1L).status(0).isSecret(0).build();
        when(messages.loadBatch(ids)).thenReturn(List.of(parent, child));

        assertThrows(BusinessException.class, () -> service.reviewBatch(List.of("2"), 1));
        assertThrows(BusinessException.class, () -> service.reviewBatch(List.of("2", "1"), 1));
        verifyNoInteractions(notifier);
        child.setIsSecret(1);
        service.reviewBatch(List.of("2", "1"), 1);
        verify(messages).review(ids, 1);
        verify(notifier).afterMessageApproved(1L);
        verify(notifier).afterMessageApproved(2L);
    }

    /** 同一分支重复选中只清理一次，保留上级和同级留言。 */
    @Test
    void deleteOnlySelectedMessageBranches() {
        MessageMapper messages = mock(MessageMapper.class);
        SiteConfigMapper configs = mock(SiteConfigMapper.class);
        FileUrlUtils files = mock(FileUrlUtils.class);
        MessageServiceImpl service = new MessageServiceImpl(messages, null, configs, accounts,
                sessions, permissions, guard, null, json, null, null, null, null, files);
        when(permissions.requireScope(7L, "blog:message:moderate")).thenReturn("ALL");
        when(configs.selectById(SiteConfigConstant.MESSAGE)).thenReturn(new BlogSiteConfig());
        when(messages.roots(List.of(2L, 3L))).thenReturn(List.of(1L));
        when(messages.treeNodesByRoots(List.of(1L))).thenReturn(List.of(node(1, null, 0),
                node(2, 1L, 0), node(3, 2L, 0), node(4, 1L, 0), node(5, 3L, 0)));
        when(messages.loadBatch(List.of(1L, 2L, 3L, 5L))).thenReturn(List.of(
                BlogMessage.builder().messageId(1L).build(),
                BlogMessage.builder().messageId(2L).parentId(1L).build(),
                BlogMessage.builder().messageId(3L).parentId(2L).build(),
                BlogMessage.builder().messageId(5L).parentId(3L).build()));

        service.deleteBatch(List.of("3", "2"));
        verify(messages).deleteByIds(List.of(2L, 3L, 5L));
        verify(files).clearBatch("MESSAGE", List.of(2L, 3L, 5L));
    }

    @Test
    void checksCodePointsAndBcryptByteLimitBeforeAuthentication() {
        UserServiceImpl.checkPassword("password", "汉".repeat(24));
        UserServiceImpl.checkPassword("password", "😀".repeat(8));
        for (String value : List.of("😀".repeat(7), "汉".repeat(25), "a".repeat(65))) {
            var error = assertThrows(BusinessException.class, () -> UserServiceImpl.checkPassword("password", value));
            assertEquals(400, error.getStatus());
            assertEquals("VALIDATION_ERROR", error.getCode());
            assertEquals("password", error.getErrors().getFirst().field());
        }
    }
}
