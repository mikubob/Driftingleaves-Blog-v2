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
 * 登录配置，由应用加载，凭据从环境或外部配置读取。
 */
@Data
@Validated
@ConfigurationProperties("app.auth")
public class AuthProperties {

    /**
     * 从右往左跳过这些明确配置的代理，不能直接相信转发头里的最左地址。
     */
    private List<String> trustedProxies = new ArrayList<>();

    /** 当前应用的 Redis 键前缀。 */
    @NotBlank
    private String redisPrefix = "dl:v2:";

    /** 密码哈希的 BCrypt 计算成本。 */
    @Min(4)
    @Max(16)
    private int bcryptStrength = 12;

    /** 认证请求限流规则。 */
    @Valid
    private Rate rate = new Rate();
    /** 按平台代码索引的第三方登录配置。 */
    private Map<String, Provider> providers = new LinkedHashMap<>();

    /**
     * 认证限流配置，按时间窗口限制各类请求。
     */
    @Data
    public static class Rate {

        /** 限流窗口时长（秒）。 */
        @Min(1)
        private int windowSeconds = RateLimitConstant.WINDOW_SECONDS;

        /** 窗口内允许的密码登录失败次数。 */
        @Min(1)
        private int loginFailures = 10;

        /** 窗口内允许的注册次数。 */
        @Min(1)
        private int register = 5;

        /** 窗口内允许的第三方认证请求次数。 */
        @Min(1)
        private int oauth = 20;
    }

    /**
     * 第三方登录平台配置，只有启用的平台才参与登录。
     */
    @Data
    public static class Provider {

        /** 是否启用该登录平台。 */
        private boolean enabled;
        /** 第三方平台注册的应用标识。 */
        private String clientId;
        /** 第三方应用密钥，由外部配置提供。 */
        private String clientSecret;
        /** 第三方平台登记的回调地址。 */
        private String redirectUri;
    }
}
