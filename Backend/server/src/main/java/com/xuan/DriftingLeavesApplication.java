package com.xuan;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 后端应用启动入口 - 负责初始化全局 UTC 时区并引导 Spring Boot 容器启动
 * 应用运行期时钟与 JDBC DATETIME 持久化均统一使用 UTC，同时提供全局时钟与虚拟线程执行器 Bean。
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.xuan.mapper")
@ConfigurationPropertiesScan
public class DriftingLeavesApplication {

    /**
     * 应用主启动入口
     * 先固定 JVM 默认时区为 UTC，再启动 Spring Boot 容器。
     *
     * @param args 启动命令行参数
     */
    public static void main(String[] args) {
        // 1. 在 Spring 组件初始化前固定默认时区为 UTC，避免早期 Bean 初始化误用宿主机本地时区
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // 2. 启动后端应用，按当前配置加载实际启用的业务组件
        SpringApplication.run(DriftingLeavesApplication.class, args);
    }

    /**
     * 注册全局 UTC 时钟 Bean
     * 统一业务时间获取来源，避免受部署机器本地时区影响，并便于单元测试注入可控时钟。
     *
     * @return UTC 系统时钟实例
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * 注册后台任务虚拟线程执行器
     * 供审计失败日志补偿、在线人数统计与邮件通知共用；禁用线程本地变量继承以隔离请求上下文，停机时关闭并等待任务完成。
     *
     * @return 基于虚拟线程的任务执行器
     */
    @Bean(destroyMethod = "close", defaultCandidate = false)
    public ExecutorService virtualTaskExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual()
                .name("task-", 0).inheritInheritableThreadLocals(false).factory());
    }
}
