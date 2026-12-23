package com.xuan.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.MobileReviewMapper;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.service.IUserService;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.MobileSummaryVO;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 移动端后台管理服务测试类 - 验证移动端后台服务实现类的核心业务逻辑与边界场景
 * 覆盖 UTC 自然日统计区间、评论查询与审核权限交集收窄、无审核权限时摘要隐藏及只读待审列表访问等场景
 */
class MobileAdminServiceTest {

    private final StatisticsMapper statistics = mock(StatisticsMapper.class);
    private final MobileReviewMapper reviews = mock(MobileReviewMapper.class);

    /**
     * 按指定数据权限范围集合构造使用固定 UTC 时钟的移动端后台服务实例
     *
     * @param scopes 权限编码与数据范围（ALL/SELF）的映射表
     * @return 移动端后台服务实现对象
     */
    private MobileAdminServiceImpl service(Map<String, String> scopes) {
        IUserService users = mock(IUserService.class);
        when(users.requireCurrent()).thenReturn(7L);
        AuthorizationProvider authorization = mock(AuthorizationProvider.class);
        when(authorization.capabilities(7L)).thenReturn(CapabilitiesVO.builder().dataScopes(scopes).build());
        Clock clock = Clock.fixed(Instant.parse("2026-04-01T23:59:59Z"), ZoneOffset.UTC);
        return new MobileAdminServiceImpl(users, authorization, statistics, reviews, clock);
    }

    /**
     * 验证摘要按 UTC 自然日统计浏览量，且评论查询为 ALL、审核为 SELF 时摘要与评论列表均按交集 SELF 限定范围，无留言权限时拒绝访问
     */
    @Test
    void usesUtcAndIntersectsCommentScopesInBothViews() {
        // 1. 配置统计、评论查询与受限评论审核权限及对应的 Mapper 返回值
        var service = service(Map.of("blog:statistics:query", "ALL",
                "blog:comment:query", "ALL", "blog:comment:review", "SELF"));
        LocalDate day = LocalDate.of(2026, 4, 1);
        when(statistics.pageViewCount(day.atStartOfDay(), day.plusDays(1).atStartOfDay(), null)).thenReturn("8");
        when(reviews.pendingCommentWindow(any(), eq(7L))).thenReturn(new Page<>(1, 20, 3));
        when(reviews.pendingCommentPage(any(), eq(7L))).thenReturn(new Page<>(1, 10, 3));

        // 2. 验证移动端摘要返回 UTC 当日浏览量、交集后的评论待审数并省略无权限的留言摘要
        MobileSummaryVO summary = service.summary();
        assertEquals("8", summary.getPageViewCount());
        assertEquals("SELF", summary.getCommentReviewScope());
        assertEquals("3", summary.getPendingCommentCount());
        assertNull(summary.getPendingMessages());

        // 3. 验证待审评论列表沿用 SELF 范围且允许审核，无权限访问留言列表返回 403
        var comments = service.comments(1, 10);
        assertEquals("SELF", comments.scope());
        assertTrue(comments.canReview());
        assertEquals("3", comments.items().total());
        assertEquals(403, assertThrows(BusinessException.class, () -> service.messages(1, 10)).getStatus());
    }

    /**
     * 验证仅具备留言查询权限而不具备审核权限时，摘要不暴露留言待审项且不触发查询，但待审留言列表允许只读访问
     */
    @Test
    void keepsQueryOnlyMessagesOutOfSummary() {
        // 1. 仅授予留言查询权限，验证摘要不查询统计与待审留言且访问评论列表返回 403
        var service = service(Map.of("blog:message:query", "ALL"));
        var summary = service.summary();
        assertNull(summary.getPageViewCount());
        assertNull(summary.getPendingMessageCount());
        assertEquals(403, assertThrows(BusinessException.class, () -> service.comments(1, 10)).getStatus());
        verifyNoInteractions(statistics, reviews);

        // 2. 验证待审留言列表正常返回并标记为不可审核（只读）
        when(reviews.pendingMessagePage(any())).thenReturn(new Page<>(1, 10));
        var messages = service.messages(1, 10);
        assertEquals("ALL", messages.scope());
        assertFalse(messages.canReview());
    }
}
