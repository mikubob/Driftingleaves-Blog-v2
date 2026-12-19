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
 * 在线票据存储，使用专用键，核对来源、身份和完整数据后一次性删除。
 */
@Component
@RequiredArgsConstructor
public class OnlineTicketStore {
    /** 原子校验或取出并删除一次性凭据的脚本。 */
    private static final DefaultRedisScript<Long> CONSUME =
            RedisScriptUtils.load("lua/ticket/online-consume.lua", Long.class);
    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /**
     * 生成在线票据，此时不增加在线人数，读取时不延长有效期。
     *
     * @param value 序列化后的在线身份信息
     * @return 供握手使用的一次性票据
     */
    public String issue(String value) {
        String ticket = TokenUtils.random();
        stringRedisTemplate.opsForValue().set(key(ticket), value, Duration.ofSeconds(30));
        return ticket;
    }

    /**
     * 读取在线票据，拒绝无效格式，不访问其他 Redis 键或返回原票据。
     *
     * @param ticket 随机票据
     * @return 保存的票据内容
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
     * 一次性使用在线票据，并发请求只能成功一次，失败后不恢复票据。
     *
     * @param ticket 随机票据
     * @param expected 已核对的票据内容
     */
    public void consume(String ticket, String expected) {
        if (!Long.valueOf(1).equals(stringRedisTemplate.execute(CONSUME, List.of(key(ticket)), expected))) {
            throw invalid();
        }
    }

    /**
     * 生成在线票据缓存键，只保存摘要，与其他票据分开。
     */
    private String key(String ticket) {
        return authProperties.getRedisPrefix() + "online:ticket:" + TokenUtils.digest(ticket);
    }

    /**
     * 返回票据无效错误，不透露具体原因。
     *
     * @return 对应的业务异常
     */
    public static BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, "ONLINE_TICKET_INVALID", MessageConstant.ONLINE_TICKET_INVALID);
    }
}
