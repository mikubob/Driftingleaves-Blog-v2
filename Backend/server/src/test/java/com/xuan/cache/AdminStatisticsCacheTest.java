package com.xuan.cache;

import com.xuan.cache.AdminStatisticsCache.Range;
import com.xuan.constant.CacheNames;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.vo.AdminStatisticsVO;
import com.xuan.vo.ArticleViewMetricVO;
import com.xuan.vo.ProvinceMetricVO;
import com.xuan.vo.RefererMetricVO;
import com.xuan.vo.ViewTrendVO;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.SimpleValueWrapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 校验后台统计缓存的域路由、键值格式、序列化往返、空值跳过与上下文清理。 */
class AdminStatisticsCacheTest {
    private final StatisticsMapper mapper = mock(StatisticsMapper.class);
    private final PublicCacheSerializer serializer = new PublicCacheSerializer();
    private final SerializingCacheManager cacheManager = new SerializingCacheManager(serializer);
    private final AdminStatisticsCache cache = new AdminStatisticsCache(mapper, cacheManager);

    @Test
    void routesHistoricalAndLiveRangesToSeparateCachesAndDeserializesGenerics() {
        LocalDate begin = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 2);
        Range range = new Range(begin, end);
        LocalDateTime lower = begin.atStartOfDay();
        LocalDateTime upper = end.plusDays(1).atStartOfDay();
        when(mapper.viewTrend(lower, upper, null, "day")).thenReturn(List.of(
                ViewTrendVO.builder().date(begin).pageViewCount("12").visitorCount("5").build()));

        List<ViewTrendVO> first = cache.viewTrend(range, null, true);
        List<ViewTrendVO> second = cache.viewTrend(range, null, true);

        assertEquals(2, second.size());
        assertEquals("12", second.getFirst().getPageViewCount());
        assertEquals(first, second);
        verify(mapper, times(1)).viewTrend(lower, upper, null, "day");
        assertNotNull(cacheManager.raw(CacheNames.ADMIN_STATS_HISTORY, "viewTrend:v2:2026-01-01:2026-01-02:"));
        assertNull(cacheManager.raw(CacheNames.ADMIN_STATS, "viewTrend:v2:2026-01-01:2026-01-02:"));
        assertNull(PublicCacheContext.current());

