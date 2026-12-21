package com.xuan.config;

import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.xuan.constant.AuthConstant;
import com.xuan.context.WebSession;
import com.xuan.controller.admin.FileController;
import com.xuan.exception.BusinessException;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IUserService;
import com.xuan.utils.SessionUtils;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 核对站点隔离、公开接口和共享后台的凭据选择。 */
class AuthConfigurationTest {

    private final PublicSiteProperties sites = new PublicSiteProperties();
    private final IUserService users = mock(IUserService.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthConfiguration config = new AuthConfiguration(users, sessions, mock(OAuthConfiguration.class), sites);
    private HandlerMethod handler;

    @BeforeEach
    void setUp() throws Exception {
        sites.setAdminBaseUrl("https://admin.example.test");
        sites.setBlogBaseUrl("https://blog.example.test");
        sites.setHomeBaseUrl("https://home.example.test");
        sites.setCvBaseUrl("https://cv.example.test");
        handler = new HandlerMethod(new FileController(null), "audioMetadata", String.class);
        when(users.requireCurrent()).thenReturn(7L);
    }

    @Test
    void publicSubscriptionLinksDoNotOpenAccountOperations() {
        assertTrue(AuthConfiguration.isPublic("POST", "/blog/rss-subscriptions/confirm"));
        assertTrue(AuthConfiguration.isPublic("GET", "/blog/rss-subscriptions/confirm"));
        assertTrue(AuthConfiguration.isPublic("POST", "/blog/rss-subscriptions/unsubscribe"));
        assertFalse(AuthConfiguration.isPublic("GET", "/blog/rss-subscriptions/unsubscribe"));
        assertFalse(AuthConfiguration.isPublic("PUT", "/blog/me/rss-subscription"));
        assertFalse(AuthConfiguration.isPublic("DELETE", "/blog/me/rss-subscription"));
        assertFalse(AuthConfiguration.isPublic("GET", "/blog/me/rss-subscription"));
    }

    @Test
    void distinguishesPublicReadsFromAccountAndWriteOperations() {
        for (String site : new String[]{"home", "blog", "cv"}) {
            assertTrue(AuthConfiguration.isPublic("POST", "/" + site + "/analytics/online/tickets"));
            assertTrue(AuthConfiguration.isPublic("GET", "/" + site + "/ws/online"));
        }
        assertTrue(AuthConfiguration.isPublic("POST", "/blog/auth/register"));
        assertFalse(AuthConfiguration.isPublic("POST", "/admin/auth/register"));
        assertTrue(AuthConfiguration.isPublic("GET", "/blog/configs"));
        assertTrue(AuthConfiguration.isPublic("GET", "/home/configs"));
        assertFalse(AuthConfiguration.isPublic("GET", "/cv/configs"));
        assertTrue(AuthConfiguration.isPublic("HEAD", "/blog/display-images/42"));
        assertTrue(AuthConfiguration.isPublic("GET", "/blog/articles/abc/comments"));
        assertFalse(AuthConfiguration.isPublic("POST", "/blog/articles/abc/comments"));
        assertFalse(AuthConfiguration.isPublic("GET", "/blog/articles/abc/like"));
        assertFalse(AuthConfiguration.isPublic("GET", "/blog/me/messages"));
        assertFalse(AuthConfiguration.isPublic("GET", "/admin/files/1/audio-metadata"));
        assertFalse(AuthConfiguration.isPublic("POST", "/mobile-admin/auth/logout"));
    }

    @Test
    void checksOriginBeforeReferer() {
        var request = request("POST", "/admin/auth/login");
        request.addHeader(HttpHeaders.REFERER, sites.getAdminBaseUrl() + "/edit");
        config.guard(request, handler);
        assertEquals(sites.getAdminBaseUrl(), request.getAttribute(WebSession.VERIFIED_ORIGIN));
        request.addHeader(HttpHeaders.ORIGIN, sites.getBlogBaseUrl());
        assertEquals(403, assertThrows(BusinessException.class, () -> config.guard(request, handler)).getStatus());
        request.removeHeader(HttpHeaders.ORIGIN);
        request.addHeader(HttpHeaders.REFERER, sites.getAdminBaseUrl());
        assertThrows(BusinessException.class, () -> config.guard(request, handler));
        request.removeHeader(HttpHeaders.REFERER);
        request.addHeader(HttpHeaders.REFERER, "invalid uri");
        assertThrows(BusinessException.class, () -> config.guard(request, handler));
        verifyNoInteractions(users, sessions);
    }

    @Test
    void loadsOnlyAdminCookieAndChecksEntrancePermission() {
        var request = request("GET", "/admin/files/1/audio-metadata");
        String admin = "admin." + "a".repeat(43);
        request.setCookies(new Cookie("__Host-dl-blog-session", "blog." + "b".repeat(43)),
                new Cookie("__Host-dl-admin-session", admin));
        try (var stp = mockStatic(StpUtil.class)) {
            var logic = mock(StpLogic.class);
            stp.when(StpUtil::getStpLogic).thenReturn(logic);
            config.guard(request, handler);
            verify(logic).setTokenValueToStorage(admin);
            verify(sessions).requireAdminAuthentication();
            stp.verify(() -> StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS));
        }
    }

