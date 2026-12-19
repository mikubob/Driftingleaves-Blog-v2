package com.xuan.utils;

import cn.hutool.core.util.StrUtil;
import com.xuan.constant.HttpConstants;
import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 客户端 IP 工具，从右向左排除可信代理，只解析地址，不查询主机名。
 */
public final class IpUtils {

    /** 允许出现在 IPv6 字面量中的字符。 */
    private static final Pattern IPV6_CHARS = Pattern.compile("[0-9a-fA-F:.]+");
    /** 单段 IPv4 十进制数字。 */
    private static final Pattern IPV4_PART = Pattern.compile("0|[1-9][0-9]{0,2}");

    private IpUtils() {
    }

    /**
     * 获取客户端 IP，不查 DNS，转发信息无效时使用直连地址。
     *
     * @param request 当前请求，容器的自动转发头处理必须关闭
     * @param trustedProxies 受信代理的精确 IPv4/IPv6 地址，不接受网段和主机名
     * @return 客户端地址；容器未提供合法地址时返回 null
     */
    public static String clientIp(HttpServletRequest request, List<String> trustedProxies) {
        // 1. 仅信任来自已配置代理的转发信息
        String remote = normalize(request.getRemoteAddr());
        if (remote == null || !trusted(remote, trustedProxies)) {
            return remote;
        }
        // 2. 没有转发信息时使用直连地址
        String header = request.getHeader(HttpConstants.HEADER_X_FORWARDED_FOR);
        if (StrUtil.nullToEmpty(header).isBlank()) {
            return remote;
        }
        // 3. 从右向左剥离可信代理地址
        String current = remote;
        String[] chain = header.split(",", -1);
        for (int index = chain.length - 1; index >= 0 && trusted(current, trustedProxies); index--) {
            current = normalize(chain[index].strip());
            if (current == null) {
                return remote;
            }
        }
        return current;
    }

    /**
     * 检查是否为可信代理，先统一地址格式，避免漏掉同一 IPv6 地址的不同写法。
     */
    private static boolean trusted(String ip, List<String> proxies) {
        return proxies.stream().anyMatch(proxy -> ip.equals(normalize(proxy)));
    }

    /**
     * 统一 IP 地址格式，只接受完整地址，不接受端口、zone ID、主机名或 IPv4 缩写。
     *
     * @param value 待解析的 IP 字面量
     * @return 标准化的 IP，无效时返回 null
     */
    public static String normalize(String value) {
        // 1. 排除空地址和不支持的格式
        if (StrUtil.isEmpty(value) || value.length() > 45) {
            return null;
        }
        // 2. 单独解析包含冒号的地址
        if (value.contains(":")) {
            if (!IPV6_CHARS.matcher(value).matches()) {
                return null;
            }
            try {
                // 使用方括号强制按 IPv6 字面量解析，解析失败直接抛异常，绝不回退到 DNS 名称解析。
                return InetAddress.getByName("[" + value + "]").getHostAddress();
            } catch (UnknownHostException exception) {
                return null;
            }
        }
        // 3. 逐段检查点分十进制地址
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        for (String part : parts) {
            if (!IPV4_PART.matcher(part).matches() || Integer.parseInt(part) > 255) {
                return null;
            }
        }
        return value;
    }
}
