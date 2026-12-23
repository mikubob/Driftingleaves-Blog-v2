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
import com.xuan.constant.StatusConstant;
import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleFilter;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogCategory;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogFile;
import com.xuan.entity.BlogTag;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.ArticleMapper.ArticleTagRow;
import com.xuan.result.PageResult;
import com.xuan.service.EmailService;
import com.xuan.service.IArticleLikeService;
import com.xuan.service.IArticleService;
import com.xuan.service.ICommentService;
import com.xuan.service.IPageViewService;
import com.xuan.service.IUserService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileStorageUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.FileUrlUtils.References;
import com.xuan.utils.IdUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.MarkdownUtils.ArticleContent;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.ArchiveVO;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticleAdminVO;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.AuthorPublicVO;
import com.xuan.vo.CategoryAdminVO;
import com.xuan.vo.HotArticleVO;
import com.xuan.vo.LikedArticleVO;
import com.xuan.vo.TagAdminVO;
import com.xuan.vo.UserSummaryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 文章服务实现类
 * 按访问范围查询和管理文章，保存时核对附件引用，发布和回收后通知相关服务。
 */
@Service
@RequiredArgsConstructor
public class ArticleServiceImpl implements IArticleService {

    /**
     * 公开文章分页及搜索结果的 Spring Cache SpEL 缓存键表达式
     */
    private static final String ARTICLE_PAGE_KEY = "'page:' + #p0.page + ':' + #p0.pageSize"
            + " + ':' + (#p0.categoryId ?: '') + ':' + (#p0.tagId ?: '') + ':' + (#p0.authorId ?: '')"
            + " + ':' + (#p0.month ?: '') + ':' + (#p0.keyword ?: '')";

    /**
     * 文章数据访问接口
     */
    private final ArticleMapper articleMapper;

    /**
     * 评论服务接口，用于在永久删除文章时级联校验并清理文章评论
     */
    private final ICommentService commentService;

    /**
     * 应用事件发布器，用于在事务提交后按影响范围清理公开缓存或阅读量
     */
    private final ApplicationEventPublisher events;

    /**
     * 邮件通知服务，用于在文章首次公开发布后异步通知订阅者
     */
    private final EmailService emailService;

    /**
     * 后台权限守卫，用于校验后台入口与文章操作数据范围
     */
    private final AdminGuard adminGuard;

    /**
     * 文章点赞服务接口，用于在永久删除文章时清理点赞记录
     */
    private final IArticleLikeService articleLikeService;

    /**
     * 页面浏览记录服务接口，用于在永久删除文章时解绑浏览历史中的文章引用
     */
    private final IPageViewService pageViewService;

    /**
     * 用户服务接口，用于获取当前登录用户
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于读取当前用户 ID 与复核登录令牌状态
     */
    private final SessionUtils sessionUtils;

    /**
     * 授权提供器，用于交叉校验文章删除权限与附件查询权限
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 文件存储工具类，用于确认文章引用的站内附件处于可用状态
     */
    private final FileStorageUtils fileStorageUtils;

    /**
     * 站内文件链接工具类，用于解析、校验、渲染并替换封面、展示图及下载附件引用
     */
    private final FileUrlUtils fileUrls;

    /**
     * 清空指定分类下全部文章的分类外键
     * 必须在删除分类的外层事务中调用，保留文章原有修改时间
     *
     * @param categoryId 待清空的分类 ID
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearCategory(long categoryId) {
        articleMapper.clearCategory(categoryId);
    }

    /**
     * 分页查询对外公开的文章列表
     * 按是否携带关键字分别路由至列表缓存或搜索缓存，回源时在同一只读事务中批量补齐分类与标签，隐藏分类不影响文章展示
     *
     * @param query 公开文章分页及多维度筛选条件
     * @return 公开文章分页结果
     */
    @Override
    @Caching(cacheable = {
            @Cacheable(cacheNames = CacheConstant.ARTICLES,
                    key = ARTICLE_PAGE_KEY,
                    condition = "#p0.keyword == null && #p0.page <= 10 && #p0.pageSize <= 20"),
            @Cacheable(cacheNames = CacheConstant.SEARCH,
                    key = ARTICLE_PAGE_KEY,
                    condition = "#p0.keyword != null && #p0.page <= 3 && #p0.pageSize <= 20")
    })
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<ArticlePublicVO> publicArticles(ArticleQueryDTO query) {
        // 1. 解析月份区间及其他公开筛选参数，构造统一过滤条件
        YearMonth month = query.getMonth() == null ? null : YearMonth.parse(query.getMonth());
        ArticleFilter filter = ArticleFilter.builder()
                .publicOnly(true)
                .scopeAuthor(null)
                .keyword(query.getKeyword())
                .categoryId(IdUtils.parse(query.getCategoryId()))
                .tagId(IdUtils.parse(query.getTagId()))
                .authorId(IdUtils.parse(query.getAuthorId()))
                .status(null)
                .visibility(null)
                .trash(0)
                .from(month == null ? null : month.atDay(1).atStartOfDay())
                .until(upper(month))
                .now(now())
                .build();

        // 2. 执行文章主表分页查询，当前页为空时直接返回以跳过关联查询
        Page<ArticleRow> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<ArticleRow> raw = articleMapper.articlePage(pagination, filter);
        if (raw.getRecords().isEmpty()) {
            IPage<ArticlePublicVO> empty = raw.convert(row -> new ArticlePublicVO());
            return PageResult.from(empty);
        }

        // 3. 批量加载本页文章关联的分类与标签，组装公开文章视图
        Map<Long, BlogCategory> categories = batchCategories(raw.getRecords());
        Map<Long, List<BlogTag>> tags = batchTags(raw.getRecords());
        IPage<ArticlePublicVO> result = raw.convert(row -> {
            BlogCategory category = row.getCategoryId() == null ? null : categories.get(row.getCategoryId());
            List<BlogTag> articleTags = tags.getOrDefault(row.getArticleId(), List.of());
            return publicView(row, new ArticlePublicVO(), category, articleTags);
        });
        return PageResult.from(result);
    }

