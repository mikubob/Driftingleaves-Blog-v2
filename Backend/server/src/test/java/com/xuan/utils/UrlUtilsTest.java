package com.xuan.utils;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 链接与附件路径校验测试类 - 验证 UrlUtils 与 FileUrlUtils 共用解码规则及各自拒绝边界
 * 覆盖加号字符保留、站内附件路径识别与展示外链过滤，以及双重编码伪装、路径穿越和畸形百分号编码拦截等场景
 */
class UrlUtilsTest {

    private final FileUrlUtils files = new FileUrlUtils(new FileProperties(), new AliOssProperties(), null);

    /**
     * 验证路径中的加号不被误解码，附件校验保留原始站内附件路径而展示链接拒绝指向站内附件
     */
    @Test
    void preservesPlusAndChecksTheOriginalAttachmentPath() {
        String path = "/api/v1/blog/files/a+b";
        assertEquals(path, files.attachmentPath(path));
        assertFalse(UrlUtils.valid("https://example.org" + path));
        assertTrue(UrlUtils.valid("https://example.org/a+b"));
        assertNull(files.attachmentPath("/a+b"));
    }

    /**
     * 验证双重编码绕过、路径穿越及非法编码序列同时被展示链接校验拒绝并触发附件路径 400 异常
     *
     * @param path 待检测的伪装或畸形路径样本
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/blog/%2566iles/2",
            "/api/v1/blog%255Cfiles/2",
            "/tmp/../api/v1/blog/files/2",
            "/api/v1/blog/files/../public",
            "/api/v1/blog/%25zz"
    })
    void rejectsDisguisedAttachmentsAndMalformedEncodings(String path) {
        assertFalse(UrlUtils.valid("https://example.org" + path));
        BusinessException error = assertThrows(BusinessException.class, () -> files.attachmentPath(path));
        assertEquals(400, error.getStatus());
        assertEquals(ErrorCodeConstant.VALIDATION_ERROR, error.getCode());
    }
}
