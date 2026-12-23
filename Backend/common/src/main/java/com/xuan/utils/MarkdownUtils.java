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
 * Markdown 处理工具类 - 提供 Markdown 渲染、HTML XSS 安全清洗、标题锚点生成与阅读时长统计能力
 * 集成 CommonMark（表格、自动链接、任务列表扩展）与 Jsoup 白名单清洗器，确保前台渲染安全且支持目录锚点定位。
 */
public final class MarkdownUtils {

    /**
     * 解析器与渲染器共用的 CommonMark GFM 扩展集合（表格、自动链接、任务列表）
     */
    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create(),
            AutolinkExtension.create(), TaskListItemsExtension.create());

    /**
     * 线程安全的可复用 Markdown 解析器实例
     */
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();

    /**
     * 线程安全的可复用 HTML 渲染器实例（输出需经白名单清洗）
     */
    private static final HtmlRenderer RENDERER = HtmlRenderer.builder().extensions(EXTENSIONS).build();

    /**
     * 生成标题锚点时用于剔除标点符号的 Unicode 正则表达式
     */
    private static final Pattern PUNCTUATION = Pattern.compile("[^\\p{L}\\p{M}\\p{N}_\\s-]",
            Pattern.UNICODE_CHARACTER_CLASS);

    /**
     * 生成标题锚点时用于将空白字符替换为连字符的正则表达式
     */
    private static final Pattern WHITESPACE = Pattern.compile("\\s", Pattern.UNICODE_CHARACTER_CLASS);

    /**
     * 统计文章正文字数时匹配单个汉字或连续英文数字单词的正则表达式
     */
    private static final Pattern WORD = Pattern.compile("\\p{IsHan}|[A-Za-z0-9]+");

    /**
     * 渲染后允许保留的 HTML 标签、属性、协议及强制安全属性白名单
     */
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
     * 将 Markdown 文本渲染为经过安全清洗的 HTML 字符串
     * 渲染结果完整通过白名单过滤，不会因输入以 HTML 标签开头而绕过安全检查。
     *
     * @param markdown 原始 Markdown 文本；传入 null 或空白字符串时返回空字符串
     * @return 可直接用于前台渲染的安全 HTML（含表格、代码高亮类名、禁用态任务复选框及唯一标题锚点）
     */
    public static String toHtml(String markdown) {
        if (StrUtil.nullToEmpty(markdown).isBlank()) {
            return "";
        }
        Node document = PARSER.parse(markdown);
        return sanitize(RENDERER.render(document));
    }

    /**
     * 对不可信 HTML 执行安全白名单清洗并为各级标题生成唯一锚点 ID
     * 清除脚本、内联事件、危险样式与非法协议链接，保留相对链接与同页锚点；旧缓存内容输出前亦应经过本方法清洗。
     *
     * @param html 待清洗的原始 HTML 文本
     * @return 安全清洗并补全唯一标题锚点后的 HTML 片段
     */
    public static String sanitize(String html) {
        if (StrUtil.nullToEmpty(html).isBlank()) {
            return "";
        }
        // 1. 按白名单标签与协议规则清洗正文（传入占位 base URL 仅用于校验相对链接，不会写入输出）
        String clean = Jsoup.clean(html, "https://markdown.invalid/", ALLOWED);
        Document document = Jsoup.parseBodyFragment(clean);
        // 2. 遍历 h1~h6 标题元素，规范化文本并按顺序追加后缀确保锚点 ID 在文档内唯一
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
     * 基于清洗后的可见正文统计文章字数并估算预计阅读时长
     * 排除代码块与链接目标 URL，按每个汉字计 1 字、连续英文/数字计 1 词以及每分钟 300 字（最少 1 分钟）计算。
     *
     * @param markdown 原始 Markdown 正文文本
     * @return 包含正文字数与预计阅读分钟数的统计结果
     */
    public static ArticleContent article(String markdown) {
        // 1. 渲染并清洗 HTML 后移除 pre 代码块节点
        Document document = Jsoup.parseBodyFragment(toHtml(markdown));
        document.select("pre").remove();
        // 2. 统计纯文本中的汉字与英文数字词总数，并向上取整换算阅读分钟数（最低 1 分钟）
        long count = WORD.matcher(document.body().text()).results().count();
        return new ArticleContent(count, (int) Math.max(1, (count + 299) / 300));
    }

    /**
     * 文章阅读统计结果记录 - 封装文章正文字数与预计阅读时长
     *
     * @param wordCount      清洗后可见正文字数（不含代码块）
     * @param readingMinutes 预计阅读分钟数（最少为 1 分钟）
     */
    public record ArticleContent(long wordCount, int readingMinutes) {

    }
}
