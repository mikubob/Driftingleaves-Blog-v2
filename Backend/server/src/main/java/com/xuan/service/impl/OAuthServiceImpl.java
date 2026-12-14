package com.xuan.service.impl;

import cn.hutool.core.util.StrUtil;
import com.xuan.client.OAuthProviderClient;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.dto.OAuthAuthorizeDTO.Operation;
import com.xuan.exception.BusinessException;
import com.xuan.model.OAuthFlow;
import com.xuan.model.OAuthTicket;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.security.WebSession;
import com.xuan.service.IOAuthService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.RedisOAuthStore;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.OAuthAuthorizeVO;
import com.xuan.vo.OAuthBindResultVO;
import com.xuan.vo.OAuthBindingVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * 处理第三方登录和账号绑定，已消费的授权流程和结果票据在失败后也不恢复。
 */
@Service
@RequiredArgsConstructor
public class OAuthServiceImpl implements IOAuthService {

    private static final System.Logger LOGGER = System.getLogger(OAuthServiceImpl.class.getName());

    private final OAuthProviderClient oauthProviderClient;
    private final RedisOAuthStore redisOAuthStore;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final PublicSiteProperties publicSiteProperties;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Clock clock;

    /**
     * 生成第三方授权地址，创建 300 秒有效的一次性流程，记录浏览器、平台和操作。
     * 绑定时还要保存当前用户、原 Token 摘要和认证时间，不能自行指定目标用户。
     *
     * @param side 发起授权的端
     * @param source 服务端启用的平台标识
     * @param operation 登录或绑定操作
     * @param browser HTTP 入口提供的浏览器随机标识，仅用于关联流程
     * @return 平台授权地址及流程有效秒数
     */
    @Override
    public OAuthAuthorizeVO authorize(WebSession side, String source, Operation operation, String browser) {
        // 1. 先确认平台配置齐全，才能发起授权。
        oauthProviderClient.requireEnabled(source);
        if (!publicSiteProperties.origin(side.site()).startsWith("https://")) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(),
                    ErrorCode.NOT_FOUND, AuthMessages.OAUTH_HTTPS_REQUIRED);
        }

        Long userId = null;
        String tokenHash = null;
        long authenticatedAt = 0;

        // 2. 绑定记录当前用户、原 Token 摘要和最近认证时间，登录流程不借用本站身份。
        if (operation == Operation.BIND) {
            userId = userService.requireCurrent();
            authenticatedAt = sessionManager.requireRecent(sessionManager.currentToken(), userId, false);
            tokenHash = TokenUtils.digest(sessionManager.currentToken());
        }

        // 3. 生成不可预测的 state，关联当前浏览器和操作，同一浏览器可以同时有多个流程。
        String state = TokenUtils.random();
        OAuthFlow flow = OAuthFlow.builder()
                .site(side.site())
                .browserHash(TokenUtils.digest(browser))
                .source(source)
                .operation(operation)
                .userId(userId)
                .tokenHash(tokenHash)
                .authenticatedAt(authenticatedAt)
                .createdAt(clock.millis())
                .build();

        // 4. JustAuth 的 state 缓存照常保留，另存 300 秒有效的本站一次性流程。
        String url = oauthProviderClient.authorize(source, state);
        redisOAuthStore.save("state", state, json.writeValueAsString(flow), Duration.ofSeconds(300));
        return OAuthAuthorizeVO.builder()
                .authorizationUrl(url)
                .expiresIn(300)
                .build();
    }

    /**
     * 处理第三方回调，核对并一次性使用流程后，获取平台身份，查询已有绑定或绑定当前用户。
     * 流程可信时，成功生成 60 秒 ticket，失败跳固定错误页；流程不可信时直接报错。
     * 最后清理 JustAuth state，不恢复已使用的流程。
     *
     * @param side 接收平台回调的端
     * @param source 回调路径中的平台标识
     * @param state 平台返回的流程随机值
     * @param code 平台授权码，取消或失败时可缺失
     * @param error 平台取消或失败标记，仅判断是否存在，不透传其内容
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @return 固定前端完成页地址，fragment 仅包含 ticket 或允许的业务错误码
     */
    @Override
    public String callback(WebSession side, String source, String state, String code, String error, String browser) {
        // 1. 校验授权平台、发起站点和回调来源。
        String registeredPath = oauthProviderClient.callbackPath(source);
        String raw = redisOAuthStore.read("state", state);
        OAuthFlow flow = json.readValue(raw, OAuthFlow.class);
        if (!source.equals(flow.getSource()) || flow.getSite() == null) {
            throw RedisOAuthStore.invalid();
        }

        String origin = publicSiteProperties.origin(flow.getSite());
        if (!origin.startsWith("https://")) {
            throw RedisOAuthStore.invalid();
        }

        // 1.1 跨端回调只能从平台登记的端转回发起端。
        if (!side.site().equals(flow.getSite())) {
            if (!registeredPath.startsWith("/api/v1/" + side.site() + "/")) {
                throw RedisOAuthStore.invalid();
            }

            UriComponentsBuilder redirect = UriComponentsBuilder
                    .fromUriString(origin + "/api/v1/" + flow.getSite()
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

        // 1.2 回到发起端后核对浏览器，防止其他浏览器消费流程。
        requireBrowser(flow.getBrowserHash(), browser);
        String complete = origin + "/oauth/complete";

        // 2. 绑定按服务端保存的摘要重查原会话，平台回调不用带登录 Cookie。
        if (flow.getOperation() == Operation.BIND) {
            sessionManager.originalToken(flow.getUserId(), flow.getTokenHash());
        }

        // 3. 换码前先一次性消费本站流程，并发或重放不能再调一次平台。
        redisOAuthStore.consume("state", state, raw);

        try {
            // 4. 平台取消也要消耗这次流程，失败后重新发起。
            if (error != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(),
                        "OAUTH_DENIED", AuthMessages.OAUTH_CANCELLED);
            }

            // 5. 向平台换取身份，数据访问异常交给外层处理，其他异常统一返回平台错误。
            OAuthProviderClient.Identity identity;
            try {
                identity = oauthProviderClient.verify(source, state, code);
            } catch (DataAccessException exception) {
                throw exception;
            } catch (Exception exception) {
                Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
                LOGGER.log(System.Logger.Level.WARNING, "第三方授权验证失败，平台={0}，异常类型={1}，原因类型={2}",
                        source, exception.getClass().getSimpleName(), cause.getClass().getSimpleName());
                throw new BusinessException(HttpStatus.BAD_GATEWAY.value(),
                        "OAUTH_UPSTREAM_ERROR", AuthMessages.OAUTH_FAILED);
            }

            // 5.1 校验平台用户标识，保留原始大小写和空白。
            if (identity == null || StrUtil.nullToEmpty(identity.uuid()).isBlank()
                    || identity.uuid().codePointCount(0, identity.uuid().length()) > 255) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY.value(),
                        "OAUTH_UPSTREAM_ERROR", AuthMessages.OAUTH_IDENTITY_INVALID);
            }

            // 6. 取得平台身份时记下认证时间，再执行本站身份识别或绑定事务。
            long at = clock.millis();
            long userId;
            OAuthBindingVO binding = null;
            if (flow.getOperation() == Operation.LOGIN) {
                userId = userService.resolveOAuth(source, identity.uuid(), identity.nickname(), identity.avatar());
            } else {
                userId = flow.getUserId();
                binding = userService.bindOAuth(userId, flow.getTokenHash(), source, identity.uuid());
            }

            // 7. 只发 60 秒有效的结果票据，再跳固定完成页，URL 里不能带本站 Token。
            String ticket = TokenUtils.random();
            OAuthTicket result = OAuthTicket.builder()
                    .site(flow.getSite())
                    .browserHash(flow.getBrowserHash())
                    .source(flow.getSource())
                    .operation(flow.getOperation())
                    .userId(userId)
                    .tokenHash(flow.getTokenHash())
                    .authenticatedAt(flow.getOperation() == Operation.LOGIN ? at : flow.getAuthenticatedAt())
                    .binding(binding)
                    .uuid(identity.uuid())
                    .build();
            redisOAuthStore.save("ticket", ticket, json.writeValueAsString(result), Duration.ofSeconds(60));
            return complete + "#ticket=" + ticket + "&operation=" + flow.getOperation();
        } catch (BusinessException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "第三方授权未完成，平台={0}，操作={1}，错误码={2}",
                    source, flow.getOperation(), exception.getCode());
            return complete + "#error=" + exception.getCode();
        } catch (DataAccessException | TransactionException exception) {
            // 可信流程消费后，业务或提交失败都跳固定完成页，不能再发票据。
            LOGGER.log(System.Logger.Level.ERROR, "第三方授权保存失败，平台={0}，操作={1}，异常类型={2}",
                    source, flow.getOperation(), exception.getClass().getSimpleName());
            return complete + "#error=SERVICE_UNAVAILABLE";
        } finally {
            // 8. 成功和失败都要清掉 JustAuth 校验值，已消费的本站流程不能恢复。
            redisOAuthStore.deleteState(state);
        }
    }

    /**
     * 兑换第三方授权结果，核对浏览器后一次性使用票据。
     * 绑定必须携带发起时的同一枚有效 Token；登录时在用户锁内重新检查绑定再创建会话。
     * 失败或响应丢失时都不恢复票据。
     *
     * @param side 发起授权的端，由兑换接口确定
     * @param ticket 固定完成页交回的一次性结果票据
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @param expectedUserId 页面预期账号，仅用于核对 BIND
     * @return LOGIN 的本站会话结果，或 BIND 的绑定结果
     */
    @Override
    public Object exchange(WebSession side, String ticket, String browser, String expectedUserId) {
        // 1. 先取未过期票据并核对浏览器，不能让其他浏览器消耗结果。
        String raw = redisOAuthStore.read("ticket", ticket);
        OAuthTicket result = json.readValue(raw, OAuthTicket.class);
        requireBrowser(result.getBrowserHash(), browser);

        if (!side.site().equals(result.getSite())) {
            throw RedisOAuthStore.invalid();
        }

        // 2. 绑定必须带发起时同一枚会话的 Cookie，就算是同一用户的另一枚也不行。
        if (result.getOperation() == Operation.BIND) {
            if (side == WebSession.ADMIN) {
                sessionManager.requireAdminAuthentication();
            }
            String token = sessionManager.currentToken();
            if (token == null) {
                throw RedisOAuthStore.invalid();
            }
            WebSession.requireExpectedUser(expectedUserId, sessionManager.currentUserId());
            if (!Objects.equals(result.getTokenHash(), TokenUtils.digest(token))) {
                throw RedisOAuthStore.invalid();
            }
            sessionManager.requireActive(token, result.getUserId());
        }

        // 3. 一次性消费后才处理兑换，响应丢失也不能重复用票据。
        redisOAuthStore.consume("ticket", ticket, raw);

        // 4. 登录在用户锁内重查绑定并发会话，绑定只核对身份、返回绑定结果。
        if (result.getOperation() == Operation.LOGIN) {
            return userService.loginOAuth(result.getUserId(), result.getSource(),
                    result.getUuid(), result.getAuthenticatedAt(), side.timeoutSeconds());
        }
        if (userService.requireCurrent() != result.getUserId()) {
            throw RedisOAuthStore.invalid();
        }

        return OAuthBindResultVO.builder()
                .operation("BIND")
                .binding(result.getBinding())
                .build();
    }

    /**
     * 检查浏览器标识格式及是否匹配服务端流程，此时不删除流程。
     *
     * @param expected 流程或票据保存的浏览器摘要
     * @param browser 当前请求的浏览器随机标识
     * @throws BusinessException 标识缺失、格式不合法或浏览器不匹配
     */
    private void requireBrowser(String expected, String browser) {
        if (browser == null || !browser.matches("[A-Za-z0-9_-]{43}")
                || !expected.equals(TokenUtils.digest(browser))) {
            throw RedisOAuthStore.invalid();
        }
    }

}
