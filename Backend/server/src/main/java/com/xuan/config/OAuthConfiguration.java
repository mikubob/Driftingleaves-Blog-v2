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

/**
 * 第三方 OAuth 登录配置组件 - 负责校验已启用的第三方登录平台、凭据完整性与回调地址合法性
 * 仅在站点使用 HTTPS 且对应平台开关、客户端凭据和固定回调路径全部校验通过时对外暴露可用登录方式。
 */
@Component
@RequiredArgsConstructor
public class OAuthConfiguration {

    /**
     * 系统支持的第三方登录平台代码与前端展示名称映射
     */
    private static final Map<String, String> SOURCES = Map.of("GITHUB", "GitHub", "GITEE", "Gitee", "QQ", "QQ");

    /**
     * 认证配置属性，包含各第三方平台开关、凭据及回调地址
     */
    private final AuthProperties authProperties;

    /**
     * 公开站点配置属性，用于核对回调地址所属站点来源
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 查询指定站点当前可用的第三方登录平台列表
     * 仅在站点本身部署为 HTTPS 来源时返回已完整配置的平台，按平台代码字典序稳定排序。
     *
     * @param site 站点标识（如 blog、admin）
     * @return 可用的第三方平台列表；非 HTTPS 站点返回空列表
     */
    public List<Provider> providers(String site) {
        if (!publicSiteProperties.origin(site).startsWith("https://")) {
            return List.of();
        }
        return enabledSources().stream().sorted().map(source -> new Provider(source, SOURCES.get(source))).toList();
    }

    /**
     * 获取当前所有已启用且配置校验通过的第三方平台代码集合
     *
     * @return 不可变的可用平台代码集合
     */
    public Set<String> enabledSources() {
        return SOURCES.keySet().stream().filter(this::configured).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 校验指定第三方平台是否已启用可用
     * 若平台未登记、未启用或配置不完整，直接抛出 404 业务异常拦截非法入口访问。
     *
     * @param source 第三方平台代码（如 GITHUB、GITEE、QQ）
     */
    public void requireEnabled(String source) {
        if (!enabledSources().contains(source)) {
            throw new BusinessException(404, ErrorCodeConstant.NOT_FOUND, MessageConstant.OAUTH_PROVIDER_NOT_FOUND);
        }
    }

    /**
     * 校验单个第三方平台的开关、凭据与回调地址是否符合安全约束
     *
     * @param source 第三方平台代码
     * @return 配置完整且回调地址合法返回 true，否则返回 false
     */
    private boolean configured(String source) {
        // 1. 校验平台开关、客户端凭据及回调 URL 基本格式是否齐全，缺任一项均视为不可用
        AuthProperties.Provider provider = authProperties.getProviders().get(source);
        if (provider == null || !provider.isEnabled() || blank(provider.getClientId()) || blank(
                provider.getClientSecret())
                || blank(provider.getRedirectUri()) || !UrlUtils.valid(provider.getRedirectUri())) {
            return false;
        }

        // 2. 校验回调路径必须严格匹配博客或管理端固定 OAuth 回调端点，两端共用同一平台应用身份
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

        // 3. 强制要求回调地址为纯 HTTPS 来源且与对应站点域名一致，不允许附带查询串或片段
        String origin = publicSiteProperties.origin(side);
        return "https".equals(callback.getScheme())
                && origin.equals(PublicSiteProperties.originOf(callback))
                && callback.getRawQuery() == null && callback.getRawFragment() == null;
    }

    /**
     * 判断配置字符串是否为空（null 或纯空白均视作缺失）
     *
     * @param value 待检查的配置值
     * @return 为空返回 true，否则返回 false
     */
    private boolean blank(String value) {
        return StrUtil.nullToEmpty(value).isBlank();
    }

    /**
     * 第三方登录平台展示记录 - 封装平台代码与前端显示名称
     *
     * @param source 平台标识代码
     * @param displayName 前端展示名称
     */
    public record Provider(String source, String displayName) {
    }
}