    /**
     * 分页查询拥有公开文章的作者列表
     * 列表与总数在同一只读事务快照中读取并写入作者缓存
     *
     * @param query 分页查询条件
     * @return 公开作者分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.AUTHORS,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<AuthorPublicVO> publicAuthors(PageQueryDTO query) {
        Page<AuthorPublicVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<AuthorPublicVO> result = articleMapper.authorPage(pagination, now());
        return PageResult.from(result);
    }

    /**
     * 查询单个作者的公开资料
     * 仅对存在公开文章的作者返回结果，避免通过该接口探测无公开文章账号是否存在
     *
     * @param userId 作者用户 ID
     * @return 作者公开资料视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.AUTHORS, key = "'detail:' + #p0", unless = "#result == null")
    public AuthorPublicVO publicAuthor(long userId) {
        AuthorPublicVO value = articleMapper.publicAuthor(userId, now());
        if (value == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.AUTHOR_NOT_FOUND);
        }
        return value;
    }

    /**
     * 分页查询当前登录用户点赞过的公开文章
     * 仅校验有效会话（不要求后台权限或点赞写权限），并批量装载分类与标签
     *
     * @param query 分页查询条件
     * @return 本人点赞文章分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<LikedArticleVO> likedArticles(PageQueryDTO query) {
        // 1. 复核当前用户登录状态与会话令牌有效性
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);

        // 2. 分页读取本人点赞的公开文章，空页提前返回
        Page<ArticleRow> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<ArticleRow> raw = articleMapper.likedPage(pagination, actor, now());
        if (raw.getRecords().isEmpty()) {
            IPage<LikedArticleVO> empty = raw.convert(row -> LikedArticleVO.builder().build());
            return PageResult.from(empty);
        }

        // 3. 批量补齐分类与标签，组装包含点赞时间的返回视图
        Map<Long, BlogCategory> categories = batchCategories(raw.getRecords());
        Map<Long, List<BlogTag>> tags = batchTags(raw.getRecords());
        IPage<LikedArticleVO> result = raw.convert(row -> {
            ArticlePublicVO value = publicView(row, new ArticlePublicVO(),
                    row.getCategoryId() == null ? null : categories.get(row.getCategoryId()),
                    tags.getOrDefault(row.getArticleId(), List.of()));
            return LikedArticleVO.builder().likedAt(row.getLikedAt()).article(value).build();
        });
        return PageResult.from(result);
    }

    /**
     * 根据路径标识查询公开文章完整详情
     * 在同一只读事务快照中读取主信息、正文、分类、标签、上下篇导航与同分类推荐并缓存
     *
     * @param slug 文章路径标识
     * @return 公开文章详情视图
     */
    @Override
    @Cacheable(cacheNames = CacheConstant.ARTICLE_DETAIL, key = "#p0")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ArticlePublicDetailVO publicDetail(String slug) {
        // 1. 在同一事务快照中校验并读取公开文章与正文内容
        LocalDateTime at = now();
        ArticleRow row = requireArticle(articleMapper.publicBySlug(slug, at));
        String markdown = content(row.getArticleId()).getMarkdownContent();

        // 2. 统计字数与预计阅读时长，并加载分类与标签组装基础详情
        ArticleContent parsed = MarkdownUtils.article(markdown);
        BlogCategory category = row.getCategoryId() == null ? null : articleMapper.category(row.getCategoryId());
        ArticlePublicDetailVO value = publicView(row, new ArticlePublicDetailVO(), category, articleMapper.tags(row.getArticleId()));
        value.setWordCount(parsed.wordCount());
        value.setReadingMinutes(parsed.readingMinutes());

        // 3. 补齐前后篇导航、同分类相关文章及 Markdown 原文后写入缓存
        value.setPrevArticle(articleMapper.adjacent(row, true, at));
        value.setNextArticle(articleMapper.adjacent(row, false, at));
        value.setRelatedArticles(value.getCategory() == null ? List.of() : articleMapper.related(row, at));
        value.setMarkdownContent(markdown);
        return value;
    }

