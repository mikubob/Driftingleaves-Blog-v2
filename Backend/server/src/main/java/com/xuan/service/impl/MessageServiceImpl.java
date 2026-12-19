package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.annotation.RateLimit;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.constant.StatusConstant;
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
import com.xuan.integration.CaptchaStore;
import com.xuan.integration.IpLocationResolver;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.AuthorizationMapper.DiscussionBadge;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.MessageMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.MessageRow;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IMessageService;
import com.xuan.service.IUserService;
import com.xuan.support.DiscussionConfig;
import com.xuan.support.DiscussionVisibility;
import com.xuan.support.FileReferences;
import com.xuan.support.SubscriptionNotifier;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.DiscussionLocationUtils.ConversationPage;
import com.xuan.utils.DiscussionLocationUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.IpUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.utils.UserAgentUtils;
import com.xuan.vo.ArticlePublicVO;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 留言服务实现类，管理留言、回复和审核。
 * 写入时先锁操作者和配置，再从根留言锁到目标留言。留言和图片引用一起提交，通知在提交后发送。
 */
@Service
@RequiredArgsConstructor
public class MessageServiceImpl extends ServiceImpl<MessageMapper, BlogMessage> implements IMessageService {

    private static final int PUBLIC_ROOT_PAGE_SIZE = 10;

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
    @Cacheable(cacheNames = CacheConstant.MESSAGES, key = "'home'",
            condition = "#p0.page == 1 && #p0.pageSize == 10 && #p0.parentId == null && @sessionManager.currentToken() == null")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MessagePublicVO> publicMessages(MessagePublicQueryDTO query) {
        Long viewer = sessionManager.currentToken() == null ? null : requireMember(null);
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
        IPage<BlogMessage> rootPage = messageMapper.visibleRootPage(
                new Page<>(query.getPage(), query.getPageSize()), viewer);
        List<BlogMessage> roots = rootPage.getRecords();
        if (roots.isEmpty()) {
            return new PageResult<>(query.getPage(), query.getPageSize(),
                    Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), List.of());
        }

        // 2. 批量加载本页留言的回复
        List<Long> rootIds = roots.stream().map(BlogMessage::getMessageId).toList();
        List<BlogMessage> nodes = new ArrayList<>(roots);
        nodes.addAll(messageMapper.nodesByRoots(rootIds));

        // 3. 计算回复数并组装当前页
        TreeMetrics metrics = analyzeTree(nodes, DiscussionVisibility.index(nodes), viewer);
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
        List<BlogMessage> nodes = rootId == parent ? messageMapper.treeNodes(rootId)
                : messageMapper.publicReplyBranch(rootId, parent);
        Map<Long, BlogMessage> index = DiscussionVisibility.index(nodes);
        if (!DiscussionVisibility.visible(parent, index, viewer)) {
            throw missing();
        }

