package com.xuan.config;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.IpUtils;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static com.xuan.constant.RateLimitConstant.WINDOW_SECONDS;

/** 统一管理接口和业务限流。Redis 共享固定窗口，多维度全部通过才扣减额度。 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class RateLimitConfiguration {

    private static final int NOT_FOUND_LIMIT = 20;
    private static final int BLOCK_SECONDS = 24 * 60 * 60;
    private static final DefaultRedisScript<Long> WINDOW =
            RedisScriptUtils.load("lua/ratelimit/fixed-window.lua", Long.class);
    private static final DefaultRedisScript<Long> NOT_FOUND =
            RedisScriptUtils.load("lua/ratelimit/not-found-check.lua", Long.class);
    private static final Pattern PUBLIC_ARTICLE_FILE = Pattern.compile("/blog/articles/[^/]+/files/[^/]+/content");
    private static final Pattern PUBLIC_ARTICLE_DETAIL = Pattern.compile("/blog/articles/[^/]+");
    private static final Pattern RULE_NAME = Pattern.compile("[a-zA-Z0-9:._-]{1,100}");

    private final StringRedisTemplate redis;
    private final AuthProperties authProperties;
    private final SessionUtils sessions;

    /** 按注解同时检查 IP 和服务端会话身份。 */
    public void consume(HttpServletRequest request, RateLimit rule) {
        if (!RULE_NAME.matcher(rule.value()).matches() || rule.limit() < 1 || rule.windowSeconds() < 1) {
            throw new IllegalStateException("限流注解配置无效");
        }
        String prefix = prefix("interface:" + rule.value());
        String ipKey = prefix + "ip:" + TokenUtils.digest(ip(request));
        if (rule.dimension() == RateLimit.Dimension.IP) {
            consume(List.of(ipKey), rule.windowSeconds(), rule.limit());
            return;
        }
        long userId = sessions.currentUserId();
        String identity = rule.dimension() == RateLimit.Dimension.USER ? Long.toString(userId) : sessions.currentToken();
        String identityKey = prefix + rule.dimension().name() + ":" + TokenUtils.digest(identity);
        consume(List.of(ipKey, identityKey), rule.windowSeconds(), rule.limit());
    }

    /** 附件单独计数，普通公开请求先检查总额度，再检查对应路径额度。 */
    public void publicRead(HttpServletRequest request) {
        String ipHash = TokenUtils.digest(ip(request));
        String path = request.getServletPath();
        if (PUBLIC_ARTICLE_FILE.matcher(path).matches()) {
            hitIp("public-file", 120, ipHash);
            return;
        }
        if (!path.startsWith("/blog/") && !path.startsWith("/home/") && !path.startsWith("/cv/")) {
            return;
        }
        hitIp("public-get", 120, ipHash);
        if ("/blog/articles".equals(path) && request.getParameter("keyword") != null) {
            hitIp("public-search", 10, ipHash);
        }
        if (PUBLIC_ARTICLE_DETAIL.matcher(path).matches()) {
            hitIp("public-detail", 60, ipHash);
        }
        if (path.equals("/blog/rss.xml") || path.equals("/blog/sitemap.xml")) {
            hitIp("public-xml", 30, ipHash);
        }
    }

    private void hitIp(String operation, int limit, String ipHash) {
        consume(List.of(prefix("interface:" + operation) + "ip:" + ipHash), WINDOW_SECONDS, limit);
    }

    /** 登录前只读取失败次数，成功登录不占用失败额度。 */
    public void checkLogin(HttpServletRequest request, String username) {
        loginWindow("check", request, username);
    }

    /** 失败后同时记录 IP 和该 IP 下的账号。 */
    public void loginFailed(HttpServletRequest request, String username) {
        loginWindow("consume", request, username);
    }

    /** 预检和失败计数使用相同的账号规范化、窗口和阈值。 */
    private void loginWindow(String operation, HttpServletRequest request, String username) {
        String ip = ip(request);
        AuthProperties.Rate rate = authProperties.getRate();
        window(operation, keys("login", ip, ip + ":" + username.toLowerCase(Locale.ROOT)),
                rate.getWindowSeconds(), rate.getLoginFailures());
    }

    /** 按 IP 和浏览器限制注册。 */
    public void register(HttpServletRequest request, String browser) {
        AuthProperties.Rate rate = authProperties.getRate();
        consume(keys("register", ip(request), browser), rate.getWindowSeconds(), rate.getRegister());
    }

    /** 各平台共用第三方登录发起额度。 */
    public void oauthLogin(HttpServletRequest request, String browser) {
        consume(keys("oauth-login", ip(request), browser), WINDOW_SECONDS, 3);
    }

    /** 限制第三方绑定发起和票据兑换。 */
    public void oauth(HttpServletRequest request, String browser) {
        AuthProperties.Rate rate = authProperties.getRate();
        consume(keys("oauth", ip(request), browser), rate.getWindowSeconds(), rate.getOauth());
    }

    /** 所有验证码用途共用 IP 和邮箱额度。 */
    public void email(HttpServletRequest request, String email) {
        consume(keys("email", ip(request), email.strip().toLowerCase(Locale.ROOT)), WINDOW_SECONDS, 5, 1);
    }

    /** 后台报表共用 IP 和用户额度。 */
    public void report(HttpServletRequest request, long actor) {
        consume(keys("report", ip(request), Long.toString(actor)), WINDOW_SECONDS, 30);
    }

    /** 访问统计按 IP 和指纹计数，登录后额外检查用户额度。 */
    public void analytics(String ip, String fingerprint, Long actor) {
        String prefix = prefix("analytics");
        String address = prefix + "ip:" + TokenUtils.digest(String.valueOf(ip));
        String browser = prefix + "fingerprint:" + TokenUtils.digest(fingerprint);
        if (actor == null) {
            consume(List.of(address, browser), WINDOW_SECONDS, 60, 30);
            return;
        }
        String user = prefix + "user:" + TokenUtils.digest(actor.toString());
        consume(List.of(address, browser, user), WINDOW_SECONDS, 60, 30, 60);
    }

    /** 在线票据按 IP 和浏览器分别计数。 */
    public void onlineTicket(String ip, String browser) {
        String prefix = prefix("online:ticket");
        consume(List.of(prefix + "ip:" + TokenUtils.digest(ip), prefix + "browser:" + TokenUtils.digest(browser)),
                WINDOW_SECONDS, 120, 30);
    }

    /** 握手仅按客户端地址计数。 */
    public void handshake(String ip) {
        consume(List.of(prefix("online:handshake") + TokenUtils.digest(ip)), WINDOW_SECONDS, 120);
    }

    private String prefix(String operation) {
        return authProperties.getRedisPrefix() + "rate:" + operation + ":";
    }

    private String ip(HttpServletRequest request) {
        return String.valueOf(IpUtils.clientIp(request, authProperties.getTrustedProxies()));
    }

    private List<String> keys(String operation, String ip, String identity) {
        String prefix = prefix(operation);
        return List.of(prefix + "ip:" + TokenUtils.digest(ip),
                prefix + "identity:" + TokenUtils.digest(identity == null ? ip : identity));
    }

    private void consume(List<String> keys, int seconds, int... limits) {
        window("consume", keys, seconds, limits);
    }

    /** 单个阈值适用于全部维度，多个阈值按键顺序一一对应。 */
    private void window(String operation, List<String> keys, int seconds, int... limits) {
        if (keys.isEmpty() || seconds < 1 || (limits.length != 1 && limits.length != keys.size())) {
            throw new IllegalArgumentException("限流窗口和维度无效");
        }
        List<String> args = new ArrayList<>();
        args.add(operation);
        args.add(Integer.toString(seconds));
        for (int index = 0; index < keys.size(); index++) {
            int limit = limits.length == 1 ? limits[0] : limits[index];
            if (limit < 1) {
                throw new IllegalArgumentException("限流次数无效");
            }
            args.add(Integer.toString(limit));
        }
        long remaining = execute(WINDOW, keys, args.toArray());
        if (remaining > 0) {
            throw new BusinessException(HttpConstant.STATUS_TOO_MANY_REQUESTS, ErrorCodeConstant.RATE_LIMITED,
                    MessageConstant.RATE_LIMITED, Math.toIntExact(remaining));
        }
    }

    /**
     * 检查 IP 是否被封禁，访问不延长原封禁时间。
     *
     * @param ip 客户端 IP
     */
    public void checkBlocked(String ip) {
        notFound(ip, "check");
    }

    /**
     * 记录 404 次数，前后端共用计数，第 21 次通过脚本一次性设置一天封禁。
     *
     * @param ip 客户端 IP
     */
    public void recordNotFound(String ip) {
        notFound(ip, "record");
    }

    /** 接口 404 达到阈值时提示限流，已封禁请求和前端主动上报仍按原规则处理。 */
    public void recordNotFoundResponse(HttpServletRequest request) {
        if ("OPTIONS".equals(request.getMethod())) {
            return;
        }
        try {
            recordNotFound(IpUtils.clientIp(request, authProperties.getTrustedProxies()));
        } catch (BusinessException error) {
            if (ErrorCodeConstant.ACCESS_BLOCKED.equals(error.getCode())) {
                throw new BusinessException(HttpConstant.STATUS_TOO_MANY_REQUESTS, ErrorCodeConstant.RATE_LIMITED,
                        error.getMessage(), error.getRetryAfter());
            }
            throw error;
        }
    }

    /**
     * 执行封禁检查脚本，不保存完整 IP，Redis 故障时拒绝请求。
     */
    private void notFound(String ip, String operation) {
        // 1. 检查客户端地址并执行限流脚本
        if (ip == null) {
            throw new BusinessException(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.IP_UNAVAILABLE);
        }
        String prefix = authProperties.getRedisPrefix() + "abuse:ip:" + TokenUtils.digest(ip);
        long remaining;
        try {
            remaining = execute(NOT_FOUND, List.of(prefix + ":404", prefix + ":blocked"), operation,
                    Integer.toString(WINDOW_SECONDS), Integer.toString(NOT_FOUND_LIMIT), Integer.toString(BLOCK_SECONDS));
        } catch (DataAccessException exception) {
            // 封禁检查也会在 MVC 之前执行，不能依赖全局异常处理器。
            throw unavailable();
        }
        if (remaining > 0) {
            throw new BusinessException(HttpServletResponse.SC_FORBIDDEN, ErrorCodeConstant.ACCESS_BLOCKED,
                    MessageConstant.ACCESS_TEMPORARILY_BLOCKED, Math.toIntExact(remaining));
        }
    }

    /** 无法确定额度或封禁状态时拒绝请求。 */
    private long execute(DefaultRedisScript<Long> script, List<String> keys, Object... args) {
        Long remaining = redis.execute(script, keys, args);
        if (remaining == null) {
            throw unavailable();
        }
        return remaining;
    }

    private BusinessException unavailable() {
        return new BusinessException(
                HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                ErrorCodeConstant.SERVICE_UNAVAILABLE,
                MessageConstant.REQUEST_PROTECTION_UNAVAILABLE);
    }
}
