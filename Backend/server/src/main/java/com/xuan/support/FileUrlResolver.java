package com.xuan.support;

import cn.hutool.core.util.StrUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.utils.UrlUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Locale;

/**
 * 文件地址校验，文章和音乐共用本站来源、附件路径和存储直链规则。
 */
@Component
@RequiredArgsConstructor
public class FileUrlResolver {

    private final FileProperties fileProperties;
    private final AliOssProperties aliOssProperties;

    /**
     * 解析本站附件路径，普通链接和外部地址返回 null，拒绝存储直链和编码不明确的地址。
     *
     * @param value 待解析的链接
     * @return 本站附件原始路径，普通链接或外部地址返回 null
     */
    public String attachmentPath(String value) {
        // 1. 解析地址并检查凭据和来源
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
        // 2. 解码并规范化路径以识别附件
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
        // 3. 拒绝用编码或路径变形绕过检查的地址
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
     * 判断是否为本站地址，只使用部署配置，不相信请求 Host 或转发头。
     *
     * @param uri 待检查的地址
     * @return 是否匹配已配置的本站来源
     */
    public boolean siteOrigin(URI uri) {
        return fileProperties.getPublicOrigins().stream().map(URI::create).anyMatch(origin -> origin.getHost() != null
                && origin.getHost().equalsIgnoreCase(uri.getHost())
                && origin.getScheme().equalsIgnoreCase(uri.getScheme() == null ? origin.getScheme() : uri.getScheme())
                && port(origin) == port(uri));
    }

    /**
     * 获取地址端口，未指定时使用 HTTP 或 HTTPS 对应的默认端口。
     */
    private int port(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "http".equalsIgnoreCase(uri.getScheme()) ? 80 : 443;
    }

    /**
     * 判断是否为存储域名，OSS endpoint 和 Bucket 地址都不能绕过附件接口直接公开。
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
     * 返回附件地址错误，不带原 URL、存储路径或私密文件的存在信息。
     */
    private BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_ATTACHMENT_URL);
    }
}
