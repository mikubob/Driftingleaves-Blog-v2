package com.xuan.controller.admin;

import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.CategoryCreateDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.result.Result;
import com.xuan.service.IArticleService;
import com.xuan.service.ICategoryService;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.CategoryAdminVO;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 后台资源响应测试类 - 验证分类与文章管理控制器的创建响应及资源读取行为
 * 覆盖 201 Created 状态码、Location 资源地址头、响应体 VO 包装，以及详情与手动排序列表返回等场景
 */
class ResourceResponseTest {

    /**
     * 验证新增分类返回 201 状态码、正确 Location 地址头和分类视图，并核对手动排序接口返回
     */
    @Test
    void categoryCreation() {
        // 1. 构造分类服务替身并初始化控制器
        ICategoryService service = mock(ICategoryService.class);
        CategoryCreateDTO request = new CategoryCreateDTO();
        BlogCategory category = BlogCategory.builder().categoryId(12L).build();
        when(service.create(request)).thenReturn(category);
        when(service.manualOrder()).thenReturn(List.of());
        CategoryController controller = new CategoryController(service);

        // 2. 验证新增响应状态码、Location 头与 VO 包装
        var created = controller.create(request);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(URI.create("/api/v1/admin/categories/12"), created.getHeaders().getLocation());
        assertEquals(Result.ok(CategoryAdminVO.builder().categoryId(12L).build()), created.getBody());

        // 3. 验证手动排序列表接口返回空集合包装
        var order = controller.manualOrder();
        assertEquals(Result.ok(List.of()), order);
    }

    /**
     * 验证新增文章返回 201 状态码与正确 Location 地址头，并核对按字符串 ID 查询文章详情
     */
    @Test
    void articleCreation() {
        // 1. 构造文章服务替身并初始化控制器
        IArticleService service = mock(IArticleService.class);
        ArticleWriteDTO request = new ArticleWriteDTO();
        ArticleAdminDetailVO article = new ArticleAdminDetailVO();
        article.setArticleId(21L);
        when(service.create(request)).thenReturn(article);
        when(service.detail(21L)).thenReturn(article);
        ArticleController controller = new ArticleController(service);

        // 2. 验证新增响应状态码、Location 头与响应体
        var created = controller.create(request);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(URI.create("/api/v1/admin/articles/21"), created.getHeaders().getLocation());
        assertEquals(Result.ok(article), created.getBody());

        // 3. 验证详情接口正确解析路径 ID 并返回文章视图
        var detail = controller.detail("21");
        assertEquals(Result.ok(article), detail);
    }
}
