package com.xuan.utils;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import cn.hutool.core.util.StrUtil;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.vo.SessionVO;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 会话管理工具类 - 负责多端登录令牌签发、格式校验、最近认证检查、设备会话查询与撤销
 * 通过不同前缀与固定过期时间（禁用滑动续期）隔离博客端、网页管理端与移动管理端会话；在事务内签发令牌时自动注册回滚补偿，确保数据库未提交时同步撤销新签发的 Redis 会话。
 */
@Component
@RequiredArgsConstructor
public class SessionUtils {

    /**
     * 博客前台网页端会话固定有效期（3 天，单位：秒）
     */
    public static final int BLOG_TIMEOUT_SECONDS = 3 * 24 * 60 * 60;

    /**
     * 管理后台网页端会话固定有效期（7 天，单位：秒）
     */
    public static final int ADMIN_TIMEOUT_SECONDS = 7 * 24 * 60 * 60;

    /**
     * 移动端管理后台会话固定有效期（7 天，单位：秒）
     */
    public static final int MOBILE_TIMEOUT_SECONDS = 7 * 24 * 60 * 60;

    /**
     * 移动端密码登录方式标识
     */
    public static final String MOBILE_PASSWORD = "MOBILE_ADMIN_PASSWORD";

    /**
     * 移动端邮箱验证码登录方式标识
     */
    public static final String MOBILE_EMAIL = "MOBILE_ADMIN_EMAIL";

    /**
     * Token Session 中记录认证时间戳（毫秒）的属性键
     */
    private static final String AUTHENTICATED_AT_KEY = "authenticatedAt";

    /**
     * Token Session 中记录登录方式的属性键
     */
    private static final String LOGIN_METHOD_KEY = "method";

    /**
     * 敏感操作要求「最近重新认证」的最大允许间隔（5 分钟，单位：毫秒）
     */
    private static final long REAUTH_TIMEOUT_MILLIS = Duration.ofMinutes(5).toMillis();

    /**
     * 移动端管理会话专属令牌前缀，用于与网页端令牌物理隔离
     */
    private static final String MOBILE_TOKEN_PREFIX = "mobile-admin.";

    /**
     * 全局 UTC 时钟
     */
    private final Clock clock;

