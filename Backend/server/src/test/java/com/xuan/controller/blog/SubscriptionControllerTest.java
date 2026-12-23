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

/**
 * RSS 订阅控制器测试类 - 验证 SubscriptionController 与 MySubscriptionController 的路由与参数处理行为
 * 覆盖公开确认支持 JSON 请求体与查询参数、退订接口仅接受 POST、缺少票据参数返回 400 以及旧账号确认路由已下线等场景
 */
class SubscriptionControllerTest {

    /**
     * 验证邮件确认链接与退订接口正常处理票据，同时拦截缺参请求并确认旧账号确认路径返回 404
     */
    @Test
    void acceptsEmailLinksAndRemovesOldAccountRoute() throws Exception {
        // 1. 构造订阅服务替身与 MockMvc 环境
        var service = mock(ISubscriptionService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SubscriptionController(service),
                new MySubscriptionController(service)).build();
        var active = SubscriptionVO.builder().status(1).build();
        when(service.confirm("body")).thenReturn(active);
        when(service.confirm("query")).thenReturn(active);
        var json = JsonMapper.builder().build();

        // 2. 验证 POST JSON 与 GET 查询参数两种公开确认方式均返回激活状态
        var body = mvc.perform(post("/blog/rss-subscriptions/confirm").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ticket":"body"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(1, json.readTree(body).at("/data/status").asInt());
        var query = mvc.perform(get("/blog/rss-subscriptions/confirm").param("ticket", "query"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(1, json.readTree(query).at("/data/status").asInt());

        // 3. 验证 POST 退订调用取消逻辑，缺少 ticket 返回 400，且旧账号确认路由已移除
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
