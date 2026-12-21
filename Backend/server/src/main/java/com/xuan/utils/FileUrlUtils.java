package com.xuan.utils;

import cn.hutool.core.collection.ListUtil;
import cn.hutool.core.util.StrUtil;
import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.FileMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 文件地址校验，文章和音乐共用本站来源、附件路径和存储直链规则。 */
@Component
@RequiredArgsConstructor
public class FileUrlUtils {

    private static final Pattern MUSIC_FILE = Pattern.compile(
            "/api/v1/blog/music/files/([1-9][0-9]{0,18})/content");

    /** 原音频持有封面和歌词，不授予公开读取权限。 */
    public static final String AUDIO_METADATA = "AUDIO_METADATA";

    private static final Pattern DISPLAY_IMAGE = Pattern.compile(
            "/blog/display-images/([1-9][0-9]{0,18})(?![\\p{L}\\p{N}_/%-])");

    private static final int BATCH_SIZE = 500;

    private static final Pattern CONTEXT = Pattern.compile(
            "/api/v1/blog/articles/([1-9][0-9]{0,18})/files/([1-9][0-9]{0,18})/content");

    private final FileProperties fileProperties;
    private final AliOssProperties aliOssProperties;
    private final FileMapper fileMapper;

    /** 仅在写入时批量匹配本站 CDN，未登记的对象保留为外链。 */
    public Map<String, Long> cdnFileIds(Collection<String> urls) {
        Map<String, Long> ids = new HashMap<>();
        String domain = aliOssProperties.getCdnDomain();
        if (!aliOssProperties.isEnabled() || StrUtil.isBlank(domain)) {
            return ids;
        }
        Map<String, List<String>> byKey = new HashMap<>();
        for (String url : urls) {
            if (url == null || !url.regionMatches(true, 0, "https://", 0, 8)) {
                continue;
            }
            URI uri = URI.create(url);
            if (!domain.equalsIgnoreCase(uri.getHost()) || uri.getRawUserInfo() != null || port(uri) != 443
                    || uri.getRawPath().isEmpty()) {
                continue;
            }
            String key = uri.getRawPath().substring(1);
            if (FileUtils.validOssKey(key, aliOssProperties.getKeyPrefix())) {
                byKey.computeIfAbsent(key, ignored -> new ArrayList<>()).add(url);
            }
        }
        for (List<String> batch : ListUtil.partition(new ArrayList<>(byKey.keySet()), 500)) {
            for (BlogFile file : fileMapper.ossFiles(aliOssProperties.getBucket(), batch)) {
                for (String url : byKey.get(file.getObjectKey())) {
                    ids.put(url, file.getFileId());
                }
            }
        }
        return ids;
    }

    /** 头像、图标和评论等字段只登记公开展示图片，不授予附件读取权限。 */
    public Collection<Long> cdnImageIds(String... fields) {
        String domain = aliOssProperties.getCdnDomain();
        if (!aliOssProperties.isEnabled() || StrUtil.isBlank(domain)) {
            return List.of();
        }
        Pattern image = Pattern.compile("(?i:https://" + Pattern.quote(domain) + ")(?::443)?/"
                + Pattern.quote(aliOssProperties.getKeyPrefix() + FileUtils.PUBLIC_IMAGE_CATEGORY + "/")
                + "[A-Za-z0-9_-]+\\.[a-z0-9]+(?![A-Za-z0-9_/%-])");
        Set<String> urls = new HashSet<>();
        for (String field : fields) {
            if (field != null) {
                Matcher matcher = image.matcher(field);
                while (matcher.find()) {
                    urls.add(matcher.group());
                }
            }
        }
        return cdnFileIds(urls).values();
    }

