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

/** 通过控制器验证不同资源的详情和创建地址。 */
class ResourceResponseTest {

    @Test
    void categoryCreation() {
        ICategoryService service = mock(ICategoryService.class);
        CategoryCreateDTO request = new CategoryCreateDTO();
        BlogCategory category = BlogCategory.builder().categoryId(12L).build();
        when(service.create(request)).thenReturn(category);
        when(service.manualOrder()).thenReturn(List.of());
        CategoryController controller = new CategoryController(service);

        var created = controller.create(request);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(URI.create("/api/v1/admin/categories/12"), created.getHeaders().getLocation());
        assertEquals(Result.ok(CategoryAdminVO.builder().categoryId(12L).build()), created.getBody());

        var order = controller.manualOrder();
        assertEquals(Result.ok(List.of()), order);
    }

    @Test
    void articleCreation() {
        IArticleService service = mock(IArticleService.class);
        ArticleWriteDTO request = new ArticleWriteDTO();
        ArticleAdminDetailVO article = new ArticleAdminDetailVO();
        article.setArticleId(21L);
        when(service.create(request)).thenReturn(article);
        when(service.detail(21L)).thenReturn(article);
        ArticleController controller = new ArticleController(service);

        var created = controller.create(request);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(URI.create("/api/v1/admin/articles/21"), created.getHeaders().getLocation());
        assertEquals(Result.ok(article), created.getBody());

        var detail = controller.detail("21");
        assertEquals(Result.ok(article), detail);
    }
}
