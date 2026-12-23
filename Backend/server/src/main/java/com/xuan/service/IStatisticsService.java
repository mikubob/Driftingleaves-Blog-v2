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
 * 数据统计服务接口 - 定义公开站点概览及后台多维访问报表分析相关的业务操作方法
 * 涵盖博客公开汇总、后台总览、浏览与访客趋势、地域分布以及文章与来源排行，均按当前保留记录实时统计
 */
public interface IStatisticsService {

    /**
     * 查询博客前台公开统计汇总
     * 仅统计公开可见内容及 blog 站点的有效访问数据，无需后台管理权限
     *
     * @return 博客公开统计汇总视图
     */
    PublicStatisticsVO publicStatistics();

    /**
     * 查询后台统计总览指标
     * 内容存量按当前实时数据统计，浏览与访客等流量指标按指定的 UTC 时间段汇总
     *
     * @param query 统计时间区间与站点维度筛选条件
     * @return 后台内容及访问指标总览视图
     */
    AdminStatisticsVO overview(StatisticsQueryDTO query);

    /**
     * 查询指定时间区间内的浏览量与访客趋势
     * 按 UTC 日、月或年粒度聚合统计，无访问记录的时间周期自动补零输出
     *
     * @param query 统计时间区间、粒度及站点筛选条件
     * @return 按时间周期补零后的浏览趋势指标列表
     */
    List<ViewTrendVO> viewTrend(StatisticsQueryDTO query);

    /**
     * 查询新增访客与区间累计访客趋势
     * 按访客首次访问时间分周期统计并自动补零，累计值从本次查询起始时间 begin 开始累加
     *
     * @param query 统计时间区间、粒度及站点筛选条件
     * @return 各时间周期新增及区间累计访客趋势列表
     */
    List<VisitorTrendVO> visitorTrend(StatisticsQueryDTO query);

    /**
     * 按省份维度统计去重访客地域分布
     * 采用访客当前归属省份进行聚合，同一访客在统计区间内仅计入一次
     *
     * @param query 统计时间区间与站点筛选条件
     * @return 按省份聚合的去重访客指标列表
     */
    List<ProvinceMetricVO> provinces(StatisticsQueryDTO query);

    /**
     * 查询 blog 站点在指定时间区间内的文章访问排行
     * 严格按所选时间区间内的实际浏览次数排序，不采用文章历史累计热度值
     *
     * @param query 排行时间区间及返回条数限制条件
     * @return 博客文章区间访问排行列表
     */
    List<ArticleViewMetricVO> articles(RankingQueryDTO query);

    /**
     * 查询指定时间区间内的访问来源域名排行
     * 按规范化后的来源域名汇总有效访问次数，供分析外部引流渠道
     *
     * @param query 来源排行时间区间及筛选条件
     * @return 访问来源域名指标排行列表
     */
    List<RefererMetricVO> referers(RefererRankingQueryDTO query);
}
