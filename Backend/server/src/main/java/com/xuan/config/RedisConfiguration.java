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

/**
 * Redis 缓存与会话存储配置类 - 负责配置多级缓存序列化、缓存容错、分级 TTL 及 Sa-Token 会话 DAO
 * 缓存切面优先级为 75，位于限流切面（50）之内、事务切面（100）之外，确保写操作事务提交后再执行缓存失效；同时将业务查询缓存与会话、限流、票据的 Redis 键前缀完全隔离。
 */
@Slf4j
@Configuration
@EnableCaching(order = 75)
public class RedisConfiguration implements CachingConfigurer {

    /**
     * 注册业务缓存专用 Jackson 3 JSON 序列化器
     * 通过多态类型白名单严格限制反序列化范围（仅允许本项目包与常用 JDK 类型），并保留多态对象与 record 类型信息。
     *
     * @return 配置了安全类型校验的 JSON 缓存序列化器
     */
    @Bean
    public JacksonJsonRedisSerializer<Object> cacheSerializer() {
        // 1. 仅放行业务包与常用 JDK 包的反序列化白名单，防范不安全多态反序列化漏洞
        var types = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("com.xuan.")
                .allowIfSubType("java.util.")
                .allowIfSubType("java.time.")
                .allowIfSubType("java.math.")
                .allowIfSubType("java.lang.")
                .build();

        // 2. 开启非 final 类及 record 的默认类型标记
        JsonMapper mapper = JsonMapper.builder()
                .activateDefaultTyping(types, DefaultTyping.NON_FINAL_AND_RECORDS)
                .build();

        // 3. 显式按 Object 作为根类型写出，确保 List.of() 等 final 集合实现也携带类型元数据
        var writer = mapper.writerFor(Object.class);
        return new JacksonJsonRedisSerializer<>(mapper, mapper.constructType(Object.class),
                JacksonObjectReader.create(), (ignored, value) -> writer.writeValueAsBytes(value));
    }

    /**
     * 注册通用 Redis 操作模板 Bean
     * 普通键与 Hash 字段均采用 UTF-8 字符串序列化，值与 Hash 值复用安全 JSON 缓存序列化器。
     *
     * @param factory Redis 连接工厂
     * @param serializer 缓存 JSON 序列化器
     * @return 配置完成的 RedisTemplate 实例
     */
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

