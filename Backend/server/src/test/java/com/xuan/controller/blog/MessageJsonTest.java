package com.xuan.controller.blog;

import com.xuan.config.WebMvcConfiguration;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.dto.MessageCreateDTO;
import com.xuan.dto.MessageOwnQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.service.IMessageService;
import com.xuan.vo.MessagePrivateVO;
import com.xuan.vo.MessagePublicVO;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 留言 JSON 序列化测试类 - 验证前台留言响应模型中 isOwn 字段的契约序列化行为
 * 覆盖公开与私密留言视图直接序列化，以及公开列表、本人列表和创建留言接口经 MVC 消息转换器输出等场景
 */
class MessageJsonTest {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 1, 1, 0, 0);
    private final JsonMapper mapper = configuredMapper();

    /**
     * 验证公开和私密留言模型在本人、他人及默认未赋值状态下均以 isOwn 布尔字段输出
     */
    @Test
    void serializesOwnershipWithContractName() {
        assertOwnership(mapper.valueToTree(MessagePublicVO.builder().isOwn(true).build()), true);
        assertOwnership(mapper.valueToTree(MessagePrivateVO.builder().isOwn(true).build()), true);
        // 他人和匿名由业务层传入同一个 false，分别覆盖显式赋值和默认值。
        assertOwnership(mapper.valueToTree(MessagePublicVO.builder().isOwn(false).build()), false);
        assertOwnership(mapper.valueToTree(MessagePrivateVO.builder().isOwn(false).build()), false);
        assertOwnership(mapper.valueToTree(new MessagePublicVO()), false);
        assertOwnership(mapper.valueToTree(new MessagePrivateVO()), false);
    }

    /**
     * 验证公开留言列表、本人留言列表与新增留言接口经 MVC 序列化后准确输出 isOwn 与字段隔离规则
     */
    @Test
    void writesOwnershipInListAndCreateResponses() throws Exception {
        // 1. 构造公开与私密留言测试数据，并装配留言控制器 MockMvc 环境
        IMessageService service = mock(IMessageService.class);
        MessagePublicVO publicMessage = MessagePublicVO.builder()
                .messageId(21L).content("公开测试留言").htmlContent("<p>公开测试留言</p>")
                .contentFormat(0).isSecret(0).status(1).replyCount(0L)
                .createTime(CREATED).updateTime(CREATED).build();
        MessagePrivateVO ownMessage = MessagePrivateVO.builder()
                .messageId(22L).content("私密测试留言").htmlContent("<p>私密测试留言</p>")
                .contentFormat(0).isSecret(1).status(0).notifyReply(0).isOwn(true)
                .createTime(CREATED).updateTime(CREATED).build();
        when(service.publicMessages(any(DiscussionPublicQueryDTO.class)))
                .thenReturn(new PageResult<>(1, 10, "1", "1", List.of(publicMessage)));
        when(service.ownMessages(any(MessageOwnQueryDTO.class)))
                .thenReturn(new PageResult<>(1, 10, "1", "1", List.of(ownMessage)));
        when(service.createWithCaptcha(any(MessageCreateDTO.class), any(HttpServletRequest.class)))
                .thenReturn(ownMessage);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MessageController(service), new MyMessageController(service))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();

        // 2. 请求公开列表，验证 isOwn 为 false、长整型 ID 转为字符串且不含私密通知字段
        MvcResult publicList = mvc.perform(get("/blog/messages")).andExpect(status().isOk()).andReturn();
        JsonNode publicRow = responseData(publicList).path("records").path(0);
        assertOwnership(publicRow, false);
        assertEquals("21", publicRow.path("messageId").stringValue());
        assertFalse(publicRow.has("notifyReply"));

        // 3. 请求本人列表与创建留言接口，验证私密标记与 isOwn 为 true
        MvcResult ownList = mvc.perform(get("/blog/me/messages")).andExpect(status().isOk()).andReturn();
        JsonNode ownRow = responseData(ownList).path("records").path(0);
        assertOwnership(ownRow, true);
        assertEquals(1, ownRow.path("isSecret").intValue());

        MvcResult created = mvc.perform(post("/blog/messages").contentType(MediaType.APPLICATION_JSON).content("""
                {"parentId":null,"content":"私密测试留言","contentFormat":0,"isSecret":1,"notifyReply":0}
                """)).andExpect(status().isCreated()).andReturn();
        assertOwnership(responseData(created), true);
    }

    /**
     * 提取 MockMvc 响应体中的 data JSON 节点
     *
     * @param response MockMvc 执行结果
     * @return 响应的 data 节点
     */
    private JsonNode responseData(MvcResult response) {
        return mapper.readTree(response.getResponse().getContentAsByteArray()).path("data");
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
     * 断言 JSON 节点以 isOwn 布尔字段表示归属权，且不出现错误映射的 own 字段
     *
     * @param row      待校验的留言 JSON 节点
     * @param expected 预期的 isOwn 布尔值
     */
    private static void assertOwnership(JsonNode row, boolean expected) {
        assertTrue(row.path("isOwn").isBoolean());
        assertEquals(expected, row.path("isOwn").booleanValue());
        assertFalse(row.has("own"));
    }
}
