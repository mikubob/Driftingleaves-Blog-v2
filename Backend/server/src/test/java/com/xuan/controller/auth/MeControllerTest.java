package com.xuan.controller.auth;

import com.xuan.service.IUserService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 账号资料与权限由两端共用，菜单树仅供管理端读取。 */
class MeControllerTest {

    @Test
    void exposesMenusOnlyOnAdminAndKeepsSharedAccountReads() throws Exception {
        IUserService users = mock(IUserService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MeController(users)).build();

        mvc.perform(get("/admin/me/menus")).andExpect(status().isOk());
        mvc.perform(get("/blog/me/menus")).andExpect(status().isNotFound());
        verify(users).currentMenus();

        for (String site : new String[]{"admin", "blog"}) {
            mvc.perform(get("/{site}/me", site)).andExpect(status().isOk());
            mvc.perform(get("/{site}/me/capabilities", site)).andExpect(status().isOk());
            mvc.perform(get("/{site}/me/oauth-bindings", site)).andExpect(status().isOk());
        }
    }
}
