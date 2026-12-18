package com.xuan.controller.common;

import com.xuan.handle.PublicFileAdvice;
import com.xuan.properties.AliOssProperties;
import com.xuan.security.WebSession;
import com.xuan.service.IAnalyticsService;
import com.xuan.service.IOnlineService;
import com.xuan.service.IPublicFileService;
import com.xuan.service.ISiteConfigService;
import com.xuan.service.ISiteOwnerProfileService;
import com.xuan.service.ISocialService;
import com.xuan.vo.SiteOwnerProfilePublicVO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 验证三端公开路由、文件地址转换和统计来源绑定。 */
class PublicControllerTest {

    @ParameterizedTest
    @ValueSource(strings = {"blog", "cv", "home"})
    void publicSite(String site) throws Exception {
        ISiteConfigService configs = mock(ISiteConfigService.class);
        ISiteOwnerProfileService profiles = mock(ISiteOwnerProfileService.class);
        ISocialService social = mock(ISocialService.class);
        IPublicFileService files = mock(IPublicFileService.class);
        AliOssProperties oss = new AliOssProperties();
        oss.setEnabled(true);
        oss.setCdnDomain("cdn.example.com");
        String avatar = "/api/v1/blog/display-images/1";
        String cdn = "https://cdn.example.com/avatar.png";
        when(profiles.publicProfile()).thenReturn(SiteOwnerProfilePublicVO.builder().avatar(avatar).build());
        when(files.publicUrls(Set.of(avatar))).thenReturn(Map.of(avatar, cdn));
        JsonMapper json = JsonMapper.builder().build();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicSiteController(configs, profiles, social))
                .setControllerAdvice(new PublicFileAdvice(oss, json, files))
                .build();

        mvc.perform(get("/{site}/configs", site)).andExpect(status().isOk());
        byte[] profile = mvc.perform(get("/{site}/profile", site)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(cdn, json.readTree(profile).path("data").path("avatar").asString());
        mvc.perform(get("/{site}/social-links", site)).andExpect(status().isOk());
        verify(configs).publicConfigs();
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