    @Test
    void checksMobileIdentityExpectedAccountAndMixedCredentials() {
        var request = request("POST", "/admin/files/1/audio-metadata/reparse");
        String token = "mobile-admin." + "a".repeat(43);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        try (var stp = mockStatic(StpUtil.class)) {
            var logic = mock(StpLogic.class);
            stp.when(StpUtil::getStpLogic).thenReturn(logic);
            assertEquals(409, assertThrows(BusinessException.class, () -> config.guard(request, handler)).getStatus());
            verify(logic).setTokenValueToStorage(token);
            verify(sessions).requireMobileAuthentication();
            stp.verify(() -> StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS));
            request.addHeader(WebSession.EXPECTED_USER, "7");
            config.guard(request, handler);
            request.setCookies(new Cookie("__Host-dl-blog-session", "expired"));
            assertEquals(400, assertThrows(BusinessException.class, () -> config.guard(request, handler)).getStatus());
        }
    }

    @Test
    void usesBlogIdentityForOnlineTicketOnlyWhenRequested() {
        var request = request("POST", "/blog/analytics/online/tickets");
        request.addHeader(HttpHeaders.ORIGIN, sites.getBlogBaseUrl());
        String blog = "blog." + "b".repeat(43);
        request.setCookies(new Cookie("__Host-dl-blog-session", blog));
        try (var stp = mockStatic(StpUtil.class)) {
            var logic = mock(StpLogic.class);
            stp.when(StpUtil::getStpLogic).thenReturn(logic);
            config.guard(request, handler);
            verifyNoInteractions(users, logic);
            request.addHeader(WebSession.EXPECTED_USER, "7");
            config.guard(request, handler);
            verify(logic).setTokenValueToStorage(blog);
            verify(users).requireCurrent();
        }
    }

    @Test
    void allowsOnlyMatchingPublicSitePreflight() throws Exception {
        var cors = new WebMvcConfiguration(sites, new MockEnvironment()).corsFilter().getFilter();
        for (String path : new String[]{"/home/profile", "/cv/profile", "/admin/me", "/home/private"}) {
            var request = request("OPTIONS", path);
            request.addHeader(HttpHeaders.ORIGIN, sites.getHomeBaseUrl());
            request.addHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET");
            var response = new MockHttpServletResponse();
            cors.doFilter(request, response, new MockFilterChain());
            assertEquals(path.equals("/home/profile") ? 200 : 403, response.getStatus());
        }
    }

    private MockHttpServletRequest request(String method, String path) {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, path);
        return request;
    }
}
