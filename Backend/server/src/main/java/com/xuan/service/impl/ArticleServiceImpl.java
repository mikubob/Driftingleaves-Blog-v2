package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.cache.ArticleCache;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleQueryDTO;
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
import com.xuan.integration.SessionManager;
import com.xuan.mapper.ArticleMapper.ArticleTagRow;
import com.xuan.mapper.ArticleMapper;
import com.xuan.model.ArticleFilter;
import com.xuan.model.ArticleRow;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IArticleLikeService;
import com.xuan.service.IArticleService;
import com.xuan.service.ICommentService;
import com.xuan.service.IPageViewService;
import com.xuan.service.ITagService;
import com.xuan.service.IUserService;
import com.xuan.support.ArticleAttachmentResolver.References;
import com.xuan.support.ArticleAttachmentResolver;
import com.xuan.support.FileReferences;
import com.xuan.support.FileStore;
import com.xuan.support.SubscriptionNotifier;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.MarkdownUtils.ArticleContent;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.ArchiveVO;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticleAdminVO;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.AuthorPublicVO;
import com.xuan.vo.HotArticleVO;
import com.xuan.vo.LikedArticleVO;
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
 * 文章服务实现类，管理文章查询、编辑、发布和回收站。
 * 编辑时依次锁操作者、新分类、文件、标签和文章，锁后复核权限。文章、正文、关联和成功日志一起提交。
 */
@Service
@RequiredArgsConstructor
public class ArticleServiceImpl extends ServiceImpl<ArticleMapper, BlogArticle> implements IArticleService {

    private static final String ARTICLE_PAGE_KEY = "'page:' + #p0.page + ':' + #p0.pageSize"
            + " + ':' + (#p0.categoryId ?: '') + ':' + (#p0.tagId ?: '') + ':' + (#p0.authorId ?: '')"
            + " + ':' + (#p0.month ?: '') + ':' + (#p0.keyword ?: '')";

    private final ArticleMapper articleMapper;
    private final ICommentService commentService;
    private final ITagService tagService;
    private final ApplicationEventPublisher events;
    private final SubscriptionNotifier subscriptionNotifier;
    private final AdminGuard adminGuard;
    private final IArticleLikeService articleLikeService;
    private final IPageViewService pageViewService;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final ArticleAttachmentResolver articleAttachmentResolver;
    private final FileStore fileStore;
    private final FileReferences fileReferences;

    /** 保存文章前锁定的文件和标签。 */
    private record LockedRelations(Map<Long, BlogFile> files, Set<Long> tags, Set<Long> originalTags) {

    }

