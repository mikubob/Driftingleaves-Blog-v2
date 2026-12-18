package com.xuan.policy;

import com.xuan.constant.ErrorCode;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.utils.UrlPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证展示链接和附件链接共用解码规则，各自保留原有的拒绝方式。 */
class UrlPolicyTest {

    private final FileUrlPolicy files = new FileUrlPolicy(new FileProperties(), new AliOssProperties());

    @Test
    void preservesPlusAndChecksTheOriginalAttachmentPath() {
        String path = "/api/v1/blog/files/a+b";
        assertEquals(path, files.attachmentPath(path));
        assertFalse(UrlPolicy.valid("https://example.org" + path));
        assertTrue(UrlPolicy.valid("https://example.org/a+b"));
        assertNull(files.attachmentPath("/a+b"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/blog/%2566iles/2",
            "/api/v1/blog%255Cfiles/2",
            "/tmp/../api/v1/blog/files/2",
            "/api/v1/blog/files/../public",
            "/api/v1/blog/%25zz"
    })
    void rejectsDisguisedAttachmentsAndMalformedEncodings(String path) {
        assertFalse(UrlPolicy.valid("https://example.org" + path));
        BusinessException error = assertThrows(BusinessException.class, () -> files.attachmentPath(path));
        assertEquals(400, error.getStatus());
        assertEquals(ErrorCode.VALIDATION_ERROR, error.getCode());
    }
}
