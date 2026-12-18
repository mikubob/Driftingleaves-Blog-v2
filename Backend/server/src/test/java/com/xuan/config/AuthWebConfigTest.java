package com.xuan.config;

import com.xuan.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 检查网页写入来源和手机端可访问的后台路由。 */
class AuthWebConfigTest {

    /** 只有缺少 Origin 时才接受单一可信的 Referer。 */
    @Test
    void checksOriginBeforeReferer() {
        String origin = "https://admin.example.test";
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.REFERER, origin + "/edit");
        ReflectionTestUtils.invokeMethod(AuthWebConfig.class, "requireOrigin", request, origin);

        request.addHeader(HttpHeaders.ORIGIN, "https://blog.example.test");
        BusinessException denied = assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(AuthWebConfig.class, "requireOrigin", request, origin));
        assertEquals(403, denied.getStatus());

        request.removeHeader(HttpHeaders.ORIGIN);
        request.addHeader(HttpHeaders.REFERER, origin);
        assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(AuthWebConfig.class, "requireOrigin", request, origin));
        request.removeHeader(HttpHeaders.REFERER);
        request.addHeader(HttpHeaders.REFERER, "invalid uri");
        assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(AuthWebConfig.class, "requireOrigin", request, origin));
    }

    /** 只允许查询缓存和按指定方法重新解析。 */
    @Test
    void audioMetadataRoutes() {
        String path = "/admin/files/{fileId}/audio-metadata";
        assertTrue(AuthWebConfig.isMobileAdminRoute("GET", path));
        assertTrue(AuthWebConfig.isMobileAdminRoute("POST", path + "/reparse"));
        assertFalse(AuthWebConfig.isMobileAdminRoute("POST", path));
        assertFalse(AuthWebConfig.isMobileAdminRoute("GET", path + "/reparse"));
    }
}
