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
 * 站点路径工具测试类 - 验证 SitePathUtils 的访问路径规范化与来源地址脱敏核心逻辑
 * 覆盖合法站内路径裁剪查询串与锚点、非法外部或路径穿越输入拦截，以及 Referer 去参脱敏与危险协议拦截等场景
 */
class SitePathUtilsTest {

    /**
     * 验证合法站内路径会剥离查询参数与锚点片段，仅保留规范化路径部分
     */
    @Test
    void stripsQueryAndFragmentFromValidSitePath() {
        assertEquals("/", SitePathUtils.path("/"));
        assertEquals("/articles/hello-world", SitePathUtils.path("/articles/hello-world?from=rss#comments"));
    }

    /**
     * 验证外部绝对链接、协议相对路径、双斜杠、路径穿越、编码穿越及反斜杠路径均返回 400 校验错误
     *
     * @param input 待检测的非法路径样本
     */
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

    /**
     * 验证 Referer 地址允许为空，非空时保留协议、主机、端口与路径并剔除查询参数与锚点
     */
    @Test
    void stripsQueryAndFragmentFromReferer() {
        assertNull(SitePathUtils.referer(null));
        assertEquals("https://example.com:8443/search",
                SitePathUtils.referer("https://example.com:8443/search?token=abc#top"));
    }

    /**
     * 验证脚本伪协议或携带用户凭据的非法 Referer 均抛出 400 VALIDATION_ERROR
     *
     * @param referer 待检测的非法来源地址样本
     */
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