    /**
     * 注册 Spring Cache 异常降级处理器
     * 缓存读取异常按未命中回源查询，回填/删除/清空异常仅记录脱敏告警日志并等待 TTL 自动过期；日志不打印原始 Key，避免泄露搜索词、用户 ID 或 IP 摘要。
     *
     * @return 缓存错误降级处理器
     */
    @Bean
    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            /**
             * 处理缓存读取异常，放行本次请求回源查询数据库
             *
             * @param error 底层 Redis 或序列化异常
             * @param cache 发生异常的缓存域
             * @param key 缓存键（仅用于定位，不输出到日志）
             */
            @Override
            public void handleCacheGetError(RuntimeException error, Cache cache, Object key) {
                log.warn("缓存读取失败，回源查询，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }

            /**
             * 处理缓存回填异常，记录告警并保留本次业务查询返回值
             *
             * @param error 底层写入异常
             * @param cache 发生异常的缓存域
             * @param key 缓存键
             * @param value 待写入的缓存值
             */
            @Override
            public void handleCachePutError(RuntimeException error, Cache cache, Object key, Object value) {
                log.warn("缓存回填失败，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }

            /**
             * 处理单条缓存删除异常，记录告警并依赖 TTL 兜底过期
             *
             * @param error 底层删除异常
             * @param cache 发生异常的缓存域
             * @param key 缓存键
             */
            @Override
            public void handleCacheEvictError(RuntimeException error, Cache cache, Object key) {
                log.warn("缓存删除失败，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }

            /**
             * 处理整域缓存清空异常，记录告警等待各键自然过期
             *
             * @param error 底层清空异常
             * @param cache 发生异常的缓存域
             */
            @Override
            public void handleCacheClearError(RuntimeException error, Cache cache) {
                log.warn("缓存清空失败，缓存域={}，异常类型={}", cache.getName(), error.getClass().getSimpleName());
            }
        };
    }

    /**
     * 注册分层 TTL 的 Redis 缓存管理器 Bean
     * 默认缓存 30 分钟且不缓存 null 值，按各业务域数据变更频率差异化配置 30 秒至 1 小时不等的过期时间。
     *
     * @param factory Redis 连接工厂
     * @param auth 认证配置属性（提供统一 Redis 键前缀）
     * @param serializer 缓存 JSON 序列化器
     * @return 配置完成的 RedisCacheManager 实例
     */
    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory factory, AuthProperties auth,
            JacksonJsonRedisSerializer<Object> serializer) {
        // 1. 定义默认缓存策略：禁用 null 缓存、统一键前缀、UTF-8 键与 JSON 值、默认 30 分钟 TTL
        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
                .disableCachingNullValues()
                .computePrefixWith(name -> auth.getRedisPrefix() + "cache:" + name + ":")
                .serializeKeysWith(SerializationPair.fromSerializer(StringRedisSerializer.UTF_8))
                .serializeValuesWith(SerializationPair.fromSerializer(serializer))
                .entryTtl(Duration.ofMinutes(30));

        // 2. 按内容更新频率为各业务缓存域分配独立 TTL（从低频 1 小时到高频互动 30 秒）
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

        // 3. 配置基于 SCAN(100) 的非阻塞分批清域策略，并开启同步写入以便错误处理器及时捕获异常
        RedisCacheWriter writer = RedisCacheWriter.create(factory, options -> options
                .batchStrategy(BatchStrategies.scan(100))
                .immediateWrites());
        return RedisCacheManager.builder(writer)
                .cacheDefaults(defaults)
                .withInitialCacheConfigurations(configs)
                .build();
    }

    /**
     * 兼容 Redis 5 的保留原 TTL 更新字符串值 Lua 脚本
     */
    private static final DefaultRedisScript<Long> SET_KEEP_TTL =
            RedisScriptUtils.load("lua/session/set-keep-ttl.lua", Long.class);

    /**
     * 注册 Sa-Token 会话 Redis 持久层 Bean
     * 复用官方 DAO 并追加本站会话键前缀隔离，避免与同库其他应用冲突；同时通过 Lua 脚本兼容 Redis 5 保留原 TTL 更新会话。
     *
     * @param factory Redis 连接工厂
     * @param properties 认证配置属性（提供统一 Redis 键前缀）
     * @return 主 Sa-Token Redis DAO 实例
     */
    @Bean
    @Primary
    public SaTokenDaoForRedisTemplate sessionDao(RedisConnectionFactory factory, AuthProperties properties) {
        // 1. 继承官方 DAO，覆写保 TTL 写入与本站会话键前缀规则
        SaTokenDaoForRedisTemplate dao = new SaTokenDaoForRedisTemplate() {
            /**
             * 更新会话内容并保持原有过期时间不变
             * 兼容不支持 SET ... KEEPTTL 语法的 Redis 5；若会话键已过期则放弃写入，避免“复活”失效会话。
             *
             * @param finalKey 完整会话 Redis 键
             * @param value 更新后的会话值
             */
            @Override
            public void setStringAndKeepTTL(String finalKey, String value) {
                // 在单次 Lua 脚本执行内原子读取剩余 TTL 并覆盖值，防止并发下重建已过期会话
                stringRedisTemplate.execute(SET_KEEP_TTL, List.of(finalKey), value);
            }

            /**
             * 为所有 Sa-Token 原始键统一追加本站会话命名空间前缀
             *
             * @param key Sa-Token 原始键名
             * @return 带本站前缀的最终 Redis 键名
             */
            @Override
            public String wrapKey(String key) {
                return properties.getRedisPrefix() + "session:" + key;
            }
        };

        // 2. 复用 Spring 管理的连接工厂完成初始化，避免重复创建底层 Redis 客户端
        dao.init(factory);
        return dao;
    }
}
