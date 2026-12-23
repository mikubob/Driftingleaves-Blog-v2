package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.dto.MessageAdminQueryDTO;
import com.xuan.dto.MessageCreateDTO;
import com.xuan.dto.MessageEditDTO;
import com.xuan.dto.MessageOwnQueryDTO;
import com.xuan.dto.MessageRow;
import com.xuan.entity.BlogMessage;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.AuthorizationMapper.DiscussionBadge;
import com.xuan.mapper.MessageMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.service.EmailService;
import com.xuan.service.ICaptchaService;
import com.xuan.service.IMessageService;
import com.xuan.service.IUserService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.DiscussionLocationUtils;
import com.xuan.utils.DiscussionLocationUtils.ConversationPage;
import com.xuan.utils.DiscussionUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.IpLocationResolver;
import com.xuan.utils.IpUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.utils.SessionUtils;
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
 * 留言服务实现类
 * 按会话加载留言与回复，处理私密内容的可见范围、审核及提交后的邮件通知。
 */
@Service
@RequiredArgsConstructor
public class MessageServiceImpl implements IMessageService {

    /**
     * 前台公开根留言默认每页展示条数，用于计算本人留言在前台的跳转页码
     */
    private static final int PUBLIC_ROOT_PAGE_SIZE = 10;

    /**
     * 留言数据访问层，负责留言分页、会话树节点加载、审核与批量删除操作
     */
    private final MessageMapper messageMapper;

    /**
     * 授权数据访问层，用于按页批量查询留言作者的站内作者与管理员身份徽标
     */
    private final AuthorizationMapper authorizationMapper;

    /**
     * 站点配置数据访问层，用于读取留言功能开关与审核策略配置
     */
    private final SiteConfigMapper siteConfigMapper;

    /**
     * 用户服务，用于校验并获取当前登录会员 ID
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于读取当前 Token、校验会话活跃度与识别移动端会话
     */
    private final SessionUtils sessionUtils;

    /**
     * 权限提供器，用于查询角色列表与校验留言相关数据权限范围
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 后台权限守卫，用于校验留言后台查询、审核与管理全量权限
     */
    private final AdminGuard adminGuard;

    /**
     * 邮件通知服务，用于在留言审核通过且事务提交后异步发送回复通知
     */
    private final EmailService emailService;

    /**
     * JSON 序列化工具，用于解析站点配置中的留言策略 JSON
     */
    private final JsonMapper jsonMapper;

    /**
     * IP 归属地解析器，用于根据客户端 IP 解析并记录留言地区信息
     */
    private final IpLocationResolver ipLocationResolver;

    /**
     * 验证码服务，用于在前台发表留言前在事务外核验算术验证码
     */
    private final ICaptchaService captchaService;

    /**
     * 认证配置属性，用于读取可信代理配置以解析客户端真实 IP
     */
    private final AuthProperties authProperties;

    /**
     * 留言服务自身延迟代理，用于从事务外入口安全切入带事务与缓存注解的方法
     */
    private final ObjectProvider<IMessageService> self;

    /**
     * 文件引用工具类，用于登记与批量清理留言正文中的站内图片引用
     */
    private final FileUrlUtils fileUrls;

    /**
     * 校验算术验证码并发表留言
     * 先在事务外核验验证码并提取可信客户端 IP 与 User-Agent，再通过服务代理进入写事务落库
     *
     * @param request 留言创建参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建留言私密视图
     */
    @Override
    public MessagePrivateVO createWithCaptcha(MessageCreateDTO request, HttpServletRequest httpRequest) {
        captchaService.verifyArithmetic(httpRequest.getHeader("X-Captcha-Id"), httpRequest.getHeader("X-Captcha-Code"));
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        return self.getObject().create(request, clientIp, userAgent);
    }

    /**
     * 在后台回复指定留言
     * 先解析可信客户端 IP 与 User-Agent，再通过服务代理进入写事务落库并记录审计日志
     *
     * @param id 目标留言 ID
     * @param request 回复内容参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建后台回复视图
     */
    @Override
    public MessagePrivateVO replyAdmin(long id, MessageEditDTO request, HttpServletRequest httpRequest) {
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        return self.getObject().replyAdmin(id, request, clientIp, userAgent);
    }

