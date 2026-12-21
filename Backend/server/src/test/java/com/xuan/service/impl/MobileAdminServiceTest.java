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

/** 手机摘要只显示可审核记录，待审列表另按查询权限提供只读访问。 */
class MobileAdminServiceTest {

    private final StatisticsMapper statistics = mock(StatisticsMapper.class);
    private final MobileReviewMapper reviews = mock(MobileReviewMapper.class);

    private MobileAdminServiceImpl service(Map<String, String> scopes) {
        IUserService users = mock(IUserService.class);
        when(users.requireCurrent()).thenReturn(7L);
        AuthorizationProvider authorization = mock(AuthorizationProvider.class);
        when(authorization.capabilities(7L)).thenReturn(CapabilitiesVO.builder().dataScopes(scopes).build());
        Clock clock = Clock.fixed(Instant.parse("2026-04-01T23:59:59Z"), ZoneOffset.UTC);
        return new MobileAdminServiceImpl(users, authorization, statistics, reviews, clock);
    }

    @Test
    void usesUtcAndIntersectsCommentScopesInBothViews() {
        var service = service(Map.of("blog:statistics:query", "ALL",
                "blog:comment:query", "ALL", "blog:comment:review", "SELF"));
        LocalDate day = LocalDate.of(2026, 4, 1);
        when(statistics.pageViewCount(day.atStartOfDay(), day.plusDays(1).atStartOfDay(), null)).thenReturn("8");
        when(reviews.pendingCommentWindow(any(), eq(7L))).thenReturn(new Page<>(1, 20, 3));
        when(reviews.pendingCommentPage(any(), eq(7L))).thenReturn(new Page<>(1, 10, 3));

        MobileSummaryVO summary = service.summary();
        assertEquals("8", summary.getPageViewCount());
        assertEquals("SELF", summary.getCommentReviewScope());
        assertEquals("3", summary.getPendingCommentCount());
        assertNull(summary.getPendingMessages());
        var comments = service.comments(1, 10);
        assertEquals("SELF", comments.scope());
        assertTrue(comments.canReview());
        assertEquals("3", comments.items().total());
        assertEquals(403, assertThrows(BusinessException.class, () -> service.messages(1, 10)).getStatus());
    }

    @Test
    void keepsQueryOnlyMessagesOutOfSummary() {
        var service = service(Map.of("blog:message:query", "ALL"));
        var summary = service.summary();
        assertNull(summary.getPageViewCount());
        assertNull(summary.getPendingMessageCount());
        assertEquals(403, assertThrows(BusinessException.class, () -> service.comments(1, 10)).getStatus());
        verifyNoInteractions(statistics, reviews);

        when(reviews.pendingMessagePage(any())).thenReturn(new Page<>(1, 10));
        var messages = service.messages(1, 10);
        assertEquals("ALL", messages.scope());
        assertFalse(messages.canReview());
    }
}
