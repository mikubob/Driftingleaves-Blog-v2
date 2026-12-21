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

/** 使用隔离数据库验证公开票据流程。服务没有注入任何登录会话。 */
class SubscriptionMySqlTest {

    @Test
    @SuppressWarnings("unchecked")
    void activatesOnlyLatestRequestForCurrentEnabledEmail() throws Exception {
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

            var link = new SubscriptionServiceImpl.Unsubscribe(id, email, active.getVerifiedAt(), active.getSubscribeTime());
            when(tickets.get(SubscriptionServiceImpl.ticketKey(auth, "unsubscribe", "c".repeat(43)))).thenReturn(json.writeValueAsString(link));
            service.cancelTicket("c".repeat(43));
            service.cancelTicket("c".repeat(43));
            assertEquals(2, mapper.byUser(user).getStatus());
            assertInvalid(service, "l".repeat(43));
        });
    }

    private void assertInvalid(SubscriptionServiceImpl service, String ticket) {
        BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(ticket));
        assertEquals("SUBSCRIPTION_TICKET_INVALID", error.getCode());
    }
}
