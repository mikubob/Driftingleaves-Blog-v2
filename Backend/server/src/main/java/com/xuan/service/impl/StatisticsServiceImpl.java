package com.xuan.service.impl;

import com.xuan.cache.AdminStatisticsCache;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.TrafficMessages;
import com.xuan.dto.StatisticsQueryDTO;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.ratelimit.AuthRateLimiter;
import com.xuan.security.AdminGuard;
import com.xuan.service.IStatisticsService;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.PublicStatisticsVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 统计报表服务实现类，提供公开统计和后台访问报表。
 * 后台查询先检查权限、日期范围和请求频率，再读取缓存或查询数据库。
 */
@Service
@RequiredArgsConstructor
public class StatisticsServiceImpl implements IStatisticsService {
    private final StatisticsMapper statisticsMapper;
    private final AdminStatisticsCache adminStatisticsCache;
    private final AdminGuard adminGuard;
    private final Clock clock;
    private final AuthRateLimiter authRateLimiter;
    private final ObjectProvider<HttpServletRequest> requests;

    /**
     * 查询博客公开统计。
     *
     * @return 博客公开统计汇总
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.STATISTICS, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public PublicStatisticsVO publicStatistics() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDateTime lower = today.atStartOfDay();
        LocalDateTime upper = today.plusDays(1).atStartOfDay();
        return statisticsMapper.publicStatistics(lower, upper, now());
    }

    /**
     * 查询后台统计总览。
     *
     * @param query 统计日期和报表筛选条件
     * @return 后台内容及访问统计总览
     */
    @Override
    public AdminStatisticsVO overview(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return adminStatisticsCache.overview(range.begin(), range.end(), range.lower(), range.upper(),
                query.getSiteCode(), now());
    }

    /**
     * 查询日、月或年浏览量趋势。
     *
     * @param query 统计日期和报表筛选条件
     * @return 按周期补零的浏览量和访客数
     */
    @Override
    public List<ViewTrendVO> viewTrend(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return adminStatisticsCache.viewTrend(range.begin(), range.end(), range.lower(), range.upper(),
                query.getSiteCode(), isHistorical(range));
    }

    /**
     * 查询日、月或年新增及累计访客数。
     *
     * @param query 统计日期和报表筛选条件
     * @return 各周期新增及区间累计访客数
     */
    @Override
    public List<VisitorTrendVO> visitorTrend(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return adminStatisticsCache.visitorTrend(range.begin(), range.end(), range.lower(), range.upper(),
                query.getSiteCode(), isHistorical(range));
    }

    /**
     * 按省份统计访客数。
     *
     * @param query 统计日期和报表筛选条件
     * @return 按省份统计的去重访客数
     */
    @Override
    public List<ProvinceMetricVO> provinces(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return adminStatisticsCache.provinces(range.begin(), range.end(), range.lower(), range.upper(),
                query.getSiteCode(), isHistorical(range));
    }

    /**
     * 查询指定日期内的文章访问排行。
     *
     * @param query 统计日期和报表筛选条件
     * @return 博客文章访问排行
     */
    @Override
    public List<ArticleViewMetricVO> articles(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return adminStatisticsCache.articles(range.begin(), range.end(), range.lower(), range.upper(),
                query.getLimit(), isHistorical(range));
    }

    /**
     * 查询指定日期内的访问来源域名排行。
     *
     * @param query 统计日期和报表筛选条件
     * @return 访问来源排行
     */
    @Override
    public List<RefererMetricVO> referers(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return adminStatisticsCache.referers(range.begin(), range.end(), range.lower(), range.upper(),
                query.getSiteCode(), query.getLimit(), isHistorical(range));
    }

    /**
     * 判断统计结束日期是否早于今日 UTC，用于区分历史长缓存与实时短缓存。
     */
    private boolean isHistorical(Range range) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        return range.end().isBefore(today);
    }

    /**
     * 检查后台报表频率，只统计 HTTP 请求，直接业务调用不读取请求信息。
     */
    private void limitReport(long actorId) {
        if (RequestContextHolder.getRequestAttributes() == null) {
            return;
        }
        authRateLimiter.report(requests.getObject(), actorId);
    }

    /** 先确认全站权限和日期范围，再对有效的报表请求限流。 */
    private Range reportRange(StatisticsQueryDTO query) {
        long actorId = adminGuard.requireAll("blog:statistics:query");
        Range range = range(query);
        limitReport(actorId);
        return range;
    }

    /**
     * 检查统计日期范围，起止日期必须一起传，最多 10 年；结束于 9999 年最后一天时不向数据库传入 10000 年。
     */
    private Range range(StatisticsQueryDTO query) {
        try {
            // 1. 起止日期必须成对提供，省略时只统计 UTC 当天。
            if ((query.getBegin() == null) != (query.getEnd() == null)) {
                throw new IllegalArgumentException();
            }
            LocalDate begin = query.getBegin() == null
                    ? LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
                    : date(query.getBegin());
            LocalDate end = query.getEnd() == null ? begin : date(query.getEnd());
            if (end.isBefore(begin) || !end.isBefore(begin.plusYears(10))) {
                throw new IllegalArgumentException();
            }

            // 2. 明细查询不包含结束时刻，最后一天取次日零点，最大日期不设上界。
            LocalDateTime upper = end.equals(LocalDate.of(9999, 12, 31)) ? null : end.plusDays(1).atStartOfDay();
            return new Range(begin, end, begin.atStartOfDay(), upper);
        } catch (IllegalArgumentException | DateTimeException error) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    TrafficMessages.INVALID_STATISTICS_DATE_RANGE);
        }
    }

    /**
     * 解析统计日期，不接受带时间的值、无效闰日或超出数据库范围的年份。
     */
    private LocalDate date(String value) {
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            throw new IllegalArgumentException();
        }
        LocalDate date = LocalDate.parse(value);
        if (date.getYear() < 1000 || date.getYear() > 9999) {
            throw new IllegalArgumentException();
        }
        return date;
    }

    /**
     * 获取公开文章查询使用的 UTC 截止时间。
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /**
     * 保存报表起止日期和明细查询的时间范围，日期包含首尾两天。
     */
    private record Range(LocalDate begin, LocalDate end, LocalDateTime lower, LocalDateTime upper) { }
}
