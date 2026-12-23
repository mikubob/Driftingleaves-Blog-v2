package com.xuan.properties;

import cn.hutool.core.util.StrUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.utils.UrlUtils;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * 公开站点地址配置属性类 - 绑定 app.sites 前缀的各子站访问基址并提供来源与路径校验
 * 用于生成文章公开链接、订阅回调链接以及校验统计/在线连接来源，严格依赖部署配置而不信任请求 Host 头。
 */
@Data
@ConfigurationProperties("app.sites")
public class PublicSiteProperties {

    /**
     * 主页子站公开访问基址
     */
    private String homeBaseUrl;

    /**
     * 博客子站公开访问基址
     */
    private String blogBaseUrl;

    /**
     * 管理后台子站公开访问基址
     */
    private String adminBaseUrl;

    /**
     * 简历子站公开访问基址
     */
    private String cvBaseUrl;

    /**
     * 后端 API 公开访问基址
     */
    private String apiBaseUrl;

    /**
     * 按站点编码读取原始配置的基址字符串
     * 缺少配置时返回 null 由调用方拒绝请求，不推测部署域名。
     *
     * @param code 站点编码（home、blog、admin、cv、api）
     * @return 配置的站点基址，未匹配或未配置时返回 null
     */
    private String configured(String code) {
        return switch (code) {
            case "home" -> homeBaseUrl;
            case "blog" -> blogBaseUrl;
            case "admin" -> adminBaseUrl;
            case "cv" -> cvBaseUrl;
            case "api" -> apiBaseUrl;
            default -> null;
        };
    }

    /**
     * 解析并校验指定站点的规范化基址 URI
     * 仅接受合法 HTTP(S) 基址且禁止携带查询参数、锚点、未规范化路径段及末尾斜杠。
     *
     * @param code 站点编码（home、blog、admin、cv、api）
     * @return 去除尾部斜杠后的规范化站点基址 URI
     * @throws BusinessException 配置缺失或基址格式非法时抛出 503 服务不可用异常
     */
    public URI base(String code) {
        String value = configured(code);
        try {
            // 1. 校验基址非空且符合外部 HTTP(S) URL 规范
            if (value == null || !UrlUtils.valid(value)) {
                throw new IllegalArgumentException();
            }
            // 2. 校验不包含查询串、锚点、编码逃逸或重复斜杠
            URI uri = URI.create(value);
            if (uri.getQuery() != null || uri.getFragment() != null || !uri.normalize().equals(uri)
                    || uri.getRawPath().contains("%") || uri.getRawPath().contains("//")) {
                throw new IllegalArgumentException();
            }
            // 3. 去除末尾多余斜杠后返回规范化 URI
            return URI.create(value.replaceAll("/+$", ""));
        } catch (IllegalArgumentException error) {
            throw new BusinessException(503, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.INVALID_PUBLIC_BASE_URL);
        }
    }

    /**
     * 获取指定站点基址对应的规范化 Origin 字符串
     * 完全基于服务端部署配置提取，不使用代理转发请求头。
     *
     * @param code 站点编码
     * @return 形如 scheme://host[:port] 的规范化来源字符串
     */
    public String origin(String code) {
        return originOf(base(code));
    }

    /**
     * 从 URI 中提取规范化 Origin 字符串
     * 协议与主机名统一转为小写，并省略 HTTP 80 与 HTTPS 443 默认端口。
     *
     * @param uri 已校验包含协议与主机的 URI 对象
     * @return 规范化后的 Origin 字符串
     */
    public static String originOf(URI uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        int defaultPort = "https".equals(scheme) ? 443 : 80;
        return scheme + "://" + host + (port < 0 || port == defaultPort ? "" : ":" + port);
    }

    /**
     * 校验请求来源 Origin 与页面路径是否归属指定前台子站
     * 在 home、blog、cv 三个公开子站中按同 Origin 下最长路径前缀匹配，避免同域子路径部署时站点归属混淆。
     *
     * @param code   请求声称的目标站点编码
     * @param origin 请求头中的 Origin 值
     * @param path   请求上报的页面路径
     * @throws BusinessException 来源格式非法或站点归属不匹配时抛出 403；子站路由前缀重叠时抛出 503
     */
    public void requireSite(String code, String origin, String path) {
        // 1. 解析并校验请求 Origin 必须为纯来源地址（无路径、无凭据、无参数）
        URI source;
        try {
            source = URI.create(origin == null ? "" : origin);
            if (source.getScheme() == null || source.getHost() == null || source.getRawUserInfo() != null
                    || source.getRawQuery() != null || source.getRawFragment() != null
                    || StrUtil.isNotEmpty(source.getPath())) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException error) {
            throw new BusinessException(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.ANALYTICS_ORIGIN_FORBIDDEN);
        }
        // 2. 确认目标站点本身已正确配置基址
        base(code);
        String sourceOrigin = originOf(source);
        String match = null;
        int longest = -1;
        // 3. 遍历前台子站执行同 Origin 最长前缀匹配，并检测路由前缀重叠冲突
        for (String candidate : List.of("home", "blog", "cv")) {
            String configured = configured(candidate);
            if (StrUtil.nullToEmpty(configured).isBlank()) {
                continue;
            }
            URI value = base(candidate);
            String prefix = value.getPath();
            if (originOf(value).equals(sourceOrigin)
                    && (StrUtil.isEmpty(prefix) || path.equals(prefix) || path.startsWith(prefix + "/"))) {
                if (prefix.length() == longest) {
                    throw new BusinessException(
                            503,
                            ErrorCodeConstant.SERVICE_UNAVAILABLE,
                            MessageConstant.OVERLAPPING_SITE_ROUTES);
                }
                if (prefix.length() > longest) {
                    longest = prefix.length();
                    match = candidate;
                }
            }
        }
        // 4. 校验最终命中的子站与请求声明的站点一致
        if (!code.equals(match)) {
            throw new BusinessException(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.ANALYTICS_SITE_ORIGIN_MISMATCH);
        }
    }

    /**
     * 根据文章 URL 标识拼接公开文章详情访问地址
     * 供文章访问采集、RSS、站点地图及订阅推送邮件统一复用。
     *
     * @param slug 文章 URL 标识
     * @return 完整的公开文章访问地址
     */
    public String articleUrl(String slug) {
        return base("blog").toString() + "/articles/" + slug;
    }
}
