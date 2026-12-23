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

/**
 * 认证与鉴权配置类 - 负责按站点路由隔离会话、校验请求身份与管理后台入口权限
 * 结合 Sa-Token 拦截器在 MVC 控制器执行前完成：移动端 Bearer 鉴权、网页端同源 Origin 校验、会话加载、预期用户防串号校验与后台入口权限检查，随后交由 Sa-Token 注解鉴权。
 */
@Configuration
@RequiredArgsConstructor
public class AuthConfiguration implements WebMvcConfigurer {

    /**
     * 用户服务，用于解析并校验当前登录用户状态
     */
    private final IUserService userService;

    /**
     * 会话管理工具类，用于校验管理端与移动端认证状态
     */
    private final SessionUtils sessionUtils;

    /**
     * 第三方 OAuth 平台配置校验组件
     */
    private final OAuthConfiguration oauthConfiguration;

    /**
     * 公开站点域名配置，用于校验跨域来源与防 CSRF
     */
    private final PublicSiteProperties sites;

    /**
     * 定制 Sa-Token 逻辑实例，限制仅读取本次请求显式选定的令牌
     * 避免 Sa-Token 自动从默认请求头或全局 Cookie 中混读跨站点令牌。
     *
     * @return 自定义令牌读取策略的 Sa-Token 逻辑对象
     */
    @Bean
    public StpLogic webStpLogic() {
        return new StpLogic(StpUtil.TYPE) {
            /**
             * 仅从本次请求上下文存储中提取已由拦截器载入的令牌值
             *
             * @return 当前请求绑定的会话令牌；未绑定时返回 null
             */
            @Override
            public String getTokenValueNotCut() {
                Object token = SaHolder.getStorage().get(splicingKeyJustCreatedSave());
                return token instanceof String value ? value : null;
            }
        };
    }

