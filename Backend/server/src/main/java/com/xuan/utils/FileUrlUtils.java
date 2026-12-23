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

/**
 * 文件地址解析与引用维护工具类 - 统一处理文章、音乐与展示图片的地址安全校验、CDN 反查及文件引用登记
 * 严禁绕过受控附件接口直接引用 OSS 源站直链或编码歧义路径；解析文章 Markdown 时先转换为安全 HTML 再扫描真实链接与图片节点，避免误将代码块中的文本当作文件引用。
 */
@Component
@RequiredArgsConstructor
public class FileUrlUtils {

    /**
     * 本站音乐文件受控读取路径正则
     */
    private static final Pattern MUSIC_FILE = Pattern.compile(
            "/api/v1/blog/music/files/([1-9][0-9]{0,18})/content");

    /**
     * 文件引用来源类型：原音频持有的派生封面与歌词，仅维护引用防清理，不授予公开读取权限
     */
    public static final String AUDIO_METADATA = "AUDIO_METADATA";

    /**
     * 本站公开展示图片路径提取正则
     */
    private static final Pattern DISPLAY_IMAGE = Pattern.compile(
            "/blog/display-images/([1-9][0-9]{0,18})(?![\\p{L}\\p{N}_/%-])");

    /**
     * 数据库批量查询与写入文件引用的分批大小
     */
    private static final int BATCH_SIZE = 500;

    /**
     * 本站文章上下文附件路径正则（包含文章 ID 与文件 ID）
     */
    private static final Pattern CONTEXT = Pattern.compile(
            "/api/v1/blog/articles/([1-9][0-9]{0,18})/files/([1-9][0-9]{0,18})/content");

    /**
     * 文件部署来源域名配置属性
     */
    private final FileProperties fileProperties;

    /**
     * 阿里云 OSS 与 CDN 域名配置属性
     */
    private final AliOssProperties aliOssProperties;

    /**
     * 文件记录与引用关系数据访问层
     */
    private final FileMapper fileMapper;

    /**
     * 批量识别属于本站 CDN 且已在文件表登记的 URL，返回 URL 到文件 ID 的映射
     * 仅在业务写入时调用；未在当前 Bucket 登记的链接按普通外链保留。
     *
     * @param urls 待检查的 URL 集合
     * @return 匹配到的本站 CDN URL 到文件 ID 的映射
     */
    public Map<String, Long> cdnFileIds(Collection<String> urls) {
        // 1. 未启用 OSS 或未配置 CDN 域名时直接返回空映射
        Map<String, Long> ids = new HashMap<>();
        String domain = aliOssProperties.getCdnDomain();
        if (!aliOssProperties.isEnabled() || StrUtil.isBlank(domain)) {
            return ids;
        }

        // 2. 筛选 HTTPS 443 端口、匹配本站 CDN 域名且对象键前缀合法的 URL，按对象键分组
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

        // 3. 按 500 条分批查询当前 Bucket 内的文件记录并回填 URL 与文件 ID 映射
        for (List<String> batch : ListUtil.partition(new ArrayList<>(byKey.keySet()), 500)) {
            for (BlogFile file : fileMapper.ossFiles(aliOssProperties.getBucket(), batch)) {
                for (String url : byKey.get(file.getObjectKey())) {
                    ids.put(url, file.getFileId());
                }
            }
        }
        return ids;
    }

    /**
     * 从任意文本字段中提取本站 CDN 公开展示图片对应的文件 ID 集合
     * 适用于头像、图标、评论等公开场景，仅匹配公开图片分类目录，绝不授予私密附件读取权限。
     *
     * @param fields 待扫描的字段值数组
     * @return 匹配到的公开图片文件 ID 集合
     */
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

