package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.vo.ViewTrendVO;
import com.xuan.vo.VisitorTrendVO;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 统计 Mapper MySQL 测试类 - 验证统计 Mapper 在周期聚合与访客去重查询中的核心业务逻辑与边界场景
 * 覆盖隔离 MySQL 下按日、月、年粒度的浏览量与去重访客数统计、站点过滤以及半开区间时间边界校验等场景
 */
class StatisticsMapperMySqlTest {
    /**
     * 验证按日、月、年周期聚合时正确统计各周期去重访客数与新增访客数，并严格遵守左闭右开查询时间边界与站点过滤
     */
    @Test
    void aggregatesDistinctVisitorsWithinEachPeriodAndKeepsQueryBounds() throws Exception {
        // 1. 连接统计测试专用命名管道 MySQL 并重建临时统计表与测试样本数据
        String pipe = System.getProperty("statistics.test.mysql.pipe", "");
        assumeTrue(pipe.matches("dl_statistics_[a-z0-9_]+"), "需要统计测试专用 MySQL");
        String options = "?socketFactory=com.mysql.cj.protocol.NamedPipeSocketFactory&path="
                + URLEncoder.encode("\\\\.\\pipe\\" + pipe, StandardCharsets.UTF_8) + "&sslMode=DISABLED";
        JdbcTemplate bootstrap = new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://localhost/" + options, "root", ""));
        bootstrap.execute("CREATE DATABASE IF NOT EXISTS statistics_ui_test");
        DriverManagerDataSource source = new DriverManagerDataSource("jdbc:mysql://localhost/statistics_ui_test" + options, "root", "");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        assertEquals("statistics_ui_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        jdbc.execute("DROP TABLE IF EXISTS blog_page_view, blog_visitor");
        jdbc.execute("CREATE TABLE blog_page_view (visitor_id BIGINT, view_time DATETIME, site_code VARCHAR(10))");
        jdbc.execute("CREATE TABLE blog_visitor (visitor_id BIGINT, first_visit_time DATETIME)");
        jdbc.execute("INSERT INTO blog_visitor VALUES (1, '2024-01-10'), (2, '2024-02-10')");
        jdbc.execute("INSERT INTO blog_page_view VALUES (1, '2024-01-10', 'blog'), (1, '2024-01-11', 'blog'),"
                + "(1, '2024-02-10', 'blog'), (2, '2024-02-10', 'blog'), (2, '2024-03-01', 'home')");

        // 2. 加载 StatisticsMapper 并设定左闭右开统计时间窗口
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(configuration);
        factory.setDataSource(source);
        factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*Mapper.xml"));
        StatisticsMapper mapper = new SqlSessionTemplate(factory.getObject()).getMapper(StatisticsMapper.class);
        LocalDateTime begin = LocalDateTime.of(2024, 1, 10, 0, 0);
        LocalDateTime end = LocalDateTime.of(2024, 3, 1, 0, 0);

        // 3. 验证总浏览量、站点过滤、按月/按年/按日浏览趋势及年度新增访客统计结果
        assertEquals("4", mapper.pageViewCount(begin, end, null));
        assertEquals("0", mapper.pageViewCount(begin, end, "home"));
        List<ViewTrendVO> monthly = mapper.viewTrend(begin, end, "blog", "month");
        assertEquals(2, monthly.size());
        assertEquals("2", monthly.getFirst().getPageViewCount());
        assertEquals("1", monthly.getFirst().getVisitorCount());
        List<ViewTrendVO> yearly = mapper.viewTrend(begin, end, "blog", "year");
        assertEquals(1, yearly.size());
        assertEquals("4", yearly.getFirst().getPageViewCount());
        assertEquals("2", yearly.getFirst().getVisitorCount());
        List<VisitorTrendVO> visitors = mapper.visitorTrend(begin, end, "blog", "year");
        assertEquals("2", visitors.getFirst().getNewVisitorCount());
        assertEquals(3, mapper.viewTrend(begin, end, "blog", "day").size());
    }
}
