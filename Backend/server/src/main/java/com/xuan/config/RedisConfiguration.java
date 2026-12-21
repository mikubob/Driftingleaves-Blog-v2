package com.xuan.config;

import cn.dev33.satoken.dao.SaTokenDaoForRedisTemplate;
import com.xuan.constant.CacheConstant;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScriptUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.JacksonObjectReader;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.DefaultTyping;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 统一配置查询缓存，独立于会话、限流和票据使用的 Redis 存储。 */
@Slf4j
@Configuration
// 位于限流（50）和事务（100）之间，让写方法自身的事务先提交再清理缓存。
@EnableCaching(order = 75)
public class RedisConfiguration implements CachingConfigurer {

    /** 缓存独立使用 Jackson 3，按业务包和常用 JDK 包限制反序列化类型。 */
    @Bean
    public JacksonJsonRedisSerializer<Object> cacheSerializer() {
        // 限制缓存可还原的类型
        var types = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("com.xuan.")
                .allowIfSubType("java.util.")
                .allowIfSubType("java.time.")
                .allowIfSubType("java.math.")
                .allowIfSubType("java.lang.")
                .build();
        // 保留多态对象和记录的类型信息
        JsonMapper mapper = JsonMapper.builder()
                .activateDefaultTyping(types, DefaultTyping.NON_FINAL_AND_RECORDS)
                .build();
        // 按 Object 声明根值，使 List.of() 等 final 实现也带上类型信息。
        var writer = mapper.writerFor(Object.class);
        return new JacksonJsonRedisSerializer<>(mapper, mapper.constructType(Object.class),
                JacksonObjectReader.create(), (ignored, value) -> writer.writeValueAsBytes(value));
    }

    /** 普通键和哈希字段用字符串，值共用缓存 JSON 格式。 */
    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory factory,
            JacksonJsonRedisSerializer<Object> serializer) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);
        template.setKeySerializer(StringRedisSerializer.UTF_8);
        template.setHashKeySerializer(StringRedisSerializer.UTF_8);
        template.setValueSerializer(serializer);
        template.setHashValueSerializer(serializer);
        return template;
    }

    /** 读取失败按未命中处理，写入或失效失败只告警，旧值由 TTL 清理。 */
    @Bean
    @Override
    public CacheErrorHandler errorHandler() {
        // 键可能包含搜索词、用户 ID 或 IP 摘要，日志只记录缓存域和异常类型。
        return new CacheErrorHandler() {
            /** 读取失败时允许业务查询回源。 */
            @Override
            public void handleCacheGetError(RuntimeException error, Cache cache, Object key) {
                log.warn("缓存读取失败，回源查询，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }

            /** 记录回填失败，保留本次查询结果。 */
            @Override
            public void handleCachePutError(RuntimeException error, Cache cache, Object key, Object value) {
                log.warn("缓存回填失败，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }

            /** 删除失败时告警，等待缓存过期。 */
            @Override
            public void handleCacheEvictError(RuntimeException error, Cache cache, Object key) {
                log.warn("缓存删除失败，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }

            /** 记录清空失败的缓存域。 */
            @Override
            public void handleCacheClearError(RuntimeException error, Cache cache) {
                log.warn("缓存清空失败，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }
        };
    }

    /** 默认缓存 30 分钟，按更新频率调整。 */
    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory factory, AuthProperties auth,
            JacksonJsonRedisSerializer<Object> serializer) {
        // 统一键前缀、序列化方式和默认有效期
        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
                .disableCachingNullValues()
                .computePrefixWith(name -> auth.getRedisPrefix() + "cache:" + name + ":")
                .serializeKeysWith(SerializationPair.fromSerializer(StringRedisSerializer.UTF_8))
                .serializeValuesWith(SerializationPair.fromSerializer(serializer))
                .entryTtl(Duration.ofMinutes(30));

        Map<String, RedisCacheConfiguration> configs = new LinkedHashMap<>();
        for (String name : List.of(CacheConstant.HOME, CacheConstant.SOCIAL, CacheConstant.EXPERIENCES,
                CacheConstant.SKILLS, CacheConstant.LINKS, CacheConstant.MUSIC, CacheConstant.CONFIGS)) {
            configs.put(name, defaults.entryTtl(Duration.ofHours(1)));
        }
        for (String name : List.of(CacheConstant.CATEGORIES, CacheConstant.TAGS, CacheConstant.AUTHORS,
                CacheConstant.ARCHIVES, CacheConstant.RSS, CacheConstant.SITEMAP)) {
            configs.put(name, defaults);
        }
        configs.put(CacheConstant.ARTICLE_DETAIL, defaults.entryTtl(Duration.ofMinutes(15)));
        configs.put(CacheConstant.ARTICLES, defaults.entryTtl(Duration.ofMinutes(10)));
        for (String name : List.of(CacheConstant.STATISTICS, CacheConstant.ADMIN_STATS, CacheConstant.USER_AUTHZ)) {
            configs.put(name, defaults.entryTtl(Duration.ofMinutes(5)));
        }
        for (String name : List.of(CacheConstant.SEARCH, CacheConstant.RANKINGS, CacheConstant.IP_BLOCK)) {
            configs.put(name, defaults.entryTtl(Duration.ofSeconds(60)));
        }
        configs.put(CacheConstant.COMMENTS, defaults.entryTtl(Duration.ofSeconds(30)));
        configs.put(CacheConstant.MESSAGES, defaults.entryTtl(Duration.ofSeconds(30)));

        // 分批扫描清理整域，同步写入以捕获异常。
        RedisCacheWriter writer = RedisCacheWriter.create(factory, options -> options
                .batchStrategy(BatchStrategies.scan(100))
                .immediateWrites());
        return RedisCacheManager.builder(writer)
                .cacheDefaults(defaults)
                .withInitialCacheConfigurations(configs)
                .build();
    }

    private static final DefaultRedisScript<Long> SET_KEEP_TTL =
            RedisScriptUtils.load("lua/session/set-keep-ttl.lua", Long.class);

    /** 配置 Redis 会话存储，复用官方 DAO 并添加本站前缀，避免与其他应用混用。 */
    @Bean
    @Primary
    public SaTokenDaoForRedisTemplate sessionDao(RedisConnectionFactory factory, AuthProperties properties) {
        // 沿用官方 DAO，只补上保留 TTL 和本站键前缀的行为。
        SaTokenDaoForRedisTemplate dao = new SaTokenDaoForRedisTemplate() {
            /** 更新会话并保留过期时间，Redis 5 不支持 KEEPTTL，改用脚本，已过期的会话不再写入。 */
            @Override
            public void setStringAndKeepTTL(String finalKey, String value) {
                // 在同一次脚本执行中读取旧的剩余时间并更新，避免重新创建已过期的会话。
                stringRedisTemplate.execute(SET_KEEP_TTL, List.of(finalKey), value);
            }

            /** 给会话 Redis 键添加本站前缀。 */
            @Override
            public String wrapKey(String key) {
                return properties.getRedisPrefix() + "session:" + key;
            }
        };

        // 用现有连接工厂初始化 DAO，不再创建另一套 Redis 客户端。
        dao.init(factory);
        return dao;
    }
}
