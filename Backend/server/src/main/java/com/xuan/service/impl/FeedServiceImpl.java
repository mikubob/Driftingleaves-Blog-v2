package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.EscapeUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.dto.SitemapRow;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.FeedMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IFeedService;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.MarkdownUtils;
import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * RSS 与站点地图服务实现类
 * 根据公开文章生成 RSS，按条数和 UTF-8 字节上限拆分站点地图并生成索引。
 */
@Service
@RequiredArgsConstructor
public class FeedServiceImpl implements IFeedService {

    /**
     * XML 1.0 UTF-8 声明头
     */
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";

    /**
     * 站点地图 urlset 起始标签
     */
    private static final String OPEN = XML + "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">";

    /**
     * 站点地图 urlset 闭合标签
     */
    private static final String CLOSE = "</urlset>";

    /**
     * 订阅源与站点地图数据访问接口
     */
    private final FeedMapper feedMapper;

    /**
     * 文章数据访问接口，用于批量加载近期公开文章正文
     */
    private final ArticleMapper articleMapper;

    /**
     * 站内文件链接工具类，用于在缺失缓存 HTML 时重新渲染文章正文
     */
    private final FileUrlUtils fileUrls;

    /**
     * 站点配置数据访问接口，用于读取公开站点标题与简介
     */
    private final SiteConfigMapper siteConfigMapper;

    /**
     * 公开站点配置属性，提供博客、主页、简历及接口基址
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * JSON 解析器，用于解析站点配置 JSON
     */
    private final JsonMapper jsonMapper;

    /**
     * 系统时钟，用于生成判断文章公开状态的 UTC 时间
     */
    private final Clock clock;

