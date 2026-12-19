package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.client.IpLocationResolver;
import com.xuan.constant.ArticleMessages;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheNames;
import com.xuan.constant.CommunityMessages;
import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.CommentCreateDTO;
import com.xuan.dto.CommentOwnQueryDTO;
import com.xuan.dto.CommentPublicQueryDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AuthorizationMapper.DiscussionBadge;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.CommentMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ArticleRow;
import com.xuan.model.CommentNode;
import com.xuan.model.CommentRow;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.CommentVisibilityPolicy;
import com.xuan.policy.DiscussionConfigPolicy;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.ICommentService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.CaptchaStore;
import com.xuan.store.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.DiscussionLocationUtils.ConversationPage;
import com.xuan.utils.DiscussionLocationUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.IpUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.UserAgentUtils;
import com.xuan.vo.ArticlePublicVO.Author;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.CommentAdminVO;
import com.xuan.vo.CommentOwnVO;
import com.xuan.vo.CommentProfileVO;
import com.xuan.vo.CommentPublicVO;
import com.xuan.vo.DiscussionConversationVO;
import com.xuan.vo.DiscussionReplyTargetVO;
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
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 评论服务实现类，管理文章评论、回复和审核。
 * 发表评论时依次锁操作者、配置、图片、文章和父评论，等锁后复核权限。评论与图片引用一起提交。
 */
@Service
@RequiredArgsConstructor
public class CommentServiceImpl extends ServiceImpl<CommentMapper, BlogComment> implements ICommentService {

    private static final int PUBLIC_ROOT_PAGE_SIZE = 10;

    private final CommentMapper commentMapper;
    private final ObjectProvider<ICommentService> self;
    private final ArticleMapper articleMapper;
    private final AuthorizationMapper authorizationMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final AdminGuard adminGuard;
    private final JsonMapper jsonMapper;
    private final IpLocationResolver ipLocationResolver;
    private final CaptchaStore captchaStore;
    private final AuthProperties authProperties;
    private final FileReferences fileReferences;

    /**
     * 分页查询根评论或整组回复，在同一只读事务中检查文章和所属会话树。
     *
     * @param article 文章 ID
     * @param query 分页与筛选条件
     * @return 当前读者可见的评论页
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CommentPublicVO> publicComments(long article, CommentPublicQueryDTO query) {
        // 1. 先确认文章公开。登录读者能看到本人待审内容，必须绕过共享缓存。
        requirePublic(article);
        Long viewer = sessionManager.currentToken() == null ? null : requireMember(null);
        Long parent = IdUtils.parse(query.getParentId());
        if (viewer != null) {
            return readPublicComments(article, query, viewer);
        }

        // 2. 匿名请求命中缓存前也要确认父评论及其全部上级仍然可见。
        if (parent != null) {
            long rootId = rootOfParent(article, parent);
            List<CommentNode> nodes = commentMapper.treeNodes(article, rootId);
            if (!CommentVisibilityPolicy.visible(nodes).contains(parent)) {
                throw missing();
            }
        }
        return self.getObject().cachedPublicComments(article, query);
    }

    /**
     * 缓存公开评论，外层已检查文章公开状态和全部上级评论，缓存只保存所有人都能看到的结果。
     *
     * @param article 文章 ID
     * @param query 分页与筛选条件
     * @return 匿名读者可见的评论页
     */
    @Override
    @Cacheable(cacheNames = CacheNames.COMMENTS,
            key = "#p0 + ':' + #p1.page + ':' + #p1.pageSize + ':' + (#p1.parentId ?: '')",
            unless = "#result == null")
    public PageResult<CommentPublicVO> cachedPublicComments(long article, CommentPublicQueryDTO query) {
        return readPublicComments(article, query, null);
    }

    /**
     * 整理可见根评论或单棵会话树回复与计数，按 root_id 索引查询，避免加载整篇文章的全部评论。
     */
    private PageResult<CommentPublicVO> readPublicComments(long article, CommentPublicQueryDTO query, Long viewer) {
        Long parent = IdUtils.parse(query.getParentId());
        if (parent == null) {
            return readPublicRoots(article, query, viewer);
        }
        return readPublicReplies(article, query, parent, viewer);
    }

    /**
     * 分页查询文章下可见顶层根评论，仅按当前页根 ID 批量加载回复树统计可见回复数。
     */
    private PageResult<CommentPublicVO> readPublicRoots(long article, CommentPublicQueryDTO query, Long viewer) {
        // 1. 先分页查询根评论
        IPage<CommentNode> rootPage = commentMapper.visibleRootPage(
                new Page<>(query.getPage(), query.getPageSize()), article, viewer);
        List<CommentNode> roots = rootPage.getRecords();
        if (roots.isEmpty()) {
            return new PageResult<>(query.getPage(), query.getPageSize(),
                    Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), List.of());
        }

