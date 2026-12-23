package com.xuan.controller.blog;

import com.xuan.result.Result;
import com.xuan.service.IStatisticsService;
import com.xuan.vo.PublicStatisticsVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公开统计前端控制器 - 提供博客端公开运行统计数据查询相关的 REST API 接口
 * 面向博客前台，提供文章数、分类标签数、访问量等站点公开概览统计指标查询能力
 */
@Slf4j
@RestController("blogStatisticsController")
@RequestMapping("/blog/statistics")
@RequiredArgsConstructor
public class StatisticsController {

    private final IStatisticsService statisticsService;

    /**
     * 查询博客公开统计数据
     * 此接口用于博客前台获取对外展示的站点内容数量、累计访问量等汇总统计数据
     *
     * @return 统一响应结果，包含博客公开统计数据视图 {@link PublicStatisticsVO}
     */
    @GetMapping
    public Result<PublicStatisticsVO> statistics() {
        log.info("博客端查询公开统计数据");
        return Result.ok(statisticsService.publicStatistics());
    }
}