    /**
     * 按 UTC 月份分页查询公开文章归档统计
     * 在同一只读事务快照中执行分页与汇总并缓存
     *
     * @param page     页码
     * @param pageSize 每页条数
     * @return 月度归档分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.ARCHIVES, key = "'page:' + #p0 + ':' + #p1", unless = "#result == null")
    public PageResult<ArchiveVO> archives(int page, int pageSize) {
        Page<ArchiveVO> pagination = new Page<>(page, pageSize);
        IPage<ArchiveVO> result = articleMapper.archives(pagination, now());
        return PageResult.from(result);
    }

    /**
     * 分页查询后台文章列表
     * 校验查询权限范围并批量装载分类与标签；请求传入的 authorId 只能进一步缩小结果集，无法突破 SELF 范围限制
     *
     * @param query 后台文章分页及多维度筛选条件
     * @return 后台文章分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<ArticleAdminVO> adminArticles(AdminArticleQueryDTO query) {
        // 1. 解析当前用户的后台文章查询数据范围并构建筛选条件
        Long scope = requireAuthorFilter("query");
        ArticleFilter filter = ArticleFilter.builder()
                .publicOnly(false)
                .scopeAuthor(scope)
                .keyword(query.getKeyword())
                .categoryId(IdUtils.parse(query.getCategoryId()))
                .tagId(IdUtils.parse(query.getTagId()))
                .authorId(IdUtils.parse(query.getAuthorId()))
                .status(query.getStatus())
                .visibility(query.getVisibility())
                .trash(query.getTrash())
                .from(null)
                .until(null)
                .now(now())
                .build();

        // 2. 分页读取后台文章主数据，空页提前返回
        Page<ArticleRow> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<ArticleRow> raw = articleMapper.articlePage(pagination, filter);
        if (raw.getRecords().isEmpty()) {
            IPage<ArticleAdminVO> empty = raw.convert(row -> new ArticleAdminVO());
            return PageResult.from(empty);
        }

        // 3. 批量加载分类与标签并转换为后台列表视图
        Map<Long, BlogCategory> categories = batchCategories(raw.getRecords());
        Map<Long, List<BlogTag>> tags = batchTags(raw.getRecords());
        IPage<ArticleAdminVO> result = raw.convert(row -> {
            BlogCategory category = row.getCategoryId() == null ? null : categories.get(row.getCategoryId());
            List<BlogTag> articleTags = tags.getOrDefault(row.getArticleId(), List.of());
            return adminView(row, new ArticleAdminVO(), category, articleTags);
        });
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询后台文章完整详情
     * 在同一只读事务快照中加载主信息、正文、升序标签及当前分类；回收站中的文章也可查看
     *
     * @param id 文章 ID
     * @return 后台文章详情视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ArticleAdminDetailVO detail(long id) {
        Long author = requireAuthorFilter("query");
        ArticleRow row = articleMapper.scoped(id, author);
        requireArticle(row);
        return profile(row);
    }

    /**
     * 创建文章草稿
     * 作者固定取当前登录用户，在单事务内完成正文大小与站内文件校验、主记录插入及正文/标签/附件关联落库
     *
     * @param request 文章写入参数
     * @return 创建后的后台文章详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:article", permission = "blog:article:create")
    public ArticleAdminDetailVO create(ArticleWriteDTO request) {
        // 1. 校验创建权限、正文大小与转载来源，并解析封面与正文中的站内文件引用
        adminGuard.requireScope("blog:article:create");
        validateWrite(request);
        References references = fileUrls.inspect(null, request.getMarkdownContent(), request.getCoverUrl());

        // 2. 校验分类存在性，并批量加载及校验引用的附件与展示图片
        Long categoryId = request.getCategoryId();
        if (categoryId != null && articleMapper.loadCategory(categoryId) == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CATEGORY_NOT_FOUND);
        }
        Set<Long> candidates = FileUrlUtils.imageIds(references.coverUrl(), request.getMarkdownContent(), references.html());
        Set<Long> allFiles = new TreeSet<>(references.fileIds());
        allFiles.addAll(candidates);
        Map<Long, BlogFile> records = fileUrls.loadFiles(allFiles);
        Set<Long> images = fileUrls.displayFiles(candidates, records);
        validateFiles(references.fileIds(), records);

        // 3. 以当前会话用户身份创建草稿主记录，获取生成的文章 ID
        BlogArticle article = BlogArticle.builder()
                .authorId(sessionUtils.currentUserId())
                .status(ContentConstant.ARTICLE_DRAFT)
                .viewCount(BigInteger.ZERO)
                .build();
        apply(article, request, references.coverUrl());
        articleMapper.insert(article);

        // 4. 保存正文、标签及文件引用关联，并回查完整详情返回
        saveContentAndRelations(article.getArticleId(), request, references.html(), references.fileIds(), images);
        ArticleRow created = articleMapper.scoped(article.getArticleId(), null);
        return profile(created);
    }

    /**
     * 更新指定文章内容与元信息
     * 按更新权限范围加载文章并禁止编辑回收站记录；若为已发布文章，还需具备发布权限并满足发布内容要求
     *
     * @param id      文章 ID
     * @param request 文章写入参数
     * @return 更新后的后台文章详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:article", permission = "blog:article:update", targetIdArgument = 0)
    public ArticleAdminDetailVO update(long id, ArticleWriteDTO request) {
        // 1. 校验正文大小与来源链接，并解析封面和正文中的站内文件引用
        validateWrite(request);
        References next = fileUrls.inspect(id, request.getMarkdownContent(), request.getCoverUrl());

        // 2. 按更新数据范围加载目标文章，校验分类及引用的站内文件
        Long scope = requireAuthorFilter("update");
        ArticleRow article = requireArticle(articleMapper.scoped(id, scope));
        Long categoryId = request.getCategoryId();
        if (categoryId != null && articleMapper.loadCategory(categoryId) == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.CATEGORY_NOT_FOUND);
        }
        Set<Long> candidates = FileUrlUtils.imageIds(next.coverUrl(), request.getMarkdownContent(), next.html());
        Set<Long> allFiles = new TreeSet<>(next.fileIds());
        allFiles.addAll(candidates);
        Map<Long, BlogFile> records = fileUrls.loadFiles(allFiles);
        Set<Long> images = fileUrls.displayFiles(candidates, records);

        // 3. 校验文章不在回收站；已发布文章需复核发布权限及可发布内容条件，再校验附件可用性
        requireNormal(article);
        if (article.getStatus() == ContentConstant.ARTICLE_PUBLISHED) {
            requireArticle(articleMapper.scoped(id, requireAuthorFilter("publish")));
            requirePublishable(request.getMarkdownContent(), request.getArticleType(), request.getOriginalUrl());
        }
        validateFiles(next.fileIds(), records);

        // 4. 在覆盖旧字段前发布缓存失效事件，再按权限范围更新主表记录
        notifyEdit(article, request);
        apply(article, request, next.coverUrl());
        articleMapper.updateArticle(article, scope);

        // 5. 全量替换正文、标签及文件引用，回查最新详情返回
        saveContentAndRelations(id, request, next.html(), next.fileIds(), images);
        ArticleRow updated = articleMapper.scoped(id, null);
        return profile(updated);
    }

    /**
     * 在更新主表旧字段前评估缓存失效范围并发布对应事件
     * 事件由事务提交后监听器消费，事务回滚时不会误清缓存
     *
     * @param article 更新前的文章快照
     * @param request 待写入的文章参数
     */
    private void notifyEdit(ArticleRow article, ArticleWriteDTO request) {
        // 1. 非已发布文章或更新前后均不公开的文章不影响前台缓存，直接跳过
        if (article.getStatus() != ContentConstant.ARTICLE_PUBLISHED) {
            return;
        }
        if (!ArticleViewService.isPublic(article) && request.getVisibility() != ContentConstant.ARTICLE_PUBLIC) {
            return;
        }

        // 2. 若可见性、分类、置顶、路径标识或标签集合任一变化，触发公开集合全量缓存失效
        if (!Objects.equals(article.getVisibility(), request.getVisibility())
                || !Objects.equals(article.getCategoryId(), request.getCategoryId())
                || !Objects.equals(article.getIsTop(), request.getIsTop())
                || !Objects.equals(article.getSlug(), request.getSlug())
                || !new HashSet<>(articleMapper.tagIdsByArticles(List.of(article.getArticleId())))
                        .equals(new HashSet<>(request.getTagIds()))) {
            events.publishEvent(new ArticleViewService.Publication());
            return;
        }

        // 3. 若标题变更，额外刷新上下篇及同分类引用到本篇标题的文章详情缓存
        if (!Objects.equals(article.getTitle(), request.getTitle())) {
            LocalDateTime at = now();
            Set<String> slugs = new HashSet<>();
            for (boolean earlier : List.of(true, false)) {
                ArticlePublicVO.Navigation neighbor = articleMapper.adjacent(article, earlier, at);
                if (neighbor != null) {
                    slugs.add(neighbor.getSlug());
                }
            }
            if (article.getCategoryId() != null) {
                slugs.addAll(articleMapper.referencingSlugs(article, at));
            }
            for (String slug : slugs) {
                events.publishEvent(new ArticleViewService.Detail(slug));
            }
        }

        // 4. 其余普通编辑仅通知刷新本篇详情与列表汇总类缓存
        events.publishEvent(new ArticleViewService.Edited(article.getSlug()));
    }

