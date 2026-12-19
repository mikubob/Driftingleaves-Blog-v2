package com.xuan.integration;

import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import me.zhyd.oauth.cache.AuthStateCache;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 第三方授权流程存储，与 JustAuth state 分开保存，用一段 Lua 比较并删除。
 */
@Component
@RequiredArgsConstructor
public class RedisOAuthStore implements AuthStateCache {
    /** 原子校验或取出并删除一次性凭据的脚本。 */
    private static final DefaultRedisScript<Long> CONSUME =
            RedisScriptUtils.load("lua/ticket/oauth-consume.lua", Long.class);
    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /**
     * 保存授权流程或票据，按用途区分，并设置指定的有效期。
     *
     * @param kind 缓存用途
     * @param secret 授权流程标识或票据
     * @param value 待缓存的授权数据
     * @param ttl 授权数据有效期
     */
    public void save(String kind, String secret, String value, Duration ttl) {
        stringRedisTemplate.opsForValue().set(key(kind, secret), value, ttl);
    }

    /**
     * 读取授权流程或票据，格式错误、不存在或已过期时返回流程失效。
     *
     * @param kind 缓存用途
     * @param secret 授权流程标识或票据
     * @return 保存的票据内容
     */
    public String read(String kind, String secret) {
        // 1. 先检查票据格式，再访问 Redis，不能让外部输入随意拼接键。
        if (secret == null || !secret.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }

        // 2. 只取没过期的记录，格式不对、过期或重复使用都报流程失效。
        String value = stringRedisTemplate.opsForValue().get(key(kind, secret));
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    /**
     * 一次性使用授权流程，调用方先核对浏览器、操作和原会话，不匹配时不能删除。
     *
     * @param kind 缓存用途
     * @param secret 授权流程标识或票据
     * @param expected 已核对的授权数据
     */
    public void consume(String kind, String secret, String expected) {
        // 1. 在同一次 Lua 里比较完整记录并删除，并发请求只能有一个成功。
        Long consumed = stringRedisTemplate.execute(CONSUME, List.of(key(kind, secret)), expected);

        // 2. 记录改了、过期了或已经用过就拒绝，不能把旧记录放回去。
        if (!Long.valueOf(1).equals(consumed)) {
            throw invalid();
        }
    }

    /**
     * 删除 JustAuth state 缓存，流程结束后清理，不恢复已使用的授权流程。
     *
     * @param state 本次授权的随机状态值
     */
    public void deleteState(String state) {
        stringRedisTemplate.delete(key("justauth", state));
    }

    /**
     * 保存 JustAuth state，有效期单位为毫秒，未指定时使用五分钟。
     *
     * @param key 第三方授权状态键
     * @param value 待缓存的授权数据
     */
    @Override
    public void cache(String key, String value) {
        cache(key, value, 300_000);
    }

    /**
     * 保存 JustAuth state，有效期单位为毫秒，未指定时使用五分钟。
     *
     * @param key 第三方授权状态键
     * @param value 待缓存的授权数据
     * @param timeout 有效期（毫秒）
     */
    @Override
    public void cache(String key, String value, long timeout) {
        // JustAuth 的 timeout 单位是毫秒，写 Redis TTL 时别当成秒。
        save("justauth", key, value, Duration.ofMillis(timeout));
    }

    /**
     * 读取 JustAuth state，本站授权流程是否已使用另行检查。
     *
     * @param key 第三方授权状态键
     * @return 缓存的状态值，不存在时返回 null
     */
    @Override
    public String get(String key) {
        return stringRedisTemplate.opsForValue().get(key("justauth", key));
    }

    /**
     * 检查 JustAuth state 是否存在，不能代替本站授权流程的一次性使用检查。
     *
     * @param key 第三方授权状态键
     * @return 状态值是否仍在缓存中
     */
    @Override
    public boolean containsKey(String key) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key("justauth", key)));
    }

    /**
     * 生成授权缓存键，按用途区分，只使用随机票据的摘要。
     */
    private String key(String kind, String secret) {
        return authProperties.getRedisPrefix() + "oauth:" + kind + ":" + TokenUtils.digest(secret);
    }

    /**
     * 返回授权流程失效错误，不区分格式错误、过期或重复使用。
     *
     * @return 对应的业务异常
     */
    public static BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, "OAUTH_STATE_INVALID", MessageConstant.OAUTH_FLOW_EXPIRED);
    }
}