    /**
     * 生成最近二十篇公开文章的 RSS 2.0 订阅 XML
     * 在同一只读事务快照中读取站点信息与文章正文并缓存；站点配置未公开或文章正文缺失时返回 503
     *
     * @return RSS 订阅 XML 字符串
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.RSS, key = "'rss'", unless = "#result == null")
    public String rss() {
        // 1. 校验站点配置处于公开状态，解析频道标题与简介
        String base = publicSiteProperties.base("blog").toString();
        BlogSiteConfig config = siteConfigMapper.selectById(SiteConfigConstant.SITE);
        if (config == null || config.getIsPublic() != SiteConfigConstant.PUBLIC) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.PUBLIC_SITE_CONFIG_UNAVAILABLE);
        }
        JsonNode value = jsonMapper.readTree(config.getConfigValue());

        // 2. 写入 RSS 频道头部元数据，所有文本节点统一执行 XML 字符清洗与转义
        StringBuilder xml = new StringBuilder(XML).append(
                "<rss version=\"2.0\" xmlns:content=\"http://purl.org/rss/1.0/modules/content/\"><channel>");
        xml.append(tag("title", value.path("title").asString()))
                .append(tag("link", base))
                .append(tag("description", value.path("description").asString()));

        // 3. 查询近期公开文章并一次性批量加载正文，按文章 ID 建立索引避免 N+1 查询
        List<BlogArticle> recent = feedMapper.recent(now());
        Map<Long, BlogArticleContent> contents = new HashMap<>();
        if (CollUtil.isNotEmpty(recent)) {
            List<Long> ids = recent.stream().map(BlogArticle::getArticleId).toList();
            for (BlogArticleContent item : articleMapper.contentsByIds(ids)) {
                contents.put(item.getArticleId(), item);
            }
        }

        // 4. 按文章发布顺序逐篇写入 item 节点，并补全正文中的相对资源链接
        for (BlogArticle row : recent) {
            String link = publicSiteProperties.articleUrl(row.getSlug());
            xml.append("<item>")
                    .append(tag("title", row.getTitle()))
                    .append(tag("link", link))
                    .append("<guid isPermaLink=\"true\">").append(escape(link)).append("</guid>");

            String published = DateTimeFormatter.RFC_1123_DATE_TIME.format(row.getPublishTime().atOffset(ZoneOffset.UTC));
            xml.append(tag("pubDate", published))
                    .append(tag("description", row.getSummary()));

            BlogArticleContent content = contents.get(row.getArticleId());
            String html = articleHtml(row, content, link);
            xml.append(tag("content:encoded", html))
                    .append("</item>");
        }
        return xml.append("</channel></rss>").toString();
    }

    /**
     * 生成站点地图（urlset）或站点地图索引（sitemapindex）XML
     * 在同一只读事务中按游标扫描公开资源并按协议上限自动分页；单页或指定页码返回 urlset，多页且未指定页码返回 sitemapindex
     *
     * @param requested 请求的子图页码，未指定时按总页数决定输出 urlset 或 sitemapindex
     * @return 站点地图或地图索引 XML 字符串
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.SITEMAP, key = "'page:' + (#p0 ?: 1)", unless = "#result == null")
    public String sitemap(Integer requested) {
        // 1. 初始化分页收集器，先写入已配置的公开站点入口首页
        int wanted = ObjectUtil.defaultIfNull(requested, 1);
        SitemapPages pages = new SitemapPages(wanted);
        pages.add(publicSiteProperties.base("blog").toString(), null);
        if (!StrUtil.nullToEmpty(publicSiteProperties.getHomeBaseUrl()).isBlank()) {
            pages.add(publicSiteProperties.base("home").toString(), null);
        }
        if (!StrUtil.nullToEmpty(publicSiteProperties.getCvBaseUrl()).isBlank()) {
            pages.add(publicSiteProperties.base("cv").toString(), null);
        }

        // 2. 按资源类型与 ID 游标分批读取公开文章、分类和标签，按条数及字节上限切分站点地图页
        int kind = 0;
        long after = 0;
        LocalDateTime at = now();
        while (true) {
            List<SitemapRow> batch = feedMapper.sitemap(kind, after, at);
            if (CollUtil.isEmpty(batch)) {
                break;
            }
            for (SitemapRow row : batch) {
                String link = publicSiteProperties.base("blog").toString() + switch (row.getKind()) {
                    case 1 -> "/articles/";
                    case 2 -> "/categories/";
                    case 3 -> "/tags/";
                    default -> throw new IllegalStateException("未知地图资源");
                } + row.getSlug();
                pages.add(link, row.getUpdatedAt());
                kind = row.getKind();
                after = row.getResourceId();
            }
        }

        // 3. 校验请求页码是否越界；单页或显式指定页码时直接返回对应 urlset
        if (wanted > pages.page) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.SITEMAP_PAGE_NOT_FOUND);
        }
        if (requested != null || pages.page == 1) {
            return OPEN + pages.body + CLOSE;
        }

        // 4. 多页且未指定页码时生成 sitemapindex，各子图链接指向后端分页站点地图接口
        StringBuilder index = new StringBuilder(XML).append(
                "<sitemapindex xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">");
        for (int page = 1; page <= pages.page; page++) {
            String location = publicSiteProperties.base("api").toString() + "/blog/sitemap.xml?page=" + page;
            index.append("<sitemap>")
                    .append(tag("loc", location))
                    .append("</sitemap>");
        }
        return index.append("</sitemapindex>").toString();
    }

    /**
     * 清洗 XML 1.0 非法控制字符并转义 XML 特殊符号
     *
     * @param value 待转义的原始文本
     * @return 可安全写入 XML 节点或属性的文本
     */
    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder();
        value.codePoints().forEach(c -> clean.appendCodePoint(c == 9 || c == 10 || c == 13 || c >= 32 && c <= 0xD7FF
                || c >= 0xE000 && c <= 0xFFFD || c >= 0x10000 && c <= 0x10FFFF ? c : 0xFFFD));
        return EscapeUtil.escapeXml(clean.toString());
    }

    /**
     * 生成适用于 RSS 阅读器的安全绝对链接正文 HTML
     * 优先按白名单清理已缓存 HTML，缺失时从 Markdown 重新渲染，并将站内接口路径及相对链接统一补全为绝对 URL
     *
     * @param row     公开文章主记录
     * @param content 文章正文与渲染缓存记录
     * @param link    文章完整访问地址
     * @return 链接已绝对化的正文 HTML 片段
     */
    private String articleHtml(BlogArticle row, BlogArticleContent content, String link) {
        if (content == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.BODY_UNAVAILABLE);
        }
        // 1. 优先复用并净化已缓存 HTML，缺失时从 Markdown 重新渲染并解析为 DOM 片段
        String html = StrUtil.isNotBlank(content.getHtmlContent())
                ? MarkdownUtils.sanitize(content.getHtmlContent())
                : fileUrls.render(row.getArticleId(), content.getMarkdownContent(), row.getCoverUrl());
        Document document = Jsoup.parseBodyFragment(html, link);

        // 2. 遍历超链接与图片资源，将站内文件接口与相对路径/锚点补全为绝对 URL
        for (Element element : document.select("a[href], img[src]")) {
            String attribute = element.normalName().equals("a") ? "href" : "src";
            String value = element.attr(attribute);
            if (value.startsWith("/api/v1/blog/articles/")) {
                element.attr(attribute, publicSiteProperties.base("api") + value.substring("/api/v1".length()));
            } else {
                // RSS 阅读器脱离当前文章页上下文，页内锚点与普通相对链接也须基于文章地址补全
                element.attr(attribute, element.absUrl(attribute));
            }
        }
        return document.body().html();
    }

    /**
     * 转义文本并拼装完整的 XML 元素标签
     *
     * @param name  XML 标签名
     * @param value 待转义的节点文本
     * @return 完整的 XML 元素字符串
     */
    private static String tag(String name, String value) {
        return "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    /**
     * 获取当前 UTC 时间，用于筛选已生效的公开文章
     *
     * @return 当前 UTC 时间
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /**
     * 站点地图流式分页收集器
     * 扫描全部公开资源以统计总页数，同时仅在内存中缓存目标页的 XML 正文以控制内存占用
     */
    private static final class SitemapPages {

        /**
         * 本次需要保留正文的页码（从 1 开始）
         */
        private final int wanted;

        /**
         * 目标页对应的 url 条目拼接缓冲区
         */
        private final StringBuilder body = new StringBuilder();

        /**
         * 当前扫描所处的总页数
         */
        private int page = 1;

        /**
         * 当前页已写入的网址条数
         */
        private int count;

        /**
         * 当前页编码为 UTF-8 后的累计字节数（含外层 urlset 标签开销）
         */
        private int bytes = OPEN.getBytes(StandardCharsets.UTF_8).length + CLOSE.length();

        /**
         * 构造站点地图分页收集器
         *
         * @param wanted 需要保留正文的页码
         */
        private SitemapPages(int wanted) {
            this.wanted = wanted;
        }

        /**
         * 追加一条站点地图网址记录
         * 严格遵循 Sitemap 协议：单页最多 50000 条且 UTF-8 编码体积不超过 50 MiB，超限时自动换页
         *
         * @param link    页面绝对链接
         * @param updated 资源最近更新时间，可为 null
         */
        private void add(String link, LocalDateTime updated) {
            // 1. 拼装单条 url XML 元素并计算 UTF-8 字节长度
            String location = tag("loc", link);
            String lastModified = updated == null ? "" : tag("lastmod", updated.atOffset(ZoneOffset.UTC).toString());
            String entry = "<url>" + location + lastModified + "</url>";
            int size = entry.getBytes(StandardCharsets.UTF_8).length;

            // 2. 达到条数上限或字节上限时开启新的一页并重置当前页统计
            if (count == 50000 || bytes + size > 50 * 1024 * 1024) {
                page++;
                count = 0;
                bytes = OPEN.getBytes(StandardCharsets.UTF_8).length + CLOSE.length();
            }

            // 3. 仅将命中目标页的条目追加到缓冲区，其余页仍累计条数与字节以准确统计总页数
            if (page == wanted) {
                body.append(entry);
            }
            count++;
            bytes += size;
        }
    }
}
