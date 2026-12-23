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

/**
 * Redis 缓存配置测试类 - 验证 RedisConfiguration 的多态缓存序列化安全边界与缓存域 TTL 配置
 * 覆盖泛型分页与不可变集合还原、大整数与时间字段保留、有序 Map 与多态白名单拦截，以及统计缓存域配置等场景
 */
class RedisConfigurationTest {
    private final RedisSerializer<Object> serializer = new RedisConfiguration().cacheSerializer();

    /**
     * 验证泛型分页结果与不可变集合、Map 经缓存序列化往返后保留真实元素类型
     */
    @Test
    void restoresGenericPageAndImmutableLists() {
        // 1. 验证分页封装及其内部 VO 元素类型无损还原
        var article = ArticlePublicVO.builder().articleId(42L).tags(List.of()).build();
        var page = new PageResult<>(1, 10, "1", "1", List.of(article));
        var restored = assertInstanceOf(PageResult.class, roundTrip(page));
        assertInstanceOf(ArticlePublicVO.class, restored.records().getFirst());
        assertEquals(page, restored);

        // 2. 验证不可变列表、空列表及不可变 Map 的序列化往返
        var trend = ViewTrendVO.builder().date(LocalDate.of(2026, 1, 1)).pageViewCount("10").build();
        assertEquals(List.of(trend), roundTrip(List.of(trend)));
        assertEquals(List.of(), roundTrip(List.of()));
        assertEquals(Map.of("day", trend), roundTrip(Map.of("day", trend)));
    }

    /**
     * 验证文章详情中的无符号大整数、纳秒时间戳、Markdown 原文与 RSS 文本可准确还原
     */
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

    /**
     * 验证内部封禁状态记录与权限能力中的有序 TreeMap 经多态 JSON 序列化后保持原类型
     */
    @Test
    void restoresAccessStateAndOrderedScopes() {
        // 1. 核对 IP 封禁状态内部类的全限定名及序列化往返
        var state = new IpBlockState(true, 1234567890123L);
        // Redis 多态 JSON 使用完整类型名，重构包时须保持可读。
        assertEquals("com.xuan.service.impl.IpBlockService$IpBlockState", state.getClass().getName());
        assertEquals(state, roundTrip(state));

        // 2. 核对用户能力视图中的 TreeMap 有序集合类型保留
        var capabilities = CapabilitiesVO.builder()
                .roleCodes(List.of("author"))
                .permissionCodes(List.of("read", "write"))
                .dataScopes(new TreeMap<>(Map.of("read", "ALL", "write", "SELF")))
                .build();
        var restored = assertInstanceOf(CapabilitiesVO.class, roundTrip(capabilities));
        assertInstanceOf(TreeMap.class, restored.getDataScopes());
        assertEquals(capabilities, restored);
    }

    /**
     * 验证多态反序列化白名单仅放行应用自身包与常用 JDK 类型，拒绝危险外部类
     */
    @Test
    void allowsApplicationAndCommonJdkPackagesOnly() {
        assertEquals(new PageQueryDTO(), roundTrip(new PageQueryDTO()));
        assertEquals(new Date(0), roundTrip(new Date(0)));
        byte[] outside = serializer.serialize(new File("outside"));
        assertThrows(SerializationException.class, () -> serializer.deserialize(outside));
    }

    /**
     * 验证前后台统计缓存域均配置为 5 分钟过期，且缓存管理器关闭事务延迟写
     */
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

    /**
     * 对目标对象执行一次完整的缓存序列化与反序列化往返
     *
     * @param value 待测试缓存值
     * @return 反序列化还原后的对象
     */
    private Object roundTrip(Object value) {
        return serializer.deserialize(serializer.serialize(value));
    }
}
