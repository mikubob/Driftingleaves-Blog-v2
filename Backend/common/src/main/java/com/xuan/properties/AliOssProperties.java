package com.xuan.properties;

import cn.hutool.core.util.StrUtil;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;

/**
 * 阿里云 OSS 配置属性类 - 绑定 app.oss 前缀的对象存储连接与加速域名配置
 * 仅使用 Getter/Setter 而不生成包含敏感密钥的 toString，启用 OSS 时提供完整配置自检能力。
 */
@Getter
@Setter
@ConfigurationProperties("app.oss")
public class AliOssProperties {

    /**
     * 是否启用阿里云 OSS 对象存储开关
     */
    private boolean enabled;

    /**
     * 可选的自定义 CDN 加速域名（规范化为裸主机名，不含协议与末尾斜杠）
     */
    private String cdnDomain;

    /**
     * 阿里云 OSS 服务接入点（须为不带路径与查询参数的 HTTPS Origin）
     */
    private String endpoint;

    /**
     * 阿里云 OSS 地域标识（如 cn-hangzhou）
     */
    private String region;

    /**
     * 阿里云 OSS 存储空间（Bucket）名称
     */
    private String bucket;

    /**
     * 阿里云访问密钥 AccessKey ID
     */
    private String accessKeyId;

    /**
     * 阿里云访问密钥 AccessKey Secret
     */
    private String accessKeySecret;

    /**
     * 可选的 STS 临时安全令牌
     */
    private String securityToken;

    /**
     * 对象存储在 Bucket 内的统一目录前缀（必须以斜杠结尾的非空 ASCII 路径）
     */
    private String keyPrefix = "drifting-leaves-v2/";

    /**
     * 设置并规范化 CDN 加速域名
     * 支持传入完整 HTTPS 域名或裸主机名，去除协议头与尾部斜杠后保存，后续仍会通过主机名白名单校验。
     *
     * @param value 配置传入的 CDN 域名字符串
     */
    public void setCdnDomain(String value) {
        if (value == null || value.isEmpty()) {
            cdnDomain = value;
            return;
        }
        String host = value.replaceFirst("(?i)^https://", "").replaceFirst("/+$", "");
        cdnDomain = host.isEmpty() ? value : host;
    }

    /**
     * 校验启用状态下的 OSS 必填配置项与格式合法性
     * 依次检查 endpoint、CDN 域名、region/bucket/凭据以及目录前缀，报错文案不泄露任何密钥或完整地址。
     *
     * @throws IllegalArgumentException 任一必要配置缺失或格式不合法时抛出
     */
    public void validateEnabled() {
        // 1. 解析并校验 endpoint 必须为合法的纯 HTTPS Origin
        URI uri;
        try {
            uri = URI.create(StrUtil.nullToEmpty(endpoint));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("OSS endpoint 必须是 HTTPS origin");
        }
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || "/".equals(uri.getPath()))) {
            throw new IllegalArgumentException("OSS endpoint 必须是 HTTPS origin");
        }
        // 2. 若配置了 CDN 域名，校验其不得复用 OSS 原始域名且符合合法主机名规范
        if (cdnDomain != null && !cdnDomain.isEmpty()
                && (cdnDomain.equalsIgnoreCase(uri.getHost())
                || cdnDomain.equalsIgnoreCase(bucket + "." + uri.getHost())
                || cdnDomain.length() > 253 || !cdnDomain.matches(
                        "(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}"))) {
            throw new IllegalArgumentException("CDN 必须是完整主机名或不带路径的 HTTPS 地址");
        }
        // 3. 校验地域、Bucket 命名规范及访问凭据非空
        if (region == null || !region.matches("[a-z0-9-]{1,63}")
                || bucket == null || !bucket.matches("[a-z0-9][a-z0-9-]{1,61}[a-z0-9]")
                || StrUtil.nullToEmpty(accessKeyId).isBlank()
                || StrUtil.nullToEmpty(accessKeySecret).isBlank()) {
            throw new IllegalArgumentException("启用 OSS 必须提供 region、bucket 和外部凭据");
        }
        // 4. 校验对象键目录前缀长度与 ASCII 目录格式
        if (keyPrefix == null || keyPrefix.length() > 200
                || !keyPrefix.matches("(?:[A-Za-z0-9_-]+/)+")) {
            throw new IllegalArgumentException("OSS key-prefix 必须是非空 ASCII 目录前缀");
        }
    }
}
