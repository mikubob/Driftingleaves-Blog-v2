package com.xuan.config;

import com.xuan.constant.CacheConstant;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.properties.AuthProperties;
import com.xuan.result.PageResult;
import com.xuan.service.impl.IpBlockService.IpBlockState;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.ViewTrendVO;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;

import java.io.File;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/** 按缓存实际使用的 Object 根类型往返，避免集合元素丢失类型。 */
class RedisConfigurationTest {
    private final RedisSerializer<Object> serializer = new RedisConfiguration().cacheSerializer();

    @Test
    void restoresGenericPageAndImmutableLists() {
        var article = ArticlePublicVO.builder().articleId(42L).tags(List.of()).build();
        var page = new PageResult<>(1, 10, "1", "1", List.of(article));
        var restored = assertInstanceOf(PageResult.class, roundTrip(page));
        assertInstanceOf(ArticlePublicVO.class, restored.records().getFirst());
        assertEquals(page, restored);

        var trend = ViewTrendVO.builder().date(LocalDate.of(2026, 1, 1)).pageViewCount("10").build();
        assertEquals(List.of(trend), roundTrip(List.of(trend)));
        assertEquals(List.of(), roundTrip(List.of()));
        assertEquals(Map.of("day", trend), roundTrip(Map.of("day", trend)));
    }

    @Test
    void preservesArticleFieldsAndFeedText() {
        var detail = ArticlePublicDetailVO.builder()
                .viewCount(new BigInteger("18446744073709551615"))
                .publishTime(LocalDateTime.of(2026, 1, 1, 12, 30, 45, 123456789))
                .markdownContent("![](https://cdn.example.com/image.png)")
                .build();
        assertEquals(detail, roundTrip(detail));
        var fields = Map.of("count", detail.getViewCount(), "time", detail.getPublishTime());
        assertEquals(fields, roundTrip(fields));
        assertEquals("<rss/>", roundTrip("<rss/>"));
        var category = BlogCategory.builder().categoryId(12L).build();
        assertEquals(category, roundTrip(category));
    }

    @Test
    void restoresAccessStateAndOrderedScopes() {
        var state = new IpBlockState(true, 1234567890123L);
        // Redis 多态 JSON 使用完整类型名，重构包时须保持可读。
        assertEquals("com.xuan.service.impl.IpBlockService$IpBlockState", state.getClass().getName());
        assertEquals(state, roundTrip(state));
        var capabilities = CapabilitiesVO.builder()
                .roleCodes(List.of("author"))
                .permissionCodes(List.of("read", "write"))
                .dataScopes(new TreeMap<>(Map.of("read", "ALL", "write", "SELF")))
                .build();
        var restored = assertInstanceOf(CapabilitiesVO.class, roundTrip(capabilities));
        assertInstanceOf(TreeMap.class, restored.getDataScopes());
        assertEquals(capabilities, restored);
    }

    @Test
    void allowsApplicationAndCommonJdkPackagesOnly() {
        assertEquals(new PageQueryDTO(), roundTrip(new PageQueryDTO()));
        assertEquals(new Date(0), roundTrip(new Date(0)));
        byte[] outside = serializer.serialize(new File("outside"));
        assertThrows(SerializationException.class, () -> serializer.deserialize(outside));
    }

    @Test
    void usesFiveMinutesForBothStatisticsDomainsWithoutDeferredWrites() {
        var config = new RedisConfiguration();
        var manager = config.cacheManager(mock(RedisConnectionFactory.class),
                new AuthProperties(), config.cacheSerializer());
        manager.afterPropertiesSet();
        assertFalse(manager.isTransactionAware());
        for (String name : List.of(CacheConstant.STATISTICS, CacheConstant.ADMIN_STATS)) {
            var ttl = manager.getCacheConfigurations().get(name).getTtlFunction();
            assertEquals(Duration.ofMinutes(5), ttl.getTimeToLive("stats", null));
        }
    }

    private Object roundTrip(Object value) {
        return serializer.deserialize(serializer.serialize(value));
    }
}
