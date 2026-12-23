package com.xuan.service.impl;

import com.xuan.mapper.StatisticsMapper;
import com.xuan.service.impl.StatisticsReportService.Range;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 统计趋势聚合服务测试类 - 验证统计报表服务实现类在趋势粒度切换、空周期补零与大整数累计中的核心业务逻辑与边界场景
 * 覆盖十年按年聚合、两年按月补零与高精度累计、最大日期按日查询以及满三年自动切换年度粒度等场景
 */
class StatisticsTrendTest {
    private final StatisticsMapper mapper = mock(StatisticsMapper.class);
    private final StatisticsReportService cache = new StatisticsReportService(mapper);

    /**
     * 验证十年跨度查询按年粒度返回完整年份序列，缺失年份自动补零并保留超大整数浏览量与周期访客数
     */
    @Test
    void tenYearQueryReturnsAnnualPointsAndKeepsPeriodUv() {
        LocalDate begin = LocalDate.of(2016, 12, 9);
        LocalDate end = LocalDate.of(2026, 12, 8);
        when(mapper.viewTrend(any(), any(), isNull(), eq("year"))).thenReturn(List.of(
                ViewTrendVO.builder().date(LocalDate.of(2024, 1, 1))
                        .pageViewCount("9007199254740993").visitorCount("1").build()));
        List<ViewTrendVO> rows = cache.viewTrend(new Range(begin, end), null);
        verify(mapper).viewTrend(begin.atStartOfDay(), end.plusDays(1).atStartOfDay(), null, "year");
        assertEquals(11, rows.size());
        assertEquals("year", rows.getFirst().getGranularity());
        assertEquals(LocalDate.of(2016, 1, 1), rows.getFirst().getDate());
        assertEquals("0", rows.getFirst().getPageViewCount());
        assertEquals("9007199254740993", rows.get(8).getPageViewCount());
        assertEquals("1", rows.get(8).getVisitorCount());
    }

    /**
     * 验证按月查询新增访客趋势时补齐空白月份，且累计新增访客采用大整数运算不丢失精度
     */
    @Test
    void monthlyQueryFillsGapsAndAccumulatesWithoutLosingPrecision() {
        LocalDate begin = LocalDate.of(2024, 1, 15);
        LocalDate end = LocalDate.of(2026, 1, 14);
        when(mapper.visitorTrend(any(), any(), isNull(), eq("month"))).thenReturn(List.of(
                VisitorTrendVO.builder().date(LocalDate.of(2024, 1, 1)).newVisitorCount("9007199254740993").build(),
                VisitorTrendVO.builder().date(LocalDate.of(2024, 3, 1)).newVisitorCount("2").build()));
        List<VisitorTrendVO> rows = cache.visitorTrend(new Range(begin, end), null);
        assertEquals(25, rows.size());
        assertEquals("month", rows.getFirst().getGranularity());
        assertEquals("0", rows.get(1).getNewVisitorCount());
        assertEquals("9007199254740995", rows.getLast().getCumulativeNewVisitorCount());
    }

    /**
     * 验证短区间查询保持按日粒度输出，且截至 9999-12-31 时不溢出上界而传入 null 上限
     */
    @Test
    void shortQueriesKeepDailyDataIncludingLastDatabaseDate() {
        LocalDate begin = LocalDate.of(9999, 12, 30);
        LocalDate end = LocalDate.of(9999, 12, 31);
        when(mapper.viewTrend(any(), isNull(), isNull(), eq("day"))).thenReturn(List.of());
        List<ViewTrendVO> rows = cache.viewTrend(new Range(begin, end), null);
        verify(mapper).viewTrend(begin.atStartOfDay(), null, null, "day");
        assertEquals(2, rows.size());
        assertEquals("day", rows.getLast().getGranularity());
        assertEquals(end, rows.getLast().getDate());
    }

    /**
     * 验证时间跨度达到满三年阈值时自动切换为按年粒度，少于三年一日时仍采用按月粒度
     */
    @Test
    void fullThreeYearsSwitchToAnnualPoints() {
        LocalDate begin = LocalDate.of(2020, 1, 1);
        LocalDate end = LocalDate.of(2022, 12, 31);
        when(mapper.viewTrend(any(), any(), isNull(), eq("year"))).thenReturn(List.of());
        List<ViewTrendVO> rows = cache.viewTrend(new Range(begin, end), null);
        assertEquals(3, rows.size());
        assertEquals("year", rows.getFirst().getGranularity());
        when(mapper.viewTrend(any(), any(), isNull(), eq("month"))).thenReturn(List.of());
        List<ViewTrendVO> shorter = cache.viewTrend(new Range(begin, end.minusDays(1)), null);
        assertEquals(36, shorter.size());
        assertEquals("month", shorter.getFirst().getGranularity());
    }
}
