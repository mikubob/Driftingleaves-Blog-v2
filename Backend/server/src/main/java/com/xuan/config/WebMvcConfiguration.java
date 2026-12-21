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

/** 限定 Home 和 CV 的公开跨域请求，保持两个网页登录站点的来源隔离。 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfiguration {

    private final PublicSiteProperties sites;
    private final Environment environment;

    /** Home、CV 仅允许各自公开接口跨域，WebSocket 握手由专用拦截器校验来源。 */
    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilter() {
        String admin = sites.origin("admin");
        String blog = sites.origin("blog");
        validateSessionOrigins(URI.create(admin), URI.create(blog));
        Map<WebSession, String> origins = Map.of(WebSession.ADMIN, admin, WebSession.BLOG, blog);
        CorsConfiguration home = publicCors(sites.origin("home"));
        CorsConfiguration cv = publicCors(sites.origin("cv"));
        CorsConfiguration denied = new CorsConfiguration();
        CorsFilter cors = new CorsFilter(request -> {
            String path = request.getServletPath();
            boolean preflight = CorsUtils.isPreFlightRequest(request);
            String method = preflight ? request.getHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) : request.getMethod();
            if (path.matches("/(home|cv|blog)/ws/online")) {
                return !preflight && "GET".equals(method) ? null : denied;
            }
            WebSession side = WebSession.forPath(path);
            if (side != null) {
                // 同源反代可能改写 Host，不对网页端签发跨域许可。
                return !preflight && origins.get(side).equals(request.getHeader(HttpHeaders.ORIGIN)) ? null : denied;
            }
            if (path.startsWith("/home/") && AuthConfiguration.isPublic(method, path)) {
                return home;
            }
            return path.startsWith("/cv/") && AuthConfiguration.isPublic(method, path) ? cv : denied;
        });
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
        // 仅开发环境的回环地址允许使用明文连接
        boolean dev = environment.acceptsProfiles(Profiles.of("dev & !prd"));
        boolean localAdmin = dev && isLoopback(admin);
        boolean localBlog = dev && isLoopback(blog);
        if ((!localAdmin && !"https".equals(admin.getScheme())) || (!localBlog && !"https".equals(blog.getScheme()))) {
            throw new IllegalArgumentException("管理端和博客须使用HTTPS，dev允许回环HTTP");
        }
        // 同主机仅允许本地开发时用端口区分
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

    /** 加载通用和表单专用校验提示，数值及长度仍由校验器填入。 */
    @Bean
    public ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename(ValidationMessages.class.getName());
        return source;
    }

    /** 数据库存储 UTC 时间，大整数转成字符串以避免浏览器丢失精度。 */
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
