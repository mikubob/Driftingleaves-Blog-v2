package com.xuan.service.impl;

import com.xuan.entity.BlogSiteConfig;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.FriendLinkMapper;
import com.xuan.mapper.SiteConfigMapper;
import com.xuan.mapper.SkillMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.vo.AdminLinkVO;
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
    private final SessionManager sessions = mock(SessionManager.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(users, accounts, sessions, permissions);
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
                .applicant(AdminLinkVO.Applicant.builder().userId(2L).build()).build();
        when(mapper.adminLinkDetail(10L)).thenReturn(link);
        FriendLinkServiceImpl service = new FriendLinkServiceImpl(null, mapper, users, accounts, sessions,
                guard, json, null, null);

        assertSame(link, service.detail(10L).getLink());
    }

    /** 固定摘要覆盖配置字段顺序、空说明和有效闰日，避免新旧版本同时算错。 */
    @Test
    void selfCanReadSiteWithUnchangedRevision() {
        when(permissions.requireScope(1L, "blog:config:query")).thenReturn("SELF");
        SiteConfigMapper mapper = mock(SiteConfigMapper.class);
        BlogSiteConfig site = BlogSiteConfig.builder().configKey("site").isPublic(1)
                .configValue("""
                        {"startDate":"2024-02-29","icp":"","publicSecurityRecord":"","description":"","title":"Blog"}
                        """).build();
        when(mapper.selectById("site")).thenReturn(site);
        SiteConfigServiceImpl service = new SiteConfigServiceImpl(mapper, guard, json, null);

        assertEquals("\"9e18b88868eb205235ceb3fc69ba74277826ca73c04d613e028b56b166f3dc76\"", service.detail("site").getRevision());
    }

    /** 技能要求 ALL，拒绝时不得查询目标是否存在。 */
    @Test
    void selfCannotReadAdminSkill() {
        when(permissions.requireScope(1L, "cv:skill:query")).thenReturn("SELF");
        SkillMapper mapper = mock(SkillMapper.class);
        SkillServiceImpl service = new SkillServiceImpl(null, mapper, guard, json, null);

        BusinessException error = assertThrows(BusinessException.class, () -> service.detail(10L));

        assertEquals("FORBIDDEN", error.getCode());
        verifyNoInteractions(mapper);
    }
}
