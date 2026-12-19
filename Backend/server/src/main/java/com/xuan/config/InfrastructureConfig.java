package com.xuan.config;

import cn.dev33.satoken.dao.SaTokenDaoForRedisTemplate;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScriptUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 配置 Redis 会话、分页、密码编码、UTC 时钟和虚拟线程执行器，让操作审计在业务事务内执行。
 */
@Configuration
@EnableScheduling
@EnableTransactionManagement(order = 100)
public class InfrastructureConfig {

    private static final DefaultRedisScript<Long> SET_KEEP_TTL =
            RedisScriptUtils.load("lua/session/set-keep-ttl.lua", Long.class);

    /**
     * 配置 Redis 会话存储，复用官方 DAO 并添加本站前缀，避免与其他应用混用。
     */
    @Bean
    @Primary
    public SaTokenDaoForRedisTemplate sessionDao(RedisConnectionFactory factory, AuthProperties properties) {
        // 1. 沿用官方 DAO，只补上保留 TTL 和本站键前缀的行为。
        SaTokenDaoForRedisTemplate dao = new SaTokenDaoForRedisTemplate() {
            /**
             * 更新会话并保留过期时间，Redis 5 不支持 KEEPTTL，改用脚本，已过期的会话不再写入。
             */
            @Override
            public void setStringAndKeepTTL(String finalKey, String value) {
                // 在同一次脚本执行中读取旧的剩余时间并更新，避免重新创建已过期的会话。
                stringRedisTemplate.execute(SET_KEEP_TTL, List.of(finalKey), value);
            }

            /**
             * 给会话 Redis 键添加本站前缀。
             */
            @Override
            public String wrapKey(String key) {
                return properties.getRedisPrefix() + "session:" + key;
            }
        };

        // 2. 用现有连接工厂初始化 DAO，不再创建另一套 Redis 客户端。
        dao.init(factory);
        return dao;
    }

    /**
     * 配置 MySQL 分页拦截器。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * 配置 BCrypt 密码编码器，加密强度从配置读取。
     */
    @Bean
    public BCryptPasswordEncoder passwordEncoder(AuthProperties properties) {
        return new BCryptPasswordEncoder(properties.getBcryptStrength());
    }

    /**
     * 配置 UTC 时钟，避免受机器时区影响。
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * 创建失败日志线程池，回滚后用虚拟线程写日志，关闭时等待已接收的任务完成。
     *
     * @return 由容器 close 的正式 Java 21 执行器，不覆盖 Boot applicationTaskExecutor
     */
    @Bean(name = "auditExecutor", destroyMethod = "close", defaultCandidate = false)
    public ExecutorService auditExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual()
                .name("audit-", 0).inheritInheritableThreadLocals(false).factory());
    }

    /**
     * 创建在线连接执行器，执行票据、身份查询和消息发送，不继承请求线程信息。
     */
    @Bean(name = "onlineExecutor", destroyMethod = "close", defaultCandidate = false)
    public ExecutorService onlineExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual()
                .name("online-", 0).inheritInheritableThreadLocals(false).factory());
    }

    /**
     * 配置邮件线程池，异步发送邮件，关闭时等待已接收的任务完成。
     */
    @Bean(name = "mailExecutor", destroyMethod = "close", defaultCandidate = false)
    public ExecutorService mailExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual()
                .name("mail-", 0).inheritInheritableThreadLocals(false).factory());
    }
}
