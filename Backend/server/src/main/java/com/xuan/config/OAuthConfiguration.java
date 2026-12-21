package com.xuan.config;

import cn.hutool.core.util.StrUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.utils.UrlUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 校验已启用的第三方平台、凭据和回调地址。 */
@Component
@RequiredArgsConstructor
public class OAuthConfiguration {

    /** 支持的第三方平台代码及显示名称。 */
    private static final Map<String, String> SOURCES = Map.of("GITHUB", "GitHub", "GITEE", "Gitee", "QQ", "QQ");
    private final AuthProperties authProperties;
    private final PublicSiteProperties publicSiteProperties;

    /** 查询已启用且配置完整的第三方平台。 */
    public List<Provider> providers(String site) {
        if (!publicSiteProperties.origin(site).startsWith("https://")) {
            return List.of();
        }
        return enabledSources().stream().sorted().map(source -> new Provider(source, SOURCES.get(source))).toList();
    }

    /** 获取当前可用的第三方平台代码。 */
    public Set<String> enabledSources() {
        return SOURCES.keySet().stream().filter(this::configured).collect(Collectors.toUnmodifiableSet());
    }

    /** 检查第三方平台是否可用，不可用时返回 404。 */
    public void requireEnabled(String source) {
        if (!enabledSources().contains(source)) {
            throw new BusinessException(404, ErrorCodeConstant.NOT_FOUND, MessageConstant.OAUTH_PROVIDER_NOT_FOUND);
        }
    }

    private boolean configured(String source) {
        // 先看开关、凭据和地址是否齐全，缺配置的平台不能算可用登录方式。
        AuthProperties.Provider provider = authProperties.getProviders().get(source);
        if (provider == null || !provider.isEnabled() || blank(provider.getClientId()) || blank(
                provider.getClientSecret())
                || blank(provider.getRedirectUri()) || !UrlUtils.valid(provider.getRedirectUri())) {
            return false;
        }

        // 每个平台只登记一个回调地址，两端共用该平台应用和用户身份。
        URI callback = URI.create(provider.getRedirectUri());
        String callbackPath = callback.getRawPath();
        String side;
        if (callbackPath.equals("/api/v1/blog/auth/oauth/" + source + "/callback")) {
            side = "blog";
        } else if (callbackPath.equals("/api/v1/admin/auth/oauth/" + source + "/callback")) {
            side = "admin";
        } else {
            return false;
        }
        String origin = publicSiteProperties.origin(side);
        return "https".equals(callback.getScheme())
                && origin.equals(PublicSiteProperties.originOf(callback))
                && callback.getRawQuery() == null && callback.getRawFragment() == null;
    }

    /** 判断配置是否为空，null 和空白都算缺失。 */
    private boolean blank(String value) {
        return StrUtil.nullToEmpty(value).isBlank();
    }

    /** 登录平台代码和显示名称。 */
    public record Provider(String source, String displayName) {
    }
}
