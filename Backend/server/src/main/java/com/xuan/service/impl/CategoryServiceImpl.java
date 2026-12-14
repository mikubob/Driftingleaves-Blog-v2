package com.xuan.service.impl;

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
 * 管理文章分类，写入和成功日志一起提交。删除分类时清除文章中的分类引用。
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
        return PageResult.from(categoryMapper.publicPage(new Page<>(query.getPage(), query.getPageSize()),
                LocalDateTime.now(ZoneOffset.UTC)));
    }

    /**
     * 公开入口不因后台 Token 放宽分类状态，也不返回业务版本。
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
     * 先检查后台和分类查询权限，再用同样条件查列表和总数。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogCategory> listCategories(CategoryQueryDTO query) {
        requireAdmin("query");
        return PageResult.from(categoryMapper.categoryPage(new Page<>(query.getPage(), query.getPageSize()), query));
    }

    /**
     * 查询详情及版本，在同一个只读事务中读取，避免资料和版本不一致。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CategoryProfileVO detail(long id) {
        requireAdmin("query");
        return profile(requireCategory(categoryMapper.selectById(id)));
    }

    /**
     * 锁住操作者并重新检查权限后创建分类，重名或写日志失败就回滚。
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
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");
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
     * 先锁操作者，再锁分类；等待结束后重新检查权限和版本，只替换资料，保留展示状态。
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
        BlogCategory row = lockCategory(id, "update");
        checkRevision(row, revision);
        row.setCategoryName(request.getCategoryName());
        row.setSlug(request.getSlug());
        row.setDescription(request.getDescription());
        row.setSortOrder(request.getSortOrder());
        categoryMapper.updateCategory(row);
        return profile(categoryMapper.selectById(id));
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
        List<BlogCategory> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            BlogCategory row = lockCategory(IdUtils.parse(item.getId()), "update");
            checkRevision(row, item.getRevision());
            rows.add(row);
        }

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
     * 权限先于分类存在性检查，等待分类锁后再查一次，不能沿用旧授权。
     */
    private BlogCategory lockCategory(long id, String operation) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin(operation);
        BlogCategory row = categoryMapper.lockById(id);
        requireAdmin(operation);
        return requireCategory(row);
    }

    /**
     * SELF 对全站字典也有效，但仍要确认原 Token、账号和两项权限。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, "blog:category:" + operation);
    }

    /**
     * 已经检查权限后再报分类不存在，不把缺权限误报为找不到。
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
        RevisionUtils.check(profile(row).getRevision(), revision, ArticleMessages.CATEGORY_REVISION_CONFLICT);
    }

    /**
     * 版本只算这些业务字段，更新时间变化不会让没改过的资料变成新版本。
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
        var sorted = BatchUtils.sorted(items);
        for (var item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            BlogCategory row = lockCategory(id, "delete");
            checkRevision(row, revision);
        }
        // 2. 全部通过后先清除文章的分类引用，再删分类，文章继续保留。
        for (var item : sorted) {
            long id = IdUtils.parse(item.getId());
            articleService.clearCategory(id);
            categoryMapper.deleteById(id);
        }
    }

    /** 查询完整排序。 */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        requireAdmin("query");
        requireAdmin("update");
        return manualOrderService.snapshot(ManualOrderScope.CATEGORY, null);
    }

    /** 保存排序，沿用现有写入权限、审计和缓存。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:category", permission = "blog:category:update")
    @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        manualOrderService.save(ManualOrderScope.CATEGORY, null, orderedIds, revision,
                () -> requireAdmin("update"));
    }
}
