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

/**
 * 社区与后台交互服务测试类 - 验证评论、留言、访客、浏览、订阅、文件及用户服务实现类的核心业务逻辑与边界场景
 * 覆盖移动端与后台权限范围校验、私密分支过滤、批量操作失败阻断、账号登录认证与密码长度边界校验等场景
 */
class CommunityServiceTest {
    private final UserMapper users = mock(UserMapper.class);
    private final IUserService accounts = mock(IUserService.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(accounts, sessions, permissions);
    private final JsonMapper json = JsonMapper.builder().build();

    /**
     * 初始化默认后台管理员会话与基础访问权限替身
     */
    CommunityServiceTest() {
        when(accounts.requireCurrent()).thenReturn(7L);
        when(sessions.currentUserId()).thenReturn(7L);
        when(permissions.requireScope(7L, "admin:access")).thenReturn("ALL");
    }

    /**
     * 验证手机端评论审核权限为 ALL、查询权限为 SELF 时，查询与写入均限定当前作者且评论计数仅统计有效公开节点
     */
    @Test
    void mobileReviewUsesAuthorScopeAndPreservesNullParent() {
        // 1. 配置移动端令牌及评论审核/查询权限替身
        when(sessions.currentToken()).thenReturn("mobile-admin." + "a".repeat(43));
        when(permissions.requireScope(7L, "blog:comment:review")).thenReturn("ALL");
        when(permissions.requireScope(7L, "blog:comment:query")).thenReturn("SELF");
        CommentMapper comments = mock(CommentMapper.class);
        ArticleMapper articles = mock(ArticleMapper.class);
        CommentServiceImpl service = new CommentServiceImpl(comments, null, articles, null, accounts,
                sessions, permissions, guard, json, null, null, null, null, mock(ApplicationEventPublisher.class));

        // 2. 准备目标文章、待审评论与评论树节点（含一条孤立父节点）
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

        // 3. 执行批量审核并验证评论状态更新与文章评论总数重算
        service.reviewBatch(List.of("8"), StatusConstant.REVIEW_APPROVED);

        verify(comments).loadBatch(List.of(8L));
        verify(comments).review(List.of(8L), StatusConstant.REVIEW_APPROVED);
        verify(articles).updateCommentCount(9L, 2L);
    }

    /**
     * 验证手机端留言审核要求查询权限必须为 ALL，持有 SELF 权限时直接返回 403 且不查询数据库
     */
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

    /**
     * 验证匿名访客查询留言回复时，私密分支及其下级公开回复均在分页前被过滤
     */
    @Test
    void repliesExcludePrivateBranchBeforePaging() {
        // 1. 构造含私密子分支与公开子分支的留言树
        MessageMapper messages = mock(MessageMapper.class);
        when(messages.selectById(1L)).thenReturn(BlogMessage.builder().messageId(1L).build());
        when(messages.treeNodes(1L)).thenReturn(List.of(
                node(1L, null, 0), node(2L, 1L, 1), node(3L, 2L, 0), node(4L, 1L, 0)));
        when(messages.visibleRows(List.of(4L))).thenReturn(List.of(MessageRow.builder()
                .messageId(4L).userId(9L).parentId(1L).content("公开回复").contentFormat(0).status(1).build()));

        // 2. 查询公开子回复并校验总数与返回记录均仅包含公开节点
        var page = messageService(messages).publicMessages(DiscussionPublicQueryDTO.builder().parentId("1").build());

        assertEquals("1", page.total());
        assertEquals(4L, page.records().getFirst().getMessageId());
    }

    /**
     * 验证删除全站浏览记录要求 ALL 权限，持 SELF 权限时直接拒绝且不执行删除查询
     */
    @Test
    void rejectsDeleteBeforeQueryingTargets() {
        PageViewMapper views = mock(PageViewMapper.class);
        when(permissions.requireScope(7L, "blog:view:delete")).thenReturn("SELF");
        PageViewServiceImpl service = new PageViewServiceImpl(views, guard);
        BusinessException error = assertThrows(BusinessException.class, () -> service.deleteBatch(List.of("4")));
        assertEquals(403, error.getStatus());
        verify(views, never()).deleteByIds(List.of(4L));
    }

    /**
     * 验证订阅记录批量删除时，全部命中则正常删除，任一目标不存在则抛出 404 异常
     */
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

    /**
     * 验证解封访客时按原封禁 IP 清理封禁缓存，即使访客后续切换了当前访问 IP 也不影响精准失效
     */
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

    /**
     * 验证文件批量删除遇到单项占用冲突时继续处理后续项，遇到 403 失权时立即中止后续删除调用
     */
    @Test
    void batchFileDeleteStopsOnlyOnLostAccess() {
        // 1. 准备批量删除测试替身：文件 4 冲突，文件 1 成功，文件 3 失权
        when(permissions.requireScope(7L, "blog:file:delete")).thenReturn("SELF");
        IFileService files = mock(IFileService.class);
        doThrow(new BusinessException(409, ErrorCodeConstant.RESOURCE_IN_USE, "仍被引用")).when(files).delete(4L);
        doThrow(new BusinessException(403, ErrorCodeConstant.FORBIDDEN, "权限已收回")).when(files).delete(3L);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("files", files);
        FileServiceImpl service = new FileServiceImpl(beans.getBeanProvider(IFileService.class), null, null,
                null, guard, sessions, null, null, null, null, null, null, null, null);

        // 2. 执行批量删除
        var results = service.deleteBatch(List.of("4", "1", "3", "2")).getResults();

        // 3. 验证结果顺序、各状态码以及失权后文件 2 未再触发删除
        assertEquals(List.of(4L, 1L, 3L, 2L), results.stream().map(BatchFileResultsVO.Item::getId).toList());
        assertEquals(List.of(409, 200, 403, 403), results.stream().map(BatchFileResultsVO.Item::getHttpStatus).toList());
        verify(files, never()).delete(2L);
    }

    /**
     * 构造注入指定留言 Mapper 的留言服务实例
     *
     * @param messages 留言 Mapper 替身
     * @return 留言服务实现对象
     */
    private MessageServiceImpl messageService(MessageMapper messages) {
        return new MessageServiceImpl(messages, mock(AuthorizationMapper.class), null, accounts,
                sessions, permissions, guard, null, json, null, null, null, null, null);
    }

    /**
     * 构造已审核通过的留言树节点测试对象
     *
     * @param id 留言 ID
     * @param parent 父留言 ID（根留言为空）
     * @param secret 私密标记（0-公开，1-私密）
     * @return 构造好的留言实体
     */
    private BlogMessage node(long id, Long parent, int secret) {
        return BlogMessage.builder().messageId(id).parentId(parent).userId(9L)
                .status(StatusConstant.REVIEW_APPROVED).isSecret(secret).build();
    }

    /**
     * 验证批量删除浏览记录时若删除行数少于目标总数，抛出 404 异常以阻断提交
     */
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

    /**
     * 验证登录密码校验不通过时返回 401 且不创建会话
     */
    @Test
    void rejectsInvalidPassword() {
        // 1. 准备用户凭据与返回不匹配的密码编码器替身
        BCryptPasswordEncoder encoder = mock(BCryptPasswordEncoder.class);
        UserServiceImpl service = new UserServiceImpl(users, null, null, null, permissions,
                null, encoder, sessions, null, null, null, null, null, null, null, null);
        LoginDTO login = new LoginDTO();
        login.setUsername("example");
        login.setPassword("example1");
        SysUser candidate = SysUser.builder().userId(7L).passwordHash("before").build();
        when(users.loginCredentials("example")).thenReturn(candidate);
        when(encoder.matches("example1", "before")).thenReturn(false);

        // 2. 执行登录并验证抛出 401 异常及校验调用顺序
        BusinessException error = assertThrows(BusinessException.class, () -> service.login(login, 60, false));

        assertEquals(401, error.getStatus());
        InOrder order = inOrder(encoder, users);
        order.verify(encoder).matches("example1", "before");
        verify(users).loginCredentials("example");
    }

    /**
     * 验证密码验证通过但在复查期间发生改密时，拒绝签发新会话并返回 401
     */
    @Test
    void rejectsPasswordChangedDuringAuthentication() {
        // 1. 准备初次凭据匹配成功、二次回查时密码哈希已变更的用户替身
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

        // 2. 执行登录并验证拒绝签发会话
        assertEquals(401, assertThrows(BusinessException.class, () -> service.login(login, 60, false)).getStatus());
        verify(users).loginCredentials("example");
        verify(users).selectById(7L);
    }

    /**
     * 验证查询当前登录用户资料时校验会话活跃并执行普通查询，账号被禁用后返回 403
     */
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

    /**
     * 验证页面访问上报先执行 IP 地区解析再写入访客与浏览记录，且两者共用清洗控制字符后的设备信息
     */
    @Test
    void preparesVisitBeforeWrite() {
        // 1. 准备访客、浏览、地区解析替身与带换行符的 User-Agent 请求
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

        // 2. 执行访问追踪
        service.track(request, null, "127.0.0.1", "test\nagent");

        // 3. 验证调用顺序及访客与浏览明细共享清理后的 User-Agent
        InOrder order = inOrder(locations, visitors, views);
        order.verify(locations).getGeoInfo("127.0.0.1");
        order.verify(visitors).loadFingerprint("visitor");
        order.verify(visitors).visit(visitor);
        ArgumentCaptor<BlogPageView> row = ArgumentCaptor.forClass(BlogPageView.class);
        order.verify(views).insert(row.capture());
        assertEquals("testagent", visitor.getUserAgent());
        assertEquals(visitor.getUserAgent(), row.getValue().getUserAgent());
    }

    /**
     * 验证留言批量审核前会校验上级状态与私密属性，禁止绕过待审或私密上级；父子合规同批通过时仅批量写库一次并触发通知
     */
    @Test
    void reviewChecksParentsBeforeUpdatingMessages() {
        // 1. 准备私密待审父留言与公开待审子留言测试数据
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

        // 2. 验证单独审核子留言或子留言公开而父留言私密时均被拒绝且不发邮件
        assertThrows(BusinessException.class, () -> service.reviewBatch(List.of("2"), 1));
        assertThrows(BusinessException.class, () -> service.reviewBatch(List.of("2", "1"), 1));
        verifyNoInteractions(notifier);

        // 3. 将子留言设为私密后同批通过，验证统一批量更新并发送两封审核通过通知
        child.setIsSecret(1);
        service.reviewBatch(List.of("2", "1"), 1);
        verify(messages).review(ids, 1);
        verify(notifier).afterMessageApproved(1L);
        verify(notifier).afterMessageApproved(2L);
    }

    /**
     * 验证批量删除同一分支中的父子节点时自动去重并级联清理下级，同时保留上级与同级留言
     */
    @Test
    void deleteOnlySelectedMessageBranches() {
        // 1. 构造含多级子回复和同级节点的留言树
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

        // 2. 执行重复选中同一分支的批量删除并验证仅删除选中子树及其文件引用
        service.deleteBatch(List.of("3", "2"));
        verify(messages).deleteByIds(List.of(2L, 3L, 5L));
        verify(files).clearBatch("MESSAGE", List.of(2L, 3L, 5L));
    }

    /**
     * 验证密码前置校验按 Unicode 码点数检查最小长度并按 UTF-8 字节数限制 BCrypt 上限
     */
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
