package com.xuan.handler;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.context.WebSession;
import com.xuan.controller.admin.FileController;
import com.xuan.controller.auth.AuthController;
import com.xuan.controller.common.NotFoundController;
import com.xuan.exception.BusinessException;
import com.xuan.filter.AccessBlockFilter;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IAuthService;
import com.xuan.service.impl.IpBlockService;
import com.xuan.utils.SessionUtils;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 入口边界测试类 - 验证 OAuth 回调、文件上传、404 上报、安全响应头与异常限流联动行为
 * 覆盖 GitHub Issuer 校验、Multipart 结构与请求体超限 413 拦截、404 上报来源与空体校验、安全过滤器响应头以及 404/容器错误触发限流等场景
 */
class HttpEndpointTest {

    private final JsonMapper json = JsonMapper.builder().build();

    /**
     * 组装挂接全局异常处理器的独立 MockMvc 测试实例
     *
     * @param controllers 待测试控制器实例数组
     * @return MockMvc 实例
     */
    private MockMvc mvc(Object... controllers) {
        return MockMvcBuilders.standaloneSetup(controllers)
                .setControllerAdvice(new GlobalExceptionHandler(mock(RateLimitConfiguration.class))).build();
    }

    /**
     * 验证 OAuth 回调仅接受合法 GitHub Issuer、忽略上游错误描述并拦截非法或重复 iss 参数
     */
    @Test
    void acceptsOnlyGithubIssuerAndIgnoresProviderDescription() throws Exception {
        // 1. 准备认证服务替身并验证合法 GitHub Issuer 回调返回 303 重定向
        IAuthService auth = mock(IAuthService.class);
        MockMvc mvc = mvc(new AuthController(auth));
        String callback = "/blog/auth/oauth/GITHUB/callback";
        String issuer = "https://github.com/login/oauth";
        when(auth.callback(WebSession.BLOG, "GITHUB", "s", null, "denied", null)).thenReturn("/login");
        mvc.perform(get(callback).servletPath(callback).param("iss", issuer).param("state", "s")
                .param("error", "denied").param("error_description", "details")).andExpect(status().isSeeOther());

        // 2. 验证错误 Issuer、非 GitHub 平台带 Issuer 及重复 iss 参数均返回 400 校验错误
        invalid(mvc, get(callback).param("iss", "wrong"), MessageConstant.OAUTH_ISSUER_MISMATCH);
        invalid(mvc, get(callback.replace("GITHUB", "OTHER")).param("iss", issuer),
                MessageConstant.OAUTH_ISSUER_MISMATCH);
        invalid(mvc, get(callback).servletPath(callback).param("iss", issuer, issuer),
                MessageConstant.OAUTH_ISSUER_MISMATCH);
    }

    /**
     * 验证上传接口拦截缺失文件、多文件与多余参数请求，并保留超长请求体的 413 响应状态
     */
    @Test
    void checksMultipartAtUploadEndpointsAndPreservesSizeError() throws Exception {
        // 1. 验证缺文件、多文件及携带额外表单参数的 Multipart 请求返回 400
        MockMvc mvc = mvc(new FileController(null));
        invalid(mvc, multipart("/admin/files"), MessageConstant.UNREADABLE_UPLOAD);
        invalid(mvc, multipart("/admin/files").file("file", new byte[1]).file("file", new byte[1]),
                MessageConstant.INVALID_UPLOAD_REQUEST);
        invalid(mvc, multipart("/admin/files/display-images").file("file", new byte[1]).param("extra", "x"),
                MessageConstant.INVALID_UPLOAD_REQUEST);

        // 2. 验证超过总上传请求体上限时返回 413 PAYLOAD_TOO_LARGE
        var oversized = new MockMultipartHttpServletRequest() {
            @Override
            public long getContentLengthLong() {
                return HttpConstant.MAX_UPLOAD_REQUEST_BYTES + 1;
            }
        };
        BusinessException error = assertThrows(BusinessException.class,
                () -> new FileController(null).upload(null, null, oversized));
        assertEquals(413, error.getStatus());
        assertEquals(ErrorCodeConstant.PAYLOAD_TOO_LARGE, error.getCode());
    }

