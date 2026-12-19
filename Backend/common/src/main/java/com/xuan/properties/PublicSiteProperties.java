package com.xuan.properties;

import cn.hutool.core.util.StrUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.utils.UrlUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * 公开站点地址配置，用于生成订阅链接和检查访问来源、路径，不使用请求 Host 头。
 */
@Data
@ConfigurationProperties("app.sites")
public class PublicSiteProperties {

    /** 主页基址。 */
    private String homeBaseUrl;
    /** 博客基址。 */
    private String blogBaseUrl;
    /** 管理端基址。 */
    private String adminBaseUrl;
    /** 简历站基址。 */
    private String cvBaseUrl;
    /** 接口服务基址。 */
    private String apiBaseUrl;

    /**
     * 获取站点地址，缺少配置时拒绝相关请求，不推测部署域名。
     *
     * @param code 站点代码
     * @return 配置的站点基址
     */
    public URI base(String code) {
        String value = switch (code) {
            case "home" -> homeBaseUrl;
            case "blog" -> blogBaseUrl;
            case "admin" -> adminBaseUrl;
            case "cv" -> cvBaseUrl;
            case "api" -> apiBaseUrl;
            default -> null;
        };
        try {
            if (value == null || !UrlUtils.valid(value)) {
                throw new IllegalArgumentException();
            }
            URI uri = URI.create(value);
            if (uri.getQuery() != null || uri.getFragment() != null || !uri.normalize().equals(uri)
                    || uri.getRawPath().contains("%") || uri.getRawPath().contains("//")) {
                throw new IllegalArgumentException();
            }
            return URI.create(value.replaceAll("/+$", ""));
        } catch (IllegalArgumentException error) {
            throw new BusinessException(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.INVALID_PUBLIC_BASE_URL);
        }
    }

    /**
     * 从站点基址获取来源，不使用代理转发头。
     *
     * @param code 站点代码
     * @return 站点来源地址
     */
    public String origin(String code) {
        return originOf(base(code));
    }

    /**
     * 从站点地址提取来源，省略默认端口。
     *
     * @param uri 待检查的地址
     * @return 仅含协议、主机和必要端口的来源地址
     */
    public static String originOf(URI uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        int defaultPort = "https".equals(scheme) ? 443 : 80;
        return scheme + "://" + host + (port < 0 || port == defaultPort ? "" : ":" + port);
    }

    /**
     * 根据来源和路径确定站点，使用已配置的 Origin 和最长匹配前缀，避免同域子站混淆。
     *
     * @param code 站点代码
     * @param origin 请求来源
     * @param path 站内路径
     */
    public void requireSite(String code, String origin, String path) {
        URI source;
        try {
            source = URI.create(origin == null ? "" : origin);
            if (source.getScheme() == null || source.getHost() == null || source.getRawUserInfo() != null
                    || source.getRawQuery() != null || source.getRawFragment() != null
                    || StrUtil.isNotEmpty(source.getPath())) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException error) {
            throw new BusinessException(HttpServletResponse.SC_FORBIDDEN, ErrorCodeConstant.FORBIDDEN, MessageConstant.ANALYTICS_ORIGIN_FORBIDDEN);
        }
        base(code);
        String sourceOrigin = originOf(source);
        String match = null;
        int longest = -1;
        for (String candidate : List.of("home", "blog", "cv")) {
            String configured = switch (candidate) {
                case "home" -> homeBaseUrl;
                case "blog" -> blogBaseUrl;
                default -> cvBaseUrl;
            };
            if (StrUtil.nullToEmpty(configured).isBlank()) {
                continue;
            }
            URI value = base(candidate);
            String prefix = value.getPath();
            if (originOf(value).equals(sourceOrigin)
                    && (StrUtil.isEmpty(prefix) || path.equals(prefix) || path.startsWith(prefix + "/"))) {
                if (prefix.length() == longest) {
                    throw new BusinessException(
                            HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                            ErrorCodeConstant.SERVICE_UNAVAILABLE,
                            MessageConstant.OVERLAPPING_SITE_ROUTES);
                }
                if (prefix.length() > longest) {
                    longest = prefix.length();
                    match = candidate;
                }
            }
        }
        if (!code.equals(match)) {
            throw new BusinessException(HttpServletResponse.SC_FORBIDDEN, ErrorCodeConstant.FORBIDDEN, MessageConstant.ANALYTICS_SITE_ORIGIN_MISMATCH);
        }
    }

    /**
     * 生成文章前台地址，访问采集和订阅链接使用相同规则。
     *
     * @param slug 文章网址别名
     * @return 文章的前台访问地址
     */
    public String articleUrl(String slug) {
        return base("blog").toString() + "/articles/" + slug;
    }
}
