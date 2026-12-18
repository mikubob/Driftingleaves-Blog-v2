package com.xuan.service.impl;

import com.xuan.cache.AdminStatisticsCache;
import com.xuan.dto.StatisticsQueryDTO;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.ratelimit.AuthRateLimiter;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 校验统计区间和十年边界，不连接数据库。 */
class StatisticsRangeTest {
    private final AdminStatisticsCache cache = mock(AdminStatisticsCache.class);
    private final IUserService users = mock(IUserService.class);
    private final AuthorizationProvider authorization = mock(AuthorizationProvider.class);
    private final SessionManager sessions = mock(SessionManager.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<HttpServletRequest> requestProvider = mock(ObjectProvider.class);
    private final StatisticsServiceImpl service = new StatisticsServiceImpl(mock(StatisticsMapper.class),
            cache, new AdminGuard(null, users, sessions, authorization), clock,
            mock(AuthRateLimiter.class), requestProvider);

    StatisticsRangeTest() {
        when(users.requireCurrent()).thenReturn(7L);
        when(authorization.requireScope(7L, "blog:statistics:query")).thenReturn("ALL");
    }

    @Test
    void acceptsTenYearsAndPreservesExclusiveUpperBound() {
        service.viewTrend(query("2016-12-09", "2026-12-08"));
        LocalDate begin = LocalDate.parse("2016-12-09");
        LocalDate end = LocalDate.parse("2026-12-08");
        verify(cache).viewTrend(begin, end, begin.atStartOfDay(), end.plusDays(1).atStartOfDay(), null, true);
    }

    @Test
    void rejectsInvalidDatesAndRangesBeforeReadingData() {
        String[][] invalid = {
                {"2016-12-09", "2026-12-09"}, {"2026-02-29", "2026-03-01"},
                {"2026-03-02", "2026-03-01"}, {"0999-12-31", "0999-12-31"},
                {null, "2026-03-01"}, {"2026-03-01", null}, {"2024-02-29", "2034-02-28"}
        };
        for (String[] range : invalid) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> service.viewTrend(query(range[0], range[1])));
            assertEquals(400, error.getStatus());
        }
        verifyNoInteractions(cache);
    }

    @Test
    void acceptsLeapDayBoundaryAndLastDatabaseDate() {
        service.viewTrend(query("2024-02-29", "2034-02-27"));
        service.viewTrend(query("9999-12-31", "9999-12-31"));
        LocalDate last = LocalDate.of(9999, 12, 31);
        verify(cache).viewTrend(last, last, last.atStartOfDay(), null, null, false);
    }

    private StatisticsQueryDTO query(String begin, String end) {
        return StatisticsQueryDTO.builder().begin(begin).end(end).build();
    }
}
