package com.xuan.utils;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.exception.BusinessException;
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

/**
 * 会话工具类测试类 - 验证 SessionUtils 原会话查找、最近认证校验与长连接活跃度校验行为
 * 覆盖敏感操作要求最近认证窗口、长连接只校验会话活跃及过期时间、哈希缺失与归属不匹配返回 401 等场景
 */
class SessionUtilsTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
    private final SessionUtils sessions = new SessionUtils(clock);

    /**
     * 验证敏感操作的最近认证时效校验与长连接的会话活跃校验互不耦合，并核对过期、缺令牌与账号不匹配拦截
     */
    @Test
    void keepsRecentAuthenticationSeparateFromConnectionExpiry() {
        // 1. 构造博客令牌、摘要哈希及 Sa-Token 静态逻辑替身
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

            // 2. 验证超过 5 分钟认证窗口时：长连接活跃检查通过，敏感操作要求重新认证；刷新认证时间后恢复通过
            sessions.requireOriginalActive(7L, hash, clock.millis() + 1);
            assertEquals(ErrorCodeConstant.REAUTH_REQUIRED, assertThrows(BusinessException.class,
                    () -> sessions.originalToken(7L, hash)).getCode());
            assertEquals(token, sessions.originalToken(7L, hash));

            // 3. 验证连接已过期、令牌哈希未命中以及令牌归属变更为他人时均返回 401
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