        // 2. 从可见回复中筛出目标分支，按原查询顺序分页。
        TreeMetrics metrics = analyzeTree(nodes, index, viewer);
        List<Long> selected = new ArrayList<>(metrics.children().getOrDefault(parent, List.of()));
        for (int position = 0; position < selected.size(); position++) {
            selected.addAll(metrics.children().getOrDefault(selected.get(position), List.of()));
        }
        Set<Long> selectedIds = new HashSet<>(selected);
        List<Long> visible = nodes.stream().map(BlogMessage::getMessageId).filter(selectedIds::contains).toList();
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
    private TreeMetrics analyzeTree(List<BlogMessage> nodes, Map<Long, BlogMessage> index, Long viewer) {
        // 1. 建立留言父子索引
        Map<Long, List<Long>> children = new HashMap<>();
        for (BlogMessage node : nodes) {
            if (DiscussionVisibility.visible(node.getMessageId(), index, viewer)) {
                children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMessageId());
            }
        }
        // 2. 按层展开并标记允许回复的节点
        List<Long> ordered = new ArrayList<>(children.getOrDefault(null, List.of()));
        Set<Long> replyable = new HashSet<>();
        for (int position = 0; position < ordered.size(); position++) {
            BlogMessage node = index.get(ordered.get(position));
            if (node.getStatus() == StatusConstant.REVIEW_APPROVED
                    && (node.getParentId() == null || replyable.contains(node.getParentId()))) {
                replyable.add(node.getMessageId());
            }
            ordered.addAll(children.getOrDefault(node.getMessageId(), List.of()));
        }
        // 3. 从叶节点向上汇总回复数
        Map<Long, Long> replyCounts = new HashMap<>();
        for (int position = ordered.size() - 1; position >= 0; position--) {
            BlogMessage node = index.get(ordered.get(position));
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
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public MessagePrivateVO create(MessageCreateDTO request, String ip, String userAgent) {
        // 1. 锁住用户和留言开关，每次等待结束后重新检查原会话与权限。
        long actor = requireMember("create");
        userMapper.lockById(actor);
        requireMember("create");
        JsonNode policy = policy(lockConfig());
        requireMember("create");
        requireEnabled(policy);

        // 2. 按主键升序锁定父留言及其上级，确认可以回复，并保留全部上级留言的私密限制。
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
        boolean reviewRequired = policy.get(SiteConfigConstant.REVIEW_REQUIRED).asBoolean()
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
        List<BlogMessage> nodes = messageMapper.treeNodesByRoots(rootIds);
        Map<Long, BlogMessage> index = DiscussionVisibility.index(nodes);

        // 2. 仅对当前页中已通过审核且可见的根留言按索引统计前台页码。
        Map<Long, Integer> rootPages = new HashMap<>();
        IPage<MessagePrivateVO> records = result.convert(row -> {
            long rootId = resolveRootId(row);
            Integer page = null;
            if (row.getStatus() == StatusConstant.REVIEW_APPROVED
                    && DiscussionVisibility.visible(row.getMessageId(), index, actor)) {
                page = rootPages.computeIfAbsent(rootId, id -> {
                    BlogMessage rootNode = index.get(id);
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
     * 根据 ID 查询本人留言。
     *
     * @param id 留言 ID
     * @return 本人留言
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MessagePrivateVO ownDetail(long id) {
        long actor = requireMember(null);
        MessageRow row = required(messageMapper.scoped(id, actor));
        return privateView(row, actor);
    }

    /**
     * 根据 ID 删除本人留言及全部子回复。
     *
     * @param id 留言 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public void deleteOwn(long id) {
        // 1. 锁住本人账号和留言配置，确认目标属于本人。
        long actor = requireMember("deleteOwn");
        userMapper.lockById(actor);
        requireMember("deleteOwn");
        lockConfig();
        requireMember("deleteOwn");
        required(messageMapper.scoped(id, actor));

        // 2. 锁住上级和待删分支，再复核归属。
        MessageBatch batch = lockConversations(List.of(id), "deleteOwn", false, true);
        required(messageMapper.scoped(id, actor));
        deleteMessages(batch.targets());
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
        List<BlogMessage> nodes = messageMapper.treeNodes(resolveRootId(target));
        ConversationPage page = DiscussionLocationUtils.conversationPage(
                id, nodes, BlogMessage::getMessageId, BlogMessage::getParentId,
                query.getPage(), query.getPageSize());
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
     * 根据 ID 查询后台留言。
     *
     * @param id 留言 ID
     * @return 留言详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MessagePrivateVO adminDetail(long id) {
        long actor = requireAdmin("query");
        required(messageMapper.scoped(id, null));
        List<MessageRow> rows = messageMapper.visibleRows(List.of(id));
        applyBadges(rows);
        return privateView(rows.getFirst(), actor);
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
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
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

    /** 锁前获取实际操作者，等锁后重新检查入口、操作和手机端查询权限。 */
    private long lockAdminActor(String operation) {
        long actor = requireAdmin(operation);
        userMapper.lockById(actor);
        requireAdmin(operation);
        return actor;
    }

    /**
     * 锁住目标留言和全部上级留言，回复关系不可改，按主键升序加锁，遇到循环或缺失记录时拒绝操作。
     */
    private List<BlogMessage> lockPath(Long id, String operation, boolean admin) {
        if (id == null) {
            return List.of();
        }

        MessageBatch batch = lockConversations(List.of(id), operation, admin, false);
        List<BlogMessage> path = new ArrayList<>();
        while (id != null) {
            BlogMessage row = batch.rows().get(id);
            path.add(row);
            id = row.getParentId();
        }
        return path.reversed();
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
        return DiscussionVisibility.visible(path.getLast().getMessageId(), DiscussionVisibility.index(path), actor);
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
        BlogSiteConfig row = siteConfigMapper.lockByKey(SiteConfigConstant.MESSAGE);
        if (row == null) {
            throw unavailable();
        }
        return row;
    }

    /**
     * 解析留言开关和审核设置，配置异常时拒绝新增。
     */
    private JsonNode policy(BlogSiteConfig row) {
        return DiscussionConfig.parse(row, jsonMapper, MessageConstant.MESSAGE_CONFIG_UNAVAILABLE);
    }

    /**
     * 检查留言开关，关闭时禁止新增和回复。
     */
    private void requireEnabled(JsonNode policy) {
        if (!policy.get(SiteConfigConstant.ENABLED).asBoolean()) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.MESSAGES_CLOSED);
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
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN,
                    MessageConstant.VIEW_ALL_MESSAGES_FORBIDDEN);
        }
        return actor;
    }

    /** 同一事务内删除选中分支及其图片引用。 */
    private void deleteMessages(List<Long> ids) {
        messageMapper.deleteByIds(ids);
        fileReferences.clearBatch("MESSAGE", ids);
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
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                MessageConstant.MESSAGE_NOT_FOUND);
    }

    /**
     * 返回留言状态冲突错误。
     */
    private BusinessException conflict() {
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                MessageConstant.INVALID_MESSAGE_STATE);
    }

    /**
     * 返回留言配置不可用的错误，隐藏配置内容。
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                MessageConstant.MESSAGE_CONFIG_UNAVAILABLE);
    }

    /**
     * 批量审核留言，同批通过的上级留言可供下级回复通过检查；未选中的上级尚未通过时，整批拒绝通过。
     *
     * @param items 选中的记录 ID
     * @param status 目标审核状态
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_REVIEW, target = "blog:message", permission = "blog:message:review")
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public void reviewBatch(List<String> items, int status) {
        List<Long> ids = BatchUtils.ids(items);
        Map<Long, BlogMessage> locked = lockBatch(ids, "review", false).rows();
        Set<Long> selected = new HashSet<>(ids);
        List<Long> changed = new ArrayList<>();
        for (long id : ids) {
            BlogMessage row = locked.get(id);
            if (status == StatusConstant.REVIEW_APPROVED) {
                checkParents(row, locked, selected);
            }
            if (row.getStatus() != status) {
                changed.add(id);
            }
        }
        if (!changed.isEmpty()) {
            messageMapper.review(changed, status);
            if (status == StatusConstant.REVIEW_APPROVED) {
                changed.forEach(subscriptionNotifier::afterMessageApproved);
            }
        }
    }

    /** 未通过的上级须同时通过，私密分支不能放行公开回复。 */
    private void checkParents(BlogMessage row, Map<Long, BlogMessage> locked, Set<Long> selected) {
        for (Long id = row.getParentId(); id != null; ) {
            BlogMessage parent = locked.get(id);
            if (parent.getStatus() != StatusConstant.REVIEW_APPROVED && !selected.contains(id)) {
                throw conflict();
            }
            if (parent.getIsSecret() == ContentConstant.MESSAGE_SECRET
                    && row.getIsSecret() != ContentConstant.MESSAGE_SECRET) {
                throw conflict();
            }
            id = parent.getParentId();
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
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public void deleteBatch(List<String> ids) {
        deleteMessages(lockBatch(BatchUtils.ids(ids), "moderate", true).targets());
    }

    private record MessageBatch(Map<Long, BlogMessage> rows, List<Long> targets) {
    }

    /** 操作者和配置先于会话加锁。 */
    private MessageBatch lockBatch(List<Long> ids, String operation, boolean delete) {
        userMapper.lockById(requireAdmin(operation));
        lockConfig();
        return lockConversations(ids, operation, true, delete);
    }

    /** 配置锁内按会话读取不可变的父子关系，去重后统一加锁。 */
    private MessageBatch lockConversations(List<Long> ids, String operation, boolean admin, boolean delete) {
        List<Long> roots = messageMapper.roots(ids);
        if (roots.isEmpty()) {
            throw missing();
        }
        Map<Long, Long> parents = new HashMap<>();
        Map<Long, List<Long>> children = new HashMap<>();
        for (BlogMessage node : messageMapper.treeNodesByRoots(roots)) {
            parents.put(node.getMessageId(), node.getParentId());
            if (delete) {
                children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMessageId());
            }
        }
        Set<Long> targets = new TreeSet<>();
        for (Long id : ids) {
            Set<Long> path = new HashSet<>();
            while (id != null && !targets.contains(id)) {
                if (!parents.containsKey(id)) {
                    throw missing();
                }
                if (!path.add(id)) {
                    throw conflict();
                }
                id = parents.get(id);
            }
            targets.addAll(path);
        }
        List<Long> branches = delete ? BatchUtils.branches(ids, children) : ids;
        targets.addAll(branches);
        List<BlogMessage> rows = messageMapper.lockBatch(List.copyOf(targets));
        if (admin) {
            requireAdmin(operation);
        } else {
            requireMember(operation);
        }
        if (rows.size() != targets.size()) {
            throw missing();
        }
        Map<Long, BlogMessage> locked = new HashMap<>();
        for (BlogMessage row : rows) {
            if (!Objects.equals(row.getParentId(), parents.get(row.getMessageId()))) {
                throw conflict();
            }
            locked.put(row.getMessageId(), row);
        }
        return new MessageBatch(locked, branches);
    }
}
