package com.xuan.service;

import com.xuan.dto.RankingQueryDTO;
import com.xuan.dto.RefererRankingQueryDTO;
import com.xuan.dto.StatisticsQueryDTO;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.PublicStatisticsVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;

import java.util.List;

/**
 * 统计业务接口，公开统计和后台报表分别检查权限，按当前保留记录计算。
 */
public interface IStatisticsService {

    /**
     * 查询博客公开统计，只统计公开内容和 blog 站点。
     *
     * @return 博客公开统计汇总
     */
    PublicStatisticsVO publicStatistics();

    /**
     * 查询后台统计总览，内容数量按当前数据统计，访问指标按指定的 UTC 时间段统计。
     *
     * @param query 统计日期和报表筛选条件
     * @return 后台内容及访问统计总览
     */
    AdminStatisticsVO overview(StatisticsQueryDTO query);

    /**
     * 查询浏览趋势，按 UTC 日、月或年统计，没有访问的周期补零。
     *
     * @param query 统计日期和报表筛选条件
     * @return 按周期补零的浏览量和访客数
     */
    List<ViewTrendVO> viewTrend(StatisticsQueryDTO query);

    /**
     * 查询新增及累计访客趋势，按首次访问时间统计，没有新增的周期补零，累计值从本次查询的 begin 开始计算。
     *
     * @param query 统计日期和报表筛选条件
     * @return 各周期新增及区间累计访客数
     */
    List<VisitorTrendVO> visitorTrend(StatisticsQueryDTO query);

    /**
     * 按省份统计访客数，使用访客当前省份，同一访客只计算一次。
     *
     * @param query 统计日期和报表筛选条件
     * @return 按省份统计的去重访客数
     */
    List<ProvinceMetricVO> provinces(StatisticsQueryDTO query);

    /**
     * 查询 blog 站点在指定时间段内的文章访问排行，按该时间段的访问量排名，不使用文章累计热度。
     *
     * @param query 统计日期和报表筛选条件
     * @return 博客文章访问排行
     */
    List<ArticleViewMetricVO> articles(RankingQueryDTO query);

    /**
     * 查询指定时间段内的访问来源域名排行。
     *
     * @param query 统计日期和报表筛选条件
     * @return 访问来源排行
     */
    List<RefererMetricVO> referers(RefererRankingQueryDTO query);
}
