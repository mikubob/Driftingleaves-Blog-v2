package com.xuan.service;

/**
 * 订阅源与站点地图服务接口 - 定义 RSS 2.0 订阅源及 XML 站点地图生成相关的业务操作方法
 * 涵盖公开文章聚合输出与分页站点地图生成，直接返回原始 XML 文本且独立于邮件订阅流程
 */
public interface IFeedService {

    /**
     * 生成博客公开文章的 RSS 2.0 订阅源 XML
     * 选取最近二十篇公开文章并对标题、摘要等内容执行安全 XML 转义编码
     *
     * @return 标准 RSS 2.0 格式的 XML 字符串
     */
    String rss();

    /**
     * 生成站点地图或站点地图索引 XML
     * 严格遵守单文件 50000 条记录与 50 MiB 体积上限，未指定页码时自动决定输出完整地图或索引
     *
     * @param page 子站点地图页码，为空时按总页数自动选择完整地图或索引格式
     * @return 站点地图或站点地图索引的 XML 字符串
     */
    String sitemap(Integer page);
}
