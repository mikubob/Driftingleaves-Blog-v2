package com.xuan.controller.auth;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.config.WebMvcConfiguration;
import com.xuan.entity.SysUser;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.handler.GlobalExceptionHandler;
import com.xuan.mapper.UserMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.service.ICaptchaService;
import com.xuan.service.impl.AuthServiceImpl;
import com.xuan.service.impl.UserServiceImpl;
import com.xuan.utils.IpLocationResolver;
import com.xuan.utils.SessionUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 手机后台邮箱登录测试类 - 验证移动端管理认证接口的验证码校验、权限核对与会话签发行为
 * 覆盖发送并核销管理端邮箱验证码、签发移动端 Bearer 会话且不写 Cookie、图形验证码与已下线旧登录路由拦截，以及邮箱验证码失败计数等场景
 */
class MobileEmailLoginTest {

    private static final String EMAIL = "owner@example.test";
    private static final String EMAIL_LOGIN = """
            {"email":"OWNER@example.test","emailCode":"012345"}
            """;

    private final UserMapper users = mock(UserMapper.class);
    private final AuthorizationProvider authorization = mock(AuthorizationProvider.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final RateLimitConfiguration limits = mock(RateLimitConfiguration.class);
    private final ICaptchaService emailCodes = mock(ICaptchaService.class);
    private final ICaptchaService captchas = mock(ICaptchaService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final JsonMapper mapper = configuredMapper();
    private final MockMvc mvc = mvc();

    /**
     * 验证移动端先后完成图形验证码校验、管理端登录邮件发送、邮箱验证码核销并签发无 Cookie 的移动会话
     */
    @Test
    void sendsAndConsumesAdminEmailCodeWithMobileCaptchas() throws Exception {
        // 1. 配置启用状态的管理员账号与会话签发替身
        SysUser user = SysUser.builder().userId(7L).username("owner").email(EMAIL).status(1).build();
        when(users.byEmail(EMAIL)).thenReturn(user);
        when(users.selectById(7L)).thenReturn(user);
        when(sessions.create(7L, clock.millis(), SessionUtils.MOBILE_EMAIL,
                SessionUtils.MOBILE_TIMEOUT_SECONDS)).thenReturn("mobile-test-token");

        // 2. 发送管理端邮箱验证码，验证移动端图形验证码核验及邮件用途
        mvc.perform(request("/mobile-admin/auth/email-code", "send-captcha", """
                        {"email":"OWNER@example.test"}
                        """))
                .andExpect(status().isOk());
        verify(captchas).verifyMobile("send-captcha", "000001");
        verify(emailCodes).sendEmail(EMAIL, ICaptchaService.ADMIN_LOGIN);

        // 3. 提交邮箱验证码登录，校验防缓存头、无 Set-Cookie、返回令牌有效期及两次后台入口权限校验
        MvcResult signedIn = mvc.perform(request("/mobile-admin/auth/email-login", "login-captcha", EMAIL_LOGIN))
                .andExpect(status().isOk()).andReturn();
        assertEquals("no-store", signedIn.getResponse().getHeader("Cache-Control"));
        assertNull(signedIn.getResponse().getHeader("Set-Cookie"));
        JsonNode session = mapper.readTree(signedIn.getResponse().getContentAsByteArray()).path("data");
        assertEquals("mobile-test-token", session.path("token").stringValue());
        assertEquals(604800, session.path("expiresIn").asInt());
        verify(captchas).verifyMobile("login-captcha", "000001");
        verify(emailCodes).verifyEmail(EMAIL, ICaptchaService.ADMIN_LOGIN, "012345");
        verify(authorization, times(2)).requireScope(7L, "admin:access");
    }

    /**
     * 验证图形验证码无效与已移除的浏览器交换登录路由均被前置拦截，不触发用户、邮件或会话调用
     */
    @Test
    void rejectsInvalidCaptchaAndRemovedBrowserLogin() throws Exception {
        // 1. 模拟移动端图形验证码校验失败并核对 400 错误码
        doThrow(new BusinessException(400, "CAPTCHA_INVALID", "图形验证码错误"))
                .when(captchas).verifyMobile("expired-captcha", "000001");
        MvcResult rejected = mvc.perform(request("/mobile-admin/auth/email-login", "expired-captcha", EMAIL_LOGIN))
                .andExpect(status().isBadRequest()).andReturn();
        assertEquals("CAPTCHA_INVALID", mapper.readTree(rejected.getResponse().getContentAsByteArray())
                .path("code").stringValue());

        // 2. 验证旧版移动端码交换请求参数不匹配与已删除会话码接口返回 404，且未访问底层依赖
        mvc.perform(request("/mobile-admin/auth/login", "unused", """
                        {"code":"old-browser-code","codeVerifier":"old-verifier"}
                        """))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/admin/me/mobile-session-code")).andExpect(status().isNotFound());
        verifyNoInteractions(users, emailCodes, sessions);
    }

    /**
     * 验证邮箱验证码失效时记录登录失败限流次数且不签发登录会话
     */
    @Test
    void recordsInvalidEmailCodeWithoutIssuingSession() throws Exception {
        // 1. 配置账号存在但邮箱验证码核销失败
        when(users.byEmail(EMAIL))
                .thenReturn(SysUser.builder().userId(7L).email(EMAIL).status(1).build());
        doThrow(new BusinessException(400, "EMAIL_CODE_INVALID", "邮箱验证码已失效"))
                .when(emailCodes).verifyEmail(EMAIL, ICaptchaService.ADMIN_LOGIN, "012345");

        // 2. 发起登录并验证返回 400、累计邮箱维度失败次数且不创建会话
        MvcResult rejected = mvc.perform(request("/mobile-admin/auth/email-login", "new-captcha", EMAIL_LOGIN))
                .andExpect(status().isBadRequest()).andReturn();
        assertEquals("EMAIL_CODE_INVALID", mapper.readTree(rejected.getResponse().getContentAsByteArray())
                .path("code").stringValue());
        verify(limits).loginFailed(any(HttpServletRequest.class), eq(EMAIL));
        verifyNoInteractions(sessions);
    }

    /**
     * 组装真实认证控制器、认证服务与用户服务的独立 MockMvc 环境
     *
     * @return 配置了全局异常处理与 JSON 转换器的 MockMvc 实例
     */
    private MockMvc mvc() {
        UserServiceImpl userService = new UserServiceImpl(users, null, null, null, authorization,
                null, null, sessions, null, clock, emailCodes, limits, new AuthProperties(),
                mock(IpLocationResolver.class), null, null);
        AuthServiceImpl authService = new AuthServiceImpl(userService, null, null, sessions, limits, captchas);
        return MockMvcBuilders.standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler(mock(RateLimitConfiguration.class)))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }

    /**
     * 构建应用了 WebMvcConfiguration 定制规则的 JSON 映射器
     *
     * @return 配置完成的 JsonMapper
     */
    private static JsonMapper configuredMapper() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        return builder.build();
    }

    /**
     * 构造携带移动端图形验证码请求头的 JSON POST 请求
     *
     * @param path      请求路径
     * @param captchaId 图形验证码标识
     * @param body      JSON 请求体
     * @return 组装完成的 MockMvc 请求构造器
     */
    private static MockHttpServletRequestBuilder request(String path, String captchaId, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Captcha-Id", captchaId).header("X-Captcha-Code", "000001");
    }
}
