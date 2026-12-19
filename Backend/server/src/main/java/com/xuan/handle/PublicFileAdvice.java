package com.xuan.handle;

import com.xuan.controller.common.PublicAnalyticsController;
import com.xuan.controller.common.PublicSiteController;
import com.xuan.properties.AliOssProperties;
import com.xuan.result.Result;
import com.xuan.service.IPublicFileService;
import com.xuan.utils.MarkdownUtils;
import com.xuan.vo.ArticlePublicDetailVO;
import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** 只改公开端读接口的响应副本，缓存、管理端和持久化数据始终保留本站地址。 */
@RestControllerAdvice(basePackages = {"com.xuan.controller.blog", "com.xuan.controller.cv"},
        assignableTypes = {PublicSiteController.class, PublicAnalyticsController.class})
@RequiredArgsConstructor
public class PublicFileAdvice implements ResponseBodyAdvice<Object> {

    private static final Set<String> URL_FIELDS = Set.of("avatar", "icon", "logoUrl", "coverUrl", "audioUrl", "lyricUrl");

    private final AliOssProperties oss;
    private final JsonMapper json;
    private final IPublicFileService files;

    /**
     * 未启用 CDN 时跳过响应转换。
     *
     * @param type 控制器方法的返回类型
     * @param converter 响应消息转换器类型
     * @return 是否处理当前响应
     */
    @Override
    public boolean supports(MethodParameter type, Class<? extends HttpMessageConverter<?>> converter) {
        return oss.isEnabled() && oss.getCdnDomain() != null && !oss.getCdnDomain().isEmpty();
    }

    /**
     * 同一响应按文件类别分批查询，跳过本人私密内容、写操作和非业务响应。
     *
     * @param body 原响应体
     * @param type 控制器方法的返回类型
     * @param contentType 响应媒体类型
     * @param converter 响应消息转换器类型
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @return 最终写出的响应体
     */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter type, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
        // 1. 仅处理 GET 请求的业务成功响应，跳过写操作和空数据。
        if (!(body instanceof Result<?> result) || result.data() == null || request.getMethod() != HttpMethod.GET) {
            return body;
        }
        // 2. 跳过 /blog/me/ 下的本人私密接口（仅放行公开文章的点赞列表），避免泄露草稿或私密文件。
        String path = request.getURI().getPath();
        if (path.contains("/blog/me/") && !path.endsWith("/blog/me/liked-articles")) {
            return body;
        }
        // 3. 将响应体转为 JSON 树副本并递归收集待替换的本站资源路径，不修改原对象和缓存。
        JsonNode data = json.valueToTree(result.data());
        Set<String> urls = new HashSet<>();
        List<Consumer<Map<String, String>>> updates = new ArrayList<>();
        Set<String> markdownLinks = result.data() instanceof ArticlePublicDetailVO detail
                ? detail.getMarkdownLinks() : null;
        collect(data, urls, updates, markdownLinks);
        if (urls.isEmpty()) {
            return body;
        }
        // 4. 按类别分批校验文件公开状态并生成对应 CDN 直链，未命中则直接返回原响应。
        Map<String, String> targets = files.publicUrls(urls);
        if (targets.isEmpty()) {
            return body;
        }
        // 5. 按收集到的更新动作把直链写回 JSON 副本，并返回新响应。
        for (Consumer<Map<String, String>> update : updates) {
            update.accept(targets);
        }
        return new Result<>(result.code(), result.msg(), data, result.errors());
    }

    /** 遍历分页和嵌套作者资料，只转换资源字段，不替换标题、评论或代码中的文本。 */
    private void collect(JsonNode node, Set<String> urls, List<Consumer<Map<String, String>>> updates,
            Set<String> markdownLinks) {
        // 1. 递归遍历数组，跳过标量
        if (node.isArray()) {
            for (JsonNode item : node) {
                collect(item, urls, updates, null);
            }
            return;
        }
        if (!(node instanceof ObjectNode object)) {
            return;
        }
        // 2. 收集对象中的链接并暂存回填操作
        for (Map.Entry<String, JsonNode> field : object.properties()) {
            JsonNode child = field.getValue();
            if (child.isContainer()) {
                collect(child, urls, updates, null);
                continue;
            }
            if (!child.isString() || !child.asString().contains("/blog/")) {
                continue;
            }
            String name = field.getKey();
            String value = child.asString();
            if (URL_FIELDS.contains(name)) {
                urls.add(value);
                updates.add(targets -> object.put(name, targets.getOrDefault(value, value)));
            } else if ("markdownContent".equals(name)) {
                // 独立正文或旧缓存未提供链接时才渲染，空集合表示已解析。
                Set<String> links = markdownLinks == null
                        ? MarkdownUtils.blogLinks(Jsoup.parseBodyFragment(MarkdownUtils.toHtml(value))) : markdownLinks;
                urls.addAll(links);
                updates.add(targets -> addFileUrls(object, links, targets));
            } else if ("htmlContent".equals(name)) {
                collectHtml(object, value, urls, updates);
            }
        }
    }

    /** 只附带本篇正文中通过公开检查的链接，保留 Markdown 原文。 */
    private void addFileUrls(ObjectNode object, Set<String> links, Map<String, String> targets) {
        // 1. 只保留能解析出目标的链接
        ObjectNode mapped = json.createObjectNode();
        for (String link : links) {
            if (targets.containsKey(link)) {
                mapped.put(link, targets.get(link));
            }
        }
        // 2. 有映射时再补充文件地址
        if (!mapped.isEmpty()) {
            object.set("fileUrls", mapped);
        }
    }

    /** 仅替换 HTML 图片和链接属性，外链补齐防盗链所需的来源策略。 */
    private void collectHtml(ObjectNode object, String value, Set<String> urls,
            List<Consumer<Map<String, String>>> updates) {
        // 1. 解析正文并收集候选链接
        Document document = Jsoup.parseBodyFragment(value);
        Set<String> links = new HashSet<>();
        for (Element element : document.select("img[src], a[href]")) {
            String attribute = element.normalName().equals("a") ? "href" : "src";
            String url = element.attr(attribute);
            if (!url.contains("/blog/")) {
                continue;
            }
            links.add(url);
            updates.add(targets -> {
                if (targets.containsKey(url)) {
                    element.attr(attribute, targets.get(url));
                    if ("href".equals(attribute)) {
                        element.attr("rel", "nofollow noopener");
                        element.attr("referrerpolicy", "strict-origin-when-cross-origin");
                    }
                }
            });
        }
        // 2. 等批量查询完成后再改写正文
        urls.addAll(links);
        updates.add(targets -> {
            if (links.stream().anyMatch(targets::containsKey)) {
                object.put("htmlContent", document.body().html());
            }
        });
    }
}
