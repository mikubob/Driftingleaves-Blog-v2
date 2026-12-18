package com.xuan.service.impl;

import com.xuan.cache.IpBlockCache;
import com.xuan.constant.CommunityMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.MessagePublicQueryDTO;
import com.xuan.entity.BlogMessage;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.entity.BlogVisitor;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.mapper.VisitorMapper;
import com.xuan.model.CommentRow;
import com.xuan.model.MessageNode;
import com.xuan.model.MessageRow;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IFileService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.RevisionUtils;
import com.xuan.vo.BatchFileResultVO;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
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

/** 使用真实后台鉴权和服务逻辑，模拟数据库等锁及外部调用失败。 */
class CommunityServiceTest {
    private final UserMapper users = mock(UserMapper.class);
    private final IUserService accounts = mock(IUserService.class);
    private final SessionManager sessions = mock(SessionManager.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(users, accounts, sessions, permissions);
    private final JsonMapper json = JsonMapper.builder().build();

    CommunityServiceTest() {
        when(accounts.requireCurrent()).thenReturn(7L);
        when(sessions.currentUserId()).thenReturn(7L);
        when(permissions.requireScope(7L, "admin:access")).thenReturn("ALL");
    }

    /** 手机审核权限为 ALL、查询权限为 SELF 时，锁定和写入都必须限定文章作者。 */
    @Test
    void mobileReviewUsesAuthorScopeAndPreservesNullParentInRevision() {
        when(sessions.currentToken()).thenReturn("mobile-admin." + "a".repeat(43));
        when(permissions.requireScope(7L, "blog:comment:review")).thenReturn("ALL");
        when(permissions.requireScope(7L, "blog:comment:query")).thenReturn("SELF");
        CommentMapper comments = mock(CommentMapper.class);
        ArticleMapper articles = mock(ArticleMapper.class);
        CommentServiceImpl service = new CommentServiceImpl(comments, null, articles, null, users, accounts,
                sessions, permissions, guard, json, null, null, null, null);
        CommentRow row = CommentRow.builder().commentId(8L).articleId(9L).userId(6L)
                .content("正文").status(StatusConstant.REVIEW_PENDING).build();
        when(comments.lockConfig()).thenReturn(new BlogSiteConfig());
        when(comments.scoped(8L, 7L, null, false)).thenReturn(row);
        String revision = RevisionUtils.formatDigest("[8,9,6,null,\"正文\",0]");

        var result = service.reviewBatch(List.of(new BatchItemDTO("8", revision)), StatusConstant.REVIEW_APPROVED);

        verify(comments).scoped(8L, 7L, null, true);
        verify(comments).change(row, 7L, null);
        assertEquals(RevisionUtils.formatDigest("[8,9,6,null,\"正文\",1]"), result.getItems().getFirst().getRevision());
    }

    /** 手机端留言审核的查询权限必须是 ALL，失败时不能读取目标。 */
    @Test
    void mobileMessageReviewRejectsSelfQuery() {
        when(sessions.currentToken()).thenReturn("mobile-admin." + "b".repeat(43));
        when(permissions.requireScope(7L, "blog:message:review")).thenReturn("ALL");
        when(permissions.requireScope(7L, "blog:message:query")).thenReturn("SELF");
        MessageMapper messages = mock(MessageMapper.class);
        BusinessException error = assertThrows(BusinessException.class,
                () -> messageService(messages).reviewBatch(List.of(new BatchItemDTO("8", null)), 1));
        assertEquals(403, error.getStatus());
        assertEquals(CommunityMessages.VIEW_ALL_MESSAGES_FORBIDDEN, error.getMessage());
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

        var page = messageService(messages).publicMessages(MessagePublicQueryDTO.builder().parentId("1").build());

        assertEquals("1", page.total());
        assertEquals(4L, page.records().getFirst().getMessageId());
    }

    /** 浏览记录锁等待期间被收回全站权限，先拒绝访问，再考虑目标是否存在。 */
    @Test
    void pageViewDeleteRechecksAllAfterLock() {
        PageViewMapper views = mock(PageViewMapper.class);
        when(permissions.requireScope(7L, "blog:view:delete")).thenReturn("ALL", "SELF");
        PageViewServiceImpl service = new PageViewServiceImpl(views, guard);
        BusinessException error = assertThrows(BusinessException.class, () -> service.deleteBatch(List.of("4")));
        assertEquals(403, error.getStatus());
        InOrder order = inOrder(users, views, permissions);
        order.verify(users).lockById(7L);
        order.verify(permissions).requireScope(7L, "blog:view:delete");
        order.verify(views).lockById(4L);
        order.verify(permissions).requireScope(7L, "blog:view:delete");
        verify(views, never()).deleteById(4L);
    }

    /** 先按 ID 锁订阅者与操作者，再锁订阅，过期版本不能执行删除。 */
    @Test
    void subscriptionDeleteChecksVersionInsideLock() {
        when(permissions.requireScope(7L, "blog:rss:delete")).thenReturn("ALL");
        SubscriptionMapper subscriptions = mock(SubscriptionMapper.class);
        BlogRssSubscription row = BlogRssSubscription.builder().subscriptionId(8L).userId(2L)
                .email("test@example.org").status(StatusConstant.SUBSCRIPTION_ACTIVE).build();
        when(subscriptions.selectById(8L)).thenReturn(row);
        when(subscriptions.lockById(8L)).thenReturn(row);
        SubscriptionServiceImpl service = new SubscriptionServiceImpl(subscriptions, users, accounts, permissions,
                guard, sessions, null, null, null, json, null, null);
        BatchItemDTO stale = new BatchItemDTO("8", RevisionUtils.formatDigest("旧版本"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.deleteBatch(List.of(stale)));

        assertEquals(412, error.getStatus());
        InOrder order = inOrder(users, subscriptions);
        order.verify(users).lockById(2L);
        order.verify(users).lockById(7L);
        order.verify(subscriptions).lockById(8L);
        verify(subscriptions, never()).deleteById(8L);
    }

    /** 解封针对原封禁地址，即使访客换网也只能清理原 IP 的缓存。 */
    @Test
    void unblockUsesOriginalAddressAndReturnsLatestRevision() {
        when(permissions.requireScope(7L, "blog:visitor:unblock")).thenReturn("ALL");
        VisitorMapper visitors = mock(VisitorMapper.class);
        IpBlockCache blocks = mock(IpBlockCache.class);
        BlogVisitor row = BlogVisitor.builder().visitorId(8L).isBlocked(StatusConstant.VISITOR_BLOCKED)
                .blockedIpAddress("192.0.2.1").ipAddress("192.0.2.2").build();
        when(visitors.lockById(8L)).thenReturn(row);
        VisitorServiceImpl service = new VisitorServiceImpl(visitors, guard, null, blocks, json, Clock.systemUTC());
        String revision = RevisionUtils.formatDigest("[1,null,\"192.0.2.1\",\"192.0.2.1\"]");

        var result = service.unblockBatch(List.of(new BatchItemDTO("8", revision)));

        verify(visitors).restriction(row);
        verify(blocks).evictAfterCommit(List.of("192.0.2.1"));
        assertEquals(RevisionUtils.formatDigest("[0,null,null,\"192.0.2.2\"]"),
                result.getItems().getFirst().getRevision());
    }

    /** 单项冲突不阻止其他文件提交，失权后只返回错误，不再调用删除。 */
    @Test
    void batchFileDeleteStopsOnlyOnLostAccess() {
        when(permissions.requireScope(7L, "blog:file:delete")).thenReturn("SELF");
        IFileService files = mock(IFileService.class);
        doThrow(new BusinessException(409, ErrorCode.RESOURCE_IN_USE, "仍被引用")).when(files).delete(4L);
        doThrow(new BusinessException(403, ErrorCode.FORBIDDEN, "权限已收回")).when(files).delete(3L);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("files", files);
        FileServiceImpl service = new FileServiceImpl(beans.getBeanProvider(IFileService.class), null, null,
                null, guard, sessions, null, null, null, null, null, null, null, null, json);

        var results = service.deleteBatch(List.of("4", "1", "3", "2")).getResults();

        assertEquals(List.of(4L, 1L, 3L, 2L), results.stream().map(BatchFileResultVO::getId).toList());
        assertEquals(List.of(409, 200, 403, 403), results.stream().map(BatchFileResultVO::getHttpStatus).toList());
        verify(files, never()).delete(2L);
    }

    private MessageServiceImpl messageService(MessageMapper messages) {
        return new MessageServiceImpl(messages, mock(AuthorizationMapper.class), null, users, accounts,
                sessions, permissions, guard, null, json, null, null, null, null, null);
    }

    private MessageNode node(long id, Long parent, int secret) {
        return MessageNode.builder().messageId(id).parentId(parent).userId(9L)
                .status(StatusConstant.REVIEW_APPROVED).isSecret(secret).build();
    }
}
