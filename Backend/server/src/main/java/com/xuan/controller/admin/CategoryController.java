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
 * 文章分类管理端前端控制器 - 提供后台文章分类管理相关的 REST API 接口
 * 包含分类排序查询与保存、分页列表查询、详情获取、新增、编辑、批量状态变更及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/categories")
@RequiredArgsConstructor
public class CategoryController {

    private final ICategoryService categoryService;

    /**
     * 查询分类排序列表
     * 此接口用于后台获取当前文章分类的手动排序序列，供拖拽排序展示，需具备分类更新权限
     *
     * @return 封装后的分类排序项列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("blog:category:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询分类排序");
        return Result.ok(categoryService.manualOrder());
    }

    /**
     * 保存分类排序
     * 此接口用于持久化后台调整后的文章分类完整展示顺序，需具备分类更新权限
     *
     * @param body 手动排序提交参数（包含按新顺序排列的完整分类 ID 列表）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于后台按关键词与启用状态分页检索文章分类，并转换为管理端视图返回，需具备分类查询权限
     *
     * @param query 关键词与状态分页查询参数
     * @return 封装后的后台文章分类分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:category:query")
    public Result<PageResult<CategoryAdminVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询分类列表");
        // 1. 分页查询分类实体数据
        PageResult<BlogCategory> pageResult = categoryService.listCategories(query);
        // 2. 转换为管理端视图对象并返回
        return Result.ok(pageResult.map(CategoryAdminVO::from));
    }

    /**
     * 根据 ID 查询分类详情
     * 此接口用于后台获取指定文章分类的完整资料，供详情展示或编辑回显，需具备分类查询权限
     *
     * @param categoryId 分类主键 ID 字符串
     * @return 封装后的后台分类详情对象
     */
    @GetMapping("/{categoryId}")
    @SaCheckPermission("blog:category:query")
    public Result<CategoryAdminVO> detail(@PathVariable String categoryId) {
        log.info("根据 ID 查询分类详情: categoryId={}", categoryId);
        return Result.ok(CategoryAdminVO.from(categoryService.detail(IdUtils.parse(categoryId))));
    }

    /**
     * 创建文章分类
     * 此接口用于后台新增文章分类，创建成功后返回 201 状态码及新资源的 Location 响应头，需具备分类创建权限
     *
     * @param body 分类创建参数（包含名称、别名、描述等信息）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建分类详情
     */
    @PostMapping
    @SaCheckPermission("blog:category:create")
    public ResponseEntity<Result<CategoryAdminVO>> create(@Valid @RequestBody CategoryCreateDTO body) {
        log.info("创建分类");
        // 1. 创建文章分类记录
        BlogCategory category = categoryService.create(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/categories/" + category.getCategoryId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(CategoryAdminVO.from(category)));
    }

    /**
     * 根据 ID 更新分类
     * 此接口用于后台修改指定文章分类的基本信息，需具备分类更新权限
     *
     * @param categoryId 分类主键 ID 字符串
     * @param body 分类更新参数
     * @return 封装后的更新完成分类详情对象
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
     * 此接口用于后台批量启用或停用指定文章分类的前端展示状态，需具备分类更新权限
     *
     * @param body 批量二值状态变更参数（包含分类 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于后台批量移除指定的文章分类记录，需具备分类删除权限
     *
     * @param body 批量删除参数（包含待删除的分类 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:category:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除分类: count={}", body.getIds().size());
        categoryService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
