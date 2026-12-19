package com.xuan.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.ArticleCacheEvict;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ArticleMessages;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogCategory;
import com.xuan.entity.BlogFile;
import com.xuan.entity.BlogTag;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper.ArticleTagRow;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.model.ArticleFilter;
import com.xuan.model.ArticleRow;
import com.xuan.model.CommentNode;
import com.xuan.notification.SubscriptionNotifier;
import com.xuan.policy.ArticleAttachmentPolicy.References;
import com.xuan.policy.ArticleAttachmentPolicy;
import com.xuan.policy.CommentVisibilityPolicy;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IArticleLikeService;
import com.xuan.service.IArticleService;
import com.xuan.service.ICommentService;
import com.xuan.service.IPageViewService;
import com.xuan.service.ITagService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import com.xuan.store.FileStore;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.MarkdownUtils.ArticleContent;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.UrlPolicy;
import com.xuan.vo.ArchiveVO;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticleAdminVO;
import com.xuan.vo.ArticleProfileVO;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.AuthorPublicVO;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.HotArticleVO;
import com.xuan.vo.LikedArticleVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 文章服务实现类，管理文章查询、编辑、发布和回收站。
 * 编辑时依次锁操作者、新分类、文件、标签和文章，锁后复核权限和版本。文章、正文、关联和成功日志一起提交。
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
    private final ObjectProvider<IArticleService> self;
    private final SubscriptionNotifier subscriptionNotifier;
    private final AdminGuard adminGuard;
    private final IArticleLikeService articleLikeService;
    private final IPageViewService pageViewService;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final ArticleAttachmentPolicy articleAttachmentPolicy;
    private final FileStore fileStore;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;
    private final FileMapper fileMapper;

    /** 保存文章前锁定的文件和标签。 */
    private record LockedRelations(Map<Long, BlogFile> files, Set<Long> tags) {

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
     * 分页查询公开文章，在同一只读事务中补齐互动计数，隐藏分类不影响文章展示。
     *
     * @param query 公开请求过滤
     * @return 稳定置顶/发布时间/ID倒序分页，不改变阅读数
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<ArticlePublicVO> publicArticles(ArticleQueryDTO query) {
        // 1. 先尝试读取公开文章列表缓存，空页直接返回。
        PageResult<ArticlePublicVO> cached = self.getObject().cachedPublicArticles(query);
        if (cached.records().isEmpty()) {
            return cached;
        }

        // 2. 实时查询当前页文章的公开计数；若发现有文章已下架则回源重新分页。
        List<Long> ids = cached.records().stream().map(ArticlePublicVO::getArticleId).toList();
        Map<Long, ArticleRow> counts = new HashMap<>();
        for (ArticleRow row : articleMapper.publicCounts(ids, now())) {
            counts.put(row.getArticleId(), row);
        }

        PageResult<ArticlePublicVO> page;
        if (counts.size() != ids.size()) {
            // 有文章已下架，重新分页以同步列表和总数。
            page = loadPublicArticles(query);
            ids = page.records().stream().map(ArticlePublicVO::getArticleId).toList();
        } else {
            List<ArticlePublicVO> records = new ArrayList<>();
            for (ArticlePublicVO item : cached.records()) {
                ArticlePublicVO value = BeanUtil.copyProperties(item, ArticlePublicVO.class);
                ArticleRow current = counts.get(item.getArticleId());
                value.setViewCount(current.getViewCount());
                value.setLikeCount(current.getLikeCount());
                records.add(value);
            }
            page = new PageResult<>(cached.page(), cached.pageSize(), cached.total(), cached.totalPages(), List.copyOf(records));
        }
        if (ids.isEmpty()) {
            return page;
        }

        // 3. 实时计算每篇文章的可见评论总数并补齐到结果中。
        Map<Long, Long> commentCounts = batchCommentCounts(ids);
        for (ArticlePublicVO value : page.records()) {
            value.setCommentCount(commentCounts.getOrDefault(value.getArticleId(), 0L));
        }
        return page;
    }

    /**
     * 缓存公开文章列表，通过 Spring 代理调用；当前阅读量、点赞数和评论数由外层事务补充。
     *
     * @param query 分页及筛选条件
     * @return 待补充实时计数的文章分页结果
     */
    @Override
    @Caching(cacheable = {
            @Cacheable(cacheNames = CacheNames.ARTICLES,
                    key = ARTICLE_PAGE_KEY,
                    condition = "#p0.keyword == null && #p0.page <= 10 && #p0.pageSize <= 20"),
            @Cacheable(cacheNames = CacheNames.SEARCH,
                    key = ARTICLE_PAGE_KEY,
                    condition = "#p0.keyword != null && #p0.page <= 3 && #p0.pageSize <= 20")
    })
    public PageResult<ArticlePublicVO> cachedPublicArticles(ArticleQueryDTO query) {
        PageResult<ArticlePublicVO> page = loadPublicArticles(query);
        for (ArticlePublicVO value : page.records()) {
            value.setViewCount(null);
            value.setLikeCount(null);
        }
        return page;
    }

    /**
     * 直接从数据库分页查询公开文章并批量装载分类与标签，评论数由列表入口按页补充。
     *
     * @param query 分页及筛选条件
     * @return 含分类和标签的公开文章分页结果
     */
    private PageResult<ArticlePublicVO> loadPublicArticles(ArticleQueryDTO query) {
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
    @Cacheable(cacheNames = CacheNames.AUTHORS,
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
    @Cacheable(cacheNames = CacheNames.AUTHORS, key = "'detail:' + #p0", unless = "#result == null")
    public AuthorPublicVO publicAuthor(long userId) {
        AuthorPublicVO value = articleMapper.publicAuthor(userId, now());
        if (value == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.AUTHOR_NOT_FOUND);
        }
        return value;
    }

    /**
     * 查询本人点赞的文章，批量装载分类、标签与评论计数，不要求后台权限或点赞写权限。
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
        List<Long> ids = raw.getRecords().stream().map(ArticleRow::getArticleId).toList();
        Map<Long, BlogCategory> categories = batchCategories(raw.getRecords());
        Map<Long, List<BlogTag>> tags = batchTags(raw.getRecords());
        Map<Long, Long> commentCounts = batchCommentCounts(ids);
        IPage<LikedArticleVO> result = raw.convert(row -> {
            ArticlePublicVO value = publicView(row, new ArticlePublicVO(),
                    row.getCategoryId() == null ? null : categories.get(row.getCategoryId()),
                    tags.getOrDefault(row.getArticleId(), List.of()));
            value.setCommentCount(commentCounts.getOrDefault(row.getArticleId(), 0L));
            return LikedArticleVO.builder().likedAt(row.getLikedAt()).article(value).build();
        });
        return PageResult.from(result);
    }

    /**
     * 查询公开文章详情，先只读检查公开状态、正文和互动数据，全部成功后再原子累加一次阅读量，不长时间持有行锁。
     *
     * @param slug 已校验的大小写敏感slug
     * @return 安全公开详情；任何正文或数据库失败回滚计数，不以Token放宽PUBLIC
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ArticlePublicDetailVO publicDetail(String slug) {
        // 1. 按公开条件查询文章，确认正文可读。
        LocalDateTime at = now();
        ArticleRow row = requireArticle(articleMapper.publicBySlug(slug, at, false));
        // 附件合法性已在文章保存时校验并落库到 blog_file_reference，详情读取不再重复解析全文。
        String markdown = content(row.getArticleId()).getMarkdownContent();

        // 2. 复制缓存详情，补齐正文和当前互动计数。
        ArticlePublicDetailVO cached = self.getObject().cachedPublicDetail(row, markdown);
        ArticlePublicDetailVO value = BeanUtil.copyProperties(cached, ArticlePublicDetailVO.class);
        value.setMarkdownContent(markdown);
        value.setLikeCount(row.getLikeCount());
        value.setCommentCount(commentCount(row.getArticleId()));

        // 3. 详情组装成功后再累加阅读量，回查最新值。
        articleMapper.incrementViews(row.getArticleId());
        BigInteger latestViews = articleMapper.viewCount(row.getArticleId());
        value.setViewCount(latestViews == null ? row.getViewCount().add(BigInteger.ONE) : latestViews);
        return value;
    }

    /**
     * 缓存公开文章详情中不随互动变化的内容，每次请求仍重新检查文章公开状态和正文，并查询当前互动数。
     *
     * @param row 文章记录
     * @param markdown 文章原始 Markdown 正文
     * @return 供详情入口补充正文和计数的缓存资料
     */
    @Override
    @Cacheable(cacheNames = CacheNames.ARTICLE_DETAIL, key = "#p0.slug")
    public ArticlePublicDetailVO cachedPublicDetail(ArticleRow row, String markdown) {
        // 1. 解析正文并补充阅读信息
        LocalDateTime at = now();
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
        // 3. 实时计数留到读取缓存后填充
        value.setViewCount(null);
        value.setLikeCount(null);
        value.setCommentCount(null);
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
    @Cacheable(cacheNames = CacheNames.ARCHIVES, key = "'page:' + #p0 + ':' + #p1", unless = "#result == null")
    public PageResult<ArchiveVO> archives(int page, int pageSize) {
        Page<ArchiveVO> pagination = new Page<>(page, pageSize);
        IPage<ArchiveVO> result = articleMapper.archives(pagination, now());
        return PageResult.from(result);
    }

    /**
     * 分页查询后台文章并批量装载分类、标签与评论计数；authorId 只能缩小范围，不能扩大 SELF。
     *
     * @param query 后台分页、状态、回收站及字面关键词
     * @return 修改时间及ID倒序列表，不携带正文或版本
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
        // 3. 批量加载分类、标签和评论数
        List<Long> ids = raw.getRecords().stream().map(ArticleRow::getArticleId).toList();
        Map<Long, BlogCategory> categories = batchCategories(raw.getRecords());
        Map<Long, List<BlogTag>> tags = batchTags(raw.getRecords());
        Map<Long, Long> commentCounts = batchCommentCounts(ids);
        IPage<ArticleAdminVO> result = raw.convert(row -> {
            BlogCategory category = row.getCategoryId() == null ? null : categories.get(row.getCategoryId());
            List<BlogTag> articleTags = tags.getOrDefault(row.getArticleId(), List.of());
            long count = commentCounts.getOrDefault(row.getArticleId(), 0L);
            return adminView(row, new ArticleAdminVO(), category, articleTags, count);
        });
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询文章详情，在同一个只读事务中读取资料、正文、升序标签和当前分类；回收站文章也能查。
     *
     * @param id 目标文章
     * @return 约定的后台详情和整体版本；范围外统一404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ArticleProfileVO detail(long id) {
        Long author = requireAuthorFilter("query");
        ArticleRow row = articleMapper.scoped(id, author, false);
        requireArticle(row);
        return profile(row);
    }

    /**
     * 创建文章草稿，作者取当前会话，正文、标签和文件引用随草稿一起提交。
     *
     * @param request 已校验的字段及 POST 默认值，创建时不得包含本站附件
     * @return 创建后的完整详情及版本；唯一键或关联失败一起回滚文章资料、正文、标签和日志
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:article", permission = "blog:article:create")
    @ArticleCacheEvict
    public ArticleProfileVO create(ArticleWriteDTO request) {
        // 1. 锁住操作者，复核创建权限并检查正文和封面。
        adminGuard.lockActorAndRequireScope("blog:article:create");
        validateWrite(request);
        References references = articleAttachmentPolicy.inspect(null, request.getMarkdownContent(), request.getCoverUrl());

        // 2. 依次锁分类、展示图片和标签，避免保存期间引用目标被删。
        Long categoryId = request.getCategoryId();
        if (categoryId != null && articleMapper.lockCategory(categoryId) == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, ArticleMessages.CATEGORY_NOT_FOUND);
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

        // 5. 保存正文和关联，回查完整详情和版本。
        saveContentAndRelations(article.getArticleId(), request, references.html(), references.fileIds(), images);
        ArticleRow created = articleMapper.scoped(article.getArticleId(), null, false);
        return profile(created);
    }

    /**
     * 根据 ID 更新文章，先锁分类、文件和标签再锁文章，复核权限和版本后替换内容。已发布文章还要检查发布权限。
     *
     * @param id 目标文章
     * @param request PUT全部允许字段
     * @param revision 当前整体版本，状态或同值操作不能绕过检查
     * @return 新详情及版本；引用、关联、权限或审计失败整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:article", permission = "blog:article:update", targetIdArgument = 0)
    @ArticleCacheEvict
    public ArticleProfileVO update(long id, ArticleWriteDTO request, String revision) {
        // 1. 校验请求内容并解析正文和封面中引用的站内文件。
        validateWrite(request);
        References next = articleAttachmentPolicy.inspect(id, request.getMarkdownContent(), request.getCoverUrl());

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

        // 2.2 最后锁文章，复核权限和版本，已发布文章还要满足发布条件。
        ArticleRow article = lockArticle(id, "update", revision, locked);
        requireNormal(article);
        if (article.getStatus() == ContentConstant.ARTICLE_PUBLISHED) {
            requirePublishable(request.getMarkdownContent(), request.getArticleType(), request.getOriginalUrl());
        }

        // 3. 拿齐锁后检查文件是否可引用，以及分类、标签是否仍然存在。
        validateFiles(next.fileIds(), locked.files());
        if (!categoryExists) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, ArticleMessages.CATEGORY_NOT_FOUND);
        }
        requireTags(locked.tags(), request.getTagIds());

        // 4. 按当前权限范围更新文章主表。
        apply(article, request, next.coverUrl());
        articleMapper.updateArticle(article, requireAuthorFilter("update"));

        // 5. 替换正文、标签和文件引用，再回查详情和版本。
        saveContentAndRelations(id, request, next.html(), next.fileIds(), images);
        ArticleRow updated = articleMapper.scoped(id, null, false);
        return profile(updated);
    }

    /**
     * 发布或下架已锁定的文章，首次发布时记录 UTC 时间。
     *
     * @param article 已锁定的文章
     * @param status 目标状态
     * @return 状态变更后的详情及版本
     */
    private ArticleProfileVO applyStatusChange(ArticleRow article, int status) {
        long id = article.getArticleId();

        // 1. 根据原状态判断是否首次公开发布，已有发布时间保持不变。
        boolean firstPublic = status == ContentConstant.ARTICLE_PUBLISHED && article.getPublishTime() == null
                && article.getVisibility() == ContentConstant.ARTICLE_PUBLIC;
        if (status == ContentConstant.ARTICLE_PUBLISHED && article.getPublishTime() == null) {
            article.setPublishTime(now());
        }
        article.setStatus(status);
        articleMapper.updateStatus(article, requireAuthorFilter("publish"));

        // 2. 仅首次公开发布时登记提交后的订阅通知。
        if (firstPublic) {
            subscriptionNotifier.afterArticlePublished(id);
        }
        ArticleRow updated = articleMapper.scoped(id, null, false);
        return profile(updated);
    }

    /**
     * 检查发布或下架条件，发布时校验正文和附件。
     *
     * @param id 文章 ID
     * @param status 目标状态
     * @param article 已锁定的文章
     * @param locked 已锁定的文件和标签
     */
    private void validateStatusChange(long id, int status, ArticleRow article, LockedRelations locked) {
        requireNormal(article);
        if (article.getStatus() == ContentConstant.ARTICLE_DRAFT && status == ContentConstant.ARTICLE_OFFLINE) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, ArticleMessages.PUBLISH_DRAFT_FIRST);
        }
        if (status == ContentConstant.ARTICLE_PUBLISHED) {
            String markdown = content(id).getMarkdownContent();
            requirePublishable(markdown, article.getArticleType(), article.getOriginalUrl());
            References references = articleAttachmentPolicy.inspect(id, markdown, article.getCoverUrl());
            validateFiles(references.fileIds(), locked.files());
        }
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
    @Cacheable(cacheNames = CacheNames.RANKINGS, key = "#p0 + ':' + #p1 + ':' + #p2", unless = "#result == null")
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
        Set<Long> tagIds = new HashSet<>(articleMapper.tagIdsByArticles(articleIds));
        tagIds.addAll(addedTags);
        Set<Long> lockedTags = tagService.lockExistingTagsForArticle(tagIds);
        return new LockedRelations(lockedFiles, lockedTags);
    }

    /**
     * 锁住文章后复核权限和版本，关联已变化时要求重新读取。
     *
     * @param id 文章 ID
     * @param operation 操作权限后缀
     * @param revision 客户端提交的版本
     * @param locked 已锁定的文件和标签
     * @return 权限和版本校验通过的文章
     */
    private ArticleRow lockArticle(long id, String operation, String revision, LockedRelations locked) {
        // 1. 拿到文章锁后重查会话和操作范围。编辑已发布文章时同时检查发布权限。
        Long scope = requireAuthorFilter(operation);
        requireArticle(articleMapper.scoped(id, scope, true));

        scope = requireAuthorFilter(operation);
        ArticleRow current = requireArticle(articleMapper.scoped(id, scope, false));
        if ("update".equals(operation) && current.getStatus() == ContentConstant.ARTICLE_PUBLISHED) {
            Long publishScope = requireAuthorFilter("publish");
            requireArticle(articleMapper.scoped(id, publishScope, false));
        }

        // 2. 用锁后读到的正文和标签校验版本。若有新引用，让客户端重新读取，避免反过来补锁。
        List<Long> currentTags = articleMapper.tagIdsByArticles(List.of(id));
        checkRevision(current, revision, currentTags);
        if (!locked.files().keySet().containsAll(articleMapper.fileIds(id))
                || !locked.tags().containsAll(currentTags)) {
            throw new BusinessException(HttpStatus.PRECONDITION_FAILED.value(), ErrorCode.REVISION_CONFLICT, ArticleMessages.REFERENCES_CHANGED);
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
        // 2. 按编号排序后逐个核对附件
        for (long id : new TreeSet<>(ids)) {
            BlogFile file = locked.get(id);
            if (file == null || fileMapper.scopedFile(id, AuthConstant.SCOPE_SELF.equals(scope) ? actor : null) == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.REFERENCED_FILE_NOT_ACCESSIBLE);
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
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, ArticleMessages.TAG_NOT_FOUND);
        }
    }

    /**
     * 写入前查解码后的 Markdown UTF-8 大小和转载来源，不裁剪原文，也不抓外部地址。
     *
     * @param request 已完成JSON、Unicode、枚举和集合格式验证的请求
     */
    private void validateWrite(ArticleWriteDTO request) {
        if (request.getMarkdownContent().getBytes(StandardCharsets.UTF_8).length > 1024 * 1024) {
            throw new BusinessException(HttpStatus.CONTENT_TOO_LARGE.value(), ErrorCode.PAYLOAD_TOO_LARGE, ArticleMessages.MARKDOWN_TOO_LARGE);
        }
        if (!UrlPolicy.valid(request.getOriginalUrl())
                || (request.getArticleType() != ContentConstant.ARTICLE_ORIGINAL && request.getOriginalUrl() == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, ArticleMessages.ORIGINAL_URL_REQUIRED);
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
        if (markdown.isBlank() || !UrlPolicy.valid(original) || (type != ContentConstant.ARTICLE_ORIGINAL && original == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, ArticleMessages.INVALID_PUBLICATION_CONTENT);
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
        articleMapper.clearTags(id);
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
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.ARTICLE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 先查版本，再查是否在回收站；回收站文章不能编辑或发布。
     *
     * @param article 已锁定并通过当前版本校验的文章，回收状态返回409
     */
    private void requireNormal(BlogArticle article) {
        if (article.getDeletedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, ArticleMessages.TRASH_ARTICLE_READ_ONLY);
        }
    }

    /**
     * 文章没正文就按存储故障处理，不能编个空正文返回，也不能创建孤立文章。
     *
     * @param id 同一个只读事务或当前行锁内的文章id
     * @return 存在的正文；缺失返回503使写事务回滚
     */
    private BlogArticleContent content(long id) {
        BlogArticleContent value = articleMapper.content(id);
        if (value == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, ArticleMessages.BODY_TEMPORARILY_UNAVAILABLE);
        }
        return value;
    }

    /**
     * 同一个只读事务或加锁事务中取后台详情并计算版本，Markdown 和升序 tagIds 都要算进去。
     *
     * @param row 最新文章资料
     * @return 后台Markdown及带引号版本，不包含计数、审计时间和根据正文计算的阅读信息
     */
    private ArticleProfileVO profile(ArticleRow row) {
        // 1. 加载分类和标签并构建管理端详情
        BlogCategory category = row.getCategoryId() == null ? null : articleMapper.category(row.getCategoryId());
        List<BlogTag> tags = articleMapper.tags(row.getArticleId());
        ArticleAdminDetailVO value = adminView(row, new ArticleAdminDetailVO(), category, tags,
                commentCount(row.getArticleId()));
        // 2. 补齐编辑所需的正文和关联编号
        String markdown = content(row.getArticleId()).getMarkdownContent();
        value.setCategoryId(row.getCategoryId());
        value.setTagIds(value.getTags().stream().map(BlogTag::getTagId).toList());
        value.setMarkdownContent(markdown);
        articleAttachmentPolicy.inspect(row.getArticleId(), markdown, row.getCoverUrl());
        return ArticleProfileVO.builder()
                .article(value)
                .revision(revision(row, markdown, value.getTagIds()))
                .build();
    }

    /**
     * 按固定顺序计算版本，把全部可写资料、状态、首次发布时间、回收时间、Markdown 和升序标签都算进去。
     *
     * @param row 同一个只读事务或行锁内的最新文章资料
     * @param markdown 同一篇文章的原始正文，不以HTML缓存替代
     * @param tags 当前完整升序标签ID集合
     * @return 带引号SHA-256业务版本，不包含计算得到的计数和审计时间
     */
    private String revision(BlogArticle row, String markdown, List<Long> tags) {
        List<Object> fields = Arrays.asList(row.getArticleId(), row.getAuthorId(),
                row.getCategoryId(), row.getTitle(), row.getSlug(), row.getSummary(), row.getCoverUrl(),
                row.getArticleType(),
                row.getOriginalUrl(), row.getStatus(), row.getVisibility(), row.getIsTop(), row.getAllowComment(),
                row.getPublishTime(), row.getDeletedAt(), markdown, tags);
        String value = jsonMapper.writeValueAsString(fields);
        return RevisionUtils.formatDigest(value);
    }

    /**
     * 拿到文章锁并检查范围后，先查单个具体版本，再查状态或是否重复操作。
     *
     * @param article 当前已加锁的文章资料，关联标签在文章之前加锁
     * @param expected 客户端原样版本；缺失428、格式错误400、过期412
     * @param tags 当前升序标签id
     */
    private void checkRevision(BlogArticle article, String expected, List<Long> tags) {
        String actual = revision(article, content(article.getArticleId()).getMarkdownContent(), tags);
        RevisionUtils.check(actual, expected, ArticleMessages.ARTICLE_REVISION_CONFLICT);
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
     * 按页批量统计多篇文章的公开可见评论数。
     *
     * @param articleIds 文章 ID 列表
     * @return 各篇文章的公开评论数
     */
    private Map<Long, Long> batchCommentCounts(List<Long> articleIds) {
        if (CollUtil.isEmpty(articleIds)) {
            return Map.of();
        }
        // 1. 按文章归集评论节点
        Map<Long, List<CommentNode>> byArticle = new HashMap<>();
        for (CommentNode node : articleMapper.commentNodesByArticles(articleIds)) {
            byArticle.computeIfAbsent(node.getArticleId(), key -> new ArrayList<>()).add(node);
        }
        // 2. 逐篇统计可见评论
        Map<Long, Long> counts = new HashMap<>();
        for (Map.Entry<Long, List<CommentNode>> entry : byArticle.entrySet()) {
            counts.put(entry.getKey(), commentCount(entry.getValue()));
        }
        return counts;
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
     * @param commentCount 预统计的公开评论数
     * @return 含回收状态和真实互动计数的约定字段，不含作者私人资料
     */
    private <T extends ArticleAdminVO> T adminView(ArticleRow row, T value, BlogCategory category,
            List<BlogTag> tags, long commentCount) {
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
        value.setCommentCount(commentCount);
        value.setPublishTime(row.getPublishTime());
        value.setDeletedAt(row.getDeletedAt());
        value.setCreateTime(row.getCreateTime());
        value.setUpdateTime(row.getUpdateTime());
        value.setTags(tags);
        return value;
    }

    /**
     * 统计可见评论，评论自身必须审核通过，全部上级评论也必须已通过。
     *
     * @param id 当前文章
     * @return 不含待审、驳回及隐藏后代的真实明细数量，无额外缓存或SQL计数列
     */
    private long commentCount(long id) {
        return commentCount(articleMapper.commentNodes(id));
    }

    /**
     * 按单篇文章的评论链统计公开评论数。
     *
     * @param nodes 当前文章的评论节点
     * @return 公开可见的评论总数
     */
    private long commentCount(List<CommentNode> nodes) {
        Set<Long> visible = CommentVisibilityPolicy.visible(nodes);
        return nodes.stream().filter(node -> node.getStatus() == StatusConstant.REVIEW_APPROVED && visible.contains(node.getCommentId())).count();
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
     * 批量发布或下架文章，先锁住并检查全部目标，第二轮直接复用已加锁实体写入，版本按原选择顺序返回。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param status 发布或下架状态
     * @return 按请求顺序返回的最新版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:article", permission = "blog:article:publish")
    @ArticleCacheEvict
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 按顺序锁定整批文章引用的文件和标签。
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        LockedRelations locked = lockBatchRelations(sorted, "publish");

        // 2. 逐篇锁住文章，复核权限、版本及发布或下架条件。
        Map<Long, ArticleRow> lockedArticles = new LinkedHashMap<>();
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            ArticleRow article = lockArticle(id, "publish", item.getRevision(), locked);
            validateStatusChange(id, status, article, locked);
            lockedArticles.put(id, article);
        }

        // 3. 整批通过后再写状态，按原请求顺序返回新版本。
        Map<Long, String> versions = new HashMap<>();
        for (Map.Entry<Long, ArticleRow> entry : lockedArticles.entrySet()) {
            ArticleProfileVO updated = applyStatusChange(entry.getValue(), status);
            versions.put(entry.getKey(), updated.getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /**
     * 批量将文章移入回收站，先锁住并检查全部目标，第二轮直接复用已加锁实体写入，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:article", permission = "blog:article:delete")
    @ArticleCacheEvict
    public void recycleBatch(List<BatchItemDTO> items) {
        // 1. 先锁整批文章引用的文件和标签。
        List<BatchItemDTO> sortedItems = BatchUtils.sorted(items);
        LockedRelations locked = lockBatchRelations(sortedItems, "delete");

        // 2. 逐篇锁住文章，复核删除权限和版本。
        List<ArticleRow> lockedArticles = new ArrayList<>();

        for (BatchItemDTO item : sortedItems) {
            long id = IdUtils.parse(item.getId());
            lockedArticles.add(lockArticle(id, "delete", item.getRevision(), locked));
        }

        // 3. 只写回收时间，保留正文、标签、评论、点赞和附件引用供恢复。
        LocalDateTime deletedAt = now();
        for (ArticleRow article : lockedArticles) {
            if (article.getDeletedAt() != null) {
                continue;
            }
            article.setDeletedAt(deletedAt);
            articleMapper.recycle(article, requireAuthorFilter("delete"));
        }
    }

    /**
     * 批量恢复回收站文章，先锁住并检查全部目标，第二轮直接复用已加锁实体写入，版本按原选择顺序返回。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @return 按请求顺序返回的最新版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_RESTORE, target = "blog:article", permission = "blog:article:restore")
    @ArticleCacheEvict
    public BatchVersionsVO restoreBatch(List<BatchItemDTO> items) {
        // 1. 先锁整批文章引用的文件和标签。
        List<BatchItemDTO> sortedItems = BatchUtils.sorted(items);
        LockedRelations locked = lockBatchRelations(sortedItems, "restore");

        // 2. 逐篇锁住文章，复核恢复权限、版本和回收状态。
        List<ArticleRow> lockedArticles = new ArrayList<>();
        for (BatchItemDTO item : sortedItems) {
            long id = IdUtils.parse(item.getId());
            ArticleRow article = lockArticle(id, "restore", item.getRevision(), locked);
            if (article.getDeletedAt() == null) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, ArticleMessages.ARTICLE_NOT_IN_TRASH);
            }
            lockedArticles.add(article);
        }

        // 3. 恢复为下架状态并返回新版本，保留首次发布时间。
        Map<Long, String> versions = new HashMap<>();
        for (ArticleRow article : lockedArticles) {
            article.setDeletedAt(null);
            article.setStatus(ContentConstant.ARTICLE_OFFLINE);
            articleMapper.restore(article, requireAuthorFilter("restore"));
            long articleId = article.getArticleId();
            ArticleProfileVO restored = profile(articleMapper.scoped(articleId, null, false));
            versions.put(articleId, restored.getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /**
     * 批量永久删除回收站文章，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_PURGE, target = "blog:article", permission = "blog:article:purge")
    @ArticleCacheEvict
    public void purgeBatch(List<BatchItemDTO> items) {
        // 1. 先锁整批文章引用的文件和标签，统一加锁顺序。
        List<BatchItemDTO> sortedItems = BatchUtils.sorted(items);
        LockedRelations locked = lockBatchRelations(sortedItems, "purge");

        // 2. 逐篇锁住文章，复核权限和版本，确认整批文章都在回收站。
        List<Long> lockedArticleIds = new ArrayList<>();
        for (BatchItemDTO item : sortedItems) {
            long articleId = IdUtils.parse(item.getId());
            ArticleRow article = lockArticle(articleId, "purge", item.getRevision(), locked);
            if (article.getDeletedAt() == null) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, ArticleMessages.DELETE_REQUIRES_TRASH);
            }
            lockedArticleIds.add(articleId);
        }

        // 3. 锁住评论后再查一次权限，从末层回复开始删除评论。
        for (long articleId : lockedArticleIds) {
            List<CommentNode> lockedComments = articleMapper.lockComments(articleId);
            Long scope = requireAuthorFilter("purge");
            requireArticle(articleMapper.scoped(articleId, scope, false));
            commentService.deleteLockedArticleComments(articleId, lockedComments);

            // 4. 清理关联并清空浏览明细中的文章id，最后删文章。分类、标签和文件本身都保留。
            articleMapper.deleteContent(articleId);
            articleMapper.clearTags(articleId);
            articleLikeService.deleteByArticle(articleId);
            articleMapper.clearFiles(articleId);
            fileReferences.clear("ARTICLE_IMAGE", articleId);
            pageViewService.clearArticle(articleId);
            if (articleMapper.deleteScoped(articleId, requireAuthorFilter("purge")) != 1) {
                throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.ARTICLE_NOT_FOUND);
            }
        }
    }

    /**
     * 检查每篇文章的范围，再统一锁住引用的文件和标签。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param operation 操作权限后缀
     * @return 整批文章已锁定的文件和标签
     */
    private LockedRelations lockBatchRelations(List<BatchItemDTO> items, String operation) {
        // 1. 逐篇确认文章在操作人权限范围内
        String dataScope = adminGuard.lockActorAndRequireScope("blog:article:" + operation);
        Long scope = authorFilter(operation, dataScope);
        List<Long> articleIds = new ArrayList<>(items.size());
        for (BatchItemDTO item : items) {
            long id = IdUtils.parse(item.getId());
            requireArticle(articleMapper.scoped(id, scope, false));
            articleIds.add(id);
        }
        // 2. 非空批次统一锁定关联数据
        if (articleIds.isEmpty()) {
            return new LockedRelations(Map.of(), Set.of());
        }
        return lockRelations(articleIds, Set.of(), List.of());
    }
}