    /**
     * 验证前端 404 安全上报入口先校验同站 Origin 且不允许附带查询串或请求体，再执行 IP 计数
     */
    @Test
    void checksReportOriginAndRawInputBeforeCounting() throws Exception {
        // 1. 初始化站点配置与 404 上报控制器 MockMvc
        RateLimitConfiguration limiter = mock(RateLimitConfiguration.class);
        PublicSiteProperties sites = new PublicSiteProperties();
        sites.setBlogBaseUrl("https://blog.example.com");
        sites.setAdminBaseUrl("https://admin.example.com");
        MockMvc mvc = mvc(new NotFoundController(limiter, new AuthProperties(), sites));
        String path = "/blog/security/not-found";
        String admin = "/admin/security/not-found";

        // 2. 验证跨站 Origin 返回 403，带查询参数或正文内容返回 400
        mvc.perform(post(path).servletPath(path).header("Origin", sites.getAdminBaseUrl()))
                .andExpect(status().isForbidden());
        invalid(mvc, post(path + "?x=1").servletPath(path).header("Origin", sites.getBlogBaseUrl()),
                MessageConstant.NOT_FOUND_REPORT_INPUT_NOT_ALLOWED);
        invalid(mvc, post(admin).servletPath(admin).header("Origin", sites.getAdminBaseUrl()).content("x"),
                MessageConstant.NOT_FOUND_REPORT_INPUT_NOT_ALLOWED);

        // 3. 验证合法空体同站上报返回 200 并触发一次 404 计数
        mvc.perform(post(admin).servletPath(admin).header("Origin", sites.getAdminBaseUrl())).andExpect(status().isOk());
        verify(limiter).recordNotFound("127.0.0.1");
    }

    /**
     * 验证访问封禁过滤器在正常放行与 403 封禁拦截时均写入防缓存与 Referrer 安全头及 Retry-After
     */
    @Test
    void setsSecurityHeadersOnNormalAndBlockedResponses() throws Exception {
        // 1. 验证正常请求放行时写入 Cache-Control 与 Referrer-Policy 安全头
        var limiter = mock(RateLimitConfiguration.class);
        var filter = new AccessBlockFilter(limiter, mock(IpBlockService.class), new AuthProperties(), json, Clock.systemUTC());
        var request = new MockHttpServletRequest("GET", "/admin/me");
        request.setServletPath("/admin/me");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"));

        // 2. 模拟 IP 已被封禁，验证返回 403、Retry-After、安全头与 ACCESS_BLOCKED 响应体
        doThrow(new BusinessException(403, ErrorCodeConstant.ACCESS_BLOCKED, "访问受限", 60))
                .when(limiter).checkBlocked("127.0.0.1");
        response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals(403, response.getStatus());
        assertEquals("60", response.getHeader("Retry-After"));
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"));
        assertEquals("ACCESS_BLOCKED", json.readTree(response.getContentAsByteArray()).path("code").stringValue());
    }

    /**
     * 验证缺失路由、业务 404 与容器 /error 404 均触发 404 封禁计数并转为 429，同时跳过 OPTIONS 与 500
     */
    @Test
    void limitsMissingRoutesBusinessResourcesAndContainerErrors() throws Exception {
        // 1. 构造触发 404 封禁阈值的限流器替身与全局异常处理器
        var limiter = spy(new RateLimitConfiguration(mock(StringRedisTemplate.class), new AuthProperties(),
                mock(SessionUtils.class)));
        doThrow(new BusinessException(403, ErrorCodeConstant.ACCESS_BLOCKED, "访问受限", 60))
                .when(limiter).recordNotFound("127.0.0.1");
        var advice = new GlobalExceptionHandler(limiter);
        var request = new MockHttpServletRequest("GET", "/missing");

        // 2. 验证 GET 缺失路由与业务 404 均升级为 429 带 Retry-After，OPTIONS 预检保持 404
        var missing = advice.missing(request);
        assertEquals(429, missing.getStatusCode().value());
        assertEquals("60", missing.getHeaders().getFirst("Retry-After"));
        var unavailable = new BusinessException(404, ErrorCodeConstant.NOT_FOUND, "找不到文章");
        assertEquals(429, advice.business(unavailable, request).getStatusCode().value());
        request.setMethod("OPTIONS");
        assertEquals(404, advice.missing(request).getStatusCode().value());

        // 3. 验证容器 /error 端点对 404 转为 429 并附带 Retry-After，对 500 保持 500 响应
        var mvc = MockMvcBuilders.standaloneSetup(new HttpErrorController(limiter)).setControllerAdvice(advice).build();
        var response = mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404))
                .andExpect(status().isTooManyRequests()).andReturn().getResponse();
        assertEquals("60", response.getHeader("Retry-After"));
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500))
                .andExpect(status().isInternalServerError());
    }

    /**
     * 断言请求返回 400 VALIDATION_ERROR 且错误提示与预期完全一致
     *
     * @param mvc     MockMvc 实例
     * @param request 待执行的请求构造器
     * @param message 预期返回的错误提示文案
     */
    private void invalid(MockMvc mvc, RequestBuilder request, String message) throws Exception {
        var response = mvc.perform(request).andExpect(status().isBadRequest()).andReturn().getResponse();
        var body = json.readTree(response.getContentAsByteArray());
        assertEquals(ErrorCodeConstant.VALIDATION_ERROR, body.path("code").stringValue());
        assertEquals(message, body.path("msg").stringValue());
    }
}
