package com.xuan.controller.blog;

import com.xuan.service.IFeedService;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订阅源与站点地图前端控制器 - 提供博客端 RSS 订阅与 Sitemap 索引相关的 REST API 接口
 * 面向博客前台读者订阅器与搜索引擎爬虫，提供标准 RSS 2.0 订阅文档与分片 XML 站点地图输出
 */
@Slf4j
@RestController
@RequestMapping("/blog")
@RequiredArgsConstructor
public class FeedController {

    private final IFeedService feedService;

    /**
     * 获取 RSS 2.0 订阅内容
     * 此接口用于向 RSS 阅读器输出博客最新公开文章的标准 RSS 2.0 XML 文档
     *
     * @return 符合 RSS 2.0 规范的 XML 字符串（UTF-8 编码）
     */
    @GetMapping(value = "/rss.xml", produces = "application/rss+xml;charset=UTF-8")
    public String rss() {
        log.info("获取 RSS 订阅内容");
        return feedService.rss();
    }

    /**
     * 获取站点地图内容
     * 此接口用于向搜索引擎提供博客站点地图索引或指定分片的 XML 页面清单
     *
     * @param page 子站点地图页码，从 1 开始；为空时返回主站点地图或索引内容
     * @return 符合 Sitemap 协议的 XML 字符串（UTF-8 编码）
     */
    @GetMapping(value = "/sitemap.xml", produces = "application/xml;charset=UTF-8")
    public String sitemap(@RequestParam(required = false) @Min(1) Integer page) {
        log.info("获取站点地图: page={}", page);
        return feedService.sitemap(page);
    }
}
