package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.CategoryCreateDTO;
import com.xuan.dto.CategoryUpdateDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ICategoryService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.CategoryAdminVO;
import com.xuan.vo.ManualOrderVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * 管理端文章分类接口
 */
@Slf4j
@RestController
@RequestMapping("/admin/categories")
@RequiredArgsConstructor
public class CategoryController {

    private final ICategoryService categoryService;

    /**
     * 查询分类排序
     *
     * @return 排序列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("blog:category:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询分类排序");
        return Result.ok(categoryService.manualOrder());
    }

    /**
     * 保存分类排序
     *
     * @param body 调整后的完整顺序
     * @return 成功结果
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("blog:category:update")
    public Result<Void> saveManualOrder(@Valid @RequestBody ManualOrderDTO body) {
        log.info("保存分类排序");
        categoryService.saveManualOrder(body.getIds());
        return Result.ok(null);
    }

    /**
     * 分页查询分类列表
     *
     * @param query 查询参数
     * @return 分类分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:category:query")
    public Result<PageResult<CategoryAdminVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询分类列表");
        PageResult<BlogCategory> pageResult = categoryService.listCategories(query);
        return Result.ok(pageResult.map(CategoryAdminVO::from));
    }

    /**
     * 根据 ID 查询分类详情
     *
     * @param categoryId 分类 ID
     * @return 分类详情
     */
    @GetMapping("/{categoryId}")
    @SaCheckPermission("blog:category:query")
    public Result<CategoryAdminVO> detail(@PathVariable String categoryId) {
        log.info("根据 ID 查询分类详情: categoryId={}", categoryId);
        return Result.ok(CategoryAdminVO.from(categoryService.detail(IdUtils.parse(categoryId))));
    }

    /**
     * 创建分类
     *
     * @param body 分类创建参数
     * @return 201 响应及详情 Location
     */
    @PostMapping
    @SaCheckPermission("blog:category:create")
    public ResponseEntity<Result<CategoryAdminVO>> create(@Valid @RequestBody CategoryCreateDTO body) {
        log.info("创建分类");
        BlogCategory category = categoryService.create(body);
        String location = "/api/v1/admin/categories/" + category.getCategoryId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(CategoryAdminVO.from(category)));
    }

    /**
     * 根据 ID 更新分类
     *
     * @param categoryId 分类 ID
     * @param body 分类更新参数
     * @return 更新后的分类详情
     */
    @PutMapping("/{categoryId}")
    @SaCheckPermission("blog:category:update")
    public Result<CategoryAdminVO> update(@PathVariable String categoryId,
            @Valid @RequestBody CategoryUpdateDTO body) {
        log.info("更新分类: categoryId={}", categoryId);
        return Result.ok(CategoryAdminVO.from(categoryService.update(IdUtils.parse(categoryId), body)));
    }

    /**
     * 批量修改分类展示状态
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("blog:category:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改分类状态: count={}, status={}", body.getIds().size(), body.getStatus());
        categoryService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除分类
     *
     * @param body 批量删除参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:category:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除分类: count={}", body.getIds().size());
        categoryService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
