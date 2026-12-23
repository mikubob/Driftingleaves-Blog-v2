package com.xuan.config;

import com.xuan.constant.ValidationMessages;
import com.xuan.context.WebSession;
import com.xuan.properties.PublicSiteProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigInteger;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Web MVC 与序列化配置类 - 负责配置站点跨域隔离策略、参数校验消息源及全局 JSON 序列化规则
 * 仅允许 Home 与 CV 站点跨域调用各自的公开接口，严格保持管理端与博客端两个网页登录站点的同源隔离；统一将大整数序列化为字符串并将时间格式化为 UTC ISO-8601。
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfiguration {

    /**
     * 各公开与管理站点的来源域名配置
     */
    private final PublicSiteProperties sites;

    /**
     * Spring 运行环境，用于判断是否处于允许本地回环 HTTP 的 dev 环境
     */
    private final Environment environment;

    /**
     * 注册前置 CORS 跨域过滤器 Bean
     * 仅对 Home、CV 公开接口签发对应来源跨域头；管理端与博客端不签发跨域许可，WebSocket 握手交由专用拦截器校验来源。
     *
     * @return 按高优先级注册的 CORS 过滤器 Bean
     */
    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilter() {
        // 1. 启动时强制校验管理端与博客端来源域名与 HTTPS 隔离规则
        String admin = sites.origin("admin");
        String blog = sites.origin("blog");
        validateSessionOrigins(URI.create(admin), URI.create(blog));
        Map<WebSession, String> origins = Map.of(WebSession.ADMIN, admin, WebSession.BLOG, blog);
        CorsConfiguration home = publicCors(sites.origin("home"));
        CorsConfiguration cv = publicCors(sites.origin("cv"));
        CorsConfiguration denied = new CorsConfiguration();

        // 2. 按请求路径与方法动态分派 CORS 规则，其余未匹配路径一律拒绝跨域
        CorsFilter cors = new CorsFilter(request -> {
            String path = request.getServletPath();
            boolean preflight = CorsUtils.isPreFlightRequest(request);
            String method = preflight ? request.getHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) : request.getMethod();
            if (path.matches("/(home|cv|blog)/ws/online")) {
                return !preflight && "GET".equals(method) ? null : denied;
            }
            WebSession side = WebSession.forPath(path);
            if (side != null) {
                // 同源反向代理可能改写 Host，这里仅放行同源直达请求且绝不对网页登录端签发 CORS 允许头
                return !preflight && origins.get(side).equals(request.getHeader(HttpHeaders.ORIGIN)) ? null : denied;
            }
            if (path.startsWith("/home/") && AuthConfiguration.isPublic(method, path)) {
                return home;
            }
            return path.startsWith("/cv/") && AuthConfiguration.isPublic(method, path) ? cv : denied;
        });

        // 3. 以高优先级注册过滤器，确保早于认证与业务过滤器拦截非法跨域预检
        FilterRegistrationBean<CorsFilter> filter = new FilterRegistrationBean<>(cors);
        filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return filter;
    }

    /**
     * 构造单个公开站点的最小权限 CORS 配置
     * 仅允许指定来源发起 GET/POST 查询与统计请求，并暴露 Retry-After 限流响应头。
     *
     * @param origin 允许跨域的公开站点来源
     * @return 对应站点的 CORS 配置对象
     */
    private CorsConfiguration publicCors(String origin) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(origin));
        config.setAllowedMethods(List.of("GET", "POST"));
        config.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE));
        config.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER));
        config.setMaxAge(600L);
        return config;
    }

    /**
     * 启动时校验管理端与博客端的来源安全隔离约束
     * 生产环境强制要求两端均为 HTTPS 且使用不同主机名，仅 dev 环境下允许本机回环地址使用 HTTP 及不同端口区分。
     *
     * @param admin 管理端来源 URI
     * @param blog 博客端来源 URI
     */
    private void validateSessionOrigins(URI admin, URI blog) {
        // 1. 校验协议：除 dev 环境下的本机回环地址外，两端均须使用 HTTPS
        boolean dev = environment.acceptsProfiles(Profiles.of("dev & !prd"));
        boolean localAdmin = dev && isLoopback(admin);
        boolean localBlog = dev && isLoopback(blog);
        if ((!localAdmin && !"https".equals(admin.getScheme())) || (!localBlog && !"https".equals(blog.getScheme()))) {
            throw new IllegalArgumentException("管理端和博客须使用HTTPS，dev允许回环HTTP");
        }

        // 2. 校验主机隔离：防止两端共享同域名导致 Cookie 作用域冲突，本地开发允许不同端口区分
        if (admin.getHost().equals(blog.getHost())
                && !(localAdmin && localBlog && admin.getPort() != blog.getPort())) {
            throw new IllegalArgumentException("管理端和博客须使用不同主机名，dev回环地址可使用不同端口");
        }
    }

    /**
     * 判断指定来源 URI 是否为本地开发允许的回环地址
     *
     * @param origin 待判断的来源 URI
     * @return 属于本机回环地址返回 true，否则返回 false
     */
    private boolean isLoopback(URI origin) {
        String host = origin.getHost();
        return host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("localhost") || host.endsWith(".localhost");
    }

    /**
     * 注册校验错误文案资源包消息源 Bean
     * 加载通用及表单专用校验提示，具体长度与数值占位符仍由 Bean Validation 校验器动态填入。
     *
     * @return 配置了校验消息基名的消息源实例
     */
    @Bean
    public ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename(ValidationMessages.class.getName());
        return source;
    }

    /**
     * 定制 Web 层 Jackson 3 JSON 序列化规则
     * 将 Long/BigInteger 转为字符串防止前端 JavaScript 丢失 53 位以上精度，并将 LocalDateTime 统一序列化为带 Z 后缀的 UTC ISO 时间字符串。
     *
     * @return Jackson JsonMapper 构建定制器
     */
    @Bean
    public JsonMapperBuilderCustomizer webJsonCustomizer() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(Long.class, ToStringSerializer.instance);
        module.addSerializer(BigInteger.class, ToStringSerializer.instance);
        module.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(
                DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'")));
        return builder -> builder.addModule(module);
    }
}
