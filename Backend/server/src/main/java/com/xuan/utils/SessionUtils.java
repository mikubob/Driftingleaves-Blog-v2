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

/** 登录会话管理，处理 Token、最近认证和退出登录，数据库提交失败时撤销新 Token。 */
@Component
@RequiredArgsConstructor
public class SessionUtils {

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

    /** 创建登录 Token，事务未提交成功时撤销新 Token。 */
    public String create(long userId, long authenticatedAt, String method, int timeoutSeconds) {
        // 先生成本次 Token，后面签发或提交出错时才能找到它并清理。
        boolean mobile = isMobileMethod(method);
        String prefix = mobile ? MOBILE_TOKEN_PREFIX : webTokenPrefix(timeoutSeconds);
        String token = prefix + TokenUtils.random();

        // 签发前先登记事务回调，数据库没提交就撤销本次会话。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /** 事务未成功提交时，撤销本次创建的 Token。 */
            @Override
            public void afterCompletion(int status) {
                // 只有回滚或提交结果不确定时才撤销，已经提交成功的 Token 保留。
                if (status != STATUS_COMMITTED) {
                    StpUtil.logoutByTokenValue(token);
                }
            }
        });

        // 按登录端设置固定有效期，不滑动续期，也不复用旧 Token。
        StpUtil.getStpLogic().createLoginSession(userId, new SaLoginParameter().setToken(token)
                .setTimeout(timeoutSeconds).setActiveTimeout(-1).setIsShare(false));

        // 认证时间和方式跟着各自的 Token 保存，不能用一端登录刷新另一端的认证时间。
        SaSession session = StpUtil.getStpLogic().getTokenSessionByToken(token);
        session.set(AUTHENTICATED_AT_KEY, authenticatedAt);
        session.set(LOGIN_METHOD_KEY, method);
        return token;
    }

    /** 获取当前登录用户 ID，未登录时由 Sa-Token 拒绝。 */
    public long currentUserId() {
        return StpUtil.getLoginIdAsLong();
    }

    /** 获取当前请求的 Token，不使用客户端 userId 判断身份。 */
    public String currentToken() {
        return StpUtil.getTokenValue();
    }

    /** 检查是否通过后台登录入口认证。 */
    public void requireAdminAuthentication() {
        String token = currentToken();
        SaSession session = token == null ? null : StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        Object method = session == null ? null : session.get(LOGIN_METHOD_KEY);
        if (!AuthConstant.LOGIN_ADMIN_PASSWORD.equals(method) && !AuthConstant.LOGIN_ADMIN_EMAIL.equals(method)
                && !AuthConstant.LOGIN_ADMIN_OAUTH.equals(method)) {
            throw new BusinessException(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.ADMIN_LOGIN_REQUIRED);
        }
    }

    /** 检查 Token 是否符合当前端网页登录会话的格式。 */
    public static boolean isWebToken(String token, int timeoutSeconds) {
        return hasTokenPrefix(token, webTokenPrefix(timeoutSeconds));
    }

    /** 检查手机 Bearer 令牌格式。 */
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

    /** 检查原 Token 是否有效。 */
    public void requireActive(String token, long userId) {
        if (!belongsToUser(token, userId)
                || (!isWebToken(token, BLOG_TIMEOUT_SECONDS) && !isWebToken(token, ADMIN_TIMEOUT_SECONDS)
                && mobileIssuedAt(token) == null)) {
            throw loginRequired();
        }
    }

    /** 检查本次请求使用有效的手机后台认证。 */
    public void requireMobileAuthentication() {
        if (mobileIssuedAt(currentToken()) == null) {
            throw loginRequired();
        }
    }

    /** 列出该用户仍有效的手机登录，只返回会话摘要和时间。 */
    public List<MobileDevice> mobileDevices(long userId) {
        List<MobileDevice> devices = new ArrayList<>();
        // 筛选仍有效且属于该用户的手机会话
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            Instant issuedAt = mobileIssuedAt(token);
            if (issuedAt != null && belongsToUser(token, userId)) {
                // 仅展示令牌摘要和会话时间
                devices.add(new MobileDevice(TokenUtils.digest(token),
                        LocalDateTime.ofInstant(issuedAt, ZoneOffset.UTC),
                        LocalDateTime.ofInstant(issuedAt.plusSeconds(MOBILE_TIMEOUT_SECONDS), ZoneOffset.UTC)));
            }
        }
        return devices;
    }

    /** 撤销指定手机会话。 */
    public void revokeMobileDevice(long userId, String sessionId) {
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            if (isMobileToken(token) && TokenUtils.digest(token).equals(sessionId)
                    && belongsToUser(token, userId) && mobileIssuedAt(token) != null) {
                StpUtil.logoutByTokenValue(token);
                return;
            }
        }
        // 失效会话与不存在的会话统一处理
        throw new BusinessException(404, ErrorCodeConstant.NOT_FOUND, MessageConstant.MOBILE_SESSION_NOT_FOUND);
    }

    /** 检查最近认证，重新核对原 Token 和认证信息，不能只依赖浏览器 Cookie。 */
    public long requireRecent(String token, long userId, boolean requireOAuth) {
        // 先重查 Token 归属和会话，已退出或属于别人的 Token 都不能用。
        Object loginId = StpUtil.getStpLogic().getLoginIdByToken(token);
        SaSession session = loginId == null ? null : StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        boolean webToken = isWebToken(token, BLOG_TIMEOUT_SECONDS) || isWebToken(token, ADMIN_TIMEOUT_SECONDS);
        if (loginId == null || !Objects.equals(loginId.toString(), Long.toString(userId)) || session == null
                || (!webToken && mobileIssuedAt(token) == null)) {
            throw loginRequired();
        }

        // 再看这枚 Token 是否在五分钟内认证过，需要时还要确认它来自 OAuth 登录。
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

    /** 根据 Token 摘要查找原会话，只接受该用户仍有效的 Token。 */
    public String originalToken(long userId, String tokenHash) {
        String token = findOriginalToken(userId, tokenHash);
        requireRecent(token, userId, false);
        return token;
    }

    /** 检查长连接的原登录会话，不延长有效期，不要求五分钟内重新认证。 */
    public void requireOriginalActive(long userId, String tokenHash, long expiresAt) {
        if (clock.millis() >= expiresAt) {
            throw loginRequired();
        }
        requireActive(findOriginalToken(userId, tokenHash), userId);
    }

    /** 仅在该用户的会话内匹配摘要，调用方仍须按场景检查有效性或最近认证。 */
    private String findOriginalToken(long userId, String tokenHash) {
        for (String token : StpUtil.getTokenValueListByLoginId(userId)) {
            if (TokenUtils.digest(token).equals(tokenHash)) {
                return token;
            }
        }
        throw loginRequired();
    }

    /** 构造要求重新登录的业务异常。 */
    private BusinessException loginRequired() {
        return new BusinessException(401, ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
    }

    /** 获取会话剩余秒数，在线心跳不延长登录时间。 */
    public long remainingSeconds(String token) {
        return StpUtil.getStpLogic().getTokenTimeout(token);
    }

    /** 撤销用户的全部登录会话，安全设置变更后需要重新登录。 */
    public void revokeAll(long userId) {
        StpUtil.logout(userId);
    }

    /** 退出当前登录，未传 Token 或 Token 已失效时也返回成功。 */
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

    /** 手机设备会话的摘要和有效期。 */
    public record MobileDevice(String sessionId, LocalDateTime authenticatedAt, LocalDateTime expiresAt) {
    }

    /** 登录凭据仅供控制器签发，日志中不展示。 */
    @Builder
    public record LoginSession(String token, SessionVO response) {
        @Override
        public String toString() {
            return "LoginSession";
        }
    }
}
