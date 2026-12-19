package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.annotation.RateLimit;
import com.xuan.client.IpLocationResolver;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheNames;
import com.xuan.constant.CommunityMessages;
import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.MessageAdminQueryDTO;
import com.xuan.dto.MessageCreateDTO;
import com.xuan.dto.MessageEditDTO;
import com.xuan.dto.MessageOwnQueryDTO;
import com.xuan.dto.MessagePublicQueryDTO;
import com.xuan.entity.BlogMessage;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.AuthorizationMapper.DiscussionBadge;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.MessageNode;
import com.xuan.model.MessageRow;
import com.xuan.model.ResourceVersion;
import com.xuan.notification.SubscriptionNotifier;
import com.xuan.policy.DiscussionConfigPolicy;
import com.xuan.policy.MessageVisibilityPolicy;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IMessageService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.CaptchaStore;
import com.xuan.store.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.DiscussionLocationUtils.ConversationPage;
import com.xuan.utils.DiscussionLocationUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.IpUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.UserAgentUtils;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.DiscussionConversationVO;
import com.xuan.vo.DiscussionReplyTargetVO;
import com.xuan.vo.MessagePrivateVO;
import com.xuan.vo.MessagePublicVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 留言服务实现类，管理留言、回复和审核。
 * 写入时先锁操作者和配置，再从根留言锁到目标留言。留言和图片引用一起提交，通知在提交后发送。
 */
@Service
@RequiredArgsConstructor
public class MessageServiceImpl extends ServiceImpl<MessageMapper, BlogMessage> implements IMessageService {

    private static final int PUBLIC_ROOT_PAGE_SIZE = 10;

    private static final MessagePublicQueryDTO ANONYMOUS_HOME = MessagePublicQueryDTO.builder()
            .page(1)
            .pageSize(10)
            .parentId(null)
            .build();

    private final MessageMapper messageMapper;
    private final AuthorizationMapper authorizationMapper;
    private final SiteConfigMapper siteConfigMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final AdminGuard adminGuard;
    private final SubscriptionNotifier subscriptionNotifier;
    private final JsonMapper jsonMapper;
    private final IpLocationResolver ipLocationResolver;
    private final CaptchaStore captchaStore;
    private final AuthProperties authProperties;
    private final ObjectProvider<IMessageService> self;
    private final FileReferences fileReferences;

    /**
     * 校验算术验证码并发表留言，先在事务外核验验证码与客户端信息，再调用事务方法落库。
     *
     * @param request 留言创建参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建留言视图
     */
    @Override
    public MessagePrivateVO createWithCaptcha(MessageCreateDTO request, HttpServletRequest httpRequest) {
        captchaStore.verifyArithmetic(httpRequest.getHeader("X-Captcha-Id"), httpRequest.getHeader("X-Captcha-Code"));
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        return self.getObject().create(request, clientIp, userAgent);
    }

    /**
     * 在后台回复留言，先解析可信客户端 IP 与 User-Agent，再调用事务方法落库。
     *
     * @param id 目标留言 ID
     * @param request 回复内容参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建回复视图
     */
    @Override
    public MessagePrivateVO replyAdmin(long id, MessageEditDTO request, HttpServletRequest httpRequest) {
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        return self.getObject().replyAdmin(id, request, clientIp, userAgent);
    }

    /**
     * 分页查询可见根留言或整组回复。
     *
     * @param query 分页与筛选条件
     * @return 当前读者可见的留言页
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MessagePublicVO> publicMessages(MessagePublicQueryDTO query) {
        Long viewer = sessionManager.currentToken() == null ? null : requireMember(null);
        if (viewer == null && ANONYMOUS_HOME.equals(query)) {
            return self.getObject().cachedAnonymousHome();
        }
        return loadPublicMessages(query, viewer);
    }

    /**
     * 只用匿名身份查询首页，避免把当前用户可见的留言写入公共缓存。
     *
     * @return 匿名留言首页
     */
    @Override
    @Cacheable(cacheNames = CacheNames.MESSAGES, key = "'home'")
    public PageResult<MessagePublicVO> cachedAnonymousHome() {
        return loadPublicMessages(ANONYMOUS_HOME, null);
    }

    /**
     * 按读者身份筛选根留言或单棵会话树回复，避免全表加载 blog_message。
     */
    private PageResult<MessagePublicVO> loadPublicMessages(MessagePublicQueryDTO query, Long viewer) {
        Long parent = IdUtils.parse(query.getParentId());
        if (parent == null) {
            return loadPublicRoots(query, viewer);
        }
        return loadPublicReplies(query, parent, viewer);
    }

