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

/**
 * 访问控制缓存服务测试类 - 验证授权与 IP 封禁缓存服务的核心业务逻辑与边界场景
 * 覆盖缓存命中与精准过期判断、指定用户按需失效，以及 Redis 异常容错与数据库异常透传等场景
 */
class AccessCacheTest {
    private static final String IP = "192.0.2.1";
    private static final String DIGEST = TokenUtils.digest(IP);
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final VisitorMapper visitors = mock(VisitorMapper.class);
    private final AuthorizationMapper authorization = mock(AuthorizationMapper.class);
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();

    /**
     * 缓存测试配置类
     * 启用 Spring 缓存代理以验证缓存注解生效
     */
    @EnableCaching
    static class CachingConfig {
    }

    /**
     * 初始化访问控制缓存测试上下文
     * 注册被测缓存服务与固定时钟、Mapper 等测试替身
     */
    AccessCacheTest() {
        context.register(IpBlockService.class, AuthorizationService.class);
        context.registerBean(Clock.class, () -> clock);
        context.registerBean(VisitorMapper.class, () -> visitors);
        context.registerBean(AuthorizationMapper.class, () -> authorization);
        context.registerBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));
    }

    /**
     * 每个测试用例结束后关闭 Spring 容器，释放测试上下文资源
     */
    @AfterEach
    void close() {
        context.close();
    }

    /**
     * 验证 IP 封禁状态在缓存失效前持续命中，并按精确过期时间判断是否生效
     */
    @Test
    void cachesBlockUntilEvictionAndChecksExactExpiry() {
        // 1. 启动本地内存缓存并配置 IP 封禁记录与查询替身
        context.register(CachingConfig.class, ConcurrentMapCacheManager.class);
        context.refresh();
        IpBlockService cache = context.getBean(IpBlockService.class);
        var summary = new VisitorMapper.IpBlockSummary();
        summary.setActiveCount(1);
        summary.setLatestUntil(now.plusSeconds(10));
        when(visitors.activeIpBlockSummary(IP, now)).thenReturn(summary).thenReturn(null);

        // 2. 校验缓存命中以及过期边界时刻的生效状态
        assertTrue(cache.getState(DIGEST, IP).isActiveAt(9999));
        assertFalse(cache.getState(DIGEST, IP).isActiveAt(10000));
        verify(visitors).activeIpBlockSummary(IP, now);

        // 3. 触发提交后缓存驱逐，验证后续查询回源数据库获取最新状态
        cache.evictAfterCommit(List.of(IP, IP));
        assertFalse(cache.getState(DIGEST, IP).blocked());
        verify(visitors, times(2)).activeIpBlockSummary(IP, now);
    }

    /**
     * 验证权限缓存失效时仅清除受影响用户的缓存，不影响其他已缓存用户
     */
    @Test
    void evictsOnlyAffectedUsers() {
        // 1. 启动本地缓存并分别加载两位用户的权限能力
        context.register(CachingConfig.class, ConcurrentMapCacheManager.class);
        context.refresh();
        AuthorizationService cache = context.getBean(AuthorizationService.class);
        when(authorization.roleCodes(1L)).thenReturn(List.of("author")).thenReturn(List.of());
        cache.loadCapabilities(1);
        cache.loadCapabilities(2);
        assertEquals(List.of("author"), cache.loadCapabilities(1).getRoleCodes());

        // 2. 单独驱逐用户 1 缓存，确认仅用户 1 回源，用户 2 仍命中缓存
        cache.evictAfterCommit(1);
        assertEquals(List.of(), cache.loadCapabilities(1).getRoleCodes());
        cache.loadCapabilities(2);
        verify(authorization).grants(2);

        // 3. 批量驱逐两位用户缓存，验证两者均重新回源查询
        cache.evictAfterCommit(List.of(1L, 2L));
        cache.loadCapabilities(1);
        cache.loadCapabilities(2);
        verify(authorization, times(3)).grants(1);
        verify(authorization, times(2)).grants(2);
    }

    /**
     * 缓存清理代理辅助类
     * 用于触发单个键驱逐与全量清空，验证 Redis 异常容错处理器行为
     */
    static class Evictions {
        /**
         * 驱逐指定 IP 摘要对应的封禁缓存条目
         *
         * @param key 缓存键（IP 摘要）
         */
        @CacheEvict(cacheNames = CacheConstant.IP_BLOCK, key = "#p0")
        public void evict(String key) {
        }

        /**
         * 清空全部 IP 封禁缓存条目
         */
        @CacheEvict(cacheNames = CacheConstant.IP_BLOCK, allEntries = true)
        public void clear() {
        }
    }

    /**
     * 验证 Redis 不可用时缓存读写与清理能够降级容错，而数据库异常必须原样向上抛出
     */
    @Test
    void toleratesRedisErrorsButPropagatesDatabaseErrors() {
        // 1. 构造必然失败的 Redis 连接工厂并启动容器
        RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
        when(factory.getConnection()).thenThrow(new IllegalStateException("Redis unavailable"));
        context.register(RedisConfiguration.class, AuthProperties.class, Evictions.class);
        context.registerBean(RedisConnectionFactory.class, () -> factory);
        context.refresh();
        IpBlockService cache = context.getBean(IpBlockService.class);
        var databaseFailure = new IllegalStateException("database unavailable");
        when(visitors.activeIpBlockSummary(IP, now)).thenReturn(null).thenThrow(databaseFailure);

        // 2. 验证 Redis 故障下读取、驱逐与清空均降级放行不中断流程
        assertFalse(cache.getState(DIGEST, IP).blocked());
        verify(factory, times(2)).getConnection();
        Evictions evictions = context.getBean(Evictions.class);
        evictions.evict(DIGEST);
        evictions.clear();
        verify(factory, times(4)).getConnection();

        cache.evictAfterCommit(List.of(IP));
        context.getBean(AuthorizationService.class).evictAfterCommit(1L);
        verify(factory, times(6)).getConnection();

        // 3. 验证数据库查询发生异常时直接抛出原始异常
        assertSame(databaseFailure, assertThrows(IllegalStateException.class, () -> cache.getState(DIGEST, IP)));
        verify(visitors, times(2)).activeIpBlockSummary(IP, now);
    }
}
