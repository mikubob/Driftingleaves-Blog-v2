package com.xuan.utils;

import com.xuan.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 校验并发版本的摘要格式和各类请求失败状态。 */
class RevisionUtilsTest {

    @Test
    void formatsQuotedSha256AndAcceptsMatchingRevision() {
        String revision = RevisionUtils.formatDigest("abc");
        assertEquals("\"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad\"", revision);
        RevisionUtils.check(revision, revision);
    }

    @Test
    void distinguishesMissingMalformedAndStaleRevisions() {
        String revision = RevisionUtils.formatDigest("新内容");
        assertEquals(428, assertThrows(BusinessException.class, () -> RevisionUtils.check(revision, null)).getStatus());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> RevisionUtils.check(revision, TokenUtils.digest("新内容"))).getStatus());
        BusinessException stale = assertThrows(BusinessException.class,
                () -> RevisionUtils.check(revision, RevisionUtils.formatDigest("旧内容"), "内容已更新"));
        assertEquals(412, stale.getStatus());
        assertEquals("内容已更新", stale.getMessage());
    }
}
