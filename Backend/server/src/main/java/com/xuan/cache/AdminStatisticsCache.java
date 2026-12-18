package com.xuan.cache;

import com.xuan.constant.CacheNames;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.core.ResolvableType;
import org.springframework.stereotype.Component;

import java.lang.reflect.Type;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 缓存后台统计报表。使用 begin 和 end 拼接缓存键，按 historical 路由至 60 秒实时缓存或 30 分钟历史缓存。
 */
@Component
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

    private static final Type VIEW_TREND_LIST = ResolvableType.forClassWithGenerics(List.class, ViewTrendVO.class).getType();
    private static final Type VISITOR_TREND_LIST = ResolvableType.forClassWithGenerics(List.class, VisitorTrendVO.class).getType();
    private static final Type PROVINCE_LIST = ResolvableType.forClassWithGenerics(List.class, ProvinceMetricVO.class).getType();
    private static final Type ARTICLE_LIST = ResolvableType.forClassWithGenerics(List.class, ArticleViewMetricVO.class).getType();
    private static final Type REFERER_LIST = ResolvableType.forClassWithGenerics(List.class, RefererMetricVO.class).getType();

    private final StatisticsMapper statisticsMapper;
    private final CacheManager cacheManager;

    public AdminStatisticsCache(StatisticsMapper statisticsMapper,
            @Qualifier(CacheNames.SIMPLE_CACHE_MANAGER) CacheManager cacheManager) {
        this.statisticsMapper = statisticsMapper;
        this.cacheManager = cacheManager;
    }

    /**
     * 查询后台统计总览；因包含实时文章与待审计数，统一使用短 TTL 缓存。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param now 当前 UTC 时间
     * @return 后台内容及访问统计总览
     */
    public AdminStatisticsVO overview(Range range, String siteCode, LocalDateTime now) {
        String key = "overview:" + range.begin() + ":" + range.end() + ":" + siteKey(siteCode);
        return getOrLoad(CacheNames.ADMIN_STATS, key, AdminStatisticsVO.class,
                () -> statisticsMapper.overview(range.lower(), range.upper(), siteCode, now));
    }

    /**
     * 查询日、月或年浏览量趋势，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 按周期补零的浏览量和访客数
     */
    public List<ViewTrendVO> viewTrend(Range range, String siteCode, boolean historical) {
        String key = "viewTrend:v2:" + range.begin() + ":" + range.end() + ":" + siteKey(siteCode);
        return getOrLoad(cacheName(historical), key, VIEW_TREND_LIST, () -> {
            LocalDate begin = range.begin();
            LocalDate end = range.end();
            TrendPeriod period = TrendPeriod.forRange(begin, end);
            Map<LocalDate, ViewTrendVO> rows = new HashMap<>();
            statisticsMapper.viewTrend(range.lower(), range.upper(), siteCode, period.value())
                    .forEach(row -> rows.put(row.getDate(), row));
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
        });
    }

    /**
     * 查询日、月或年新增及累计访客趋势，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 各周期新增及区间累计访客数
     */
    public List<VisitorTrendVO> visitorTrend(Range range, String siteCode, boolean historical) {
        String key = "visitorTrend:v2:" + range.begin() + ":" + range.end() + ":" + siteKey(siteCode);
        return getOrLoad(cacheName(historical), key, VISITOR_TREND_LIST, () -> {
            LocalDate begin = range.begin();
            LocalDate end = range.end();
            TrendPeriod period = TrendPeriod.forRange(begin, end);
            Map<LocalDate, VisitorTrendVO> rows = new HashMap<>();
            statisticsMapper.visitorTrend(range.lower(), range.upper(), siteCode, period.value())
                    .forEach(row -> rows.put(row.getDate(), row));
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
        });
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
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 按省份统计的去重访客数
     */
    public List<ProvinceMetricVO> provinces(Range range, String siteCode, boolean historical) {
        String key = "provinces:" + range.begin() + ":" + range.end() + ":" + siteKey(siteCode);
        return getOrLoad(cacheName(historical), key, PROVINCE_LIST,
                () -> statisticsMapper.provinces(range.lower(), range.upper(), siteCode));
    }

    /**
     * 查询文章访问排行，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param range 统计日期区间
     * @param limit 排行条数上限
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 博客文章访问排行
     */
    public List<ArticleViewMetricVO> articles(Range range, int limit, boolean historical) {
        String key = "articles:" + range.begin() + ":" + range.end() + ":" + limit;
        return getOrLoad(cacheName(historical), key, ARTICLE_LIST,
                () -> statisticsMapper.articles(range.lower(), range.upper(), limit));
    }

    /**
     * 查询访问来源域名排行，历史区间使用长缓存，包含今日的区间使用短缓存。
     *
     * @param range 统计日期区间
     * @param siteCode 站点编码，未指定时统计全部站点
     * @param limit 排行条数上限
     * @param historical 统计区间是否全部早于 UTC 今天
     * @return 访问来源排行
     */
    public List<RefererMetricVO> referers(Range range, String siteCode, int limit, boolean historical) {
        String key = "referers:" + range.begin() + ":" + range.end() + ":" + siteKey(siteCode) + ":" + limit;
        return getOrLoad(cacheName(historical), key, REFERER_LIST,
                () -> statisticsMapper.referers(range.lower(), range.upper(), siteCode, limit));
    }

    /** 历史区间路由至长缓存，包含今日的区间路由至短缓存。 */
    private String cacheName(boolean historical) {
        return historical ? CacheNames.ADMIN_STATS_HISTORY : CacheNames.ADMIN_STATS;
    }

    /** 站点编码缺省时统一视为空串，避免在缓存键中拼出 null。 */
    private String siteKey(String siteCode) {
        return siteCode == null ? "" : siteCode;
    }

    /**
     * 优先读取缓存，未命中时回源查询并将非空结果写入缓存。
     * 读取前打开 PublicCacheContext 提供目标泛型类型，供 PublicCacheSerializer 按准确类型反序列化。
     */
    @SuppressWarnings("unchecked")
    private <T> T getOrLoad(String cacheName, String key, Type valueType, Supplier<T> loader) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache == null) {
            return loader.get();
        }
        Cache.ValueWrapper cached = read(cache, key, valueType);
        if (cached != null && cached.get() != null) {
            return (T) cached.get();
        }
        T value = loader.get();
        if (value != null) {
            cache.put(key, value);
        }
        return value;
    }

    /** 在 PublicCacheContext 中执行缓存读取，确保异常时也会清理线程上下文。 */
    private Cache.ValueWrapper read(Cache cache, String key, Type valueType) {
        PublicCacheContext.open(valueType, Set.of());
        try {
            return cache.get(key);
        } finally {
            PublicCacheContext.close();
        }
    }
}