    /**
     * 分页查询当前读者可见的公开根留言或指定父留言下的回复分支
     * 未登录访问首页第一页默认大小时命中留言缓存
     *
     * @param query 分页与父留言筛选条件
     * @return 当前读者可见的留言分页结果
     */
    @Override
    @Cacheable(cacheNames = CacheConstant.MESSAGES, key = "'home'",
            condition = "#p0.page == 1 && #p0.pageSize == 10 && #p0.parentId == null && @sessionUtils.currentToken() == null")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MessagePublicVO> publicMessages(DiscussionPublicQueryDTO query) {
        Long viewer = sessionUtils.currentToken() == null ? null : requireMember(null);
        Long parent = IdUtils.parse(query.getParentId());
        if (parent == null) {
            return loadPublicRoots(query, viewer);
        }
        return loadPublicReplies(query, parent, viewer);
    }

    /**
     * 分页查询顶层可见根留言
     * 仅按当前页根留言 ID 批量加载关联回复树，用于在内存中统计可见回复数与可回复状态
     *
     * @param query 分页查询条件
     * @param viewer 当前查看者用户 ID，未登录访客为 null
     * @return 公开根留言分页结果
     */
    private PageResult<MessagePublicVO> loadPublicRoots(DiscussionPublicQueryDTO query, Long viewer) {
        // 1. 先分页查询当前读者可见的顶层根留言
        IPage<BlogMessage> rootPage = messageMapper.visibleRootPage(
                new Page<>(query.getPage(), query.getPageSize()), viewer);
        List<BlogMessage> roots = rootPage.getRecords();
        if (roots.isEmpty()) {
            return new PageResult<>(query.getPage(), query.getPageSize(),
                    Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), List.of());
        }

        // 2. 仅按本页根留言 ID 批量加载其所属回复节点
        List<Long> rootIds = roots.stream().map(BlogMessage::getMessageId).toList();
        List<BlogMessage> nodes = new ArrayList<>(roots);
        nodes.addAll(messageMapper.nodesByRoots(rootIds));

