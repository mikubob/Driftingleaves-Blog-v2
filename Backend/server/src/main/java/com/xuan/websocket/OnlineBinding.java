package com.xuan.websocket;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.List;

/**
 * 在线统计身份绑定对象 - 封装服务端签发并核验通过的 WebSocket 访客与登录用户身份信息
 * 仅保存原登录令牌摘要与票据到期时间，绝不持久化或打印明文 Token 与浏览器共享标识，并提供按账号与浏览器双维度去重的实时人数汇总方法。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OnlineBinding implements Serializable {

    /**
     * 序列化版本号
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 接入站点编码（home、blog 或 cv）
     */
    private String siteCode;

    /**
     * 握手校验通过的请求来源 Origin
     */
    private String origin;

    /**
     * 访客浏览器指纹标识
     */
    private String fingerprint;

    /**
     * 三站共用的在线浏览器标识（排除于 toString，防止日志泄露）
     */
    @ToString.Exclude
    private String browserId;

    /**
     * 已登录用户 ID（匿名访客为 null）
     */
    private Long userId;

    /**
     * 原登录会话令牌摘要（排除于 toString，防止日志泄露）
     */
    @ToString.Exclude
    private String tokenHash;

    /**
     * 当前绑定会话或票据的最晚有效截止时间（UTC 毫秒）
     */
    private long expiresAt;

    /**
     * 计算在线人数统计使用的浏览器去重键
     * 优先使用跨站共享浏览器标识；缺失时回退为「站点编码 + 来源 + 指纹」组合键隔离统计。
     *
     * @return 用于去重统计的浏览器唯一键
     */
    public String browserKey() {
        if (browserId != null) {
            return browserId;
        }
        return siteCode + "\n" + origin + "\n" + fingerprint;
    }

    /**
     * 按登录账号与匿名浏览器双维度汇总实时在线人数
     * 同一个登录账号多标签页只计 1 人；若同一浏览器同时存在登录连接与匿名连接，仅计入登录用户而不再重复计为访客。
     *
     * @param bindings 当前全部活跃连接的绑定信息列表
     * @return 去重后的登录用户数与访客数统计记录
     */
    static Counts count(List<OnlineBinding> bindings) {
        // 1. 分别收集去重后的登录账号集合、访客浏览器集合以及已登录浏览器集合
        var accounts = new HashSet<Long>();
        var guests = new HashSet<String>();
        var loggedBrowsers = new HashSet<String>();
        for (OnlineBinding binding : bindings) {
            if (binding == null) {
                continue;
            }
            if (binding.getUserId() == null) {
                guests.add(binding.browserKey());
            } else {
                accounts.add(binding.getUserId());
                loggedBrowsers.add(binding.browserKey());
            }
        }

        // 2. 剔除已在同浏览器登录的匿名访客键，避免同一人被重复计数
        guests.removeAll(loggedBrowsers);
        return new Counts(accounts.size(), guests.size());
    }

    /**
     * 在线人数统计结果记录
     *
     * @param users 去重后的在线登录用户数
     * @param guests 去重后的在线匿名访客数
     */
    record Counts(int users, int guests) {}
}
