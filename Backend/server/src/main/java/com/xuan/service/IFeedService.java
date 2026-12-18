package com.xuan.service;

/**
 * RSS 和站点地图业务接口，公开返回 XML，不放进 Result，也不依赖邮件订阅。
 */
public interface IFeedService {

    /**
     * 生成最近二十篇公开文章的 RSS 2.0 订阅，文本安全编码。
     *
     * @return RSS 订阅 XML
     */
    String rss();

    /**
     * 按 50000 条和 50 MiB 上限输出完整地图、索引或指定子图。
     *
     * @param page 子图页码，未指定时按总页数选择输出格式
     * @return 站点地图或地图索引 XML
     */
    String sitemap(Integer page);
}
