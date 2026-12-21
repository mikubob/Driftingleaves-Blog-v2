package com.xuan.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.entity.BlogFriendLink;
import com.xuan.mapper.FriendLinkMapper;
import com.xuan.mapper.MobileReviewMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 在独立 MySQL 中验证继承字段、关联映射和移动端查询别名。 */
class ModelMappingMySqlTest {

    @Test
    void mapsAuditColumnsAndApplicantWithoutExposingTheEntity() throws Exception {
        var database = RelationsMySqlTestDatabase.connect();
        var links = database.sessions().getMapper(FriendLinkMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            Long user = database.jdbc().queryForObject("""
                    SELECT user_id FROM sys_user
                    WHERE user_id NOT IN (SELECT applicant_id FROM blog_friend_link WHERE applicant_id IS NOT NULL)
                    ORDER BY user_id LIMIT 1
                    """, Long.class);
            var link = BlogFriendLink.builder().linkName("映射测试").url("https://example.org")
                    .sortOrder(0).status(0).build();
            links.insertLink(link, user, "APPLICATION");
            var entity = links.selectById(link.getLinkId());
            var row = links.applicationById(link.getLinkId());
            var detail = links.adminLinkDetail(link.getLinkId());
            assertNotNull(entity.getCreateTime());
            assertNotNull(entity.getUpdateTime());
            assertEquals(entity.getCreateTime(), row.getCreateTime());
            assertEquals(entity.getUpdateTime(), detail.getUpdateTime());
            assertEquals(user, row.getApplicantId());
            assertEquals(user, detail.getApplicant().getUserId());
            assertEquals("APPLICATION", detail.getSource());
            assertEquals(link.getLinkName(), detail.getLinkName());
        });
    }

    @Test
    void mapsTheSamePendingMessageAndHidesItsPrivatePreview() throws Exception {
        var database = RelationsMySqlTestDatabase.connect();
        var review = database.sessions().getMapper(MobileReviewMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc().update("""
                    INSERT INTO blog_message (user_id, content, is_secret, status)
                    VALUES (1, '私密内容', 1, 0)
                    """);
            Long id = database.jdbc().queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            var item = review.pendingMessagePage(new Page<>(1, 10)).getRecords().stream()
                    .filter(value -> id.equals(value.getId())).findFirst().orElseThrow();
            var window = review.pendingMessageWindow(new Page<>(1, 10)).getRecords().stream()
                    .filter(value -> id.equals(value.getId())).findFirst().orElseThrow();
            assertTrue(item.isSecret());
            assertNull(item.getPreview());
            assertNotNull(item.getCreateTime());
            assertEquals(item.getCreateTime(), window.getCreateTime());
        });
    }
}