    /**
     * 为指定用户签发新的独立登录令牌，并在当前事务未提交时自动撤销
     * 固定有效期且关闭滑动续期与同端令牌复用，认证时间和登录方式绑定到当前 Token 独立保存，防止跨端互相刷新敏感认证时效。
     *
     * @param userId 登录用户 ID
     * @param authenticatedAt 本次认证完成时间戳（UTC 毫秒）
     * @param method 登录方式标识
     * @param timeoutSeconds 会话固定有效时长（秒）
     * @return 新签发的带端前缀会话令牌
     */
    public String create(long userId, long authenticatedAt, String method, int timeoutSeconds) {
        // 1. 按登录端前缀预先生成随机令牌，便于异常或事务回滚时精确撤销
        boolean mobile = isMobileMethod(method);
        String prefix = mobile ? MOBILE_TOKEN_PREFIX : webTokenPrefix(timeoutSeconds);
        String token = prefix + TokenUtils.random();

        // 2. 写入 Redis 会话前先注册事务完成回调，若外层数据库事务未成功提交则注销本次令牌
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 事务未成功提交时撤销本次新建的会话令牌
             *
             * @param status 事务完成状态码
             */
            @Override
            public void afterCompletion(int status) {
                // 仅在回滚或提交状态未知时撤销，成功提交的令牌保留
                if (status != STATUS_COMMITTED) {
                    StpUtil.logoutByTokenValue(token);
                }
            }
        });

        // 3. 创建固定有效期、禁用滑动续期且不共享旧令牌的独立登录会话
        StpUtil.getStpLogic().createLoginSession(userId, new SaLoginParameter().setToken(token)
                .setTimeout(timeoutSeconds).setActiveTimeout(-1).setIsShare(false));

        // 4. 在当前 Token 独立会话中记录认证时间与登录方式
        SaSession session = StpUtil.getStpLogic().getTokenSessionByToken(token);
        session.set(AUTHENTICATED_AT_KEY, authenticatedAt);
        session.set(LOGIN_METHOD_KEY, method);
        return token;
    }

    /**
     * 获取当前请求已认证的用户 ID（未登录时由 Sa-Token 抛出未登录异常）
     *
     * @return 当前登录用户 ID
     */
    public long currentUserId() {
        return StpUtil.getLoginIdAsLong();
    }

    /**
     * 获取当前请求绑定的会话令牌（仅由拦截器从受控凭据载入，不读取客户端 userId）
     *
     * @return 当前会话令牌，匿名请求时返回 null
     */
    public String currentToken() {
        return StpUtil.getTokenValue();
    }

    /**
     * 校验当前会话必须是通过管理后台登录入口（密码、邮箱或后台 OAuth）建立的认证态
     * 防止博客前台登录会话越权访问管理端接口。
     */
    public void requireAdminAuthentication() {
        String token = currentToken();
        SaSession session = token == null ? null : StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        Object method = session == null ? null : session.get(LOGIN_METHOD_KEY);
        if (!AuthConstant.LOGIN_ADMIN_PASSWORD.equals(method) && !AuthConstant.LOGIN_ADMIN_EMAIL.equals(method)
                && !AuthConstant.LOGIN_ADMIN_OAUTH.equals(method)) {
            throw new BusinessException(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.ADMIN_LOGIN_REQUIRED);
        }
    }

    /**
     * 判断令牌字符串是否符合对应网页端（管理端或博客端）的格式规范
     *
     * @param token 待检查的令牌字符串
     * @param timeoutSeconds 对应站点的会话有效期（用于推导端前缀）
     * @return 前缀与 43 位随机体均匹配返回 true，否则返回 false
     */
    public static boolean isWebToken(String token, int timeoutSeconds) {
        return hasTokenPrefix(token, webTokenPrefix(timeoutSeconds));
    }

    /**
     * 判断令牌字符串是否符合移动端管理 Bearer 令牌格式规范
     *
     * @param token 待检查的令牌字符串
     * @return 前缀与 43 位随机体均匹配返回 true，否则返回 false
     */
    public static boolean isMobileToken(String token) {
        return hasTokenPrefix(token, MOBILE_TOKEN_PREFIX);
    }

    /**
     * 校验令牌前缀与 43 位 URL-Safe Base64 随机串主体，防止跨端混用或畸形令牌探测
     *
     * @param token 待校验令牌
     * @param prefix 期望的端标识前缀
     * @return 格式合法返回 true，否则返回 false
     */
    private static boolean hasTokenPrefix(String token, String prefix) {
        return token != null && token.startsWith(prefix)
                && token.substring(prefix.length()).matches("[A-Za-z0-9_-]{43}");
    }

    /**
     * 根据网页端会话有效期选择对应的令牌前缀（admin. 或 blog.）
     *
     * @param timeoutSeconds 网页端有效期秒数
     * @return 对应网页端前缀
     */
    private static String webTokenPrefix(int timeoutSeconds) {
        return timeoutSeconds == ADMIN_TIMEOUT_SECONDS ? "admin." : "blog.";
    }

    /**
     * 校验指定令牌仍处于活跃有效状态且归属于目标用户
     *
     * @param token 待校验令牌
     * @param userId 预期归属用户 ID
     */
    public void requireActive(String token, long userId) {
        if (!belongsToUser(token, userId)
                || (!isWebToken(token, BLOG_TIMEOUT_SECONDS) && !isWebToken(token, ADMIN_TIMEOUT_SECONDS)
                && mobileIssuedAt(token) == null)) {
            throw loginRequired();
        }
    }

    /**
     * 校验当前请求使用的是仍在有效期内且未超时的移动端管理认证会话
     */
    public void requireMobileAuthentication() {
        if (mobileIssuedAt(currentToken()) == null) {
            throw loginRequired();
        }
    }

    /**
     * 列出指定用户当前所有仍在有效期内的移动端登录设备列表
     * 仅返回令牌摘要 ID、认证时间与到期时间，绝不暴露原始 Bearer 令牌。
     *
     * @param userId 目标用户 ID
     * @return 有效移动端设备会话摘要列表
     */
    public List<MobileDevice> mobileDevices(long userId) {
        List<MobileDevice> devices = new ArrayList<>();
        // 遍历该用户全部活跃令牌，筛选合法移动端会话并转为脱敏摘要视图
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            Instant issuedAt = mobileIssuedAt(token);
            if (issuedAt != null && belongsToUser(token, userId)) {
                devices.add(new MobileDevice(TokenUtils.digest(token),
                        LocalDateTime.ofInstant(issuedAt, ZoneOffset.UTC),
                        LocalDateTime.ofInstant(issuedAt.plusSeconds(MOBILE_TIMEOUT_SECONDS), ZoneOffset.UTC)));
            }
        }
        return devices;
    }

    /**
     * 按会话摘要 ID 撤销指定用户的单台移动端设备会话
     * 已失效或不存在的会话统一返回 404。
     *
     * @param userId 目标用户 ID
     * @param sessionId 移动端令牌摘要标识
     */
    public void revokeMobileDevice(long userId, String sessionId) {
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            if (isMobileToken(token) && TokenUtils.digest(token).equals(sessionId)
                    && belongsToUser(token, userId) && mobileIssuedAt(token) != null) {
                StpUtil.logoutByTokenValue(token);
                return;
            }
        }
        // 已过期的旧会话与不存在的会话统一返回 404
        throw new BusinessException(404, ErrorCodeConstant.NOT_FOUND, MessageConstant.MOBILE_SESSION_NOT_FOUND);
    }

    /**
     * 校验指定会话是否满足 5 分钟内「最近认证」要求（用于改密、解绑等高敏操作）
     * 强制重新核对令牌归属、活跃状态及认证时间，必要时要求本次会话源自 OAuth 登录。
     *
     * @param token 待校验的会话令牌
     * @param userId 预期用户 ID
     * @param requireOAuth 是否要求该会话必须通过 OAuth 方式认证
     * @return 会话认证时间戳（UTC 毫秒）
     */
    public long requireRecent(String token, long userId, boolean requireOAuth) {
        // 1. 重查令牌归属与活跃会话，拒绝已注销、过期或非本人令牌
        Object loginId = StpUtil.getStpLogic().getLoginIdByToken(token);
        SaSession session = loginId == null ? null : StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        boolean webToken = isWebToken(token, BLOG_TIMEOUT_SECONDS) || isWebToken(token, ADMIN_TIMEOUT_SECONDS);
        if (loginId == null || !Objects.equals(loginId.toString(), Long.toString(userId)) || session == null
                || (!webToken && mobileIssuedAt(token) == null)) {
            throw loginRequired();
        }

        // 2. 校验认证时间距今不超过 5 分钟，且在要求 OAuth 场景下核对登录方式
        Object value = session.get(AUTHENTICATED_AT_KEY);
        long at = value instanceof Number number ? number.longValue() : 0;
        long age = clock.millis() - at;
        Object method = session.get(LOGIN_METHOD_KEY);
        boolean oauth = AuthConstant.LOGIN_OAUTH.equals(method) || AuthConstant.LOGIN_ADMIN_OAUTH.equals(method);
        if (age < 0 || age > REAUTH_TIMEOUT_MILLIS || (requireOAuth && !oauth)) {
            throw new BusinessException(403, ErrorCodeConstant.REAUTH_REQUIRED, MessageConstant.RECENT_AUTH_REQUIRED);
        }
        return at;
    }

    /**
     * 按令牌摘要反查目标用户仍活跃且满足最近 5 分钟认证的原会话令牌
     *
     * @param userId 目标用户 ID
     * @param tokenHash 原令牌摘要值
     * @return 匹配且满足最近认证的原令牌
     */
    public String originalToken(long userId, String tokenHash) {
        String token = findOriginalToken(userId, tokenHash);
        requireRecent(token, userId, false);
        return token;
    }

    /**
     * 校验 WebSocket 长连接绑定的原登录会话仍有效且未超出约定截止时间
     * 仅做只读活性检查，不延长会话有效期，也不要求 5 分钟内重新认证。
     *
     * @param userId 绑定的用户 ID
     * @param tokenHash 绑定的原令牌摘要
     * @param expiresAt 长连接允许保持会话身份的最晚截止时间（UTC 毫秒）
     */
    public void requireOriginalActive(long userId, String tokenHash, long expiresAt) {
        if (clock.millis() >= expiresAt) {
            throw loginRequired();
        }
        requireActive(findOriginalToken(userId, tokenHash), userId);
    }

    /**
     * 在指定用户的活跃会话列表中按摘要查找对应的原始令牌
     * 调用方需继续按业务场景校验令牌活性或最近认证时效。
     *
     * @param userId 目标用户 ID
     * @param tokenHash 令牌摘要值
     * @return 匹配到的原始令牌；未找到时抛出 401 未认证异常
     */
    private String findOriginalToken(long userId, String tokenHash) {
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            if (TokenUtils.digest(token).equals(tokenHash)) {
                return token;
            }
        }
        throw loginRequired();
    }

    /**
     * 构造统一的 401 未登录业务异常
     *
     * @return 401 需重新登录异常
     */
    private BusinessException loginRequired() {
        return new BusinessException(401, ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
    }

    /**
     * 查询指定令牌的剩余有效秒数（只读查询，不会触发续期）
     *
     * @param token 会话令牌
     * @return 剩余有效秒数
     */
    public long remainingSeconds(String token) {
        return StpUtil.getStpLogic().getTokenTimeout(token);
    }

    /**
     * 撤销指定用户在全部终端（博客、网页管理端、移动端）的所有登录会话
     * 用于修改密码、封禁账号或敏感安全配置变更后的强制下线。
     *
     * @param userId 目标用户 ID
     */
    public void revokeAll(long userId) {
        StpUtil.logout(userId);
    }

    /**
     * 幂等退出当前请求对应的单一会话
     * 未携带令牌或令牌已失效时静默成功，不影响同用户其他终端登录态。
     */
    public void logout() {
        // 仅注销当前请求绑定的单枚令牌
        String token = currentToken();
        if (!StrUtil.nullToEmpty(token).isBlank()) {
            StpUtil.logoutByTokenValue(token);
        }
    }

    /**
     * 核对指定令牌当前在服务端是否仍归属于目标用户
     *
     * @param token 会话令牌
     * @param userId 预期用户 ID
     * @return 归属一致返回 true，否则返回 false
     */
    private boolean belongsToUser(String token, long userId) {
        Object loginId = StpUtil.getStpLogic().getLoginIdByToken(token);
        return loginId != null && Long.toString(userId).equals(loginId.toString());
    }

    /**
     * 校验并读取移动端令牌的签发时间（要求令牌格式、移动端登录方式与固定 7 天有效期均有效）
     *
     * @param token 待检查的移动端令牌
     * @return 有效签发时间；非移动端令牌、登录方式不符或已超期时返回 null
     */
    private Instant mobileIssuedAt(String token) {
        if (!isMobileToken(token)) {
            return null;
        }
        SaSession session = StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        if (session == null || !isMobileMethod(session.get(LOGIN_METHOD_KEY))) {
            return null;
        }
        if (!(session.get(AUTHENTICATED_AT_KEY) instanceof Number value)) {
            return null;
        }
        Instant issuedAt = Instant.ofEpochMilli(value.longValue());
        Instant expiresAt = issuedAt.plusSeconds(MOBILE_TIMEOUT_SECONDS);
        if (!clock.instant().isBefore(expiresAt)) {
            return null;
        }
        return issuedAt;
    }

    /**
     * 判断登录方式是否为移动端原生表单签发
     *
     * @param method 会话中记录的登录方式对象
     * @return 属于移动端密码或邮箱登录返回 true，否则返回 false
     */
    private static boolean isMobileMethod(Object method) {
        return MOBILE_PASSWORD.equals(method) || MOBILE_EMAIL.equals(method);
    }

    /**
     * 移动端在线设备会话摘要记录 - 封装脱敏会话 ID 与签发/过期时间
     *
     * @param sessionId 令牌摘要标识
     * @param authenticatedAt 登录认证时间（UTC）
     * @param expiresAt 会话固定过期时间（UTC）
     */
    public record MobileDevice(String sessionId, LocalDateTime authenticatedAt, LocalDateTime expiresAt) {
    }

    /**
     * 登录签发结果记录 - 封装新生成的令牌与会话响应视图
     * 仅供控制器签发 Cookie 或 Bearer 响应，覆写 {@link #toString()} 防止误打日志泄露令牌明文。
     *
     * @param token 原始会话令牌
     * @param response 返回给前端的脱敏会话视图
     */
    @Builder
    public record LoginSession(String token, SessionVO response) {
        /**
         * 隐藏内部令牌字段，避免被日志框架序列化输出
         *
         * @return 固定类型标识字符串
         */
        @Override
        public String toString() {
            return "LoginSession";
        }
    }
}
