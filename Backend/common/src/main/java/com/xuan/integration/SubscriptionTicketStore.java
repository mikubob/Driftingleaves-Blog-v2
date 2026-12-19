package com.xuan.integration;

import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 邮件票据存储，使用专用键，确认票据只能用一次，退订票据可重复读取。
 */
@Component
@RequiredArgsConstructor
public class SubscriptionTicketStore {
    /** 更新申请轮次并保存确认票据的脚本。 */
    private static final DefaultRedisScript<Long> ISSUE =
            RedisScriptUtils.load("lua/ticket/subscription-issue.lua", Long.class);
    /** 原子校验或取出并删除一次性凭据的脚本。 */
    private static final DefaultRedisScript<Long> CONSUME =
            RedisScriptUtils.load("lua/ticket/subscription-consume.lua", Long.class);
    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /**
     * 生成订阅确认票据，持有用户和订阅锁时更新申请轮次，旧票据立即失效。
     *
     * @param ticket 随机票据
     * @param user 申请订阅的用户 ID
     * @param round 本次订阅申请的轮次
     * @param value 序列化后的订阅信息
     */
    public void issue(String ticket, long user, String round, String value) {
        stringRedisTemplate.execute(ISSUE, List.of(key("confirm", ticket), roundKey(user)), value, round);
    }

    /**
     * 读取订阅确认票据，不立即删除，身份、邮箱和当前状态在加锁事务中检查。
     *
     * @param kind 缓存用途
     * @param ticket 随机票据
     * @return 保存的票据内容
     */
    public String read(String kind, String ticket) {
        if (ticket == null || !ticket.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }
        String value = stringRedisTemplate.opsForValue().get(key(kind, ticket));
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    /**
     * 一次性使用订阅确认票据，完整数据和申请轮次匹配后才删除，不能消耗其他账号的票据。
     *
     * @param ticket 随机票据
     * @param user 申请订阅的用户 ID
     * @param round 本次订阅申请的轮次
     * @param expected 已核对的票据内容
     */
    public void consume(String ticket, long user, String round, String expected) {
        if (!Long.valueOf(1).equals(stringRedisTemplate.execute(CONSUME, List.of(key("confirm", ticket), roundKey(user)), expected, round))) {
            throw invalid();
        }
    }

    /**
     * 生成新的退订轮次标识，另存随机值，避免同一毫秒重新订阅时旧链接又生效。
     *
     * @param subscription 订阅记录 ID
     */
    public void newDeliveryRound(long subscription) {
        stringRedisTemplate.opsForValue().set(deliveryKey(subscription), TokenUtils.random());
    }

    /**
     * 获取当前退订轮次，缺失时拒绝旧链接，不根据时间推算。
     *
     * @param subscription 订阅记录 ID
     * @return 当前退订轮次标识，缓存缺失时返回 null
     */
    public String deliveryRound(long subscription) {
        return stringRedisTemplate.opsForValue().get(deliveryKey(subscription));
    }

    /**
     * 生成邮件退订票据，只在发信时创建，仅用于对应订阅的退订。
     *
     * @param value 序列化后的订阅信息
     * @return 本次邮件使用的退订票据
     */
    public String unsubscribeTicket(String value) {
        String ticket = TokenUtils.random();
        stringRedisTemplate.opsForValue().set(key("unsubscribe", ticket), value, Duration.ofDays(30));
        return ticket;
    }

    /**
     * 生成票据缓存键，只使用摘要，不保存原票据。
     */
    private String key(String kind, String ticket) {
        return authProperties.getRedisPrefix() + "subscription:" + kind + ":" + TokenUtils.digest(ticket);
    }

    /**
     * 生成申请轮次缓存键，每个用户只保留当前轮次。
     */
    private String roundKey(long user) {
        return authProperties.getRedisPrefix() + "subscription:application:" + user;
    }

    /**
     * 生成退订轮次缓存键，该轮次不用于登录认证。
     */
    private String deliveryKey(long subscription) {
        return authProperties.getRedisPrefix() + "subscription:delivery:" + subscription;
    }

    /**
     * 返回邮件票据无效错误，不透露账号、邮箱或过期原因。
     *
     * @return 对应的业务异常
     */
    public static BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, "SUBSCRIPTION_TICKET_INVALID", MessageConstant.SUBSCRIPTION_TICKET_INVALID);
    }
}
