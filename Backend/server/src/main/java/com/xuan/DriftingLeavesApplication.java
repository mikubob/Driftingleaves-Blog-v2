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
 * 唯一的后端启动入口，应用和 JDBC 的 DATETIME 都用 UTC。
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.xuan.mapper")
@ConfigurationPropertiesScan
public class DriftingLeavesApplication {

    /**
     * 先固定默认时区为 UTC，再启动后端组件。
     */
    public static void main(String[] args) {
        // 1. Spring 组件创建前先固定默认时区，避免初始化时用了机器本地时区。
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // 2. 启动后端应用，按配置加载实际需要的组件。
        SpringApplication.run(DriftingLeavesApplication.class, args);
    }

    /** 配置 UTC 时钟，避免受机器时区影响。 */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** 审计、在线统计和邮件共用虚拟线程，不继承请求上下文，停机时等待任务完成。 */
    @Bean(destroyMethod = "close", defaultCandidate = false)
    public ExecutorService virtualTaskExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual()
                .name("task-", 0).inheritInheritableThreadLocals(false).factory());
    }
}
