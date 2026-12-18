package com.xuan.service.impl;

import com.xuan.cache.AdminStatisticsCache;
import com.xuan.cache.AdminStatisticsCache.Range;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import org.junit.jupiter.api.Test;
import org.springframework.cache.support.NoOpCacheManager;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 校验趋势粒度、空周期和大整数累计，不连接数据库。 */
class StatisticsTrendTest {
    private final StatisticsMapper mapper = mock(StatisticsMapper.class);
    private final AdminStatisticsCache cache = new AdminStatisticsCache(mapper, new NoOpCacheManager());

    @Test
    void tenYearQueryReturnsAnnualPointsAndKeepsPeriodUv() {
        LocalDate begin = LocalDate.of(2016, 12, 9);
        LocalDate end = LocalDate.of(2026, 12, 8);
        when(mapper.viewTrend(any(), any(), isNull(), eq("year"))).thenReturn(List.of(
                ViewTrendVO.builder().date(LocalDate.of(2024, 1, 1))
                        .pageViewCount("9007199254740993").visitorCount("1").build()));
        List<ViewTrendVO> rows = cache.viewTrend(new Range(begin, end), null, true);
        verify(mapper).viewTrend(begin.atStartOfDay(), end.plusDays(1).atStartOfDay(), null, "year");
        assertEquals(11, rows.size());
        assertEquals("year", rows.getFirst().getGranularity());
        assertEquals(LocalDate.of(2016, 1, 1), rows.getFirst().getDate());
        assertEquals("0", rows.getFirst().getPageViewCount());
        assertEquals("9007199254740993", rows.get(8).getPageViewCount());
        assertEquals("1", rows.get(8).getVisitorCount());
    }

    @Test
    void monthlyQueryFillsGapsAndAccumulatesWithoutLosingPrecision() {
        LocalDate begin = LocalDate.of(2024, 1, 15);
        LocalDate end = LocalDate.of(2026, 1, 14);
        when(mapper.visitorTrend(any(), any(), isNull(), eq("month"))).thenReturn(List.of(
                VisitorTrendVO.builder().date(LocalDate.of(2024, 1, 1)).newVisitorCount("9007199254740993").build(),
                VisitorTrendVO.builder().date(LocalDate.of(2024, 3, 1)).newVisitorCount("2").build()));
        List<VisitorTrendVO> rows = cache.visitorTrend(new Range(begin, end), null, true);
        assertEquals(25, rows.size());
        assertEquals("month", rows.getFirst().getGranularity());
        assertEquals("0", rows.get(1).getNewVisitorCount());
        assertEquals("9007199254740995", rows.getLast().getCumulativeNewVisitorCount());
    }

    @Test
    void shortQueriesKeepDailyDataIncludingLastDatabaseDate() {
        LocalDate begin = LocalDate.of(9999, 12, 30);
        LocalDate end = LocalDate.of(9999, 12, 31);
        when(mapper.viewTrend(any(), isNull(), isNull(), eq("day"))).thenReturn(List.of());
        List<ViewTrendVO> rows = cache.viewTrend(new Range(begin, end), null, false);
        verify(mapper).viewTrend(begin.atStartOfDay(), null, null, "day");
        assertEquals(2, rows.size());
        assertEquals("day", rows.getLast().getGranularity());
        assertEquals(end, rows.getLast().getDate());
    }

    @Test
    void fullThreeYearsSwitchToAnnualPoints() {
        LocalDate begin = LocalDate.of(2020, 1, 1);
        LocalDate end = LocalDate.of(2022, 12, 31);
        when(mapper.viewTrend(any(), any(), isNull(), eq("year"))).thenReturn(List.of());
        List<ViewTrendVO> rows = cache.viewTrend(new Range(begin, end), null, true);
        assertEquals(3, rows.size());
        assertEquals("year", rows.getFirst().getGranularity());
        when(mapper.viewTrend(any(), any(), isNull(), eq("month"))).thenReturn(List.of());
        List<ViewTrendVO> shorter = cache.viewTrend(new Range(begin, end.minusDays(1)), null, true);
        assertEquals(36, shorter.size());
        assertEquals("month", shorter.getFirst().getGranularity());
    }
}
