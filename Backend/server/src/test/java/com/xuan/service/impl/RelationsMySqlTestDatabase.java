package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.utils.FileUrlUtils;
import org.apache.ibatis.session.LocalCacheScope;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** 连接通过独立命名管道启动的 MySQL，并加载应用的 Mapper。 */
record RelationsMySqlTestDatabase(JdbcTemplate jdbc, SqlSessionTemplate sessions, TransactionTemplate transaction) {

    FileUrlUtils fileUrls() {
        return new FileUrlUtils(null, new AliOssProperties(), sessions.getMapper(FileMapper.class));
    }

    /** 使用已导入基线和演示数据的隔离测试库。 */
    static RelationsMySqlTestDatabase connect() throws Exception {
        // 1. 只连接测试专用命名管道，并核对当前数据库。
        String pipe = System.getProperty("relations.test.mysql.pipe", "");
        assumeTrue(pipe.matches("dl_relations_[a-f0-9]{32}"), "需要已导入演示数据的隔离 MySQL");
        String path = URLEncoder.encode("\\\\.\\pipe\\" + pipe, StandardCharsets.UTF_8);
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:mysql://localhost/relations_legacy?socketFactory=com.mysql.cj.protocol.NamedPipeSocketFactory"
                        + "&path=" + path + "&sslMode=DISABLED", "root", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertEquals("relations_legacy", jdbc.queryForObject("SELECT DATABASE()", String.class));

        // 2. 加载应用的 Mapper。
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(AudioMetadataMapper.class);
        // 测试会混用 JdbcTemplate 准备数据，避免一级缓存遮蔽测试内的直接 SQL 修改。
        configuration.setLocalCacheScope(LocalCacheScope.STATEMENT);
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(configuration);
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/**/*Mapper.xml"));
        SqlSessionTemplate sessions = new SqlSessionTemplate(factory.getObject());

        // 3. 使用数据库默认隔离级别。
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        return new RelationsMySqlTestDatabase(jdbc, sessions, transaction);
    }
}
