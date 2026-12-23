package com.xuan.controller.auth;

import com.xuan.service.IUserService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 个人账号控制器测试类 - 验证 MeController 的多端路由暴露范围与接口边界行为
 * 覆盖管理端专属菜单树路由隔离，以及管理端与博客端共享个人资料、权限能力和 OAuth 绑定查询等场景
 */
class MeControllerTest {

    /**
     * 验证菜单树接口仅在管理端暴露，而个人资料、权限能力与第三方绑定查询在管理端与博客端均可访问
     */
    @Test
    void exposesMenusOnlyOnAdminAndKeepsSharedAccountReads() throws Exception {
        // 1. 初始化独立 MockMvc 并验证菜单接口仅管理端可用、博客端返回 404
        IUserService users = mock(IUserService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MeController(users)).build();

        mvc.perform(get("/admin/me/menus")).andExpect(status().isOk());
        mvc.perform(get("/blog/me/menus")).andExpect(status().isNotFound());
        verify(users).currentMenus();

        // 2. 验证管理端与博客端共享的个人资料、权限能力与 OAuth 绑定只读路由
        for (String site : new String[]{"admin", "blog"}) {
            mvc.perform(get("/{site}/me", site)).andExpect(status().isOk());
            mvc.perform(get("/{site}/me/capabilities", site)).andExpect(status().isOk());
            mvc.perform(get("/{site}/me/oauth-bindings", site)).andExpect(status().isOk());
        }
    }
}
