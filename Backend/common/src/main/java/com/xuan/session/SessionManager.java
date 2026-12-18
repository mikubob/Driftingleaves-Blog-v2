package com.xuan.session;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import cn.hutool.core.util.StrUtil;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.exception.BusinessException;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletResponse;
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
 * 登录会话管理，处理 Token、最近认证和退出登录，数据库提交失败时撤销新 Token。
 */
@Component
@RequiredArgsConstructor
public class SessionManager {

    /** 博客端会话有效期（秒）。 */
    public static final int BLOG_TIMEOUT_SECONDS = 3 * 24 * 60 * 60;
    /** 网页管理端会话有效期（秒）。 */
    public static final int ADMIN_TIMEOUT_SECONDS = 7 * 24 * 60 * 60;
    /** 手机管理端会话有效期（秒）。 */
    public static final int MOBILE_TIMEOUT_SECONDS = 7 * 24 * 60 * 60;
    /** 手机端密码登录标识。 */
    public static final String MOBILE_PASSWORD = "MOBILE_ADMIN_PASSWORD";
    /** 手机端邮箱登录标识。 */
    public static final String MOBILE_EMAIL = "MOBILE_ADMIN_EMAIL";
    /** 会话内的认证时间键。 */
    private static final String AUTHENTICATED_AT_KEY = "authenticatedAt";
    /** 会话内的登录方式键。 */
    private static final String LOGIN_METHOD_KEY = "method";
    /** 敏感操作允许的最近认证间隔（毫秒）。 */
    private static final long REAUTH_TIMEOUT_MILLIS = Duration.ofMinutes(5).toMillis();
    /** 区分手机端和网页端会话的令牌前缀。 */
    private static final String MOBILE_TOKEN_PREFIX = "mobile-admin.";

    private final Clock clock;

