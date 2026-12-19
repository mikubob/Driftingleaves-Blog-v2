package com.xuan.integration;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.exception.BusinessException;
import com.xuan.utils.TokenUtils;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** 原会话匹配后，敏感操作要求最近认证，长连接只要求会话仍有效。 */
class SessionManagerTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
    private final SessionManager sessions = new SessionManager(clock);

    @Test
    void keepsRecentAuthenticationSeparateFromConnectionExpiry() {
        String token = "blog." + "a".repeat(43);
        String hash = TokenUtils.digest(token);
        StpLogic logic = mock(StpLogic.class);
        SaSession session = mock(SaSession.class);
        try (var stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getStpLogic).thenReturn(logic);
            stp.when(() -> StpUtil.getTokenValueListByLoginId(7L)).thenReturn(List.of("other", token));
            when(logic.getLoginIdByToken(token)).thenReturn(7L);
            when(logic.getTokenSessionByToken(token, false)).thenReturn(session);
            when(session.get("authenticatedAt")).thenReturn(clock.millis() - 300001L, clock.millis());

            sessions.requireOriginalActive(7L, hash, clock.millis() + 1);
            assertEquals(ErrorCodeConstant.REAUTH_REQUIRED, assertThrows(BusinessException.class,
                    () -> sessions.originalToken(7L, hash)).getCode());
            assertEquals(token, sessions.originalToken(7L, hash));
            assertEquals(401, assertThrows(BusinessException.class,
                    () -> sessions.requireOriginalActive(7L, hash, clock.millis())).getStatus());
            assertEquals(401, assertThrows(BusinessException.class,
                    () -> sessions.originalToken(7L, "missing")).getStatus());
            when(logic.getLoginIdByToken(token)).thenReturn(8L);
            assertEquals(401, assertThrows(BusinessException.class,
                    () -> sessions.requireOriginalActive(7L, hash, clock.millis() + 1)).getStatus());
        }
    }
}
