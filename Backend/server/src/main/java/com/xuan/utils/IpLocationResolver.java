package com.xuan.utils;

import cn.hutool.core.util.StrUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import jakarta.servlet.http.HttpServletResponse;
import org.lionsoul.ip2region.service.Ip2Region;
import org.lionsoul.ip2region.xdb.InetAddressException;

import java.io.IOException;

/**
 * IP 属地离线解析器 - 基于 ip2region 离线库解析 IPv4 与 IPv6 的国家、省份和城市信息
 * 全局复用单一并发安全查询器实例，全程离线查询，不触发任何 DNS 解析或外部定位网络请求；应用关闭时由 Spring 统一释放内存资源。
 */
public class IpLocationResolver implements AutoCloseable {

    /**
     * 地域信息全部缺失或未命中时的默认只读结果
     */
    private static final GeoInfo UNKNOWN = new GeoInfo(null, null, null);

    /**
     * 应用内全局共享的 ip2region 离线双栈查询器
     */
    private final Ip2Region database;

    /**
     * 构造 IP 属地解析器
     * 底层离线库由配置类在启动阶段完成加载与头部校验，关闭解析器时一并释放。
     *
     * @param database 已初始化的离线地域查询器
     */
    public IpLocationResolver(Ip2Region database) {
        this.database = database;
    }

    /**
     * 查询指定 IP 对应的国家、省份与城市结构化信息
     * 无法解析的字段保留为 null，不编造默认属地。
     *
     * @param ip IPv4 或 IPv6 字面量；HTTP 请求 IP 应先由 {@link IpUtils} 按可信代理规则提取
     * @return 结构化地域信息；无效地址、回环地址或库内 0/空字段均返回 null
     * @throws BusinessException 离线库查询故障或线程被中断时抛出 503，不伪装为普通未知地址
     */
    public GeoInfo getGeoInfo(String ip) {
        return lookup(IpUtils.normalize(ip));
    }

    /**
     * 获取面向页面展示的 IP 属地摘要文案
     * 优先展示「省份 城市」，省市缺失时回退展示国家，回环地址显示「本地」，均未命中显示「未知」。
     *
     * @param ip IPv4 或 IPv6 字面量（不接受主机名、端口或转发头列表）
     * @return 展示用属地字符串
     */
    public String getIpLocation(String ip) {
        // 1. 规范化 IP 格式并优先处理本机回环地址
        String normalized = IpUtils.normalize(ip);
        if (isLoopback(normalized)) {
            return "本地";
        }

        // 2. 查询结构化属地：有省市信息时以单空格拼接，否则回退至国家或「未知」
        GeoInfo info = lookup(normalized);
        String area = (StrUtil.nullToEmpty(info.province()) + " " + StrUtil.nullToEmpty(info.city())).strip();
        if (StrUtil.isNotEmpty(area)) {
            return area;
        }
        return StrUtil.nullToDefault(info.country(), "未知");
    }

    /**
     * 调用底层离线库执行地域查询并切分国家、省份与城市字段
     *
     * @param ip 已通过 {@link IpUtils#normalize(String)} 规范化的 IP 字面量
     * @return 解析得到的结构化地域信息
     */
    private GeoInfo lookup(String ip) {
        // 1. 无效或回环地址直接返回 UNKNOWN，不查询离线库
        if (ip == null || isLoopback(ip)) {
            return UNKNOWN;
        }

        // 2. 执行离线库查询，按「国家|省份|城市」顺序解析字段
        try {
            String region = database.search(ip);
            if (StrUtil.nullToEmpty(region).isBlank()) {
                return UNKNOWN;
            }
            String[] parts = region.split("\\|", -1);
            return new GeoInfo(part(parts, 0), part(parts, 1), part(parts, 2));
        } catch (InterruptedException exception) {
            // 恢复当前线程中断标志并转为 503 服务不可用异常向上透传
            Thread.currentThread().interrupt();
            throw new BusinessException(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.IP_LOOKUP_INTERRUPTED);
        } catch (IOException | InetAddressException exception) {
            throw new BusinessException(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.IP_LOOKUP_UNAVAILABLE);
        }
    }

    /**
     * 判断已规范化的 IP 是否为 IPv4 或 IPv6 回环地址
     *
     * @param ip 规范化后的 IP 字符串
     * @return 属于本机回环地址返回 true，否则返回 false
     */
    private boolean isLoopback(String ip) {
        return ip != null && (ip.startsWith("127.") || "0:0:0:0:0:0:0:1".equals(ip));
    }

    /**
     * 提取地域切分结果中的单个字段，并将离线库占位符「0」与空串归一化为 null
     *
     * @param parts 按竖线切分后的地域字段数组
     * @param index 字段下标
     * @return 清洗后的字段值，缺失或为 0 时返回 null
     */
    private String part(String[] parts, int index) {
        if (index >= parts.length) {
            return null;
        }
        String value = parts[index].strip();
        return StrUtil.isEmpty(value) || "0".equals(value) ? null : value;
    }

    /**
     * 释放底层离线地域查询器资源
     * 由 Spring 容器在停机阶段调用，切勿在单次查询后手动关闭。
     *
     * @throws InterruptedException 关闭过程线程被中断时抛出
     */
    @Override
    public void close() throws InterruptedException {
        database.close();
    }

    /**
     * 结构化地域结果记录 - 独立于数据库实体，缺失字段统一填 null
     *
     * @param country 国家名称
     * @param province 省份或地区名称
     * @param city 城市名称
     */
    public record GeoInfo(String country, String province, String city) {

    }
}
