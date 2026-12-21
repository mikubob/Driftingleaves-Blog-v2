package com.xuan.controller.auth;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.RateLimitConstant;
import com.xuan.context.WebSession;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.OAuthAuthorizeDTO;
import com.xuan.dto.OAuthExchangeDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.exception.BusinessException;
import com.xuan.result.Result;
import com.xuan.service.IAuthService;
import com.xuan.service.IAuthService.OAuthAuthorizeSession;
import com.xuan.utils.SessionUtils.LoginSession;
import com.xuan.vo.MeVO;
import com.xuan.vo.MobileSessionVO;
import com.xuan.vo.OAuthAuthorizeVO;
import com.xuan.vo.OAuthLoginResultVO;
import com.xuan.vo.ProviderVO;
import com.xuan.vo.SessionVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * 认证与第三方授权接口
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class AuthController {

    /**
     * 第三方授权浏览器标识 Cookie，不作为登录凭据。
     */
    private static final String BROWSER_COOKIE = "__Host-dl-oauth-browser";

    private final IAuthService authService;

    /**
     * 用户注册
     *
     * @param body 注册参数
     * @param request 当前 HTTP 请求
     * @param browser OAuth 浏览器标识，可为空
     * @return 201 响应及本人资料
     */
    @PostMapping("/blog/auth/register")
    public ResponseEntity<Result<MeVO>> register(@Valid @RequestBody RegisterDTO body,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("用户注册");
        MeVO me = authService.register(body, request, browser);
        return ResponseEntity.status(201).body(Result.ok(me));
    }

    /**
     * 用户名密码登录
     *
     * @param body 登录参数
     * @param request 当前 HTTP 请求
     * @return 登录 Cookie 与会话资料
     */
    @PostMapping({"/admin/auth/login", "/blog/auth/login"})
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<SessionVO>> login(@Valid @RequestBody LoginDTO body,
            HttpServletRequest request) {
        log.info("用户名密码登录");
        WebSession side = WebSession.forPath(request.getServletPath());
        LoginSession session = authService.login(body, side, request);
        return side.login(session);
    }

    /**
     * 手机后台账号密码登录
     *
     * @param body 登录参数
     * @param request 当前 HTTP 请求
     * @return 手机会话信息
     */
    @PostMapping("/mobile-admin/auth/login")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<MobileSessionVO>> mobileLogin(@Valid @RequestBody LoginDTO body,
            HttpServletRequest request) {
        log.info("手机后台账号密码登录");
        return mobileSession(authService.mobileLogin(body, request));
    }

    /**
     * 发送手机后台登录邮箱验证码
     *
     * @param body 验证码申请参数
     * @param request 当前 HTTP 请求
     * @return 成功结果
     */
    @PostMapping("/mobile-admin/auth/email-code")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public Result<Void> mobileEmailCode(@Valid @RequestBody EmailAddressDTO body,
            HttpServletRequest request) {
        log.info("发送手机后台登录邮箱验证码");
        authService.sendMobileEmailCode(body, request);
        return Result.ok(null);
    }

    /**
     * 手机后台邮箱验证码登录
     *
     * @param body 邮箱登录参数
     * @param request 当前 HTTP 请求
     * @return 手机会话信息
     */
    @PostMapping("/mobile-admin/auth/email-login")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<MobileSessionVO>> mobileEmailLogin(@Valid @RequestBody EmailLoginDTO body,
            HttpServletRequest request) {
        log.info("手机后台邮箱验证码登录");
        return mobileSession(authService.mobileEmailLogin(body, request));
    }

    /**
     * 组装手机会话响应并禁止缓存
     *
     * @param session 登录会话
     * @return 包含手机令牌的响应
     */
    private ResponseEntity<Result<MobileSessionVO>> mobileSession(LoginSession session) {
        SessionVO response = session.response();
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, HttpConstant.CACHE_NO_STORE)
                .body(Result.ok(new MobileSessionVO(session.token(), response.getExpiresIn(), response.getUser())));
    }

    /**
     * 发送后台登录邮箱验证码
     *
     * @param body 邮箱验证码请求参数
     * @param request 当前 HTTP 请求
     * @return 成功结果
     */
    @PostMapping("/admin/auth/email-code")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public Result<Void> adminEmailCode(@Valid @RequestBody EmailAddressDTO body,
            HttpServletRequest request) {
        log.info("发送后台登录邮箱验证码");
        authService.sendAdminEmailCode(body, request);
        return Result.ok(null);
    }

    /**
     * 发送博客端注册或登录邮箱验证码
     *
     * @param body 邮箱验证码请求参数
     * @param request 当前 HTTP 请求
     * @return 成功结果
     */
    @PostMapping("/blog/auth/email-code")
    public Result<Void> blogEmailCode(@Valid @RequestBody EmailCodeDTO body,
            HttpServletRequest request) {
        log.info("发送博客端邮箱验证码: purpose={}", body.getPurpose());
        authService.sendBlogEmailCode(body, request);
        return Result.ok(null);
    }

    /**
     * 邮箱验证码登录
     *
     * @param body 邮箱登录参数
     * @param request 当前 HTTP 请求
     * @return 登录 Cookie 与会话资料
     */
    @PostMapping({"/admin/auth/email-login", "/blog/auth/email-login"})
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<SessionVO>> emailLogin(@Valid @RequestBody EmailLoginDTO body,
            HttpServletRequest request) {
        log.info("邮箱验证码登录");
        WebSession side = WebSession.forPath(request.getServletPath());
        LoginSession session = authService.emailLogin(body, side, request);
        return side.login(session);
    }

    /**
     * 退出登录，撤销当前端会话并清除登录 Cookie。
     *
     * @param request 当前 HTTP 请求
     * @return 成功结果
     */
    @PostMapping({"/admin/auth/logout", "/blog/auth/logout"})
    public ResponseEntity<Result<Void>> logout(HttpServletRequest request) {
        log.info("用户退出登录");
        WebSession side = WebSession.forPath(request.getServletPath());
        authService.logout();
        return side.clearLoginCookie();
    }

    /**
     * 查询可用的第三方登录平台
     *
     * @param request 当前 HTTP 请求
     * @return 可用平台列表
     */
    @GetMapping({"/admin/auth/oauth/providers", "/blog/auth/oauth/providers"})
    public Result<List<ProviderVO>> providers(HttpServletRequest request) {
        log.info("查询可用的第三方登录平台");
        WebSession side = WebSession.forPath(request.getServletPath());
        return Result.ok(authService.listProviders(side));
    }

    /**
     * 发起第三方授权并写入浏览器流程 Cookie
     *
     * @param source 平台标识
     * @param body 授权操作参数
     * @param request 当前 HTTP 请求
     * @param browser 已有浏览器标识，可为空
     * @return 授权地址、有效期及 Cookie 响应头
     */
    @PostMapping({"/admin/auth/oauth/{source}/authorize", "/blog/auth/oauth/{source}/authorize"})
    public ResponseEntity<Result<OAuthAuthorizeVO>> authorize(@PathVariable String source,
            @Valid @RequestBody OAuthAuthorizeDTO body,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("发起第三方授权: source={}, operation={}", source, body.getOperation());
        WebSession side = WebSession.forPath(request.getServletPath());
        OAuthAuthorizeSession authorizeSession = authService.authorize(side, source, body, request, browser);
        ResponseCookie cookie = ResponseCookie.from(BROWSER_COOKIE, authorizeSession.browserId())
                .secure(true)
                .httpOnly(true)
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ofSeconds(600))
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(Result.ok(authorizeSession.authorize()));
    }

    /** 仅 GitHub 回调可携带唯一的发行方标识。 */
    @ModelAttribute
    void validateIssuer(@PathVariable(required = false) String source, HttpServletRequest request) {
        String[] issuers = request.getParameterValues("iss");
        if (issuers != null && (issuers.length != 1 || !"GITHUB".equals(source)
                || !request.getServletPath().endsWith("/callback")
                || !"https://github.com/login/oauth".equals(issuers[0]))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.OAUTH_ISSUER_MISMATCH);
        }
    }

    /**
     * 处理第三方授权回调并重定向到固定完成页
     *
     * @param source 平台标识
     * @param state 授权流程 state
     * @param code 平台授权码
     * @param error 平台失败标记
     * @param errorDescription 平台错误描述，不向客户端转发
     * @param issuer 发行方，已在回调绑定前核验
     * @param request 当前 HTTP 请求
     * @param browser 当前浏览器标识
     * @return 303 重定向响应
     */
    @GetMapping({"/admin/auth/oauth/{source}/callback", "/blog/auth/oauth/{source}/callback"})
    @RateLimit(value = "oauth-callback", limit = 30)
    public ResponseEntity<Void> callback(@PathVariable String source,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error,
            @RequestParam(name = "error_description", required = false) String errorDescription,
            @RequestParam(name = "iss", required = false) String issuer,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("处理第三方授权回调: source={}", source);
        WebSession side = WebSession.forPath(request.getServletPath());
        String redirect = authService.callback(side, source, state, code, error, browser);
        return ResponseEntity.status(303).location(URI.create(redirect)).build();
    }

    /**
     * 兑换第三方授权一次性结果票据
     *
     * @param body 票据参数
     * @param request 当前 HTTP 请求
     * @param browser 当前浏览器标识
     * @return 登录会话或绑定结果
     */
    @PostMapping({"/admin/auth/oauth/exchange", "/blog/auth/oauth/exchange"})
    public ResponseEntity<Result<?>> exchange(@Valid @RequestBody OAuthExchangeDTO body,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("兑换第三方授权票据");
        WebSession side = WebSession.forPath(request.getServletPath());
        Object result = authService.exchange(side, body, request, browser);
        if (result instanceof LoginSession login) {
            OAuthLoginResultVO loginResult = OAuthLoginResultVO.builder().operation("LOGIN").session(login.response()).build();
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, side.issue(login))
                    .body(Result.ok(loginResult));
        }
        return ResponseEntity.ok().body(Result.ok(result));
    }
}
