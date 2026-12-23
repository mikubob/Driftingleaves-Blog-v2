package com.xuan.service.impl;

import com.xuan.constant.SiteConfigConstant;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.FeedMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.properties.PublicSiteProperties;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.parser.Parser;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * RSS 订阅源服务测试类 - 验证订阅源服务实现类的核心业务逻辑与边界场景
 * 覆盖 RSS XML 渲染后的正文 XSS 过滤、危险协议剔除以及站内相对链接转绝对链接等场景
 */
class FeedServiceTest {

    /**
     * 验证生成 RSS 内容时能够清洗脚本与事件属性、过滤危险协议链接，并将相对路径补全为完整站点链接
     */
    @Test
    void sanitizesCachedHtmlAndResolvesSafeLinks() {
        // 1. 准备站点配置、文章列表及包含脚本与混合链接的文章 HTML 正文替身
        FeedMapper feed = mock(FeedMapper.class);
        ArticleMapper articles = mock(ArticleMapper.class);
        SiteConfigMapper config = mock(SiteConfigMapper.class);
        PublicSiteProperties sites = new PublicSiteProperties();
        sites.setBlogBaseUrl("https://blog.example.test");
        when(config.selectById(SiteConfigConstant.SITE)).thenReturn(BlogSiteConfig.builder()
                .isPublic(SiteConfigConstant.PUBLIC).configValue("{\"title\":\"测试站点\",\"description\":\"测试简介\"}").build());
        when(feed.recent(any())).thenReturn(List.of(BlogArticle.builder().articleId(1L).slug("demo")
                .title("测试文章").publishTime(LocalDateTime.of(2026, 1, 1, 0, 0)).build()));
        when(articles.contentsByIds(List.of(1L))).thenReturn(List.of(BlogArticleContent.builder()
                .articleId(1L).htmlContent("""
                        <script>bad()</script><a href="javascript:bad()">不可点击</a>
                        <a href="/articles/next" onclick="bad()">下一篇</a>
                        """).build()));
        FeedServiceImpl service = new FeedServiceImpl(feed, articles, null, config, sites,
                JsonMapper.builder().build(), Clock.systemUTC());

        // 2. 生成 RSS 文档并提取 content:encoded 正文片段
        Document rss = Jsoup.parse(service.rss(), "", Parser.xmlParser());
        String html = rss.getElementsByTag("content:encoded").first().text();
        Document body = Jsoup.parseBodyFragment(html);

        // 3. 验证脚本与内联事件已清除，且仅保留补全后的合法绝对链接
        assertTrue(body.select("script, [onclick]").isEmpty());
        assertEquals(List.of("https://blog.example.test/articles/next"), body.select("a[href]").eachAttr("href"));
    }
}