    /**
     * 创建登录 Token，调用前必须在事务中锁住用户，事务未提交成功时撤销新 Token。
     *
     * @param userId 所属用户 ID
     * @param authenticatedAt 认证时间戳（毫秒）
     * @param method 登录方式
     * @param timeoutSeconds 对应端的会话有效期（秒）
     * @return 新会话令牌
     */
    public String create(long userId, long authenticatedAt, String method, int timeoutSeconds) {
        // 1. 先生成本次 Token，后面签发或提交出错时才能找到它并清理。
        boolean mobile = isMobileMethod(method);
        String prefix = mobile ? MOBILE_TOKEN_PREFIX : webTokenPrefix(timeoutSeconds);
        String token = prefix + TokenUtils.random();

        // 2. 签发前先登记事务回调，数据库没提交就撤销本次会话。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 事务未成功提交时，撤销本次创建的 Token。
             *
             * @param status 事务完成状态
             */
            @Override
            public void afterCompletion(int status) {
                // 只有回滚或提交结果不确定时才撤销，已经提交成功的 Token 保留。
                if (status != STATUS_COMMITTED) {
                    StpUtil.logoutByTokenValue(token);
                }
            }
        });

        // 3. 按登录端设置固定有效期，不滑动续期，也不复用旧 Token。
        StpUtil.getStpLogic().createLoginSession(userId, new SaLoginParameter().setToken(token)
                .setTimeout(timeoutSeconds).setActiveTimeout(-1).setIsShare(false));

        // 4. 认证时间和方式跟着各自的 Token 保存，不能用一端登录刷新另一端的认证时间。
        SaSession session = StpUtil.getStpLogic().getTokenSessionByToken(token);
        session.set(AUTHENTICATED_AT_KEY, authenticatedAt);
        session.set(LOGIN_METHOD_KEY, method);
        return token;
    }

    /**
     * 获取当前登录用户 ID，未登录时由 Sa-Token 拒绝。
     *
     * @return 已登录的用户 ID
     */
    public long currentUserId() {
        return StpUtil.getLoginIdAsLong();
    }

    /**
     * 获取当前请求的 Token，不使用客户端 userId 判断身份。
     *
     * @return 本次请求的令牌
     */
    public String currentToken() {
        return StpUtil.getTokenValue();
    }

    /**
     * 检查是否通过后台登录入口认证。
     */
    public void requireAdminAuthentication() {
        String token = currentToken();
        SaSession session = token == null ? null : StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        Object method = session == null ? null : session.get(LOGIN_METHOD_KEY);
        if (!AuthConstant.LOGIN_ADMIN_PASSWORD.equals(method) && !AuthConstant.LOGIN_ADMIN_EMAIL.equals(method)
                && !AuthConstant.LOGIN_ADMIN_OAUTH.equals(method)) {
            throw new BusinessException(HttpServletResponse.SC_FORBIDDEN, ErrorCode.FORBIDDEN, AuthMessages.ADMIN_LOGIN_REQUIRED);
        }
    }

    /**
     * 检查 Token 是否符合当前端网页登录会话的格式。
     *
     * @param token 登录令牌
     * @param timeoutSeconds 对应端的会话有效期（秒）
     * @return 是否符合对应网页端的令牌格式
     */
    public static boolean isWebToken(String token, int timeoutSeconds) {
        return hasTokenPrefix(token, webTokenPrefix(timeoutSeconds));
    }

    /**
     * 检查手机 Bearer 令牌格式。
     *
     * @param token 登录令牌
     * @return 是否符合手机端令牌格式
     */
    public static boolean isMobileToken(String token) {
        return hasTokenPrefix(token, MOBILE_TOKEN_PREFIX);
    }

    /** 同时校验登录端前缀和随机串格式，避免不同端混用令牌。 */
    private static boolean hasTokenPrefix(String token, String prefix) {
        return token != null && token.startsWith(prefix)
                && token.substring(prefix.length()).matches("[A-Za-z0-9_-]{43}");
    }

    /** 按网页端签发时约定的有效期选择令牌前缀。 */
    private static String webTokenPrefix(int timeoutSeconds) {
        return timeoutSeconds == ADMIN_TIMEOUT_SECONDS ? "admin." : "blog.";
    }

    /**
     * 检查原 Token 是否有效，写事务必须在拿到用户锁后调用。
     *
     * @param token 登录令牌
     * @param userId 所属用户 ID
     */
    public void requireActive(String token, long userId) {
        if (!belongsToUser(token, userId)
                || (!isWebToken(token, BLOG_TIMEOUT_SECONDS) && !isWebToken(token, ADMIN_TIMEOUT_SECONDS)
                && mobileIssuedAt(token) == null)) {
            throw new BusinessException(HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
        }
    }

    /** 检查本次请求使用有效的手机后台认证。 */
    public void requireMobileAuthentication() {
        if (mobileIssuedAt(currentToken()) == null) {
            throw new BusinessException(HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
        }
    }

    /**
     * 列出该用户仍有效的手机登录，只返回会话摘要和时间。
     *
     * @param userId 所属用户 ID
     * @return 仍有效的手机会话摘要列表
     */
    public List<MobileDevice> mobileDevices(long userId) {
        List<MobileDevice> devices = new ArrayList<>();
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
     * 在目标用户锁内撤销指定手机会话。
     *
     * @param userId 所属用户 ID
     * @param sessionId 手机会话的令牌摘要
     */
    public void revokeMobileDevice(long userId, String sessionId) {
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            if (isMobileToken(token) && TokenUtils.digest(token).equals(sessionId)
                    && belongsToUser(token, userId) && mobileIssuedAt(token) != null) {
                StpUtil.logoutByTokenValue(token);
                return;
            }
        }
        throw new BusinessException(HttpServletResponse.SC_NOT_FOUND, ErrorCode.NOT_FOUND, AuthMessages.MOBILE_SESSION_NOT_FOUND);
    }

    /**
     * 检查最近认证，重新核对原 Token 和认证信息，不能只依赖浏览器 Cookie。
     *
     * @param token 登录令牌
     * @param userId 所属用户 ID
     * @param requireOAuth 是否限定为第三方认证
     * @return 最近一次认证的时间戳（毫秒）
     */
    public long requireRecent(String token, long userId, boolean requireOAuth) {
        // 1. 先重查 Token 归属和会话，已退出或属于别人的 Token 都不能用。
        Object loginId = StpUtil.getStpLogic().getLoginIdByToken(token);
        SaSession session = loginId == null ? null : StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        boolean webToken = isWebToken(token, BLOG_TIMEOUT_SECONDS) || isWebToken(token, ADMIN_TIMEOUT_SECONDS);
        if (loginId == null || !Objects.equals(loginId.toString(), Long.toString(userId)) || session == null
                || (!webToken && mobileIssuedAt(token) == null)) {
            throw new BusinessException(HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
        }

        // 2. 再看这枚 Token 是否在五分钟内认证过，需要时还要确认它来自 OAuth 登录。
        Object value = session.get(AUTHENTICATED_AT_KEY);
        long at = value instanceof Number number ? number.longValue() : 0;
        long age = clock.millis() - at;
        Object method = session.get(LOGIN_METHOD_KEY);
        boolean oauth = AuthConstant.LOGIN_OAUTH.equals(method) || AuthConstant.LOGIN_ADMIN_OAUTH.equals(method);
        if (age < 0 || age > REAUTH_TIMEOUT_MILLIS || (requireOAuth && !oauth)) {
            throw new BusinessException(HttpServletResponse.SC_FORBIDDEN, ErrorCode.REAUTH_REQUIRED, AuthMessages.RECENT_AUTH_REQUIRED);
        }
        return at;
    }

    /**
     * 根据 Token 摘要查找原会话，只接受该用户仍有效的 Token。
     *
     * @param userId 所属用户 ID
     * @param tokenHash 原令牌的摘要
     * @return 与摘要匹配的有效令牌
     */
    public String originalToken(long userId, String tokenHash) {
        // 1. 只查这个用户现有的会话，不能从 Cookie 或客户端 userId 恢复身份。
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            if (TokenUtils.digest(token).equals(tokenHash)) {
                // 2. 找到摘要后仍要重查归属和最近认证，摘要相同不代表会话还有效。
                requireRecent(token, userId, false);
                return token;
            }
        }
        throw new BusinessException(HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
    }

    /**
     * 检查长连接的原登录会话，不延长有效期，不要求五分钟内重新认证。
     *
     * @param userId 所属用户 ID
     * @param tokenHash 原令牌的摘要
     * @param expiresAt 原会话到期时间戳（毫秒）
     */
    public void requireOriginalActive(long userId, String tokenHash, long expiresAt) {
        if (clock.millis() >= expiresAt) {
            throw new BusinessException(HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
        }
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            if (TokenUtils.digest(token).equals(tokenHash)) {
                requireActive(token, userId);
                return;
            }
        }
        throw new BusinessException(HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
    }

    /**
     * 获取会话剩余秒数，在线心跳不延长登录时间。
     *
     * @param token 登录令牌
     * @return 剩余有效秒数
     */
    public long remainingSeconds(String token) {
        return StpUtil.getStpLogic().getTokenTimeout(token);
    }

    /**
     * 撤销用户的全部登录会话，安全设置变更后需要重新登录。
     *
     * @param userId 所属用户 ID
     */
    public void revokeAll(long userId) {
        StpUtil.logout(userId);
    }

    /**
     * 退出当前登录，未传 Token 或 Token 已失效时也返回成功。
     */
    public void logout() {
        // 只撤销当前请求对应的会话。
        String token = currentToken();
        if (!StrUtil.nullToEmpty(token).isBlank()) {
            StpUtil.logoutByTokenValue(token);
        }
    }

    /** 核对原令牌是否仍属于该用户。 */
    private boolean belongsToUser(String token, long userId) {
        Object loginId = StpUtil.getStpLogic().getLoginIdByToken(token);
        return loginId != null && Long.toString(userId).equals(loginId.toString());
    }

    /** 读取尚未超过固定有效期的手机签发时间。 */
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

    /** 判断登录方式是否由手机原生表单签发。 */
    private static boolean isMobileMethod(Object method) {
        return MOBILE_PASSWORD.equals(method) || MOBILE_EMAIL.equals(method);
    }

    /**
     * 手机设备会话的摘要和有效期。
     *
     * @param sessionId 令牌摘要
     * @param authenticatedAt 认证时间
     * @param expiresAt 到期时间
     */
    public record MobileDevice(String sessionId, LocalDateTime authenticatedAt, LocalDateTime expiresAt) {
    }

}
