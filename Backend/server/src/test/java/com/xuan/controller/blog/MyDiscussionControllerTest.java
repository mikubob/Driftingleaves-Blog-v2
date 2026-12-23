package com.xuan.controller.blog;

import com.xuan.service.ICommentService;
import com.xuan.service.IMessageService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 本人互动内容控制器测试类 - 验证 MyCommentController 与 MyMessageController 的路由方法约束
 * 覆盖本人评论与留言的分页查询、单条删除路径放行，以及单条 GET 读取返回 405 Method Not Allowed 等场景
 */
class MyDiscussionControllerTest {

    /**
     * 验证本人评论与留言支持分页查询和按 ID 删除，且拒绝单条资源的 GET 读取请求
     */
    @Test
    void supportsListsAndDeletesWithoutIndividualReads() throws Exception {
        // 1. 组装评论与留言个人控制器 MockMvc 环境
        ICommentService comments = mock(ICommentService.class);
        IMessageService messages = mock(IMessageService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MyCommentController(comments),
                new MyMessageController(messages)).build();

        // 2. 验证本人评论分页、单条 GET 拒绝与单条删除委托
        mvc.perform(get("/blog/me/comments")).andExpect(status().isOk());
        mvc.perform(get("/blog/me/comments/21")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/blog/me/comments/21")).andExpect(status().isOk());
        verify(comments).ownComments(any());
        verify(comments).deleteOwn(21L);

        // 3. 验证本人留言分页、单条 GET 拒绝与单条删除委托
        mvc.perform(get("/blog/me/messages")).andExpect(status().isOk());
        mvc.perform(get("/blog/me/messages/22")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/blog/me/messages/22")).andExpect(status().isOk());
        verify(messages).ownMessages(any());
        verify(messages).deleteOwn(22L);
    }
}
