package com.xuan.controller.blog;

import com.xuan.dto.PageQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ICategoryService;
import com.xuan.vo.CategoryPublicDetailVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分类前端控制器 - 提供博客端公开文章分类查询相关的 REST API 接口
 * 面向博客前台，提供公开文章分类分页列表查询及按 slug 查看分类详情功能
 */
@Slf4j
@RestController("blogCategoryController")
@RequestMapping("/blog/categories")
@RequiredArgsConstructor
public class CategoryController {

    private final ICategoryService categoryService;

    /**
     * 分页查询公开分类列表
     * 此接口用于博客前台分页获取已公开展示的文章分类及其文章数量统计
     *
     * @param query 分页查询参数对象，包含页码与每页条数
     * @return 统一响应结果，包含公开分类分页数据 {@link PageResult}（元素为 {@link CategoryPublicDetailVO}）
     */
    @GetMapping
    public Result<PageResult<CategoryPublicDetailVO>> list(@Valid @ModelAttribute PageQueryDTO query) {
        log.info("分页查询公开分类列表");
        return Result.ok(categoryService.publicCategories(query));
    }

    /**
     * 根据 slug 查询公开分类详情
     * 此接口用于博客前台分类专题页根据唯一路径标识获取分类详细信息
     *
     * @param slug 分类唯一路径标识，仅允许字母、数字与连字符，最大长度 100
     * @return 统一响应结果，包含公开分类详情视图 {@link CategoryPublicDetailVO}
     */
    @GetMapping("/{slug}")
    public Result<CategoryPublicDetailVO> detail(@PathVariable @Size(max = 100)
            @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*") String slug) {
        log.info("根据 slug 查询公开分类详情: slug={}", slug);
        return Result.ok(categoryService.publicDetail(slug));
    }
}