    /**
     * 分页查询顶层可见根留言，仅按当前页根 ID 批量加载回复树统计可见回复数。
     */
    private PageResult<MessagePublicVO> loadPublicRoots(MessagePublicQueryDTO query, Long viewer) {
        // 1. 先分页查询根留言
        IPage<MessageNode> rootPage = messageMapper.visibleRootPage(
                new Page<>(query.getPage(), query.getPageSize()), viewer);
        List<MessageNode> roots = rootPage.getRecords();
        if (roots.isEmpty()) {
            return new PageResult<>(query.getPage(), query.getPageSize(),
                    Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), List.of());
        }

        // 2. 批量加载本页留言的回复
        List<Long> rootIds = roots.stream().map(MessageNode::getMessageId).toList();
        List<MessageNode> nodes = new ArrayList<>(roots);
        nodes.addAll(messageMapper.nodesByRoots(rootIds));

        // 3. 计算回复数并组装当前页
        TreeMetrics metrics = analyzeTree(nodes, MessageVisibilityPolicy.index(nodes), viewer);
        List<MessagePublicVO> rows = publicRows(rootIds, metrics, viewer);
        return new PageResult<>(query.getPage(), query.getPageSize(),
                Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), rows);
    }

    /**
     * 按目标父留言所属的单一会话根加载该树节点，再校验可见性并分页返回回复。
     */
    private PageResult<MessagePublicVO> loadPublicReplies(MessagePublicQueryDTO query, long parent, Long viewer) {
        // 1. 先检查父留言及上级的审核和私密限制，不可见时统一返回 404。
        BlogMessage parentRow = messageMapper.selectById(parent);
        if (parentRow == null) {
            throw missing();
        }
        long rootId = resolveRootId(parentRow);
        List<MessageNode> nodes = rootId == parent ? messageMapper.treeNodes(rootId)
                : messageMapper.publicReplyBranch(rootId, parent);
        Map<Long, MessageNode> index = MessageVisibilityPolicy.index(nodes);
        if (!MessageVisibilityPolicy.visible(parent, index, viewer)) {
            throw missing();
        }

        // 2. 从可见回复中筛出目标分支，按原查询顺序分页。
        TreeMetrics metrics = analyzeTree(nodes, index, viewer);
        List<Long> selected = new ArrayList<>(metrics.children().getOrDefault(parent, List.of()));
        for (int position = 0; position < selected.size(); position++) {
            selected.addAll(metrics.children().getOrDefault(selected.get(position), List.of()));
        }
        Set<Long> selectedIds = new HashSet<>(selected);
        List<Long> visible = nodes.stream().map(MessageNode::getMessageId).filter(selectedIds::contains).toList();
        int from = Math.min(visible.size(), (query.getPage() - 1) * query.getPageSize());
        List<Long> ids = visible.subList(from, Math.min(visible.size(), from + query.getPageSize()));

        // 3. 仅查询本页的可见留言详情。
        List<MessagePublicVO> rows = publicRows(ids, metrics, viewer);
        return new PageResult<>(query.getPage(), query.getPageSize(), Integer.toString(visible.size()),
                Long.toString((visible.size() + (long) query.getPageSize() - 1) / query.getPageSize()), rows);
    }

    /** 根留言和回复共用身份标记及计数，空页无需查询详情。 */
    private List<MessagePublicVO> publicRows(List<Long> ids, TreeMetrics metrics, Long viewer) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<MessageRow> fetched = messageMapper.visibleRows(ids);
        applyBadges(fetched);
        return fetched.stream().map(row -> {
            row.setReplyCount(metrics.replyCounts().getOrDefault(row.getMessageId(), 0L));
            row.setReplyable(metrics.replyable().contains(row.getMessageId()));
            return publicView(row, viewer);
        }).toList();
    }

    /** 复用父留言校验时建立的索引，按读者身份统计可见回复和可回复节点。 */
    private TreeMetrics analyzeTree(List<MessageNode> nodes, Map<Long, MessageNode> index, Long viewer) {
        // 1. 建立留言父子索引
        Map<Long, List<Long>> children = new HashMap<>();
        for (MessageNode node : nodes) {
            if (MessageVisibilityPolicy.visible(node.getMessageId(), index, viewer)) {
                children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMessageId());
            }
        }
        // 2. 按层展开并标记允许回复的节点
        List<Long> ordered = new ArrayList<>(children.getOrDefault(null, List.of()));
        Set<Long> replyable = new HashSet<>();
        for (int position = 0; position < ordered.size(); position++) {
            MessageNode node = index.get(ordered.get(position));
            if (node.getStatus() == StatusConstant.REVIEW_APPROVED
                    && (node.getParentId() == null || replyable.contains(node.getParentId()))) {
                replyable.add(node.getMessageId());
            }
            ordered.addAll(children.getOrDefault(node.getMessageId(), List.of()));
        }
        // 3. 从叶节点向上汇总回复数
        Map<Long, Long> replyCounts = new HashMap<>();
        for (int position = ordered.size() - 1; position >= 0; position--) {
            MessageNode node = index.get(ordered.get(position));
            if (node.getParentId() != null) {
                replyCounts.merge(node.getParentId(), replyCounts.getOrDefault(node.getMessageId(), 0L) + 1, Long::sum);
            }
        }
        return new TreeMetrics(children, replyable, replyCounts);
    }

    /**
     * 留言树可见性分析结果。
     */
    private record TreeMetrics(Map<Long, List<Long>> children, Set<Long> replyable, Map<Long, Long> replyCounts) {
    }

    /**
     * 发表留言，回复继承上级的私密限制，通知在审核通过并提交后发送。
     *
     * @param request 留言请求参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 新发表的留言
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @CacheEvict(cacheNames = CacheNames.MESSAGES, allEntries = true)
    public MessagePrivateVO create(MessageCreateDTO request, String ip, String userAgent) {
        // 1. 锁住用户和留言开关，每次等待结束后重新检查原会话与权限。
        long actor = requireMember("create");
        userMapper.lockById(actor);
        requireMember("create");
        JsonNode policy = policy(lockConfig());
        requireMember("create");
        requireEnabled(policy);

        // 2. 从根到父留言依次加锁，确认可以回复，并保留全部上级留言的私密限制。
        List<BlogMessage> path = lockPath(request.getParentId(), "create", false);
        requireReplyable(path, actor, false);

        // 3. 作者取当前会话，管理员免审，其余按站点配置决定审核状态；回复记录顶层根留言 ID。
        BlogMessage row = BlogMessage.builder()
                .userId(actor)
                .parentId(request.getParentId())
                .rootId(path.isEmpty() ? null : path.getFirst().getMessageId())
                .content(request.getContent())
                .contentFormat(request.getContentFormat())
                .notifyReply(request.getNotifyReply())
                .isSecret(request.getIsSecret() == ContentConstant.MESSAGE_SECRET || secret(path)
                        ? ContentConstant.MESSAGE_SECRET : ContentConstant.MESSAGE_PUBLIC)
                .build();
        boolean reviewRequired = policy.get(SiteConfigKeys.REVIEW_REQUIRED).asBoolean()
                && !authorizationProvider.getRoleList(actor, null).contains("admin");
        row.setStatus(reviewRequired ? StatusConstant.REVIEW_PENDING : StatusConstant.REVIEW_APPROVED);
        row.setLocation(ipLocationResolver.getIpLocation(ip));
        row.setUserAgentOs(UserAgentUtils.operatingSystem(userAgent));
        row.setUserAgentBrowser(UserAgentUtils.browser(userAgent));

        // 4. 保存留言和图片引用，已通过审核的留言才登记提交后的通知。
        saveMessage(row);

        MessageRow created = messageMapper.scoped(row.getMessageId(), actor);
        return privateView(required(created), actor);
    }

    /**
     * 分页查询本人留言及其前台跳转位置，只加载当前页涉及的会话树与根留言排序位置。
     *
     * @param query 分页与筛选条件
     * @return 本人留言页及前台定位信息
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MessagePrivateVO> ownMessages(MessageOwnQueryDTO query) {
        long actor = requireMember(null);
        IPage<MessageRow> result = messageMapper.messagePage(new Page<>(query.getPage(), query.getPageSize()),
                actor, query.getStatus(), null, null, null);
        if (result.getRecords().isEmpty()) {
            IPage<MessagePrivateVO> empty = result.convert(row -> privateView(row, actor));
            return PageResult.from(empty);
        }

        // 1. 只加载当前页留言所属的会话树节点，检查每条留言对本人的可见性。
        Set<Long> rootIds = new HashSet<>();
        for (MessageRow row : result.getRecords()) {
            rootIds.add(resolveRootId(row));
        }
        List<MessageNode> nodes = messageMapper.treeNodesByRoots(rootIds);
        Map<Long, MessageNode> index = MessageVisibilityPolicy.index(nodes);

        // 2. 仅对当前页中已通过审核且可见的根留言按索引统计前台页码。
        Map<Long, Integer> rootPages = new HashMap<>();
        IPage<MessagePrivateVO> records = result.convert(row -> {
            long rootId = resolveRootId(row);
            Integer page = null;
            if (row.getStatus() == StatusConstant.REVIEW_APPROVED
                    && MessageVisibilityPolicy.visible(row.getMessageId(), index, actor)) {
                page = rootPages.computeIfAbsent(rootId, id -> {
                    MessageNode rootNode = index.get(id);
                    if (rootNode == null) {
                        return null;
                    }
                    long rank = messageMapper.visibleRootRank(actor, rootNode.getCreateTime(), rootNode.getMessageId());
                    return (int) (rank / PUBLIC_ROOT_PAGE_SIZE) + 1;
                });
            }
            return privateView(row, actor, row.getParentId() == null ? null : rootId, page);
        });
        return PageResult.from(records);
    }

    /**
     * 根据 ID 查询本人留言及版本。
     *
     * @param id 留言 ID
     * @return 本人留言及其版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<MessagePrivateVO> ownDetail(long id) {
        long actor = requireMember(null);
        MessageRow row = required(messageMapper.scoped(id, actor));
        return profile(row, actor);
    }

    /**
     * 根据 ID 删除本人留言及全部子回复。
     *
     * @param id 留言 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @CacheEvict(cacheNames = CacheNames.MESSAGES, allEntries = true)
    public void deleteOwn(long id) {
        // 1. 锁住本人账号和留言配置，确认目标属于本人。
        long actor = requireMember("deleteOwn");
        userMapper.lockById(actor);
        requireMember("deleteOwn");
        lockConfig();
        requireMember("deleteOwn");
        required(messageMapper.scoped(id, actor));

        // 2. 从根留言锁到目标留言，锁后重新核对归属。
        List<BlogMessage> path = lockPath(id, "deleteOwn", false);
        required(messageMapper.scoped(id, requireMember("deleteOwn")));

        // 3. 删除目标分支及其图片引用。
        deleteTree(id, path.getFirst().getMessageId(), true);
    }

    /**
     * 分页查询后台留言，可只查根节点。
     *
     * @param query 分页与筛选条件
     * @return 后台留言页
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MessagePrivateVO> adminMessages(MessageAdminQueryDTO query) {
        // 1. 核对后台查询权限和时间范围
        long actor = requireAdmin("query");
        boolean rootOnly = query.getParentId() != null;
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);
        // 2. 分页查询并补充用户徽章
        IPage<MessageRow> page = messageMapper.adminPage(new Page<>(query.getPage(), query.getPageSize()),
                IdUtils.parse(query.getUserId()), query.getStatus(), query.getIsSecret(), begin, end, rootOnly);
        applyBadges(page.getRecords());
        IPage<MessagePrivateVO> result = page.convert(row -> privateView(row, actor));
        return PageResult.from(result);
    }

    /**
     * 查询主记录及整组回复，只加载当前会话树与当前页正文；未传页码时定位选中的记录。
     *
     * @param id 留言 ID
     * @param query 回复分页条件
     * @return 根留言及分页回复
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DiscussionConversationVO<MessagePrivateVO> conversation(long id, DiscussionConversationQueryDTO query) {
        // 1. 在权限范围内定位目标留言，从所属会话树计算回复页。
        long actor = requireAdmin("query");
        MessageRow target = required(messageMapper.scoped(id, null));
        List<MessageNode> nodes = messageMapper.treeNodes(resolveRootId(target));
        ConversationPage page = DiscussionLocationUtils.conversationPage(
                id, nodes, MessageNode::getMessageId, MessageNode::getParentId, query);
        if (page == null) {
            throw missing();
        }

        // 2. 根留言与本页回复一起查询身份标记，避免逐条查询。
        List<Long> replies = page.replyIds();
        List<MessageRow> rootRows = messageMapper.visibleRows(List.of(page.rootId()));
        List<MessageRow> replyRows = replies.isEmpty() ? List.of() : messageMapper.visibleRows(replies);
        List<MessageRow> allRows = new ArrayList<>(1 + replyRows.size());
        allRows.addAll(rootRows);
        allRows.addAll(replyRows);
        applyBadges(allRows);

        List<MessagePrivateVO> records = replyRows.stream().map(row -> privateView(row, actor)).toList();
        return new DiscussionConversationVO<>(privateView(rootRows.getFirst(), actor),
                page.page(), query.getPageSize(), page.total(), page.totalPages(), records);
    }

    /**
     * 根据 ID 查询后台留言及版本。
     *
     * @param id 留言 ID
     * @return 留言详情及其版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<MessagePrivateVO> adminDetail(long id) {
        long actor = requireAdmin("query");
        required(messageMapper.scoped(id, null));
        List<MessageRow> rows = messageMapper.visibleRows(List.of(id));
        applyBadges(rows);
        return profile(rows.getFirst(), actor);
    }

    /**
     * 在后台回复留言，锁后核对上级审核状态，回复继承私密限制。
     *
     * @param id 留言 ID
     * @param request 留言请求参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 已通过审核的后台回复
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.REPLY, target = "blog:message", permission = "blog:message:review", targetIdArgument = 0)
    @RateLimit(value = "message-reply", limit = 10, dimension = RateLimit.Dimension.USER)
    @CacheEvict(cacheNames = CacheNames.MESSAGES, allEntries = true)
    public MessagePrivateVO replyAdmin(long id, MessageEditDTO request, String ip, String userAgent) {
        // 1. 后台回复也要检查开关和全部上级留言，管理员身份不能放宽私密范围。
        long actor = lockAdminActor("review");
        JsonNode policy = policy(lockConfig());
        requireAdmin("review");
        requireEnabled(policy);
        List<BlogMessage> path = lockPath(id, "review", true);
        requireReplyable(path, actor, true);

        // 2. 作者取实际操作人，保留上级留言的私密限制，后台回复直接设为审核通过并记录根留言 ID。
        BlogMessage row = BlogMessage.builder()
                .userId(actor)
                .parentId(id)
                .rootId(path.getFirst().getMessageId())
                .content(request.getContent())
                .contentFormat(request.getContentFormat())
                .notifyReply(request.getNotifyReply())
                .isSecret(secret(path) ? 1 : 0)
                .status(StatusConstant.REVIEW_APPROVED)
                .location(ipLocationResolver.getIpLocation(ip))
                .userAgentOs(UserAgentUtils.operatingSystem(userAgent))
                .userAgentBrowser(UserAgentUtils.browser(userAgent))
                .build();

        // 3. 保存回复和图片引用，登记提交后的通知。
        saveMessage(row);

        MessageRow created = messageMapper.scoped(row.getMessageId(), null);
        return privateView(required(created), actor);
    }

    /** 留言和图片引用一起保存，审核通过后才登记提交后的通知。 */
    private void saveMessage(BlogMessage row) {
        messageMapper.insert(row);
        fileReferences.images("MESSAGE", row.getMessageId(), row.getContent());
        if (row.getStatus() == StatusConstant.REVIEW_APPROVED) {
            subscriptionNotifier.afterMessageApproved(row.getMessageId());
        }
    }

    /**
     * 审核或删除留言前，锁住配置和全部上级留言；关闭留言开关后，仍允许管理历史留言。
     */
    private List<BlogMessage> lockAdmin(long id, String operation) {
        lockAdminActor(operation);
        lockConfig();
        requireAdmin(operation);
        return lockPath(id, operation, true);
    }

    /** 锁前获取实际操作者，等锁后重新检查入口、操作和手机端查询权限。 */
    private long lockAdminActor(String operation) {
        long actor = requireAdmin(operation);
        userMapper.lockById(actor);
        requireAdmin(operation);
        return actor;
    }

    /**
     * 锁住目标留言和全部上级留言，回复关系不可改，从根到目标依次加锁，遇到循环或缺失记录时拒绝操作。
     */
    private List<BlogMessage> lockPath(Long id, String operation, boolean admin) {
        if (id == null) {
            return List.of();
        }

        // 1. 从目标向上查找根留言，遇到循环或缺失记录立即停止。
        List<Long> ids = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Long next = id;
        while (next != null) {
            if (!seen.add(next)) {
                throw conflict();
            }
            BlogMessage row = messageMapper.selectById(next);
            if (row == null) {
                throw missing();
            }
            ids.add(next);
            next = row.getParentId();
        }

        // 2. 从根到目标依次加锁，每次等锁后重新检查会话和权限。
        Collections.reverse(ids);
        List<BlogMessage> path = new ArrayList<>();
        for (long target : ids) {
            BlogMessage row = messageMapper.lockById(target);
            if (admin) {
                requireAdmin(operation);
            } else {
                requireMember(operation);
            }
            if (row == null) {
                throw missing();
            }
            path.add(row);
        }
        return path;
    }

    /**
     * 检查留言能否回复，直接复用已锁定的祖先链做可见性校验，不再全表查询；后台也不能回复待审或驳回的目标。
     */
    private void requireReplyable(List<BlogMessage> path, long actor, boolean admin) {
        if (CollUtil.isEmpty(path)) {
            return;
        }
        // 1. 前台先按读者身份检查整条链，隐藏无权读取的私密留言。
        if (!admin && !visiblePath(path, actor)) {
            throw missing();
        }

        // 2. 前后台都只能回复整条链已审核通过的留言。
        if (path.stream().anyMatch(row -> row.getStatus() != StatusConstant.REVIEW_APPROVED)) {
            throw conflict();
        }
    }

    /** 使用锁内读取的上级和目标留言检查可见性，不再查询其他分支。 */
    private boolean visiblePath(List<BlogMessage> path, long actor) {
        // 1. 将路径转换为按编号索引的节点
        Map<Long, MessageNode> chain = new HashMap<>(path.size());
        for (BlogMessage row : path) {
            chain.put(row.getMessageId(), MessageNode.builder()
                    .messageId(row.getMessageId())
                    .userId(row.getUserId())
                    .parentId(row.getParentId())
                    .rootId(row.getRootId())
                    .status(row.getStatus())
                    .isSecret(row.getIsSecret())
                    .createTime(row.getCreateTime())
                    .build());
        }
        // 2. 按留言可见性规则检查整条路径
        return MessageVisibilityPolicy.visible(path.getLast().getMessageId(), chain, actor);
    }

    /**
     * 判断留言是否私密，只要有上级留言是私密的，客户端传 0 也不能改为公开。
     */
    private boolean secret(List<BlogMessage> path) {
        return path.stream().anyMatch(row -> row.getIsSecret() == ContentConstant.MESSAGE_SECRET);
    }

    /**
     * 读取留言配置，与后台维护使用同一条记录，不另加缓存。
     */
    private BlogSiteConfig lockConfig() {
        BlogSiteConfig row = siteConfigMapper.lockByKey(SiteConfigKeys.MESSAGE);
        if (row == null) {
            throw unavailable();
        }
        return row;
    }

    /**
     * 解析留言开关和审核设置，配置异常时拒绝新增。
     */
    private JsonNode policy(BlogSiteConfig row) {
        return DiscussionConfigPolicy.parse(row, jsonMapper, CommunityMessages.MESSAGE_CONFIG_UNAVAILABLE);
    }

    /**
     * 检查留言开关，关闭时禁止新增和回复。
     */
    private void requireEnabled(JsonNode policy) {
        if (!policy.get(SiteConfigKeys.ENABLED).asBoolean()) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT,
                    CommunityMessages.MESSAGES_CLOSED);
        }
    }

    /**
     * 核对原会话、账号状态和指定的留言权限。
     */
    private long requireMember(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        if (operation != null) {
            authorizationProvider.requireScope(actor, "blog:message:" + operation);
        }
        return actor;
    }

    /**
     * 检查后台入口和本次操作的 ALL 权限，手机审核还需全站查询权限。
     */
    private long requireAdmin(String operation) {
        long actor = adminGuard.requireAll("blog:message:" + operation);
        // 手机审核和站长回复都要求能查询全部留言，锁后也要复核。
        if ("review".equals(operation) && SessionManager.isMobileToken(sessionManager.currentToken())
                && !AuthConstant.SCOPE_ALL.equals(authorizationProvider.requireScope(actor, "blog:message:query"))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN,
                    CommunityMessages.VIEW_ALL_MESSAGES_FORBIDDEN);
        }
        return actor;
    }

    /**
     * 删除留言及全部子回复，仅加载所属会话树节点，锁住待删留言并重新检查权限后从子回复向父留言依次删除。
     */
    private void deleteTree(long id, long rootId, boolean own) {
        // 1. 在当前会话中收集目标留言和全部子回复。
        Map<Long, List<Long>> children = new HashMap<>();
        for (MessageNode node : messageMapper.treeNodes(rootId)) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMessageId());
        }
        List<Long> ids = new ArrayList<>();
        ids.add(id);
        for (int index = 0; index < ids.size(); index++) {
            ids.addAll(children.getOrDefault(ids.get(index), List.of()));
        }

        // 2. 先锁父留言再锁子回复，逐条复核删除权限。
        for (long target : ids) {
            messageMapper.lockById(target);
            if (own) {
                requireMember("deleteOwn");
            } else {
                requireAdmin("moderate");
            }
        }

        // 3. 从末层回复开始删除，逐条清理图片引用。
        for (long target : ids.reversed()) {
            messageMapper.deleteById(target);
            fileReferences.clear("MESSAGE", target);
        }
    }

    /**
     * 解析留言所属会话的顶层根留言 ID，根留言返回自身 ID。
     */
    private static long resolveRootId(BlogMessage row) {
        return row.getRootId() != null ? row.getRootId() : row.getMessageId();
    }

    /**
     * 按页批量查询并回填留言作者的站内作者/管理员徽标，替代逐行关联子查询。
     */
    private void applyBadges(List<MessageRow> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        // 1. 批量查询去重后的用户徽章
        Set<Long> userIds = new HashSet<>();
        for (MessageRow row : rows) {
            userIds.add(row.getUserId());
        }
        Map<Long, DiscussionBadge> badges = new HashMap<>();
        for (DiscussionBadge badge : authorizationMapper.discussionBadgesByUsers(userIds)) {
            badges.put(badge.getUserId(), badge);
        }
        // 2. 将徽章回填到对应留言
        for (MessageRow row : rows) {
            DiscussionBadge badge = badges.get(row.getUserId());
            row.setSiteAuthor(badge != null && badge.isSiteAuthor());
            row.setSiteAdmin(badge != null && badge.isSiteAdmin());
        }
    }

    /**
     * 计算留言版本，不包含昵称、头像和审计时间。
     */
    private String revision(BlogMessage row) {
        List<Object> fields = Arrays.asList(row.getUserId(), row.getParentId(), row.getContent(), row.getContentFormat(),
                row.getIsSecret(), row.getNotifyReply(), row.getStatus(), row.getEditedAt());
        return RevisionUtils.formatDigest(jsonMapper.writeValueAsString(fields));
    }

    /**
     * 整理本人留言资料，复用公开响应中的已处理字段，额外返回回复通知设置。
     */
    private MessagePrivateVO privateView(MessageRow row, Long viewer) {
        return privateView(row, viewer, null, null);
    }

    /**
     * 组装留言响应，跳转位置仅由本人列表计算。
     */
    private MessagePrivateVO privateView(MessageRow row, Long viewer, Long rootParentId, Integer page) {
        MessagePublicVO value = publicView(row, viewer);
        return MessagePrivateVO.builder()
                .messageId(value.getMessageId())
                .parentId(value.getParentId())
                .author(value.getAuthor())
                .content(value.getContent())
                .htmlContent(value.getHtmlContent())
                .contentFormat(value.getContentFormat())
                .isSecret(value.getIsSecret())
                .status(value.getStatus())
                .editedAt(value.getEditedAt())
                .isOwn(value.isOwn())
                .createTime(value.getCreateTime())
                .updateTime(value.getUpdateTime())
                .notifyReply(row.getNotifyReply())
                .location(value.getLocation())
                .userAgentOs(value.getUserAgentOs())
                .userAgentBrowser(value.getUserAgentBrowser())
                .hasChildren(row.getHasChildren())
                .replyTarget(row.getReplyToContent() == null ? null : value.getReplyTarget())
                .siteAuthor(value.isSiteAuthor())
                .siteAdmin(value.isSiteAdmin())
                .rootParentId(rootParentId)
                .page(page)
                .build();
    }

    /**
     * 组装留言展示内容，纯文本转义并保留换行。
     */
    private MessagePublicVO publicView(MessageRow row, Long viewer) {
        // 1. 根据正文格式生成展示内容
        String content = row.getContent();
        int format = row.getContentFormat();
        String html = format == ContentConstant.MESSAGE_MARKDOWN
                ? MarkdownUtils.toHtml(content)
                : "<p>" + content.replace("&", "&amp;").replace("<", "&lt;")
                        .replace(">", "&gt;").replace("\n", "<br>\n") + "</p>";
        // 2. 组装公开字段和回复信息
        return MessagePublicVO.builder()
                .messageId(row.getMessageId())
                .parentId(row.getParentId())
                .author(ArticlePublicVO.Author.builder()
                        .userId(row.getUserId())
                        .nickname(row.getAuthorNickname())
                        .avatar(row.getAuthorAvatar())
                        .build())
                .content(content)
                .htmlContent(html)
                .contentFormat(format)
                .isSecret(row.getIsSecret())
                .status(row.getStatus())
                .editedAt(row.getEditedAt())
                .isOwn(Objects.equals(viewer, row.getUserId()))
                .createTime(row.getCreateTime())
                .updateTime(row.getUpdateTime())
                .location(row.getLocation())
                .userAgentOs(row.getUserAgentOs())
                .userAgentBrowser(row.getUserAgentBrowser())
                .replyCount(row.getReplyCount())
                .replyTarget(row.getParentId() == null ? null : DiscussionReplyTargetVO.builder()
                        .nickname(row.getReplyToNickname())
                        .content(row.getReplyToContent())
                        .build())
                .replyable(row.getReplyable() == null ? row.getStatus() == StatusConstant.REVIEW_APPROVED : row.getReplyable())
                .siteAuthor(row.isSiteAuthor())
                .siteAdmin(row.isSiteAdmin())
                .build();
    }

    /**
     * 返回当前留言资料及对应版本。
     */
    private ResourceVersion<MessagePrivateVO> profile(MessageRow row, Long viewer) {
        return new ResourceVersion<>(privateView(row, viewer), revision(row));
    }

    /**
     * 检查留言是否存在，必须先由 SQL 限制归属范围。
     */
    private MessageRow required(MessageRow row) {
        if (row == null) {
            throw missing();
        }
        return row;
    }

    /**
     * 统一返回留言不存在，避免透露私密或隐藏留言。
     */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                CommunityMessages.MESSAGE_NOT_FOUND);
    }

    /**
     * 返回留言状态冲突错误。
     */
    private BusinessException conflict() {
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT,
                CommunityMessages.INVALID_MESSAGE_STATE);
    }

    /**
     * 返回留言配置不可用的错误，隐藏配置内容。
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE,
                CommunityMessages.MESSAGE_CONFIG_UNAVAILABLE);
    }

    /**
     * 批量审核留言，同批通过的上级留言可供下级回复通过检查；未选中的上级尚未通过时，整批拒绝通过。
     *
     * @param items 目标留言 ID 和对应版本
     * @param status 目标审核状态
     * @return 按请求顺序排列的审核后版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_REVIEW, target = "blog:message", permission = "blog:message:review")
    @CacheEvict(cacheNames = CacheNames.MESSAGES, allEntries = true)
    public BatchVersionsVO reviewBatch(List<BatchItemDTO> items, int status) {
        // 1. 记录本批选中的留言，允许上级留言和回复一起通过审核。
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        Set<Long> selected = new HashSet<>();
        for (BatchItemDTO item : items) {
            selected.add(IdUtils.parse(item.getId()));
        }

        // 2. 按 ID 升序处理目标，锁住上级和目标留言，核对版本及未选中上级的审核状态。
        Map<Long, MessageRow> rows = new HashMap<>();
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            List<BlogMessage> path = lockAdmin(id, "review");
            MessageRow row = required(messageMapper.scoped(id, null));
            RevisionUtils.check(revision(row), item.getRevision());
            if (status == StatusConstant.REVIEW_APPROVED) {
                checkParents(path, selected);
            }
            rows.put(id, row);
        }

        // 3. 整批通过后写入状态，仅为本次转为通过的留言登记提交后的通知。
        Map<Long, String> versions = new HashMap<>();
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            MessageRow row = rows.get(id);
            boolean approved = row.getStatus() != StatusConstant.REVIEW_APPROVED && status == StatusConstant.REVIEW_APPROVED;
            if (row.getStatus() != status) {
                row.setStatus(status);
                messageMapper.change(row, null);
            }
            if (approved) {
                subscriptionNotifier.afterMessageApproved(id);
            }
            MessageRow updated = required(messageMapper.scoped(id, null));
            versions.put(id, revision(updated));
        }
        return BatchUtils.versions(items, versions);
    }

    /** 未通过的上级必须在本批同时通过，不能单独放行其回复。 */
    private void checkParents(List<BlogMessage> path, Set<Long> selected) {
        for (BlogMessage parent : path.subList(0, path.size() - 1)) {
            if (parent.getStatus() != StatusConstant.REVIEW_APPROVED && !selected.contains(parent.getMessageId())) {
                throw conflict();
            }
        }
    }

    /**
     * 批量删除留言，先检查所有选中的记录，再删除这些留言及其子回复；保留未选中的上级和同级留言。
     *
     * @param ids 留言 ID 列表
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:message", permission = "blog:message:moderate")
    @CacheEvict(cacheNames = CacheNames.MESSAGES, allEntries = true)
    public void deleteBatch(List<String> ids) {
        // 1. 按 ID 升序检查目标，锁住各自的上级留言和目标留言。
        List<Long> sorted = BatchUtils.ids(ids);
        Map<Long, Long> roots = new HashMap<>();
        for (long id : sorted) {
            List<BlogMessage> path = lockAdmin(id, "moderate");
            required(messageMapper.scoped(id, null));
            roots.put(id, path.getFirst().getMessageId());
        }

        // 2. 父子混选时，跳过已随父留言删除的回复。
        for (long id : sorted) {
            if (messageMapper.selectById(id) != null) {
                deleteTree(id, roots.get(id), false);
            }
        }
    }
}
