package com.xuan.service.impl;

import cn.hutool.core.util.StrUtil;
import com.xuan.config.OAuthConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.context.WebSession;
import com.xuan.enumeration.OAuthOperation;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IOAuthService;
import com.xuan.service.IUserService;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.OAuthAuthorizeVO;
import com.xuan.vo.OAuthBindResultVO;
import com.xuan.vo.OAuthBindingVO;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import me.zhyd.oauth.cache.AuthStateCache;
import me.zhyd.oauth.config.AuthConfig;
import me.zhyd.oauth.config.AuthDefaultSource;
import me.zhyd.oauth.exception.AuthException;
import me.zhyd.oauth.model.AuthCallback;
import me.zhyd.oauth.model.AuthToken;
import me.zhyd.oauth.model.AuthUser;
import me.zhyd.oauth.request.AuthGiteeRequest;
import me.zhyd.oauth.request.AuthGithubRequest;
import me.zhyd.oauth.request.AuthQqRequest;
import me.zhyd.oauth.request.AuthRequest;
import me.zhyd.oauth.utils.AuthChecker;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** 处理第三方登录和账号绑定，已消费的授权流程和结果票据在失败后也不恢复。 */
@Service
@RequiredArgsConstructor
public class OAuthServiceImpl implements IOAuthService, AuthStateCache {

    private static final System.Logger LOGGER = System.getLogger(OAuthServiceImpl.class.getName());

    private final OAuthConfiguration oauthConfiguration;
    private final AuthProperties authProperties;
    private final StringRedisTemplate stringRedisTemplate;
    private static final DefaultRedisScript<Long> CONSUME =
            RedisScriptUtils.load("lua/ticket/compare-delete.lua", Long.class);
    private final IUserService userService;
    private final SessionUtils sessionUtils;
    private final PublicSiteProperties publicSiteProperties;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Clock clock;