        // 3. 分析回复树统计可见回复数与可回复标记，组装本页公开视图返回
        TreeMetrics metrics = analyzeTree(nodes, DiscussionUtils.index(nodes), viewer);
        List<MessagePublicVO> rows = publicRows(rootIds, metrics, viewer);
        return new PageResult<>(query.getPage(), query.getPageSize(),
                Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), rows);
    }

    /**
     * 按目标父留言所属的单一会话根加载相关树节点，校验父留言可见性后分页返回子回复
     *
     * @param query 分页查询条件
     * @param parent 目标父留言 ID
     * @param viewer 当前查看者用户 ID，未登录访客为 null
     * @return 目标父留言下可见回复的分页结果
     */
    private PageResult<MessagePublicVO> loadPublicReplies(DiscussionPublicQueryDTO query, long parent, Long viewer) {
        // 1. 查询父留言并加载所属会话树（或目标分支），校验父留言及全部上级的审核与私密可见性，不可见统一返回 404
        BlogMessage parentRow = messageMapper.selectById(parent);
        if (parentRow == null) {
            throw missing();
        }
        long rootId = resolveRootId(parentRow);
        List<BlogMessage> nodes = rootId == parent ? messageMapper.treeNodes(rootId)
                : messageMapper.publicReplyBranch(rootId, parent);
        Map<Long, BlogMessage> index = DiscussionUtils.index(nodes);
        if (!DiscussionUtils.visible(parent, index, viewer)) {
            throw missing();
        }

        // 2. 从可见回复树中展开目标父节点下的全部后代，保持原查询顺序并截取当前页 ID
        TreeMetrics metrics = analyzeTree(nodes, index, viewer);
        List<Long> selected = new ArrayList<>(metrics.children().getOrDefault(parent, List.of()));
        for (int position = 0; position < selected.size(); position++) {
            selected.addAll(metrics.children().getOrDefault(selected.get(position), List.of()));
        }
        Set<Long> selectedIds = new HashSet<>(selected);
        List<Long> visible = nodes.stream().map(BlogMessage::getMessageId).filter(selectedIds::contains).toList();
        int from = Math.min(visible.size(), (query.getPage() - 1) * query.getPageSize());
        List<Long> ids = visible.subList(from, Math.min(visible.size(), from + query.getPageSize()));

        // 3. 仅查询本页回复的完整详情与徽标并封装分页结果
        List<MessagePublicVO> rows = publicRows(ids, metrics, viewer);
        return new PageResult<>(query.getPage(), query.getPageSize(), Integer.toString(visible.size()),
                Long.toString((visible.size() + (long) query.getPageSize() - 1) / query.getPageSize()), rows);
    }

    /**
     * 批量查询目标留言详情并回填身份徽标、可见回复数和可回复状态
     * 供根留言与回复分页共用，空页直接返回空列表避免无效查询
     *
     * @param ids 本页需要展示的留言 ID 列表
     * @param metrics 留言树可见性与回复计数分析结果
     * @param viewer 当前查看者用户 ID
     * @return 公开留言视图列表
     */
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

    /**
     * 基于已有节点索引分析留言树结构，按当前读者身份计算可见子节点、可回复节点及各节点累计回复数
     *
     * @param nodes 会话树留言节点列表
     * @param index 留言 ID 到节点的索引映射
     * @param viewer 当前查看者用户 ID
     * @return 包含可见子索引、可回复集合与累计回复数的分析结果
     */
    private TreeMetrics analyzeTree(List<BlogMessage> nodes, Map<Long, BlogMessage> index, Long viewer) {
        // 1. 过滤出对当前读者可见的节点，并按父留言 ID 建立邻接表
        Map<Long, List<Long>> children = new HashMap<>();
        for (BlogMessage node : nodes) {
            if (DiscussionUtils.visible(node.getMessageId(), index, viewer)) {
                children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMessageId());
            }
        }

        // 2. 自顶向下广度遍历，标记整条祖先链均已审核通过的可回复节点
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

        // 3. 自底向上逐层累加每个节点的可见后代回复总数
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
     * 留言树可见性与计数分析结果记录
     *
     * @param children 父留言 ID 到可见直接子留言 ID 列表的映射
     * @param replyable 允许继续回复的留言 ID 集合
     * @param replyCounts 留言 ID 到其可见累计回复数的映射
     */
    private record TreeMetrics(Map<Long, List<Long>> children, Set<Long> replyable, Map<Long, Long> replyCounts) {
    }

    /**
     * 发表前台留言或回复并清除公开留言缓存
     * 回复自动继承上级链的私密属性；管理员免审，其余按站点策略决定审核状态，审核通过的留言在事务提交后发送邮件通知
     *
     * @param request 留言创建参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 新发表留言的私密视图
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public MessagePrivateVO create(MessageCreateDTO request, String ip, String userAgent) {
        // 1. 校验当前登录会员及发布权限，读取并确认站点留言功能已开启
        long actor = requireMember("create");
        JsonNode policy = policy(loadConfig());
        requireEnabled(policy);

        // 2. 若为回复，加载完整祖先链并校验可见性与整条链的可回复状态
        List<BlogMessage> path = loadPath(request.getParentId());
        requireReplyable(path, actor, false);

        // 3. 组装留言实体：继承上级私密限制，管理员免审，补充属地与客户端环境信息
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

        // 4. 保存留言与图片引用，已审核通过时登记提交后通知，最后回查完整视图返回
        saveMessage(row);

        MessageRow created = messageMapper.scoped(row.getMessageId(), actor);
        return privateView(required(created), actor);
    }

    /**
     * 分页查询本人发表的留言及其在前台公开列表中的跳转定位
     * 仅加载当前页涉及的会话树节点与可见根留言排名，避免全表扫描
     *
     * @param query 分页与状态筛选条件
     * @return 包含根留言 ID 与前台页码定位信息的本人留言分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MessagePrivateVO> ownMessages(MessageOwnQueryDTO query) {
        // 1. 校验登录状态并分页查询当前会员发表的留言记录
        long actor = requireMember(null);
        IPage<MessageRow> result = messageMapper.messagePage(new Page<>(query.getPage(), query.getPageSize()),
                actor, query.getStatus(), null, null, null);
        if (result.getRecords().isEmpty()) {
            IPage<MessagePrivateVO> empty = result.convert(row -> privateView(row, actor));
            return PageResult.from(empty);
        }

        // 2. 仅加载当前页留言所属的会话树节点，构建索引判断每条留言对本人的前台可见性
        Set<Long> rootIds = new HashSet<>();
        for (MessageRow row : result.getRecords()) {
            rootIds.add(resolveRootId(row));
        }
        List<BlogMessage> nodes = messageMapper.treeNodesByRoots(rootIds);
        Map<Long, BlogMessage> index = DiscussionUtils.index(nodes);

        // 3. 仅为当前页中已审核通过且前台可见的留言按根留言排名计算跳转页码
        Map<Long, Integer> rootPages = new HashMap<>();
        IPage<MessagePrivateVO> records = result.convert(row -> {
            long rootId = resolveRootId(row);
            Integer page = null;
            if (row.getStatus() == StatusConstant.REVIEW_APPROVED
                    && DiscussionUtils.visible(row.getMessageId(), index, actor)) {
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
     * 根据 ID 删除本人留言及名下全部子回复，并清除公开留言缓存
     *
     * @param id 待删除的本人留言 ID
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public void deleteOwn(long id) {
        // 1. 校验当前会员身份、自删权限以及目标留言归属本人
        long actor = requireMember("deleteOwn");
        required(messageMapper.scoped(id, actor));

        // 2. 展开目标留言所在分支的全部子回复，统一删除并清理关联图片引用
        MessageBatch batch = loadConversations(List.of(id), true);
        deleteMessages(batch.targets());
    }

    /**
     * 分页查询后台留言列表
     * 支持按用户、状态、私密标记、时间区间筛选，并可指定仅查询根留言
     *
     * @param query 后台留言分页与筛选条件
     * @return 后台留言分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MessagePrivateVO> adminMessages(MessageAdminQueryDTO query) {
        // 1. 核对后台全量查询权限并解析校验起止时间范围
        long actor = requireAdmin("query");
        boolean rootOnly = query.getParentId() != null;
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);

        // 2. 执行分页查询，按页批量回填作者身份徽标并转换为视图
        IPage<MessageRow> page = messageMapper.adminPage(new Page<>(query.getPage(), query.getPageSize()),
                IdUtils.parse(query.getUserId()), query.getStatus(), query.getIsSecret(), begin, end, rootOnly);
        applyBadges(page.getRecords());
        IPage<MessagePrivateVO> result = page.convert(row -> privateView(row, actor));
        return PageResult.from(result);
    }

    /**
     * 查询指定留言所属会话的根留言与分页回复列表
     * 仅加载当前会话树与本页正文，未指定页码时自动定位到选中留言所在页
     *
     * @param id 目标留言 ID
     * @param query 回复分页查询条件
     * @return 包含根留言与分页回复的会话视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DiscussionConversationVO<MessagePrivateVO> conversation(long id, DiscussionConversationQueryDTO query) {
        // 1. 校验后台查询权限并定位目标留言，基于所属会话树计算目标回复页
        long actor = requireAdmin("query");
        MessageRow target = required(messageMapper.scoped(id, null));
        List<BlogMessage> nodes = messageMapper.treeNodes(resolveRootId(target));
        ConversationPage page = DiscussionLocationUtils.conversationPage(
                id, nodes, BlogMessage::getMessageId, BlogMessage::getParentId,
                query.getPage(), query.getPageSize());
        if (page == null) {
            throw missing();
        }

        // 2. 合并查询根留言与本页回复详情，统一批量回填身份徽标避免逐条查询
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
     * 根据 ID 查询后台单条留言详情
     *
     * @param id 留言 ID
     * @return 后台留言详情视图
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
     * 在后台回复留言并清除公开留言缓存
     * 校验留言开关与完整祖先链审核状态，继承上级私密属性，后台回复直接置为已审核通过并在提交后发送通知
     *
     * @param id 被回复的目标留言 ID
     * @param request 回复内容参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 已审核通过的后台回复视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.REPLY, target = "blog:message", permission = "blog:message:review", targetIdArgument = 0)
    @RateLimit(value = "message-reply", limit = 10, dimension = RateLimit.Dimension.USER)
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public MessagePrivateVO replyAdmin(long id, MessageEditDTO request, String ip, String userAgent) {
        // 1. 校验后台审核权限、留言功能开关及完整祖先链可回复状态，管理员身份不能放宽私密范围
        long actor = requireAdmin("review");
        JsonNode policy = policy(loadConfig());
        requireEnabled(policy);
        List<BlogMessage> path = loadPath(id);
        requireReplyable(path, actor, true);

        // 2. 以实际操作人为作者，继承上级私密限制并直接设为审核通过，记录顶层根留言 ID 与客户端信息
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

        // 3. 保存回复与图片引用、登记事务提交后邮件通知，最后回查返回
        saveMessage(row);

        MessageRow created = messageMapper.scoped(row.getMessageId(), null);
        return privateView(required(created), actor);
    }

    /**
     * 落库留言记录并同步登记正文图片引用，若留言已审核通过则登记事务提交后的邮件通知
     *
     * @param row 待落库的留言实体
     */
    private void saveMessage(BlogMessage row) {
        messageMapper.insert(row);
        fileUrls.images("MESSAGE", row.getMessageId(), row.getContent());
        if (row.getStatus() == StatusConstant.REVIEW_APPROVED) {
            emailService.afterMessageApproved(row.getMessageId());
        }
    }

    /**
     * 加载目标留言及其从根节点到自身的完整祖先路径
     * 若路径存在缺失节点或循环引用，由会话批量加载流程直接拒绝
     *
     * @param id 目标父留言 ID，发布顶层根留言时为 null
     * @return 按根节点到目标节点顺序排列的祖先路径列表
     */
    private List<BlogMessage> loadPath(Long id) {
        if (id == null) {
            return List.of();
        }

        MessageBatch batch = loadConversations(List.of(id), false);
        List<BlogMessage> path = new ArrayList<>();
        while (id != null) {
            BlogMessage row = batch.rows().get(id);
            path.add(row);
            id = row.getParentId();
        }
        return path.reversed();
    }

    /**
     * 校验目标祖先路径是否允许回复
     * 复用已加载的祖先链校验可见性与审核状态，前后台均禁止回复待审或已驳回分支
     *
     * @param path 从根节点到目标父留言的祖先链
     * @param actor 当前操作人用户 ID
     * @param admin 是否为后台回复场景
     */
    private void requireReplyable(List<BlogMessage> path, long actor, boolean admin) {
        if (CollUtil.isEmpty(path)) {
            return;
        }
        // 1. 前台回复须先按当前读者身份校验整条祖先链可见，隐藏无权读取的私密留言
        if (!admin && !visiblePath(path, actor)) {
            throw missing();
        }

        // 2. 前后台均只允许对整条祖先链已审核通过的留言进行回复
        if (path.stream().anyMatch(row -> row.getStatus() != StatusConstant.REVIEW_APPROVED)) {
            throw conflict();
        }
    }

    /**
     * 使用已读取的祖先链节点判断目标留言对当前操作人是否可见，无需再查其他分支
     *
     * @param path 祖先链节点列表
     * @param actor 当前操作人用户 ID
     * @return 可见返回 true，否则返回 false
     */
    private boolean visiblePath(List<BlogMessage> path, long actor) {
        return DiscussionUtils.visible(path.getLast().getMessageId(), DiscussionUtils.index(path), actor);
    }

    /**
     * 判断祖先链中是否存在私密留言
     * 只要任意上级为私密留言，下级回复强制继承私密状态，不允许客户端降级为公开
     *
     * @param path 祖先链节点列表
     * @return 存在私密上级返回 true，否则返回 false
     */
    private boolean secret(List<BlogMessage> path) {
        return path.stream().anyMatch(row -> row.getIsSecret() == ContentConstant.MESSAGE_SECRET);
    }

    /**
     * 直接从数据库读取站点留言策略配置，与后台配置维护共用同一条记录不另设缓存
     *
     * @return 留言站点配置实体
     */
    private BlogSiteConfig loadConfig() {
        BlogSiteConfig row = siteConfigMapper.selectById(SiteConfigConstant.MESSAGE);
        if (row == null) {
            throw unavailable();
        }
        return row;
    }

    /**
     * 解析留言开关与审核策略 JSON 配置，配置损坏或缺失关键字段时拒绝新增操作
     *
     * @param row 留言站点配置实体
     * @return 解析后的策略 JSON 节点
     */
    private JsonNode policy(BlogSiteConfig row) {
        return DiscussionUtils.settings(row, jsonMapper, MessageConstant.MESSAGE_CONFIG_UNAVAILABLE);
    }

    /**
     * 校验站点留言功能开关，关闭时禁止新增根留言与发表回复
     *
     * @param policy 已解析的留言策略 JSON 节点
     */
    private void requireEnabled(JsonNode policy) {
        if (!policy.get(SiteConfigConstant.ENABLED).asBoolean()) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.MESSAGES_CLOSED);
        }
    }

    /**
     * 校验当前前台会员的账号状态、原会话活跃度以及可选的留言操作权限
     *
     * @param operation 留言权限后缀（如 create、deleteOwn），仅需验证登录态时传 null
     * @return 当前登录会员用户 ID
     */
    private long requireMember(String operation) {
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);
        if (operation != null) {
            authorizationProvider.requireScope(actor, "blog:message:" + operation);
        }
        return actor;
    }

    /**
     * 校验后台入口及指定留言操作的 ALL 权限
     * 移动端执行留言审核时，额外要求具备全站留言查询权限
     *
     * @param operation 留言后台权限后缀（如 query、review、moderate）
     * @return 当前管理员用户 ID
     */
    private long requireAdmin(String operation) {
        long actor = adminGuard.requireAll("blog:message:" + operation);
        if ("review".equals(operation) && SessionUtils.isMobileToken(sessionUtils.currentToken())
                && !AuthConstant.SCOPE_ALL.equals(authorizationProvider.requireScope(actor, "blog:message:query"))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN,
                    MessageConstant.VIEW_ALL_MESSAGES_FORBIDDEN);
        }
        return actor;
    }

    /**
     * 在当前事务内批量删除目标留言分支并清理其正文图片引用
     *
     * @param ids 待删除的全部留言 ID 列表（含级联子回复）
     */
    private void deleteMessages(List<Long> ids) {
        messageMapper.deleteByIds(ids);
        fileUrls.clearBatch("MESSAGE", ids);
    }

    /**
     * 解析留言所属会话的顶层根留言 ID，顶层根留言直接返回自身 ID
     *
     * @param row 留言实体
     * @return 所属会话的顶层根留言 ID
     */
    private static long resolveRootId(BlogMessage row) {
        return row.getRootId() != null ? row.getRootId() : row.getMessageId();
    }

    /**
     * 按页批量查询并回填留言作者的站内作者与管理员徽标，替代 SQL 逐行关联子查询
     *
     * @param rows 本页待补齐徽标的留言行列表
     */
    private void applyBadges(List<MessageRow> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }

        // 1. 提取本页去重后的作者 ID 集合并一次性批量查询徽标
        Set<Long> userIds = new HashSet<>();
        for (MessageRow row : rows) {
            userIds.add(row.getUserId());
        }
        Map<Long, DiscussionBadge> badges = new HashMap<>();
        for (DiscussionBadge badge : authorizationMapper.discussionBadgesByUsers(userIds)) {
            badges.put(badge.getUserId(), badge);
        }

        // 2. 将站内作者与管理员标识回填到对应的留言记录
        for (MessageRow row : rows) {
            DiscussionBadge badge = badges.get(row.getUserId());
            row.setSiteAuthor(badge != null && badge.isSiteAuthor());
            row.setSiteAdmin(badge != null && badge.isSiteAdmin());
        }
    }

    /**
     * 组装留言私密视图，复用公开视图字段并补充回复通知开关与子回复标记
     *
     * @param row 留言查询行
     * @param viewer 当前查看者用户 ID
     * @return 留言私密视图
     */
    private MessagePrivateVO privateView(MessageRow row, Long viewer) {
        return privateView(row, viewer, null, null);
    }

    /**
     * 组装包含可选前台定位信息的留言私密视图，跳转根 ID 与页码仅在本人留言列表中传入
     *
     * @param row 留言查询行
     * @param viewer 当前查看者用户 ID
     * @param rootParentId 所属根留言 ID，非回复或非定位场景为 null
     * @param page 在前台公开根留言列表中的页码，不可见或非定位场景为 null
     * @return 留言私密视图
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
     * 组装留言公开展示视图
     * Markdown 正文按安全规则渲染为 HTML，纯文本正文转义特殊字符并保留换行
     *
     * @param row 留言查询行
     * @param viewer 当前查看者用户 ID，用于计算是否本人发表
     * @return 留言公开视图
     */
    private MessagePublicVO publicView(MessageRow row, Long viewer) {
        // 1. 按正文格式生成安全展示 HTML（Markdown 渲染或纯文本转义换行）
        String content = row.getContent();
        int format = row.getContentFormat();
        String html = format == ContentConstant.MESSAGE_MARKDOWN
                ? MarkdownUtils.toHtml(content)
                : "<p>" + content.replace("&", "&amp;").replace("<", "&lt;")
                        .replace(">", "&gt;").replace("\n", "<br>\n") + "</p>";

        // 2. 组装作者信息、正文内容、回复目标与徽标等公开字段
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
     * 校验留言记录是否存在，调用前必须已由 SQL 限制访问归属范围
     *
     * @param row 查询到的留言行
     * @return 非空的留言行
     */
    private MessageRow required(MessageRow row) {
        if (row == null) {
            throw missing();
        }
        return row;
    }

    /**
     * 构造统一的留言不存在异常，避免泄露私密或隐藏留言的存在性
     *
     * @return 404 留言不存在业务异常
     */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                MessageConstant.MESSAGE_NOT_FOUND);
    }

    /**
     * 构造留言状态冲突业务异常
     *
     * @return 409 留言状态不合法业务异常
     */
    private BusinessException conflict() {
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                MessageConstant.INVALID_MESSAGE_STATE);
    }

    /**
     * 构造留言配置不可用异常，对外隐藏具体配置细节
     *
     * @return 503 留言配置不可用业务异常
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                MessageConstant.MESSAGE_CONFIG_UNAVAILABLE);
    }

    /**
     * 批量审核留言并清除公开留言缓存
     * 同批一起通过的上级留言允许其下级回复同步通过；若有未选中的上级尚未通过或私密约束冲突，则整批拒绝
     *
     * @param items 选中的留言 ID 列表
     * @param status 目标审核状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_REVIEW, target = "blog:message", permission = "blog:message:review")
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public void reviewBatch(List<String> items, int status) {
        // 1. 解析排序目标 ID，校验后台审核权限并加载相关会话祖先记录
        List<Long> ids = BatchUtils.ids(items);
        Map<Long, BlogMessage> records = loadBatch(ids, "review", false).rows();

        // 2. 审核通过时校验全部上级状态与私密继承关系，收集实际发生状态变更的留言 ID
        Set<Long> selected = new HashSet<>(ids);
        List<Long> changed = new ArrayList<>();
        for (long id : ids) {
            BlogMessage row = records.get(id);
            if (status == StatusConstant.REVIEW_APPROVED) {
                checkParents(row, records, selected);
            }
            if (row.getStatus() != status) {
                changed.add(id);
            }
        }

        // 3. 批量更新状态，并在审核通过时为状态新变更为通过的留言登记提交后邮件通知
        if (!changed.isEmpty()) {
            messageMapper.review(changed, status);
            if (status == StatusConstant.REVIEW_APPROVED) {
                changed.forEach(emailService::afterMessageApproved);
            }
        }
    }

    /**
     * 校验待审核通过留言的全部上级节点
     * 尚未审核通过的上级必须包含在本次同批通过列表中，且私密分支下不允许放行公开回复
     *
     * @param row 待校验的子留言实体
     * @param records 已加载的会话留言索引
     * @param selected 本次同批选中的留言 ID 集合
     */
    private void checkParents(BlogMessage row, Map<Long, BlogMessage> records, Set<Long> selected) {
        for (Long id = row.getParentId(); id != null; ) {
            BlogMessage parent = records.get(id);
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
     * 批量删除留言及其全部子回复，并清除公开留言缓存
     * 先完整核对选中记录和所属分支，再级联删除选中留言及下级子回复，保留未选中的上级和同级留言
     *
     * @param ids 待删除的留言 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:message", permission = "blog:message:moderate")
    @CacheEvict(cacheNames = CacheConstant.MESSAGES, allEntries = true)
    public void deleteBatch(List<String> ids) {
        deleteMessages(loadBatch(BatchUtils.ids(ids), "moderate", true).targets());
    }

    /**
     * 批量会话加载结果记录
     *
     * @param rows 已加锁或已核对加载的留言 ID 到实体的映射
     * @param targets 实际待操作的目标留言 ID 列表（删除模式下已展开全部子回复分支）
     */
    private record MessageBatch(Map<Long, BlogMessage> rows, List<Long> targets) {
    }

    /**
     * 校验后台留言管理权限后加载目标留言及其关联会话树
     *
     * @param ids 目标留言 ID 列表
     * @param operation 权限操作后缀
     * @param delete 是否为删除模式（删除模式需展开目标下的全部子回复分支）
     * @return 校验完整的留言批量加载结果
     */
    private MessageBatch loadBatch(List<Long> ids, String operation, boolean delete) {
        requireAdmin(operation);
        return loadConversations(ids, delete);
    }

    /**
     * 按所属会话批量加载留言父子拓扑并校验完整性与并发一致性
     * 防止缺失记录、环状引用或并发修改父子关系导致审核或级联删除失真
     *
     * @param ids 目标留言 ID 列表
     * @param delete 是否展开选中节点的全部子回复分支
     * @return 包含全部涉及留言实体与操作目标 ID 的批次结果
     */
    private MessageBatch loadConversations(List<Long> ids, boolean delete) {
        // 1. 查询目标留言所属的会话根 ID，并加载对应会话树的父子映射关系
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

        // 2. 沿父指针回溯每个目标 ID 的祖先链，检测节点缺失与环状引用并汇总需锁定的节点集合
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

        // 3. 删除模式下展开全部子回复分支，与祖先节点一并按升序批量加锁读取
        List<Long> branches = delete ? BatchUtils.branches(ids, children) : ids;
        targets.addAll(branches);
        List<BlogMessage> rows = messageMapper.loadBatch(List.copyOf(targets));
        if (rows.size() != targets.size()) {
            throw missing();
        }

        // 4. 复核回查记录的父节点 ID 与先前快照一致，防御并发结构变更
        Map<Long, BlogMessage> records = new HashMap<>();
        for (BlogMessage row : rows) {
            if (!Objects.equals(row.getParentId(), parents.get(row.getMessageId()))) {
                throw conflict();
            }
            records.put(row.getMessageId(), row);
        }
        return new MessageBatch(records, branches);
    }
}
