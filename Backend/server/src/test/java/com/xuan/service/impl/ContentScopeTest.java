package com.xuan.service.impl;

import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.FriendLinkMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.mapper.SkillMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.service.IUserService;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.AdminLinkVO;
import com.xuan.vo.UserSummaryVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 内容权限范围服务测试类 - 验证友链、站点配置与技能等服务实现类的权限范围控制与边界场景
 * 覆盖无作者维度资源允许 SELF 范围读取，以及显式要求 ALL 权限的展示资料越权拒绝等场景
 */
class ContentScopeTest {

    private final UserMapper users = mock(UserMapper.class);
    private final IUserService accounts = mock(IUserService.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(accounts, sessions, permissions);
    private final JsonMapper json = JsonMapper.builder().build();

    /**
     * 每个测试用例执行前模拟当前后台登录用户及其基础后台访问权限
     */
    @BeforeEach
    void login() {
        when(accounts.requireCurrent()).thenReturn(1L);
        when(sessions.currentUserId()).thenReturn(1L);
        when(permissions.requireScope(1L, "admin:access")).thenReturn("ALL");
    }

    /**
     * 验证友链资源不按作者隔离，持有 SELF 查询权限仍可读取其他申请人提交的友链详情
     */
    @Test
    void selfCanReadAnotherApplicantsLink() {
        when(permissions.requireScope(1L, "blog:link:query")).thenReturn("SELF");
        FriendLinkMapper mapper = mock(FriendLinkMapper.class);
        AdminLinkVO link = AdminLinkVO.builder().linkId(10L)
                .applicant(UserSummaryVO.builder().userId(2L).build()).build();
        when(mapper.adminLinkDetail(10L)).thenReturn(link);
        FriendLinkServiceImpl service = new FriendLinkServiceImpl(null, mapper, users, accounts, sessions,
                guard, null, null);

        assertSame(link, service.detail(10L));
    }

    /**
     * 验证站点配置为全站共享只读配置，持有 SELF 查询权限仍可正常读取站点详情
     */
    @Test
    void selfCanReadSite() {
        when(permissions.requireScope(1L, "blog:config:query")).thenReturn("SELF");
        SiteConfigMapper mapper = mock(SiteConfigMapper.class);
        BlogSiteConfig site = BlogSiteConfig.builder().configKey("site").isPublic(1)
                .configValue("""
                        {"startDate":"2024-02-29","icp":"","publicSecurityRecord":"","description":"","title":"Blog"}
                        """).build();
        when(mapper.selectById("site")).thenReturn(site);
        SiteConfigServiceImpl service = new SiteConfigServiceImpl(mapper, guard, json, null);

        assertEquals("Blog", service.detail("site").getConfigValue().get("title"));
    }

    /**
     * 验证简历技能查询显式要求 ALL 权限，持有 SELF 权限时直接抛出 FORBIDDEN 且不查询数据库
     */
    @Test
    void selfCannotReadAdminSkill() {
        when(permissions.requireScope(1L, "cv:skill:query")).thenReturn("SELF");
        SkillMapper mapper = mock(SkillMapper.class);
        SkillServiceImpl service = new SkillServiceImpl(null, mapper, guard, null);

        BusinessException error = assertThrows(BusinessException.class, () -> service.detail(10L));

        assertEquals("FORBIDDEN", error.getCode());
        verifyNoInteractions(mapper);
    }
}
