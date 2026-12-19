package com.xuan.integration;

import com.xuan.properties.AuthProperties;
import com.xuan.utils.IpUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 登录限流，同时检查 IP 和身份，客户端 IP 按可信代理配置获取。
 */
@Component
@RequiredArgsConstructor
public class AuthRateLimiter {

    /** 密码登录失败计数使用的操作名。 */
    private static final String LOGIN_OPERATION = "login";
    /** 固定限流窗口时长（秒）。 */
    private static final int FIXED_WINDOW_SECONDS = 60;

    private final RedisRateLimiter redisRateLimiter;
    private final AuthProperties authProperties;

    /**
     * 检查登录失败次数，按 IP 和用户名限制，此处不增加次数。
     *
     * @param request 用于获取客户端 IP 的请求
     * @param username 登录用户名
     */
    public void checkLogin(HttpServletRequest request, String username) {
        redisRateLimiter.check(keys(LOGIN_OPERATION, request, username.toLowerCase(Locale.ROOT)),
                authProperties.getRate().getLoginFailures());
    }

    /**
     * 记录登录失败，分别增加 IP 和用户名的失败次数。
     *
     * @param request 用于获取客户端 IP 的请求
     * @param username 登录用户名
     */
    public void loginFailed(HttpServletRequest request, String username) {
        hit(LOGIN_OPERATION, request, username.toLowerCase(Locale.ROOT), authProperties.getRate().getLoginFailures());
    }

    /**
     * 检查注册请求频率，按 IP 和浏览器标识计数。
     *
     * @param request 用于获取客户端 IP 的请求
     * @param browser 浏览器标识
     */
    public void register(HttpServletRequest request, String browser) {
        hit("register", request, browser, authProperties.getRate().getRegister());
    }

    /**
     * 限制第三方登录发起次数，两端和各平台共用 IP、浏览器各自的每分钟三次额度。
     *
     * @param request 用于获取客户端 IP 的请求
     * @param browser 浏览器标识
     */
    public void oauthLogin(HttpServletRequest request, String browser) {
        redisRateLimiter.hit(keys("oauth-login", request, browser), FIXED_WINDOW_SECONDS, 3);
    }

    /**
     * 检查第三方绑定发起和票据兑换频率，按 IP 和浏览器标识计数。
     *
     * @param request 用于获取客户端 IP 的请求
     * @param browser 浏览器标识
     */
    public void oauth(HttpServletRequest request, String browser) {
        hit("oauth", request, browser, authProperties.getRate().getOauth());
    }

    /**
     * 检查邮件发送频率，所有用途共用限制：同一 IP 每分钟五次，同一邮箱每分钟一次。
     *
     * @param request 用于获取客户端 IP 的请求
     * @param email 邮箱地址
     */
    public void email(HttpServletRequest request, String email) {
        redisRateLimiter.hit(keys("email", request, email.strip().toLowerCase(Locale.ROOT)),
                FIXED_WINDOW_SECONDS, List.of(5, 1));
    }

    /**
     * 检查访问采集频率，在加锁、查询属地和写入前，用一次脚本完成各项计数。
     *
     * @param ip 客户端 IP
     * @param fingerprint 访客指纹
     * @param actor 当前用户 ID
     */
    public void analytics(String ip, String fingerprint, Long actor) {
        // 1. 同时按地址和浏览器指纹限流
        String prefix = authProperties.getRedisPrefix() + "rate:analytics:";
        List<String> keys = new ArrayList<>();
        List<Integer> limits = new ArrayList<>();
        keys.add(prefix + "ip:" + TokenUtils.digest(String.valueOf(ip)));
        limits.add(60);
        keys.add(prefix + "fingerprint:" + TokenUtils.digest(fingerprint));
        limits.add(30);
        // 2. 登录用户额外计入账号额度
        if (actor != null) {
            keys.add(prefix + "user:" + TokenUtils.digest(actor.toString()));
            limits.add(60);
        }
        redisRateLimiter.hit(keys, FIXED_WINDOW_SECONDS, limits);
    }

    /**
     * 检查后台报表请求频率，五类报表共用 IP 和用户次数限制。
     *
     * @param request 用于获取客户端 IP 的请求
     * @param actor 当前用户 ID
     */
    public void report(HttpServletRequest request, long actor) {
        redisRateLimiter.hit(keys("report", request, Long.toString(actor)), FIXED_WINDOW_SECONDS, 30);
    }

    /**
     * 按配置的时间窗口计数，同时检查 IP 和身份。
     */
    private void hit(String operation, HttpServletRequest request, String identity, int limit) {
        redisRateLimiter.hit(keys(operation, request, identity), authProperties.getRate().getWindowSeconds(), limit);
    }

    /**
     * 生成限流缓存键，IP 按可信代理规则获取，身份先计算摘要。
     */
    private List<String> keys(String operation, HttpServletRequest request, String identity) {
        // 1. 默认取直连地址，只有直连方是可信代理时才读取转发的客户端 IP。
        String ip = String.valueOf(IpUtils.clientIp(request, authProperties.getTrustedProxies()));

        // 2. 分别准备 IP 和身份的 Redis 键；没有身份就只限 IP，原值先做摘要再放进键。
        String prefix = authProperties.getRedisPrefix() + "rate:" + operation + ":";
        String dimension = identity == null ? ip : identity;
        return List.of(prefix + "ip:" + TokenUtils.digest(ip),
                prefix + "identity:" + TokenUtils.digest(LOGIN_OPERATION.equals(operation) ? ip + ":" + dimension : dimension));
    }

}
