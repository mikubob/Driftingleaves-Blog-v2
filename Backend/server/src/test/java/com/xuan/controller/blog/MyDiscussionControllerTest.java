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

/** 本人评论和留言保留分页查询，单条路径只允许删除。 */
class MyDiscussionControllerTest {

    @Test
    void supportsListsAndDeletesWithoutIndividualReads() throws Exception {
        ICommentService comments = mock(ICommentService.class);
        IMessageService messages = mock(IMessageService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MyCommentController(comments),
                new MyMessageController(messages)).build();

        mvc.perform(get("/blog/me/comments")).andExpect(status().isOk());
        mvc.perform(get("/blog/me/comments/21")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/blog/me/comments/21")).andExpect(status().isOk());
        verify(comments).ownComments(any());
        verify(comments).deleteOwn(21L);

        mvc.perform(get("/blog/me/messages")).andExpect(status().isOk());
        mvc.perform(get("/blog/me/messages/22")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/blog/me/messages/22")).andExpect(status().isOk());
        verify(messages).ownMessages(any());
        verify(messages).deleteOwn(22L);
    }
}
