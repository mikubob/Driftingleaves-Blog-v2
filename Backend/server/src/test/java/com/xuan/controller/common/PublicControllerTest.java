package com.xuan.controller.common;

import com.xuan.context.WebSession;
import com.xuan.controller.auth.AuthController;
import com.xuan.service.IAnalyticsService;
import com.xuan.service.IAuthService;
import com.xuan.service.IOnlineService;
import com.xuan.service.ISiteConfigService;
import com.xuan.service.ISiteOwnerProfileService;
import com.xuan.service.ISocialService;
import com.xuan.vo.SiteOwnerProfilePublicVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 公共站点控制器测试类 - 验证多端公开路由隔离、站点资料响应与访问统计来源传递行为
 * 覆盖仅博客端开放注册、仅博客与主页开放公开配置、三端个人资料与社交链接读取，以及三端统计与在线票据来源选择等场景
 */
class PublicControllerTest {

    /**
     * 验证注册接口仅在博客端开放并返回 201，管理端对应路径返回 404
     */
    @Test
    void registrationIsOnlyAvailableOnBlog() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AuthController(mock(IAuthService.class))).build();
        String body = """
                {"username":"reader","nickname":"读者","password":"Example123!",
                 "email":"reader@example.test","emailCode":"012345"}
                """;
        mvc.perform(post("/blog/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(post("/admin/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    /**
     * 验证公开站点配置仅在博客端与主页端开放，简历端不暴露该路由
     */
    @Test
    void publicConfigsAreOnlyAvailableOnBlogAndHome() throws Exception {
        ISiteConfigService configs = mock(ISiteConfigService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicSiteController(configs,
                mock(ISiteOwnerProfileService.class), mock(ISocialService.class))).build();

        mvc.perform(get("/blog/configs")).andExpect(status().isOk());
        mvc.perform(get("/home/configs")).andExpect(status().isOk());
        mvc.perform(get("/cv/configs")).andExpect(status().isNotFound());
        verify(configs, times(2)).publicConfigs();
    }

    /**
     * 验证博客、简历与主页三端均可读取站长资料与社交链接，并原样返回保存的头像地址
     *
     * @param site 站点路由前缀
     */
    @ParameterizedTest
    @ValueSource(strings = {"blog", "cv", "home"})
    void publicSite(String site) throws Exception {
        // 1. 配置站长资料替身与公共站点控制器 MockMvc
        ISiteConfigService configs = mock(ISiteConfigService.class);
        ISiteOwnerProfileService profiles = mock(ISiteOwnerProfileService.class);
        ISocialService social = mock(ISocialService.class);
        String cdn = "https://cdn.example.com/avatar.png";
        when(profiles.publicProfile()).thenReturn(SiteOwnerProfilePublicVO.builder().avatar(cdn).build());
        JsonMapper json = JsonMapper.builder().build();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicSiteController(configs, profiles, social))
                .build();

        // 2. 验证三端资料与社交链接接口正常响应且头像字段保持原始 CDN 地址
        byte[] profile = mvc.perform(get("/{site}/profile", site)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(cdn, json.readTree(profile).path("data").path("avatar").asString());
        mvc.perform(get("/{site}/social-links", site)).andExpect(status().isOk());
        verify(social).publicItems();
    }

    /**
     * 验证三端访问统计与在线票据接口的响应状态码，以及博客端优先采用已验证来源、其余站点采用 Origin 头的规则
     *
     * @param site 站点编码与路由前缀
     */
    @ParameterizedTest
    @ValueSource(strings = {"blog", "cv", "home"})
    void analyticsOriginAndTicketStatus(String site) throws Exception {
        // 1. 构造分析与在线服务替身，以及携带 Origin 头与已验证来源属性的请求体
        IAnalyticsService analytics = mock(IAnalyticsService.class);
        IOnlineService online = mock(IOnlineService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicAnalyticsController(analytics, online)).build();
        String header = "https://header.example.com";
        String verified = "https://verified.example.com";
        String expected = "blog".equals(site) ? verified : header;
        String view = """
                {"fingerprint":"0123456789abcdef","siteCode":"%s","pagePath":"/",
                 "pageTitle":null,"referer":null,"articleId":null}
                """.formatted(site);
        String ticket = """
                {"fingerprint":"0123456789abcdef","siteCode":"%s","pagePath":"/"}
                """.formatted(site);

        // 2. 分别调用页面访问上报（200）与在线票据签发（201），核对传递的来源参数
        mvc.perform(post("/{site}/analytics/page-views", site)
                        .header(HttpHeaders.ORIGIN, header).requestAttr(WebSession.VERIFIED_ORIGIN, verified)
                        .contentType(MediaType.APPLICATION_JSON).content(view))
                .andExpect(status().isOk());
        mvc.perform(post("/{site}/analytics/online/tickets", site)
                        .header(HttpHeaders.ORIGIN, header).requestAttr(WebSession.VERIFIED_ORIGIN, verified)
                        .contentType(MediaType.APPLICATION_JSON).content(ticket))
                .andExpect(status().isCreated());
        verify(analytics).trackSite(eq(site), any(), eq(expected), any());
        verify(online).issueForSite(eq(site), any(), eq(expected), any());
    }
}
