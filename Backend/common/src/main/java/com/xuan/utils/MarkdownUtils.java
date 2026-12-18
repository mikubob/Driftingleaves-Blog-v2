package com.xuan.utils;

import cn.hutool.core.util.StrUtil;
import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Markdown 工具，生成并清理 HTML，同时计算标题锚点、字数和阅读时间。
 */
public final class MarkdownUtils {

    /** 解析和渲染共用的 Markdown 扩展。 */
    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create(),
            AutolinkExtension.create(), TaskListItemsExtension.create());
    /** 可复用的 Markdown 解析器。 */
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();
    /** 生成待清理 HTML 的渲染器。 */
    private static final HtmlRenderer RENDERER = HtmlRenderer.builder().extensions(EXTENSIONS).build();
    /** 生成标题标识时处理的标点。 */
    private static final Pattern PUNCTUATION = Pattern.compile("[^\\p{L}\\p{M}\\p{N}_\\s-]",
            Pattern.UNICODE_CHARACTER_CLASS);
    /** 生成标题标识时替换为连字符的空白。 */
    private static final Pattern WHITESPACE = Pattern.compile("\\s", Pattern.UNICODE_CHARACTER_CLASS);
    /** 正文计数使用的汉字和单词匹配规则。 */
    private static final Pattern WORD = Pattern.compile("\\p{IsHan}|[A-Za-z0-9]+");
    /** 渲染后允许保留的 HTML 标签和属性。 */
    private static final Safelist ALLOWED = Safelist.relaxed()
            .removeProtocols("a", "href", "ftp")
            .addProtocols("a", "href", "#")
            .addTags("input")
            .addAttributes("input", "checked")
            .addEnforcedAttribute("input", "type", "checkbox")
            .addEnforcedAttribute("input", "disabled", "disabled")
            .addAttributes("code", "class")
            .addEnforcedAttribute("a", "rel", "nofollow noopener noreferrer")
            .preserveRelativeLinks(true);

    private MarkdownUtils() {
    }

    /**
     * 将 Markdown 转为 HTML 并清理危险内容，不能因开头有标签就跳过检查。
     *
     * @param markdown 原始 Markdown；null 和空文本输出空字符串
     * @return 可输出的安全 HTML，含表格、代码、任务列表及标题锚点
     */
    public static String toHtml(String markdown) {
        if (StrUtil.nullToEmpty(markdown).isBlank()) {
            return "";
        }
        Node document = PARSER.parse(markdown);
        return sanitize(RENDERER.render(document));
    }

    /**
     * 清理 HTML，去掉脚本、事件、样式和危险链接，再生成不重复的标题id；旧缓存也要清理。
     *
     * @param html 原始 HTML，不可信
     * @return 清理后的正文；允许规范相对 URL 和同页锚点
     */
    public static String sanitize(String html) {
        if (StrUtil.nullToEmpty(html).isBlank()) {
            return "";
        }
        // 检查相对地址需要一个 base，最后仍返回原相对地址，不把这个占位地址带出去。
        String clean = Jsoup.clean(html, "https://markdown.invalid/", ALLOWED);
        Document document = Jsoup.parseBodyFragment(clean);
        Set<String> used = new HashSet<>();
        for (Element heading : document.select("h1, h2, h3, h4, h5, h6")) {
            String base = PUNCTUATION.matcher(heading.text().strip().toLowerCase(Locale.ROOT)).replaceAll("");
            base = WHITESPACE.matcher(base).replaceAll("-");
            if (StrUtil.isEmpty(base)) {
                base = "section";
            }
            String id = base;
            int suffix = 0;
            while (!used.add(id)) {
                id = base + "-" + ++suffix;
            }
            heading.id(id);
        }
        return document.body().html();
    }

    /**
     * 按清理后能看到的正文计算字数，每个汉字算一字，连续英文字母或数字算一个词。
     *
     * @param markdown 原始 Markdown，代码块和链接 URL 目标不计数
     * @return 安全 HTML、字数和至少一分钟的阅读时长；不保存数据库计数副本
     */
    public static ArticleContent article(String markdown) {
        String html = toHtml(markdown);
        Document document = Jsoup.parseBodyFragment(html);
        Set<String> links = blogLinks(document);
        document.select("pre").remove();
        long count = WORD.matcher(document.body().text()).results().count();
        return new ArticleContent(html, count, (int) Math.max(1, (count + 299) / 300), links);
    }

    /**
     * 只从清理后的图片和链接属性提取候选地址，忽略代码和普通文本。
     *
     * @param document 清理后的 HTML 文档
     * @return 去重后的候选链接
     */
    public static Set<String> blogLinks(Document document) {
        Set<String> links = new HashSet<>();
        for (Element element : document.select("img[src], a[href]")) {
            String url = element.attr(element.normalName().equals("a") ? "href" : "src");
            if (url.contains("/blog/")) {
                links.add(url);
            }
        }
        return links;
    }

    /**
     * 文章正文处理结果，id和计数的字符串转换由应用负责。
     *
     * @param htmlContent 清理后的正文 HTML
     * @param wordCount 正文字数
     * @param readingMinutes 预计阅读分钟数
     * @param blogLinks 正文中的候选链接
     */
    public record ArticleContent(String htmlContent, long wordCount, int readingMinutes, Set<String> blogLinks) {

    }
}
