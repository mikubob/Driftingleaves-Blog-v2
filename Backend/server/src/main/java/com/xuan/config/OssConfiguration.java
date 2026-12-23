package com.xuan.config;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.xuan.properties.AliOssProperties;
import com.xuan.utils.AliOssUtil;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 阿里云 OSS 对象存储配置类 - 负责按需初始化 OSS SDK 客户端与受限前缀文件工具
 * 仅在 {@code app.oss.enabled=true} 时生效；关闭时完全不装配相关 Bean，也不读取云端凭据或建立外部连接。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.oss", name = "enabled", havingValue = "true")
public class OssConfiguration {

    /**
     * 创建并配置阿里云 OSS 原生客户端 Bean
     * 初始化前严格校验必填配置，启用 V4 签名并收紧超时与重试策略，应用停机时自动关闭连接池。
     *
     * @param properties 阿里云 OSS 配置属性
     * @return 初始化完成的 OSS 客户端实例
     */
    @Bean(destroyMethod = "shutdown")
    public OSS oss(AliOssProperties properties) {
        // 1. 校验启用状态下的必要配置项，并将空白 STS 安全令牌归一化为 null（SDK 仅在 null 时省略 STS 头）
        properties.validateEnabled();
        String securityToken = properties.getSecurityToken();
        if (securityToken != null && securityToken.isBlank()) {
            securityToken = null;
        }

        // 2. 指定 V4 签名版本，并限制连接/读取超时与最大错误重试次数，避免慢响应拖垮请求线程
        ClientBuilderConfiguration config = new ClientBuilderConfiguration();
        config.setSignatureVersion(SignVersion.V4);
        config.setConnectionTimeout(2_000);
        config.setSocketTimeout(10_000);
        config.setMaxErrorRetry(0);

        // 3. 构建并返回 OSS 客户端实例
        return OSSClientBuilder.create().endpoint(properties.getEndpoint()).region(properties.getRegion())
                .credentialsProvider(new DefaultCredentialProvider(properties.getAccessKeyId(),
                        properties.getAccessKeySecret(), securityToken))
                .clientConfiguration(config).build();
    }

    /**
     * 创建封装后的 OSS 文件操作工具 Bean
     * 限制所有上传、读取与删除操作仅在配置允许的对象键前缀范围内进行。
     *
     * @param oss 底层阿里云 OSS SDK 客户端
     * @param properties 阿里云 OSS 配置属性
     * @return 阿里云 OSS 文件操作工具实例
     */
    @Bean
    public AliOssUtil aliOssClient(OSS oss, AliOssProperties properties) {
        return new AliOssUtil(oss, properties);
    }
}
