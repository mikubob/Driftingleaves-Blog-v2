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

/** 通过实际 MVC 绑定验证 OAuth、上传和 404 上报入口的错误响应。 */
class HttpEndpointTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private MockMvc mvc(Object... controllers) {
        return MockMvcBuilders.standaloneSetup(controllers)
                .setControllerAdvice(new GlobalExceptionHandler(mock(RateLimitConfiguration.class))).build();
    }

    @Test
    void acceptsOnlyGithubIssuerAndIgnoresProviderDescription() throws Exception {
        IAuthService auth = mock(IAuthService.class);
        MockMvc mvc = mvc(new AuthController(auth));
        String callback = "/blog/auth/oauth/GITHUB/callback";
        String issuer = "https://github.com/login/oauth";
        when(auth.callback(WebSession.BLOG, "GITHUB", "s", null, "denied", null)).thenReturn("/login");
        mvc.perform(get(callback).servletPath(callback).param("iss", issuer).param("state", "s")
                .param("error", "denied").param("error_description", "details")).andExpect(status().isSeeOther());
        invalid(mvc, get(callback).param("iss", "wrong"), MessageConstant.OAUTH_ISSUER_MISMATCH);
        invalid(mvc, get(callback.replace("GITHUB", "OTHER")).param("iss", issuer),
                MessageConstant.OAUTH_ISSUER_MISMATCH);
        invalid(mvc, get(callback).servletPath(callback).param("iss", issuer, issuer),
                MessageConstant.OAUTH_ISSUER_MISMATCH);
    }

    @Test
    void checksMultipartAtUploadEndpointsAndPreservesSizeError() throws Exception {
        MockMvc mvc = mvc(new FileController(null));
        invalid(mvc, multipart("/admin/files"), MessageConstant.UNREADABLE_UPLOAD);
        invalid(mvc, multipart("/admin/files").file("file", new byte[1]).file("file", new byte[1]),
                MessageConstant.INVALID_UPLOAD_REQUEST);
        invalid(mvc, multipart("/admin/files/display-images").file("file", new byte[1]).param("extra", "x"),
                MessageConstant.INVALID_UPLOAD_REQUEST);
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

    @Test
    void checksReportOriginAndRawInputBeforeCounting() throws Exception {
        RateLimitConfiguration limiter = mock(RateLimitConfiguration.class);
        PublicSiteProperties sites = new PublicSiteProperties();
        sites.setBlogBaseUrl("https://blog.example.com");
        sites.setAdminBaseUrl("https://admin.example.com");
        MockMvc mvc = mvc(new NotFoundController(limiter, new AuthProperties(), sites));
        String path = "/blog/security/not-found";
        String admin = "/admin/security/not-found";
        mvc.perform(post(path).servletPath(path).header("Origin", sites.getAdminBaseUrl()))
                .andExpect(status().isForbidden());
        invalid(mvc, post(path + "?x=1").servletPath(path).header("Origin", sites.getBlogBaseUrl()),
                MessageConstant.NOT_FOUND_REPORT_INPUT_NOT_ALLOWED);
        invalid(mvc, post(admin).servletPath(admin).header("Origin", sites.getAdminBaseUrl()).content("x"),
                MessageConstant.NOT_FOUND_REPORT_INPUT_NOT_ALLOWED);
        mvc.perform(post(admin).servletPath(admin).header("Origin", sites.getAdminBaseUrl())).andExpect(status().isOk());
        verify(limiter).recordNotFound("127.0.0.1");
    }

    @Test
    void setsSecurityHeadersOnNormalAndBlockedResponses() throws Exception {
        var limiter = mock(RateLimitConfiguration.class);
        var filter = new AccessBlockFilter(limiter, mock(IpBlockService.class), new AuthProperties(), json, Clock.systemUTC());
        var request = new MockHttpServletRequest("GET", "/admin/me");
        request.setServletPath("/admin/me");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"));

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

    @Test
    void limitsMissingRoutesBusinessResourcesAndContainerErrors() throws Exception {
        var limiter = spy(new RateLimitConfiguration(mock(StringRedisTemplate.class), new AuthProperties(),
                mock(SessionUtils.class)));
        doThrow(new BusinessException(403, ErrorCodeConstant.ACCESS_BLOCKED, "访问受限", 60))
                .when(limiter).recordNotFound("127.0.0.1");
        var advice = new GlobalExceptionHandler(limiter);
        var request = new MockHttpServletRequest("GET", "/missing");
        var missing = advice.missing(request);
        assertEquals(429, missing.getStatusCode().value());
        assertEquals("60", missing.getHeaders().getFirst("Retry-After"));
        var unavailable = new BusinessException(404, ErrorCodeConstant.NOT_FOUND, "找不到文章");
        assertEquals(429, advice.business(unavailable, request).getStatusCode().value());
        request.setMethod("OPTIONS");
        assertEquals(404, advice.missing(request).getStatusCode().value());

        var mvc = MockMvcBuilders.standaloneSetup(new HttpErrorController(limiter)).setControllerAdvice(advice).build();
        var response = mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404))
                .andExpect(status().isTooManyRequests()).andReturn().getResponse();
        assertEquals("60", response.getHeader("Retry-After"));
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500))
                .andExpect(status().isInternalServerError());
    }

    private void invalid(MockMvc mvc, RequestBuilder request, String message) throws Exception {
        var response = mvc.perform(request).andExpect(status().isBadRequest()).andReturn().getResponse();
        var body = json.readTree(response.getContentAsByteArray());
        assertEquals(ErrorCodeConstant.VALIDATION_ERROR, body.path("code").stringValue());
        assertEquals(message, body.path("msg").stringValue());
    }
}
