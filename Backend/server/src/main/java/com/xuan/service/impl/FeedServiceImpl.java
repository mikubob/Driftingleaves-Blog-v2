package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.EscapeUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.xuan.constant.ArticleMessages;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.constant.SiteMessages;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.FeedMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.model.SitemapRow;
import com.xuan.policy.ArticleAttachmentPolicy;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IFeedService;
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
 * PUBLIC变更即时反映在Feed与地图，不维护另一个缓存或计数。
 */
@Service
@RequiredArgsConstructor
public class FeedServiceImpl implements IFeedService {

    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
    private static final String OPEN = XML + "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">";
    private static final String CLOSE = "</urlset>";
    private final FeedMapper feedMapper;
    private final ArticleMapper articleMapper;
    private final ArticleAttachmentPolicy articleAttachmentPolicy;
    private final SiteConfigMapper siteConfigMapper;
    private final PublicSiteProperties publicSiteProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /**
     * 生成最近二十篇公开文章的RSS订阅。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.RSS, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public String rss() {
        String base = publicSiteProperties.base("blog").toString();
        BlogSiteConfig config = siteConfigMapper.selectById(SiteConfigKeys.SITE);
        if (config == null || config.getIsPublic() != SiteConfigKeys.PUBLIC) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, SiteMessages.PUBLIC_SITE_CONFIG_UNAVAILABLE);
        }
        JsonNode value = jsonMapper.readTree(config.getConfigValue());
        StringBuilder xml = new StringBuilder(XML).append(
                "<rss version=\"2.0\" xmlns:content=\"http://purl.org/rss/1.0/modules/content/\"><channel>");
        xml.append(tag("title", value.path("title").asString())).append(tag("link", base))
                .append(tag("description", value.path("description").asString()));
        List<BlogArticle> recent = feedMapper.recent(now());
        Map<Long, BlogArticleContent> contents = new HashMap<>();
        if (CollUtil.isNotEmpty(recent)) {
            List<Long> ids = recent.stream().map(BlogArticle::getArticleId).toList();
            for (BlogArticleContent item : articleMapper.contentsByIds(ids)) {
                contents.put(item.getArticleId(), item);
            }
        }
        for (BlogArticle row : recent) {
            String link = publicSiteProperties.articleUrl(row.getSlug());
            xml.append("<item>").append(tag("title", row.getTitle())).append(tag("link", link))
                    .append("<guid isPermaLink=\"true\">").append(escape(link)).append("</guid>")
                    .append(tag("pubDate",
                            DateTimeFormatter.RFC_1123_DATE_TIME.format(row.getPublishTime().atOffset(ZoneOffset.UTC))))
                    .append(tag("description", row.getSummary()))
                    .append(tag("content:encoded", articleHtml(row, contents.get(row.getArticleId()), link)))
                    .append("</item>");
        }
        return xml.append("</channel></rss>").toString();
    }

    /**
     * 生成站点地图或地图索引。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.SITEMAP, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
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
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, SiteMessages.SITEMAP_PAGE_NOT_FOUND);
        }
        if (requested != null || pages.page == 1) {
            return OPEN + pages.body + CLOSE;
        }
        StringBuilder index = new StringBuilder(XML).append(
                "<sitemapindex xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">");
        // 子图链接明确指向已存在的后端接口，不依赖额外的前端路由。
        for (int page = 1; page <= pages.page; page++) {
            index.append("<sitemap>")
                    .append(tag("loc", publicSiteProperties.base("api").toString() + "/blog/sitemap.xml?page=" + page))
                    .append("</sitemap>");
        }
        return index.append("</sitemapindex>").toString();
    }

    /**
     * XML1.0不合法控制字符替换为替代符，再转义文本与属性特殊字符。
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
     * 优先复用已渲染清理的 HTML 缓存，缺失时回退重新解析正文，并将站内与相对链接补全为绝对地址。
     */
    private String articleHtml(BlogArticle row, BlogArticleContent content, String link) {
        if (content == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, ArticleMessages.BODY_UNAVAILABLE);
        }
        String html = StrUtil.isNotBlank(content.getHtmlContent())
                ? content.getHtmlContent()
                : articleAttachmentPolicy.inspect(row.getArticleId(), content.getMarkdownContent(), row.getCoverUrl()).html();
        Document document = Jsoup.parseBodyFragment(html, link);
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
     * 所有来自资料表的文本都经过同一个XML编码。
     */
    private static String tag(String name, String value) {
        return "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    /**
     * 不依赖执行机器本地时区。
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

        private SitemapPages(int wanted) {
            this.wanted = wanted;
        }

        /**
         * XML编码后的实际字节计入50MiB限制，不能按Java字符数估算。
         */
        private void add(String link, LocalDateTime updated) {
            String entry = "<url>" + tag("loc", link) + (updated == null ? "" : tag("lastmod",
                    updated.atOffset(ZoneOffset.UTC).toString())) + "</url>";
            int size = entry.getBytes(StandardCharsets.UTF_8).length;
            if (count == 50000 || bytes + size > 50 * 1024 * 1024) {
                page++;
                count = 0;
                bytes = OPEN.getBytes(StandardCharsets.UTF_8).length + CLOSE.length();
            }
            if (page == wanted) {
                body.append(entry);
            }
            count++;
            bytes += size;
        }
    }
}
