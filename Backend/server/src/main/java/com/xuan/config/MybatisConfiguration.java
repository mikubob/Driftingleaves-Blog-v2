package com.xuan.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * MyBatis-Plus 持久层配置类 - 负责注册 MySQL 分页插件并固定声明式事务切面优先级
 * 事务切面优先级固定为 100，位于缓存切面（75）之内、操作日志切面（200）之外，确保事务先提交再清缓存且成功审计日志与业务同事务提交。
 */
@Configuration
@EnableTransactionManagement(order = 100)
public class MybatisConfiguration {

    /**
     * 注册 MyBatis-Plus 核心拦截器链并启用 MySQL 分页方言
     *
     * @return 配置了 MySQL 分页插件的拦截器实例
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }
}
