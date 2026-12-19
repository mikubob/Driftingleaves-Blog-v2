package com.xuan.service.impl;

import cn.hutool.core.collection.ListUtil;
import com.xuan.mapper.FileMapper.ArticleFile;
import com.xuan.mapper.FileMapper.PublicFile;
import com.xuan.mapper.FileMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IPublicFileService;
import com.xuan.support.FileUrlResolver;
import com.xuan.utils.FileUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 按文件读取接口的公开条件生成直链，不签名、不访问存储端。 */
@Service
@RequiredArgsConstructor
public class PublicFileServiceImpl implements IPublicFileService {

    private static final int BATCH_SIZE = 500;
    private static final String ROOT = "/api/v1/blog/";
    private static final Pattern FILE = Pattern.compile(
            "/api/v1/blog/(?:(?:articles/(?<article>[1-9][0-9]{0,18})|music)/files/(?<file>[1-9][0-9]{0,18})/content"
                    + "|display-images/(?<image>[1-9][0-9]{0,18}))");

    private final FileMapper fileMapper;
    private final AliOssProperties oss;
    private final PublicSiteProperties sites;
    private final FileUrlResolver policy;
    private final Clock clock;

    /**
     * 先识别本站地址，再按原始路径匹配公开引用，避免仅凭文件编号放行。
     *
     * @param urls 公开响应中的候选地址
     * @return 可公开访问的原地址与 CDN 直链映射
     */
    @Override
    public Map<String, String> publicUrls(Set<String> urls) {
        // 1. 提取本站公开文件接口路径并解析文件 ID，过滤掉外部链接与非法编号。
        Map<String, String> paths = new HashMap<>();
        Set<Long> images = new HashSet<>();
        Set<ArticleFile> attachments = new HashSet<>();
        Set<Long> music = new HashSet<>();
        for (String url : urls) {
            String path = localPath(url);
            Matcher match = FILE.matcher(path);
            if (!match.matches()) {
                continue;
            }
            try {
                if (match.group("image") != null) {
                    images.add(Long.valueOf(match.group("image")));
                } else if (match.group("article") != null) {
                    attachments.add(new ArticleFile(Long.parseLong(match.group("article")),
                            Long.parseLong(match.group("file"))));
                } else {
                    music.add(Long.valueOf(match.group("file")));
                }
            } catch (NumberFormatException invalid) {
                // 外部文本中的超长编号不对应本站文件。
                continue;
            }
            paths.put(url, path);
        }
        if (paths.isEmpty()) {
            return Map.of();
        }

        // 2. 分类别去重后分批查询，所有文章批次使用同一公开时间。
        Map<String, String> available = new HashMap<>();
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        String imagePrefix = oss.getKeyPrefix() + FileUtils.PUBLIC_IMAGE_CATEGORY + "/";
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(images), BATCH_SIZE)) {
            for (PublicFile file : fileMapper.displayImages(batch, oss.getBucket())) {
                if (file.objectKey().startsWith(imagePrefix)) {
                    addUrl(available, ROOT + "display-images/" + file.fileId(), file.objectKey());
                }
            }
        }
        for (List<ArticleFile> batch : ListUtil.partition(new ArrayList<>(attachments), BATCH_SIZE)) {
            for (PublicFile file : fileMapper.publicArticleFiles(batch, oss.getBucket(), now)) {
                String path = ROOT + "articles/" + file.articleId() + "/files/" + file.fileId() + "/content";
                addUrl(available, path, file.objectKey());
            }
        }
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(music), BATCH_SIZE)) {
            for (PublicFile file : fileMapper.publicMusicFiles(batch, oss.getBucket())) {
                addUrl(available, ROOT + "music/files/" + file.fileId() + "/content", file.objectKey());
            }
        }

        // 3. 按原始请求路径回填映射，确保仅替换校验通过的公开路径。
        Map<String, String> result = new HashMap<>();
        paths.forEach((url, path) -> {
            if (available.containsKey(path)) {
                result.put(url, available.get(path));
            }
        });
        return result;
    }

    /** 只为当前站点目录下的合法对象键生成直链。 */
    private void addUrl(Map<String, String> available, String path, String objectKey) {
        if (FileUtils.validOssKey(objectKey, oss.getKeyPrefix())) {
            available.put(path, "https://" + oss.getCdnDomain() + "/" + objectKey);
        }
    }

    /** 只识别规范相对路径、上传接口生成的地址和配置中的本站来源。 */
    private String localPath(String url) {
        // 1. 识别已有本地路径，跳过无关链接
        if (url.startsWith(ROOT)) {
            return url;
        }
        if (!url.contains("/blog/")) {
            return "";
        }
        // 2. 将配置的接口地址还原为本地路径
        String api = sites.getApiBaseUrl();
        if (api != null && !api.isBlank()) {
            String base = api.replaceFirst("/+$", "");
            if (url.startsWith(base + "/blog/")) {
                return "/api/v1" + url.substring(base.length());
            }
        }
        // 3. 检查其他绝对地址能否直接提取路径
        try {
            URI uri = URI.create(url);
            if (uri.isAbsolute() && uri.getHost() != null && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null && policy.siteOrigin(uri)) {
                return uri.getRawPath();
            }
        } catch (IllegalArgumentException invalid) {
            // 保留非 URI 的图标名称和正文链接。
            return "";
        }
        return "";
    }
}