    /**
     * 校验地址并提取本站受控附件路径
     * 普通本站链接与第三方外链返回 null；遇到 OSS 源站直链、userinfo 凭据或存在双重编码/路径穿越歧义的附件地址时直接抛出 400。
     *
     * @param value 待校验的 URL 或相对路径
     * @return 规范的本站附件路径；非附件链接或合法外链返回 null
     */
    public String attachmentPath(String value) {
        // 1. 解析 URI，拒绝含 userinfo 或指向 OSS 源站/Bucket 域名的直链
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

        // 2. 解码并规范化路径，判断是否命中 /files 或 /upload(s)/ 附件路径特征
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

        // 3. 附件路径必须严格与解码规范化结果完全一致，禁止附带查询串、片段或非 HTTP(S) 协议
        if (!raw.equals(path.decoded()) || !raw.equals(path.normalized())
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (uri.isAbsolute() && !("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme())))
                || (uri.getRawAuthority() != null && !uri.isAbsolute())) {
            throw invalid();
        }
        return raw;
    }

    /**
     * 判断指定 URI 是否属于部署配置声明的本站来源
     * 仅依赖静态配置白名单，绝不信任客户端请求 Host 或转发头。
     *
     * @param uri 待判定的 URI
     * @return 属于本站公开来源返回 true，否则返回 false
     */
    public boolean siteOrigin(URI uri) {
        return fileProperties.getPublicOrigins().stream().map(URI::create).anyMatch(origin -> origin.getHost() != null
                && origin.getHost().equalsIgnoreCase(uri.getHost())
                && origin.getScheme().equalsIgnoreCase(uri.getScheme() == null ? origin.getScheme() : uri.getScheme())
                && port(origin) == port(uri));
    }

    /**
     * 获取 URI 显式端口或对应协议的默认端口（HTTP 为 80，其余默认 443）
     *
     * @param uri 目标 URI
     * @return 有效端口号
     */
    private int port(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "http".equalsIgnoreCase(uri.getScheme()) ? 80 : 443;
    }

    /**
     * 判断主机名是否为阿里云 OSS 源站 Endpoint 或 Bucket 源站域名
     * 防止外部绕过本站附件鉴权接口直接引用私有存储源站地址。
     *
     * @param host 待检查主机名
     * @return 属于 OSS 源站域名返回 true，否则返回 false
     */
    private boolean storageHost(String host) {
        String endpoint = aliOssProperties.getEndpoint();
        if (StrUtil.nullToEmpty(endpoint).isBlank()) {
            return false;
        }
        String storage = URI.create(endpoint).getHost();
        return host.equalsIgnoreCase(storage) || host.equalsIgnoreCase(aliOssProperties.getBucket() + "." + storage);
    }

    /**
     * 构造附件地址非法 400 业务异常（不回显原始 URL、存储路径或私密文件存在性）
     *
     * @return 400 附件地址非法异常
     */
    private BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ATTACHMENT_URL);
    }

    /**
     * 校验并规范化音乐相关文件地址（音频、封面或歌词）
     * 本站受控音乐接口地址统一收敛为相对路径；合法 CDN 与普通外链原样保留；拒绝 OSS 源站直链与非法附件路径。
     *
     * @param value 待规范化的地址字符串，允许为 null
     * @return 规范化后的音乐地址
     */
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

    /**
     * 批量解析音乐文件地址对应的内部文件 ID（兼顾 CDN 地址与本站受控音乐路径）
     * 同一批地址合并查询一次 CDN 对象表，返回地址与文件 ID 的对应关系。
     *
     * @param urls 待解析的音乐地址列表
     * @return 匹配到的地址到文件 ID 的映射
     */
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

