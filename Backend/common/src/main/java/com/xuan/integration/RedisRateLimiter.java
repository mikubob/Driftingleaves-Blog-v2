package com.xuan.integration;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.utils.RedisScriptUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Redis 限流，登录和注解共用固定时间窗口，超限返回等待秒数，Redis 出错时拒绝请求。
 */
@Component
@RequiredArgsConstructor
public class RedisRateLimiter {

    /** 原子更新并检查请求次数的脚本。 */
    private static final DefaultRedisScript<Long> HIT =
            RedisScriptUtils.load("lua/ratelimit/fixed-window-hit.lua", Long.class);
    /** 检查限流状态的脚本。 */
    private static final DefaultRedisScript<Long> CHECK =
            RedisScriptUtils.load("lua/ratelimit/fixed-window-check.lua", Long.class);
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 增加请求次数，用一次脚本更新各项计数，任一超限就拒绝。
     *
     * @param keys 各限流维度的计数键
     * @param windowSeconds 计数窗口时长（秒）
     * @param limit 各维度共用的次数上限
     */
    public void hit(List<String> keys, int windowSeconds, int limit) {
        hit(keys, windowSeconds, Collections.nCopies(keys.size(), limit));
    }

    /**
     * 检查各项请求次数，IP、统计标识和用户可以分别设置上限。
     *
     * @param keys 各限流维度的计数键
     * @param windowSeconds 计数窗口时长（秒）
     * @param limits 与计数键顺序对应的次数上限
     */
    public void hit(List<String> keys, int windowSeconds, List<Integer> limits) {
        if (keys.isEmpty() || keys.size() != limits.size() || windowSeconds < 1 || limits.stream().anyMatch(n -> n < 1)) {
            throw new IllegalArgumentException("限流窗口和维度无效");
        }
        List<String> args = new ArrayList<>();
        args.add(Integer.toString(windowSeconds));
        limits.forEach(n -> args.add(n.toString()));
        reject(stringRedisTemplate.execute(HIT, keys, args.toArray()));
    }

    /**
     * 检查已有请求次数，不增加计数，供只统计失败次数的密码登录使用。
     *
     * @param keys 各限流维度的计数键
     * @param limit 各维度共用的次数上限
     */
    public void check(List<String> keys, int limit) {
        reject(stringRedisTemplate.execute(CHECK, keys, Integer.toString(limit)));
    }

    /**
     * 处理限流结果，超限或 Redis 出错时抛出业务错误。
     */
    private void reject(Long retryAfter) {
        // 1. 脚本没有返回值时按服务不可用处理
        if (retryAfter == null) {
            throw new BusinessException(
                    HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.REQUEST_PROTECTION_UNAVAILABLE);
        }
        // 2. 等待时间为正时提示稍后重试
        if (retryAfter > 0) {
            throw new BusinessException(
                    HttpConstant.STATUS_TOO_MANY_REQUESTS,
                    ErrorCodeConstant.RATE_LIMITED,
                    MessageConstant.RATE_LIMITED,
                    Math.toIntExact(retryAfter));
        }
    }
}