    /** 生成第三方授权地址，创建 300 秒有效的一次性流程，记录浏览器、平台和操作。 */
    @Override
    public OAuthAuthorizeVO authorize(WebSession side, String source, OAuthOperation operation, String browser) {
        oauthConfiguration.requireEnabled(source);
        if (!publicSiteProperties.origin(side.site()).startsWith("https://")) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(),
                    ErrorCodeConstant.NOT_FOUND, MessageConstant.OAUTH_HTTPS_REQUIRED);
        }

        Long userId = null;
        String tokenHash = null;
        long authenticatedAt = 0;

        if (operation == OAuthOperation.BIND) {
            userId = userService.requireCurrent();
            authenticatedAt = sessionUtils.requireRecent(sessionUtils.currentToken(), userId, false);
            tokenHash = TokenUtils.digest(sessionUtils.currentToken());
        }

        String state = TokenUtils.random();
        OAuthFlow flow = new OAuthFlow(side.site(), TokenUtils.digest(browser), source, operation,
                userId, tokenHash, authenticatedAt, clock.millis());

        String url = request(source).authorize(state);
        save("state", state, json.writeValueAsString(flow), Duration.ofSeconds(300));
        return OAuthAuthorizeVO.builder()
                .authorizationUrl(url)
                .expiresIn(300)
                .build();
    }

    /** 处理第三方回调，核对并一次性使用流程后，获取平台身份，查询已有绑定或绑定当前用户。 */
    @Override
    public String callback(WebSession side, String source, String state, String code, String error, String browser) {
        String registeredPath = callbackPath(source);
        String raw = read("state", state);
        OAuthFlow flow = json.readValue(raw, OAuthFlow.class);
        if (!source.equals(flow.source()) || flow.site() == null) {
            throw invalid();
        }

        String origin = publicSiteProperties.origin(flow.site());
        if (!origin.startsWith("https://")) {
            throw invalid();
        }

        if (!side.site().equals(flow.site())) {
            if (!registeredPath.startsWith("/api/v1/" + side.site() + "/")) {
                throw invalid();
            }

            UriComponentsBuilder redirect = UriComponentsBuilder
                    .fromUriString(origin + "/api/v1/" + flow.site()
                            + "/auth/oauth/" + source + "/callback")
                    .queryParam("state", state);
            if (error != null) {
                return redirect.queryParam("error", "denied").build().toUriString();
            }
            if (code != null) {
                return redirect.queryParam("code", "{code}")
                        .encode()
                        .buildAndExpand(code)
                        .toUriString();
            }
            return redirect.build().toUriString();
        }

        requireBrowser(flow.browserHash(), browser);
        String complete = origin + "/oauth/complete";

        if (flow.operation() == OAuthOperation.BIND) {
            sessionUtils.originalToken(flow.userId(), flow.tokenHash());
        }

        consume("state", state, raw);

        try {
            if (error != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(),
                        "OAUTH_DENIED", MessageConstant.OAUTH_CANCELLED);
            }

            String uuid = verifiedUuid(source, state, code);
            long at = clock.millis();
            long userId;
            OAuthBindingVO binding = null;
            if (flow.operation() == OAuthOperation.LOGIN) {
                userId = userService.resolveOAuth(source, uuid);
            } else {
                userId = flow.userId();
                binding = userService.bindOAuth(userId, flow.tokenHash(), source, uuid);
            }

            String ticket = TokenUtils.random();
            OAuthTicket result = OAuthTicket.builder()
                    .site(flow.site())
                    .browserHash(flow.browserHash())
                    .source(flow.source())
                    .operation(flow.operation())
                    .userId(userId)
                    .tokenHash(flow.tokenHash())
                    .authenticatedAt(flow.operation() == OAuthOperation.LOGIN ? at : flow.authenticatedAt())
                    .binding(binding)
                    .uuid(uuid)
                    .build();
            save("ticket", ticket, json.writeValueAsString(result), Duration.ofSeconds(60));
            return complete + "#ticket=" + ticket + "&operation=" + flow.operation();
        } catch (BusinessException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "第三方授权未完成，平台={0}，操作={1}，错误码={2}",
                    source, flow.operation(), exception.getCode());
            return complete + "#error=" + exception.getCode();
        } catch (DataAccessException | TransactionException exception) {
            // 可信流程消费后，业务或提交失败都跳固定完成页，不能再发票据。
            LOGGER.log(System.Logger.Level.ERROR, "第三方授权保存失败，平台={0}，操作={1}，异常类型={2}",
                    source, flow.operation(), exception.getClass().getSimpleName());
            return complete + "#error=SERVICE_UNAVAILABLE";
        } finally {
            deleteState(state);
        }
    }

    /** 兑换第三方授权结果，核对浏览器后一次性使用票据。 */
    @Override
    public Object exchange(WebSession side, String ticket, String browser, String expectedUserId) {
        String raw = read("ticket", ticket);
        OAuthTicket result = json.readValue(raw, OAuthTicket.class);
        requireBrowser(result.browserHash(), browser);

        if (!side.site().equals(result.site())) {
            throw invalid();
        }

        if (result.operation() == OAuthOperation.BIND) {
            if (side == WebSession.ADMIN) {
                sessionUtils.requireAdminAuthentication();
            }
            String token = sessionUtils.currentToken();
            if (token == null) {
                throw invalid();
            }
            WebSession.requireExpectedUser(expectedUserId, sessionUtils.currentUserId());
            if (!Objects.equals(result.tokenHash(), TokenUtils.digest(token))) {
                throw invalid();
            }
            sessionUtils.requireActive(token, result.userId());
        }

        consume("ticket", ticket, raw);

        if (result.operation() == OAuthOperation.LOGIN) {
            return userService.loginOAuth(result.userId(), result.source(),
                    result.uuid(), result.authenticatedAt(), side.timeoutSeconds());
        }
        if (userService.requireCurrent() != result.userId()) {
            throw invalid();
        }

        return OAuthBindResultVO.builder()
                .operation("BIND")
                .binding(result.binding())
                .build();
    }

    /** 检查浏览器标识格式及是否匹配服务端流程，此时不删除流程。 */
    private void requireBrowser(String expected, String browser) {
        if (browser == null || !browser.matches("[A-Za-z0-9_-]{43}")
                || !expected.equals(TokenUtils.digest(browser))) {
            throw invalid();
        }
    }

    private String callbackPath(String source) {
        oauthConfiguration.requireEnabled(source);
        return URI.create(authProperties.getProviders().get(source).getRedirectUri()).getRawPath();
    }

    /** 第三方异常统一转换成回调错误码，日志不包含授权码或原始响应。 */
    private String verifiedUuid(String source, String state, String code) {
        String uuid;
        try {
            uuid = verify(source, state, code);
        } catch (DataAccessException exception) {
            throw exception;
        } catch (Exception exception) {
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
            LOGGER.log(System.Logger.Level.WARNING, "第三方授权验证失败，平台={0}，异常类型={1}，原因类型={2}",
                    source, exception.getClass().getSimpleName(), cause.getClass().getSimpleName());
            throw new BusinessException(HttpStatus.BAD_GATEWAY.value(),
                    "OAUTH_UPSTREAM_ERROR", MessageConstant.OAUTH_FAILED);
        }

        if (StrUtil.nullToEmpty(uuid).isBlank()
                || uuid.codePointCount(0, uuid.length()) > 255) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY.value(),
                    "OAUTH_UPSTREAM_ERROR", MessageConstant.OAUTH_IDENTITY_INVALID);
        }
        return uuid;
    }

    private String verify(String source, String state, String code) {
        oauthConfiguration.requireEnabled(source);
        AuthCallback callback = AuthCallback.builder().state(state).code(code).build();
        AuthRequest request = request(source);

        String stage = "校验回调";
        try {
            AuthChecker.checkCode(AuthDefaultSource.valueOf(source), callback);
            AuthChecker.checkState(state, AuthDefaultSource.valueOf(source), this);

            stage = "兑换授权码";
            AuthToken token = request.getAccessToken(callback);
            stage = "读取平台身份";
            AuthUser user = request.getUserInfo(token);
            return user.getUuid();
        } catch (AuthException exception) {
            String reason = "GITHUB".equals(source) ? githubError(exception.getErrorMsg()) : "UNKNOWN";
            LOGGER.log(System.Logger.Level.WARNING, "平台授权被拒绝，平台={0}，阶段={1}，SDK错误码={2}，平台错误={3}",
                    source, stage, Integer.toString(exception.getErrorCode()), reason);
            throw exception;
        }
    }

    /** 识别 GitHub 的固定错误，只记录已知类别，避免把平台响应内容写入日志。 */
    private static String githubError(String message) {
        return switch (message) {
            case "The client_id and/or client_secret passed are incorrect." -> "incorrect_client_credentials";
            case "The redirect_uri MUST match the registered callback URL for this application." -> "redirect_uri_mismatch";
            case "The code passed is incorrect or expired." -> "bad_verification_code";
            case "The user must have a verified primary email." -> "unverified_user_email";
            case null, default -> "UNKNOWN";
        };
    }

    /** 创建指定平台的客户端，只使用服务端名单和配置，保留 state 校验。 */
    private AuthRequest request(String source) {
        AuthProperties.Provider provider = authProperties.getProviders().get(source);
        AuthConfig config = AuthConfig.builder().clientId(provider.getClientId())
                .clientSecret(provider.getClientSecret()).redirectUri(provider.getRedirectUri())
                .ignoreCheckState(false).build();

        return switch (source) {
            case "GITHUB" -> new AuthGithubRequest(config, this);
            case "GITEE" -> new AuthGiteeRequest(config, this);
            case "QQ" -> new AuthQqRequest(config, this);
            default -> throw new IllegalArgumentException("平台不在服务端白名单");
        };
    }

    private void save(String kind, String secret, String value, Duration ttl) {
        stringRedisTemplate.opsForValue().set(key(kind, secret), value, ttl);
    }

    /** 读取授权流程或票据，格式错误、不存在或已过期时返回流程失效。 */
    private String read(String kind, String secret) {
        if (secret == null || !secret.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }

        String value = stringRedisTemplate.opsForValue().get(key(kind, secret));
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    /** 一次性使用授权流程，调用方先核对浏览器、操作和原会话，不匹配时不能删除。 */
    private void consume(String kind, String secret, String expected) {
        Long consumed = stringRedisTemplate.execute(CONSUME, List.of(key(kind, secret)), expected);

        if (!Long.valueOf(1).equals(consumed)) {
            throw invalid();
        }
    }

    /** 删除 JustAuth state 缓存，流程结束后清理，不恢复已使用的授权流程。 */
    private void deleteState(String state) {
        stringRedisTemplate.delete(key("justauth", state));
    }

    /** 保存 JustAuth state，有效期单位为毫秒，未指定时使用五分钟。 */
    @Override
    public void cache(String key, String value) {
        cache(key, value, 300_000);
    }

    /** 保存 JustAuth state，有效期单位为毫秒，未指定时使用五分钟。 */
    @Override
    public void cache(String key, String value, long timeout) {
        // JustAuth 的 timeout 单位是毫秒，写 Redis TTL 时别当成秒。
        save("justauth", key, value, Duration.ofMillis(timeout));
    }

    /** 读取 JustAuth state，本站授权流程是否已使用另行检查。 */
    @Override
    public String get(String key) {
        return stringRedisTemplate.opsForValue().get(key("justauth", key));
    }

    /** 检查 JustAuth state 是否存在，不能代替本站授权流程的一次性使用检查。 */
    @Override
    public boolean containsKey(String key) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key("justauth", key)));
    }

    /** 生成授权缓存键，按用途区分，只使用随机票据的摘要。 */
    private String key(String kind, String secret) {
        return authProperties.getRedisPrefix() + "oauth:" + kind + ":" + TokenUtils.digest(secret);
    }

    /** 返回授权流程失效错误，不区分格式错误、过期或重复使用。 */
    private static BusinessException invalid() {
        return new BusinessException(400, "OAUTH_STATE_INVALID", MessageConstant.OAUTH_FLOW_EXPIRED);
    }

    /** 仅供 OAuth 回调核验，不记录浏览器标识和凭据。 */
    private record OAuthFlow(String site, String browserHash, String source, OAuthOperation operation,
                             Long userId, String tokenHash, long authenticatedAt, long createdAt) {
        @Override
        public String toString() {
            return "OAuthFlow";
        }
    }

    /** 换取站内会话或绑定结果的一次性凭据。 */
    @Builder
    public record OAuthTicket(String site, String browserHash, String source, OAuthOperation operation,
                              Long userId, String tokenHash, long authenticatedAt, OAuthBindingVO binding, String uuid) {
        @Override
        public String toString() {
            return "OAuthTicket";
        }
    }

}
