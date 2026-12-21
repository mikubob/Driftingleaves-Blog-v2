package com.xuan.controller.blog;

import com.xuan.service.ISubscriptionService;
import com.xuan.vo.SubscriptionVO;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 公开确认支持 JSON 和查询参数，退订仅使用 POST。 */
class SubscriptionControllerTest {

    @Test
    void acceptsEmailLinksAndRemovesOldAccountRoute() throws Exception {
        var service = mock(ISubscriptionService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SubscriptionController(service),
                new MySubscriptionController(service)).build();
        var active = SubscriptionVO.builder().status(1).build();
        when(service.confirm("body")).thenReturn(active);
        when(service.confirm("query")).thenReturn(active);
        var json = JsonMapper.builder().build();
        var body = mvc.perform(post("/blog/rss-subscriptions/confirm").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ticket":"body"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(1, json.readTree(body).at("/data/status").asInt());
        var query = mvc.perform(get("/blog/rss-subscriptions/confirm").param("ticket", "query"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(1, json.readTree(query).at("/data/status").asInt());
        var cancel = mvc.perform(post("/blog/rss-subscriptions/unsubscribe").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ticket":"cancel"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals("OK", json.readTree(cancel).get("code").asString());
        verify(service).cancelTicket("cancel");
        mvc.perform(get("/blog/rss-subscriptions/confirm")).andExpect(status().isBadRequest());
        mvc.perform(post("/blog/me/rss-subscription/confirm")).andExpect(status().isNotFound());
    }
}
