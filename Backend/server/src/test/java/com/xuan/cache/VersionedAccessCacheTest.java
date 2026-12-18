package com.xuan.cache;

import com.xuan.properties.AuthProperties;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/** 缓存未返回版本时，数据库查询结果或异常都应直接交给调用方。 */
class VersionedAccessCacheTest {

    private final VersionedAccessCache cache = new VersionedAccessCache(
            mock(StringRedisTemplate.class), new AuthProperties(), Clock.systemUTC());

    @Test
    void returnsDatabaseValueWithoutCacheVersion() {
        String value = cache.getOrLoad("scope", "1", Duration.ofMinutes(1), String.class, () -> "SELF");
        assertEquals("SELF", value);
    }

    @Test
    void propagatesDatabaseFailureWithoutRetryingAsCacheMiss() {
        AtomicInteger attempts = new AtomicInteger();
        IllegalStateException failure = new IllegalStateException("数据库查询失败");
        IllegalStateException actual = assertThrows(IllegalStateException.class,
                () -> cache.getOrLoad("scope", "1", Duration.ofMinutes(1), String.class, () -> {
                    attempts.incrementAndGet();
                    throw failure;
                }));
        assertSame(failure, actual);
        assertEquals(1, attempts.get());
    }
}