    /**
     * 构造音乐文件地址非法 400 业务异常（不泄露原始地址或文件信息）
     *
     * @return 400 音乐地址非法异常
     */
    private BusinessException invalidMusicUrl() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MUSIC_FILE_URL);
    }

    /**
     * 从文本字段中提取所有合法的公开展示图片文件 ID（去重且有序）
     * 自动过滤超出 {@code Long.MAX_VALUE} 的超长数字串，防止解析溢出。
     *
     * @param fields 待扫描的字段值数组
     * @return 升序去重后的展示图片文件 ID 集合
     */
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

    /**
     * 扫描字段中的公开展示图片并替换指定业务记录的文件引用关系
     * 仅登记校验通过且属于公开图片目录的文件。
     *
     * @param type 引用来源业务类型
     * @param key 引用来源主键标识
     * @param fields 包含图片地址的业务字段数组
     */
    public void images(String type, Object key, String... fields) {
        replace(type, key, loadImages(fields));
    }

    /**
     * 汇总文本字段中本站展示图片路径与 CDN 公开图片地址，并核查对应文件记录存在且为公开图片
     *
     * @param fields 待扫描的业务字段数组
     * @return 校验通过的公开展示图片文件 ID 集合
     */
    public Set<Long> loadImages(String... fields) {
        Set<Long> ids = imageIds(fields);
        ids.addAll(cdnImageIds(fields));
        return displayFiles(ids, loadFiles(ids));
    }

    /**
     * 按文件 ID 升序分批加载文件表记录
     *
     * @param ids 待查询的文件 ID 集合
     * @return 文件 ID 到文件实体的映射
     */
    public Map<Long, BlogFile> loadFiles(Set<Long> ids) {
        Map<Long, BlogFile> files = new HashMap<>();
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(new TreeSet<>(ids)), BATCH_SIZE)) {
            for (BlogFile file : fileMapper.loadFiles(batch)) {
                files.put(file.getFileId(), file);
            }
        }
        return files;
    }

    /**
     * 校验所引用的展示图片记录均存在且确实位于公开图片存储目录下
     * 若并发删除已先行提交导致文件缺失，立即抛出 404 阻止脏引用写回业务表。
     *
     * @param ids 期望引用的文件 ID 集合
     * @param records 数据库查得的文件记录映射
     * @return 属于公开展示图片的有效文件 ID 集合
     */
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

    /**
     * 全量替换指定业务记录的文件引用集合
     * 调用方应先完成新引用文件的存在性与归属校验。
     *
     * @param type 引用来源业务类型
     * @param key 引用来源主键标识
     * @param ids 新的文件 ID 集合
     */
    public void replace(String type, Object key, Set<Long> ids) {
        clear(type, key);
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(ids), BATCH_SIZE)) {
            fileMapper.addReferences(type, key.toString(), batch);
        }
    }

    /**
     * 清空单条业务记录登记的全部文件引用
     *
     * @param type 引用来源业务类型
     * @param key 引用来源主键标识
     */
    public void clear(String type, Object key) {
        fileMapper.clearReferences(type, key.toString());
    }

    /**
     * 批量清空多条业务记录登记的文件引用
     * 来源 ID 统一转为字符串参数绑定，避免数据库隐式类型转换丢失大整数精度。
     *
     * @param type 引用来源业务类型
     * @param ids 来源主键 ID 集合
     */
    public void clearBatch(String type, Collection<Long> ids) {
        if (!ids.isEmpty()) {
            fileMapper.clearSources(type, ids.stream().map(String::valueOf).toList());
        }
    }

    /**
     * 文章内容渲染与附件引用检查结果记录
     * 包含规范化后的封面地址、清洗后的安全 HTML 以及解析出的全部文件 ID（Markdown 原文仍随文章表单独保存）。
     *
     * @param coverUrl 规范化后的封面地址
     * @param html 清洗并规范化链接后的文章 HTML
     * @param fileIds 正文与封面引用的全部本站文件 ID 集合
     */
    public record References(String coverUrl, String html, Set<Long> fileIds) {
    }

    /**
     * 校验文章正文 Markdown 与封面地址，生成安全 HTML 并提取全部受控附件与 CDN 文件 ID
     * 仅基于渲染清洗后的 HTML 节点扫描链接与图片，不把普通数字或代码块内容误判为附件引用。
     *
     * @param articleId 当前文章 ID（新建阶段允许为 null）
     * @param markdown 文章 Markdown 正文
     * @param cover 文章封面地址，可为 null
     * @return 规范化结果与引用文件 ID 集合
     */
    public References inspect(Long articleId, String markdown, String cover) {
        return parse(articleId, markdown, cover, true);
    }

    /**
     * 以只读模式渲染文章安全 HTML（供预览与 RSS 订阅输出使用）
     * 复用与写入一致的链接规范化与安全校验逻辑，但不查询文件表。
     *
     * @param articleId 文章 ID
     * @param markdown 文章 Markdown 正文
     * @param cover 文章封面地址，可为 null
     * @return 清洗并规范化后的安全 HTML 字符串
     */
    public String render(long articleId, String markdown, String cover) {
        return parse(articleId, markdown, cover, false).html();
    }

    /**
     * 解析文章正文 HTML 与封面地址，规范化本站附件链接并按需反查 CDN 文件 ID
     *
     * @param articleId 当前文章 ID
     * @param markdown 文章 Markdown 正文
     * @param cover 文章封面地址
     * @param resolveFiles 是否查询文件表解析 CDN 链接对应的文件 ID
     * @return 文章解析与引用提取结果
     */
    private References parse(Long articleId, String markdown, String cover, boolean resolveFiles) {
        // 1. 将 Markdown 渲染为安全 HTML，并规范化全部 <a> 与 <img> 元素的目标地址
        Set<Long> ids = new TreeSet<>();
        Set<String> urls = new HashSet<>();
        Document document = Jsoup.parseBodyFragment(MarkdownUtils.toHtml(markdown));
        for (Element element : document.select("a[href], img[src]")) {
            String attribute = element.normalName().equals("a") ? "href" : "src";
            element.attr(attribute, canonical(element.attr(attribute), articleId, ids, urls));
        }

        // 2. 规范化并校验封面地址（须为当前文章附件路径或合法外部 URL）
        String normalizedCover = cover == null ? null : canonical(cover, articleId, ids, urls);
        if (normalizedCover != null && !CONTEXT.matcher(normalizedCover).matches() && !UrlUtils.valid(
                normalizedCover)) {
            throw invalidCover();
        }

        // 3. 写入场景补充反查外链集合中的本站 CDN 对象文件 ID
        if (resolveFiles) {
            ids.addAll(cdnFileIds(urls).values());
        }
        return new References(normalizedCover, document.body().html(), Set.copyOf(ids));
    }

    /**
     * 校验并规范化单个文章链接或封面地址
     * 本站附件路径强制要求归属于当前文章 ID 并登记文件 ID；非附件外链保持原样并加入待查 CDN 集合。
     *
     * @param value 原始链接地址
     * @param articleId 当前文章 ID
     * @param ids 用于收集受控附件文件 ID 的目标集合
     * @param urls 用于收集非附件地址（以便后续匹配 CDN）的目标集合
     * @return 规范化后的地址字符串
     */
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

    /**
     * 构造文章附件或封面地址非法 400 业务异常（不泄露原始 URL 或存储细节）
     *
     * @return 400 附件或封面地址非法异常
     */
    private BusinessException invalidCover() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ATTACHMENT_OR_COVER);
    }
}
