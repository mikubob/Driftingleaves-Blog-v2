package com.xuan.service.impl;

import com.xuan.config.RedisConfiguration;
import com.xuan.constant.CacheConstant;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.VisitorMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.TokenUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 通过 Spring 代理验证授权、封禁的命中、失效及 Redis 故障处理。 */
class AccessCacheTest {
    private static final String IP = "192.0.2.1";
    private static final String DIGEST = TokenUtils.digest(IP);
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final VisitorMapper visitors = mock(VisitorMapper.class);
    private final AuthorizationMapper authorization = mock(AuthorizationMapper.class);
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();

    @EnableCaching
    static class CachingConfig {
    }

    AccessCacheTest() {
        context.register(IpBlockService.class, AuthorizationService.class);
        context.registerBean(Clock.class, () -> clock);
        context.registerBean(VisitorMapper.class, () -> visitors);
        context.registerBean(AuthorizationMapper.class, () -> authorization);
        context.registerBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));
    }

    @AfterEach
    void close() {
        context.close();
    }

    @Test
    void cachesBlockUntilEvictionAndChecksExactExpiry() {
        context.register(CachingConfig.class, ConcurrentMapCacheManager.class);
        context.refresh();
        IpBlockService cache = context.getBean(IpBlockService.class);
        var summary = new VisitorMapper.IpBlockSummary();
        summary.setActiveCount(1);
        summary.setLatestUntil(now.plusSeconds(10));
        when(visitors.activeIpBlockSummary(IP, now)).thenReturn(summary).thenReturn(null);

        assertTrue(cache.getState(DIGEST, IP).isActiveAt(9999));
        assertFalse(cache.getState(DIGEST, IP).isActiveAt(10000));
        verify(visitors).activeIpBlockSummary(IP, now);
        cache.evictAfterCommit(List.of(IP, IP));
        assertFalse(cache.getState(DIGEST, IP).blocked());
        verify(visitors, times(2)).activeIpBlockSummary(IP, now);
    }

    @Test
    void evictsOnlyAffectedUsers() {
        context.register(CachingConfig.class, ConcurrentMapCacheManager.class);
        context.refresh();
        AuthorizationService cache = context.getBean(AuthorizationService.class);
        when(authorization.roleCodes(1L)).thenReturn(List.of("author")).thenReturn(List.of());
        cache.loadCapabilities(1);
        cache.loadCapabilities(2);
        assertEquals(List.of("author"), cache.loadCapabilities(1).getRoleCodes());
        cache.evictAfterCommit(1);
        assertEquals(List.of(), cache.loadCapabilities(1).getRoleCodes());
        cache.loadCapabilities(2);
        verify(authorization).grants(2);
        cache.evictAfterCommit(List.of(1L, 2L));
        cache.loadCapabilities(1);
        cache.loadCapabilities(2);
        verify(authorization, times(3)).grants(1);
        verify(authorization, times(2)).grants(2);
    }

    static class Evictions {
        @CacheEvict(cacheNames = CacheConstant.IP_BLOCK, key = "#p0")
        public void evict(String key) {
        }

        @CacheEvict(cacheNames = CacheConstant.IP_BLOCK, allEntries = true)
        public void clear() {
        }
    }

    @Test
    void toleratesRedisErrorsButPropagatesDatabaseErrors() {
        RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
        when(factory.getConnection()).thenThrow(new IllegalStateException("Redis unavailable"));
        context.register(RedisConfiguration.class, AuthProperties.class, Evictions.class);
        context.registerBean(RedisConnectionFactory.class, () -> factory);
        context.refresh();
        IpBlockService cache = context.getBean(IpBlockService.class);
        var databaseFailure = new IllegalStateException("database unavailable");
        when(visitors.activeIpBlockSummary(IP, now)).thenReturn(null).thenThrow(databaseFailure);

        assertFalse(cache.getState(DIGEST, IP).blocked());
        verify(factory, times(2)).getConnection();
        Evictions evictions = context.getBean(Evictions.class);
        evictions.evict(DIGEST);
        evictions.clear();
        verify(factory, times(4)).getConnection();

        cache.evictAfterCommit(List.of(IP));
        context.getBean(AuthorizationService.class).evictAfterCommit(1L);
        verify(factory, times(6)).getConnection();
        assertSame(databaseFailure, assertThrows(IllegalStateException.class, () -> cache.getState(DIGEST, IP)));
        verify(visitors, times(2)).activeIpBlockSummary(IP, now);
    }
}
