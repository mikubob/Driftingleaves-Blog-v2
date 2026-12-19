package com.xuan.config;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.xuan.client.OAuthProviderClient;
import com.xuan.constant.AccessManagementMessages;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.HttpConstants;
import com.xuan.constant.RequestMessages;
import com.xuan.exception.BusinessException;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.Result;
import com.xuan.security.WebSession;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 配置接口登录和权限检查，公开接口单独放行，后台同时检查入口和操作权限。
 */
@Configuration
@RequiredArgsConstructor
public class AuthWebConfig implements WebMvcConfigurer {

    /** 按请求方法和完整路径匹配的公开接口。 */
    private static final Set<String> PUBLIC = Set.of(
            "POST /admin/security/not-found", "POST /blog/security/not-found",
            "GET /admin/auth/captcha", "GET /blog/auth/captcha",
            "GET /mobile-admin/auth/captcha", "POST /mobile-admin/auth/login",
            "POST /mobile-admin/auth/email-code", "POST /mobile-admin/auth/email-login",
            "POST /admin/auth/register", "POST /admin/auth/login", "POST /admin/auth/logout",
            "GET /admin/auth/oauth/providers", "POST /admin/auth/oauth/exchange",
            "POST /blog/auth/register", "POST /blog/auth/login", "POST /blog/auth/logout",
            "POST /blog/auth/email-code", "POST /blog/auth/email-login", "POST /admin/auth/email-code",
            "POST /admin/auth/email-login", "GET /blog/auth/math-captcha",
            "GET /blog/auth/oauth/providers", "POST /blog/auth/oauth/exchange",
            "GET /blog/articles", "GET /blog/archives", "GET /blog/article-rankings",
            "GET /blog/categories", "GET /blog/tags", "GET /blog/links", "GET /blog/configs",
            "GET /blog/profile", "GET /blog/social-links", "GET /blog/music", "GET /blog/messages",
            "GET /blog/statistics", "GET /blog/authors", "GET /blog/rss.xml", "GET /blog/sitemap.xml",
            "POST /blog/rss-subscriptions/unsubscribe", "POST /blog/analytics/page-views",
            "POST /blog/analytics/online/tickets",
            "GET /home/profile", "GET /home/social-links", "GET /home/configs",
            "POST /home/analytics/page-views", "POST /home/analytics/online/tickets",
            "GET /cv/profile", "GET /cv/social-links", "GET /cv/configs", "GET /cv/experiences", "GET /cv/skills",
            "POST /cv/analytics/page-views", "POST /cv/analytics/online/tickets");
    private static final Set<String> ONLINE_SOCKETS = Set.of("/home/ws/online", "/blog/ws/online", "/cv/ws/online");
    /** 无需网页登录身份和同源校验的匿名写入。 */
    private static final Set<String> ANONYMOUS_WRITES = Set.of(
            "POST /admin/security/not-found", "POST /blog/security/not-found",
            "POST /blog/rss-subscriptions/unsubscribe");
    /** 仅接受 MVC 已匹配的路由模板，防止路径参数扩大手机端授权范围。 */
    private static final Set<String> MOBILE_ADMIN_ROUTES = Set.of(
            "GET /admin/me", "GET /admin/me/capabilities", "GET /admin/me/menus", "PATCH /admin/me/profile",
            "GET /admin/comments", "GET /admin/comments/{commentId}", "GET /admin/comments/{commentId}/conversation",
            "PUT /admin/comments/batch-review", "POST /admin/comments/batch-delete",
            "GET /admin/messages", "GET /admin/messages/{id}", "GET /admin/messages/{id}/conversation",
            "PUT /admin/messages/batch-review", "POST /admin/messages/batch-delete", "POST /admin/messages/{id}/replies",
            "GET /admin/articles", "GET /admin/articles/{articleId}",
            "POST /admin/articles", "PUT /admin/articles/{articleId}", "PUT /admin/articles/batch-status",
            "POST /admin/articles/batch-recycle", "POST /admin/articles/batch-restore",
            "POST /admin/articles/batch-permanent-delete",
            "GET /admin/articles/{articleId}/files/{fileId}/content",
            "GET /admin/categories", "GET /admin/categories/{categoryId}",
            "POST /admin/categories", "PUT /admin/categories/{categoryId}",
            "PUT /admin/categories/batch-status", "POST /admin/categories/batch-delete",
            "GET /admin/categories/sort-order", "PUT /admin/categories/sort-order",
            "GET /admin/tags", "GET /admin/tags/{tagId}",
            "POST /admin/tags", "PUT /admin/tags/{tagId}", "POST /admin/tags/batch-delete",
            "GET /admin/links", "GET /admin/links/{linkId}",
            "POST /admin/links", "PUT /admin/links/{linkId}",
            "PUT /admin/links/batch-status", "POST /admin/links/batch-delete",
            "GET /admin/links/sort-order", "PUT /admin/links/sort-order",
            "GET /admin/files", "GET /admin/files/{fileId}",
            "POST /admin/files", "POST /admin/files/display-images",
            "GET /admin/files/{fileId}/audio-metadata",
            "POST /admin/files/{fileId}/audio-metadata/reparse",
            "GET /admin/files/{fileId}/content", "POST /admin/files/batch-delete",
            "GET /admin/music", "GET /admin/music/{id}",
            "POST /admin/music", "PUT /admin/music/{id}",
            "PUT /admin/music/batch-status", "POST /admin/music/batch-delete",
            "GET /admin/music/sort-order", "PUT /admin/music/sort-order",
            "GET /admin/rss-subscriptions", "GET /admin/rss-subscriptions/{id}",
            "PUT /admin/rss-subscriptions/batch-status", "POST /admin/rss-subscriptions/batch-delete",
            "GET /admin/configs", "GET /admin/configs/{configKey}", "PUT /admin/configs/{configKey}",
            "GET /admin/home/profile", "PUT /admin/home/profile",
            "GET /admin/home/social-links", "GET /admin/home/social-links/{id}",
            "POST /admin/home/social-links", "PUT /admin/home/social-links/{id}",
            "PUT /admin/home/social-links/batch-status", "POST /admin/home/social-links/batch-delete",
            "GET /admin/home/social-links/sort-order", "PUT /admin/home/social-links/sort-order",
            "GET /admin/cv/experiences", "GET /admin/cv/experiences/{id}",
            "POST /admin/cv/experiences", "PUT /admin/cv/experiences/{id}",
            "PUT /admin/cv/experiences/batch-status", "POST /admin/cv/experiences/batch-delete",
            "GET /admin/cv/experiences/sort-order", "PUT /admin/cv/experiences/sort-order",
            "GET /admin/cv/skills", "GET /admin/cv/skills/{id}",
            "POST /admin/cv/skills", "PUT /admin/cv/skills/{id}",
            "PUT /admin/cv/skills/batch-status", "POST /admin/cv/skills/batch-delete",
            "GET /admin/cv/skills/sort-order", "PUT /admin/cv/skills/sort-order",
            "GET /admin/statistics/overview", "GET /admin/statistics/page-views",
            "GET /admin/statistics/visitors", "GET /admin/statistics/provinces",
            "GET /admin/statistics/articles", "GET /admin/statistics/referers",
            "GET /admin/visitors", "GET /admin/visitors/{id}",
            "PUT /admin/visitors/batch-block", "PUT /admin/visitors/batch-unblock",
            "POST /admin/visitors/batch-delete",
            "GET /admin/page-views", "POST /admin/page-views/batch-delete",
            "GET /admin/users", "GET /admin/users/{userId}",
            "POST /admin/users", "PUT /admin/users/{userId}",
            "POST /admin/users/{userId}/email-change-code", "PUT /admin/users/{userId}/roles",
            "PUT /admin/users/batch-enable", "PUT /admin/users/batch-disable", "POST /admin/users/batch-delete",
            "GET /admin/users/{userId}/mobile-sessions", "DELETE /admin/users/{userId}/mobile-sessions/{sessionId}",
            "DELETE /admin/users/{userId}/sessions",
            "GET /admin/roles", "GET /admin/roles/{roleId}",
            "POST /admin/roles", "PUT /admin/roles/{roleId}", "PUT /admin/roles/{roleId}/grants",
            "PUT /admin/roles/batch-status", "POST /admin/roles/batch-delete",
            "GET /admin/permissions", "GET /admin/permissions/{permissionId}",
            "POST /admin/permissions", "PUT /admin/permissions/{permissionId}",
            "PUT /admin/permissions/batch-status", "POST /admin/permissions/batch-delete",
            "GET /admin/menus", "GET /admin/menus/{menuId}", "POST /admin/menus", "PUT /admin/menus/{menuId}",
            "GET /admin/menus/sort-order", "PUT /admin/menus/sort-order",
            "PUT /admin/menus/batch-status", "POST /admin/menus/batch-delete",
            "GET /admin/operation-logs", "GET /admin/operation-logs/types", "GET /admin/operation-logs/{id}",
            "POST /admin/operation-logs/batch-delete",
            "POST /admin/me/email-change-code", "PUT /admin/me/password", "DELETE /admin/me/password",
            "GET /admin/me/oauth-bindings", "DELETE /admin/me/oauth-bindings/{source}");
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final OAuthProviderClient oauthProviderClient;
    private final PublicSiteProperties publicSiteProperties;
    private final Environment environment;
    private final ObjectProvider<HttpServletRequest> requests;

