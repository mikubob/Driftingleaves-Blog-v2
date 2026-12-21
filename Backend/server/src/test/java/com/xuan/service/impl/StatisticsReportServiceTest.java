package com.xuan.service.impl;

import com.xuan.constant.CacheConstant;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.service.impl.StatisticsReportService.Range;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 使用 Spring 代理验证统计报表的缓存键、命中和空结果处理。 */
class StatisticsReportServiceTest {
    private final StatisticsMapper mapper = mock(StatisticsMapper.class);
    private final ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager();
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final StatisticsReportService cache;

    @EnableCaching
    static class CachingConfig {
    }

    StatisticsReportServiceTest() {
        context.register(CachingConfig.class, StatisticsReportService.class);
        context.registerBean(StatisticsMapper.class, () -> mapper);
        context.registerBean(ConcurrentMapCacheManager.class, () -> cacheManager);
        context.refresh();
        cache = context.getBean(StatisticsReportService.class);
    }

    @AfterEach
    void close() {
        context.close();
    }

    @Test
    void cachesTrendsByRangeAndSite() {
        LocalDate begin = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 2);
        Range range = new Range(begin, end);
        LocalDateTime lower = begin.atStartOfDay();
        LocalDateTime upper = end.plusDays(1).atStartOfDay();
        when(mapper.viewTrend(lower, upper, null, "day")).thenReturn(List.of(
                ViewTrendVO.builder().date(begin).pageViewCount("12").visitorCount("5").build()));

        List<ViewTrendVO> first = cache.viewTrend(range, null);
        List<ViewTrendVO> second = cache.viewTrend(range, null);

        assertEquals(2, second.size());
        assertEquals("12", second.getFirst().getPageViewCount());
        assertEquals(first, second);
        verify(mapper, times(1)).viewTrend(lower, upper, null, "day");
        var reports = cacheManager.getCache(CacheConstant.ADMIN_STATS);
        assertNotNull(reports.get("viewTrend:2026-01-01:2026-01-02:"));

        cache.viewTrend(range, "blog");
        cache.viewTrend(new Range(begin, begin), null);
        assertNotNull(reports.get("viewTrend:2026-01-01:2026-01-02:blog"));
        assertNotNull(reports.get("viewTrend:2026-01-01:2026-01-01:"));
    }

    @Test
    void cachesOverviewProvincesArticlesAndReferersWithExpectedKeys() {
        LocalDate begin = LocalDate.of(2026, 3, 1);
        LocalDate end = LocalDate.of(2026, 3, 31);
        Range range = new Range(begin, end);
        LocalDateTime lower = begin.atStartOfDay();
        LocalDateTime upper = end.plusDays(1).atStartOfDay();
        LocalDateTime now = LocalDateTime.of(2026, 3, 31, 12, 0);

        when(mapper.overview(lower, upper, "blog", now))
                .thenReturn(AdminStatisticsVO.builder().articleCount("3").build());
        when(mapper.provinces(lower, upper, null))
                .thenReturn(List.of(ProvinceMetricVO.builder().province("北京").visitorCount("8").build()));
        when(mapper.articles(lower, upper, 10))
                .thenReturn(List.of(ArticleViewMetricVO.builder().slug("hello").pageViewCount("20").build()));
        when(mapper.referers(lower, upper, "blog", 5))
                .thenReturn(List.of(RefererMetricVO.builder().source("example.com").pageViewCount("9").build()));

        assertEquals("3", cache.overview(range, "blog", now).getArticleCount());
        assertEquals("3", cache.overview(range, "blog", now.plusSeconds(1)).getArticleCount());
        assertEquals("北京", cache.provinces(range, null).getFirst().getProvince());
        assertEquals("北京", cache.provinces(range, null).getFirst().getProvince());
        assertEquals("hello", cache.articles(range, 10).getFirst().getSlug());
        assertEquals("hello", cache.articles(range, 10).getFirst().getSlug());
        assertEquals("example.com", cache.referers(range, "blog", 5).getFirst().getSource());
        assertEquals("example.com", cache.referers(range, "blog", 5).getFirst().getSource());

        verify(mapper, times(1)).overview(lower, upper, "blog", now);
        verify(mapper, times(1)).provinces(lower, upper, null);
        verify(mapper, times(1)).articles(lower, upper, 10);
        verify(mapper, times(1)).referers(lower, upper, "blog", 5);

        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("overview:2026-03-01:2026-03-31:blog"));
        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("provinces:2026-03-01:2026-03-31:"));
        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("articles:2026-03-01:2026-03-31:10"));
        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("referers:2026-03-01:2026-03-31:blog:5"));
    }

    @Test
    void separatesMetricsSitesAndLimitsWithinOneDomain() {
        LocalDate day = LocalDate.of(2026, 4, 1);
        Range range = new Range(day, day);
        cache.viewTrend(range, "blog");
        cache.visitorTrend(range, "blog");
        cache.visitorTrend(range, "blog");
        cache.visitorTrend(range, "home");
        cache.articles(range, 5);
        cache.articles(range, 10);
        LocalDateTime lower = range.lower();
        LocalDateTime upper = range.upper();
        verify(mapper).viewTrend(lower, upper, "blog", "day");
        verify(mapper).visitorTrend(lower, upper, "blog", "day");
        verify(mapper).visitorTrend(lower, upper, "home", "day");
        verify(mapper).articles(lower, upper, 5);
        verify(mapper).articles(lower, upper, 10);
    }

    @Test
    void doesNotCacheNullResult() {
        LocalDate day = LocalDate.of(2026, 4, 1);
        LocalDateTime lower = day.atStartOfDay();
        LocalDateTime upper = day.plusDays(1).atStartOfDay();
        LocalDateTime now = LocalDateTime.of(2026, 4, 1, 8, 0);
        when(mapper.overview(lower, upper, null, now)).thenReturn(null);

        assertNull(cache.overview(new Range(day, day), null, now));
        assertNull(cache.overview(new Range(day, day), null, now));
        verify(mapper, times(2)).overview(lower, upper, null, now);
        assertNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("overview:2026-04-01:2026-04-01:"));
    }
}
