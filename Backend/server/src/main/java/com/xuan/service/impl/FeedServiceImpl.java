package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.EscapeUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.FeedMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.model.SitemapRow;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IFeedService;
import com.xuan.support.ArticleAttachmentResolver;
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
 * RSS 与站点地图服务实现类，按公开文章的可见范围生成并缓存 XML。
 * 每次生成使用同一只读事务，站点地图同时按条目数和编码后的字节数分页。
 */
@Service
@RequiredArgsConstructor
public class FeedServiceImpl implements IFeedService {

    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
    private static final String OPEN = XML + "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">";
    private static final String CLOSE = "</urlset>";

    private final FeedMapper feedMapper;
    private final ArticleMapper articleMapper;
    private final ArticleAttachmentResolver articleAttachmentResolver;
    private final SiteConfigMapper siteConfigMapper;
    private final PublicSiteProperties publicSiteProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /**
     * 生成最近二十篇公开文章的 RSS 订阅，站点信息未公开或正文缺失时返回 503。
     *
     * @return RSS 订阅 XML
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.RSS, key = "'rss'", unless = "#result == null")
    public String rss() {
        // 1. 检查站点信息是否公开，再读取频道标题和简介。
        String base = publicSiteProperties.base("blog").toString();
        BlogSiteConfig config = siteConfigMapper.selectById(SiteConfigConstant.SITE);
        if (config == null || config.getIsPublic() != SiteConfigConstant.PUBLIC) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.PUBLIC_SITE_CONFIG_UNAVAILABLE);
        }
        JsonNode value = jsonMapper.readTree(config.getConfigValue());

        // 2. 写入频道信息，所有文本统一转义。
        StringBuilder xml = new StringBuilder(XML).append(
                "<rss version=\"2.0\" xmlns:content=\"http://purl.org/rss/1.0/modules/content/\"><channel>");
        xml.append(tag("title", value.path("title").asString()))
                .append(tag("link", base))
                .append(tag("description", value.path("description").asString()));

        // 3. 批量读取正文，按文章 ID 匹配，避免逐篇查询。
        List<BlogArticle> recent = feedMapper.recent(now());
        Map<Long, BlogArticleContent> contents = new HashMap<>();
        if (CollUtil.isNotEmpty(recent)) {
            List<Long> ids = recent.stream().map(BlogArticle::getArticleId).toList();
            for (BlogArticleContent item : articleMapper.contentsByIds(ids)) {
                contents.put(item.getArticleId(), item);
            }
        }

        // 4. 按文章查询顺序写入订阅条目，补全正文中的相对链接。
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
     * 生成站点地图或地图索引。
     *
     * @param requested 子图页码，未指定时按总页数选择输出格式
     * @return 站点地图或地图索引 XML
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.SITEMAP, key = "'page:' + (#p0 ?: 1)", unless = "#result == null")
    public String sitemap(Integer requested) {
        // 1. 初始化分页收集器，先写入已配置的公开站点首页地址。
        int wanted = ObjectUtil.defaultIfNull(requested, 1);
        SitemapPages pages = new SitemapPages(wanted);
        pages.add(publicSiteProperties.base("blog").toString(), null);
        if (!StrUtil.nullToEmpty(publicSiteProperties.getHomeBaseUrl()).isBlank()) {
            pages.add(publicSiteProperties.base("home").toString(), null);
        }
        if (!StrUtil.nullToEmpty(publicSiteProperties.getCvBaseUrl()).isBlank()) {
            pages.add(publicSiteProperties.base("cv").toString(), null);
        }

        // 2. 按游标分批读取公开文章、分类和标签，按条数与字节数上限切分站点地图页。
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

        // 3. 单页或明确指定页码时返回具体 urlset，多页且未指定页码时返回 sitemapindex。
        if (wanted > pages.page) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.SITEMAP_PAGE_NOT_FOUND);
        }
        if (requested != null || pages.page == 1) {
            return OPEN + pages.body + CLOSE;
        }

        // 4. 多页索引中的链接直接指向后端站点地图接口。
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
     * 替换 XML 1.0 不允许的字符，再转义文本与属性中的特殊字符。
     *
     * @param value 待转义的文本
     * @return 可安全写入 XML 的文本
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
     * 按白名单清理缓存的 HTML，缺失时从 Markdown 生成安全正文，再补全站内和相对链接。
     *
     * @param row 公开文章资料
     * @param content 文章正文及已渲染的 HTML
     * @param link 文章绝对地址
     * @return 使用绝对地址的正文 HTML
     */
    private String articleHtml(BlogArticle row, BlogArticleContent content, String link) {
        if (content == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.BODY_UNAVAILABLE);
        }
        // 1. 选择正文来源并解析为文档
        String html = StrUtil.isNotBlank(content.getHtmlContent())
                ? MarkdownUtils.sanitize(content.getHtmlContent())
                : articleAttachmentResolver.inspect(row.getArticleId(), content.getMarkdownContent(), row.getCoverUrl()).html();
        Document document = Jsoup.parseBodyFragment(html, link);
        // 2. 处理订阅阅读器中的资源链接
        for (Element element : document.select("a[href], img[src]")) {
            String attribute = element.normalName().equals("a") ? "href" : "src";
            String value = element.attr(attribute);
            if (value.startsWith("/api/v1/blog/articles/")) {
                element.attr(attribute, publicSiteProperties.base("api") + value.substring("/api/v1".length()));
            } else {
                // RSS 没有当前文章页面作为基址，页内锚点和普通相对链接也要补全。
                element.attr(attribute, element.absUrl(attribute));
            }
        }
        return document.body().html();
    }

    /**
     * 转义文本并生成完整的 XML 元素。
     *
     * @param name XML 元素名
     * @param value 待转义的文本
     * @return 包含转义文本的 XML 元素
     */
    private static String tag(String name, String value) {
        return "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    /**
     * 获取判断文章是否已发布的 UTC 时间。
     *
     * @return 当前 UTC 时间
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /**
     * 每次只保留需要返回的一页正文，扫描全部资源用于决定是否输出索引。
     */
    private static final class SitemapPages {

        private final int wanted;
        private final StringBuilder body = new StringBuilder();
        private int page = 1;
        private int count;
        private int bytes = OPEN.getBytes(StandardCharsets.UTF_8).length + CLOSE.length();

        /** 指定需要保留正文的页码。 */
        private SitemapPages(int wanted) {
            this.wanted = wanted;
        }

        /**
         * 追加一条网址，每页最多 50000 条，编码后不超过 50 MiB。
         */
        private void add(String link, LocalDateTime updated) {
            // 1. 按编码后的字节数计算条目大小
            String location = tag("loc", link);
            String lastModified = updated == null ? "" : tag("lastmod", updated.atOffset(ZoneOffset.UTC).toString());
            String entry = "<url>" + location + lastModified + "</url>";
            int size = entry.getBytes(StandardCharsets.UTF_8).length;
            // 2. 条目数或总大小达到限制时换页
            if (count == 50000 || bytes + size > 50 * 1024 * 1024) {
                page++;
                count = 0;
                bytes = OPEN.getBytes(StandardCharsets.UTF_8).length + CLOSE.length();
            }
            // 3. 只写入目标页，其他页仍累计大小
            if (page == wanted) {
                body.append(entry);
            }
            count++;
            bytes += size;
        }
    }
}
