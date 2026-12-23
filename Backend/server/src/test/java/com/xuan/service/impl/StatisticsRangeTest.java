package com.xuan.service.impl;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.dto.StatisticsQueryDTO;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.service.IUserService;
import com.xuan.service.impl.StatisticsReportService.Range;
import com.xuan.utils.SessionUtils;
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

/**
 * 统计查询区间校验服务测试类 - 验证统计服务实现类在日期解析与时间跨度校验中的核心业务逻辑与边界场景
 * 覆盖最长十年合法区间放行、超限/非法日期/起止倒挂与缺失参数拦截，以及闰日和数据库最大日期边界等场景
 */
class StatisticsRangeTest {
    private final StatisticsReportService cache = mock(StatisticsReportService.class);
    private final IUserService users = mock(IUserService.class);
    private final AuthorizationProvider authorization = mock(AuthorizationProvider.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<HttpServletRequest> requestProvider = mock(ObjectProvider.class);
    private final StatisticsServiceImpl service = new StatisticsServiceImpl(mock(StatisticsMapper.class),
            cache, new AdminGuard(users, sessions, authorization), clock,
            mock(RateLimitConfiguration.class), requestProvider);

    /**
     * 初始化具备全站统计查询权限的默认管理员替身
     */
    StatisticsRangeTest() {
        when(users.requireCurrent()).thenReturn(7L);
        when(authorization.requireScope(7L, "blog:statistics:query")).thenReturn("ALL");
    }

    /**
     * 验证恰好满十年上限的合法闭区间查询被接受并正确委托给报表服务
     */
    @Test
    void acceptsTenYearRange() {
        service.viewTrend(query("2016-12-09", "2026-12-08"));
        LocalDate begin = LocalDate.parse("2016-12-09");
        LocalDate end = LocalDate.parse("2026-12-08");
        verify(cache).viewTrend(new Range(begin, end), null);
    }

    /**
     * 验证超十年跨度、不存在的日期、起止倒挂、超低年份及单边缺失参数均在查库前返回 400
     */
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

    /**
     * 验证闰日起始的十年合法边界以及数据库支持的最大日期（9999-12-31）单日查询均能正常通过
     */
    @Test
    void acceptsLeapDayBoundaryAndLastDatabaseDate() {
        service.viewTrend(query("2024-02-29", "2034-02-27"));
        service.viewTrend(query("9999-12-31", "9999-12-31"));
        LocalDate last = LocalDate.of(9999, 12, 31);
        verify(cache).viewTrend(new Range(last, last), null);
    }

    /**
     * 构造仅包含起止日期字符串的统计查询参数对象
     *
     * @param begin 开始日期字符串
     * @param end 结束日期字符串
     * @return 统计查询 DTO
     */
    private StatisticsQueryDTO query(String begin, String end) {
        return StatisticsQueryDTO.builder().begin(begin).end(end).build();
    }
}
