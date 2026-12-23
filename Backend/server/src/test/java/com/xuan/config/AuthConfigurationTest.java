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

/**
 * 认证与鉴权配置测试类 - 验证 AuthConfiguration 模块的核心路由判定、凭据隔离与安全拦截行为
 * 覆盖公开接口白名单、Origin/Referer 来源校验、管理端与移动端凭据选择、预期账号核对以及跨站预检隔离等场景
 */
class AuthConfigurationTest {

    private final PublicSiteProperties sites = new PublicSiteProperties();
    private final IUserService users = mock(IUserService.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthConfiguration config = new AuthConfiguration(users, sessions, mock(OAuthConfiguration.class), sites);
    private HandlerMethod handler;

    /**
     * 初始化四端站点基础地址、模拟处理器方法与当前登录用户桩数据
     */
    @BeforeEach
    void setUp() throws Exception {
        sites.setAdminBaseUrl("https://admin.example.test");
        sites.setBlogBaseUrl("https://blog.example.test");
        sites.setHomeBaseUrl("https://home.example.test");
        sites.setCvBaseUrl("https://cv.example.test");
        handler = new HandlerMethod(new FileController(null), "audioMetadata", String.class);
        when(users.requireCurrent()).thenReturn(7L);
    }

    /**
     * 验证邮件订阅确认与退订的公开白名单规则，且不会放开账号级订阅管理接口
     */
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

    /**
     * 验证公开只读接口与账号操作、写操作接口的放行边界划分准确
     */
    @Test
    void distinguishesPublicReadsFromAccountAndWriteOperations() {
        // 1. 校验三端在线人数票据与 WebSocket 建连路径均为公开访问
        for (String site : new String[]{"home", "blog", "cv"}) {
            assertTrue(AuthConfiguration.isPublic("POST", "/" + site + "/analytics/online/tickets"));
            assertTrue(AuthConfiguration.isPublic("GET", "/" + site + "/ws/online"));
        }

        // 2. 校验注册、公开配置、展示图、评论读与各类写/管理/账号接口的放行差异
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

    /**
     * 验证来源校验优先检查 Origin 再回退 Referer，并拦截跨站或非法 URI 来源
     */
    @Test
    void checksOriginBeforeReferer() {
        // 1. 仅携带合法同站 Referer 时通过校验并记录已验证来源属性
        var request = request("POST", "/admin/auth/login");
        request.addHeader(HttpHeaders.REFERER, sites.getAdminBaseUrl() + "/edit");
        config.guard(request, handler);
        assertEquals(sites.getAdminBaseUrl(), request.getAttribute(WebSession.VERIFIED_ORIGIN));

        // 2. 叠加跨站 Origin 时优先按 Origin 拦截返回 403
        request.addHeader(HttpHeaders.ORIGIN, sites.getBlogBaseUrl());
        assertEquals(403, assertThrows(BusinessException.class, () -> config.guard(request, handler)).getStatus());

        // 3. 移除 Origin 后验证不带路径或格式非法的 Referer 均被拒绝且不触发用户与会话查询
        request.removeHeader(HttpHeaders.ORIGIN);
        request.addHeader(HttpHeaders.REFERER, sites.getAdminBaseUrl());
        assertThrows(BusinessException.class, () -> config.guard(request, handler));
        request.removeHeader(HttpHeaders.REFERER);
        request.addHeader(HttpHeaders.REFERER, "invalid uri");
        assertThrows(BusinessException.class, () -> config.guard(request, handler));
        verifyNoInteractions(users, sessions);
    }

    /**
     * 验证管理端请求仅装载管理端会话 Cookie，并校验后台认证与入口权限
     */
    @Test
    void loadsOnlyAdminCookieAndChecksEntrancePermission() {
        // 1. 构造同时携带博客端与管理端 Cookie 的后台请求
        var request = request("GET", "/admin/files/1/audio-metadata");
        String admin = "admin." + "a".repeat(43);
        request.setCookies(new Cookie("__Host-dl-blog-session", "blog." + "b".repeat(43)),
                new Cookie("__Host-dl-admin-session", admin));

        // 2. 执行守卫逻辑并确认只注入管理端令牌且校验后台登录与入口权限
        try (var stp = mockStatic(StpUtil.class)) {
            var logic = mock(StpLogic.class);
            stp.when(StpUtil::getStpLogic).thenReturn(logic);
            config.guard(request, handler);
            verify(logic).setTokenValueToStorage(admin);
            verify(sessions).requireAdminAuthentication();
            stp.verify(() -> StpUtil.checkPermission(AuthConstant.PERM_ADMIN_ACCESS));
        }
    }

    /**
     * 验证移动端 Bearer 凭据对写操作的预期账号核对，以及混带浏览器 Cookie 时拒绝请求
     */
    @Test
    void checksMobileIdentityExpectedAccountAndMixedCredentials() {
        // 1. 构造携带移动端 Bearer 令牌的后台写请求
        var request = request("POST", "/admin/files/1/audio-metadata/reparse");
        String token = "mobile-admin." + "a".repeat(43);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);

        // 2. 依次验证缺少预期用户头返回 409、补齐头后通过、混带博客 Cookie 返回 400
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

    /**
     * 验证在线票据接口仅在请求头显式声明预期账号时才装载博客登录态
     */
    @Test
    void usesBlogIdentityForOnlineTicketOnlyWhenRequested() {
        // 1. 构造携带博客 Cookie 但未声明预期用户的在线票据请求
        var request = request("POST", "/blog/analytics/online/tickets");
        request.addHeader(HttpHeaders.ORIGIN, sites.getBlogBaseUrl());
        String blog = "blog." + "b".repeat(43);
        request.setCookies(new Cookie("__Host-dl-blog-session", blog));

        // 2. 验证匿名态不装载会话；补充预期用户头后装载博客会话并校验当前用户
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

    /**
     * 验证 CORS 预检仅放行与 Origin 对应的公开站点路径，拒绝跨站及私有路径
     */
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

    /**
     * 构造带最佳匹配路由属性的模拟 HTTP 请求
     *
     * @param method HTTP 请求方法
     * @param path   请求路径及路由模板
     * @return 组装完成的模拟请求对象
     */
    private MockHttpServletRequest request(String method, String path) {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, path);
        return request;
    }
}
