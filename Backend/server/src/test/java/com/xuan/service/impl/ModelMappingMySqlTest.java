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

/**
 * 模型映射 MySQL 测试类 - 验证友链与移动端审核 Mapper 结果映射的核心业务逻辑与边界场景
 * 覆盖隔离 MySQL 下的审计时间字段映射、申请人嵌套关联组装，以及私密待审留言预览内容隐藏等场景
 */
class ModelMappingMySqlTest {

    /**
     * 验证友链插入后实体、申请行与管理详情视图均正确映射审计时间、申请人与来源字段
     */
    @Test
    void mapsAuditColumnsAndApplicantWithoutExposingTheEntity() throws Exception {
        var database = RelationsMySqlTestDatabase.connect();
        var links = database.sessions().getMapper(FriendLinkMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 1. 选取尚未提交友链申请的用户并插入申请记录
            Long user = database.jdbc().queryForObject("""
                    SELECT user_id FROM sys_user
                    WHERE user_id NOT IN (SELECT applicant_id FROM blog_friend_link WHERE applicant_id IS NOT NULL)
                    ORDER BY user_id LIMIT 1
                    """, Long.class);
            var link = BlogFriendLink.builder().linkName("映射测试").url("https://example.org")
                    .sortOrder(0).status(0).build();
            links.insertLink(link, user, "APPLICATION");

            // 2. 分别按实体、行对象与详情视图查询，核对审计列与关联对象映射一致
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

    /**
     * 验证移动端待审留言分页与窗口查询映射一致，并对私密留言隐藏正文预览内容
     */
    @Test
    void mapsTheSamePendingMessageAndHidesItsPrivatePreview() throws Exception {
        var database = RelationsMySqlTestDatabase.connect();
        var review = database.sessions().getMapper(MobileReviewMapper.class);
        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 1. 插入一条待审私密留言并获取自增主键
            database.jdbc().update("""
                    INSERT INTO blog_message (user_id, content, is_secret, status)
                    VALUES (1, '私密内容', 1, 0)
                    """);
            Long id = database.jdbc().queryForObject("SELECT LAST_INSERT_ID()", Long.class);

            // 2. 分别查询分页与窗口视图，确认私密标记生效、预览为空且创建时间一致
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
