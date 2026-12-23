package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.CommentCreateDTO;
import com.xuan.dto.CommentOwnQueryDTO;
import com.xuan.dto.CommentRow;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.AuthorizationMapper.DiscussionBadge;
import com.xuan.mapper.CommentMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.service.ICaptchaService;
import com.xuan.service.ICommentService;
import com.xuan.service.IUserService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.DiscussionLocationUtils;
import com.xuan.utils.DiscussionLocationUtils.ConversationPage;
import com.xuan.utils.DiscussionUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.IpLocationResolver;
import com.xuan.utils.IpUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.UserAgentUtils;
import com.xuan.vo.ArticlePublicVO.Author;
import com.xuan.vo.CommentAdminVO;
import com.xuan.vo.CommentOwnVO;
import com.xuan.vo.CommentPublicVO;
import com.xuan.vo.DiscussionConversationVO;
import com.xuan.vo.DiscussionReplyTargetVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.ApplicationEventPublisher;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 评论服务实现类
 * 按可见范围加载评论和回复，审核或删除后重新统计评论数并通知缓存更新。
 */
@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements ICommentService {

    /**
     * 前台公开根评论默认每页条数，用于计算本人评论在前台列表中的跳转页码
     */
    private static final int PUBLIC_ROOT_PAGE_SIZE = 10;

    /**
     * 评论数据访问接口
     */
    private final CommentMapper commentMapper;

    /**
     * 延迟获取当前服务代理实例，用于在事务外校验验证码后再走 Spring 事务代理落库
     */
    private final ObjectProvider<ICommentService> self;

    /**
     * 文章数据访问接口，用于校验文章公开状态及同步公开评论总数
     */
    private final ArticleMapper articleMapper;

    /**
     * 授权数据访问接口，用于批量查询评论作者的站内作者/管理员徽章
     */
    private final AuthorizationMapper authorizationMapper;

    /**
     * 用户服务接口，用于获取当前登录账号
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于读取当前令牌与用户 ID 并复核会话有效性
     */
    private final SessionUtils sessionUtils;

    /**
     * 授权提供器，用于校验评论权限及获取用户角色列表以判断是否免审
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 后台权限守卫，用于校验后台评论管理入口与数据范围
     */
    private final AdminGuard adminGuard;

    /**
     * JSON 解析器，用于解析站点评论开关与审核策略配置
     */
    private final JsonMapper jsonMapper;

    /**
     * IP 归属地解析器，用于记录评论发表时的地区显示文本
     */
    private final IpLocationResolver ipLocationResolver;

    /**
     * 验证码服务接口，用于校验发表评论前的算术验证码
     */
    private final ICaptchaService captchaService;

    /**
     * 认证配置属性，提供可信代理列表以提取客户端真实 IP
     */
    private final AuthProperties authProperties;

    /**
     * 站内文件链接工具类，用于解析、登记及清理评论中的站内图片引用
     */
    private final FileUrlUtils fileUrls;

    /**
     * 应用事件发布器，用于在评论数变动后通知文章详情缓存失效
     */
    private final ApplicationEventPublisher events;

    /**
     * 分页查询文章公开根评论或某条父评论下的整组可见回复
     * 仅对匿名游客启用缓存，在同一只读事务快照中校验文章公开性与会话树可见性
     *
     * @param article 文章 ID
     * @param query   分页与父评论筛选条件
     * @return 当前读者可见的公开评论分页结果
     */
    @Override
    @Cacheable(cacheNames = CacheConstant.COMMENTS,
            key = "#p0 + ':' + #p1.page + ':' + #p1.pageSize + ':' + (#p1.parentId ?: '')",
            condition = "@sessionUtils.currentToken() == null")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CommentPublicVO> publicComments(long article, DiscussionPublicQueryDTO query) {
        // 1. 确认目标文章当前对外公开，若存在登录态则复核读者会话
        requirePublic(article);
        Long viewer = sessionUtils.currentToken() == null ? null : requireMember(null);

        // 2. 按是否指定父评论 ID 分别查询顶层根评论页或目标分支下的回复页
        Long parent = IdUtils.parse(query.getParentId());
        if (parent == null) {
            return readPublicRoots(article, query, viewer);
        }
        return readPublicReplies(article, query, parent, viewer);
    }

    /**
     * 分页查询文章下可见的顶层根评论
     * 仅针对当前页根评论 ID 批量加载后代节点统计可见回复数，避免扫描全文章评论树
     *
     * @param article 文章 ID
     * @param query   分页查询条件
     * @param viewer  当前登录读者 ID，匿名游客为 null
     * @return 顶层根评论分页结果
     */
    private PageResult<CommentPublicVO> readPublicRoots(long article, DiscussionPublicQueryDTO query, Long viewer) {
        // 1. 先分页查询当前读者可见的顶层根评论，空页提前返回
        IPage<BlogComment> rootPage = commentMapper.visibleRootPage(
                new Page<>(query.getPage(), query.getPageSize()), article, viewer);
        List<BlogComment> roots = rootPage.getRecords();
        if (roots.isEmpty()) {
            return new PageResult<>(query.getPage(), query.getPageSize(),
                    Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), List.of());
        }

        // 2. 批量加载本页根评论对应的全部后代节点
        List<Long> rootIds = roots.stream().map(BlogComment::getCommentId).toList();
        List<BlogComment> nodes = new ArrayList<>(roots);
        nodes.addAll(commentMapper.nodesByRoots(article, rootIds));

        // 3. 分析树可见性与累计回复数，组装本页公开评论视图
        TreeMetrics metrics = analyzeTree(nodes, viewer);
        List<CommentPublicVO> records = publicRows(article, rootIds, false, metrics);
        return new PageResult<>(query.getPage(), query.getPageSize(),
                Long.toString(rootPage.getTotal()), Long.toString(rootPage.getPages()), records);
    }

    /**
     * 分页查询指定父评论下的全部可见子孙回复
     * 仅加载目标父评论所在单一会话树分支，校验整条祖先链可见性后按时间顺序切片分页
     *
     * @param article 文章 ID
     * @param query   分页查询条件
     * @param parent  目标父评论 ID
     * @param viewer  当前登录读者 ID，匿名游客为 null
     * @return 目标分支下的回复分页结果
     */
    private PageResult<CommentPublicVO> readPublicReplies(long article, DiscussionPublicQueryDTO query, long parent,
            Long viewer) {
        // 1. 定位父评论所属会话根并加载所在分支节点，校验目标父评论及其整条上级链对当前读者可见
        long rootId = rootOfParent(article, parent);
        List<BlogComment> nodes = rootId == parent ? commentMapper.treeNodes(article, rootId)
                : commentMapper.publicReplyBranch(article, rootId, parent);
        TreeMetrics metrics = analyzeTree(nodes, viewer);
        if (!metrics.visible().contains(parent)) {
            throw missing();
        }

        // 2. 广度收集父评论下全部可见子孙，按数据库原始时间顺序切片取出本页评论 ID
        List<BlogComment> selected = new ArrayList<>(metrics.children().getOrDefault(parent, List.of()));
        for (int index = 0; index < selected.size(); index++) {
            selected.addAll(metrics.children().getOrDefault(selected.get(index).getCommentId(), List.of()));
        }
        Set<Long> selectedIds = new HashSet<>();
        for (BlogComment node : selected) {
            selectedIds.add(node.getCommentId());
        }
        List<Long> visibleIds = nodes.stream().map(BlogComment::getCommentId).filter(selectedIds::contains).toList();
        int from = Math.min(visibleIds.size(), (query.getPage() - 1) * query.getPageSize());
        List<Long> pageIds = visibleIds.subList(from, Math.min(visibleIds.size(), from + query.getPageSize()));

        // 3. 仅查询本页回复详情并回填回复数与可回复标记，总条数仍按整个可见分支计算
        List<CommentPublicVO> records = publicRows(article, pageIds, true, metrics);
        return new PageResult<>(query.getPage(), query.getPageSize(), Integer.toString(visibleIds.size()),
                Long.toString((visibleIds.size() + (long) query.getPageSize() - 1) / query.getPageSize()), records);
    }

    /**
     * 校验父评论归属目标文章并解析其顶层会话根 ID，防止跨文章越权读取会话
     *
     * @param article 文章 ID
     * @param parent  父评论 ID
     * @return 所属顶层根评论 ID
     */
    private long rootOfParent(long article, long parent) {
        BlogComment parentRow = commentMapper.selectById(parent);
        if (parentRow == null || parentRow.getArticleId() != article) {
            throw missing();
        }
        return resolveRootId(parentRow);
    }

    /**
     * 批量加载公开评论行并填充站内身份徽章、可见回复数及是否允许回复标记
     *
     * @param article 文章 ID
     * @param ids     本页评论 ID 列表
     * @param replies 是否按回复列表排序规则查询
     * @param metrics 当前会话树的可见性与回复数统计结果
     * @return 组装完成的公开评论列表
     */
    private List<CommentPublicVO> publicRows(long article, List<Long> ids, boolean replies, TreeMetrics metrics) {
        if (ids.isEmpty()) {
            return List.of();
        }
        // 1. 批量查询评论详情并统一回填作者的站内作者/管理员徽章
        List<CommentRow> fetched = commentMapper.publicRows(article, ids, replies);
        applyBadges(fetched);

        // 2. 逐条回填可见回复数与可回复标记，转换为前台展示视图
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
     * 分析评论节点集合的可见集合、可回复集合及自底向上汇总的可见回复数
     *
     * @param nodes  同一批或同一棵会话树的评论节点列表
     * @param viewer 当前登录读者 ID，匿名游客为 null
     * @return 树形可见性与回复统计结果
     */
    private TreeMetrics analyzeTree(List<BlogComment> nodes, Long viewer) {
        // 1. 计算当前读者的可见集合与公开可回复集合，仅为可见节点建立父子索引
        Set<Long> visible = DiscussionUtils.visible(nodes, viewer);
        Set<Long> replyable = viewer == null ? visible : DiscussionUtils.visible(nodes);
        Map<Long, List<BlogComment>> children = new HashMap<>();
        for (BlogComment node : nodes) {
            if (visible.contains(node.getCommentId())) {
                children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node);
            }
        }

        // 2. 从顶层按广度优先展开节点，确保父节点始终位于子节点之前
        List<BlogComment> ordered = new ArrayList<>(children.getOrDefault(null, List.of()));
        for (int index = 0; index < ordered.size(); index++) {
            ordered.addAll(children.getOrDefault(ordered.get(index).getCommentId(), List.of()));
        }

        // 3. 逆序自底向上累加每条可见评论的子孙回复总数
        Map<Long, Long> replyCounts = new HashMap<>();
        for (int index = ordered.size() - 1; index >= 0; index--) {
            BlogComment node = ordered.get(index);
            if (node.getParentId() != null) {
                replyCounts.merge(node.getParentId(), replyCounts.getOrDefault(node.getCommentId(), 0L) + 1, Long::sum);
            }
        }
        return new TreeMetrics(visible, replyable, children, replyCounts);
    }

    /**
     * 评论树可见性与回复统计结果快照
     *
     * @param visible     当前读者可见的评论 ID 集合
     * @param replyable   允许作为回复目标的公开评论 ID 集合
     * @param children    父评论 ID 到可见直接子评论列表的映射
     * @param replyCounts 评论 ID 到可见子孙回复总数的映射
     */
    private record TreeMetrics(Set<Long> visible, Set<Long> replyable,
            Map<Long, List<BlogComment>> children, Map<Long, Long> replyCounts) {
    }

    /**
     * 校验算术验证码并发表评论
     * 先在数据库事务外核销算术验证码并解析客户端 IP 与设备头，再通过自身代理进入写事务落库
     *
     * @param article     文章 ID
     * @param request     评论创建参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新发表的本人评论视图
     */
    @Override
    public CommentOwnVO createWithCaptcha(long article, CommentCreateDTO request, HttpServletRequest httpRequest) {
        // 1. 事务外先核销算术验证码并提取可信客户端 IP 与 User-Agent
        captchaService.verifyArithmetic(httpRequest.getHeader("X-Captcha-Id"), httpRequest.getHeader("X-Captcha-Code"));
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");

        // 2. 通过 Spring 代理调用事务方法完成评论落库
        return self.getObject().create(article, request, clientIp, userAgent);
    }

    /**
     * 在事务内发表文章评论或回复
     * 校验会员权限、站点及文章评论开关、父评论祖先链可见性，并根据审核策略与角色决定是否直接公开，同时落库图片引用与评论计数
     *
     * @param article   文章 ID
     * @param request   评论创建参数
     * @param ip        可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 新发表的本人评论视图
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.ARTICLES, CacheConstant.SEARCH},
            allEntries = true, condition = "#result.status == T(com.xuan.constant.StatusConstant).REVIEW_APPROVED")
    public CommentOwnVO create(long article, CommentCreateDTO request, String ip, String userAgent) {
        // 1. 校验当前会员会话与发表评论权限，加载站点评论策略并解析正文中的站内图片引用
        long actor = requireMember("blog:comment:create");
        BlogSiteConfig config = loadConfig();
        Set<Long> images = fileUrls.loadImages(request.getContent());
        Long parentId = request.getParentId();

        // 2. 确认目标文章公开且站点与文章均开启评论功能
        ArticleRow current = requirePublic(article);
        JsonNode policy = policy(config);
        if (!policy.get(SiteConfigConstant.ENABLED).asBoolean()
                || current.getAllowComment() != ContentConstant.ARTICLE_COMMENTS_ALLOWED) {
            throw conflict(MessageConstant.COMMENTS_CLOSED);
        }

        // 3. 若为回复评论，校验父评论归属、已审核通过且整条祖先链对外公开可回复
        Long rootId = null;
        if (parentId != null) {
            CommentRow parent = requireArticleParent(article, parentId);
            rootId = resolveRootId(parent);
            if (parent.getStatus() != StatusConstant.REVIEW_APPROVED
                    || !DiscussionUtils.visible(commentMapper.treeNodes(article, rootId)).contains(parentId)) {
                throw conflict(MessageConstant.PARENT_COMMENT_NOT_REPLYABLE);
            }
        }

        // 4. 组装纯文本评论实体（原样存储尖括号，由前端按文本节点渲染），结合角色判断是否免审后落库
        BlogComment comment = BlogComment.builder()
                .articleId(article)
                .userId(actor)
                .parentId(parentId)
                .rootId(rootId)
                .build();
        comment.setContent(request.getContent());
        comment.setLocation(ipLocationResolver.getIpLocation(ip));
        comment.setUserAgentOs(UserAgentUtils.operatingSystem(userAgent));
        comment.setUserAgentBrowser(UserAgentUtils.browser(userAgent));
        List<String> roles = authorizationProvider.getRoleList(actor, null);
        boolean reviewRequired = policy.get(SiteConfigConstant.REVIEW_REQUIRED).asBoolean()
                && !roles.contains("admin")
                && !(roles.contains("author") && current.getAuthorId() == actor);
        comment.setStatus(reviewRequired ? StatusConstant.REVIEW_PENDING : StatusConstant.REVIEW_APPROVED);
        commentMapper.insert(comment);

        // 5. 若免审直接公开，递增文章公开评论数并发布详情缓存刷新事件（待审评论不计入公开总数）
        if (!reviewRequired) {
            articleMapper.updateCommentCount(article, current.getCommentCount() + 1);
            events.publishEvent(new ArticleViewService.Detail(current.getSlug()));
        }

        // 6. 登记评论中的站内图片引用，并按本人范围回查新保存记录返回
        fileUrls.replace("COMMENT", comment.getCommentId(), images);
        CommentRow created = commentMapper.scoped(comment.getCommentId(), null, actor);
        return ownView(created, new CommentOwnVO());
    }

    /**
     * 分页查询本人发表的评论及前台定位信息
     * 仅按当前页涉及的文章与会话根批量校验可见性并计算跳转页码；文章下架后仍可查看本人历史评论
     *
     * @param query 本人评论分页与状态筛选条件
     * @return 本人评论分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CommentOwnVO> ownComments(CommentOwnQueryDTO query) {
        // 1. 复核当前会员身份并分页查询本人评论，按文章 ID 分组以便批量加载会话树
        long actor = requireMember(null);
        IPage<CommentRow> result = commentMapper.commentPage(new Page<>(query.getPage(), query.getPageSize()),
                IdUtils.parse(query.getArticleId()), actor, query.getStatus(), LocalDateTime.now(ZoneOffset.UTC));
        Map<Long, List<CommentRow>> byArticle = new HashMap<>();
        for (CommentRow row : result.getRecords()) {
            byArticle.computeIfAbsent(row.getArticleId(), id -> new ArrayList<>()).add(row);
        }

        // 2. 分文章计算公开前台定位页码，最后按原分页顺序还原返回
        Map<Long, CommentOwnVO> records = new HashMap<>();
        for (Map.Entry<Long, List<CommentRow>> entry : byArticle.entrySet()) {
            addOwnComments(entry.getKey(), entry.getValue(), actor, records);
        }
        IPage<CommentOwnVO> page = result.convert(row -> records.get(row.getCommentId()));
        return PageResult.from(page);
    }

    /**
     * 批量转换同一文章下的本人评论视图并计算前台跳转页码
     * 下架文章仍返回本人历史评论，但仅对公开文章中已通过且整链可见的评论附加跳转页码
     *
     * @param articleId 文章 ID
     * @param rows      当前页该文章下的本人评论列表
     * @param actor     当前登录用户 ID
     * @param records   评论 ID 到本人评论视图的输出映射
     */
    private void addOwnComments(long articleId, List<CommentRow> rows, long actor, Map<Long, CommentOwnVO> records) {
        // 1. 判断所属文章是否公开，收集当前页评论涉及的顶层会话根 ID
        boolean publicArticle = rows.getFirst().getArticleSlug() != null;
        Set<Long> rootIds = new HashSet<>();
        for (CommentRow row : rows) {
            rootIds.add(resolveRootId(row));
        }

        // 2. 仅为公开文章批量加载相关会话树节点并计算当前读者可见集合
        Map<Long, BlogComment> index = new HashMap<>();
        Set<Long> visible = Set.of();
        if (publicArticle) {
            List<BlogComment> nodes = commentMapper.treeNodesByRoots(articleId, rootIds);
            for (BlogComment node : nodes) {
                index.put(node.getCommentId(), node);
            }
            visible = DiscussionUtils.visible(nodes, actor);
        }

        // 3. 组装视图并按会话根复用根评论所在页码，写入结果映射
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

    /**
     * 计算指定根评论在前台公开评论列表中的所在页码
     * 缺少根节点时返回 null 不提供跳转定位
     *
     * @param articleId 文章 ID
     * @param actor     当前登录用户 ID
     * @param root      顶层根评论节点
     * @return 前台页码（从 1 开始），根节点不存在时返回 null
     */
    private Integer rootPage(long articleId, long actor, BlogComment root) {
        if (root == null) {
            return null;
        }
        long rank = commentMapper.visibleRootRank(articleId, actor, root.getCreateTime(), root.getCommentId());
        return (int) (rank / PUBLIC_ROOT_PAGE_SIZE) + 1;
    }

    /**
     * 删除本人发表的评论及其全部子回复
     * 严格限定本人归属（后台权限不能扩大该接口的数据范围），删除后清理图片引用并重算文章公开评论数
     *
     * @param id 待删除的本人评论 ID
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.ARTICLES, CacheConstant.SEARCH}, allEntries = true)
    public void deleteOwn(long id) {
        // 1. 校验删除本人评论权限并按本人范围加载目标评论
        CommentRow row = loadOwnComment(id);

        // 2. 删除目标评论及其分支下的全部子孙回复和图片引用，并重算文章公开评论数
        deleteOwnTree(row);
        recount(row);
    }

    /**
     * 分页查询后台管理评论列表
     * 按当前管理员的数据范围过滤，支持仅查询顶层根评论并批量回填站内身份徽章
     *
     * @param query 后台评论分页及筛选条件
     * @return 权限范围内的后台评论分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CommentAdminVO> adminComments(CommentAdminQueryDTO query) {
        // 1. 校验后台查询权限并确定文章作者数据范围
        Long author = requireAdmin("query");
        boolean rootOnly = query.getParentId() != null;

        // 2. 分页查询后台评论，批量补齐作者身份徽章并转换为后台视图
        IPage<CommentRow> page = commentMapper.adminPage(new Page<>(query.getPage(), query.getPageSize()),
                IdUtils.parse(query.getArticleId()), IdUtils.parse(query.getUserId()), query.getStatus(), author, rootOnly);
        applyBadges(page.getRecords());
        IPage<CommentAdminVO> result = page.convert(this::adminView);
        return PageResult.from(result);
    }

    /**
     * 查询后台评论会话详情（顶层根评论及分页回复列表）
     * 仅加载目标所属单一会话树与当前页正文；未指定页码时自动定位到目标评论所在页
     *
     * @param id    目标评论 ID（可为根评论或任意子回复）
     * @param query 回复分页条件
     * @return 包含根评论与分页回复列表的会话视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DiscussionConversationVO<CommentAdminVO> conversation(long id, DiscussionConversationQueryDTO query) {
        // 1. 按后台权限范围定位目标评论，加载所属会话树并计算目标页码与回复 ID 切片
        Long author = requireAdmin("query");
        CommentRow target = requireComment(commentMapper.scoped(id, author, null));
        List<BlogComment> nodes = commentMapper.treeNodes(target.getArticleId(), resolveRootId(target));
        ConversationPage page = DiscussionLocationUtils.conversationPage(
                id, nodes, BlogComment::getCommentId, BlogComment::getParentId,
                query.getPage(), query.getPageSize());
        if (page == null) {
            throw missing();
        }

        // 2. 加载根评论与本页回复详情，合并一次性回填站内身份徽章
        List<Long> replies = page.replyIds();
        CommentRow rootRow = requireComment(commentMapper.scoped(page.rootId(), author, null));
        List<CommentRow> replyRows = replies.isEmpty() ? List.of()
                : commentMapper.publicRows(target.getArticleId(), replies, true);
        List<CommentRow> allRows = new ArrayList<>(1 + replyRows.size());
        allRows.add(rootRow);
        allRows.addAll(replyRows);
        applyBadges(allRows);

        // 3. 组装会话根与分页回复视图返回
        List<CommentAdminVO> records = replyRows.stream().map(this::adminView).toList();
        return new DiscussionConversationVO<>(adminView(rootRow),
                page.page(), query.getPageSize(), page.total(), page.totalPages(), records);
    }

    /**
     * 根据 ID 查询后台评论详情
     * 在同一只读事务快照中读取，非公开文章的历史评论同样支持后台查看
     *
     * @param id 评论 ID
     * @return 后台评论详情视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CommentAdminVO detail(long id) {
        Long author = requireAdmin("query");
        CommentRow row = requireComment(commentMapper.scoped(id, author, null));
        applyBadges(List.of(row));
        return adminView(row);
    }

    /**
     * 发表回复时校验父评论存在且归属于当前文章
     *
     * @param article  文章 ID
     * @param parentId 父评论 ID
     * @return 已确认归属的父评论记录
     */
    private CommentRow requireArticleParent(long article, long parentId) {
        CommentRow parent = requireComment(commentMapper.scoped(parentId, null, null));
        if (parent.getArticleId() != article) {
            throw missing();
        }
        return parent;
    }

    /**
     * 校验本人删除评论权限并仅在本人评论范围内加载记录
     *
     * @param id 评论 ID
     * @return 属于当前用户的评论记录
     */
    private CommentRow loadOwnComment(long id) {
        long actor = requireMember("blog:comment:deleteOwn");
        return requireComment(commentMapper.scoped(id, null, actor));
    }

    /**
     * 读取站点评论配置记录，缺失时按 503 服务不可用拒绝发表操作
     *
     * @return 站点评论配置实体
     */
    private BlogSiteConfig loadConfig() {
        BlogSiteConfig config = commentMapper.loadConfig();
        if (config == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.COMMENT_CONFIG_UNAVAILABLE);
        }
        return config;
    }

    /**
     * 解析站点评论配置中的总开关与审核策略 JSON，格式异常时拒绝新增评论
     *
     * @param config 站点评论配置实体
     * @return 解析后的评论策略 JSON 节点
     */
    private JsonNode policy(BlogSiteConfig config) {
        return DiscussionUtils.settings(config, jsonMapper, MessageConstant.COMMENT_CONFIG_UNAVAILABLE);
    }

    /**
     * 解析评论所属会话的顶层根评论 ID，顶层根评论返回自身 ID
     *
     * @param row 评论实体
     * @return 顶层根评论 ID
     */
    private static long resolveRootId(BlogComment row) {
        return row.getRootId() != null ? row.getRootId() : row.getCommentId();
    }

    /**
     * 按页批量查询并回填评论作者的站内作者/管理员徽章，替代逐行关联子查询
     *
     * @param rows 待填充身份徽章的评论行列表
     */
    private void applyBadges(List<CommentRow> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        // 1. 提取去重后的评论作者 ID 并一次性批量查询站内徽章
        Set<Long> userIds = new HashSet<>();
        for (CommentRow row : rows) {
            userIds.add(row.getUserId());
        }
        Map<Long, DiscussionBadge> badges = new HashMap<>();
        for (DiscussionBadge badge : authorizationMapper.discussionBadgesByUsers(userIds)) {
            badges.put(badge.getUserId(), badge);
        }

        // 2. 按作者 ID 将站内作者与管理员标识回填至每条评论
        for (CommentRow row : rows) {
            DiscussionBadge badge = badges.get(row.getUserId());
            row.setSiteAuthor(badge != null && badge.isSiteAuthor());
            row.setSiteAdmin(badge != null && badge.isSiteAdmin());
        }
    }

    /**
     * 校验当前会员登录状态与会话活跃性，可选检查指定权限码
     * 每次实时复核原令牌有效性，不盲信同一请求内的身份缓存
     *
     * @param permission 需校验的权限码，无需特定权限时传入 null
     * @return 当前登录用户 ID
     */
    private long requireMember(String permission) {
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);
        if (permission != null) {
            authorizationProvider.requireScope(actor, permission);
        }
        return actor;
    }

    /**
     * 校验后台入口及评论管理权限，返回本次查询或操作应限定的文章作者 ID
     *
     * @param operation 后台评论操作权限后缀（如 query、review、moderate）
     * @return 限定文章作者 ID，具备全局范围时返回 null
     */
    private Long requireAdmin(String operation) {
        String scope = adminGuard.requireScope("blog:comment:" + operation);
        return articleAuthor(scope, operation);
    }

    /**
     * 根据操作类型与会话端计算文章作者过滤范围
     * 手机端审核操作需同时受评论查询权限范围约束，任一为 SELF 时均仅限本人文章下的评论
     *
     * @param scope     当前操作权限的数据范围
     * @param operation 后台评论操作权限后缀
     * @return 限定文章作者 ID，不限制时返回 null
     */
    private Long articleAuthor(String scope, String operation) {
        if ("review".equals(operation) && SessionUtils.isMobileToken(sessionUtils.currentToken())) {
            long actor = sessionUtils.currentUserId();
            String queryScope = authorizationProvider.requireScope(actor, "blog:comment:query");
            if (AuthConstant.SCOPE_SELF.equals(queryScope)) {
                return actor;
            }
        }
        return AuthConstant.SCOPE_ALL.equals(scope) ? null : sessionUtils.currentUserId();
    }

    /**
     * 确认目标文章当前对外公开，草稿、私密、下架及回收站文章统一返回 404
     *
     * @param id 文章 ID
     * @return 公开文章标识行
     */
    private ArticleRow requirePublic(long id) {
        ArticleRow row = articleMapper.publicById(id, LocalDateTime.now(ZoneOffset.UTC));
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 确认评论记录存在，不存在或超出权限范围时统一返回 404
     *
     * @param row 评论查询行
     * @return 已确认存在的评论行
     */
    private CommentRow requireComment(CommentRow row) {
        if (row == null) {
            throw missing();
        }
        return row;
    }

    /**
     * 删除本人评论及其下属全部子孙分支，保留同级其他回复不受影响
     *
     * @param row 待删除的本人评论记录
     */
    private void deleteOwnTree(CommentRow row) {
        // 1. 加载所属会话树并构建父子邻接表
        List<BlogComment> nodes = commentMapper.loadTree(row.getArticleId(), resolveRootId(row));
        Map<Long, List<Long>> children = new HashMap<>();
        for (BlogComment node : nodes) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getCommentId());
        }

        // 2. 展开目标节点及其所有后代分支，批量删除评论及关联图片引用
        deleteComments(BatchUtils.branches(List.of(row.getCommentId()), children));
    }

    /**
     * 级联删除文章的全部评论，与永久删除文章共用同一事务
     * 先执行拓扑剥叶检查确认父子关系无环，再批量删除评论与关联图片引用；若存在异常环路则抛错回滚整笔删文事务
     *
     * @param comments 同一事务内预加载的文章全部评论节点
     */
    @Override
    public void deleteArticleComments(List<BlogComment> comments) {
        // 1. 统计每条评论的父节点与直接子回复数，找出无子回复的末层叶子评论入队
        Map<Long, Long> parentByCommentId = new HashMap<>();
        Map<Long, Integer> remainingReplies = new HashMap<>();
        for (BlogComment comment : comments) {
            Long parentId = comment.getParentId();
            parentByCommentId.put(comment.getCommentId(), parentId);
            if (parentId != null) {
                remainingReplies.merge(parentId, 1, Integer::sum);
            }
        }

        ArrayDeque<Long> commentsWithoutReplies = new ArrayDeque<>();
        for (BlogComment comment : comments) {
            long commentId = comment.getCommentId();
            if (!remainingReplies.containsKey(commentId)) {
                commentsWithoutReplies.add(commentId);
            }
        }

        // 2. 自底向上逐层剥离叶子节点，校验评论树父子关系无环路
        int deleted = 0;
        while (!commentsWithoutReplies.isEmpty()) {
            long commentId = commentsWithoutReplies.remove();
            deleted++;
            Long parentId = parentByCommentId.get(commentId);
            if (parentId != null && remainingReplies.merge(parentId, -1, Integer::sum) == 0) {
                commentsWithoutReplies.add(parentId);
            }
        }

        // 3. 若仍有未消解节点说明父子引用异常，抛出冲突异常使永久删除事务回滚；否则统一批量清理
        if (deleted != comments.size()) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                    MessageConstant.COMMENT_RELATIONSHIP_INVALID);
        }
        deleteComments(comments.stream().map(BlogComment::getCommentId).toList());
    }

    /**
     * 批量删除指定评论记录并清理其关联的站内图片引用
     *
     * @param ids 待删除的评论 ID 列表
     */
    private void deleteComments(List<Long> ids) {
        if (!ids.isEmpty()) {
            commentMapper.deleteByIds(ids);
            fileUrls.clearBatch("COMMENT", ids);
        }
    }

    /**
     * 组装本人可读的评论基础视图字段
     *
     * @param row   评论查询结果行
     * @param value 待填充的本人评论视图实例
     * @param <T>   本人评论视图类型或其子类
     * @return 填充完成的视图对象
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
     * 组装后台审核与管理使用的评论视图，补齐作者公开信息、文章标题、子回复标识及站内徽章
     *
     * @param row 评论查询结果行
     * @return 后台评论视图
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
     * 组装前台公开评论视图，仅输出公开展示字段及可见回复数
     *
     * @param row 评论查询结果行
     * @return 前台公开评论视图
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

    /**
     * 构造被回复目标摘要，顶层根评论返回 null，子回复仅展示被回复者昵称与内容片段
     *
     * @param row 评论查询结果行
     * @return 回复目标摘要视图，根评论返回 null
     */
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
     * 提取评论作者的公开展示资料（用户 ID、昵称与头像）
     *
     * @param row 评论查询结果行
     * @return 作者公开摘要
     */
    private Author author(CommentRow row) {
        return Author.builder()
                .userId(row.getUserId())
                .nickname(row.getAuthorNickname())
                .avatar(row.getAuthorAvatar())
                .build();
    }

    /**
     * 构造统一的评论不存在异常，避免暴露权限范围外记录的存在性
     *
     * @return 404 评论不存在业务异常
     */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                MessageConstant.COMMENT_NOT_FOUND);
    }

    /**
     * 构造当前评论状态不允许操作时的 409 冲突异常
     *
     * @param message 业务冲突提示文案
     * @return 409 状态冲突业务异常
     */
    private BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, message);
    }

    /**
     * 批量审核评论
     * 校验全部目标归属与存在性后统一更新审核状态，并对状态确有变化的文章重新核算公开评论总数
     *
     * @param items  选中的评论 ID 列表
     * @param status 目标审核状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_REVIEW, target = "blog:comment", permission = "blog:comment:review")
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.ARTICLES, CacheConstant.SEARCH}, allEntries = true)
    public void reviewBatch(List<String> items, int status) {
        // 1. 解析 ID 并按审核权限范围批量校验目标评论
        List<Long> ids = BatchUtils.ids(items);
        List<CommentRow> rows = loadBatch(ids, "review");

        // 2. 筛选出审核状态确有变化所涉及的文章去重集合
        Map<Long, CommentRow> changed = new HashMap<>();
        for (CommentRow row : rows) {
            if (row.getStatus() != status) {
                changed.put(row.getArticleId(), row);
            }
        }

        // 3. 批量写入新审核状态并按受影响文章逐篇重算公开评论数
        if (!changed.isEmpty()) {
            commentMapper.review(ids, status);
            changed.values().forEach(this::recount);
        }
    }

    /**
     * 批量管理删除评论及其全部子回复
     * 支持父子混选，先校验全部目标归属并展开完整后代分支，再统一删除并按文章重算公开评论数，任一失败整批回滚
     *
     * @param ids 选中的评论 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:comment", permission = "blog:comment:moderate")
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.ARTICLES, CacheConstant.SEARCH}, allEntries = true)
    public void moderateBatch(List<String> ids) {
        // 1. 校验删除权限并展开选中评论及其全部子孙回复
        List<CommentRow> rows = loadBatch(BatchUtils.ids(ids), "moderate");
        List<Long> targets = rows.stream().map(CommentRow::getCommentId).toList();

        // 2. 批量删除评论与关联图片引用，并按受影响文章去重重算公开评论数
        deleteComments(targets);
        Map<Long, CommentRow> changed = new HashMap<>();
        rows.forEach(row -> changed.put(row.getArticleId(), row));
        changed.values().forEach(this::recount);
    }

    /**
     * 按文章最终评论树状态重新核算公开评论总数，并发布文章详情缓存失效事件
     * 父评论状态变更会连带影响整条子树可见性，因此按全树可见节点数一次性重算
     *
     * @param row 受影响文章对应的任意一条评论记录（携带文章 ID 与 slug）
     */
    private void recount(CommentRow row) {
        long article = row.getArticleId();
        long count = DiscussionUtils.visible(articleMapper.commentNodes(article)).size();
        articleMapper.updateCommentCount(article, count);
        events.publishEvent(new ArticleViewService.Detail(row.getArticleSlug()));
    }

    /**
     * 批量校验评论存在性、文章归属及后台操作数据范围
     * 管理删除（moderate）操作会自动展开各评论所属会话树中的全部子孙回复，并复核每条记录的文章归属一致性
     *
     * @param ids       待处理的评论 ID 列表
     * @param operation 后台评论操作权限后缀（review 或 moderate）
     * @return 校验通过且附带文章路径标识的完整目标评论列表
     */
    private List<CommentRow> loadBatch(List<Long> ids, String operation) {
        // 1. 校验后台操作权限与数据范围，初步定位目标评论确认数量齐全
        String scope = adminGuard.requireScope("blog:comment:" + operation);
        Long author = articleAuthor(scope, operation);
        List<CommentRow> located = commentMapper.locate(ids, author);
        if (located.size() != ids.size()) {
            throw missing();
        }

        // 2. 按文章分组收集涉及的会话根 ID，并批量加载对应文章记录
        Map<Long, Set<Long>> roots = new HashMap<>();
        Map<Long, Long> owners = new HashMap<>();
        for (CommentRow row : located) {
            roots.computeIfAbsent(row.getArticleId(), key -> new HashSet<>()).add(resolveRootId(row));
            owners.put(row.getCommentId(), row.getArticleId());
        }
        List<ArticleRow> articles = articleMapper.loadBatch(roots.keySet().stream().sorted().toList());

        // 3. 若为管理删除操作，按会话根批量拉取后代构建父子关系并展开完整待删分支
        Map<Long, List<Long>> children = new HashMap<>();
        if ("moderate".equals(operation)) {
            roots.forEach((article, rootIds) -> {
                for (BlogComment node : commentMapper.treeNodesByRoots(article, rootIds)) {
                    children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getCommentId());
                    owners.put(node.getCommentId(), article);
                }
            });
        }
        List<Long> targets = BatchUtils.branches(ids, children);
        List<CommentRow> rows = commentMapper.loadBatch(targets);

        // 4. 复核文章作者范围、记录完整度及文章归属一致性，回填文章 slug 供后续缓存失效使用
        Map<Long, String> slugs = new HashMap<>();
        for (ArticleRow article : articles) {
            if (author != null && !author.equals(article.getAuthorId())) {
                throw missing();
            }
            slugs.put(article.getArticleId(), article.getSlug());
        }
        if (rows.size() != targets.size() || articles.size() != roots.size()) {
            throw missing();
        }
        for (CommentRow row : rows) {
            if (!Objects.equals(owners.get(row.getCommentId()), row.getArticleId())) {
                throw missing();
            }
            row.setArticleSlug(slugs.get(row.getArticleId()));
        }
        return rows;
    }
}