    /**
     * 删除分类时清空文章分类，保留文章修改时间。
     *
     * @param categoryId 待删除的分类 ID
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearCategory(long categoryId) {
        articleMapper.clearCategory(categoryId);
    }

    /**
     * 分页查询公开文章，回源时在同一只读事务中组装完整页面，隐藏分类不影响文章展示。
     *
     * @param query 公开请求过滤
     * @return 稳定置顶/发布时间/ID倒序分页，不改变阅读数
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
        // 1. 将月份等公开筛选条件转换为查询范围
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
        // 2. 先查文章页，空页跳过关联查询
        Page<ArticleRow> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<ArticleRow> raw = articleMapper.articlePage(pagination, filter);
        if (raw.getRecords().isEmpty()) {
            IPage<ArticlePublicVO> empty = raw.convert(row -> new ArticlePublicVO());
            return PageResult.from(empty);
        }
        // 3. 批量补齐分类和标签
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
     * 分页查询有公开文章的作者，列表和总数在同一个只读事务中读取。
     *
     * @param query 分页及筛选条件
     * @return 有公开文章的作者分页结果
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
     * 查询作者公开资料，不能据此判断没有公开文章的账号是否存在。
     *
     * @param userId 作者账号 ID
     * @return 作者的公开资料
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
     * 查询本人点赞的文章，批量装载分类和标签，不要求后台权限或点赞写权限。
     *
     * @param query 分页及筛选条件
     * @return 本人点赞的公开文章分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<LikedArticleVO> likedArticles(PageQueryDTO query) {
        // 1. 确认当前用户及会话有效
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        // 2. 分页读取本人点赞记录
        Page<ArticleRow> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<ArticleRow> raw = articleMapper.likedPage(pagination, actor, now());
        if (raw.getRecords().isEmpty()) {
            IPage<LikedArticleVO> empty = raw.convert(row -> LikedArticleVO.builder().build());
            return PageResult.from(empty);
        }
        // 3. 按本页文章批量加载关联数据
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
     * 查询公开文章详情，缓存命中时直接返回完整详情。
     *
     * @param slug 已校验的大小写敏感slug
     * @return 安全公开详情，不以 Token 放宽公开条件
     */
    @Override
    @Cacheable(cacheNames = CacheConstant.ARTICLE_DETAIL, key = "#p0")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ArticlePublicDetailVO publicDetail(String slug) {
        // 在同一快照中读取公开文章和正文，完整组装后再缓存。
        LocalDateTime at = now();
        ArticleRow row = requireArticle(articleMapper.publicBySlug(slug, at));
        String markdown = content(row.getArticleId()).getMarkdownContent();
        ArticleContent parsed = MarkdownUtils.article(markdown);
        BlogCategory category = row.getCategoryId() == null ? null : articleMapper.category(row.getCategoryId());
        ArticlePublicDetailVO value = publicView(row, new ArticlePublicDetailVO(), category, articleMapper.tags(row.getArticleId()));
        value.setMarkdownLinks(parsed.blogLinks());
        value.setWordCount(parsed.wordCount());
        value.setReadingMinutes(parsed.readingMinutes());
        // 2. 关联前后篇和推荐文章
        value.setPrevArticle(articleMapper.adjacent(row, true, at));
        value.setNextArticle(articleMapper.adjacent(row, false, at));
        value.setRelatedArticles(value.getCategory() == null ? List.of() : articleMapper.related(row, at));
        value.setMarkdownContent(markdown);
        return value;
    }

