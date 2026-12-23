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

/**
 * 统计服务实现类
 * 提供公开站点统计，后台报表查询前核对全站权限和 UTC 日期范围。
 */
@Service
@RequiredArgsConstructor
public class StatisticsServiceImpl implements IStatisticsService {

    /**
     * 访问统计数据访问层
     */
    private final StatisticsMapper statisticsMapper;

    /**
     * 后台统计报表缓存与聚合服务
     */
    private final StatisticsReportService statisticsReportService;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 系统时钟（统一按 UTC 计算统计时间窗口）
     */
    private final Clock clock;

    /**
     * 后台报表查询频率限制组件
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 当前 HTTP 请求对象提供器（仅在 Web 请求上下文中读取请求信息）
     */
    private final ObjectProvider<HttpServletRequest> requests;

    /**
     * 查询博客公开统计信息
     * 按 UTC 当日边界计算今日访问量，并缓存全站公开统计快照。
     *
     * @return 公开统计视图数据
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.STATISTICS, key = "'stats'", unless = "#result == null")
    public PublicStatisticsVO publicStatistics() {
        // 1. 计算 UTC 当日零点与次日零点的时间窗口
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDateTime lower = today.atStartOfDay();
        LocalDateTime upper = today.plusDays(1).atStartOfDay();

        // 2. 查询公开统计汇总数据
        return statisticsMapper.publicStatistics(lower, upper, now());
    }

    /**
     * 查询后台统计总览
     * 先完成全站权限校验、日期区间解析与限流检查，再委派缓存报表服务执行查询。
     *
     * @param query 统计日期与站点筛选条件
     * @return 后台统计总览数据
     */
    @Override
    public AdminStatisticsVO overview(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.overview(range, query.getSiteCode(), now());
    }

    /**
     * 查询日、月或年粒度的浏览量趋势
     *
     * @param query 统计日期与站点筛选条件
     * @return 浏览量与访客趋势列表
     */
    @Override
    public List<ViewTrendVO> viewTrend(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.viewTrend(range, query.getSiteCode());
    }

    /**
     * 查询日、月或年粒度的新增及累计访客趋势
     *
     * @param query 统计日期与站点筛选条件
     * @return 新增及累计访客趋势列表
     */
    @Override
    public List<VisitorTrendVO> visitorTrend(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.visitorTrend(range, query.getSiteCode());
    }

    /**
     * 按省份维度统计访客分布
     *
     * @param query 统计日期与站点筛选条件
     * @return 各省份访客指标列表
     */
    @Override
    public List<ProvinceMetricVO> provinces(StatisticsQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.provinces(range, query.getSiteCode());
    }

    /**
     * 查询指定日期区间内的文章访问排行
     *
     * @param query 统计日期区间与排行条数限制
     * @return 文章访问量排行列表
     */
    @Override
    public List<ArticleViewMetricVO> articles(RankingQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.articles(range, query.getLimit());
    }

    /**
     * 查询指定日期区间内的访问来源域名排行
     *
     * @param query 统计日期区间、站点编码与排行条数限制
     * @return 访问来源域名排行列表
     */
    @Override
    public List<RefererMetricVO> referers(RefererRankingQueryDTO query) {
        Range range = reportRange(query);

        return statisticsReportService.referers(range, query.getSiteCode(), query.getLimit());
    }

    /**
     * 执行后台报表查询频率限制
     * 仅针对存在 HTTP 请求上下文的接口调用生效，内部直接业务调用不触发请求限流。
     *
     * @param actorId 当前已鉴权的管理员用户 ID
     */
    private void limitReport(long actorId) {
        if (RequestContextHolder.getRequestAttributes() == null) {
            return;
        }
        rateLimits.report(requests.getObject(), actorId);
    }

    /**
     * 统一执行后台报表前置校验流程
     * 先核验全站统计查询权限与合法日期区间，再对有效请求施加频率限制。
     *
     * @param query 包含起止日期的报表查询条件
     * @return 校验通过的 UTC 统计日期区间
     */
    private Range reportRange(StatisticsRangeQueryDTO query) {
        // 1. 校验全站统计查询权限
        long actorId = adminGuard.requireAll("blog:statistics:query");

        // 2. 解析并校验查询日期范围
        Range range = range(query);

        // 3. 对通过前置校验的报表请求执行频率限制
        limitReport(actorId);
        return range;
    }

    /**
     * 解析并校验统计日期区间
     * 起止日期必须成对传入（未传时默认统计 UTC 当天），跨度严格小于 10 年；
     * 结束日期为 9999 年最后一天时由 Range 保证不向数据库传入 10000 年。
     *
     * @param query 包含起止日期字符串的查询条件
     * @return 合法的统计日期区间对象
     */
    private Range range(StatisticsRangeQueryDTO query) {
        try {
            // 1. 校验起止日期必须成对出现
            if ((query.getBegin() == null) != (query.getEnd() == null)) {
                throw new IllegalArgumentException();
            }

            // 2. 未传日期时默认统计 UTC 当天，传入时逐一解析合法日期
            LocalDate begin = query.getBegin() == null
                    ? LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
                    : date(query.getBegin());
            LocalDate end = query.getEnd() == null ? begin : date(query.getEnd());

            // 3. 校验结束日期不早于开始日期且跨度不超过 10 年上限
            if (end.isBefore(begin) || !end.isBefore(begin.plusYears(10))) {
                throw new IllegalArgumentException();
            }

            return new Range(begin, end);
        } catch (IllegalArgumentException | DateTimeException error) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_STATISTICS_DATE_RANGE);
        }
    }

    /**
     * 解析单个统计日期字符串
     * 严格要求 yyyy-MM-dd 格式，拒绝带时间部分的值、无效闰日或超出数据库支持范围（1000-9999）的年份。
     *
     * @param value 待解析的日期字符串
     * @return 解析后的日期对象
     */
    private LocalDate date(String value) {
        // 1. 校验严格日期格式
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            throw new IllegalArgumentException();
        }

        // 2. 解析公历日期并限制合法年份区间
        LocalDate date = LocalDate.parse(value);
        if (date.getYear() < 1000 || date.getYear() > 9999) {
            throw new IllegalArgumentException();
        }
        return date;
    }

    /**
     * 获取当前 UTC 时间戳
     * 用于界定公开已发布文章的截止时间。
     *
     * @return 当前 UTC 本地日期时间
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
