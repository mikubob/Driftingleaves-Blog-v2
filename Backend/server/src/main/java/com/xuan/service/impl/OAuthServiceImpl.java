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

/**
 * 第三方授权服务实现类
 * 校验授权回调与发起登录的浏览器是否匹配，通过一次性票据交付登录或绑定结果。
 */
@Service
@RequiredArgsConstructor
public class OAuthServiceImpl implements IOAuthService, AuthStateCache {

    /**
     * 系统日志记录器，用于记录脱敏后的授权异常与保存失败信息
     */
    private static final System.Logger LOGGER = System.getLogger(OAuthServiceImpl.class.getName());

    /**
     * OAuth 平台配置校验组件，用于确认目标平台已在服务端启用
     */
    private final OAuthConfiguration oauthConfiguration;

    /**
     * 认证配置属性，包含 OAuth 平台凭据、回调地址与 Redis 键前缀
     */
    private final AuthProperties authProperties;

    /**
     * 字符串 Redis 模板，用于存取授权流程、一次性票据与 JustAuth 状态缓存
     */
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 比较并删除 Lua 脚本，用于保证授权流程和结果票据的一次性原子消费
     */
    private static final DefaultRedisScript<Long> CONSUME =
            RedisScriptUtils.load("lua/ticket/compare-delete.lua", Long.class);

    /**
     * 用户服务，用于解析第三方登录绑定关系、执行账号绑定与完成站内登录
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于校验绑定操作的近期认证状态、原会话活跃度及后台认证
     */
    private final SessionUtils sessionUtils;

    /**
     * 公开站点配置属性，用于获取站点 HTTPS 域名以校验协议与组装完成页跳转地址
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 独立 JSON 序列化器，用于编解码 Redis 中的授权流程与结果票据对象
     */
    private final JsonMapper json = JsonMapper.builder().build();

    /**
     * 系统时钟，用于记录授权流程创建时间与登录认证时间戳
     */
    private final Clock clock;