    /** 按请求方法和 Spring 匹配的路由判断是否支持手机凭据。 */
    static boolean isMobileAdminRoute(String method, Object pattern) {
        return MOBILE_ADMIN_ROUTES.contains(method + " " + pattern);
    }

    /**
     * 让 Sa-Token 只使用本应用已经选好的请求会话。
     */
    @Bean
    public StpLogic webStpLogic() {
        return new StpLogic(StpUtil.TYPE) {
            /** 仅读取当前请求已选定的令牌。 */
            @Override
            public String getTokenValueNotCut() {
                Object token = SaHolder.getStorage().get(splicingKeyJustCreatedSave());
                return token instanceof String value ? value : null;
            }
        };
    }

    /**
     * 注册权限拦截器，先检查登录和后台入口，再检查操作权限。
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 1. 先查当前身份和后台入口；SaInterceptor 默认先查注解，这里拆开才能保证报错顺序。
        registry.addInterceptor(new SaInterceptor(handler -> guard(requests.getObject()))
                .isAnnotation(false)).addPathPatterns("/**");

        // 2. 身份有效后再检查业务权限，避免把账号禁用或会话失效报成缺权限。
        registry.addInterceptor(new SaInterceptor()).addPathPatterns("/**");

        // 3. 后台方法还得声明具体业务权限，只有 admin:access 不能操作业务。
        registry.addInterceptor(new HandlerInterceptor() {
            /**
             * 检查后台接口是否声明操作权限。
             */
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                    Object handler) {
                if (isAdminBusinessPath(request.getServletPath()) && handler instanceof HandlerMethod method
                        && !AnnotatedElementUtils.hasAnnotation(method.getMethod(), SaCheckPermission.class)
                        && !AnnotatedElementUtils.hasAnnotation(method.getBeanType(), SaCheckPermission.class)) {
                    throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN,
                            AccessManagementMessages.ADMIN_ENDPOINT_PERMISSION_UNDECLARED);
                }
                return true;
            }
        }).addPathPatterns("/admin/**");
    }

    /**
     * 检查请求权限，按方法和完整路径放行公开接口，其余请求检查登录和后台权限。
     */
    private void guard(HttpServletRequest request) {
        // 1. 先放行错误分派和预检，跨域能不能通过由前面的 CORS 过滤器检查。
        if (request.getDispatcherType() == DispatcherType.ERROR || "OPTIONS".equals(request.getMethod())) {
            return;
        }

        // 2. 手机端单独鉴权，共用路由拒绝混用凭据。
        String path = request.getServletPath();
        String method = request.getMethod();
        if (path.startsWith("/mobile-admin/")) {
            if (!isPublic(method, path)) {
                guardMobile(request, method);
            }
            return;
        }
        if (path.startsWith("/admin/") && request.getHeader(HttpHeaders.AUTHORIZATION) != null
                && isMobileAdminRoute(method, request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE))) {
            if (WebSession.hasLoginCookie(request)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AuthMessages.MIXED_CREDENTIALS);
            }
            guardMobile(request, method);
            return;
        }
        // 网页端写请求按站点校验来源
        WebSession side = WebSession.forPath(path);
        String route = method + " " + path;
        boolean write = requiresOrigin(side, method, route);
        if (write) {
            String trustedOrigin = publicSiteProperties.origin(side.site());
            requireOrigin(request, trustedOrigin);
            request.setAttribute(WebSession.VERIFIED_ORIGIN, trustedOrigin);
        }

        boolean callback = path.matches("/(admin|blog)/auth/oauth/[^/]+/callback");
        if (callback && "HEAD".equals(method)) {
            throw new BusinessException(HttpStatus.METHOD_NOT_ALLOWED.value(), ErrorCode.METHOD_NOT_ALLOWED, RequestMessages.METHOD_NOT_ALLOWED);
        }
        if ("GET".equals(method) && ONLINE_SOCKETS.contains(path)) {
            return;
        }

        // 3. 按需加载本端登录 Cookie；可选登录接口仅在页面明确提供预期账号时启用会话。
        boolean publicRoute = isPublic(method, path);
        boolean optional = optionalSession(method, path);
        boolean logout = "POST".equals(method) && path.matches("/(admin|blog)/auth/logout");
        boolean exchange = "POST".equals(method) && path.matches("/(admin|blog)/auth/oauth/exchange");
        String expectedUserId = request.getHeader(WebSession.EXPECTED_USER);
        boolean usesSession = !publicRoute || logout || exchange || (optional && expectedUserId != null);
        if (side != null && usesSession && !callback) {
            String token = side.readToken(request);
            if (token != null) {
                StpUtil.getStpLogic().setTokenValueToStorage(token);
            }
            if (logout && token != null) {
                Object userId = StpUtil.getLoginIdByToken(token);
                if (userId != null) {
                    WebSession.requireExpectedUser(expectedUserId, userId);
                }
            }
            if (optional) {
                WebSession.requireExpectedUser(expectedUserId, userService.requireCurrent());
            }
        }
        if (publicRoute) {
            return;
        }

        // 4. 第三方授权发起与回调只检查平台是否启用，具体流程由业务层处理。
        boolean authorize = "POST".equals(method) && path.matches("/(admin|blog)/auth/oauth/[^/]+/authorize");
        if (authorize || (callback && "GET".equals(method))) {
            oauthProviderClient.requireEnabled(path.split("/")[4]);
            return;
        }

        // 5. 其余请求实时检查登录和账号状态，后台接口再检查 admin:access。
        long userId = userService.requireCurrent();
        if (side != null && (write || expectedUserId != null)) {
            WebSession.requireExpectedUser(expectedUserId, userId);
        }
        if (side == WebSession.ADMIN) {
            sessionManager.requireAdminAuthentication();
        }
        if (isAdminBusinessPath(path)) {
            StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS);
        }
    }

    /** 手机后台只读取本端 Bearer，会话有效后检查后台入口和写入时的预期账号。 */
    private void guardMobile(HttpServletRequest request, String method) {
        // 1. 仅接受单个手机端令牌
        List<String> headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() == 1 && headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = headers.getFirst().substring(7);
            if (SessionManager.isMobileToken(token)) {
                StpUtil.getStpLogic().setTokenValueToStorage(token);
            }
        }
        // 2. 核实手机会话和后台入口权限
        long userId = userService.requireCurrent();
        sessionManager.requireMobileAuthentication();
        StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS);
        // 3. 写操作必须核对预期账号
        String expectedUserId = request.getHeader(WebSession.EXPECTED_USER);
        if (!("GET".equals(method) || "HEAD".equals(method)) || expectedUserId != null) {
            WebSession.requireExpectedUser(expectedUserId, userId);
        }
    }

    /**
     * 判断公开接口，涉及身份的讨论和统计接口仍单独处理。
     */
    private static boolean isPublic(String method, String path) {
        if (("GET".equals(method) || "HEAD".equals(method)) && path.matches("/blog/display-images/[^/]+")) {
            return true;
        }
        return PUBLIC.contains(method + " " + path) || ("GET".equals(method)
                && (path.matches("/blog/articles/[^/]+") || path.matches("/blog/articles/[^/]+/comments")
                || path.matches("/blog/articles/[^/]+/files/[^/]+/content")
                || path.matches("/blog/music/files/[^/]+/content")
                || path.matches("/blog/(authors|categories|tags)/[^/]+")));
    }

    /** 判断公开接口能否在页面明确提供预期账号时使用登录身份。 */
    private static boolean optionalSession(String method, String path) {
        return ("GET".equals(method) && (path.equals("/blog/messages") || path.matches("/blog/articles/[^/]+/comments")))
                || ("POST".equals(method) && path.matches("/blog/analytics/(page-views|online/tickets)"));
    }

    /** 除明确允许的匿名写入外，网页端写请求都要核对来源。 */
    private static boolean requiresOrigin(WebSession side, String method, String route) {
        return side != null && !Set.of("GET", "HEAD", "OPTIONS").contains(method) && !ANONYMOUS_WRITES.contains(route);
    }

    /**
     * 优先核对 Origin，只有请求缺少 Origin 时才从 Referer 提取来源。
     */
    private static void requireOrigin(HttpServletRequest request, String trustedOrigin) {
        List<String> origins = Collections.list(request.getHeaders(HttpHeaders.ORIGIN));
        if (origins.equals(List.of(trustedOrigin))) {
            return;
        }
        if (!origins.isEmpty() || !matchesReferer(request, trustedOrigin)) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, RequestMessages.ORIGIN_NOT_ALLOWED);
        }
    }

    /** 仅接受唯一且可解析的 Referer，不从 Host 或转发头推断来源。 */
    private static boolean matchesReferer(HttpServletRequest request, String trustedOrigin) {
        // 1. 拒绝缺失或重复的来源头
        List<String> referers = Collections.list(request.getHeaders(HttpHeaders.REFERER));
        if (referers.size() != 1) {
            return false;
        }
        // 2. 解析来源，排除用户信息和片段
        try {
            URI referer = URI.create(referers.getFirst());
            return referer.getScheme() != null && referer.getHost() != null && referer.getRawUserInfo() == null
                    && referer.getRawFragment() == null && trustedOrigin.equals(PublicSiteProperties.originOf(referer));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * 判断是否为后台业务接口，登录和本人设置单独检查。
     */
    private boolean isAdminBusinessPath(String path) {
        return path.startsWith("/admin/") && !path.startsWith("/admin/auth/")
                && !path.equals("/admin/security/not-found")
                && !path.equals("/admin/me") && !path.startsWith("/admin/me/");
    }

    /**
     * 仅为主页和简历的公开客户端开放 HTTP 跨域。
     */
    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilter(JsonMapper json) {
        // 1. 检查后台和博客的来源隔离
        String adminOrigin = publicSiteProperties.origin("admin");
        String blogOrigin = publicSiteProperties.origin("blog");
        validateSessionOrigins(URI.create(adminOrigin), URI.create(blogOrigin));
        Map<WebSession, String> sessionOrigins = Map.of(WebSession.ADMIN, adminOrigin, WebSession.BLOG, blogOrigin);
        CorsConfiguration homeCors = publicCors(publicSiteProperties.origin("home"));
        CorsConfiguration cvCors = publicCors(publicSiteProperties.origin("cv"));
        CorsConfiguration denied = new CorsConfiguration();
        // 2. 按站点和公开路由选择跨域规则
        CorsFilter cors = new CorsFilter(request -> {
            String path = request.getServletPath();
            boolean preflight = CorsUtils.isPreFlightRequest(request);
            String method = preflight ? request.getHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) : request.getMethod();
            if (!preflight && "GET".equals(method) && ONLINE_SOCKETS.contains(path)) {
                // WebSocket 握手由各站自己的 Origin 校验处理。
                return null;
            }
            if (PUBLIC.contains(method + " " + path)) {
                if (path.startsWith("/home/")) {
                    return homeCors;
                }
                if (path.startsWith("/cv/")) {
                    return cvCors;
                }
            }

            // 同源反代可能改写后端看到的 Host。允许本端请求继续执行，不添加跨域许可。
            WebSession side = WebSession.forPath(path);
            if (!preflight && side != null && sessionOrigins.get(side).equals(request.getHeader(HttpHeaders.ORIGIN))) {
                return null;
            }
            return denied;
        });
        // 3. 统一跨域拒绝响应的格式
        cors.setCorsProcessor(new DefaultCorsProcessor() {
            /**
             * 返回跨域请求被拒绝的 JSON 结果。
             */
            @Override
            protected void rejectRequest(ServerHttpResponse response) throws IOException {
                response.setStatusCode(HttpStatus.FORBIDDEN);
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                response.getHeaders().setCacheControl(HttpConstants.CACHE_NO_STORE);
                response.getBody().write(json.writeValueAsString(Result.error(ErrorCode.FORBIDDEN, RequestMessages.CORS_NOT_ALLOWED))
                        .getBytes(StandardCharsets.UTF_8));
                response.flush();
            }
        });

        // 4. 在鉴权前处理跨域，让合法预检免登录。
        FilterRegistrationBean<CorsFilter> filter = new FilterRegistrationBean<>(cors);
        filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return filter;
    }

    /** 只为指定公开站点放行查询和统计请求。 */
    private CorsConfiguration publicCors(String origin) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(origin));
        config.setAllowedMethods(List.of("GET", "POST"));
        config.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE));
        config.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER));
        config.setMaxAge(600L);
        return config;
    }

    /** 启动时校验网页端来源隔离，只有开发环境的回环地址可用不同端口区分。 */
    private void validateSessionOrigins(URI admin, URI blog) {
        // 1. 仅开发环境的回环地址允许使用明文连接
        boolean dev = environment.acceptsProfiles(Profiles.of("dev & !prd"));
        boolean localAdmin = dev && isLoopback(admin);
        boolean localBlog = dev && isLoopback(blog);
        if ((!localAdmin && !"https".equals(admin.getScheme())) || (!localBlog && !"https".equals(blog.getScheme()))) {
            throw new IllegalArgumentException("管理端和博客须使用HTTPS，dev允许回环HTTP");
        }
        // 2. 同主机仅允许本地开发时用端口区分
        if (admin.getHost().equals(blog.getHost())
                && !(localAdmin && localBlog && admin.getPort() != blog.getPort())) {
            throw new IllegalArgumentException("管理端和博客须使用不同主机名，dev回环地址可使用不同端口");
        }
    }

    /** 识别开发环境允许的本机地址。 */
    private boolean isLoopback(URI origin) {
        String host = origin.getHost();
        return host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("localhost") || host.endsWith(".localhost");
    }
}
