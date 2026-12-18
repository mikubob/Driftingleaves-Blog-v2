package com.xuan.cache;

import com.xuan.constant.CacheNames;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * 缓存后台统计报表。缓存表达式用 begin 和 end 生成键，用 historical 选择 60 秒实时缓存或 30 分钟历史缓存。
 */
@Component
@RequiredArgsConstructor
public class AdminStatisticsCache {

    private final StatisticsMapper statisticsMapper;

    /**
     * 查询后台统计总览；因包含实时文章与待审计数，统一使用短 TTL 缓存。
     *
     * @param begin 统计起始日期（含）
     * @param end 统计结束日期（含）
     * @param lower UTC 起始时间（含）
     * @param upper UTC 截止时间（不含），无上限时为 null
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param now 当前 UTC 时间
     * @return 后台内容及访问统计总览
     */
    @Cacheable(
            cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
            cacheNames = CacheNames.ADMIN_STATS,
            key = "'overview:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode)",
            unless = "#result == null"
    )
    public AdminStatisticsVO overview(LocalDate begin, LocalDate end, LocalDateTime lower,
            LocalDateTime upper, String siteCode, LocalDateTime now) {
        return statisticsMapper.overview(lower, upper, siteCode, now);
    }

    /**
     * 查询日、月或年浏览量趋势，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param begin 统计起始日期（含）
     * @param end 统计结束日期（含）
     * @param lower UTC 起始时间（含）
     * @param upper UTC 截止时间（不含），无上限时为 null
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 按周期补零的浏览量和访客数
     */
    @Caching(cacheable = {
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS_HISTORY,
                    key = "'viewTrend:v2:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode)",
                    condition = "#historical",
                    unless = "#result == null"
            ),
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS,
                    key = "'viewTrend:v2:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode)",
                    condition = "!#historical",
                    unless = "#result == null"
            )
    })
    public List<ViewTrendVO> viewTrend(LocalDate begin, LocalDate end, LocalDateTime lower,
            LocalDateTime upper, String siteCode, boolean historical) {
        TrendPeriod period = TrendPeriod.forRange(begin, end);
        Map<LocalDate, ViewTrendVO> rows = new HashMap<>();
        statisticsMapper.viewTrend(lower, upper, siteCode, period.value()).forEach(row -> rows.put(row.getDate(), row));
        List<ViewTrendVO> result = new ArrayList<>();
        for (LocalDate day = period.start(begin); !day.isAfter(end); day = period.next(day)) {
            ViewTrendVO row = rows.getOrDefault(day, ViewTrendVO.builder()
                    .date(day)
                    .pageViewCount("0")
                    .visitorCount("0")
                    .build());
            row.setGranularity(period.value());
            result.add(row);
        }
        return result;
    }

    /**
     * 查询日、月或年新增及累计访客趋势，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param begin 统计起始日期（含）
     * @param end 统计结束日期（含）
     * @param lower UTC 起始时间（含）
     * @param upper UTC 截止时间（不含），无上限时为 null
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 各周期新增及区间累计访客数
     */
    @Caching(cacheable = {
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS_HISTORY,
                    key = "'visitorTrend:v2:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode)",
                    condition = "#historical",
                    unless = "#result == null"
            ),
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS,
                    key = "'visitorTrend:v2:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode)",
                    condition = "!#historical",
                    unless = "#result == null"
            )
    })
    public List<VisitorTrendVO> visitorTrend(LocalDate begin, LocalDate end, LocalDateTime lower,
            LocalDateTime upper, String siteCode, boolean historical) {
        TrendPeriod period = TrendPeriod.forRange(begin, end);
        Map<LocalDate, VisitorTrendVO> rows = new HashMap<>();
        statisticsMapper.visitorTrend(lower, upper, siteCode, period.value()).forEach(row -> rows.put(row.getDate(), row));
        List<VisitorTrendVO> result = new ArrayList<>();
        BigInteger cumulative = BigInteger.ZERO;
        for (LocalDate day = period.start(begin); !day.isAfter(end); day = period.next(day)) {
            String count = rows.containsKey(day) ? rows.get(day).getNewVisitorCount() : "0";
            cumulative = cumulative.add(new BigInteger(count));
            result.add(VisitorTrendVO.builder()
                    .date(day)
                    .granularity(period.value())
                    .newVisitorCount(count)
                    .cumulativeNewVisitorCount(cumulative.toString())
                    .build());
        }
        return result;
    }

    /** 选择趋势周期，短区间按日，三年内按月，更长区间按年。 */
    private enum TrendPeriod {
        DAY, MONTH, YEAR;

        /** 根据含首尾两天的查询跨度选择聚合周期。 */
        static TrendPeriod forRange(LocalDate begin, LocalDate end) {
            if (ChronoUnit.DAYS.between(begin, end) <= 366) {
                return DAY;
            }
            return end.plusDays(1).isBefore(begin.plusYears(3)) ? MONTH : YEAR;
        }

        /** 返回统计查询使用的周期标识。 */
        String value() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** 将日期对齐到所在周期的第一天。 */
        LocalDate start(LocalDate date) {
            return switch (this) {
                case DAY -> date;
                case MONTH -> date.withDayOfMonth(1);
                case YEAR -> date.withDayOfYear(1);
            };
        }

        /** 推进到下一个周期，用于补齐没有访问记录的时间段。 */
        LocalDate next(LocalDate date) {
            return switch (this) {
                case DAY -> date.plusDays(1);
                case MONTH -> date.plusMonths(1);
                case YEAR -> date.plusYears(1);
            };
        }
    }

    /**
     * 按省份统计访客分布，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param begin 统计起始日期（含）
     * @param end 统计结束日期（含）
     * @param lower UTC 起始时间（含）
     * @param upper UTC 截止时间（不含），无上限时为 null
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 按省份统计的去重访客数
     */
    @Caching(cacheable = {
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS_HISTORY,
                    key = "'provinces:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode)",
                    condition = "#historical",
                    unless = "#result == null"
            ),
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS,
                    key = "'provinces:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode)",
                    condition = "!#historical",
                    unless = "#result == null"
            )
    })
    public List<ProvinceMetricVO> provinces(LocalDate begin, LocalDate end, LocalDateTime lower,
            LocalDateTime upper, String siteCode, boolean historical) {
        return statisticsMapper.provinces(lower, upper, siteCode);
    }

    /**
     * 查询文章访问排行，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param begin 统计起始日期（含）
     * @param end 统计结束日期（含）
     * @param lower UTC 起始时间（含）
     * @param upper UTC 截止时间（不含），无上限时为 null
     * @param limit 排行条数上限
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 博客文章访问排行
     */
    @Caching(cacheable = {
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS_HISTORY,
                    key = "'articles:' + #begin + ':' + #end + ':' + #limit",
                    condition = "#historical",
                    unless = "#result == null"
            ),
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS,
                    key = "'articles:' + #begin + ':' + #end + ':' + #limit",
                    condition = "!#historical",
                    unless = "#result == null"
            )
    })
    public List<ArticleViewMetricVO> articles(LocalDate begin, LocalDate end, LocalDateTime lower,
            LocalDateTime upper, int limit, boolean historical) {
        return statisticsMapper.articles(lower, upper, limit);
    }

    /**
     * 查询访问来源域名排行，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param begin 统计起始日期（含）
     * @param end 统计结束日期（含）
     * @param lower UTC 起始时间（含）
     * @param upper UTC 截止时间（不含），无上限时为 null
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param limit 排行条数上限
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 访问来源排行
     */
    @Caching(cacheable = {
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS_HISTORY,
                    key = "'referers:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode) + ':' + #limit",
                    condition = "#historical",
                    unless = "#result == null"
            ),
            @Cacheable(
                    cacheManager = CacheNames.SIMPLE_CACHE_MANAGER,
                    cacheNames = CacheNames.ADMIN_STATS,
                    key = "'referers:' + #begin + ':' + #end + ':' + (#siteCode == null ? '' : #siteCode) + ':' + #limit",
                    condition = "!#historical",
                    unless = "#result == null"
            )
    })
    public List<RefererMetricVO> referers(LocalDate begin, LocalDate end, LocalDateTime lower,
            LocalDateTime upper, String siteCode, int limit, boolean historical) {
        return statisticsMapper.referers(lower, upper, siteCode, limit);
    }
}
