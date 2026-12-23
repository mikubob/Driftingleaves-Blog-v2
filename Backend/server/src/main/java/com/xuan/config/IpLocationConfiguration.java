package com.xuan.config;

import com.xuan.utils.IpLocationResolver;
import org.lionsoul.ip2region.service.Config;
import org.lionsoul.ip2region.service.InvalidConfigException;
import org.lionsoul.ip2region.service.Ip2Region;
import org.lionsoul.ip2region.xdb.Header;
import org.lionsoul.ip2region.xdb.Searcher;
import org.lionsoul.ip2region.xdb.Version;
import org.lionsoul.ip2region.xdb.XdbException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

import java.io.BufferedInputStream;
import java.io.IOException;

/**
 * IP 属地查询配置类 - 负责加载 IPv4 与 IPv6 离线地域库并构建属地解析器
 * 启动阶段即完成文件头协议版本校验并将库数据缓冲至内存，兼容可执行 JAR 打包部署，容器关闭时自动释放底层资源。
 */
@Configuration(proxyBeanMethods = false)
public class IpLocationConfiguration {

    /**
     * 初始化并注册 IP 属地解析器 Bean
     * 通过 classpath 资源流读取离线数据库，保证打包成 fat jar 后仍可正常加载。
     *
     * @param ipv4Database 类路径下的 IPv4 离线地域库资源
     * @param ipv6Database 类路径下的 IPv6 离线地域库资源
     * @return 初始化完成的 IP 属地解析器
     * @throws IOException 读取离线库资源流失败时抛出
     * @throws XdbException 离线库头部损坏或协议版本不匹配时抛出
     * @throws InvalidConfigException ip2region 缓冲配置非法时抛出
     */
    @Bean(destroyMethod = "close")
    public IpLocationResolver ipLocationResolver(
            @Value("classpath:ip2region/ip2region_v4.xdb") Resource ipv4Database,
            @Value("classpath:ip2region/ip2region_v6.xdb") Resource ipv6Database)
            throws IOException, XdbException, InvalidConfigException {
        // 1. 打开 IPv4 与 IPv6 离线库缓冲流，并在加载前校验文件头协议版本
        try (BufferedInputStream ipv4 = new BufferedInputStream(ipv4Database.getInputStream());
             BufferedInputStream ipv6 = new BufferedInputStream(ipv6Database.getInputStream())) {
            verifyVersion(ipv4, Version.IPv4);
            verifyVersion(ipv6, Version.IPv6);

            // 2. 以全内存缓冲策略初始化 ip2region 双栈查询实例
            Config v4 = Config.custom().setCachePolicy(Config.BufferCache).setXdbInputStream(ipv4).asV4();
            Config v6 = Config.custom().setCachePolicy(Config.BufferCache).setXdbInputStream(ipv6).asV6();
            return new IpLocationResolver(Ip2Region.create(v4, v6));
        }
    }

    /**
     * 预校验 xdb 离线库文件头完整性与协议版本
     * 规避 ip2region 3.3.7 遇到损坏或错误协议库文件时因内部空引用引发难以排查的异常。
     *
     * @param input 支持 mark/reset 的离线库缓冲输入流
     * @param expected 期望的 IP 协议版本（IPv4 或 IPv6）
     * @throws IOException 读取或复位输入流失败时抛出
     * @throws XdbException 文件头长度不足或实际协议版本与期望不符时抛出
     */
    private void verifyVersion(BufferedInputStream input, Version expected) throws IOException, XdbException {
        // 1. 标记当前位置并读取完整文件头字节
        input.mark(Searcher.HeaderInfoLength);
        byte[] bytes = input.readNBytes(Searcher.HeaderInfoLength);
        if (bytes.length != Searcher.HeaderInfoLength) {
            throw new XdbException("IP地域库头部不完整");
        }

        // 2. 校验协议版本一致后复位输入流，供后续正式加载全量读取
        if (Version.fromHeader(new Header(bytes)).id != expected.id) {
            throw new XdbException("IP地域库与声明的协议版本不匹配");
        }
        input.reset();
    }
}
