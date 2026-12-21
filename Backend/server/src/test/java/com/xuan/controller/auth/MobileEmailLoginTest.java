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

/** 检查手机邮箱登录的接口、验证码用途和会话签发。 */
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

    @Test
    void sendsAndConsumesAdminEmailCodeWithMobileCaptchas() throws Exception {
        SysUser user = SysUser.builder().userId(7L).username("owner").email(EMAIL).status(1).build();
        when(users.byEmail(EMAIL)).thenReturn(user);
        when(users.selectById(7L)).thenReturn(user);
        when(sessions.create(7L, clock.millis(), SessionUtils.MOBILE_EMAIL,
                SessionUtils.MOBILE_TIMEOUT_SECONDS)).thenReturn("mobile-test-token");

        mvc.perform(request("/mobile-admin/auth/email-code", "send-captcha", """
                        {"email":"OWNER@example.test"}
                        """))
                .andExpect(status().isOk());
        verify(captchas).verifyMobile("send-captcha", "000001");
        verify(emailCodes).sendEmail(EMAIL, ICaptchaService.ADMIN_LOGIN);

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

    @Test
    void rejectsInvalidCaptchaAndRemovedBrowserLogin() throws Exception {
        doThrow(new BusinessException(400, "CAPTCHA_INVALID", "图形验证码错误"))
                .when(captchas).verifyMobile("expired-captcha", "000001");
        MvcResult rejected = mvc.perform(request("/mobile-admin/auth/email-login", "expired-captcha", EMAIL_LOGIN))
                .andExpect(status().isBadRequest()).andReturn();
        assertEquals("CAPTCHA_INVALID", mapper.readTree(rejected.getResponse().getContentAsByteArray())
                .path("code").stringValue());
        mvc.perform(request("/mobile-admin/auth/login", "unused", """
                        {"code":"old-browser-code","codeVerifier":"old-verifier"}
                        """))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/admin/me/mobile-session-code")).andExpect(status().isNotFound());
        verifyNoInteractions(users, emailCodes, sessions);
    }

    @Test
    void recordsInvalidEmailCodeWithoutIssuingSession() throws Exception {
        when(users.byEmail(EMAIL))
                .thenReturn(SysUser.builder().userId(7L).email(EMAIL).status(1).build());
        doThrow(new BusinessException(400, "EMAIL_CODE_INVALID", "邮箱验证码已失效"))
                .when(emailCodes).verifyEmail(EMAIL, ICaptchaService.ADMIN_LOGIN, "012345");

        MvcResult rejected = mvc.perform(request("/mobile-admin/auth/email-login", "new-captcha", EMAIL_LOGIN))
                .andExpect(status().isBadRequest()).andReturn();
        assertEquals("EMAIL_CODE_INVALID", mapper.readTree(rejected.getResponse().getContentAsByteArray())
                .path("code").stringValue());
        verify(limits).loginFailed(any(HttpServletRequest.class), eq(EMAIL));
        verifyNoInteractions(sessions);
    }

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

    private static JsonMapper configuredMapper() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        return builder.build();
    }

    private static MockHttpServletRequestBuilder request(String path, String captchaId, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Captcha-Id", captchaId).header("X-Captcha-Code", "000001");
    }
}
