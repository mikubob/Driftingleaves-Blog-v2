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
 * 服务端确认的统计身份，只保存原 Token 摘要与到期时间。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OnlineBinding implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 站点编码
    private String siteCode;

    // 请求来源Origin
    private String origin;

    // 访客指纹标识
    private String fingerprint;

    // 三站共用的在线浏览器标识
    @ToString.Exclude
    private String browserId;

    // 登录用户ID
    private Long userId;

    // 原会话令牌摘要
    @ToString.Exclude
    private String tokenHash;

    // 票据到期时间
    private long expiresAt;

    /**
     * 获取在线去重键。没有共享标识时，按站点和来源区分访客。
     *
     * @return 在线统计使用的浏览器标识
     */
    public String browserKey() {
        if (browserId != null) {
            return browserId;
        }
        return siteCode + "\n" + origin + "\n" + fingerprint;
    }

    /** 按账号和浏览器分别去重，同一浏览器有登录连接时不再计为访客。 */
    static Counts count(List<OnlineBinding> bindings) {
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
        guests.removeAll(loggedBrowsers);
        return new Counts(accounts.size(), guests.size());
    }

    record Counts(int users, int guests) {}
}
