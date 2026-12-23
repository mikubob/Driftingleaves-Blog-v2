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

/**
 * 统计报表缓存服务测试类 - 验证统计报表服务实现类的缓存代理核心业务逻辑与边界场景
 * 覆盖趋势报表按区间与站点分键缓存、概览/地域/文章/来源多维度缓存键规范、同缓存域指标隔离以及空结果不缓存等场景
 */
class StatisticsReportServiceTest {
    private final StatisticsMapper mapper = mock(StatisticsMapper.class);
    private final ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager();
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final StatisticsReportService cache;

    /**
     * 缓存测试配置类
     * 启用 Spring 缓存注解代理以验证报表缓存行为
     */
    @EnableCaching
    static class CachingConfig {
    }

    /**
     * 初始化带本地内存缓存代理的统计报表测试上下文
     */
    StatisticsReportServiceTest() {
        context.register(CachingConfig.class, StatisticsReportService.class);
        context.registerBean(StatisticsMapper.class, () -> mapper);
        context.registerBean(ConcurrentMapCacheManager.class, () -> cacheManager);
        context.refresh();
        cache = context.getBean(StatisticsReportService.class);
    }

    /**
     * 每个测试用例结束后关闭 Spring 容器，释放测试资源
     */
    @AfterEach
    void close() {
        context.close();
    }

    /**
     * 验证浏览趋势按起止日期与站点组合生成缓存键，重复查询命中缓存且不同站点或区间分别独立缓存
     */
    @Test
    void cachesTrendsByRangeAndSite() {
        // 1. 准备跨日查询区间与首日浏览趋势替身数据
        LocalDate begin = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 2);
        Range range = new Range(begin, end);
        LocalDateTime lower = begin.atStartOfDay();
        LocalDateTime upper = end.plusDays(1).atStartOfDay();
        when(mapper.viewTrend(lower, upper, null, "day")).thenReturn(List.of(
                ViewTrendVO.builder().date(begin).pageViewCount("12").visitorCount("5").build()));

        // 2. 连续两次查询同一条件，验证补齐空日期后结果一致且仅回源数据库一次
        List<ViewTrendVO> first = cache.viewTrend(range, null);
        List<ViewTrendVO> second = cache.viewTrend(range, null);

        assertEquals(2, second.size());
        assertEquals("12", second.getFirst().getPageViewCount());
        assertEquals(first, second);
        verify(mapper, times(1)).viewTrend(lower, upper, null, "day");
        var reports = cacheManager.getCache(CacheConstant.ADMIN_STATS);
        assertNotNull(reports.get("viewTrend:2026-01-01:2026-01-02:"));

        // 3. 切换站点与区间后再次查询，验证各自生成独立缓存键
        cache.viewTrend(range, "blog");
        cache.viewTrend(new Range(begin, begin), null);
        assertNotNull(reports.get("viewTrend:2026-01-01:2026-01-02:blog"));
        assertNotNull(reports.get("viewTrend:2026-01-01:2026-01-01:"));
    }

    /**
     * 验证概览、省份分布、热门文章与访问来源四类报表按预期格式生成缓存键并复用命中结果
     */
    @Test
    void cachesOverviewProvincesArticlesAndReferersWithExpectedKeys() {
        // 1. 配置四类统计报表的 Mapper 返回替身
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

        // 2. 对每类报表各发起两次查询，验证返回数据准确且均命中缓存
        assertEquals("3", cache.overview(range, "blog", now).getArticleCount());
        assertEquals("3", cache.overview(range, "blog", now.plusSeconds(1)).getArticleCount());
        assertEquals("北京", cache.provinces(range, null).getFirst().getProvince());
        assertEquals("北京", cache.provinces(range, null).getFirst().getProvince());
        assertEquals("hello", cache.articles(range, 10).getFirst().getSlug());
        assertEquals("hello", cache.articles(range, 10).getFirst().getSlug());
        assertEquals("example.com", cache.referers(range, "blog", 5).getFirst().getSource());
        assertEquals("example.com", cache.referers(range, "blog", 5).getFirst().getSource());

        // 3. 验证底层 Mapper 各仅调用一次，且缓存键命名符合约定
        verify(mapper, times(1)).overview(lower, upper, "blog", now);
        verify(mapper, times(1)).provinces(lower, upper, null);
        verify(mapper, times(1)).articles(lower, upper, 10);
        verify(mapper, times(1)).referers(lower, upper, "blog", 5);

        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("overview:2026-03-01:2026-03-31:blog"));
        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("provinces:2026-03-01:2026-03-31:"));
        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("articles:2026-03-01:2026-03-31:10"));
        assertNotNull(cacheManager.getCache(CacheConstant.ADMIN_STATS).get("referers:2026-03-01:2026-03-31:blog:5"));
    }

    /**
     * 验证同一统计缓存域内，不同指标类型、不同站点编码及不同条数上限彼此隔离不串用缓存
     */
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

    /**
     * 验证概览查询返回 null 时不写入缓存，后续相同查询仍会继续回源数据库
     */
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
