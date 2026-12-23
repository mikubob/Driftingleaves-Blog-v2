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

/**
 * 限流配置测试类 - 验证 RateLimitConfiguration 模块的核心计数逻辑与故障保护行为
 * 覆盖可信代理 IP 与令牌双维度联合限流、非法规则前置校验，以及 Redis 无结果或异常时的 503 降级拦截等场景
 */
class RateLimitConfigurationTest {

    private final AuthProperties auth = new AuthProperties();
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final RateLimitConfiguration limits = new RateLimitConfiguration(redis, auth, sessions);
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    /**
     * 用于提供真实 @RateLimit 注解元数据的测试桩方法
     */
    @RateLimit(value = "write", limit = 2, windowSeconds = 15, dimension = RateLimit.Dimension.TOKEN)
    private void write() {
    }

    /**
     * 验证开启可信代理后按真实客户端 IP 与服务端会话令牌联合计数，并在超限时返回 429 与重试秒数
     */
    @Test
    void countsTrustedIpAndServerTokenTogether() throws Exception {
        // 1. 配置可信代理、转发头与当前登录会话替身
        auth.setTrustedProxies(List.of("127.0.0.1"));
        request.addHeader("X-Forwarded-For", "192.0.2.1, 192.0.2.2");
        when(sessions.currentUserId()).thenReturn(7L);
        when(sessions.currentToken()).thenReturn("token");

        // 2. 拼装预期的双维度限流键并模拟脚本返回剩余等待秒数
        var rule = getClass().getDeclaredMethod("write").getAnnotation(RateLimit.class);
        String prefix = auth.getRedisPrefix() + "rate:interface:write:";
        var keys = List.of(prefix + "ip:" + TokenUtils.digest("192.0.2.2"),
                prefix + "TOKEN:" + TokenUtils.digest("token"));
        when(redis.execute(anyLongScript(), eq(keys), eq("consume"), eq("15"), eq("2"), eq("2"))).thenReturn(8L);

        // 3. 执行限流扣减并验证抛出 429 异常及 Retry-After 信息
        var error = assertThrows(BusinessException.class, () -> limits.consume(request, rule));
        assertEquals(429, error.getStatus());
        assertEquals(ErrorCodeConstant.RATE_LIMITED, error.getCode());
        assertEquals(8, error.getRetryAfter());
        verify(sessions).currentUserId();
    }

    /**
     * 验证限流规则键格式非法时在访问 Redis 与会话前直接抛出 IllegalStateException
     */
    @Test
    void rejectsInvalidRuleBeforeAccessingRedis() {
        RateLimit rule = mock(RateLimit.class);
        when(rule.value()).thenReturn("bad key");
        assertThrows(IllegalStateException.class, () -> limits.consume(request, rule));
        verifyNoInteractions(redis, sessions);
    }

    /**
     * 验证 Redis 返回空结果或发生连接故障时，统一按失败关闭策略返回 503 服务不可用
     */
    @Test
    void rejectsRequestsWhenRedisFailsOrReturnsNoResult() {
        when(redis.execute(anyLongScript(), anyList(), any(Object[].class)))
                .thenReturn(null).thenThrow(new RedisConnectionFailureException("断线"));
        assertEquals(503, assertThrows(BusinessException.class, () -> limits.register(request, "client")).getStatus());
        var error = assertThrows(BusinessException.class, () -> limits.checkBlocked("127.0.0.1"));
        assertEquals(503, error.getStatus());
        assertEquals(ErrorCodeConstant.SERVICE_UNAVAILABLE, error.getCode());
    }

    /**
     * 返回匹配任意 Long 类型 RedisScript 的 Mockito 参数匹配器
     *
     * @return Long 脚本参数匹配器
     */
    private RedisScript<Long> anyLongScript() {
        return any();
    }
}