    /**
     * 生成第三方平台授权跳转地址并创建 300 秒有效的一次性授权流程
     * 绑定操作额外要求当前账号处于近期认证状态，并记录原会话摘要供回调和兑换阶段复核
     *
     * @param side 发起授权的站点端
     * @param source 第三方平台标识（如 GITHUB、GITEE、QQ）
     * @param operation 授权操作类型（登录或绑定）
     * @param browser 当前浏览器随机标识
     * @return 第三方授权跳转地址与流程有效秒数
     */
    @Override
    public OAuthAuthorizeVO authorize(WebSession side, String source, OAuthOperation operation, String browser) {
        // 1. 校验平台已启用且发起站点为 HTTPS 协议
        oauthConfiguration.requireEnabled(source);
        if (!publicSiteProperties.origin(side.site()).startsWith("https://")) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(),
                    ErrorCodeConstant.NOT_FOUND, MessageConstant.OAUTH_HTTPS_REQUIRED);
        }

        // 2. 绑定操作须核验当前登录用户及近期认证状态，记录原 Token 摘要
        Long userId = null;
        String tokenHash = null;
        long authenticatedAt = 0;

        if (operation == OAuthOperation.BIND) {
            userId = userService.requireCurrent();
            authenticatedAt = sessionUtils.requireRecent(sessionUtils.currentToken(), userId, false);
            tokenHash = TokenUtils.digest(sessionUtils.currentToken());
        }

        // 3. 生成一次性 state 并构建授权流程上下文
        String state = TokenUtils.random();
        OAuthFlow flow = new OAuthFlow(side.site(), TokenUtils.digest(browser), source, operation,
                userId, tokenHash, authenticatedAt, clock.millis());

        // 4. 构造第三方授权 URL 并将授权流程写入 Redis（300 秒过期）
        String url = request(source).authorize(state);
        save("state", state, json.writeValueAsString(flow), Duration.ofSeconds(300));
        return OAuthAuthorizeVO.builder()
                .authorizationUrl(url)
                .expiresIn(300)
                .build();
    }

    /**
     * 处理第三方 OAuth 回调，核对流程并签发一次性结果票据跳转至前端完成页
     * 若回调落在统一注册端而流程由另一站点发起，则转发至目标站点回调入口；流程一经原子消费，后续失败也不恢复
     *
     * @param side 当前接收回调的站点端
     * @param source 第三方平台标识
     * @param state 授权状态令牌
     * @param code 第三方返回的授权码
     * @param error 第三方返回的错误标识（如用户拒绝授权）
     * @param browser 当前浏览器随机标识
     * @return 前端完成页或目标站点回调页的重定向地址
     */
    @Override
    public String callback(WebSession side, String source, String state, String code, String error, String browser) {
        // 1. 读取授权流程并核对平台标识与目标站点 HTTPS 域名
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

        // 2. 当前回调端与发起站点不一致时，校验注册路径归属后将回调参数转发至发起站点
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

        // 3. 核对浏览器标识与绑定操作的原会话状态，确认匹配后再原子消费授权流程
        requireBrowser(flow.browserHash(), browser);
        String complete = origin + "/oauth/complete";

        if (flow.operation() == OAuthOperation.BIND) {
            sessionUtils.originalToken(flow.userId(), flow.tokenHash());
        }

        consume("state", state, raw);

        // 4. 向第三方换取身份标识，执行登录解析或账号绑定，并签发 60 秒一次性结果票据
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
            // 可信流程已消费后，业务或持久化失败统一跳转固定完成页，不再签发票据
            LOGGER.log(System.Logger.Level.ERROR, "第三方授权保存失败，平台={0}，操作={1}，异常类型={2}",
                    source, flow.operation(), exception.getClass().getSimpleName());
            return complete + "#error=SERVICE_UNAVAILABLE";
        } finally {
            // 5. 无论成功与否均清理 JustAuth state 缓存，避免残留
            deleteState(state);
        }
    }

    /**
     * 兑换第三方授权结果票据
     * 核对浏览器标识、站点归属及绑定操作的当前会话后原子消费票据，返回登录结果或绑定详情
     *
     * @param side 当前请求所属站点端
     * @param ticket 回调阶段签发的一次性结果票据
     * @param browser 当前浏览器随机标识
     * @param expectedUserId 前端期望的当前用户 ID（绑定场景防账号切换校验）
     * @return 登录态视图或第三方账号绑定结果视图
     */
    @Override
    public Object exchange(WebSession side, String ticket, String browser, String expectedUserId) {
        // 1. 读取结果票据并核对浏览器标识与站点归属
        String raw = read("ticket", ticket);
        OAuthTicket result = json.readValue(raw, OAuthTicket.class);
        requireBrowser(result.browserHash(), browser);

        if (!side.site().equals(result.site())) {
            throw invalid();
        }

        // 2. 绑定操作须复核后台认证、当前登录用户、原 Token 摘要及会话活跃状态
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

        // 3. 所有校验通过后原子消费一次性结果票据
        consume("ticket", ticket, raw);

        // 4. 按操作类型完成站内登录或返回已保存的第三方绑定结果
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

    /**
     * 校验浏览器随机标识格式及摘要是否与服务端流程一致
     * 校验失败时直接抛出流程失效异常，不删除服务端原有流程记录
     *
     * @param expected 服务端保存的浏览器标识摘要
     * @param browser 请求携带的浏览器原始标识
     */
    private void requireBrowser(String expected, String browser) {
        if (browser == null || !browser.matches("[A-Za-z0-9_-]{43}")
                || !expected.equals(TokenUtils.digest(browser))) {
            throw invalid();
        }
    }

    /**
     * 读取指定第三方平台在服务端注册的回调地址路径
     *
     * @param source 第三方平台标识
     * @return 原始回调路径
     */
    private String callbackPath(String source) {
        oauthConfiguration.requireEnabled(source);
        return URI.create(authProperties.getProviders().get(source).getRedirectUri()).getRawPath();
    }

    /**
     * 验证第三方回调参数并获取合法的平台用户唯一标识
     * 将上游异常统一转换为回调错误码，日志仅记录异常类型而不输出授权码或原始响应体
     *
     * @param source 第三方平台标识
     * @param state 授权状态令牌
     * @param code 第三方授权码
     * @return 校验通过的第三方用户唯一标识
     */
    private String verifiedUuid(String source, String state, String code) {
        // 1. 调用 JustAuth 兑换访问令牌并拉取平台身份，数据库异常原样上抛，其余包装为上游错误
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

        // 2. 校验平台返回的用户唯一标识非空且长度不超限
        if (StrUtil.nullToEmpty(uuid).isBlank()
                || uuid.codePointCount(0, uuid.length()) > 255) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY.value(),
                    "OAUTH_UPSTREAM_ERROR", MessageConstant.OAUTH_IDENTITY_INVALID);
        }
        return uuid;
    }

    /**
     * 执行 JustAuth 回调校验、授权码兑换和用户信息拉取流程
     *
     * @param source 第三方平台标识
     * @param state 授权状态令牌
     * @param code 第三方授权码
     * @return 第三方平台返回的用户 UUID
     */
    private String verify(String source, String state, String code) {
        // 1. 确认平台已启用并构造 JustAuth 回调与请求客户端
        oauthConfiguration.requireEnabled(source);
        AuthCallback callback = AuthCallback.builder().state(state).code(code).build();
        AuthRequest request = request(source);

        // 2. 依次校验授权码、state 有效性，换取访问令牌并拉取平台用户身份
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
            // 3. 记录脱敏后的拒绝阶段与已知错误分类，避免泄露平台原始响应内容
            String reason = "GITHUB".equals(source) ? githubError(exception.getErrorMsg()) : "UNKNOWN";
            LOGGER.log(System.Logger.Level.WARNING, "平台授权被拒绝，平台={0}，阶段={1}，SDK错误码={2}，平台错误={3}",
                    source, stage, Integer.toString(exception.getErrorCode()), reason);
            throw exception;
        }
    }

    /**
     * 将 GitHub 常见固定错误文案映射为安全的日志错误分类，避免输出原始平台响应
     *
     * @param message GitHub 返回的原始错误文案
     * @return 脱敏后的错误分类标识
     */
    private static String githubError(String message) {
        return switch (message) {
            case "The client_id and/or client_secret passed are incorrect." -> "incorrect_client_credentials";
            case "The redirect_uri MUST match the registered callback URL for this application." -> "redirect_uri_mismatch";
            case "The code passed is incorrect or expired." -> "bad_verification_code";
            case "The user must have a verified primary email." -> "unverified_user_email";
            case null, default -> "UNKNOWN";
        };
    }

    /**
     * 按服务端白名单与配置创建指定第三方平台的 JustAuth 请求客户端
     * 强制开启 state 校验，不接受白名单之外的平台标识
     *
     * @param source 第三方平台标识
     * @return 对应平台的 JustAuth 请求实例
     */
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

    /**
     * 将 OAuth 流程、票据或 JustAuth 状态按摘要键写入 Redis 并设置过期时间
     *
     * @param kind 缓存用途分类（state、ticket、justauth）
     * @param secret 随机令牌明文
     * @param value 待存储的序列化值
     * @param ttl 过期时长
     */
    private void save(String kind, String secret, String value, Duration ttl) {
        stringRedisTemplate.opsForValue().set(key(kind, secret), value, ttl);
    }

    /**
     * 读取缓存中的授权流程或结果票据
     * 令牌格式非法、记录不存在或已过期时统一返回流程失效异常
     *
     * @param kind 缓存用途分类（state 或 ticket）
     * @param secret 随机令牌明文
     * @return 缓存中保存的原始 JSON 字符串
     */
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

    /**
     * 通过 Lua 脚本比对并一次性原子消费授权流程或结果票据
     * 调用方须在消费前完成浏览器、操作和原会话核对，避免非法请求误删有效记录
     *
     * @param kind 缓存用途分类（state 或 ticket）
     * @param secret 随机令牌明文
     * @param expected 读取阶段获取的预期原始值
     */
    private void consume(String kind, String secret, String expected) {
        Long consumed = stringRedisTemplate.execute(CONSUME, List.of(key(kind, secret)), expected);

        if (!Long.valueOf(1).equals(consumed)) {
            throw invalid();
        }
    }

    /**
     * 删除 JustAuth 内部使用的 state 缓存，流程结束后清理且不恢复已消费的本站流程
     *
     * @param state 授权状态令牌
     */
    private void deleteState(String state) {
        stringRedisTemplate.delete(key("justauth", state));
    }

    /**
     * 保存 JustAuth state 缓存，默认有效期为 5 分钟（300,000 毫秒）
     *
     * @param key state 键
     * @param value state 值
     */
    @Override
    public void cache(String key, String value) {
        cache(key, value, 300_000);
    }

    /**
     * 按指定毫秒有效期保存 JustAuth state 缓存
     *
     * @param key state 键
     * @param value state 值
     * @param timeout 有效期（单位：毫秒）
     */
    @Override
    public void cache(String key, String value, long timeout) {
        // JustAuth 的 timeout 单位是毫秒，设置 Redis 过期时间时必须按毫秒构造 Duration
        save("justauth", key, value, Duration.ofMillis(timeout));
    }

    /**
     * 读取 JustAuth state 缓存值，本站授权流程的一次性校验由独立逻辑负责
     *
     * @param key state 键
     * @return 缓存中的 state 值，不存在时返回 null
     */
    @Override
    public String get(String key) {
        return stringRedisTemplate.opsForValue().get(key("justauth", key));
    }

    /**
     * 检查 JustAuth state 缓存是否存在，不能替代本站授权流程的一次性使用检查
     *
     * @param key state 键
     * @return 存在返回 true，否则返回 false
     */
    @Override
    public boolean containsKey(String key) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key("justauth", key)));
    }

    /**
     * 生成带前缀与用途隔离的 OAuth Redis 缓存键，仅保存令牌摘要避免明文落键
     *
     * @param kind 缓存用途分类
     * @param secret 随机令牌明文
     * @return 完整的 Redis 缓存键
     */
    private String key(String kind, String secret) {
        return authProperties.getRedisPrefix() + "oauth:" + kind + ":" + TokenUtils.digest(secret);
    }

    /**
     * 构造统一的授权流程失效异常，不区分格式错误、过期或重复使用
     *
     * @return 400 授权流程失效业务异常
     */
    private static BusinessException invalid() {
        return new BusinessException(400, "OAUTH_STATE_INVALID", MessageConstant.OAUTH_FLOW_EXPIRED);
    }

    /**
     * OAuth 授权流程上下文记录，仅供回调核验使用，覆写 toString 防止凭据与浏览器摘要泄露到日志
     *
     * @param site 发起授权的站点编码
     * @param browserHash 浏览器标识摘要
     * @param source 第三方平台标识
     * @param operation 授权操作类型
     * @param userId 发起绑定的用户 ID，登录场景为 null
     * @param tokenHash 绑定操作关联的原 Token 摘要
     * @param authenticatedAt 认证时间戳（毫秒）
     * @param createdAt 流程创建时间戳（毫秒）
     */
    private record OAuthFlow(String site, String browserHash, String source, OAuthOperation operation,
                             Long userId, String tokenHash, long authenticatedAt, long createdAt) {

        /**
         * 隐藏全部敏感字段，避免流程内容被意外打印到日志
         *
         * @return 固定类型占位名称
         */
        @Override
        public String toString() {
            return "OAuthFlow";
        }
    }

    /**
     * 用于前端换取站内会话或绑定结果的一次性凭据记录，覆写 toString 防止敏感字段泄露到日志
     *
     * @param site 目标站点编码
     * @param browserHash 浏览器标识摘要
     * @param source 第三方平台标识
     * @param operation 授权操作类型
     * @param userId 对应的站内用户 ID
     * @param tokenHash 绑定操作关联的原 Token 摘要
     * @param authenticatedAt 认证时间戳（毫秒）
     * @param binding 绑定操作生成的第三方绑定视图
     * @param uuid 第三方平台用户唯一标识
     */
    @Builder
    public record OAuthTicket(String site, String browserHash, String source, OAuthOperation operation,
                              Long userId, String tokenHash, long authenticatedAt, OAuthBindingVO binding, String uuid) {

        /**
         * 隐藏全部敏感字段，避免票据内容被意外打印到日志
         *
         * @return 固定类型占位名称
         */
        @Override
        public String toString() {
            return "OAuthTicket";
        }
    }

}
