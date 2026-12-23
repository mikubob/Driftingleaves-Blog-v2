package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.RankingQueryDTO;
import com.xuan.dto.RefererRankingQueryDTO;
import com.xuan.dto.StatisticsQueryDTO;
import com.xuan.result.Result;
import com.xuan.service.IStatisticsService;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 统计报表管理端前端控制器 - 提供后台统计报表管理相关的 REST API 接口
 * 包含统计总览、浏览量趋势、访客增长趋势、访客省份分布、文章访问排行及访问来源域名排行等功能
 */
@Slf4j
@RestController("adminStatisticsController")
@RequestMapping("/admin/statistics")
@RequiredArgsConstructor
@SaCheckPermission("blog:statistics:query")
public class StatisticsController {

    private final IStatisticsService statisticsService;

    /**
     * 查询后台统计总览
     * 此接口用于后台仪表盘汇总展示指定统计周期内的核心访问量、访客数及内容运营指标，需具备统计查询权限
     *
     * @param query 统计日期范围查询参数
     * @return 封装后的后台统计总览数据对象
     */
    @GetMapping("/overview")
    public Result<AdminStatisticsVO> overview(@Valid @ModelAttribute StatisticsQueryDTO query) {
        log.info("查询后台统计总览");
        return Result.ok(statisticsService.overview(query));
    }

    /**
     * 查询浏览量趋势
     * 此接口用于后台折线图按天统计指定时间范围内的页面浏览量变化趋势，需具备统计查询权限
     *
     * @param query 统计日期范围查询参数
     * @return 封装后的每日浏览量趋势指标列表
     */
    @GetMapping("/page-views")
    public Result<List<ViewTrendVO>> views(@Valid @ModelAttribute StatisticsQueryDTO query) {
        log.info("查询浏览量趋势");
        return Result.ok(statisticsService.viewTrend(query));
    }

    /**
     * 查询新增及累计访客趋势
     * 此接口用于后台统计指定时间范围内每日新增访客与累计访客的变化曲线，需具备统计查询权限
     *
     * @param query 统计日期范围查询参数
     * @return 封装后的访客趋势指标列表
     */
    @GetMapping("/visitors")
    public Result<List<VisitorTrendVO>> visitors(@Valid @ModelAttribute StatisticsQueryDTO query) {
        log.info("查询访客趋势");
        return Result.ok(statisticsService.visitorTrend(query));
    }

    /**
     * 查询访客省份分布
     * 此接口用于后台地域分布图表统计指定时间范围内各省份访客数量占比，需具备统计查询权限
     *
     * @param query 统计日期范围查询参数
     * @return 封装后的访客省份分布指标列表
     */
    @GetMapping("/provinces")
    public Result<List<ProvinceMetricVO>> provinces(@Valid @ModelAttribute StatisticsQueryDTO query) {
        log.info("查询访客省份分布");
        return Result.ok(statisticsService.provinces(query));
    }

    /**
     * 查询文章访问排行
     * 此接口用于后台热门内容榜单统计指定时间范围内浏览量靠前的文章排行，需具备统计查询权限
     *
     * @param query 统计日期范围及返回条数排行查询参数
     * @return 封装后的文章访问量排行指标列表
     */
    @GetMapping("/articles")
    public Result<List<ArticleViewMetricVO>> articles(@Valid @ModelAttribute RankingQueryDTO query) {
        log.info("查询文章访问排行");
        return Result.ok(statisticsService.articles(query));
    }

    /**
     * 查询访问来源域名排行
     * 此接口用于后台流量来源分析，按日期、站点范围及条数限制统计外部引荐域名排行，需具备统计查询权限
     *
     * @param query 日期、站点过滤及排行条数查询参数
     * @return 封装后的访问来源域名排行指标列表
     */
    @GetMapping("/referers")
    public Result<List<RefererMetricVO>> referers(@Valid @ModelAttribute RefererRankingQueryDTO query) {
        log.info("查询访问来源排行");
        return Result.ok(statisticsService.referers(query));
    }
}