    /**
     * 查询公开文章热度排行榜
     * 在同一只读事务中读取并缓存；本月榜按 UTC 首次发布时间筛选，热度指标仍按累计阅读数或累计点赞数排序
     *
     * @param period 统计周期（如 month 或 all）
     * @param metric 排序指标（views 或 likes）
     * @param limit  返回条数上限
     * @return 热门文章列表
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.RANKINGS, key = "#p0 + ':' + #p1 + ':' + #p2", unless = "#result == null")
    public List<HotArticleVO> rankings(String period, String metric, int limit) {
        // 1. 解析统计周期对应的时间窗口，查询排行原始数据
        LocalDateTime at = now();
        YearMonth month = "month".equals(period) ? YearMonth.from(at) : null;
        LocalDateTime from = month == null ? null : month.atDay(1).atStartOfDay();
        List<ArticleRow> rows = articleMapper.rankings(from, upper(month), at,
                ContentConstant.ARTICLE_RANK_LIKES.equals(metric), limit);

        // 2. 精简转换为热门榜单展示视图并填入对应热度值
        return rows.stream().map(row -> HotArticleVO.builder()
                .articleId(row.getArticleId())
                .title(row.getTitle())
                .slug(row.getSlug())
                .summary(row.getSummary())
                .coverUrl(row.getCoverUrl())
                .viewCount(row.getViewCount())
                .likeCount(row.getLikeCount())
                .hotValue(ContentConstant.ARTICLE_RANK_LIKES.equals(metric) ? BigInteger.valueOf(row.getLikeCount()) : row.getViewCount())
                .publishTime(row.getPublishTime())
                .build()).toList();
    }

    /**
     * 核对当前会话与后台文章权限，返回本次操作应限定的作者 ID（不限制时返回 null）
     *
     * @param operation 文章操作权限后缀（如 query、update、publish、delete、purge）
     * @return 限定作者 ID，具备全局范围权限时返回 null
     */
    private Long requireAuthorFilter(String operation) {
        String scope = adminGuard.requireScope("blog:article:" + operation);
        return authorFilter(operation, scope);
    }

