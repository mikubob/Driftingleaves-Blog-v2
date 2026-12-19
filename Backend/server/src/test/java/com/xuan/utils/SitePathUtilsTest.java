package com.xuan.utils;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 验证访问路径规范化与来源地址脱敏规则。
 */
class SitePathUtilsTest {

    @Test
    void stripsQueryAndFragmentFromValidSitePath() {
        assertEquals("/", SitePathUtils.path("/"));
        assertEquals("/articles/hello-world", SitePathUtils.path("/articles/hello-world?from=rss#comments"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/articles/1",
            "//evil.example.com/path",
            "/articles//1",
            "/articles/../admin",
            "/articles/%2e%2e",
            "relative/path",
            "/bad\\path"
    })
    void rejectsUnsafeOrExternalPaths(String input) {
        BusinessException error = assertThrows(BusinessException.class, () -> SitePathUtils.path(input));
        assertEquals(400, error.getStatus());
        assertEquals(ErrorCodeConstant.VALIDATION_ERROR, error.getCode());
    }

    @Test
    void stripsQueryAndFragmentFromReferer() {
        assertNull(SitePathUtils.referer(null));
        assertEquals("https://example.com:8443/search",
                SitePathUtils.referer("https://example.com:8443/search?token=abc#top"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "https://user:secret@example.com:8443/search"
    })
    void rejectsInvalidRefererUrl(String referer) {
        BusinessException error = assertThrows(BusinessException.class,
                () -> SitePathUtils.referer(referer));
        assertEquals(400, error.getStatus());
        assertEquals(ErrorCodeConstant.VALIDATION_ERROR, error.getCode());
    }
}
