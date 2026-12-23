package com.xuan.service.impl;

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
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 统计报表缓存服务实现类
 * 按统计类型、站点、UTC 日期范围和排行条数缓存结果，为缺失的趋势周期补零。
 */
@Service
@RequiredArgsConstructor
public class StatisticsReportService {

    /**
     * 后台统计报表查询日期区间
     * 统一按 UTC 日期统计，起止日期均为闭区间（均包含在内）。
     *
     * @param begin 统计起始日期（含）
     * @param end 统计结束日期（含）
     */
    public record Range(LocalDate begin, LocalDate end) {
        /**
         * 计算查询区间对应的包含式起始时间点（当日 00:00:00）
         *
         * @return 区间下界时间戳
         */
        LocalDateTime lower() {
            return begin.atStartOfDay();
        }

        /**
         * 计算查询区间对应的排他式结束时间点（次日 00:00:00）
         * 数据库无法表示 10000 年，因此结束日期为 9999-12-31 时不设置上界条件。
         *
         * @return 区间上界时间戳，若已达数据库最大年份则返回 null
         */
        LocalDateTime upper() {
            return end.equals(LocalDate.of(9999, 12, 31)) ? null : end.plusDays(1).atStartOfDay();
        }
    }

    /**
     * 按方法名与起止日期拼接的基础缓存键 SpEL 表达式
     */
    private static final String RANGE_KEY = "#root.methodName + ':' + #range.begin + ':' + #range.end + ':'";

    /**
     * 附加站点编码维度的缓存键 SpEL 表达式
     */
    private static final String SITE_KEY = RANGE_KEY + " + (#siteCode ?: '')";

    /**
     * 附加排行条数维度的文章统计缓存键 SpEL 表达式
     */
    private static final String ARTICLE_KEY = RANGE_KEY + " + #limit";

    /**
     * 附加站点编码与排行条数维度的来源统计缓存键 SpEL 表达式
     */
    private static final String REFERER_KEY = SITE_KEY + " + ':' + #limit";

    /**
     * 访问统计数据访问层
     */
    private final StatisticsMapper statisticsMapper;

    /**
     * 查询后台统计总览
     * 按日期区间与站点编码缓存汇总指标。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码筛选条件，可为 null
     * @param now 用于界定已发布文章的当前 UTC 时间
     * @return 后台统计总览数据
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public AdminStatisticsVO overview(Range range, String siteCode, LocalDateTime now) {
        return statisticsMapper.overview(range.lower(), range.upper(), siteCode, now);
    }

    /**
     * 查询日、月或年粒度的浏览量与访客趋势
     * 根据区间跨度自动选择聚合粒度，并对无访问记录的周期补零返回连续序列。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码筛选条件，可为 null
     * @return 按时间升序排列且已补零的浏览趋势列表
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public List<ViewTrendVO> viewTrend(Range range, String siteCode) {
        // 1. 根据日期跨度确定趋势聚合粒度（日 / 月 / 年）
        LocalDate begin = range.begin();
        LocalDate end = range.end();
        TrendPeriod period = TrendPeriod.forRange(begin, end);

        // 2. 查询数据库聚合结果并按周期起点建立索引
        Map<LocalDate, ViewTrendVO> rows = new HashMap<>();
        statisticsMapper.viewTrend(range.lower(), range.upper(), siteCode, period.value())
                .forEach(row -> rows.put(row.getDate(), row));

        // 3. 遍历完整时间跨度，缺失周期补零并统一填充粒度标识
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
     * 查询日、月或年粒度的新增及累计访客趋势
     * 根据区间跨度自动选择聚合粒度，空缺周期按零新增并顺延区间累计值。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码筛选条件，可为 null
     * @return 按时间升序排列且包含区间累计值的新增访客趋势列表
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public List<VisitorTrendVO> visitorTrend(Range range, String siteCode) {
        // 1. 根据日期跨度确定趋势聚合粒度（日 / 月 / 年）
        LocalDate begin = range.begin();
        LocalDate end = range.end();
        TrendPeriod period = TrendPeriod.forRange(begin, end);

        // 2. 查询数据库聚合结果并按周期起点建立索引
        Map<LocalDate, VisitorTrendVO> rows = new HashMap<>();
        statisticsMapper.visitorTrend(range.lower(), range.upper(), siteCode, period.value())
                .forEach(row -> rows.put(row.getDate(), row));

        // 3. 遍历完整时间跨度，空缺周期按零新增计入并滚动累加区间累计值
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

    /**
     * 统计趋势聚合周期枚举
     * 短区间（不超过 366 天）按日聚合，三年以内按月聚合，更长区间按年聚合。
     */
    private enum TrendPeriod {
        DAY, MONTH, YEAR;

        /**
         * 根据含首尾两天的日期跨度选择合适的聚合周期
         *
         * @param begin 起始日期
         * @param end 结束日期
         * @return 对应的趋势聚合周期
         */
        static TrendPeriod forRange(LocalDate begin, LocalDate end) {
            if (ChronoUnit.DAYS.between(begin, end) <= 366) {
                return DAY;
            }
            return end.plusDays(1).isBefore(begin.plusYears(3)) ? MONTH : YEAR;
        }

        /**
         * 返回传给 SQL 聚合与前端展示的小写周期标识
         *
         * @return 周期标识字符串（day / month / year）
         */
        String value() {
            return name().toLowerCase(Locale.ROOT);
        }

        /**
         * 将指定日期对齐到所在聚合周期的第一天
         *
         * @param date 原始日期
         * @return 对齐后的周期起始日期
         */
        LocalDate start(LocalDate date) {
            return switch (this) {
                case DAY -> date;
                case MONTH -> date.withDayOfMonth(1);
                case YEAR -> date.withDayOfYear(1);
            };
        }

        /**
         * 将日期推进到下一个聚合周期起点
         * 用于循环补齐没有访问记录的空白时间段。
         *
         * @param date 当前周期起始日期
         * @return 下一周期的起始日期
         */
        LocalDate next(LocalDate date) {
            return switch (this) {
                case DAY -> date.plusDays(1);
                case MONTH -> date.plusMonths(1);
                case YEAR -> date.plusYears(1);
            };
        }
    }

    /**
     * 按省份维度统计访客分布
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码筛选条件，可为 null
     * @return 各省份访客统计指标列表
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = SITE_KEY, unless = "#result == null")
    public List<ProvinceMetricVO> provinces(Range range, String siteCode) {
        return statisticsMapper.provinces(range.lower(), range.upper(), siteCode);
    }

    /**
     * 查询指定日期区间内的文章访问排行
     *
     * @param range 统计日期区间
     * @param limit 返回的最大排行条数
     * @return 文章访问量排行列表
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = ARTICLE_KEY, unless = "#result == null")
    public List<ArticleViewMetricVO> articles(Range range, int limit) {
        return statisticsMapper.articles(range.lower(), range.upper(), limit);
    }

    /**
     * 查询指定日期区间内的访问来源域名排行
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码筛选条件，可为 null
     * @param limit 返回的最大排行条数
     * @return 访问来源域名排行列表
     */
    @Cacheable(cacheNames = CacheConstant.ADMIN_STATS, key = REFERER_KEY, unless = "#result == null")
    public List<RefererMetricVO> referers(Range range, String siteCode, int limit) {
        return statisticsMapper.referers(range.lower(), range.upper(), siteCode, limit);
    }
}
