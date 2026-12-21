package com.xuan.config;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.context.WebSession;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IUserService;
import com.xuan.utils.SessionUtils;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Collections;
import java.util.List;

/** 按站点选择会话，先校验身份和后台入口，再执行 Sa-Token 方法权限。 */
@Configuration
@RequiredArgsConstructor
public class AuthConfiguration implements WebMvcConfigurer {

    private final IUserService userService;
    private final SessionUtils sessionUtils;
    private final OAuthConfiguration oauthConfiguration;
    private final PublicSiteProperties sites;

    /** Sa-Token 仅读取本次请求选定的令牌。 */
    @Bean
    public StpLogic webStpLogic() {
        return new StpLogic(StpUtil.TYPE) {
            @Override
            public String getTokenValueNotCut() {
                Object token = SaHolder.getStorage().get(splicingKeyJustCreatedSave());
                return token instanceof String value ? value : null;
            }
        };
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws Exception {
                if (request.getDispatcherType() == DispatcherType.ERROR || "OPTIONS".equals(request.getMethod())) {
                    return true;
                }
                guard(request, handler);
                return super.preHandle(request, response, handler);
            }
        });
    }

    /** MVC 已按路径和方法匹配控制器，手机端共享后台业务和本人设置，不共享网页认证入口。 */
    void guard(HttpServletRequest request, Object handler) {
        String method = request.getMethod();
        String path = request.getServletPath();
        String expected = request.getHeader(WebSession.EXPECTED_USER);
        boolean write = !"GET".equals(method) && !"HEAD".equals(method);
        boolean shared = handler instanceof HandlerMethod && !"HEAD".equals(method)
                && request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String route
                && route.startsWith("/admin/") && !route.startsWith("/admin/auth/") && !route.startsWith("/admin/security/");
        if (path.startsWith("/mobile-admin/") || shared && request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
            if (!isPublic(method, path)) {
                guardMobile(request, write, expected);
            }
            return;
        }

        WebSession side = WebSession.forPath(path);
        if (side != null && write && !anonymousWrite(method, path)) {
            side.verifyOrigin(request, sites);
        }
        if (path.matches("/(admin|blog)/auth/oauth/[^/]+/callback")) {
            if ("HEAD".equals(method)) {
                throw new BusinessException(405, ErrorCodeConstant.METHOD_NOT_ALLOWED, MessageConstant.METHOD_NOT_ALLOWED);
            }
            oauthConfiguration.requireEnabled(path.split("/")[4]);
            return;
        }

        boolean optional = expected != null && optionalSession(method, path);
        boolean logout = "POST".equals(method) && path.endsWith("/auth/logout");
        boolean anonymous = isPublic(method, path) && !optional;
        if (side != null && (!anonymous || logout || path.endsWith("/auth/oauth/exchange"))) {
            side.load(request, logout);
        }
        if (anonymous) {
            return;
        }
        if ("POST".equals(method) && path.matches("/(admin|blog)/auth/oauth/[^/]+/authorize")) {
            oauthConfiguration.requireEnabled(path.split("/")[4]);
            return;
        }

        long userId = userService.requireCurrent();
        if (side != null && (write || expected != null)) {
            WebSession.requireExpectedUser(expected, userId);
        }
        if (side == WebSession.ADMIN) {
            sessionUtils.requireAdminAuthentication();
            if (!path.equals("/admin/me") && !path.startsWith("/admin/me/") && !path.startsWith("/admin/auth/")) {
                StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS);
            }
        }
    }

    private void guardMobile(HttpServletRequest request, boolean write, String expected) {
        List<String> headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (!headers.isEmpty() && WebSession.hasLoginCookie(request)) {
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MIXED_CREDENTIALS);
        }
        if (headers.size() == 1 && headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = headers.getFirst().substring(7);
            if (SessionUtils.isMobileToken(token)) {
                StpUtil.getStpLogic().setTokenValueToStorage(token);
            }
        }
        long userId = userService.requireCurrent();
        sessionUtils.requireMobileAuthentication();
        StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS);
        if (write || expected != null) {
            WebSession.requireExpectedUser(expected, userId);
        }
    }

    private static boolean anonymousWrite(String method, String path) {
        return "POST".equals(method) && (path.matches("/(admin|blog)/security/not-found")
                || path.equals("/blog/rss-subscriptions/confirm")
                || path.equals("/blog/rss-subscriptions/unsubscribe"));
    }

    static boolean isPublic(String method, String path) {
        return switch (method) {
            case "GET" -> path.equals("/blog/rss-subscriptions/confirm")
                    || path.matches("/(admin|blog|mobile-admin)/auth/captcha")
                    || path.matches("/(admin|blog)/auth/oauth/providers")
                    || path.matches("/(home|cv|blog)/(profile|social-links|ws/online)")
                    || path.matches("/(home|blog)/configs")
                    || path.matches("/cv/(experiences|skills)")
                    || path.matches("/blog/(auth/math-captcha|archives|article-rankings|links|music|messages|statistics|rss[.]xml|sitemap[.]xml)")
                    || path.matches("/blog/(articles|authors|categories|tags)(/[^/]+)?")
                    || path.matches("/blog/articles/[^/]+/comments")
                    || path.matches("/blog/(articles/[^/]+|music)/files/[^/]+/content")
                    || path.matches("/blog/display-images/[^/]+");
            case "HEAD" -> path.matches("/blog/display-images/[^/]+");
            case "POST" -> anonymousWrite(method, path)
                    || path.matches("/(admin|blog|mobile-admin)/auth/(login|email-code|email-login)")
                    || path.equals("/blog/auth/register")
                    || path.matches("/(admin|blog)/auth/(logout|oauth/exchange)")
                    || path.matches("/(home|cv|blog)/analytics/(page-views|online/tickets)");
            default -> false;
        };
    }

    /** 判断公开接口能否在页面明确提供预期账号时使用登录身份。 */
    private static boolean optionalSession(String method, String path) {
        return ("GET".equals(method) && (path.equals("/blog/messages") || path.matches("/blog/articles/[^/]+/comments")))
                || ("POST".equals(method) && path.matches("/blog/analytics/(page-views|online/tickets)"));
    }

    /** 配置 BCrypt 密码编码器，加密强度从配置读取。 */
    @Bean
    public static BCryptPasswordEncoder passwordEncoder(AuthProperties properties) {
        return new BCryptPasswordEncoder(properties.getBcryptStrength());
    }
}
