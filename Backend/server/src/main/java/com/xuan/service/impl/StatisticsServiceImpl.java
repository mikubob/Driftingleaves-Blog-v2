package com.xuan.service.impl;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.RankingQueryDTO;
import com.xuan.dto.RefererRankingQueryDTO;
import com.xuan.dto.StatisticsQueryDTO;
import com.xuan.dto.StatisticsRangeQueryDTO;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.service.IStatisticsService;
import com.xuan.service.impl.StatisticsReportService.Range;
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

/** 统计报表服务实现类，提供公开统计和后台访问报表。 */
@Service
@RequiredArgsConstructor
public class StatisticsServiceImpl implements IStatisticsService {
    private final StatisticsMapper statisticsMapper;
    private final StatisticsReportService statisticsReportService;
    private final AdminGuard adminGuard;
    private final Clock clock;
    private final RateLimitConfiguration rateLimits;
    private final ObjectProvider<HttpServletRequest> requests;

    /** 查询博客公开统计。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.STATISTICS, key = "'stats'", unless = "#result == null")
    public PublicStatisticsVO publicStatistics() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDateTime lower = today.atStartOfDay();
        LocalDateTime upper = today.plusDays(1).atStartOfDay();
        return statisticsMapper.publicStatistics(lower, upper, now());
    }

    /** 查询后台统计总览。 */
    @Override
    public AdminStatisticsVO overview(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.overview(range, query.getSiteCode(), now());
    }

    /** 查询日、月或年浏览量趋势。 */
    @Override
    public List<ViewTrendVO> viewTrend(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.viewTrend(range, query.getSiteCode());
    }

    /** 查询日、月或年新增及累计访客数。 */
    @Override
    public List<VisitorTrendVO> visitorTrend(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.visitorTrend(range, query.getSiteCode());
    }

    /** 按省份统计访客数。 */
    @Override
    public List<ProvinceMetricVO> provinces(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.provinces(range, query.getSiteCode());
    }

    /** 查询指定日期内的文章访问排行。 */
    @Override
    public List<ArticleViewMetricVO> articles(RankingQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.articles(range, query.getLimit());
    }

    /** 查询指定日期内的访问来源域名排行。 */
    @Override
    public List<RefererMetricVO> referers(RefererRankingQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.referers(range, query.getSiteCode(), query.getLimit());
    }

    /** 检查后台报表频率，只统计 HTTP 请求，直接业务调用不读取请求信息。 */
    private void limitReport(long actorId) {
        if (RequestContextHolder.getRequestAttributes() == null) {
            return;
        }
        rateLimits.report(requests.getObject(), actorId);
    }

    /** 先确认全站权限和日期范围，再对有效的报表请求限流。 */
    private Range reportRange(StatisticsRangeQueryDTO query) {
        long actorId = adminGuard.requireAll("blog:statistics:query");
        Range range = range(query);
        limitReport(actorId);
        return range;
    }

    /** 检查统计日期范围，起止日期必须一起传，最多 10 年；结束于 9999 年最后一天时不向数据库传入 10000 年。 */
    private Range range(StatisticsRangeQueryDTO query) {
        try {
            // 起止日期成对提供，默认统计 UTC 当天。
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

            return new Range(begin, end);
        } catch (IllegalArgumentException | DateTimeException error) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_STATISTICS_DATE_RANGE);
        }
    }

    /** 解析统计日期，不接受带时间的值、无效闰日或超出数据库范围的年份。 */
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

    /** 获取公开文章查询使用的 UTC 截止时间。 */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