        // 2. 批量加载本页根评论的后代
        List<Long> rootIds = roots.stream().map(CommentNode::getCommentId).toList();
        List<CommentNode> nodes = new ArrayList<>(roots);
        nodes.addAll(commentMapper.nodesByRoots(article, rootIds));

        // 3. 计算可见回复数并组装当前页
        TreeMetrics metrics = analyzeTree(nodes, viewer);
        List<CommentPublicVO> records = publicRows(article, rootIds, false, metrics);
        return new PageResult<>(query.getPage(), query.getPageSize(),
                Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), records);
    }

    /**
     * 按目标父评论所属的单一会话根加载该树节点，再校验可见性并分页返回回复。
     */
    private PageResult<CommentPublicVO> readPublicReplies(long article, CommentPublicQueryDTO query, long parent,
            Long viewer) {
        // 1. 仅加载父评论所在分支，按当前读者身份检查整条上级链。
        long rootId = rootOfParent(article, parent);
        List<CommentNode> nodes = rootId == parent ? commentMapper.treeNodes(article, rootId)
                : commentMapper.publicReplyBranch(article, rootId, parent);
        TreeMetrics metrics = analyzeTree(nodes, viewer);
        if (!metrics.visible().contains(parent)) {
            throw missing();
        }

        // 2. 收集可见子孙，再按数据库返回的时间顺序分页。
        List<CommentNode> selected = new ArrayList<>(metrics.children().getOrDefault(parent, List.of()));
        for (int index = 0; index < selected.size(); index++) {
            selected.addAll(metrics.children().getOrDefault(selected.get(index).getCommentId(), List.of()));
        }
        Set<Long> selectedIds = new HashSet<>();
        for (CommentNode node : selected) {
            selectedIds.add(node.getCommentId());
        }
        List<Long> visibleIds = nodes.stream().map(CommentNode::getCommentId).filter(selectedIds::contains).toList();
        int from = Math.min(visibleIds.size(), (query.getPage() - 1) * query.getPageSize());
        List<Long> pageIds = visibleIds.subList(from, Math.min(visibleIds.size(), from + query.getPageSize()));

        // 3. 只查询本页可见的评论详情，回复总数仍按整个分支计算。
        List<CommentPublicVO> records = publicRows(article, pageIds, true, metrics);
        return new PageResult<>(query.getPage(), query.getPageSize(), Integer.toString(visibleIds.size()),
                Long.toString((visibleIds.size() + (long) query.getPageSize() - 1) / query.getPageSize()), records);
    }

    /** 使用文章 ID 限制父评论归属，避免跨文章读取会话。 */
    private long rootOfParent(long article, long parent) {
        BlogComment parentRow = commentMapper.selectById(parent);
        if (parentRow == null || parentRow.getArticleId() != article) {
            throw missing();
        }
        return resolveRootId(parentRow);
    }

    /** 根评论和回复共用身份标记及计数，查询顺序由对应的分页规则决定。 */
    private List<CommentPublicVO> publicRows(long article, List<Long> ids, boolean replies, TreeMetrics metrics) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<CommentRow> fetched = commentMapper.publicRows(article, ids, replies);
        applyBadges(fetched);
        List<CommentPublicVO> records = new ArrayList<>(fetched.size());
        for (CommentRow row : fetched) {
            row.setReplyCount(metrics.replyCounts().getOrDefault(row.getCommentId(), 0L));
            CommentPublicVO value = publicView(row);
            value.setReplyable(metrics.replyable().contains(row.getCommentId()));
            records.add(value);
        }
        return records;
    }

    /**
     * 统计评论节点集合中的可见集合、可回复集合及自底向上累计的可见回复数。
     */
    private TreeMetrics analyzeTree(List<CommentNode> nodes, Long viewer) {
        // 1. 确定可见、可回复的节点并建立父子索引
        Set<Long> visible = CommentVisibilityPolicy.visible(nodes, viewer);
        Set<Long> replyable = viewer == null ? visible : CommentVisibilityPolicy.visible(nodes);
        Map<Long, List<CommentNode>> children = new HashMap<>();
        for (CommentNode node : nodes) {
            if (visible.contains(node.getCommentId())) {
                children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node);
            }
        }
        // 2. 按层展开，保证父节点排在子节点前
        List<CommentNode> ordered = new ArrayList<>(children.getOrDefault(null, List.of()));
        for (int index = 0; index < ordered.size(); index++) {
            ordered.addAll(children.getOrDefault(ordered.get(index).getCommentId(), List.of()));
        }
        // 3. 逆序汇总各层回复数
        Map<Long, Long> replyCounts = new HashMap<>();
        for (int index = ordered.size() - 1; index >= 0; index--) {
            CommentNode node = ordered.get(index);
            if (node.getParentId() != null) {
                replyCounts.merge(node.getParentId(), replyCounts.getOrDefault(node.getCommentId(), 0L) + 1, Long::sum);
            }
        }
        return new TreeMetrics(visible, replyable, children, replyCounts);
    }

    /**
     * 评论树可见性分析结果。
     */
    private record TreeMetrics(Set<Long> visible, Set<Long> replyable,
            Map<Long, List<CommentNode>> children, Map<Long, Long> replyCounts) {
    }

    /**
     * 校验算术验证码并发表评论，先在事务外核验验证码与客户端信息，再调用事务方法落库。
     *
     * @param article 文章 ID
     * @param request 评论创建参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建评论视图
     */
    @Override
    public CommentOwnVO createWithCaptcha(long article, CommentCreateDTO request, HttpServletRequest httpRequest) {
        captchaStore.verifyArithmetic(httpRequest.getHeader("X-Captcha-Id"), httpRequest.getHeader("X-Captcha-Code"));
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        return self.getObject().create(article, request, clientIp, userAgent);
    }

    /**
     * 发表评论，锁后复核文章可见性、评论开关和父评论状态，评论和图片引用一起保存。
     *
     * @param article 文章 ID
     * @param request 评论请求参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 新发表的评论
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @CacheEvict(cacheNames = CacheNames.COMMENTS, allEntries = true)
    public CommentOwnVO create(long article, CommentCreateDTO request, String ip, String userAgent) {
        // 1. 依次锁操作者、评论配置、展示图片和文章，再复核评论权限和文章公开状态。
        long actor = requireMember("blog:comment:create");
        userMapper.lockById(actor);
        BlogSiteConfig config = lockConfig();
        Set<Long> images = fileReferences.lockImages(request.getContent());
        articleMapper.scoped(article, null, true);
        requireMember("blog:comment:create");
        requirePublic(article);

        // 2. 回复评论时先确认父评论归属当前文章再加锁。
        Long parentId = request.getParentId();
        if (parentId != null) {
            requireArticleParent(article, parentId);
            commentMapper.scoped(parentId, null, null, true);
        }

        // 3. 拿齐全部锁后复核当前身份、评论开关及父评论所属会话树的可见性。
        requireMember("blog:comment:create");
        ArticleRow current = requirePublic(article);
        JsonNode policy = policy(config);
        if (!policy.get(SiteConfigKeys.ENABLED).asBoolean()
                || current.getAllowComment() != ContentConstant.ARTICLE_COMMENTS_ALLOWED) {
            throw conflict(CommunityMessages.COMMENTS_CLOSED);
        }
        Long rootId = null;
        if (parentId != null) {
            CommentRow parent = requireArticleParent(article, parentId);
            rootId = resolveRootId(parent);
            if (parent.getStatus() != StatusConstant.REVIEW_APPROVED
                    || !CommentVisibilityPolicy.visible(commentMapper.treeNodes(article, rootId)).contains(parentId)) {
                throw conflict(CommunityMessages.PARENT_COMMENT_NOT_REPLYABLE);
            }
        }

        // 4. 组装纯文本评论与环境信息，记录所属会话根评论 ID，根据审核策略和角色决定初始状态后保存。
        BlogComment comment = BlogComment.builder()
                .articleId(article)
                .userId(actor)
                .parentId(parentId)
                .rootId(rootId)
                .build();
        // 纯文本原样保存，尖括号也是文字；响应没有 HTML 字段，展示端用文本节点渲染。
        comment.setContent(request.getContent());
        comment.setLocation(ipLocationResolver.getIpLocation(ip));
        comment.setUserAgentOs(UserAgentUtils.operatingSystem(userAgent));
        comment.setUserAgentBrowser(UserAgentUtils.browser(userAgent));
        List<String> roles = authorizationProvider.getRoleList(actor, null);
        boolean reviewRequired = policy.get(SiteConfigKeys.REVIEW_REQUIRED).asBoolean()
                && !roles.contains("admin")
                && !(roles.contains("author") && current.getAuthorId() == actor);
        comment.setStatus(reviewRequired ? StatusConstant.REVIEW_PENDING : StatusConstant.REVIEW_APPROVED);
        commentMapper.insert(comment);

        // 5. 登记图片引用，按本人范围回查刚保存的评论。
        fileReferences.replace("COMMENT", comment.getCommentId(), images);
        CommentRow created = commentMapper.scoped(comment.getCommentId(), null, actor, false);
        return ownView(created, new CommentOwnVO());
    }

    /**
     * 查询本人评论及其前台跳转位置，仅加载当前页涉及的评论会话树与根评论页码，下架文章的历史评论仍可读取。
     *
     * @param query 分页与筛选条件
     * @return 本人评论页及前台定位信息
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CommentOwnVO> ownComments(CommentOwnQueryDTO query) {
        // 1. 只查本人记录，按文章分组以批量检查会话树。
        long actor = requireMember(null);
        IPage<CommentRow> result = commentMapper.commentPage(new Page<>(query.getPage(), query.getPageSize()),
                IdUtils.parse(query.getArticleId()), actor, query.getStatus(), LocalDateTime.now(ZoneOffset.UTC));
        Map<Long, List<CommentRow>> byArticle = new HashMap<>();
        for (CommentRow row : result.getRecords()) {
            byArticle.computeIfAbsent(row.getArticleId(), id -> new ArrayList<>()).add(row);
        }

        // 2. 分文章计算公开页面的位置，再按原查询顺序返回。
        Map<Long, CommentOwnVO> records = new HashMap<>();
        for (Map.Entry<Long, List<CommentRow>> entry : byArticle.entrySet()) {
            addOwnComments(entry.getKey(), entry.getValue(), actor, records);
        }
        IPage<CommentOwnVO> page = result.convert(row -> records.get(row.getCommentId()));
        return PageResult.from(page);
    }

    /** 文章下架后仍返回本人的历史评论，只有公开可见且已通过的评论才附带跳转页码。 */
    private void addOwnComments(long articleId, List<CommentRow> rows, long actor, Map<Long, CommentOwnVO> records) {
        // 1. 收集本人评论所在的根节点
        boolean publicArticle = rows.getFirst().getArticleSlug() != null;
        Set<Long> rootIds = new HashSet<>();
        for (CommentRow row : rows) {
            rootIds.add(resolveRootId(row));
        }
        // 2. 仅为公开文章计算评论可见性
        Map<Long, CommentNode> index = new HashMap<>();
        Set<Long> visible = Set.of();
        if (publicArticle) {
            List<CommentNode> nodes = commentMapper.treeNodesByRoots(articleId, rootIds);
            for (CommentNode node : nodes) {
                index.put(node.getCommentId(), node);
            }
            visible = CommentVisibilityPolicy.visible(nodes, actor);
        }
        // 3. 复用根评论页码生成定位信息
        Map<Long, Integer> rootPages = new HashMap<>();
        for (CommentRow row : rows) {
            CommentOwnVO value = ownView(row, new CommentOwnVO());
            long rootId = resolveRootId(row);
            value.setArticleTitle(row.getArticleTitle());
            value.setArticleSlug(row.getArticleSlug());
            value.setRootParentId(row.getParentId() == null ? null : rootId);
            if (publicArticle && row.getStatus() == StatusConstant.REVIEW_APPROVED
                    && visible.contains(row.getCommentId())) {
                value.setPage(rootPages.computeIfAbsent(rootId, id -> rootPage(articleId, actor, index.get(id))));
            }
            records.put(row.getCommentId(), value);
        }
    }

    /** 同一会话只查询一次根评论排名，缺少根节点时不提供跳转位置。 */
    private Integer rootPage(long articleId, long actor, CommentNode root) {
        if (root == null) {
            return null;
        }
        long rank = commentMapper.visibleRootRank(articleId, actor, root.getCreateTime(), root.getCommentId());
        return (int) (rank / PUBLIC_ROOT_PAGE_SIZE) + 1;
    }

    /**
     * 根据 ID 查询本人评论及版本，不受文章公开状态影响。
     *
     * @param id 评论 ID
     * @return 本人评论及其版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<CommentOwnVO> ownDetail(long id) {
        long actor = requireMember(null);
        CommentRow row = requireComment(commentMapper.scoped(id, null, actor, false));
        return new ResourceVersion<>(ownView(row, new CommentOwnVO()), revision(row));
    }

    /**
     * 删除本人评论及全部子回复，无需版本，后台权限不能扩大本人范围。
     *
     * @param id 评论 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @CacheEvict(cacheNames = CacheNames.COMMENTS, allEntries = true)
    public void deleteOwn(long id) {
        // 1. 锁定本人评论，等锁后重新核对归属。
        CommentRow row = lockComment(id, "deleteOwn", true);

        // 2. 删除该分支中的全部回复和图片引用。
        deleteTree(row, true);
    }

    /**
     * 分页查询后台评论，可只查根节点。
     *
     * @param query 分页与筛选条件
     * @return 权限范围内的评论页
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CommentAdminVO> adminComments(CommentAdminQueryDTO query) {
        Long author = requireAdmin("query");
        boolean rootOnly = query.getParentId() != null;
        IPage<CommentRow> page = commentMapper.adminPage(new Page<>(query.getPage(), query.getPageSize()),
                IdUtils.parse(query.getArticleId()), IdUtils.parse(query.getUserId()), query.getStatus(), author, rootOnly);
        applyBadges(page.getRecords());
        IPage<CommentAdminVO> result = page.convert(this::adminView);
        return PageResult.from(result);
    }

    /**
     * 查询主记录及整组回复，仅加载当前会话树与当前页正文；未传页码时定位选中的记录。
     *
     * @param id 评论 ID
     * @param query 回复分页条件
     * @return 根评论及分页回复
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DiscussionConversationVO<CommentAdminVO> conversation(long id, DiscussionConversationQueryDTO query) {
        // 1. 在权限范围内定位目标评论，从所属会话树计算回复页。
        Long author = requireAdmin("query");
        CommentRow target = requireComment(commentMapper.scoped(id, author, null, false));
        List<CommentNode> nodes = commentMapper.treeNodes(target.getArticleId(), resolveRootId(target));
        ConversationPage page = DiscussionLocationUtils.conversationPage(
                id, nodes, CommentNode::getCommentId, CommentNode::getParentId, query);
        if (page == null) {
            throw missing();
        }

        // 2. 根评论与本页回复一起查询身份标记，避免逐条查询。
        List<Long> replies = page.replyIds();
        CommentRow rootRow = requireComment(commentMapper.scoped(page.rootId(), author, null, false));
        List<CommentRow> replyRows = replies.isEmpty() ? List.of()
                : commentMapper.publicRows(target.getArticleId(), replies, true);
        List<CommentRow> allRows = new ArrayList<>(1 + replyRows.size());
        allRows.add(rootRow);
        allRows.addAll(replyRows);
        applyBadges(allRows);

        List<CommentAdminVO> records = replyRows.stream().map(this::adminView).toList();
        return new DiscussionConversationVO<>(adminView(rootRow),
                page.page(), query.getPageSize(), page.total(), page.totalPages(), records);
    }

    /**
     * 根据 ID 查询评论详情及版本，在同一个只读事务中读取，非公开文章的评论也能查询。
     *
     * @param id 评论 ID
     * @return 评论详情及其版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CommentProfileVO detail(long id) {
        Long author = requireAdmin("query");
        CommentRow row = requireComment(commentMapper.scoped(id, author, null, false));
        applyBadges(List.of(row));
        return profile(row);
    }

    /** 创建回复时在加锁前后分别核对父评论的文章归属。 */
    private CommentRow requireArticleParent(long article, long parentId) {
        CommentRow parent = requireComment(commentMapper.scoped(parentId, null, null, false));
        if (parent.getArticleId() != article) {
            throw missing();
        }
        return parent;
    }

    /**
     * 锁定目标评论，在文章锁和评论锁后分别复核身份和数据范围。
     */
    private CommentRow lockComment(long id, String operation, boolean own) {
        // 1. 锁住操作者，按本人或后台权限定位评论所属文章。
        userMapper.lockById(sessionManager.currentUserId());
        CommentRow located = requireComment(scopedComment(id, operation, own, false));

        // 2. 先锁配置和文章，重新确认范围后再锁评论。
        lockConfig();
        articleMapper.scoped(located.getArticleId(), null, true);
        scopedComment(id, operation, own, true);

        // 3. 等到评论锁后再次核对权限，按最新范围读取评论。
        return requireComment(scopedComment(id, operation, own, false));
    }

    /** 每次读取都重新鉴权。本人操作限定评论者，后台操作限定文章作者。 */
    private CommentRow scopedComment(long id, String operation, boolean own, boolean lock) {
        if (own) {
            long user = requireMember("blog:comment:" + operation);
            return commentMapper.scoped(id, null, user, lock);
        }
        return commentMapper.scoped(id, requireAdmin(operation), null, lock);
    }

    /**
     * 锁住评论配置，缺少配置时拒绝操作。
     */
    private BlogSiteConfig lockConfig() {
        BlogSiteConfig config = commentMapper.lockConfig();
        if (config == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE,
                    CommunityMessages.COMMENT_CONFIG_UNAVAILABLE);
        }
        return config;
    }

    /**
     * 解析评论开关和审核设置，配置异常时拒绝新增。
     */
    private JsonNode policy(BlogSiteConfig config) {
        return DiscussionConfigPolicy.parse(config, jsonMapper, CommunityMessages.COMMENT_CONFIG_UNAVAILABLE);
    }

    /**
     * 解析评论所属会话的顶层根评论 ID，根评论返回自身 ID。
     */
    private static long resolveRootId(BlogComment row) {
        return row.getRootId() != null ? row.getRootId() : row.getCommentId();
    }

    /**
     * 按页批量查询并回填评论作者的站内作者/管理员徽标，替代逐行关联子查询。
     */
    private void applyBadges(List<CommentRow> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        // 1. 去重后批量查询用户徽章
        Set<Long> userIds = new HashSet<>();
        for (CommentRow row : rows) {
            userIds.add(row.getUserId());
        }
        Map<Long, DiscussionBadge> badges = new HashMap<>();
        for (DiscussionBadge badge : authorizationMapper.discussionBadgesByUsers(userIds)) {
            badges.put(badge.getUserId(), badge);
        }
        // 2. 按用户编号回填每条评论
        for (CommentRow row : rows) {
            DiscussionBadge badge = badges.get(row.getUserId());
            row.setSiteAuthor(badge != null && badge.isSiteAuthor());
            row.setSiteAdmin(badge != null && badge.isSiteAdmin());
        }
    }

    /**
     * 每次重查原会话，不能只信 Sa-Token 在同一请求里的身份缓存。
     */
    private long requireMember(String permission) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        if (permission != null) {
            authorizationProvider.requireScope(actor, permission);
        }
        return actor;
    }

    /**
     * 检查后台入口和操作权限，返回查询时应限定的文章作者 ID。
     */
    private Long requireAdmin(String operation) {
        String scope = adminGuard.requireScope("blog:comment:" + operation);
        return articleAuthor(scope, operation);
    }

    /** 手机审核同时受查询权限限制，任一权限为 SELF 时只能处理本人文章。 */
    private Long articleAuthor(String scope, String operation) {
        if ("review".equals(operation) && SessionManager.isMobileToken(sessionManager.currentToken())) {
            long actor = sessionManager.currentUserId();
            String queryScope = authorizationProvider.requireScope(actor, "blog:comment:query");
            if (AuthConstant.SCOPE_SELF.equals(queryScope)) {
                return actor;
            }
        }
        return AuthConstant.SCOPE_ALL.equals(scope) ? null : sessionManager.currentUserId();
    }

    /**
     * 确认文章当前公开，草稿、私密、下架及回收站统一返回 404。
     */
    private ArticleRow requirePublic(long id) {
        ArticleRow row = articleMapper.publicById(id, LocalDateTime.now(ZoneOffset.UTC));
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.ARTICLE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 评论不存在或查询范围外时统一返回 404。
     */
    private CommentRow requireComment(CommentRow row) {
        if (row == null) {
            throw missing();
        }
        return row;
    }

    /**
     * 删除评论及全部子回复，仅锁定所属会话树节点并重新检查权限，从子回复向父评论依次删除。
     */
    private void deleteTree(CommentRow row, boolean own) {
        // 1. 锁住会话树，按本人或后台权限复核目标。
        List<CommentNode> nodes = commentMapper.lockTree(row.getArticleId(), resolveRootId(row));
        String operation = own ? "deleteOwn" : "moderate";
        requireComment(scopedComment(row.getCommentId(), operation, own, false));

        // 2. 从目标评论向下收集全部回复，保留同级分支。
        Map<Long, List<Long>> children = new HashMap<>();
        for (CommentNode node : nodes) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getCommentId());
        }
        List<Long> ids = new ArrayList<>();
        ids.add(row.getCommentId());
        for (int index = 0; index < ids.size(); index++) {
            ids.addAll(children.getOrDefault(ids.get(index), List.of()));
        }

        // 3. 先删除子回复再删父评论，逐条清理图片引用。
        for (long id : ids.reversed()) {
            deleteComment(row.getArticleId(), id);
        }
    }

    /**
     * 删除文章的全部评论，调用方须在同一事务内先锁住文章和评论。
     *
     * @param articleId 文章 ID
     * @param lockedComments 同一事务内已锁定的全部评论节点
     */
    @Override
    public void deleteLockedArticleComments(long articleId, List<CommentNode> lockedComments) {
        // 1. 记录每条评论的父节点和直接回复数，找出可以先删的末层评论。
        Map<Long, Long> parentByCommentId = new HashMap<>();
        Map<Long, Integer> remainingReplies = new HashMap<>();
        for (CommentNode comment : lockedComments) {
            Long parentId = comment.getParentId();
            parentByCommentId.put(comment.getCommentId(), parentId);
            if (parentId != null) {
                remainingReplies.merge(parentId, 1, Integer::sum);
            }
        }

        ArrayDeque<Long> commentsWithoutReplies = new ArrayDeque<>();
        for (CommentNode comment : lockedComments) {
            long commentId = comment.getCommentId();
            if (!remainingReplies.containsKey(commentId)) {
                commentsWithoutReplies.add(commentId);
            }
        }

        // 2. 删完一条回复就减少父节点的剩余回复数，清空回复后才能删父节点。
        int deleted = 0;
        while (!commentsWithoutReplies.isEmpty()) {
            long commentId = commentsWithoutReplies.remove();
            deleteComment(articleId, commentId);
            deleted++;
            Long parentId = parentByCommentId.get(commentId);
            if (parentId != null && remainingReplies.merge(parentId, -1, Integer::sum) == 0) {
                commentsWithoutReplies.add(parentId);
            }
        }

        // 3. 还有评论未处理说明父子关系异常，抛错让本次永久删除回滚。
        if (deleted != lockedComments.size()) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT,
                    CommunityMessages.COMMENT_RELATIONSHIP_INVALID);
        }
    }

    /** 评论与图片引用在同一事务中删除。 */
    private void deleteComment(long articleId, long commentId) {
        commentMapper.deleteArticleComment(articleId, commentId);
        fileReferences.clear("COMMENT", commentId);
    }

    /**
     * 用评论业务字段生成版本，不把浏览量或审计时间当作编辑冲突。
     */
    private String revision(BlogComment row) {
        List<Object> fields = Arrays.asList(row.getCommentId(), row.getArticleId(),
                row.getUserId(), row.getParentId(), row.getContent(), row.getStatus());
        return RevisionUtils.formatDigest(jsonMapper.writeValueAsString(fields));
    }

    /**
     * 核对锁定评论的版本，即使审核状态不变也要检查。
     */
    private void checkRevision(BlogComment row, String expected) {
        RevisionUtils.check(revision(row), expected, CommunityMessages.COMMENT_REVISION_CONFLICT);
    }

    /**
     * 把后台评论详情与当前版本一起返回。
     */
    private CommentProfileVO profile(CommentRow row) {
        return CommentProfileVO.builder().comment(adminView(row)).revision(revision(row)).build();
    }

    /**
     * 组装本人可读的评论资料。
     */
    private <T extends CommentOwnVO> T ownView(CommentRow row, T value) {
        value.setCommentId(row.getCommentId());
        value.setArticleId(row.getArticleId());
        value.setUserId(row.getUserId());
        value.setParentId(row.getParentId());
        value.setContent(row.getContent());
        value.setLocation(row.getLocation());
        value.setUserAgentOs(row.getUserAgentOs());
        value.setUserAgentBrowser(row.getUserAgentBrowser());
        value.setStatus(row.getStatus());
        value.setCreateTime(row.getCreateTime());
        value.setUpdateTime(row.getUpdateTime());
        return value;
    }

    /**
     * 在评论资料中补充作者公开资料与文章标题，供后台审核使用。
     */
    private CommentAdminVO adminView(CommentRow row) {
        CommentAdminVO value = ownView(row, new CommentAdminVO());
        value.setAuthor(author(row));
        value.setArticleTitle(row.getArticleTitle());
        value.setHasChildren(row.getHasChildren());
        value.setReplyTarget(replyTarget(row));
        value.setArticleAuthor(row.isArticleAuthor());
        value.setSiteAuthor(row.isSiteAuthor());
        value.setSiteAdmin(row.isSiteAdmin());
        return value;
    }

    /**
     * 只返回前台评论字段及可见回复数。
     */
    private CommentPublicVO publicView(CommentRow row) {
        CommentPublicVO value = CommentPublicVO.builder()
                .commentId(row.getCommentId())
                .articleId(row.getArticleId())
                .parentId(row.getParentId())
                .content(row.getContent())
                .location(row.getLocation())
                .userAgentOs(row.getUserAgentOs())
                .userAgentBrowser(row.getUserAgentBrowser())
                .status(row.getStatus())
                .createTime(row.getCreateTime())
                .updateTime(row.getUpdateTime())
                .author(author(row))
                .replyCount(row.getReplyCount())
                .siteAuthor(row.isSiteAuthor())
                .siteAdmin(row.isSiteAdmin())
                .build();
        value.setReplyTarget(replyTarget(row));
        return value;
    }

    /** 根评论没有回复目标，子评论仅展示被回复者昵称和内容。 */
    private DiscussionReplyTargetVO replyTarget(CommentRow row) {
        if (row.getParentId() == null) {
            return null;
        }
        return DiscussionReplyTargetVO.builder()
                .nickname(row.getReplyToNickname())
                .content(row.getReplyToContent())
                .build();
    }

    /**
     * 返回作者的公开昵称和头像。
     */
    private Author author(CommentRow row) {
        return Author.builder()
                .userId(row.getUserId())
                .nickname(row.getAuthorNickname())
                .avatar(row.getAuthorAvatar())
                .build();
    }

    /**
     * 统一返回评论不存在，避免暴露范围外记录。
     */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                CommunityMessages.COMMENT_NOT_FOUND);
    }

    /**
     * 当前评论状态不允许操作时返回 409。
     */
    private BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, message);
    }

    /**
     * 批量审核评论，先加锁并检查全部目标，第二轮直接复用已加锁实体写入，结果按原来的选择顺序返回。
     *
     * @param items 目标评论 ID 和对应版本
     * @param status 目标审核状态
     * @return 按请求顺序排列的审核后版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_REVIEW, target = "blog:comment", permission = "blog:comment:review")
    @CacheEvict(cacheNames = CacheNames.COMMENTS, allEntries = true)
    public BatchVersionsVO reviewBatch(List<BatchItemDTO> items, int status) {
        // 1. 先锁操作者和评论配置，再按文章 ID 升序锁住涉及的文章。
        List<BatchItemDTO> sortedItems = BatchUtils.sorted(items);
        List<Long> commentIds = items.stream().map(item -> IdUtils.parse(item.getId())).toList();
        lockBatchArticles(commentIds, "review");

        // 2. 按评论 ID 升序加锁，逐条复核审核权限和版本。
        List<CommentRow> lockedComments = new ArrayList<>();
        for (BatchItemDTO item : sortedItems) {
            long id = IdUtils.parse(item.getId());
            CommentRow row = lockComment(id, "review", false);
            checkRevision(row, item.getRevision());
            lockedComments.add(row);
        }

        // 3. 全部通过后按最新作者范围写入审核结果，按请求顺序返回版本。
        Long author = requireAdmin("review");
        Map<Long, String> versions = new HashMap<>();
        for (CommentRow row : lockedComments) {
            if (row.getStatus() != status) {
                row.setStatus(status);
                commentMapper.change(row, author, null);
            }
            versions.put(row.getCommentId(), revision(row));
        }
        return BatchUtils.versions(items, versions);
    }

    /**
     * 批量删除评论及全部子回复，父子混选时先检查全部目标，任一失败则整批回滚。
     *
     * @param ids 评论 ID 列表
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:comment", permission = "blog:comment:moderate")
    @CacheEvict(cacheNames = CacheNames.COMMENTS, allEntries = true)
    public void moderateBatch(List<String> ids) {
        // 1. 先锁整批涉及的文章，再逐条锁定评论并复核管理范围。
        List<Long> sortedCommentIds = BatchUtils.ids(ids);
        lockBatchArticles(sortedCommentIds, "moderate");
        List<CommentRow> lockedComments = new ArrayList<>();
        for (long commentId : sortedCommentIds) {
            lockedComments.add(lockComment(commentId, "moderate", false));
        }

        // 2. 逐个删除选中的分支，跳过随父评论一起删除的回复。
        for (CommentRow comment : lockedComments) {
            if (commentMapper.selectById(comment.getCommentId()) == null) {
                continue;
            }
            deleteTree(comment, false);
        }
    }

    /**
     * 按文章 ID 升序锁定整批评论涉及的文章，避免不同批次按相反顺序加锁。
     */
    private void lockBatchArticles(List<Long> ids, String operation) {
        // 1. 锁住操作者和配置，只收集当前范围内的文章 ID。
        String scope = adminGuard.lockActorAndRequireScope("blog:comment:" + operation);
        Long author = articleAuthor(scope, operation);
        lockConfig();
        Set<Long> articleIds = new TreeSet<>();
        for (long id : ids) {
            CommentRow comment = requireComment(commentMapper.scoped(id, author, null, false));
            articleIds.add(comment.getArticleId());
        }

        // 2. 不同评论可能属于同一文章，去重后按文章 ID 升序加锁。
        for (long id : articleIds) {
            articleMapper.scoped(id, null, true);
            requireAdmin(operation);
        }
    }
}
