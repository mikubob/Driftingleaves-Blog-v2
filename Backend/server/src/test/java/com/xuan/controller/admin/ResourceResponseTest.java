package com.xuan.controller.admin;

import com.xuan.constant.HttpConstants;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.CategoryCreateDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.model.ResourceVersion;
import com.xuan.result.Result;
import com.xuan.service.IArticleService;
import com.xuan.service.ICategoryService;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticleProfileVO;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 通过控制器验证不同资源的版本头和创建地址。 */
class ResourceResponseTest {

    @Test
    void categoryCreationDoesNotAddRevision() {
        ICategoryService service = mock(ICategoryService.class);
        CategoryCreateDTO request = new CategoryCreateDTO();
        BlogCategory category = BlogCategory.builder().categoryId(12L).build();
        when(service.create(request)).thenReturn(category);
        when(service.manualOrder()).thenReturn(new ResourceVersion<>(List.of(), "order-1"));
        CategoryController controller = new CategoryController(service);

        var created = controller.create(request);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(URI.create("/api/v1/admin/categories/12"), created.getHeaders().getLocation());
        assertNull(created.getHeaders().getFirst(HttpConstants.HEADER_X_REVISION));
        assertEquals(Result.ok(category), created.getBody());

        var order = controller.manualOrder();
        assertEquals(HttpStatus.OK, order.getStatusCode());
        assertEquals("order-1", order.getHeaders().getFirst(HttpConstants.HEADER_X_REVISION));
        assertEquals(Result.ok(List.of()), order.getBody());
    }

    @Test
    void articleCreationAndDetailKeepRevisionOutsideBody() {
        IArticleService service = mock(IArticleService.class);
        ArticleWriteDTO request = new ArticleWriteDTO();
        ArticleAdminDetailVO article = new ArticleAdminDetailVO();
        article.setArticleId(21L);
        ArticleProfileVO profile = new ArticleProfileVO(article, "article-1");
        when(service.create(request)).thenReturn(profile);
        when(service.detail(21L)).thenReturn(profile);
        ArticleController controller = new ArticleController(service);

        var created = controller.create(request);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertEquals(URI.create("/api/v1/admin/articles/21"), created.getHeaders().getLocation());
        assertEquals("article-1", created.getHeaders().getFirst(HttpConstants.HEADER_X_REVISION));
        assertEquals(Result.ok(article), created.getBody());

        var detail = controller.detail("21");
        assertEquals(HttpStatus.OK, detail.getStatusCode());
        assertNull(detail.getHeaders().getLocation());
        assertEquals("article-1", detail.getHeaders().getFirst(HttpConstants.HEADER_X_REVISION));
        assertEquals(Result.ok(article), detail.getBody());
    }
}
