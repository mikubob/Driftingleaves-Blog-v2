package com.xuan.websocket;

import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.utils.TokenUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 在线统计一次性票据存储组件 - 负责 WebSocket 加入票据的短时签发、读取与原子核销
 * Redis 键名仅存储票据不可逆摘要并与业务其他票据前缀隔离；通过 Lua 脚本比对完整负载后原子删除，确保高并发下每张票据最多只能成功消费一次。
 */
@Component
@RequiredArgsConstructor
public class OnlineTicketStore {

    /**
     * 原子比对期望负载并删除一次性票据的 Redis Lua 脚本
     */
    private static final DefaultRedisScript<Long> CONSUME =
            RedisScriptUtils.load("lua/ticket/compare-delete.lua", Long.class);

    /**
     * Redis 字符串模板，用于读写短时在线票据
     */
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 认证配置属性，提供统一 Redis 键前缀
     */
    private final AuthProperties authProperties;

    /**
     * 签发一张 30 秒有效的一次性在线接入票据
     * 签发阶段不计入在线人数，后续读取也不会延长 30 秒有效期。
     *
     * @param value 序列化后的在线身份绑定 JSON 负载
     * @return 新生成的 43 位随机票据原文
     */
    public String issue(String value) {
        String ticket = TokenUtils.random();
        stringRedisTemplate.opsForValue().set(key(ticket), value, Duration.ofSeconds(30));
        return ticket;
    }

    /**
     * 按票据原文读取对应的绑定负载
     * 先校验 43 位随机格式再查询专用键，避免非法输入探测其他 Redis 键，不存在时统一抛出票据无效异常。
     *
     * @param ticket 客户端首帧提交的一次性票据
     * @return Redis 中保存的原始绑定 JSON 字符串
     */
    public String read(String ticket) {
        if (ticket == null || !ticket.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }
        String value = stringRedisTemplate.opsForValue().get(key(ticket));
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    /**
     * 原子比对负载并一次性核销在线票据
     * 并发重放同一票据时仅首次请求返回成功，核销失败或后续连接失败均不恢复原票据。
     *
     * @param ticket 客户端提交的一次性票据
     * @param expected 核验通过的预期原始 JSON 负载
     */
    public void consume(String ticket, String expected) {
        if (!Long.valueOf(1).equals(stringRedisTemplate.execute(CONSUME, List.of(key(ticket)), expected))) {
            throw invalid();
        }
    }

    /**
     * 构造在线票据专属 Redis 键名（仅保存票据摘要，防止明文落库）
     *
     * @param ticket 原始票据字符串
     * @return 带前缀与摘要的 Redis 键名
     */
    private String key(String ticket) {
        return authProperties.getRedisPrefix() + "online:ticket:" + TokenUtils.digest(ticket);
    }

    /**
     * 构造统一的在线票据无效 400 业务异常（不对外暴露过期或不存在等具体原因）
     *
     * @return 400 票据无效异常
     */
    public static BusinessException invalid() {
        return new BusinessException(400, "ONLINE_TICKET_INVALID", MessageConstant.ONLINE_TICKET_INVALID);
    }
}
