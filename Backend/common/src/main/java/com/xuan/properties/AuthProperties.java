package com.xuan.properties;

import com.xuan.constant.RateLimitConstant;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 认证安全配置属性类 - 绑定 app.auth 前缀的代理信任、密码加密、限流与第三方 OAuth 配置
 * 由 Spring Boot 在启动时加载并执行参数校验，第三方平台凭据由外部环境变量或配置中心注入。
 */
@Data
@Validated
@ConfigurationProperties("app.auth")
public class AuthProperties {

    /**
     * 受信任的反向代理 IP 或网段列表（仅来自可信代理的转发头才参与客户端真实 IP 解析）
     */
    private List<String> trustedProxies = new ArrayList<>();

    /**
     * 认证与风控相关 Redis 键的统一命名空间前缀
     */
    @NotBlank
    private String redisPrefix = "dl:v2:";

    /**
     * BCrypt 密码哈希强度因子（允许范围 4 至 16，默认 12）
     */
    @Min(4)
    @Max(16)
    private int bcryptStrength = 12;

    /**
     * 认证接口限流阈值配置
     */
    @Valid
    private Rate rate = new Rate();

    /**
     * 第三方 OAuth 登录平台配置映射（键为平台标识，如 github、google）
     */
    private Map<String, Provider> providers = new LinkedHashMap<>();

    /**
     * 认证接口限流配置类 - 定义固定窗口时长及登录失败、注册、OAuth 请求上限
     * 供认证风控组件限制暴力破解与高频恶意调用。
     */
    @Data
    public static class Rate {

        /**
         * 限流统计窗口时长，单位为秒
         */
        @Min(1)
        private int windowSeconds = RateLimitConstant.WINDOW_SECONDS;

        /**
         * 单窗口允许的最大登录失败次数
         */
        @Min(1)
        private int loginFailures = 10;

        /**
         * 单窗口允许的最大注册请求次数
         */
        @Min(1)
        private int register = 5;

        /**
         * 单窗口允许的最大第三方授权请求次数
         */
        @Min(1)
        private int oauth = 20;
    }

    /**
     * 第三方 OAuth 平台配置类 - 封装单个平台的开关、客户端凭据与回调地址
     * 仅提供 Getter/Setter 以避免在日志或调试输出中暴露 clientSecret。
     */
    @lombok.Getter
    @lombok.Setter
    public static class Provider {

        /**
         * 是否启用该第三方授权平台
         */
        private boolean enabled;

        /**
         * 第三方平台分配的应用 Client ID
         */
        private String clientId;

        /**
         * 第三方平台分配的应用 Client Secret
         */
        private String clientSecret;

        /**
         * 授权完成后的服务端回调地址
         */
        private String redirectUri;
    }
}
