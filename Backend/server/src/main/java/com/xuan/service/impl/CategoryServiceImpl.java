package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.CategoryCacheEvict;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ArticleMessages;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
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
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.service.IArticleService;
import com.xuan.service.ICategoryService;
import com.xuan.service.ManualOrderService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.CategoryProfileVO;
import com.xuan.vo.CategoryPublicDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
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
    private final IArticleService articleService;
    private final AdminGuard adminGuard;
    private final JsonMapper jsonMapper;

    /**
     * 获取展示中的分类，排序相同时按 ID 排，不返回后台状态和时间。
     *
     * @param query 分页及筛选条件
     * @return 公开分类分页结果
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
     *
     * @param slug 分类路径标识
     * @return 公开分类详情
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
     *
     * @param query 分页及筛选条件
     * @return 后台分类分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogCategory> listCategories(CategoryQueryDTO query) {
        adminGuard.requireScope("blog:category:query");
        Page<BlogCategory> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogCategory> result = categoryMapper.categoryPage(pagination, query);
        return PageResult.from(result);
    }

    /**
     * 查询详情及版本，在同一个只读事务中读取，避免资料和版本不一致。
     *
     * @param id 分类 ID
     * @return 分类详情及当前版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CategoryProfileVO detail(long id) {
        adminGuard.requireScope("blog:category:query");
        BlogCategory row = requireCategory(categoryMapper.selectById(id));
        return profile(row);
    }

    /**
     * 创建分类，锁住操作者后复核权限，保存或写日志失败时一起回滚。
     *
     * @param request 分类写入参数
     * @return 创建后的分类
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:category", permission = "blog:category:create")
    @CategoryCacheEvict
    public BlogCategory create(CategoryCreateDTO request) {
        // 1. 锁住操作者，复核当前会话和创建权限。
        adminGuard.lockActorAndRequireScope("blog:category:create");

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
     *
     * @param id 分类 ID
     * @param request 分类写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的分类及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:category", permission = "blog:category:update", targetIdArgument = 0)
    @CategoryCacheEvict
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
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param status 目标状态
     * @return 按请求顺序返回的最新版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:category", permission = "blog:category:update")
    @CategoryCacheEvict
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 按 ID 升序锁定分类，逐项复核权限和版本。
        List<BlogCategory> rows = lockBatch(items, "update");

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
     * 按 ID 升序锁定并检查整批记录，全部通过后才允许写入。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param operation 操作权限后缀
     * @return 按 ID 升序锁定并通过版本校验的记录
     */
    private List<BlogCategory> lockBatch(List<BatchItemDTO> items, String operation) {
        List<BlogCategory> rows = new ArrayList<>(items.size());
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            long id = IdUtils.parse(item.getId());
            BlogCategory row = lockCategory(id, operation);
            checkRevision(row, item.getRevision());
            rows.add(row);
        }
        return rows;
    }

    /**
     * 锁住操作者和分类，等待分类锁后重新检查权限。
     *
     * @param id 分类 ID
     * @param operation 操作权限后缀
     * @return 已锁定的分类记录
     */
    private BlogCategory lockCategory(long id, String operation) {
        return adminGuard.lockResource("blog:category:" + operation, false,
                () -> categoryMapper.lockById(id), ArticleMessages.CATEGORY_NOT_FOUND);
    }

    /**
     * 确认分类存在，权限检查通过后才返回 404。
     *
     * @param row 分类记录
     * @return 已确认存在的分类记录
     */
    private BlogCategory requireCategory(BlogCategory row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.CATEGORY_NOT_FOUND);
        }
        return row;
    }

    /**
     * 持有分类锁时先核对版本；缺失、格式不对、过期分别返回 428、400、412。
     *
     * @param row 分类记录
     * @param revision 客户端提交的版本
     */
    private void checkRevision(BlogCategory row, String revision) {
        RevisionUtils.check(profile(row).getRevision(), revision, ArticleMessages.CATEGORY_REVISION_CONFLICT);
    }

    /**
     * 根据分类业务字段生成详情版本，排除数据库维护的时间。
     *
     * @param row 分类记录
     * @return 分类详情及版本
     */
    private CategoryProfileVO profile(BlogCategory row) {
        String value = jsonMapper.writeValueAsString(Arrays.asList(row.getCategoryId(), row.getCategoryName(), row.getSlug(),
                row.getDescription(), row.getSortOrder(), row.getStatus()));
        return CategoryProfileVO.builder()
                .category(row)
                .revision(RevisionUtils.formatDigest(value))
                .build();
    }

    /**
     * 批量删除分类，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:category", permission = "blog:category:delete")
    @CategoryCacheEvict
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 按 ID 升序锁住全部分类，等锁后复核权限并检查版本。
        List<BlogCategory> rows = lockBatch(items, "delete");

        // 2. 全部通过后先清除文章的分类引用，再删分类，文章继续保留。
        for (BlogCategory row : rows) {
            long id = row.getCategoryId();
            articleService.clearCategory(id);
            categoryMapper.deleteById(id);
        }
    }

    /**
     * 查询全部分类的顺序和排序版本，需同时具备查询和修改权限。
     *
     * @return 完整顺序和排序版本
     */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        adminGuard.requireScope("blog:category:query");
        adminGuard.requireScope("blog:category:update");
        return manualOrderService.snapshot(ManualOrderScope.CATEGORY, null);
    }

    /**
     * 保存分类顺序，锁定排序记录后复核修改权限和排序版本。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     * @param revision 客户端提交的排序版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:category", permission = "blog:category:update")
    @CacheEvict(cacheNames = CacheNames.CATEGORIES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        // 1. 锁住操作者，确认仍有修改权限。
        adminGuard.lockActorAndRequireScope("blog:category:update");

        // 2. 锁定排序记录后通过回调复核权限，版本一致才更新顺序。
        manualOrderService.save(ManualOrderScope.CATEGORY, null, orderedIds, revision,
                () -> adminGuard.requireScope("blog:category:update"));
    }
}
