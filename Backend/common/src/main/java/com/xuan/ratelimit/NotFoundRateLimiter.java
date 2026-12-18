package com.xuan.ratelimit;

import com.xuan.constant.ErrorCode;
import com.xuan.constant.TrafficMessages;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScripts;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 404 限流，反复访问不存在的地址时临时封禁客户端 IP，不使用客户端自报的统计标识。
 */
@Component
@RequiredArgsConstructor
public class NotFoundRateLimiter {

    /** 检查限流状态的脚本。 */
    private static final DefaultRedisScript<Long> CHECK =
            RedisScripts.load("lua/ratelimit/not-found-check.lua", Long.class);

    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /**
     * 检查 IP 是否被封禁，访问不延长原封禁时间。
     *
     * @param ip 客户端 IP
     */
    public void check(String ip) {
        execute(ip, "check");
    }

    /**
     * 记录 404 次数，前后端共用计数，第 21 次通过脚本一次性设置一天封禁。
     *
     * @param ip 客户端 IP
     */
    public void record(String ip) {
        execute(ip, "record");
    }

    /**
     * 执行封禁检查脚本，不保存完整 IP，Redis 故障时拒绝请求。
     */
    private void execute(String ip, String operation) {
        if (ip == null) {
            throw new BusinessException(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCode.SERVICE_UNAVAILABLE, TrafficMessages.IP_UNAVAILABLE);
        }
        String prefix = authProperties.getRedisPrefix() + "abuse:ip:" + TokenUtils.digest(ip);
        Long remaining;
        try {
            remaining = stringRedisTemplate.execute(CHECK, List.of(prefix + ":404", prefix + ":blocked"), operation);
        } catch (DataAccessException exception) {
            throw new BusinessException(
                    HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    ErrorCode.SERVICE_UNAVAILABLE,
                    TrafficMessages.REQUEST_PROTECTION_UNAVAILABLE);
        }
        if (remaining == null) {
            throw new BusinessException(
                    HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    ErrorCode.SERVICE_UNAVAILABLE,
                    TrafficMessages.REQUEST_PROTECTION_UNAVAILABLE);
        }
        if (remaining > 0) {
            throw new BusinessException(
                    HttpServletResponse.SC_FORBIDDEN,
                    ErrorCode.ACCESS_BLOCKED,
                    TrafficMessages.ACCESS_TEMPORARILY_BLOCKED,
                    Math.toIntExact(remaining));
        }
    }
}
