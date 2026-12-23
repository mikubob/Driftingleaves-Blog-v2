package com.xuan.mapper;

import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.PublicStatisticsVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 统计报表数据访问接口 - 定义站点访问与内容统计数据的持久化查询方法
 * 提供前台公开统计汇总、管理端统计总览、多粒度浏览与访客趋势、地域分布、文章及来源排行和区间浏览量统计操作
 */
@Mapper
public interface StatisticsMapper {

    /**
     * 查询博客端公开统计汇总。
     *
     * @param today 当日 UTC 起始时间
     * @param tomorrow 次日 UTC 起始时间
     * @param now 当前 UTC 时间
     * @return 公开统计数据
     */
    PublicStatisticsVO publicStatistics(@Param("today") LocalDateTime today,
            @Param("tomorrow") LocalDateTime tomorrow,
            @Param("now") LocalDateTime now);

    /**
     * 查询管理端统计总览，时间范围仅作用于访问指标。
     *
     * @param begin UTC 起始时间（含）
     * @param end UTC 截止时间（不含），无上限时为 null
     * @param site 站点编码，可为空
     * @param now 当前 UTC 时间
     * @return 管理端统计总览
     */
    AdminStatisticsVO overview(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site,
            @Param("now") LocalDateTime now);

    /**
     * 按日、月或年统计浏览量，缺失周期由业务层补零。
     *
     * @param begin UTC 起始时间（含）
     * @param end UTC 截止时间（不含），无上限时为 null
     * @param site 站点编码，可为空
     * @param period 由服务端选择的统计粒度：day、month、year
     * @return 各周期浏览量列表
     */
    List<ViewTrendVO> viewTrend(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site,
            @Param("period") String period);

    /**
     * 按首次访问时间统计各周期新增访客趋势。
     *
     * @param begin UTC 起始时间（含）
     * @param end UTC 截止时间（不含），无上限时为 null
     * @param site 站点编码，可为空
     * @param period 由服务端选择的统计粒度：day、month、year
     * @return 访客趋势列表
     */
    List<VisitorTrendVO> visitorTrend(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site,
            @Param("period") String period);

    /**
     * 按访客当前省份统计去重后的访客分布。
     *
     * @param begin UTC 起始时间（含）
     * @param end UTC 截止时间（不含），无上限时为 null
     * @param site 站点编码，可为空
     * @return 省份分布列表
     */
    List<ProvinceMetricVO> provinces(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site);

    /**
     * 统计指定时间段内的文章访问排行（仅统计 blog 站点且排除回收站文章）。
     *
     * @param begin UTC 起始时间（含）
     * @param end UTC 截止时间（不含），无上限时为 null
     * @param limit 返回条数上限
     * @return 文章访问排行列表
     */
    List<ArticleViewMetricVO> articles(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("limit") int limit);

    /**
     * 按来源域名统计指定时间段内的访问排行。
     *
     * @param begin UTC 起始时间（含）
     * @param end UTC 截止时间（不含），无上限时为 null
     * @param site 站点编码，可为空
     * @param limit 返回条数上限
     * @return 来源访问排行列表
     */
    List<RefererMetricVO> referers(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site,
            @Param("limit") int limit);

    /**
     * 统计 UTC 时间范围内的浏览量，包含起点、不包含终点。
     *
     * @param begin UTC 起始时间，含该时刻
     * @param end UTC 结束时间，不含该时刻，为空时不限上界
     * @param site 站点编码，为空时统计所有站点
     * @return 十进制字符串形式的浏览量
     */
    String pageViewCount(@Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("site") String site);
}
