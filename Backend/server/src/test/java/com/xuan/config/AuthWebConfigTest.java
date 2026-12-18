package com.xuan.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 检查手机端可访问的后台路由。 */
class AuthWebConfigTest {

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
