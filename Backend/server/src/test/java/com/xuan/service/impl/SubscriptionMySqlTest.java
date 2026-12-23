package com.xuan.service.impl;

import com.xuan.config.WebMvcConfiguration;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.SubscriptionMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.vo.SubscriptionVO;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 订阅公开票据服务 MySQL 测试类 - 验证订阅服务实现类在无登录会话公开票据链路中的核心业务逻辑与边界场景
 * 覆盖隔离 MySQL 下过期旧票据拦截、禁用账号或改绑邮箱拒绝激活、确认激活一次性消费及退订票据幂等取消等场景
 */
class SubscriptionMySqlTest {

    /**
     * 验证仅匹配当前启用账号且邮箱未变更的最新订阅确认票据可激活订阅，重复确认失效，退订票据可幂等取消订阅
     */
    @Test
    @SuppressWarnings("unchecked")
    void activatesOnlyLatestRequestForCurrentEnabledEmail() throws Exception {
        // 1. 连接隔离测试库并组装带生产 JSON 配置和模拟 Redis 票据存储的订阅服务
        var database = RelationsMySqlTestDatabase.connect();
        var mapper = database.sessions().getMapper(SubscriptionMapper.class);
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> tickets = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(tickets);
        when(redis.delete(anyString())).thenReturn(true);
        var auth = new AuthProperties();
        var builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        var json = builder.build();
        var service = new SubscriptionServiceImpl(mapper, null, null, null, null, null,
                redis, auth, null, json, Clock.systemUTC());

        database.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 2. 插入测试用户与待确认订阅，验证被重发覆盖的旧确认票据失效
            var jdbc = database.jdbc();
            String email = "reader@example.test";
            jdbc.update("INSERT INTO sys_user(username, nickname, email) VALUES ('rss-test', '读者', ?)", email);
            long user = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            mapper.insert(BlogRssSubscription.builder().userId(user).status(0).email(email).build());
            var pending = mapper.byUser(user);
            long id = pending.getSubscriptionId();
            var first = new SubscriptionServiceImpl.Confirmation(user, id, email, pending.getUpdateTime());
            when(tickets.get(SubscriptionServiceImpl.ticketKey(auth, "confirm", "o".repeat(43)))).thenReturn(json.writeValueAsString(first));
            assertEquals(1, mapper.replace(pending));
            assertInvalid(service, "o".repeat(43));

            // 3. 验证账号禁用或邮箱已修改时拒绝激活；恢复正常状态后成功激活且不可重复确认
            var latest = new SubscriptionServiceImpl.Confirmation(user, id, email, mapper.byUser(user).getUpdateTime());
            when(tickets.get(SubscriptionServiceImpl.ticketKey(auth, "confirm", "l".repeat(43)))).thenReturn(json.writeValueAsString(latest));
            jdbc.update("UPDATE sys_user SET status = 0 WHERE user_id = ?", user);
            assertInvalid(service, "l".repeat(43));
            jdbc.update("UPDATE sys_user SET status = 1, email = 'changed@example.test' WHERE user_id = ?", user);
            assertInvalid(service, "l".repeat(43));
            jdbc.update("UPDATE sys_user SET email = ? WHERE user_id = ?", email, user);
            SubscriptionVO active = service.confirm("l".repeat(43));
            assertEquals(1, active.getStatus());
            assertNotNull(active.getVerifiedAt());
            assertInvalid(service, "l".repeat(43));

            // 4. 验证公开退订票据支持幂等重复退订，且退订后旧确认票据仍保持失效
            var link = new SubscriptionServiceImpl.Unsubscribe(id, email, active.getVerifiedAt(), active.getSubscribeTime());
            when(tickets.get(SubscriptionServiceImpl.ticketKey(auth, "unsubscribe", "c".repeat(43)))).thenReturn(json.writeValueAsString(link));
            service.cancelTicket("c".repeat(43));
            service.cancelTicket("c".repeat(43));
            assertEquals(2, mapper.byUser(user).getStatus());
            assertInvalid(service, "l".repeat(43));
        });
    }

    /**
     * 断言指定订阅确认票据校验失败并抛出 SUBSCRIPTION_TICKET_INVALID 业务异常
     *
     * @param service 被测订阅服务实现
     * @param ticket 待校验的确认票据字符串
     */
    private void assertInvalid(SubscriptionServiceImpl service, String ticket) {
        BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(ticket));
        assertEquals("SUBSCRIPTION_TICKET_INVALID", error.getCode());
    }
}
