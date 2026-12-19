package com.xuan.support;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.utils.IdUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.UrlUtils;
import lombok.RequiredArgsConstructor;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.commonmark.parser.Parser;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文章附件工具，解析正文和封面引用，转换后台展示地址。
 */
@Component
@RequiredArgsConstructor
public class ArticleAttachmentResolver {

    private static final Pattern CONTEXT = Pattern.compile(
            "/api/v1/blog/articles/([1-9][0-9]{0,18})/files/([1-9][0-9]{0,18})/content");
    private static final Parser PARSER = Parser.builder().build();

    private final FileUrlResolver fileUrlResolver;

    /**
     * 文章附件检查结果，包含清理后的 HTML、封面和引用 ID；Markdown 原文仍随文章保存。
     *
     * @param coverUrl 校验后的封面地址
     * @param html 清理后的正文 HTML
     * @param fileIds 文章引用的文件 ID 集合
     */
    public record References(String coverUrl, String html, Set<Long> fileIds) {

    }

    /**
     * 查询正文和封面中的附件引用，检查 Markdown 和清理后的 HTML，不把普通数字或代码块当附件。
     *
     * @param articleId 当前文章 ID，创建时为 null，此时不允许引用本站附件
     * @param markdown 原始 Markdown 正文
     * @param cover 封面地址，可为空，外部地址仅允许 HTTP(S)
     * @return 校验后的封面、清理后的 HTML 和去重后的附件 ID
     */
    public References inspect(Long articleId, String markdown, String cover) {
        // 1. 解析 Markdown AST 中的链接与图片，校验并收集站内附件 ID。
        Set<Long> ids = new TreeSet<>();
        PARSER.parse(markdown).accept(new AbstractVisitor() {
            /**
             * 检查 Markdown 链接或图片中的附件引用。
             */
            @Override
            public void visit(Link link) {
                canonical(link.getDestination(), articleId, ids);
                visitChildren(link);
            }

            /**
             * 检查 Markdown 链接或图片中的附件引用。
             */
            @Override
            public void visit(Image image) {
                canonical(image.getDestination(), articleId, ids);
                visitChildren(image);
            }
        });

        // 2. 渲染并清理 HTML 后规范化所有 a[href] 与 img[src] 地址。
        Document document = Jsoup.parseBodyFragment(MarkdownUtils.toHtml(markdown));
        for (Element element : document.select("a[href], img[src]")) {
            String attribute = element.normalName().equals("a") ? "href" : "src";
            element.attr(attribute, canonical(element.attr(attribute), articleId, ids));
        }

        // 3. 校验封面地址，允许当前文章站内附件或合法外部 HTTP(S) 链接。
        String normalizedCover = cover == null ? null : canonical(cover, articleId, ids);
        if (normalizedCover != null && !CONTEXT.matcher(normalizedCover).matches() && !UrlUtils.valid(
                normalizedCover)) {
            throw invalid();
        }
        return new References(normalizedCover, document.body().html(), Set.copyOf(ids));
    }

    /**
     * 检查并整理文章附件地址，本站附件必须属于当前文章，外部地址保持原样。
     */
    private String canonical(String value, Long articleId, Set<Long> ids) {
        // 1. 跳过无需处理的外部链接
        String path = fileUrlResolver.attachmentPath(value);
        if (path == null) {
            return value;
        }
        // 2. 核对文章归属后收集附件编号
        Matcher match = CONTEXT.matcher(path);
        if (!match.matches() || articleId == null || !articleId.equals(IdUtils.parse(match.group(1)))) {
            throw invalid();
        }
        ids.add(IdUtils.parse(match.group(2)));
        return path;
    }

    /**
     * 返回附件地址错误，不带原 URL、存储路径或私密文件的存在信息。
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ATTACHMENT_OR_COVER);
    }
}
