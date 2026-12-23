package com.xuan.utils;

import cn.hutool.core.util.StrUtil;
import com.xuan.constant.HttpConstant;
import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 客户端 IP 提取与规范化工具类 - 基于可信代理白名单从右向左剥离转发链并标准化 IP 字面量
 * 仅在直连来源命中受信代理白名单时读取 {@code X-Forwarded-For}，全程纯字面量解析，绝不触发任何 DNS 反向或正向主机名查询。
 */
public final class IpUtils {

    /**
     * IPv6 字面量允许字符集合正则
     */
    private static final Pattern IPV6_CHARS = Pattern.compile("[0-9a-fA-F:.]+");

    /**
     * IPv4 单段十进制数字格式正则（禁止前导零）
     */
    private static final Pattern IPV4_PART = Pattern.compile("0|[1-9][0-9]{0,2}");

    /**
     * 工具类禁止外部实例化
     */
    private IpUtils() {
    }

    /**
     * 按可信代理规则安全提取请求的真实客户端 IP
     * 转发链格式非法或直连对端不在白名单内时回退使用直连地址，绝不轻信客户端伪造的请求头。
     *
     * @param request 当前 HTTP 请求（需保持 Servlet 容器自带转发头自动改写关闭）
     * @param trustedProxies 受信反向代理的精确 IPv4/IPv6 地址列表（不接受网段或主机名）
     * @return 规范化后的真实客户端 IP；容器未提供合法地址时返回 null
     */
    public static String clientIp(HttpServletRequest request, List<String> trustedProxies) {
        // 1. 仅当直连对端 IP 命中受信代理白名单时才信任 X-Forwarded-For 转发链
        String remote = normalize(request.getRemoteAddr());
        if (remote == null || !trusted(remote, trustedProxies)) {
            return remote;
        }

        // 2. 未携带转发头时直接返回代理直连地址
        String header = request.getHeader(HttpConstant.HEADER_X_FORWARDED_FOR);
        if (StrUtil.nullToEmpty(header).isBlank()) {
            return remote;
        }

        // 3. 从右向左逐跳剥离受信代理，遇非法地址立即回退为直连地址防止伪造注入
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
     * 判断指定已规范化 IP 是否命中受信代理列表
     * 比较前对白名单项同样执行规范化，避免同一 IPv6 地址因缩写形式不同而漏匹配。
     *
     * @param ip 已规范化的待校验 IP
     * @param proxies 受信代理地址配置列表
     * @return 命中白名单返回 true，否则返回 false
     */
    private static boolean trusted(String ip, List<String> proxies) {
        return proxies.stream().anyMatch(proxy -> ip.equals(normalize(proxy)));
    }

    /**
     * 将 IPv4 或 IPv6 字面量统一转换为规范字符串
     * 严格拒绝端口、IPv6 zone ID、域名主机名及非标准四段缩写 IPv4。
     *
     * @param value 待解析的原始 IP 字符串
     * @return 规范化后的 IP 字符串；格式非法时返回 null
     */
    public static String normalize(String value) {
        // 1. 排除空串及超过 IPv6 映射 IPv4 最大长度（45 字符）的非法输入
        if (StrUtil.isEmpty(value) || value.length() > 45) {
            return null;
        }

        // 2. 含冒号时按 IPv6 字面量解析，加方括号强制禁用底层 DNS 名称解析
        if (value.contains(":")) {
            if (!IPV6_CHARS.matcher(value).matches()) {
                return null;
            }
            try {
                return InetAddress.getByName("[" + value + "]").getHostAddress();
            } catch (UnknownHostException exception) {
                return null;
            }
        }

        // 3. 按标准点分四段十进制校验 IPv4 合法性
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
