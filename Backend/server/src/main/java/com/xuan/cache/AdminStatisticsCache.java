package com.xuan.cache;

import com.xuan.constant.CacheConstant;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 按报表类型、日期区间和筛选条件缓存后台统计。 */
@Component
@RequiredArgsConstructor
public class AdminStatisticsCache {

    /** 后台报表按 UTC 日期统计，起止日期均包含在内。 */
    public record Range(LocalDate begin, LocalDate end) {
        LocalDateTime lower() {
            return begin.atStartOfDay();
        }

        // 数据库无法表示 10000 年，最大日期不设置排他上界。
        LocalDateTime upper() {
            return end.equals(LocalDate.of(9999, 12, 31)) ? null : end.plusDays(1).atStartOfDay();
        }
    }

    private static final String RANGE_KEY = "#root.methodName + ':' + #range.begin + ':' + #range.end + ':'";
    private static final String SITE_KEY = RANGE_KEY + " + (#siteCode ?: '')";
    private static final String ARTICLE_KEY = RANGE_KEY + " + #limit";
    private static final String REFERER_KEY = SITE_KEY + " + ':' + #limit";

    private final StatisticsMapper statisticsMapper;

    /**
     * 查询后台统计总览。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param now 当前 UTC 时间
     * @return 后台内容及访问统计总览
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public AdminStatisticsVO overview(Range range, String siteCode, LocalDateTime now) {
        return statisticsMapper.overview(range.lower(), range.upper(), siteCode, now);
    }

    /**
     * 查询日、月或年浏览量趋势。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @return 按周期补零的浏览量和访客数
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public List<ViewTrendVO> viewTrend(Range range, String siteCode) {
        // 1. 按查询跨度选择统计周期
        LocalDate begin = range.begin();
        LocalDate end = range.end();
        TrendPeriod period = TrendPeriod.forRange(begin, end);
        // 2. 按周期起点索引已有数据
        Map<LocalDate, ViewTrendVO> rows = new HashMap<>();
        statisticsMapper.viewTrend(range.lower(), range.upper(), siteCode, period.value())
                .forEach(row -> rows.put(row.getDate(), row));
        // 3. 按时间顺序补齐零访问周期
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
     * 查询日、月或年新增及累计访客趋势。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @return 各周期新增及区间累计访客数
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public List<VisitorTrendVO> visitorTrend(Range range, String siteCode) {
        // 1. 按查询跨度选择统计周期
        LocalDate begin = range.begin();
        LocalDate end = range.end();
        TrendPeriod period = TrendPeriod.forRange(begin, end);
        // 2. 按周期起点索引新增访客数
        Map<LocalDate, VisitorTrendVO> rows = new HashMap<>();
        statisticsMapper.visitorTrend(range.lower(), range.upper(), siteCode, period.value())
                .forEach(row -> rows.put(row.getDate(), row));
        // 3. 空缺周期按零新增计入区间累计值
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
     * 按省份统计访客分布。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @return 按省份统计的去重访客数
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public List<ProvinceMetricVO> provinces(Range range, String siteCode) {
        return statisticsMapper.provinces(range.lower(), range.upper(), siteCode);
    }

    /**
     * 查询文章访问排行。
     *
     * @param range 统计日期区间
     * @param limit 排行条数上限
     * @return 博客文章访问排行
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = ARTICLE_KEY, unless = "#result == null")
    public List<ArticleViewMetricVO> articles(Range range, int limit) {
        return statisticsMapper.articles(range.lower(), range.upper(), limit);
    }

    /**
     * 查询访问来源域名排行。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param limit 排行条数上限
     * @return 访问来源排行
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = REFERER_KEY, unless = "#result == null")
    public List<RefererMetricVO> referers(Range range, String siteCode, int limit) {
        return statisticsMapper.referers(range.lower(), range.upper(), siteCode, limit);
    }
}
