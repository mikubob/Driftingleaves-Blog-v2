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

/**
 * 限流与防刷核心配置类 - 统一管理全站接口频控、业务限流与高频 404 自动封禁
 * 基于 Redis Lua 脚本实现分布式固定时间窗口原子校验：多维度（IP、账号、浏览器指纹、Token）全部通过后才统一扣减额度；Redis 异常时采取快速失败（fail-closed）策略拒绝放行。
 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class RateLimitConfiguration {

    /**
     * 单个时间窗口内允许触发的 404 次数上限，超过后触发封禁
     */
    private static final int NOT_FOUND_LIMIT = 20;

    /**
     * 高频 404 触发后的 IP 封禁时长（24 小时，单位：秒）
     */
    private static final int BLOCK_SECONDS = 24 * 60 * 60;

    /**
     * 固定时间窗口多维度原子限流 Lua 脚本
     */
    private static final DefaultRedisScript<Long> WINDOW =
            RedisScriptUtils.load("lua/ratelimit/fixed-window.lua", Long.class);

    /**
     * 高频 404 计数与自动封禁原子检查 Lua 脚本
     */
    private static final DefaultRedisScript<Long> NOT_FOUND =
            RedisScriptUtils.load("lua/ratelimit/not-found-check.lua", Long.class);

    /**
     * 公开文章附件下载路径正则
     */
    private static final Pattern PUBLIC_ARTICLE_FILE = Pattern.compile("/blog/articles/[^/]+/files/[^/]+/content");

    /**
     * 公开文章详情查询路径正则
     */
    private static final Pattern PUBLIC_ARTICLE_DETAIL = Pattern.compile("/blog/articles/[^/]+");

    /**
     * 合法限流规则名称字符正则
     */
    private static final Pattern RULE_NAME = Pattern.compile("[a-zA-Z0-9:._-]{1,100}");

    /**
     * Redis 字符串模板，用于执行原子限流与封禁 Lua 脚本
     */
    private final StringRedisTemplate redis;

    /**
     * 认证与限流配置属性，提供 Redis 前缀、代理白名单与业务频控阈值
     */
    private final AuthProperties authProperties;

    /**
     * 会话工具类，用于读取服务端当前登录用户 ID 与令牌
     */
    private final SessionUtils sessions;

    /**
     * 按 {@link RateLimit} 注解规则执行多维度限流扣减
     * 始终校验客户端 IP 维度，按注解配置叠加服务端登录用户 ID 或会话令牌维度。
     *
     * @param request 当前 HTTP 请求
     * @param rule 方法上的限流注解配置
     */
    public void consume(HttpServletRequest request, RateLimit rule) {
        // 1. 校验注解配置合法性，防止非法规则名或非正数阈值污染 Redis 键空间
        if (!RULE_NAME.matcher(rule.value()).matches() || rule.limit() < 1 || rule.windowSeconds() < 1) {
            throw new IllegalStateException("限流注解配置无效");
        }

        // 2. 构造 IP 维度限流键；若仅按 IP 限流则直接执行扣减
        String prefix = prefix("interface:" + rule.value());
        String ipKey = prefix + "ip:" + TokenUtils.digest(ip(request));
        if (rule.dimension() == RateLimit.Dimension.IP) {
            consume(List.of(ipKey), rule.windowSeconds(), rule.limit());
            return;
        }

        // 3. 从服务端会话读取用户 ID 或令牌，联合 IP 维度原子检查并扣减额度
        long userId = sessions.currentUserId();
        String identity = rule.dimension() == RateLimit.Dimension.USER ? Long.toString(userId) : sessions.currentToken();
        String identityKey = prefix + rule.dimension().name() + ":" + TokenUtils.digest(identity);
        consume(List.of(ipKey, identityKey), rule.windowSeconds(), rule.limit());
    }

    /**
     * 执行公开读接口分级限流校验
     * 附件下载独立计费；其余公开 GET 请求先扣减全局公开读总额度，再按搜索、详情、RSS/Sitemap 细分路径追加子额度校验。
     *
     * @param request 当前 HTTP 请求
     */
    public void publicRead(HttpServletRequest request) {
        // 1. 计算客户端 IP 摘要，公开文章附件单独走文件限流桶
        String ipHash = TokenUtils.digest(ip(request));
        String path = request.getServletPath();
        if (PUBLIC_ARTICLE_FILE.matcher(path).matches()) {
            hitIp("public-file", 120, ipHash);
            return;
        }
        if (!path.startsWith("/blog/") && !path.startsWith("/home/") && !path.startsWith("/cv/")) {
            return;
        }

        // 2. 先扣减公开 GET 总额度，再针对高消耗子路径叠加细分频控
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

    /**
     * 按客户端 IP 摘要执行单维度公开接口限流
     *
     * @param operation 限流操作名
     * @param limit 默认时间窗口内允许的请求上限
     * @param ipHash 客户端 IP 摘要值
     */
    private void hitIp(String operation, int limit, String ipHash) {
        consume(List.of(prefix("interface:" + operation) + "ip:" + ipHash), WINDOW_SECONDS, limit);
    }

    /**
     * 登录前预检失败次数限流状态
     * 仅读取当前窗口计数不消耗额度，避免正常成功登录占用失败配额。
     *
     * @param request 当前 HTTP 请求
     * @param username 尝试登录的用户名或邮箱
     */
    public void checkLogin(HttpServletRequest request, String username) {
        loginWindow("check", request, username);
    }

    /**
     * 记录一次登录失败并检查是否达到频控上限
     * 同时按客户端 IP 与「IP + 规范化账号」双维度计数，防范撞库与单账号爆破。
     *
     * @param request 当前 HTTP 请求
     * @param username 登录失败的用户名或邮箱
     */
    public void loginFailed(HttpServletRequest request, String username) {
        loginWindow("consume", request, username);
    }

    /**
     * 执行登录窗口的预检或失败计数
     * 确保预检与扣减复用完全一致的账号小写规范化规则、时间窗口和阈值。
     *
     * @param operation Lua 脚本操作模式（check 或 consume）
     * @param request 当前 HTTP 请求
     * @param username 登录账号字符串
     */
    private void loginWindow(String operation, HttpServletRequest request, String username) {
        String ip = ip(request);
        AuthProperties.Rate rate = authProperties.getRate();
        window(operation, keys("login", ip, ip + ":" + username.toLowerCase(Locale.ROOT)),
                rate.getWindowSeconds(), rate.getLoginFailures());
    }

    /**
     * 校验注册接口频率限制（按客户端 IP 与浏览器标识双维度）
     *
     * @param request 当前 HTTP 请求
     * @param browser 浏览器标识或指纹
     */
    public void register(HttpServletRequest request, String browser) {
        AuthProperties.Rate rate = authProperties.getRate();
        consume(keys("register", ip(request), browser), rate.getWindowSeconds(), rate.getRegister());
    }

    /**
     * 校验第三方登录发起频率限制（各 OAuth 平台共享同一配额）
     *
     * @param request 当前 HTTP 请求
     * @param browser 浏览器标识或指纹
     */
    public void oauthLogin(HttpServletRequest request, String browser) {
        consume(keys("oauth-login", ip(request), browser), WINDOW_SECONDS, 3);
    }

    /**
     * 校验第三方账号绑定发起与票据兑换频率限制
     *
     * @param request 当前 HTTP 请求
     * @param browser 浏览器标识或指纹
     */
    public void oauth(HttpServletRequest request, String browser) {
        AuthProperties.Rate rate = authProperties.getRate();
        consume(keys("oauth", ip(request), browser), rate.getWindowSeconds(), rate.getOauth());
    }

    /**
     * 校验邮箱验证码发送频率限制
     * 所有业务用途共享同一套 IP（窗口内 5 次）与规范化邮箱地址（窗口内 1 次）限流额度。
     *
     * @param request 当前 HTTP 请求
     * @param email 目标收件邮箱地址
     */
    public void email(HttpServletRequest request, String email) {
        consume(keys("email", ip(request), email.strip().toLowerCase(Locale.ROOT)), WINDOW_SECONDS, 5, 1);
    }

    /**
     * 校验后台统计报表查询频率限制（按 IP 与操作人用户 ID 双维度）
     *
     * @param request 当前 HTTP 请求
     * @param actor 当前管理员用户 ID
     */
    public void report(HttpServletRequest request, long actor) {
        consume(keys("report", ip(request), Long.toString(actor)), WINDOW_SECONDS, 30);
    }

    /**
     * 校验页面访问统计上报频率限制
     * 匿名访问按 IP 与浏览器指纹双维度限流，已登录用户额外叠加用户维度额度。
     *
     * @param ip 客户端 IP 地址
     * @param fingerprint 浏览器访客指纹
     * @param actor 当前登录用户 ID，匿名访客为 null
     */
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

    /**
     * 校验 WebSocket 在线连接票据签发频率限制（按 IP 与浏览器标识分别计数）
     *
     * @param ip 客户端 IP 地址
     * @param browser 浏览器标识或指纹
     */
    public void onlineTicket(String ip, String browser) {
        String prefix = prefix("online:ticket");
        consume(List.of(prefix + "ip:" + TokenUtils.digest(ip), prefix + "browser:" + TokenUtils.digest(browser)),
                WINDOW_SECONDS, 120, 30);
    }

    /**
     * 校验 WebSocket 握手请求频率限制（仅按客户端 IP 计数）
     *
     * @param ip 客户端 IP 地址
     */
    public void handshake(String ip) {
        consume(List.of(prefix("online:handshake") + TokenUtils.digest(ip)), WINDOW_SECONDS, 120);
    }

    /**
     * 拼接带站点统一命名空间的限流 Redis 键前缀
     *
     * @param operation 限流业务场景名
     * @return 完整的 Redis 键前缀
     */
    private String prefix(String operation) {
        return authProperties.getRedisPrefix() + "rate:" + operation + ":";
    }

    /**
     * 提取请求对应的真实客户端 IP 字符串
     *
     * @param request 当前 HTTP 请求
     * @return 客户端 IP 字符串
     */
    private String ip(HttpServletRequest request) {
        return String.valueOf(IpUtils.clientIp(request, authProperties.getTrustedProxies()));
    }

    /**
     * 构造「IP + 身份」双维度限流键列表（均使用不可逆摘要避免明文落库）
     *
     * @param operation 限流业务场景名
     * @param ip 客户端 IP 地址
     * @param identity 业务身份标识，为空时回退使用 IP
     * @return 双维度 Redis 限流键列表
     */
    private List<String> keys(String operation, String ip, String identity) {
        String prefix = prefix(operation);
        return List.of(prefix + "ip:" + TokenUtils.digest(ip),
                prefix + "identity:" + TokenUtils.digest(identity == null ? ip : identity));
    }

    /**
     * 以扣减模式执行固定时间窗口限流
     *
     * @param keys 参与联合判断的 Redis 键列表
     * @param seconds 窗口时长（秒）
     * @param limits 允许的最大请求次数（传 1 个则应用于全部键，否则与键一一对应）
     */
    private void consume(List<String> keys, int seconds, int... limits) {
        window("consume", keys, seconds, limits);
    }

    /**
     * 执行固定时间窗口限流 Lua 脚本
     * 传入单个阈值时应用于全部维度，传入多个阈值时按键列表顺序一一对应；超限时抛出 429 业务异常并携带剩余等待秒数。
     *
     * @param operation 脚本模式（check 仅检查，consume 检查并扣减）
     * @param keys Redis 限流键列表
     * @param seconds 窗口时长（秒）
     * @param limits 各维度阈值数组
     */
    private void window(String operation, List<String> keys, int seconds, int... limits) {
        // 1. 校验键列表、窗口时长与阈值数量参数合法性
        if (keys.isEmpty() || seconds < 1 || (limits.length != 1 && limits.length != keys.size())) {
            throw new IllegalArgumentException("限流窗口和维度无效");
        }

        // 2. 组装 Lua 脚本参数：操作模式、窗口秒数及各键对应阈值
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

        // 3. 执行脚本，返回值大于 0 表示已超限且为需要等待的 Retry-After 秒数
        long remaining = execute(WINDOW, keys, args.toArray());
        if (remaining > 0) {
            throw new BusinessException(HttpConstant.STATUS_TOO_MANY_REQUESTS, ErrorCodeConstant.RATE_LIMITED,
                    MessageConstant.RATE_LIMITED, Math.toIntExact(remaining));
        }
    }

    /**
     * 检查客户端 IP 当前是否处于封禁期
     * 纯只读检查，重复访问不会延长原有的封禁截止时间。
     *
     * @param ip 客户端 IP 地址
     */
    public void checkBlocked(String ip) {
        notFound(ip, "check");
    }

    /**
     * 记录一次 404 异常访问计数并在超阈值时自动封禁
     * 前后端 404 共享同一计数窗口，第 21 次由 Lua 脚本原子写入 24 小时封禁标记。
     *
     * @param ip 客户端 IP 地址
     */
    public void recordNotFound(String ip) {
        notFound(ip, "record");
    }

    /**
     * 在服务端接口返回 404 时累计计数并转换超限响应状态码
     * 忽略 OPTIONS 预检请求；当本次触发封禁阈值时对外返回 429 提示限流，已被封禁的后续请求与前端主动上报仍保持原 403 封禁规则。
     *
     * @param request 当前 HTTP 请求
     */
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
     * 执行 404 计数与封禁状态原子 Lua 脚本
     * Redis 仅存储 IP 摘要不保存明文；当无法解析客户端 IP 或 Redis 故障时直接拒绝放行（fail-closed）。
     *
     * @param ip 客户端 IP 地址
     * @param operation 脚本模式（check 仅查封禁状态，record 累计 404 并在超限时封禁）
     */
    private void notFound(String ip, String operation) {
        // 1. 校验客户端 IP 有效性，缺失时返回 503 服务不可用
        if (ip == null) {
            throw new BusinessException(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCodeConstant.SERVICE_UNAVAILABLE,
                    MessageConstant.IP_UNAVAILABLE);
        }

        // 2. 使用 IP 摘要构造计数键与封禁键并执行原子脚本
        String prefix = authProperties.getRedisPrefix() + "abuse:ip:" + TokenUtils.digest(ip);
        long remaining;
        try {
            remaining = execute(NOT_FOUND, List.of(prefix + ":404", prefix + ":blocked"), operation,
                    Integer.toString(WINDOW_SECONDS), Integer.toString(NOT_FOUND_LIMIT), Integer.toString(BLOCK_SECONDS));
        } catch (DataAccessException exception) {
            // 封禁检查会在 Servlet 过滤器阶段执行，早于 MVC 全局异常处理器，需在此直接转换为业务异常
            throw unavailable();
        }

        // 3. 处于封禁期时抛出 403 封禁异常并附带剩余解封秒数
        if (remaining > 0) {
            throw new BusinessException(HttpServletResponse.SC_FORBIDDEN, ErrorCodeConstant.ACCESS_BLOCKED,
                    MessageConstant.ACCESS_TEMPORARILY_BLOCKED, Math.toIntExact(remaining));
        }
    }

    /**
     * 统一执行限流相关 Lua 脚本并校验返回结果非空
     * 无法确定剩余配额或封禁状态时直接拒绝请求，防止防护退化。
     *
     * @param script 已加载的 Redis Lua 脚本
     * @param keys 传入脚本的 KEYS 列表
     * @param args 传入脚本的 ARGV 参数数组
     * @return 脚本返回的剩余等待秒数（0 表示放行）
     */
    private long execute(DefaultRedisScript<Long> script, List<String> keys, Object... args) {
        Long remaining = redis.execute(script, keys, args);
        if (remaining == null) {
            throw unavailable();
        }
        return remaining;
    }

    /**
     * 构造请求防护组件不可用时的 503 业务异常
     *
     * @return 503 服务不可用业务异常
     */
    private BusinessException unavailable() {
        return new BusinessException(
                HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                ErrorCodeConstant.SERVICE_UNAVAILABLE,
                MessageConstant.REQUEST_PROTECTION_UNAVAILABLE);
    }
}