    /**
     * 注册认证与权限拦截器
     * 放行错误分发请求与 CORS 预检请求，其余请求先执行自定义站点守卫，再进入 Sa-Token 注解鉴权。
     *
     * @param registry Spring MVC 拦截器注册表
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor() {
            /**
             * 请求前置拦截处理
             *
             * @param request HTTP 请求对象
             * @param response HTTP 响应对象
             * @param handler 命中的处理器对象
             * @return 校验通过返回 true，放行至后续链路
             * @throws Exception 鉴权失败或拦截器执行异常
             */
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws Exception {
                // 1. 放行错误页内部转发与浏览器 OPTIONS 预检请求
                if (request.getDispatcherType() == DispatcherType.ERROR || "OPTIONS".equals(request.getMethod())) {
                    return true;
                }
                // 2. 执行站点隔离与身份前置校验，通过后再执行 Sa-Token 注解鉴权
                guard(request, handler);
                return super.preHandle(request, response, handler);
            }
        });
    }

    /**
     * 执行按站点与终端隔离的请求认证守卫
     * 此时 MVC 已按路径与 HTTP 方法匹配到目标控制器：移动端可共享后台业务及个人设置接口，但不共享网页端认证入口。
     *
     * @param request 当前 HTTP 请求
     * @param handler MVC 匹配到的处理器对象
     */
    void guard(HttpServletRequest request, Object handler) {
        // 1. 提取请求方法、路径、预期用户头，并判断是否为写操作及移动端共享后台接口
        String method = request.getMethod();
        String path = request.getServletPath();
        String expected = request.getHeader(WebSession.EXPECTED_USER);
        boolean write = !"GET".equals(method) && !"HEAD".equals(method);
        boolean shared = handler instanceof HandlerMethod && !"HEAD".equals(method)
                && request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String route
                && route.startsWith("/admin/") && !route.startsWith("/admin/auth/") && !route.startsWith("/admin/security/");

        // 2. 移动端专属接口或携带 Authorization 头的共享后台接口，走移动端 Bearer 守卫
        if (path.startsWith("/mobile-admin/") || shared && request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
            if (!isPublic(method, path)) {
                guardMobile(request, write, expected);
            }
            return;
        }

        // 3. 网页端写请求（匿名安全上报/订阅确认除外）强制校验同源 Origin，防止跨站请求伪造
        WebSession side = WebSession.forPath(path);
        if (side != null && write && !anonymousWrite(method, path)) {
            side.verifyOrigin(request, sites);
        }

        // 4. OAuth 回调接口拦截 HEAD 探测并校验对应第三方平台已启用
        if (path.matches("/(admin|blog)/auth/oauth/[^/]+/callback")) {
            if ("HEAD".equals(method)) {
                throw new BusinessException(405, ErrorCodeConstant.METHOD_NOT_ALLOWED, MessageConstant.METHOD_NOT_ALLOWED);
            }
            oauthConfiguration.requireEnabled(path.split("/")[4]);
            return;
        }

        // 5. 按接口公开性与可选登录规则，将对应站点的登录 Cookie 载入本次请求存储
        boolean optional = expected != null && optionalSession(method, path);
        boolean logout = "POST".equals(method) && path.endsWith("/auth/logout");
        boolean anonymous = isPublic(method, path) && !optional;
        if (side != null && (!anonymous || logout || path.endsWith("/auth/oauth/exchange"))) {
            side.load(request, logout);
        }
        if (anonymous) {
            return;
        }

        // 6. OAuth 授权发起接口仅检查平台开关，不强制登录态
        if ("POST".equals(method) && path.matches("/(admin|blog)/auth/oauth/[^/]+/authorize")) {
            oauthConfiguration.requireEnabled(path.split("/")[4]);
            return;
        }

        // 7. 校验登录用户有效性，写操作或显式声明预期账号时防串号校验
        long userId = userService.requireCurrent();
        if (side != null && (write || expected != null)) {
            WebSession.requireExpectedUser(expected, userId);
        }

        // 8. 管理端接口额外要求后台会话态，非本人资料及认证路径需具备后台访问基础权限
        if (side == WebSession.ADMIN) {
            sessionUtils.requireAdminAuthentication();
            if (!path.equals("/admin/me") && !path.startsWith("/admin/me/") && !path.startsWith("/admin/auth/")) {
                StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS);
            }
        }
    }

    /**
     * 校验移动端后台请求的 Bearer 令牌与访问权限
     * 严禁移动端请求头与网页端登录 Cookie 混用，防止凭据混淆。
     *
     * @param request 当前 HTTP 请求
     * @param write 是否为写操作请求
     * @param expected 客户端声明的预期登录用户 ID 请求头
     */
    private void guardMobile(HttpServletRequest request, boolean write, String expected) {
        // 1. 禁止同时携带 Authorization 请求头与网页端登录 Cookie
        List<String> headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (!headers.isEmpty() && WebSession.hasLoginCookie(request)) {
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MIXED_CREDENTIALS);
        }

        // 2. 仅接受唯一一个 Bearer 令牌头，且格式必须符合移动端令牌前缀规范
        if (headers.size() == 1 && headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = headers.getFirst().substring(7);
            if (SessionUtils.isMobileToken(token)) {
                StpUtil.getStpLogic().setTokenValueToStorage(token);
            }
        }

        // 3. 校验当前用户状态、移动端会话标记、后台基础访问权限与预期用户一致性
        long userId = userService.requireCurrent();
        sessionUtils.requireMobileAuthentication();
        StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS);
        if (write || expected != null) {
            WebSession.requireExpectedUser(expected, userId);
        }
    }

    /**
     * 判断是否为允许匿名提交的特殊写接口（如 404 安全上报与 RSS 邮件订阅确认/退订）
     *
     * @param method HTTP 请求方法
     * @param path 请求 Servlet 路径
     * @return 允许匿名写入返回 true，否则返回 false
     */
    private static boolean anonymousWrite(String method, String path) {
        return "POST".equals(method) && (path.matches("/(admin|blog)/security/not-found")
                || path.equals("/blog/rss-subscriptions/confirm")
                || path.equals("/blog/rss-subscriptions/unsubscribe"));
    }

    /**
     * 判断指定 HTTP 方法与路径是否属于公开免登录接口
     * 同时供 CORS 过滤器判断公开站点跨域放行范围。
     *
     * @param method HTTP 请求方法
     * @param path 请求 Servlet 路径
     * @return 属于公开接口返回 true，需要登录返回 false
     */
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

    /**
     * 判断公开接口是否支持在前端显式传递预期账号头时按登录身份执行
     *
     * @param method HTTP 请求方法
     * @param path 请求 Servlet 路径
     * @return 支持可选登录态返回 true，否则返回 false
     */
    private static boolean optionalSession(String method, String path) {
        return ("GET".equals(method) && (path.equals("/blog/messages") || path.matches("/blog/articles/[^/]+/comments")))
                || ("POST".equals(method) && path.matches("/blog/analytics/(page-views|online/tickets)"));
    }

    /**
     * 注册 BCrypt 密码编码器 Bean
     * 哈希计算强度从认证配置属性读取，平衡密码安全性与登录接口性能。
     *
     * @param properties 认证安全配置属性
     * @return BCrypt 密码编码器实例
     */
    @Bean
    public static BCryptPasswordEncoder passwordEncoder(AuthProperties properties) {
        return new BCryptPasswordEncoder(properties.getBcryptStrength());
    }
}
