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

/** 使用实际鉴权流程，区分全站共享资源和显式要求 ALL 的展示资料。 */
class ContentScopeTest {

    private final UserMapper users = mock(UserMapper.class);
    private final IUserService accounts = mock(IUserService.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(accounts, sessions, permissions);
    private final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void login() {
        when(accounts.requireCurrent()).thenReturn(1L);
        when(sessions.currentUserId()).thenReturn(1L);
        when(permissions.requireScope(1L, "admin:access")).thenReturn("ALL");
    }

    /** 友链没有作者范围，持 SELF 权限也能读取其他账号提交的申请。 */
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

    /** SELF 范围也能读取站点配置。 */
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

    /** 技能要求 ALL，拒绝时不得查询目标是否存在。 */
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