        // 包含今日的实时区间应写入短缓存，并独立于历史缓存。
        cache.viewTrend(range, "blog", false);
        assertNotNull(cacheManager.raw(CacheNames.ADMIN_STATS, "viewTrend:v2:2026-01-01:2026-01-02:blog"));
        assertNull(cacheManager.raw(CacheNames.ADMIN_STATS_HISTORY, "viewTrend:v2:2026-01-01:2026-01-02:blog"));
    }

    @Test
    void cachesOverviewProvincesArticlesAndReferersWithExpectedKeys() {
        LocalDate begin = LocalDate.of(2026, 3, 1);
        LocalDate end = LocalDate.of(2026, 3, 31);
        Range range = new Range(begin, end);
        LocalDateTime lower = begin.atStartOfDay();
        LocalDateTime upper = end.plusDays(1).atStartOfDay();
        LocalDateTime now = LocalDateTime.of(2026, 3, 31, 12, 0);

        when(mapper.overview(lower, upper, "blog", now))
                .thenReturn(AdminStatisticsVO.builder().articleCount("3").build());
        when(mapper.provinces(lower, upper, null))
                .thenReturn(List.of(ProvinceMetricVO.builder().province("北京").visitorCount("8").build()));
        when(mapper.articles(lower, upper, 10))
                .thenReturn(List.of(ArticleViewMetricVO.builder().slug("hello").pageViewCount("20").build()));
        when(mapper.referers(lower, upper, "blog", 5))
                .thenReturn(List.of(RefererMetricVO.builder().source("example.com").pageViewCount("9").build()));

        assertEquals("3", cache.overview(range, "blog", now).getArticleCount());
        assertEquals("3", cache.overview(range, "blog", now).getArticleCount());
        assertEquals("北京", cache.provinces(range, null, true).getFirst().getProvince());
        assertEquals("北京", cache.provinces(range, null, true).getFirst().getProvince());
        assertEquals("hello", cache.articles(range, 10, true).getFirst().getSlug());
        assertEquals("hello", cache.articles(range, 10, true).getFirst().getSlug());
        assertEquals("example.com", cache.referers(range, "blog", 5, false).getFirst().getSource());
        assertEquals("example.com", cache.referers(range, "blog", 5, false).getFirst().getSource());

        verify(mapper, times(1)).overview(lower, upper, "blog", now);
        verify(mapper, times(1)).provinces(lower, upper, null);
        verify(mapper, times(1)).articles(lower, upper, 10);
        verify(mapper, times(1)).referers(lower, upper, "blog", 5);

        assertNotNull(cacheManager.raw(CacheNames.ADMIN_STATS, "overview:2026-03-01:2026-03-31:blog"));
        assertNotNull(cacheManager.raw(CacheNames.ADMIN_STATS_HISTORY, "provinces:2026-03-01:2026-03-31:"));
        assertNotNull(cacheManager.raw(CacheNames.ADMIN_STATS_HISTORY, "articles:2026-03-01:2026-03-31:10"));
        assertNotNull(cacheManager.raw(CacheNames.ADMIN_STATS, "referers:2026-03-01:2026-03-31:blog:5"));
    }

    @Test
    void doesNotCacheNullResult() {
        LocalDate day = LocalDate.of(2026, 4, 1);
        LocalDateTime lower = day.atStartOfDay();
        LocalDateTime upper = day.plusDays(1).atStartOfDay();
        LocalDateTime now = LocalDateTime.of(2026, 4, 1, 8, 0);
        when(mapper.overview(lower, upper, null, now)).thenReturn(null);

        assertNull(cache.overview(new Range(day, day), null, now));
        assertNull(cache.overview(new Range(day, day), null, now));
        verify(mapper, times(2)).overview(lower, upper, null, now);
        assertNull(cacheManager.raw(CacheNames.ADMIN_STATS, "overview:2026-04-01:2026-04-01:"));
    }

    @Test
    void closesPublicCacheContextWhenCacheReadThrows() {
        CacheManager failingManager = mock(CacheManager.class);
        Cache failingCache = mock(Cache.class);
        when(failingManager.getCache(CacheNames.ADMIN_STATS_HISTORY)).thenReturn(failingCache);
        when(failingCache.get(any())).thenThrow(new IllegalStateException("cache failure"));

        AdminStatisticsCache failingStatsCache = new AdminStatisticsCache(mapper, failingManager);
        LocalDate day = LocalDate.of(2026, 5, 1);
        assertThrows(IllegalStateException.class,
                () -> failingStatsCache.provinces(new Range(day, day), null, true));
        assertNull(PublicCacheContext.current());
    }

    /** 模拟真实 RedisCache 行为：按 PublicCacheSerializer 写入字节并依赖 PublicCacheContext 反序列化。 */
    private static final class SerializingCacheManager implements CacheManager {
        private final Map<String, SerializingCache> caches = new ConcurrentHashMap<>();

        private SerializingCacheManager(PublicCacheSerializer serializer) {
            caches.put(CacheNames.ADMIN_STATS, new SerializingCache(CacheNames.ADMIN_STATS, serializer));
            caches.put(CacheNames.ADMIN_STATS_HISTORY, new SerializingCache(CacheNames.ADMIN_STATS_HISTORY, serializer));
        }

        @Override
        public Cache getCache(String name) {
            return caches.get(name);
        }

        @Override
        public Collection<String> getCacheNames() {
            return caches.keySet();
        }

        private byte[] raw(String cacheName, String key) {
            SerializingCache target = caches.get(cacheName);
            return target == null ? null : target.store.get(key);
        }
    }

    private static final class SerializingCache implements Cache {
        private final String name;
        private final PublicCacheSerializer serializer;
        private final Map<Object, byte[]> store = new ConcurrentHashMap<>();

        private SerializingCache(String name, PublicCacheSerializer serializer) {
            this.name = name;
            this.serializer = serializer;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public Object getNativeCache() {
            return store;
        }

        @Override
        public ValueWrapper get(Object key) {
            byte[] bytes = store.get(key);
            if (bytes == null) {
                return null;
            }
            return new SimpleValueWrapper(serializer.deserialize(bytes));
        }

        @Override
        public <T> T get(Object key, Class<T> type) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T get(Object key, Callable<T> valueLoader) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void put(Object key, Object value) {
            store.put(key, serializer.serialize(value));
        }

        @Override
        public void evict(Object key) {
            store.remove(key);
        }

        @Override
        public void clear() {
            store.clear();
        }
    }
}