    /**
     * 根据操作类型与权限范围计算作者过滤条件
     * 永久删除（purge）需同时满足 purge 与 delete 两项权限的交集，任一为 SELF 时均仅限本人文章
     *
     * @param operation 文章操作权限后缀
     * @param scope     主操作权限对应的数据范围
     * @return 限定作者 ID，不限制时返回 null
     */
    private Long authorFilter(String operation, String scope) {
        if ("purge".equals(operation)) {
            long actor = sessionUtils.currentUserId();
            String deleteScope = authorizationProvider.requireScope(actor, "blog:article:delete");
            boolean unrestricted = AuthConstant.SCOPE_ALL.equals(scope) && AuthConstant.SCOPE_ALL.equals(deleteScope);
            return unrestricted ? null : actor;
        }
        return AuthConstant.SCOPE_ALL.equals(scope) ? null : sessionUtils.currentUserId();
    }

    /**
     * 校验文章引用的全部站内下载附件
     * 附件必须存在、物理文件可用，且满足当前用户的文件查询权限与上传者范围要求
     *
     * @param ids     去重后的附件文件 ID 集合
     * @param records 已批量加载的文件记录映射
     */
    private void validateFiles(Set<Long> ids, Map<Long, BlogFile> records) {
        if (CollUtil.isEmpty(ids)) {
            return;
        }
        // 1. 校验当前用户具备文件查询权限，确定可访问的文件范围
        long actor = sessionUtils.currentUserId();
        String scope = authorizationProvider.requireScope(actor, "blog:file:query");

        // 2. 按 ID 升序逐个检查附件归属范围及底层存储可用性
        for (long id : new TreeSet<>(ids)) {
            BlogFile file = records.get(id);
            if (file == null || AuthConstant.SCOPE_SELF.equals(scope) && !Long.valueOf(actor).equals(file.getUploaderId())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.REFERENCED_FILE_NOT_ACCESSIBLE);
            }
            fileStorageUtils.requireAvailable(file);
        }
    }

    /**
     * 写入前校验 Markdown 正文 UTF-8 字节大小（不超过 1 MiB）及非原创文章的来源链接格式
     * 不裁剪原文内容，也不主动抓取外部地址
     *
     * @param request 文章写入参数
     */
    private void validateWrite(ArticleWriteDTO request) {
        if (request.getMarkdownContent().getBytes(StandardCharsets.UTF_8).length > 1024 * 1024) {
            throw new BusinessException(HttpStatus.CONTENT_TOO_LARGE.value(), ErrorCodeConstant.PAYLOAD_TOO_LARGE, MessageConstant.MARKDOWN_TOO_LARGE);
        }
        if (!UrlUtils.valid(request.getOriginalUrl())
                || (request.getArticleType() != ContentConstant.ARTICLE_ORIGINAL && request.getOriginalUrl() == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.ORIGINAL_URL_REQUIRED);
        }
    }

    /**
     * 校验文章是否满足公开发布条件
     * 发布或编辑已发布文章均须具备非空白正文及合法转载来源，校验失败不得改动原状态或首次发布时间
     *
     * @param markdown 正文 Markdown 原文
     * @param type     文章类型（原创/转载/翻译）
     * @param original 原文链接
     */
    private void requirePublishable(String markdown, int type, String original) {
        if (markdown.isBlank() || !UrlUtils.valid(original) || (type != ContentConstant.ARTICLE_ORIGINAL && original == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_PUBLICATION_CONTENT);
        }
    }

    /**
     * 仅将允许编辑的字段拷贝至文章实体，防止请求参数覆盖作者、状态、计数及发布时间等受控字段
     *
     * @param article 目标文章实体
     * @param request 文章写入参数
     * @param cover   经校验规范化后的封面链接
     */
    private void apply(BlogArticle article, ArticleWriteDTO request, String cover) {
        article.setTitle(request.getTitle());
        article.setSlug(request.getSlug());
        article.setSummary(request.getSummary());
        article.setCategoryId(request.getCategoryId());
        article.setCoverUrl(cover);
        article.setArticleType(request.getArticleType());
        article.setOriginalUrl(request.getOriginalUrl());
        article.setVisibility(request.getVisibility());
        article.setIsTop(request.getIsTop());
        article.setAllowComment(request.getAllowComment());
    }

    /**
     * 在调用方事务内全量替换文章正文、升序标签及站内文件引用
     * 任意关联写入失败或标签不存在时抛出异常，触发整笔事务回滚
     *
     * @param id      文章 ID
     * @param request 文章写入参数
     * @param html    清洗渲染后的正文 HTML
     * @param fileIds 正文引用的下载附件 ID 集合
     * @param images  封面与正文引用的展示图片 ID 集合
     */
    private void saveContentAndRelations(long id, ArticleWriteDTO request, String html, Set<Long> fileIds,
            Set<Long> images) {
        // 1. 写入 Markdown 原文与安全 HTML，同步封面及正文展示图片引用
        articleMapper.saveContent(id, request.getMarkdownContent(), html);
        fileUrls.replace("ARTICLE_IMAGE", id, images);

        // 2. 清空原有标签关联并按 ID 升序重新写入，校验全部标签均真实存在
        articleMapper.clearTags(List.of(id));
        Set<Long> sortedTags = new TreeSet<>(request.getTagIds());
        if (!sortedTags.isEmpty() && articleMapper.addTags(id, sortedTags) != sortedTags.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.TAG_NOT_FOUND);
        }

        // 3. 单独替换下载附件关联，集合为空时清空全部历史附件引用
        articleMapper.clearFiles(id);
        if (CollUtil.isNotEmpty(fileIds)) {
            articleMapper.addFiles(id, new TreeSet<>(fileIds));
        }
    }

    /**
     * 确认文章记录存在，权限越界或不存在时统一返回 404 以避免泄露文章状态
     *
     * @param row 文章查询结果行
     * @return 已确认存在的文章记录
     */
    private ArticleRow requireArticle(ArticleRow row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 校验文章未处于回收站中，回收站内的文章禁止编辑或切换发布状态
     *
     * @param article 文章实体
     */
    private void requireNormal(BlogArticle article) {
        if (article.getDeletedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.TRASH_ARTICLE_READ_ONLY);
        }
    }

    /**
     * 读取文章正文记录，正文缺失按存储异常抛出 503，避免构造伪造空正文
     *
     * @param id 文章 ID
     * @return 文章正文实体
     */
    private BlogArticleContent content(long id) {
        return requireContent(articleMapper.content(id));
    }

    /**
     * 确认文章正文对象非空，缺失时禁止发布或返回残缺文章
     *
     * @param value 文章正文实体
     * @return 非空的文章正文实体
     */
    private BlogArticleContent requireContent(BlogArticleContent value) {
        if (value == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.BODY_TEMPORARILY_UNAVAILABLE);
        }
        return value;
    }

    /**
     * 在当前事务快照中组装后台文章完整编辑视图
     *
     * @param row 文章查询结果行
     * @return 含正文、分类 ID 与标签 ID 列表的后台文章详情视图
     */
    private ArticleAdminDetailVO profile(ArticleRow row) {
        // 1. 加载关联分类与升序标签，构建后台文章基础资料
        BlogCategory category = row.getCategoryId() == null ? null : articleMapper.category(row.getCategoryId());
        List<BlogTag> tags = articleMapper.tags(row.getArticleId());
        ArticleAdminDetailVO value = adminView(row, new ArticleAdminDetailVO(), category, tags);

        // 2. 补齐编辑表单所需的分类 ID、标签 ID 列表及 Markdown 正文，并校验正文内站内链接渲染
        String markdown = content(row.getArticleId()).getMarkdownContent();
        value.setCategoryId(row.getCategoryId());
        value.setTagIds(tags.stream().map(BlogTag::getTagId).toList());
        value.setMarkdownContent(markdown);
        fileUrls.render(row.getArticleId(), markdown, row.getCoverUrl());
        return value;
    }

    /**
     * 按当前页文章列表批量查询关联分类并按分类 ID 索引，避免列表页 N+1 查询
     *
     * @param rows 当前页文章行列表
     * @return 分类 ID 到分类实体的映射
     */
    private Map<Long, BlogCategory> batchCategories(List<ArticleRow> rows) {
        // 1. 收集当前页非空的分类 ID 集合
        Set<Long> categoryIds = new HashSet<>();
        for (ArticleRow row : rows) {
            if (row.getCategoryId() != null) {
                categoryIds.add(row.getCategoryId());
            }
        }
        if (categoryIds.isEmpty()) {
            return Map.of();
        }

        // 2. 一次性批量查询并按分类 ID 建立索引
        Map<Long, BlogCategory> result = new HashMap<>();
        for (BlogCategory category : articleMapper.categoriesByIds(categoryIds)) {
            result.put(category.getCategoryId(), category);
        }
        return result;
    }

    /**
     * 按当前页文章列表批量查询关联标签，并按文章 ID 分组（组内按标签 ID 升序）
     *
     * @param rows 当前页文章行列表
     * @return 文章 ID 到标签列表的映射
     */
    private Map<Long, List<BlogTag>> batchTags(List<ArticleRow> rows) {
        // 1. 提取当前页全部文章 ID
        List<Long> ids = rows.stream().map(ArticleRow::getArticleId).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }

        // 2. 批量查询标签关联并按所属文章 ID 分组
        Map<Long, List<BlogTag>> result = new HashMap<>();
        for (ArticleTagRow tag : articleMapper.tagsByArticles(ids)) {
            result.computeIfAbsent(tag.getArticleId(), key -> new ArrayList<>()).add(tag);
        }
        return result;
    }

    /**
     * 组装前台公开文章视图对象
     * 仅填充公开约定字段，隐藏状态的分类置为 null，作者信息不暴露邮箱或后台内部资料
     *
     * @param row      文章查询结果行
     * @param value    待填充的公开视图实例
     * @param category 文章关联分类，可为 null
     * @param tags     文章关联标签列表（已按 ID 升序）
     * @param <T>      公开文章视图类型或其子类
     * @return 填充完成的前台文章视图
     */
    private <T extends ArticlePublicVO> T publicView(ArticleRow row, T value, BlogCategory category,
            List<BlogTag> tags) {
        value.setArticleId(row.getArticleId());
        value.setAuthor(ArticlePublicVO.Author.builder()
                .userId(row.getAuthorId())
                .nickname(row.getAuthorNickname())
                .avatar(row.getAuthorAvatar())
                .build());
        value.setCategory(category == null || category.getStatus() != StatusConstant.ENABLED ? null : ArticlePublicVO.Category.builder()
                .categoryId(category.getCategoryId())
                .categoryName(category.getCategoryName())
                .slug(category.getSlug())
                .description(category.getDescription())
                .sortOrder(category.getSortOrder())
                .build());
        value.setTitle(row.getTitle());
        value.setSlug(row.getSlug());
        value.setSummary(row.getSummary());
        value.setCoverUrl(row.getCoverUrl());
        value.setArticleType(row.getArticleType());
        value.setOriginalUrl(row.getOriginalUrl());
        value.setIsTop(row.getIsTop());
        value.setAllowComment(row.getAllowComment());
        value.setViewCount(row.getViewCount());
        value.setLikeCount(row.getLikeCount());
        value.setCommentCount(row.getCommentCount());
        value.setPublishTime(row.getPublishTime());
        value.setCreateTime(row.getCreateTime());
        value.setUpdateTime(row.getUpdateTime());
        value.setTags(tags.stream()
                .map(tag -> ArticlePublicVO.Tag.builder()
                        .tagId(tag.getTagId())
                        .tagName(tag.getTagName())
                        .slug(tag.getSlug())
                        .build()).toList());
        return value;
    }

    /**
     * 组装后台管理文章视图对象，保留完整分类、标签、作者摘要及当前互动计数
     *
     * @param row      文章查询结果行
     * @param value    待填充的后台视图实例
     * @param category 文章关联分类，可为 null
     * @param tags     文章关联标签列表
     * @param <T>      后台文章视图类型或其子类
     * @return 填充完成的后台文章视图
     */
    private <T extends ArticleAdminVO> T adminView(ArticleRow row, T value, BlogCategory category,
            List<BlogTag> tags) {
        value.setArticleId(row.getArticleId());
        value.setAuthorId(row.getAuthorId());
        value.setAuthor(UserSummaryVO.builder()
                .userId(row.getAuthorId())
                .nickname(row.getAuthorNickname())
                .build());
        value.setCategory(CategoryAdminVO.from(category));
        value.setTitle(row.getTitle());
        value.setSlug(row.getSlug());
        value.setSummary(row.getSummary());
        value.setCoverUrl(row.getCoverUrl());
        value.setArticleType(row.getArticleType());
        value.setOriginalUrl(row.getOriginalUrl());
        value.setStatus(row.getStatus());
        value.setVisibility(row.getVisibility());
        value.setIsTop(row.getIsTop());
        value.setAllowComment(row.getAllowComment());
        value.setViewCount(row.getViewCount());
        value.setLikeCount(row.getLikeCount());
        value.setCommentCount(row.getCommentCount());
        value.setPublishTime(row.getPublishTime());
        value.setDeletedAt(row.getDeletedAt());
        value.setCreateTime(row.getCreateTime());
        value.setUpdateTime(row.getUpdateTime());
        value.setTags(tags.stream().map(TagAdminVO::from).toList());
        return value;
    }

    /**
     * 计算月份筛选的开区间上界（下月 1 日零点）
     * 对 9999-12 不设上界，避免溢出 MySQL DATETIME 上限
     *
     * @param month 目标年月，可为 null
     * @return 开区间结束时间，无需限制时返回 null
     */
    private LocalDateTime upper(YearMonth month) {
        return month == null || month.equals(YearMonth.of(9999, 12)) ? null : month.plusMonths(1).atDay(1)
                .atStartOfDay();
    }

    /**
     * 生成精确到毫秒的当前 UTC 时间（对应数据库 DATETIME(3)），不依赖宿主机时区或客户端时钟
     *
     * @return 当前 UTC 时间
     */
    private LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 批量发布或下架文章
     * 整批校验数据范围、状态迁移合法性、正文与附件可用性后统一更新，并按影响范围发布缓存失效与新文章邮件通知
     *
     * @param items  选中的文章 ID 列表
     * @param status 目标发布状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:article", permission = "blog:article:publish")
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 解析 ID 并按发布权限范围批量加载目标文章；若为发布操作则同步批量加载正文
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = loadBatch(ids, "publish");
        boolean publish = status == ContentConstant.ARTICLE_PUBLISHED;
        Map<Long, BlogArticleContent> contents = new HashMap<>();
        if (publish) {
            for (BlogArticleContent content : articleMapper.contentsByIds(ids)) {
                contents.put(content.getArticleId(), content);
            }
        }

        // 2. 逐篇校验非回收站、禁止草稿直接下架、发布正文与来源合法性，汇总待校验附件及首次公开通知列表
        Set<Long> files = new TreeSet<>();
        List<Long> notifications = new ArrayList<>();
        for (ArticleRow row : batch.rows()) {
            requireNormal(row);
            if (row.getStatus() == ContentConstant.ARTICLE_DRAFT && status == ContentConstant.ARTICLE_OFFLINE) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.PUBLISH_DRAFT_FIRST);
            }
            if (!publish) {
                continue;
            }
            long id = row.getArticleId();
            String markdown = requireContent(contents.get(id)).getMarkdownContent();
            requirePublishable(markdown, row.getArticleType(), row.getOriginalUrl());
            files.addAll(fileUrls.inspect(id, markdown, row.getCoverUrl()).fileIds());
            if (row.getPublishTime() == null && row.getVisibility() == ContentConstant.ARTICLE_PUBLIC) {
                notifications.add(id);
            }
        }

        // 3. 去重后一次性校验全部引用附件，并统一更新文章发布状态
        validateFiles(files, fileUrls.loadFiles(files));
        articleMapper.updateStatus(ids, batch.author(), status, publish ? now() : null);

        // 4. 仅当存在公开文章进出公开集合时触发全量缓存失效，并为首次公开发布的文章安排异步邮件通知
        if (batch.rows().stream().anyMatch(row -> row.getVisibility() == ContentConstant.ARTICLE_PUBLIC
                && row.getStatus() != status)) {
            events.publishEvent(new ArticleViewService.Publication());
        }
        notifications.forEach(emailService::afterArticlePublished);
    }

    /**
     * 批量将文章移入回收站
     * 校验全部目标归属与存在性后统一软删除，若包含对外公开文章则触发公开缓存失效，任一失败整批回滚
     *
     * @param items 选中的文章 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:article", permission = "blog:article:delete")
    public void recycleBatch(List<String> items) {
        // 1. 解析 ID 并校验全部文章在删除权限范围内存在
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = loadBatch(ids, "delete");

        // 2. 若目标中包含公开文章则登记公开集合缓存失效事件，再统一标记移入回收站
        if (batch.rows().stream().anyMatch(ArticleViewService::isPublic)) {
            events.publishEvent(new ArticleViewService.Publication());
        }
        articleMapper.recycle(ids, batch.author(), now());
    }

    /**
     * 批量从回收站恢复文章
     * 确认全部目标均位于回收站内后统一恢复为下架状态，避免恢复即误公开
     *
     * @param items 选中的文章 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_RESTORE, target = "blog:article", permission = "blog:article:restore")
    public void restoreBatch(List<String> items) {
        // 1. 解析 ID 并校验恢复权限与目标文章存在性
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = loadBatch(ids, "restore");

        // 2. 确认全部文章均处于回收站中，统一恢复为下架状态
        requireTrash(batch.rows(), MessageConstant.ARTICLE_NOT_IN_TRASH);
        articleMapper.restore(ids, batch.author(), ContentConstant.ARTICLE_OFFLINE);
    }

    /**
     * 批量永久删除回收站中的文章
     * 校验 purge 与 delete 权限交集及回收站状态后，在单事务内清理评论、正文、标签、点赞、文件引用及浏览关联并删除主表，提交后清理 Redis 阅读量
     *
     * @param items 选中的文章 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_PURGE, target = "blog:article", permission = "blog:article:purge")
    public void purgeBatch(List<String> items) {
        // 1. 解析 ID，校验永久删除权限范围并确认目标全部位于回收站内
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = loadBatch(ids, "purge");
        requireTrash(batch.rows(), MessageConstant.DELETE_REQUIRES_TRASH);

        // 2. 按依赖顺序清理评论、正文、标签、点赞与文件引用，并解绑浏览历史（保留浏览记录与物理文件本身）
        commentService.deleteArticleComments(batch.comments());
        articleMapper.deleteContent(ids);
        articleMapper.clearTags(ids);
        articleLikeService.deleteByArticle(ids);
        fileUrls.clearBatch("ARTICLE", ids);
        fileUrls.clearBatch("ARTICLE_IMAGE", ids);
        pageViewService.clearArticle(ids);

        // 3. 按权限范围删除文章主记录，并发布事务提交后的阅读量缓存清理事件
        if (articleMapper.deleteScoped(ids, batch.author()) != ids.size()) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
        events.publishEvent(new ArticleViewService.Purged(ids));
    }

    /**
     * 校验批量目标文章均位于回收站中，非回收站文章禁止执行恢复或永久删除
     *
     * @param rows    目标文章行列表
     * @param message 状态冲突时的错误提示文案
     */
    private void requireTrash(List<ArticleRow> rows, String message) {
        if (rows.stream().anyMatch(row -> row.getDeletedAt() == null)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, message);
        }
    }

    /**
     * 批量文章操作上下文快照
     *
     * @param rows     已校验存在与归属的目标文章列表
     * @param author   本次操作限定的作者 ID，全局权限时为 null
     * @param comments 永久删除场景下预加载的关联评论列表
     */
    private record ArticleBatch(List<ArticleRow> rows, Long author, List<BlogComment> comments) {
    }

    /**
     * 批量校验文章存在性与操作者的数据范围权限
     * 永久删除操作会一并预加载关联评论供级联拓扑校验使用
     *
     * @param ids       文章 ID 列表
     * @param operation 文章操作权限后缀
     * @return 校验通过的批量操作上下文
     */
    private ArticleBatch loadBatch(List<Long> ids, String operation) {
        // 1. 解析当前操作的作者数据范围并批量查询文章记录
        Long author = requireAuthorFilter(operation);
        List<ArticleRow> rows = articleMapper.loadBatch(ids);

        // 2. 若数量缺失或存在越权文章统一抛出 404，不泄露范围外记录状态
        if (rows.size() != ids.size()
                || author != null && rows.stream().anyMatch(row -> !author.equals(row.getAuthorId()))) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }

        // 3. 永久删除场景顺带读取关联评论列表，组装批量上下文返回
        List<BlogComment> comments = "purge".equals(operation) ? articleMapper.loadComments(ids) : List.of();
        return new ArticleBatch(rows, author, comments);
    }
}
