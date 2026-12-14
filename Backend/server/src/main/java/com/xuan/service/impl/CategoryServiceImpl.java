package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ArticleMessages;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.CategoryCreateDTO;
import com.xuan.dto.CategoryQueryDTO;
import com.xuan.dto.CategoryUpdateDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.CategoryMapper;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IArticleService;
import com.xuan.service.ICategoryService;
import com.xuan.service.IUserService;
import com.xuan.service.ManualOrderService;
import com.xuan.session.SessionManager;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.CategoryProfileVO;
import com.xuan.vo.CategoryPublicDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 分类服务实现类，管理文章分类和展示顺序。
 * 修改时先锁操作者再锁分类，删除时在同一事务内清空文章的分类引用并保留文章。
 */
@Service
@RequiredArgsConstructor
public class CategoryServiceImpl extends ServiceImpl<CategoryMapper, BlogCategory> implements ICategoryService {

    private final ManualOrderService manualOrderService;
    private final CategoryMapper categoryMapper;
    private final UserMapper userMapper;
    private final IArticleService articleService;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;

    /**
     * 获取展示中的分类，排序相同时按 ID 排，不返回后台状态和时间。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.CATEGORIES, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public PageResult<CategoryPublicDetailVO> publicCategories(PageQueryDTO query) {
        Page<CategoryPublicDetailVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<CategoryPublicDetailVO> result = categoryMapper.publicPage(pagination, LocalDateTime.now(ZoneOffset.UTC));
        return PageResult.from(result);
    }

    /**
     * 根据 slug 查询展示中的分类，后台登录也不能查看隐藏分类。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.CATEGORIES, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public CategoryPublicDetailVO publicDetail(String slug) {
        CategoryPublicDetailVO value = categoryMapper.publicBySlug(slug, LocalDateTime.now(ZoneOffset.UTC));
        if (value == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.CATEGORY_NOT_FOUND);
        }
        return value;
    }

    /**
     * 分页查询后台分类，先检查后台入口和分类查询权限。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogCategory> listCategories(CategoryQueryDTO query) {
        requireAdmin("query");
        Page<BlogCategory> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogCategory> result = categoryMapper.categoryPage(pagination, query);
        return PageResult.from(result);
    }

    /**
     * 查询详情及版本，在同一个只读事务中读取，避免资料和版本不一致。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CategoryProfileVO detail(long id) {
        requireAdmin("query");
        BlogCategory row = categoryMapper.selectById(id);
        requireCategory(row);
        return profile(row);
    }

    /**
     * 创建分类，锁住操作者后复核权限，保存或写日志失败时一起回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:category", permission = "blog:category:create")
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
    })
    public BlogCategory create(CategoryCreateDTO request) {
        // 1. 锁住操作者，复核当前会话和创建权限。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");

        // 2. 只写入允许创建的分类字段，保存后回查数据库生成的资料。
        BlogCategory row = BlogCategory.builder()
                .categoryName(request.getCategoryName())
                .slug(request.getSlug())
                .description(request.getDescription())
                .sortOrder(request.getSortOrder())
                .status(request.getStatus())
                .build();
        categoryMapper.insert(row);
        return categoryMapper.selectById(row.getCategoryId());
    }

    /**
     * 更新分类资料，锁后复核权限和版本，保留展示状态。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:category", permission = "blog:category:update", targetIdArgument = 0)
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
    })
    public CategoryProfileVO update(long id, CategoryUpdateDTO request, String revision) {
        // 1. 先锁操作者再锁分类，等锁后复核权限和版本。
        BlogCategory row = lockCategory(id, "update");
        checkRevision(row, revision);

        // 2. 只更新分类资料和排序，保留展示状态。
        row.setCategoryName(request.getCategoryName());
        row.setSlug(request.getSlug());
        row.setDescription(request.getDescription());
        row.setSortOrder(request.getSortOrder());
        categoryMapper.updateCategory(row);

        // 3. 回查保存结果并生成新版本。
        BlogCategory updated = categoryMapper.selectById(id);
        return profile(updated);
    }

    /**
     * 批量切换展示状态，先锁住并检查全部目标，避免检查到后续冲突时已写入前面的分类。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:category", permission = "blog:category:update")
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
    })
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 按 ID 升序锁定分类，逐项复核权限和版本。
        List<BlogCategory> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            long id = IdUtils.parse(item.getId());
            BlogCategory row = lockCategory(id, "update");
            checkRevision(row, item.getRevision());
            rows.add(row);
        }

        // 2. 全部通过后只写有变化的状态，按请求顺序返回版本。
        Map<Long, String> versions = new HashMap<>();
        for (BlogCategory row : rows) {
            if (row.getStatus() != status) {
                categoryMapper.updateStatus(row.getCategoryId(), status);
                row.setStatus(status);
            }
            versions.put(row.getCategoryId(), profile(row).getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /**
     * 锁住操作者和分类，等待分类锁后重新检查权限。
     */
    private BlogCategory lockCategory(long id, String operation) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin(operation);
        BlogCategory row = categoryMapper.lockById(id);
        requireAdmin(operation);
        return requireCategory(row);
    }

    /**
     * 检查会话、后台入口和分类操作权限。分类全站共用，SELF 也可操作。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, "blog:category:" + operation);
    }

    /**
     * 确认分类存在，权限检查通过后才返回 404。
     */
    private BlogCategory requireCategory(BlogCategory row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.CATEGORY_NOT_FOUND);
        }
        return row;
    }

    /**
     * 持有分类锁时先核对版本；缺失、格式不对、过期分别返回 428、400、412。
     */
    private void checkRevision(BlogCategory row, String revision) {
        String currentRevision = profile(row).getRevision();
        RevisionUtils.check(currentRevision, revision, ArticleMessages.CATEGORY_REVISION_CONFLICT);
    }

    /**
     * 根据分类业务字段生成详情版本，排除数据库维护的时间。
     */
    private CategoryProfileVO profile(BlogCategory row) {
        String value = jsonMapper.writeValueAsString(Arrays.asList(row.getCategoryId(), row.getCategoryName(), row.getSlug(),
                row.getDescription(), row.getSortOrder(), row.getStatus()));
        return CategoryProfileVO.builder()
                .category(row)
                .revision("\"" + TokenUtils.digest(value) + "\"")
                .build();
    }

    /**
     * 批量删除分类，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:category", permission = "blog:category:delete")
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
    })
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 按id升序锁住全部分类，等锁后复核权限并检查版本。
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            BlogCategory row = lockCategory(id, "delete");
            checkRevision(row, revision);
        }

        // 2. 全部通过后先清除文章的分类引用，再删分类，文章继续保留。
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            articleService.clearCategory(id);
            categoryMapper.deleteById(id);
        }
    }

    /** 查询全部分类的顺序和排序版本，需同时具备查询和修改权限。 */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        requireAdmin("query");
        requireAdmin("update");
        return manualOrderService.snapshot(ManualOrderScope.CATEGORY, null);
    }

    /** 保存分类顺序，锁定排序记录后复核修改权限和排序版本。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:category", permission = "blog:category:update")
    @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        // 1. 锁住操作者，确认仍有修改权限。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");

        // 2. 锁定排序记录后通过回调复核权限，版本一致才更新顺序。
        manualOrderService.save(ManualOrderScope.CATEGORY, null, orderedIds, revision,
                () -> requireAdmin("update"));
    }
}
