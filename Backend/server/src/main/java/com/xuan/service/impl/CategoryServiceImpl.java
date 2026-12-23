package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.CategoryCacheEvict;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.CategoryCreateDTO;
import com.xuan.dto.CategoryUpdateDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.CategoryMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IArticleService;
import com.xuan.service.ICategoryService;
import com.xuan.utils.BatchUtils;
import com.xuan.vo.CategoryPublicDetailVO;
import com.xuan.vo.ManualOrderVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 分类服务实现类
 * 管理分类展示与排序，删除分类时在同一事务内解除文章与分类的关联。
 */
@Service
@RequiredArgsConstructor
public class CategoryServiceImpl implements ICategoryService {

    /**
     * 手动排序服务，用于读取与保存全部分类的自定义展示顺序
     */
    private final ManualOrderService manualOrderService;

    /**
     * 分类数据访问接口
     */
    private final CategoryMapper categoryMapper;

    /**
     * 文章服务接口，用于在删除分类时清空关联文章的分类外键
     */
    private final IArticleService articleService;

    /**
     * 后台权限守卫，用于校验后台访问入口与操作权限
     */
    private final AdminGuard adminGuard;

    /**
     * 分页查询对外展示的公开分类列表
     * 排序值相同时按分类 ID 升序排列，结果写入公开分类缓存，不暴露后台状态与内部时间字段
     *
     * @param query 分页及筛选条件
     * @return 公开分类分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.CATEGORIES,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<CategoryPublicDetailVO> publicCategories(PageQueryDTO query) {
        Page<CategoryPublicDetailVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<CategoryPublicDetailVO> result = categoryMapper.publicPage(pagination, LocalDateTime.now(ZoneOffset.UTC));
        return PageResult.from(result);
    }

    /**
     * 根据路径标识查询对外展示的分类详情
     * 仅返回公开启用状态的分类，即便已登录后台也无法通过此接口读取隐藏分类
     *
     * @param slug 分类路径标识
     * @return 公开分类详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.CATEGORIES, key = "'detail:' + #p0", unless = "#result == null")
    public CategoryPublicDetailVO publicDetail(String slug) {
        CategoryPublicDetailVO value = categoryMapper.publicBySlug(slug, LocalDateTime.now(ZoneOffset.UTC));
        if (value == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.CATEGORY_NOT_FOUND);
        }
        return value;
    }

    /**
     * 分页查询后台分类列表
     * 先校验后台入口与分类查询权限，再按关键字和状态条件查询
     *
     * @param query 分页及筛选条件
     * @return 后台分类分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogCategory> listCategories(KeywordStatusQueryDTO query) {
        adminGuard.requireScope("blog:category:query");
        Page<BlogCategory> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogCategory> result = categoryMapper.categoryPage(pagination, query);
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询后台分类详情
     *
     * @param id 分类 ID
     * @return 分类详情实体
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BlogCategory detail(long id) {
        adminGuard.requireScope("blog:category:query");
        return requireCategory(categoryMapper.selectById(id));
    }

    /**
     * 创建文章分类
     * 校验创建权限后落库并回查完整记录，保存或操作日志记录失败时整笔事务回滚
     *
     * @param request 分类创建参数
     * @return 创建后的分类实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:category", permission = "blog:category:create")
    @CategoryCacheEvict
    public BlogCategory create(CategoryCreateDTO request) {
        // 1. 校验后台分类创建权限
        adminGuard.requireScope("blog:category:create");

        // 2. 组装允许创建的字段落库，再回查数据库生成的完整记录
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
     * 更新分类基础资料与排序
     * 仅更新允许编辑的字段并保留原有展示状态，更新后失效相关分类缓存
     *
     * @param id      分类 ID
     * @param request 分类更新参数
     * @return 更新后的分类实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:category", permission = "blog:category:update", targetIdArgument = 0)
    @CategoryCacheEvict
    public BlogCategory update(long id, CategoryUpdateDTO request) {
        // 1. 校验更新权限并加载目标分类，不存在则抛出 404
        BlogCategory row = loadCategory(id, "update");

        // 2. 替换分类名称、路径标识、简介与排序值，保留原展示状态
        row.setCategoryName(request.getCategoryName());
        row.setSlug(request.getSlug());
        row.setDescription(request.getDescription());
        row.setSortOrder(request.getSortOrder());
        categoryMapper.updateCategory(row);

        // 3. 回查最新持久化数据返回
        return categoryMapper.selectById(id);
    }

    /**
     * 批量切换分类展示状态
     * 先校验全部目标分类存在，避免部分写入后才发现缺失记录导致状态不一致
     *
     * @param items  选中的分类 ID 列表
     * @param status 目标展示状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:category", permission = "blog:category:update")
    @CategoryCacheEvict
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验更新权限，解析 ID 列表并确认所有目标分类均存在
        adminGuard.requireScope("blog:category:update");
        List<Long> ids = BatchUtils.ids(items);
        List<BlogCategory> rows = categoryMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.CATEGORY_NOT_FOUND);

        // 2. 全部校验通过后，仅对状态确有变化的分类执行更新
        for (BlogCategory row : rows) {
            if (row.getStatus() != status) {
                categoryMapper.updateStatus(row.getCategoryId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 核对后台操作权限后查询指定分类
     *
     * @param id        分类 ID
     * @param operation 操作权限后缀
     * @return 分类实体记录
     */
    private BlogCategory loadCategory(long id, String operation) {
        return adminGuard.requireResource("blog:category:" + operation, false,
                () -> categoryMapper.selectById(id), MessageConstant.CATEGORY_NOT_FOUND);
    }

    /**
     * 确认分类记录存在，缺失时返回 404（须在权限校验通过后调用）
     *
     * @param row 分类记录
     * @return 已确认存在的分类记录
     */
    private BlogCategory requireCategory(BlogCategory row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.CATEGORY_NOT_FOUND);
        }
        return row;
    }

    /**
     * 批量删除分类
     * 先校验全部目标分类存在，再在同一事务内清空关联文章的分类外键并删除分类（文章本身继续保留），任一失败整批回滚
     *
     * @param items 选中的分类 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:category", permission = "blog:category:delete")
    @CategoryCacheEvict
    public void deleteBatch(List<String> items) {
        // 1. 校验删除权限，解析 ID 列表并确认全部目标分类存在
        adminGuard.requireScope("blog:category:delete");
        List<Long> ids = BatchUtils.ids(items);
        List<BlogCategory> rows = categoryMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.CATEGORY_NOT_FOUND);

        // 2. 逐个清空文章对该分类的引用后再删除分类记录，保留关联文章数据
        for (BlogCategory row : rows) {
            long id = row.getCategoryId();
            articleService.clearCategory(id);
            categoryMapper.deleteById(id);
        }
    }

    /**
     * 查询全部分类的手动排序快照
     * 需同时具备分类查询与修改权限
     *
     * @return 按当前顺序排列的分类项列表
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireScope("blog:category:query");
        adminGuard.requireScope("blog:category:update");
        return manualOrderService.snapshot(ManualOrderScope.CATEGORY, null);
    }

    /**
     * 保存全部分类的自定义展示顺序
     * 校验修改权限和完整 ID 范围后落库，并清理公开分类缓存
     *
     * @param orderedIds 按新顺序排列的完整分类 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:category", permission = "blog:category:update")
    @CacheEvict(cacheNames = CacheConstant.CATEGORIES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireScope("blog:category:update");

        manualOrderService.save(ManualOrderScope.CATEGORY, null, orderedIds);
    }
}
