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

/** 验证三端公开路由、保存的文件地址和统计来源绑定。 */
class PublicControllerTest {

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

    @ParameterizedTest
    @ValueSource(strings = {"blog", "cv", "home"})
    void publicSite(String site) throws Exception {
        ISiteConfigService configs = mock(ISiteConfigService.class);
        ISiteOwnerProfileService profiles = mock(ISiteOwnerProfileService.class);
        ISocialService social = mock(ISocialService.class);
        String cdn = "https://cdn.example.com/avatar.png";
        when(profiles.publicProfile()).thenReturn(SiteOwnerProfilePublicVO.builder().avatar(cdn).build());
        JsonMapper json = JsonMapper.builder().build();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicSiteController(configs, profiles, social))
                .build();

        byte[] profile = mvc.perform(get("/{site}/profile", site)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(cdn, json.readTree(profile).path("data").path("avatar").asString());
        mvc.perform(get("/{site}/social-links", site)).andExpect(status().isOk());
        verify(social).publicItems();
    }

    @ParameterizedTest
    @ValueSource(strings = {"blog", "cv", "home"})
    void analyticsOriginAndTicketStatus(String site) throws Exception {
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
