package com.xuan.config;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.TokenUtils;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 检查请求维度、可信代理与保护服务故障时的响应。 */
class RateLimitConfigurationTest {

    private final AuthProperties auth = new AuthProperties();
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final RateLimitConfiguration limits = new RateLimitConfiguration(redis, auth, sessions);
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @RateLimit(value = "write", limit = 2, windowSeconds = 15, dimension = RateLimit.Dimension.TOKEN)
    private void write() {
    }

    @Test
    void countsTrustedIpAndServerTokenTogether() throws Exception {
        auth.setTrustedProxies(List.of("127.0.0.1"));
        request.addHeader("X-Forwarded-For", "192.0.2.1, 192.0.2.2");
        when(sessions.currentUserId()).thenReturn(7L);
        when(sessions.currentToken()).thenReturn("token");
        var rule = getClass().getDeclaredMethod("write").getAnnotation(RateLimit.class);
        String prefix = auth.getRedisPrefix() + "rate:interface:write:";
        var keys = List.of(prefix + "ip:" + TokenUtils.digest("192.0.2.2"),
                prefix + "TOKEN:" + TokenUtils.digest("token"));
        when(redis.execute(anyLongScript(), eq(keys), eq("consume"), eq("15"), eq("2"), eq("2"))).thenReturn(8L);

        var error = assertThrows(BusinessException.class, () -> limits.consume(request, rule));
        assertEquals(429, error.getStatus());
        assertEquals(ErrorCodeConstant.RATE_LIMITED, error.getCode());
        assertEquals(8, error.getRetryAfter());
        verify(sessions).currentUserId();
    }

    @Test
    void rejectsInvalidRuleBeforeAccessingRedis() {
        RateLimit rule = mock(RateLimit.class);
        when(rule.value()).thenReturn("bad key");
        assertThrows(IllegalStateException.class, () -> limits.consume(request, rule));
        verifyNoInteractions(redis, sessions);
    }

    @Test
    void rejectsRequestsWhenRedisFailsOrReturnsNoResult() {
        when(redis.execute(anyLongScript(), anyList(), any(Object[].class)))
                .thenReturn(null).thenThrow(new RedisConnectionFailureException("断线"));
        assertEquals(503, assertThrows(BusinessException.class, () -> limits.register(request, "client")).getStatus());
        var error = assertThrows(BusinessException.class, () -> limits.checkBlocked("127.0.0.1"));
        assertEquals(503, error.getStatus());
        assertEquals(ErrorCodeConstant.SERVICE_UNAVAILABLE, error.getCode());
    }

    private RedisScript<Long> anyLongScript() {
        return any();
    }
}