    /**
     * 按 UTC 月份查询公开文章归档，在同一个只读事务中读取，分页和统计使用相同条件。
     *
     * @param page 已校验的页码
     * @param pageSize 已校验的页大小
     * @return 月份倒序分页，不读取正文或改变阅读数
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
     * 分页查询后台文章并批量装载分类和标签；authorId 只能缩小范围，不能扩大 SELF。
     *
     * @param query 后台分页、状态、回收站及字面关键词
     * @return 修改时间及ID倒序列表，不携带正文
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<ArticleAdminVO> adminArticles(AdminArticleQueryDTO query) {
        // 1. 根据权限限定可查询的作者范围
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
        // 2. 按后台条件分页读取文章
        Page<ArticleRow> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<ArticleRow> raw = articleMapper.articlePage(pagination, filter);
        if (raw.getRecords().isEmpty()) {
            IPage<ArticleAdminVO> empty = raw.convert(row -> new ArticleAdminVO());
            return PageResult.from(empty);
        }
        // 3. 批量加载分类和标签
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
     * 根据 ID 查询文章详情，在同一个只读事务中读取资料、正文、升序标签和当前分类；回收站文章也能查。
     *
     * @param id 目标文章
     * @return 约定的后台详情；范围外统一404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ArticleAdminDetailVO detail(long id) {
        Long author = requireAuthorFilter("query");
        ArticleRow row = articleMapper.scoped(id, author, false);
        requireArticle(row);
        return profile(row);
    }

    /**
     * 创建文章草稿，作者取当前会话，正文、标签和文件引用随草稿一起提交。
     *
     * @param request 已校验的字段及 POST 默认值，创建时不得包含本站附件
     * @return 创建后的完整详情；唯一键或关联失败一起回滚文章资料、正文、标签和日志
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:article", permission = "blog:article:create")
    public ArticleAdminDetailVO create(ArticleWriteDTO request) {
        // 1. 锁住操作者，复核创建权限并检查正文和封面。
        adminGuard.lockActorAndRequireScope("blog:article:create");
        validateWrite(request);
        References references = articleAttachmentResolver.inspect(null, request.getMarkdownContent(), request.getCoverUrl());

        // 2. 依次锁分类、展示图片和标签，避免保存期间引用目标被删。
        Long categoryId = request.getCategoryId();
        if (categoryId != null && articleMapper.lockCategory(categoryId) == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CATEGORY_NOT_FOUND);
        }
        Set<Long> images = fileReferences.lockImages(references.coverUrl(), request.getMarkdownContent(), references.html());
        Set<Long> lockedTags = tagService.lockExistingTagsForArticle(request.getTagIds());
        requireTags(lockedTags, request.getTagIds());

        // 3. 等锁期间会话或权限可能失效，写入前再次检查。
        adminGuard.requireScope("blog:article:create");

        // 4. 用当前用户创建草稿，取得文章 ID。
        BlogArticle article = BlogArticle.builder()
                .authorId(sessionManager.currentUserId())
                .status(ContentConstant.ARTICLE_DRAFT)
                .viewCount(BigInteger.ZERO)
                .build();
        apply(article, request, references.coverUrl());
        articleMapper.insert(article);

        // 5. 保存正文和关联，回查完整详情。
        saveContentAndRelations(article.getArticleId(), request, references.html(), references.fileIds(), images);
        ArticleRow created = articleMapper.scoped(article.getArticleId(), null, false);
        return profile(created);
    }

    /**
     * 根据 ID 更新文章，先锁分类、文件和标签再锁文章，复核权限后替换内容。已发布文章还要检查发布权限。
     *
     * @param id 目标文章
     * @param request PUT全部允许字段
     * @return 新详情；引用、关联、权限或审计失败整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:article", permission = "blog:article:update", targetIdArgument = 0)
    public ArticleAdminDetailVO update(long id, ArticleWriteDTO request) {
        // 1. 校验请求内容并解析正文和封面中引用的站内文件。
        validateWrite(request);
        References next = articleAttachmentResolver.inspect(id, request.getMarkdownContent(), request.getCoverUrl());

        // 2. 锁住操作者，确认文章在可编辑范围内。
        String updateScope = adminGuard.lockActorAndRequireScope("blog:article:update");
        Long scope = authorFilter("update", updateScope);
        requireArticle(articleMapper.scoped(id, scope, false));

        // 2.1 先锁新分类，再合并新旧文件和标签，按文件、标签的顺序加锁。
        Long categoryId = request.getCategoryId();
        boolean categoryExists = categoryId == null || articleMapper.lockCategory(categoryId) != null;
        Set<Long> candidates = FileReferences.imageIds(next.coverUrl(), request.getMarkdownContent(), next.html());
        Set<Long> allFiles = new TreeSet<>(next.fileIds());
        allFiles.addAll(candidates);
        LockedRelations locked = lockRelations(List.of(id), allFiles, request.getTagIds());
        Set<Long> images = fileReferences.displayFiles(candidates, locked.files());

        // 2.2 最后锁文章，复核权限，已发布文章还要满足发布条件。
        ArticleRow article = lockArticle(id, "update", locked);
        requireNormal(article);
        if (article.getStatus() == ContentConstant.ARTICLE_PUBLISHED) {
            requirePublishable(request.getMarkdownContent(), request.getArticleType(), request.getOriginalUrl());
        }

        // 3. 拿齐锁后检查文件是否可引用，以及分类、标签是否仍然存在。
        validateFiles(next.fileIds(), locked.files());
        if (!categoryExists) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.CATEGORY_NOT_FOUND);
        }
        requireTags(locked.tags(), request.getTagIds());

        // 4. 按当前权限范围更新文章主表。
        notifyEdit(article, request, locked);
        apply(article, request, next.coverUrl());
        articleMapper.updateArticle(article, requireAuthorFilter("update"));

        // 5. 替换正文、标签和文件引用，再回查详情。
        saveContentAndRelations(id, request, next.html(), next.fileIds(), images);
        ArticleRow updated = articleMapper.scoped(id, null, false);
        return profile(updated);
    }

    /** 在覆盖旧字段前记录失效范围，事务回滚时不触碰缓存。 */
    private void notifyEdit(ArticleRow article, ArticleWriteDTO request, LockedRelations locked) {
        if (article.getStatus() != ContentConstant.ARTICLE_PUBLISHED) {
            return;
        }
        if (!ArticleCache.isPublic(article) && request.getVisibility() != ContentConstant.ARTICLE_PUBLIC) {
            return;
        }
        if (!Objects.equals(article.getVisibility(), request.getVisibility())
                || !Objects.equals(article.getCategoryId(), request.getCategoryId())
                || !Objects.equals(article.getIsTop(), request.getIsTop())
                || !Objects.equals(article.getSlug(), request.getSlug())
                || !locked.originalTags().equals(new HashSet<>(request.getTagIds()))) {
            events.publishEvent(new ArticleCache.Publication());
            return;
        }
        // 标题同时出现在上下篇和同分类推荐里，正文编辑只清本篇详情。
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
                events.publishEvent(new ArticleCache.Detail(slug));
            }
        }
        events.publishEvent(new ArticleCache.Edited(article.getSlug()));
    }

    /**
     * 查询公开文章排行，在同一个只读事务中读取；本月榜按 UTC 首次发布时间筛选，热度仍按累计数排名。
     *
     * @param period site或month
     * @param metric view或like
     * @param limit 已校验的1..20
     * @return 稳定热度/发布时间/ID倒序列表，不增加阅读计数
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.RANKINGS, key = "#p0 + ':' + #p1 + ':' + #p2", unless = "#result == null")
    public List<HotArticleVO> rankings(String period, String metric, int limit) {
        // 1. 按榜单周期确定统计起点
        LocalDateTime at = now();
        YearMonth month = "month".equals(period) ? YearMonth.from(at) : null;
        LocalDateTime from = month == null ? null : month.atDay(1).atStartOfDay();
        List<ArticleRow> rows = articleMapper.rankings(from, upper(month), at,
                ContentConstant.ARTICLE_RANK_LIKES.equals(metric), limit);
        // 2. 只提取排行展示所需的字段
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
     * 核对当前会话和后台权限，返回本次操作可访问的作者范围。永久删除还要满足删除权限。
     *
     * @param operation 文章操作后缀
     * @return ALL 返回 null，SELF 返回当前作者 ID，交给 SQL 限制范围
     */
    private Long requireAuthorFilter(String operation) {
        String scope = adminGuard.requireScope("blog:article:" + operation);
        return authorFilter(operation, scope);
    }

    /**
     * 永久删除取 purge 和 delete 两项权限的交集，任一为 SELF 都要限制作者。
     *
     * @param operation 操作权限后缀
     * @param scope 当前操作的数据范围
     * @return SQL 使用的作者 ID，全部范围返回 null
     */
    private Long authorFilter(String operation, String scope) {
        if ("purge".equals(operation)) {
            long actor = sessionManager.currentUserId();
            String deleteScope = authorizationProvider.requireScope(actor, "blog:article:delete");
            boolean unrestricted = AuthConstant.SCOPE_ALL.equals(scope) && AuthConstant.SCOPE_ALL.equals(deleteScope);
            return unrestricted ? null : actor;
        }
        return AuthConstant.SCOPE_ALL.equals(scope) ? null : sessionManager.currentUserId();
    }

    /**
     * 按 ID 升序锁住整批文章引用的文件和标签。
     *
     * @param articleIds 文章 ID 列表
     * @param addedFiles 本次新增的文件 ID
     * @param addedTags 待写入的标签 ID
     * @return 已锁定的文件和标签
     */
    private LockedRelations lockRelations(List<Long> articleIds, Set<Long> addedFiles, List<Long> addedTags) {
        // 1. 合并已有和待写入的文件引用，按 ID 升序锁文件，锁完再处理标签。
        Set<Long> fileIds = new TreeSet<>(articleMapper.fileIdsByArticles(articleIds));
        fileIds.addAll(addedFiles);
        Map<Long, BlogFile> lockedFiles = fileReferences.lockFiles(fileIds);

        // 2. 合并已有和待写入的标签，统一拿共享锁，防止保存期间标签被删。
        Set<Long> originalTags = new HashSet<>(articleMapper.tagIdsByArticles(articleIds));
        Set<Long> tagIds = new HashSet<>(originalTags);
        tagIds.addAll(addedTags);
        Set<Long> lockedTags = tagService.lockExistingTagsForArticle(tagIds);
        return new LockedRelations(lockedFiles, lockedTags, originalTags);
    }

    /**
     * 锁住文章后复核权限，关联已变化时要求重新读取。
     *
     * @param id 文章 ID
     * @param operation 操作权限后缀
     * @param locked 已锁定的文件和标签
     * @return 权限通过的文章
     */
    private ArticleRow lockArticle(long id, String operation, LockedRelations locked) {
        // 1. 拿到文章锁后重查会话和操作范围。编辑已发布文章时同时检查发布权限。
        Long scope = requireAuthorFilter(operation);
        requireArticle(articleMapper.scoped(id, scope, true));

        scope = requireAuthorFilter(operation);
        ArticleRow current = requireArticle(articleMapper.scoped(id, scope, false));
        if ("update".equals(operation) && current.getStatus() == ContentConstant.ARTICLE_PUBLISHED) {
            Long publishScope = requireAuthorFilter("publish");
            requireArticle(articleMapper.scoped(id, publishScope, false));
        }

        // 2. 若有新引用，让客户端重新读取，避免反过来补锁。
        List<Long> currentTags = articleMapper.tagIdsByArticles(List.of(id));
        if (!locked.files().keySet().containsAll(articleMapper.fileIds(id))
                || !locked.tags().containsAll(currentTags)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.REFERENCES_CHANGED);
        }
        return current;
    }

    /**
     * 检查文章附件，文件必须存在、可用，并满足文件查询权限和上传者范围。
     *
     * @param ids 已在文章锁前升序取得行锁的文件ID集合
     * @param locked 加文章锁前已读取并加锁的文件资料；缺失的文件不能等文章加锁后再补锁
     */
    private void validateFiles(Set<Long> ids, Map<Long, BlogFile> locked) {
        if (CollUtil.isEmpty(ids)) {
            return;
        }
        // 1. 确定当前用户可访问的文件范围
        long actor = sessionManager.currentUserId();
        String scope = authorizationProvider.requireScope(actor, "blog:file:query");
        // 2. 锁定的文件已包含上传者，直接核对本人范围和存储可用性。
        for (long id : new TreeSet<>(ids)) {
            BlogFile file = locked.get(id);
            if (file == null || AuthConstant.SCOPE_SELF.equals(scope) && !Long.valueOf(actor).equals(file.getUploaderId())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.REFERENCED_FILE_NOT_ACCESSIBLE);
            }
            fileStore.requireAvailable(file);
        }
    }

    /**
     * 拒绝写入不存在的标签。
     *
     * @param existingTags 已锁定的有效标签 ID
     * @param requestedTags 待写入的标签 ID
     */
    private void requireTags(Set<Long> existingTags, List<Long> requestedTags) {
        if (!existingTags.containsAll(requestedTags)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.TAG_NOT_FOUND);
        }
    }

    /**
     * 写入前查解码后的 Markdown UTF-8 大小和转载来源，不裁剪原文，也不抓外部地址。
     *
     * @param request 已完成JSON、Unicode、枚举和集合格式验证的请求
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
     * 发布和编辑已发布文章都得有非空白正文及合法来源，失败不能改原状态和首次发布时间。
     *
     * @param markdown 当前或候选Markdown源
     * @param type 1原创、2转载、3翻译
     * @param original 外部来源URL；转载/翻译不得为空
     */
    private void requirePublishable(String markdown, int type, String original) {
        if (markdown.isBlank() || !UrlUtils.valid(original) || (type != ContentConstant.ARTICLE_ORIGINAL && original == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_PUBLICATION_CONTENT);
        }
    }

    /**
     * 只把允许修改的字段填进去，不能让 DTO 覆盖作者、状态、计数和发布时间等字段。
     *
     * @param article 新草稿或当前锁定文章
     * @param request 已通过入口和业务校验的完整内容
     * @param cover 已整理好格式的封面 URL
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
     * 调用方事务里完整替换正文、升序标签及站内文件引用，插入或成功日志失败就整笔回滚。
     *
     * @param id 新建或已锁定文章ID
     * @param request 完整正文和标签集合，字典已锁定
     * @param html 服务端生成并清理后的公开 HTML
     * @param fileIds 文章上下文附件id
     * @param images 公开展示图片id
     */
    private void saveContentAndRelations(long id, ArticleWriteDTO request, String html, Set<Long> fileIds,
            Set<Long> images) {
        // 1. 保存正文和清理后的 HTML，同步封面与正文中的展示图片引用。
        articleMapper.saveContent(id, request.getMarkdownContent(), html);
        fileReferences.replace("ARTICLE_IMAGE", id, images);

        // 2. 先清空原标签关联，再按 ID 升序写入新标签。
        articleMapper.clearTags(List.of(id));
        Set<Long> sortedTags = new TreeSet<>(request.getTagIds());
        if (!sortedTags.isEmpty()) {
            articleMapper.addTags(id, sortedTags);
        }

        // 3. 单独替换下载附件关联，空集合表示移除所有附件。
        articleMapper.clearFiles(id);
        if (CollUtil.isNotEmpty(fileIds)) {
            articleMapper.addFiles(id, new TreeSet<>(fileIds));
        }
    }

    /**
     * 权限和范围通过后再查文章是否存在，越界也报 404，不泄露文章状态。
     *
     * @param row 已落实操作范围的SQL结果
     * @return 非空文章，缺失和越界统一404
     */
    private ArticleRow requireArticle(ArticleRow row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 检查是否在回收站；回收站文章不能编辑或发布。
     *
     * @param article 已锁定的文章，回收状态返回409
     */
    private void requireNormal(BlogArticle article) {
        if (article.getDeletedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.TRASH_ARTICLE_READ_ONLY);
        }
    }

    /**
     * 文章没正文就按存储故障处理，不能编个空正文返回，也不能创建孤立文章。
     *
     * @param id 同一个只读事务或当前行锁内的文章id
     * @return 存在的正文；缺失返回503使写事务回滚
     */
    private BlogArticleContent content(long id) {
        return requireContent(articleMapper.content(id));
    }

    /** 正文缺失时禁止发布或返回不完整的文章。 */
    private BlogArticleContent requireContent(BlogArticleContent value) {
        if (value == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.BODY_TEMPORARILY_UNAVAILABLE);
        }
        return value;
    }

    /**
     * 在同一事务中读取资料。
     *
     * @param row 最新文章资料
     * @return 后台Markdown，不包含计数、审计时间和根据正文计算的阅读信息
     */
    private ArticleAdminDetailVO profile(ArticleRow row) {
        // 1. 加载分类和标签并构建管理端详情
        BlogCategory category = row.getCategoryId() == null ? null : articleMapper.category(row.getCategoryId());
        List<BlogTag> tags = articleMapper.tags(row.getArticleId());
        ArticleAdminDetailVO value = adminView(row, new ArticleAdminDetailVO(), category, tags);
        // 2. 补齐编辑所需的正文和关联编号
        String markdown = content(row.getArticleId()).getMarkdownContent();
        value.setCategoryId(row.getCategoryId());
        value.setTagIds(value.getTags().stream().map(BlogTag::getTagId).toList());
        value.setMarkdownContent(markdown);
        articleAttachmentResolver.inspect(row.getArticleId(), markdown, row.getCoverUrl());
        return value;
    }

    /**
     * 按页批量查询文章所属分类，避免分页列表 N+1 查询。
     *
     * @param rows 当前页的文章记录
     * @return 按分类 ID 索引的分类记录
     */
    private Map<Long, BlogCategory> batchCategories(List<ArticleRow> rows) {
        // 1. 收集本页不重复的分类编号
        Set<Long> categoryIds = new HashSet<>();
        for (ArticleRow row : rows) {
            if (row.getCategoryId() != null) {
                categoryIds.add(row.getCategoryId());
            }
        }
        if (categoryIds.isEmpty()) {
            return Map.of();
        }
        // 2. 批量查询后按分类编号索引
        Map<Long, BlogCategory> result = new HashMap<>();
        for (BlogCategory category : articleMapper.categoriesByIds(categoryIds)) {
            result.put(category.getCategoryId(), category);
        }
        return result;
    }

    /**
     * 按页批量查询文章关联标签，按标签 ID 升序分组。
     *
     * @param rows 当前页的文章记录
     * @return 按文章 ID 分组的标签列表
     */
    private Map<Long, List<BlogTag>> batchTags(List<ArticleRow> rows) {
        // 1. 提取本页文章编号
        List<Long> ids = rows.stream().map(ArticleRow::getArticleId).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        // 2. 将标签按所属文章分组
        Map<Long, List<BlogTag>> result = new HashMap<>();
        for (ArticleTagRow tag : articleMapper.tagsByArticles(ids)) {
            result.computeIfAbsent(tag.getArticleId(), key -> new ArrayList<>()).add(tag);
        }
        return result;
    }

    /**
     * 前台只返回约定字段，隐藏分类给 null，标签升序，作者不带邮箱或后台资料。
     *
     * @param row 符合公开条件的文章资料和作者公开资料
     * @param value 公开列表或详情模型
     * @param category 预加载的分类记录，可为空
     * @param tags 预加载的标签列表
     * @return 填充后的公开字段，不输出Markdown源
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
     * 组装后台文章资料，保留分类、标签、作者和当前互动计数。
     *
     * @param row 当前操作SQL范围内的文章
     * @param value 后台列表或详情模型
     * @param category 预加载的分类记录，可为空
     * @param tags 预加载的标签列表
     * @return 含回收状态和真实互动计数的约定字段，不含作者私人资料
     */
    private <T extends ArticleAdminVO> T adminView(ArticleRow row, T value, BlogCategory category,
            List<BlogTag> tags) {
        value.setArticleId(row.getArticleId());
        value.setAuthorId(row.getAuthorId());
        value.setAuthor(ArticleAdminVO.Author.builder()
                .userId(row.getAuthorId())
                .nickname(row.getAuthorNickname())
                .build());
        value.setCategory(category);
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
        value.setTags(tags);
        return value;
    }

    /**
     * 月份结束时间取下月第一天且不包含它；9999-12 不设上界，避免超出 MySQL 时间范围。
     *
     * @param month 已校验的月份，无过滤时为null
     * @return 下月首日UTC零点，最高月份或无过滤为null
     */
    private LocalDateTime upper(YearMonth month) {
        return month == null || month.equals(YearMonth.of(9999, 12)) ? null : month.plusMonths(1).atDay(1)
                .atStartOfDay();
    }

    /**
     * 时间由服务端按 UTC 毫秒生成，写进 DATETIME(3)，不取机器本地时间或客户端时间。
     *
     * @return 服务端当前UTC时间；仅用于首次发布、回收和公开过滤
     */
    private LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 批量发布或下架文章，锁定并校验全部目标后统一更新。
     *
     * @param items 选中的记录 ID
     * @param status 发布或下架状态
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:article", permission = "blog:article:publish")
    public void changeStatusBatch(List<String> items, int status) {
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = lockBatch(ids, "publish");
        boolean publish = status == ContentConstant.ARTICLE_PUBLISHED;
        Map<Long, BlogArticleContent> contents = new HashMap<>();
        if (publish) {
            for (BlogArticleContent content : articleMapper.contentsByIds(ids)) {
                contents.put(content.getArticleId(), content);
            }
        }

        // 整批校验正文，附件去重后只查一次文件权限。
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
            files.addAll(articleAttachmentResolver.inspect(id, markdown, row.getCoverUrl()).fileIds());
            if (row.getPublishTime() == null && row.getVisibility() == ContentConstant.ARTICLE_PUBLIC) {
                notifications.add(id);
            }
        }
        validateFiles(files, batch.relations().files());
        articleMapper.updateStatus(ids, batch.author(), status, publish ? now() : null);
        // 只有进出公开集合的文章会影响列表、导航和详情。
        if (batch.rows().stream().anyMatch(row -> row.getVisibility() == ContentConstant.ARTICLE_PUBLIC
                && row.getStatus() != status)) {
            events.publishEvent(new ArticleCache.Publication());
        }
        notifications.forEach(subscriptionNotifier::afterArticlePublished);
    }

    /**
     * 批量将文章移入回收站，锁定并校验全部目标后统一更新，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:article", permission = "blog:article:delete")
    public void recycleBatch(List<String> items) {
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = lockBatch(ids, "delete");
        if (batch.rows().stream().anyMatch(ArticleCache::isPublic)) {
            events.publishEvent(new ArticleCache.Publication());
        }
        articleMapper.recycle(ids, batch.author(), now());
    }

    /**
     * 批量恢复回收站文章，锁定并校验全部目标后统一更新。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_RESTORE, target = "blog:article", permission = "blog:article:restore")
    public void restoreBatch(List<String> items) {
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = lockBatch(ids, "restore");
        requireTrash(batch.rows(), MessageConstant.ARTICLE_NOT_IN_TRASH);
        articleMapper.restore(ids, batch.author(), ContentConstant.ARTICLE_OFFLINE);
    }

    /**
     * 批量永久删除回收站文章，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_PURGE, target = "blog:article", permission = "blog:article:purge")
    public void purgeBatch(List<String> items) {
        List<Long> ids = BatchUtils.ids(items);
        ArticleBatch batch = lockBatch(ids, "purge");
        requireTrash(batch.rows(), MessageConstant.DELETE_REQUIRES_TRASH);

        // 清理关联，保留浏览历史及文件本身，提交后清除阅读量。
        commentService.deleteLockedArticleComments(batch.comments());
        articleMapper.deleteContent(ids);
        articleMapper.clearTags(ids);
        articleLikeService.deleteByArticle(ids);
        fileReferences.clearBatch("ARTICLE", ids);
        fileReferences.clearBatch("ARTICLE_IMAGE", ids);
        pageViewService.clearArticle(ids);
        if (articleMapper.deleteScoped(ids, batch.author()) != ids.size()) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
        events.publishEvent(new ArticleCache.Purged(ids));
    }

    /** 只有回收站内的文章可以恢复或永久删除。 */
    private void requireTrash(List<ArticleRow> rows, String message) {
        if (rows.stream().anyMatch(row -> row.getDeletedAt() == null)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, message);
        }
    }

    private record ArticleBatch(List<ArticleRow> rows, Long author, LockedRelations relations, List<BlogComment> comments) {
    }

    /** 统一按操作者、文件、标签、文章、评论顺序加锁，等待结束后复核权限和引用。 */
    private ArticleBatch lockBatch(List<Long> ids, String operation) {
        String scope = adminGuard.lockActorAndRequireScope("blog:article:" + operation);
        if (articleMapper.scopedCount(ids, authorFilter(operation, scope)) != ids.size()) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
        LockedRelations locked = lockRelations(ids, Set.of(), List.of());
        List<ArticleRow> rows = articleMapper.lockBatch(ids);
        List<BlogComment> comments = "purge".equals(operation) ? articleMapper.lockComments(ids) : List.of();
        Long author = requireAuthorFilter(operation);
        if (rows.size() != ids.size()
                || author != null && rows.stream().anyMatch(row -> !author.equals(row.getAuthorId()))) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
        if (!locked.files().keySet().containsAll(articleMapper.fileIdsByArticles(ids))
                || !locked.tags().containsAll(articleMapper.tagIdsByArticles(ids))) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.REFERENCES_CHANGED);
        }
        return new ArticleBatch(rows, author, locked, comments);
    }
}