    /** 解析本站附件路径，普通链接和外部地址返回 null，拒绝 OSS 源站直链和编码不明确的地址。 */
    public String attachmentPath(String value) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw invalid();
        }
        String host = uri.getHost();
        if (uri.getRawUserInfo() != null) {
            throw invalid();
        }
        if (host != null && storageHost(host)) {
            throw invalid();
        }
        if (host != null && !siteOrigin(uri)) {
            return null;
        }
        String raw = uri.getRawPath();
        if (raw == null) {
            return null;
        }
        UrlUtils.PathForms path;
        try {
            path = UrlUtils.decodeAndNormalizePath(raw);
        } catch (IllegalArgumentException exception) {
            throw invalid();
        }
        String lower = path.normalized().toLowerCase(Locale.ROOT);
        String original = path.slashNormalized().toLowerCase(Locale.ROOT);
        boolean attachment = lower.matches(".*/files(?:[/;].*|$)") || original.matches(".*/files(?:[/;].*|$)")
                || lower.startsWith("/uploads/") || lower.startsWith("/upload/");
        if (!attachment) {
            return null;
        }
        if (!raw.equals(path.decoded()) || !raw.equals(path.normalized())
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (uri.isAbsolute() && !("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme())))
                || (uri.getRawAuthority() != null && !uri.isAbsolute())) {
            throw invalid();
        }
        return raw;
    }

    /** 判断是否为本站地址，只使用部署配置，不相信请求 Host 或转发头。 */
    public boolean siteOrigin(URI uri) {
        return fileProperties.getPublicOrigins().stream().map(URI::create).anyMatch(origin -> origin.getHost() != null
                && origin.getHost().equalsIgnoreCase(uri.getHost())
                && origin.getScheme().equalsIgnoreCase(uri.getScheme() == null ? origin.getScheme() : uri.getScheme())
                && port(origin) == port(uri));
    }

    /** 获取地址端口，未指定时使用 HTTP 或 HTTPS 对应的默认端口。 */
    private int port(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "http".equalsIgnoreCase(uri.getScheme()) ? 80 : 443;
    }

    /** 判断是否为存储域名，OSS endpoint 和 Bucket 地址都不能绕过附件接口直接公开。 */
    private boolean storageHost(String host) {
        String endpoint = aliOssProperties.getEndpoint();
        if (StrUtil.nullToEmpty(endpoint).isBlank()) {
            return false;
        }
        String storage = URI.create(endpoint).getHost();
        return host.equalsIgnoreCase(storage) || host.equalsIgnoreCase(aliOssProperties.getBucket() + "." + storage);
    }

    /** 返回附件地址错误，不带原 URL、存储路径或私密文件的存在信息。 */
    private BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ATTACHMENT_URL);
    }

    /** 整理音乐文件地址，保留 CDN 和普通外链，拒绝 OSS 源站直链。 */
    public String normalizeMusicUrl(String value) {
        if (value == null) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            String path = uri.getRawPath();
            boolean local = uri.getHost() == null || siteOrigin(uri);
            Matcher match = MUSIC_FILE.matcher(path == null ? "" : path);
            if (local && match.matches()
                    && (value.equals(path) || UrlUtils.valid(value))
                    && uri.getRawQuery() == null && uri.getRawFragment() == null) {
                IdUtils.parse(match.group(1));
                return path;
            }
            if (attachmentPath(value) == null && UrlUtils.valid(value)) {
                return value;
            }
        } catch (IllegalArgumentException exception) {
            throw invalidMusicUrl();
        }
        throw invalidMusicUrl();
    }

    /** 同一批音乐地址只查询一次 CDN 对象，保留地址与文件 ID 的对应关系。 */
    public Map<String, Long> musicFileIds(List<String> urls) {
        Map<String, Long> ids = cdnFileIds(urls);
        for (String url : urls) {
            if (url != null) {
                Matcher match = MUSIC_FILE.matcher(url);
                if (match.matches()) {
                    ids.put(url, IdUtils.parse(match.group(1)));
                }
            }
        }
        return ids;
    }

    /** 返回附件地址错误，不带原 URL、存储路径或私密文件的存在信息。 */
    private BusinessException invalidMusicUrl() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MUSIC_FILE_URL);
    }

    /** 提取完整的展示图片 ID，正文中重复出现时只保存一次。 */
    public static Set<Long> imageIds(String... fields) {
        Set<Long> ids = new TreeSet<>();
        for (String field : fields) {
            if (field == null) {
                continue;
            }
            Matcher matcher = DISPLAY_IMAGE.matcher(field);
            while (matcher.find()) {
                String digits = matcher.group(1);
                if (digits.length() < 19 || digits.compareTo("9223372036854775807") <= 0) {
                    ids.add(Long.parseLong(digits));
                }
            }
        }
        return ids;
    }

    /** 只登记能作为展示图片读取的文件。 */
    public void images(String type, Object key, String... fields) {
        replace(type, key, loadImages(fields));
    }

    /** 查询并检查展示图片。 */
    public Set<Long> loadImages(String... fields) {
        Set<Long> ids = imageIds(fields);
        ids.addAll(cdnImageIds(fields));
        return displayFiles(ids, loadFiles(ids));
    }

    /** 按 ID 升序查询附件和展示图片。 */
    public Map<Long, BlogFile> loadFiles(Set<Long> ids) {
        Map<Long, BlogFile> files = new HashMap<>();
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(new TreeSet<>(ids)), BATCH_SIZE)) {
            for (BlogFile file : fileMapper.loadFiles(batch)) {
                files.put(file.getFileId(), file);
            }
        }
        return files;
    }

    /** 校验展示图片。删除先提交时，缺失的文件不能再写回业务记录。 */
    public Set<Long> displayFiles(Set<Long> ids, Map<Long, BlogFile> records) {
        Set<Long> images = new TreeSet<>();
        for (long id : ids) {
            BlogFile file = records.get(id);
            if (file == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                        MessageConstant.FILE_OR_REFERENCE_NOT_FOUND);
            }
            String prefix = ContentConstant.STORAGE_OSS.equals(file.getStorageType()) ? aliOssProperties.getKeyPrefix() : "";
            if (file.getObjectKey().startsWith(prefix + FileUtils.PUBLIC_IMAGE_CATEGORY + "/")) {
                images.add(id);
            }
        }
        return images;
    }

    /** 调用方应先校验新引用的文件。 */
    public void replace(String type, Object key, Set<Long> ids) {
        clear(type, key);
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(ids), BATCH_SIZE)) {
            fileMapper.addReferences(type, key.toString(), batch);
        }
    }

    /** 清理一条业务记录的引用。 */
    public void clear(String type, Object key) {
        fileMapper.clearReferences(type, key.toString());
    }

    /** 来源 ID 按字符串绑定，避免比较时丢失大整数精度。 */
    public void clearBatch(String type, Collection<Long> ids) {
        if (!ids.isEmpty()) {
            fileMapper.clearSources(type, ids.stream().map(String::valueOf).toList());
        }
    }

    /** 文章附件检查结果，包含清理后的 HTML、封面和引用 ID；Markdown 原文仍随文章保存。 */
    public record References(String coverUrl, String html, Set<Long> fileIds) {
    }

    /** 查询正文和封面中的附件引用，只解析清理后的 HTML，不把普通数字或代码块当附件。 */
    public References inspect(Long articleId, String markdown, String cover) {
        return parse(articleId, markdown, cover, true);
    }

    /** 只读预览和订阅输出沿用正文校验和清理，不访问文件表。 */
    public String render(long articleId, String markdown, String cover) {
        return parse(articleId, markdown, cover, false).html();
    }

    private References parse(Long articleId, String markdown, String cover, boolean resolveFiles) {
        Set<Long> ids = new TreeSet<>();
        Set<String> urls = new HashSet<>();
        Document document = Jsoup.parseBodyFragment(MarkdownUtils.toHtml(markdown));
        for (Element element : document.select("a[href], img[src]")) {
            String attribute = element.normalName().equals("a") ? "href" : "src";
            element.attr(attribute, canonical(element.attr(attribute), articleId, ids, urls));
        }

        String normalizedCover = cover == null ? null : canonical(cover, articleId, ids, urls);
        if (normalizedCover != null && !CONTEXT.matcher(normalizedCover).matches() && !UrlUtils.valid(
                normalizedCover)) {
            throw invalidCover();
        }
        if (resolveFiles) {
            ids.addAll(cdnFileIds(urls).values());
        }
        return new References(normalizedCover, document.body().html(), Set.copyOf(ids));
    }

    /** 检查并整理文章附件地址，本站附件必须属于当前文章，外部地址保持原样。 */
    private String canonical(String value, Long articleId, Set<Long> ids, Set<String> urls) {
        String path = attachmentPath(value);
        if (path == null) {
            urls.add(value);
            return value;
        }
        Matcher match = CONTEXT.matcher(path);
        if (!match.matches() || articleId == null || !articleId.equals(IdUtils.parse(match.group(1)))) {
            throw invalidCover();
        }
        ids.add(IdUtils.parse(match.group(2)));
        return path;
    }

    /** 返回附件地址错误，不带原 URL、存储路径或私密文件的存在信息。 */
    private BusinessException invalidCover() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ATTACHMENT_OR_COVER);
    }
}
